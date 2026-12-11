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

import jakarta.json.JsonObject;
import jakarta.json.JsonReader;
import jakarta.json.JsonValue;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;
import org.weasis.core.api.util.JsonUtil;

/**
 * The positions of the electrodes of a recording in the space of an image, read from the files of
 * the Brain Imaging Data Structure (BIDS): {@code *_electrodes.tsv} (a tab-separated table with the
 * columns name, x, y, z) and its {@code *_coordsystem.json}, which names the coordinate system and
 * the unit. The positions are kept in the DICOM patient coordinate system (LPS, millimeters) so
 * that a viewer of the image can be sent to an electrode.
 *
 * <p>Only the system {@code ScanRAS} relates to a DICOM image without a registration: the scanner
 * coordinates of the anatomical image, x to the right, y to the front, z up, that is the patient
 * coordinates of DICOM with x and y of the other sign. Positions in another system (a template, a
 * head frame) are not in the space of the image of the patient.
 *
 * @param system the coordinate system the file declares, or null when no coordsystem.json was found
 * @param millimetersPerUnit the unit of the file in millimeters
 * @param lps the positions by electrode, as {@link Montage#electrode} names them, in LPS mm
 */
public record ElectrodePositions(
    String system, double millimetersPerUnit, Map<String, double[]> lps) {

  /** The BIDS coordinate system that is the scanner space of the anatomical image. */
  public static final String SCAN_RAS = "ScanRAS"; // NON-NLS

  /** Whether the file declares positions in the scanner space of the image. */
  public boolean isScannerSpace() {
    return SCAN_RAS.equalsIgnoreCase(system);
  }

  /** The position of an electrode in LPS mm, or null when the file does not hold it. */
  public double[] position(String channelName) {
    double[] p = lps.get(Montage.electrode(channelName));
    return p == null ? null : p.clone();
  }

  /**
   * Reads the positions of an electrodes table.
   *
   * @param tsv the text of {@code *_electrodes.tsv}: a header line naming the columns, then one
   *     line per electrode; an electrode whose position is "n/a" is skipped
   * @param coordsystem the text of {@code *_coordsystem.json}, or null when there is none: the
   *     positions are then taken as given in millimeters, in an unknown system
   * @throws IllegalArgumentException when the table has no name, x, y or z column
   */
  public static ElectrodePositions parse(String tsv, String coordsystem) {
    String system = null;
    double scale = 1;
    if (coordsystem != null && !coordsystem.isBlank()) {
      try (JsonReader reader = JsonUtil.createReader(new StringReader(coordsystem))) {
        JsonObject json = reader.readObject();
        // iEEGCoordinateSystem, EEGCoordinateSystem, MEGCoordinateSystem...: the first one found
        for (Map.Entry<String, JsonValue> entry : json.entrySet()) {
          String key = entry.getKey();
          if (entry.getValue().getValueType() != JsonValue.ValueType.STRING) {
            continue;
          }
          String value = json.getString(key);
          if (key.endsWith("EEGCoordinateSystem") && (system == null || key.startsWith("iEEG"))) {
            system = value;
          }
          if (key.endsWith("EEGCoordinateUnits")) { // NON-NLS
            scale = unit(value);
          }
        }
      } catch (RuntimeException e) {
        throw new IllegalArgumentException("Unreadable coordsystem.json: " + e.getMessage(), e);
      }
    }
    String[] lines = tsv.split("\\R");
    if (lines.length == 0) {
      throw new IllegalArgumentException("Empty electrodes table");
    }
    String[] header = lines[0].split("\t", -1);
    int name = column(header, "name"); // NON-NLS
    int x = column(header, "x"); // NON-NLS
    int y = column(header, "y"); // NON-NLS
    int z = column(header, "z"); // NON-NLS
    if (name < 0 || x < 0 || y < 0 || z < 0) {
      throw new IllegalArgumentException("An electrodes table needs the columns name, x, y, z");
    }
    Map<String, double[]> positions = new LinkedHashMap<>();
    for (int i = 1; i < lines.length; i++) {
      String[] cells = lines[i].split("\t", -1);
      if (cells.length <= Math.max(Math.max(name, x), Math.max(y, z))) {
        continue;
      }
      try {
        double rx = Double.parseDouble(cells[x].trim()) * scale;
        double ry = Double.parseDouble(cells[y].trim()) * scale;
        double rz = Double.parseDouble(cells[z].trim()) * scale;
        // RAS of the file to the LPS of DICOM
        positions.putIfAbsent(Montage.electrode(cells[name]), new double[] {-rx, -ry, rz});
      } catch (NumberFormatException e) {
        // "n/a": an electrode without a position
      }
    }
    return new ElectrodePositions(system, scale, positions);
  }

  private static int column(String[] header, String name) {
    for (int i = 0; i < header.length; i++) {
      if (name.equalsIgnoreCase(header[i].trim())) {
        return i;
      }
    }
    return -1;
  }

  private static double unit(String unit) {
    return switch (unit.trim().toLowerCase(Locale.ROOT)) {
      case "m" -> 1000; // NON-NLS
      case "cm" -> 10; // NON-NLS
      default -> 1;
    };
  }

  /**
   * Reads an electrodes table and the coordsystem.json that goes with it: the file of the same
   * prefix ({@code sub-01_electrodes.tsv} with {@code sub-01_coordsystem.json}, a {@code space-}
   * entity kept), or the only {@code *_coordsystem.json} of the folder.
   */
  public static ElectrodePositions read(Path electrodes) throws IOException {
    String tsv = Files.readString(electrodes, StandardCharsets.UTF_8);
    Path json = coordsystemOf(electrodes);
    return parse(tsv, json == null ? null : Files.readString(json, StandardCharsets.UTF_8));
  }

  static Path coordsystemOf(Path electrodes) throws IOException {
    String name = electrodes.getFileName().toString();
    Path folder = electrodes.toAbsolutePath().getParent();
    if (name.endsWith("_electrodes.tsv")) { // NON-NLS
      String prefix = name.substring(0, name.length() - "_electrodes.tsv".length());
      Path sibling = folder.resolve(prefix + "_coordsystem.json"); // NON-NLS
      if (Files.isRegularFile(sibling)) {
        return sibling;
      }
    }
    try (Stream<Path> files = Files.list(folder)) {
      var found =
          files.filter(p -> p.getFileName().toString().endsWith("_coordsystem.json")).toList();
      return found.size() == 1 ? found.get(0) : null;
    }
  }
}
