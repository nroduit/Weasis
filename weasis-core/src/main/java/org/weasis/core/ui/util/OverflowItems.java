/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.util;

import com.formdev.flatlaf.util.UIScale;
import java.awt.AlphaComposite;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import javax.swing.AbstractButton;
import javax.swing.ButtonGroup;
import javax.swing.Icon;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JToggleButton;
import org.weasis.core.api.gui.util.DropDownButton;
import org.weasis.core.ui.editor.ActionCatalog;

/**
 * The menu entries that stand for the components of a toolbar out of the row: the icon and the name
 * of each button, which the entry clicks. The components stay in their toolbar.
 */
final class OverflowItems {

  /** The side of an icon in the menu, before the scale of the interface. */
  private static final int ICON_SIZE = 18;

  private OverflowItems() {}

  /** One entry per button or list, in the same order; a label or a gap has none. */
  static List<JMenuItem> of(List<Component> components) {
    List<JMenuItem> items = new ArrayList<>();
    for (Component component : components) {
      JMenuItem item =
          switch (component) {
            case AbstractButton button -> ofButton(button);
            case JComboBox<?> combo -> ofCombo(combo);
            default -> null;
          };
      if (item != null) {
        items.add(item);
      }
    }
    return items;
  }

  private static JMenuItem ofButton(AbstractButton button) {
    String tip = ActionCatalog.labelOf(button);
    String label = shortName(button, button.getText(), tip);
    Icon icon = button.getIcon() == null ? null : new MenuIcon(button.getIcon());
    JMenuItem item;
    if (button instanceof JToggleButton) {
      item = new JCheckBoxMenuItem(label, icon, button.isSelected());
    } else {
      // the entry of a drop-down button opens another menu
      item = new JMenuItem(button instanceof DropDownButton ? label + "…" : label, icon);
    }
    item.setToolTipText(label.equals(tip) ? null : tip);
    item.setEnabled(button.isEnabled());
    item.addActionListener(_ -> button.doClick(0));
    return item;
  }

  /**
   * The name given to a component for the screen readers, when it says more than its text: a
   * tooltip can be a whole sentence. Else its tooltip.
   */
  private static String shortName(JComponent component, String text, String tip) {
    String name = component.getAccessibleContext().getAccessibleName();
    if (name != null && !name.isBlank() && !name.equals(text)) {
      return name;
    }
    return Objects.toString(tip, "");
  }

  private static <E> JMenuItem ofCombo(JComboBox<E> combo) {
    String tip = combo.getToolTipText();
    JMenu menu = new JMenu(shortName(combo, null, tip));
    menu.setEnabled(combo.isEnabled() && combo.getItemCount() > 0);
    ButtonGroup group = new ButtonGroup();
    JList<E> list = new JList<>(combo.getModel());
    for (int i = 0; i < combo.getItemCount(); i++) {
      int index = i;
      JMenuItem choice =
          new JRadioButtonMenuItem(text(combo, list, i), i == combo.getSelectedIndex());
      choice.addActionListener(_ -> combo.setSelectedIndex(index));
      group.add(choice);
      menu.add(choice);
    }
    return menu;
  }

  /** The text of an item as the list shows it. */
  private static <E> String text(JComboBox<E> combo, JList<E> list, int index) {
    E value = combo.getItemAt(index);
    if (combo.getRenderer() != null
        && combo.getRenderer().getListCellRendererComponent(list, value, index, false, false)
            instanceof JLabel label
        && label.getText() != null) {
      return label.getText();
    }
    return String.valueOf(value);
  }

  /** The icon of a toolbar button at the size of a menu, pale when the entry is disabled. */
  private record MenuIcon(Icon icon) implements Icon {

    private double ratio() {
      return (double) UIScale.scale(ICON_SIZE) / Math.max(1, icon.getIconHeight());
    }

    @Override
    public void paintIcon(Component c, Graphics g, int x, int y) {
      Graphics2D g2 = (Graphics2D) g.create();
      try {
        g2.translate(x, y);
        g2.scale(ratio(), ratio());
        if (c != null && !c.isEnabled()) {
          g2.setComposite(AlphaComposite.SrcOver.derive(0.4f));
        }
        icon.paintIcon(c, g2, 0, 0);
      } finally {
        g2.dispose();
      }
    }

    @Override
    public int getIconWidth() {
      return (int) Math.round(icon.getIconWidth() * ratio());
    }

    @Override
    public int getIconHeight() {
      return UIScale.scale(ICON_SIZE);
    }
  }
}
