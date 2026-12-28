/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.wado;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import javax.swing.SwingUtilities;
import org.dcm4che3.data.Tag;
import org.dcm4che3.util.UIDUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.weasis.core.api.explorer.ObservableEvent;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.AutomaticOpening;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.MediaSeriesGroupNode;
import org.weasis.core.api.media.data.SeriesImporter;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.service.UICore;
import org.weasis.core.api.service.WProperties;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.DicomMediaIO;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.HiddenSeriesManager;
import org.weasis.dicom.codec.PRSpecialElement;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.TagD.Level;
import org.weasis.dicom.codec.utils.SeriesInstanceList;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.items.DownloadState;
import org.weasis.dicom.explorer.items.SeriesItem;
import org.weasis.dicom.mf.SopInstance;
import org.weasis.dicom.mf.WadoParameters;

/** A download that ends without some images says so, and asks only for them again. */
@DisplayNameGeneration(ReplaceUnderscores.class)
class LoadSeriesMissingTest {

  private static final long TIMEOUT_MS = 20_000;

  private final String studyUID = UIDUtils.createUID();
  private final String seriesUID = UIDUtils.createUID();
  private final List<String> images =
      List.of(UIDUtils.createUID(), UIDUtils.createUID(), UIDUtils.createUID());
  private final List<String> requests = new CopyOnWriteArrayList<>();
  private final DicomModel model = new DicomModel();
  private HttpServer server;

  /** The connection breaks in the middle of the image, instead of an error status. */
  private volatile boolean networkError;

  /** The images whose connection breaks, when the others get an error status. */
  private final Set<String> broken = new CopyOnWriteArraySet<>();

  /** An image the server is long to refuse, so that its series ends after the others. */
  private final String slow = UIDUtils.createUID();

  private MediaSeriesGroup patient;
  private DicomSeries series;

  /** A static mock is seen by its thread only: this one, and the event thread that ends a task. */
  private final List<MockedStatic<GuiUtils>> uiCores = new ArrayList<>();

  private void mockUICore() {
    UICore core = mock(UICore.class);
    when(core.getSystemPreferences()).thenReturn(new WProperties());
    MockedStatic<GuiUtils> gui = mockStatic(GuiUtils.class, CALLS_REAL_METHODS);
    gui.when(GuiUtils::getUICore).thenReturn(core);
    uiCores.add(gui);
  }

  @BeforeEach
  void start() throws Exception {
    mockUICore();
    SwingUtilities.invokeAndWait(this::mockUICore);
    server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    server.setExecutor(Executors.newCachedThreadPool());
    server.createContext(
        "/",
        ex -> {
          String uid = ex.getRequestURI().getPath().substring(1);
          requests.add(uid);
          if (uid.equals(slow)) {
            sleep();
          }
          if (networkError || broken.contains(uid)) {
            ex.sendResponseHeaders(200, 100_000);
            ex.getResponseBody().write(new byte[1_000]);
            ex.getResponseBody().flush();
          } else {
            ex.sendResponseHeaders(500, -1);
          }
          ex.close();
        });
    server.start();

    patient = new MediaSeriesGroupNode(TagW.PatientPseudoUID, "P1", DicomModel.patient.tagView());
    patient.setTag(TagD.get(Tag.PatientID), "P1");
    MediaSeriesGroup study =
        new MediaSeriesGroupNode(TagD.getUID(Level.STUDY), studyUID, DicomModel.study.tagView());
    series = new DicomSeries(seriesUID);
    series.setTag(TagD.get(Tag.SeriesInstanceUID), seriesUID);
    series.setTag(TagD.get(Tag.Modality), "OT");
    series.setTag(
        TagW.WadoParameters,
        new WadoParameters(
            "arc",
            "http://localhost:" + server.getAddress().getPort() + "/",
            false,
            null,
            null,
            null,
            false));
    SeriesInstanceList instances = new SeriesInstanceList();
    for (int i = 0; i < images.size(); i++) {
      SopInstance sop = new SopInstance(images.get(i), i + 1);
      sop.setDirectDownloadFile(images.get(i));
      instances.addSopInstance(sop);
    }
    series.setTag(TagW.WadoInstanceReferenceList, instances);
    model.addHierarchyNode(MediaSeriesGroupNode.rootNode, patient);
    model.addHierarchyNode(patient, study);
    model.addHierarchyNode(study, series);
    DownloadManager.CONCURRENT_EXECUTOR.prestartAllCoreThreads();
  }

  @AfterEach
  void stop() throws Exception {
    server.stop(0);
    DownloadManager.getTasks().clear();
    uiCores.getFirst().close();
    SwingUtilities.invokeAndWait(uiCores.getLast()::close);
  }

  private static void sleep() {
    try {
      Thread.sleep(800);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private LoadSeries task(DicomSeries dicomSeries) {
    LoadSeries task = new LoadSeries(dicomSeries, model, null, 2, true, true);
    task.setPriority(
        new DownloadPriority(
            patient, model.getParent(dicomSeries, DicomModel.study), dicomSeries, true));
    return task;
  }

  /** The images are not read here, it takes the native library: they are put in the series. */
  private void receive(int index) {
    DicomImageElement image = mock(DicomImageElement.class);
    when(image.getMediaReader()).thenReturn(mock(DicomMediaIO.class));
    when(image.getTagValue(TagD.getUID(Level.INSTANCE))).thenReturn(images.get(index));
    when(image.getTagValue(TagD.get(Tag.SOPInstanceUID))).thenReturn(images.get(index));
    when(image.getTagValue(TagD.get(Tag.InstanceNumber))).thenReturn(index + 1);
    series.add(image);
  }

  private static void await(BooleanSupplier condition) throws Exception {
    long end = System.currentTimeMillis() + TIMEOUT_MS;
    boolean[] done = {false};
    while (!done[0] && System.currentTimeMillis() < end) {
      Thread.sleep(20);
      SwingUtilities.invokeAndWait(() -> done[0] = condition.getAsBoolean());
    }
    assertTrue(done[0], "nothing ended in time");
  }

  private LoadSeries download() throws Exception {
    LoadSeries task = new LoadSeries(series, model, null, 2, true, true);
    task.setPriority(
        new DownloadPriority(patient, model.getParent(series, DicomModel.study), series, true));
    DownloadManager.addLoadSeries(task, model, true);
    await(() -> task.isDone() && DownloadManager.getTasks().isEmpty());
    return task;
  }

  @Test
  void only_the_images_missing_are_asked_again() throws Exception {
    receive(0);
    receive(2);
    LoadSeries task = download();
    assertTrue(task.isIncomplete());
    assertSame(task, series.getSeriesLoader());
    assertEquals(DownloadState.INCOMPLETE, SeriesItem.downloadStateOf(series));
    assertEquals(List.of(images.get(1)), requests);
    assertEquals(2, task.getProgressBar().getValue());

    // It fails again, and still says so
    requests.clear();
    SwingUtilities.invokeAndWait(task::resume);
    await(() -> DownloadManager.getTasks().isEmpty());
    assertEquals(List.of(images.get(1)), requests);
    assertTrue(series.getSeriesLoader().isIncomplete());
    assertFalse(task.isIncomplete(), "replaced");

    receive(1);
    requests.clear();
    SwingUtilities.invokeAndWait(series.getSeriesLoader()::resume);
    await(() -> DownloadManager.getTasks().isEmpty());
    assertNull(series.getSeriesLoader());
    assertTrue(requests.isEmpty());
    assertEquals(DownloadState.COMPLETE, SeriesItem.downloadStateOf(series));
  }

  @Test
  void a_broken_connection_is_retried_once_then_left_to_the_user() throws Exception {
    networkError = true;
    List<Object> started = new CopyOnWriteArrayList<>();
    new LoadRemoteDicomManifest(List.of(), model).doInBackground();
    model.addPropertyChangeListener(
        evt -> {
          if (evt instanceof ObservableEvent event
              && event.getActionCommand() == ObservableEvent.BasicAction.LOADING_START
              && event.getNewValue() instanceof LoadSeries) { // the manifest announces itself too
            started.add(event.getNewValue());
          }
        });
    LoadSeries task = new LoadSeries(series, model, null, 2, true, true);
    task.setPriority(
        new DownloadPriority(patient, model.getParent(series, DicomModel.study), series, true));
    DownloadManager.addLoadSeries(task, model, true);
    await(
        () ->
            started.size() > 1
                && DownloadManager.getTasks().isEmpty()
                && series.getSeriesLoader() != null
                && series.getSeriesLoader().isIncomplete());
    Thread.sleep(300); // a third pass would start at once
    assertEquals(2, started.size());
    assertSame(started.getLast(), series.getSeriesLoader());
    assertTrue(((LoadSeries) started.getLast()).hasDownloadFailed());
  }

  @Test
  void an_image_lost_on_the_way_is_asked_again_but_not_one_the_server_refuses() throws Exception {
    receive(0);
    broken.add(images.get(1));
    LoadSeries task = download();
    assertEquals(2, requests.stream().filter(images.get(1)::equals).count());
    assertEquals(1, requests.stream().filter(images.get(2)::equals).count());
    assertEquals(3, requests.size());
    assertTrue(task.isIncomplete());
    assertEquals(2, task.getMissingImageCount(), "each missing image is counted once");
  }

  @Test
  void a_series_whose_connection_broke_is_retried_when_another_one_ends_last() throws Exception {
    broken.addAll(images);
    String uid = UIDUtils.createUID();
    DicomSeries last = new DicomSeries(uid);
    last.setTag(TagD.get(Tag.SeriesInstanceUID), uid);
    last.setTag(TagD.get(Tag.Modality), "OT");
    last.setTag(TagW.WadoParameters, series.getTagValue(TagW.WadoParameters));
    SopInstance sop = new SopInstance(slow, 1);
    sop.setDirectDownloadFile(slow);
    SeriesInstanceList instances = new SeriesInstanceList();
    instances.addSopInstance(sop);
    last.setTag(TagW.WadoInstanceReferenceList, instances);
    model.addHierarchyNode(model.getParent(series, DicomModel.study), last);

    new LoadRemoteDicomManifest(List.of(), model).doInBackground();
    LoadSeries first = task(series);
    LoadSeries second = task(last);
    DownloadManager.addLoadSeries(first, model, true);
    DownloadManager.addLoadSeries(second, model, true);
    await(first::isIncomplete);
    assertFalse(second.isDone(), "the failed series must end first");
    await(
        () ->
            second.isDone()
                && DownloadManager.getTasks().isEmpty()
                && series.getSeriesLoader() != first
                && series.getSeriesLoader().isIncomplete());
    for (String image : images) {
      assertEquals(2, requests.stream().filter(image::equals).count());
    }
    assertEquals(1, requests.stream().filter(slow::equals).count());
  }

  @Test
  void a_series_without_any_image_stays_in_the_explorer() throws Exception {
    download();
    assertEquals(3, requests.size());
    assertEquals(0, series.size(null));
    assertSame(series, model.getSeriesNode(seriesUID));
    assertTrue(series.getSeriesLoader().isIncomplete());

    model.removePatient(patient);
    assertNull(series.getSeriesLoader(), "nothing left to retry");
  }

  @Test
  void a_hidden_series_keeps_its_transfer_to_ask_for_its_objects_again() throws Exception {
    series.setTag(TagD.get(Tag.Modality), "PR");
    LoadSeries task = download();
    await(task::isIncomplete); // it is never in the queue
    assertSame(task, series.getSeriesLoader());
    PRSpecialElement object = mock(PRSpecialElement.class);
    when(object.getTagValue(TagD.getUID(Level.INSTANCE))).thenReturn(images.get(1));
    HiddenSeriesManager.getInstance()
        .series2Elements
        .put(seriesUID, new CopyOnWriteArraySet<>(List.of(object)));
    try {
      requests.clear();
      SwingUtilities.invokeAndWait(task::resume);
      await(() -> series.getSeriesLoader() != task && series.getSeriesLoader().isIncomplete());
      assertEquals(Set.of(images.get(0), images.get(2)), Set.copyOf(requests));
    } finally {
      HiddenSeriesManager.getInstance().series2Elements.remove(seriesUID);
    }
    model.removePatient(patient);
    assertNull(series.getSeriesLoader());
  }

  @Test
  void a_series_the_user_stopped_is_not_started_by_an_automatic_opening() throws Exception {
    receive(0);
    receive(1);
    receive(2);
    LoadSeries task = new LoadSeries(series, model, null, 2, true, true);
    task.setPriority(
        new DownloadPriority(patient, model.getParent(series, DicomModel.study), series, true));
    DownloadManager.addLoadSeries(task, model, false);
    await(task::isStopped);
    assertFalse(task.isStoppedByUser(), "only left for later");

    SwingUtilities.invokeAndWait(DownloadManager::stop);
    assertTrue(task.isStoppedByUser());
    SwingUtilities.invokeAndWait(
        () -> AutomaticOpening.run(() -> assertFalse(SeriesImporter.startPending(series))));
    assertSame(task, series.getSeriesLoader());

    SwingUtilities.invokeAndWait(() -> assertTrue(SeriesImporter.startPending(series)));
    await(() -> DownloadManager.getTasks().isEmpty());
    assertNull(series.getSeriesLoader());
  }

  @Test
  void a_series_left_for_later_is_started_by_an_automatic_opening() throws Exception {
    receive(0);
    receive(1);
    receive(2);
    LoadSeries task = new LoadSeries(series, model, null, 2, true, true);
    task.setPriority(
        new DownloadPriority(patient, model.getParent(series, DicomModel.study), series, true));
    DownloadManager.addLoadSeries(task, model, false);
    await(task::isStopped);
    SwingUtilities.invokeAndWait(
        () -> AutomaticOpening.run(() -> assertTrue(SeriesImporter.startPending(series))));
    await(() -> DownloadManager.getTasks().isEmpty());
    assertNull(series.getSeriesLoader());
  }

  @Test
  void a_canceled_series_is_not_complete_and_can_be_downloaded_later() throws Exception {
    LoadSeries task = new LoadSeries(series, model, null, 2, true, true);
    task.setPriority(
        new DownloadPriority(patient, model.getParent(series, DicomModel.study), series, true));
    DownloadManager.addLoadSeries(task, model, false);
    await(task::isStopped);
    SwingUtilities.invokeAndWait(DownloadManager::cancelAll);
    assertTrue(DownloadManager.getTasks().isEmpty());
    assertEquals(DownloadState.PENDING, SeriesItem.downloadStateOf(series));
    assertTrue(requests.isEmpty());

    receive(0);
    receive(1);
    receive(2);
    SwingUtilities.invokeAndWait(series.getSeriesLoader()::resume);
    await(() -> DownloadManager.getTasks().isEmpty());
    assertNull(series.getSeriesLoader());
  }
}
