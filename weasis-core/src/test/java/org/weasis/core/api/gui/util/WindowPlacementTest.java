/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.api.gui.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Dimension;
import java.awt.Point;
import java.awt.Rectangle;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.gui.util.GuiUtils.WindowPosition;

/** A dialog opens whole on the screen of what triggered it. */
class WindowPlacementTest {

  private static final Rectangle SECOND_SCREEN = new Rectangle(1920, 0, 1280, 1024);
  private static final Dimension DIALOG = new Dimension(400, 300);

  @Test
  void centersOverTheAnchorOnItsScreen() {
    Rectangle viewerWindow = new Rectangle(2000, 100, 1000, 800);
    Point p = GuiUtils.placeOver(viewerWindow, DIALOG, WindowPosition.CENTER, SECOND_SCREEN);
    assertEquals(new Point(2300, 350), p);
  }

  @Test
  void anchorAtTheScreenEdgeDoesNotSpillOnTheNextScreen() {
    // a button at the leading edge of the second screen: centered, the dialog would start on the
    // first one
    Rectangle button = new Rectangle(1925, 500, 60, 24);
    Point p = GuiUtils.placeOver(button, DIALOG, WindowPosition.CENTER, SECOND_SCREEN);
    assertTrue(SECOND_SCREEN.contains(new Rectangle(p, DIALOG)), p.toString());
    assertEquals(1920, p.x);
  }

  @Test
  void anchorAtTheBottomTrailingCornerStaysOnTheScreen() {
    Rectangle button = new Rectangle(3150, 1000, 40, 20);
    Point p = GuiUtils.placeOver(button, DIALOG, WindowPosition.SE, SECOND_SCREEN);
    assertTrue(SECOND_SCREEN.contains(new Rectangle(p, DIALOG)), p.toString());
  }

  @Test
  void windowLargerThanTheScreenKeepsItsTopLeadingCorner() {
    Rectangle viewerWindow = new Rectangle(2000, 100, 1000, 800);
    Point p =
        GuiUtils.placeOver(
            viewerWindow, new Dimension(1600, 1200), WindowPosition.CENTER, SECOND_SCREEN);
    assertEquals(SECOND_SCREEN.getLocation(), p);
  }

  @Test
  void noScreenLeavesThePlaceUntouched() {
    Rectangle anchor = new Rectangle(-50, -50, 100, 100);
    Point p = GuiUtils.placeOver(anchor, DIALOG, WindowPosition.CENTER, null);
    assertEquals(new Point(-200, -150), p);
  }
}
