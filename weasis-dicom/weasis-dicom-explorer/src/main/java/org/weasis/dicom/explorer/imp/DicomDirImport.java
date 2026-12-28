/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.imp;

import com.formdev.flatlaf.util.SystemInfo;
import java.io.File;
import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Stream;
import javax.swing.SwingUtilities;
import org.dcm4che3.data.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.gui.util.AppProperties;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.util.HardwareInfo;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.HangingProtocols.OpeningViewer;
import org.weasis.dicom.explorer.LoadDicomDir;
import org.weasis.dicom.explorer.LoadLocalDicom;
import org.weasis.dicom.explorer.PluginOpeningStrategy;
import org.weasis.dicom.explorer.exp.ExplorerTask;
import org.weasis.dicom.explorer.hp.LocalSources;
import org.weasis.dicom.explorer.wado.LoadSeries;

/**
 * The DICOMDIR side of the local import: finding the file set of an inserted medium (IHE PDI, RAD
 * TF-2 §4.47) and reading its directory records instead of scanning the files.
 */
public final class DicomDirImport {
  private static final Logger LOGGER = LoggerFactory.getLogger(DicomDirImport.class);
  private static final List<String> DICOMDIR_NAMES =
      List.of("DICOMDIR", "dicomdir", "DICOMDIR.", "dicomdir."); // NON-NLS
  private static final String DICOMDIR = "DICOMDIR"; // NON-NLS
  private static final AtomicBoolean SEARCHING_DISC = new AtomicBoolean();

  private DicomDirImport() {}

  /** Whether the file is a DICOMDIR, by its name: {@code DICOMDIR} or {@code DICOMDIR.xxx}. */
  public static boolean isDicomDir(Path file) {
    if (file == null || file.getFileName() == null || !Files.isRegularFile(file)) {
      return false;
    }
    String name = file.getFileName().toString().toUpperCase(Locale.ROOT);
    return name.equals(DICOMDIR) || name.startsWith(DICOMDIR + '.');
  }

  /**
   * Imports local sources the same way from every entry (import page, drop on the explorer or on a
   * view, disc): a DICOMDIR is read through its directory records, its images copied to the cache
   * when it sits on a disc or a removable drive, so they stay available once the medium is removed;
   * everything else (files, folders, archives) is scanned. A DICOMDIR that lists nothing is
   * replaced by a scan of its folder.
   *
   * @param files the files and folders to import, kinds mixed
   * @param model the model receiving the series
   * @param recursive whether folders are scanned with their subfolders
   */
  public static void importFiles(List<File> files, DicomModel model, boolean recursive) {
    importFiles(files, model, recursive, null);
  }

  /**
   * Imports the files and folders; {@code withoutDicom}, when given, receives on the event thread
   * the ones in which nothing to import was found.
   */
  public static void importFiles(
      List<File> files, DicomModel model, boolean recursive, Consumer<List<File>> withoutDicom) {
    importTasks(files, model, recursive, withoutDicom)
        .forEach(DicomModel.LOADING_EXECUTOR::execute);
  }

  /**
   * The tasks that import the files and folders, for a caller that follows them: one for all that
   * is scanned, then one by DICOMDIR. They are not started.
   */
  public static List<ExplorerTask<?, ?>> importTasks(
      List<File> files, DicomModel model, boolean recursive, Consumer<List<File>> withoutDicom) {
    List<ExplorerTask<?, ?>> tasks = new ArrayList<>();
    List<File> toScan = new ArrayList<>();
    PluginOpeningStrategy opening = new PluginOpeningStrategy(OpeningViewer.ALL_PATIENTS);
    for (File file : files) {
      if (isDicomDir(file.toPath())) {
        tasks.add(
            new LoadDicomDir(
                    file, model, opening.forPart(), () -> isOnRemovableMedium(file.toPath()))
                .onSourcesWithoutDicom(withoutDicom));
      } else {
        toScan.add(file);
      }
    }
    if (!toScan.isEmpty()) {
      tasks.addFirst(
          new LoadLocalDicom(toScan.toArray(File[]::new), recursive, model, opening.forPart())
              .onSourcesWithoutDicom(withoutDicom));
    }
    return tasks;
  }

  /**
   * Looks for the DICOMDIR of the inserted medium without holding the event thread: a drive may
   * take seconds to answer. A call made while a search runs is ignored.
   *
   * @param then receives the DICOMDIR on the event thread, null when no medium holds one
   */
  public static void findDisc(Consumer<File> then) {
    findDisc(DicomDirImport::getDcmDirFromMedia, then);
  }

  static void findDisc(Supplier<File> search, Consumer<File> then) {
    if (!SEARCHING_DISC.compareAndSet(false, true)) {
      return;
    }
    Thread.ofVirtual()
        .name("dicomdir-media") // NON-NLS
        .start(
            () -> {
              File found = null;
              try {
                found = search.get();
              } catch (RuntimeException e) {
                LOGGER.error("Cannot search the DICOMDIR of the inserted media", e);
              } finally {
                SEARCHING_DISC.set(false);
              }
              File dicomDir = found;
              SwingUtilities.invokeLater(() -> then.accept(dicomDir));
            });
  }

  /**
   * Whether the path is on an optical disc or a removable drive, as {@link #getDcmDirFromMedia()}
   * finds them. Without the hardware probe on Windows, every drive counts as removable, so the
   * images are copied rather than lost with the medium.
   */
  public static boolean isOnRemovableMedium(Path path) {
    Path absolute = path.toAbsolutePath().normalize();
    for (Path mount : mediaMounts()) {
      if (absolute.startsWith(mount)) {
        return true;
      }
    }
    return false;
  }

  /**
   * The series a DICOMDIR lists and whose files exist, empty when it cannot be read.
   *
   * @param cancelled asked between two series; the ones already read are returned
   */
  public static List<LoadSeries> readSeries(
      File file, DicomModel dicomModel, boolean writeInCache, BooleanSupplier cancelled) {
    if (file == null || !file.canRead()) {
      return List.of();
    }
    List<LoadSeries> series =
        new DicomDirLoader(file, dicomModel, writeInCache).readDicomDir(cancelled);
    rememberSource(file, series, dicomModel);
    return series;
  }

  /**
   * The folder of the DICOMDIR is where its studies can be read again, for a session. The one an
   * archive was extracted to does not outlive this run.
   */
  private static void rememberSource(File dicomDir, List<LoadSeries> series, DicomModel model) {
    File folder = dicomDir.getParentFile();
    if (folder == null || folder.toPath().startsWith(AppProperties.APP_TEMP_DIR)) {
      return;
    }
    for (LoadSeries load : series) {
      MediaSeriesGroup study = model.getParent(load.getDicomSeries(), DicomModel.study);
      if (study != null) {
        LocalSources.loadedFrom(
            TagD.getTagValue(study, Tag.StudyInstanceUID, String.class), folder.toPath());
      }
    }
  }

  /**
   * Finds the DICOMDIR of the inserted media: optical discs first, then removable drives, as the
   * operating system reports them. Network drives and fixed disks are never probed, so a
   * disconnected share cannot stall the detection.
   *
   * @return the DICOMDIR file, or null when no media holds one
   */
  public static File getDcmDirFromMedia() {
    for (Path mount : mediaMounts()) {
      Path dicomdir = findDicomDir(mount);
      if (dicomdir != null) {
        return dicomdir.toFile();
      }
    }
    return null;
  }

  private static List<Path> mediaMounts() {
    List<Path> mounts = new ArrayList<>();
    if (HardwareInfo.isAvailable()) {
      HardwareInfo.opticalDrives().forEach(d -> addMount(mounts, d.mount()));
      HardwareInfo.removableDrives().forEach(d -> addMount(mounts, d.mount()));
    } else {
      legacyMediaDirectories().forEach(dir -> addMount(mounts, dir));
    }
    return mounts;
  }

  private static void addMount(List<Path> mounts, String mount) {
    try {
      Path path = Path.of(mount);
      if (!mounts.contains(path)) {
        mounts.add(path);
      }
    } catch (InvalidPathException e) {
      LOGGER.debug("Ignoring mount point {}", mount);
    }
  }

  /**
   * The DICOMDIR at the root of a mount, tolerating the lower-case and dotted names of some media.
   */
  static Path findDicomDir(Path mount) {
    for (String name : DICOMDIR_NAMES) {
      Path candidate = mount.resolve(name);
      if (Files.isReadable(candidate)) {
        return candidate;
      }
    }
    return null;
  }

  /** Where desktop environments mount media, when the hardware probe cannot list the drives. */
  private static List<String> legacyMediaDirectories() {
    List<String> dirs = new ArrayList<>();
    if (SystemInfo.isWindows) {
      for (Path root : FileSystems.getDefault().getRootDirectories()) {
        dirs.add(root.toString());
      }
    } else if (SystemInfo.isMacOS) {
      addChildren(dirs, "/Volumes"); // NON-NLS
    } else {
      String user = System.getProperty("user.name", "local"); // NON-NLS
      addChildren(dirs, "/run/media/" + user); // NON-NLS
      addChildren(dirs, "/media/" + user); // NON-NLS
      addChildren(dirs, "/media"); // NON-NLS
      addChildren(dirs, "/mnt"); // NON-NLS
    }
    return dirs;
  }

  private static void addChildren(List<String> dirs, String directory) {
    try (Stream<Path> children = Files.list(Path.of(directory))) {
      children.filter(Files::isDirectory).map(Path::toString).forEach(dirs::add);
    } catch (IOException | RuntimeException e) {
      LOGGER.debug("Cannot list {}", directory);
    }
  }
}
