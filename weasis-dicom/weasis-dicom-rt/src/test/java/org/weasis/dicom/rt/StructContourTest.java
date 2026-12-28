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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.List;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(ReplaceUnderscores.class)
class StructContourTest {

  @Test
  void position_z_is_initially_unset_and_mutable() {
    StructContour c = new StructContour("1", List.of());
    assertNull(c.getPositionZ());
    c.setPositionZ(12.5);
    assertEquals(12.5, c.getPositionZ());
  }

  @Test
  void points_round_trip_returns_the_same_array_reference() {
    StructContour c = new StructContour("2", List.of(), 0);
    assertNull(c.getPoints());
    double[] pts = {1, 2, 3, 4, 5, 6};
    c.setPoints(pts);
    assertSame(pts, c.getPoints());
    assertArrayEquals(new double[] {1, 2, 3, 4, 5, 6}, c.getPoints());
  }

  @Test
  void constructor_with_pixel_count_initialises_position_z_to_null() {
    StructContour c = new StructContour("seg-id", List.of(), 42);
    assertNotNull(c);
    assertNull(c.getPositionZ());
  }

  private static double areaOf(double... points) {
    StructContour c = new StructContour("1", List.of());
    c.setPoints(points);
    return c.getAreaInSquareMm();
  }

  @Test
  void area_in_mm2_comes_from_the_points() {
    assertEquals(0.0, new StructContour("1", List.of(), 42).getAreaInSquareMm());
    assertEquals(0.0, areaOf(1, 1, 5, 2, 1, 5));
    // A triangle smaller than a pixel, far from the origin, in both directions
    assertEquals(0.06, areaOf(-250.1, 300.2, 5, -249.8, 300.2, 5, -250.1, 300.6, 5), 1e-9);
    assertEquals(0.06, areaOf(-250.1, 300.6, 5, -249.8, 300.2, 5, -250.1, 300.2, 5), 1e-9);
    // A sagittal contour of 4 x 6 mm
    assertEquals(24.0, areaOf(7, 0, 0, 7, 4, 0, 7, 4, 6, 7, 0, 6), 1e-9);
  }

  @Test
  void area_in_mm2_leaves_out_a_hole_joined_to_the_outline() {
    double[] keyhole = {
      0, 0, 1, 10, 0, 1, 10, 10, 1, 0, 10, 1, 0, 0, 1, //
      3, 3, 1, 3, 7, 1, 7, 7, 1, 7, 3, 1, 3, 3, 1
    };
    assertEquals(84.0, areaOf(keyhole), 1e-9);
  }
}
