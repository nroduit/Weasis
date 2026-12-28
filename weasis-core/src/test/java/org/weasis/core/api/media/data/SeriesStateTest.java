/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.api.media.data;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(ReplaceUnderscores.class)
class SeriesStateTest {

  private static int center(SeriesState state) {
    BufferedImage image = new BufferedImage(20, 20, BufferedImage.TYPE_INT_ARGB);
    Graphics2D g = image.createGraphics();
    state.paintOpenMark(g, 0, 0, 20);
    g.dispose();
    return image.getRGB(10, 10);
  }

  @Test
  void the_count_shows_what_is_announced_while_images_are_missing() {
    assertAll(
        () -> assertEquals("12", new SeriesState(false, false, null, 12, 0).countLabel()),
        () -> assertEquals("12", new SeriesState(false, false, null, 12, 12).countLabel()),
        () -> assertEquals("3/12", new SeriesState(false, false, null, 3, 12).countLabel()),
        () -> assertEquals("0/12", new SeriesState(false, false, null, 0, 12).countLabel()),
        () -> assertNull(new SeriesState(false, false, null, 0, 0).countLabel()));
  }

  @Test
  void a_part_of_a_split_series_has_a_label() {
    assertAll(
        () -> assertEquals("#2", new SeriesState(false, false, 2, 1, 0).splitLabel()),
        () -> assertNull(new SeriesState(false, false, null, 1, 0).splitLabel()));
  }

  // The colors come from the theme, which the unit tests do not load
  @Test
  void only_an_open_series_is_marked() {
    assertAll(
        () -> assertEquals(0, center(new SeriesState(false, false, null, 1, 0))),
        () -> assertNotEquals(0, center(new SeriesState(true, false, null, 1, 0))));
  }
}
