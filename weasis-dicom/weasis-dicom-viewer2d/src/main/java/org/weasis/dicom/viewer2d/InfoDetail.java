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

import java.awt.FontMetrics;

/**
 * How much of the corner text a view has room for. The side, the date and the mark of a prior are
 * shown at every level: without them an image can be taken for another one.
 */
enum InfoDetail {
  /** The whole corner text. */
  FULL,
  /** The side, the date, the prior, the window and level, the image number and the orientation. */
  REDUCED,
  /** The side, the date, the prior, and what makes the image differ from the acquired one. */
  MINIMAL;

  private static final String ELLIPSIS = "\u2026"; // NON-NLS

  /**
   * The level of a view.
   *
   * @param fullWidth the width from which the whole text is shown; half of it is enough in height,
   *     and half of both for the reduced text
   * @param fullHeight the height the lines of the whole text take, one above the other
   * @param reducedHeight the height the lines of the reduced text take
   */
  static InfoDetail of(int width, int height, int fullWidth, int fullHeight, int reducedHeight) {
    if (width >= fullWidth && height >= Math.max(fullWidth / 2, fullHeight)) {
      return FULL;
    }
    return width >= fullWidth / 2 && height >= Math.max(fullWidth / 4, reducedHeight)
        ? REDUCED
        : MINIMAL;
  }

  /**
   * The text cut to a width, with an ellipsis; empty when not even one character fits. A number is
   * left out rather than cut: its first digits would read as another value.
   */
  static String shorten(FontMetrics metrics, String text, int width) {
    if (metrics.stringWidth(text) <= width) {
      return text;
    }
    int end = text.length();
    while (end > 0) {
      end = text.offsetByCodePoints(end, -1);
      String cut = text.substring(0, wholeNumbers(text, end)).stripTrailing();
      if (!cut.isEmpty() && metrics.stringWidth(cut + ELLIPSIS) <= width) {
        return cut + ELLIPSIS;
      }
    }
    return "";
  }

  /** The end moved before the number it would cut. */
  private static int wholeNumbers(String text, int end) {
    if (!isNumberPart(text.charAt(end))) {
      return end;
    }
    int start = end;
    while (start > 0 && isNumberPart(text.charAt(start - 1))) {
      start--;
    }
    int stop = end;
    while (stop < text.length() && isNumberPart(text.charAt(stop))) {
      stop++;
    }
    return text.substring(start, stop).chars().anyMatch(Character::isDigit) ? start : end;
  }

  private static boolean isNumberPart(char c) {
    return Character.isDigit(c) || c == '.' || c == ',' || c == '-' || c == '/' || c == ':';
  }
}
