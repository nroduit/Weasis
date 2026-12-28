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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.weasis.dicom.codec.vps.MprViewGeometry;
import org.weasis.dicom.viewer2d.mpr.MprPlacement.Framing;
import org.weasis.dicom.viewer2d.mpr.MprPlacement.Hint;
import org.weasis.dicom.viewer2d.mpr.MprPlacement.Shown;
import org.weasis.dicom.viewer2d.mpr.MprPlacement.Solution;
import org.weasis.dicom.viewer2d.mpr.MprPlacement.Turn;
import org.weasis.dicom.viewer2d.mpr.MprView.Plane;

class MprPlacementTest {

  /** A rectified axial volume: 100 x 120 x 80 mm of 0.5 mm, its depth going to the feet. */
  private static final VolumeFrame FRAME =
      new VolumeFrame(
          new Vector3d(-50, -60, 40),
          new Vector3d(1, 0, 0),
          new Vector3d(0, 1, 0),
          new Vector3d(0, 0, -1),
          new Vector3d(200, 240, 160),
          0.5,
          352);

  private static final Framing FRAMING = new Framing(1.7, 12.5, -31, 640, 410);

  private static void close(Vector3d expected, Vector3d actual, String what) {
    assertTrue(expected.distance(actual) < 1e-6, () -> what + ": " + expected + " / " + actual);
  }

  private static void same(MprViewGeometry expected, MprViewGeometry actual) {
    close(expected.corner(), actual.corner(), "corner");
    close(expected.widthDirection(), actual.widthDirection(), "width direction");
    close(expected.heightDirection(), actual.heightDirection(), "height direction");
    assertEquals(expected.width(), actual.width(), 1e-6);
    assertEquals(expected.height(), actual.height(), 1e-6);
  }

  /** What the views show once the solution is applied in views of the same size. */
  private static MprViewGeometry shown(Solution s, Plane plane) {
    Shown shown = s.planes().get(plane);
    double scale = shown.area().scale(640, 410);
    Framing framing =
        new Framing(scale, shown.area().panX(scale), shown.area().panY(scale), 640, 410);
    return MprPlacement.describe(
        FRAME, plane, s.crosshair(), s.rotation(), shown.turn(), framing, 0);
  }

  /** The first pixel of a view is centered half a view pixel, not half an image pixel, inside. */
  @Test
  void theEdgeOfAViewIsHalfAViewPixelFromItsFirstPixelAtEveryZoom() {
    Vector3d middle = new Vector3d(176, 176, 176);
    for (Turn turn : List.of(Turn.NONE, new Turn(0, 90, false), new Turn(0, 30, true))) {
      for (double scale : new double[] {0.5, 1, 1.3, 8}) {
        MprViewGeometry view =
            MprPlacement.describe(
                FRAME,
                Plane.AXIAL,
                middle,
                new Quaterniond(),
                turn,
                new Framing(scale, 0, 0, 400, 400),
                0);
        double pixel = view.width() / 400;
        // without an offset, the middle of the volume is the center of the pixel at 200, 200
        Vector3d center =
            view.corner()
                .fma(200.5 * pixel, view.widthDirection())
                .fma(200.5 * pixel, view.heightDirection());
        close(new Vector3d(0, 0, 0), center, "zoom " + scale + " " + turn);
      }
    }
  }

  @Test
  void aPlaneInTheMiddleOfTheVolumeHasTheExpectedPatientCoordinates() {
    Vector3d middle = new Vector3d(176, 176, 176);
    // a view of the size of the volume, whose offset undoes the half pixel of the view
    MprViewGeometry axial =
        MprPlacement.describe(
            FRAME,
            Plane.AXIAL,
            middle,
            new Quaterniond(),
            Turn.NONE,
            new Framing(2, 0.25, 0.25, 400, 480),
            3);
    MprViewGeometry coronal =
        MprPlacement.describe(
            FRAME,
            Plane.CORONAL,
            middle,
            new Quaterniond(),
            Turn.NONE,
            new Framing(2, 0.25, 0.25, 400, 320),
            0);
    MprViewGeometry sagittal =
        MprPlacement.describe(
            FRAME,
            Plane.SAGITTAL,
            middle,
            new Quaterniond(),
            Turn.NONE,
            new Framing(2, 0.25, 0.25, 480, 320),
            0);
    close(new Vector3d(-50, -60, 0), axial.corner(), "axial, right anterior");
    close(new Vector3d(0, 1, 0), axial.heightDirection(), "axial, down is posterior");
    assertEquals(100, axial.width(), 1e-9);
    assertEquals(120, axial.height(), 1e-9);
    assertEquals(3, axial.slab());
    close(new Vector3d(-50, 0, 40), coronal.corner(), "coronal, right head");
    close(new Vector3d(0, 0, -1), coronal.heightDirection(), "coronal, down is the feet");
    close(new Vector3d(0, -60, 40), sagittal.corner(), "sagittal, anterior head");
    close(new Vector3d(0, 1, 0), sagittal.widthDirection(), "sagittal, right is posterior");
  }

  static Stream<Arguments> views() {
    List<Quaterniond> rotations =
        List.of(
            new Quaterniond(),
            new Quaterniond().rotateZ(0.4),
            new Quaterniond().rotateXYZ(0.3, -0.5, 1.1),
            new Quaterniond().rotateXYZ(2.8, 0.9, -2.2));
    List<Turn> turns =
        List.of(
            Turn.NONE,
            new Turn(0.4, 0, false),
            new Turn(-1.3, 90, false),
            new Turn(0.2, 33, true),
            new Turn(0, 180, true));
    List<Arguments> all = new ArrayList<>();
    rotations.forEach(r -> turns.forEach(t -> all.add(Arguments.of(r, t))));
    return all.stream();
  }

  private static MprViewGeometry view(Plane plane, Vector3d cross, Quaterniond r, Turn turn) {
    return MprPlacement.describe(FRAME, plane, cross, r, turn, FRAMING, 0);
  }

  @ParameterizedTest
  @MethodSource("views")
  void onePlaneComesBackWithoutAnyHint(Quaterniond rotation, Turn turn) {
    Vector3d cross = new Vector3d(150, 201, 188);
    for (Plane plane : Plane.values()) {
      MprViewGeometry saved = view(plane, cross, rotation, turn);
      Solution solution = MprPlacement.solve(FRAME, List.of(saved), Hint.NONE);
      assertEquals(1, solution.planes().size());
      same(saved, shown(solution, solution.planes().keySet().iterator().next()));
    }
  }

  @ParameterizedTest
  @MethodSource("views")
  void threePlanesComeBackTogetherWithoutAnyHint(Quaterniond rotation, Turn turn) {
    Vector3d cross = new Vector3d(150, 201, 188);
    List<MprViewGeometry> saved =
        Stream.of(Plane.values()).map(p -> view(p, cross, rotation, turn)).toList();
    Solution solution = MprPlacement.solve(FRAME, saved, Hint.NONE);
    assertEquals(3, solution.planes().size());
    assertTrue(solution.others().isEmpty());
    close(cross, solution.crosshair(), "the point the three planes share");
    solution.planes().forEach((plane, s) -> same(saved.get(s.index()), shown(solution, plane)));
  }

  @ParameterizedTest
  @MethodSource("views")
  void theHintGivesTheVeryStateThatWasSaved(Quaterniond rotation, Turn turn) {
    Vector3d cross = new Vector3d(150, 201, 188);
    Hint hint = new Hint(cross, rotation, List.of(Plane.CORONAL), Map.of(Plane.CORONAL, turn));
    MprViewGeometry saved = view(Plane.CORONAL, cross, rotation, turn);
    Solution solution = MprPlacement.solve(FRAME, List.of(saved), hint);
    Shown shown = solution.planes().get(Plane.CORONAL);
    assertNotNull(shown);
    assertAll(
        () -> close(cross, solution.crosshair(), "crosshair"),
        () -> assertEquals(rotation, solution.rotation()),
        () -> assertEquals(turn, shown.turn()),
        () -> assertEquals(FRAMING.panX(), shown.area().panX(FRAMING.scale()), 1e-6),
        () -> assertEquals(FRAMING.panY(), shown.area().panY(FRAMING.scale()), 1e-6),
        () -> assertEquals(FRAMING.scale(), shown.area().scale(640, 410), 1e-9));
  }

  @Test
  void aHintThatContradictsThePlaneIsIgnored() {
    Vector3d cross = new Vector3d(150, 201, 188);
    MprViewGeometry saved = view(Plane.AXIAL, cross, new Quaterniond(), Turn.NONE);
    Hint wrong =
        new Hint(
            new Vector3d(150, 201, 100),
            new Quaterniond().rotateX(0.2),
            List.of(Plane.AXIAL),
            Map.of(Plane.AXIAL, new Turn(1, 45, true)));
    Solution solution = MprPlacement.solve(FRAME, List.of(saved), wrong);
    assertFalse(solution.planes().get(Plane.AXIAL).turn().flip());
    same(saved, shown(solution, Plane.AXIAL));
  }

  @Test
  void anObliquePlaneThatDoesNotFitIsLeftOut() {
    Vector3d cross = new Vector3d(176, 176, 176);
    MprViewGeometry first = view(Plane.AXIAL, cross, new Quaterniond(), Turn.NONE);
    MprViewGeometry tilted = view(Plane.AXIAL, cross, new Quaterniond().rotateX(0.5), Turn.NONE);
    Solution solution = MprPlacement.solve(FRAME, List.of(first, tilted), Hint.NONE);
    assertEquals(List.of(1), solution.others());
    same(first, shown(solution, Plane.AXIAL));
  }
}
