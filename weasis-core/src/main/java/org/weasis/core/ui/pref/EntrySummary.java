/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.pref;

import java.util.Map;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.UIManager;
import net.miginfocom.swing.MigLayout;
import org.weasis.core.api.util.Bundles;
import org.weasis.core.util.StringUtil;

/**
 * What a read-only entry of a preference page holds, as lines of text: a form whose fields are all
 * disabled reads badly and invites a click that does nothing.
 */
final class EntrySummary extends JPanel {

  EntrySummary() {
    super(new MigLayout("ins 10lp 5lp 5lp 5lp, fillx, wrap 2", "[]unrel[0:0,grow,fill]"));
  }

  /** Shows the lines, a title and its text; a line without text is left out. */
  void show(Map<String, String> lines) {
    removeAll();
    lines.forEach(
        (title, text) -> {
          if (StringUtil.hasText(text)) {
            add(new JLabel(Bundles.field(title)), "aligny top"); // NON-NLS
            add(text(text), "wmin 0"); // NON-NLS
          }
        });
    revalidate();
    repaint();
  }

  private static JTextArea text(String text) {
    JTextArea area = new JTextArea(text);
    area.setEditable(false);
    area.setLineWrap(true);
    area.setWrapStyleWord(true);
    area.setOpaque(false);
    area.setBorder(null);
    area.setFont(UIManager.getFont("Label.font")); // NON-NLS
    return area;
  }
}
