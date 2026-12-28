/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.viewer2d;

import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import javax.swing.JComponent;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.ui.editor.image.ViewCanvas;
import org.weasis.core.ui.editor.image.ViewportPane;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.TimeAxis;

/**
 * The time axis of a dynamic series, under the views of its pane: one tick per phase at its real
 * time, so irregular phases are not evenly spaced, and a marker on the phase shown. A click or a
 * drag moves the pane to the closest phase.
 */
public class TimeAxisBar extends JComponent {

  private static final Color TRACK = new Color(90, 90, 90);
  private static final Color TICK = new Color(150, 150, 150);
  private static final Color MARK = new Color(255, 190, 60);

  private final transient ViewportPane<DicomImageElement> pane;

  public TimeAxisBar(ViewportPane<DicomImageElement> pane) {
    this.pane = pane;
    setOpaque(true);
    setBackground(Color.BLACK);
    setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    setToolTipText(Messages.getString("TimeAxisBar.tip"));
    MouseAdapter mouse =
        new MouseAdapter() {
          @Override
          public void mousePressed(MouseEvent e) {
            moveTo(e.getX());
          }

          @Override
          public void mouseDragged(MouseEvent e) {
            moveTo(e.getX());
          }
        };
    addMouseListener(mouse);
    addMouseMotionListener(mouse);
  }

  @Override
  public Dimension getPreferredSize() {
    return new Dimension(GuiUtils.getScaleLength(100), GuiUtils.getScaleLength(14));
  }

  private View2d view() {
    ViewCanvas<DicomImageElement> canvas = pane.getSelectedCanvas();
    return canvas instanceof View2d view && view.getTimeAxis() != null ? view : null;
  }

  private int inset() {
    return GuiUtils.getScaleLength(8);
  }

  /** The x of a phase: its real time between the first and the last phase. */
  static double position(double[] offsets, int index) {
    double span = offsets[offsets.length - 1] - offsets[0];
    return span <= 0
        ? (double) index / Math.max(1, offsets.length - 1)
        : (offsets[index] - offsets[0]) / span;
  }

  /** The 1-based phase closest to a position between 0 and 1. */
  static int phaseAt(double[] offsets, double position) {
    int best = 0;
    for (int i = 1; i < offsets.length; i++) {
      if (Math.abs(position(offsets, i) - position)
          < Math.abs(position(offsets, best) - position)) {
        best = i;
      }
    }
    return best + 1;
  }

  private void moveTo(int x) {
    View2d view = view();
    if (view == null || !(view.getEventManager() instanceof EventManager manager)) {
      return;
    }
    int width = getWidth() - 2 * inset();
    if (width <= 0) {
      return;
    }
    double position = Math.clamp((x - inset()) / (double) width, 0.0, 1.0);
    int phase = phaseAt(view.getTimeAxis().offsets(), position);
    manager.stepPhase(view, phase - view.getPhase());
  }

  @Override
  protected void paintComponent(Graphics g) {
    g.setColor(getBackground());
    g.fillRect(0, 0, getWidth(), getHeight());
    View2d view = view();
    if (view == null) {
      return;
    }
    Graphics2D g2 = (Graphics2D) g.create();
    try {
      g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      TimeAxis axis = view.getTimeAxis();
      double[] offsets = axis.offsets();
      int inset = inset();
      int width = getWidth() - 2 * inset;
      int mid = getHeight() / 2;
      g2.setColor(TRACK);
      g2.drawLine(inset, mid, inset + width, mid);
      int tick = Math.max(2, getHeight() / 5);
      g2.setColor(TICK);
      for (int i = 0; i < offsets.length; i++) {
        int x = inset + (int) Math.round(position(offsets, i) * width);
        g2.drawLine(x, mid - tick, x, mid + tick);
      }
      int x = inset + (int) Math.round(position(offsets, view.getPhase() - 1) * width);
      int r = Math.max(3, getHeight() / 3);
      g2.setColor(MARK);
      g2.fillOval(x - r, mid - r, 2 * r, 2 * r);
    } finally {
      g2.dispose();
    }
  }
}
