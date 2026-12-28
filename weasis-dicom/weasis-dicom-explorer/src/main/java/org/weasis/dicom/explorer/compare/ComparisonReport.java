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

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.weasis.dicom.codec.compare.ComparisonScope;
import org.weasis.dicom.codec.compare.DifferenceClass;

/**
 * What a comparison shows, in the language of the interface and under the identity mask.
 *
 * @param scope what is compared, which decides the classes folded at first
 * @param reference the title of the first value column
 * @param compared the title of the second value column
 * @param notices short remarks shown above the table
 * @param sections the parts of the result, in their order
 * @param hidden the attributes the identity mask takes out
 */
record ComparisonReport(
    ComparisonScope scope,
    String reference,
    String compared,
    List<String> notices,
    List<Section> sections,
    int hidden) {

  /** The color of a row; the marker says the same without it. */
  enum Tint {
    NONE,
    CHANGED,
    REMOVED,
    ADDED
  }

  /**
   * A part of the result.
   *
   * @param title the title, null when the report has a single part
   * @param open whether the rows are shown at first
   */
  record Section(String title, boolean open, List<Row> rows) {}

  /**
   * One line of the table.
   *
   * @param topic the title of the group of the row, null for none
   * @param type the class that folds it
   * @param equal true for a line shown only when every attribute is asked
   * @param vr the value representation, shown in the tooltip
   * @param action what a double click does, null for nothing
   */
  record Row(
      String topic,
      DifferenceClass type,
      boolean equal,
      Tint tint,
      String marker,
      String tag,
      String name,
      String vr,
      String reference,
      String compared,
      Runnable action) {

    Row {
      Objects.requireNonNull(type);
      Objects.requireNonNull(tint);
    }

    /** A line that is not an attribute, never folded. */
    static Row plain(
        Tint tint, String marker, String name, String reference, String compared, Runnable action) {
      return new Row(
          null,
          DifferenceClass.SETTING,
          false,
          tint,
          marker,
          "",
          name,
          null,
          reference,
          compared,
          action);
    }
  }

  /** The differences of each class, the equal attributes not counted. */
  Map<DifferenceClass, Integer> counts() {
    Map<DifferenceClass, Integer> counts = new EnumMap<>(DifferenceClass.class);
    sections.stream()
        .flatMap(s -> s.rows().stream())
        .filter(r -> !r.equal())
        .forEach(r -> counts.merge(r.type(), 1, Integer::sum));
    return counts;
  }

  boolean hasEqualRows() {
    return sections.stream().flatMap(s -> s.rows().stream()).anyMatch(Row::equal);
  }
}
