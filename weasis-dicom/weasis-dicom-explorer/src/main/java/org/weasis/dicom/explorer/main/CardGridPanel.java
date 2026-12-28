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

import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Insets;
import java.awt.LayoutManager;
import java.awt.Rectangle;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JViewport;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import org.weasis.core.api.gui.util.GuiUtils;

/**
 * A panel laying its children out as a responsive grid: as many columns as cells of the minimum
 * width fit, the cells sharing the width; a child marked {@link #FULL_ROW} (a group header) takes a
 * row of its own. As wide as the viewport and as tall as its rows, so it scrolls vertically only.
 */
class CardGridPanel extends JPanel implements Scrollable {

  /** Client property of a child that takes a whole row. */
  static final String FULL_ROW = "weasis.cardGrid.fullRow"; // NON-NLS

  /** A child whose height depends on the width it gets and on the number of columns. */
  interface Cell {
    int cellHeight(int width, int columns);
  }

  private int lastWidth = -1;

  CardGridPanel(int minCellWidth) {
    setLayout(new GridLayout(minCellWidth));
    setOpaque(false);
    addComponentListener(
        new ComponentAdapter() {
          @Override
          public void componentResized(ComponentEvent e) {
            // The height follows the width: lay out again when the columns may change
            if (getWidth() != lastWidth) {
              lastWidth = getWidth();
              revalidate();
              repaint();
            }
          }
        });
  }

  /** Minimum cell width in logical pixels. */
  void setMinCellWidth(int minCellWidth) {
    ((GridLayout) getLayout()).minCellWidth = minCellWidth;
    revalidate();
  }

  /** Number of columns at the current width. */
  int columns() {
    return ((GridLayout) getLayout()).columnsFor(innerWidth(this));
  }

  @Override
  public Dimension getPreferredSize() {
    return steadySize(this, super.getPreferredSize(), this);
  }

  /**
   * The preferred size of a view that holds a grid, with a height that makes the scroll pane decide
   * on its vertical bar as if the bar took no width. The cards are taller when they are wider: with
   * the real height, cards that need the bar only when it is not there make it come and go forever.
   */
  static Dimension steadySize(Component view, Dimension size, CardGridPanel grid) {
    if (view.getWidth() <= 0
        || !(view.getParent() instanceof JViewport viewport
            && viewport.getParent() instanceof JScrollPane pane)) {
      return size;
    }
    Rectangle area = SwingUtilities.calculateInnerArea(pane, null);
    int width = innerWidth(grid);
    int fullWidth = width + area.width - view.getWidth();
    if (area.height <= 0 || width <= 0 || fullWidth <= 0) {
      return size;
    }
    GridLayout layout = (GridLayout) grid.getLayout();
    int fullHeight =
        size.height + layout.place(grid, fullWidth, false) - layout.place(grid, width, false);
    int height =
        fullHeight > area.height
            ? Math.max(size.height, area.height + 1)
            : Math.min(size.height, area.height);
    return new Dimension(size.width, height);
  }

  static void markFullRow(JComponent c) {
    c.putClientProperty(FULL_ROW, Boolean.TRUE);
  }

  private static int innerWidth(Container parent) {
    Insets in = parent.getInsets();
    return parent.getWidth() - in.left - in.right;
  }

  @Override
  public Dimension getPreferredScrollableViewportSize() {
    return getPreferredSize();
  }

  @Override
  public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
    return GuiUtils.getScaleLength(24);
  }

  @Override
  public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
    return orientation == SwingConstants.VERTICAL ? visibleRect.height : visibleRect.width;
  }

  @Override
  public boolean getScrollableTracksViewportWidth() {
    return true;
  }

  @Override
  public boolean getScrollableTracksViewportHeight() {
    return false;
  }

  /** The grid itself; full rows break the flow of the cells. */
  static final class GridLayout implements LayoutManager {
    static final int GAP = 6; // logical pixels

    int minCellWidth;

    GridLayout(int minCellWidth) {
      this.minCellWidth = minCellWidth;
    }

    int gap() {
      return GuiUtils.getScaleLength(GAP);
    }

    int columnsFor(int width) {
      int min = GuiUtils.getScaleLength(minCellWidth);
      return Math.max(1, (width + gap()) / (min + gap()));
    }

    @Override
    public void addLayoutComponent(String name, Component comp) {
      // children are read from the container
    }

    @Override
    public void removeLayoutComponent(Component comp) {
      // children are read from the container
    }

    @Override
    public Dimension preferredLayoutSize(Container parent) {
      Insets in = parent.getInsets();
      int width = innerWidth(parent);
      if (width <= 0) {
        width = GuiUtils.getScaleLength(minCellWidth);
      }
      int height = place(parent, width, false);
      return new Dimension(
          GuiUtils.getScaleLength(minCellWidth) + in.left + in.right, height + in.top + in.bottom);
    }

    @Override
    public Dimension minimumLayoutSize(Container parent) {
      return new Dimension(GuiUtils.getScaleLength(60), 0);
    }

    @Override
    public void layoutContainer(Container parent) {
      place(parent, Math.max(1, innerWidth(parent)), true);
    }

    /** Places the children (when {@code apply}) and returns the height they take. */
    private int place(Container parent, int width, boolean apply) {
      Insets in = parent.getInsets();
      int gap = gap();
      int columns = columnsFor(width);
      int cellWidth = Math.max(1, (width - gap * (columns - 1)) / columns);
      int y = in.top;
      List<Component> row = new ArrayList<>(columns);
      boolean any = false;
      for (Component c : parent.getComponents()) {
        if (!c.isVisible()) {
          continue;
        }
        boolean full = c instanceof JComponent jc && jc.getClientProperty(FULL_ROW) != null;
        if (full) {
          y = flush(row, in.left, y, cellWidth, columns, gap, apply);
          int h = heightOf(c, width, 1);
          if (apply) {
            c.setBounds(in.left, y, width, h);
          }
          y += h + gap;
          any = true;
        } else {
          row.add(c);
          if (row.size() == columns) {
            y = flush(row, in.left, y, cellWidth, columns, gap, apply);
          }
          any = true;
        }
      }
      y = flush(row, in.left, y, cellWidth, columns, gap, apply);
      return any ? y - gap - in.top : 0;
    }

    private static int flush(
        List<Component> row, int x, int y, int cellWidth, int columns, int gap, boolean apply) {
      if (row.isEmpty()) {
        return y;
      }
      int h = 0;
      for (Component c : row) {
        h = Math.max(h, heightOf(c, cellWidth, columns));
      }
      if (apply) {
        int cx = x;
        for (Component c : row) {
          c.setBounds(cx, y, cellWidth, h);
          cx += cellWidth + gap;
        }
      }
      row.clear();
      return y + h + gap;
    }

    private static int heightOf(Component c, int width, int columns) {
      return c instanceof Cell cell ? cell.cellHeight(width, columns) : c.getPreferredSize().height;
    }
  }
}
