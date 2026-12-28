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
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.awt.geom.Point2D;
import java.util.List;
import org.junit.jupiter.api.Test;

class PixelProfileTest {

  private static Point2D p(double x, double y) {
    return new Point2D.Double(x, y);
  }

  @Test
  void aLineIsSampledAtEqualStepsWithBothEnds() {
    List<Point2D> points = PixelProfile.points(List.of(p(10, 20), p(14, 20)), 5);
    assertEquals(List.of(p(10, 20), p(11, 20), p(12, 20), p(13, 20), p(14, 20)), points);
  }

  @Test
  void aPolylineIsSampledAlongItsWholeLength() {
    // 4 pixels to the right, then 4 down: 9 samples are one pixel apart and turn the corner
    List<Point2D> points = PixelProfile.points(List.of(p(0, 0), p(4, 0), p(4, 4)), 9);
    assertAll(
        () -> assertEquals(9, points.size()),
        () -> assertEquals(p(0, 0), points.getFirst()),
        () -> assertEquals(p(4, 0), points.get(4)),
        () -> assertEquals(p(4, 1), points.get(5)),
        () -> assertEquals(p(4, 4), points.getLast()));
  }

  @Test
  void twoSamplesAreTheTwoEnds() {
    assertEquals(
        List.of(p(1, 1), p(7, 9)), PixelProfile.points(List.of(p(1, 1), p(4, 0), p(7, 9)), 2));
  }

  @Test
  void aSegmentOfNoLengthIsPassedOver() {
    List<Point2D> points = PixelProfile.points(List.of(p(0, 0), p(0, 0), p(2, 0)), 3);
    assertEquals(List.of(p(0, 0), p(1, 0), p(2, 0)), points);
  }

  @Test
  void theDefaultIsOneSamplePerPixelCrossedWithinItsBounds() {
    assertAll(
        () -> assertEquals(5, PixelProfile.defaultSamples(List.of(p(10, 20), p(14, 20)))),
        () -> assertEquals(6, PixelProfile.defaultSamples(List.of(p(0, 0), p(3, 4)))),
        () -> assertEquals(2, PixelProfile.defaultSamples(List.of(p(5, 5), p(5, 5)))),
        () ->
            assertEquals(
                PixelProfile.MAX_SAMPLES,
                PixelProfile.defaultSamples(List.of(p(0, 0), p(100000, 0)))));
  }

  @Test
  void theLengthFollowsThePixelSizeOfEachAxis() {
    List<Point2D> line = List.of(p(0, 0), p(3, 4));
    assertAll(
        () -> assertEquals(5, PixelProfile.length(line, 1, 1), 1e-9),
        () -> assertEquals(2.5, PixelProfile.length(line, 0.5, 0.5), 1e-9),
        // 3 columns of 1 mm and 4 rows of 2 mm
        () -> assertEquals(Math.hypot(3, 8), PixelProfile.length(line, 1, 2), 1e-9));
  }

  @Test
  void aNumberOfSamplesOutOfBoundsIsRefused() {
    List<Point2D> line = List.of(p(0, 0), p(3, 4));
    assertAll(
        () -> assertThrows(IllegalArgumentException.class, () -> PixelProfile.points(line, 1)),
        () ->
            assertThrows(
                IllegalArgumentException.class,
                () -> PixelProfile.points(line, PixelProfile.MAX_SAMPLES + 1)));
  }
}
