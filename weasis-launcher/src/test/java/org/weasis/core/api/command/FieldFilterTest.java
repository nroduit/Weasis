/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.api.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import org.junit.jupiter.api.Test;

class FieldFilterTest {

  private static final String BODY =
      "{\"target\":{\"view\":\"a-1\",\"pane\":1},\"zoom\":1.50,\"note\":\"a, \\\"b\\\" }\","
          + "\"panes\":[{\"pane\":1,\"series\":\"1.2\",\"image\":3},{\"pane\":2,\"image\":7}],"
          + "\"empty\":[],\"none\":null}";

  @Test
  void aKeyKeepsItsWholeValueAsWritten() {
    assertEquals(
        "{\"target\":{\"view\":\"a-1\",\"pane\":1},\"zoom\":1.50}",
        FieldFilter.apply(BODY, List.of("target", "zoom")));
  }

  @Test
  void aPathGoesIntoAnObjectAndAcrossAnArray() {
    assertEquals(
        "{\"target\":{\"view\":\"a-1\"},\"panes\":[{\"image\":3},{\"image\":7}]}",
        FieldFilter.apply(BODY, List.of("target.view", "panes.image")));
  }

  @Test
  void aTextWithQuotesAndBracesIsNotCut() {
    assertEquals(
        "{\"note\":\"a, \\\"b\\\" }\",\"none\":null}",
        FieldFilter.apply(BODY, List.of("note", "none")));
  }

  @Test
  void anIndentedBodyComesOutCompact() {
    assertEquals(
        "{\"b\":[1,2]}", FieldFilter.apply("{\n  \"a\": 1,\n  \"b\": [ 1, 2 ]\n}\n", List.of("b")));
  }

  @Test
  void aTopLevelArrayIsFilteredEntryByEntry() {
    assertEquals(
        "[{\"id\":1},{\"id\":2}]",
        FieldFilter.apply("[{\"id\":1,\"x\":0},{\"id\":2,\"x\":0}]", List.of("id")));
  }

  @Test
  void noFieldFoundLeavesTheWholeAnswer() {
    assertEquals(BODY, FieldFilter.apply(BODY, List.of("zooom")));
  }

  @Test
  void oneFieldFoundIsEnough() {
    assertEquals("{\"zoom\":1.50}", FieldFilter.apply(BODY, List.of("zoom", "absent")));
  }

  @Test
  void aBodyThatIsNotJsonIsLeftAlone() {
    assertEquals("5.0.0", FieldFilter.apply("5.0.0", List.of("version")));
    assertEquals("{broken", FieldFilter.apply("{broken", List.of("a")));
  }

  @Test
  void theOptionValueIsAListOfNames() {
    assertEquals(List.of("a", "b.c"), FieldFilter.parse(" a , b.c ,"));
    assertThrows(IllegalArgumentException.class, () -> FieldFilter.parse(" , "));
  }
}
