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

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.util.List;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;
import org.weasis.core.ui.model.graphic.Graphic;
import org.weasis.core.ui.model.graphic.SpatialAnchor;
import org.weasis.core.ui.model.graphic.imp.AnnotationGraphic;
import org.weasis.core.ui.model.graphic.imp.PointGraphic;
import org.weasis.core.ui.model.graphic.imp.area.EllipseGraphic;
import org.weasis.core.ui.model.graphic.imp.area.PolygonGraphic;
import org.weasis.core.ui.model.graphic.imp.area.RectangleGraphic;
import org.weasis.core.ui.model.graphic.imp.line.LineGraphic;
import org.weasis.core.ui.model.layer.LayerType;
import org.weasis.core.ui.model.utils.exceptions.InvalidShapeException;
import org.weasis.dicom.codec.geometry.GeometryOfSlice;
import org.weasis.dicom.codec.geometry.SlicePlaneGeometry;
import org.weasis.dicom.codec.vps.MprPresentation;
import org.weasis.dicom.codec.vps.MprPresentation.Display;
import org.weasis.dicom.codec.vps.MprViewGeometry;
import org.weasis.dicom.codec.vps.VolumeInput;
import org.weasis.dicom.codec.vps.VolumetricAnnotation;
import org.weasis.dicom.codec.vps.VolumetricAnnotation.Type;

class MprDrawingsTest {

  private static final String FRAME = "1.2.3";
  private static final Vector3d ROW = new Vector3d(0.6, 0.8, 0);
  private static final Vector3d COLUMN = new Vector3d(0, 0, -1);

  /** An oblique slice of 0.5 mm pixels. */
  private static final GeometryOfSlice SLICE =
      new GeometryOfSlice(
          ROW,
          COLUMN,
          new Vector3d(-40, 12, 90),
          new Vector3d(0.5, 0.5, 1),
          1.0,
          new Vector3d(200, 200, 1));

  private static final SlicePlaneGeometry PLANE = new SlicePlaneGeometry(SLICE, FRAME);

  private static <G extends Graphic> G anchored(G graphic) {
    graphic.setLayerType(LayerType.MEASURE);
    graphic.setAnchor(SpatialAnchor.of(PLANE, graphic.getPts()));
    return graphic;
  }

  private static Vector3d patient(double x, double y) {
    return new Vector3d(SLICE.getPosition(new Point2D.Double(x, y)));
  }

  private static void close(Vector3d expected, Vector3d actual) {
    assertTrue(expected.distance(actual) < 1e-3, () -> expected + " / " + actual);
  }

  private static MprPresentation view(List<VolumetricAnnotation> annotations) {
    return new MprPresentation(
        "test",
        null,
        FRAME,
        new VolumeInput(null, List.of()),
        new MprViewGeometry(patient(0, 0), ROW, COLUMN, 100, 100, 0),
        null,
        new Display(null, null, null, false),
        annotations,
        null);
  }

  @Test
  void theShapesHaveTheirPatientCoordinates() throws InvalidShapeException {
    Graphic line =
        anchored(
            new LineGraphic()
                .buildGraphic(List.of(new Point2D.Double(10, 20), new Point2D.Double(60, 35))));
    Graphic rectangle =
        anchored(new RectangleGraphic().buildGraphic(new Rectangle2D.Double(30, 40, 50, 20)));
    Graphic point =
        anchored(new PointGraphic().buildGraphic(List.of(new Point2D.Double(12.5, 80))));

    VolumetricAnnotation a = MprDrawings.toAnnotations(line).getFirst();
    VolumetricAnnotation b = MprDrawings.toAnnotations(rectangle).getFirst();
    VolumetricAnnotation c = MprDrawings.toAnnotations(point).getFirst();
    assertAll(
        () -> assertEquals(Type.POLYLINE, a.type()),
        () -> close(patient(10, 20), a.points().get(0)),
        () -> close(patient(60, 35), a.points().get(1)),
        () -> assertEquals(Type.POLYGON, b.type()),
        () -> assertEquals(5, b.points().size()),
        () -> assertTrue(b.points().stream().anyMatch(p -> p.distance(patient(80, 60)) < 1e-3)),
        () -> assertEquals(Type.POINT, c.type()),
        () -> close(patient(12.5, 80), c.points().getFirst()));
  }

  @Test
  void anEllipseComesBackWithTheSameAxes() throws InvalidShapeException {
    Graphic ellipse =
        anchored(new EllipseGraphic().buildGraphic(new Rectangle2D.Double(30, 40, 60, 24)));
    List<VolumetricAnnotation> saved = MprDrawings.toAnnotations(ellipse);
    assertEquals(Type.ELLIPSE, saved.getFirst().type());
    List<Graphic> read = MprDrawings.toGraphics(view(saved), "1.2");
    VolumetricAnnotation again = MprDrawings.toAnnotations(read.getFirst()).getFirst();
    assertInstanceOf(EllipseGraphic.class, read.getFirst());
    List<Vector3d> p = saved.getFirst().points();
    List<Vector3d> q = again.points();
    close(new Vector3d(p.get(0)).add(p.get(1)), new Vector3d(q.get(0)).add(q.get(1)));
    assertEquals(p.get(0).distance(p.get(1)), q.get(0).distance(q.get(1)), 1e-3);
    assertEquals(p.get(2).distance(p.get(3)), q.get(2).distance(q.get(3)), 1e-3);
    assertEquals(
        1,
        Math.abs(
            new Vector3d(p.get(1))
                .sub(p.get(0))
                .normalize()
                .dot(new Vector3d(q.get(1)).sub(q.get(0)).normalize())),
        1e-6);
  }

  @Test
  void theAnnotationsOfAnotherApplicationBecomeAnchoredGraphics() {
    List<VolumetricAnnotation> annotations =
        List.of(
            new VolumetricAnnotation(
                Type.POLYGON,
                List.of(patient(1, 1), patient(20, 1), patient(20, 30), patient(1, 1)),
                null,
                true),
            new VolumetricAnnotation(Type.POINT, List.of(patient(50, 50)), "Here\nor there", true));
    List<Graphic> graphics = MprDrawings.toGraphics(view(annotations), "1.2");
    AnnotationGraphic note = assertInstanceOf(AnnotationGraphic.class, graphics.get(1));
    assertAll(
        () -> assertEquals(2, graphics.size()),
        () -> assertInstanceOf(PolygonGraphic.class, graphics.get(0)),
        () -> assertEquals(3, graphics.get(0).getPts().size()),
        () -> assertEquals(List.of("Here", "or there"), List.of(note.getLabels())),
        () -> assertTrue(graphics.stream().allMatch(MprGraphicStore::isStorable)),
        () -> assertTrue(MprDrawings.describe(graphics, annotations)),
        () ->
            assertEquals(
                graphics.stream().map(Graphic::getUuid).toList(),
                MprDrawings.toGraphics(view(annotations), "1.2").stream()
                    .map(Graphic::getUuid)
                    .toList()));
  }

  @Test
  void theGraphicsKeptApartAreRefusedOnceTheAnnotationsMoved() throws InvalidShapeException {
    Graphic line =
        anchored(
            new LineGraphic()
                .buildGraphic(List.of(new Point2D.Double(10, 20), new Point2D.Double(60, 35))));
    List<Graphic> kept = List.of(line);
    List<VolumetricAnnotation> same = MprDrawings.toAnnotations(line);
    List<VolumetricAnnotation> moved =
        List.of(
            new VolumetricAnnotation(
                Type.POLYLINE, List.of(patient(10, 20), patient(61, 35)), null, true));
    assertAll(
        () -> assertTrue(MprDrawings.describe(kept, same)),
        () -> assertFalse(MprDrawings.describe(kept, moved)));
  }
}
