/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.util;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.util.Arrays;
import java.util.List;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/** The toolbar row fits the width of its window: what does not fit goes to the overflow. */
class ToolBarContainerFitTest {

  private static WtoolBar bar(String name, int position, int icons) {
    WtoolBar bar = new WtoolBar(name, position);
    for (int i = 0; i < icons; i++) {
      JButton button = new JButton();
      button.setName(name + i);
      Dimension size = new Dimension(30, 30);
      button.setPreferredSize(size);
      bar.add(button);
    }
    return bar;
  }

  private static void layout(ToolBarContainer row, int width) throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          row.setSize(width, 40);
          row.doLayout();
        });
  }

  private static List<Component> icons(WtoolBar bar) {
    return Arrays.stream(bar.getComponents()).filter(JButton.class::isInstance).toList();
  }

  /** The width the row keeps for its chevron, at its end. */
  private static int menus(ToolBarContainer row) {
    Component[] all = row.getComponents();
    return all[all.length - 1].getPreferredSize().width;
  }

  /** Shown in the row: visible and in a visible toolbar. */
  private static boolean shown(Component icon) {
    return icon.isVisible() && icon.getParent().isVisible();
  }

  @Test
  void theTrailingIconsLeaveANarrowRowAndComeBackWhenItWidens() throws Exception {
    ToolBarContainer row = new ToolBarContainer();
    WtoolBar first = bar("first", 10, 4);
    WtoolBar second = bar("second", 20, 4);
    JButton hiddenByItsOwner = (JButton) icons(first).get(1);
    hiddenByItsOwner.setVisible(false);
    SwingUtilities.invokeAndWait(() -> row.registerToolBar(List.of(first, second)));

    layout(row, 2000);
    assertAll(
        () -> assertTrue(icons(second).stream().allMatch(Component::isVisible)),
        () -> assertFalse(hiddenByItsOwner.isVisible(), "left as its owner set it"));

    // room for the first toolbar and part of the second only
    int firstWidth = first.getPreferredSize().width + menus(row);
    layout(row, firstWidth + 60);
    assertAll(
        () -> assertTrue(first.isVisible()),
        () -> assertFalse(shown(icons(second).getLast()), "the last icon is clipped"),
        () -> assertFalse(hiddenByItsOwner.isVisible()));

    layout(row, 2000);
    assertAll(
        () -> assertTrue(second.isVisible()),
        () -> assertTrue(icons(second).stream().allMatch(Component::isVisible), "all back"),
        () -> assertFalse(hiddenByItsOwner.isVisible(), "never shown by the fitting"));
  }

  @Test
  void aToolbarWithNoRoomForAnIconLeavesTheRowWhole() throws Exception {
    ToolBarContainer row = new ToolBarContainer();
    WtoolBar first = bar("first", 10, 3);
    WtoolBar second = bar("second", 20, 3);
    SwingUtilities.invokeAndWait(() -> row.registerToolBar(List.of(first, second)));
    layout(row, first.getPreferredSize().width + menus(row) + 10);
    assertAll(
        () -> assertTrue(first.isVisible()),
        () -> assertFalse(second.isVisible(), "no icon fits: the whole toolbar is clipped"));
  }

  @Test
  void theChevronShowsInAWideRowWhenAToolbarIsLeftOut() throws Exception {
    ToolBarContainer row = new ToolBarContainer();
    WtoolBar shown = bar("shown", 10, 2);
    WtoolBar off = bar("off", 20, 2);
    off.setComponentEnabled(false);
    SwingUtilities.invokeAndWait(() -> row.registerToolBar(List.of(shown, off)));
    layout(row, 2000);
    Component[] all = row.getComponents();
    assertTrue(all[all.length - 1].isVisible(), "the chevron offers the toolbar left out");

    SwingUtilities.invokeAndWait(() -> row.registerToolBar(List.of(shown)));
    layout(row, 2000);
    Component[] now = row.getComponents();
    assertFalse(now[now.length - 1].isVisible(), "nothing left out, everything fits");
  }

  @Test
  void aSecondaryButtonWaitsBehindTheChevronHoweverWideTheRow() throws Exception {
    ToolBarContainer row = new ToolBarContainer();
    WtoolBar bar = bar("bar", 10, 2);
    JButton rare = new JButton();
    rare.setPreferredSize(new Dimension(30, 30));
    bar.addSecondary(rare);
    JButton last = new JButton();
    last.setPreferredSize(new Dimension(30, 30));
    bar.add(last);
    SwingUtilities.invokeAndWait(() -> row.registerToolBar(List.of(bar)));
    layout(row, 2000);
    Component[] all = row.getComponents();
    assertAll(
        () -> assertFalse(rare.isVisible()),
        () -> assertTrue(last.isVisible(), "the buttons after it stay"),
        () -> assertTrue(all[all.length - 1].isVisible(), "the chevron offers it"));
  }

  private static List<JMenuItem> entries(Container menu) {
    return Arrays.stream(menu instanceof JMenu sub ? sub.getMenuComponents() : menu.getComponents())
        .filter(JMenuItem.class::isInstance)
        .map(JMenuItem.class::cast)
        .toList();
  }

  @Test
  void theMenuNamesTheHiddenButtonsAndLeavesThemInTheirToolbar() throws Exception {
    ToolBarContainer row = new ToolBarContainer();
    WtoolBar bar = bar("bar", 10, 2);
    int[] clicks = new int[1];
    JButton rare = new JButton();
    rare.setToolTipText("Rare");
    rare.addActionListener(_ -> clicks[0]++);
    bar.addSecondary(rare);
    JToggleButton lens = new JToggleButton();
    lens.setToolTipText("Lens");
    lens.setEnabled(false);
    lens.setSelected(true);
    bar.addSecondary(lens);
    WtoolBar off = bar("off", 20, 0);
    off.setComponentEnabled(false);
    JComboBox<String> scope = new JComboBox<>(new String[] {"Image", "Series"});
    scope.setToolTipText("A whole sentence about the scope");
    scope.getAccessibleContext().setAccessibleName("Scope");
    off.add(scope);
    JButton other = new JButton("Other");
    off.add(other);
    List<Component> before = List.of(bar.getComponents());
    SwingUtilities.invokeAndWait(() -> row.registerToolBar(List.of(bar, off)));
    layout(row, 2000);

    SwingUtilities.invokeAndWait(
        () -> {
          List<JMenuItem> items = entries(row.overflowMenu());
          assertEquals(
              List.of("Rare", "Lens", "off"),
              items.stream().limit(3).map(JMenuItem::getText).toList());
          assertTrue(items.get(1).isSelected());
          assertFalse(items.get(1).isEnabled());
          items.getFirst().doClick(0);

          List<JMenuItem> toolbar = entries(items.get(2));
          assertEquals(
              List.of("Scope", "Other"), toolbar.stream().map(JMenuItem::getText).toList());
          entries(toolbar.getFirst()).get(1).doClick(0);
        });
    layout(row, 2000);
    assertAll(
        () -> assertEquals(1, clicks[0]),
        () -> assertEquals("Series", scope.getSelectedItem()),
        () -> assertEquals(before, List.of(bar.getComponents())),
        () -> assertFalse(rare.isVisible(), "still out of the row after its menu"));
  }

  @Test
  void aToolbarOutOfANarrowRowIsASubMenu() throws Exception {
    ToolBarContainer row = new ToolBarContainer();
    WtoolBar first = bar("first", 10, 3);
    WtoolBar second = bar("second", 20, 3);
    SwingUtilities.invokeAndWait(() -> row.registerToolBar(List.of(first, second)));
    layout(row, first.getPreferredSize().width + menus(row) + 10);
    SwingUtilities.invokeAndWait(
        () -> {
          JMenuItem item = entries(row.overflowMenu()).getFirst();
          assertEquals("second", item.getText());
          assertEquals(3, entries(item).size());
        });
  }
}
