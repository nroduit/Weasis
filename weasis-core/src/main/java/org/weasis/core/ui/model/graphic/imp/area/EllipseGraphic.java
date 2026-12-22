/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.model.graphic.imp.area;

import jakarta.xml.bind.annotation.XmlRootElement;
import jakarta.xml.bind.annotation.XmlType;
import java.awt.Graphics2D;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import javax.swing.Icon;
import org.weasis.core.Messages;
import org.weasis.core.api.gui.util.GeomUtil;
import org.weasis.core.api.image.measure.MeasurementsAdapter;
import org.weasis.core.api.image.util.MeasurableLayer;
import org.weasis.core.api.image.util.Unit;
import org.weasis.core.api.util.ResourceUtil;
import org.weasis.core.api.util.ResourceUtil.ActionIcon;
import org.weasis.core.ui.model.layer.GraphicLayer;
import org.weasis.core.ui.model.utils.bean.AdvancedShape;
import org.weasis.core.ui.model.utils.bean.AdvancedShape.BasicShape;
import org.weasis.core.ui.model.utils.bean.MeasureItem;
import org.weasis.core.ui.model.utils.bean.Measurement;
import org.weasis.core.ui.util.MouseEventDouble;
import org.weasis.core.util.MathUtil;

@XmlType(name = "ellipse")
@XmlRootElement(name = "ellipse")
public class EllipseGraphic extends ObliqueRectangleGraphic {

  public static final Icon ICON = ResourceUtil.getIcon(ActionIcon.DRAW_ELLIPSE);

  public static final Measurement AREA =
      new Measurement("area", Messages.getString("measure.area"), 1, true, true, true);
  public static final Measurement PERIMETER =
      new Measurement("perimeter", Messages.getString("measure.perimeter"), 2, true, true, false);
  public static final Measurement CENTER_X =
      new Measurement("center.x", Messages.getString("measure.centerx"), 3, true, true, false);
  public static final Measurement CENTER_Y =
      new Measurement("center.y", Messages.getString("measure.centery"), 4, true, true, false);
  public static final Measurement WIDTH =
      new Measurement("width", Messages.getString("measure.width"), 5, true, true, false);
  public static final Measurement HEIGHT =
      new Measurement("height", Messages.getString("measure.height"), 6, true, true, false);
  public static final Measurement ORIENTATION =
      new Measurement(
          "orientation", Messages.getString("measure.orientation"), 7, true, true, false);

  protected static final List<Measurement> MEASUREMENT_LIST = new ArrayList<>();

  // The dashed axis between the handles A and B, a guide for editing
  /** Control point distance of the cubic curve that follows a quarter of a unit circle. */
  private static final double QUARTER_ARC = 4.0 * (Math.sqrt(2.0) - 1.0) / 3.0;

  private BasicShape axisGuide;

  static {
    MEASUREMENT_LIST.add(CENTER_X);
    MEASUREMENT_LIST.add(CENTER_Y);
    MEASUREMENT_LIST.add(AREA);
    MEASUREMENT_LIST.add(PERIMETER);
    MEASUREMENT_LIST.add(ORIENTATION);
    MEASUREMENT_LIST.add(WIDTH);
    MEASUREMENT_LIST.add(HEIGHT);
  }

  public EllipseGraphic() {
    super();
  }

  public EllipseGraphic(EllipseGraphic graphic) { // NOSONAR see initCopy()
    super(graphic);
  }

  @Override
  public EllipseGraphic copy() {
    return new EllipseGraphic(this);
  }

  @Override
  public Icon getIcon() {
    return ICON;
  }

  @Override
  public String getUIName() {
    return Messages.getString("MeasureToolBar.ellipse");
  }

  /** The axis guide is only drawn while the graphic is selected and its layer is not locked. */
  @Override
  public void paint(Graphics2D g2d, AffineTransform transform) {
    if (axisGuide != null) {
      GraphicLayer layer = getLayer();
      axisGuide.setVisible(
          Boolean.TRUE.equals(getSelected())
              && (layer == null || !Boolean.TRUE.equals(layer.getLocked())));
    }
    super.paint(g2d, transform);
  }

  @Override
  public void buildShape(MouseEventDouble mouseEvent) {
    updateTool();
    axisGuide = null;

    Shape newShape = null;
    Path2D polygonPath = new Path2D.Double(Path2D.WIND_NON_ZERO, pts.size());

    if (lineABvalid) {
      newShape = new AdvancedShape(this, 2);
      AdvancedShape aShape = (AdvancedShape) newShape;
      aShape.addShape(polygonPath);
      axisGuide = aShape.addShape(new Line2D.Double(ptA, ptB), getDashStroke(1.0f), true);

      polygonPath.moveTo(ptA.getX(), ptA.getY());
      if (lineCDvalid) {
        double a = ptA.distance(ptB) / 2.0;
        double b = GeomUtil.getSignedDistanceToLine(ptA, ptB, ptD) / 2.0;

        Point2D ptx = GeomUtil.getPerpendicularPointFromLine(ptA, ptB, ptC, b);
        double rotationAngle = Math.atan2(ptA.getY() - ptB.getY(), ptA.getX() - ptB.getX());
        // Half axes as vectors: (ax, ay) along AB, (bx, by) across it
        double ax = Math.cos(rotationAngle) * a;
        double ay = Math.sin(rotationAngle) * a;
        double bx = Math.sin(rotationAngle) * b;
        double by = -Math.cos(rotationAngle) * b;
        double cx = ptx.getX();
        double cy = ptx.getY();
        double k = QUARTER_ARC;

        // One cubic curve per quarter: two curves for the whole outline would cover 0.8 x width
        // x height, about 1.9% more than the ellipse whose area is reported
        polygonPath.moveTo(cx + bx, cy + by);
        polygonPath.curveTo(
            cx + bx + k * ax,
            cy + by + k * ay,
            cx + ax + k * bx,
            cy + ay + k * by,
            cx + ax,
            cy + ay);
        polygonPath.curveTo(
            cx + ax - k * bx,
            cy + ay - k * by,
            cx - bx + k * ax,
            cy - by + k * ay,
            cx - bx,
            cy - by);
        polygonPath.curveTo(
            cx - bx - k * ax,
            cy - by - k * ay,
            cx - ax - k * bx,
            cy - ay - k * by,
            cx - ax,
            cy - ay);
        polygonPath.curveTo(
            cx - ax + k * bx,
            cy - ay + k * by,
            cx + bx - k * ax,
            cy + by - k * ay,
            cx + bx,
            cy + by);
      } else {
        polygonPath.lineTo(ptB.getX(), ptB.getY());
      }
      polygonPath.closePath();
    } else if (polygonPath.getCurrentPoint() != null) {
      newShape = polygonPath;
    }
    setShape(newShape, mouseEvent);
    updateLabel(mouseEvent, getDefaultView2d(mouseEvent));
  }

  @Override
  public List<MeasureItem> computeMeasurements(
      MeasurableLayer layer, boolean releaseEvent, Unit displayUnit) {

    if (layer != null && layer.hasContent() && isShapeValid()) {
      MeasurementsAdapter adapter = layer.getMeasurementAdapter(displayUnit);

      if (adapter != null) {
        double ab = ptA.distance(ptB);
        double cd = ptC.distance(ptD);
        Point2D center = GeomUtil.getMidPoint(ptC, ptD);

        ArrayList<MeasureItem> measVal = new ArrayList<>();

        double ratio = adapter.calibrationRatio();
        String unitStr = adapter.unit();

        if (CENTER_X.getComputed()) {
          measVal.add(
              new MeasureItem(CENTER_X, adapter.getXCalibratedValue(center.getX()), unitStr));
        }
        if (CENTER_Y.getComputed()) {
          measVal.add(
              new MeasureItem(CENTER_Y, adapter.getYCalibratedValue(center.getY()), unitStr));
        }
        if (WIDTH.getComputed()) {
          measVal.add(new MeasureItem(WIDTH, ab * ratio, unitStr));
        }
        if (HEIGHT.getComputed()) {
          measVal.add(new MeasureItem(HEIGHT, cd * ratio, unitStr));
        }
        if (ORIENTATION.getComputed()) {
          measVal.add(
              new MeasureItem(
                  ORIENTATION,
                  MathUtil.getOrientation(ptA, ptB),
                  Messages.getString("measure.deg")));
        }
        if (AREA.getComputed()) {
          Double val = Math.PI * ab * ratio * cd * ratio / 4.0;
          String unit =
              "pix".equals(unitStr) // NON-NLS
                  ? unitStr
                  : unitStr + "2";
          measVal.add(new MeasureItem(AREA, val, unit));
        }
        if (PERIMETER.getComputed()) {
          double a = ratio * ab / 2.0;
          double b = ratio * cd / 2.0;
          Double val = 2.0 * Math.PI * Math.sqrt((a * a + b * b) / 2.0);
          measVal.add(new MeasureItem(PERIMETER, val, unitStr));
        }

        List<MeasureItem> stats = getImageStatistics(layer, releaseEvent);
        if (stats != null) {
          measVal.addAll(stats);
        }
        return measVal;
      }
    }
    return Collections.emptyList();
  }

  @Override
  public List<Measurement> getMeasurementList() {
    return MEASUREMENT_LIST;
  }

  /**
   * Returns the 4 points defining the rectangle enclosing the ellipse. The first two points are the
   * extremities of the major axis followed by the extremities of the minor axis.
   */
  @Override
  public List<Point2D> getRectanglePointList() {
    updateTool();
    List<Point2D> pts = new ArrayList<>();
    if (lineABvalid && lineCDvalid) {
      // Endpoints of the major and minor axis (non-compatible with DICOM SR SCOORD)
      double abDistance = ptA.distance(ptB);
      double cdDistance = ptC.distance(ptD);
      Point2D n = new Point2D.Double(ptC.getX(), ptC.getY());
      Point2D s = new Point2D.Double(ptD.getX(), ptD.getY());
      Line2D we =
          GeomUtil.getParallelLine(ptA, ptB, GeomUtil.getSignedDistanceToLine(ptA, ptB, ptD) / 2.0);
      // Write the major axis first to match with DICOM PR
      if (abDistance < cdDistance) {
        pts.add(n);
        pts.add(s);
        pts.add(we.getP1());
        pts.add(we.getP2());
      } else {
        pts.add(we.getP1());
        pts.add(we.getP2());
        pts.add(n);
        pts.add(s);
      }
    }
    return pts;
  }
}
