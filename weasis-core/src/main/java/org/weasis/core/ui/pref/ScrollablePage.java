/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.pref;

import java.awt.Dimension;
import java.awt.Rectangle;
import javax.swing.JViewport;
import javax.swing.Scrollable;
import org.weasis.core.api.gui.util.AbstractItemDialogPage;
import org.weasis.core.api.gui.util.GuiUtils;

/** A preference page that follows the width of the dialog and scrolls vertically only. */
abstract class ScrollablePage extends AbstractItemDialogPage implements Scrollable {

  protected ScrollablePage(String title, int pagePosition) {
    super(title, pagePosition);
  }

  /**
   * The page takes the width of the dialog instead of asking for its own: its content adapts, and a
   * preferred width that depends on the current one cannot make the page grow while scrolling.
   */
  @Override
  public boolean getScrollableTracksViewportWidth() {
    return true;
  }

  /** Fills the dialog when it is taller than the page, scrolls vertically otherwise. */
  @Override
  public boolean getScrollableTracksViewportHeight() {
    return getParent() instanceof JViewport viewport
        && viewport.getHeight() > getPreferredSize().height;
  }

  @Override
  public Dimension getPreferredScrollableViewportSize() {
    return getPreferredSize();
  }

  @Override
  public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
    return GuiUtils.getScaleLength(16);
  }

  @Override
  public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
    return Math.max(GuiUtils.getScaleLength(16), visibleRect.height / 2);
  }
}
