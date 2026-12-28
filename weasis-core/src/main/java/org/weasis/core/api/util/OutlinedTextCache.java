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

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsDevice;
import java.awt.RenderingHints;
import java.awt.font.FontRenderContext;
import java.awt.font.TextLayout;
import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.awt.print.PrinterGraphics;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Keeps the outlined texts as images. The outline of a line takes about half a millisecond, and the
 * corners of a view hold some twenty lines painted again at each scroll, pan or change of window,
 * most of them unchanged.
 *
 * <p>An image has the resolution of the device and the position of the text inside its pixel, so
 * that it looks like the text drawn directly. A printer or a document gets the shapes.
 */
final class OutlinedTextCache {

  static final OutlinedTextCache SHARED = new OutlinedTextCache(2_000_000);

  /** The positions told apart inside a pixel, in each direction. */
  private static final int STEPS = 4;

  /** The room around the letters for their outline, in the units of the text. */
  private static final double MARGIN = 2.0;

  private record Key(
      String text,
      Font font,
      FontRenderContext context,
      int color,
      int stepX,
      int stepY,
      Object strokeControl) {}

  /** The image and its place from the pixel that holds the start of the text. */
  private record Entry(BufferedImage image, int x, int y) {
    int pixels() {
      return image.getWidth() * image.getHeight();
    }
  }

  private final Map<Key, Entry> entries = new LinkedHashMap<>(256, 0.75f, true);
  private final int maxPixels;
  private int pixels;

  /**
   * @param maxPixels the size of all the images, of four bytes per pixel; the ones used the longest
   *     ago leave first
   */
  OutlinedTextCache(int maxPixels) {
    this.maxPixels = maxPixels;
  }

  /**
   * Paints a text from its image.
   *
   * @return false when nothing was painted, for a device or a transform that needs the shapes
   */
  boolean paint(Graphics2D g2, String text, float x, float y, Color color) {
    AffineTransform transform = g2.getTransform();
    if (g2 instanceof PrinterGraphics
        || !isRaster(g2.getDeviceConfiguration())
        || !isUpright(transform)) {
      return false;
    }
    double deviceX = transform.getScaleX() * x + transform.getTranslateX();
    double deviceY = transform.getScaleY() * y + transform.getTranslateY();
    long stepsX = Math.round(deviceX * STEPS);
    long stepsY = Math.round(deviceY * STEPS);
    Key key =
        new Key(
            text,
            g2.getFont(),
            g2.getFontRenderContext(),
            color.getRGB(),
            (int) Math.floorMod(stepsX, (long) STEPS),
            (int) Math.floorMod(stepsY, (long) STEPS),
            g2.getRenderingHint(RenderingHints.KEY_STROKE_CONTROL));
    Entry entry = get(key);
    if (entry == null) {
      entry = render(g2, key, color, transform.getScaleX(), transform.getScaleY());
      if (entry == null) {
        return false;
      }
      put(key, entry);
    }
    int left = (int) Math.floorDiv(stepsX, (long) STEPS) + entry.x();
    int top = (int) Math.floorDiv(stepsY, (long) STEPS) + entry.y();
    g2.setTransform(new AffineTransform());
    g2.drawImage(entry.image(), left, top, null);
    g2.setTransform(transform);
    return true;
  }

  private static boolean isRaster(GraphicsConfiguration configuration) {
    if (configuration == null || configuration.getDevice() == null) {
      return false;
    }
    int type = configuration.getDevice().getType();
    return type == GraphicsDevice.TYPE_RASTER_SCREEN || type == GraphicsDevice.TYPE_IMAGE_BUFFER;
  }

  private static boolean isUpright(AffineTransform transform) {
    return transform.getShearX() == 0.0
        && transform.getShearY() == 0.0
        && transform.getScaleX() > 0.0
        && transform.getScaleY() > 0.0;
  }

  private Entry render(Graphics2D g2, Key key, Color color, double scaleX, double scaleY) {
    Rectangle2D bounds =
        new TextLayout(key.text(), key.font(), key.context()).getOutline(null).getBounds2D();
    double offsetX = key.stepX() / (double) STEPS;
    double offsetY = key.stepY() / (double) STEPS;
    int left = (int) Math.floor((bounds.getMinX() - MARGIN) * scaleX + offsetX);
    int top = (int) Math.floor((bounds.getMinY() - MARGIN) * scaleY + offsetY);
    int width = (int) Math.ceil((bounds.getMaxX() + MARGIN) * scaleX + offsetX) - left;
    int height = (int) Math.ceil((bounds.getMaxY() + MARGIN) * scaleY + offsetY) - top;
    if ((long) width * height > maxPixels / 8) {
      return null;
    }
    BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB_PRE);
    Graphics2D g = image.createGraphics();
    try {
      g.setRenderingHints(g2.getRenderingHints());
      g.setFont(key.font());
      g.translate(offsetX - left, offsetY - top);
      g.scale(scaleX, scaleY);
      FontTools.paintOutline(g, key.text(), 0f, 0f, color);
    } finally {
      g.dispose();
    }
    return new Entry(image, left, top);
  }

  private synchronized Entry get(Key key) {
    return entries.get(key);
  }

  private synchronized void put(Key key, Entry entry) {
    Entry previous = entries.put(key, entry);
    pixels += entry.pixels() - (previous == null ? 0 : previous.pixels());
    Iterator<Entry> oldest = entries.values().iterator();
    while (pixels > maxPixels && oldest.hasNext()) {
      pixels -= oldest.next().pixels();
      oldest.remove();
    }
  }

  synchronized int size() {
    return entries.size();
  }
}
