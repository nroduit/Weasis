/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.rt;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.opencv.core.Core;
import org.opencv.core.Mat;
import org.weasis.opencv.natives.NativeLibrary;

@DisplayNameGeneration(ReplaceUnderscores.class)
class RtSetContourMaskTest {

  @BeforeAll
  static void load_opencv_native_library() {
    try {
      NativeLibrary.loadLibraryFromLibraryName();
      return;
    } catch (UnsatisfiedLinkError e) {
      // fall through to the sibling module
    }
    String arch = System.getProperty("os.arch");
    String cpu = "amd64".equals(arch) ? "x86-64" : "aarch64".equals(arch) ? "aarch64" : null;
    Path lib =
        cpu == null
            ? null
            : Path.of("..", "..", "weasis-opencv", "weasis-opencv-core-linux-" + cpu)
                .resolve(Path.of("target", "classes", "natives", "libopencv_java.so"));
    Assumptions.assumeTrue(
        lib != null && Files.isRegularFile(lib), "OpenCV native library not available");
    NativeLibrary.loadLibraryFromAbsolutePath(lib);
  }

  /** A dose grid of 12 x 10 voxels whose centers are 2 mm apart, from (-10, 4) mm. */
  private static DoseLut doseGrid() {
    double[] x = new double[12];
    for (int i = 0; i < x.length; i++) {
      x[i] = -10.0 + 2.0 * i;
    }
    double[] y = new double[10];
    for (int j = 0; j < y.length; j++) {
      y[j] = 4.0 + 2.0 * j;
    }
    return new DoseLut(x, y);
  }

  /** A contour in patient coordinates (mm), from voxel coordinates of {@link #doseGrid()}. */
  private static StructContour contour(double... voxels) {
    double[] points = new double[voxels.length / 2 * 3];
    for (int i = 0, p = 0; i < voxels.length; i += 2, p += 3) {
      points[p] = -10.0 + 2.0 * voxels[i];
      points[p + 1] = 4.0 + 2.0 * voxels[i + 1];
      points[p + 2] = 7.5;
    }
    StructContour contour = new StructContour("1", List.of());
    contour.setPoints(points);
    return contour;
  }

  private static int countVoxels(StructContour contour) {
    Mat mask = RtSet.calculateContourMask(doseGrid(), contour);
    try {
      return Core.countNonZero(mask);
    } finally {
      mask.release();
    }
  }

  @Test
  void a_square_holds_the_voxels_whose_center_is_inside() {
    // Centers 3, 4 and 5 on both axes: 9 voxels for an area of 10.24
    assertEquals(9, countVoxels(contour(2.4, 2.4, 5.6, 2.4, 5.6, 5.6, 2.4, 5.6)));
  }

  @Test
  void a_diamond_holds_the_voxels_whose_center_is_inside() {
    // Centers with |dx| + |dy| <= 2 around (5, 5): 13 voxels for an area of 13.52
    assertEquals(13, countVoxels(contour(5, 2.4, 7.6, 5, 5, 7.6, 2.4, 5)));
  }

  @Test
  void a_contour_smaller_than_a_voxel_spacing_holds_no_voxel() {
    assertEquals(0, countVoxels(contour(3.2, 3.2, 3.8, 3.2, 3.8, 3.8, 3.2, 3.8)));
  }

  private static int countPlaneVoxels(StructContour... contours) {
    Mat mask = RtSet.calculatePlaneMask(doseGrid(), List.of(contours));
    try {
      return Core.countNonZero(mask);
    } finally {
      mask.release();
    }
  }

  @Test
  void a_plane_leaves_out_the_holes_and_keeps_the_separate_parts() {
    // 7 x 7, 3 x 3 and 1 voxels, then 2 x 2 voxels on the side
    StructContour outer = contour(0.5, 0.5, 7.5, 0.5, 7.5, 7.5, 0.5, 7.5);
    StructContour hole = contour(2.5, 2.5, 5.5, 2.5, 5.5, 5.5, 2.5, 5.5);
    StructContour island = contour(3.5, 3.5, 4.5, 3.5, 4.5, 4.5, 3.5, 4.5);
    StructContour part = contour(8.5, 0.5, 10.5, 0.5, 10.5, 2.5, 8.5, 2.5);
    assertEquals(49, countPlaneVoxels(outer));
    assertEquals(40, countPlaneVoxels(hole, outer));
    assertEquals(41, countPlaneVoxels(island, hole, outer));
    assertEquals(45, countPlaneVoxels(part, island, hole, outer));
  }
}
