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

import java.awt.geom.Point2D;
import java.util.Arrays;
import java.util.Objects;
import java.util.function.DoubleUnaryOperator;
import org.weasis.opencv.data.PlanarImage;

/**
 * The values of an image along a segment, one per pixel of its length: what a line profile plots.
 *
 * @param values the values from the first point to the last, {@code NaN} outside the image
 * @param min the smallest value, {@code NaN} when no sample lies in the image
 * @param max the largest value
 */
public record LineProfile(double[] values, double min, double max) {

  @Override
  public boolean equals(Object o) {
    return o instanceof LineProfile(double[] v, double lo, double hi)
        && Arrays.equals(values, v)
        && Double.compare(min, lo) == 0
        && Double.compare(max, hi) == 0;
  }

  @Override
  public int hashCode() {
    return Objects.hash(Arrays.hashCode(values), min, max);
  }

  @Override
  public String toString() {
    int n = values == null ? 0 : values.length;
    return "LineProfile[samples=" + n + ", min=" + min + ", max=" + max + "]"; // NON-NLS
  }

  /** The most samples taken along a line, whatever its length. */
  public static final int MAX_SAMPLES = 4096;

  /** Whether one sample at least lies in the image. */
  public boolean hasValues() {
    return !Double.isNaN(min);
  }

  /**
   * Samples the image at the nearest pixel, one sample per pixel of the segment; a color pixel
   * gives the mean of its channels.
   *
   * @param a the first point, in image coordinates
   * @param b the last point
   * @param toReal the value shown for a stored value (modality LUT), null for the stored value
   */
  public static LineProfile sample(
      PlanarImage image, Point2D a, Point2D b, DoubleUnaryOperator toReal) {
    if (image == null || a == null || b == null) {
      return new LineProfile(new double[0], Double.NaN, Double.NaN);
    }
    int count = (int) Math.clamp(Math.ceil(a.distance(b)) + 1, 2, MAX_SAMPLES);
    return sample(
        count,
        a,
        b,
        (x, y) -> {
          if (x < 0 || y < 0 || x >= image.width() || y >= image.height()) {
            return Double.NaN;
          }
          double[] pixel = image.get(y, x);
          if (pixel == null || pixel.length == 0) {
            return Double.NaN;
          }
          double sum = 0;
          for (double channel : pixel) {
            sum += channel;
          }
          double value = sum / pixel.length;
          return toReal == null ? value : toReal.applyAsDouble(value);
        });
  }

  /** The value of a pixel, {@code NaN} outside the image. */
  @FunctionalInterface
  interface Pixels {
    double at(int x, int y);
  }

  static LineProfile sample(int count, Point2D a, Point2D b, Pixels pixels) {
    double[] values = new double[count];
    double min = Double.NaN;
    double max = Double.NaN;
    for (int i = 0; i < count; i++) {
      double t = count == 1 ? 0 : i / (double) (count - 1);
      int x = (int) Math.floor(a.getX() + t * (b.getX() - a.getX()));
      int y = (int) Math.floor(a.getY() + t * (b.getY() - a.getY()));
      double value = pixels.at(x, y);
      values[i] = value;
      if (!Double.isNaN(value)) {
        min = Double.isNaN(min) ? value : Math.min(min, value);
        max = Double.isNaN(max) ? value : Math.max(max, value);
      }
    }
    return new LineProfile(values, min, max);
  }
}
