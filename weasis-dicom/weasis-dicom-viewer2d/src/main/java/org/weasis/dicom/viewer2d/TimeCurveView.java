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

import com.formdev.flatlaf.util.SystemFileChooser;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.Stroke;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.UIManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.gui.util.DecFormatter;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.image.util.MeasurableLayer;
import org.weasis.core.api.service.WProperties;
import org.weasis.core.api.util.FontItem;
import org.weasis.core.ui.editor.SeriesViewer;
import org.weasis.core.ui.editor.SeriesViewerEvent;
import org.weasis.core.ui.editor.SeriesViewerEvent.EVENT;
import org.weasis.core.ui.editor.image.ImageViewerPlugin;
import org.weasis.core.ui.editor.image.LayoutComponent;
import org.weasis.core.ui.editor.image.LayoutComponents;
import org.weasis.core.ui.editor.image.ViewCanvas;
import org.weasis.core.ui.model.graphic.Graphic;
import org.weasis.core.ui.model.graphic.GraphicArea;
import org.weasis.core.ui.model.graphic.GraphicSelectionListener;
import org.weasis.core.ui.model.utils.bean.MeasureItem;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.TimeAxis;
import org.weasis.dicom.codec.TimeCurve;
import org.weasis.dicom.explorer.DicomViewerPlugin;

/**
 * The values of the regions of the selected view over the phases of its series, as a cell of a
 * layout: one line per region, the phases at their real times, a marker at the phase on screen. The
 * regions are measured off the event thread, again when one of them moves or the view goes to
 * another slice; a change of phase only moves the marker.
 */
public class TimeCurveView extends JComponent implements LayoutComponent, GraphicSelectionListener {

  private static final Logger LOGGER = LoggerFactory.getLogger(TimeCurveView.class);

  /** The id of this component among the {@link LayoutComponents}. */
  public static final String COMPONENT_ID = "time-curve"; // NON-NLS

  /** The regions plotted when none is selected: the first ones drawn on the image. */
  static final int MAX_CURVES = 6;

  private static final String P_LAST_DIR = "time.curve.last.dir";

  private static final Color[] PALETTE = {
    new Color(0xF2A541), new Color(0x4FA3E3), new Color(0x7BC96F),
    new Color(0xE36F8A), new Color(0xB08BE0), new Color(0x4FC6C0)
  };

  private final SeriesViewer<?> viewer;
  private final JLabel hint =
      new JLabel(Messages.getString("TimeCurveView.hint"), SwingConstants.CENTER);
  private final Chart chart = new Chart();
  private final JPanel content = new JPanel(new BorderLayout());
  private final javax.swing.table.DefaultTableModel valueModel =
      new javax.swing.table.DefaultTableModel(
          new String[] {
            Messages.getString("TimeCurveView.col_region"),
            Messages.getString("TimeCurveView.col_baseline"),
            Messages.getString("TimeCurveView.col_peak"),
            Messages.getString("InfoValue.phase"),
            Messages.getString("TimeCurveView.col_time_to_peak"),
            Messages.getString("TimeCurveView.col_enhancement"),
            Messages.getString("TimeCurveView.col_wash_in"),
            Messages.getString("TimeCurveView.col_wash_out"),
            Messages.getString("TimeCurveView.col_shape")
          },
          0) {
        @Override
        public boolean isCellEditable(int row, int column) {
          return false;
        }
      };
  private final JTable values = new JTable(valueModel);
  private final JScrollPane valuesPane = new JScrollPane(values);
  private final JCheckBox relative = new JCheckBox(Messages.getString("TimeCurveView.relative"));
  private final JSpinner baseline = new JSpinner(new SpinnerNumberModel(1, 1, 1, 1));
  private final JButton export = new JButton(Messages.getString("TimeCurveView.export"));
  private final Timer delay;
  private final AtomicInteger generation = new AtomicInteger();

  private ViewCanvas<?> view2DPane;
  private List<GraphicArea> selected = List.of();
  private transient List<TimeCurve> curves = List.of();
  private String measured;
  private boolean settingBaseline;

  public TimeCurveView(SeriesViewer<?> viewer) {
    this.viewer = viewer;
    setLayout(new BorderLayout());
    hint.setBorder(GuiUtils.getEmptyBorder(10));
    add(hint, BorderLayout.CENTER);
    setPreferredSize(GuiUtils.getDimension(400, 300));
    setMinimumSize(GuiUtils.getDimension(150, 50));

    JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEADING, GuiUtils.getScaleLength(6), 2));
    controls.add(relative);
    controls.add(new JLabel(Messages.getString("TimeCurveView.baseline")));
    controls.add(baseline);
    controls.add(export);
    values.setFont(FontItem.SMALL.getFont());
    values.getTableHeader().setFont(FontItem.SMALL.getFont());
    values.getTableHeader().setReorderingAllowed(false);
    values.setRowSelectionAllowed(false);
    values.setFocusable(false);
    values.setFillsViewportHeight(true);
    values.setToolTipText(Messages.getString("TimeCurveView.values_tip"));
    // the name of a region has the color of its curve, the numbers are aligned on the right
    values.setDefaultRenderer(
        Object.class,
        new javax.swing.table.DefaultTableCellRenderer() {
          @Override
          public java.awt.Component getTableCellRendererComponent(
              JTable table, Object value, boolean selected, boolean focus, int row, int column) {
            super.getTableCellRendererComponent(table, value, false, false, row, column);
            setHorizontalAlignment(
                column == 0 || column == 8 ? SwingConstants.LEADING : SwingConstants.TRAILING);
            setForeground(column == 0 ? PALETTE[row % PALETTE.length] : table.getForeground());
            return this;
          }
        });
    valuesPane.setBorder(GuiUtils.getEmptyBorder(2, 8, 2, 8));
    JPanel south = new JPanel(new BorderLayout());
    south.add(valuesPane, BorderLayout.CENTER);
    south.add(controls, BorderLayout.SOUTH);
    content.add(chart, BorderLayout.CENTER);
    content.add(south, BorderLayout.SOUTH);

    relative.addActionListener(e -> showCurves());
    baseline.addChangeListener(
        e -> {
          if (!settingBaseline) {
            int phases = (Integer) baseline.getValue();
            curves = curves.stream().map(c -> c.withBaseline(phases)).toList();
            showCurves();
          }
        });
    export.addActionListener(e -> exportCsv());
    delay = new Timer(150, e -> measure());
    delay.setRepeats(false);
    MouseAdapter toPhase =
        new MouseAdapter() {
          @Override
          public void mousePressed(MouseEvent e) {
            goTo(e);
          }

          @Override
          public void mouseDragged(MouseEvent e) {
            goTo(e);
          }
        };
    chart.addMouseListener(toPhase);
    chart.addMouseMotionListener(toPhase);
  }

  /** Declares the curve over time as a component of the layouts of the DICOM viewers. */
  public static void registerAsLayoutComponent() {
    LayoutComponents.register(
        new LayoutComponents.Kind(
            COMPONENT_ID,
            TimeCurveView.class.getName(),
            () -> Messages.getString("TimeCurveView.component"),
            null,
            TimeCurveView::new,
            DicomViewerPlugin.class::isInstance));
  }

  /** The id of the grid that shows the views of a grid with the curve in a column beside them. */
  static String gridWithCurve(String current) {
    java.util.regex.Matcher m =
        current == null
            ? null
            : java.util.regex.Pattern.compile("(\\d{1,2})x(\\d{1,2})").matcher(current);
    if (m == null || !m.matches()) {
      return "1x2+" + COMPONENT_ID + "@2"; // NON-NLS
    }
    int rows = Integer.parseInt(m.group(1));
    int cols = Integer.parseInt(m.group(2)) + 1;
    String merged = rows == 1 ? "" : "_m1." + cols + "-" + rows + "x1"; // NON-NLS
    return rows + "x" + cols + merged + "+" + COMPONENT_ID + "@" + cols; // NON-NLS
  }

  /**
   * Shows the curve beside the views of a viewer: its grid takes one more column, which holds the
   * curve. Nothing changes when the grid shows the curve already.
   */
  public static void open(ImageViewerPlugin<DicomImageElement> container) {
    if (container == null) {
      return;
    }
    String current = container.getLayoutModel().getId();
    if (current != null && current.contains("+" + COMPONENT_ID + "@")) {
      return;
    }
    container
        .findLayout(gridWithCurve(current))
        .ifPresent(
            layout ->
                EventManager.getInstance()
                    .getAction(org.weasis.core.api.gui.util.ActionW.LAYOUT)
                    .ifPresent(a -> a.setSelectedItem(layout)));
  }

  @Override
  public void disposeComponent() {
    delay.stop();
    generation.incrementAndGet();
  }

  @Override
  public void changingViewContentEvent(SeriesViewerEvent event) {
    EVENT type = event.getEventType();
    if (event.getSeriesViewer() != viewer
        || !(EVENT.SELECT.equals(type) || EVENT.LAYOUT.equals(type))) {
      return;
    }
    ViewCanvas<?> now =
        viewer instanceof ImageViewerPlugin<?> plugin ? plugin.getSelectedViewCanvas() : null;
    if (now != view2DPane) {
      view2DPane = now;
      selected = now == null ? List.of() : areas(now.getGraphicManager().getSelectedGraphics());
    }
    refresh();
  }

  @Override
  public void handle(List<Graphic> selectedGraphicList, MeasurableLayer layer) {
    selected = selectedGraphicList == null ? List.of() : areas(selectedGraphicList);
    refresh();
  }

  @Override
  public void updateMeasuredItems(List<MeasureItem> measureList) {
    refresh(); // a region moved
  }

  private static List<GraphicArea> areas(List<? extends Graphic> graphics) {
    List<GraphicArea> list = new ArrayList<>();
    for (Graphic graphic : graphics) {
      if (graphic instanceof GraphicArea area && graphic.getShape() != null) {
        list.add(area);
      }
    }
    return list;
  }

  /** The selected regions, else the first regions drawn on the image the selected view shows. */
  private List<GraphicArea> regionsToPlot() {
    if (view2DPane == null) {
      return List.of();
    }
    List<Graphic> shown = view2DPane.getGraphicManager().getAllGraphics();
    List<GraphicArea> regions = selected.stream().filter(shown::contains).toList();
    if (regions.isEmpty()) {
      regions = areas(shown);
    }
    return regions.size() > MAX_CURVES ? regions.subList(0, MAX_CURVES) : regions;
  }

  @SuppressWarnings("unchecked")
  private TimeAxis axis() {
    return view2DPane != null && view2DPane.getImage() instanceof DicomImageElement
        ? TimeCurveSampler.axisOf(((ViewCanvas<DicomImageElement>) view2DPane).getSeries())
        : null;
  }

  /** What the curves depend on: the axis, the slice and the outline of each region. */
  private static String signature(TimeAxis axis, int slice, List<GraphicArea> regions) {
    StringBuilder text = new StringBuilder();
    text.append(System.identityHashCode(axis)).append('/').append(slice);
    double[] c = new double[6];
    for (GraphicArea region : regions) {
      long hash = 17;
      Shape shape = region.getShape();
      for (PathIterator it = shape.getPathIterator(null); !it.isDone(); it.next()) {
        int kind = it.currentSegment(c);
        hash = hash * 31 + kind;
        for (double v : c) {
          hash = hash * 31 + Double.doubleToLongBits(v);
        }
      }
      text.append('/').append(region.getUuid()).append(':').append(hash);
    }
    return text.toString();
  }

  private void refresh() {
    TimeAxis axis = axis();
    List<GraphicArea> regions = regionsToPlot();
    if (axis == null || regions.isEmpty()) {
      delay.stop();
      generation.incrementAndGet();
      measured = null;
      curves = List.of();
      showCurves();
      return;
    }
    int slice = TimeCurveSampler.sliceOf(axis, (DicomImageElement) view2DPane.getImage());
    if (signature(axis, slice, regions).equals(measured)) {
      chart.setPhase(currentPhase(axis));
      chart.repaint();
    } else {
      delay.restart();
    }
  }

  private int currentPhase(TimeAxis axis) {
    int phase = EventManager.phaseOf(view2DPane);
    return phase > 0 || view2DPane == null
        ? phase
        : axis.phaseOf((DicomImageElement) view2DPane.getImage());
  }

  /** Measures the regions in every phase on another thread; the latest request wins. */
  private void measure() {
    TimeAxis axis = axis();
    List<GraphicArea> regions = regionsToPlot();
    if (axis == null || regions.isEmpty()) {
      return;
    }
    int slice = TimeCurveSampler.sliceOf(axis, (DicomImageElement) view2DPane.getImage());
    String wanted = signature(axis, slice, regions);
    int request = generation.incrementAndGet();
    // The outlines as they are now: the regions go on moving on the event thread
    List<GraphicArea> copies = new ArrayList<>();
    List<String> names = new ArrayList<>();
    for (GraphicArea region : regions) {
      if (region.copy() instanceof GraphicArea copy) {
        copies.add(copy);
        names.add(region.getUIName() + " " + (names.size() + 1));
      }
    }
    Integer chosen = measured == null ? null : (Integer) baseline.getValue();
    Thread.ofVirtual()
        .name("time-curve") // NON-NLS
        .start(
            () -> {
              List<TimeCurve> result = new ArrayList<>();
              for (int i = 0; i < copies.size(); i++) {
                TimeCurve curve =
                    TimeCurveSampler.sample(
                        axis,
                        slice,
                        copies.get(i),
                        names.get(i),
                        () -> generation.get() != request);
                if (curve == null) {
                  return;
                }
                result.add(curve);
              }
              SwingUtilities.invokeLater(
                  () -> {
                    if (generation.get() != request) {
                      return;
                    }
                    measured = wanted;
                    curves =
                        chosen == null
                            ? result
                            : result.stream().map(c -> c.withBaseline(chosen)).toList();
                    chart.setPhase(currentPhase(axis));
                    showCurves();
                  });
            });
  }

  private void showCurves() {
    boolean shown = !curves.isEmpty();
    if (shown) {
      TimeCurve first = curves.getFirst();
      settingBaseline = true;
      ((SpinnerNumberModel) baseline.getModel()).setMaximum(Math.max(1, first.size() - 1));
      baseline.setValue(Math.min(first.baselinePhases(), Math.max(1, first.size() - 1)));
      settingBaseline = false;
    }
    chart.set(curves, relative.isSelected());
    valueModel.setRowCount(0);
    for (TimeCurve curve : curves) {
      valueModel.addRow(row(curve));
    }
    int rows = Math.clamp(curves.size(), 1, MAX_CURVES);
    valuesPane.setPreferredSize(
        new java.awt.Dimension(
            10,
            values.getTableHeader().getPreferredSize().height
                + rows * values.getRowHeight()
                + GuiUtils.getScaleLength(6)));
    JComponent wanted = shown ? content : hint;
    if (wanted.getParent() != this) {
      removeAll();
      add(wanted, BorderLayout.CENTER);
    }
    revalidate();
    repaint();
  }

  /** The values read from a curve, as the cells of its row. */
  static Object[] row(TimeCurve curve) {
    TimeCurve.Derived d = curve.derived();
    if (d == null) {
      return new Object[] {curve.label(), "", "", "", "", "", "", "", ""};
    }
    String unit = curve.unit() == null || curve.unit().isBlank() ? "" : " " + curve.unit();
    String time = curve.timeUnit() == null ? "" : " " + curve.timeUnit();
    String shape =
        switch (d.shape()) {
          case PERSISTENT -> Messages.getString("TimeCurveView.shape_persistent");
          case PLATEAU -> Messages.getString("TimeCurveView.shape_plateau");
          case WASHOUT -> Messages.getString("TimeCurveView.shape_washout");
          case NONE -> "";
        };
    return new Object[] {
      curve.label(),
      DecFormatter.oneDecimal(d.baseline()) + unit,
      DecFormatter.oneDecimal(d.peak()) + unit,
      d.peakPhase(),
      DecFormatter.oneDecimal(d.timeToPeak()) + time,
      Double.isNaN(d.enhancement()) ? "–" : signed(d.enhancement()) + " %",
      signed(d.washIn()) + unit + (time.isEmpty() ? "" : "/" + curve.timeUnit()),
      Double.isNaN(d.washOut()) ? "–" : signed(d.washOut()) + " %",
      shape
    };
  }

  private static String signed(double value) {
    return (value > 0 ? "+" : "") + DecFormatter.oneDecimal(value);
  }

  private void goTo(MouseEvent e) {
    int phase = chart.phaseAt(e.getX());
    if (phase > 0
        && view2DPane instanceof View2d view
        && view.getTimeAxis() != null
        && phase != view.getPhase()) {
      EventManager.getInstance().setPhase(view, phase);
      chart.setPhase(phase);
      chart.repaint();
    }
  }

  private void exportCsv() {
    if (curves.isEmpty()) {
      return;
    }
    WProperties persistence = GuiUtils.getUICore().getLocalPersistence();
    SystemFileChooser chooser = new SystemFileChooser(persistence.getProperty(P_LAST_DIR, ""));
    chooser.setFileSelectionMode(SystemFileChooser.FILES_ONLY);
    chooser.addChoosableFileFilter(
        new SystemFileChooser.FileNameExtensionFilter("CSV", "csv")); // NON-NLS
    chooser.setSelectedFile(new File("time-curve.csv")); // NON-NLS
    if (chooser.showSaveDialog(this) != SystemFileChooser.APPROVE_OPTION
        || chooser.getSelectedFile() == null) {
      return;
    }
    File file = chooser.getSelectedFile();
    Path path = Path.of(file.getName().endsWith(".csv") ? file.getPath() : file.getPath() + ".csv");
    try {
      Files.writeString(path, TimeCurve.toCsv(curves));
      if (path.getParent() != null) {
        persistence.setProperty(P_LAST_DIR, path.getParent().toString());
      }
    } catch (IOException ex) {
      LOGGER.error("Cannot write the curve to {}", path, ex);
    }
  }

  /** The curves measured, for the tests and the commands. */
  List<TimeCurve> curves() {
    return curves;
  }

  /** The plot: the mean of each region over the time axis, with the ends of both axes. */
  private static final class Chart extends JComponent {
    private transient List<TimeCurve> curves = List.of();
    private boolean relative;
    private int phase;
    private int left;
    private int plotWidth;

    Chart() {
      GuiUtils.fixOrientation(this); // a chart with a value axis never mirrors
      setToolTipText(Messages.getString("TimeCurveView.chart_tip"));
    }

    void set(List<TimeCurve> curves, boolean relative) {
      this.curves = curves;
      this.relative = relative;
    }

    void setPhase(int phase) {
      this.phase = phase;
    }

    /** The 1-based phase the nearest to that x of the chart, 0 when it shows no curve. */
    int phaseAt(int x) {
      if (curves.isEmpty() || plotWidth <= 0) {
        return 0;
      }
      double[] times = curves.getFirst().times();
      return TimeAxisBar.phaseAt(times, (x - left) / (double) plotWidth);
    }

    private double[] valuesOf(TimeCurve curve) {
      return relative ? curve.relative() : curve.mean();
    }

    private String unit() {
      return relative ? "%" : curves.getFirst().unit();
    }

    /** The time point under the pointer with the value of each curve there. */
    @Override
    public String getToolTipText(MouseEvent event) {
      int at = phaseAt(event.getX());
      if (at < 1) {
        return super.getToolTipText(event);
      }
      TimeCurve first = curves.getFirst();
      StringBuilder text = new StringBuilder("<html>"); // NON-NLS
      text.append(escape(timePoint(first, at)));
      for (TimeCurve curve : curves) {
        double[] v = valuesOf(curve);
        if (at <= v.length && !Double.isNaN(v[at - 1])) {
          text.append("<br>") // NON-NLS
              .append(escape(curve.label()))
              .append(": ") // NON-NLS
              .append(escape(label(v[at - 1], unit())));
        }
      }
      return text.append("</html>").toString(); // NON-NLS
    }

    private static String escape(String text) {
      return text.replace("&", "&amp;").replace("<", "&lt;"); // NON-NLS
    }

    /** "Time point 19 · 36.1 s", without the time when the axis has none. */
    private static String timePoint(TimeCurve curve, int phase) {
      String text = Messages.format("TimeCurveView.time_point", phase);
      if (curve.timeUnit() != null && phase <= curve.times().length) {
        text += " · " + DecFormatter.oneDecimal(curve.times()[phase - 1]) + " " + curve.timeUnit();
      }
      return text;
    }

    /** A step of 1, 2 or 5 times a power of ten that cuts the range in about that many parts. */
    static double niceStep(double range, int parts) {
      if (!(range > 0) || parts < 1) {
        return 1;
      }
      double raw = range / parts;
      double magnitude = Math.pow(10, Math.floor(Math.log10(raw)));
      double ratio = raw / magnitude;
      double nice = ratio <= 1 ? 1 : ratio <= 2 ? 2 : ratio <= 5 ? 5 : 10;
      return nice * magnitude;
    }

    private static String tick(double value, double step) {
      if (step >= 1) {
        return String.valueOf(Math.round(value));
      }
      int decimals = (int) Math.min(4, Math.ceil(-Math.log10(step)));
      return String.format("%." + decimals + "f", value); // NON-NLS
    }

    @Override
    protected void paintComponent(Graphics g) {
      if (curves.isEmpty()) {
        return;
      }
      Graphics2D g2 = (Graphics2D) g.create();
      try {
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setFont(FontItem.SMALL.getFont());
        FontMetrics metrics = g2.getFontMetrics();
        TimeCurve first = curves.getFirst();
        double[] times = first.times();
        if (times.length == 0) {
          return;
        }
        List<double[]> series = new ArrayList<>();
        double min = Double.MAX_VALUE;
        double max = -Double.MAX_VALUE;
        for (TimeCurve curve : curves) {
          double[] v = valuesOf(curve);
          series.add(v);
          for (double value : v) {
            if (!Double.isNaN(value)) {
              min = Math.min(min, value);
              max = Math.max(max, value);
            }
          }
        }
        if (min > max) {
          return;
        }
        // the deviation of a single region is drawn around its curve: it widens the scale
        double[] deviation = curves.size() == 1 && !relative ? first.stdDev() : null;
        if (deviation != null) {
          double[] mean = first.mean();
          for (int i = 0; i < mean.length && i < deviation.length; i++) {
            if (!Double.isNaN(mean[i]) && !Double.isNaN(deviation[i])) {
              min = Math.min(min, mean[i] - deviation[i]);
              max = Math.max(max, mean[i] + deviation[i]);
            }
          }
        }
        if (max - min < 1e-9) {
          min -= 0.5;
          max += 0.5;
        }
        // the value scale starts and ends on a graduation
        double step = niceStep(max - min, 5);
        min = Math.floor(min / step + 1e-9) * step;
        max = Math.ceil(max / step - 1e-9) * step;
        double range = max - min;

        int pad = GuiUtils.getScaleLength(8);
        int tickLength = GuiUtils.getScaleLength(4);
        int line = metrics.getHeight();
        int labels = 0;
        for (double value = min; value <= max + step / 2; value += step) {
          labels = Math.max(labels, metrics.stringWidth(tick(value, step)));
        }
        left = pad + labels + tickLength + 2;
        int top = pad + line + pad / 2; // the unit and the legend
        int below = tickLength + 2 * line + pad; // graduations and the title of the time axis
        plotWidth = getWidth() - left - pad;
        int height = getHeight() - top - below;
        if (plotWidth < 10 || height < 10) {
          return;
        }
        int bottom = top + height;
        Color text = UIManager.getColor("Label.foreground"); // NON-NLS
        text = text == null ? Color.LIGHT_GRAY : text;
        // the graduations are quieter than the titles, and still readable
        Color faint = new Color(text.getRed(), text.getGreen(), text.getBlue(), 190);
        Color grid = new Color(text.getRed(), text.getGreen(), text.getBlue(), 36);
        Color axisColor = UIManager.getColor("Separator.foreground"); // NON-NLS
        axisColor = axisColor == null ? Color.GRAY : axisColor;
        Stroke thin = new BasicStroke(1f);
        Stroke dashed =
            new BasicStroke(
                1f,
                BasicStroke.CAP_BUTT,
                BasicStroke.JOIN_MITER,
                10f,
                new float[] {GuiUtils.getScaleLength(4f), GuiUtils.getScaleLength(3f)},
                0f);

        // the baseline phases, as a band behind everything
        int basePhases = first.baselinePhases();
        g2.setColor(new Color(128, 128, 128, 40));
        double baseEnd = left + TimeAxisBar.position(times, basePhases - 1) * plotWidth;
        g2.fillRect(left, top, (int) Math.max(2, baseEnd - left), height);

        // the value axis: graduations, grid and unit
        g2.setStroke(thin);
        for (double value = min; value <= max + step / 2; value += step) {
          int y = (int) Math.round(bottom - (value - min) / range * height);
          g2.setColor(grid);
          g2.drawLine(left, y, left + plotWidth, y);
          g2.setColor(axisColor);
          g2.drawLine(left - tickLength, y, left, y);
          String number = tick(value, step);
          g2.setColor(faint);
          g2.drawString(
              number,
              left - tickLength - 2 - metrics.stringWidth(number),
              y + metrics.getAscent() / 2 - 1);
        }
        String unit = unit();
        int legendLeft = left;
        if (unit != null && !unit.isBlank()) {
          g2.setColor(text);
          g2.drawString(unit, pad, pad + metrics.getAscent());
          legendLeft = Math.max(left, pad + metrics.stringWidth(unit) + pad);
        }

        // the time axis: one small mark per time point, graduations on round times
        double t0 = times[0];
        double t1 = times[times.length - 1];
        g2.setColor(axisColor);
        for (int i = 0; i < times.length && times.length <= plotWidth / 3; i++) {
          int x = (int) Math.round(left + TimeAxisBar.position(times, i) * plotWidth);
          g2.drawLine(x, bottom, x, bottom + tickLength / 2);
        }
        if (t1 > t0) {
          double timeStep = niceStep(t1 - t0, Math.max(2, plotWidth / GuiUtils.getScaleLength(70)));
          int lastRight = Integer.MIN_VALUE;
          for (double t = Math.ceil(t0 / timeStep - 1e-9) * timeStep;
              t <= t1 + timeStep * 1e-6;
              t += timeStep) {
            int x = (int) Math.round(left + (t - t0) / (t1 - t0) * plotWidth);
            g2.setColor(grid);
            g2.drawLine(x, top, x, bottom);
            g2.setColor(axisColor);
            g2.drawLine(x, bottom, x, bottom + tickLength);
            String number = tick(Math.abs(t) < timeStep * 1e-6 ? 0 : t, timeStep);
            int w = metrics.stringWidth(number);
            int centered = x - w / 2;
            int textX = Math.clamp(centered, left - labels, getWidth() - w - 2);
            if (textX > lastRight + 4) {
              g2.setColor(faint);
              g2.drawString(number, textX, bottom + tickLength + metrics.getAscent());
              lastRight = textX + w;
            }
          }
        }
        String title =
            first.timeUnit() == null
                ? Messages.getString("InfoValue.phase")
                : Messages.format("TimeCurveView.axis_time", first.timeUnit());
        g2.setColor(text);
        g2.drawString(
            title,
            left + (plotWidth - metrics.stringWidth(title)) / 2,
            bottom + tickLength + line + metrics.getAscent());

        // the frame of the plot
        g2.setColor(axisColor);
        g2.drawLine(left, top, left, bottom);
        g2.drawLine(left, bottom, left + plotWidth, bottom);

        // the injection, when the series has time points before it
        if (t0 < 0 && t1 > 0) {
          int x = (int) Math.round(left + (0 - t0) / (t1 - t0) * plotWidth);
          g2.setStroke(dashed);
          g2.setColor(faint);
          g2.drawLine(x, top, x, bottom);
          g2.setStroke(thin);
          String injection = Messages.getString("TimeCurveView.injection");
          g2.drawString(injection, x + 3, bottom - 3);
        }

        // the standard deviation of a single region, as a band around its curve
        if (deviation != null) {
          double[] mean = first.mean();
          Path2D band = new Path2D.Double();
          boolean open = false;
          List<double[]> lower = new ArrayList<>();
          for (int i = 0; i < mean.length && i < times.length && i < deviation.length; i++) {
            if (Double.isNaN(mean[i]) || Double.isNaN(deviation[i])) {
              continue;
            }
            double x = left + TimeAxisBar.position(times, i) * plotWidth;
            double up = bottom - (mean[i] + deviation[i] - min) / range * height;
            double down = bottom - (mean[i] - deviation[i] - min) / range * height;
            if (open) {
              band.lineTo(x, up);
            } else {
              band.moveTo(x, up);
              open = true;
            }
            lower.add(new double[] {x, down});
          }
          if (open) {
            for (int i = lower.size() - 1; i >= 0; i--) {
              band.lineTo(lower.get(i)[0], lower.get(i)[1]);
            }
            band.closePath();
            Color c = PALETTE[0];
            g2.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), 45));
            g2.fill(band);
          }
        }

        // the curves, each with its baseline level and its peak
        double r = GuiUtils.getScaleLength(2.0f);
        for (int k = 0; k < series.size(); k++) {
          double[] v = series.get(k);
          Color color = PALETTE[k % PALETTE.length];
          TimeCurve.Derived derived = curves.get(k).derived();
          if (derived != null) {
            double level = relative ? 0 : derived.baseline();
            if (!Double.isNaN(level) && level >= min && level <= max) {
              int y = (int) Math.round(bottom - (level - min) / range * height);
              g2.setStroke(dashed);
              g2.setColor(new Color(color.getRed(), color.getGreen(), color.getBlue(), 140));
              g2.drawLine(left, y, left + plotWidth, y);
            }
          }
          Path2D path = new Path2D.Double();
          boolean pen = false;
          g2.setColor(color);
          for (int i = 0; i < v.length && i < times.length; i++) {
            if (Double.isNaN(v[i])) {
              pen = false; // a phase that could not be measured: the curve breaks
              continue;
            }
            double x = left + TimeAxisBar.position(times, i) * plotWidth;
            double y = bottom - (v[i] - min) / range * height;
            if (pen) {
              path.lineTo(x, y);
            } else {
              path.moveTo(x, y);
              pen = true;
            }
            if (v.length <= 80) {
              g2.fill(new Ellipse2D.Double(x - r, y - r, 2 * r, 2 * r));
            }
          }
          g2.setStroke(new BasicStroke(GuiUtils.getScaleLength(1.5f)));
          g2.draw(path);
          if (derived != null) {
            int i = derived.peakPhase() - 1;
            if (i >= 0 && i < v.length && i < times.length && !Double.isNaN(v[i])) {
              double x = left + TimeAxisBar.position(times, i) * plotWidth;
              double y = bottom - (v[i] - min) / range * height;
              double ring = 2.5 * r;
              g2.draw(new Ellipse2D.Double(x - ring, y - ring, 2 * ring, 2 * ring));
            }
          }
        }

        // the legend, on the line of the unit, from the right
        int legendX = left + plotWidth;
        int swatch = GuiUtils.getScaleLength(10);
        for (int k = curves.size() - 1; k >= 0; k--) {
          String name = curves.get(k).label();
          int w = swatch + 4 + metrics.stringWidth(name);
          if (legendX - w < legendLeft) {
            break;
          }
          legendX -= w;
          g2.setColor(PALETTE[k % PALETTE.length]);
          g2.setStroke(new BasicStroke(GuiUtils.getScaleLength(2f)));
          int y = pad + metrics.getAscent() / 2 + 1;
          g2.drawLine(legendX, y, legendX + swatch, y);
          g2.setColor(text);
          g2.drawString(name, legendX + swatch + 4, pad + metrics.getAscent());
          legendX -= pad;
        }

        // the time point of the view: a line, a dot on each curve and what they are worth
        if (phase >= 1 && phase <= times.length) {
          int x = (int) Math.round(left + TimeAxisBar.position(times, phase - 1) * plotWidth);
          g2.setColor(text);
          g2.setStroke(thin);
          g2.drawLine(x, top, x, bottom);
          List<String> lines = new ArrayList<>();
          List<Color> colors = new ArrayList<>();
          lines.add(timePoint(first, phase));
          colors.add(text);
          for (int k = 0; k < series.size(); k++) {
            double[] v = series.get(k);
            if (phase <= v.length && !Double.isNaN(v[phase - 1])) {
              double y = bottom - (v[phase - 1] - min) / range * height;
              double dot = 1.8 * r;
              g2.setColor(PALETTE[k % PALETTE.length]);
              g2.fill(new Ellipse2D.Double(x - dot, y - dot, 2 * dot, 2 * dot));
              g2.setColor(text);
              g2.draw(new Ellipse2D.Double(x - dot, y - dot, 2 * dot, 2 * dot));
              lines.add(label(v[phase - 1], unit));
              colors.add(PALETTE[k % PALETTE.length]);
            }
          }
          int boxWidth = 0;
          for (String l : lines) {
            boxWidth = Math.max(boxWidth, metrics.stringWidth(l));
          }
          boxWidth += 8;
          int boxHeight = lines.size() * line + 4;
          if (boxWidth < plotWidth && boxHeight < height) {
            int boxX = x + 6 + boxWidth <= left + plotWidth ? x + 6 : x - 6 - boxWidth;
            Color back = UIManager.getColor("Panel.background"); // NON-NLS
            back = back == null ? Color.DARK_GRAY : back;
            g2.setColor(new Color(back.getRed(), back.getGreen(), back.getBlue(), 215));
            g2.fillRoundRect(boxX, top + 2, boxWidth, boxHeight, 6, 6);
            g2.setColor(axisColor);
            g2.drawRoundRect(boxX, top + 2, boxWidth, boxHeight, 6, 6);
            for (int i = 0; i < lines.size(); i++) {
              g2.setColor(colors.get(i));
              g2.drawString(lines.get(i), boxX + 4, top + 4 + i * line + metrics.getAscent());
            }
          }
        }
      } finally {
        g2.dispose();
      }
    }

    private static String label(double value, String unit) {
      String number = DecFormatter.oneDecimal(value);
      return unit == null || unit.isBlank() ? number : number + " " + unit;
    }
  }
}
