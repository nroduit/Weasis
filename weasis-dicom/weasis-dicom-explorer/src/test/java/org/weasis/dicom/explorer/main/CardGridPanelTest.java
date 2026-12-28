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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.util.HashSet;
import java.util.Set;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JScrollPane;
import javax.swing.ScrollPaneConstants;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.gui.util.GuiUtils;

class CardGridPanelTest {

  /** A cell of fixed height. */
  private static final class Box extends JComponent implements CardGridPanel.Cell {
    @Override
    public int cellHeight(int width, int columns) {
      return 50;
    }
  }

  /** A card whose picture grows with its width. */
  private static final class Picture extends JComponent implements CardGridPanel.Cell {
    @Override
    public int cellHeight(int width, int columns) {
      return width * 3 / 4;
    }
  }

  private static CardGridPanel grid(int width, int cells) {
    CardGridPanel grid = new CardGridPanel(100);
    for (int i = 0; i < cells; i++) {
      grid.add(new Box());
    }
    grid.setSize(width, 10);
    grid.doLayout();
    return grid;
  }

  @Test
  void columns_follow_the_width() {
    int cell = GuiUtils.getScaleLength(100);
    int gap = GuiUtils.getScaleLength(6);
    assertEquals(1, grid(cell / 2, 0).columns());
    assertEquals(1, grid(cell, 0).columns());
    assertEquals(2, grid(2 * cell + gap, 0).columns());
    assertEquals(3, grid(3 * cell + 2 * gap + 10, 0).columns());
  }

  @Test
  void cells_share_the_width_and_wrap() {
    int cell = GuiUtils.getScaleLength(100);
    int gap = GuiUtils.getScaleLength(6);
    int width = 2 * cell + gap;
    CardGridPanel grid = grid(width, 3);
    var first = grid.getComponent(0).getBounds();
    var second = grid.getComponent(1).getBounds();
    var third = grid.getComponent(2).getBounds();
    assertEquals(0, first.y);
    assertEquals(first.y, second.y);
    assertEquals(first.width, second.width);
    assertTrue(second.x > first.x);
    assertEquals(first.x, third.x);
    assertEquals(50 + gap, third.y);
    Dimension pref = grid.getPreferredSize();
    assertEquals(50 + gap + 50, pref.height);
  }

  @Test
  void a_full_row_breaks_the_flow() {
    int cell = GuiUtils.getScaleLength(100);
    int gap = GuiUtils.getScaleLength(6);
    CardGridPanel grid = new CardGridPanel(100);
    grid.add(new Box());
    JLabel header = new JLabel("Study");
    CardGridPanel.markFullRow(header);
    grid.add(header);
    grid.add(new Box());
    grid.setSize(3 * cell + 2 * gap, 10);
    grid.doLayout();
    assertEquals(0, grid.getComponent(0).getY());
    assertEquals(50 + gap, header.getY());
    assertEquals(grid.getWidth(), header.getWidth());
    assertEquals(header.getY() + header.getHeight() + gap, grid.getComponent(2).getY());
    assertEquals(0, grid.getComponent(2).getX());
  }

  private static void layOut(Component component) {
    if (component instanceof Container container) {
      container.doLayout();
      for (Component child : container.getComponents()) {
        layOut(child);
      }
    }
  }

  @Test
  void the_vertical_bar_does_not_come_and_go_with_cards_as_tall_as_they_are_wide() {
    int width = 2 * GuiUtils.getScaleLength(100) + GuiUtils.getScaleLength(40);
    CardGridPanel grid = new CardGridPanel(100);
    for (int i = 0; i < 6; i++) {
      grid.add(new Picture());
    }
    JScrollPane pane = new JScrollPane(grid);
    pane.setBorder(BorderFactory.createEmptyBorder());
    pane.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
    int tall = 3 * width / 2; // more than the three rows take
    boolean shown = false;
    boolean hidden = false;
    for (int height = tall; height > tall / 2; height--) {
      pane.setSize(width, height);
      Set<Boolean> states = new HashSet<>();
      for (int i = 0; i < 8; i++) {
        grid.invalidate();
        layOut(pane);
        if (i > 1) {
          states.add(pane.getVerticalScrollBar().isVisible());
        }
      }
      assertEquals(1, states.size(), "height " + height);
      shown |= states.contains(true);
      hidden |= states.contains(false);
    }
    assertTrue(shown && hidden);
  }
}
