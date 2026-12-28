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

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.joml.Matrix3d;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.weasis.dicom.codec.vps.MprViewGeometry;
import org.weasis.dicom.viewer2d.mpr.MprView.Plane;

/**
 * The geometry between the views of an MPR and planes given in patient coordinates, both ways and
 * without any component: {@link #describe} for a view, {@link #solve} for the crosshair, the
 * rotation of the axes and the framing that show given planes.
 */
final class MprPlacement {

  /** Two directions closer than this are the same (about 0.006 degrees). */
  private static final double SAME_DIRECTION = 1e-4;

  /** Planes whose normals are closer to perpendicular than this fit in one MPR. */
  private static final double PERPENDICULAR = 1e-3;

  /** How far a crosshair may be from a plane it lies on, in units of the volume. */
  private static final double ON_PLANE = 0.05;

  /**
   * From the edge of a view to the center of its first pixel, in pixels of the view: these are the
   * whole numbers its transform maps to the image.
   */
  private static final double PIXEL_CENTER = 0.5;

  /** How the image of a plane is turned: its offset, then the rotation and flip of its view. */
  record Turn(double offset, int degrees, boolean flip) {
    static final Turn NONE = new Turn(0, 0, false);
  }

  /** The framing of a view: its scale, its offset in view axes and its size in pixels. */
  record Framing(double scale, double panX, double panY, double viewWidth, double viewHeight) {}

  /** The area of a plane to show: its middle in view axes and its size, in units. */
  record Area(double x, double y, double width, double height) {
    /** The offset of a view at that scale. */
    double panX(double scale) {
      return x + PIXEL_CENTER / scale;
    }

    double panY(double scale) {
      return y + PIXEL_CENTER / scale;
    }

    /** The scale that shows the whole area in a view of that size. */
    double scale(double viewWidth, double viewHeight) {
      return Math.min(viewWidth / width, viewHeight / height);
    }
  }

  /** What is known of the axes that showed the planes, used where it agrees with them. */
  record Hint(
      Vector3d crosshair, Quaterniond rotation, List<Plane> planes, Map<Plane, Turn> turns) {
    static final Hint NONE = new Hint(null, null, List.of(), Map.of());
  }

  /** A given plane as shown: its index in the list given, how its image is turned, its area. */
  record Shown(int index, Turn turn, Area area) {}

  /**
   * @param crosshair in the space of the slices
   * @param others the indexes of the planes that do not fit in the same MPR
   */
  record Solution(
      Vector3d crosshair, Quaterniond rotation, Map<Plane, Shown> planes, List<Integer> others) {}

  private MprPlacement() {}

  // the rows and the columns of the images, see MprAxis#getRealVolumeTransformation
  private static Vector3d baseRow(Plane plane) {
    return plane == Plane.SAGITTAL ? new Vector3d(0, 1, 0) : new Vector3d(1, 0, 0);
  }

  private static Vector3d baseColumn(Plane plane) {
    return plane == Plane.AXIAL ? new Vector3d(0, 1, 0) : new Vector3d(0, 0, 1);
  }

  /** A direction of the view in the axes of the image: the inverse of GraphicsPane's transform. */
  private static double[] toImage(Turn turn, double x, double y) {
    double fx = turn.flip() ? -x : x;
    double angle = Math.toRadians(turn.degrees());
    double cos = Math.cos(angle);
    double sin = Math.sin(angle);
    return new double[] {fx * cos + y * sin, y * cos - fx * sin};
  }

  private static double[] toView(Turn turn, double x, double y) {
    double angle = Math.toRadians(turn.degrees());
    double cos = Math.cos(angle);
    double sin = Math.sin(angle);
    double rx = x * cos - y * sin;
    return new double[] {turn.flip() ? -rx : rx, x * sin + y * cos};
  }

  private static Vector3d combine(Vector3d row, Vector3d column, double[] p) {
    return new Vector3d(row).mul(p[0]).fma(p[1], column);
  }

  /**
   * What a view shows, in patient coordinates.
   *
   * @param crosshair in the space of the slices
   * @param slab the thickness in mm, 0 for a thin plane
   */
  static MprViewGeometry describe(
      VolumeFrame frame,
      Plane plane,
      Vector3d crosshair,
      Quaterniond rotation,
      Turn turn,
      Framing framing,
      double slab) {
    Quaterniond image = AxesControl.getViewRotation(plane, rotation, turn.offset());
    Vector3d row = image.transform(baseRow(plane));
    Vector3d column = image.transform(baseColumn(plane));
    Vector3d normal = image.transform(plane.getDirection());
    Vector3d center = frame.center();
    double depth = frame.crosshairToVolume(crosshair).sub(center).dot(normal);
    double edge = PIXEL_CENTER / framing.scale();
    double[] middle = toImage(turn, framing.panX() - edge, framing.panY() - edge);

    Vector3d right = combine(row, column, toImage(turn, 1, 0));
    Vector3d down = combine(row, column, toImage(turn, 0, 1));
    double width = framing.viewWidth() / framing.scale();
    double height = framing.viewHeight() / framing.scale();
    Vector3d corner =
        center
            .fma(depth, normal)
            .add(combine(row, column, middle))
            .fma(-width / 2, right)
            .fma(-height / 2, down);
    return new MprViewGeometry(
        frame.toPatient(corner),
        frame.directionToPatient(right),
        frame.directionToPatient(down),
        width * frame.unit(),
        height * frame.unit(),
        slab);
  }

  /** A given plane in the space of the volume. */
  private record Target(
      int index, Vector3d right, Vector3d down, Vector3d normal, Vector3d center) {
    double distance(Vector3d p) {
      return new Vector3d(p).sub(center).dot(normal);
    }
  }

  /**
   * The state of an MPR that shows the planes. The first one is always shown; the ones that are not
   * perpendicular to it are left out.
   */
  static Solution solve(VolumeFrame frame, List<MprViewGeometry> views, Hint hint) {
    List<Target> targets = new ArrayList<>();
    List<Integer> others = new ArrayList<>();
    for (int i = 0; i < views.size(); i++) {
      MprViewGeometry view = views.get(i);
      Vector3d right = frame.directionToVolume(view.widthDirection()).normalize();
      Vector3d down = frame.directionToVolume(view.heightDirection()).normalize();
      Vector3d normal = new Vector3d(right).cross(down).normalize();
      boolean fits =
          targets.size() < 3
              && targets.stream().allMatch(t -> Math.abs(t.normal().dot(normal)) < PERPENDICULAR);
      if (fits) {
        targets.add(new Target(i, right, down, normal, frame.toVolume(view.center())));
      } else {
        others.add(i);
      }
    }
    Map<Plane, Target> assigned = assign(targets, hint);
    Quaterniond rotation =
        agrees(hint.rotation(), assigned) ? new Quaterniond(hint.rotation()) : rotation(assigned);
    Vector3d crosshair = crosshair(frame, targets, hint);
    Map<Plane, Shown> planes = new EnumMap<>(Plane.class);
    assigned.forEach(
        (plane, target) -> {
          Turn turn = turn(plane, target, rotation, hint.turns().get(plane));
          planes.put(
              plane,
              new Shown(target.index(), turn, area(frame, views, plane, target, rotation, turn)));
        });
    return new Solution(frame.volumeToCrosshair(crosshair), rotation, planes, others);
  }

  private static Map<Plane, Target> assign(List<Target> targets, Hint hint) {
    Map<Plane, Target> named = new EnumMap<>(Plane.class);
    for (Target target : targets) {
      Plane plane =
          target.index() < hint.planes().size() ? hint.planes().get(target.index()) : null;
      if (plane != null) {
        named.putIfAbsent(plane, target);
      }
    }
    if (named.size() == targets.size()) {
      return named;
    }
    List<Map<Plane, Target>> candidates = new ArrayList<>();
    assignments(targets, 0, new EnumMap<>(Plane.class), candidates);
    Map<Plane, Target> best = null;
    double bestScore = -1;
    for (Map<Plane, Target> candidate : candidates) {
      double score = 0;
      for (Map.Entry<Plane, Target> e : candidate.entrySet()) {
        score += Math.abs(e.getKey().getDirection().dot(e.getValue().normal()));
      }
      if (score > bestScore + 1e-9) {
        bestScore = score;
        best = candidate;
      }
    }
    return best;
  }

  private static void assignments(
      List<Target> targets, int i, Map<Plane, Target> partial, List<Map<Plane, Target>> out) {
    if (i == targets.size()) {
      out.add(new EnumMap<>(partial));
      return;
    }
    for (Plane plane : Plane.values()) {
      if (!partial.containsKey(plane)) {
        partial.put(plane, targets.get(i));
        assignments(targets, i + 1, partial, out);
        partial.remove(plane);
      }
    }
  }

  private static boolean agrees(Quaterniond rotation, Map<Plane, Target> planes) {
    return rotation != null
        && rotation.isFinite()
        && planes.entrySet().stream()
            .allMatch(
                e -> {
                  Vector3d axis = rotation.transform(e.getKey().getDirection());
                  // the sine of the angle: a cosine near 1 cannot tell small angles apart
                  return axis.cross(e.getValue().normal()).length() < SAME_DIRECTION;
                });
  }

  /** The smallest rotation of the axes that puts them on the normals, whichever way these point. */
  private static Quaterniond rotation(Map<Plane, Target> planes) {
    if (planes.size() == 1) {
      Map.Entry<Plane, Target> e = planes.entrySet().iterator().next();
      Vector3d axis = e.getKey().getDirection();
      Vector3d normal = new Vector3d(e.getValue().normal());
      if (axis.dot(normal) < 0) {
        normal.negate();
      }
      return new Quaterniond().rotationTo(axis, normal);
    }
    Quaterniond best = null;
    for (int signs = 0; signs < 8; signs++) {
      Vector3d[] axes = new Vector3d[3];
      for (Map.Entry<Plane, Target> e : planes.entrySet()) {
        int i = e.getKey().axisIndex();
        axes[i] = new Vector3d(e.getValue().normal());
        if ((signs >> i & 1) != 0) {
          axes[i].negate();
        }
      }
      for (int i = 0; i < 3; i++) {
        if (axes[i] == null) {
          axes[i] = new Vector3d(axes[(i + 1) % 3]).cross(axes[(i + 2) % 3]);
        }
      }
      Matrix3d matrix = new Matrix3d(axes[0], axes[1], axes[2]);
      if (matrix.determinant() > 0) {
        Quaterniond q = new Quaterniond().setFromNormalized(matrix).normalize();
        if (best == null || Math.abs(q.w) > Math.abs(best.w) + 1e-9) {
          best = q;
        }
      }
    }
    return best;
  }

  /** The crosshair of the hint when it lies on every plane, else the middle of the first one. */
  private static Vector3d crosshair(VolumeFrame frame, List<Target> targets, Hint hint) {
    if (hint.crosshair() != null) {
      Vector3d p = frame.crosshairToVolume(hint.crosshair());
      if (p.isFinite() && targets.stream().allMatch(t -> Math.abs(t.distance(p)) < ON_PLANE)) {
        return p;
      }
    }
    Vector3d p = new Vector3d(targets.getFirst().center());
    for (Target target : targets) {
      p.fma(-target.distance(p), target.normal());
    }
    return p;
  }

  /** How the image of a plane is turned to put its rows and columns along the given directions. */
  private static Turn turn(Plane plane, Target target, Quaterniond rotation, Turn known) {
    if (known != null) {
      Quaterniond image = AxesControl.getViewRotation(plane, rotation, known.offset());
      Vector3d row = image.transform(baseRow(plane));
      Vector3d column = image.transform(baseColumn(plane));
      if (combine(row, column, toImage(known, 1, 0)).distance(target.right()) < SAME_DIRECTION
          && combine(row, column, toImage(known, 0, 1)).distance(target.down()) < SAME_DIRECTION) {
        return known;
      }
    }
    Vector3d facing = rotation.transform(baseRow(plane).cross(baseColumn(plane)));
    boolean flip = facing.dot(target.normal()) < 0;
    Vector3d row = new Vector3d(target.right());
    if (flip) {
      row.negate();
    }
    new Quaterniond(rotation).conjugate().transform(row);
    // the angle of getViewRotation that turns the base row onto this one
    double offset =
        switch (plane) {
          case AXIAL -> -Math.atan2(row.y, row.x);
          case CORONAL -> Math.atan2(-row.z, row.x);
          case SAGITTAL -> -Math.atan2(row.z, row.y);
        };
    return new Turn(offset, 0, flip);
  }

  private static Area area(
      VolumeFrame frame,
      List<MprViewGeometry> views,
      Plane plane,
      Target target,
      Quaterniond rotation,
      Turn turn) {
    Quaterniond image = AxesControl.getViewRotation(plane, rotation, turn.offset());
    Vector3d middle = new Vector3d(target.center()).sub(frame.center());
    double x = middle.dot(image.transform(baseRow(plane)));
    double y = middle.dot(image.transform(baseColumn(plane)));
    double[] shown = toView(turn, x, y);
    MprViewGeometry view = views.get(target.index());
    return new Area(shown[0], shown[1], view.width() / frame.unit(), view.height() / frame.unit());
  }
}
