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

import java.util.List;
import org.joml.Vector3d;

/**
 * A drawing of a volumetric presentation state, in the patient coordinate system (PS3.3 C.11.28).
 *
 * @param type how the points are read
 * @param points the points in LPS, mm
 * @param text the text shown with it, null for none
 * @param clipped whether it shows only where the view cuts it
 */
public record VolumetricAnnotation(Type type, List<Vector3d> points, String text, boolean clipped) {

  /** The graphic types of PS3.3 C.18.9.1.2. */
  public enum Type {
    POINT(1),
    MULTIPOINT(1),
    POLYLINE(2),
    /** Closed: the last point repeats the first one. */
    POLYGON(4),
    /** The two ends of the major axis, then those of the minor axis. */
    ELLIPSE(4),
    ELLIPSOID(6);

    private final int minimum;

    Type(int minimum) {
      this.minimum = minimum;
    }

    public int minimumPoints() {
      return minimum;
    }
  }

  public VolumetricAnnotation {
    points = List.copyOf(points);
    if (points.size() < type.minimumPoints()) {
      throw new IllegalArgumentException(type + " with " + points.size() + " point(s)");
    }
  }
}
