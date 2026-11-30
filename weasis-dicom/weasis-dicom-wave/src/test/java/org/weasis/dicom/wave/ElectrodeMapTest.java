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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(ReplaceUnderscores.class)
class ElectrodeMapTest {

  private static double angle(String a, String b) {
    double[] p = ElectrodeLayout.onSphere(a);
    double[] q = ElectrodeLayout.onSphere(b);
    double dot = p[0] * q[0] + p[1] * q[1] + p[2] * q[2];
    return Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, dot))));
  }

  @Test
  void the_template_follows_the_ten_and_twenty_percent_steps() {
    // midline: 10 % of the half arc between neighbors (18 degrees), 20 % between 10-20 electrodes
    assertEquals(36, angle("Fz", "Cz"), 1e-9);
    assertEquals(36, angle("Cz", "Pz"), 1e-9);
    assertEquals(36, angle("Fpz", "Fz"), 1e-9);
    assertEquals(18, angle("Fz", "FCz"), 1e-9);
    // coronal line: T7 - C3 - Cz - C4 - T8 in steps of 20 %
    assertEquals(36, angle("T7", "C3"), 1e-9);
    assertEquals(36, angle("C3", "Cz"), 1e-9);
    assertEquals(18, angle("C3", "C1"), 1e-9);
    // the ring: 10 % of the circumference between neighbors, at 72 degrees from Cz
    assertEquals(72, angle("Cz", "F7"), 1e-9);
    assertEquals(72, angle("Cz", "O1"), 1e-9);
    assertEquals(angle("Fp1", "F7"), angle("F7", "T7"), 1e-9);
    // F3 is halfway from F7 to Fz, left and in front
    assertEquals(angle("F7", "F3"), angle("F3", "Fz"), 1e-9);
    double[] f3 = ElectrodeLayout.onSphere("F3");
    assertTrue(f3[0] < 0 && f3[1] > 0 && f3[2] > 0);
    double[] p4 = ElectrodeLayout.onSphere("P4");
    assertTrue(p4[0] > 0 && p4[1] < 0);
    // left and right mirror each other
    assertEquals(-f3[0], ElectrodeLayout.onSphere("F4")[0], 1e-12);
    assertEquals(f3[1], ElectrodeLayout.onSphere("F4")[1], 1e-12);
  }

  @Test
  void names_match_whatever_their_case_and_generation() {
    assertNotNull(ElectrodeLayout.onSphere("fp1"));
    assertEquals(0, angle("T3", "T7"), 1e-5);
    assertEquals(0, angle("T6", "P8"), 1e-5);
    assertEquals(0, angle("A1", "M1"), 1e-5);
    assertNull(ElectrodeLayout.onSphere("ECG"));
    assertTrue(ElectrodeLayout.isScalp("Cz"));
    assertFalse(ElectrodeLayout.isScalp("B'3"));
    // all the names of the 21-channel and of the 64-channel caps of the test set
    for (String name :
        List.of(
            "Fp1", "Fp2", "F7", "F3", "Fz", "F4", "F8", "T3", "C3", "Cz", "C4", "T4", "T5", "P3",
            "Pz", "P4", "T6", "O1", "O2", "A1", "A2", "AF3", "FC5", "CP6", "PO7", "TP8", "FT7",
            "Oz", "POz", "CPz", "AFz", "Fpz", "C5", "P1", "F2")) {
      assertNotNull(ElectrodeLayout.onMap(name), name);
    }
  }

  @Test
  void the_map_places_cz_at_the_center_and_the_ring_at_four_fifths() {
    assertEquals(
        0, Math.hypot(ElectrodeLayout.onMap("Cz")[0], ElectrodeLayout.onMap("Cz")[1]), 1e-12);
    double[] t7 = ElectrodeLayout.onMap("T7");
    assertEquals(-0.8, t7[0], 1e-9);
    assertEquals(0, t7[1], 1e-9);
    double[] fpz = ElectrodeLayout.onMap("Fpz");
    assertEquals(0.8, fpz[1], 1e-9);
    assertTrue(VoltageMap.hasPosition("O2"));
    assertFalse(VoltageMap.hasPosition("A1"), "earlobes are below the equator");
    assertFalse(VoltageMap.hasPosition("Chin"));
    // a map position goes back to its electrode on the sphere
    double[] back = VoltageMap.toSphere(t7[0], t7[1]);
    double[] onSphere = ElectrodeLayout.onSphere("T7");
    for (int i = 0; i < 3; i++) {
      assertEquals(onSphere[i], back[i], 1e-9);
    }
  }

  @Test
  void the_interpolation_gives_each_electrode_its_value_and_stays_between_them() {
    List<double[]> electrodes = new ArrayList<>();
    for (String name : List.of("F3", "F4", "P3", "P4", "Cz")) {
      electrodes.add(ElectrodeLayout.onSphere(name));
    }
    double[] values = {40, -40, 10, -10, 0};
    for (int i = 0; i < values.length; i++) {
      assertEquals(values[i], VoltageMap.interpolate(electrodes.get(i), electrodes, values), 1e-9);
    }
    double between = VoltageMap.interpolate(ElectrodeLayout.onSphere("F1"), electrodes, values);
    assertTrue(between > 0 && between < 40, "between Fz side values: " + between);
    double mirrored = VoltageMap.interpolate(ElectrodeLayout.onSphere("F2"), electrodes, values);
    assertEquals(-between, mirrored, 1e-9);
    assertEquals(Color.WHITE, VoltageMap.color(0));
    assertTrue(VoltageMap.color(1).getRed() > 200 && VoltageMap.color(1).getBlue() < 60);
    assertTrue(VoltageMap.color(-1).getBlue() > 190 && VoltageMap.color(-1).getRed() < 60);
    assertEquals(VoltageMap.color(1), VoltageMap.color(5), "clipped at the scale");
  }

  @Test
  void depth_electrodes_are_found_from_their_names() {
    List<String> seeg =
        List.of("A1", "A2", "A3", "A4", "B'1", "B'2", "B'3", "TB10", "TB11", "TB12", "ECG");
    Map<String, List<String>> shafts = Seeg.shafts(seeg);
    assertEquals(List.of("A", "B'", "TB"), new ArrayList<>(shafts.keySet()));
    assertEquals(List.of("A1", "A2", "A3", "A4"), shafts.get("A"));
    Montage bipolar = Seeg.bipolar("b", seeg);
    assertEquals(3 + 2 + 2 + 1, bipolar.rows().size());
    assertEquals("A1-A2", bipolar.rows().get(0).title());
    assertEquals("TB11-TB12", bipolar.rows().get(6).title());
    assertNull(bipolar.rows().get(7).reference(), "the ECG stays as recorded");
    // a scalp recording has midline or polar electrodes, whatever F1 F2 F3 F4 look like
    assertTrue(
        Seeg.shafts(List.of("F1", "F2", "F3", "F4", "C1", "C2", "C3", "C4", "Cz")).isEmpty());
    assertTrue(Seeg.shafts(List.of("Fp1", "A1", "A2", "A3", "B1", "B2", "B3")).isEmpty());
    // one shaft, or contacts that do not follow each other: not enough to tell
    assertTrue(Seeg.shafts(List.of("A1", "A2", "A3", "X")).isEmpty());
    assertTrue(Seeg.shafts(List.of("A1", "A3", "A5", "B1", "B2", "B3")).isEmpty());
    assertNull(Seeg.bipolar("b", List.of("Fz", "Cz", "Pz")));
  }
}
