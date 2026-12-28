/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.main;

import javax.swing.JProgressBar;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.SeriesImporter;

/**
 * The transfer of a series as its button shows it.
 *
 * @param done the instances received
 * @param total the instances to receive, 0 when unknown
 */
record Transfer(State state, int done, int total) {

  enum State {
    /** Never started. */
    IDLE,
    /** Asked for, behind the series being downloaded. */
    QUEUED,
    RUNNING,
    /** Stopped after some instances. */
    PAUSED,
    /** Ended without some instances. */
    MISSING
  }

  /** The transfer of the series, null when it has none: local files, or a finished download. */
  static Transfer of(MediaSeries<?> series) {
    SeriesImporter loader = series == null ? null : series.getSeriesLoader();
    JProgressBar bar = loader == null ? null : loader.getProgressBar();
    if (bar == null || !(bar.isVisible() || loader.isIncomplete())) {
      return null;
    }
    int done = bar.getValue();
    // The bar has its maximum once the instances are listed, just before the first one is counted
    int total = bar.isIndeterminate() || done == 0 ? 0 : bar.getMaximum();
    State state;
    if (loader.isIncomplete()) {
      state = State.MISSING;
    } else if (loader.isStopped()) {
      state = done > 0 ? State.PAUSED : State.IDLE;
    } else {
      state = loader.isQueued() ? State.QUEUED : State.RUNNING;
    }
    return new Transfer(state, done, total);
  }

  boolean isMeasured() {
    return total > 0 || done == 0;
  }

  /** From 0 to 1, 0 when unknown. */
  double fraction() {
    return total <= 0 ? 0 : Math.clamp((double) done / total, 0.0, 1.0);
  }

  /** Stops the transfer of a series, or starts it again ahead of the others. */
  static void toggle(MediaSeries<?> series) {
    SeriesImporter loader = series.getSeriesLoader();
    if (loader == null) {
      return;
    }
    if (loader.isStopped() || loader.isIncomplete()) {
      loader.resume();
    } else {
      loader.stop();
    }
  }
}
