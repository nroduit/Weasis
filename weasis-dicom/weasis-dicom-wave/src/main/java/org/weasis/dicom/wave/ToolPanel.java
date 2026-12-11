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

import com.formdev.flatlaf.util.SystemFileChooser;
import java.awt.Component;
import java.util.List;
import javax.swing.BoxLayout;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import org.weasis.core.api.gui.util.DecFormatter;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.gui.util.WinUtil;
import org.weasis.core.api.gui.util.WrapFlowLayout;
import org.weasis.core.api.service.WProperties;
import org.weasis.core.util.StringUtil;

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
    setLayout(new BoxLayout(this, BoxLayout.PAGE_AXIS));
    // the rows wrap to the width of the view instead of being cut
    JPanel paper = new JPanel(new WrapFlowLayout(5, 2));
    JPanel processing = new JPanel(new WrapFlowLayout(5, 2));
    add(paper);
    add(processing);
    initPaper(paper);
    initProcessing(processing);
  }

  private void initPaper(JPanel panel) {
    JLabel zoomLabel = new JLabel(Messages.common("zoom"));
    panel.add(zoomLabel, WrapFlowLayout.KEEP_WITH_NEXT);

    if (view.isTraceLayout()) {
      // Traces: a page length or a speed, a sensitivity in µV/mm, the rows and the key step; no
      // paper format and no calibration pulse
      addTimeScaleComponent(panel);
      addSensitivityComponent(panel);
      addRowsComponent(panel);
      addStepComponent(panel);
      addMontageComponent(panel);
      addMultiplexGroupComponent(panel);
      addElectrodesComponent(panel);
      return;
    }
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

    JCheckBox calibration =
        new JCheckBox(Messages.getString("ToolPanel.calibration"), view.isCalibrationPulse());
    calibration.setToolTipText(Messages.getString("ToolPanel.calibration_tooltip"));
    calibration.setFocusable(false);
    calibration.addActionListener(e -> view.setCalibrationPulse(calibration.isSelected()));
    panel.add(calibration);

    addMultiplexGroupComponent(panel);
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
  private void addRowsComponent(JPanel panel) {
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
    JComboBox<String> combo = new JComboBox<>(labels.toArray(new String[0]));
    combo.setFocusable(false);
    combo.setSelectedIndex(selected);
    combo.setToolTipText(Messages.getString("ToolPanel.rows_tooltip"));
    combo.addActionListener(e -> view.setVisibleRows(values.get(combo.getSelectedIndex())));
    panel.add(combo);
  }

  /** The montage of a referential EEG: as recorded, the built-in ones, those of the user. */
  private void addMontageComponent(JPanel panel) {
    if (!view.isMontageApplicable()) {
      return;
    }
    panel.add(
        new JLabel(Messages.getString("ToolPanel.montage") + StringUtil.COLON),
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
    javax.swing.JButton edit =
        new javax.swing.JButton(Messages.getString("ToolPanel.montage_edit"));
    edit.setFocusable(false);
    edit.addActionListener(e -> MontageEditor.show(view));
    panel.add(edit);
    if (view.isMapAvailable()) {
      JCheckBox map = new JCheckBox(Messages.getString("ToolPanel.map"), view.isMapVisible());
      map.setToolTipText(Messages.getString("ToolPanel.map_tooltip"));
      map.setFocusable(false);
      map.addActionListener(e -> view.setMapVisible(map.isSelected()));
      panel.add(map);
    }
  }

  /** Loads the positions of the electrodes of an EEG from a BIDS electrodes table. */
  private void addElectrodesComponent(JPanel panel) {
    if (!view.isElectrodesApplicable()) {
      return;
    }
    javax.swing.JButton button =
        new javax.swing.JButton(Messages.getString("ToolPanel.electrodes"));
    button.setFocusable(false);
    Runnable tooltip =
        () -> {
          ElectrodePositions positions = view.getElectrodes();
          button.setToolTipText(
              Messages.getString("ToolPanel.electrodes_tooltip")
                  + (positions == null
                      ? ""
                      : "\n"
                          + Messages.format("ToolPanel.electrodes_count", positions.lps().size())));
        };
    tooltip.run();
    button.addActionListener(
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
            tooltip.run();
          } catch (java.io.IOException | RuntimeException error) {
            WinUtil.showError(
                this,
                Messages.getString("ToolPanel.electrodes"),
                Messages.common("read_failed"),
                error);
          }
        });
    panel.add(button);
  }

  /** The time moved by the arrow keys. */
  private void addStepComponent(JPanel panel) {
    panel.add(
        new JLabel(Messages.getString("ToolPanel.step") + StringUtil.COLON),
        WrapFlowLayout.KEEP_WITH_NEXT);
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
    JComboBox<String> combo = new JComboBox<>(labels);
    combo.setFocusable(false);
    combo.setSelectedIndex(selected);
    combo.setToolTipText(Messages.getString("ToolPanel.step_tooltip"));
    combo.addActionListener(e -> view.setTimeStep(TIME_STEPS[combo.getSelectedIndex()]));
    panel.add(combo);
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

  /** The display filters, then the calipers. */
  private void initProcessing(JPanel panel) {
    if (view.isTraceLayout()) {
      addTraceFilters(panel);
    } else {
      addPaperFilters(panel);
    }
    addCaliperComponents(panel);
  }

  /**
   * The filters of the traces, by channel type: a choice of the type when the recording holds
   * several, then its high-pass, low-pass and mains notch (with its second and third harmonics).
   */
  private void addTraceFilters(JPanel panel) {
    List<ChannelType> types = view.getChannelTypes();
    types.removeIf(t -> t == ChannelType.OTHER);
    if (types.isEmpty()) {
      return;
    }
    panel.add(
        new JLabel(Messages.getString("ToolPanel.filter") + StringUtil.COLON),
        WrapFlowLayout.KEEP_WITH_NEXT);
    JComboBox<ChannelType> type = new JComboBox<>(types.toArray(new ChannelType[0]));
    type.setFocusable(false);
    type.setToolTipText(Messages.getString("ToolPanel.filter_type_tooltip"));
    if (types.size() > 1) {
      panel.add(type);
    }
    JComboBox<String> highPass = new JComboBox<>(labels(TRACE_HIGH_PASS_HZ));
    JComboBox<String> lowPass = new JComboBox<>(labels(TRACE_LOW_PASS_HZ));
    JComboBox<String> notch = new JComboBox<>(labels(NOTCH_HZ));
    boolean[] loading = new boolean[1];
    Runnable load =
        () -> {
          SignalFilter f = view.getFilter((ChannelType) type.getSelectedItem());
          loading[0] = true;
          highPass.setSelectedIndex(indexOf(TRACE_HIGH_PASS_HZ, f.highPassHz()));
          lowPass.setSelectedIndex(indexOf(TRACE_LOW_PASS_HZ, f.lowPassHz()));
          notch.setSelectedIndex(indexOf(NOTCH_HZ, f.notchHz()));
          loading[0] = false;
        };
    Runnable apply =
        () -> {
          if (!loading[0]) {
            view.setFilter(
                (ChannelType) type.getSelectedItem(),
                SignalFilter.band(
                    TRACE_HIGH_PASS_HZ[highPass.getSelectedIndex()],
                    TRACE_LOW_PASS_HZ[lowPass.getSelectedIndex()],
                    NOTCH_HZ[notch.getSelectedIndex()]));
          }
        };
    load.run();
    type.addActionListener(e -> load.run());
    String[] keys = {"ToolPanel.highpass", "ToolPanel.lowpass", "ToolPanel.notch"};
    List<JComboBox<String>> combos = List.of(highPass, lowPass, notch);
    for (int i = 0; i < keys.length; i++) {
      panel.add(
          new JLabel(Messages.getString(keys[i]) + StringUtil.COLON),
          WrapFlowLayout.KEEP_WITH_NEXT);
      JComboBox<String> combo = combos.get(i);
      combo.setFocusable(false);
      combo.addActionListener(e -> apply.run());
      panel.add(combo);
    }
  }

  /** The display filters of the ECG: baseline wander, low-pass and mains notch. */
  private void addPaperFilters(JPanel panel) {
    panel.add(
        new JLabel(Messages.getString("ToolPanel.filter") + StringUtil.COLON),
        WrapFlowLayout.KEEP_WITH_NEXT);

    JCheckBox baseline =
        new JCheckBox(Messages.getString("ToolPanel.baseline"), view.getFilter().baseline());
    baseline.setToolTipText(Messages.getString("ToolPanel.baseline_tooltip"));
    baseline.setFocusable(false);
    baseline.addActionListener(
        e -> view.setFilter(view.getFilter().withBaseline(baseline.isSelected())));
    panel.add(baseline);

    panel.add(
        new JLabel(Messages.getString("ToolPanel.lowpass") + StringUtil.COLON),
        WrapFlowLayout.KEEP_WITH_NEXT);
    JComboBox<String> lowPass = new JComboBox<>(labels(LOW_PASS_HZ));
    lowPass.setFocusable(false);
    lowPass.setSelectedIndex(indexOf(LOW_PASS_HZ, view.getFilter().lowPassHz()));
    lowPass.addActionListener(
        e -> view.setFilter(view.getFilter().withLowPass(LOW_PASS_HZ[lowPass.getSelectedIndex()])));
    panel.add(lowPass);

    panel.add(
        new JLabel(Messages.getString("ToolPanel.notch") + StringUtil.COLON),
        WrapFlowLayout.KEEP_WITH_NEXT);
    JComboBox<String> notch = new JComboBox<>(labels(NOTCH_HZ));
    notch.setFocusable(false);
    notch.setSelectedIndex(indexOf(NOTCH_HZ, view.getFilter().notchHz()));
    notch.addActionListener(
        e -> view.setFilter(view.getFilter().withNotch(NOTCH_HZ[notch.getSelectedIndex()])));
    panel.add(notch);
  }

  /** The kind and the label of the next calipers. */
  private void addCaliperComponents(JPanel panel) {
    panel.add(
        new JLabel("    " + Messages.getString("ToolPanel.caliper") + StringUtil.COLON),
        WrapFlowLayout.KEEP_WITH_NEXT);
    JComboBox<String> kind =
        new JComboBox<>(
            new String[] {
              Messages.getString("ToolPanel.caliper_time"),
              Messages.getString("ToolPanel.caliper_amplitude")
            });
    kind.setFocusable(false);
    kind.setSelectedIndex(view.getCaliperKind() == Caliper.Kind.AMPLITUDE ? 1 : 0);
    kind.setToolTipText(Messages.getString("ToolPanel.caliper_tooltip"));
    kind.addActionListener(
        e ->
            view.setCaliperKind(
                kind.getSelectedIndex() == 1 ? Caliper.Kind.AMPLITUDE : Caliper.Kind.TIME));
    panel.add(kind);

    if (!view.hasEcgTools()) {
      // The interval labels (RR, PR, QRS, QT...) belong to the ECG
      addAllLeadsComponent(panel);
      return;
    }
    String[] labels = new String[Caliper.LABELS.length + 1];
    labels[0] = Messages.common("none");
    System.arraycopy(Caliper.LABELS, 0, labels, 1, Caliper.LABELS.length);
    JComboBox<String> label = new JComboBox<>(labels);
    label.setFocusable(false);
    label.setToolTipText(Messages.getString("ToolPanel.caliper_label_tooltip"));
    label.addActionListener(
        e ->
            view.setCaliperLabel(
                label.getSelectedIndex() == 0
                    ? null
                    : Caliper.LABELS[label.getSelectedIndex() - 1]));
    panel.add(label);
    addAllLeadsComponent(panel);
  }

  private void addAllLeadsComponent(JPanel panel) {
    JCheckBox allLeads =
        new JCheckBox(
            Messages.getString("ToolPanel.calipers_all_leads"), view.isCalipersOnAllLeads());
    allLeads.setFocusable(false);
    allLeads.addActionListener(e -> view.setCalipersOnAllLeads(allLeads.isSelected()));
    panel.add(allLeads);
  }

  private static String[] labels(double[] frequencies) {
    String[] labels = new String[frequencies.length];
    for (int i = 0; i < frequencies.length; i++) {
      labels[i] =
          frequencies[i] <= 0
              ? Messages.common("none")
              : DecFormatter.allNumber(frequencies[i]) + " Hz"; // NON-NLS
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
    JLabel label = new JLabel(Messages.getString("ToolPanel.group") + StringUtil.COLON);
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

  private void addDisplayFormatComponent(JPanel panel) {
    JLabel formatLabel = new JLabel(Messages.getString("ToolPanel.disp_format") + StringUtil.COLON);
    panel.add(formatLabel, WrapFlowLayout.KEEP_WITH_NEXT);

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
    if (twelveLeads) {
      formatCombo.setToolTipText(reading(view.getCurrentFormat()));
    }
    formatCombo.addActionListener(
        e -> {
          Format format = (Format) formatCombo.getSelectedItem();
          view.setFormat(format);
          if (twelveLeads) {
            formatCombo.setToolTipText(reading(format));
          }
        });
    panel.add(formatCombo);

    if (twelveLeads) {
      JCheckBox cabrera = new JCheckBox(Messages.getString("ToolPanel.cabrera"), view.isCabrera());
      cabrera.setToolTipText(Messages.getString("ToolPanel.cabrera_tooltip"));
      cabrera.setFocusable(false);
      cabrera.addActionListener(e -> view.setCabrera(cabrera.isSelected()));
      panel.add(cabrera);
    }
  }
}
