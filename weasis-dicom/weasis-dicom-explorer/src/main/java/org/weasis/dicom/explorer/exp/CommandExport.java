/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.exp;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreeNode;
import javax.swing.tree.TreePath;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.imageio.codec.TransferSyntaxType;
import org.dcm4che3.io.DicomInputStream;
import org.weasis.core.api.gui.util.AppProperties;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.util.FileUtil;
import org.weasis.core.util.ZipUtil;
import org.weasis.dicom.codec.TransferSyntax;
import org.weasis.dicom.explorer.DicomModel;

/**
 * The export of a command: what the export page writes for the series checked in its tree, without
 * the page. The options are the ones the page keeps in the preferences, given here by the caller,
 * so a command neither reads nor changes the choices of the user.
 */
public final class CommandExport {

  /**
   * What was written.
   *
   * @param syntaxes the transfer syntaxes of the DICOM files written, by UID
   * @param filesBySyntax the number of DICOM files written in each transfer syntax
   * @param markedLossy the DICOM files marked lossy (Lossy Image Compression 01) in a syntax that
   *     is not lossy: the writer changed their pixels while converting them (YCbCr to RGB)
   */
  public record Written(
      Path out,
      int series,
      long files,
      long bytes,
      boolean dicomDir,
      List<String> syntaxes,
      Map<String, Long> filesBySyntax,
      long markedLossy) {}

  private CommandExport() {}

  /** The transfer syntaxes the export writes, by UID or by name; NONE keeps the original one. */
  public static TransferSyntax syntax(String text) {
    for (TransferSyntax ts : Headless.SYNTAXES) {
      if (ts.name().equalsIgnoreCase(text)
          || (ts.getTransferSyntaxUID() != null && ts.getTransferSyntaxUID().equals(text))) {
        return ts;
      }
    }
    throw new IllegalArgumentException(
        "Not a transfer syntax of the export: "
            + text
            + " (one of "
            + Headless.SYNTAXES.stream()
                .filter(ts -> ts != TransferSyntax.NONE)
                .map(ts -> ts.getTransferSyntaxUID() + " " + ts.name())
                .toList()
            + ")");
  }

  /**
   * Writes the series to a folder, or to a zip file for {@link LocalExport.Format#DICOM_ZIP}.
   *
   * @param series the series to write, all of the same model
   * @param options the keys of {@link LocalExport} ({@code INC_DICOMDIR}, {@code DICOM_TSUID}...)
   * @throws IOException when nothing could be written
   */
  public static Written export(
      DicomModel model,
      Collection<? extends MediaSeries<?>> series,
      LocalExport.Format format,
      Path out,
      Properties options)
      throws IOException {
    Set<MediaSeries<?>> wanted = Set.copyOf(series);
    Headless[] page = new Headless[1];
    int[] checked = new int[1];
    GuiExecutor.invokeAndWait(
        () -> {
          CheckTreeModel tree = new CheckTreeModel(model);
          List<TreePath> paths = new ArrayList<>();
          Enumeration<TreeNode> nodes = tree.getRootNode().depthFirstEnumeration();
          while (nodes.hasMoreElements()) {
            if (nodes.nextElement() instanceof DefaultMutableTreeNode node
                && node.getUserObject() instanceof MediaSeries<?> s
                && wanted.contains(s)
                // the graphics of a series offered as a new presentation state are not asked here;
                // a key object or a presentation state made in the session is written as it is
                && s.getTagValue(CheckTreeModel.SourceSeriesForPR) == null) {
              paths.add(new TreePath(node.getPath()));
            }
          }
          checked[0] = paths.size();
          page[0] = new Headless(model, tree, options);
          tree.getCheckingModel().setCheckingPaths(paths.toArray(TreePath[]::new));
        });
    if (checked[0] == 0) {
      throw new IOException("No series to export");
    }
    File target = out.toAbsolutePath().toFile();
    page[0].write(format, target);
    boolean zip = format == LocalExport.Format.DICOM_ZIP;
    long files = 0;
    long bytes = 0;
    // what the files say, not what was asked: the writer keeps a file it cannot transcode as it is
    Map<String, Long> bySyntax = new TreeMap<>();
    long markedLossy = 0;
    if (zip) {
      if (Files.isRegularFile(out)) {
        files = 1;
        bytes = Files.size(out);
      }
    } else if (Files.isDirectory(out)) {
      try (Stream<Path> walk = Files.walk(out)) {
        for (Path p : (Iterable<Path>) walk.filter(Files::isRegularFile)::iterator) {
          files++;
          bytes += Files.size(p);
          if (format == LocalExport.Format.DICOM
              && !"DICOMDIR".equals(p.getFileName().toString())) {
            Header header = headerOf(p);
            if (header != null) {
              bySyntax.merge(header.tsuid(), 1L, Long::sum);
              if (header.changedByConversion()) {
                markedLossy++;
              }
            }
          }
        }
      }
    }
    if (files == 0) {
      throw new IOException("Nothing was written to " + out + ", see the log");
    }
    return new Written(
        out.toAbsolutePath(),
        checked[0],
        files,
        bytes,
        !zip && Files.isRegularFile(out.resolve("DICOMDIR")), // NON-NLS
        List.copyOf(bySyntax.keySet()),
        Collections.unmodifiableMap(bySyntax),
        markedLossy);
  }

  /** The transfer syntax of a DICOM file and whether it is marked lossy. */
  record Header(String tsuid, boolean lossy) {

    /** Marked lossy in a syntax that is not: the writer changed the pixels (YCbCr to RGB). */
    boolean changedByConversion() {
      return lossy && !TransferSyntaxType.isLossyCompression(tsuid);
    }
  }

  /** The transfer syntax and the lossy mark of a DICOM file, read up to its pixel data. */
  static Header headerOf(Path file) {
    try (DicomInputStream in = new DicomInputStream(file.toFile())) {
      Attributes meta = in.readFileMetaInformation();
      String tsuid = meta == null ? null : meta.getString(Tag.TransferSyntaxUID);
      if (tsuid == null) {
        return null;
      }
      Attributes data = in.readDatasetUntilPixelData();
      return new Header(tsuid, "01".equals(data.getString(Tag.LossyImageCompression)));
    } catch (IOException | RuntimeException e) {
      return null;
    }
  }

  /** The export page without its dialog: its writers, with the options of the caller. */
  private static final class Headless extends LocalExport {
    static final List<TransferSyntax> SYNTAXES =
        List.of(
            TransferSyntax.NONE,
            TransferSyntax.EXPLICIT_VR_LE,
            TransferSyntax.JPEG_LOSSY_8,
            TransferSyntax.JPEG_LOSSY_12,
            TransferSyntax.JPEG_LOSSLESS_70,
            TransferSyntax.JPEGLS_LOSSLESS,
            TransferSyntax.JPEGLS_NEAR_LOSSLESS,
            TransferSyntax.JPEG2000_LOSSLESS,
            TransferSyntax.JPEG2000,
            TransferSyntax.JPEGXL_LOSSLESS,
            TransferSyntax.JPEGXL_RECOMPRESSION,
            TransferSyntax.JPEGXL);

    private final Properties options;
    private final CheckTreeModel tree;

    Headless(DicomModel model, CheckTreeModel tree, Properties options) {
      super(model, tree);
      this.tree = tree;
      this.options = options;
    }

    @Override
    protected Properties getPreferences() {
      // null while the page builds itself: it then reads the choices of the user, and keeps them
      return options == null ? super.getPreferences() : options;
    }

    @Override
    protected void saveOptions() {
      // the options of a command are not the choices of the user
    }

    void write(Format format, File target) throws IOException {
      ExplorerTask<Boolean, String> task = new ExplorerTask<>("export", false) { // NON-NLS
            @Override
            protected Boolean doInBackground() {
              return true;
            }
          };
      if (format == Format.DICOM) {
        Files.createDirectories(target.toPath());
        writeDicom(task, target, tree, options);
      } else if (format == Format.DICOM_ZIP) {
        options.setProperty(INC_DICOMDIR, Boolean.TRUE.toString());
        options.setProperty(CD_COMPATIBLE, Boolean.TRUE.toString());
        File folder =
            FileUtil.createTempDir(
                    AppProperties.buildAccessibleTempDirectory(
                        "tmp", Format.DICOM_ZIP.getExtension())) // NON-NLS
                .toFile();
        try {
          writeDicom(task, folder, tree, options);
          ZipUtil.zip(folder.toPath(), target.toPath());
        } catch (IOException e) {
          throw e;
        } catch (Exception e) {
          throw new IOException("Cannot write " + target + ": " + e.getMessage(), e);
        } finally {
          FileUtil.recursiveDelete(folder.toPath());
        }
      } else {
        Files.createDirectories(target.toPath());
        writeOther(task, target, tree, format, options);
      }
    }
  }
}
