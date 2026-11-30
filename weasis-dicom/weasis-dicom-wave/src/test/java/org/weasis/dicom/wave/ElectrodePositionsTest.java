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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

@DisplayNameGeneration(ReplaceUnderscores.class)
class ElectrodePositionsTest {

  private static final String TSV =
      "name\tx\ty\tz\tsize\n"
          + "Fp1\t-2.5\t9.0\t4.0\t5\n"
          + "T3\t-8.0\t0.0\t1.0\t5\n"
          + "Cz\t0\t0\t10\tn/a\n"
          + "REF\tn/a\tn/a\tn/a\tn/a\n"
          + "short\n";

  @Test
  void scanner_positions_are_kept_in_the_patient_coordinates_of_dicom() {
    ElectrodePositions positions =
        ElectrodePositions.parse(
            TSV, "{\"iEEGCoordinateSystem\": \"ScanRAS\", \"iEEGCoordinateUnits\": \"cm\"}");
    assertTrue(positions.isScannerSpace());
    assertEquals(10, positions.millimetersPerUnit());
    assertEquals(3, positions.lps().size(), "the electrode without a position is skipped");
    // right-anterior-superior in centimeters to left-posterior-superior in millimeters
    assertArrayEquals(new double[] {25, -90, 40}, positions.position("Fp1"), 1e-9);
    assertArrayEquals(new double[] {0, 0, 100}, positions.position("CZ"), 1e-9);
    // T3 of the table answers for T7 of the recording
    assertArrayEquals(new double[] {80, 0, 10}, positions.position("T7"), 1e-9);
    assertNull(positions.position("REF"));
    assertNull(positions.position("O1"));
  }

  @Test
  void another_system_or_none_is_not_the_scanner_space() {
    ElectrodePositions captrak =
        ElectrodePositions.parse(
            TSV, "{\"EEGCoordinateSystem\": \"CapTrak\", \"EEGCoordinateUnits\": \"m\"}");
    assertFalse(captrak.isScannerSpace());
    assertEquals("CapTrak", captrak.system());
    assertEquals(1000, captrak.millimetersPerUnit());
    ElectrodePositions unknown = ElectrodePositions.parse(TSV, null);
    assertFalse(unknown.isScannerSpace());
    assertNull(unknown.system());
    assertArrayEquals(new double[] {2.5, -9, 4}, unknown.position("Fp1"), 1e-9);
    // of an EEG and an iEEG system in one file, the one of the implanted electrodes
    ElectrodePositions both =
        ElectrodePositions.parse(
            TSV,
            "{\"EEGCoordinateSystem\": \"CapTrak\", \"iEEGCoordinateSystem\": \"ScanRAS\","
                + " \"iEEGCoordinateUnits\": \"mm\"}");
    assertTrue(both.isScannerSpace());
  }

  @Test
  void a_table_without_its_columns_is_refused() {
    assertThrows(
        IllegalArgumentException.class, () -> ElectrodePositions.parse("label\tx\ty\n", null));
    assertThrows(IllegalArgumentException.class, () -> ElectrodePositions.parse(TSV, "{not json"));
    // columns in another order, with a carriage return
    ElectrodePositions positions =
        ElectrodePositions.parse("z\ty\tx\tname\r\n1\t2\t3\tOz\r\n", null);
    assertArrayEquals(new double[] {-3, -2, 1}, positions.position("Oz"), 1e-9);
  }

  @Test
  void the_coordsystem_of_a_table_is_its_sibling_or_the_only_one(@TempDir Path dir)
      throws IOException {
    Path table = dir.resolve("sub-01_space-ScanRAS_electrodes.tsv");
    Files.writeString(table, TSV);
    assertNull(ElectrodePositions.coordsystemOf(table));
    assertFalse(ElectrodePositions.read(table).isScannerSpace());
    Path other = dir.resolve("sub-01_coordsystem.json");
    Files.writeString(
        other, "{\"iEEGCoordinateSystem\": \"ScanRAS\", \"iEEGCoordinateUnits\": \"mm\"}");
    assertEquals(other, ElectrodePositions.coordsystemOf(table), "the only one of the folder");
    assertTrue(ElectrodePositions.read(table).isScannerSpace());
    Path sibling = dir.resolve("sub-01_space-ScanRAS_coordsystem.json");
    Files.writeString(
        sibling, "{\"iEEGCoordinateSystem\": \"Other\", \"iEEGCoordinateUnits\": \"mm\"}");
    assertEquals(sibling, ElectrodePositions.coordsystemOf(table), "the same prefix first");
  }
}
