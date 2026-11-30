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

import java.util.Locale;
import java.util.Map;
import org.pf4j.Extension;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.ui.editor.SeriesViewer;
import org.weasis.core.ui.editor.ViewContextContributor;

/**
 * Tells what the selected waveform viewer shows: the kind of recording, whether it is laid out on
 * ECG paper or as traces, and whether the ECG tools (intervals, 12-lead formats) apply.
 */
@Extension
public class WaveContextContributor implements ViewContextContributor {

  /** The kind of recording: ecg, hemodynamic, routine_eeg, sleep_eeg... */
  public static final String PROFILE = "wave.profile"; // NON-NLS

  /** {@code paper} or {@code trace}. */
  public static final String LAYOUT = "wave.layout"; // NON-NLS

  /** Whether the intervals, the heart rate and the 12-lead formats apply. */
  public static final String ECG_TOOLS = "wave.ecgTools"; // NON-NLS

  @Override
  public void contribute(SeriesViewer<?> viewer, MediaSeries<?> series, Map<String, Object> facts) {
    if (viewer instanceof WaveContainer container
        && container.getWaveView() != null
        && container.getWaveView().getDicomObject() != null) {
      WaveView view = container.getWaveView();
      facts.put(PROFILE, view.getProfile().name().toLowerCase(Locale.ROOT));
      facts.put(LAYOUT, view.isTraceLayout() ? "trace" : "paper"); // NON-NLS
      facts.put(ECG_TOOLS, view.hasEcgTools());
    }
  }
}
