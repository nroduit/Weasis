/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.api.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class BundlesTest {

  @Test
  void english_puts_a_colon_between_the_label_and_its_value() {
    assertEquals("Zoom: 100 %", Bundles.labeled("Zoom", "100 %"));
  }

  @Test
  void the_translation_chooses_the_separator_and_the_order() {
    assertEquals("Zoom : 100 %", label("%s : %s"));
    assertEquals("缩放：100 %", Bundles.labeled("%s：%s", "缩放", "100 %"));
    assertEquals("100 % - Zoom", label("%2$s - %1$s"));
  }

  @Test
  void a_translation_that_loses_an_argument_falls_back_to_the_english_colon() {
    assertNull(Bundles.usablePattern("%s", 2));
    assertNull(Bundles.usablePattern("%s: %s %s", 2));
    assertNull(Bundles.usablePattern("%1$s: %1$s", 2));
    assertNull(Bundles.usablePattern("%s: %d", 2));
    assertNull(Bundles.usablePattern("%s %", 2));
    assertEquals("Zoom: 100 %", Bundles.labeled(Bundles.usablePattern("%s", 2), "Zoom", "100 %"));
  }

  @Test
  void the_label_of_a_field_follows_the_language_too() {
    assertEquals("Name:", Bundles.field("Name"));
    assertEquals("Nom :", Bundles.field(Bundles.usablePattern("%s :", 1), "Nom"));
    assertEquals("Name:", Bundles.field(Bundles.usablePattern("Name", 1), "Name"));
    assertNull(Bundles.usablePattern("%s %s", 1));
  }

  @Test
  void a_text_written_in_pieces_gets_the_separator_of_the_language() {
    assertEquals(": ", Bundles.separator());
    assertEquals(" : ", Bundles.separator(Bundles.usablePattern("%s : %s", 2)));
    assertEquals("\uff1a", Bundles.separator(Bundles.usablePattern("%s\uff1a%s", 2)));
    assertEquals(": ", Bundles.separator(Bundles.usablePattern("%2$s - %1$s", 2)));
    assertEquals(": ", Bundles.separator(Bundles.usablePattern("<%s> %s", 2)));
    assertEquals(": ", Bundles.separator(null));
  }

  @Test
  void a_valid_pattern_formats_as_string_format() {
    assertEquals("Add Weasis", Bundles.format("Add %s", "Weasis"));
    assertEquals("12 of 3", Bundles.format("%1$s of %2$s", 12, 3));
    assertEquals("3 - 12", Bundles.format("%2$s - %1$s", 12, 3));
    assertEquals("50% done", Bundles.format("%s%% done", 50));
  }

  @Test
  void a_broken_translation_keeps_its_values_and_does_not_throw() {
    assertEquals("Ajouter % Weasis", Bundles.format("Ajouter %", "Weasis"));
    assertEquals("pic 100% 12", Bundles.format("pic 100% %s", 12));
    assertEquals("node 1.2", Bundles.format("node %d", "1.2"));
    assertEquals("de 12, 3", Bundles.format("%s de %s %s", 12, 3));
    assertEquals("12, 3", Bundles.format("%3$s", 12, 3));
  }

  @Test
  void a_braced_pattern_formats_or_keeps_its_values() {
    assertEquals("2 x 3", Bundles.message("{0} x {1}", 2, 3));
    assertEquals("Delete CT?", Bundles.message("Delete {0}?", "CT"));
    assertEquals("Supprimer CT", Bundles.message("Supprimer {0", "CT"));
    assertEquals("l'image CT", Bundles.message("l''image {0}", "CT"));
  }

  private static String label(String translation) {
    return Bundles.labeled(Bundles.usablePattern(translation, 2), "Zoom", "100 %");
  }
}
