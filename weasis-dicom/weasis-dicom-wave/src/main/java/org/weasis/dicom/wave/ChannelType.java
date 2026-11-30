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

/**
 * The kind of signal of a channel displayed as a trace, which picks its display filters: an EEG, an
 * eye movement and a muscle do not share their pass band, and a sleep recording holds all three.
 */
public enum ChannelType {
  EEG("EEG"), // NON-NLS
  SEEG("SEEG"), // NON-NLS
  EOG("EOG"), // NON-NLS
  EMG("EMG"), // NON-NLS
  ECG("ECG"), // NON-NLS
  OTHER(Messages.getString("ChannelType.other"));

  private final String label;

  ChannelType(String label) {
    this.label = label;
  }

  @Override
  public String toString() {
    return label;
  }

  /**
   * The type of a channel from the kind of recording, then from the label of its multiplex group
   * and from its name: a group or a channel named after the EOG, the EMG or the ECG, the chin and
   * leg muscles and the eye electrodes of a sleep recording (E1, E2, LOC, ROC). A channel that is
   * not a voltage is {@link #OTHER}.
   */
  public static ChannelType of(
      WaveProfile profile, String groupLabel, String name, boolean voltage) {
    if (!voltage || profile == null) {
      return OTHER;
    }
    switch (profile) {
      case EMG:
        return EMG;
      case EOG:
        return EOG;
      case ROUTINE_EEG, SLEEP_EEG:
        break;
      default:
        return OTHER;
    }
    String group = groupLabel == null ? "" : groupLabel.toUpperCase(Locale.ROOT);
    String n = name == null ? "" : name.toUpperCase(Locale.ROOT);
    if (group.contains("ECG") || n.contains("ECG") || n.contains("EKG")) { // NON-NLS
      return ECG;
    }
    if (group.contains("EMG")
        || n.contains("EMG") // NON-NLS
        || n.contains("CHIN") // NON-NLS
        || n.contains("TIB") // NON-NLS
        || n.contains("LEG")) { // NON-NLS
      return EMG;
    }
    if (group.contains("EOG")
        || n.contains("EOG") // NON-NLS
        || n.matches("^(LOC|ROC|E[LR]?\\d+)([^A-Z0-9].*)?$")) { // NON-NLS
      return EOG;
    }
    return EEG;
  }

  /**
   * The filters a channel of this type opens with in a kind of recording, until the user chooses
   * others. Routine EEG: 0.5 to 70 Hz. Sleep recording: 0.3 to 35 Hz for the EEG and the EOG, 10 to
   * 100 Hz for the EMG, 0.3 to 70 Hz for the ECG. An EOG recorded for itself keeps its slow
   * components (35 Hz low-pass only) and an EMG recorded for itself is not filtered, its band going
   * far beyond what suits a sleep recording.
   */
  public SignalFilter defaultFilter(WaveProfile profile) {
    if (profile == WaveProfile.EOG) {
      return this == EOG ? SignalFilter.band(0, 35, 0) : SignalFilter.NONE;
    }
    if (profile != WaveProfile.ROUTINE_EEG && profile != WaveProfile.SLEEP_EEG) {
      return SignalFilter.NONE;
    }
    boolean sleep = profile == WaveProfile.SLEEP_EEG;
    return switch (this) {
      case EEG -> sleep ? SignalFilter.band(0.3, 35, 0) : SignalFilter.band(0.5, 70, 0);
      case SEEG -> SignalFilter.band(0.5, 0, 0);
      case EOG -> SignalFilter.band(0.3, 35, 0);
      case EMG -> SignalFilter.band(10, 100, 0);
      case ECG -> SignalFilter.band(0.3, 70, 0);
      case OTHER -> SignalFilter.NONE;
    };
  }
}
