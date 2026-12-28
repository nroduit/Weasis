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

import java.awt.Container;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.Window;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import javax.swing.JSplitPane;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.ui.docking.SidePanel.Side;
import org.weasis.core.ui.docking.ws.DetachedFrame;
import org.weasis.core.ui.docking.ws.DockSide;
import org.weasis.core.ui.docking.ws.TabGroup;
import org.weasis.core.ui.docking.ws.WorkspaceManager;

/**
 * Where a tool that opens beside the views stands ({@link DockableTool#opensBesideViews()}), as the
 * user left it: a split of the workspace with its share of the room, a tab over the views, a window
 * of its own, or a slot of the side.
 *
 * @param side the side of the split, only for {@link Kind#SPLIT}
 * @param share the share of the split the tool takes, only for {@link Kind#SPLIT}
 * @param bounds the bounds on the screen, only for {@link Kind#WINDOW}
 */
record ToolPlace(Kind kind, DockSide side, double share, Rectangle bounds) {

  enum Kind {
    SPLIT,
    TAB,
    WINDOW,
    SLOT
  }

  static final ToolPlace TAB = new ToolPlace(Kind.TAB, null, 0, null);
  static final ToolPlace SLOT = new ToolPlace(Kind.SLOT, null, 0, null);

  /** A list needs that width to show its columns, and gains nothing from much more. */
  private static final int COMFORTABLE_WIDTH = 500;

  private static final int LARGE_WIDTH = 700;
  private static final double MAX_WIDTH_SHARE = 0.4;
  private static final double HEIGHT_SHARE = 0.35;

  /** A difference of share that is only the rounding of a divider to a pixel. */
  private static final double SAME_SHARE = 0.005;

  static ToolPlace split(DockSide side, double share) {
    return new ToolPlace(Kind.SPLIT, side, Math.clamp(share, 0.05, 0.95), null);
  }

  static ToolPlace window(Rectangle bounds) {
    return new ToolPlace(Kind.WINDOW, null, 0, bounds);
  }

  /**
   * The first place: next to the side of the tool when the views leave it a comfortable width,
   * below the views otherwise.
   *
   * @param width the width of the views, in device pixels
   */
  static ToolPlace initial(int width, Side toolSide) {
    if (width * MAX_WIDTH_SHARE < GuiUtils.getScaleLength(COMFORTABLE_WIDTH)) {
      return split(DockSide.BOTTOM, HEIGHT_SHARE);
    }
    double share = Math.min(MAX_WIDTH_SHARE, (double) GuiUtils.getScaleLength(LARGE_WIDTH) / width);
    return split(toolSide == Side.LEFT ? DockSide.LEFT : DockSide.RIGHT, share);
  }

  /** The place of a tool shown as a view; empty when it stands alone, which tells nothing. */
  static Optional<ToolPlace> of(WorkspaceManager manager, ToolView view) {
    TabGroup group = manager.groupOf(view).orElse(null);
    if (group == null || group.getWorkspace().getMaximizedView() != null) {
      return Optional.empty();
    }
    if (group.getViews().stream().anyMatch(v -> !(v instanceof ToolView))) {
      return Optional.of(TAB);
    }
    Container parent = group.getParent();
    if (parent instanceof JSplitPane split) {
      boolean first = split.getLeftComponent() == group;
      boolean horizontal = split.getOrientation() == JSplitPane.HORIZONTAL_SPLIT;
      int room =
          (horizontal ? split.getWidth() : split.getHeight()) - GuiUtils.getDividerSize(split);
      DockSide side =
          horizontal
              ? first ? DockSide.LEFT : DockSide.RIGHT
              : first ? DockSide.TOP : DockSide.BOTTOM;
      return room <= 0
          ? Optional.empty()
          : Optional.of(split(side, share(split.getDividerLocation(), room, first)));
    }
    Window window = group.getWorkspace().getWindow();
    return window instanceof DetachedFrame
        ? Optional.of(window(window.getBounds()))
        : Optional.empty();
  }

  /** The middle of the pixel, so that setting the share again gives the same divider location. */
  static double share(int dividerLocation, int room, boolean first) {
    double before = (dividerLocation + 0.5) / room;
    return first ? before : 1 - before;
  }

  /** The bounds when they still are on a screen, null for a default place. */
  Rectangle visibleBounds() {
    if (bounds == null || GraphicsEnvironment.isHeadless()) {
      return null;
    }
    return Arrays.stream(GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices())
            .map(GraphicsDevice::getDefaultConfiguration)
            .anyMatch(c -> c.getBounds().contains(bounds.getCenterX(), bounds.getCenterY()))
        ? bounds
        : null;
  }

  boolean isSameAs(ToolPlace other) {
    return other != null
        && kind == other.kind
        && side == other.side
        && Math.abs(share - other.share) < SAME_SHARE
        && (bounds == null || bounds.equals(other.bounds));
  }

  /** The text kept in the settings: {@code right:0.4}, {@code tab}, {@code window:x,y,w,h}. */
  String format() {
    return switch (kind) {
      case SPLIT -> side.name().toLowerCase(Locale.ROOT) + ':' + share;
      case WINDOW ->
          "window:" // NON-NLS
              + IntStream.of(bounds.x, bounds.y, bounds.width, bounds.height)
                  .mapToObj(String::valueOf)
                  .collect(Collectors.joining(","));
      case TAB, SLOT -> kind.name().toLowerCase(Locale.ROOT);
    };
  }

  /** Reads {@link #format()}; empty for a text it does not know. */
  static Optional<ToolPlace> parse(String text) {
    if (text == null || text.isBlank()) {
      return Optional.empty();
    }
    String[] parts = text.strip().toUpperCase(Locale.ROOT).split(":", 2);
    try {
      return Optional.of(
          switch (parts[0]) {
            case "TAB" -> TAB; // NON-NLS
            case "SLOT" -> SLOT; // NON-NLS
            case "WINDOW" -> { // NON-NLS
              List<Integer> b =
                  Arrays.stream(parts[1].split(",")).map(s -> Integer.valueOf(s.strip())).toList();
              yield window(new Rectangle(b.get(0), b.get(1), b.get(2), b.get(3)));
            }
            default -> split(DockSide.valueOf(parts[0]), Double.parseDouble(parts[1]));
          });
    } catch (IllegalArgumentException | IndexOutOfBoundsException e) {
      return Optional.empty();
    }
  }
}
