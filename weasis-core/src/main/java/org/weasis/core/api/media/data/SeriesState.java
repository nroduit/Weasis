/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.api.media.data;

import java.awt.Color;
import java.awt.Graphics2D;
import org.weasis.core.api.gui.util.GuiUtils.IconColor;

/**
 * The state of a series that every presentation of it marks (thumbnail, card): open in a viewer,
 * shown in the active view, part of a split series, images present and images announced.
 *
 * @param open the series is displayed in a viewer
 * @param active the open series is the one of the selected view
 * @param splitNumber the number of the part when the series was split, else null
 * @param count the images present
 * @param expected the images the attached transfer announces, 0 without transfer or when unknown
 */
public record SeriesState(
    boolean open, boolean active, Integer splitNumber, int count, int expected) {

  public static SeriesState of(MediaSeries<?> series) {
    boolean open = series.isOpen();
    int expected = 0;
    if (series.getSeriesLoader() != null) {
      TagW tag = TagW.get("NumberOfSeriesRelatedInstances"); // NON-NLS
      expected = tag != null && series.getTagValue(tag) instanceof Integer n ? n : 0;
    }
    return new SeriesState(
        open,
        open && series.isSelected() && series.isFocused(),
        (Integer) series.getTagValue(TagW.SplitSeriesNumber),
        series.size(null),
        expected);
  }

  /** "#2" for the second part of a split series, null when the series is whole. */
  public String splitLabel() {
    return splitNumber == null ? null : "#" + splitNumber;
  }

  /** Announced images are still missing. */
  public boolean isPartial() {
    return expected > count;
  }

  /** The image count, over the announced one while images are missing; null without image. */
  public String countLabel() {
    if (isPartial()) {
      return count + "/" + expected;
    }
    return count > 0 ? String.valueOf(count) : null;
  }

  /** Gray while nothing of an announced series is here. */
  public Color countColor() {
    return (count == 0 ? IconColor.ACTIONS_GREY : IconColor.ACTIONS_BLUE).getColor();
  }

  /** Paints the disc of an open series: yellow for the active one, green for the others. */
  public void paintOpenMark(Graphics2D g2d, int x, int y, int size) {
    if (!open) {
      return;
    }
    g2d.setPaint((active ? IconColor.ACTIONS_YELLOW : IconColor.ACTIONS_GREEN).getColor());
    g2d.fillOval(x, y, size, size);
    g2d.setPaint(Color.BLACK);
    g2d.drawOval(x, y, size, size);
  }
}
