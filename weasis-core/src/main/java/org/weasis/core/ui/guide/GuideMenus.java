/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.guide;

import java.awt.Component;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JComponent;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.MenuElement;
import javax.swing.MenuSelectionManager;
import org.weasis.core.ui.editor.ActionEntry;

/**
 * Opens a menu down to one of its entries, to show where an action is: the menus open as under the
 * mouse and the entry is highlighted as when the pointer is over it, so nothing is drawn for it.
 * The menus are walked as they are on screen, a menu filled when it opens included.
 */
final class GuideMenus {

  private GuideMenus() {}

  /**
   * Opens the menus that lead to an action; on the event dispatch thread.
   *
   * @param top the menu of the menu bar that holds the action
   * @param actionId the id of the action, {@code menu/<menu>/…/<entry>}
   * @return the open menu that shows the entry, or null when the menu cannot be opened
   */
  static JComponent open(JMenu top, String actionId) {
    String[] parts = actionId.split("/"); // NON-NLS
    if (parts.length < 3 || !(top.getParent() instanceof JMenuBar bar) || !top.isShowing()) {
      return null;
    }
    MenuSelectionManager manager = MenuSelectionManager.defaultManager();
    List<MenuElement> path = new ArrayList<>(List.of(bar, top, top.getPopupMenu()));
    // selecting a menu is what fills it when its entries are made on opening
    manager.setSelectedPath(path.toArray(MenuElement[]::new));
    JMenu menu = top;
    for (int i = 2; i < parts.length; i++) {
      JMenuItem entry = entry(menu, parts[i]);
      if (entry == null) {
        break;
      }
      path.add(entry);
      if (entry instanceof JMenu sub && i < parts.length - 1) {
        path.add(sub.getPopupMenu());
        manager.setSelectedPath(path.toArray(MenuElement[]::new));
        menu = sub;
      }
    }
    manager.setSelectedPath(path.toArray(MenuElement[]::new));
    opening++;
    return menu.getPopupMenu();
  }

  /** Counts the menus opened for a caption; read and written on the event dispatch thread. */
  private static long opening;

  /**
   * What closes the menu a caption opened, when the caption goes away. It does nothing once a later
   * caption has opened a menu, the same one or another: that menu belongs to the later caption.
   */
  static Runnable closer(JComponent opened) {
    long mine = opening;
    return () -> {
      if (mine == opening) {
        close(opened);
      }
    };
  }

  private static JMenuItem entry(JMenu menu, String token) {
    for (Component component : menu.getMenuComponents()) {
      if (component instanceof JMenuItem item
          && item.getText() != null
          && ActionEntry.slug(item).equals(token)) {
        return item;
      }
    }
    return null;
  }

  /**
   * Closes the menu {@link #open} left open, unless the person or a later caption opened another
   * one since, or went further into this one: that one is theirs. A later caption on another entry
   * of the same menu has the first menu in its path, which must stay open under it.
   */
  static void close(JComponent opened) {
    MenuSelectionManager manager = MenuSelectionManager.defaultManager();
    MenuElement deepest = null;
    for (MenuElement element : manager.getSelectedPath()) {
      if (element instanceof javax.swing.JPopupMenu) {
        deepest = element;
      }
    }
    if (deepest == opened) {
      manager.clearSelectedPath();
    }
  }
}
