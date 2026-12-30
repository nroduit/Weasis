/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.api.util;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class OutlinedTextCacheTest {

  private static final Font FONT = new Font(Font.DIALOG, Font.BOLD, 13);

  private static BufferedImage canvas() {
    return new BufferedImage(400, 120, BufferedImage.TYPE_INT_RGB);
  }

  private static Graphics2D graphics(BufferedImage image, double scale) {
    Graphics2D g = image.createGraphics();
    g.setColor(new Color(60, 90, 120));
    g.fillRect(0, 0, image.getWidth(), image.getHeight());
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.setRenderingHint(
        RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    g.scale(scale, scale);
    g.setFont(FONT);
    return g;
  }

  /**
   * The edges that fall exactly on a sample row of the antialiasing may round to the other side in
   * the image of the cache, with the fonts of some systems and a fractional scale only: some tens
   * of pixels at most, when a text a quarter of a pixel aside changes more than five hundred.
   */
  private static final int ROUNDING_PIXELS = 150;

  /** The number of pixels with a visible difference of a color channel between two images. */
  private static int difference(BufferedImage a, BufferedImage b) {
    int pixels = 0;
    for (int y = 0; y < a.getHeight(); y++) {
      for (int x = 0; x < a.getWidth(); x++) {
        int max = 0;
        for (int shift = 0; shift <= 16; shift += 8) {
          int da = (a.getRGB(x, y) >> shift) & 0xff;
          int db = (b.getRGB(x, y) >> shift) & 0xff;
          max = Math.max(max, Math.abs(da - db));
        }
        if (max > 3) {
          pixels++;
        }
      }
    }
    return pixels;
  }

  @ParameterizedTest
  @CsvSource({"10, 30, 1", "10.5, 28.5, 1", "10, 30.25, 2", "10, 30, 1.5"})
  void aTextFromTheCacheLooksLikeTheTextDrawnDirectly(float x, float y, double scale) {
    OutlinedTextCache cache = new OutlinedTextCache(1_000_000);
    String text = "Window/Level: 500/100 \u00e9";
    BufferedImage direct = canvas();
    Graphics2D g = graphics(direct, scale);
    FontTools.paintOutline(g, text, x, y, Color.WHITE);
    g.dispose();
    for (int i = 0; i < 2; i++) {
      BufferedImage cached = canvas();
      g = graphics(cached, scale);
      assertTrue(cache.paint(g, text, x, y, Color.WHITE));
      assertEquals(scale, g.getTransform().getScaleX());
      g.dispose();
      int allowed = scale == Math.rint(scale) ? 0 : ROUNDING_PIXELS;
      int difference = difference(direct, cached);
      assertTrue(difference <= allowed, difference + " pixels differ");
    }
    assertEquals(1, cache.size());
  }

  @ParameterizedTest
  @CsvSource({"1", "1.5", "2"})
  void aTextAQuarterOfAPixelAsideIsToldApart(double scale) {
    OutlinedTextCache cache = new OutlinedTextCache(1_000_000);
    String text = "Window/Level: 500/100 \u00e9";
    BufferedImage direct = canvas();
    Graphics2D g = graphics(direct, scale);
    FontTools.paintOutline(g, text, 10f, 30f, Color.WHITE);
    g.dispose();
    BufferedImage cached = canvas();
    g = graphics(cached, scale);
    assertTrue(cache.paint(g, text, (float) (10 + 0.25 / scale), 30f, Color.WHITE));
    g.dispose();
    int difference = difference(direct, cached);
    assertTrue(difference > 2 * ROUNDING_PIXELS, difference + " pixels differ");
  }

  @Test
  void theOldestTextsLeaveWhenTheImagesTakeTooMuchRoom() {
    OutlinedTextCache cache = new OutlinedTextCache(20_000);
    Graphics2D g = graphics(canvas(), 1);
    for (int i = 0; i < 200; i++) {
      cache.paint(g, "Image: " + i, 10, 30, Color.WHITE);
    }
    g.dispose();
    assertTrue(cache.size() > 1 && cache.size() < 40, "size of " + cache.size());
  }

  @Test
  void aRotatedOrAVeryLargeTextIsLeftToTheShapes() {
    OutlinedTextCache cache = new OutlinedTextCache(20_000);
    Graphics2D large = graphics(canvas(), 8);
    Graphics2D rotated = graphics(canvas(), 1);
    rotated.rotate(0.3);
    assertAll(
        () -> assertFalse(cache.paint(large, "Image: 1", 1, 5, Color.WHITE)),
        () -> assertFalse(cache.paint(rotated, "Image: 1", 10, 30, Color.WHITE)),
        () -> assertEquals(0, cache.size()));
    large.dispose();
    rotated.dispose();
  }
}
