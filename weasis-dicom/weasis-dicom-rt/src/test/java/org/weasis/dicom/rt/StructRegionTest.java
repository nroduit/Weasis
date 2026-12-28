/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.rt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.awt.Color;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(ReplaceUnderscores.class)
class StructRegionTest {

  @Test
  void simple_setters_and_getters_round_trip() {
    StructRegion r = new StructRegion(1, "Lung", Color.RED);
    r.setObservationNumber(11);
    r.setRoiObservationLabel("Right Lung");
    r.setThickness(2.5);
    Dvh dvh = new Dvh();
    r.setDvh(dvh);

    assertEquals(11, r.getObservationNumber());
    assertEquals("Right Lung", r.getRoiObservationLabel());
    assertEquals(2.5, r.getThickness());
    assertSame(dvh, r.getDvh());
  }

  @Test
  void rt_roi_interpreted_type_external_disables_fill() {
    StructRegion r = new StructRegion(1, "Body", Color.BLACK);
    r.setRtRoiInterpretedType("EXTERNAL");
    assertEquals("EXTERNAL", r.getRtRoiInterpretedType());
    assertFalse(r.isFilled());

    r.setRtRoiInterpretedType("ORGAN");
    assertTrue(r.isFilled());
  }

  @Test
  void volume_is_zero_for_null_or_empty_planes_and_marked_calculated() {
    StructRegion empty = new StructRegion(1, "Empty", Color.WHITE);
    assertNull(empty.getVolumeSource());
    assertEquals(0.0, empty.getVolume());
    assertEquals(DataSource.CALCULATED, empty.getVolumeSource());

    StructRegion withMap = new StructRegion(2, "EmptyMap", Color.WHITE);
    withMap.setPlanes(new HashMap<>());
    assertEquals(0.0, withMap.getVolume());
  }

  @Test
  void calculated_volume_is_in_cm3() {
    StructRegion r = new StructRegion(1, "Box", Color.RED);
    r.setThickness(3);
    Map<KeyDouble, List<StructContour>> planes = new HashMap<>();
    for (int i = 0; i < 5; i++) {
      double z = 3.0 * i;
      // The number of pixels has no part in the volume
      StructContour contour = new StructContour("1", List.of(), 1600);
      contour.setPoints(new double[] {10, 9, z, 30, 9, z, 30, 39, z, 10, 39, z});
      planes.put(new KeyDouble(z), List.of(contour));
    }
    r.setPlanes(planes);

    // From the first to the last plane: 20 x 30 x 12 mm
    assertEquals(7.2, r.getVolume(), 1e-9);
    assertEquals(DataSource.CALCULATED, r.getVolumeSource());
  }

  @Test
  void calculated_volume_gives_half_weight_to_the_two_end_planes() {
    StructRegion r = new StructRegion(1, "Cone", Color.RED);
    r.setThickness(2);
    double[] areas = {100, 200, 400, 800, 1600};
    // The end planes are neither the first nor the last ones of the map
    Map<KeyDouble, List<StructContour>> planes = new LinkedHashMap<>();
    for (int i : new int[] {2, 0, 4, 1, 3}) {
      StructContour contour = mock(StructContour.class);
      when(contour.getAreaInSquareMm()).thenReturn(areas[i]);
      planes.put(new KeyDouble(-4.0 + 2.0 * i), List.of(contour));
    }
    r.setPlanes(planes);

    // (100 / 2 + 200 + 400 + 800 + 1600 / 2) mm² x 2 mm
    assertEquals(4.5, r.getVolume(), 1e-9);
  }

  @Test
  void set_volume_marks_source_as_provided() {
    StructRegion r = new StructRegion(1, "Liver", Color.GREEN);
    r.setVolume(123.4);
    assertEquals(123.4, r.getVolume());
    assertEquals(DataSource.PROVIDED, r.getVolumeSource());
  }

  private static StructContour square(double x, double y, double size) {
    StructContour c = new StructContour("1", List.of());
    c.setPoints(new double[] {x, y, 0, x + size, y, 0, x + size, y + size, 0, x, y + size, 0});
    return c;
  }

  /** Returns the volume in mm³ between two identical planes 1 mm apart. */
  private static double volumeOf(StructContour... contours) {
    StructRegion r = new StructRegion(1, "ROI", Color.GRAY);
    r.setThickness(1);
    r.setPlanes(Map.of(new KeyDouble(0), List.of(contours), new KeyDouble(1), List.of(contours)));
    return r.getVolume() * 1000;
  }

  @Test
  void calculated_volume_leaves_out_the_holes() {
    StructContour outer = square(0, 0, 20);
    StructContour hole = square(5, 5, 10);
    StructContour island = square(8, 8, 2);
    assertEquals(300.0, volumeOf(outer, hole), 1e-9);
    assertEquals(300.0, volumeOf(hole, outer), 1e-9);
    assertEquals(304.0, volumeOf(island, hole, outer), 1e-9);
    // A hole that touches the outline
    assertEquals(300.0, volumeOf(outer, square(0, 5, 10)), 1e-9);
  }

  @Test
  void calculated_volume_adds_the_separate_parts() {
    assertEquals(500.0, volumeOf(square(0, 0, 20), square(30, 0, 10)), 1e-9);
    // Side by side or crossing: not a hole
    assertEquals(500.0, volumeOf(square(0, 0, 20), square(20, 5, 10)), 1e-9);
    assertEquals(500.0, volumeOf(square(0, 0, 20), square(15, 5, 10)), 1e-9);
  }

  @Test
  void sort_label_combines_interpreted_type_and_label_when_set() {
    StructRegion r = new StructRegion(1, "Lung", Color.RED);
    assertEquals("Lung", r.getSortLabel());
    r.setRtRoiInterpretedType("ORGAN");
    assertEquals("ORGANLung", r.getSortLabel());
  }

  @Test
  void compare_to_uses_natural_collator_on_sort_label() {
    StructRegion a = new StructRegion(1, "Aorta", Color.RED);
    StructRegion b = new StructRegion(2, "Brain", Color.RED);
    assertTrue(a.compareTo(b) < 0);
    assertTrue(b.compareTo(a) > 0);
    assertEquals(0, a.compareTo(new StructRegion(3, "Aorta", Color.RED)));
  }

  @Test
  void sort_orders_lists_by_their_first_region_with_empty_lists_last() {
    StructRegion aorta = new StructRegion(1, "Aorta", Color.RED);
    StructRegion brain = new StructRegion(2, "Brain", Color.RED);
    Map<String, List<StructRegion>> grouped = new HashMap<>();
    grouped.put("b", List.of(brain));
    grouped.put("a", List.of(aorta));
    grouped.put("empty", List.of());

    List<List<StructRegion>> sorted = StructRegion.sort(grouped.values());
    assertEquals("Aorta", sorted.get(0).getFirst().getLabel());
    assertEquals("Brain", sorted.get(1).getFirst().getLabel());
    assertTrue(sorted.get(2).isEmpty());
  }

  @Test
  void planes_round_trip() {
    StructRegion r = new StructRegion(1, "Heart", Color.PINK);
    Map<KeyDouble, List<StructContour>> planes = new HashMap<>();
    planes.put(new KeyDouble(1.0), List.of());
    r.setPlanes(planes);
    assertSame(planes, r.getPlanes());
  }
}
