/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.main;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.beans.PropertyChangeEvent;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import javax.swing.SwingUtilities;
import org.dcm4che3.data.Tag;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.explorer.ObservableEvent;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.MediaSeriesGroupNode;
import org.weasis.core.api.media.data.TagW;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.TagD.Level;
import org.weasis.dicom.explorer.DicomModel;

@DisplayNameGeneration(ReplaceUnderscores.class)
class SeriesRegistryTest {

  /** The removals of the model without the transfers to stop, which need the application. */
  private static final class OfflineModel extends DicomModel {
    @Override
    public void removeSeries(MediaSeriesGroup series) {
      remove(getParent(series, DicomModel.study), series);
    }

    @Override
    public void removeStudy(MediaSeriesGroup study) {
      remove(getParent(study, DicomModel.patient), study);
    }

    @Override
    public void removePatient(MediaSeriesGroup patient) {
      remove(MediaSeriesGroupNode.rootNode, patient);
    }

    private void remove(MediaSeriesGroup parent, MediaSeriesGroup group) {
      firePropertyChange(
          new ObservableEvent(ObservableEvent.BasicAction.REMOVE, this, null, group));
      removeHierarchyNode(parent, group);
    }
  }

  private final DicomModel model = new OfflineModel();
  private final List<MediaSeriesGroup> removedPatients = new ArrayList<>();
  private final SeriesRegistry registry = new SeriesRegistry(model, removedPatients::add);

  /** The registry follows the remove events of the model as the explorer does. */
  private void followRemovals() {
    model.addPropertyChangeListener(this::onEvent);
  }

  private void onEvent(PropertyChangeEvent evt) {
    if (evt instanceof ObservableEvent event
        && event.getActionCommand() == ObservableEvent.BasicAction.REMOVE
        && event.getNewValue() instanceof MediaSeriesGroup group) {
      if (group.getTagID().equals(DicomModel.patient.tagElement())) {
        registry.removePatient(group);
      } else if (group.getTagID().equals(DicomModel.study.tagElement())) {
        registry.removeStudy(group);
      } else {
        registry.removeSeries(group);
      }
    }
  }

  private MediaSeriesGroup patient(String id) {
    MediaSeriesGroup patient =
        new MediaSeriesGroupNode(TagW.PatientPseudoUID, id, DicomModel.patient.tagView());
    model.addHierarchyNode(MediaSeriesGroupNode.rootNode, patient);
    return patient;
  }

  private MediaSeriesGroup study(MediaSeriesGroup patient, String uid, int day) {
    MediaSeriesGroup study =
        new MediaSeriesGroupNode(TagD.getUID(Level.STUDY), uid, DicomModel.study.tagView());
    study.setTag(TagD.get(Tag.StudyDate), LocalDateTime.of(2026, 1, day, 0, 0).toLocalDate());
    model.addHierarchyNode(patient, study);
    return study;
  }

  private DicomSeries series(MediaSeriesGroup study, String uid, int number) {
    DicomSeries series = new DicomSeries(uid);
    series.setTag(TagD.get(Tag.SeriesInstanceUID), uid);
    series.setTag(TagD.get(Tag.Modality), "CT");
    series.setTag(TagD.get(Tag.SeriesNumber), number);
    model.addHierarchyNode(study, series);
    return series;
  }

  @Test
  void lists_the_series_in_the_order_of_their_number_whenever_they_came() {
    MediaSeriesGroup study = study(patient("P"), "1.1", 1);
    DicomSeries third = series(study, "1.1.3", 3);
    DicomSeries first = series(study, "1.1.1", 1);

    boolean newStudy = registry.add(third);
    boolean again = registry.add(first);
    registry.add(first);
    assertAll(
        () -> assertTrue(newStudy),
        () -> assertFalse(again),
        () -> assertEquals(List.of(first, third), registry.seriesOf(study)));

    // The number read with the first image moves the series
    first.setTag(TagD.get(Tag.SeriesNumber), 9);
    assertEquals(List.of(third, first), registry.seriesOf(study));
  }

  @Test
  void a_series_outside_the_model_is_not_listed() {
    assertFalse(registry.add(new DicomSeries("9.9")));
    assertAll(
        () -> assertEquals(List.of(), registry.studiesOf(null)),
        () -> assertEquals(List.of(), registry.seriesOf(null)),
        () -> assertFalse(registry.containsStudy(null)),
        () -> assertFalse(registry.containsSeries(null, null)));
  }

  @Test
  void a_series_is_found_under_its_own_patient_only() {
    MediaSeriesGroup patient = patient("P");
    MediaSeriesGroup other = patient("Q");
    DicomSeries series = series(study(patient, "1.1", 1), "1.1.1", 1);
    assertFalse(registry.containsSeries(patient, series));
    registry.add(series);
    assertAll(
        () -> assertTrue(registry.containsSeries(patient, series)),
        () -> assertFalse(registry.containsSeries(other, series)));
  }

  @Test
  void removing_the_last_series_removes_the_study_then_the_patient() throws Exception {
    MediaSeriesGroup patient = patient("P");
    MediaSeriesGroup kept = study(patient, "1.1", 1);
    MediaSeriesGroup study = study(patient, "1.2", 2);
    DicomSeries keptSeries = series(kept, "1.1.1", 1);
    DicomSeries a = series(study, "1.2.1", 1);
    DicomSeries b = series(study, "1.2.2", 2);
    List.of(keptSeries, a, b).forEach(registry::add);
    followRemovals();

    SwingUtilities.invokeAndWait(() -> model.removeSeries(a));
    assertAll(
        () -> assertEquals(List.of(b), registry.seriesOf(study)),
        () -> assertEquals(2, model.getChildren(patient).size()));

    SwingUtilities.invokeAndWait(() -> model.removeSeries(b));
    assertAll(
        () -> assertFalse(registry.containsStudy(study)),
        () -> assertEquals(List.of(kept), registry.studiesOf(patient)),
        () -> assertEquals(List.of(kept), List.copyOf(model.getChildren(patient))),
        () -> assertEquals(List.of(), removedPatients));

    SwingUtilities.invokeAndWait(() -> model.removeSeries(keptSeries));
    assertAll(
        () -> assertEquals(List.of(patient), removedPatients),
        () -> assertEquals(List.of(), registry.studiesOf(patient)),
        () -> assertTrue(model.getChildren(MediaSeriesGroupNode.rootNode).isEmpty()));
  }

  /**
   * A loader thread removes and merges: its event is handled on the event thread once the node has
   * already left the model, so the registry cannot ask the model where the node was.
   */
  @Test
  void a_removal_made_by_a_loader_thread_leaves_no_ghost_in_the_list() throws Exception {
    MediaSeriesGroup patient = patient("P");
    MediaSeriesGroup announced = study(patient, "1.1", 1);
    // under another patient: two studies of one patient are sorted by a setting of the application
    MediaSeriesGroup other = study(patient("Q"), "1.3", 3);
    DicomSeries a = series(announced, "1.1.1", 1);
    DicomSeries b = series(other, "1.3.1", 1);
    DicomSeries c = series(other, "1.3.2", 2);
    List.of(a, b, c).forEach(registry::add);
    followRemovals();

    // the objects carry another Study Instance UID than the one the manifest announced
    Thread merge = new Thread(() -> model.mergeStudyUID("1.1", "1.2"));
    merge.start();
    merge.join();
    SwingUtilities.invokeAndWait(() -> registry.add(a)); // the ADD event of the moved series
    MediaSeriesGroup corrected = model.getStudyNode("1.2");
    assertAll(
        () -> assertEquals(List.of(corrected), registry.studiesOf(patient)),
        () -> assertEquals(List.of(a), registry.seriesOf(corrected)),
        () -> assertEquals(List.of(), registry.seriesOf(announced)),
        () -> assertEquals(List.of(), removedPatients));

    Thread removal = new Thread(() -> model.removeSeries(c));
    removal.start();
    removal.join();
    SwingUtilities.invokeAndWait(() -> {});
    assertEquals(List.of(b), registry.seriesOf(other));
  }

  @Test
  void a_transfer_without_image_leaves_the_list_before_the_model() {
    MediaSeriesGroup study = study(patient("P"), "1.1", 1);
    DicomSeries full = series(study, "1.1.1", 1);
    DicomSeries empty = series(study, "1.1.2", 2);
    registry.add(full);
    registry.add(empty);
    registry.removeSeries(empty); // the event alone: the model still holds the series
    assertAll(
        () -> assertEquals(List.of(full), registry.seriesOf(study)),
        () -> assertEquals(2, model.getChildren(study).size()));
  }

  @Test
  void the_interval_covers_the_shown_series_in_either_direction() {
    DicomSeries a = new DicomSeries("a");
    DicomSeries b = new DicomSeries("b");
    DicomSeries c = new DicomSeries("c");
    DicomSeries hidden = new DicomSeries("d");
    List<DicomSeries> shown = List.of(a, b, c);
    assertAll(
        () -> assertEquals(shown, SeriesSelectionModel.interval(shown, a, c)),
        () -> assertEquals(List.of(b, c), SeriesSelectionModel.interval(shown, c, b)),
        () -> assertEquals(List.of(b), SeriesSelectionModel.interval(shown, b, b)),
        () -> assertEquals(List.of(c), SeriesSelectionModel.interval(shown, hidden, c)),
        () -> assertEquals(List.of(), SeriesSelectionModel.interval(shown, hidden, hidden)));
  }

  @Test
  void a_hint_lives_as_long_as_its_study_is_listed() {
    MediaSeriesGroup study = study(patient("P"), "1.1", 1);
    DicomSeries series = series(study, "1.1.1", 1);
    int[] changes = new int[1];
    StudyHints hints = new StudyHints(model, registry::containsStudy, () -> changes[0]++);

    hints.set(study, "Chest CT");
    assertNull(hints.get(study)); // came back after the study was gone

    registry.add(series);
    hints.set(study, "Chest CT");
    hints.set(study, "Chest CT");
    assertAll(() -> assertEquals("Chest CT", hints.get(study)), () -> assertEquals(1, changes[0]));

    registry.removeStudy(study);
    hints.prune();
    assertNull(hints.get(study));
  }
}
