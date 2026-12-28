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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.StringJoiner;
import java.util.function.Function;
import org.weasis.dicom.codec.hp.SeriesFeatures;
import org.weasis.dicom.codec.hp.SeriesFeatures.Role;

/**
 * Matches the series of two studies by their kind, read from the series features of the hanging
 * protocols and never from the description, which differs between devices and years.
 */
public final class SeriesMatcher {

  /**
   * A row of two studies side by side.
   *
   * @param kind what the series of the row share
   * @param reference the series of the reference study, null when it has none of that kind
   * @param compared the series of the compared study, null when it has none of that kind
   */
  public record Pair<T>(String kind, T reference, T compared) {
    public boolean isMatched() {
      return reference != null && compared != null;
    }
  }

  private SeriesMatcher() {}

  /** The n-th series of a kind faces the n-th one of the other study; the unmatched ones follow. */
  public static <T> List<Pair<T>> match(
      List<T> reference, List<T> compared, Function<T, String> kindOf) {
    Map<String, List<T>> byKind = new HashMap<>();
    for (T series : compared) {
      byKind.computeIfAbsent(kind(series, kindOf), _ -> new ArrayList<>()).add(series);
    }
    List<Pair<T>> matched = new ArrayList<>();
    List<Pair<T>> alone = new ArrayList<>();
    for (T series : reference) {
      String kind = kind(series, kindOf);
      List<T> others = byKind.getOrDefault(kind, List.of());
      if (others.isEmpty()) {
        alone.add(new Pair<>(kind, series, null));
      } else {
        matched.add(new Pair<>(kind, series, others.removeFirst()));
      }
    }
    for (T series : compared) {
      String kind = kind(series, kindOf);
      List<T> left = byKind.get(kind);
      if (left.stream().anyMatch(s -> s == series)) {
        alone.add(new Pair<>(kind, null, series));
      }
    }
    matched.addAll(alone);
    return matched;
  }

  private static <T> String kind(T series, Function<T, String> kindOf) {
    return Objects.requireNonNullElse(kindOf.apply(series), "");
  }

  /** The kind of a series: {@code CT, AXIAL, LUNG, thin, C+}. */
  public static String kindOf(SeriesFeatures features) {
    StringJoiner key = new StringJoiner(", ");
    add(key, features.modality());
    Role role = features.role();
    if (isApart(role)) {
      return key.add(role.name()).toString();
    }
    // Original and derived are the same acquisition for a reader (a vendor recon is derived)
    if (role == Role.REFORMAT || role == Role.MIP) {
      key.add(role.name());
    }
    if (features.orientation() != null
        && features.orientation() != SeriesFeatures.Orientation.UNKNOWN) {
      key.add(features.orientation().name());
    }
    if (features.ctKernel() != null
        && features.ctKernel().family() != SeriesFeatures.CtKernel.Family.UNKNOWN) {
      key.add(features.ctKernel().family().name());
    }
    if (features.mrWeighting() != null
        && features.mrWeighting() != SeriesFeatures.MrWeighting.UNKNOWN) {
      key.add(features.mrWeighting().name());
    }
    if (features.contrast() != null
        && features.contrast().agent() == SeriesFeatures.Contrast.Agent.WITH) {
      key.add("C+");
    }
    add(key, thickness(features.sliceThickness()));
    add(key, features.laterality());
    add(key, features.view());
    return key.toString();
  }

  /** Roles that are not an acquisition to follow. */
  private static boolean isApart(Role role) {
    return switch (role) {
      case LOCALIZER, SCREENSHOT, DOSE_REPORT, KEY_IMAGES, DOCUMENT -> true;
      case null, default -> false;
    };
  }

  /** 1 mm and 0.75 mm are the same acquisition, 1 mm and 5 mm are not. */
  static String thickness(Double mm) {
    if (mm == null || mm <= 0) {
      return null;
    }
    if (mm <= 1.5) {
      return "thin"; // NON-NLS
    }
    return mm <= 3.5 ? "medium" : "thick"; // NON-NLS
  }

  private static void add(StringJoiner key, String text) {
    if (text != null && !text.isBlank()) {
      key.add(text.strip());
    }
  }

  /**
   * The attributes that tell how two studies were made, each profile holding one object of every
   * series of its study.
   */
  public static List<AttributeDifference> compareStudies(
      SeriesProfile reference, SeriesProfile compared) {
    var keywords = ComparisonRules.getInstance().studyKeywords();
    SeriesComparison comparison =
        SeriesComparison.of(
            reference,
            compared,
            path -> path.depth() == 0 && keywords.contains(path.leaf().keyword()));
    List<AttributeDifference> differences = new ArrayList<>(comparison.settings());
    differences.addAll(comparison.mixed());
    differences.addAll(comparison.varying());
    return differences;
  }
}
