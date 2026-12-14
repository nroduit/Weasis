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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(ReplaceUnderscores.class)
class StructRegionTreeTest {

  @Test
  void has_dvh_returns_false_for_empty_list() {
    assertFalse(StructRegionTree.hasDvh(List.of()));
  }

  @Test
  void has_dvh_returns_false_when_no_region_carries_a_dvh() {
    StructRegion r1 = new StructRegion(1, "A", Color.RED);
    StructRegion r2 = new StructRegion(2, "B", Color.RED);
    assertFalse(StructRegionTree.hasDvh(List.of(r1, r2)));
  }

  @Test
  void has_dvh_returns_true_when_at_least_one_region_carries_a_dvh() {
    StructRegion r1 = new StructRegion(1, "A", Color.RED);
    StructRegion r2 = new StructRegion(2, "B", Color.RED);
    r2.setDvh(new Dvh());
    assertTrue(StructRegionTree.hasDvh(List.of(r1, r2)));
  }

  @Test
  void csv_rows_have_as_many_columns_as_the_header() {
    StructRegion r1 = new StructRegion(1, "GTV \"boost\"", Color.RED);
    r1.setRoiObservationLabel("=1+1");
    r1.setThickness(2.5);
    r1.setVolume(12.5);
    StructRegion r2 = new StructRegion(2, "PTV, left", Color.RED);
    r2.setThickness(3.0);
    r2.setVolume(40.0);

    String[] lines = StructRegionTree.toCsv(List.of(r1, r2)).getBuilder().toString().split("\\R");
    assertEquals(3, lines.length);
    assertEquals(4, fields(lines[0]).size());
    assertEquals(List.of("GTV \"boost\"", "'=1+1", "2.5", "12.5"), fields(lines[1]));
    assertEquals(List.of("PTV, left", "", "3.0", "40.0"), fields(lines[2]));
  }

  /** Reads one CSV line as RFC 4180 does. */
  private static List<String> fields(String line) {
    List<String> fields = new ArrayList<>();
    StringBuilder field = new StringBuilder();
    boolean quoted = false;
    for (int i = 0; i < line.length(); i++) {
      char c = line.charAt(i);
      if (quoted) {
        if (c == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') {
          field.append('"');
          i++;
        } else if (c == '"') {
          quoted = false;
        } else {
          field.append(c);
        }
      } else if (c == '"') {
        quoted = true;
      } else if (c == ',') {
        fields.add(field.toString());
        field.setLength(0);
      } else {
        field.append(c);
      }
    }
    fields.add(field.toString());
    return fields;
  }
}
