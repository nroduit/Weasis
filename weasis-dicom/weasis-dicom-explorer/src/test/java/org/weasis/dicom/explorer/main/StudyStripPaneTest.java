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
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.awt.Component;
import java.awt.Container;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.dcm4che3.data.Tag;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.MediaSeriesGroupNode;
import org.weasis.core.api.media.data.TagW;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.TagD.Level;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.main.StudyStripPane.Interval;
import org.weasis.dicom.explorer.main.StudyStripPane.StudyButton;

@DisplayNameGeneration(ReplaceUnderscores.class)
class StudyStripPaneTest {

  private static final LocalDate START = LocalDate.of(2020, 1, 15);

  @Test
  void interval_takes_the_most_telling_unit() {
    assertAll(
        () -> assertEquals(new Interval(0, 0, 'd'), Interval.between(START, START)),
        () -> assertEquals(new Interval(44, 44, 'd'), Interval.between(START, START.plusDays(44))),
        () -> assertEquals('m', Interval.between(START, START.plusDays(45)).unit()),
        () -> assertEquals(23, Interval.between(START, START.plusMonths(23)).count()),
        () -> assertEquals(new Interval(731, 2, 'y'), Interval.between(START, START.plusYears(2))),
        () -> assertEquals(9, Interval.between(START, START.plusYears(9).plusMonths(11)).count()));
  }

  @Test
  void gap_grows_with_time_on_a_compressed_scale() {
    int sameDay = StudyStripPane.gapForDays(0);
    int week = StudyStripPane.gapForDays(7);
    int month = StudyStripPane.gapForDays(30);
    int year = StudyStripPane.gapForDays(365);
    int decade = StudyStripPane.gapForDays(3650);
    assertAll(
        () -> assertEquals(6, sameDay),
        () -> assertTrue(sameDay < week && week < month && month < year && year < decade),
        // ten times the time is far less than ten times the room
        () -> assertTrue(decade < 2 * year),
        () -> assertEquals(6, StudyStripPane.gapForDays(-3)));
  }

  @Test
  void the_cards_come_closer_only_when_that_avoids_to_scroll() {
    assertAll(
        () -> assertEquals(1, StudyStripPane.squeeze(120, 60, 100), "everything fits"),
        () -> assertEquals(0.5, StudyStripPane.squeeze(80, 60, 100)),
        () -> assertEquals(0, StudyStripPane.squeeze(60, 60, 100)),
        () -> assertEquals(1, StudyStripPane.squeeze(59, 60, 100), "it scrolls anyway"));
  }

  @Test
  void a_year_is_drawn_whole_and_only_once() {
    assertAll(
        () -> assertTrue(StudyStripPane.isInside(126, 40, 100, 400, 6, true)),
        () -> assertFalse(StudyStripPane.isInside(125, 40, 100, 400, 6, true), "pinned instead"),
        () -> assertTrue(StudyStripPane.isInside(380, 40, 100, 400, 6, true)),
        () -> assertFalse(StudyStripPane.isInside(381, 40, 100, 400, 6, true), "cut at the end"),
        () -> assertFalse(StudyStripPane.isInside(375, 40, 100, 400, 6, false), "right to left"));
  }

  @Test
  void the_filter_dims_the_studies_without_a_match_whichever_is_selected() {
    DicomModel model = new DicomModel();
    MediaSeriesGroup patient =
        new MediaSeriesGroupNode(TagW.PatientPseudoUID, "P1", DicomModel.patient.tagView());
    model.addHierarchyNode(MediaSeriesGroupNode.rootNode, patient);
    MediaSeriesGroup ct = study(model, patient, "1", "CT", "MR");
    MediaSeriesGroup mr = study(model, patient, "2", "MR");
    SeriesFilter filter = new SeriesFilter();
    DicomExplorer explorer = mock(DicomExplorer.class);
    when(explorer.getDataExplorerModel()).thenReturn(model);
    when(explorer.getSelectedPatient()).thenReturn((MediaSeriesGroupNode) patient);
    when(explorer.getSeriesFilter()).thenReturn(filter);
    StudyStripPane strip = new StudyStripPane(explorer);

    strip.refresh();
    List<StudyButton> cards = cards(strip);
    assertAll(
        () -> assertEquals(2, cards.size()),
        () -> assertTrue(cards.stream().noneMatch(StudyButton::isDimmed)),
        () -> assertTrue(cards.getFirst().getText().contains("CT MR · 2"), "no fraction"));

    filter.setModalities(List.of("CT"));
    filter.setStudies(List.of(mr));
    strip.refresh();
    List<StudyButton> filtered = cards(strip);
    assertAll(
        () -> assertFalse(filtered.getFirst().isDimmed(), "matches, though not selected"),
        () -> assertTrue(filtered.getFirst().getText().contains("CT · 1/2")),
        () -> assertTrue(filtered.getLast().isDimmed()),
        () -> assertTrue(filtered.getLast().isSelected()),
        () -> assertTrue(filtered.getLast().getText().contains("MR · 1"), "its usual text"),
        () ->
            assertTrue(
                filtered.getLast().getToolTipText().contains("No series matches the filter")));

    filter.clear();
    filter.setStudies(List.of(ct));
    strip.refresh();
    assertTrue(cards(strip).stream().noneMatch(StudyButton::isDimmed), "a selection dims nothing");
  }

  /** Undated: sorting by date reads the preferences of the application. */
  private static MediaSeriesGroup study(
      DicomModel model, MediaSeriesGroup patient, String uid, String... kinds) {
    MediaSeriesGroup study =
        new MediaSeriesGroupNode(TagD.getUID(Level.STUDY), uid, DicomModel.study.tagView());
    model.addHierarchyNode(patient, study);
    for (String modality : kinds) {
      DicomSeries series = new DicomSeries(uid + "." + modality);
      series.setTag(TagD.get(Tag.SeriesInstanceUID), uid + "." + modality);
      series.setTag(TagD.get(Tag.Modality), modality);
      model.addHierarchyNode(study, series);
    }
    return study;
  }

  private static List<StudyButton> cards(Container parent) {
    List<StudyButton> list = new ArrayList<>();
    for (Component c : parent.getComponents()) {
      if (c instanceof StudyButton button) {
        list.add(button);
      } else if (c instanceof Container container) {
        list.addAll(cards(container));
      }
    }
    return list;
  }
}
