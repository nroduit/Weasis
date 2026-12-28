/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.compare;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.weasis.dicom.explorer.compare.ValueDifference.Part;

class ValueDifferenceTest {

  private static List<String> parts(String text, String other) {
    ValueDifference difference = ValueDifference.of(text, other);
    return difference.parts().stream()
        .map(p -> difference.text().substring(p.start(), p.end()))
        .toList();
  }

  @Test
  void onlyTheMiddleOfATextOrTheValuesOfAListAreMarked() {
    assertAll(
        () -> assertEquals(List.of("SANS"), parts("THORAX SANS IV", "THORAX AVEC IV")),
        () -> assertEquals(List.of("0.6"), parts("0.5\\0.6", "0.5\\0.7")),
        () -> assertEquals(List.of("c"), parts("a\\b\\c", "a\\b")),
        () -> assertEquals(List.of(), parts("same", "same")),
        () -> assertEquals(List.of(), parts("text", "")),
        () -> assertEquals(List.of(), parts("ab", "aXb")),
        // a repeated letter belongs to the start or to the end, never to both
        () -> assertEquals(List.of("a"), parts("aaa", "aa")));
  }

  @Test
  void aLongTextIsCutAroundItsDifference() {
    String start = "x".repeat(1000);
    ValueDifference difference = ValueDifference.of(start + "A" + start, start + "B" + start);
    Part part = difference.parts().getFirst();
    assertAll(
        () -> assertTrue(difference.text().length() <= ValueDifference.MAX_LENGTH + 2),
        () -> assertEquals("A", difference.text().substring(part.start(), part.end())),
        () -> assertTrue(difference.text().startsWith("…") && difference.text().endsWith("…")));
  }

  @Test
  void aNarrowCellKeepsTheDifferenceInSight() {
    String text = "-133.5\\-92.2330668\\-657.2576";
    ValueDifference end = ValueDifference.of(text, "-133.5\\-92.2330668\\-603.2576", 14);
    ValueDifference start = ValueDifference.of(text, "-131.5\\-92.2330668\\-657.2576", 14);
    assertAll(
        () -> assertTrue(end.text().contains("-657.2576"), end.text()),
        () -> assertEquals(1, end.parts().size()),
        () -> assertTrue(start.text().startsWith("-133.5"), start.text()));
  }
}
