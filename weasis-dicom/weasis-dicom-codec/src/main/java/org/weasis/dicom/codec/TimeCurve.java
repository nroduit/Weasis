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

import java.util.List;
import java.util.Locale;

/**
 * The values of a region over the phases of a dynamic series, and what is read from their curve.
 *
 * <p>The derived values describe the shape of the curve; they are not a conclusion about the
 * tissue.
 *
 * @param label the name of the region
 * @param unit the unit of the values (HU, SUV), null for a signal without unit
 * @param timeUnit {@code s}, {@code ms}, or null when the phases have no time and {@code times}
 *     holds their indexes
 * @param times the position of each phase on the time axis
 * @param mean the mean of the region at each phase; NaN where it could not be measured
 * @param min the smallest value of the region at each phase
 * @param max the largest value of the region at each phase
 * @param stdDev the standard deviation of the region at each phase
 * @param baselinePhases the number of leading phases whose mean is the baseline, at least 1
 */
public record TimeCurve( // NOSONAR a carrier, never compared
    String label,
    String unit,
    String timeUnit,
    double[] times,
    double[] mean,
    double[] min,
    double[] max,
    double[] stdDev,
    int baselinePhases) {

  /** A change of the signal after its peak smaller than this many percent is a plateau. */
  public static final double PLATEAU_PERCENT = 10.0;

  /** An enhancement smaller than this many percent of the baseline has no shape to name. */
  public static final double MIN_ENHANCEMENT_PERCENT = 10.0;

  /** How the curve goes on after its peak; a description of its shape. */
  public enum Shape {
    /** The signal keeps rising to the last phase, or rises again after its early peak. */
    PERSISTENT,
    /** The signal stays within {@value #PLATEAU_PERCENT} % of its peak. */
    PLATEAU,
    /** The signal falls by more than {@value #PLATEAU_PERCENT} % after its peak. */
    WASHOUT,
    /** No enhancement to describe: a flat curve, or a signal that drops (first-pass perfusion). */
    NONE
  }

  /**
   * What is read from the curve.
   *
   * @param baseline the mean of the baseline phases
   * @param peak the value the furthest from the baseline
   * @param peakPhase the 1-based phase of the peak
   * @param peakTime the position of the peak on the time axis
   * @param timeToPeak from the last baseline phase to the peak, in the unit of the axis
   * @param enhancement the peak relative to the baseline, in percent; negative for a signal drop;
   *     NaN when the baseline is zero
   * @param washIn the steepest change between two successive phases on the way to the peak, in
   *     value units per unit of the axis
   * @param washOut the change from the peak to the last phase, in percent of the peak value; NaN
   *     when the peak is the last phase or is zero
   * @param shape how the curve goes on after its peak
   */
  public record Derived(
      double baseline,
      double peak,
      int peakPhase,
      double peakTime,
      double timeToPeak,
      double enhancement,
      double washIn,
      double washOut,
      Shape shape) {}

  public TimeCurve {
    baselinePhases = Math.clamp(baselinePhases, 1, Math.max(1, mean.length));
  }

  public int size() {
    return mean.length;
  }

  /**
   * The number of baseline phases of an axis by default: the phases before the injection when the
   * axis starts there, else the first phase.
   */
  public static int defaultBaseline(TimeAxis axis) {
    if (axis.origin() != TimeAxis.Origin.INJECTION) {
      return 1;
    }
    int before = 0;
    for (double offset : axis.offsets()) {
      if (offset < 0) {
        before++;
      }
    }
    return Math.max(1, before);
  }

  /** {@code s} or {@code ms} for an axis with times, null for an axis shown by index. */
  public static String timeUnitOf(TimeAxis axis) {
    return switch (axis.kind()) {
      case TIME -> "s"; // NON-NLS
      case CARDIAC -> "ms"; // NON-NLS
      case INDEX -> null;
    };
  }

  /** The same curve with another number of baseline phases. */
  public TimeCurve withBaseline(int phases) {
    return new TimeCurve(label, unit, timeUnit, times, mean, min, max, stdDev, phases);
  }

  /** The mean of the baseline phases; NaN when none of them could be measured. */
  public double baseline() {
    double sum = 0;
    int count = 0;
    for (int i = 0; i < baselinePhases && i < mean.length; i++) {
      if (!Double.isNaN(mean[i])) {
        sum += mean[i];
        count++;
      }
    }
    return count == 0 ? Double.NaN : sum / count;
  }

  /**
   * The mean of each phase relative to the baseline, in percent: 0 at the baseline, 100 for twice
   * the baseline. NaN everywhere when the baseline is zero.
   */
  public double[] relative() {
    double base = baseline();
    double[] values = new double[mean.length];
    for (int i = 0; i < values.length; i++) {
      values[i] = base == 0 ? Double.NaN : (mean[i] - base) / Math.abs(base) * 100.0;
    }
    return values;
  }

  /** What is read from the curve; null when it has fewer than two measured phases. */
  public Derived derived() {
    double base = baseline();
    int peakIndex = -1;
    int measured = 0;
    for (int i = 0; i < mean.length; i++) {
      if (Double.isNaN(mean[i])) {
        continue;
      }
      measured++;
      if (i >= baselinePhases
          && (peakIndex < 0 || Math.abs(mean[i] - base) > Math.abs(mean[peakIndex] - base))) {
        peakIndex = i;
      }
    }
    if (measured < 2 || peakIndex < 0 || Double.isNaN(base)) {
      return null;
    }
    double peak = mean[peakIndex];
    double direction = Math.signum(peak - base);
    double enhancement = base == 0 ? Double.NaN : (peak - base) / Math.abs(base) * 100.0;
    double washIn = 0;
    int previous = baselinePhases - 1;
    for (int i = baselinePhases; i <= peakIndex; i++) {
      if (Double.isNaN(mean[i]) || Double.isNaN(mean[previous])) {
        continue;
      }
      double dt = times[i] - times[previous];
      double slope = dt > 0 ? (mean[i] - mean[previous]) / dt : 0;
      if (slope * direction > washIn * direction) {
        washIn = slope;
      }
      previous = i;
    }
    int last = mean.length - 1;
    while (last > peakIndex && Double.isNaN(mean[last])) {
      last--;
    }
    double washOut =
        last == peakIndex || peak == 0 ? Double.NaN : (mean[last] - peak) / Math.abs(peak) * 100.0;
    Shape shape = Shape.NONE;
    if (!Double.isNaN(enhancement) && enhancement >= MIN_ENHANCEMENT_PERCENT) {
      if (Double.isNaN(washOut) || washOut > PLATEAU_PERCENT) {
        shape = Shape.PERSISTENT;
      } else if (washOut < -PLATEAU_PERCENT) {
        shape = Shape.WASHOUT;
      } else {
        shape = Shape.PLATEAU;
      }
    }
    return new Derived(
        base,
        peak,
        peakIndex + 1,
        times[peakIndex],
        times[peakIndex] - times[baselinePhases - 1],
        enhancement,
        washIn,
        washOut,
        shape);
  }

  /**
   * The curves of one series as a table: one line per phase with its time, then the mean, the
   * minimum, the maximum and the standard deviation of each region. The decimal separator is a
   * point and the fields are separated by commas, whatever the language.
   */
  public static String toCsv(List<TimeCurve> curves) {
    if (curves.isEmpty()) {
      return "";
    }
    TimeCurve first = curves.getFirst();
    StringBuilder csv = new StringBuilder("phase,time"); // NON-NLS
    if (first.timeUnit != null) {
      csv.append(" (").append(first.timeUnit).append(')');
    }
    for (TimeCurve curve : curves) {
      String name = quote(curve.label);
      String unit = curve.unit == null || curve.unit.isBlank() ? "" : " (" + curve.unit + ")";
      for (String column : new String[] {"mean", "min", "max", "sd"}) { // NON-NLS
        csv.append(',').append(quote(name + " " + column + unit));
      }
    }
    csv.append('\n');
    for (int i = 0; i < first.size(); i++) {
      csv.append(i + 1).append(',').append(number(first.times[i]));
      for (TimeCurve curve : curves) {
        for (double[] column : new double[][] {curve.mean, curve.min, curve.max, curve.stdDev}) {
          csv.append(',').append(i < column.length ? number(column[i]) : "");
        }
      }
      csv.append('\n');
    }
    return csv.toString();
  }

  private static String number(double value) {
    if (Double.isNaN(value)) {
      return "";
    }
    String text = String.format(Locale.ROOT, "%.4f", value); // NON-NLS
    int end = text.length();
    if (text.indexOf('.') >= 0) {
      while (text.charAt(end - 1) == '0') {
        end--;
      }
      if (text.charAt(end - 1) == '.') {
        end--;
      }
    }
    return text.substring(0, end);
  }

  private static String quote(String text) {
    String value = text == null ? "" : text;
    return value.contains(",") || value.contains("\"")
        ? '"' + value.replace("\"", "\"\"") + '"'
        : value;
  }
}
