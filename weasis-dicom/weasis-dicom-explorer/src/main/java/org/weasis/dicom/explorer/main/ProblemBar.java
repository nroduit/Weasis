/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.main;

import java.awt.BasicStroke;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.util.ArrayList;
import java.util.List;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import net.miginfocom.swing.MigLayout;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.gui.util.GuiUtils.IconColor;
import org.weasis.core.api.util.FontItem;
import org.weasis.dicom.explorer.LoadProblem;
import org.weasis.dicom.explorer.LoadProblem.Kind;
import org.weasis.dicom.explorer.Messages;

/**
 * What the loads could not do, on one line that stays until the user has read or closed it: the
 * problem, or how many there are. The details open in a dialog.
 */
final class ProblemBar extends JPanel {

  private final List<LoadProblem> problems = new ArrayList<>();
  private final JLabel text = new JLabel();
  private final JButton retry = new JButton(Messages.getString("LoadProblem.retry"));
  private final JButton details = new JButton(Messages.getString("ProblemBar.details"));

  ProblemBar() {
    super(new MigLayout("insets 2 4 4 4, gap 0, fillx, hidemode 3", "[grow,fill]2lp[]")); // NON-NLS
    setAlignmentX(LEFT_ALIGNMENT);
    text.setFont(FontItem.SMALL_SEMIBOLD.getFont());
    for (JButton button : List.of(retry, details)) {
      button.setFont(FontItem.SMALL.getFont());
      button.setMargin(new Insets(1, 6, 1, 6));
    }
    retry.addActionListener(
        _ -> {
          // The others have not been read: they stay
          List<LoadProblem> again = problems.stream().filter(p -> p.retry() != null).toList();
          problems.removeAll(again);
          refresh();
          again.forEach(p -> p.retry().run());
        });
    details.addActionListener(
        _ -> {
          List<LoadProblem> read = List.copyOf(problems);
          LoadProblem.showDetails(this, read);
          // A problem that came while the dialog was open has not been read
          problems.removeAll(read);
          refresh();
        });
    JButton close = WaitingBar.closeButton(Messages.getString("DownloadBar.hide"));
    close.addActionListener(
        _ -> {
          problems.clear();
          refresh();
        });
    JPanel actions = new JPanel(new MigLayout("insets 0 2 0 2, gapx 4lp", "[][]")); // NON-NLS
    actions.setOpaque(false);
    for (JButton button : List.of(retry, details)) {
      button.setToolTipText(button.getText());
      actions.add(button, "wmin 0, hidemode 3"); // NON-NLS
    }
    add(text, "wmin 0"); // NON-NLS
    add(close, "wrap"); // NON-NLS
    add(actions, "spanx, growx, wmin 0"); // NON-NLS
    setVisible(false);
  }

  /** Never drives the width of the explorer, and takes all of it. */
  @Override
  public Dimension getMaximumSize() {
    return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
  }

  void addProblem(LoadProblem problem) {
    problems.add(problem);
    refresh();
  }

  List<LoadProblem> problems() {
    return List.copyOf(problems);
  }

  String text() {
    return text.getText();
  }

  private void refresh() {
    if (!problems.isEmpty()) {
      boolean error = problems.stream().anyMatch(p -> p.kind() == Kind.ERROR);
      text.setIcon(new MarkIcon(error ? IconColor.ACTIONS_RED : IconColor.ACTIONS_YELLOW));
      String title =
          problems.size() == 1
              ? problems.getFirst().title()
              : Messages.format("ProblemBar.several", problems.size());
      text.setText(title);
      text.setToolTipText(title); // the text can be cut
      retry.setVisible(problems.stream().anyMatch(p -> p.retry() != null));
    }
    setVisible(!problems.isEmpty());
    if (getParent() != null) {
      getParent().revalidate();
      getParent().repaint();
    }
  }

  /** An exclamation mark in a disc. */
  private record MarkIcon(IconColor color) implements Icon {
    @Override
    public void paintIcon(Component c, Graphics g, int x, int y) {
      Graphics2D g2 = (Graphics2D) g.create();
      try {
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        double s = getIconWidth();
        g2.setPaint(color.getColor());
        g2.fill(new Ellipse2D.Double(x, y, s, s));
        g2.setPaint(c.getBackground());
        g2.setStroke(
            new BasicStroke((float) (s / 7), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g2.draw(new Line2D.Double(x + s / 2, y + s * 0.26, x + s / 2, y + s * 0.54));
        g2.draw(new Line2D.Double(x + s / 2, y + s * 0.75, x + s / 2, y + s * 0.75));
      } finally {
        g2.dispose();
      }
    }

    @Override
    public int getIconWidth() {
      return GuiUtils.getScaleLength(12);
    }

    @Override
    public int getIconHeight() {
      return getIconWidth();
    }
  }
}
