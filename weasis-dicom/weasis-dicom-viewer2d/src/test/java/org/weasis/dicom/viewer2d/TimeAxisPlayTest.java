/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.viewer2d;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.VR;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.gui.util.CineTimeline;
import org.weasis.core.api.gui.util.Filter;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.PhaseFilter;
import org.weasis.dicom.codec.TimeAxis;
import org.weasis.dicom.viewer2d.subtraction.SyntheticSeries;

@DisplayNameGeneration(ReplaceUnderscores.class)
class TimeAxisPlayTest {

  private static final String UID = "1.2.3.40"; // NON-NLS

  /** Three phases of four slices; the phases are 2 s then 6 s apart. */
  private static DicomSeries dynamic() {
    String[] times = {"120000", "120002", "120008"}; // NON-NLS
    Attributes[] images = new Attributes[12];
    for (int i = 0; i < 12; i++) {
      images[i] = SyntheticSeries.slice(UID, "MR", i + 1, 2.0 * (i % 4), 1.0, 256, null); // NON-NLS
      images[i].setString(Tag.AcquisitionTime, VR.TM, times[i / 4]);
    }
    return SyntheticSeries.series(images);
  }

  @Test
  void a_view_of_a_phase_scrolls_through_the_slices_of_that_phase_only() {
    DicomSeries series = dynamic();
    TimeAxis axis = TimeAxis.of(series);
    PhaseFilter second = new PhaseFilter(axis, 2, null);
    assertAll(
        () -> assertEquals(4, series.size(second)),
        () -> assertEquals(2, second.phase()),
        () ->
            assertEquals(
                5,
                instance(series.getMedia(0, second, null))), // the first slice of the second phase
        () -> assertEquals(3, new PhaseFilter(axis, 9, null).phase(), "clamped to the axis"));
  }

  @Test
  void the_filter_of_a_key_object_selection_holds_inside_the_phase() {
    DicomSeries series = dynamic();
    TimeAxis axis = TimeAxis.of(series);
    Filter<DicomImageElement> even =
        new Filter<>() {
          @Override
          public boolean passes(DicomImageElement item) {
            return instance(item) % 2 == 0;
          }
        };
    PhaseFilter filter = new PhaseFilter(axis, 1, null).with(even);
    assertAll(
        () -> assertEquals(2, series.size(filter)),
        () -> assertSame(even, filter.inner()),
        () -> assertSame(even, PhaseFilter.innerOf(filter)),
        () -> assertSame(even, PhaseFilter.innerOf(even)),
        () -> assertNull(PhaseFilter.innerOf(new PhaseFilter(axis, 1, null))),
        // a phase filter given as the inner one is not nested
        () -> assertSame(even, new PhaseFilter(axis, 3, filter).inner()));
  }

  @Test
  void the_loop_keeps_the_proportions_of_the_gaps_at_the_mean_rate_asked_for() {
    CineTimeline timeline = TimeAxisPlay.timeline(TimeAxis.of(dynamic()), 10.0);
    assertAll(
        () -> assertEquals(3, timeline.count()),
        () -> assertEquals(10.0, timeline.rate(), 1e-6),
        // 2 s, 6 s, and their mean for the last phase: 50, 150 and 100 ms of a 300 ms turn
        () -> assertEquals(0, timeline.frameAt(40)),
        () -> assertEquals(1, timeline.frameAt(60)),
        () -> assertEquals(1, timeline.frameAt(190)),
        () -> assertEquals(2, timeline.frameAt(210)));
  }

  @Test
  void a_gated_axis_plays_at_its_real_rate() {
    Attributes[] images = new Attributes[8];
    for (int i = 0; i < 8; i++) {
      images[i] = SyntheticSeries.slice(UID, "MR", i + 1, 2.0 * (i % 2), 1.0, 256, null); // NON-NLS
      images[i].setDouble(Tag.TriggerTime, VR.DS, 50.0 * (i / 2));
    }
    CineTimeline timeline = TimeAxisPlay.timeline(TimeAxis.of(SyntheticSeries.series(images)), 5);
    assertEquals(20.0, timeline.rate(), 1e-6);
  }

  @Test
  void an_axis_without_times_plays_at_the_rate_asked_for() {
    Attributes[] images = new Attributes[6];
    for (int i = 0; i < 6; i++) {
      images[i] = SyntheticSeries.slice(UID, "MR", i + 1, 2.0 * (i % 2), 1.0, 256, null); // NON-NLS
    }
    TimeAxis axis = TimeAxis.of(SyntheticSeries.series(images));
    assertAll(
        () -> assertFalse(axis.hasTimes()),
        () -> assertEquals(6.0, TimeAxisPlay.timeline(axis, 6.0).rate(), 1e-6));
  }

  @Test
  void the_phase_closest_in_time_is_the_one_a_linked_series_takes() {
    TimeAxis axis = TimeAxis.of(dynamic());
    assertAll(
        () -> assertEquals(1, TimeAxisPlay.nearestPhase(axis, -3)),
        () -> assertEquals(2, TimeAxisPlay.nearestPhase(axis, 2.4)),
        () -> assertEquals(3, TimeAxisPlay.nearestPhase(axis, 5.5)),
        () -> assertEquals(3, TimeAxisPlay.nearestPhase(axis, 60)));
  }

  @Test
  void the_bar_places_the_phases_at_their_real_times() {
    double[] offsets = TimeAxis.of(dynamic()).offsets();
    assertAll(
        () -> assertEquals(0.0, TimeAxisBar.position(offsets, 0), 1e-9),
        () -> assertEquals(0.25, TimeAxisBar.position(offsets, 1), 1e-9),
        () -> assertEquals(1.0, TimeAxisBar.position(offsets, 2), 1e-9),
        () -> assertEquals(2, TimeAxisBar.phaseAt(offsets, 0.3)),
        () -> assertEquals(3, TimeAxisBar.phaseAt(offsets, 0.7)),
        () -> assertTrue(TimeAxisBar.position(new double[] {1, 2, 3}, 1) == 0.5));
  }

  private static int instance(DicomImageElement image) {
    return org.weasis.dicom.codec.TagD.getTagValue(image, Tag.InstanceNumber, Integer.class);
  }

  @Test
  void the_curve_takes_one_more_column_of_the_grid() {
    org.junit.jupiter.api.Assertions.assertAll(
        () ->
            org.junit.jupiter.api.Assertions.assertEquals(
                "1x2+time-curve@2", TimeCurveView.gridWithCurve("1x1")),
        () ->
            org.junit.jupiter.api.Assertions.assertEquals(
                "2x3_m1.3-2x1+time-curve@3", TimeCurveView.gridWithCurve("2x2")),
        () ->
            org.junit.jupiter.api.Assertions.assertEquals(
                "1x2+time-curve@2", TimeCurveView.gridWithCurve("layout_histo")),
        () ->
            org.junit.jupiter.api.Assertions.assertEquals(
                4,
                org.weasis.core.ui.editor.image.ComponentGrid.parse(
                        TimeCurveView.gridWithCurve("2x2"))
                    .orElseThrow()
                    .viewportCount()));
  }
}
