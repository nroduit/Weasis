/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.main;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.StringJoiner;
import java.util.function.Function;
import org.weasis.dicom.codec.hp.SeriesFeatures;
import org.weasis.dicom.codec.hp.SeriesFeatures.Role;
import org.weasis.dicom.explorer.Messages;

/**
 * The rows of the comparison board: the series of several studies matched by kind, so that a row
 * reads as the same acquisition over time. The kind comes from the series features of the hanging
 * protocol engine (modality, plane, kernel or weighting, contrast, slice thickness, view), never
 * from the description, which differs between devices and years.
 */
final class SeriesRows {

  private SeriesRows() {}

  /**
   * A row: its kind and one cell per study, null where the study has no series of that kind.
   *
   * @param <T> the series type
   */
  record Row<T>(String kind, List<T> cells) {
    Row {
      Objects.requireNonNull(kind);
      cells = java.util.Collections.unmodifiableList(new ArrayList<>(cells));
    }

    /** The first series of the row in the order of the studies. */
    T first() {
      return cells.stream().filter(Objects::nonNull).findFirst().orElse(null);
    }

    /** The series of the row, in the order of the studies. */
    List<T> present() {
      return cells.stream().filter(Objects::nonNull).toList();
    }
  }

  /**
   * Matches the series of the studies by kind. The n-th series of a kind in a study goes to the
   * n-th row of that kind. Rows come in the order of their first appearance, the first study first,
   * so the rows of the current study lead.
   *
   * @param studies the series of each study in their order, the current study first
   * @param kind the kind of a series
   */
  static <T> List<Row<T>> match(List<List<T>> studies, Function<T, String> kind) {
    int columns = studies.size();
    Map<String, List<Object[]>> rowsByKind = new HashMap<>();
    Map<Object[], String> kinds = new LinkedHashMap<>();
    for (int c = 0; c < columns; c++) {
      Map<String, Integer> seen = new HashMap<>();
      for (T series : studies.get(c)) {
        String k = Objects.requireNonNullElse(kind.apply(series), "");
        int n = seen.merge(k, 1, Integer::sum) - 1;
        List<Object[]> rows = rowsByKind.computeIfAbsent(k, _ -> new ArrayList<>());
        if (rows.size() <= n) {
          Object[] cells = new Object[columns];
          rows.add(cells);
          kinds.put(cells, k);
        }
        rows.get(n)[c] = series;
      }
    }
    List<Row<T>> result = new ArrayList<>();
    for (Map.Entry<Object[], String> e : kinds.entrySet()) {
      @SuppressWarnings("unchecked")
      List<T> cells = (List<T>) Arrays.asList(e.getKey());
      result.add(new Row<>(e.getValue(), cells));
    }
    return result;
  }

  /** Roles that are not an acquisition to follow, each kept as its own row. */
  private static boolean isApart(Role role) {
    return role == Role.LOCALIZER
        || role == Role.SCREENSHOT
        || role == Role.DOSE_REPORT
        || role == Role.KEY_IMAGES
        || role == Role.DOCUMENT;
  }

  /** The kind of a series, the key two series of different studies share to be compared. */
  static String kindOf(SeriesFeatures f) {
    StringJoiner key = new StringJoiner("|");
    key.add(text(f.modality()));
    Role role = f.role();
    if (isApart(role)) {
      return key.add(role.name()).toString();
    }
    // Original and derived are the same acquisition for a reader (a vendor recon is derived)
    key.add(role == Role.REFORMAT || role == Role.MIP ? role.name() : "");
    key.add(f.orientation() == null ? "" : f.orientation().name());
    key.add(f.ctKernel() == null ? "" : f.ctKernel().family().name());
    key.add(f.mrWeighting() == null ? "" : f.mrWeighting().name());
    key.add(
        f.contrast() != null && f.contrast().agent() == SeriesFeatures.Contrast.Agent.WITH
            ? "C+"
            : "");
    key.add(thickness(f.sliceThickness()));
    key.add(text(f.laterality()));
    key.add(text(f.view()));
    return key.toString();
  }

  /** Thin, medium or thick slices: 1 mm and 0.75 mm are the same acquisition, 1 mm and 5 mm not. */
  static String thickness(Double mm) {
    if (mm == null || mm <= 0) {
      return "";
    }
    return mm <= 1.5 ? "thin" : mm <= 3.5 ? "medium" : "thick"; // NON-NLS
  }

  /** The kind read by a person: "CT · axial · lung kernel · 1.0 mm · contrast". */
  static String hint(SeriesFeatures f) {
    List<String> parts = new ArrayList<>();
    if (!text(f.modality()).isEmpty()) {
      parts.add(f.modality());
    }
    Role role = f.role();
    if (role != null) {
      switch (role) {
        case LOCALIZER -> parts.add(Messages.getString("DicomExplorer.kind_localizer"));
        case REFORMAT -> parts.add(Messages.getString("DicomExplorer.kind_reformat"));
        case MIP -> parts.add("MIP"); // NON-NLS
        default -> {
          // the other roles say nothing a reader needs here
        }
      }
    }
    if (isApart(role)) {
      return String.join(" · ", parts);
    }
    if (f.orientation() != null) {
      switch (f.orientation()) {
        case AXIAL -> parts.add(Messages.getString("DicomExplorer.kind_axial"));
        case CORONAL -> parts.add(Messages.getString("DicomExplorer.kind_coronal"));
        case SAGITTAL -> parts.add(Messages.getString("DicomExplorer.kind_sagittal"));
        case OBLIQUE -> parts.add(Messages.getString("DicomExplorer.kind_oblique"));
        default -> {
          // mixed and unknown planes are not shown
        }
      }
    }
    if (f.ctKernel() != null) {
      switch (f.ctKernel().family()) {
        case SOFT -> parts.add(Messages.getString("DicomExplorer.kind_soft"));
        case LUNG -> parts.add(Messages.getString("DicomExplorer.kind_lung"));
        case BONE -> parts.add(Messages.getString("DicomExplorer.kind_bone"));
        default -> {
          // an unknown kernel family is not shown
        }
      }
    }
    if (f.mrWeighting() != null && f.mrWeighting() != SeriesFeatures.MrWeighting.UNKNOWN) {
      parts.add(f.mrWeighting().name());
    }
    if (f.sliceThickness() != null && f.sliceThickness() > 0) {
      parts.add(String.format(Locale.getDefault(), "%.1f mm", f.sliceThickness())); // NON-NLS
    }
    if (f.contrast() != null && f.contrast().agent() == SeriesFeatures.Contrast.Agent.WITH) {
      parts.add(Messages.getString("DicomExplorer.kind_contrast"));
    }
    String view = (text(f.laterality()) + " " + text(f.view())).trim();
    if (!view.isEmpty()) {
      parts.add(view);
    }
    return String.join(" · ", parts);
  }

  private static String text(String s) {
    return s == null ? "" : s.trim();
  }
}
