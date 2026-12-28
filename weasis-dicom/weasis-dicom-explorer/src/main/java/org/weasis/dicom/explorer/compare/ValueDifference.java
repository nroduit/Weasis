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

import java.util.ArrayList;
import java.util.List;

/**
 * A value cut to the length of a cell, with the parts that differ from the other side: the values
 * that are not the same in a list, the part between the common start and the common end in a text.
 *
 * @param text the text shown
 * @param parts the parts that differ
 */
record ValueDifference(String text, List<Part> parts) {

  static final int MAX_LENGTH = 256;
  private static final String ELLIPSIS = "…";

  /** A part of the shown text, the end excluded. */
  record Part(int start, int end) {}

  static ValueDifference of(String text, String other) {
    return of(text, other, MAX_LENGTH);
  }

  /** Cuts the text to {@code max} characters, its first difference kept in sight. */
  static ValueDifference of(String text, String other, int max) {
    int length = Math.clamp(max, 1, MAX_LENGTH);
    if (text == null || text.isEmpty() || other == null || other.isEmpty() || text.equals(other)) {
      return clip(text == null ? "" : text, List.of(), length);
    }
    return clip(text, parts(text, other), length);
  }

  private static List<Part> parts(String text, String other) {
    String[] values = text.split("\\\\", -1);
    String[] others = other.split("\\\\", -1);
    if (values.length == 1 && others.length == 1) {
      Part part = middle(text, other);
      return part.start() == part.end() ? List.of() : List.of(part);
    }
    List<Part> parts = new ArrayList<>();
    int start = 0;
    for (int i = 0; i < values.length; i++) {
      if (i >= others.length || !values[i].equals(others[i])) {
        parts.add(new Part(start, start + values[i].length()));
      }
      start += values[i].length() + 1;
    }
    return parts;
  }

  private static Part middle(String text, String other) {
    int max = Math.min(text.length(), other.length());
    int start = 0;
    while (start < max && text.charAt(start) == other.charAt(start)) {
      start++;
    }
    int end = 0;
    while (end < max - start
        && text.charAt(text.length() - 1 - end) == other.charAt(other.length() - 1 - end)) {
      end++;
    }
    return new Part(start, text.length() - end);
  }

  /** Keeps the first difference in sight when the text is too long. */
  private static ValueDifference clip(String text, List<Part> parts, int max) {
    String flat = text.replace('\n', ' ').replace('\r', ' ').replace('\t', ' ');
    if (flat.length() <= max) {
      return new ValueDifference(flat, List.copyOf(parts));
    }
    int from = 0;
    if (!parts.isEmpty() && parts.getFirst().end() > max) {
      from = Math.max(0, Math.min(parts.getFirst().start() - max / 6, flat.length() - max));
    }
    int to = Math.min(flat.length(), from + max);
    String head = from > 0 ? ELLIPSIS : "";
    int shift = head.length() - from;
    List<Part> shown = new ArrayList<>();
    for (Part part : parts) {
      int start = Math.max(part.start(), from);
      int end = Math.min(part.end(), to);
      if (start < end) {
        shown.add(new Part(start + shift, end + shift));
      }
    }
    return new ValueDifference(
        head + flat.substring(from, to) + (to < flat.length() ? ELLIPSIS : ""), List.copyOf(shown));
  }
}
