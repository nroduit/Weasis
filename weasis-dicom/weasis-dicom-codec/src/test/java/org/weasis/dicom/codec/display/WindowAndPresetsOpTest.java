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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.dcm4che3.img.lut.PresetWindowLevel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.gui.util.ActionW;
import org.weasis.core.api.image.ImageOpEvent;
import org.weasis.core.api.image.ImageOpEvent.OpEvent;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.opencv.op.lut.LutShape;

/** A series where each image has its own window, as many MR series. */
@DisplayNameGeneration(ReplaceUnderscores.class)
class WindowAndPresetsOpTest {

  private final PresetWindowLevel firstPreset =
      new PresetWindowLevel("Algo1", 95.0, 35.0, LutShape.LINEAR);
  private final PresetWindowLevel middlePreset =
      new PresetWindowLevel("Algo1", 660.0, 298.0, LutShape.LINEAR);
  private final DicomImageElement middle = image(middlePreset);
  private final WindowAndPresetsOp op = new WindowAndPresetsOp();

  @BeforeEach
  void open_on_the_first_image() {
    op.handleImageOpEvent(new ImageOpEvent(OpEvent.SERIES_CHANGE, null, image(firstPreset), null));
    assertWindow(95.0, 35.0);
  }

  @Test
  void the_default_preset_is_the_one_of_the_next_image() {
    assertTrue(op.followDefaultPreset(middle));

    assertWindow(660.0, 298.0);
    assertSame(middlePreset, op.getParam(ActionW.PRESET.cmd()));
    assertEquals(true, op.getParam(ActionW.DEFAULT_PRESET.cmd()));
  }

  @Test
  void a_window_set_by_hand_is_kept() {
    op.setParam(ActionW.DEFAULT_PRESET.cmd(), false);
    op.setParam(ActionW.PRESET.cmd(), null);
    op.setParam(ActionW.WINDOW.cmd(), 1234.0);

    assertFalse(op.followDefaultPreset(middle));
    assertWindow(1234.0, 35.0);
  }

  @Test
  void a_preset_already_selected_for_the_next_image_is_kept() {
    op.setParam(ActionW.PRESET.cmd(), middlePreset);
    op.setParam(ActionW.LEVEL_MAX.cmd(), 5000.0);

    assertFalse(op.followDefaultPreset(middle));
    assertEquals(5000.0, op.getParam(ActionW.LEVEL_MAX.cmd()));
  }

  @Test
  void an_image_change_alone_keeps_the_window() {
    // The printed pages and the frozen lens rely on it
    op.handleImageOpEvent(new ImageOpEvent(OpEvent.IMAGE_CHANGE, null, middle, null));

    assertWindow(95.0, 35.0);
  }

  private void assertWindow(double window, double level) {
    assertAll(
        () -> assertEquals(window, op.getParam(ActionW.WINDOW.cmd())),
        () -> assertEquals(level, op.getParam(ActionW.LEVEL.cmd())));
  }

  private static DicomImageElement image(PresetWindowLevel preset) {
    DicomImageElement image = mock(DicomImageElement.class);
    when(image.isImageAvailable()).thenReturn(true);
    when(image.getDefaultPreset(any())).thenReturn(preset);
    when(image.containsPreset(preset)).thenReturn(true);
    return image;
  }
}
