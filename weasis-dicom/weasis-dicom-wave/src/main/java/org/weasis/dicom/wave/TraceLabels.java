/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.wave;

import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseEvent;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.ToolTipManager;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.ui.print.PrintFonts;

/**
 * The column left of the traces: the name of each channel in front of its row and, when the row is
 * high enough, its scale. Set as the row header of the scroll pane, it follows the vertical scroll
 * and stays in place while the time scrolls.
 */
class TraceLabels extends JComponent {

  private static final int MARGIN = 6;
  private static final int MIN_WIDTH = 40;
  private static final Color SCALE_COLOR = new Color(90, 90, 90);

  // The application font, a real one: a print job spaces the letters of a logical font unevenly
  private final Font fontTitle = PrintFonts.font(Font.BOLD, 11f);
  private final Font fontScale = PrintFonts.font(Font.PLAIN, 10f);

  private final WaveView view;
  private final JPanel pane;

  TraceLabels(WaveView view, JPanel pane) {
    this.view = view;
    this.pane = pane;
    ToolTipManager.sharedInstance().registerComponent(this);
    addMouseListener(
        new java.awt.event.MouseAdapter() {
          @Override
          public void mousePressed(MouseEvent e) {
            showMenu(e);
          }

          @Override
          public void mouseClicked(MouseEvent e) {
            // A click on a name shows its electrode in the images of the patient
            LeadPanel lead = leadAt(e.getY());
            if (lead != null
                && javax.swing.SwingUtilities.isLeftMouseButton(e)
                && view.getElectrodes() != null) {
              view.locateElectrode(lead.getChannels());
            }
          }

          @Override
          public void mouseReleased(MouseEvent e) {
            showMenu(e);
          }
        });
    pane.addComponentListener(
        new ComponentAdapter() {
          @Override
          public void componentResized(ComponentEvent e) {
            revalidate();
            repaint();
          }
        });
  }

  /** Wide enough for the longest name and the longest scale, as high as the traces. */
  @Override
  public Dimension getPreferredSize() {
    FontMetrics title = getFontMetrics(fontTitle);
    FontMetrics scale = getFontMetrics(fontScale);
    int width = MIN_WIDTH;
    for (Component c : pane.getComponents()) {
      if (c instanceof LeadPanel lead) {
        width = Math.max(width, title.stringWidth(lead.getDisplayTitle()));
        width = Math.max(width, scale.stringWidth(view.getTraceScale(lead.getChannels())));
      }
    }
    return new Dimension(width + 2 * MARGIN, pane.getPreferredSize().height);
  }

  private LeadPanel leadAt(int y) {
    for (Component c : pane.getComponents()) {
      if (c instanceof LeadPanel lead
          && lead.isVisible()
          && y >= c.getY()
          && y < c.getY() + c.getHeight()) {
        return lead;
      }
    }
    return null;
  }

  /**
   * The menu of a row of an EEG: marks the electrodes of the row as bad channels, which leaves them
   * out of the average reference and grays their rows.
   */
  private void showMenu(MouseEvent e) {
    LeadPanel lead = leadAt(e.getY());
    if (!e.isPopupTrigger() || lead == null || !view.isMontageApplicable()) {
      return;
    }
    java.util.List<ChannelDefinition> sources = lead.getChannels().getSources();
    javax.swing.JPopupMenu menu = new javax.swing.JPopupMenu();
    int count = sources.size() > 2 ? 1 : sources.size();
    for (int i = 0; i < count; i++) {
      String name = sources.get(i).getTitle();
      javax.swing.JCheckBoxMenuItem item =
          new javax.swing.JCheckBoxMenuItem(
              Messages.getString("TraceLabels.bad_channel") + " " + name, view.isBadChannel(name));
      item.addActionListener(a -> view.setBadChannel(name, item.isSelected()));
      menu.add(item);
    }
    menu.show(this, e.getX(), e.getY());
  }

  @Override
  public String getToolTipText(MouseEvent event) {
    LeadPanel lead = leadAt(event.getY());
    if (lead == null) {
      return null;
    }
    String scale = view.getTraceScale(lead.getChannels());
    return scale.isEmpty() ? lead.getDisplayTitle() : lead.getDisplayTitle() + "  " + scale;
  }

  @Override
  protected void paintComponent(Graphics g) {
    Graphics2D g2 = (Graphics2D) g;
    Object[] hints = GuiUtils.setRenderingHints(g, true, false, true);
    paintLabels(g2, Math.min(getHeight(), pane.getHeight()));
    GuiUtils.resetRenderingHints(g, hints);
  }

  /** Paints the column from the origin of the graphics, {@code height} pixels high. */
  void paintLabels(Graphics2D g2, int height) {
    int width = getPreferredSize().width;
    WavePalette palette = view.palette();
    g2.setColor(palette.traceBackground());
    g2.fillRect(0, 0, width, height);
    FontMetrics title = g2.getFontMetrics(fontTitle);
    FontMetrics scale = g2.getFontMetrics(fontScale);
    for (Component c : pane.getComponents()) {
      if (!(c instanceof LeadPanel lead) || !lead.isVisible()) {
        continue;
      }
      String text = view.getTraceScale(lead.getChannels());
      boolean twoLines = !text.isEmpty() && c.getHeight() >= title.getHeight() + scale.getHeight();
      int block = title.getHeight() + (twoLines ? scale.getHeight() : 0);
      int y = c.getY() + (c.getHeight() - block) / 2 + title.getAscent();
      g2.setFont(fontTitle);
      Color color = lead.getChannels().getColor();
      g2.setColor(palette.onPaper(color == null ? Color.BLACK : color));
      g2.drawString(lead.getDisplayTitle(), MARGIN, y);
      if (twoLines) {
        g2.setFont(fontScale);
        g2.setColor(palette.onPaper(SCALE_COLOR));
        g2.drawString(text, MARGIN, y + title.getDescent() + scale.getAscent());
      }
    }
    g2.setColor(palette.traceGridStrong());
    g2.drawLine(width - 1, 0, width - 1, height);
  }
}
