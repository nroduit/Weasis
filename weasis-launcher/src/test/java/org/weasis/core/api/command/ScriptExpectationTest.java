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

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class ScriptExpectationTest {

  private static ScriptValues values() {
    ScriptValues values = new ScriptValues();
    values.setBody(
        "l",
        """
        {"name": "T1 <= 5 mm == thin", "empty": [],
         "series": [{"uid": "1.2", "n": 3}, {"uid": "1.3", "n": 4}]}
        """);
    return values;
  }

  private static String failure(String text) {
    ScriptValues values = values();
    ScriptExpectation.Presence presence = ScriptExpectation.presence(text);
    return presence != null
        ? presence.failure(values)
        : ScriptExpectation.parse(text, values::substitute).failure();
  }

  @Test
  void anOperatorInsideAValueDoesNotMoveTheComparison() {
    assertAll(
        () -> assertNull(failure("${l.name} == T1 <= 5 mm == thin")),
        () -> assertNull(failure("${l.name} matches <= 5 mm")),
        () -> assertNotNull(failure("${l.name} != T1 <= 5 mm == thin")),
        () -> assertNull(failure("3 <= ${l.series[uid=1.2].n}")));
  }

  @Test
  void anArrayGivesTheNumberOfItsElements() {
    assertAll(
        () -> assertNull(failure("${l.series.count} == 2")),
        () -> assertNull(failure("${l.empty.count} == 0")),
        () -> assertNotNull(failure("${l.series.count} > 2")));
  }

  @Test
  void aPresenceIsCheckedWithoutAValue() {
    assertAll(
        () -> assertNull(failure("${l.series[uid=1.2]} is present")),
        () -> assertNull(failure("${l.series[uid=9]} is absent")),
        () -> assertNotNull(failure("${l.series[uid=1.2]} is absent")),
        () -> assertNotNull(failure("${l.series[uid=9]} is present")),
        () -> assertEquals("Nothing named 'typo'", failure("${typo.series} is absent")));
  }

  @Test
  void aToleranceGoesWithTheApproximateComparisonOnly() {
    assertAll(
        () -> assertNull(failure("${l.series[uid=1.2].n} ~ 3.4 +- 0.5")),
        () -> assertThrows(IllegalArgumentException.class, () -> failure("3 == 3 +- 1")),
        () -> assertThrows(IllegalArgumentException.class, () -> failure("nothing to compare")));
  }
}
