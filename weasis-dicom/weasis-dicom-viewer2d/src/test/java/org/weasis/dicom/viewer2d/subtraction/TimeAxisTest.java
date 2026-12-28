/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.viewer2d.subtraction;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalTime;
import java.util.List;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.VR;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.TimeAxis;
import org.weasis.dicom.codec.TimeAxis.Grouping;
import org.weasis.dicom.codec.TimeAxis.Kind;
import org.weasis.dicom.codec.TimeAxis.Origin;
import org.weasis.dicom.codec.TimeAxis.Phase;
import org.weasis.dicom.viewer2d.subtraction.SubtractionCompatibility.Pairing;

@DisplayNameGeneration(ReplaceUnderscores.class)
class TimeAxisTest {

  private static final String UID = "1.2.3.20"; // NON-NLS

  @Test
  void a_series_without_temporal_marks_is_one_phase_of_itself() {
    DicomSeries series = SyntheticSeries.mr(UID, 4, 0);
    List<Phase> phases = TimeAxis.phases(series);
    assertAll(
        () -> assertEquals(1, phases.size()),
        () -> assertEquals(4, phases.getFirst().count()),
        () -> assertSame(series, phases.getFirst().series()),
        () -> assertFalse(TimeAxis.isDynamic(series)),
        () -> assertSame(series, TimeAxis.operand(series, null)));
  }

  @Test
  void the_temporal_position_identifier_splits_the_phases_in_its_order() {
    Attributes[] images = new Attributes[6];
    for (int i = 0; i < 6; i++) {
      images[i] = SyntheticSeries.slice(UID, "MR", i + 1, 2.0 * (i % 3), 1.0, 256, null); // NON-NLS
      images[i].setInt(Tag.TemporalPositionIdentifier, VR.IS, i < 3 ? 2 : 1);
    }
    DicomSeries series = SyntheticSeries.series(images);
    List<Phase> phases = TimeAxis.phases(series);
    assertAll(
        () -> assertEquals(2, phases.size()),
        () -> assertEquals(3, phases.get(0).count()),
        () -> assertEquals(4, instance(phases.get(0), 0)),
        () -> assertEquals(1, instance(phases.get(1), 0)),
        () -> assertTrue(TimeAxis.isDynamic(series)));
  }

  @Test
  void the_temporal_position_index_of_enhanced_frames_comes_first() {
    Attributes[] images = new Attributes[4];
    for (int i = 0; i < 4; i++) {
      images[i] = SyntheticSeries.slice(UID, "MR", i + 1, 2.0 * (i % 2), 1.0, 256, null); // NON-NLS
      images[i].setInt(Tag.TemporalPositionIndex, VR.UL, i < 2 ? 1 : 2);
      // A stale identifier that would group every frame together is not what counts
      images[i].setInt(Tag.TemporalPositionIdentifier, VR.IS, 1);
    }
    List<Phase> phases = TimeAxis.phases(SyntheticSeries.series(images));
    assertAll(
        () -> assertEquals(2, phases.size()),
        () -> assertEquals(1, instance(phases.get(0), 0)),
        () -> assertEquals(3, instance(phases.get(1), 0)));
  }

  @Test
  void repeated_positions_give_one_phase_per_acquisition_ordered_by_time() {
    Attributes[] images = new Attributes[6];
    for (int i = 0; i < 6; i++) {
      images[i] = SyntheticSeries.slice(UID, "MR", i + 1, 2.0 * (i % 3), 1.0, 256, null); // NON-NLS
      // The later acquisition comes first in the series: the time orders the phases
      images[i].setString(Tag.AcquisitionTime, VR.TM, i < 3 ? "120500" : "120000"); // NON-NLS
    }
    DicomSeries series = SyntheticSeries.series(images);
    List<Phase> phases = TimeAxis.phases(series);
    assertAll(
        () -> assertEquals(2, phases.size()),
        () -> assertEquals(LocalTime.of(12, 0), phases.get(0).time()),
        () -> assertEquals(4, instance(phases.get(0), 0)),
        () -> assertEquals(LocalTime.of(12, 5), phases.get(1).time()),
        () -> assertEquals(1, instance(phases.get(1), 0)));
  }

  @Test
  void positions_acquired_an_uneven_number_of_times_are_not_phases() {
    Attributes[] images = new Attributes[5];
    for (int i = 0; i < 5; i++) {
      images[i] = SyntheticSeries.slice(UID, "MR", i + 1, 2.0 * (i % 3), 1.0, 256, null); // NON-NLS
    }
    assertEquals(1, TimeAxis.phases(SyntheticSeries.series(images)).size());
  }

  @Test
  void a_phase_is_a_series_that_pairs_with_another_phase_and_remembers_its_parent() {
    Attributes[] images = new Attributes[6];
    for (int i = 0; i < 6; i++) {
      images[i] = SyntheticSeries.slice(UID, "MR", i + 1, 2.0 * (i % 3), 1.0, 256, null); // NON-NLS
      images[i].setInt(Tag.TemporalPositionIdentifier, VR.IS, i < 3 ? 1 : 2);
    }
    DicomSeries series = SyntheticSeries.series(images);
    series.setTag(TagD.get(Tag.SeriesDescription), "DCE"); // NON-NLS
    TimeAxis.phases(series);
    var first = TimeAxis.operand(series, 1);
    var second = TimeAxis.operand(series, 2);
    assertAll(
        () -> assertInstanceOf(Pairing.class, SubtractionCompatibility.pair(second, first)),
        () -> assertEquals(UID, SubtractionCommands.uidOf(first)),
        () -> assertEquals("DCE p2", TagD.getTagValue(second, Tag.SeriesDescription, String.class)),
        () -> assertSame(series, TimeAxis.phaseOf(second).orElseThrow().parent()),
        () -> assertEquals(2, TimeAxis.phaseOf(second).orElseThrow().index()),
        () -> assertTrue(TimeAxis.phaseOf(series).isEmpty()),
        () -> assertSame(second, TimeAxis.operand(series, 2)));
  }

  /** {@code phases} acquisitions of {@code slices} slices, the times given per phase. */
  private static Attributes[] dynamic(int phases, int slices, String... times) {
    Attributes[] images = new Attributes[phases * slices];
    for (int p = 0; p < phases; p++) {
      for (int z = 0; z < slices; z++) {
        int i = p * slices + z;
        images[i] = SyntheticSeries.slice(UID, "MR", i + 1, 2.0 * z, 1.0, 256, null); // NON-NLS
        if (times.length > p) {
          images[i].setString(Tag.AcquisitionTime, VR.TM, times[p]);
        }
      }
    }
    return images;
  }

  @Test
  void phases_of_several_slices_at_the_same_positions_are_navigated_along_time() {
    TimeAxis axis =
        TimeAxis.of(
            SyntheticSeries.series(dynamic(3, 4, "120000", "120010.5", "120030"))); // NON-NLS
    assertAll(
        () -> assertTrue(axis.isNavigable()),
        () -> assertNull(axis.plainReason()),
        () -> assertEquals(Grouping.REPEATED_POSITIONS, axis.grouping()),
        () -> assertEquals(Kind.TIME, axis.kind()),
        () -> assertEquals(Origin.FIRST_PHASE, axis.origin()),
        () -> assertArrayEquals(new double[] {0, 10.5, 30}, axis.offsets(), 1e-9),
        () -> assertArrayEquals(new double[] {10500, 19500, 15000}, axis.durations(), 1e-6),
        () -> assertEquals("0 s", axis.label(1)), // NON-NLS
        () -> assertEquals("+10.5 s", axis.label(2)), // NON-NLS
        () -> assertEquals(2, axis.phaseOf(axis.phase(2).images().get(3))),
        () -> assertNotNull(axis.provenance()));
  }

  @Test
  void the_injection_time_is_the_zero_of_the_axis_when_the_object_gives_it() {
    Attributes[] images = dynamic(3, 2, "120000", "120020", "120040"); // NON-NLS
    for (Attributes image : images) {
      image.setString(Tag.ContrastBolusStartTime, VR.TM, "120015"); // NON-NLS
    }
    TimeAxis axis = TimeAxis.of(SyntheticSeries.series(images));
    assertAll(
        () -> assertEquals(Origin.INJECTION, axis.origin()),
        () -> assertArrayEquals(new double[] {-15, 5, 25}, axis.offsets(), 1e-9),
        () -> assertEquals("-15 s", axis.label(1))); // NON-NLS
  }

  @Test
  void the_frame_reference_time_comes_before_the_time_of_day() {
    Attributes[] images = dynamic(2, 2, "120000", "120100"); // NON-NLS
    for (int i = 0; i < images.length; i++) {
      images[i].setDouble(Tag.FrameReferenceTime, VR.DS, i < 2 ? 5000 : 20000);
    }
    TimeAxis axis = TimeAxis.of(SyntheticSeries.series(images));
    assertAll(
        () -> assertEquals(Origin.ACQUISITION_START, axis.origin()),
        () -> assertArrayEquals(new double[] {5, 20}, axis.offsets(), 1e-9));
  }

  @Test
  void a_series_without_times_is_shown_by_phase_index() {
    TimeAxis axis = TimeAxis.of(SyntheticSeries.series(dynamic(3, 2)));
    assertAll(
        () -> assertTrue(axis.isNavigable()),
        () -> assertEquals(Kind.INDEX, axis.kind()),
        () -> assertFalse(axis.hasTimes()),
        () -> assertNull(axis.durations()),
        () -> assertEquals("", axis.label(2)),
        () -> assertArrayEquals(new double[] {1, 2, 3}, axis.offsets(), 1e-9));
  }

  @Test
  void trigger_times_of_a_gated_series_are_a_cardiac_axis() {
    Attributes[] images = new Attributes[6];
    for (int i = 0; i < 6; i++) {
      images[i] = SyntheticSeries.slice(UID, "MR", i + 1, 2.0 * (i % 2), 1.0, 256, null); // NON-NLS
      images[i].setDouble(Tag.TriggerTime, VR.DS, 100.0 * (i / 2));
    }
    TimeAxis axis = TimeAxis.of(SyntheticSeries.series(images));
    assertAll(
        () -> assertEquals(Grouping.TRIGGER_TIME, axis.grouping()),
        () -> assertEquals(Kind.CARDIAC, axis.kind()),
        () -> assertEquals(Origin.R_WAVE, axis.origin()),
        () -> assertEquals("200 ms", axis.label(3)), // NON-NLS
        () -> assertArrayEquals(new double[] {100, 100, 100}, axis.durations(), 1e-9));
  }

  @Test
  void phases_that_differ_in_positions_stay_a_plain_stack_and_say_why() {
    Attributes[] images = new Attributes[6];
    for (int i = 0; i < 6; i++) {
      // the second phase is shifted by one millimeter
      double z = 2.0 * (i % 3) + (i < 3 ? 0 : 1);
      images[i] = SyntheticSeries.slice(UID, "MR", i + 1, z, 1.0, 256, null); // NON-NLS
      images[i].setInt(Tag.TemporalPositionIdentifier, VR.IS, i < 3 ? 1 : 2);
    }
    TimeAxis axis = TimeAxis.of(SyntheticSeries.series(images));
    assertAll(
        () -> assertEquals(2, axis.size()),
        () -> assertFalse(axis.isNavigable()),
        () -> assertTrue(axis.plainReason().contains("slice positions")));
  }

  @Test
  void one_image_per_phase_stays_a_plain_stack() {
    Attributes[] images = new Attributes[4];
    for (int i = 0; i < 4; i++) {
      images[i] = SyntheticSeries.slice(UID, "MR", i + 1, 0, 1.0, 256, null); // NON-NLS
      images[i].setString(Tag.AcquisitionTime, VR.TM, "12000" + i); // NON-NLS
    }
    TimeAxis axis = TimeAxis.of(SyntheticSeries.series(images));
    assertAll(
        () -> assertEquals(4, axis.size()),
        () -> assertFalse(axis.isNavigable()),
        () -> assertTrue(axis.hasTimes()),
        () -> assertArrayEquals(new double[] {0, 1, 2, 3}, axis.offsets(), 1e-9));
  }

  @Test
  void series_stored_one_per_phase_are_read_as_one_dynamic_group_in_time_order() {
    DicomSeries late = SyntheticSeries.mr("1.2.3.31", 3, 0); // NON-NLS
    DicomSeries early = SyntheticSeries.mr("1.2.3.30", 3, 0); // NON-NLS
    late.getMedias(null, null)
        .forEach(i -> i.setTag(TagD.get(Tag.AcquisitionTime), LocalTime.of(12, 1)));
    early
        .getMedias(null, null)
        .forEach(i -> i.setTag(TagD.get(Tag.AcquisitionTime), LocalTime.of(12, 0)));
    var group = TimeAxis.group(List.of(late, early));
    TimeAxis axis = TimeAxis.of(group);
    assertAll(
        () -> assertEquals(6, group.size(null)),
        () -> assertEquals(Grouping.SERIES_GROUP, axis.grouping()),
        () -> assertTrue(axis.isNavigable()),
        () -> assertEquals(List.of(early, late), axis.members()),
        () -> assertSame(early, axis.phase(1).series()),
        () -> assertArrayEquals(new double[] {0, 60}, axis.offsets(), 1e-9),
        // the members stay series of their own
        () -> assertTrue(TimeAxis.phaseOf(early).isEmpty()),
        () -> assertEquals("1.2.3.30", TimeAxis.uidOf(early))); // NON-NLS
  }

  private static int instance(Phase phase, int i) {
    return TagD.getTagValue(phase.images().get(i), Tag.InstanceNumber, Integer.class);
  }
}
