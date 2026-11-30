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

import org.weasis.core.api.setting.Setting;
import org.weasis.core.api.setting.SettingType;

/** The settings of the waveform viewer that are not a state of the display. */
public final class WaveSettings {

  private static final String GROUP = "weasis-dicom-wave"; // NON-NLS

  /** The QT correction listed first with the intervals and carried by an ECG report. */
  public static final Setting<String> QTC_FORMULA =
      Setting.builder(SettingType.STRING, GROUP, "weasis.wave.qtc.formula", "bazett") // NON-NLS
          .since("5.0") // NON-NLS
          .description(
              "Reference QT correction of the ECG: bazett, fridericia, framingham or hodges")
          .declare();

  /** The paper of the leads on the screen. */
  public static final Setting<String> PAPER_TONE =
      Setting.builder(SettingType.STRING, GROUP, "weasis.wave.paper.tone", "theme") // NON-NLS
          .since("5.0") // NON-NLS
          .description(
              "Paper of the waveforms on the screen: theme (dark with a dark theme), light or"
                  + " dark; a printed or exported page is always light")
          .declare();

  private WaveSettings() {}
}
