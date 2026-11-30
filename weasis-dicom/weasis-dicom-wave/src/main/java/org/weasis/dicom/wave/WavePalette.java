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

import java.awt.Color;

/**
 * The colors of the leads on the screen: the light paper of a printout, or a dark paper for a dark
 * theme. A printed or exported page always takes the light one.
 */
public record WavePalette(
    boolean dark,
    Color paper,
    Color grid,
    Color ink,
    Color traceBackground,
    Color traceGrid,
    Color traceGridStrong,
    Color traceZero,
    Color text,
    Color readoutFill,
    Color overviewFill,
    Color overviewTrace) {

  /** Which paper the screen shows. */
  public enum Tone {
    /** Dark paper with a dark theme, light paper otherwise. */
    THEME,
    LIGHT,
    DARK;

    /** The tone of a name, whatever its case; {@link #THEME} when the name is unknown. */
    public static Tone of(String name) {
      if (name != null) {
        for (Tone tone : values()) {
          if (tone.name().equalsIgnoreCase(name.trim())) {
            return tone;
          }
        }
      }
      return THEME;
    }
  }

  public static final WavePalette LIGHT =
      new WavePalette(
          false,
          new Color(210, 210, 210),
          new Color(227, 69, 56, 175),
          Color.BLACK,
          Color.WHITE,
          new Color(205, 212, 222),
          new Color(160, 170, 185),
          new Color(228, 232, 238),
          Color.DARK_GRAY,
          new Color(255, 255, 255, 215),
          new Color(235, 235, 235),
          new Color(60, 60, 60));

  public static final WavePalette DARK =
      new WavePalette(
          true,
          new Color(30, 32, 36),
          new Color(214, 84, 72, 105),
          new Color(232, 232, 232),
          new Color(24, 26, 30),
          new Color(52, 58, 68),
          new Color(84, 92, 106),
          new Color(44, 48, 56),
          new Color(215, 215, 215),
          new Color(20, 22, 26, 215),
          new Color(44, 46, 50),
          new Color(190, 190, 190));

  /** The palette of a tone, {@code darkTheme} telling what the theme of the application is. */
  public static WavePalette of(Tone tone, boolean darkTheme) {
    boolean dark = tone == Tone.DARK || (tone == Tone.THEME && darkTheme);
    return dark ? DARK : LIGHT;
  }

  /**
   * A color chosen for light paper as it reads on this one: unchanged on light paper, lightened on
   * dark paper when it is too dark to be seen (black becomes the ink, a dark blue a light blue).
   */
  public Color onPaper(Color color) {
    if (!dark || color == null) {
      return color;
    }
    double luminance =
        (0.299 * color.getRed() + 0.587 * color.getGreen() + 0.114 * color.getBlue()) / 255;
    if (luminance >= 0.55) {
      return color;
    }
    if (color.getRed() == color.getGreen() && color.getGreen() == color.getBlue()) {
      // A gray: mirrored around the middle, black giving the ink
      int level = Math.min(ink.getRed(), 255 - color.getRed());
      return new Color(level, level, level, color.getAlpha());
    }
    double mix = 0.5;
    return new Color(
        (int) Math.round(color.getRed() + (255 - color.getRed()) * mix),
        (int) Math.round(color.getGreen() + (255 - color.getGreen()) * mix),
        (int) Math.round(color.getBlue() + (255 - color.getBlue()) * mix),
        color.getAlpha());
  }
}
