/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.base.ui.gui;

import java.awt.Desktop;
import java.awt.Frame;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.ui.pref.PreferenceDialog;
import org.weasis.core.ui.util.ColorLayerUI;

public class DesktopAdapter {

  private DesktopAdapter() {}

  static void buildDesktopMenu(WeasisWin win) {

    // No desktop integration where its libraries are missing (GTK on Linux, e.g. in a container)
    if (!Desktop.isDesktopSupported()) {
      return;
    }
    // Works from Java 9 on specific Mac Menu
    Desktop app = Desktop.getDesktop();
    if (app.isSupported(Desktop.Action.APP_QUIT_HANDLER)) {
      app.setQuitHandler(
          (e, response) -> {
            if (win.canBeClosed()) {
              win.closeAllRunnable();
              response.performQuit();
            } else {
              response.cancelQuit();
            }
          });
    }

    if (app.isSupported(Desktop.Action.APP_PREFERENCES)) {
      app.setPreferencesHandler(
          e -> {
            Frame owner = owner(win);
            ColorLayerUI layer = ColorLayerUI.createTransparentLayerUI(owner);
            PreferenceDialog dialog = new PreferenceDialog(owner);
            ColorLayerUI.showCenterScreen(dialog, layer);
          });
    }

    if (app.isSupported(Desktop.Action.APP_ABOUT)) {
      app.setAboutHandler(
          e -> {
            Frame owner = owner(win);
            ColorLayerUI layer = ColorLayerUI.createTransparentLayerUI(owner);
            WeasisAboutBox about = new WeasisAboutBox(owner);
            ColorLayerUI.showCenterScreen(about, layer);
          });
    }
  }

  /** The window the user works in: the application menu is also the one of the viewer windows. */
  private static Frame owner(WeasisWin win) {
    return GuiUtils.getUICore().getActiveWindow() instanceof Frame active ? active : win.getFrame();
  }
}
