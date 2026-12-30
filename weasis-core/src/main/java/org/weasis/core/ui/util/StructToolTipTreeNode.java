/*
 * Copyright (c) 2024 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.util;

import java.awt.Color;
import java.util.Objects;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.ui.model.graphic.imp.seg.SegRegion;
import org.weasis.opencv.seg.RegionAttributes;

public abstract class StructToolTipTreeNode extends DefaultMutableTreeNode {

  public StructToolTipTreeNode(SegRegion<?> userObject, boolean allowsChildren) {
    super(Objects.requireNonNull(userObject), allowsChildren);
  }

  public abstract String getToolTipText();

  /** Returns the region attributes carried by this node. */
  public RegionAttributes getRegion() {
    return (RegionAttributes) getUserObject();
  }

  /**
   * Returns the plain text displayed next to the color swatch. Subclasses override it to decorate
   * the label (e.g. with the ROI interpreted type).
   */
  public String getDisplayLabel() {
    return getRegion().getLabel();
  }

  @Override
  public String toString() {
    return getColorBullet(getRegion().getColor(), getDisplayLabel());
  }

  protected static String getColorBullet(Color c, String label) {
    StringBuilder buf = new StringBuilder("<html><font color='rgb("); // NON-NLS
    buf.append(c.getRed());
    buf.append(",");
    buf.append(c.getGreen());
    buf.append(",");
    buf.append(c.getBlue());
    // Other square: u2B1B (unicode)
    buf.append(")'> █ </font>"); // NON-NLS
    buf.append(GuiUtils.escapeHtml(label));
    buf.append(GuiUtils.HTML_END);
    return buf.toString();
  }

  /**
   * Builds an HTML snippet representing a horizontal LUT gradient bar surrounded by optional
   * min/max value labels (left = min, right = max).
   *
   * @param color the segment color (full opacity end of the ramp)
   * @param steps the number of discrete cells used to approximate the gradient (min 2)
   * @param minLabel optional label rendered to the left of the bar (may be null)
   * @param maxLabel optional label rendered to the right of the bar (may be null)
   * @return an HTML snippet rendering the gradient with its value range
   */
  public static String buildHorizontalLutBar(
      Color color, int steps, String minLabel, String maxLabel) {
    int n = Math.max(2, steps);
    StringBuilder gradient = new StringBuilder();
    gradient.append("<table cellspacing='0' cellpadding='0' border='0'><tr>"); // NON-NLS
    for (int i = 0; i < n; i++) {
      float t = (float) i / (n - 1);
      int r = Math.round(255 * (1 - t) + color.getRed() * t);
      int g = Math.round(255 * (1 - t) + color.getGreen() * t);
      int b = Math.round(255 * (1 - t) + color.getBlue() * t);
      gradient.append(
          String.format(
              "<td bgcolor='#%02x%02x%02x' width='8' height='12'>&nbsp;</td>", // NON-NLS
              r, g, b));
    }
    gradient.append("</tr></table>"); // NON-NLS

    if (minLabel == null && maxLabel == null) {
      return gradient.toString();
    }

    StringBuilder sb = new StringBuilder();
    sb.append("<table cellspacing='2' cellpadding='0' border='0'><tr>"); // NON-NLS
    sb.append("<td valign='middle'>") // NON-NLS
        .append(minLabel == null ? "" : minLabel)
        .append("</td>");
    sb.append("<td valign='middle'>").append(gradient).append("</td>"); // NON-NLS
    sb.append("<td valign='middle'>") // NON-NLS
        .append(maxLabel == null ? "" : maxLabel)
        .append("</td>");
    sb.append("</tr></table>"); // NON-NLS
    return sb.toString();
  }

  public static String getSegItemToolTipText(TreePath curPath) {
    if (curPath != null) {
      Object object = curPath.getLastPathComponent();
      if (object instanceof StructToolTipTreeNode treeNode) {
        return treeNode.getToolTipText();
      }
    }
    return null;
  }
}
