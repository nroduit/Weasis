/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.editor.image;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.ComponentOrientation;
import java.awt.Container;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import javax.swing.AbstractButton;
import javax.swing.JPopupMenu;
import javax.swing.MenuElement;
import javax.swing.MenuSelectionManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.gui.util.ActionW;
import org.weasis.core.api.gui.util.Feature;

class MouseActionRowTest {

  private static final List<Feature<?>> ACTIONS =
      List.of(ActionW.PAN, ActionW.WINLEVEL, ActionW.ZOOM, ActionW.ROTATION, ActionW.NO_ACTION);

  private final List<String> chosen = new ArrayList<>();
  private final MenuSelectionManager manager = MenuSelectionManager.defaultManager();

  @AfterEach
  void clearSelection() {
    manager.clearSelectedPath();
  }

  private MouseActionRow row(Feature<?> current) {
    MouseActionRow row = new MouseActionRow(ACTIONS, current.cmd(), chosen::add);
    new JPopupMenu().add(row);
    return row;
  }

  private static List<AbstractButton> buttons(Container container) {
    List<AbstractButton> buttons = new ArrayList<>();
    for (Component c : container.getComponents()) {
      if (c instanceof AbstractButton button) {
        buttons.add(button);
      } else if (c instanceof Container child) {
        buttons.addAll(buttons(child));
      }
    }
    return buttons;
  }

  private static List<String> commands(MouseActionRow row) {
    return buttons(row).stream().map(AbstractButton::getActionCommand).toList();
  }

  private void select(MouseActionRow row) {
    manager.setSelectedPath(new MenuElement[] {(JPopupMenu) row.getParent(), row});
  }

  private KeyEvent press(MouseActionRow row, int keyCode) {
    KeyEvent e = new KeyEvent(row, KeyEvent.KEY_PRESSED, 0, 0, keyCode, KeyEvent.CHAR_UNDEFINED);
    row.processKeyEvent(e, manager.getSelectedPath(), manager);
    return e;
  }

  @Test
  void aClickChoosesTheAction() {
    MouseActionRow row = row(ActionW.WINLEVEL);
    assertTrue(buttons(row).get(1).isSelected());
    buttons(row).get(2).doClick(0);
    assertEquals(List.of(ActionW.ZOOM.cmd()), chosen);
  }

  @Test
  void theOtherActionsJoinOnDemand() {
    MouseActionRow row = row(ActionW.WINLEVEL);
    assertEquals(4, buttons(row).size());
    buttons(row).get(3).doClick(0);
    assertEquals(ACTIONS.stream().map(Feature::cmd).toList(), commands(row));
    assertTrue(chosen.isEmpty());
  }

  @Test
  void theCurrentActionIsAlwaysShown() {
    assertTrue(commands(row(ActionW.ROTATION)).contains(ActionW.ROTATION.cmd()));
  }

  @Test
  void theArrowsMoveFromTheCurrentActionAndEnterChooses() {
    MouseActionRow row = row(ActionW.WINLEVEL);
    assertFalse(press(row, KeyEvent.VK_RIGHT).isConsumed(), "the row is not selected");
    select(row);
    assertTrue(press(row, KeyEvent.VK_RIGHT).isConsumed());
    press(row, KeyEvent.VK_ENTER);
    assertEquals(List.of(ActionW.ZOOM.cmd()), chosen);
  }

  @Test
  void theArrowsFollowTheReadingDirection() {
    MouseActionRow row = row(ActionW.WINLEVEL);
    row.applyComponentOrientation(ComponentOrientation.RIGHT_TO_LEFT);
    select(row);
    press(row, KeyEvent.VK_RIGHT);
    press(row, KeyEvent.VK_ENTER);
    assertEquals(List.of(ActionW.PAN.cmd()), chosen);
  }

  @Test
  void theKeyboardGoesOnInTheSecondRow() {
    MouseActionRow row = row(ActionW.ZOOM);
    select(row);
    press(row, KeyEvent.VK_RIGHT);
    press(row, KeyEvent.VK_ENTER);
    press(row, KeyEvent.VK_ENTER);
    assertEquals(List.of(ActionW.ROTATION.cmd()), chosen);
  }
}
