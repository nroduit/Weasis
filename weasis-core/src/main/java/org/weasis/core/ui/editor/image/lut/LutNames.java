/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.editor.image.lut;

import java.awt.Component;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JComboBox;
import javax.swing.JList;
import javax.swing.JMenu;
import org.weasis.core.Messages;
import org.weasis.core.api.gui.util.RadioMenuItem;
import org.weasis.opencv.op.lut.ByteLut;
import org.weasis.opencv.op.lut.ColorLut;
import org.weasis.opencv.op.lut.LutShape;

/**
 * The names of the LUTs and of the VOI LUT shapes shown to the user. The name of a {@link ColorLut}
 * or of a {@link LutShape} also identifies it where it is compared, saved or answered by a command,
 * so it stays in English and only its display is translated.
 */
public final class LutNames {

  private LutNames() {}

  /** The translated name of the identity and gray LUTs, the own name of any other LUT. */
  public static String displayName(ByteLut lut) {
    if (lut.source() == null) {
      if (ColorLut.IMAGE.getName().equals(lut.name())) {
        return Messages.getString("ColorLut.image");
      }
      if (ColorLut.GRAY.getName().equals(lut.name())) {
        return Messages.getString("ColorLut.gray");
      }
    }
    return lut.toString();
  }

  /** The translated name of a predefined shape, the own name of a table stored in an image. */
  public static String displayName(LutShape shape) {
    LutShape.Function function = shape.getFunctionType();
    if (function == null || !function.getDescription().equals(shape.toString())) {
      return shape.toString();
    }
    return Messages.getString(
        switch (function) {
          case LINEAR -> "LutShape.linear";
          case LINEAR_EXACT -> "LutShape.linear_exact";
          case SIGMOID -> "LutShape.sigmoid";
          case SIGMOID_NORM -> "LutShape.sigmoid_norm";
          case LOG -> "LutShape.log";
          case LOG_INV -> "LutShape.log_inv";
        });
  }

  private static Object shown(Object value) {
    return switch (value) {
      case ByteLut lut -> displayName(lut);
      case LutShape shape -> displayName(shape);
      case null, default -> value;
    };
  }

  /** Shows the translated names in a menu of LUTs or of shapes, and returns the menu. */
  public static JMenu translate(JMenu menu) {
    for (Component c : menu.getMenuComponents()) {
      if (c instanceof RadioMenuItem item && item.getUserObject() != null) {
        item.setText(shown(item.getUserObject()).toString());
      }
    }
    return menu;
  }

  /** Shows the translated names in a combo box of LUTs or of shapes, and returns the combo box. */
  public static <T> JComboBox<T> translate(JComboBox<T> combo) {
    combo.setRenderer(
        new DefaultListCellRenderer() {
          @Override
          public Component getListCellRendererComponent(
              JList<?> list, Object value, int index, boolean selected, boolean focus) {
            return super.getListCellRendererComponent(list, shown(value), index, selected, focus);
          }
        });
    return combo;
  }
}
