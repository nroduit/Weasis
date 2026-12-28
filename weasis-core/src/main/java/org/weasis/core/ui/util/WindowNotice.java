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

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Window;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JLayeredPane;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.RootPaneContainer;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.UIManager;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.gui.util.WinUtil;

/**
 * A line at the bottom of the window it concerns, which leaves by itself or on a click: what
 * replaces a modal dialog for a result or a hint the user does not have to answer. A failure whose
 * text must be read, a question and a security warning stay dialogs.
 */
public final class WindowNotice extends JPanel {

  /** Reading time: a base, then a part per character, in milliseconds. */
  private static final int BASE_DURATION = 3500;

  private static final int PER_CHARACTER = 45;
  private static final int MAX_DURATION = 15000;
  private static final int MAX_WIDTH = 520;
  private static final int MARGIN = 24;

  private final JLayeredPane layers;
  private final Timer timer;
  private final ComponentAdapter follower =
      new ComponentAdapter() {
        @Override
        public void componentResized(ComponentEvent e) {
          place();
        }
      };

  private WindowNotice(JLayeredPane layers, String message) {
    super(new BorderLayout());
    this.layers = layers;
    JLabel label = new JLabel(toHtml(message));
    if (label.getPreferredSize().width > GuiUtils.getScaleLength(MAX_WIDTH)) {
      label.setText(toHtml(message, GuiUtils.getScaleLength(MAX_WIDTH)));
    }
    add(label);
    getAccessibleContext().setAccessibleName(message);
    Color background = UIManager.getColor("ToolTip.background"); // NON-NLS
    Color foreground = UIManager.getColor("ToolTip.foreground"); // NON-NLS
    setBackground(background);
    label.setForeground(foreground);
    setBorder(
        BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(Color.GRAY), GuiUtils.getEmptyBorder(8, 14, 8, 14)));
    MouseAdapter closer =
        new MouseAdapter() {
          @Override
          public void mousePressed(MouseEvent e) {
            close();
          }
        };
    addMouseListener(closer);
    timer = new Timer(duration(message), _ -> close());
    timer.setRepeats(false);
  }

  /**
   * Shows the message in the window of a component, in the main window when the component is not
   * shown; a dialog when there is no window to show it in. Replaces the notice shown there.
   */
  public static void show(Component source, String message) {
    if (message == null || message.isBlank()) {
      return;
    }
    GuiExecutor.execute(() -> showNow(source, message));
  }

  private static void showNow(Component source, String message) {
    Component shown =
        source != null && source.isShowing() ? source : WinUtil.getValidComponent(null);
    Window window =
        shown instanceof Window w
            ? w
            : shown == null ? null : SwingUtilities.getWindowAncestor(shown);
    if (!(window instanceof RootPaneContainer container) || !window.isShowing()) {
      JOptionPane.showMessageDialog(source, message);
      return;
    }
    JLayeredPane layers = container.getLayeredPane();
    for (Component c : layers.getComponentsInLayer(JLayeredPane.POPUP_LAYER)) {
      if (c instanceof WindowNotice other) {
        other.close();
      }
    }
    WindowNotice notice = new WindowNotice(layers, message);
    layers.add(notice, JLayeredPane.POPUP_LAYER);
    layers.addComponentListener(notice.follower);
    notice.place();
    notice.timer.start();
  }

  private void place() {
    Dimension size = getPreferredSize();
    int width = Math.min(size.width, layers.getWidth());
    int bottom = layers.getHeight() - size.height - GuiUtils.getScaleLength(MARGIN);
    setBounds((layers.getWidth() - width) / 2, Math.max(0, bottom), width, size.height);
    revalidate();
    repaint();
  }

  private void close() {
    timer.stop();
    layers.removeComponentListener(follower);
    layers.remove(this);
    layers.repaint(getBounds());
  }

  static int duration(String message) {
    return Math.min(MAX_DURATION, BASE_DURATION + PER_CHARACTER * message.length());
  }

  private static String toHtml(String message) {
    return toHtml(message, 0);
  }

  /** The text as HTML, so that its line breaks show; a text already in HTML is left as it is. */
  static String toHtml(String message, int width) {
    if (message.stripLeading().toLowerCase(java.util.Locale.ROOT).startsWith("<html>")) { // NON-NLS
      return message;
    }
    String text =
        message
            .strip()
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\n", "<br>"); // NON-NLS
    return width <= 0
        ? "<html>" + text + "</html>" // NON-NLS
        : "<html><body style='width:" + width + "'>" + text + "</body></html>"; // NON-NLS
  }
}
