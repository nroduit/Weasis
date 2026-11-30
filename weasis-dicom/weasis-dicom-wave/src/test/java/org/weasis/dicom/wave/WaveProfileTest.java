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
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;
import org.dcm4che3.data.VR;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.weasis.dicom.wave.WaveProfile.Layout;

@DisplayNameGeneration(ReplaceUnderscores.class)
class WaveProfileTest {

  @Test
  void the_sop_class_picks_the_profile() {
    assertEquals(WaveProfile.ECG, WaveProfile.of(UID.TwelveLeadECGWaveformStorage, null));
    assertEquals(WaveProfile.ECG, WaveProfile.of(UID.General32bitECGWaveformStorage, null));
    assertEquals(WaveProfile.HEMODYNAMIC, WaveProfile.of(UID.HemodynamicWaveformStorage, null));
    assertEquals(
        WaveProfile.ELECTROPHYSIOLOGY,
        WaveProfile.of(UID.CardiacElectrophysiologyWaveformStorage, null));
    assertEquals(WaveProfile.RESPIRATION, WaveProfile.of(UID.RespiratoryWaveformStorage, null));
    assertEquals(
        WaveProfile.RESPIRATION, WaveProfile.of(UID.MultichannelRespiratoryWaveformStorage, null));
    assertEquals(
        WaveProfile.ROUTINE_EEG,
        WaveProfile.of(UID.RoutineScalpElectroencephalogramWaveformStorage, null));
    assertEquals(
        WaveProfile.SLEEP_EEG, WaveProfile.of(UID.SleepElectroencephalogramWaveformStorage, null));
    assertEquals(WaveProfile.EMG, WaveProfile.of(UID.ElectromyogramWaveformStorage, null));
    assertEquals(WaveProfile.EOG, WaveProfile.of(UID.ElectrooculogramWaveformStorage, null));
    assertEquals(WaveProfile.BODY_POSITION, WaveProfile.of(UID.BodyPositionWaveformStorage, null));
  }

  @Test
  void routine_and_sleep_eeg_share_a_modality_but_not_a_profile() {
    String eeg = "EEG"; // NON-NLS
    assertEquals(
        WaveProfile.ROUTINE_EEG,
        WaveProfile.of(UID.RoutineScalpElectroencephalogramWaveformStorage, eeg));
    assertEquals(
        WaveProfile.SLEEP_EEG, WaveProfile.of(UID.SleepElectroencephalogramWaveformStorage, eeg));
  }

  @Test
  void the_modality_is_the_fallback_of_an_unknown_sop_class() {
    assertEquals(WaveProfile.ROUTINE_EEG, WaveProfile.of(null, "EEG")); // NON-NLS
    assertEquals(WaveProfile.RESPIRATION, WaveProfile.of("1.2.3", "RESP")); // NON-NLS
    assertEquals(WaveProfile.BODY_POSITION, WaveProfile.of("1.2.3", "POS")); // NON-NLS
    assertEquals(WaveProfile.ECG, WaveProfile.of("1.2.3", "XX")); // NON-NLS
    assertEquals(WaveProfile.ECG, WaveProfile.of(null, null));
    assertEquals(WaveProfile.ECG, WaveProfile.of(null));
  }

  @Test
  void every_routed_modality_has_a_profile_of_its_own() {
    for (String modality : new WaveElementFactory().getModalities()) {
      WaveProfile profile = WaveProfile.of(null, modality);
      assertNotNull(profile, modality);
      assertEquals("ECG".equals(modality), profile == WaveProfile.ECG, modality); // NON-NLS
    }
  }

  @Test
  void each_kind_of_recording_keeps_its_own_settings() {
    for (WaveProfile profile : WaveProfile.values()) {
      // the cardiac profiles share the filters they always had
      assertEquals(
          profile.hasEcgTools() ? "" : "." + profile.name(), WaveView.filterKeySuffix(profile));
    }
    // a page of 10 s for a routine EEG, an epoch of 30 s for a sleep recording
    assertEquals(10, WaveProfile.ROUTINE_EEG.getDefaultPageSeconds());
    assertEquals(30, WaveProfile.SLEEP_EEG.getDefaultPageSeconds());
    assertEquals(0, WaveProfile.ECG.getDefaultPageSeconds());
    assertEquals(0, WaveProfile.EMG.getDefaultPageSeconds());
  }

  @Test
  void the_profile_is_read_from_the_object() {
    Attributes dcm = new Attributes();
    dcm.setString(Tag.SOPClassUID, VR.UI, UID.SleepElectroencephalogramWaveformStorage);
    dcm.setString(Tag.Modality, VR.CS, "EEG"); // NON-NLS
    assertEquals(WaveProfile.SLEEP_EEG, WaveProfile.of(dcm));
  }

  @Test
  void the_ecg_tools_and_the_paper_stay_with_the_cardiac_profiles() {
    for (WaveProfile profile : WaveProfile.values()) {
      boolean cardiac =
          profile == WaveProfile.ECG
              || profile == WaveProfile.HEMODYNAMIC
              || profile == WaveProfile.ELECTROPHYSIOLOGY;
      assertEquals(cardiac, profile.hasEcgTools(), profile.name());
      assertEquals(cardiac ? Layout.PAPER : Layout.TRACE, profile.getLayout(), profile.name());
    }
    assertTrue(WaveProfile.ECG.hasEcgTools());
    assertFalse(WaveProfile.ROUTINE_EEG.hasEcgTools());
  }
}
