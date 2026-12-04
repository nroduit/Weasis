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

import java.awt.Shape;
import java.awt.geom.Area;
import java.awt.geom.PathIterator;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.util.List;

/**
 * How a graphic sits against a reference, in image pixels: what a lesson checks when it asks the
 * person to mark a place or to outline a region. Geometry only: the verb {@code view2d:match} gives
 * the graphic and turns the distances into the unit of the viewer.
 *
 * @param center the center of the bounds of the graphic
 * @param distance from that center to the reference point, or to the center of the reference region
 * @param nearest from the closest vertex of the graphic to the same point
 * @param inside the center of the graphic is in the reference region; with a reference point, the
 *     point is in the area of the graphic
 * @param touches a vertex of the graphic is in the reference region: the end of a line or the tip
 *     of an arrow that points at it; null with a reference point
 * @param overlap the area in common over the area of both together, from 0 to 1; null when the
 *     graphic or the reference has no area
 */
record GraphicMatch(
    Point2D center,
    double distance,
    double nearest,
    boolean inside,
    Boolean touches,
    Double overlap) {

  /** How finely a curve is cut into segments to measure its area, in image pixels. */
  private static final double FLATNESS = 0.05;

  /**
   * Compares with a reference point.
   *
   * @param shape the outline of the graphic, null when it has none
   * @param area true when the graphic encloses an area
   * @param vertices the points of the graphic, one at least
   */
  static GraphicMatch toPoint(Shape shape, boolean area, List<Point2D> vertices, Point2D point) {
    Point2D center = center(shape, vertices);
    boolean inside = area && shape != null && shape.contains(point);
    return new GraphicMatch(
        center, center.distance(point), nearest(vertices, point), inside, null, null);
  }

  /** Compares with a reference region. */
  static GraphicMatch toRegion(Shape shape, boolean area, List<Point2D> vertices, Shape region) {
    Point2D center = center(shape, vertices);
    Rectangle2D bounds = region.getBounds2D();
    Point2D target = new Point2D.Double(bounds.getCenterX(), bounds.getCenterY());
    Double overlap = null;
    if (area && shape != null) {
      Area common = new Area(shape);
      common.intersect(new Area(region));
      Area both = new Area(shape);
      both.add(new Area(region));
      double whole = surface(both);
      overlap = whole > 0 ? surface(common) / whole : 0.0;
    }
    return new GraphicMatch(
        center,
        center.distance(target),
        nearest(vertices, target),
        region.contains(center),
        vertices.stream().anyMatch(region::contains),
        overlap);
  }

  private static Point2D center(Shape shape, List<Point2D> vertices) {
    Rectangle2D bounds = shape == null ? null : shape.getBounds2D();
    if (bounds == null || (bounds.getWidth() == 0 && bounds.getHeight() == 0)) {
      bounds = new Rectangle2D.Double(vertices.getFirst().getX(), vertices.getFirst().getY(), 0, 0);
      for (Point2D vertex : vertices) {
        bounds.add(vertex);
      }
    }
    return new Point2D.Double(bounds.getCenterX(), bounds.getCenterY());
  }

  private static double nearest(List<Point2D> vertices, Point2D point) {
    return vertices.stream().mapToDouble(point::distance).min().orElse(Double.NaN);
  }

  /**
   * The surface an area encloses: the sum of its outlines cut into segments, where a hole runs the
   * other way round and so takes its surface away.
   */
  static double surface(Area area) {
    double sum = 0;
    double[] c = new double[6];
    double startX = 0;
    double startY = 0;
    double x = 0;
    double y = 0;
    for (PathIterator it = area.getPathIterator(null, FLATNESS); !it.isDone(); it.next()) {
      switch (it.currentSegment(c)) {
        case PathIterator.SEG_MOVETO -> {
          startX = c[0];
          startY = c[1];
          x = startX;
          y = startY;
        }
        case PathIterator.SEG_LINETO -> {
          sum += x * c[1] - c[0] * y;
          x = c[0];
          y = c[1];
        }
        case PathIterator.SEG_CLOSE -> {
          sum += x * startY - startX * y;
          x = startX;
          y = startY;
        }
        default -> throw new IllegalStateException("A flattened path has only segments");
      }
    }
    return Math.abs(sum) / 2;
  }
}
