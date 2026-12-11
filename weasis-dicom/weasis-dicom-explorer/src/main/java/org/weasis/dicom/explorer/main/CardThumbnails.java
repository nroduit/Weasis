/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.main;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import javax.swing.Timer;
import javax.swing.UIManager;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.SeriesThumbnail;
import org.weasis.core.api.media.data.TagW;
import org.weasis.dicom.codec.DicomSeries;

/**
 * The pictures of the cards, read from the thumbnail cache of the series (nothing is decoded that
 * the thumbnails would not decode) at a few fixed sizes, and polled while a thumbnail is built.
 */
final class CardThumbnails {
  /** Sizes in device pixels: a card draws the next larger one scaled down. */
  private static final int STEP = 96;

  private final Map<DicomSeries, BufferedImage> cache = new HashMap<>();
  private final Timer poll;

  CardThumbnails(Runnable repaint) {
    poll = new Timer(400, _ -> repaint.run());
    poll.setRepeats(false);
  }

  /** The picture of a series at least {@code size} device pixels wide, null while not built. */
  BufferedImage get(DicomSeries series, int size) {
    int bucket = Math.max(STEP, (size + STEP - 1) / STEP * STEP);
    BufferedImage cached = cache.get(series);
    if (cached != null && Math.max(cached.getWidth(), cached.getHeight()) >= bucket - 1) {
      return cached;
    }
    if (series.getTagValue(TagW.Thumbnail) instanceof SeriesThumbnail thumbnail) {
      BufferedImage image = thumbnail.getScaledImage(bucket);
      if (image != null) {
        cache.put(series, image);
        return image;
      }
      poll.restart();
    }
    return cached;
  }

  void retain(Collection<DicomSeries> series) {
    cache.keySet().retainAll(series);
  }

  void dispose() {
    poll.stop();
    cache.clear();
  }

  /** Draws a picture centered in a dark box, or the box alone while there is no picture. */
  static void draw(Graphics2D g, BufferedImage image, int x, int y, int w, int h) {
    int arc = GuiUtils.getScaleLength(6);
    g.setColor(Color.BLACK);
    g.fillRoundRect(x, y, w, h, arc, arc);
    if (image == null) {
      return;
    }
    double scale = Math.min(w / (double) image.getWidth(), h / (double) image.getHeight());
    int iw = (int) Math.round(image.getWidth() * scale);
    int ih = (int) Math.round(image.getHeight() * scale);
    Object old = g.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
    g.setRenderingHint(
        RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
    g.drawImage(image, x + (w - iw) / 2, y + (h - ih) / 2, iw, ih, null);
    if (old != null) {
      g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, old);
    }
  }

  /** A color of the look and feel, or the fallback. */
  static Color color(String key, Color fallback) {
    Color c = UIManager.getColor(key);
    return c == null ? fallback : c;
  }

  /** {@code a} moved toward {@code b} by {@code ratio}. */
  static Color blend(Color a, Color b, double ratio) {
    return new Color(
        (int) Math.round(a.getRed() + (b.getRed() - a.getRed()) * ratio),
        (int) Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * ratio),
        (int) Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * ratio));
  }
}
