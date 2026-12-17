/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.codec.utils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.weasis.dicom.codec.utils.KeyObjectCodes.Code;

class KeyObjectCodesTest {

  private final KeyObjectCodes codes = KeyObjectCodes.builtIn();

  @Test
  void theGroupsHoldTheCodesOfTheStandard() {
    // PS3.16 2026e: CID 7010 lists 43 codes and includes 7023, 7024, 7025, 7014 and 7070.
    assertEquals(11, codes.group("7023").size());
    assertEquals(9, codes.group("7024").size());
    assertEquals(9, codes.group("7025").size());
    assertEquals(4, codes.group("7014").size());
    assertEquals(4, codes.group("7070").size());
    assertEquals(43 + 11 + 9 + 9 + 4 + 4, codes.titles().size());
    assertEquals(16, codes.group("7011").size());
    assertEquals(4, codes.group("7012").size());
    assertEquals(List.of(), codes.group("9999"));
  }

  @Test
  void everyCodeIsDcmAndUnique() {
    Set<String> values = new HashSet<>();
    for (String cid : List.of("7010", "7011", "7012")) {
      for (Code code : codes.group(cid)) {
        assertEquals("DCM", code.scheme());
        assertTrue(values.add(code.value()), "duplicate " + code.value());
        assertFalse(code.meaning().isBlank());
      }
    }
  }

  @Test
  void aTitleKeepsTheGroupItComesFrom() {
    assertEquals("7010", codes.title("113004").orElseThrow().group());
    assertEquals("7023", codes.title("128190").orElseThrow().group());
    assertEquals("7070", codes.title("130370").orElseThrow().group());
  }

  @Test
  void aTitleIsFoundByValueOrMeaning() {
    assertEquals("For Teaching", codes.title("113004").orElseThrow().meaning());
    assertEquals("113004", codes.title("for teaching").orElseThrow().value());
    assertEquals("113021", codes.title(" For Litigation ").orElseThrow().value());
    assertTrue(codes.title("111219").isEmpty(), "a quality reason is not a title");
    assertTrue(codes.title("Unknown title").isEmpty());
    assertTrue(codes.title(null).isEmpty());
  }

  @Test
  void theTitlesWithAModifierNameItsGroup() {
    assertEquals(
        new KeyObjectCodes.Modifier("7011", false), codes.title("113001").orElseThrow().modifier());
    assertEquals(
        new KeyObjectCodes.Modifier("7011", false), codes.title("113010").orElseThrow().modifier());
    assertEquals(
        new KeyObjectCodes.Modifier("7012", true), codes.title("113013").orElseThrow().modifier());
    assertNull(codes.title("113000").orElseThrow().modifier());
  }

  @Test
  void aModifierIsLookedUpInTheGroupOfItsTitle() {
    Code quality = codes.title("113010").orElseThrow();
    assertEquals(
        "111219", codes.modifier(quality, "Inappropriate image processing").orElseThrow().value());
    assertEquals("Double exposure", codes.modifier(quality, "113026").orElseThrow().meaning());
    assertTrue(codes.modifier(quality, "113014").isEmpty(), "Study is a Best In Set value");

    Code bestInSet = codes.title("113013").orElseThrow();
    assertEquals("Series", codes.modifier(bestInSet, "113015").orElseThrow().meaning());

    assertTrue(codes.modifier(codes.title("113004").orElseThrow(), "111219").isEmpty());
  }

  @Test
  void theConstantsMatchTheResource() {
    assertEquals(KeyObjectCodes.OF_INTEREST, codes.title("113000").orElseThrow());
  }
}
