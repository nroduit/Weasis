/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.codec.compare;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.weasis.dicom.codec.compare.SeriesMatcher.Pair;

class SeriesMatcherTest {

  /** The kind of a test series is its first letter. */
  private static List<Pair<String>> match(List<String> reference, List<String> compared) {
    return SeriesMatcher.match(reference, compared, s -> s.substring(0, 1));
  }

  @Test
  void seriesOfOneKindFaceEachOtherInTheirOrder() {
    assertEquals(
        List.of(
            new Pair<>("a", "a1", "a3"),
            new Pair<>("a", "a2", "a4"),
            new Pair<>("b", "b1", null),
            new Pair<>("c", null, "c1")),
        match(List.of("a1", "b1", "a2"), List.of("c1", "a3", "a4")));
  }

  @Test
  void theExtraSeriesOfAKindStayAlone() {
    assertEquals(
        List.of(new Pair<>("a", "a1", "a2"), new Pair<>("a", null, "a3")),
        match(List.of("a1"), List.of("a2", "a3")));
  }

  @Test
  void theThicknessIsReadByClass() {
    assertAll(
        () -> assertEquals("thin", SeriesMatcher.thickness(0.75)),
        () -> assertEquals("thin", SeriesMatcher.thickness(1.0)),
        () -> assertEquals("thick", SeriesMatcher.thickness(5.0)));
  }
}
