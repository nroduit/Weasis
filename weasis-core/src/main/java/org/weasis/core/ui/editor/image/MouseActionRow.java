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

import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.AbstractButton;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JToggleButton;
import javax.swing.MenuElement;
import javax.swing.MenuSelectionManager;
import org.weasis.core.Messages;
import org.weasis.core.api.gui.util.ActionW;
import org.weasis.core.api.gui.util.Feature;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.gui.util.KeyBinding;
import org.weasis.core.api.util.Bundles;

/**
 * The actions of the left mouse button as a row of icons, at the top of the context menu of a view:
 * the next action is one click away, beside the pointer.
 *
 * <p>The line under the icons names the action under the pointer and its key, or the current one.
 * The actions seldom used wait behind a last button, which adds them as a second row. The arrows
 * move along the row, and Enter or Space chooses.
 */
public class MouseActionRow extends JPanel implements MenuElement {

  /** The actions shown at once; the current one joins them when it is another. */
  private static final List<Feature<?>> MAIN =
      List.of(
          ActionW.PAN,
          ActionW.WINLEVEL,
          ActionW.SCROLL_SERIES,
          ActionW.ZOOM,
          ActionW.MEASURE,
          ActionW.DRAW,
          ActionW.CROSSHAIR);

  private final String current;
  private final transient Consumer<String> choose;
  private final List<AbstractButton> buttons = new ArrayList<>();
  private final JPanel secondRow = createRow();
  private final JLabel caption = new JLabel();
  private int highlighted = -1;

  /**
   * @param actions the actions the view offers
   * @param current the command of the current action
   * @param choose called with the command of the chosen action
   */
  public MouseActionRow(List<Feature<?>> actions, String current, Consumer<String> choose) {
    this.current = current;
    this.choose = choose;
    setOpaque(false);
    setLayout(new BoxLayout(this, BoxLayout.PAGE_AXIS));

    JPanel firstRow = createRow();
    List<Feature<?>> others = new ArrayList<>();
    for (Feature<?> action : actions) {
      if (MAIN.contains(action) || action.cmd().equals(current)) {
        addAction(firstRow, action);
      } else {
        others.add(action);
      }
    }
    if (!others.isEmpty()) {
      addMoreButton(firstRow, others);
    }
    add(firstRow);
    secondRow.setVisible(false);
    add(secondRow);

    caption.setBorder(GuiUtils.getEmptyBorder(0, 6, 3, 6));
    caption.setAlignmentX(LEFT_ALIGNMENT);
    // the widest name, so that the menu keeps its size when the line changes
    int width = 0;
    for (Feature<?> action : actions) {
      caption.setText(describe(action));
      width = Math.max(width, caption.getPreferredSize().width);
    }
    caption.setPreferredSize(new Dimension(width, caption.getPreferredSize().height));
    add(caption);
    updateCaption();
  }

  private static JPanel createRow() {
    JPanel row = new JPanel(new FlowLayout(FlowLayout.LEADING, GuiUtils.getScaleLength(2), 2));
    row.setOpaque(false);
    row.setAlignmentX(LEFT_ALIGNMENT);
    return row;
  }

  private void addAction(JPanel row, Feature<?> action) {
    JToggleButton button = new JToggleButton(action.getIcon());
    GuiUtils.applySelectedIconEffect(button);
    button.setSelected(action.cmd().equals(current));
    button.setActionCommand(action.cmd());
    button.addActionListener(
        e -> {
          MenuSelectionManager.defaultManager().clearSelectedPath();
          choose.accept(action.cmd());
        });
    addButton(row, button, describe(action));
  }

  private void addMoreButton(JPanel row, List<Feature<?>> others) {
    JButton more = new JButton("\u2026");
    more.addActionListener(
        e -> {
          boolean fromKeyboard = highlighted == buttons.indexOf(more);
          int first = buttons.size() - 1;
          buttons.remove(more);
          row.remove(more);
          others.forEach(action -> addAction(secondRow, action));
          secondRow.applyComponentOrientation(getComponentOrientation());
          secondRow.setVisible(true);
          highlight(fromKeyboard ? first : -1);
          if (getParent() instanceof JPopupMenu popup) {
            popup.pack();
          }
        });
    addButton(row, more, Messages.getString("left.mouse.action.other"));
  }

  private void addButton(JPanel row, AbstractButton button, String description) {
    button.putClientProperty("JButton.buttonType", "toolBarButton"); // NON-NLS
    // the menu keeps the focus of the view, which gets the keys
    button.setFocusable(false);
    button.getAccessibleContext().setAccessibleName(description);
    button.addMouseListener(
        new MouseAdapter() {
          @Override
          public void mouseEntered(MouseEvent e) {
            select();
            highlight(buttons.indexOf(button));
          }

          @Override
          public void mouseExited(MouseEvent e) {
            highlight(-1);
          }
        });
    buttons.add(button);
    row.add(button);
  }

  /** The name of an action and its key, when it has one. */
  private static String describe(Feature<?> action) {
    KeyBinding key = new KeyBinding(action.getKeyCode(), action.getModifier());
    String name =
        key.isAssigned() ? action.getTitle() + " (" + key.text() + ")" : action.getTitle();
    return Bundles.labeled(Messages.getString("left.mouse.action"), name);
  }

  /** Takes the selection of the menu, so that no entry below stays highlighted. */
  private void select() {
    if (getParent() instanceof JPopupMenu popup) {
      MenuSelectionManager.defaultManager().setSelectedPath(new MenuElement[] {popup, this});
    }
  }

  private void highlight(int index) {
    highlighted = index;
    for (int i = 0; i < buttons.size(); i++) {
      buttons.get(i).getModel().setRollover(i == index);
    }
    updateCaption();
  }

  private void updateCaption() {
    buttons.stream()
        .filter(b -> highlighted < 0 ? b.isSelected() : b == buttons.get(highlighted))
        .findFirst()
        .ifPresentOrElse(
            b -> caption.setText(b.getAccessibleContext().getAccessibleName()),
            () -> caption.setText(Messages.getString("left.mouse.action")));
  }

  private int currentIndex() {
    for (int i = 0; i < buttons.size(); i++) {
      if (buttons.get(i).isSelected()) {
        return i;
      }
    }
    return 0;
  }

  @Override
  public void processMouseEvent(MouseEvent e, MenuElement[] path, MenuSelectionManager manager) {
    // the buttons get the events of the mouse
  }

  @Override
  public void processKeyEvent(KeyEvent e, MenuElement[] path, MenuSelectionManager manager) {
    MenuElement[] selected = manager.getSelectedPath();
    if (e.getID() != KeyEvent.KEY_PRESSED
        || selected.length == 0
        || selected[selected.length - 1] != this) {
      return;
    }
    int forward = getComponentOrientation().isLeftToRight() ? 1 : -1;
    switch (e.getKeyCode()) {
      case KeyEvent.VK_RIGHT, KeyEvent.VK_KP_RIGHT -> move(forward);
      case KeyEvent.VK_LEFT, KeyEvent.VK_KP_LEFT -> move(-forward);
      case KeyEvent.VK_ENTER, KeyEvent.VK_SPACE -> {
        if (highlighted >= 0) {
          buttons.get(highlighted).doClick(0);
        }
      }
      default -> {
        return;
      }
    }
    e.consume();
  }

  private void move(int step) {
    int from = highlighted < 0 ? currentIndex() : highlighted;
    highlight(Math.floorMod(from + step, buttons.size()));
  }

  @Override
  public void menuSelectionChanged(boolean isIncluded) {
    if (!isIncluded) {
      highlight(-1);
    } else if (highlighted < 0) {
      highlight(currentIndex());
    }
  }

  @Override
  public MenuElement[] getSubElements() {
    return new MenuElement[0];
  }

  @Override
  public Component getComponent() {
    return this;
  }
}
