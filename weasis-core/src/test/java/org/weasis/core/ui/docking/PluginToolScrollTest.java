/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.docking;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.util.ArrayList;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.gui.Insertable;

/** A tool whose height depends on its width settles in its scroll pane instead of flickering. */
@DisplayNameGeneration(ReplaceUnderscores.class)
class PluginToolScrollTest {

  private static final int MIN_WIDTH = 200;
  private static final int WIDE = 300;
  private static final int SHORT_HEIGHT = 100;
  private static final int WRAPPED_HEIGHT = 140;

  /** Rows on one line from {@link #WIDE}, wrapped and taller below. */
  private static final class WrappingRows extends JPanel {
    @Override
    public Dimension getMinimumSize() {
      return new Dimension(MIN_WIDTH, 10);
    }

    @Override
    public Dimension getPreferredSize() {
      return new Dimension(WIDE, getWidth() >= WIDE ? SHORT_HEIGHT : WRAPPED_HEIGHT);
    }
  }

  private static final class RowsTool extends PluginTool {
    private final JScrollPane rootPane = new JScrollPane();

    RowsTool() {
      super("rows", "Rows", Insertable.Type.TOOL, 1);
      setLayout(new BorderLayout());
      add(new WrappingRows());
      rootPane.setBorder(BorderFactory.createEmptyBorder());
    }

    @Override
    public Component getToolComponent() {
      return getToolComponentFromJScrollPane(rootPane);
    }
  }

  private static void layOut(Component component) {
    if (component instanceof Container container) {
      container.doLayout();
      for (Component child : container.getComponents()) {
        layOut(child);
      }
    }
  }

  /** The states of the bars after each of several validations of the tool. */
  private static List<String> passes(JScrollPane pane, RowsTool tool, int width, int height) {
    pane.setSize(width, height);
    List<String> states = new ArrayList<>();
    for (int i = 0; i < 8; i++) {
      tool.invalidate();
      layOut(pane);
      states.add(
          pane.getVerticalScrollBar().isVisible()
              + "/" // NON-NLS
              + pane.getHorizontalScrollBar().isVisible());
    }
    return states.subList(2, states.size());
  }

  @Test
  void the_vertical_bar_does_not_come_and_go_near_the_minimum_width() {
    RowsTool tool = new RowsTool();
    JScrollPane pane = (JScrollPane) tool.getToolComponent();
    for (int width = MIN_WIDTH - 20; width <= WIDE + 20; width++) {
      for (int height = SHORT_HEIGHT - 10; height <= WRAPPED_HEIGHT + 20; height += 5) {
        List<String> states = passes(pane, tool, width, height);
        assertEquals(1, states.stream().distinct().count(), width + "x" + height + " " + states);
      }
    }
  }

  @Test
  void the_vertical_bar_does_not_bring_a_horizontal_one() {
    RowsTool tool = new RowsTool();
    JScrollPane pane = (JScrollPane) tool.getToolComponent();
    passes(pane, tool, MIN_WIDTH, WRAPPED_HEIGHT - 20);
    assertAll(
        () -> assertTrue(pane.getVerticalScrollBar().isVisible()),
        () -> assertFalse(pane.getHorizontalScrollBar().isVisible()));
    passes(pane, tool, MIN_WIDTH - 1, WRAPPED_HEIGHT - 20);
    assertTrue(pane.getHorizontalScrollBar().isVisible());
  }
}
