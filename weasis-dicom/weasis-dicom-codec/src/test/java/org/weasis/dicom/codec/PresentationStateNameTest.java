/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.codec;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;

/** The name of a presentation state: its Content Description, and a code string as its label. */
@DisplayNameGeneration(ReplaceUnderscores.class)
class PresentationStateNameTest {

  @Test
  void a_label_is_a_code_string_of_16_characters() {
    assertAll(
        () -> assertEquals("LESION LEFT LUNG", PRSpecialElement.contentLabel("Lesion left lung")),
        () -> assertEquals("MESURES A REVOIR", PRSpecialElement.contentLabel(" Mesures à revoir ")),
        () -> assertEquals("T1_T2 _3_", PRSpecialElement.contentLabel("T1/T2 (3)")),
        () -> assertEquals("FOLLOW UP", PRSpecialElement.contentLabel("Follow up          2026")),
        () -> assertTrue(PRSpecialElement.contentLabel("a".repeat(40)).length() <= 16));
  }

  @Test
  void a_name_without_a_letter_or_a_digit_of_the_set_gives_the_default_label() {
    assertAll(
        () -> assertEquals("GSPS", PRSpecialElement.contentLabel(null)),
        () -> assertEquals("GSPS", PRSpecialElement.contentLabel("   ")),
        () -> assertEquals("GSPS", PRSpecialElement.contentLabel("病変")),
        () -> assertEquals("GSPS", PRSpecialElement.contentLabel("--")));
  }

  @Test
  void the_description_is_the_name_cut_at_64_characters() {
    assertAll(
        () -> assertEquals("Lésion gauche", PRSpecialElement.contentDescription(" Lésion gauche ")),
        () -> assertEquals("a b", PRSpecialElement.contentDescription("a\\b")),
        () -> assertEquals(64, PRSpecialElement.contentDescription("x".repeat(80)).length()),
        () -> assertEquals("", PRSpecialElement.contentDescription(null)));
  }

  @Test
  void a_label_derived_from_the_description_is_recognized() {
    assertAll(
        () -> assertTrue(PRSpecialElement.isLabelOf("LESION LEFT LUNG", "Lesion left lung")),
        () ->
            assertFalse(
                PRSpecialElement.isLabelOf("GSPS", "Weasis Graphics and Annotations"),
                "the default label of Weasis"),
        () -> assertFalse(PRSpecialElement.isLabelOf("ANNOT", "Made by another product")),
        () -> assertFalse(PRSpecialElement.isLabelOf("GSPS", "病変"), "nothing to tell from"),
        () -> assertFalse(PRSpecialElement.isLabelOf("LABEL", null)),
        () -> assertFalse(PRSpecialElement.isLabelOf(null, "Label")));
  }
}
