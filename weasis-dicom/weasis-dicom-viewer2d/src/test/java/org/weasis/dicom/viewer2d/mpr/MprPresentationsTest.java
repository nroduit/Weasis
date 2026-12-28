/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.viewer2d.mpr;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.weasis.core.api.image.lut.ColorMapRegistry;
import org.weasis.core.api.service.WProperties;
import org.weasis.core.ui.editor.image.ViewState.ViewPresentation;
import org.weasis.dicom.codec.vps.MprPresentation.Display;
import org.weasis.opencv.op.lut.ColorLut;
import org.weasis.opencv.op.lut.colormap.ColorMap;

/** Which gray levels and colors a presentation state gives to a view. */
class MprPresentationsTest {
  private static final String HUE = ColorLut.HUE.getName();
  private static final String IMAGE = ColorLut.IMAGE.getName();

  @TempDir Path folder;
  private ColorMapRegistry registry;

  @BeforeEach
  void useAnEmptyRegistry() {
    registry = new ColorMapRegistry(folder.resolve("maps.json"), null); // NON-NLS
    ColorMapRegistry.useInstance(registry);
  }

  @AfterEach
  void leaveIt() {
    ColorMapRegistry.useInstance(null);
  }

  private static ViewPresentation kept(String colorMap, boolean invert) {
    return ViewPresentation.DEFAULT.withGrayLevels(400.0, 40.0, "LINEAR", colorMap, invert);
  }

  /** The colors of a file: the table alone, under the name of the state. */
  private static ColorMap palette(ColorLut lut) {
    return ColorMap.fromBgrTable("My view", lut.getByteLut().lutTable()) // NON-NLS
        .withId("dicom.1.2.3"); // NON-NLS
  }

  private static Display display(ColorMap map) {
    return new Display(400.0, 40.0, null, false, map);
  }

  @Test
  void savingIsOffUnlessItIsTurnedOn() {
    WProperties preferences = new WProperties();
    assertFalse(MprPresentations.isSavingEnabled(preferences));
    preferences.setProperty(MprPresentations.P_SAVE, "true");
    assertTrue(MprPresentations.isSavingEnabled(preferences));
  }

  @Test
  void theColorMapWeasisNamedIsUsedWhenItShowsTheColorsOfTheState() {
    ViewPresentation own = kept(HUE, false);
    assertSame(own, MprPresentations.withDisplay(own, true, display(palette(ColorLut.HUE))));
    assertTrue(registry.findById("dicom.1.2.3").isEmpty(), "no copy of a map that exists");
  }

  @Test
  void theColorsOfTheStateWinOverAnotherName() {
    ColorMap red = palette(ColorLut.RED);
    ViewPresentation read = MprPresentations.withDisplay(kept(HUE, true), true, display(red));
    assertAll(
        () -> assertEquals("dicom.1.2.3", read.colorMap()),
        () -> assertFalse(read.invert(), "the palette is the one shown"),
        () -> assertEquals(red, registry.findById("dicom.1.2.3").orElseThrow()));
  }

  @Test
  void anInvertedMapIsRecognized() {
    Display inverted = new Display(400.0, 40.0, null, true, palette(ColorLut.HUE));
    ViewPresentation own = kept(HUE, true);
    assertSame(own, MprPresentations.withDisplay(own, true, inverted));
  }

  @Test
  void aStateInGrayLevelsRemovesTheColorMapOfTheView() {
    ViewPresentation read = MprPresentations.withDisplay(kept(HUE, false), false, display(null));
    assertEquals(IMAGE, read.colorMap());
  }

  @Test
  void aStateWithoutWindowKeepsTheOneOfTheView() {
    ViewPresentation read =
        MprPresentations.withDisplay(
            kept(IMAGE, false), false, new Display(null, null, null, true, null));
    assertAll(
        () -> assertEquals(400.0, read.window()),
        () -> assertEquals("LINEAR", read.lutShape()),
        () -> assertTrue(read.invert()));
  }
}
