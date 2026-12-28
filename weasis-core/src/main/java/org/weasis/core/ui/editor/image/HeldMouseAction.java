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

import java.awt.AWTEvent;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/**
 * An action of the left mouse button that lasts while its key is held: hold Z, drag to zoom, and
 * the former action comes back at the release. A key pressed without using the left button changes
 * the action for good.
 *
 * <p>The events of the whole application are followed while a key is held, because the drag may
 * start in another view, which takes the focus. The former action waits for the end of the drag and
 * of the drawing in progress. A window that loses the focus never gets the release of the key, so
 * it counts as one.
 */
class HeldMouseAction implements AWTEventListener {

  /**
   * X11 repeats a held key as releases followed at once by a press. A release counts when no press
   * follows it within this time.
   */
  static final int RELEASE_DELAY_MS = 60;

  private static final long EVENTS =
      AWTEvent.KEY_EVENT_MASK | AWTEvent.MOUSE_EVENT_MASK | AWTEvent.WINDOW_FOCUS_EVENT_MASK;

  private final Supplier<String> current;
  private final Supplier<String> previous;
  private final Consumer<String> change;
  private final BiConsumer<String, String> restore;
  private final BooleanSupplier drawing;
  private final Timer release = new Timer(RELEASE_DELAY_MS, e -> keyIsReleased());

  /** The key held, or 0. */
  private int key;

  private String command;
  private String former;

  /** The action before the former one, which a lent action must not make forget. */
  private String older;

  private boolean used;
  private boolean released;
  private boolean buttonDown;

  /**
   * @param current gives the action of the left button
   * @param previous gives the action it had before
   * @param change changes it
   * @param restore gives back the two actions, the current one and the one before
   * @param drawing tells whether a graphic is being drawn
   */
  HeldMouseAction(
      Supplier<String> current,
      Supplier<String> previous,
      Consumer<String> change,
      BiConsumer<String, String> restore,
      BooleanSupplier drawing) {
    this.current = current;
    this.previous = previous;
    this.change = change;
    this.restore = restore;
    this.drawing = drawing;
    release.setRepeats(false);
  }

  /** Whether an action waits for the release of its key, or for the end of its last gesture. */
  boolean isActive() {
    return key != 0;
  }

  /**
   * The key of an action is pressed: the action takes the left button.
   *
   * @return false when the system repeats the key already held
   */
  boolean press(int keyCode, String newCommand) {
    if (keyCode == key && !released) {
      release.stop();
      return false;
    }
    String before = current.get();
    String beforeThat = previous.get();
    if (isActive()) {
      if (used || !release.isRunning()) {
        // another key before the former action is back: that one is still the one to come back to
        before = former;
        beforeThat = older;
      }
      end();
    }
    if (!newCommand.equals(before)) {
      key = keyCode;
      command = newCommand;
      former = before;
      older = beforeThat;
      Toolkit.getDefaultToolkit().addAWTEventListener(this, EVENTS);
    }
    change.accept(newCommand);
    return true;
  }

  @Override
  public void eventDispatched(AWTEvent event) {
    switch (event) {
      case KeyEvent e when e.getID() == KeyEvent.KEY_RELEASED && e.getKeyCode() == key ->
          release.restart();
      case KeyEvent e when e.getID() == KeyEvent.KEY_PRESSED && e.getKeyCode() == key ->
          release.stop();
      case WindowEvent e when e.getID() == WindowEvent.WINDOW_LOST_FOCUS -> keyIsReleased();
      case MouseEvent e when SwingUtilities.isLeftMouseButton(e) -> {
        if (e.getID() == MouseEvent.MOUSE_PRESSED) {
          leftButtonPressed();
        } else if (e.getID() == MouseEvent.MOUSE_RELEASED) {
          buttonDown = false;
        }
      }
      default -> {
        // nothing to follow
      }
    }
    if (released) {
      // once the views have handled the event, which may end the drawing
      SwingUtilities.invokeLater(this::settle);
    }
  }

  private void leftButtonPressed() {
    if (release.isRunning()) {
      // the key was released just before: this gesture is not made with the held action
      keyIsReleased();
    }
    if (isActive()) {
      used = true;
      buttonDown = true;
    }
  }

  private void keyIsReleased() {
    release.stop();
    released = true;
    settle();
  }

  private void settle() {
    if (!isActive() || !released) {
      return;
    }
    if (used && (buttonDown || drawing.getAsBoolean())) {
      return;
    }
    // an action chosen otherwise in the meantime stays
    boolean giveBack = used && command.equals(current.get());
    String action = former;
    String actionBefore = older;
    end();
    if (giveBack) {
      restore.accept(action, actionBefore);
    }
  }

  private void end() {
    release.stop();
    Toolkit.getDefaultToolkit().removeAWTEventListener(this);
    key = 0;
    command = null;
    former = null;
    older = null;
    used = false;
    released = false;
    buttonDown = false;
  }
}
