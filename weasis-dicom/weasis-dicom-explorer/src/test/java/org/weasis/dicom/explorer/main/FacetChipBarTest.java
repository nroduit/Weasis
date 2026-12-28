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

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.AbstractButton;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import org.dcm4che3.data.Tag;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.MediaSeriesGroupNode;
import org.weasis.dicom.codec.ObjectKind;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.TagD.Level;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.items.DownloadState;
import org.weasis.dicom.explorer.items.FacetCounts;
import org.weasis.dicom.explorer.items.InterestSource;

@DisplayNameGeneration(ReplaceUnderscores.class)
class FacetChipBarTest {

  private static final FacetCounts COUNTS =
      new FacetCounts(
          3,
          Map.of(),
          Map.of("CT", 2, "MR", 1),
          Map.of(ObjectKind.KEY_OBJECT, 1),
          1,
          Map.of(InterestSource.KEY_OBJECT, 1),
          Map.of(DownloadState.COMPLETE, 2, DownloadState.PENDING, 1));

  @Test
  void menu_lists_each_facet_value_with_its_count_and_toggles_the_facet() {
    SeriesFilter filter = new SeriesFilter();
    AtomicInteger applied = new AtomicInteger();
    JPopupMenu menu = FacetChipBar.menu(() -> COUNTS, filter, applied::incrementAndGet);

    List<String> labels = labels(menu);
    assertAll(
        () ->
            assertTrue(
                labels.containsAll(
                    List.of(
                        "CT (2)",
                        "MR (1)",
                        "KO (1)",
                        "★ Any (1)",
                        "★ KO (1)",
                        "Downloaded (2)",
                        "Not downloaded (1)",
                        "Clear")),
                labels.toString()),
        () -> assertFalse(item(menu, "Clear").isEnabled()));

    item(menu, "CT (2)").doClick(0);
    item(menu, "Not downloaded (1)").doClick(0);
    item(menu, "★ Any (1)").doClick(0);
    assertAll(
        () -> assertEquals(Set.of("CT"), filter.getModalities()),
        () -> assertEquals(Set.of(DownloadState.PENDING), filter.getDownloadStates()),
        () -> assertTrue(filter.isInterestAny()),
        () -> assertEquals(3, applied.get()));

    JPopupMenu again = FacetChipBar.menu(() -> COUNTS, filter, applied::incrementAndGet);
    assertAll(
        () -> assertTrue(item(again, "CT (2)").isSelected()),
        () -> assertFalse(item(again, "MR (1)").isSelected()),
        () -> assertTrue(item(again, "Clear").isEnabled()));
    item(again, "CT (2)").doClick(0);
    assertTrue(filter.getModalities().isEmpty());
    item(again, "Clear").doClick(0);
    assertAll(() -> assertFalse(filter.isActive()), () -> assertEquals(5, applied.get()));
  }

  @Test
  void menu_lists_the_studies_only_when_there_is_a_choice_and_stays_open() {
    MediaSeriesGroup knee = study("1.2.1", "Knee");
    MediaSeriesGroup hip = study("1.2.2", "Hip");
    SeriesFilter filter = new SeriesFilter();
    filter.setModalities(List.of("CT"));

    JPopupMenu one = FacetChipBar.menu(() -> counts(Map.of(knee, 3)), filter, () -> {});
    assertFalse(labels(one).contains("Knee (3)"));

    JPopupMenu menu = FacetChipBar.menu(() -> counts(Map.of(knee, 2, hip, 1)), filter, () -> {});
    item(menu, "Knee (2)").doClick(0);
    item(menu, "Hip (1)").doClick(0);
    assertAll(
        () -> assertEquals(Set.of(knee, hip), filter.getStudies()),
        () -> assertEquals(Set.of("CT"), filter.getModalities(), "the other facets stay"),
        () ->
            assertEquals(
                Boolean.TRUE,
                item(menu, "Hip (1)")
                    .getClientProperty("CheckBoxMenuItem.doNotCloseOnMouseClick")));

    filter.clear();
    JPopupMenu again = FacetChipBar.menu(() -> counts(Map.of(knee, 2, hip, 1)), filter, () -> {});
    assertFalse(item(again, "Clear").isEnabled());
    item(again, "Hip (1)").doClick(0);
    assertTrue(item(again, "Clear").isEnabled(), "follows the choices while the menu is open");
  }

  @Test
  void the_open_menu_follows_the_counts_and_a_value_that_keeps_nothing_can_only_be_unticked() {
    SeriesFilter filter = new SeriesFilter();
    // The US series is in no other facet value than its own: a tick on KO leaves none
    JPopupMenu menu =
        FacetChipBar.menu(
            () ->
                new FacetCounts(
                    3,
                    Map.of(),
                    Map.of("CT", 2, "US", filter.getObjectKinds().isEmpty() ? 1 : 0),
                    Map.of(ObjectKind.KEY_OBJECT, filter.getModalities().contains("US") ? 0 : 1),
                    0,
                    Map.of(),
                    Map.of()),
            filter,
            () -> {});
    item(menu, "KO (1)").doClick(0);
    assertFalse(item(menu, "US (0)").isEnabled());
    item(menu, "KO (1)").doClick(0);
    assertTrue(item(menu, "US (1)").isEnabled());

    filter.setObjectKinds(List.of(ObjectKind.KEY_OBJECT));
    item(menu, "US (1)").setEnabled(true);
    item(menu, "US (1)").doClick(0);
    assertAll(
        () -> assertTrue(item(menu, "US (0)").isEnabled(), "ticked: it can be removed"),
        () -> assertTrue(item(menu, "CT (2)").isEnabled()));
  }

  private static FacetCounts counts(Map<MediaSeriesGroup, Integer> studies) {
    return new FacetCounts(3, studies, Map.of("CT", 3), Map.of(), 0, Map.of(), Map.of());
  }

  private static MediaSeriesGroup study(String uid, String description) {
    MediaSeriesGroup study =
        new MediaSeriesGroupNode(TagD.getUID(Level.STUDY), uid, DicomModel.study.tagView());
    study.setTag(TagD.get(Tag.StudyDescription), description);
    return study;
  }

  @Test
  void chips_show_the_active_facets_and_a_click_removes_one() {
    DicomExplorer explorer = mock(DicomExplorer.class);
    FacetChipBar bar = new FacetChipBar(explorer);
    SeriesFilter filter = new SeriesFilter();

    bar.update(filter, null);
    assertFalse(bar.isVisible());

    filter.setText("Chest");
    filter.setModalities(List.of("MR", "CT"));
    filter.setObjectKinds(List.of(ObjectKind.SEGMENTATION));
    filter.setInterest(true, List.of(InterestSource.GRAPHICS));
    filter.setDownloadStates(List.of(DownloadState.DOWNLOADING));
    bar.update(filter, new int[] {2, 125});

    List<String> labels = labels(bar);
    assertAll(
        () -> assertTrue(bar.isVisible()),
        () ->
            assertEquals(
                List.of(
                    "“chest”",
                    "CT",
                    "MR",
                    "SEG",
                    "★ Any",
                    "★ Drawn graphics",
                    "Downloading",
                    "Clear"),
                labels),
        () -> assertTrue(bar.getComponent(0).toString().contains("2/125")));

    button(bar, "MR").doClick(0);
    verify(explorer).refreshFilter();
    assertEquals(Set.of("CT"), filter.getModalities());

    button(bar, "★ Any").doClick(0);
    assertAll(
        () -> assertFalse(filter.isInterestAny()),
        () -> assertEquals(Set.of(InterestSource.GRAPHICS), filter.getInterestSources()));

    button(bar, "Clear").doClick(0);
    verify(explorer, times(3)).refreshFilter();
    assertFalse(filter.isActive());
  }

  private static List<String> labels(java.awt.Container container) {
    return Arrays.stream(container.getComponents())
        .filter(AbstractButton.class::isInstance)
        .map(c -> ((AbstractButton) c).getText())
        .toList();
  }

  private static JMenuItem item(JPopupMenu menu, String label) {
    return (JMenuItem) button(menu, label);
  }

  private static AbstractButton button(java.awt.Container container, String label) {
    return Arrays.stream(container.getComponents())
        .filter(AbstractButton.class::isInstance)
        .map(AbstractButton.class::cast)
        .filter(b -> label.equals(b.getText()))
        .findFirst()
        .orElseThrow(() -> new AssertionError("No item " + label));
  }
}
