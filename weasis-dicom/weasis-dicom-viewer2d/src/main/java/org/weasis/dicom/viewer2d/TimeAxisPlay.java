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

import org.weasis.core.api.gui.util.CineTimeline;
import org.weasis.core.api.setting.CoreSettings;
import org.weasis.dicom.codec.TimeAxis;

/** How a time axis is played and followed: the timing of its loop, the phase closest in time. */
final class TimeAxisPlay {

  private TimeAxisPlay() {}

  /**
   * The loop over the phases of a series. The gaps between the phases keep their proportions at the
   * mean rate asked for, since a perfusion of a minute played in real time is too slow; a gated
   * series plays at its real rate, and an axis without times at the rate asked for.
   *
   * @param rate the mean number of phases per second
   */
  static CineTimeline timeline(TimeAxis axis, double rate) {
    double mean =
        CineTimeline.isValidRate(rate) ? rate : CoreSettings.TIME_CINE_RATE.defaultValue();
    double[] durations = axis.durations();
    if (durations == null) {
      return CineTimeline.constant(axis.size(), mean);
    }
    if (axis.kind() != TimeAxis.Kind.CARDIAC) {
      double sum = 0;
      for (double d : durations) {
        sum += d;
      }
      double scale = (1000.0 / mean) / (sum / durations.length);
      for (int i = 0; i < durations.length; i++) {
        durations[i] *= scale;
      }
    }
    return CineTimeline.variable(durations);
  }

  /** The 1-based phase of an axis closest to a position on it. */
  static int nearestPhase(TimeAxis axis, double offset) {
    double[] offsets = axis.offsets();
    int best = 0;
    for (int i = 1; i < offsets.length; i++) {
      if (Math.abs(offsets[i] - offset) < Math.abs(offsets[best] - offset)) {
        best = i;
      }
    }
    return best + 1;
  }
}
