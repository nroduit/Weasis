/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.hp;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.weasis.dicom.codec.hp.FeatureSelector;
import org.weasis.dicom.codec.hp.FeatureSelector.Extreme;
import org.weasis.dicom.codec.hp.FeatureSelector.Key;
import org.weasis.dicom.codec.hp.HangingPlan.CellPlan;
import org.weasis.dicom.codec.hp.HangingPlan.Match;
import org.weasis.dicom.codec.hp.ProtocolVocabulary;
import org.weasis.dicom.codec.hp.ReasonProvenance;

@DisplayNameGeneration(ReplaceUnderscores.class)
class HangingWordsTest {

  private static CellPlan cell(Match match, String... reasons) {
    return new CellPlan(0, 1, null, 1, "1.2.3", match, 1, null, List.of(reasons), List.of());
  }

  @Test
  void a_choice_is_said_in_words_without_what_was_excluded() {
    CellPlan cell =
        cell(
            Match.PREFERRED,
            "Modality in [CT]",
            "exclude role in [DOCUMENT, DOSE_REPORT]",
            "match orientation in [AXIAL]",
            "prefer orientation in [AXIAL]",
            "prefer ctKernel.family in [SOFT] (x2.0)",
            "prefer smallest sliceThickness (x0.5): 1.5");
    assertEquals(
        "Chosen for: axial, soft kernel, thinnest slices", HangingWords.explain(cell, null));
  }

  @Test
  void the_modality_is_said_when_nothing_else_is() {
    assertEquals(
        "Chosen for: MR",
        HangingWords.explain(cell(Match.EXACT, "Modality in [MR]", "exclude role in [MIP]"), null));
  }

  @Test
  void only_a_cell_that_shows_something_else_needs_attention() {
    assertAll(
        () -> assertFalse(HangingWords.needsAttention(Match.EXACT)),
        () -> assertFalse(HangingWords.needsAttention(Match.PREFERRED)),
        () -> assertTrue(HangingWords.needsAttention(Match.FALLBACK)),
        () -> assertTrue(HangingWords.needsAttention(Match.EMPTY)));
  }

  @Test
  void a_calculation_not_done_is_told() {
    String text =
        HangingWords.explain(
            cell(Match.EXACT, "match orientation in [AXIAL]", "derivation mpr failed, …"), null);
    assertEquals(2, text.lines().count(), text);
  }

  @Test
  void every_closed_value_and_every_match_has_its_word() {
    for (Key key : Key.values()) {
      for (String value : ProtocolVocabulary.valuesOf(key)) {
        String text = HangingWords.describe(FeatureSelector.match(key, value));
        assertFalse(text.contains("!"), key + " " + value + ": " + text);
      }
      for (Extreme extreme : Extreme.values()) {
        String text = HangingWords.describe(FeatureSelector.prefer(key, 1, extreme));
        assertFalse(text.contains("!"), key + ": " + text);
      }
    }
    for (Match match : Match.values()) {
      assertFalse(HangingWords.explain(cell(match), null).contains("!"));
    }
  }

  @Test
  void a_rule_is_read_back_from_its_notation() {
    for (FeatureSelector rule :
        List.of(
            FeatureSelector.match(Key.VIEW, "LEFT LATERAL", "LL"),
            FeatureSelector.noMatch(Key.ROLE, "MIP"),
            FeatureSelector.prefer(Key.CT_KERNEL_FAMILY, 2, "SOFT", "BONE"),
            FeatureSelector.prefer(Key.IMAGE_COUNT, 1, Extreme.MAX))) {
      FeatureSelector read = ReasonProvenance.selectorOf(rule.describe()).orElseThrow();
      assertAll(
          () -> assertEquals(rule.feature(), read.feature()),
          () -> assertEquals(Set.copyOf(rule.values()), Set.copyOf(read.values())),
          () -> assertEquals(rule.usage(), read.usage()),
          () -> assertEquals(rule.prefer(), read.prefer()));
    }
  }
}
