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

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.dcm4che3.data.UID;
import org.weasis.dicom.codec.hp.FeatureSelector;
import org.weasis.dicom.codec.hp.FeatureSelector.Extreme;
import org.weasis.dicom.codec.hp.FeatureSelector.Key;
import org.weasis.dicom.codec.hp.FeatureSelector.Usage;
import org.weasis.dicom.codec.hp.HangingPlan.CellPlan;
import org.weasis.dicom.codec.hp.HangingPlan.Match;
import org.weasis.dicom.codec.hp.ProtocolVocabulary;
import org.weasis.dicom.codec.hp.ReasonProvenance;
import org.weasis.dicom.codec.hp.SeriesFeatures;
import org.weasis.dicom.explorer.Messages;

/**
 * Says in words why a cell of a hanging protocol holds its series: <i>axial, soft kernel, thinnest
 * slices</i>, where the rules are written {@code match orientation in [AXIAL]}. The words come from
 * the value of the series when it is known, since a rule often lists every spelling it accepts.
 */
public final class HangingWords {

  /** The modality rule of the DICOM part of an image set. */
  private static final Pattern MODALITY = Pattern.compile("^Modality in \\[(.*)]"); // NON-NLS

  /** What a rule on a missing value says is not worth a word, but for the contrast. */
  private static final String UNKNOWN = "UNKNOWN"; // NON-NLS

  private HangingWords() {}

  /** Whether the cell shows something else than what the protocol looks for, or nothing. */
  public static boolean needsAttention(Match match) {
    return switch (match) {
      case EXACT, PREFERRED -> false;
      case FALLBACK, SHARED, EMPTY, CORRECTED -> true;
    };
  }

  /** Why the cell holds its series, in one or two sentences. */
  public static String explain(CellPlan cell, SeriesFeatures features) {
    String traits = String.join(", ", traits(cell.reasons(), features));
    String sentence =
        switch (cell.match()) {
          case EXACT, PREFERRED ->
              traits.isEmpty()
                  ? Messages.getString("HangingWords.first")
                  : Messages.format("HangingWords.chosen", traits);
          case FALLBACK ->
              cell.reasons().stream().anyMatch(r -> r.startsWith("expected: ")) // NON-NLS
                  ? Messages.getString("HangingWords.replaced")
                  : Messages.getString("HangingWords.fallback");
          case SHARED -> Messages.getString("HangingWords.shared");
          case EMPTY -> Messages.getString("HangingWords.empty");
          case CORRECTED -> Messages.getString("HangingWords.corrected");
        };
    // a derivation asked for and not done leaves the acquired series, with a reason
    boolean notDerived =
        cell.reasons().stream().anyMatch(r -> r.startsWith("derivation ")); // NON-NLS
    return notDerived ? sentence + "\n" + Messages.getString("HangingWords.not_derived") : sentence;
  }

  /** What the rules that selected a series say of it; what they exclude is left out. */
  public static List<String> traits(List<String> reasons, SeriesFeatures features) {
    Set<String> traits = new LinkedHashSet<>();
    String modality = null;
    for (String reason : reasons) {
      Optional<FeatureSelector> rule = ReasonProvenance.selectorOf(reason);
      if (rule.isPresent()) {
        if (rule.get().usage() != Usage.NO_MATCH) {
          traits.addAll(words(rule.get(), features));
        }
        continue;
      }
      Matcher m = MODALITY.matcher(reason);
      if (m.find()) {
        modality = m.group(1);
      }
    }
    // the modality says something only when nothing else does
    return traits.isEmpty() && modality != null ? List.of(modality) : List.copyOf(traits);
  }

  /** A rule in words, as it would select a series: {@code T2}, {@code not localizer}. */
  public static String describe(FeatureSelector rule) {
    String words = String.join(", ", words(rule, null));
    return rule.usage() == Usage.NO_MATCH ? Messages.format("HangingWords.not", words) : words;
  }

  private static List<String> words(FeatureSelector rule, SeriesFeatures features) {
    Key feature = rule.feature();
    if (rule.prefer() != null) {
      return List.of(extreme(feature, rule.prefer()));
    }
    if (feature == Key.DESCRIPTION) {
      return List.of(word(feature, String.join(" ", valuesOf(rule, features))));
    }
    return valuesOf(rule, features).stream()
        .filter(v -> feature == Key.CONTRAST || !UNKNOWN.equals(v))
        .map(v -> word(feature, v))
        .toList();
  }

  /** The values of the series the rule accepts, or all those of the rule when it is not known. */
  private static Set<String> valuesOf(FeatureSelector rule, SeriesFeatures features) {
    Object value = rule.feature().read(features);
    Collection<?> own =
        value == null ? List.of() : value instanceof Collection<?> c ? c : List.of(value);
    Set<String> held =
        own.stream()
            .map(v -> String.valueOf(v).toUpperCase(Locale.ROOT))
            .filter(rule.values()::contains)
            .collect(Collectors.toCollection(LinkedHashSet::new));
    return held.isEmpty()
        ? rule.values().stream().sorted().collect(Collectors.toCollection(LinkedHashSet::new))
        : held;
  }

  private static String extreme(Key feature, Extreme extreme) {
    boolean smallest = extreme == Extreme.MIN;
    return switch (feature) {
      case SLICE_THICKNESS ->
          Messages.getString(smallest ? "HangingWords.thinnest" : "HangingWords.thickest");
      case IMAGE_COUNT ->
          Messages.getString(smallest ? "HangingWords.fewest_images" : "HangingWords.most_images");
      default ->
          Messages.format(
              smallest ? "ProtocolEditor.rule.smallest" : "ProtocolEditor.rule.largest",
              featureName(feature));
    };
  }

  private static String word(Key feature, String value) {
    return switch (feature) {
      case MODALITY, MR_WEIGHTING, CT_KERNEL, ANATOMY -> value;
      case SOP_CLASS -> UID.nameOf(value).replace(" Storage", ""); // NON-NLS
      case VIEW -> Messages.format("HangingWords.view", value);
      case DESCRIPTION -> Messages.format("HangingWords.description", value);
      case ROLE, ORIENTATION, CONTRAST, CONTRAST_PHASE, CT_KERNEL_FAMILY, TEMPORAL ->
          ProtocolVocabulary.valuesOf(feature).contains(value)
              ? Messages.getString("HangingWords." + feature.id() + '.' + value) // NON-NLS
              : value;
      case LATERALITY ->
          Set.of("R", "L", "B", "U").contains(value) // NON-NLS
              ? Messages.getString(
                  "ProtocolEditor.laterality." + value.toLowerCase(Locale.ROOT)) // NON-NLS
              : value;
      default ->
          "TRUE".equals(value) // NON-NLS
              ? featureName(feature)
              : Messages.format("ProtocolEditor.rule.is", featureName(feature), value);
    };
  }

  private static String featureName(Key feature) {
    return Messages.getString("ProtocolEditor.feature." + feature.id()); // NON-NLS
  }
}
