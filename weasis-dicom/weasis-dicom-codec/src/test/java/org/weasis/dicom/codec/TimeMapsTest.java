/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.codec;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Random;
import org.junit.jupiter.api.Test;
import org.weasis.dicom.codec.TimeMaps.Kind;

class TimeMapsTest {

  private static final double[] TIMES = {0, 2, 4, 6.5, 9, 12, 20, 30};

  @Test
  void everyPixelGetsWhatTheCurveOfThatPixelGives() {
    Random random = new Random(7);
    int pixels = 200;
    for (int baseline = 1; baseline <= 3; baseline++) {
      float[][] phases = new float[TIMES.length][pixels];
      for (float[] phase : phases) {
        for (int p = 0; p < pixels; p++) {
          phase[p] = 50 + random.nextInt(900);
        }
      }
      float[] enhancement = TimeMaps.compute(Kind.PEAK_ENHANCEMENT, phases, TIMES, baseline, 0);
      float[] timeToPeak = TimeMaps.compute(Kind.TIME_TO_PEAK, phases, TIMES, baseline, 0);
      float[] washIn = TimeMaps.compute(Kind.WASH_IN, phases, TIMES, baseline, 0);
      float[] washOut = TimeMaps.compute(Kind.WASH_OUT, phases, TIMES, baseline, 0);
      for (int p = 0; p < pixels; p++) {
        double[] mean = new double[TIMES.length];
        for (int i = 0; i < mean.length; i++) {
          mean[i] = phases[i][p];
        }
        TimeCurve.Derived derived =
            new TimeCurve("pixel", null, "s", TIMES, mean, mean, mean, mean, baseline).derived();
        assertEquals(derived.enhancement(), enhancement[p], 1e-3);
        assertEquals(derived.timeToPeak(), timeToPeak[p], 1e-4);
        assertEquals(derived.washIn(), washIn[p], 1e-3);
        assertEquals(Double.isNaN(derived.washOut()) ? 0 : derived.washOut(), washOut[p], 1e-3);
      }
    }
  }

  @Test
  void aKnownCurveGivesKnownValues() {
    // baseline 100, peak 300 at the fourth phase, back to 150
    float[][] phases = {{100}, {100}, {200}, {300}, {250}, {200}, {160}, {150}};
    assertEquals(200, TimeMaps.compute(Kind.PEAK_ENHANCEMENT, phases, TIMES, 2, 0)[0], 1e-4);
    assertEquals(4.5, TimeMaps.compute(Kind.TIME_TO_PEAK, phases, TIMES, 2, 0)[0], 1e-4);
    assertEquals(50, TimeMaps.compute(Kind.WASH_IN, phases, TIMES, 2, 0)[0], 1e-4);
    assertEquals(-50, TimeMaps.compute(Kind.WASH_OUT, phases, TIMES, 2, 0)[0], 1e-4);
  }

  @Test
  void aSignalDropIsANegativeEnhancementWithANegativeWashIn() {
    float[][] phases = {{500}, {500}, {300}, {200}, {350}, {450}, {480}, {490}};
    assertEquals(-60, TimeMaps.compute(Kind.PEAK_ENHANCEMENT, phases, TIMES, 2, 0)[0], 1e-4);
    assertEquals(-100, TimeMaps.compute(Kind.WASH_IN, phases, TIMES, 2, 0)[0], 1e-4);
    assertEquals(145, TimeMaps.compute(Kind.WASH_OUT, phases, TIMES, 2, 0)[0], 1e-4);
  }

  @Test
  void aPixelUnderTheFloorIsZeroAndTheBaselineIsTheMeanOfTheLeadingPhases() {
    float[][] phases = {{4, 100}, {6, 120}, {90, 330}, {40, 200}};
    double[] times = {0, 1, 2, 3};
    float[] map = TimeMaps.compute(Kind.PEAK_ENHANCEMENT, phases, times, 2, 50);
    assertEquals(0, map[0]);
    assertEquals(200, map[1], 1e-4);
    float[] base = TimeMaps.baseline(phases, 2);
    assertEquals(5, base[0], 1e-6);
    assertEquals(110, base[1], 1e-6);
  }

  @Test
  void theUnitFollowsTheMapAndTheNamesAreRead() {
    assertEquals("%", Kind.PEAK_ENHANCEMENT.unit(null, "s"));
    assertEquals("ms", Kind.TIME_TO_PEAK.unit("HU", "ms"));
    assertEquals("HU/s", Kind.WASH_IN.unit("HU", "s"));
    assertEquals(null, Kind.WASH_IN.unit(null, "s"));
    assertEquals(Kind.WASH_OUT, Kind.of("Wash-Out"));
    assertThrows(IllegalArgumentException.class, () -> Kind.of("adc"));
  }

  @Test
  void aBaselineThatLeavesNoPhaseIsRefused() {
    float[][] phases = {{1}, {2}};
    assertThrows(
        IllegalArgumentException.class,
        () -> TimeMaps.compute(Kind.WASH_IN, phases, new double[] {0, 1}, 2, 0));
    assertThrows(
        IllegalArgumentException.class,
        () -> TimeMaps.compute(Kind.WASH_IN, new float[][] {{1}}, new double[] {0}, 1, 0));
  }
}
