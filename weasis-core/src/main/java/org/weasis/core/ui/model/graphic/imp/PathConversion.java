/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.model.graphic.imp;

import java.awt.Color;
import java.awt.Shape;
import java.awt.geom.FlatteningPathIterator;
import java.awt.geom.PathIterator;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.List;
import org.weasis.core.ui.editor.image.ViewCanvas;
import org.weasis.core.ui.model.AbstractGraphicModel;
import org.weasis.core.ui.model.graphic.AbstractDragGraphicArea;
import org.weasis.core.ui.model.graphic.Graphic;
import org.weasis.core.ui.model.graphic.SpatialAnchor;
import org.weasis.core.ui.model.graphic.imp.area.PolygonGraphic;
import org.weasis.core.ui.model.graphic.imp.area.SelectGraphic;
import org.weasis.core.ui.model.graphic.imp.line.PolylineGraphic;
import org.weasis.core.ui.model.utils.exceptions.InvalidShapeException;

/**
 * Turns an open path into a closed one and back, and a closed shape into a polygon, keeping
 * identity, style and position.
 */
public final class PathConversion {

  private PathConversion() {}

  public static PolygonGraphic close(PolylineGraphic polyline) throws InvalidShapeException {
    PolygonGraphic polygon = new PolygonGraphic();
    copy(polyline, polygon);
    return polygon;
  }

  public static PolylineGraphic open(PolygonGraphic polygon) throws InvalidShapeException {
    PolylineGraphic polyline = new PolylineGraphic();
    copy(polygon, polyline);
    return polyline;
  }

  /** Whether {@link #toPolygon} applies: an ellipse, a circle or a rectangle. */
  public static boolean isOutlineShape(Graphic graphic) {
    return graphic instanceof AbstractDragGraphicArea
        && !(graphic instanceof PolygonGraphic)
        && !(graphic instanceof SelectGraphic)
        && graphic.getShape() != null;
  }

  /**
   * The outline of a closed shape (ellipse, circle, rectangle) as a polygon, whose points can then
   * be moved one by one. A curve gives about thirty points.
   */
  public static PolygonGraphic toPolygon(Graphic shape) throws InvalidShapeException {
    List<Point2D> pts = outline(shape.getShape());
    if (pts.size() < 3) {
      throw new InvalidShapeException("No outline to convert");
    }
    PolygonGraphic polygon = new PolygonGraphic();
    copyStyle(shape, polygon);
    polygon.buildGraphic(pts);
    return polygon;
  }

  static List<Point2D> outline(Shape shape) {
    List<Point2D> pts = new ArrayList<>();
    if (shape == null) {
      return pts;
    }
    Rectangle2D bounds = shape.getBounds2D();
    // a circle of radius r cut in 32 segments is r * (1 - cos(pi / 32)) away from its chords
    double flatness = Math.max(0.01, 0.0048 * Math.max(bounds.getWidth(), bounds.getHeight()) / 2);
    PathIterator it = new FlatteningPathIterator(shape.getPathIterator(null), flatness, 5);
    double[] coords = new double[6];
    boolean started = false;
    while (!it.isDone()) {
      int type = it.currentSegment(coords);
      if (type == PathIterator.SEG_MOVETO) {
        if (started) {
          break; // the first outline only
        }
        started = true;
        pts.add(new Point2D.Double(coords[0], coords[1]));
      } else if (type == PathIterator.SEG_LINETO) {
        Point2D last = pts.getLast();
        if (last.distance(coords[0], coords[1]) > 1e-6) {
          pts.add(new Point2D.Double(coords[0], coords[1]));
        }
      }
      it.next();
    }
    if (pts.size() > 1 && pts.getFirst().distance(pts.getLast()) < 1e-6) {
      pts.removeLast();
    }
    return pts;
  }

  private static void copy(Graphic from, Graphic to) throws InvalidShapeException {
    copyStyle(from, to);
    List<Point2D> pts =
        from.getPts().stream().map(p -> (Point2D) new Point2D.Double(p.getX(), p.getY())).toList();
    to.buildGraphic(pts);
  }

  private static void copyStyle(Graphic from, Graphic to) {
    to.setUuid(from.getUuid());
    to.setLayerType(from.getLayerType());
    if (from.getColorPaint() instanceof Color color) {
      to.setPaint(color);
    }
    to.setLineThickness(from.getLineThickness());
    to.setFilled(from.getFilled());
    to.setFillOpacity(from.getFillOpacity());
    to.setLabelVisible(from.getLabelVisible());
    SpatialAnchor anchor = from.getAnchor();
    to.setAnchor(anchor == null ? null : anchor.copy());
  }

  /** Replaces a graphic of the view by its converted form and selects the result. */
  public static void replace(ViewCanvas<?> view, Graphic old, Graphic replacement) {
    old.fireRemoveAction();
    AbstractGraphicModel.addGraphicToModel(view, replacement);
    view.getGraphicManager().setSelectedGraphic(List.of(replacement));
    view.getJComponent().repaint();
  }
}
