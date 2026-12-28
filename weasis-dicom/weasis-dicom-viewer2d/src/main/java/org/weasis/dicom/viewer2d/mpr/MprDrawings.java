/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.viewer2d.mpr;

import java.awt.Shape;
import java.awt.geom.PathIterator;
import java.awt.geom.Point2D;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.joml.Vector3d;
import org.opencv.core.Point3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.ui.model.graphic.Graphic;
import org.weasis.core.ui.model.graphic.GraphicLabel;
import org.weasis.core.ui.model.graphic.SpatialAnchor;
import org.weasis.core.ui.model.graphic.imp.AnnotationGraphic;
import org.weasis.core.ui.model.graphic.imp.PointGraphic;
import org.weasis.core.ui.model.graphic.imp.area.EllipseGraphic;
import org.weasis.core.ui.model.graphic.imp.area.PolygonGraphic;
import org.weasis.core.ui.model.graphic.imp.line.LineGraphic;
import org.weasis.core.ui.model.graphic.imp.line.PolylineGraphic;
import org.weasis.core.ui.model.layer.LayerType;
import org.weasis.core.ui.model.utils.exceptions.InvalidShapeException;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.codec.vps.MprPresentation;
import org.weasis.dicom.codec.vps.MprViewGeometry;
import org.weasis.dicom.codec.vps.VolumetricAnnotation;
import org.weasis.dicom.codec.vps.VolumetricAnnotation.Type;
import org.weasis.dicom.explorer.pr.DicomPrSerializer;
import org.weasis.dicom.explorer.pr.PrGraphicUtil;

/**
 * Converts the drawings of a volume to the annotations of a volumetric presentation state and back.
 */
final class MprDrawings {
  private static final Logger LOGGER = LoggerFactory.getLogger(MprDrawings.class);

  /** Two annotations whose points are closer than this, in mm, are the same. */
  private static final double SAME_POINT = 0.02;

  /** How far from a curve its segments may be, in pixels. */
  private static final double FLATNESS = 0.05;

  private MprDrawings() {}

  /**
   * The map from the points of a graphic to the patient. An anchor keeps the points and the normal
   * but not the axes of the plane; the two farthest points give them back, since the pixels are
   * square: with {@code c = n x r}, a segment {@code (dx, dy)} is {@code dx r + dy c}.
   */
  private record Plane3d(Point2D from, Vector3d origin, Vector3d row, Vector3d column) {

    static Plane3d of(Graphic graphic) {
      List<Point2D> points = graphic.getPts();
      List<Point3> anchored = graphic.getAnchor().getPoints();
      int count = Math.min(points.size(), anchored.size());
      int a = -1;
      int b = -1;
      double longest = 0;
      for (int i = 0; i < count; i++) {
        if (points.get(i) == null || anchored.get(i) == null) {
          continue;
        }
        if (a < 0) {
          a = i;
          continue;
        }
        double d = points.get(a).distanceSq(points.get(i));
        if (d > longest) {
          longest = d;
          b = i;
        }
      }
      if (a < 0) {
        return null;
      }
      Vector3d origin = vector(anchored.get(a));
      if (b < 0) {
        // a single point: no other point of the graphic is asked for
        return new Plane3d(points.get(a), origin, new Vector3d(), new Vector3d());
      }
      Vector3d normal = vector(graphic.getAnchor().getNormal()).normalize();
      double dx = points.get(b).getX() - points.get(a).getX();
      double dy = points.get(b).getY() - points.get(a).getY();
      Vector3d segment = vector(anchored.get(b)).sub(origin);
      Vector3d across = new Vector3d(normal).cross(segment);
      Vector3d row = new Vector3d(segment).mul(dx).fma(-dy, across).div(longest);
      return new Plane3d(points.get(a), origin, row, new Vector3d(normal).cross(row));
    }

    Vector3d toPatient(Point2D p) {
      return new Vector3d(origin)
          .fma(p.getX() - from.getX(), row)
          .fma(p.getY() - from.getY(), column);
    }

    List<Vector3d> toPatient(List<Point2D> points) {
      return points.stream().map(this::toPatient).toList();
    }
  }

  static Vector3d vector(Point3 p) {
    return new Vector3d(p.x, p.y, p.z);
  }

  /** The annotations of a drawing, several for a shape made of several lines. */
  static List<VolumetricAnnotation> toAnnotations(Graphic graphic) {
    List<VolumetricAnnotation> annotations = new ArrayList<>();
    Plane3d plane = graphic.getAnchor() == null ? null : Plane3d.of(graphic);
    if (plane == null) {
      return annotations;
    }
    if (graphic instanceof AnnotationGraphic note) {
      // the first point is what the text designates, the box of the text when there is none
      annotations.add(
          new VolumetricAnnotation(
              Type.POINT, List.of(plane.origin()), text(note.getLabels()), true));
      return annotations;
    }
    DicomPrSerializer.GraphicTypeInfo info = DicomPrSerializer.getGraphicTypeInfo(graphic);
    String text = labelOf(graphic);
    if (info.requiresShapeTransformation()) {
      for (List<Point2D> contour : contours(graphic.getShape())) {
        add(annotations, outline(plane.toPatient(contour)), annotations.isEmpty() ? text : null);
      }
      return annotations;
    }
    List<Point2D> points = info.points();
    Shape3d shape =
        switch (info.graphicType()) {
          case PrGraphicUtil.POINT -> new Shape3d(Type.POINT, plane.toPatient(points));
          case PrGraphicUtil.ELLIPSE -> new Shape3d(Type.ELLIPSE, plane.toPatient(points));
          case PrGraphicUtil.CIRCLE ->
              new Shape3d(Type.ELLIPSE, plane.toPatient(axes(points.get(0), points.get(1))));
          default -> outline(plane.toPatient(points));
        };
    add(annotations, shape, text);
    return annotations;
  }

  private record Shape3d(Type type, List<Vector3d> points) {}

  private static void add(List<VolumetricAnnotation> list, Shape3d shape, String text) {
    if (shape.points().size() >= shape.type().minimumPoints()) {
      list.add(new VolumetricAnnotation(shape.type(), shape.points(), text, true));
    }
  }

  private static Shape3d outline(List<Vector3d> points) {
    boolean closed =
        points.size() > 3 && points.getFirst().distance(points.getLast()) < SAME_POINT / 10;
    return new Shape3d(closed ? Type.POLYGON : Type.POLYLINE, points);
  }

  /** The lines of a shape, its curves flattened; a closed one ends with its first point. */
  private static List<List<Point2D>> contours(Shape shape) {
    List<List<Point2D>> contours = new ArrayList<>();
    if (shape == null) {
      return contours;
    }
    List<Point2D> contour = null;
    double[] c = new double[6];
    for (PathIterator it = shape.getPathIterator(null, FLATNESS); !it.isDone(); it.next()) {
      int type = it.currentSegment(c);
      if (type == PathIterator.SEG_MOVETO || contour == null) {
        contour = new ArrayList<>();
        contours.add(contour);
      }
      Point2D p =
          type == PathIterator.SEG_CLOSE && !contour.isEmpty()
              ? contour.getFirst()
              : new Point2D.Double(c[0], c[1]);
      if (contour.isEmpty() || contour.getLast().distance(p) > 1e-9) {
        contour.add(p);
      }
    }
    return contours;
  }

  /** The ends of two axes of a circle. */
  private static List<Point2D> axes(Point2D center, Point2D edge) {
    double r = center.distance(edge);
    double x = center.getX();
    double y = center.getY();
    return List.of(
        new Point2D.Double(x - r, y),
        new Point2D.Double(x + r, y),
        new Point2D.Double(x, y - r),
        new Point2D.Double(x, y + r));
  }

  private static String labelOf(Graphic graphic) {
    GraphicLabel label = graphic.getGraphicLabel();
    return Boolean.TRUE.equals(graphic.getLabelVisible()) && label != null
        ? text(label.getLabels())
        : null;
  }

  private static String text(String[] lines) {
    return lines == null || lines.length == 0 ? null : String.join("\r\n", lines);
  }

  /** Whether the graphics Weasis kept for itself still are what the annotations of the view say. */
  static boolean describe(List<Graphic> graphics, List<VolumetricAnnotation> annotations) {
    List<VolumetricAnnotation> own =
        graphics.stream().flatMap(g -> toAnnotations(g).stream()).toList();
    if (own.size() != annotations.size()) {
      return false;
    }
    for (int i = 0; i < own.size(); i++) {
      VolumetricAnnotation a = own.get(i);
      VolumetricAnnotation b = annotations.get(i);
      if (a.type() != b.type() || a.points().size() != b.points().size()) {
        return false;
      }
      for (int k = 0; k < a.points().size(); k++) {
        if (a.points().get(k).distance(b.points().get(k)) > SAME_POINT) {
          return false;
        }
      }
    }
    return true;
  }

  /**
   * The graphics of the annotations of a view, for an object another application has written.
   *
   * @param id identifies the object: the same annotation gives the same graphic each time
   */
  static List<Graphic> toGraphics(MprPresentation view, String id) {
    List<Graphic> graphics = new ArrayList<>();
    int index = 0;
    for (VolumetricAnnotation annotation : view.annotations()) {
      try {
        List<Graphic> shapes = shapes(annotation, view);
        boolean text = StringUtil.hasText(annotation.text());
        if (!text || annotation.type() != Type.POINT) {
          graphics.addAll(identify(shapes, id, index));
        }
        if (text) {
          AnnotationGraphic note = new AnnotationGraphic();
          note.setLabels(annotation.text().split("\\r\\n|\\n|\\r"));
          Vector3d at = annotation.points().getFirst();
          build(note, Arrays.asList(null, at), view);
          graphics.addAll(identify(List.of(note), id + "-text", index)); // NON-NLS
        }
      } catch (InvalidShapeException e) {
        LOGGER.warn("Annotation {} of {} cannot be drawn", index, id, e);
      }
      index++;
    }
    return graphics;
  }

  private static List<Graphic> identify(List<Graphic> graphics, String id, int index) {
    for (int i = 0; i < graphics.size(); i++) {
      String name = id + "/" + index + "/" + i;
      graphics
          .get(i)
          .setUuid(
              UUID.nameUUIDFromBytes(name.getBytes(java.nio.charset.StandardCharsets.UTF_8))
                  .toString());
    }
    return graphics;
  }

  private static List<Graphic> shapes(VolumetricAnnotation annotation, MprPresentation view)
      throws InvalidShapeException {
    List<Vector3d> points = annotation.points();
    return switch (annotation.type()) {
      case POINT -> List.of(build(new PointGraphic(), points.subList(0, 1), view));
      case MULTIPOINT -> {
        List<Graphic> all = new ArrayList<>();
        for (Vector3d point : points) {
          all.add(build(new PointGraphic(), List.of(point), view));
        }
        yield all;
      }
      case POLYLINE ->
          List.of(
              build(points.size() == 2 ? new LineGraphic() : new PolylineGraphic(), points, view));
      case POLYGON ->
          List.of(build(new PolygonGraphic(), points.subList(0, points.size() - 1), view));
      case ELLIPSE -> {
        Vector3d center = new Vector3d(points.get(0)).add(points.get(1)).mul(0.5);
        Vector3d major = new Vector3d(points.get(1)).sub(center);
        Vector3d minor = new Vector3d(points.get(3)).sub(points.get(2)).mul(0.5);
        // two corners of the box on one side, then the middles of that side and of the other
        yield List.of(
            build(
                new EllipseGraphic(),
                List.of(
                    new Vector3d(center).sub(major).sub(minor),
                    new Vector3d(center).add(major).sub(minor),
                    new Vector3d(center).sub(minor),
                    new Vector3d(center).add(minor)),
                view));
      }
      case ELLIPSOID -> List.of();
    };
  }

  private static Graphic build(Graphic graphic, List<Vector3d> points, MprPresentation view)
      throws InvalidShapeException {
    MprViewGeometry geometry = view.geometry();
    List<Point2D> flat = new ArrayList<>();
    List<Point3> anchored = new ArrayList<>();
    for (Vector3d p : points) {
      Vector3d d = p == null ? null : new Vector3d(p).sub(geometry.corner());
      flat.add(
          d == null
              ? null
              : new Point2D.Double(
                  d.dot(geometry.widthDirection()), d.dot(geometry.heightDirection())));
      anchored.add(p == null ? null : new Point3(p.x, p.y, p.z));
    }
    graphic.setLayerType(LayerType.DRAW);
    graphic.buildGraphic(flat);
    Vector3d n = geometry.normal();
    graphic.setAnchor(
        new SpatialAnchor(view.frameOfReferenceUID(), new Point3(n.x, n.y, n.z), anchored));
    return graphic;
  }
}
