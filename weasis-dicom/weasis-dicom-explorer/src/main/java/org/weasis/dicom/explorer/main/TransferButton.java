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
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.util.List;
import javax.swing.Icon;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.dicom.explorer.Messages;
import org.weasis.launcher.UiOrientation;

/**
 * The one control of a transfer: the ring is the progress, the sign inside is what a click does.
 * Painted by the cards, the rows of the list, the preview and the bar of all the downloads.
 */
final class TransferButton {

  /** Side in logical pixels over a picture. */
  static final int CARD_SIZE = 28;

  /** Side in logical pixels in a row of the list. */
  static final int ROW_SIZE = 18;

  /** Readable on the light and the dark themes, away from the yellow of the accent. */
  private static final Color MISSING_COLOR = new Color(0xE8590C);

  private TransferButton() {}

  /** Where a button of that side stands in the bottom-right corner of a picture. */
  static Rectangle inPicture(Rectangle picture, int inset) {
    int side = Math.min(GuiUtils.getScaleLength(CARD_SIZE), picture.height / 2);
    return new Rectangle(
        picture.x + picture.width - side - inset,
        picture.y + picture.height - side - inset,
        side,
        side);
  }

  static void paint(Graphics2D graphics, Rectangle r, Transfer transfer, boolean hover) {
    Graphics2D g = (Graphics2D) graphics.create();
    try {
      g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
      Color base = CardThumbnails.color("Panel.background", Color.DARK_GRAY);
      Color fg = CardThumbnails.color("Label.foreground", Color.LIGHT_GRAY);
      // An opaque disc: it stays readable over a white picture as over a selected row
      g.setColor(hover ? CardThumbnails.blend(base, fg, 0.25) : base);
      g.fill(new Ellipse2D.Double(r.x, r.y, r.width, r.height));

      float stroke = Math.max(1.5f, r.width / 10f);
      double inset = stroke / 2.0 + r.width / 28.0;
      Rectangle2D ring =
          new Rectangle2D.Double(
              r.x + inset, r.y + inset, r.width - 2 * inset, r.height - 2 * inset);
      paintRing(g, ring, stroke, transfer, CardThumbnails.blend(base, fg, 0.3), fg);
      g.setColor(fg);
      paintSign(g, r, transfer.state());
    } finally {
      g.dispose();
    }
  }

  private static void paintRing(
      Graphics2D g, Rectangle2D ring, float stroke, Transfer transfer, Color track, Color fg) {
    g.setColor(track);
    if (transfer.state() == Transfer.State.QUEUED) {
      float dash = (float) (Math.PI * ring.getWidth() / 24);
      g.setStroke(
          new BasicStroke(
              stroke, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 1f, new float[] {dash}, 0f));
    } else {
      g.setStroke(new BasicStroke(stroke));
    }
    g.draw(new Ellipse2D.Double(ring.getX(), ring.getY(), ring.getWidth(), ring.getHeight()));

    if (transfer.state() == Transfer.State.MISSING) {
      g.setColor(MISSING_COLOR);
      g.draw(new Ellipse2D.Double(ring.getX(), ring.getY(), ring.getWidth(), ring.getHeight()));
      return;
    }
    boolean running = transfer.state() == Transfer.State.RUNNING;
    double start = 90;
    double extent = -360 * transfer.fraction();
    if (running && !transfer.isMeasured()) {
      // The number of images is unknown: a quarter that moves on with each image
      start = 90 - 30.0 * transfer.done();
      extent = -90;
    }
    if (extent != 0) {
      g.setColor(
          running
              ? CardThumbnails.color("Component.accentColor", new Color(0x3d8bfd))
              : CardThumbnails.blend(track, fg, 0.45));
      g.setStroke(new BasicStroke(stroke, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
      g.draw(
          new Arc2D.Double(
              ring.getX(),
              ring.getY(),
              ring.getWidth(),
              ring.getHeight(),
              start,
              extent,
              Arc2D.OPEN));
    }
  }

  private static void paintSign(Graphics2D g, Rectangle r, Transfer.State state) {
    double cx = r.getCenterX();
    double cy = r.getCenterY();
    double u = r.width / 28.0; // drawn for a button of 28
    switch (state) {
      case RUNNING, QUEUED -> {
        g.fill(new Rectangle2D.Double(cx - 4 * u, cy - 5 * u, 3 * u, 10 * u));
        g.fill(new Rectangle2D.Double(cx + u, cy - 5 * u, 3 * u, 10 * u));
      }
      case PAUSED -> g.fill(polygon(cx, cy, u, -3, -5.5, 6, 0, -3, 5.5));
      case IDLE -> {
        g.fill(new Rectangle2D.Double(cx - 1.25 * u, cy - 6 * u, 2.5 * u, 6 * u));
        g.fill(polygon(cx, cy, u, -5, -0.5, 5, -0.5, 0, 5.5));
      }
      case MISSING -> {
        g.setStroke(
            new BasicStroke((float) (2.2 * u), BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
        g.draw(new Arc2D.Double(cx - 5 * u, cy - 5 * u, 10 * u, 10 * u, 50, 280, Arc2D.OPEN));
        g.fill(polygon(cx, cy, u, 6.6, -6.4, 6.6, 0, 0.4, -1.4));
      }
    }
  }

  private static Path2D polygon(double cx, double cy, double unit, double... xy) {
    Path2D path = new Path2D.Double();
    path.moveTo(cx + xy[0] * unit, cy + xy[1] * unit);
    for (int i = 2; i < xy.length; i += 2) {
      path.lineTo(cx + xy[i] * unit, cy + xy[i + 1] * unit);
    }
    path.closePath();
    return path;
  }

  /** What a click does, for the tooltips. */
  static String action(Transfer.State state) {
    return Messages.getString(
        switch (state) {
          case IDLE -> "StudyContentTool.download";
          case QUEUED, RUNNING -> "LoadSeries.stop";
          case PAUSED -> "LoadSeries.resume";
          case MISSING -> "DicomExplorer.transfer_retry";
        });
  }

  /** "Downloading · 45 / 126 · Stop downloading". */
  static String tooltip(Transfer transfer) {
    String images =
        transfer.isMeasured() && transfer.done() > 0
            ? transfer.done() + " / " + transfer.total()
            : "";
    return UiOrientation.join(
        " · ", List.of(label(transfer.state()), images, action(transfer.state())));
  }

  static String label(Transfer.State state) {
    return Messages.getString(
        switch (state) {
          case IDLE -> "DicomExplorer.state_pending";
          case QUEUED -> "DicomExplorer.transfer_queued";
          case RUNNING -> "DicomExplorer.state_downloading";
          case PAUSED -> "DicomExplorer.transfer_paused";
          case MISSING -> "DicomExplorer.transfer_missing";
        });
  }

  /** The button as the icon of a real one. */
  record ButtonIcon(Transfer transfer, int side) implements Icon {
    @Override
    public void paintIcon(Component c, Graphics g, int x, int y) {
      paint((Graphics2D) g, new Rectangle(x, y, side, side), transfer, false);
    }

    @Override
    public int getIconWidth() {
      return side;
    }

    @Override
    public int getIconHeight() {
      return side;
    }
  }
}
