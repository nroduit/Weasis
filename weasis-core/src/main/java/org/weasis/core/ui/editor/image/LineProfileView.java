/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.editor.image;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.util.List;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.SwingConstants;
import javax.swing.UIManager;
import org.weasis.core.Messages;
import org.weasis.core.api.gui.util.ActionW;
import org.weasis.core.api.gui.util.DecFormatter;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.image.measure.MeasurementsAdapter;
import org.weasis.core.api.image.util.MeasurableLayer;
import org.weasis.core.api.image.util.Unit;
import org.weasis.core.api.util.FontItem;
import org.weasis.core.ui.editor.SeriesViewer;
import org.weasis.core.ui.editor.SeriesViewerEvent;
import org.weasis.core.ui.editor.SeriesViewerEvent.EVENT;
import org.weasis.core.ui.model.graphic.Graphic;
import org.weasis.core.ui.model.graphic.GraphicSelectionListener;
import org.weasis.core.ui.model.graphic.imp.line.LineGraphic;
import org.weasis.core.ui.model.utils.bean.MeasureItem;
import org.weasis.opencv.data.PlanarImage;

/**
 * The values of the image along the selected line measurement, as a cell of a layout: it follows
 * the selected view, the line the user selects or moves, and the image shown under it.
 */
public class LineProfileView extends JComponent
    implements LayoutComponent, GraphicSelectionListener {

  /** The id of this component among the {@link LayoutComponents}. */
  public static final String COMPONENT_ID = "line-profile"; // NON-NLS

  private final SeriesViewer<?> viewer;
  private final JLabel hint =
      new JLabel(Messages.getString("LineProfileView.hint"), SwingConstants.CENTER);
  private final Chart chart = new Chart();

  private ViewCanvas<?> view2DPane;
  private LineGraphic line;
  private MeasurableLayer layer;

  public LineProfileView(SeriesViewer<?> viewer) {
    this.viewer = viewer;
    setLayout(new BorderLayout());
    hint.setBorder(GuiUtils.getEmptyBorder(10));
    add(hint, BorderLayout.CENTER);
    setPreferredSize(GuiUtils.getDimension(400, 300));
    setMinimumSize(GuiUtils.getDimension(150, 50));
  }

  @Override
  public void changingViewContentEvent(SeriesViewerEvent event) {
    EVENT type = event.getEventType();
    if (event.getSeriesViewer() != viewer) {
      return;
    }
    if (EVENT.SELECT.equals(type) || EVENT.LAYOUT.equals(type)) {
      ViewCanvas<?> selected =
          viewer instanceof ImageViewerPlugin<?> plugin ? plugin.getSelectedViewCanvas() : null;
      if (selected != view2DPane) {
        view2DPane = selected;
        line = null;
        if (selected != null
            && selected.getGraphicManager().getSelectedGraphics().size() == 1
            && selected.getGraphicManager().getSelectedGraphics().getFirst()
                instanceof LineGraphic one) {
          line = one;
        }
        layer = selected == null ? null : selected.getMeasurableLayer();
      } else if (line != null
          && (selected == null || !selected.getGraphicManager().getAllGraphics().contains(line))) {
        line = null; // the view went to another image
      }
      update();
    }
  }

  @Override
  public void handle(List<Graphic> selectedGraphicList, MeasurableLayer layer) {
    LineGraphic selected =
        selectedGraphicList != null
                && selectedGraphicList.size() == 1
                && selectedGraphicList.getFirst() instanceof LineGraphic one
            ? one
            : null;
    this.line = selected;
    if (layer != null) {
      this.layer = layer;
    }
    update();
  }

  @Override
  public void updateMeasuredItems(List<MeasureItem> measureList) {
    if (line != null) {
      update(); // the line moved
    }
  }

  /** The selected line, else the last line drawn on the image the selected view shows. */
  private LineGraphic lineToPlot() {
    if (line != null || view2DPane == null) {
      return line;
    }
    List<Graphic> graphics = view2DPane.getGraphicManager().getAllGraphics();
    for (int i = graphics.size() - 1; i >= 0; i--) {
      if (graphics.get(i) instanceof LineGraphic one) {
        return one;
      }
    }
    return null;
  }

  private void update() {
    LineProfile profile = null;
    String unit = null;
    double length = 0;
    String lengthUnit = null;
    LineGraphic plotted = lineToPlot();
    if (view2DPane != null && view2DPane.getMeasurableLayer() != null) {
      layer = view2DPane.getMeasurableLayer();
    }
    if (plotted != null
        && layer != null
        && plotted.getStartPoint() != null
        && plotted.getEndPoint() != null) {
      PlanarImage image = layer.getSourceRenderedImage();
      Point offset = layer.getOffset();
      Point2D a = plotted.getStartPoint();
      Point2D b = plotted.getEndPoint();
      if (offset != null) {
        a = new Point2D.Double(a.getX() + offset.x, a.getY() + offset.y);
        b = new Point2D.Double(b.getX() + offset.x, b.getY() + offset.y);
      }
      MeasurableLayer values = layer;
      profile = LineProfile.sample(image, a, b, values::pixelToRealValue);
      unit = layer.getPixelValueUnit();
      Unit display =
          view2DPane != null
                  && view2DPane.getActionValue(ActionW.SPATIAL_UNIT.cmd()) instanceof Unit chosen
              ? chosen
              : null;
      MeasurementsAdapter adapter = layer.getMeasurementAdapter(display);
      if (adapter != null) {
        length = a.distance(b) * adapter.calibrationRatio();
        lengthUnit = adapter.unit();
      }
    }
    boolean shown = profile != null && profile.hasValues();
    chart.set(shown ? profile : null, unit, length, lengthUnit);
    JComponent wanted = shown ? chart : hint;
    if (wanted.getParent() != this) {
      removeAll();
      add(wanted, BorderLayout.CENTER);
      revalidate();
    }
    repaint();
  }

  /** The plot: the values over the length of the line, with the ends of both axes. */
  private static final class Chart extends JComponent {
    private transient LineProfile profile;
    private String unit;
    private double length;
    private String lengthUnit;

    Chart() {
      GuiUtils.fixOrientation(this); // a chart with a value axis never mirrors
    }

    void set(LineProfile profile, String unit, double length, String lengthUnit) {
      this.profile = profile;
      this.unit = unit;
      this.length = length;
      this.lengthUnit = lengthUnit;
    }

    @Override
    protected void paintComponent(Graphics g) {
      if (profile == null) {
        return;
      }
      Graphics2D g2 = (Graphics2D) g.create();
      try {
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setFont(FontItem.SMALL.getFont());
        FontMetrics metrics = g2.getFontMetrics();
        String top = label(profile.max(), unit);
        String bottom = label(profile.min(), unit);
        String end = lengthUnit == null ? "" : DecFormatter.oneDecimal(length) + " " + lengthUnit;
        int pad = GuiUtils.getScaleLength(8);
        int left = pad + Math.max(metrics.stringWidth(top), metrics.stringWidth(bottom)) + pad;
        int below = metrics.getHeight() + pad;
        int width = getWidth() - left - pad;
        int height = getHeight() - below - pad;
        if (width < 10 || height < 10) {
          return;
        }
        Color text = UIManager.getColor("Label.foreground"); // NON-NLS
        Color axis = UIManager.getColor("Separator.foreground"); // NON-NLS
        g2.setColor(axis == null ? Color.GRAY : axis);
        g2.drawLine(left, pad, left, pad + height);
        g2.drawLine(left, pad + height, left + width, pad + height);
        g2.setColor(text == null ? Color.LIGHT_GRAY : text);
        g2.drawString(top, pad, pad + metrics.getAscent());
        g2.drawString(bottom, pad, pad + height);
        g2.drawString("0", left, pad + height + metrics.getAscent() + 2);
        g2.drawString(
            end, left + width - metrics.stringWidth(end), pad + height + metrics.getAscent() + 2);

        double[] values = profile.values();
        double range = profile.max() - profile.min();
        Path2D path = new Path2D.Double();
        boolean pen = false;
        for (int i = 0; i < values.length; i++) {
          if (Double.isNaN(values[i])) {
            pen = false; // outside the image: the curve breaks
            continue;
          }
          double x = left + (values.length == 1 ? 0 : i * (double) width / (values.length - 1));
          double ratio = range <= 0 ? 0.5 : (values[i] - profile.min()) / range;
          double y = pad + height - ratio * height;
          if (pen) {
            path.lineTo(x, y);
          } else {
            path.moveTo(x, y);
            pen = true;
          }
        }
        Color curve = UIManager.getColor("Component.accentColor"); // NON-NLS
        g2.setColor(curve == null ? Color.ORANGE : curve);
        g2.setStroke(new BasicStroke(GuiUtils.getScaleLength(1.5f)));
        g2.draw(path);
      } finally {
        g2.dispose();
      }
    }

    private static String label(double value, String unit) {
      String number = DecFormatter.allNumber(value);
      return unit == null || unit.isBlank() ? number : number + " " + unit;
    }
  }
}
