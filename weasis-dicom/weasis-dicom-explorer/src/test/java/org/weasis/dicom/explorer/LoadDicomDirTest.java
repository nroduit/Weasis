/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.beans.PropertyChangeListener;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.swing.SwingUtilities;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;
import org.dcm4che3.data.VR;
import org.dcm4che3.media.DicomDirWriter;
import org.dcm4che3.media.RecordType;
import org.dcm4che3.util.UIDUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;
import org.weasis.core.api.explorer.ObservableEvent;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.MediaSeriesGroupNode;
import org.weasis.core.api.service.UICore;
import org.weasis.core.api.service.WProperties;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.explorer.HangingProtocols.OpeningViewer;
import org.weasis.dicom.explorer.exp.ExplorerTask;
import org.weasis.dicom.explorer.imp.DicomDirImport;
import org.weasis.dicom.explorer.wado.DownloadManager;
import org.weasis.dicom.explorer.wado.LoadSeries;

/** A DICOMDIR is read the same way from every entry, and never on the event thread. */
@DisplayNameGeneration(ReplaceUnderscores.class)
@Timeout(60)
class LoadDicomDirTest {

  @TempDir Path media;

  /** Released when something listens to the model. */
  private final CountDownLatch listening = new CountDownLatch(1);

  private final DicomModel model =
      new DicomModel() {
        @Override
        public void addPropertyChangeListener(PropertyChangeListener listener) {
          super.addPropertyChangeListener(listener);
          listening.countDown();
        }
      };

  /** A static mock is seen by its thread only: this one, the event thread and the loading one. */
  private final List<MockedStatic<GuiUtils>> uiCores = new ArrayList<>();

  @BeforeEach
  void mockUICores() throws Exception {
    UICore core = mock(UICore.class);
    when(core.getSystemPreferences()).thenReturn(new WProperties());
    when(core.getPluginPersistence(anyString())).thenReturn(new WProperties());
    when(core.getViewerPlugins()).thenReturn(new ArrayList<>());
    Runnable install =
        () -> {
          MockedStatic<GuiUtils> gui = mockStatic(GuiUtils.class, CALLS_REAL_METHODS);
          gui.when(GuiUtils::getUICore).thenReturn(core);
          uiCores.add(gui);
        };
    install.run();
    SwingUtilities.invokeAndWait(install);
    DicomModel.LOADING_EXECUTOR.submit(install).get();
  }

  @AfterEach
  void closeUICores() throws Exception {
    DownloadManager.UNIQUE_EXECUTOR.getQueue().clear();
    DownloadManager.getTasks().clear();
    uiCores.get(0).close();
    SwingUtilities.invokeAndWait(uiCores.get(1)::close);
    DicomModel.LOADING_EXECUTOR.submit(uiCores.get(2)::close).get();
  }

  @Test
  void the_listed_series_are_read_off_the_event_thread() throws Exception {
    Path dicomdir = dicomDir("SR1", "SR2");
    Files.createFile(media.resolve("SR1"));
    Files.createFile(media.resolve("SR2"));

    List<LoadSeries> series =
        DicomDirImport.readSeries(dicomdir.toFile(), model, false, () -> false);

    assertEquals(2, series.size());

    CompletableFuture<Boolean> eventThread = new CompletableFuture<>();
    LoadDicomDir task =
        new LoadDicomDir(
            dicomdir.toFile(),
            new DicomModel(),
            OpeningViewer.NONE,
            () -> {
              eventThread.complete(SwingUtilities.isEventDispatchThread());
              return false;
            });
    SwingUtilities.invokeAndWait(() -> DicomModel.LOADING_EXECUTOR.execute(task));
    task.get(30, TimeUnit.SECONDS);
    assertFalse(eventThread.get(1, TimeUnit.SECONDS));
  }

  @Test
  void the_patients_can_still_be_hung_once_the_records_are_read() throws Exception {
    Path dicomdir = dicomDir("SR1");
    Files.createFile(media.resolve("SR1"));
    PluginOpeningStrategy opening = mock(PluginOpeningStrategy.class);

    new LoadDicomDir(dicomdir.toFile(), model, opening, () -> false).run();
    flushEvents();

    verify(opening).prepareImport();
    verify(opening, never()).reset();
  }

  @Test
  void a_stop_keeps_the_series_already_read() throws Exception {
    Path dicomdir = dicomDir("SR1", "SR2", "SR3");
    Files.createFile(media.resolve("SR1"));
    Files.createFile(media.resolve("SR2"));
    Files.createFile(media.resolve("SR3"));
    int[] asked = {0};

    // asked for the patient, the study, then each series
    List<LoadSeries> series =
        DicomDirImport.readSeries(dicomdir.toFile(), model, false, () -> ++asked[0] > 4);

    assertEquals(2, series.size());
  }

  @Test
  void a_DICOMDIR_without_usable_file_is_replaced_by_a_scan_within_the_task() throws Exception {
    Path dicomdir = dicomDir("MISSING");
    List<Object> started = startedTasks();
    List<File> without = new CopyOnWriteArrayList<>();
    LoadDicomDir task =
        new LoadDicomDir(dicomdir.toFile(), model, OpeningViewer.NONE, () -> false)
            .onSourcesWithoutDicom(without::addAll);

    task.run();
    flushEvents();

    assertEquals(List.of(LoadDicomDir.class, LoadLocalDicom.class), classes(started));
    assertEquals(List.of(dicomdir.toFile()), without, "the DICOMDIR, not the folder scanned");
  }

  @Test
  void a_series_whose_files_are_missing_is_not_shown() throws Exception {
    Path dicomdir = dicomDir("SR1", "MISSING");
    Files.createFile(media.resolve("SR1"));
    DicomModel empty = new DicomModel();

    DicomDirImport.readSeries(dicomdir.toFile(), model, false, () -> false);
    Files.delete(media.resolve("SR1"));
    DicomDirImport.readSeries(dicomdir.toFile(), empty, false, () -> false);

    MediaSeriesGroup patient = model.getChildren(MediaSeriesGroupNode.rootNode).iterator().next();
    MediaSeriesGroup study = model.getChildren(patient).iterator().next();
    assertEquals(1, model.getChildren(study).size());
    assertTrue(empty.getChildren(MediaSeriesGroupNode.rootNode).isEmpty());
  }

  @Test
  void a_DICOMDIR_that_brings_nothing_is_reported_itself() throws Exception {
    File dicomdir = Files.writeString(media.resolve("DICOMDIR"), "not an index").toFile();
    List<File> without = new CopyOnWriteArrayList<>();
    LoadDicomDir task =
        new LoadDicomDir(dicomdir, model, OpeningViewer.NONE, () -> false)
            .onSourcesWithoutDicom(without::addAll);

    task.run();
    flushEvents();

    assertEquals(List.of(dicomdir), without);
  }

  @Test
  void the_sources_are_sorted_between_the_scan_and_the_DICOMDIR() throws Exception {
    File dicomdir = Files.createFile(media.resolve("DICOMDIR")).toFile();
    File folder = Files.createDirectory(media.resolve("folder")).toFile();
    File image = Files.createFile(media.resolve("image")).toFile();

    List<ExplorerTask<?, ?>> tasks =
        DicomDirImport.importTasks(List.of(dicomdir, folder, image), model, true, null);

    assertEquals(List.of(LoadLocalDicom.class, LoadDicomDir.class), classes(tasks));
  }

  @Test
  void the_load_command_reads_a_DICOMDIR_and_names_each_source() throws Exception {
    Path dicomdir = dicomDir("MISSING");
    List<Object> started = startedTasks();
    String folder = Files.createDirectory(media.resolve("empty")).toString();

    List<DicomModel.QueuedLoad> queued =
        model.getCommand(
            List.of(dicomdir.toString(), folder),
            List.of(),
            List.of(),
            List.of(),
            List.of(),
            false);
    for (DicomModel.QueuedLoad load : queued) {
      load.task().get(30, TimeUnit.SECONDS);
    }

    assertEquals(
        List.of(folder, dicomdir.toString()),
        queued.stream().map(DicomModel.QueuedLoad::source).toList());
    flushEvents();
    assertTrue(classes(started).contains(LoadDicomDir.class));
  }

  @Test
  void an_archive_given_by_its_address_ends_with_the_reading_of_its_files() throws Exception {
    Path zip = media.resolve("archive.zip");
    try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip))) {
      out.putNextEntry(new ZipEntry("readme.txt"));
      out.write(0);
      out.closeEntry();
    }
    CountDownLatch reading = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    DicomModel held =
        new DicomModel() {
          @Override
          public void firePropertyChange(ObservableEvent event) {
            if (event.getActionCommand() == ObservableEvent.BasicAction.LOADING_START) {
              reading.countDown();
              try {
                release.await();
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
              }
            }
          }
        };

    DicomModel.QueuedLoad load =
        held.getCommand(
                List.of(), List.of(), List.of(), List.of(), List.of(zip.toUri().toString()), false)
            .getFirst();
    try {
      assertTrue(reading.await(10, TimeUnit.SECONDS));
      assertFalse(load.progress().isEnded(), "its files are still read");
    } finally {
      release.countDown();
    }
    // The queue runs one load at a time: this one starts once the files are read
    DicomModel.LOADING_EXECUTOR.submit(() -> {}).get(10, TimeUnit.SECONDS);
    assertTrue(load.progress().isEnded());
  }

  @Test
  void a_damaged_archive_is_a_problem_of_the_answer() throws Exception {
    String damaged = Files.writeString(media.resolve("damaged.zip"), "PK\3\4bad").toString();
    Path folder = Files.createDirectory(media.resolve("folder"));
    Files.writeString(folder.resolve("DOE^JANE.zip"), "PK\3\4bad");
    String missing = media.resolve("missing.zip").toUri().toString();

    String file = waitFor(List.of(damaged), List.of());
    String inFolder = waitFor(List.of(folder.toString()), List.of());
    String address = waitFor(List.of(), List.of(missing));

    String unreadable = "\"code\":\"archive-unreadable\"";
    assertAll(
        () -> assertTrue(file.contains("\"loaded\":false"), file),
        () -> assertTrue(file.contains("[{\"source\":\"" + damaged + "\"," + unreadable), file),
        () ->
            assertTrue(inFolder.contains("\"source\":\"" + folder + "\"," + unreadable), inFolder),
        () -> assertFalse(inFolder.contains("DOE"), "the name may identify a patient"),
        () ->
            assertTrue(address.contains("\"source\":\"" + missing + "\"," + unreadable), address));
  }

  @Test
  void damaged_files_are_counted_by_source() throws Exception {
    Path folder = Files.createDirectory(media.resolve("folder"));
    Files.writeString(folder.resolve("DOE^JANE.dcm"), "damaged");
    Files.writeString(folder.resolve("DOE^JOHN.dcm"), "damaged");
    String file = Files.writeString(media.resolve("image.dcm"), "damaged").toString();

    String answer = waitFor(List.of(folder.toString(), file), List.of());

    String unreadable = "\"code\":\"dicom-unreadable\",\"message\":\"A DICOM file cannot be read\"";
    String both = folder + ", " + file;
    assertAll(
        () -> assertTrue(answer.contains("\"loaded\":false"), answer),
        () ->
            assertTrue(
                answer.contains("{\"source\":\"" + file + "\"," + unreadable + ",\"count\":1}"),
                answer),
        () ->
            assertTrue(
                answer.contains("{\"source\":\"" + both + "\"," + unreadable + ",\"count\":2}"),
                answer),
        () -> assertFalse(answer.contains("DOE"), "the name may identify a patient"));
  }

  @Test
  void the_images_a_download_missed_are_a_problem_until_a_retry_gets_them() {
    String missed = waitForPasses(3);
    String retried = waitForPasses(3, 0);

    assertAll(
        () -> assertTrue(missed.contains("\"loaded\":false"), missed),
        () ->
            assertTrue(
                missed.contains("[{\"series\":\"1.2.3\",\"code\":\"images-missing\""), missed),
        () -> assertTrue(missed.contains("\"count\":3}"), missed),
        () -> assertTrue(retried.contains("\"loaded\":true"), retried),
        () -> assertTrue(retried.contains("\"problems\":[]"), retried));
  }

  /** The answer to a load whose series is downloaded in passes, each missing some images. */
  private String waitForPasses(int... missing) {
    DicomSeries series = new DicomSeries("1.2.3");
    series.setTag(TagD.get(Tag.SeriesInstanceUID), "1.2.3");
    LoadingQueue.Tracked progress =
        DicomModel.LOADING_EXECUTOR.executeLoad(
            () -> {
              awaitListener();
              for (int count : missing) {
                LoadSeries pass = mock(LoadSeries.class);
                when(pass.getDicomSeries()).thenReturn(series);
                when(pass.getMissingImageCount()).thenReturn(count);
                model.firePropertyChange(
                    new ObservableEvent(
                        ObservableEvent.BasicAction.LOADING_STOP, model, null, pass));
              }
            });
    return DicomModelCommands.loadReport(
        model, List.of(new DicomModel.QueuedLoad("manifest", "m", null, progress)), waitAll());
  }

  private String waitFor(List<String> paths, List<String> zips) {
    return DicomModelCommands.loadReport(
        model, model.getCommand(paths, List.of(), List.of(), List.of(), zips, false), waitAll());
  }

  /** Holds the queue until the report listens to the model. */
  private void awaitListener() {
    try {
      assertTrue(listening.await(10, TimeUnit.SECONDS));
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private static DicomModelCommands.WaitOptions waitAll() {
    DicomModelCommands.WaitOptions wait = new DicomModelCommands.WaitOptions();
    wait.level = DicomModelCommands.WaitLevel.ALL;
    wait.timeout = 10;
    return wait;
  }

  private static List<Class<?>> classes(List<?> objects) {
    List<Class<?>> classes = new ArrayList<>();
    objects.forEach(o -> classes.add(o.getClass()));
    return classes;
  }

  /** The end of a task is told on the event thread, some of it by a further event. */
  private static void flushEvents() throws Exception {
    for (int i = 0; i < 3; i++) {
      Thread.sleep(50); // SwingWorker gathers its notifications on a short timer
      SwingUtilities.invokeAndWait(() -> {});
    }
  }

  /** The tasks the explorer is told about, in their order. */
  private List<Object> startedTasks() {
    List<Object> started = new CopyOnWriteArrayList<>();
    model.addPropertyChangeListener(
        event -> {
          if (event instanceof ObservableEvent e
              && e.getActionCommand() == ObservableEvent.BasicAction.LOADING_START) {
            started.add(e.getNewValue());
          }
        });
    return started;
  }

  /**
   * Writes a DICOMDIR of one study with one series by file name, whether the file exists or not.
   */
  private Path dicomDir(String... fileNames) throws IOException {
    File file = media.resolve("DICOMDIR").toFile();
    DicomDirWriter.createEmptyDirectory(file, UIDUtils.createUID(), "TEST", null, null);
    try (DicomDirWriter writer = DicomDirWriter.open(file)) {
      Attributes patient = newRecord(RecordType.PATIENT);
      patient.setString(Tag.PatientID, VR.LO, "P1");
      patient.setString(Tag.PatientName, VR.PN, "TEST^DISC");
      writer.addRootDirectoryRecord(patient);
      Attributes study = newRecord(RecordType.STUDY);
      study.setString(Tag.StudyInstanceUID, VR.UI, UIDUtils.createUID());
      writer.addLowerDirectoryRecord(patient, study);
      for (String name : fileNames) {
        Attributes series = newRecord(RecordType.SERIES);
        series.setString(Tag.SeriesInstanceUID, VR.UI, UIDUtils.createUID());
        series.setString(Tag.Modality, VR.CS, "SR");
        writer.addLowerDirectoryRecord(study, series);
        Attributes object = newRecord(RecordType.SR_DOCUMENT);
        object.setString(Tag.ReferencedSOPClassUIDInFile, VR.UI, UID.BasicTextSRStorage);
        object.setString(Tag.ReferencedSOPInstanceUIDInFile, VR.UI, UIDUtils.createUID());
        object.setString(Tag.ReferencedTransferSyntaxUIDInFile, VR.UI, UID.ExplicitVRLittleEndian);
        object.setString(Tag.ReferencedFileID, VR.CS, name);
        writer.addLowerDirectoryRecord(series, object);
      }
    }
    return file.toPath();
  }

  private static Attributes newRecord(RecordType type) {
    Attributes attributes = new Attributes();
    attributes.setString(Tag.DirectoryRecordType, VR.CS, type.code());
    return attributes;
  }
}
