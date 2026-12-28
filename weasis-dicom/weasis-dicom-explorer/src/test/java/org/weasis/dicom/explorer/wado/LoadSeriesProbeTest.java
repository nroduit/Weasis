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
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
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
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.MediaSeriesGroupNode;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.service.UICore;
import org.weasis.core.api.service.WProperties;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.DicomMediaIO;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.TagD.Level;
import org.weasis.dicom.codec.utils.SeriesInstanceList;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.mf.SopInstance;
import org.weasis.dicom.mf.WadoParameters;

/**
 * A series of a load that follows the hanging protocol: one instance says what it is, then the
 * series waits for the protocol, or goes on by itself.
 */
@DisplayNameGeneration(ReplaceUnderscores.class)
class LoadSeriesProbeTest {

  private static final long TIMEOUT_MS = 20_000;

  private final String studyUID = UIDUtils.createUID();
  private final String seriesUID = UIDUtils.createUID();
  private final List<String> images =
      List.of(UIDUtils.createUID(), UIDUtils.createUID(), UIDUtils.createUID());
  private final List<String> requests = new CopyOnWriteArrayList<>();
  private final DicomModel model = new DicomModel();
  private HttpServer server;

  /** The answer to the first request waits for it. */
  private volatile CountDownLatch gate;

  /** The archive has nothing to send: no instance ever arrives. */
  private volatile boolean silent;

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
          CountDownLatch wait = gate;
          if (wait != null) {
            try {
              wait.await(TIMEOUT_MS, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
              Thread.currentThread().interrupt();
            }
          }
          // The file is not read here, it takes the native library: the image is put in the series
          if (!silent) {
            receive(images.indexOf(uid));
          }
          ex.sendResponseHeaders(500, -1);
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
    if (gate != null) {
      gate.countDown();
    }
    server.stop(0);
    DownloadManager.getTasks().clear();
    uiCores.getFirst().close();
    SwingUtilities.invokeAndWait(uiCores.getLast()::close);
  }

  private void receive(int index) {
    if (index < 0) {
      return;
    }
    DicomImageElement image = mock(DicomImageElement.class);
    when(image.getMediaReader()).thenReturn(mock(DicomMediaIO.class));
    when(image.getTagValue(TagD.getUID(Level.INSTANCE))).thenReturn(images.get(index));
    when(image.getTagValue(TagD.get(Tag.SOPInstanceUID))).thenReturn(images.get(index));
    when(image.getTagValue(TagD.get(Tag.InstanceNumber))).thenReturn(index + 1);
    series.add(image);
  }

  private void await(BooleanSupplier condition) throws Exception {
    long end = System.currentTimeMillis() + TIMEOUT_MS;
    boolean[] done = {false};
    while (!done[0] && System.currentTimeMillis() < end) {
      Thread.sleep(20);
      SwingUtilities.invokeAndWait(() -> done[0] = condition.getAsBoolean());
    }
    assertTrue(done[0], () -> "nothing ended in time: " + state());
  }

  /** Queues the series as a load that follows the protocol does. */
  private LoadSeries probe(DownloadStrategy strategy) {
    LoadSeries task = new LoadSeries(series, model, null, 2, true, true);
    task.setPriority(
        new DownloadPriority(patient, model.getParent(series, DicomModel.study), series, true));
    task.setProbe(strategy);
    DownloadManager.addLoadSeries(task, model, true);
    return task;
  }

  /** The probe ended and left the series to a transfer that waits to be asked for. */
  private boolean held(LoadSeries probe) {
    return probe.isDone()
        && !SelectiveDownload.isProbing(model, patient)
        && series.getSeriesLoader() != null
        && series.getSeriesLoader() != probe
        && series.getSeriesLoader().isStopped();
  }

  private String state() {
    var loader = series.getSeriesLoader();
    return "requests="
        + requests.size()
        + " size="
        + series.size(null)
        + " loader="
        + loader
        + (loader instanceof LoadSeries l
            ? " stopped="
                + l.isStopped()
                + " done="
                + l.isDone()
                + " probe="
                + l.isProbe()
                + " state="
                + l.getState()
            : "")
        + " held="
        + series.getTagValue(LoadSeries.HELD_FOR_PROTOCOL)
        + " probing="
        + SelectiveDownload.isProbing(model, patient)
        + " tasks="
        + DownloadManager.getTasks().size();
  }

  private boolean complete() {
    // the test archive answers with an error, so the transfer itself never counts as complete
    return series.size(null) == 3 && DownloadManager.getTasks().isEmpty();
  }

  @Test
  void a_probe_fetches_the_middle_instance_and_the_series_waits_for_the_protocol()
      throws Exception {
    LoadSeries task = probe(DownloadStrategy.PROTOCOL);
    assertTrue(task.isProbe());
    await(() -> held(task));

    assertEquals(List.of(images.get(1)), requests, "one instance, the middle one");
    assertEquals(1, series.size(null));
    assertEquals(Boolean.TRUE, series.getTagValue(LoadSeries.HELD_FOR_PROTOCOL));
    assertTrue(series.getSeriesLoader().isStopped(), "the rest is not asked for");

    // The hanging of the study shows the series
    requests.clear();
    SwingUtilities.invokeAndWait(
        () -> SelectiveDownload.request(model, patient, List.of(seriesUID)));
    await(this::complete);

    assertEquals(Set.of(images.get(0), images.get(2)), new HashSet<>(requests));
    assertNull(series.getTagValue(LoadSeries.HELD_FOR_PROTOCOL));
  }

  @Test
  void a_series_no_protocol_shows_is_downloaded_when_nothing_hangs_the_study() throws Exception {
    LoadSeries task = probe(DownloadStrategy.PROTOCOL);
    await(() -> held(task));
    assertEquals(1, requests.size());

    SwingUtilities.invokeAndWait(() -> SelectiveDownload.requestAll(model, patient));
    await(this::complete);

    assertEquals(3, requests.size());
  }

  @Test
  void the_other_series_follow_once_the_hanging_is_planned_under_protocol_then_rest()
      throws Exception {
    LoadSeries task = probe(DownloadStrategy.PROTOCOL_THEN_REST);
    await(() -> held(task));
    assertEquals(1, requests.size(), "the series waits for the plan, which may keep it back");
    assertEquals(Boolean.TRUE, series.getTagValue(LoadSeries.REST_FOLLOWS));

    // The study is planned and its protocol does not keep the series back
    SwingUtilities.invokeAndWait(() -> SelectiveDownload.releaseRest(model, patient, _ -> false));
    await(this::complete);

    assertEquals(images.get(1), requests.getFirst(), "the probe first");
    assertEquals(3, requests.size(), "then the instances that are not here");
    assertNull(series.getTagValue(LoadSeries.HELD_FOR_PROTOCOL));
    assertNull(series.getTagValue(LoadSeries.REST_FOLLOWS));
  }

  @Test
  void the_other_series_follow_by_themselves_when_nothing_plans_the_study() throws Exception {
    int before = LoadSeries.restFallbackMillis;
    LoadSeries.restFallbackMillis = 200;
    try {
      LoadSeries task = probe(DownloadStrategy.PROTOCOL_THEN_REST);
      await(() -> task.isDone() && complete());

      assertEquals(3, requests.size());
      assertNull(series.getTagValue(LoadSeries.HELD_FOR_PROTOCOL));
    } finally {
      LoadSeries.restFallbackMillis = before;
    }
  }

  @Test
  void a_series_the_protocol_keeps_back_does_not_follow_the_others() throws Exception {
    LoadSeries task = probe(DownloadStrategy.PROTOCOL_THEN_REST);
    await(() -> held(task));

    SelectiveDownload.hold(model, patient, seriesUID::equals);
    SwingUtilities.invokeAndWait(() -> SelectiveDownload.releaseRest(model, patient, _ -> false));
    SwingUtilities.invokeAndWait(() -> {}); // what the release queued has run

    assertEquals(1, requests.size(), "kept back until it is opened");
    assertNull(series.getTagValue(LoadSeries.REST_FOLLOWS));
    assertEquals(Boolean.TRUE, series.getTagValue(LoadSeries.HELD_FOR_PROTOCOL));
  }

  @Test
  void a_series_asked_for_while_it_is_probed_goes_on_when_the_probe_ends() throws Exception {
    gate = new CountDownLatch(1);
    LoadSeries task = probe(DownloadStrategy.PROTOCOL);
    await(() -> requests.size() == 1);
    assertTrue(SelectiveDownload.isProbing(model, patient));

    SwingUtilities.invokeAndWait(
        () -> SelectiveDownload.request(model, patient, List.of(seriesUID)));
    assertEquals(1, requests.size(), "nothing more before the probe ends");
    CountDownLatch open = gate;
    gate = null;
    open.countDown();
    await(() -> task.isDone() && complete());

    assertEquals(3, requests.size());
    assertNull(series.getTagValue(LoadSeries.HELD_FOR_PROTOCOL));
  }

  @Test
  void a_protocol_that_keeps_to_its_series_holds_the_others_until_they_are_opened()
      throws Exception {
    gate = new CountDownLatch(1);
    LoadSeries task = probe(DownloadStrategy.PROTOCOL_THEN_REST);
    await(() -> requests.size() == 1);

    // The protocol of the study does not show the series and wants only the ones it shows
    SelectiveDownload.hold(model, patient, seriesUID::equals);
    CountDownLatch open = gate;
    gate = null;
    open.countDown();
    await(() -> held(task));

    assertEquals(1, requests.size(), "the rest does not follow");
    assertEquals(Boolean.TRUE, series.getTagValue(LoadSeries.HELD_FOR_PROTOCOL));

    // The user opens it: it is downloaded, and a later hanging does not take it back
    SwingUtilities.invokeAndWait(() -> series.getSeriesLoader().resume());
    SelectiveDownload.hold(model, patient, seriesUID::equals);
    await(this::complete);

    assertEquals(3, requests.size());
    assertNull(series.getTagValue(LoadSeries.HELD_FOR_PROTOCOL));
  }

  @Test
  void a_series_whose_probe_brings_nothing_is_not_left_out() throws Exception {
    silent = true;
    LoadSeries task = probe(DownloadStrategy.PROTOCOL);
    await(
        () ->
            task.isDone()
                && requests.size() >= 4
                && series.getSeriesLoader() != null
                && series.getSeriesLoader() != task
                && series.getSeriesLoader().isIncomplete());

    assertEquals(images.get(1), requests.getFirst());
    assertNull(series.getTagValue(LoadSeries.HELD_FOR_PROTOCOL), "unknown, so downloaded");
    assertFalse(series.getSeriesLoader() == task, "the download took the place of the probe");
    assertTrue(series.getSeriesLoader().isIncomplete());
  }

  @Test
  void the_strategies_that_do_not_follow_the_protocol_never_probe() {
    LoadSeries task = new LoadSeries(series, model, null, 2, true, true);
    task.setProbe(DownloadStrategy.ALL);
    assertFalse(task.isProbe());
    task.setProbe(DownloadStrategy.NONE);
    assertFalse(task.isProbe());
    task.setProbe(null);
    assertFalse(task.isProbe());
  }
}
