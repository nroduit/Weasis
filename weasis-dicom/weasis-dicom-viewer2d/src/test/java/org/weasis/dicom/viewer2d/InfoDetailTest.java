/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.viewer2d;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.image.BufferedImage;
import org.junit.jupiter.api.Test;

class InfoDetailTest {

  private static final FontMetrics METRICS =
      new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB)
          .createGraphics()
          .getFontMetrics(new Font(Font.DIALOG, Font.PLAIN, 12));

  @Test
  void theTextIsReducedWithTheSizeOfTheView() {
    assertAll(
        () -> assertEquals(InfoDetail.FULL, InfoDetail.of(400, 200, 400, 150, 80)),
        () -> assertEquals(InfoDetail.REDUCED, InfoDetail.of(399, 900, 400, 150, 80)),
        () -> assertEquals(InfoDetail.REDUCED, InfoDetail.of(900, 199, 400, 150, 80)),
        () -> assertEquals(InfoDetail.REDUCED, InfoDetail.of(200, 100, 400, 150, 80)),
        () -> assertEquals(InfoDetail.MINIMAL, InfoDetail.of(199, 900, 400, 150, 80)),
        () -> assertEquals(InfoDetail.MINIMAL, InfoDetail.of(900, 99, 400, 150, 80)));
  }

  @Test
  void theTextIsReducedWhenItsLinesDoNotFitOneAboveTheOther() {
    assertAll(
        () -> assertEquals(InfoDetail.FULL, InfoDetail.of(900, 300, 400, 300, 120)),
        () -> assertEquals(InfoDetail.REDUCED, InfoDetail.of(900, 299, 400, 300, 120)),
        () -> assertEquals(InfoDetail.MINIMAL, InfoDetail.of(900, 119, 400, 300, 120)));
  }

  @Test
  void aNumberIsLeftOutRatherThanCut() {
    int width = METRICS.stringWidth("Location: -25\u2026");
    assertAll(
        () ->
            assertEquals(
                "Location:\u2026", InfoDetail.shorten(METRICS, "Location: -253.5 mm", width)),
        () -> assertEquals("", InfoDetail.shorten(METRICS, "-253.5", width / 4)));
  }

  @Test
  void aTextTooWideIsCutWithAnEllipsisInsideTheWidth() {
    String text = "Geometry aligned to patient orientation";
    int width = METRICS.stringWidth(text) / 2;
    String cut = InfoDetail.shorten(METRICS, text, width);
    assertAll(
        () -> assertTrue(cut.endsWith("\u2026")),
        () -> assertTrue(METRICS.stringWidth(cut) <= width),
        () -> assertEquals(text, InfoDetail.shorten(METRICS, text, METRICS.stringWidth(text))),
        () -> assertEquals("", InfoDetail.shorten(METRICS, text, 1)),
        () -> assertEquals("", InfoDetail.shorten(METRICS, "", 0)));
  }
}
