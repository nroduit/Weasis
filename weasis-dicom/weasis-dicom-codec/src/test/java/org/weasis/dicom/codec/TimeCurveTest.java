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

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.weasis.dicom.codec.TimeCurve.Derived;
import org.weasis.dicom.codec.TimeCurve.Shape;

@DisplayNameGeneration(ReplaceUnderscores.class)
class TimeCurveTest {

  private static TimeCurve curve(int baseline, double[] times, double... mean) {
    return new TimeCurve(
        "ROI 1", "HU", "s", times, mean, mean, mean, new double[mean.length], baseline); // NON-NLS
  }

  private static double[] every(double step, int count) {
    double[] times = new double[count];
    for (int i = 0; i < count; i++) {
      times[i] = i * step;
    }
    return times;
  }

  @Test
  void the_baseline_is_the_mean_of_the_leading_phases() {
    TimeCurve curve = curve(2, every(10, 5), 90, 110, 200, 300, 250);
    Derived derived = curve.derived();
    assertAll(
        () -> assertEquals(100.0, curve.baseline(), 1e-9),
        () -> assertEquals(300.0, derived.peak(), 1e-9),
        () -> assertEquals(4, derived.peakPhase()),
        () -> assertEquals(30.0, derived.peakTime(), 1e-9),
        () -> assertEquals(20.0, derived.timeToPeak(), 1e-9, "from the last baseline phase"),
        () -> assertEquals(200.0, derived.enhancement(), 1e-9),
        () -> assertEquals(10.0, derived.washIn(), 1e-9, "the steepest step: 100 HU in 10 s"),
        () -> assertEquals(-50.0 / 3, derived.washOut(), 1e-9),
        () -> assertEquals(Shape.WASHOUT, derived.shape()),
        () -> assertArrayEquals(new double[] {-10, 10, 100, 200, 150}, curve.relative(), 1e-9));
  }

  @Test
  void a_curve_that_stays_near_its_peak_is_a_plateau() {
    assertEquals(Shape.PLATEAU, curve(1, every(60, 5), 100, 180, 200, 195, 190).derived().shape());
  }

  @Test
  void a_curve_whose_peak_is_the_last_phase_is_persistent() {
    Derived derived = curve(1, every(60, 4), 100, 150, 180, 220).derived();
    assertAll(
        () -> assertEquals(Shape.PERSISTENT, derived.shape()),
        () -> assertTrue(Double.isNaN(derived.washOut())));
  }

  @Test
  void a_signal_drop_has_a_negative_enhancement_and_no_shape_named() {
    // first-pass perfusion: the signal falls while the bolus passes, then comes back
    Derived derived = curve(2, every(2, 6), 1000, 1000, 600, 400, 800, 950).derived();
    assertAll(
        () -> assertEquals(400.0, derived.peak(), 1e-9),
        () -> assertEquals(-60.0, derived.enhancement(), 1e-9),
        () -> assertEquals(-200.0, derived.washIn(), 1e-9, "the steepest fall"),
        () -> assertEquals(137.5, derived.washOut(), 1e-9),
        () -> assertEquals(Shape.NONE, derived.shape()));
  }

  @Test
  void a_flat_curve_has_no_shape_named() {
    assertEquals(Shape.NONE, curve(1, every(10, 4), 100, 102, 104, 103).derived().shape());
  }

  @Test
  void phases_that_could_not_be_measured_are_skipped() {
    Derived derived = curve(1, every(10, 5), 100, Double.NaN, 200, 300, Double.NaN).derived();
    assertAll(
        () -> assertEquals(4, derived.peakPhase()),
        () -> assertEquals(10.0, derived.washIn(), 1e-9),
        () -> assertTrue(Double.isNaN(derived.washOut())),
        () -> assertNull(curve(1, every(10, 3), 100, Double.NaN, Double.NaN).derived()));
  }

  @Test
  void the_number_of_baseline_phases_stays_inside_the_curve() {
    TimeCurve curve = curve(9, every(10, 3), 100, 200, 300);
    assertAll(
        () -> assertEquals(3, curve.baselinePhases()),
        () -> assertNull(curve.derived(), "no phase after the baseline"),
        () -> assertEquals(1, curve.withBaseline(0).baselinePhases()));
  }

  @Test
  void the_table_has_one_line_per_phase_with_points_as_decimal_separators() {
    TimeCurve a = curve(1, new double[] {0, 2.5}, 10, 12.25);
    TimeCurve b =
        new TimeCurve(
            "tumor, left",
            null,
            "s",
            a.times(),
            a.mean(),
            a.min(),
            a.max(),
            a.stdDev(),
            1); // NON-NLS
    String csv = TimeCurve.toCsv(List.of(a, b));
    String[] lines = csv.split("\n");
    assertAll(
        () -> assertEquals(3, lines.length),
        () -> assertTrue(lines[0].startsWith("phase,time (s),ROI 1 mean (HU),ROI 1 min (HU)")),
        () -> assertTrue(lines[0].contains("\"tumor, left mean\"") || lines[0].contains("\"\"\"")),
        () -> assertEquals("1,0,10,10,10,0,10,10,10,0", lines[1]),
        () -> assertTrue(lines[2].startsWith("2,2.5,12.25,")),
        () -> assertEquals("", TimeCurve.toCsv(List.of())));
  }
}
