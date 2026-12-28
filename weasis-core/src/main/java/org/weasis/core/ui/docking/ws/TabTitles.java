/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.docking.ws;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.weasis.launcher.UiOrientation;

/** Tells apart the tabs of a group that have the same title, by what differs between them. */
final class TabTitles {

  private static final String SEPARATOR = " · "; // NON-NLS

  private TabTitles() {}

  /**
   * What to add to each title, empty for a title that is alone. The details of a tab go from the
   * most to the least telling: one that is the same for all is skipped, and the next one is added
   * only while two tabs still read the same.
   *
   * @param titles the titles of the tabs
   * @param details the details of each tab, in the same order
   */
  static List<String> additions(List<String> titles, List<List<String>> details) {
    List<String> additions = new ArrayList<>();
    Map<String, List<Integer>> same = new LinkedHashMap<>();
    for (int i = 0; i < titles.size(); i++) {
      additions.add("");
      same.computeIfAbsent(Objects.toString(titles.get(i), ""), _ -> new ArrayList<>()).add(i);
    }
    same.values().stream()
        .filter(tabs -> tabs.size() > 1)
        .forEach(tabs -> distinguish(tabs, details, additions));
    return additions;
  }

  /**
   * The tooltip of a tab: its own or else its title, then the kind of viewer unless it is already
   * said, then what the title got to be told apart.
   *
   * @return null when there is nothing to say more than the title
   */
  static String tooltip(String tip, String title, String kind, String addition) {
    String text = tip == null ? Objects.toString(title, "") : tip;
    String more =
        kind == null || kind.isBlank() || text.contains(kind)
            ? ""
            : SEPARATOR + UiOrientation.isolate(kind);
    more += addition;
    return more.isEmpty() ? tip : text + more;
  }

  private static void distinguish(
      List<Integer> tabs, List<List<String>> details, List<String> additions) {
    int most = tabs.stream().mapToInt(i -> details.get(i).size()).max().orElse(0);
    for (int d = 0; d < most; d++) {
      int rank = d;
      List<String> values = tabs.stream().map(i -> detail(details.get(i), rank)).toList();
      if (new HashSet<>(values).size() > 1) {
        for (int t = 0; t < tabs.size(); t++) {
          if (!values.get(t).isBlank()) {
            additions.set(
                tabs.get(t),
                additions.get(tabs.get(t)) + SEPARATOR + UiOrientation.isolate(values.get(t)));
          }
        }
      }
      if (tabs.stream().map(additions::get).distinct().count() == tabs.size()) {
        return;
      }
    }
  }

  private static String detail(List<String> details, int rank) {
    return rank < details.size() ? Objects.toString(details.get(rank), "") : "";
  }
}
