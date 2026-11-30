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

import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;

/**
 * The kind of recording a waveform object holds, which sets how the viewer displays it: on ECG
 * paper with the ECG tools (heart rate, intervals, 12-lead formats), or as plain traces, one row
 * per channel. The profile comes from the SOP Class, since two classes may share a Modality without
 * sharing their defaults (routine and sleep EEG), and from the Modality when the SOP Class is not a
 * known one.
 */
public enum WaveProfile {
  ECG(Layout.PAPER, true, 0),
  HEMODYNAMIC(Layout.PAPER, true, 0),
  ELECTROPHYSIOLOGY(Layout.PAPER, true, 0),
  RESPIRATION(Layout.TRACE, false, 0),
  ROUTINE_EEG(Layout.TRACE, false, 10),
  SLEEP_EEG(Layout.TRACE, false, 30),
  EMG(Layout.TRACE, false, 0),
  EOG(Layout.TRACE, false, 0),
  BODY_POSITION(Layout.TRACE, false, 0);

  /** How the channels are laid out. */
  public enum Layout {
    /** Millimeter paper, leads in the columns of a format. */
    PAPER,
    /** One row per channel over the whole width, no paper grid. */
    TRACE
  }

  /** The modalities of the waveform objects the viewer displays. */
  static final String[] MODALITIES = {
    "ECG", "HD", "EPS", "RESP", "EEG", "EMG", "EOG", "POS" // NON-NLS
  };

  private final Layout layout;
  private final boolean ecgTools;
  private final double defaultPageSeconds;

  WaveProfile(Layout layout, boolean ecgTools, double defaultPageSeconds) {
    this.layout = layout;
    this.ecgTools = ecgTools;
    this.defaultPageSeconds = defaultPageSeconds;
  }

  /**
   * The seconds of signal a recording opens with across the view: a page of 10 s for a routine EEG,
   * of 30 s (an epoch) for a sleep recording, 0 elsewhere (the whole recording, or the usual time
   * scale when it is short).
   */
  public double getDefaultPageSeconds() {
    return defaultPageSeconds;
  }

  public Layout getLayout() {
    return layout;
  }

  /**
   * Whether the tools made for a cardiac signal apply: the heart rate estimate, the interval
   * summary, the 12-lead formats and the Cabrera sequence.
   */
  public boolean hasEcgTools() {
    return ecgTools;
  }

  /** The profile of a waveform object, from its SOP Class then its Modality. */
  public static WaveProfile of(Attributes attributes) {
    if (attributes == null) {
      return ECG;
    }
    return of(attributes.getString(Tag.SOPClassUID), attributes.getString(Tag.Modality));
  }

  /**
   * The profile of a SOP Class, or of a Modality when the SOP Class is null or not a known waveform
   * class; {@link #ECG} when neither is known.
   */
  public static WaveProfile of(String sopClassUID, String modality) {
    WaveProfile profile = ofSopClass(sopClassUID);
    if (profile == null) {
      profile = ofModality(modality);
    }
    return profile == null ? ECG : profile;
  }

  private static WaveProfile ofSopClass(String sopClassUID) {
    if (sopClassUID == null) {
      return null;
    }
    return switch (sopClassUID) {
      case UID.TwelveLeadECGWaveformStorage,
          UID.GeneralECGWaveformStorage,
          UID.AmbulatoryECGWaveformStorage,
          UID.General32bitECGWaveformStorage ->
          ECG;
      case UID.HemodynamicWaveformStorage -> HEMODYNAMIC;
      case UID.CardiacElectrophysiologyWaveformStorage -> ELECTROPHYSIOLOGY;
      case UID.RespiratoryWaveformStorage, UID.MultichannelRespiratoryWaveformStorage ->
          RESPIRATION;
      case UID.RoutineScalpElectroencephalogramWaveformStorage -> ROUTINE_EEG;
      case UID.SleepElectroencephalogramWaveformStorage -> SLEEP_EEG;
      case UID.ElectromyogramWaveformStorage -> EMG;
      case UID.ElectrooculogramWaveformStorage -> EOG;
      case UID.BodyPositionWaveformStorage -> BODY_POSITION;
      default -> null;
    };
  }

  private static WaveProfile ofModality(String modality) {
    if (modality == null) {
      return null;
    }
    return switch (modality) {
      case "ECG" -> ECG; // NON-NLS
      case "HD" -> HEMODYNAMIC; // NON-NLS
      case "EPS" -> ELECTROPHYSIOLOGY; // NON-NLS
      case "RESP" -> RESPIRATION; // NON-NLS
      case "EEG" -> ROUTINE_EEG; // NON-NLS
      case "EMG" -> EMG; // NON-NLS
      case "EOG" -> EOG; // NON-NLS
      case "POS" -> BODY_POSITION; // NON-NLS
      default -> null;
    };
  }
}
