/*
 * Copyright (c) 2024 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.rt;

import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.util.List;
import org.joml.Vector3d;
import org.weasis.core.ui.model.graphic.imp.seg.SegContour;
import org.weasis.opencv.data.PlanarImage;
import org.weasis.opencv.seg.Segment;

/** RT-specific {@link SegContour} carrying its raw patient-coordinate points and slice Z. */
public class StructContour extends SegContour {

  private static final double UNCOMPUTED_AREA = -1.0;

  /** Distance in mm under which a point is on the outline of a contour. */
  private static final double ON_OUTLINE = 0.01;

  private Double positionZ;
  private double area = UNCOMPUTED_AREA;
  private double[] points;

  public StructContour(String id, List<Segment> segmentList) {
    super(id, segmentList);
  }

  public StructContour(String id, List<Segment> segmentList, int numberOfPixels) {
    super(id, segmentList, numberOfPixels);
  }

  /**
   * Creates a {@code StructContour} backed by a raster fractional mask (single-channel grayscale,
   * normalized to {@code [0, 255]}) instead of vector contours. Used for raster-based RT overlays
   * such as isodose regions, which are computed by thresholding the RT Dose grid.
   */
  public StructContour(String id, PlanarImage fractionalMask, double weightedPixelCount) {
    super(id, fractionalMask, weightedPixelCount);
  }

  public void setPositionZ(Double z) {
    this.positionZ = z;
  }

  public Double getPositionZ() {
    return positionZ;
  }

  /** Returns the area of the contour in pixels of the image it was drawn on. */
  @Override
  public double getArea() {
    if (area < 0) {
      area = super.getArea();
    }
    return area;
  }

  /**
   * Returns the area in mm² enclosed by the contour points, or 0 without points. It does not depend
   * on the pixels of an image, so it stays exact for a contour of a few pixels.
   */
  public double getAreaInSquareMm() {
    if (points == null || points.length < 9) {
      return 0.0;
    }
    // Half the norm of the sum of the cross products, for a plane of any orientation. The points
    // are taken from the first one to keep the precision far from the origin.
    Vector3d sum = new Vector3d();
    Vector3d previous = new Vector3d();
    for (int i = 3; i + 2 < points.length; i += 3) {
      Vector3d current =
          new Vector3d(points[i] - points[0], points[i + 1] - points[1], points[i + 2] - points[2]);
      sum.add(previous.cross(current));
      previous = current;
    }
    return sum.length() / 2.0;
  }

  /**
   * Returns the raw RTSTRUCT contour points as a flat array of patient-coordinate triplets {@code
   * [x0, y0, z0, x1, y1, z1, ...]} in millimeters.
   *
   * @return the contour points, or {@code null} if not set
   */
  public double[] getPoints() {
    return points;
  }

  public void setPoints(double[] points) {
    this.points = points;
  }

  /**
   * Returns {@code true} when {@code other}, on the same axial plane, is smaller and lies inside
   * this contour. It may touch the outline, but two contours that cross do not enclose each other.
   */
  boolean encloses(StructContour other) {
    double[] inner = other.getPoints();
    if (points == null || inner == null || other.getAreaInSquareMm() >= getAreaInSquareMm()) {
      return false;
    }
    Path2D outline = new Path2D.Double();
    outline.moveTo(points[0], points[1]);
    for (int i = 3; i + 2 < points.length; i += 3) {
      outline.lineTo(points[i], points[i + 1]);
    }
    outline.closePath();

    boolean inside = false;
    for (int i = 0; i + 2 < inner.length; i += 3) {
      if (isOnOutline(inner[i], inner[i + 1])) {
        continue;
      }
      if (!outline.contains(inner[i], inner[i + 1])) {
        return false;
      }
      inside = true;
    }
    return inside;
  }

  private boolean isOnOutline(double x, double y) {
    int last = points.length - 3;
    for (int i = 0, previous = last; i <= last; previous = i, i += 3) {
      if (Line2D.ptSegDist(points[previous], points[previous + 1], points[i], points[i + 1], x, y)
          < ON_OUTLINE) {
        return true;
      }
    }
    return false;
  }
}
