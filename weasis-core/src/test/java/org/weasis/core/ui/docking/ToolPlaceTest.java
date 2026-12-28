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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Rectangle;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.ui.docking.SidePanel.Side;
import org.weasis.core.ui.docking.ws.DockSide;

/** Where a tool opens beside the views. */
class ToolPlaceTest {

  private static ToolPlace initial(int width, Side side) {
    return ToolPlace.initial(GuiUtils.getScaleLength(width), side);
  }

  @Test
  void theFirstPlaceIsBesideWideViewsAndBelowNarrowOnes() {
    assertAll(
        () -> assertEquals(DockSide.BOTTOM, initial(705, Side.RIGHT).side()),
        () -> assertEquals(DockSide.BOTTOM, initial(0, Side.RIGHT).side()),
        () -> assertEquals(DockSide.RIGHT, initial(1300, Side.RIGHT).side()),
        () -> assertEquals(0.4, initial(1300, Side.RIGHT).share(), 1e-9),
        () -> assertEquals(0.2, initial(3500, Side.RIGHT).share(), 0.01, "no wider than useful"),
        () -> assertEquals(DockSide.LEFT, initial(1300, Side.LEFT).side(), "right to left"));
  }

  @Test
  void aPlaceIsReadAsItWasWritten() {
    for (ToolPlace place :
        List.of(
            ToolPlace.TAB,
            ToolPlace.SLOT,
            ToolPlace.split(DockSide.BOTTOM, 0.31),
            ToolPlace.window(new Rectangle(-1200, 40, 800, 600)))) {
      assertEquals(Optional.of(place), ToolPlace.parse(place.format()));
    }
  }

  @Test
  void anUnknownTextGivesNoPlace() {
    for (String text : new String[] {null, "", "middle:0.4", "right", "right:x", "window:1,2"}) {
      assertTrue(ToolPlace.parse(text).isEmpty(), text);
    }
  }

  @Test
  void openingAgainAndAgainDoesNotMoveTheDivider() {
    for (int room : new int[] {701, 1333, 4096}) {
      for (int location = room / 5; location < room; location += 7) {
        // JSplitPane.setDividerLocation(double) cuts to a pixel
        assertEquals(location, (int) (room * ToolPlace.share(location, room, true)));
        assertEquals(location, (int) (room * (1 - ToolPlace.share(location, room, false))));
      }
    }
  }
}
