/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.editor.image;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.geom.Point2D;
import org.junit.jupiter.api.Test;

class LineProfileTest {

  /** A 4x3 image whose value is 10 * y + x. */
  private static double pixel(int x, int y) {
    return x < 0 || y < 0 || x >= 4 || y >= 3 ? Double.NaN : 10.0 * y + x;
  }

  @Test
  void theValuesFollowTheSegmentFromItsFirstPoint() {
    LineProfile row =
        LineProfile.sample(
            4, new Point2D.Double(0.5, 1.5), new Point2D.Double(3.5, 1.5), LineProfileTest::pixel);
    LineProfile back =
        LineProfile.sample(
            4, new Point2D.Double(3.5, 1.5), new Point2D.Double(0.5, 1.5), LineProfileTest::pixel);
    assertAll(
        () -> assertArrayEquals(new double[] {10, 11, 12, 13}, row.values()),
        () -> assertArrayEquals(new double[] {13, 12, 11, 10}, back.values()),
        () -> assertEquals(10, row.min()),
        () -> assertEquals(13, row.max()),
        () -> assertTrue(row.hasValues()));
  }

  @Test
  void aSampleOutsideTheImageBreaksTheCurveAndIsLeftOutOfTheRange() {
    LineProfile across =
        LineProfile.sample(
            4, new Point2D.Double(2.5, 0.5), new Point2D.Double(5.5, 0.5), LineProfileTest::pixel);
    LineProfile outside =
        LineProfile.sample(
            3, new Point2D.Double(9, 9), new Point2D.Double(12, 9), LineProfileTest::pixel);
    assertAll(
        () -> assertEquals(2, across.values()[0]),
        () -> assertEquals(3, across.values()[1]),
        () -> assertTrue(Double.isNaN(across.values()[2])),
        () -> assertEquals(3, across.max()),
        () -> assertFalse(outside.hasValues()),
        () -> assertFalse(LineProfile.sample(null, null, null, null).hasValues()));
  }
}
