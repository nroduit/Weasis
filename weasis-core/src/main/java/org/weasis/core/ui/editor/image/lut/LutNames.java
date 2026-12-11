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
import org.weasis.core.Messages;
import org.weasis.opencv.op.lut.ByteLut;
import org.weasis.opencv.op.lut.ColorLut;

/**
 * The names of the LUTs shown to the user. The name of a {@link ColorLut} also identifies it where
 * a LUT is compared or saved, so it stays in English and only its display is translated.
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

  /** Shows the translated names in a combo box of LUTs, and returns the combo box. */
  public static <T> JComboBox<T> translate(JComboBox<T> combo) {
    combo.setRenderer(
        new DefaultListCellRenderer() {
          @Override
          public Component getListCellRendererComponent(
              JList<?> list, Object value, int index, boolean selected, boolean focus) {
            Object shown = value instanceof ByteLut lut ? displayName(lut) : value;
            return super.getListCellRendererComponent(list, shown, index, selected, focus);
          }
        });
    return combo;
  }
}
