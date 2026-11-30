/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.wave;

/**
 * Display filters applied to a lead: baseline wander removal, mains notch and low-pass. All are
 * zero-phase so that the morphology is not shifted in time; {@link #margin(double)} samples on each
 * side of a range are needed for the range to be filtered exactly.
 *
 * @param baseline remove the baseline wander (two cascaded moving averages of 0.2 s and 0.6 s, the
 *     classic estimate of the baseline of an ECG, subtracted from the signal)
 * @param highPassHz cut-off of a Butterworth high-pass filter run forward then backward (zero
 *     phase, fourth order in all), 0 for none
 * @param lowPassHz cut-off of a windowed-sinc low-pass filter, 0 for none
 * @param notchHz mains frequency removed, 0 for none
 * @param notchHarmonics 0 for the notch of the ECG, a moving average over one period of the mains
 *     (it removes every harmonic and softens the signal above the mains); otherwise the number of
 *     narrow notches run forward then backward: 1 for the mains alone, 3 for the mains and its
 *     second and third harmonics, each below half the sampling frequency
 */
public record SignalFilter(
    boolean baseline, double highPassHz, double lowPassHz, double notchHz, int notchHarmonics) {

  public static final SignalFilter NONE = new SignalFilter(false, 0, 0, 0, 0);

  /** The filters of the ECG: baseline, low-pass and the moving-average notch. */
  public SignalFilter(boolean baseline, double lowPassHz, double notchHz) {
    this(baseline, 0, lowPassHz, notchHz, 0);
  }

  /** The filters of a trace: high-pass, low-pass and narrow notches on the mains harmonics. */
  public static SignalFilter band(double highPassHz, double lowPassHz, double notchHz) {
    return new SignalFilter(false, highPassHz, lowPassHz, notchHz, TRACE_NOTCH_HARMONICS);
  }

  /** Mains harmonics removed by the notch of a trace. */
  public static final int TRACE_NOTCH_HARMONICS = 3;

  private static final double NOTCH_Q = 30;
  private static final double BUTTERWORTH_Q = Math.sqrt(0.5);

  /** Samples at most kept on each side of a range for the transient of the high-pass filter. */
  private static final int MAX_HIGH_PASS_MARGIN = 1 << 17;

  private static final double BASELINE_SHORT_S = 0.2;
  private static final double BASELINE_LONG_S = 0.6;

  public boolean isIdentity() {
    return !baseline && highPassHz <= 0 && lowPassHz <= 0 && notchHz <= 0;
  }

  public SignalFilter withBaseline(boolean on) {
    return new SignalFilter(on, highPassHz, lowPassHz, notchHz, notchHarmonics);
  }

  public SignalFilter withLowPass(double hz) {
    return new SignalFilter(baseline, highPassHz, hz, notchHz, notchHarmonics);
  }

  public SignalFilter withNotch(double hz) {
    return new SignalFilter(baseline, highPassHz, lowPassHz, hz, notchHarmonics);
  }

  public SignalFilter withHighPass(double hz) {
    return new SignalFilter(baseline, hz, lowPassHz, notchHz, notchHarmonics);
  }

  /** Samples needed on each side of a range so that the filtered range is exact. */
  public int margin(double fs) {
    int margin = 0;
    if (baseline) {
      margin += (int) Math.ceil((BASELINE_SHORT_S + BASELINE_LONG_S) / 2 * fs) + 1;
    }
    if (lowPassHz > 0) {
      margin += lowPassTaps(fs) / 2;
    }
    if (notchHz > 0) {
      // narrow notches ring for about Q / (pi f) seconds
      margin +=
          notchHarmonics > 0
              ? (int) Math.ceil(5 * NOTCH_Q / (Math.PI * notchHz) * fs)
              : notchLength(fs) / 2 + 1;
    }
    if (highPassHz > 0) {
      margin += (int) Math.min(MAX_HIGH_PASS_MARGIN, Math.ceil(2 / highPassHz * fs));
    }
    return margin;
  }

  int lowPassTaps(double fs) {
    int taps = (int) Math.round(4 * fs / lowPassHz);
    taps = Math.max(5, Math.min(taps, 801));
    return taps % 2 == 0 ? taps + 1 : taps;
  }

  int notchLength(double fs) {
    return (int) Math.round(fs / notchHz);
  }

  /** Filters {@code values[0..n)} in place, sampled at {@code fs} Hz. */
  public void apply(double[] values, int n, double fs) {
    if (isIdentity() || n <= 0 || fs <= 0) {
      return;
    }
    if (notchHz > 0 && notchHarmonics > 0) {
      for (int k = 1; k <= notchHarmonics && k * notchHz < fs / 2; k++) {
        double[] c = notchCoefficients(k * notchHz, fs);
        forwardBackward(values, n, c, 1);
      }
    } else if (notchHz > 0) {
      int length = notchLength(fs);
      if (length >= 2) {
        movingAverage(values, n, length, values);
      }
    }
    if (lowPassHz > 0 && lowPassHz < fs / 2) {
      lowPass(values, n, fs);
    }
    if (highPassHz > 0 && highPassHz < fs / 2) {
      forwardBackward(values, n, highPassCoefficients(highPassHz, fs), 0);
    }
    if (baseline) {
      double[] estimate = new double[n];
      movingAverage(values, n, (int) Math.max(1, Math.round(BASELINE_SHORT_S * fs)), estimate);
      movingAverage(estimate, n, (int) Math.max(1, Math.round(BASELINE_LONG_S * fs)), estimate);
      for (int i = 0; i < n; i++) {
        values[i] -= estimate[i];
      }
    }
  }

  /** Normalized biquad {b0, b1, b2, a1, a2} of a second-order Butterworth high-pass. */
  static double[] highPassCoefficients(double hz, double fs) {
    double w = 2 * Math.PI * hz / fs;
    double cos = Math.cos(w);
    double alpha = Math.sin(w) / (2 * BUTTERWORTH_Q);
    double a0 = 1 + alpha;
    return new double[] {
      (1 + cos) / 2 / a0, -(1 + cos) / a0, (1 + cos) / 2 / a0, -2 * cos / a0, (1 - alpha) / a0
    };
  }

  /** Normalized biquad {b0, b1, b2, a1, a2} of a notch at {@code hz}. */
  static double[] notchCoefficients(double hz, double fs) {
    double w = 2 * Math.PI * hz / fs;
    double cos = Math.cos(w);
    double alpha = Math.sin(w) / (2 * NOTCH_Q);
    double a0 = 1 + alpha;
    return new double[] {1 / a0, -2 * cos / a0, 1 / a0, -2 * cos / a0, (1 - alpha) / a0};
  }

  /**
   * Runs a biquad over the values, then over the result backward: the phase shifts cancel and the
   * attenuation is applied twice. Each pass starts from the steady state of its first value ({@code
   * dcGain} times it at the output) so that a constant level gives no transient.
   */
  static void forwardBackward(double[] values, int n, double[] c, double dcGain) {
    for (int pass = 0; pass < 2; pass++) {
      boolean forward = pass == 0;
      int i = forward ? 0 : n - 1;
      int step = forward ? 1 : -1;
      double x1 = values[i];
      double x2 = x1;
      double y1 = dcGain * x1;
      double y2 = y1;
      for (int k = 0; k < n; k++, i += step) {
        double x = values[i];
        double y = c[0] * x + c[1] * x1 + c[2] * x2 - c[3] * y1 - c[4] * y2;
        x2 = x1;
        x1 = x;
        y2 = y1;
        y1 = y;
        values[i] = y;
      }
    }
  }

  /** Centred moving average of {@code length} samples; the window shrinks at the ends. */
  static void movingAverage(double[] in, int n, int length, double[] out) {
    double[] prefix = new double[n + 1];
    for (int i = 0; i < n; i++) {
      prefix[i + 1] = prefix[i] + in[i];
    }
    int before = (length - 1) / 2;
    int after = length - 1 - before;
    for (int i = 0; i < n; i++) {
      int from = Math.max(0, i - before);
      int to = Math.min(n - 1, i + after);
      out[i] = (prefix[to + 1] - prefix[from]) / (to - from + 1);
    }
  }

  private void lowPass(double[] values, int n, double fs) {
    int taps = lowPassTaps(fs);
    int half = taps / 2;
    double[] kernel = new double[taps];
    double fc = lowPassHz / fs;
    double sum = 0;
    for (int i = 0; i < taps; i++) {
      int k = i - half;
      double sinc = k == 0 ? 2 * fc : Math.sin(2 * Math.PI * fc * k) / (Math.PI * k);
      double window = 0.54 - 0.46 * Math.cos(2 * Math.PI * i / (taps - 1));
      kernel[i] = sinc * window;
      sum += kernel[i];
    }
    for (int i = 0; i < taps; i++) {
      kernel[i] /= sum;
    }
    double[] source = values.clone();
    for (int i = 0; i < n; i++) {
      double acc = 0;
      for (int j = 0; j < taps; j++) {
        int index = i + j - half;
        if (index < 0) {
          index = 0;
        } else if (index >= n) {
          index = n - 1;
        }
        acc += kernel[j] * source[index];
      }
      values[i] = acc;
    }
  }
}
