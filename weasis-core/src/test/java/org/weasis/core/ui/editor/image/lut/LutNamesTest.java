/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.editor.image.lut;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import org.weasis.core.Messages;
import org.weasis.opencv.op.lut.ByteLut;
import org.weasis.opencv.op.lut.ColorLut;
import org.weasis.opencv.op.lut.LutShape;

class LutNamesTest {

  @Test
  void identityAndGrayLutsHaveATranslatedName() {
    assertEquals(
        Messages.getString("ColorLut.image"), LutNames.displayName(ColorLut.IMAGE.getByteLut()));
    assertEquals(
        Messages.getString("ColorLut.gray"), LutNames.displayName(ColorLut.GRAY.getByteLut()));
  }

  @Test
  void otherLutsKeepTheirName() {
    ByteLut lut = new ByteLut("Site LUT", null); // NON-NLS
    assertEquals("Site LUT", LutNames.displayName(lut));
  }

  /** In English the translated name is the one of the library, the one the menu ids come from. */
  @Test
  void everyPredefinedShapeHasAName() {
    for (LutShape shape : LutShape.getAllPredefined()) {
      assertEquals(shape.toString(), LutNames.displayName(shape));
    }
  }

  @Test
  void aShapeNamedByTheImageKeepsItsName() {
    LutShape shape = new LutShape(LutShape.Function.LINEAR, "Site curve");
    assertEquals("Site curve", LutNames.displayName(shape));
  }
}
