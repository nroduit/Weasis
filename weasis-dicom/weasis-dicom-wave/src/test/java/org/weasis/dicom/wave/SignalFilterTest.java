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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(ReplaceUnderscores.class)
class SignalFilterTest {

  private static final double FS = 500;

  private static double[] tone(double hz, double amplitude, int n) {
    double[] values = new double[n];
    for (int i = 0; i < n; i++) {
      values[i] = amplitude * Math.sin(2 * Math.PI * hz * i / FS);
    }
    return values;
  }

  private static double rms(double[] values, int from, int to) {
    double sum = 0;
    for (int i = from; i < to; i++) {
      sum += values[i] * values[i];
    }
    return Math.sqrt(sum / (to - from));
  }

  private static void add(double[] target, double[] source) {
    for (int i = 0; i < target.length; i++) {
      target[i] += source[i];
    }
  }

  @Test
  void identity_filter_changes_nothing() {
    double[] values = tone(5, 100, 2000);
    double[] copy = values.clone();
    SignalFilter.NONE.apply(values, values.length, FS);
    assertEquals(0, SignalFilter.NONE.margin(FS));
    for (int i = 0; i < values.length; i++) {
      assertEquals(copy[i], values[i]);
    }
  }

  @Test
  void notch_removes_the_mains_and_keeps_the_qrs_band() {
    int n = 4000;
    double[] values = tone(10, 100, n);
    add(values, tone(50, 200, n));
    SignalFilter filter = SignalFilter.NONE.withNotch(50);
    filter.apply(values, n, FS);
    int margin = filter.margin(FS);
    double[] reference = tone(10, 100, n);
    double error = 0;
    for (int i = margin; i < n - margin; i++) {
      error = Math.max(error, Math.abs(values[i] - reference[i] * 0.98));
    }
    // the 50 Hz tone of 200 is gone, the 10 Hz tone is attenuated by the comb by about 2 %
    assertTrue(error < 8, "residual " + error);
  }

  @Test
  void low_pass_attenuates_above_the_cut_off() {
    int n = 4000;
    double[] low = tone(5, 100, n);
    double[] high = tone(120, 100, n);
    SignalFilter filter = SignalFilter.NONE.withLowPass(40);
    filter.apply(low, n, FS);
    filter.apply(high, n, FS);
    int margin = filter.margin(FS);
    assertTrue(rms(low, margin, n - margin) > 65, "pass band kept");
    assertTrue(rms(high, margin, n - margin) < 5, "stop band removed");
  }

  @Test
  void baseline_removal_takes_out_the_slow_wander_and_keeps_the_fast_wave() {
    int n = 6000;
    double[] values = tone(0.2, 500, n);
    add(values, tone(15, 100, n));
    SignalFilter filter = SignalFilter.NONE.withBaseline(true);
    filter.apply(values, n, FS);
    int margin = filter.margin(FS);
    double[] fast = tone(15, 100, n);
    double error = 0;
    for (int i = margin; i < n - margin; i++) {
      error = Math.max(error, Math.abs(values[i] - fast[i]));
    }
    assertTrue(error < 25, "residual wander " + error);
  }

  @Test
  void heart_rate_is_found_on_a_synthetic_rhythm() {
    double fs = 500;
    int n = (int) (30 * fs);
    double[] ecg = new double[n];
    double rr = 60.0 / 75; // 75 bpm
    for (int i = 0; i < n; i++) {
      double t = i / fs;
      double beat = t % rr;
      double qrs = beat < 0.04 ? 1500 * Math.sin(beat / 0.04 * Math.PI) : 0;
      double tWave = beat > 0.2 && beat < 0.4 ? 250 * Math.sin((beat - 0.2) / 0.2 * Math.PI) : 0;
      ecg[i] = qrs + tWave + 20 * Math.sin(2 * Math.PI * 0.3 * t);
    }
    Double bpm = HeartRate.estimate(ecg, fs);
    assertNotNull(bpm);
    assertEquals(75, bpm, 1.5);

    assertNull(HeartRate.estimate(new double[(int) fs], fs), "too short");
    assertNull(HeartRate.estimate(new double[n], fs), "flat line");
  }

  private static double amplitude(double[] values, int from, int to) {
    double min = Double.MAX_VALUE;
    double max = -Double.MAX_VALUE;
    for (int i = from; i < to; i++) {
      min = Math.min(min, values[i]);
      max = Math.max(max, values[i]);
    }
    return (max - min) / 2;
  }

  private static double[] sine(double hz, double fs, int n, double offset) {
    double[] values = new double[n];
    for (int i = 0; i < n; i++) {
      values[i] = offset + Math.sin(2 * Math.PI * hz * i / fs);
    }
    return values;
  }

  @Test
  void the_high_pass_removes_the_level_and_the_slow_waves_without_shifting_the_fast_ones() {
    double fs = 250;
    int n = (int) (40 * fs);
    SignalFilter filter = SignalFilter.band(0.5, 0, 0);
    int margin = filter.margin(fs);
    // a constant level disappears, with no transient at the ends
    double[] level = new double[n];
    java.util.Arrays.fill(level, 300);
    filter.apply(level, n, fs);
    assertEquals(0, amplitude(level, 0, n), 1e-6);
    assertEquals(0, level[n / 2], 1e-6);
    // 10 Hz passes unchanged and in phase, 0.05 Hz is removed, the cut-off is at -6 dB (two passes)
    double[] fast = sine(10, fs, n, 300);
    double[] reference = sine(10, fs, n, 0);
    filter.apply(fast, n, fs);
    for (int i = margin; i < n - margin; i += 97) {
      assertEquals(reference[i], fast[i], 0.01);
    }
    double[] slow = sine(0.05, fs, n, 0);
    filter.apply(slow, n, fs);
    assertTrue(amplitude(slow, margin, n - margin) < 0.001);
    double[] cut = sine(0.5, fs, n, 0);
    filter.apply(cut, n, fs);
    assertEquals(0.5, amplitude(cut, margin, n - margin), 0.02);
  }

  @Test
  void the_narrow_notch_removes_the_mains_and_its_harmonics_and_keeps_their_neighbors() {
    double fs = 1000;
    int n = (int) (10 * fs);
    SignalFilter filter = SignalFilter.band(0, 0, 50);
    int margin = filter.margin(fs);
    for (double hz : new double[] {50, 100, 150}) {
      double[] mains = sine(hz, fs, n, 0);
      filter.apply(mains, n, fs);
      assertTrue(amplitude(mains, margin, n - margin) < 0.02, hz + " Hz removed");
    }
    for (double hz : new double[] {10, 40, 70, 200}) {
      double[] kept = sine(hz, fs, n, 0);
      double[] reference = sine(hz, fs, n, 0);
      filter.apply(kept, n, fs);
      assertEquals(1, amplitude(kept, margin, n - margin), 0.06, hz + " Hz kept");
      assertEquals(reference[n / 2 + 3], kept[n / 2 + 3], 0.08, hz + " Hz in phase");
    }
    // a single notch leaves the harmonics, and harmonics beyond half the sampling rate are skipped
    double[] second = sine(100, fs, n, 0);
    new SignalFilter(false, 0, 0, 50, 1).apply(second, n, fs);
    assertEquals(1, amplitude(second, margin, n - margin), 0.06);
    double[] low = sine(10, 120, 1200, 0);
    SignalFilter.band(0, 0, 50).apply(low, 1200, 120);
    assertEquals(1, amplitude(low, 300, 900), 0.06);
  }

  @Test
  void the_ecg_filters_are_unchanged_by_the_trace_ones() {
    SignalFilter ecg = new SignalFilter(true, 40, 50);
    assertEquals(0, ecg.highPassHz());
    assertEquals(0, ecg.notchHarmonics());
    assertEquals(ecg, ecg.withHighPass(0));
    assertFalse(SignalFilter.band(0.5, 0, 0).isIdentity());
    assertTrue(SignalFilter.band(0, 0, 0).isIdentity());
  }

  @Test
  void a_channel_gets_its_type_from_the_recording_its_group_and_its_name() {
    WaveProfile sleep = WaveProfile.SLEEP_EEG;
    assertEquals(ChannelType.EEG, ChannelType.of(sleep, "EEG", "C3-A2", true));
    assertEquals(ChannelType.EOG, ChannelType.of(sleep, "EOG", "El1", true));
    assertEquals(ChannelType.EMG, ChannelType.of(sleep, "EMG", "Chin", true));
    assertEquals(ChannelType.EOG, ChannelType.of(sleep, null, "E1-M2", true));
    assertEquals(ChannelType.EOG, ChannelType.of(sleep, null, "LOC", true));
    assertEquals(ChannelType.EMG, ChannelType.of(sleep, null, "Chin1-Chin2", true));
    assertEquals(ChannelType.ECG, ChannelType.of(sleep, null, "ECG II", true));
    assertEquals(ChannelType.EEG, ChannelType.of(sleep, null, "F3", true));
    assertEquals(ChannelType.EEG, ChannelType.of(sleep, null, "E", true));
    assertEquals(ChannelType.OTHER, ChannelType.of(sleep, null, "SpO2", false));
    assertEquals(ChannelType.EMG, ChannelType.of(WaveProfile.EMG, null, "Biceps L", true));
    assertEquals(ChannelType.EOG, ChannelType.of(WaveProfile.EOG, null, "x", true));
    assertEquals(ChannelType.OTHER, ChannelType.of(WaveProfile.RESPIRATION, null, "x", true));
    // defaults: routine EEG 0.5-70 Hz, sleep EEG 0.3-35 Hz and chin EMG 10-100 Hz, a needle EMG raw
    assertEquals(
        SignalFilter.band(0.5, 70, 0), ChannelType.EEG.defaultFilter(WaveProfile.ROUTINE_EEG));
    assertEquals(SignalFilter.band(0.3, 35, 0), ChannelType.EEG.defaultFilter(sleep));
    assertEquals(SignalFilter.band(10, 100, 0), ChannelType.EMG.defaultFilter(sleep));
    assertTrue(ChannelType.EMG.defaultFilter(WaveProfile.EMG).isIdentity());
    assertEquals(SignalFilter.band(0, 35, 0), ChannelType.EOG.defaultFilter(WaveProfile.EOG));
    assertTrue(ChannelType.OTHER.defaultFilter(sleep).isIdentity());
  }
}
