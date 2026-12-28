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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.dcm4che3.data.Tag;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.event.Event;
import org.weasis.core.api.event.EventBus;
import org.weasis.core.api.event.EventFilter;
import org.weasis.core.api.event.Subscription;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.MediaSeriesGroupNode;
import org.weasis.core.api.media.data.TagW;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.TagD.Level;

/** The opened and closed studies derived from what the viewers show; the audit trail reads them. */
class DicomEventBridgeTest {

  private static final String STUDY = "1.2.3";
  private static final String SERIES = "1.2.3.1";
  private static final String OTHER_STUDY = "1.2.4";
  private static final String OTHER_SERIES = "1.2.4.1";

  private final EventBus bus = new EventBus();
  private final DicomModel model = new DicomModel();
  private final BlockingQueue<Event> events = new LinkedBlockingQueue<>();

  DicomEventBridgeTest() {
    MediaSeriesGroup patient =
        new MediaSeriesGroupNode(
            TagD.getUID(Level.PATIENT), "P1", DicomModel.patient.tagView()); // NON-NLS
    patient.setTag(TagD.get(Tag.PatientID), "P1");
    patient.setTag(TagD.get(Tag.PatientName), "Doe^Jane");
    model.addHierarchyNode(MediaSeriesGroupNode.rootNode, patient);
    addSeries(patient, STUDY, SERIES);
    addSeries(patient, OTHER_STUDY, OTHER_SERIES);
    new DicomEventBridge(model, bus);
    bus.subscribe(
        EventFilter.parse("dicom:study.opened,dicom:study.closed"),
        Subscription.Delivery.ASYNC,
        events::add);
  }

  private void addSeries(MediaSeriesGroup patient, String studyUid, String seriesUid) {
    MediaSeriesGroup study =
        new MediaSeriesGroupNode(TagD.getUID(Level.STUDY), studyUid, DicomModel.study.tagView());
    study.setTag(TagD.get(Tag.StudyInstanceUID), studyUid);
    model.addHierarchyNode(patient, study);
    DicomSeries series = new DicomSeries(seriesUid);
    series.setTag(TagD.get(Tag.SeriesInstanceUID), seriesUid);
    series.setTag(TagW.SubseriesInstanceUID, seriesUid);
    model.addHierarchyNode(study, series);
  }

  @Test
  void aViewWithoutAnImagePaneOpensAndClosesItsStudy() throws Exception {
    show("ecg", null, SERIES);
    Event opened = next();
    bus.publish(Event.of("workspace:view.closed").put("view", "ecg"));
    Event closed = next();

    assertAll(
        () -> assertEvent("dicom:study.opened", STUDY, opened),
        () -> assertEquals("ecg", opened.get("view")),
        () -> assertEquals("P1", opened.get("patientID")),
        () -> assertEquals("Doe^Jane", opened.get("patientName")),
        () ->
            assertEquals(
                Set.of("patientID", "patientName"),
                opened.identity().keySet(),
                "both pass the mask of a remote subscriber"),
        () -> assertEvent("dicom:study.closed", STUDY, closed));
  }

  @Test
  void theGeneratedPlanesOfAnMprKeepItsStudyOpen() throws Exception {
    show("mpr", 1, SERIES);
    show("mpr", 1, "2.25.1");
    show("mpr", 2, "2.25.2");
    show("other", 1, OTHER_SERIES);

    Event first = next();
    Event second = next();
    assertAll(
        () -> assertEvent("dicom:study.opened", STUDY, first),
        () -> assertEvent("dicom:study.opened", OTHER_STUDY, second));
  }

  @Test
  void anEmptiedPaneClosesItsStudySoTheNextOpeningIsAnnouncedAgain() throws Exception {
    show("sr", null, SERIES);
    show("sr", null, null);
    show("sr", null, SERIES);

    Event first = next();
    Event second = next();
    Event third = next();
    assertAll(
        () -> assertEvent("dicom:study.opened", STUDY, first),
        () -> assertEvent("dicom:study.closed", STUDY, second),
        () -> assertEvent("dicom:study.opened", STUDY, third));
  }

  @Test
  void eachDocumentHandedToTheSystemIsAnOpening() throws Exception {
    MediaSeriesGroup series = model.getSeriesNode(SERIES);
    DicomEventBridge.openedExternally(bus, model, series, "system-app");
    DicomEventBridge.openedExternally(bus, model, series, "system-app");

    Event first = next();
    Event second = next();
    assertAll(
        () -> assertEvent("dicom:study.opened", STUDY, first),
        () -> assertEquals("system-app", first.get("view")),
        () -> assertEquals("P1", first.get("patientID")),
        () -> assertEquals(SERIES, first.get("series")),
        () -> assertEvent("dicom:study.opened", STUDY, second),
        () -> assertNull(events.poll(), "nothing tells when it is closed"));
  }

  private void show(String view, Integer pane, String series) {
    Event.Builder event = Event.of("view2d:series.changed").put("view", view);
    if (pane != null) {
      event.put("pane", pane);
    }
    bus.publish(event.put("series", series));
  }

  private Event next() throws InterruptedException {
    Event event = events.poll(5, TimeUnit.SECONDS);
    assertNotNull(event, "an event was expected");
    return event;
  }

  private static void assertEvent(String name, String study, Event event) {
    assertEquals(name, event.name());
    assertEquals(study, event.get("studyInstanceUID"));
  }
}
