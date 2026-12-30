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

import java.awt.Color;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Insets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.swing.JLabel;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.dicom.explorer.compare.ValueDifference.Part;

/**
 * The cell of a value: the parts that differ, then the searched text, stand on a stronger color
 * below the text.
 */
final class DifferenceLabel extends JLabel {

  private transient List<Part> parts = List.of();
  private transient List<Part> found = List.of();
  private Color partColor;
  private Color searchColor;

  DifferenceLabel() {
    GuiUtils.disableHtml(this);
  }

  void setParts(List<Part> parts, Color color) {
    this.parts = parts;
    this.partColor = color;
  }

  void setSearch(String search, Color color) {
    this.searchColor = color;
    String wanted = search.strip().toLowerCase(Locale.ROOT);
    if (wanted.isEmpty()) {
      found = List.of();
      return;
    }
    List<Part> list = new ArrayList<>();
    String text = getText().toLowerCase(Locale.ROOT);
    for (int i = text.indexOf(wanted); i >= 0; i = text.indexOf(wanted, i + wanted.length())) {
      list.add(new Part(i, i + wanted.length()));
    }
    found = list;
  }

  @Override
  public void repaint() {
    // a renderer is painted by its table only
  }

  @Override
  protected void paintComponent(Graphics g) {
    g.setColor(getBackground());
    g.fillRect(0, 0, getWidth(), getHeight());
    fill(g, parts, partColor);
    fill(g, found, searchColor);
    super.paintComponent(g);
  }

  private void fill(Graphics g, List<Part> ranges, Color color) {
    if (ranges.isEmpty() || color == null) {
      return;
    }
    FontMetrics metrics = getFontMetrics(getFont());
    Insets insets = getInsets();
    String text = getText();
    int origin =
        getComponentOrientation().isLeftToRight()
            ? insets.left
            : getWidth() - insets.right - metrics.stringWidth(text);
    g.setColor(color);
    for (Part part : ranges) {
      if (part.end() <= text.length()) {
        int x = origin + metrics.stringWidth(text.substring(0, part.start()));
        int w = metrics.stringWidth(text.substring(part.start(), part.end()));
        g.fillRect(x, 1, Math.max(2, w), getHeight() - 2);
      }
    }
  }
}
