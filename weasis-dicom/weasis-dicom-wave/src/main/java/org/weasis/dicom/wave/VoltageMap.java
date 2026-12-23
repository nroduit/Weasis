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

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JComponent;

/**
 * The scalp potentials at one instant as a map of the head seen from above, nose up: the values of
 * the electrodes against their average, interpolated between the electrodes of a 10-20 template
 * (see {@link ElectrodeLayout}) and colored from blue (negative) through white to red (positive).
 * The interpolation weighs each electrode by the inverse cube of its distance on the sphere: a
 * picture of where the potential sits, not a measurement between the electrodes.
 */
public class VoltageMap extends JComponent {

  private static final int GRID = 72;
  private static final double HEAD_RADIUS = 1.0;
  private static final Color NEGATIVE = new Color(30, 80, 200);
  private static final Color POSITIVE = new Color(210, 40, 40);

  private final List<double[]> sphere = new ArrayList<>();
  private final List<double[]> map = new ArrayList<>();
  private final List<String> names = new ArrayList<>();
  private double[] values = new double[0];
  private double scale;
  private String caption = "";
  private BufferedImage image;

  public VoltageMap() {
    setPreferredSize(new Dimension(190, 230));
    setOpaque(true);
  }

  /**
   * Sets the electrodes of the map; those without a position on the template, or below the equator
   * (mastoids, earlobes), must be left out by the caller with {@link #hasPosition}.
   */
  public void setElectrodes(List<String> electrodes) {
    sphere.clear();
    map.clear();
    names.clear();
    for (String name : electrodes) {
      sphere.add(ElectrodeLayout.onSphere(name));
      map.add(ElectrodeLayout.onMap(name));
      names.add(name);
    }
    values = new double[names.size()];
    image = null;
    repaint();
  }

  /** Whether an electrode can be placed on the map: on the template, not below the equator. */
  public static boolean hasPosition(String electrode) {
    double[] p = ElectrodeLayout.onMap(electrode);
    return p != null && Math.hypot(p[0], p[1]) <= HEAD_RADIUS + 1e-9;
  }

  /**
   * Shows the potentials of the electrodes, in the order of {@link #setElectrodes}, as given: the
   * caller references them (to their average).
   *
   * @param caption the text under the map, e.g. the time
   */
  public void setValues(double[] microvolts, String caption) {
    this.values = microvolts.length == names.size() ? microvolts.clone() : new double[names.size()];
    this.caption = caption == null ? "" : caption;
    double max = 0;
    for (double v : values) {
      max = Math.max(max, Math.abs(v));
    }
    this.scale = WaveView.niceCeil(max);
    this.image = null;
    repaint();
  }

  /** The potential interpolated at a point of the unit sphere. */
  static double interpolate(double[] point, List<double[]> electrodes, double[] values) {
    double sum = 0;
    double weights = 0;
    for (int i = 0; i < electrodes.size(); i++) {
      double[] e = electrodes.get(i);
      double dx = point[0] - e[0];
      double dy = point[1] - e[1];
      double dz = point[2] - e[2];
      double d2 = dx * dx + dy * dy + dz * dz;
      if (d2 < 1e-9) {
        return values[i];
      }
      double w = 1 / (d2 * Math.sqrt(d2));
      sum += w * values[i];
      weights += w;
    }
    return weights == 0 ? 0 : sum / weights;
  }

  /** The point of the sphere shown at a position of the map (radius = angle from Cz / 90°). */
  static double[] toSphere(double x, double y) {
    double radius = Math.hypot(x, y);
    double polar = Math.toRadians(radius * 90);
    if (radius < 1e-12) {
      return new double[] {0, 0, 1};
    }
    double sin = Math.sin(polar);
    return new double[] {sin * x / radius, sin * y / radius, Math.cos(polar)};
  }

  /** Blue for {@code -1}, white for 0, red for 1. */
  static Color color(double normalized) {
    double t = Math.max(-1, Math.min(1, normalized));
    Color end = t < 0 ? NEGATIVE : POSITIVE;
    double a = Math.abs(t);
    return new Color(
        (int) Math.round(255 + (end.getRed() - 255) * a),
        (int) Math.round(255 + (end.getGreen() - 255) * a),
        (int) Math.round(255 + (end.getBlue() - 255) * a));
  }

  private BufferedImage render() {
    BufferedImage img = new BufferedImage(GRID, GRID, BufferedImage.TYPE_INT_ARGB);
    if (sphere.isEmpty() || scale <= 0) {
      return img;
    }
    for (int j = 0; j < GRID; j++) {
      for (int i = 0; i < GRID; i++) {
        double x = (i + 0.5) / GRID * 2 - 1;
        double y = 1 - (j + 0.5) / GRID * 2;
        if (Math.hypot(x, y) <= HEAD_RADIUS) {
          double v = interpolate(toSphere(x, y), sphere, values);
          img.setRGB(i, j, color(v / scale).getRGB());
        }
      }
    }
    return img;
  }

  @Override
  protected void paintComponent(Graphics g) {
    Graphics2D g2 = (Graphics2D) g.create();
    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g2.setRenderingHint(
        RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
    g2.setColor(Color.WHITE);
    g2.fillRect(0, 0, getWidth(), getHeight());
    Font font = getFont().deriveFont(10f);
    g2.setFont(font);
    FontMetrics metrics = g2.getFontMetrics();
    int textHeight = 2 * metrics.getHeight() + 4;
    int size = Math.max(40, Math.min(getWidth() - 16, getHeight() - textHeight - 22));
    int x0 = (getWidth() - size) / 2;
    int y0 = 16;
    if (image == null) {
      image = render();
    }
    Ellipse2D head = new Ellipse2D.Double(x0, y0, size, size);
    g2.setClip(head);
    g2.drawImage(image, x0, y0, size, size, null);
    g2.setClip(null);
    g2.setColor(Color.DARK_GRAY);
    g2.setStroke(new BasicStroke(1.2f));
    g2.draw(head);
    Path2D nose = new Path2D.Double();
    nose.moveTo(x0 + size / 2.0 - 7, y0 + 1.5);
    nose.lineTo(x0 + size / 2.0, y0 - 9.0);
    nose.lineTo(x0 + size / 2.0 + 7, y0 + 1.5);
    g2.draw(nose);
    for (double[] p : map) {
      double px = x0 + (p[0] + 1) / 2 * size;
      double py = y0 + (1 - p[1]) / 2 * size;
      g2.fill(new Ellipse2D.Double(px - 1.5, py - 1.5, 3, 3));
    }
    String range =
        scale <= 0 ? "" : "\u00b1" + WaveFormats.VALUE.format(scale) + " \u00b5V"; // NON-NLS
    int y = y0 + size + metrics.getAscent() + 6;
    g2.drawString(caption, (getWidth() - metrics.stringWidth(caption)) / 2, y);
    g2.drawString(range, (getWidth() - metrics.stringWidth(range)) / 2, y + metrics.getHeight());
    g2.dispose();
  }
}
