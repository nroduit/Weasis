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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import org.junit.jupiter.api.Test;

class TabTitlesTest {

  @Test
  void a_title_that_is_alone_stays_as_it_is() {
    assertEquals(
        List.of("", ""),
        TabTitles.additions(List.of("A", "B"), List.of(List.of("MPR"), List.of("2D viewer"))));
  }

  @Test
  void the_viewer_tells_apart_two_tabs_of_a_patient() {
    assertEquals(
        List.of(" · 2D viewer", "", " · MPR"),
        TabTitles.additions(
            List.of("A", "B", "A"),
            List.of(List.of("2D viewer", "2020"), List.of("MPR"), List.of("MPR", "2021"))));
  }

  @Test
  void the_same_viewer_is_told_apart_by_the_next_detail() {
    assertEquals(
        List.of(" · 2020", " · 2021"),
        TabTitles.additions(
            List.of("A", "A"), List.of(List.of("MPR", "2020"), List.of("MPR", "2021"))));
  }

  @Test
  void the_details_add_up_until_the_tabs_differ() {
    assertEquals(
        List.of(" · 2D · 2020", " · 2D · 2021", " · MPR · 2021"),
        TabTitles.additions(
            List.of("A", "A", "A"),
            List.of(List.of("2D", "2020"), List.of("2D", "2021"), List.of("MPR", "2021"))));
  }

  @Test
  void nothing_is_added_when_nothing_differs() {
    assertEquals(
        List.of("", ""),
        TabTitles.additions(List.of("A", "A"), List.of(List.of("MPR", ""), List.of("MPR"))));
  }

  @Test
  void every_tab_tells_its_date_when_the_studies_differ() {
    assertEquals(
        List.of(" · 2020", " · 2020", " · 2021"),
        TabTitles.additions(
            List.of("A", "A", "A"), List.of(List.of("2020"), List.of("2020"), List.of("2021"))));
  }

  @Test
  void the_tooltip_names_the_viewer_of_every_tab() {
    assertEquals("A, 1950 · MPR", TabTitles.tooltip("A, 1950", "A", "MPR", ""));
    assertEquals("A · MPR · 2020", TabTitles.tooltip(null, "A", "MPR", " · 2020"));
  }

  @Test
  void the_tooltip_does_not_repeat_the_viewer() {
    assertEquals("MPR", TabTitles.tooltip("MPR", "MPR", "MPR", ""));
    assertNull(TabTitles.tooltip(null, "MPR", "MPR", ""));
    assertNull(TabTitles.tooltip(null, "A", null, ""));
  }
}
