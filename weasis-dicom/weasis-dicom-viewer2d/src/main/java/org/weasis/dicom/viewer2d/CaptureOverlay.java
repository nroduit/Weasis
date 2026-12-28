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

import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

/**
 * What is drawn over a capture so a caller reads positions instead of estimating them: a grid of
 * lines labeled in the pixels of the file, and the montage of several images in one file, each tile
 * labeled with the index of its image.
 */
final class CaptureOverlay {

  private static final int[] STEPS = {10, 20, 25, 50, 100, 200, 250, 500, 1000, 2000};
  private static final Color LINE = new Color(255, 255, 255, 110);
  private static final Color LINE_SHADOW = new Color(0, 0, 0, 90);
  private static final Color LABEL_BACK = new Color(0, 0, 0, 170);

  private CaptureOverlay() {}

  /** The step of the grid when none is asked: about eight lines along the longer side. */
  static int gridStep(int width, int height) {
    int wanted = Math.max(width, height) / 8;
    for (int step : STEPS) {
      if (step >= wanted) {
        return step;
      }
    }
    return STEPS[STEPS.length - 1];
  }

  /**
   * A copy of {@code image} with a line every {@code step} pixels on both axes, each labeled with
   * its coordinate in the pixels of the image: x along the top edge, y along the left edge.
   */
  static BufferedImage grid(BufferedImage image, int step) {
    int width = image.getWidth();
    int height = image.getHeight();
    BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = out.createGraphics();
    try {
      g.drawImage(image, 0, 0, null);
      for (int x = step; x < width; x += step) {
        g.setColor(LINE_SHADOW);
        g.drawLine(x + 1, 0, x + 1, height);
        g.setColor(LINE);
        g.drawLine(x, 0, x, height);
      }
      for (int y = step; y < height; y += step) {
        g.setColor(LINE_SHADOW);
        g.drawLine(0, y + 1, width, y + 1);
        g.setColor(LINE);
        g.drawLine(0, y, width, y);
      }
      g.setRenderingHint(
          RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
      g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, Math.clamp(step / 4, 10, 14)));
      FontMetrics metrics = g.getFontMetrics();
      for (int x = step; x < width; x += step) {
        label(g, metrics, String.valueOf(x), x + 2, 1);
      }
      for (int y = step; y < height; y += step) {
        label(g, metrics, String.valueOf(y), 1, y + 2);
      }
    } finally {
      g.dispose();
    }
    return out;
  }

  private static void label(Graphics2D g, FontMetrics metrics, String text, int x, int y) {
    g.setColor(LABEL_BACK);
    g.fillRect(x, y, metrics.stringWidth(text) + 4, metrics.getHeight());
    g.setColor(Color.WHITE);
    g.drawString(text, x + 2, y + metrics.getAscent());
  }

  /**
   * The images a montage of {@code tiles} tiles shows, from 1: every {@code step} images from
   * {@code from}, or, without a step, spread evenly from {@code from} to {@code to} with both ends.
   * Never more than {@code tiles}, never one twice.
   */
  static List<Integer> montageImages(int from, int to, Integer step, int tiles) {
    if (from < 1 || to < from) {
      throw new IllegalArgumentException("--from and --to must name images in order, from 1");
    }
    if (step != null && step < 1) {
      throw new IllegalArgumentException("--step must be 1 or more");
    }
    List<Integer> images = new ArrayList<>(tiles);
    int count = to - from + 1;
    if (step != null) {
      for (int image = from; image <= to && images.size() < tiles; image += step) {
        images.add(image);
      }
    } else if (count <= tiles) {
      for (int image = from; image <= to; image++) {
        images.add(image);
      }
    } else {
      for (int k = 0; k < tiles; k++) {
        images.add(from + (int) Math.round((double) k * (count - 1) / (tiles - 1)));
      }
    }
    return images;
  }

  /** Where a tile is in the file of a montage, and the image it shows. */
  record Tile(int image, int x, int y, int width, int height) {}

  /**
   * One image holding {@code tiles} row by row, {@code columns} to a row, each in a cell of the
   * size of the largest and labeled with its index of {@code images}.
   */
  static BufferedImage montage(
      List<BufferedImage> tiles, List<Integer> images, int columns, List<Tile> placed) {
    int cellWidth = 1;
    int cellHeight = 1;
    for (BufferedImage tile : tiles) {
      cellWidth = Math.max(cellWidth, tile.getWidth());
      cellHeight = Math.max(cellHeight, tile.getHeight());
    }
    int rows = (tiles.size() + columns - 1) / columns;
    BufferedImage out =
        new BufferedImage(cellWidth * columns, cellHeight * rows, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = out.createGraphics();
    try {
      g.setRenderingHint(
          RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
      g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, Math.clamp(cellHeight / 12, 11, 28)));
      FontMetrics metrics = g.getFontMetrics();
      for (int i = 0; i < tiles.size(); i++) {
        BufferedImage tile = tiles.get(i);
        int x = (i % columns) * cellWidth + (cellWidth - tile.getWidth()) / 2;
        int y = (i / columns) * cellHeight + (cellHeight - tile.getHeight()) / 2;
        g.drawImage(tile, x, y, null);
        label(
            g,
            metrics,
            String.valueOf(images.get(i)),
            (i % columns) * cellWidth + 2,
            (i / columns) * cellHeight + 2);
        placed.add(new Tile(images.get(i), x, y, tile.getWidth(), tile.getHeight()));
      }
    } finally {
      g.dispose();
    }
    return out;
  }
}
