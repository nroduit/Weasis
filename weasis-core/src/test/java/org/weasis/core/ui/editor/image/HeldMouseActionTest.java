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

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.AWTEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class HeldMouseActionTest {

  private static final JPanel VIEW = new JPanel();

  private String action = "level"; // NON-NLS
  private String former = "scroll"; // NON-NLS
  private boolean drawing;
  private final HeldMouseAction held =
      new HeldMouseAction(
          () -> action,
          () -> former,
          this::change,
          (command, before) -> {
            action = command;
            former = before;
          },
          () -> drawing);

  private void change(String command) {
    if (!command.equals(action)) {
      former = action;
    }
    action = command;
  }

  @AfterEach
  void releaseTheKey() throws Exception {
    drawing = false;
    mouse(MouseEvent.MOUSE_RELEASED);
    key(KeyEvent.KEY_RELEASED);
    waitForTheRelease();
    assertFalse(held.isActive());
  }

  private void send(AWTEvent event) throws Exception {
    SwingUtilities.invokeAndWait(() -> held.eventDispatched(event));
    SwingUtilities.invokeAndWait(() -> {});
  }

  private void key(int id) throws Exception {
    send(new KeyEvent(VIEW, id, 0, 0, KeyEvent.VK_Z, KeyEvent.CHAR_UNDEFINED));
  }

  private void mouse(int id) throws Exception {
    int modifiers = id == MouseEvent.MOUSE_RELEASED ? 0 : InputEvent.BUTTON1_DOWN_MASK;
    send(new MouseEvent(VIEW, id, 0, modifiers, 5, 5, 1, false, MouseEvent.BUTTON1));
  }

  private void press(int keyCode, String command) throws Exception {
    SwingUtilities.invokeAndWait(() -> held.press(keyCode, command));
  }

  private void waitForTheRelease() throws Exception {
    Thread.sleep(HeldMouseAction.RELEASE_DELAY_MS * 3L);
    SwingUtilities.invokeAndWait(() -> {});
  }

  @Test
  void aShortPressChangesTheActionForGood() throws Exception {
    press(KeyEvent.VK_Z, "zoom");
    key(KeyEvent.KEY_RELEASED);
    waitForTheRelease();
    assertAll(() -> assertEquals("zoom", action), () -> assertFalse(held.isActive()));
    mouse(MouseEvent.MOUSE_PRESSED);
    mouse(MouseEvent.MOUSE_RELEASED);
    assertEquals("zoom", action);
  }

  @Test
  void theFormerActionComesBackAfterADrag() throws Exception {
    press(KeyEvent.VK_Z, "zoom");
    mouse(MouseEvent.MOUSE_PRESSED);
    mouse(MouseEvent.MOUSE_RELEASED);
    assertEquals("zoom", action, "the key is still held");
    key(KeyEvent.KEY_RELEASED);
    waitForTheRelease();
    assertEquals("level", action);
  }

  @Test
  void aLentActionIsNotOneOfTheLastTwo() throws Exception {
    press(KeyEvent.VK_T, "pan");
    press(KeyEvent.VK_Z, "zoom");
    mouse(MouseEvent.MOUSE_PRESSED);
    mouse(MouseEvent.MOUSE_RELEASED);
    key(KeyEvent.KEY_RELEASED);
    waitForTheRelease();
    assertAll(() -> assertEquals("level", action), () -> assertEquals("scroll", former));
  }

  @Test
  void aShortPressLeavesTheActionBeforeAsTheFormerOne() throws Exception {
    press(KeyEvent.VK_Z, "zoom");
    key(KeyEvent.KEY_RELEASED);
    waitForTheRelease();
    assertAll(() -> assertEquals("zoom", action), () -> assertEquals("level", former));
  }

  @Test
  void aRepeatedKeyIsNotReleased() throws Exception {
    press(KeyEvent.VK_Z, "zoom");
    mouse(MouseEvent.MOUSE_PRESSED);
    mouse(MouseEvent.MOUSE_RELEASED);
    for (int i = 0; i < 5; i++) {
      key(KeyEvent.KEY_RELEASED);
      key(KeyEvent.KEY_PRESSED);
      press(KeyEvent.VK_Z, "zoom");
    }
    waitForTheRelease();
    assertAll(() -> assertEquals("zoom", action), () -> assertTrue(held.isActive()));
    key(KeyEvent.KEY_RELEASED);
    waitForTheRelease();
    assertEquals("level", action);
  }

  @Test
  void theActionLastsUntilTheEndOfTheDrag() throws Exception {
    press(KeyEvent.VK_Z, "zoom");
    mouse(MouseEvent.MOUSE_PRESSED);
    key(KeyEvent.KEY_RELEASED);
    waitForTheRelease();
    assertEquals("zoom", action);
    mouse(MouseEvent.MOUSE_RELEASED);
    assertEquals("level", action);
  }

  @Test
  void theActionLastsUntilTheEndOfTheDrawing() throws Exception {
    press(KeyEvent.VK_Z, "measure");
    mouse(MouseEvent.MOUSE_PRESSED);
    drawing = true;
    mouse(MouseEvent.MOUSE_RELEASED);
    key(KeyEvent.KEY_RELEASED);
    waitForTheRelease();
    assertEquals("measure", action);
    mouse(MouseEvent.MOUSE_PRESSED);
    drawing = false;
    mouse(MouseEvent.MOUSE_RELEASED);
    assertEquals("level", action);
  }

  @Test
  void anActionChosenInTheMeantimeStays() throws Exception {
    press(KeyEvent.VK_Z, "zoom");
    mouse(MouseEvent.MOUSE_PRESSED);
    mouse(MouseEvent.MOUSE_RELEASED);
    action = "pan";
    key(KeyEvent.KEY_RELEASED);
    waitForTheRelease();
    assertEquals("pan", action);
  }

  @Test
  void aSecondHeldKeyKeepsTheFirstActionToComeBackTo() throws Exception {
    press(KeyEvent.VK_T, "pan");
    press(KeyEvent.VK_Z, "zoom");
    mouse(MouseEvent.MOUSE_PRESSED);
    mouse(MouseEvent.MOUSE_RELEASED);
    key(KeyEvent.KEY_RELEASED);
    waitForTheRelease();
    assertEquals("level", action);
  }

  @Test
  void aSecondKeyAfterAShortPressComesBackToTheFirstAction() throws Exception {
    press(KeyEvent.VK_Z, "zoom");
    key(KeyEvent.KEY_RELEASED);
    waitForTheRelease();
    press(KeyEvent.VK_Z, "pan");
    mouse(MouseEvent.MOUSE_PRESSED);
    mouse(MouseEvent.MOUSE_RELEASED);
    key(KeyEvent.KEY_RELEASED);
    waitForTheRelease();
    assertEquals("zoom", action);
  }
}
