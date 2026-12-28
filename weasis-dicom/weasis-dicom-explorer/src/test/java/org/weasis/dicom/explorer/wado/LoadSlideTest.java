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

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.SwingUtilities;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;
import org.dcm4che3.util.UIDUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.MediaSeriesGroupNode;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.net.URLParameters;
import org.weasis.core.api.service.UICore;
import org.weasis.core.api.service.WProperties;
import org.weasis.dicom.codec.DicomMediaIO;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.DicomSpecialElement;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.TagD.Level;
import org.weasis.dicom.codec.utils.SeriesInstanceList;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.mf.SopInstance;
import org.weasis.dicom.mf.WadoParameters;

/** A slide of a DICOMweb server is known by its headers, its pixel data is not downloaded. */
@DisplayNameGeneration(ReplaceUnderscores.class)
class LoadSlideTest {

  private final String studyUID = UIDUtils.createUID();
  private final String seriesUID = UIDUtils.createUID();
  private final List<String> levels = List.of(UIDUtils.createUID(), UIDUtils.createUID());
  private final List<String> requests = new CopyOnWriteArrayList<>();
  private final List<MockedStatic<GuiUtils>> uiCores = new ArrayList<>();
  private final ExecutorService executor = Executors.newCachedThreadPool();
  private final DicomModel model = new DicomModel();
  private HttpServer server;
  private DicomSeries series;

  /** The server only knows the instances, not the metadata of the series. */
  private volatile boolean metadataRefused;

  @BeforeAll
  static void loadOpenCV() {
    try {
      System.loadLibrary("opencv_java");
    } catch (UnsatisfiedLinkError e) {
      assumeTrue(false, "OpenCV native library unavailable");
    }
  }

  private void mockUICore() {
    UICore core = mock(UICore.class);
    when(core.getSystemPreferences()).thenReturn(new WProperties());
    MockedStatic<GuiUtils> gui = mockStatic(GuiUtils.class, CALLS_REAL_METHODS);
    gui.when(GuiUtils::getUICore).thenReturn(core);
    uiCores.add(gui);
  }

  private String metadata() {
    List<String> items =
        levels.stream()
            .map(
                uid ->
                    """
                    {"00080016":{"vr":"UI","Value":["%s"]},
                     "00080018":{"vr":"UI","Value":["%s"]},
                     "00080060":{"vr":"CS","Value":["SM"]},
                     "00080008":{"vr":"CS","Value":["ORIGINAL","PRIMARY","VOLUME","NONE"]},
                     "0020000D":{"vr":"UI","Value":["%s"]},
                     "0020000E":{"vr":"UI","Value":["%s"]},
                     "00280008":{"vr":"IS","Value":[100]}}"""
                        .formatted(
                            UID.VLWholeSlideMicroscopyImageStorage, uid, studyUID, seriesUID))
            .toList();
    return "[" + String.join(",", items) + "]";
  }

  @BeforeEach
  void start() throws Exception {
    mockUICore();
    SwingUtilities.invokeAndWait(this::mockUICore);
    server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    server.setExecutor(executor);
    server.createContext(
        "/",
        exchange -> {
          String path = exchange.getRequestURI().getPath();
          requests.add(path.substring(path.indexOf(seriesUID) + seriesUID.length()));
          try (exchange) {
            if (path.endsWith(seriesUID + "/metadata") && !metadataRefused) {
              byte[] body = metadata().getBytes(StandardCharsets.UTF_8);
              exchange.sendResponseHeaders(200, body.length);
              exchange.getResponseBody().write(body);
            } else {
              exchange.sendResponseHeaders(404, -1);
            }
          }
        });
    server.start();
  }

  @AfterEach
  void stop() throws Exception {
    server.stop(0);
    executor.shutdownNow();
    DownloadManager.getTasks().clear();
    uiCores.getFirst().close();
    SwingUtilities.invokeAndWait(uiCores.getLast()::close);
  }

  private LoadSeries slide(String modality) {
    MediaSeriesGroup patient =
        new MediaSeriesGroupNode(TagW.PatientPseudoUID, "P1", DicomModel.patient.tagView());
    patient.setTag(TagD.get(Tag.PatientID), "P1");
    MediaSeriesGroup study =
        new MediaSeriesGroupNode(TagD.getUID(Level.STUDY), studyUID, DicomModel.study.tagView());
    study.setTag(TagD.get(Tag.StudyInstanceUID), studyUID);
    series = new DicomSeries(seriesUID);
    series.setTag(TagD.get(Tag.SeriesInstanceUID), seriesUID);
    series.setTag(TagD.get(Tag.Modality), modality);
    String base = "http://localhost:" + server.getAddress().getPort() + "/rs";
    series.setTag(
        TagW.WadoParameters, new WadoParameters("arc", base, false, null, null, null, true));
    SeriesInstanceList instances = new SeriesInstanceList();
    for (String uid : levels) {
      SopInstance sop = new SopInstance(uid, instances.size() + 1);
      sop.setDirectDownloadFile(
          "/studies/" + studyUID + "/series/" + seriesUID + "/instances/" + uid);
      instances.addSopInstance(sop);
    }
    series.setTag(TagW.WadoInstanceReferenceList, instances);
    model.addHierarchyNode(MediaSeriesGroupNode.rootNode, patient);
    model.addHierarchyNode(patient, study);
    model.addHierarchyNode(study, series);
    return new LoadSeries(series, model, null, 2, true, true);
  }

  private void load(String modality) {
    LoadSeries task = slide(modality);
    new SeriesDownloadManager(
            task,
            model,
            series,
            task.getProgressBar(),
            new URLParameters(Map.of()),
            null,
            true,
            2,
            new AtomicInteger(),
            new AtomicBoolean())
        .startDownload();
  }

  private List<?> elements() {
    return series.getTagValue(TagW.DicomSpecialElementList) instanceof List<?> list
        ? list
        : List.of();
  }

  @Test
  void one_request_gives_the_whole_slide() {
    load("SM");
    assertAll(
        () -> assertEquals(List.of("/metadata"), requests),
        () -> assertTrue(series.isWholeSlide()),
        () -> assertEquals(2, elements().size()),
        () -> assertEquals(2, StreamedSeries.instancesOnServer(series)),
        () ->
            assertTrue(
                elements().stream()
                    .allMatch(
                        e ->
                            e instanceof DicomSpecialElement element
                                && element.getMediaReader() instanceof DicomMediaIO io
                                && io.isHeaderOnly())),
        () -> {
          StreamedSeries streamed = (StreamedSeries) series.getTagValue(StreamedSeries.TAG);
          assertNotNull(streamed);
          assertTrue(
              streamed.seriesUrl().endsWith("/rs/studies/" + studyUID + "/series/" + seriesUID));
        });
  }

  @Test
  void a_slide_whose_headers_are_refused_is_downloaded() {
    metadataRefused = true;
    load("SM");
    assertAll(
        () -> assertNull(series.getTagValue(StreamedSeries.TAG)),
        () ->
            assertTrue(requests.containsAll(levels.stream().map(u -> "/instances/" + u).toList())));
  }

  @Test
  void the_other_series_are_downloaded() {
    load("CT");
    assertAll(
        () -> assertFalse(requests.contains("/metadata")),
        () -> assertEquals(0, StreamedSeries.instancesOnServer(series)),
        () -> assertNull(series.getTagValue(StreamedSeries.TAG)));
  }
}
