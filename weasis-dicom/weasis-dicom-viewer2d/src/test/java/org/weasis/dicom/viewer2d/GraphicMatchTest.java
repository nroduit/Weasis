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

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.util.List;
import org.junit.jupiter.api.Test;

class GraphicMatchTest {

  private static Point2D p(double x, double y) {
    return new Point2D.Double(x, y);
  }

  @Test
  void aLineIsComparedWithAPointByItsMiddleAndByItsClosestEnd() {
    List<Point2D> ends = List.of(p(10, 20), p(110, 20));
    GraphicMatch match =
        GraphicMatch.toPoint(new Line2D.Double(10, 20, 110, 20), false, ends, p(113, 24));
    assertAll(
        () -> assertEquals(p(60, 20), match.center()),
        () -> assertEquals(5, match.nearest(), 1e-9),
        () -> assertEquals(Math.hypot(53, 4), match.distance(), 1e-9),
        () -> assertFalse(match.inside(), "a line encloses nothing"),
        () -> assertNull(match.overlap()));
  }

  @Test
  void aPointIsInsideAnAreaGraphicOrNot() {
    Rectangle2D drawn = new Rectangle2D.Double(0, 0, 40, 20);
    List<Point2D> corners = List.of(p(0, 0), p(40, 0), p(40, 20), p(0, 20));
    assertAll(
        () -> assertTrue(GraphicMatch.toPoint(drawn, true, corners, p(30, 10)).inside()),
        () -> assertFalse(GraphicMatch.toPoint(drawn, true, corners, p(41, 10)).inside()));
  }

  @Test
  void twoRegionsOverlapByWhatTheyShareOverWhatTheyCover() {
    Rectangle2D drawn = new Rectangle2D.Double(0, 0, 40, 20);
    List<Point2D> corners = List.of(p(0, 0), p(40, 0), p(40, 20), p(0, 20));
    GraphicMatch half =
        GraphicMatch.toRegion(drawn, true, corners, new Rectangle2D.Double(20, 0, 40, 20));
    GraphicMatch apart =
        GraphicMatch.toRegion(drawn, true, corners, new Rectangle2D.Double(100, 100, 10, 10));
    assertAll(
        // 400 shared over 1200 covered
        () -> assertEquals(1.0 / 3, half.overlap(), 1e-9),
        () -> assertEquals(20, half.distance(), 1e-9),
        () -> assertTrue(half.inside(), "the center 20,10 is on the edge the region owns"),
        () -> assertEquals(0, apart.overlap(), 1e-9),
        () -> assertFalse(apart.inside()));
  }

  @Test
  void aLineOverARegionHasNoOverlapButACenterInside() {
    GraphicMatch match =
        GraphicMatch.toRegion(
            new Line2D.Double(10, 10, 30, 10),
            false,
            List.of(p(10, 10), p(30, 10)),
            new Rectangle2D.Double(0, 0, 40, 20));
    assertAll(() -> assertNull(match.overlap()), () -> assertTrue(match.inside()));
  }

  @Test
  void aLineTouchesARegionWhenOneOfItsEndsIsInIt() {
    Rectangle2D row = new Rectangle2D.Double(0, 100, 400, 18);
    GraphicMatch pointing =
        GraphicMatch.toRegion(
            new Line2D.Double(50, 40, 60, 108), false, List.of(p(50, 40), p(60, 108)), row);
    GraphicMatch crossing =
        GraphicMatch.toRegion(
            new Line2D.Double(50, 40, 60, 160), false, List.of(p(50, 40), p(60, 160)), row);
    assertAll(
        () -> assertTrue(pointing.touches()),
        () -> assertFalse(pointing.inside(), "its middle is above the row"),
        () -> assertFalse(crossing.touches(), "it goes through, no end is in the row"));
  }

  @Test
  void theSurfaceOfACurveAndOfAHole() {
    Area disc = new Area(new Ellipse2D.Double(0, 0, 100, 100));
    Area ring = new Area(new Rectangle2D.Double(0, 0, 10, 10));
    ring.subtract(new Area(new Rectangle2D.Double(2, 2, 6, 6)));
    assertAll(
        () -> assertEquals(Math.PI * 2500, GraphicMatch.surface(disc), 5),
        () -> assertEquals(64, GraphicMatch.surface(ring), 1e-9));
  }
}
