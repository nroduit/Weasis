/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.model.graphic.imp.area;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.geom.PathIterator;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The points written to a presentation state lie on the side of AB where the shape is drawn. */
class RectanglePointListTest {

  private static List<Point2D> handles(double ax, double bx, double dy) {
    return new ArrayList<>(
        List.of(
            new Point2D.Double(ax, 100),
            new Point2D.Double(bx, 100),
            new Point2D.Double((ax + bx) / 2, 100),
            new Point2D.Double((ax + bx) / 2, 100 + dy)));
  }

  @ParameterizedTest
  @CsvSource({"10, 110, 50", "10, 110, -50", "110, 10, 50", "110, 10, -50"})
  void rectangle_corners_match_the_drawn_shape(double ax, double bx, double dy) {
    ObliqueRectangleGraphic g = new ObliqueRectangleGraphic();
    g.setPts(handles(ax, bx, dy));
    g.buildShape(null);

    List<Point2D> drawn = new ArrayList<>();
    double[] c = new double[6];
    for (PathIterator it = g.getShape().getPathIterator(null); !it.isDone(); it.next()) {
      if (it.currentSegment(c) != PathIterator.SEG_CLOSE) {
        drawn.add(new Point2D.Double(c[0], c[1]));
      }
    }
    List<Point2D> written = g.getRectanglePointList();
    assertEquals(4, written.size());
    for (Point2D p : written) {
      assertTrue(drawn.stream().anyMatch(d -> d.distance(p) < 1e-9), () -> p + " not in " + drawn);
    }
  }

  @ParameterizedTest
  @CsvSource({"10, 110, 50", "10, 110, -50", "110, 10, 50", "110, 10, -50"})
  void ellipse_axes_are_centered_on_the_drawn_shape(double ax, double bx, double dy) {
    EllipseGraphic g = new EllipseGraphic();
    g.setPts(handles(ax, bx, dy));
    g.buildShape(null);

    Rectangle2D bounds = g.getShape().getBounds2D();
    List<Point2D> axes = g.getRectanglePointList();
    assertEquals(4, axes.size());
    for (int i = 0; i < 4; i += 2) {
      Point2D mid =
          new Point2D.Double(
              (axes.get(i).getX() + axes.get(i + 1).getX()) / 2,
              (axes.get(i).getY() + axes.get(i + 1).getY()) / 2);
      assertEquals(bounds.getCenterX(), mid.getX(), 1e-6);
      assertEquals(bounds.getCenterY(), mid.getY(), 1e-6);
    }
  }
}
