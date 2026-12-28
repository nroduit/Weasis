/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.codec.vps;

import org.joml.Vector3d;

/**
 * The plane a planar MPR view shows, in the patient coordinate system (LPS, mm): PS3.3 C.11.26.
 *
 * @param corner the top left corner of the view
 * @param widthDirection unit vector along the width of the view, from left to right
 * @param heightDirection unit vector along the height of the view, from top to bottom
 * @param width the width of the view
 * @param height the height of the view
 * @param slab the thickness of the slab centered on the plane, 0 for a thin plane
 */
public record MprViewGeometry(
    Vector3d corner,
    Vector3d widthDirection,
    Vector3d heightDirection,
    double width,
    double height,
    double slab) {

  private static final double TOLERANCE = 1e-3;

  public MprViewGeometry {
    corner = new Vector3d(corner);
    widthDirection = new Vector3d(widthDirection).normalize();
    heightDirection = new Vector3d(heightDirection).normalize();
    if (!corner.isFinite() || !widthDirection.isFinite() || !heightDirection.isFinite()) {
      throw new IllegalArgumentException("The plane of the view is not defined");
    }
    if (!(width > 0) || !(height > 0) || !(slab >= 0)) {
      throw new IllegalArgumentException("The view has no size: " + width + " x " + height);
    }
    if (Math.abs(widthDirection.dot(heightDirection)) > TOLERANCE) {
      throw new IllegalArgumentException("The directions of the view are not perpendicular");
    }
  }

  public Vector3d normal() {
    return new Vector3d(widthDirection).cross(heightDirection).normalize();
  }

  public Vector3d center() {
    return new Vector3d(corner).fma(width / 2, widthDirection).fma(height / 2, heightDirection);
  }

  /** The signed distance of a point to the plane, in mm. */
  public double distance(Vector3d point) {
    return new Vector3d(point).sub(corner).dot(normal());
  }

  /** Where the point falls in the view, as fractions of its width and height. */
  public double[] toView(Vector3d point) {
    Vector3d d = new Vector3d(point).sub(corner);
    return new double[] {d.dot(widthDirection) / width, d.dot(heightDirection) / height};
  }
}
