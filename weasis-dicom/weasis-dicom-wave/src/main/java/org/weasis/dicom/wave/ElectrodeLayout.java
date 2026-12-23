/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.wave;

import java.util.HashMap;
import java.util.Map;

/**
 * The scalp electrodes of the international 10-20 system and of its 10-10 extension on a sphere,
 * built from their definition: the vertex Cz at the pole, the ring Fpz - T7 - Oz - T8 at 10 % of
 * the nasion - inion arc above the equator (72 degrees from Cz), the midline and the coronal line
 * in steps of 10 % (18 degrees), every other electrode at equal steps along the arc from its ring
 * electrode to its midline electrode. A template: the electrodes of a patient are where the cap was
 * put, which only a measurement gives.
 */
public final class ElectrodeLayout {

  /** Degrees from Cz of the ring of the temporal and polar electrodes. */
  static final double RING = 72;

  private static final Map<String, double[]> UNIT = new HashMap<>();

  static {
    // Midline, front to back: polar angle and side (azimuth 0 in front, 180 behind)
    String[] front = {"FPZ", "AFZ", "FZ", "FCZ"}; // NON-NLS
    String[] back = {"OZ", "POZ", "PZ", "CPZ"}; // NON-NLS
    for (int i = 0; i < 4; i++) {
      put(front[i], RING - 18 * i, 0);
      put(back[i], RING - 18 * i, 180);
    }
    put("CZ", 0, 0); // NON-NLS
    put("NZ", 90, 0); // NON-NLS
    put("IZ", 90, 180); // NON-NLS
    // The ring, by azimuth from the front; odd numbers on the left
    String[][] ring = {
      {"FP1", "FP2"},
      {"AF7", "AF8"},
      {"F7", "F8"},
      {"FT7", "FT8"},
      {"T7", "T8"}, // NON-NLS
      {"TP7", "TP8"},
      {"P7", "P8"},
      {"PO7", "PO8"},
      {"O1", "O2"} // NON-NLS
    };
    for (int i = 0; i < ring.length; i++) {
      put(ring[i][0], RING, -18.0 * (i + 1));
      put(ring[i][1], RING, 18.0 * (i + 1));
    }
    // Below the ring, on the equator
    String[][] low = {
      {"F9", "F10"}, {"FT9", "FT10"}, {"T9", "T10"}, {"TP9", "TP10"}, {"P9", "P10"} // NON-NLS
    };
    for (int i = 0; i < low.length; i++) {
      put(low[i][0], 90, -18.0 * (i + 3));
      put(low[i][1], 90, 18.0 * (i + 3));
    }
    // Mastoids (the earlobes A1 and A2 are matched to them), below the equator
    put("M1", 108, -108); // NON-NLS
    put("M2", 108, 108); // NON-NLS
    // The rows between the ring and the midline: 5 and 6 at a quarter of the arc, 3 and 4 at the
    // half, 1 and 2 at three quarters
    String[][] rows = {
      {"AF", "AF7", "AF8", "AFZ"}, {"F", "F7", "F8", "FZ"}, {"FC", "FT7", "FT8", "FCZ"}, // NON-NLS
      {"C", "T7", "T8", "CZ"}, {"CP", "TP7", "TP8", "CPZ"}, {"P", "P7", "P8", "PZ"}, // NON-NLS
      {"PO", "PO7", "PO8", "POZ"} // NON-NLS
    };
    for (String[] row : rows) {
      for (int k = 1; k <= 3; k++) {
        double t = k / 4.0;
        UNIT.put(row[0] + (7 - 2 * k), along(UNIT.get(row[1]), UNIT.get(row[3]), t));
        UNIT.put(row[0] + (8 - 2 * k), along(UNIT.get(row[2]), UNIT.get(row[3]), t));
      }
    }
  }

  private ElectrodeLayout() {}

  private static void put(String name, double polarDegrees, double azimuthDegrees) {
    double polar = Math.toRadians(polarDegrees);
    double azimuth = Math.toRadians(azimuthDegrees);
    UNIT.put(
        name,
        new double[] {
          Math.sin(polar) * Math.sin(azimuth), Math.sin(polar) * Math.cos(azimuth), Math.cos(polar)
        });
  }

  /** The point at the share {@code t} of the great arc from {@code a} to {@code b}. */
  private static double[] along(double[] a, double[] b, double t) {
    double dot = Math.max(-1, Math.min(1, a[0] * b[0] + a[1] * b[1] + a[2] * b[2]));
    double angle = Math.acos(dot);
    double sin = Math.sin(angle);
    if (sin < 1e-9) {
      return a.clone();
    }
    double wa = Math.sin((1 - t) * angle) / sin;
    double wb = Math.sin(t * angle) / sin;
    return new double[] {wa * a[0] + wb * b[0], wa * a[1] + wb * b[1], wa * a[2] + wb * b[2]};
  }

  /**
   * The position of an electrode on the unit sphere: x to the right of the head, y to the front, z
   * up; null for a name that is not of the 10-10 system. The name is matched as {@link
   * Montage#electrode} gives it (T3 as T7, A1 as M1...).
   */
  public static double[] onSphere(String channelName) {
    double[] p = UNIT.get(Montage.electrode(channelName));
    return p == null ? null : p.clone();
  }

  /**
   * The position of an electrode on the map of the head seen from above, nose up: the distance to
   * the center is the angle from Cz, 1 at the equator (the ring is at 0.8); null for an unknown
   * name.
   */
  public static double[] onMap(String channelName) {
    double[] p = UNIT.get(Montage.electrode(channelName));
    if (p == null) {
      return null;
    }
    double radius = Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, p[2])))) / 90;
    double norm = Math.hypot(p[0], p[1]);
    return norm < 1e-12
        ? new double[] {0, 0}
        : new double[] {radius * p[0] / norm, radius * p[1] / norm};
  }

  /** Whether a channel name is a scalp electrode of the 10-10 system. */
  public static boolean isScalp(String channelName) {
    return UNIT.containsKey(Montage.electrode(channelName));
  }
}
