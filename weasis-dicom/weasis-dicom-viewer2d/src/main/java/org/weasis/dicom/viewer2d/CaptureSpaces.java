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

import java.awt.geom.AffineTransform;
import java.awt.geom.Point2D;
import java.lang.ref.WeakReference;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.weasis.core.api.command.CommandFailure;

/**
 * The captures a caller can still point into. A capture keeps the transform from its own pixels to
 * the pixels of the image it shows, as it was when the file was written: a coordinate read on the
 * file is then valid whatever the crop and the downscale were, and whatever the zoom and the pan of
 * the pane became since.
 */
final class CaptureSpaces {

  /** A caller looks at the last captures only; older ones are forgotten. */
  static final int KEPT = 64;

  /** Coordinates of the normalized form go from 0 to this value on both axes. */
  static final double NORMALIZED = 1000;

  private static final AtomicInteger COUNTER = new AtomicInteger();

  private static final Map<String, Space> SPACES =
      new LinkedHashMap<>(16, 0.75f, false) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Space> eldest) {
          return size() > KEPT;
        }
      };

  private CaptureSpaces() {}

  /**
   * One capture: its size in pixels, the pane it was taken on and the way back to the image.
   *
   * @param toImage from a pixel of the file to a pixel of the image
   */
  record Space(
      String id, WeakReference<Object> pane, int width, int height, AffineTransform toImage) {

    /** The image point of a point of the file, given in its pixels or on the 0–1000 scale. */
    Point2D toImage(double x, double y, boolean normalized) {
      double px = normalized ? x * width / NORMALIZED : x;
      double py = normalized ? y * height / NORMALIZED : y;
      return toImage.transform(new Point2D.Double(px, py), null);
    }
  }

  /** Keeps a capture and returns the id its result carries. */
  static String register(Object pane, int width, int height, AffineTransform toImage) {
    String id = "c" + COUNTER.incrementAndGet(); // NON-NLS
    synchronized (SPACES) {
      SPACES.put(id, new Space(id, new WeakReference<>(pane), width, height, toImage));
    }
    return id;
  }

  /** The capture with this id, taken on {@code pane}. */
  static Space require(String id, Object pane) {
    Space space;
    synchronized (SPACES) {
      space = SPACES.get(id);
    }
    if (space == null) {
      throw CommandFailure.unknownHandle(
          "Unknown capture '" + id + "': not a capture of this session, or an old one",
          "view2d:capture"); // NON-NLS
    }
    if (space.pane().get() != pane) {
      throw new IllegalArgumentException(
          "Capture '" + id + "' was taken on another pane than the one the command targets");
    }
    return space;
  }

  /**
   * The transform from the pixels of a file to the image, for a file that shows the rendering
   * {@code frameToImage} maps, cropped at ({@code cropX}, {@code cropY}) then scaled by {@code
   * scale}.
   */
  static AffineTransform fileToImage(
      AffineTransform frameToImage, double cropX, double cropY, double scale) {
    AffineTransform transform = new AffineTransform(frameToImage);
    transform.translate(cropX, cropY);
    transform.scale(1 / scale, 1 / scale);
    return transform;
  }

  /**
   * The transform that sends three points of a rendering, its origin and the ends of its two axes
   * at {@code length} pixels, to the image points given.
   */
  static AffineTransform fromAxes(Point2D origin, Point2D alongX, Point2D alongY, double length) {
    return new AffineTransform(
        (alongX.getX() - origin.getX()) / length,
        (alongX.getY() - origin.getY()) / length,
        (alongY.getX() - origin.getX()) / length,
        (alongY.getY() - origin.getY()) / length,
        origin.getX(),
        origin.getY());
  }
}
