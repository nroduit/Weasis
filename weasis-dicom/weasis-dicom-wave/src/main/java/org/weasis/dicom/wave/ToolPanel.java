/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.wave;

import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.util.SystemFileChooser;
import java.awt.Component;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.IntConsumer;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import javax.swing.ButtonGroup;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.SwingConstants;
import org.weasis.core.api.gui.util.DecFormatter;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.gui.util.WinUtil;
import org.weasis.core.api.gui.util.WrapFlowLayout;
import org.weasis.core.api.service.WProperties;
import org.weasis.core.api.util.Bundles;
import org.weasis.core.api.util.ResourceUtil;
import org.weasis.core.api.util.ResourceUtil.ActionIcon;

/** The display settings of the waveform view: paper, layout, lead sequence, filters, group. */
class ToolPanel extends JPanel {

  public enum Speed {
    AUTO(WaveLayoutManager.AUTO_SPEED, true, true),
    ONE(1.0, false, true),
    FIVE(5.0, false, true),
    TEN(10.0, false, true),
    TWELVE(12.5, true, false),
    FIFTEEN(15.0, false, true),
    TWENTY_FIVE(25.0, true, false),
    THIRTY(30.0, false, true),
    FIFTY(50.0, true, false),
    SIXTY(60.0, false, true),
    CENT(100.0, true, true);

    private final double value;
    private final boolean paper;
    private final boolean trace;

    Speed(double value, boolean paper, boolean trace) {
      this.value = value;
      this.paper = paper;
      this.trace = trace;
    }

    /** The speeds offered on ECG paper, or for traces (EEG pages at 30 mm/s, sleep at 10 mm/s). */
    public static Speed[] values(boolean traceLayout) {
      return java.util.Arrays.stream(values())
          .filter(s -> traceLayout ? s.trace : s.paper)
          .toArray(Speed[]::new);
    }

    public double getValue() {
      return value;
    }

    @Override
    public String toString() {
      if (this == AUTO) {
        return Messages.format("ToolPanel.auto", "mm/s"); // NON-NLS
      }
      return DecFormatter.allNumber(value) + " mm/s"; // NON-NLS
    }

    public static Speed fromValue(double value) {
      for (Speed s : values()) {
        if (s.getValue() == value) {
          return s;
        }
      }
      return AUTO;
    }
  }

  public enum Amplitude {
    AUTO(WaveLayoutManager.AUTO_AMPLITUDE),
    THREE(3),
    FIVE(5),
    TEN(10),
    FIFTEEN(15),
    TWENTY(20),
    THIRTY(30);

    private final int value;

    Amplitude(int value) {
      this.value = value;
    }

    public int getValue() {
      return value;
    }

    @Override
    public String toString() {
      if (this == AUTO) {
        return Messages.format("ToolPanel.auto", "mm/mV"); // NON-NLS
      }
      return String.format("%d mm/mV", value); // NON-NLS
    }

    public static Amplitude fromValue(int value) {
      for (Amplitude a : values()) {
        if (a.getValue() == value) {
          return a;
        }
      }
      return AUTO;
    }
  }

  /** Low-pass cut-offs offered, in Hz (0 = none). */
  static final double[] LOW_PASS_HZ = {0, 40, 100, 150};

  /** Low-pass cut-offs offered for traces (EEG, EOG, EMG), in Hz (0 = none). */
  static final double[] TRACE_LOW_PASS_HZ = {0, 15, 35, 70, 100, 300};

  /** High-pass cut-offs offered for traces, in Hz (0 = none). */
  static final double[] TRACE_HIGH_PASS_HZ = {0, 0.1, 0.3, 0.5, 1, 5, 10};

  /** Mains frequencies offered for the notch, in Hz (0 = none). */
  static final double[] NOTCH_HZ = {0, 50, 60};

  private static final String P_ELECTRODES_DIR = "weasis.wave.electrodes.dir"; // NON-NLS

  private final WaveView view;
  private JComboBox<Format> formatCombo;

  public ToolPanel(WaveView view) {
    this.view = view;
    // One row, which wraps to the width of the view instead of being cut: what is changed while
    // reading. The rest is in the menu at its end.
    setLayout(new WrapFlowLayout(5, 2));
    if (view.isTraceLayout()) {
      initTraces();
    } else {
      initPaper();
    }
    addMoreButton();
  }

  /**
   * Traces: a page length or a speed, a sensitivity in µV/mm, the montage, the filters; no paper
   * format and no calibration pulse.
   */
  private void initTraces() {
    addTimeScaleComponent(this);
    addSensitivityComponent(this);
    addMontageComponent(this);
    addMultiplexGroupComponent(this);
    addTraceFilters(this);
  }

  private void initPaper() {
    JPanel panel = this;
    // The automatic scales are named for what they do: fit the page to the view
    String fit = Messages.getString("ToolPanel.fit");
    JComboBox<Speed> speed = new JComboBox<>(Speed.values(false));
    speed.setRenderer(fitRenderer(Speed.AUTO, fit + " (mm/s)")); // NON-NLS
    speed.setSelectedItem(Speed.fromValue(view.getSpeed()));
    speed.addActionListener(e -> view.setSpeed(((Speed) speed.getSelectedItem()).getValue()));
    speed.setToolTipText(Messages.getString("ToolPanel.fit_tooltip"));
    speed.setFocusable(false);
    panel.add(speed);

    JComboBox<Amplitude> amplitude = new JComboBox<>(Amplitude.values());
    amplitude.setRenderer(fitRenderer(Amplitude.AUTO, fit + " (mm/mV)")); // NON-NLS
    amplitude.setSelectedItem(Amplitude.fromValue(view.getAmplitude()));
    amplitude.addActionListener(
        e -> view.setAmplitude(((Amplitude) amplitude.getSelectedItem()).getValue()));
    amplitude.setToolTipText(Messages.getString("ToolPanel.fit_tooltip"));
    amplitude.setFocusable(false);
    panel.add(amplitude);

    addDisplayFormatComponent(panel);

    addMultiplexGroupComponent(panel);
    addPaperFilters(panel);
  }

  /** The button at the end of the row; its menu is built when it opens, for the current state. */
  private void addMoreButton() {
    JButton more = new JButton(ResourceUtil.getIcon(ActionIcon.MORE_V));
    more.putClientProperty(
        FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
    more.setToolTipText(Messages.getString("ToolPanel.more"));
    more.setFocusable(false);
    more.addActionListener(_ -> moreMenu().show(more, 0, more.getHeight()));
    add(more);
  }

  /** What is chosen once in a while: the rows, the pulse, the lead order, the calipers. */
  JPopupMenu moreMenu() {
    JPopupMenu menu = new JPopupMenu();
    if (view.isTraceLayout()) {
      addRowsMenu(menu);
      addStepMenu(menu);
      addMontageItems(menu);
      addElectrodesItem(menu);
    } else {
      menu.add(
          check(
              "ToolPanel.calibration", // NON-NLS
              "ToolPanel.calibration_tooltip", // NON-NLS
              view.isCalibrationPulse(),
              view::setCalibrationPulse));
      if (view.hasTwelveLeadFormats()) {
        menu.add(
            check(
                "ToolPanel.cabrera", // NON-NLS
                "ToolPanel.cabrera_tooltip", // NON-NLS
                view.isCabrera(),
                view::setCabrera));
      }
    }
    if (menu.getComponentCount() > 0) {
      menu.addSeparator();
    }
    addCaliperMenus(menu);
    return menu;
  }

  private static JCheckBoxMenuItem check(
      String key, String tooltipKey, boolean selected, Consumer<Boolean> action) {
    JCheckBoxMenuItem item = new JCheckBoxMenuItem(Messages.getString(key), selected);
    if (tooltipKey != null) {
      item.setToolTipText(Messages.getString(tooltipKey));
    }
    item.addActionListener(_ -> action.accept(item.isSelected()));
    return item;
  }

  /** A choice as a sub-menu, the current value marked. */
  private static JMenu choice(
      String title, String tooltip, String[] labels, int selected, IntConsumer action) {
    JMenu menu = new JMenu(title);
    menu.setToolTipText(tooltip);
    ButtonGroup group = new ButtonGroup();
    for (int i = 0; i < labels.length; i++) {
      int index = i;
      JRadioButtonMenuItem item = new JRadioButtonMenuItem(labels[i], i == selected);
      item.addActionListener(_ -> action.accept(index));
      group.add(item);
      menu.add(item);
    }
    return menu;
  }

  /** Shows the automatic entry of a scale combo under the name of what it does. */
  private static DefaultListCellRenderer fitRenderer(Object auto, String label) {
    return new DefaultListCellRenderer() {
      @Override
      public Component getListCellRendererComponent(
          JList<?> list, Object value, int index, boolean selected, boolean focus) {
        super.getListCellRendererComponent(list, value, index, selected, focus);
        if (value == auto) {
          setText(label);
        }
        return this;
      }
    };
  }

  /**
   * How a format reads as rows and columns of leads, the way a printout is named ("3x4" for three
   * rows of four leads), with its rhythm strips.
   */
  static String reading(Format format) {
    if (format == null || format.isSuperimposed()) {
      return null;
    }
    int strips = format.getRhythmCount();
    int columns = Math.max(1, format.getXlayoutSize());
    int rows = (format.getLeads().length - strips) / columns;
    String text = Messages.format("Format.reading", rows, columns);
    if (strips == 1) {
      text += ", " + Messages.getString("Format.one_strip");
    } else if (strips > 1) {
      text += ", " + Messages.format("Format.strips", strips);
    }
    return text;
  }

  /** Page lengths offered for the traces, in seconds. */
  static final double[] PAGE_SECONDS = {1, 2, 5, 10, 15, 20, 30, 60, 120, 300, 600};

  /** Numbers of visible rows offered for the traces. */
  static final int[] VISIBLE_ROWS = {1, 2, 4, 6, 8, 12, 16, 24, 32};

  /** Time steps of the arrow keys offered for the traces. */
  static final double[] TIME_STEPS = {0.2, 1, 5, 10, WaveView.STEP_HALF_PAGE, WaveView.STEP_PAGE};

  /** A duration as "10 s" or "2 min". */
  static String duration(double seconds) {
    return seconds >= 60 && seconds % 60 == 0
        ? DecFormatter.allNumber(seconds / 60) + " min" // NON-NLS
        : DecFormatter.allNumber(seconds) + " s"; // NON-NLS
  }

  /**
   * The time scale of the traces: the whole recording, a page of some seconds across the view, or a
   * speed in mm/s.
   */
  private void addTimeScaleComponent(JPanel panel) {
    Speed[] speeds = Speed.values(true);
    java.util.List<String> labels = new java.util.ArrayList<>();
    java.util.List<Runnable> actions = new java.util.ArrayList<>();
    int selected = 0;
    labels.add(Speed.AUTO.toString());
    actions.add(() -> view.setSpeed(Speed.AUTO.getValue()));
    for (double seconds : PAGE_SECONDS) {
      if (seconds == view.getPageSeconds()) {
        selected = labels.size();
      }
      labels.add(Messages.format("ToolPanel.page_length", duration(seconds)));
      actions.add(() -> view.setPageSeconds(seconds));
    }
    for (Speed speed : speeds) {
      if (speed == Speed.AUTO) {
        continue;
      }
      if (view.getPageSeconds() <= 0 && speed.getValue() == view.getSpeed()) {
        selected = labels.size();
      }
      labels.add(speed.toString());
      actions.add(() -> view.setSpeed(speed.getValue()));
    }
    JComboBox<String> scale = new JComboBox<>(labels.toArray(new String[0]));
    scale.setFocusable(false);
    scale.setMaximumRowCount(labels.size());
    scale.setSelectedIndex(selected);
    scale.setToolTipText(Messages.getString("ToolPanel.page_tooltip"));
    scale.addActionListener(e -> actions.get(scale.getSelectedIndex()).run());
    panel.add(scale);
  }

  /** The rows sharing the height of the view, when the recording has more than two channels. */
  private void addRowsMenu(JPopupMenu menu) {
    int channels = view.getChannelNumber();
    if (channels <= 2) {
      return;
    }
    java.util.List<String> labels = new java.util.ArrayList<>();
    java.util.List<Integer> values = new java.util.ArrayList<>();
    labels.add(Messages.getString("ToolPanel.rows_auto"));
    values.add(0);
    int selected = 0;
    for (int count : VISIBLE_ROWS) {
      if (count < channels) {
        if (count == view.getVisibleRows()) {
          selected = labels.size();
        }
        labels.add(Messages.format("ToolPanel.rows_count", count));
        values.add(count);
      }
    }
    menu.add(
        choice(
            Messages.getString("ToolPanel.rows"),
            Messages.getString("ToolPanel.rows_tooltip"),
            labels.toArray(new String[0]),
            selected,
            i -> view.setVisibleRows(values.get(i))));
  }

  /** The montage of a referential EEG: as recorded, the built-in ones, those of the user. */
  private void addMontageComponent(JPanel panel) {
    if (!view.isMontageApplicable()) {
      return;
    }
    panel.add(
        new JLabel(Bundles.field(Messages.getString("ToolPanel.montage"))),
        WrapFlowLayout.KEEP_WITH_NEXT);
    List<Montage> montages = view.getMontages();
    String[] labels = new String[montages.size() + 1];
    labels[0] = Messages.getString("Montage.recorded");
    int selected = 0;
    for (int i = 0; i < montages.size(); i++) {
      labels[i + 1] = montages.get(i).name();
      if (view.getMontage() != null && montages.get(i).name().equals(view.getMontage().name())) {
        selected = i + 1;
      }
    }
    JComboBox<String> combo = new JComboBox<>(labels);
    combo.setFocusable(false);
    combo.setSelectedIndex(selected);
    combo.addActionListener(
        e -> {
          int index = combo.getSelectedIndex();
          view.setMontage(index <= 0 ? null : montages.get(index - 1));
        });
    panel.add(combo);
  }

  /** The editor of the montages and the map of the scalp, for the recordings that have them. */
  private void addMontageItems(JPopupMenu menu) {
    if (!view.isMontageApplicable()) {
      return;
    }
    JMenuItem edit = new JMenuItem(Messages.getString("ToolPanel.montage_edit"));
    edit.addActionListener(_ -> MontageEditor.show(view));
    menu.add(edit);
    if (view.isMapAvailable()) {
      menu.add(
          check(
              "ToolPanel.map", // NON-NLS
              "ToolPanel.map_tooltip", // NON-NLS
              view.isMapVisible(),
              view::setMapVisible));
    }
  }

  /** Loads the positions of the electrodes of an EEG from a BIDS electrodes table. */
  private void addElectrodesItem(JPopupMenu menu) {
    if (!view.isElectrodesApplicable()) {
      return;
    }
    JMenuItem item = new JMenuItem(Messages.getString("ToolPanel.electrodes"));
    ElectrodePositions positions = view.getElectrodes();
    item.setToolTipText(
        Messages.getString("ToolPanel.electrodes_tooltip")
            + (positions == null
                ? ""
                : "\n" + Messages.format("ToolPanel.electrodes_count", positions.lps().size())));
    item.addActionListener(
        e -> {
          // The file dialog of the system, opened on the folder of the last table
          WProperties persistence = GuiUtils.getUICore().getLocalPersistence();
          SystemFileChooser chooser =
              new SystemFileChooser(persistence.getProperty(P_ELECTRODES_DIR, ""));
          chooser.setFileSelectionMode(SystemFileChooser.FILES_ONLY);
          chooser.addChoosableFileFilter(
              new SystemFileChooser.FileNameExtensionFilter(
                  Messages.getString("ToolPanel.electrodes_files"), "tsv")); // NON-NLS
          if (chooser.showOpenDialog(this) != SystemFileChooser.APPROVE_OPTION
              || chooser.getSelectedFile() == null) {
            return;
          }
          persistence.setProperty(P_ELECTRODES_DIR, chooser.getSelectedFile().getParent());
          java.nio.file.Path file = chooser.getSelectedFile().toPath();
          try {
            try {
              view.loadElectrodes(file, false);
            } catch (IllegalStateException other) {
              // Not declared in the scanner space of the image: the user decides
              int answer =
                  javax.swing.JOptionPane.showConfirmDialog(
                      this,
                      Messages.format("ToolPanel.electrodes_system", other.getMessage()),
                      Messages.getString("ToolPanel.electrodes"),
                      javax.swing.JOptionPane.YES_NO_OPTION);
              if (answer != javax.swing.JOptionPane.YES_OPTION) {
                return;
              }
              view.loadElectrodes(file, true);
            }
          } catch (java.io.IOException | RuntimeException error) {
            WinUtil.showError(
                this,
                Messages.getString("ToolPanel.electrodes"),
                Messages.common("read_failed"),
                error);
          }
        });
    menu.add(item);
  }

  /** The time moved by the arrow keys. */
  private void addStepMenu(JPopupMenu menu) {
    String[] labels = new String[TIME_STEPS.length];
    int selected = 1;
    for (int i = 0; i < TIME_STEPS.length; i++) {
      double step = TIME_STEPS[i];
      labels[i] =
          step == WaveView.STEP_PAGE
              ? Messages.getString("ToolPanel.one_page")
              : step == WaveView.STEP_HALF_PAGE
                  ? Messages.getString("ToolPanel.half_page")
                  : duration(step);
      if (step == view.getTimeStep()) {
        selected = i;
      }
    }
    menu.add(
        choice(
            Messages.getString("ToolPanel.step"),
            Messages.getString("ToolPanel.step_tooltip"),
            labels,
            selected,
            i -> view.setTimeStep(TIME_STEPS[i])));
  }

  /** The sensitivity of the voltage traces: automatic, or one of the usual µV/mm values. */
  private void addSensitivityComponent(JPanel panel) {
    boolean anyVoltage =
        view.getChannels().stream().anyMatch(ChannelDefinition::isCalibratedVoltage);
    if (!anyVoltage) {
      return;
    }
    double[] values = WaveView.SENSITIVITIES;
    String[] labels = new String[values.length + 1];
    labels[0] = Messages.format("ToolPanel.auto", "µV/mm"); // NON-NLS
    int selected = 0;
    for (int i = 0; i < values.length; i++) {
      labels[i + 1] = DecFormatter.allNumber(values[i]) + " µV/mm"; // NON-NLS
      if (values[i] == view.getTraceSensitivitySetting()) {
        selected = i + 1;
      }
    }
    JComboBox<String> sensitivity = new JComboBox<>(labels);
    sensitivity.setFocusable(false);
    sensitivity.setSelectedIndex(selected);
    sensitivity.addActionListener(
        e -> {
          int index = sensitivity.getSelectedIndex();
          view.setTraceSensitivity(index <= 0 ? WaveView.AUTO_SENSITIVITY : values[index - 1]);
        });
    panel.add(sensitivity);
  }

  /**
   * The filters of the traces, by channel type: a sub-menu by type when the recording holds
   * several, each with its high-pass, low-pass and mains notch (with its second and third
   * harmonics).
   */
  private void addTraceFilters(JPanel panel) {
    List<ChannelType> types = view.getChannelTypes();
    types.removeIf(t -> t == ChannelType.OTHER);
    if (types.isEmpty()) {
      return;
    }
    addFilterButton(
        panel,
        () -> types.stream().map(view::getFilter).toList(),
        (menu, changed) -> {
          for (ChannelType type : types) {
            JComponent parent = menu;
            if (types.size() > 1) {
              parent = new JMenu(type.toString());
              menu.add(parent);
            }
            Consumer<UnaryOperator<SignalFilter>> change =
                operator -> {
                  SignalFilter f = operator.apply(view.getFilter(type));
                  view.setFilter(
                      type, SignalFilter.band(f.highPassHz(), f.lowPassHz(), f.notchHz()));
                  changed.run();
                };
            SignalFilter filter = view.getFilter(type);
            parent.add(
                cutOffs(
                    "ToolPanel.highpass", // NON-NLS
                    TRACE_HIGH_PASS_HZ,
                    filter.highPassHz(),
                    hz -> change.accept(f -> f.withHighPass(hz))));
            parent.add(
                cutOffs(
                    "ToolPanel.lowpass", // NON-NLS
                    TRACE_LOW_PASS_HZ,
                    filter.lowPassHz(),
                    hz -> change.accept(f -> f.withLowPass(hz))));
            parent.add(
                cutOffs(
                    "ToolPanel.notch", // NON-NLS
                    NOTCH_HZ,
                    filter.notchHz(),
                    hz -> change.accept(f -> f.withNotch(hz))));
          }
        });
  }

  /** The display filters of the ECG: baseline wander, low-pass and mains notch. */
  private void addPaperFilters(JPanel panel) {
    addFilterButton(
        panel,
        () -> List.of(view.getFilter()),
        (menu, changed) -> {
          Consumer<SignalFilter> change =
              f -> {
                view.setFilter(f);
                changed.run();
              };
          menu.add(
              check(
                  "ToolPanel.baseline", // NON-NLS
                  "ToolPanel.baseline_tooltip", // NON-NLS
                  view.getFilter().baseline(),
                  on -> change.accept(view.getFilter().withBaseline(on))));
          menu.add(
              cutOffs(
                  "ToolPanel.lowpass", // NON-NLS
                  LOW_PASS_HZ,
                  view.getFilter().lowPassHz(),
                  hz -> change.accept(view.getFilter().withLowPass(hz))));
          menu.add(
              cutOffs(
                  "ToolPanel.notch", // NON-NLS
                  NOTCH_HZ,
                  view.getFilter().notchHz(),
                  hz -> change.accept(view.getFilter().withNotch(hz))));
        });
  }

  /** The frequencies of a filter as a sub-menu. */
  private static JMenu cutOffs(String key, double[] values, double current, DoubleConsumer action) {
    return choice(
        Messages.getString(key),
        null,
        labels(values),
        indexOf(values, current),
        i -> action.accept(values[i]));
  }

  /**
   * One button for the filters. It names those in use: a filter changes the shape of the traces, so
   * it is never out of sight.
   */
  private static void addFilterButton(
      JPanel panel,
      Supplier<List<SignalFilter>> filters,
      BiConsumer<JPopupMenu, Runnable> fillMenu) {
    JButton button = new JButton(GuiUtils.getDownArrowIcon());
    button.setHorizontalTextPosition(SwingConstants.LEADING);
    button.setFocusable(false);
    Runnable refresh =
        () -> {
          String used = filterText(filters.get());
          button.setText(
              used.isEmpty()
                  ? Messages.getString("ToolPanel.filter")
                  : Messages.format("ToolPanel.filters_on", used));
        };
    refresh.run();
    button.addActionListener(
        _ -> {
          JPopupMenu menu = new JPopupMenu();
          fillMenu.accept(menu, refresh);
          menu.show(button, 0, button.getHeight());
        });
    panel.add(button);
  }

  /** The filters in use, as "Baseline, ≥ 0.5 Hz, ≤ 35 Hz, Notch 50 Hz"; empty for none. */
  static String filterText(List<SignalFilter> filters) {
    Set<String> parts = new LinkedHashSet<>();
    for (SignalFilter f : filters) {
      if (f.baseline()) {
        parts.add(Messages.getString("ToolPanel.baseline"));
      }
      if (f.highPassHz() > 0) {
        parts.add("≥ " + hertz(f.highPassHz()));
      }
      if (f.lowPassHz() > 0) {
        parts.add("≤ " + hertz(f.lowPassHz()));
      }
      if (f.notchHz() > 0) {
        parts.add(Messages.format("ToolPanel.notch_on", hertz(f.notchHz())));
      }
    }
    return String.join(", ", parts);
  }

  private static String hertz(double frequency) {
    return DecFormatter.allNumber(frequency) + " Hz"; // NON-NLS
  }

  /** The kind and the label of the next calipers. */
  private void addCaliperMenus(JPopupMenu menu) {
    menu.add(
        choice(
            Messages.getString("ToolPanel.caliper"),
            Messages.getString("ToolPanel.caliper_tooltip"),
            new String[] {
              Messages.getString("ToolPanel.caliper_time"),
              Messages.getString("ToolPanel.caliper_amplitude")
            },
            view.getCaliperKind() == Caliper.Kind.AMPLITUDE ? 1 : 0,
            i -> view.setCaliperKind(i == 1 ? Caliper.Kind.AMPLITUDE : Caliper.Kind.TIME)));
    if (view.hasEcgTools()) {
      // The interval labels (RR, PR, QRS, QT...) belong to the ECG
      String[] labels = new String[Caliper.LABELS.length + 1];
      labels[0] = Messages.common("none");
      System.arraycopy(Caliper.LABELS, 0, labels, 1, Caliper.LABELS.length);
      menu.add(
          choice(
              Messages.getString("ToolPanel.caliper_label"),
              Messages.getString("ToolPanel.caliper_label_tooltip"),
              labels,
              Arrays.asList(Caliper.LABELS).indexOf(view.getCaliperLabel()) + 1,
              i -> view.setCaliperLabel(i == 0 ? null : Caliper.LABELS[i - 1])));
    }
    menu.add(
        check(
            "ToolPanel.calipers_all_leads", // NON-NLS
            null,
            view.isCalipersOnAllLeads(),
            view::setCalipersOnAllLeads));
  }

  private static String[] labels(double[] frequencies) {
    String[] labels = new String[frequencies.length];
    for (int i = 0; i < frequencies.length; i++) {
      labels[i] = frequencies[i] <= 0 ? Messages.common("none") : hertz(frequencies[i]);
    }
    return labels;
  }

  private static int indexOf(double[] values, double value) {
    for (int i = 0; i < values.length; i++) {
      if (values[i] == value) {
        return i;
      }
    }
    return 0;
  }

  /**
   * A choice of the multiplex group when the object holds several (e.g. rhythm and median beat).
   */
  private void addMultiplexGroupComponent(JPanel panel) {
    List<String> groups = view.getMultiplexGroupLabels();
    if (groups.size() < 2) {
      return;
    }
    JLabel label = new JLabel(Bundles.field(Messages.getString("ToolPanel.group")));
    panel.add(label, WrapFlowLayout.KEEP_WITH_NEXT);
    // Traces: the groups together first, on a common time axis
    int first = view.isAllGroupsAvailable() ? 1 : 0;
    String[] labels = new String[groups.size() + first];
    if (first == 1) {
      labels[0] = Messages.getString("ToolPanel.all_groups");
    }
    for (int i = 0; i < groups.size(); i++) {
      labels[i + first] = groups.get(i);
    }
    JComboBox<String> groupCombo = new JComboBox<>(labels);
    groupCombo.setFocusable(false);
    int selected =
        view.getMultiplexGroup() == WaveView.ALL_GROUPS ? 0 : view.getMultiplexGroup() + first;
    groupCombo.setSelectedIndex(Math.max(0, Math.min(selected, labels.length - 1)));
    groupCombo.addActionListener(
        e -> {
          int index = groupCombo.getSelectedIndex() - first;
          view.setMultiplexGroup(index < 0 ? WaveView.ALL_GROUPS : index);
        });
    panel.add(groupCombo);
  }

  private static String formatTip(Format format, boolean twelveLeads) {
    String name = Messages.getString("ToolPanel.disp_format");
    String reading = twelveLeads ? reading(format) : null;
    return reading == null ? name : Bundles.labeled(name, reading);
  }

  private void addDisplayFormatComponent(JPanel panel) {
    boolean twelveLeads = view.hasTwelveLeadFormats();
    Format[] formats =
        twelveLeads ? Format.values() : new Format[] {Format.DEFAULT, Format.SUPERIMPOSED};
    formatCombo = new JComboBox<>(formats);
    formatCombo.setFocusable(false);
    formatCombo.setRenderer(
        new DefaultListCellRenderer() {
          @Override
          public Component getListCellRendererComponent(
              JList<?> list, Object value, int index, boolean selected, boolean focus) {
            super.getListCellRendererComponent(list, value, index, selected, focus);
            if (value == Format.DEFAULT && Math.abs(view.getSeconds() - 10) > 0.5) {
              setText(
                  Messages.format(
                      "Format.full_length", WaveFormats.SECONDS.format(view.getSeconds())));
            }
            if (twelveLeads && value instanceof Format format) {
              setToolTipText(reading(format));
            }
            return this;
          }
        });
    formatCombo.setSelectedItem(view.getCurrentFormat());
    formatCombo.setToolTipText(formatTip(view.getCurrentFormat(), twelveLeads));
    formatCombo.addActionListener(
        e -> {
          Format format = (Format) formatCombo.getSelectedItem();
          view.setFormat(format);
          formatCombo.setToolTipText(formatTip(format, twelveLeads));
        });
    panel.add(formatCombo);
  }
}
