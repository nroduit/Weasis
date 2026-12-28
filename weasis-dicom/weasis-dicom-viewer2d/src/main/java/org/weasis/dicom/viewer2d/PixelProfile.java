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

import java.awt.geom.Point2D;
import java.util.ArrayList;
import java.util.List;

/**
 * The places where a profile reads the image: points spread evenly along a line or a polyline given
 * in image pixels, both ends included. Geometry only, the values are read by the caller.
 */
final class PixelProfile {

  /** Upper bound of the samples of one profile, so an answer stays readable by its caller. */
  static final int MAX_SAMPLES = 2048;

  private PixelProfile() {}

  /** The length of the polyline in image pixels, each pixel scaled by its size on both axes. */
  static double length(List<Point2D> vertices, double sizeX, double sizeY) {
    double length = 0;
    for (int i = 1; i < vertices.size(); i++) {
      Point2D a = vertices.get(i - 1);
      Point2D b = vertices.get(i);
      length += Math.hypot((b.getX() - a.getX()) * sizeX, (b.getY() - a.getY()) * sizeY);
    }
    return length;
  }

  /**
   * The number of samples when none is asked: one per image pixel crossed, both ends included,
   * between 2 and {@link #MAX_SAMPLES}.
   */
  static int defaultSamples(List<Point2D> vertices) {
    long count = Math.round(length(vertices, 1, 1)) + 1;
    return (int) Math.clamp(count, 2, MAX_SAMPLES);
  }

  /**
   * {@code samples} points at equal steps of the length of the polyline in image pixels: the first
   * is its first vertex, the last its last vertex.
   */
  static List<Point2D> points(List<Point2D> vertices, int samples) {
    if (vertices.size() < 2) {
      throw new IllegalArgumentException("A profile needs two points at least");
    }
    if (samples < 2 || samples > MAX_SAMPLES) {
      throw new IllegalArgumentException("Samples must be between 2 and " + MAX_SAMPLES);
    }
    double total = length(vertices, 1, 1);
    List<Point2D> points = new ArrayList<>(samples);
    int segment = 1;
    double before = 0; // length of the segments already passed
    for (int i = 0; i < samples; i++) {
      double at = total * i / (samples - 1);
      double segmentLength = segmentLength(vertices, segment);
      while (segment < vertices.size() - 1 && at > before + segmentLength) {
        before += segmentLength;
        segment++;
        segmentLength = segmentLength(vertices, segment);
      }
      Point2D a = vertices.get(segment - 1);
      Point2D b = vertices.get(segment);
      double t = segmentLength == 0 ? 0 : Math.min(1, (at - before) / segmentLength);
      points.add(
          new Point2D.Double(
              a.getX() + t * (b.getX() - a.getX()), a.getY() + t * (b.getY() - a.getY())));
    }
    return points;
  }

  private static double segmentLength(List<Point2D> vertices, int segment) {
    return vertices.get(segment - 1).distance(vertices.get(segment));
  }
}
