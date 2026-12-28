/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.editor.image;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.image.util.Unit;
import org.weasis.core.api.media.data.ImageElement;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.ui.editor.image.Calibration.Source;
import org.weasis.core.ui.model.GraphicModel;

/** The user chooses where the size of the pixels comes from, and gets back to the other sources. */
@DisplayNameGeneration(ReplaceUnderscores.class)
class CalibrationSourceTest {

  /** An image whose file gives 0.5 mm pixels when {@code calibrated}, with tags kept in a map. */
  private static ImageElement image(boolean calibrated) {
    ImageElement image = mock(ImageElement.class, CALLS_REAL_METHODS);
    Map<TagW, Object> tags = new HashMap<>();
    doAnswer(
            call -> {
              tags.put(call.getArgument(0), call.getArgument(1));
              return null;
            })
        .when(image)
        .setTag(any(), any());
    doAnswer(call -> tags.get(call.<TagW>getArgument(0))).when(image).getTagValue(any());
    doAnswer(
            _ -> {
              image.setPixelSize(calibrated ? 0.5 : 1.0, calibrated ? 0.5 : 1.0);
              image.setPixelSpacingUnit(calibrated ? Unit.MILLIMETER : Unit.PIXEL);
              image.setPixelSizeCalibrationDescription(null);
              image.setPixelSizeModifiedByUser(false);
              return null;
            })
        .when(image)
        .initPixelConfiguration();
    image.initPixelConfiguration();
    return image;
  }

  @SuppressWarnings({"unchecked", "rawtypes"})
  private static ViewCanvas<?> view(ImageElement image, boolean state) {
    ViewCanvas view = mock(ViewCanvas.class);
    when(view.getImage()).thenReturn(image);
    when(view.getGraphicManager()).thenReturn(mock(GraphicModel.class));
    when(view.hasStateCalibration(image)).thenReturn(state);
    doAnswer(
            _ -> {
              image.setPixelSize(0.2, 0.2);
              image.setPixelSpacingUnit(Unit.MILLIMETER);
              image.setPixelSizeCalibrationDescription(Calibration.FROM_STATE);
              return null;
            })
        .when(view)
        .applyStateCalibration(image);
    return view;
  }

  @Test
  void only_the_sources_of_the_image_are_offered() {
    ImageElement bare = image(false);
    ImageElement calibrated = image(true);
    assertAll(
        () -> assertEquals(List.of(Source.PIXELS), Calibration.sources(view(bare, false))),
        () ->
            assertEquals(
                List.of(Source.PIXELS, Source.FILE), Calibration.sources(view(calibrated, false))),
        () ->
            assertEquals(
                List.of(Source.PIXELS, Source.FILE, Source.STATE),
                Calibration.sources(view(calibrated, true))),
        () -> assertEquals(Source.FILE, Calibration.current(calibrated)),
        () -> assertEquals(Source.PIXELS, Calibration.current(bare)));
  }

  @Test
  void looking_for_the_calibration_of_the_file_leaves_the_one_in_use() {
    ImageElement image = image(true);
    image.setPixelSize(0.3, 0.3);
    image.setPixelSizeCalibrationDescription(Calibration.MODIFIED_BY_USER);
    image.setPixelSizeModifiedByUser(true);

    assertTrue(image.hasOwnPixelSpacing());
    assertAll(
        () -> assertEquals(0.3, image.getPixelSize()),
        () -> assertTrue(image.isPixelSizeModifiedByUser()),
        () ->
            assertEquals(Calibration.MODIFIED_BY_USER, image.getPixelSizeCalibrationDescription()));
  }

  @Test
  void the_user_goes_from_a_source_to_another_and_back_to_the_manual_calibration() {
    ImageElement image = image(true);
    ViewCanvas<?> view = view(image, true);

    assertTrue(Calibration.apply(view, 0.3, Unit.MILLIMETER, false));
    assertEquals(Source.USER, Calibration.current(image));
    assertEquals(
        List.of(Source.PIXELS, Source.FILE, Source.STATE, Source.USER), Calibration.sources(view));

    assertTrue(Calibration.select(view, Source.FILE, false));
    assertAll(
        () -> assertEquals(Source.FILE, Calibration.current(image)),
        () -> assertEquals(0.5, image.getPixelSize()),
        () -> assertFalse(image.isPixelSizeModifiedByUser()),
        () -> assertFalse(Calibration.acceptsStateCalibration(image), "the file was chosen"));

    assertTrue(Calibration.select(view, Source.STATE, false));
    assertAll(
        () -> assertEquals(Source.STATE, Calibration.current(image)),
        () -> assertEquals(0.2, image.getPixelSize()),
        () -> assertTrue(Calibration.acceptsStateCalibration(image)));

    assertTrue(Calibration.select(view, Source.PIXELS, false));
    assertAll(
        () -> assertEquals(Source.PIXELS, Calibration.current(image)),
        () -> assertEquals(1.0, image.getPixelSize()),
        () -> assertEquals(Unit.PIXEL, image.getPixelSpacingUnit()));

    assertTrue(Calibration.select(view, Source.USER, false));
    assertAll(
        () -> assertEquals(Source.USER, Calibration.current(image)),
        () -> assertEquals(0.3, image.getPixelSize()),
        () -> assertTrue(image.isPixelSizeModifiedByUser()),
        () -> assertFalse(Calibration.acceptsStateCalibration(image)));
  }

  @Test
  void a_source_the_image_does_not_have_is_refused() {
    ImageElement image = image(false);
    ViewCanvas<?> view = view(image, false);
    assertAll(
        () -> assertFalse(Calibration.select(view, Source.FILE, false)),
        () -> assertFalse(Calibration.select(view, Source.STATE, false)),
        () -> assertFalse(Calibration.select(view, Source.USER, false)));
  }

  @Test
  void a_state_that_is_left_gives_back_the_choice_of_the_user() {
    ImageElement pixels = image(true);
    Calibration.select(view(pixels, false), Source.PIXELS, false);
    ImageElement manual = image(true);
    Calibration.apply(view(manual, false), 0.3, Unit.MILLIMETER, false);
    ImageElement untouched = image(true);
    // what a state does to the image of a view
    for (ImageElement image : List.of(pixels, manual, untouched)) {
      image.setPixelSize(0.2, 0.2);
      image.setPixelSpacingUnit(Unit.MILLIMETER);
      Calibration.resetToChoice(image);
    }
    assertAll(
        () -> assertEquals(Source.PIXELS, Calibration.current(pixels)),
        () -> assertEquals(Source.USER, Calibration.current(manual)),
        () -> assertEquals(0.3, manual.getPixelSize()),
        () -> assertEquals(Source.FILE, Calibration.current(untouched)),
        () -> assertEquals(0.5, untouched.getPixelSize()));
  }

  @Test
  void pixel_units_keep_the_shape_of_the_pixels() {
    ImageElement image = mock(ImageElement.class, CALLS_REAL_METHODS);
    doAnswer(
            _ -> {
              image.setPixelSize(0.4, 0.8);
              image.setPixelSpacingUnit(Unit.MILLIMETER);
              return null;
            })
        .when(image)
        .initPixelConfiguration();
    image.setPixelUnits();
    assertAll(
        () -> assertEquals(1.0, image.getPixelSizeX()),
        () -> assertEquals(2.0, image.getPixelSizeY()),
        () -> assertEquals(Unit.PIXEL, image.getPixelSpacingUnit()));
  }
}
