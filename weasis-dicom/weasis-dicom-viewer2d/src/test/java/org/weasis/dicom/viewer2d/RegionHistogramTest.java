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
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class RegionHistogramTest {

  @Test
  void theBinsGoFromTheSmallestValueOfTheRegionToTheLargest() {
    // stored values -1000 to -991, the region holds -998 (3 pixels) to -993 (1 pixel)
    float[] histogram = {0, 0, 3, 2, 0, 4, 1, 1, 0, 0};
    RegionHistogram grouped = RegionHistogram.of(histogram, -1000, -991, 3);
    assertAll(
        () -> assertEquals(-998, grouped.first()),
        () -> assertEquals(2, grouped.width()),
        () -> assertArrayEquals(new long[] {5, 4, 2}, grouped.counts()));
  }

  @Test
  void fewerValuesThanBinsGiveOneBinPerValue() {
    RegionHistogram grouped = RegionHistogram.of(new float[] {0, 7, 9, 0}, 10, 13, 16);
    assertAll(
        () -> assertEquals(11, grouped.first()),
        () -> assertEquals(1, grouped.width()),
        () -> assertArrayEquals(new long[] {7, 9}, grouped.counts()));
  }

  @Test
  void aRangeThatIsNotCountedPerValueKeepsItsScale() {
    // four entries over 0 to 2: each spans 0.5
    RegionHistogram grouped = RegionHistogram.of(new float[] {1, 1, 1, 1}, 0, 2, 2);
    assertAll(
        () -> assertEquals(0, grouped.first()),
        () -> assertEquals(1, grouped.width()),
        () -> assertArrayEquals(new long[] {2, 2}, grouped.counts()));
  }

  @Test
  void anEmptyRegionHasNoHistogram() {
    assertNull(RegionHistogram.of(new float[] {0, 0, 0}, 0, 2, 4));
  }
}
