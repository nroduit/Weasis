/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.api.gui.util;

import java.awt.Color;
import java.awt.Graphics;
import java.awt.Insets;
import java.util.Arrays;
import javax.swing.BoundedRangeModel;
import javax.swing.JSlider;
import javax.swing.UIManager;
import javax.swing.plaf.basic.BasicSliderUI;

public class JSliderW extends JSlider {

  private int labelDivision = 4;
  private boolean displayValueInTitle = true;
  private boolean showLabels = true;
  private int[] marks;

  public JSliderW(BoundedRangeModel brm) {
    super(brm);
  }

  public JSliderW(int orientation, int min, int max, int value) {
    super(orientation, min, max, value);
  }

  public JSliderW(int min, int max, int value) {
    super(min, max, value);
  }

  public JSliderW(int min, int max) {
    super(min, max);
  }

  public JSliderW(int orientation) {
    super(orientation);
  }

  public int getLabelDivision() {
    return labelDivision;
  }

  public void setLabelDivision(int labelDivision) {
    this.labelDivision = labelDivision;
  }

  public boolean isDisplayValueInTitle() {
    return displayValueInTitle;
  }

  public void setDisplayValueInTitle(boolean displayOnlyValue) {
    this.displayValueInTitle = displayOnlyValue;
  }

  public boolean isShowLabels() {
    return showLabels;
  }

  public void setShowLabels(boolean showLabels) {
    this.showLabels = showLabels;
  }

  /**
   * Marks values of the slider with a tick above its track, e.g. the images of interest of a stack.
   *
   * @param marks the values to mark, null or empty for none
   */
  public void setMarks(int[] marks) {
    int[] values = marks == null || marks.length == 0 ? null : marks.clone();
    if (!Arrays.equals(this.marks, values)) {
      this.marks = values;
      repaint();
    }
  }

  public int[] getMarks() {
    return marks == null ? new int[0] : marks.clone();
  }

  @Override
  protected void paintComponent(Graphics g) {
    super.paintComponent(g);
    if (marks == null || !(getUI() instanceof BasicSliderUI sliderUI)) {
      return;
    }
    boolean horizontal = getOrientation() == HORIZONTAL;
    double[] track = track(sliderUI, horizontal);
    if (track == null) {
      return;
    }
    Color accent = UIManager.getColor("Component.accentColor");
    g.setColor(accent == null ? getForeground() : accent);
    Insets insets = getInsets();
    int length = GuiUtils.getScaleLength(4);
    int thickness = Math.max(2, GuiUtils.getScaleLength(2));
    int last = Integer.MIN_VALUE;
    for (int value : marks) {
      if (value >= getMinimum() && value <= getMaximum()) {
        int pos = (int) Math.round(track[0] + track[1] * (value - getMinimum()));
        if (pos != last) {
          if (horizontal) {
            g.fillRect(pos - thickness / 2, insets.top, thickness, length);
          } else {
            g.fillRect(insets.left, pos - thickness / 2, length, thickness);
          }
          last = pos;
        }
      }
    }
  }

  /**
   * The position of the minimum along the axis of the slider and the pixels per value (negative
   * when the values decrease along the axis), read from the look and feel through the values it
   * gives to the pixels; null when the slider is too short or has fewer than three values.
   */
  private double[] track(BasicSliderUI sliderUI, boolean horizontal) {
    int size = horizontal ? getWidth() : getHeight();
    int values = getMaximum() - getMinimum();
    if (size < 4 || values < 2) {
      return null;
    }
    int first = valueAt(sliderUI, horizontal, 0);
    int end = valueAt(sliderUI, horizontal, size - 1);
    if (first == end) {
      return null;
    }
    // last pixel of the first value, and first pixel of the last one
    int low = 0;
    int high = size - 1;
    while (low < high) {
      int mid = (low + high + 1) >>> 1;
      if (valueAt(sliderUI, horizontal, mid) == first) {
        low = mid;
      } else {
        high = mid - 1;
      }
    }
    int a = low;
    high = size - 1;
    while (low < high) {
      int mid = (low + high) >>> 1;
      if (valueAt(sliderUI, horizontal, mid) == end) {
        high = mid;
      } else {
        low = mid + 1;
      }
    }
    int b = low;
    // The pixels between a and b hold every value but the two ends, half a step is cut at each end
    double step = (b - a - 1) / (double) (values - 1);
    double start = a + 0.5 - step / 2.0;
    return first < end ? new double[] {start, step} : new double[] {start + step * values, -step};
  }

  private static int valueAt(BasicSliderUI sliderUI, boolean horizontal, int position) {
    return horizontal ? sliderUI.valueForXPosition(position) : sliderUI.valueForYPosition(position);
  }
}
