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

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.UIManager;
import org.weasis.core.api.gui.util.GuiUtils;

/**
 * The frame of every text a script or an agent puts on the screen: a dark rounded panel with a
 * header that says where the text comes from, an optional title, the text and a row of buttons. One
 * look for the guide bar and for a callout, so a caption is never taken for a message of the
 * application. It never takes the keyboard focus.
 */
final class GuidePane extends JPanel {

  static final Color BACKGROUND = new Color(30, 32, 36, 242);
  static final Color BORDER = new Color(120, 124, 130);
  static final Color FOREGROUND = new Color(242, 242, 242);
  static final Color MUTED = new Color(176, 180, 186);

  /** A caption is read from a seat in a room as often as from the desk: larger than the UI. */
  private static final float TEXT_FACTOR = 1.25f;

  private static final int ARC = 14;

  private final JLabel header = new JLabel();
  private final JLabel title = new JLabel();
  private final JTextArea text = new JTextArea();
  private final JPanel buttons = new JPanel();

  GuidePane() {
    super(new BorderLayout(0, GuiUtils.getScaleLength(6)));
    setOpaque(false);
    int pad = GuiUtils.getScaleLength(12);
    setBorder(BorderFactory.createEmptyBorder(pad - 2, pad + 2, pad - 2, pad + 2));

    Font base = UIManager.getFont("Label.font"); // NON-NLS
    if (base == null) {
      base = getFont();
    }
    header.setFont(base.deriveFont(base.getSize2D() * 0.92f));
    header.setForeground(MUTED);
    title.setFont(base.deriveFont(Font.BOLD, base.getSize2D() * TEXT_FACTOR));
    title.setForeground(FOREGROUND);
    text.setFont(base.deriveFont(base.getSize2D() * TEXT_FACTOR));
    text.setForeground(FOREGROUND);
    text.setOpaque(false);
    text.setEditable(false);
    text.setFocusable(false);
    text.setLineWrap(true);
    text.setWrapStyleWord(true);
    text.setBorder(null);
    text.setHighlighter(null);

    JPanel head = new JPanel();
    head.setOpaque(false);
    // a border layout gives both lines the width of the pane, so they start on the leading side
    // in either orientation; a vertical box keeps them on the left in a right-to-left window
    head.setLayout(new BorderLayout());
    head.add(header, BorderLayout.NORTH);
    head.add(title, BorderLayout.CENTER);
    buttons.setOpaque(false);
    buttons.setLayout(new FlowLayout(FlowLayout.TRAILING, GuiUtils.getScaleLength(8), 0));

    add(head, BorderLayout.NORTH);
    add(text, BorderLayout.CENTER);
    add(buttons, BorderLayout.SOUTH);
    setTitle(null);
    setText(null);
    setButtons(List.of());
  }

  void setHeader(String value) {
    header.setText(value == null ? "" : value);
  }

  void setTitle(String value) {
    title.setText(value == null ? "" : value);
    title.setVisible(value != null && !value.isBlank());
  }

  void setText(String value) {
    text.setText(value == null ? "" : value);
    text.setVisible(value != null && !value.isBlank());
  }

  String text() {
    return text.getText();
  }

  void setButtons(List<? extends JComponent> row) {
    buttons.removeAll();
    row.forEach(buttons::add);
    buttons.setVisible(!row.isEmpty());
    buttons.revalidate();
  }

  /** A button of the row: it acts on a click and never keeps the focus away from the viewer. */
  static JButton button(String label, Runnable action) {
    JButton button = new JButton(label);
    button.setFocusable(false);
    button.addActionListener(_ -> action.run());
    return button;
  }

  /** The size the pane takes at a given width: the text wraps, the height follows. */
  Dimension fit(int width) {
    Insets insets = getInsets();
    int inner = Math.max(GuiUtils.getScaleLength(80), width - insets.left - insets.right);
    text.setSize(inner, Short.MAX_VALUE);
    Dimension preferred = getPreferredSize();
    return new Dimension(width, preferred.height);
  }

  /** The width the pane would like when nothing limits it, for a short caption. */
  int naturalWidth() {
    Insets insets = getInsets();
    int line =
        text.isVisible() ? text.getFontMetrics(text.getFont()).stringWidth(text.getText()) : 0;
    int head =
        Math.max(
            header.getPreferredSize().width,
            title.isVisible() ? title.getPreferredSize().width : 0);
    int row = buttons.isVisible() ? buttons.getPreferredSize().width : 0;
    return Math.max(line, Math.max(head, row)) + insets.left + insets.right + 2;
  }

  @Override
  protected void paintComponent(Graphics g) {
    Graphics2D g2 = (Graphics2D) g.create();
    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    int arc = GuiUtils.getScaleLength(ARC);
    g2.setColor(BACKGROUND);
    g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
    g2.setColor(BORDER);
    g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
    g2.dispose();
  }
}
