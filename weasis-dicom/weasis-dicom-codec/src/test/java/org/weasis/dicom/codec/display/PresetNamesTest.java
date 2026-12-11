/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.codec.display;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.dcm4che3.img.lut.PresetWindowLevel;
import org.junit.jupiter.api.Test;
import org.weasis.dicom.codec.Messages;
import org.weasis.opencv.op.lut.LutShape;

class PresetNamesTest {

  private static PresetWindowLevel preset(String name) {
    return new PresetWindowLevel(name, 400.0, 40.0, LutShape.LINEAR);
  }

  @Test
  void thePresetsNamedByTheLibraryAreTranslatedWhereTheyAreShown() {
    assertAll(
        () ->
            assertEquals(
                Messages.getString("PresetNames.auto_level"),
                PresetNames.displayName(preset("Auto Level [Image]"))),
        () ->
            assertEquals(
                Messages.format("PresetNames.unnamed", "2"),
                PresetNames.displayName(preset("Default 2 [DICOM]"))),
        () ->
            assertEquals(
                "Auto Level [Image]", PresetNames.englishName(preset("Auto Level [Image]"))));
  }

  @Test
  void thePresetNamedByTheImageKeepsItsName() {
    assertEquals("AVEC I.V. [DICOM]", PresetNames.displayName(preset("AVEC I.V. [DICOM]")));
  }
}
