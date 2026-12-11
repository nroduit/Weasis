/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.main;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class SeriesRowsTest {

  /** A series of the test: its kind before the colon. */
  private static String kind(String series) {
    return series.substring(0, series.indexOf(':'));
  }

  @Test
  void seriesOfTheSameKindShareARow() {
    List<SeriesRows.Row<String>> rows =
        SeriesRows.match(
            List.of(List.of("scout:1", "lung:2", "soft:3"), List.of("scout:a", "soft:b", "lung:c")),
            SeriesRowsTest::kind);
    assertEquals(3, rows.size());
    assertEquals(List.of("scout:1", "scout:a"), rows.get(0).cells());
    assertEquals(List.of("lung:2", "lung:c"), rows.get(1).cells());
    assertEquals(List.of("soft:3", "soft:b"), rows.get(2).cells());
  }

  @Test
  void aStudyWithoutTheKindLeavesAnEmptyPlace() {
    List<SeriesRows.Row<String>> rows =
        SeriesRows.match(
            List.of(List.of("lung:1"), List.of("lung:a", "coronal:b")), SeriesRowsTest::kind);
    assertEquals(2, rows.size());
    assertEquals(Arrays.asList(null, "coronal:b"), rows.get(1).cells());
    assertEquals("coronal:b", rows.get(1).first());
  }

  @Test
  void secondSeriesOfAKindGoesToASecondRow() {
    List<SeriesRows.Row<String>> rows =
        SeriesRows.match(
            List.of(List.of("lung:1", "lung:2"), List.of("lung:a")), SeriesRowsTest::kind);
    assertEquals(2, rows.size());
    assertEquals(List.of("lung:1", "lung:a"), rows.get(0).cells());
    assertEquals("lung:2", rows.get(1).cells().get(0));
    assertNull(rows.get(1).cells().get(1));
    assertEquals(List.of("lung:2"), rows.get(1).present());
  }

  @Test
  void thicknessClassesKeepThinAndThickApart() {
    assertEquals(SeriesRows.thickness(0.75), SeriesRows.thickness(1.0));
    assertEquals("", SeriesRows.thickness(null));
    assertEquals("thick", SeriesRows.thickness(5.0));
  }
}
