/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.imp;

import java.awt.Component;
import java.awt.event.ActionListener;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Iterator;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.Timer;
import net.lingala.zip4j.ZipFile;
import net.lingala.zip4j.exception.ZipException;
import net.lingala.zip4j.model.UnzipParameters;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.explorer.model.DataExplorerModel;
import org.weasis.core.api.gui.util.AppProperties;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.WinUtil;
import org.weasis.core.api.media.data.Codec;
import org.weasis.core.api.media.data.FileCache;
import org.weasis.core.api.media.data.MediaElement;
import org.weasis.core.api.media.data.MediaReader;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.net.ClosableURLConnection;
import org.weasis.core.api.net.NetworkUtil;
import org.weasis.core.api.net.URIUtils;
import org.weasis.core.api.net.URLParameters;
import org.weasis.core.util.FileUtil;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.HangingProtocols.OpeningViewer;
import org.weasis.dicom.explorer.LoadDicomDir;
import org.weasis.dicom.explorer.LoadFailure;
import org.weasis.dicom.explorer.LoadLocalDicom;
import org.weasis.dicom.explorer.LoadProblem;
import org.weasis.dicom.explorer.LoadingQueue;
import org.weasis.dicom.explorer.Messages;
import org.weasis.dicom.explorer.PluginOpeningStrategy;
import org.weasis.opencv.data.PlanarImage;

/**
 * A {@link MediaReader} that delegates loading of a DICOM ZIP archive. This allows drag-and-drop of
 * {@code .zip} files containing DICOM data to be recognized and imported automatically through the
 * codec infrastructure.
 */
public class DicomZipMediaIO implements MediaReader<MediaElement> {
  private static final Logger LOGGER = LoggerFactory.getLogger(DicomZipMediaIO.class);

  public static final String MIME_TYPE = "application/x-zip"; // NON-NLS

  /** Most entries an archive may hold: far above a study, low enough to stop an entry bomb. */
  static final long MAX_ENTRY_COUNT = 1_000_000L;

  /**
   * Highest uncompressed to compressed size ratio of an entry. DEFLATE cannot go beyond about 1032,
   * so only entries made almost entirely of one repeated byte are refused.
   */
  static final double MAX_COMPRESSION_RATIO = 1000.0;

  private final URI uri;
  private final FileCache fileCache;
  private final DicomZipCodec codec;

  public DicomZipMediaIO(URI uri, DicomZipCodec codec) {
    this.uri = Objects.requireNonNull(uri);
    this.fileCache = new FileCache(this);
    this.codec = codec;
  }

  @Override
  public URI getUri() {
    return uri;
  }

  @Override
  public FileCache getFileCache() {
    return fileCache;
  }

  @Override
  public boolean isOnlyDelegate() {
    return true;
  }

  @Override
  public boolean delegate(DataExplorerModel explorerModel) {
    File zipFile = URIUtils.toFile(uri);
    if (zipFile.canRead() && explorerModel instanceof DicomModel dicomModel) {
      loadDicomZip(
          zipFile, dicomModel, new PluginOpeningStrategy(OpeningViewer.ALL_PATIENTS), null);
      return true;
    }
    return false;
  }

  @Override
  public MediaElement getPreview() {
    return null;
  }

  @Override
  public PlanarImage getImageFragment(MediaElement media) throws Exception {
    return null;
  }

  @Override
  public MediaElement[] getMediaElement() {
    return new MediaElement[0];
  }

  @Override
  public MediaSeries<MediaElement> getMediaSeries() {
    return null;
  }

  @Override
  public int getMediaElementNumber() {
    return 0;
  }

  @Override
  public String getMediaFragmentMimeType() {
    return MIME_TYPE;
  }

  @Override
  public Map<TagW, Object> getMediaFragmentTags(Object key) {
    return Collections.emptyMap();
  }

  @Override
  public void close() {
    // Nothing to close
  }

  @Override
  public Codec<MediaElement> getCodec() {
    return codec;
  }

  @Override
  public String[] getReaderDescription() {
    return new String[] {"DICOM ZIP reader"}; // NON-NLS
  }

  @Override
  public Object getTagValue(TagW tag) {
    return null;
  }

  @Override
  public void setTag(TagW tag, Object value) {
    // Not supported
  }

  @Override
  public boolean containTagKey(TagW tag) {
    return false;
  }

  @Override
  public void setTagNoNull(TagW tag, Object value) {
    // Not supported
  }

  @Override
  public Iterator<Entry<TagW, Object>> getTagEntrySetIterator() {
    return Collections.emptyIterator();
  }

  @Override
  public void replaceURI(URI uri) {
    // Not supported
  }

  @Override
  public boolean buildFile(File output) {
    return false;
  }

  /** Extracts and imports the archive on the loading executor; never blocks the caller. */
  public static void loadDicomZip(
      File file, DicomModel dicomModel, PluginOpeningStrategy opening, Component parent) {
    if (file != null && file.canRead()) {
      DicomModel.LOADING_EXECUTOR.executeLoad(
          () -> extractAndLoad(file, file.getPath(), dicomModel, opening, parent));
    }
  }

  /**
   * Runs on the calling thread; package-private for tests.
   *
   * @param source the path or the address the archive was given by
   */
  static void extractAndLoad(
      File file,
      String source,
      DicomModel dicomModel,
      PluginOpeningStrategy opening,
      Component parent) {
    Path dir =
        FileUtil.createTempDir(AppProperties.buildAccessibleTempDirectory("tmp", "zip")); // NON-NLS
    try (ZipFile zipFile = new ZipFile(file)) {
      if (zipFile.isEncrypted()) {
        char[] password = GuiExecutor.invokeAndRethrow(() -> askPassword(parent));
        if (password == null) {
          addFailure(source, LoadFailure.Reason.PASSWORD);
          FileUtil.delete(dir);
          return;
        }
        zipFile.setPassword(password);
      }
      zipFile.extractAll(dir.toString(), unzipParameters(dir));
    } catch (IOException e) {
      LOGGER.error("Cannot extract the DICOM archive {}", file, e);
      reportUnreadable(file.getName(), e);
      addFailure(
          source,
          e instanceof ZipException zip && zip.getType() == ZipException.Type.WRONG_PASSWORD
              ? LoadFailure.Reason.PASSWORD
              : LoadFailure.Reason.UNREADABLE);
      FileUtil.delete(dir);
      return;
    }
    File dicomdir = new File(dir.toFile(), "DICOMDIR");
    // A directory named DICOMDIR is not a PS3.10 index file; import its contents recursively.
    if (dicomdir.isFile() && dicomdir.canRead()) {
      DicomModel.LOADING_EXECUTOR.execute(
          new LoadDicomDir(dicomdir, dicomModel, opening, () -> false));
    } else {
      LoadLocalDicom dicom =
          new LoadLocalDicom(new File[] {dir.toFile()}, true, dicomModel, opening);
      DicomModel.LOADING_EXECUTOR.execute(dicom);
    }
  }

  /**
   * Limits for an archive that may come from a link: symbolic links are skipped, and the number of
   * entries, their compression ratio and their total size (the free space of the destination) are
   * bounded. zip4j checks them on the declared sizes before writing anything.
   */
  static UnzipParameters unzipParameters(Path dir) {
    UnzipParameters params = new UnzipParameters();
    params.setExtractSymbolicLinks(false);
    params.setMaxEntryCount(MAX_ENTRY_COUNT);
    params.setMaxCompressionRatio(MAX_COMPRESSION_RATIO);
    try {
      params.setMaxTotalUncompressedSize(Files.getFileStore(dir).getUsableSpace());
    } catch (IOException e) {
      LOGGER.warn("Cannot read the free space of {}", dir, e);
    }
    return params;
  }

  /** Shows the password dialog on the EDT; null when the user cancels. */
  private static char[] askPassword(Component parent) {
    JPanel panel = new JPanel();
    JPasswordField pass = new JPasswordField(16);
    panel.add(new JLabel(Messages.getString("enter.password")));
    panel.add(pass);
    ActionListener al = ae -> pass.requestFocusInWindow();
    Timer timer = new Timer(250, al);
    timer.setRepeats(false);
    timer.start();
    int response =
        JOptionPane.showOptionDialog(
            WinUtil.getValidComponent(parent),
            panel,
            Messages.getString("DicomZipImport.title"),
            JOptionPane.OK_CANCEL_OPTION,
            JOptionPane.PLAIN_MESSAGE,
            null,
            null,
            pass);
    return response == JOptionPane.OK_OPTION ? pass.getPassword() : null;
  }

  /**
   * Downloads (when remote) and imports the archive on the loading executor.
   *
   * @return follows the archive until everything it holds is read
   */
  public static LoadingQueue.Tracked loadDicomZip(String uri, DicomModel dicomModel) {
    return DicomModel.LOADING_EXECUTOR.executeLoad(() -> downloadAndLoad(uri, dicomModel));
  }

  private static void addFailure(String source, LoadFailure.Reason reason) {
    DicomModel.LOADING_EXECUTOR.addFailure(new LoadFailure(source, reason));
  }

  private static void reportUnreadable(String name, Exception e) {
    String reason = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    LoadProblem.error(
            Messages.getString("DicomZipImport.unreadable"),
            name == null ? reason : name + "\n" + reason,
            null)
        .report();
  }

  private static void downloadAndLoad(String uri, DicomModel dicomModel) {
    File zipFile = null;
    try {
      URI u = new URI(uri);
      if ("file".equals(u.getScheme())) { // NON-NLS
        zipFile = URIUtils.toFile(u);
      } else {
        zipFile =
            Files.createTempFile(AppProperties.APP_TEMP_DIR, "dicom_", ".zip").toFile(); // NON-NLS
        ClosableURLConnection urlConnection =
            NetworkUtil.getUrlConnection(u.toURL(), URLParameters.DEFAULT);
        FileUtil.writeStreamWithIOException(urlConnection.getInputStream(), zipFile.toPath());
      }
    } catch (Exception e) {
      LOGGER.error("Loading DICOM Zip", e);
      reportUnreadable(null, e);
      addFailure(uri, LoadFailure.Reason.DOWNLOAD);
      return;
    }
    if (zipFile != null && zipFile.canRead()) {
      extractAndLoad(
          zipFile, uri, dicomModel, new PluginOpeningStrategy(OpeningViewer.ALL_PATIENTS), null);
    } else {
      LOGGER.error("Cannot read the DICOM archive {}", uri);
      addFailure(uri, LoadFailure.Reason.UNREADABLE);
    }
  }
}
