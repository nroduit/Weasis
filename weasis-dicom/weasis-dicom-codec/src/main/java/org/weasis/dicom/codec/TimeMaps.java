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

import java.util.Locale;

/**
 * What the curve over time of every pixel gives, as one image: the values {@link
 * TimeCurve#derived()} reads from the curve of a region, computed pixel by pixel on the phases of
 * one slice position. The definitions are the same, so the map averaged over a small homogeneous
 * region and the curve of that region tell the same story; they are not equal, a mean of ratios is
 * not the ratio of the means.
 *
 * <p>A pixel whose baseline is below the floor has no meaning (air, background noise divided by
 * almost nothing): its value is 0.
 */
public final class TimeMaps {

  /** The maps that can be computed. */
  public enum Kind {
    /** The value the furthest from the baseline, relative to the baseline, in percent. */
    PEAK_ENHANCEMENT("peak-enhancement", "PE", "%"), // NON-NLS
    /** From the last baseline phase to the peak, in the unit of the time axis. */
    TIME_TO_PEAK("time-to-peak", "TTP", null), // NON-NLS
    /** The steepest change between two phases up to the peak, per unit of the time axis. */
    WASH_IN("wash-in", "WIN", null), // NON-NLS
    /** The change from the peak to the last phase, in percent of the peak. */
    WASH_OUT("wash-out", "WOUT", "%"); // NON-NLS

    private final String id;
    private final String code;
    private final String unit;

    Kind(String id, String code, String unit) {
      this.id = id;
      this.code = code;
      this.unit = unit;
    }

    /** The name of the map in commands and files. */
    public String id() {
      return id;
    }

    /** The short label of the derived series. */
    public String code() {
      return code;
    }

    /**
     * The unit of the values of the map, null when it has none.
     *
     * @param valueUnit the unit of the values of the images, may be null
     * @param timeUnit the unit of the time axis, null when the phases have no time
     */
    public String unit(String valueUnit, String timeUnit) {
      return switch (this) {
        case PEAK_ENHANCEMENT, WASH_OUT -> unit;
        case TIME_TO_PEAK -> timeUnit;
        case WASH_IN ->
            valueUnit == null || timeUnit == null ? null : valueUnit + "/" + timeUnit; // NON-NLS
      };
    }

    public static Kind of(String id) {
      String key = id == null ? "" : id.trim().toLowerCase(Locale.ROOT);
      for (Kind kind : values()) {
        if (kind.id.equals(key)) {
          return kind;
        }
      }
      throw new IllegalArgumentException("Unknown map: " + id);
    }
  }

  private TimeMaps() {}

  /**
   * The mean of the leading phases, pixel by pixel.
   *
   * @param phases the values of one slice position by phase, every phase of the same length
   */
  public static float[] baseline(float[][] phases, int baselinePhases) {
    check(phases, baselinePhases);
    float[] base = new float[phases[0].length];
    for (int p = 0; p < base.length; p++) {
      double sum = 0;
      for (int i = 0; i < baselinePhases; i++) {
        sum += phases[i][p];
      }
      base[p] = (float) (sum / baselinePhases);
    }
    return base;
  }

  /**
   * One map of one slice position.
   *
   * @param phases the values of the slice position by phase, every phase of the same length
   * @param times the position of each phase on the time axis
   * @param baselinePhases the number of leading phases whose mean is the baseline
   * @param floor the pixels whose baseline is below this value are 0
   */
  public static float[] compute(
      Kind kind, float[][] phases, double[] times, int baselinePhases, double floor) {
    check(phases, baselinePhases);
    if (times.length != phases.length) {
      throw new IllegalArgumentException("One time by phase is needed");
    }
    int count = phases.length;
    float[] map = new float[phases[0].length];
    double[] curve = new double[count];
    for (int p = 0; p < map.length; p++) {
      for (int i = 0; i < count; i++) {
        curve[i] = phases[i][p];
      }
      double value = value(kind, curve, times, baselinePhases, floor);
      map[p] = Double.isFinite(value) ? (float) value : 0f;
    }
    return map;
  }

  /** The value of one curve; 0 below the floor, NaN when the value does not exist. */
  static double value(Kind kind, double[] curve, double[] times, int baselinePhases, double floor) {
    double base = 0;
    for (int i = 0; i < baselinePhases; i++) {
      base += curve[i];
    }
    base /= baselinePhases;
    if (base < floor) {
      return 0;
    }
    int peakIndex = baselinePhases;
    for (int i = baselinePhases + 1; i < curve.length; i++) {
      if (Math.abs(curve[i] - base) > Math.abs(curve[peakIndex] - base)) {
        peakIndex = i;
      }
    }
    double peak = curve[peakIndex];
    switch (kind) {
      case PEAK_ENHANCEMENT:
        return base == 0 ? Double.NaN : (peak - base) / Math.abs(base) * 100.0;
      case TIME_TO_PEAK:
        return times[peakIndex] - times[baselinePhases - 1];
      case WASH_OUT:
        int last = curve.length - 1;
        return last == peakIndex || peak == 0
            ? Double.NaN
            : (curve[last] - peak) / Math.abs(peak) * 100.0;
      default:
        double direction = Math.signum(peak - base);
        double washIn = 0;
        for (int i = baselinePhases; i <= peakIndex; i++) {
          double dt = times[i] - times[i - 1];
          double slope = dt > 0 ? (curve[i] - curve[i - 1]) / dt : 0;
          if (slope * direction > washIn * direction) {
            washIn = slope;
          }
        }
        return washIn;
    }
  }

  private static void check(float[][] phases, int baselinePhases) {
    if (phases.length < 2) {
      throw new IllegalArgumentException("A map over time needs at least two phases");
    }
    if (baselinePhases < 1 || baselinePhases >= phases.length) {
      throw new IllegalArgumentException(
          "The baseline is between 1 and the number of phases less one");
    }
    for (float[] phase : phases) {
      if (phase.length != phases[0].length) {
        throw new IllegalArgumentException("The phases have different sizes");
      }
    }
  }
}
