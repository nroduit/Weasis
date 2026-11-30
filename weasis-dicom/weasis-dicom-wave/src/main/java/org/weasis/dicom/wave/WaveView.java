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

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.geom.AffineTransform;
import java.awt.print.PageFormat;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.Temporal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.prefs.Preferences;
import javax.swing.BorderFactory;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.ScrollPaneConstants;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Sequence;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;
import org.dcm4che3.img.util.DicomUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.explorer.DataExplorerView;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.IdentityMask;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.Series;
import org.weasis.core.api.media.data.TagView;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.service.BundlePreferences;
import org.weasis.core.api.setting.Settings;
import org.weasis.core.ui.editor.SeriesViewerEvent;
import org.weasis.core.ui.editor.SeriesViewerEvent.EVENT;
import org.weasis.core.ui.editor.SeriesViewerListener;
import org.weasis.core.ui.editor.image.ExportImage;
import org.weasis.core.ui.editor.image.ViewerPlugin;
import org.weasis.core.ui.print.PrintFonts;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.codec.DicomMediaIO;
import org.weasis.dicom.codec.DicomSpecialElement;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.WaveformAnnotation;
import org.weasis.dicom.codec.WaveformAnnotationSource;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.main.DicomExplorer;
import org.weasis.dicom.wave.dockable.MeasureAnnotationTool;
import org.weasis.dicom.waveform.WaveformReaders;
import org.weasis.opencv.waveform.WaveformReader;

public class WaveView extends JPanel implements SeriesViewerListener {
  private static final Logger LOGGER = LoggerFactory.getLogger(WaveView.class);
  private static final String PREFERENCE_NODE = "weasis.dicom.wave"; // NON-NLS
  private static final String P_LAST_FORMAT = "last.format"; // NON-NLS
  private static final String P_CABRERA = "cabrera"; // NON-NLS
  private static final String P_CALIBRATION = "calibration.pulse"; // NON-NLS
  private static final String P_FILTER_BASELINE = "filter.baseline"; // NON-NLS
  private static final String P_FILTER_LOWPASS = "filter.lowpass"; // NON-NLS
  private static final String P_FILTER_NOTCH = "filter.notch"; // NON-NLS
  private static final String P_FILTER_HIGHPASS = "filter.highpass"; // NON-NLS
  private static final String P_TRACE_PAGE = "trace.page"; // NON-NLS
  private static final String P_TRACE_SPEED = "trace.speed"; // NON-NLS
  private static final String P_TRACE_ROWS = "trace.rows"; // NON-NLS
  private static final String P_TRACE_STEP = "trace.step"; // NON-NLS
  private static final String P_TRACE_MONTAGE = "trace.montage"; // NON-NLS
  private static final String P_TRACE_MAP = "trace.map"; // NON-NLS
  private static final String P_ELECTRODES = "electrodes.file"; // NON-NLS
  private static final String P_SPEED = "speed"; // NON-NLS
  private static final String P_AMPLITUDE = "amplitude"; // NON-NLS

  /** Seconds of signal a page of the paper formats holds (2 x 5 s, 4 x 2.5 s). */
  static final double PAPER_PAGE_SECONDS = 10;

  /**
   * The calipers of the objects displayed during the session, by SOP Instance UID then multiplex
   * group and lead: coming back to an ECG shows its measurements again.
   */
  private static final Map<String, Map<Integer, Map<Lead, List<Caliper>>>> SESSION_CALIPERS =
      new HashMap<>();

  /** The series compared side by side: each one maps to the other. */
  private static final Map<Series<?>, Series<?>> LINKS = new HashMap<>();

  /** Signal scanned for the amplitude range when the object has no Channel Minimum / Maximum. */
  private static final int MAX_SCAN_SECONDS = 600;

  /** Automatic sensitivity of the traces, see {@link #setTraceSensitivity}. */
  public static final double AUTO_SENSITIVITY = -1;

  /** Signal read for the usual amplitude of the traces (automatic sensitivity). */
  private static final int TRACE_SCAN_SECONDS = 30;

  private static final int TRACE_SCAN_SAMPLES = 1 << 19;

  /** Samples scanned at least for the amplitude range of a channel displayed as a trace. */
  private static final int TRACE_MIN_SCAN_SAMPLES = 1 << 20;

  /** Signal used for the heart rate estimate. */
  private static final int HEART_RATE_SECONDS = 60;

  /** Smallest width in millimetres of the gutter holding the calibration pulse. */
  private static final double GUTTER_MM = 6;

  /** Duration in seconds of the calibration pulse. */
  static final double PULSE_SECONDS = 0.2;

  /** Baseline in millimetres drawn before and after the calibration pulse. */
  static final double PULSE_MARGIN_MM = 0.5;

  /**
   * Height in pixels of the patient header of an exported or printed page: three lines of text and
   * a small space above the waveform.
   */
  static final int HEADER_HEIGHT = 64;

  private Series<?> series;

  private InfoPanel infoPanel;
  private JPanel pane;
  private JScrollPane scrollPane;
  private OverviewPanel overviewPanel;
  private boolean paperRendering;

  private int mvCells;
  private double seconds;
  private int channelNumber;
  private int sampleNumber;
  private Format currentFormat;
  private boolean cabrera;
  private boolean calibrationPulse;
  private SignalFilter filter;
  private int samplesPerSecond;
  private WaveDataReadable waveData;
  private final List<ChannelDefinition> channels;
  private double zoomRatio = 1.0;
  private Double heartRate;
  private WaveProfile profile = WaveProfile.ECG;

  /** The QT correction listed first and carried by a report. */
  private QtcFormula qtcFormula = QtcFormula.BAZETT;

  /** The paper of the screen: light, dark, or as the theme. */
  private WavePalette.Tone paperTone = WavePalette.Tone.THEME;

  /** True while a page is painted for a file or a printer: always on light paper. */
  private boolean lightRendering;

  /** First second of the page shown by a paper format of 10 s on a longer recording. */
  private double pageStart;

  /** True while a change comes from the compared view: it is not sent back. */
  private boolean syncing;

  /** The time under the pointer of the compared view, in seconds, NaN when it is outside. */
  private double linkedCursorSeconds = Double.NaN;

  private JPanel toolsWrap;
  private ToolPanel toolPanel;
  private boolean toolsRefreshPending;

  /** Microvolts per millimeter of the voltage traces, or {@link #AUTO_SENSITIVITY}. */
  private double traceSensitivity = AUTO_SENSITIVITY;

  /** The usual amplitude in microvolts of the voltage traces, for the automatic sensitivity. */
  private double traceExtent;

  private TraceLabels traceLabels;

  /** The filters of the traces, by channel type (see {@link #getFilter(ChannelDefinition)}). */
  private final Map<ChannelType, SignalFilter> typeFilters =
      new java.util.EnumMap<>(ChannelType.class);

  /** The time step of the arrow keys: a whole page. */
  public static final double STEP_PAGE = -1;

  /** The time step of the arrow keys: half a page. */
  public static final double STEP_HALF_PAGE = -0.5;

  /** Seconds moved by the arrow keys, or {@link #STEP_PAGE} / {@link #STEP_HALF_PAGE}. */
  private double timeStep = 1;

  /** The channels as recorded, whatever the montage displays. */
  private final List<ChannelDefinition> recordedChannels = new ArrayList<>();

  /** The recording, under the montage when one is displayed. */
  private WaveDataReadable recordedData;

  /** The montage displayed, or null for the channels as recorded. */
  private Montage montage;

  /** The name of the montage to display for the profile ("" for none), until it is resolved. */
  private String montageName = "";

  /** The electrodes of the channels marked bad, as {@link Montage#electrode} names them. */
  private final java.util.Set<String> badChannels = new java.util.HashSet<>();

  private static final Color BAD_CHANNEL_COLOR = new Color(170, 170, 170);

  /** The positions of the electrodes in the space of an image of the patient, or null. */
  private ElectrodePositions electrodes;

  /** The map of the scalp potentials at the cursor, or null when it is not displayed. */
  private VoltageMap voltageMap;

  private boolean mapVisible;

  /** The recorded channels placed on the map. */
  private final List<ChannelDefinition> mapChannels = new ArrayList<>();

  /** The time kept at the left of the view while the layout follows a new scale, or NaN. */
  private double anchorSeconds = Double.NaN;

  private javax.swing.Timer anchorRelease;

  private WaveLayoutManager waveLayoutManager;

  private MeasureAnnotationTool annotationTool;

  /** The displayed waveform object, kept to refresh the external annotations. */
  private Attributes currentAttributes;

  /** The displayed element, kept to switch between its multiplex groups. */
  private DicomSpecialElement currentElement;

  /** Index of the displayed item of the Waveform Sequence. */
  private int multiplexGroup;

  /** The value of {@link #getMultiplexGroup()} when every group is displayed together. */
  public static final int ALL_GROUPS = -1;

  /** Whether the group of the displayed series was chosen, by default or by the user. */
  private boolean groupChosen;

  /** The sampling frequency and the start in seconds of every multiplex group of the object. */
  private double[] groupFrequencies = new double[0];

  private double[] groupOffsets = new double[0];

  /** The sampling frequency of the displayed samples, in Hz. */
  private double samplingFrequency = 1;

  /** The window data of the displayed groups, by identity. */
  private final java.util.Set<WaveDataReadable> openData =
      java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

  private final List<String> multiplexGroupLabels = new ArrayList<>();

  /** The Multiplex Group Label of the displayed group, which may tell the type of its channels. */
  private String currentGroupLabel;

  /** The calipers of the multiplex groups left for another one, by group index then by lead. */
  private final Map<Integer, Map<Lead, List<Caliper>>> groupCalipers = new HashMap<>();

  /** The events of the displayed group, in time order (see {@link WaveEvent}). */
  private final List<WaveEvent> events = new ArrayList<>();

  /** The temporal annotations the object itself carries (Waveform Annotation Sequence). */
  private final List<WaveformAnnotation> objectAnnotations = new ArrayList<>();

  public WaveView() {
    this(null);
  }

  public WaveView(Series<?> series) {
    setLayout(new BorderLayout());
    setBorder(BorderFactory.createEmptyBorder(5, 5, 5, 5));
    setPreferredSize(GuiUtils.getDimension(1024, 1024));

    this.channels = new ArrayList<>();
    this.filter = SignalFilter.NONE;
    this.calibrationPulse = true;

    String plugInId = GuiUtils.getUICore().getPluginManager().getPluginId(this.getClass());
    String formatName = null;
    Preferences prefs = BundlePreferences.getDefaultPreferences(plugInId);
    if (prefs != null) {
      Preferences p = prefs.node(PREFERENCE_NODE);
      formatName = p.get(P_LAST_FORMAT, null);
      this.cabrera = p.getBoolean(P_CABRERA, false);
      this.calibrationPulse = p.getBoolean(P_CALIBRATION, true);
      this.filter =
          new SignalFilter(
              p.getBoolean(P_FILTER_BASELINE, false),
              p.getDouble(P_FILTER_LOWPASS, 0),
              p.getDouble(P_FILTER_NOTCH, 0));
    }
    this.qtcFormula = QtcFormula.of(Settings.get(WaveSettings.QTC_FORMULA));
    this.paperTone = WavePalette.Tone.of(Settings.get(WaveSettings.PAPER_TONE));
    this.currentFormat = Format.getValue(formatName);
    this.addComponentListener(
        new ComponentAdapter() {
          @Override
          public void componentResized(ComponentEvent e) {
            if (pane != null) {
              pane.revalidate();
            }
          }
        });
    setSeries(series);
  }

  /** Lists the interval summary and every caliper in the annotation tool. */
  public void updateMarkersTable() {
    if (annotationTool == null) {
      return;
    }
    List<Object[]> intervalRows = new ArrayList<>();
    List<Object[]> caliperRows = new ArrayList<>();
    if (waveLayoutManager != null) {
      List<Caliper> all = new ArrayList<>();
      for (LeadPanel lead : waveLayoutManager.getSortedComponents()) {
        all.addAll(lead.getCalipers());
      }
      boolean ecg = profile.hasEcgTools();
      IntervalSummary summary = ecg ? IntervalSummary.of(all, heartRate) : IntervalSummary.EMPTY;
      if (summary.rr() != null) {
        String source =
            switch (summary.rrSource()) {
              case IntervalSummary.SOURCE_BEATS -> " (" + summary.beats() + " QRS)"; // NON-NLS
              case IntervalSummary.SOURCE_ESTIMATE ->
                  " (" + Messages.getString("InfoPanel.estimated") + ")";
              default -> "";
            };
        intervalRows.add(
            new Object[] {
              Messages.getString("WaveView.heart_rate"),
              WaveFormats.bpm(summary.heartRate()) + source
            });
        intervalRows.add(new Object[] {"R-R", WaveFormats.millis(summary.rr())}); // NON-NLS
      }
      if (summary.pr() != null) {
        intervalRows.add(new Object[] {"PR", WaveFormats.millis(summary.pr())}); // NON-NLS
      }
      if (summary.qrs() != null) {
        intervalRows.add(new Object[] {"QRS", WaveFormats.millis(summary.qrs())}); // NON-NLS
      }
      if (summary.qt() != null) {
        intervalRows.add(new Object[] {"QT", WaveFormats.millis(summary.qt())}); // NON-NLS
        // The reference formula first, then the others, each named
        List<QtcFormula> formulas = new ArrayList<>(List.of(QtcFormula.values()));
        formulas.remove(qtcFormula);
        formulas.addFirst(qtcFormula);
        for (QtcFormula formula : formulas) {
          if (summary.qtc(formula) != null) {
            intervalRows.add(
                new Object[] {
                  "QTc (" + formula.getLabel() + ")", // NON-NLS
                  WaveFormats.millis(summary.qtc(formula))
                });
          }
        }
      }

      for (LeadPanel lead : waveLayoutManager.getSortedComponents()) {
        String unit = lead.getUnit();
        int n = 0;
        for (Caliper c : lead.getCalipers()) {
          if (c.isEmpty()) {
            continue;
          }
          n++;
          String name =
              lead.getDisplayTitle()
                  + " \u00B7 "
                  + (c.getLabel() != null
                      ? c.getLabel()
                      : Messages.getString("WaveView.caliper") + " " + n)
                  + " ";
          if (c.isTime()) {
            double fs = samplesPerSecond;
            caliperRows.add(
                new Object[] {
                  name + Messages.getString("WaveView.start_time"),
                  WaveFormats.SECONDS.format(c.getStart() / fs)
                });
            caliperRows.add(
                new Object[] {
                  name + Messages.getString("WaveView.duration"),
                  WaveFormats.millis(c.getDuration())
                });
            if (!ecg) {
              caliperRows.add(
                  new Object[] {
                    name + Messages.getString("WaveView.frequency"),
                    WaveFormats.hertz(c.getDuration())
                  });
            } else if (c.getBeats() >= 2) {
              caliperRows.add(
                  new Object[] {
                    name + Messages.getString("WaveView.beats"),
                    c.getBeats()
                        + ", R-R " // NON-NLS
                        + WaveFormats.millis(c.getMeanRR())
                        + ", "
                        + WaveFormats.bpm(c.getMeanRate())
                  });
            } else {
              caliperRows.add(
                  new Object[] {
                    name + Messages.getString("WaveView.rate"), WaveFormats.bpm(c.getRate())
                  });
            }
            caliperRows.add(
                new Object[] {
                  name + Messages.getString("WaveView.diff"), WaveFormats.value(c.getDelta(), unit)
                });
            caliperRows.add(
                new Object[] {
                  name + Messages.getString("WaveView.amplitude"),
                  WaveFormats.value(c.getPeakToPeak(), unit)
                });
          } else {
            caliperRows.add(
                new Object[] {
                  name + Messages.getString("WaveView.diff"), WaveFormats.value(c.getDelta(), unit)
                });
          }
        }
      }
    }
    annotationTool.updateCalipers(intervalRows, caliperRows);
  }

  public void clearMeasurements() {
    if (waveLayoutManager != null) {
      for (LeadPanel lead : waveLayoutManager.getSortedComponents()) {
        lead.removeAllCalipers();
      }
    }
    updateMarkersTable();
  }

  public double getZoomRatio() {
    return zoomRatio;
  }

  public void setZoomRatio(double zoomRatio) {
    this.zoomRatio = zoomRatio;
  }

  public synchronized Series getSeries() {
    return series;
  }

  public synchronized void setSeries(Series newSeries) {
    MediaSeries<?> oldSequence = this.series;
    this.series = newSeries;

    if (oldSequence == null && newSeries == null) {
      return;
    }
    if (oldSequence != null && oldSequence.equals(newSeries)) {
      return;
    }

    keepSessionCalipers();
    closingSeries(oldSequence);

    if (series != null) {
      try {
        // Should have only one object by series (if more, they are split in several subseries in
        // dicomModel)
        DicomSpecialElement s =
            DicomModel.getFirstSpecialElement(series, DicomSpecialElement.class);
        series.setOpen(true);
        series.setFocused(true);
        series.setSelected(true, null);
        groupCalipers.clear();
        badChannels.clear();
        groupChosen = false;
        electrodes = null;
        pageStart = 0;
        displayECG(s);
        restoreElectrodes();
        restoreSessionCalipers();
      } catch (Exception e) {
        LOGGER.error("Cannot display Waveform", e);
      }
    }
  }

  private void closingSeries(MediaSeries<?> mediaSeries) {
    if (mediaSeries == null) {
      return;
    }
    boolean open = false;
    List<ViewerPlugin<?>> viewerPlugins = GuiUtils.getUICore().getViewerPlugins();
    synchronized (viewerPlugins) {
      pluginList:
      for (final ViewerPlugin<?> plugin : viewerPlugins) {
        List<? extends MediaSeries<?>> openSeries = plugin.getOpenSeries();
        if (openSeries != null) {
          for (MediaSeries<?> s : openSeries) {
            if (mediaSeries == s) {
              // The sequence is still open in another view or plugin
              open = true;
              break pluginList;
            }
          }
        }
      }
    }
    mediaSeries.setOpen(open);
    // TODO setSelected and setFocused must be global to all view as open
    mediaSeries.setSelected(false, null);
    mediaSeries.setFocused(false);
  }

  public void dispose() {
    String plugInId = GuiUtils.getUICore().getPluginManager().getPluginId(this.getClass());
    Preferences prefs = BundlePreferences.getDefaultPreferences(plugInId);
    if (prefs != null && currentFormat != null) {
      Preferences p = prefs.node(PREFERENCE_NODE);
      p.put(P_LAST_FORMAT, currentFormat.name());
      p.putBoolean(P_CABRERA, cabrera);
      p.putBoolean(P_CALIBRATION, calibrationPulse);
      if (waveLayoutManager != null) {
        storeScale(profile);
        storeFilter(profile, filter);
        storeTypeFilters(profile);
        storePaging(profile);
      }
    }
    keepSessionCalipers();
    if (series != null) {
      unlink(series);
      closingSeries(series);
      series = null;
    }
    closeWaveData();
    setAnnotationTool(null);
  }

  /**
   * The suffix of the filter preferences of a profile: none for the cardiac profiles, which share
   * the filters they always had, the name of the profile for the others.
   */
  static String filterKeySuffix(WaveProfile profile) {
    return profile.hasEcgTools() ? "" : "." + profile.name();
  }

  private Preferences preferences() {
    String plugInId = GuiUtils.getUICore().getPluginManager().getPluginId(this.getClass());
    Preferences prefs = BundlePreferences.getDefaultPreferences(plugInId);
    return prefs == null ? null : prefs.node(PREFERENCE_NODE);
  }

  /** The filters last chosen for the cardiac profiles; the traces have theirs by channel type. */
  private SignalFilter loadFilter(WaveProfile profile) {
    Preferences p = preferences();
    if (p == null || !profile.hasEcgTools()) {
      return SignalFilter.NONE;
    }
    return new SignalFilter(
        p.getBoolean(P_FILTER_BASELINE, false),
        p.getDouble(P_FILTER_LOWPASS, 0),
        p.getDouble(P_FILTER_NOTCH, 0));
  }

  /** The filters of each channel type for the profile: the last chosen, or the defaults. */
  private void loadTypeFilters() {
    typeFilters.clear();
    if (!isTraceLayout()) {
      return;
    }
    Preferences p = preferences();
    for (ChannelType type : ChannelType.values()) {
      SignalFilter defaults = type.defaultFilter(profile);
      String suffix = filterKeySuffix(profile) + "." + type.name();
      if (p == null || p.get(P_FILTER_LOWPASS + suffix, null) == null) {
        typeFilters.put(type, defaults);
      } else {
        typeFilters.put(
            type,
            SignalFilter.band(
                p.getDouble(P_FILTER_HIGHPASS + suffix, defaults.highPassHz()),
                p.getDouble(P_FILTER_LOWPASS + suffix, defaults.lowPassHz()),
                p.getDouble(P_FILTER_NOTCH + suffix, defaults.notchHz())));
      }
    }
  }

  private void storeTypeFilters(WaveProfile profile) {
    Preferences p = preferences();
    if (p == null || profile.hasEcgTools()) {
      return;
    }
    for (Map.Entry<ChannelType, SignalFilter> entry : typeFilters.entrySet()) {
      String suffix = filterKeySuffix(profile) + "." + entry.getKey().name();
      p.putDouble(P_FILTER_HIGHPASS + suffix, entry.getValue().highPassHz());
      p.putDouble(P_FILTER_LOWPASS + suffix, entry.getValue().lowPassHz());
      p.putDouble(P_FILTER_NOTCH + suffix, entry.getValue().notchHz());
    }
  }

  private void storeFilter(WaveProfile profile, SignalFilter filter) {
    Preferences p = preferences();
    if (p != null && profile.hasEcgTools()) {
      String suffix = filterKeySuffix(profile);
      p.putBoolean(P_FILTER_BASELINE + suffix, filter.baseline());
      p.putDouble(P_FILTER_LOWPASS + suffix, filter.lowPassHz());
      p.putDouble(P_FILTER_NOTCH + suffix, filter.notchHz());
    }
  }

  /** Keeps the paper speed and amplitude of the cardiac profiles, once the layout chose them. */
  private void storeScale(WaveProfile profile) {
    Preferences p = preferences();
    if (p != null
        && waveLayoutManager != null
        && profile.hasEcgTools()
        && !waveLayoutManager.isPaperDefaultPending()) {
      p.putDouble(P_SPEED, waveLayoutManager.getSpeed());
      p.putInt(P_AMPLITUDE, waveLayoutManager.getAmplitude());
    }
  }

  /** Keeps the page length (or speed), the visible rows and the time step of a trace profile. */
  private void storePaging(WaveProfile profile) {
    Preferences p = preferences();
    if (p != null && waveLayoutManager != null && !profile.hasEcgTools()) {
      String suffix = filterKeySuffix(profile);
      p.putDouble(P_TRACE_PAGE + suffix, waveLayoutManager.getPageSeconds());
      p.putDouble(P_TRACE_SPEED + suffix, waveLayoutManager.getSpeed());
      p.putInt(P_TRACE_ROWS + suffix, waveLayoutManager.getVisibleRows());
      p.putDouble(P_TRACE_STEP + suffix, timeStep);
      p.put(P_TRACE_MONTAGE + suffix, montage == null ? "" : montage.name());
      p.putBoolean(P_TRACE_MAP, mapVisible);
    }
  }

  void setAnnotationTool(MeasureAnnotationTool tool) {
    this.annotationTool = tool;
    if (tool != null) {
      tool.setDisplayedGroup(multiplexGroup);
    }
  }

  @Override
  public void changingViewContentEvent(SeriesViewerEvent event) {
    EVENT type = event.getEventType();
    if (EVENT.LAYOUT.equals(type) && event.getSeries() instanceof Series) {
      setSeries((Series<?>) event.getSeries());
    }
  }

  private void displayECG(DicomSpecialElement media) throws Exception {
    removeAll();
    this.currentElement = media;
    if (media == null) {
      return;
    }
    DicomMediaIO dicomImageLoader = media.getMediaReader();
    Attributes attributes = dicomImageLoader.getDicomObject();
    if (attributes != null) {
      Sequence waveformSeq = attributes.getSequence(Tag.WaveformSequence);
      if (waveformSeq == null || waveformSeq.isEmpty()) {
        throw new IllegalStateException("No Waveform Sequence");
      }
      WaveProfile previous = waveLayoutManager == null ? null : profile;
      this.profile = WaveProfile.of(attributes);
      readMultiplexGroupLabels(waveformSeq);
      boolean allAvailable = isTraceLayout() && waveformSeq.size() > 1;
      if (!groupChosen && isTraceLayout()) {
        // The groups of a recording (EEG, EOG, EMG of a sleep study) are read together
        multiplexGroup = allAvailable ? ALL_GROUPS : 0;
      }
      groupChosen = true;
      if (multiplexGroup >= waveformSeq.size()
          || (multiplexGroup < 0 && !(multiplexGroup == ALL_GROUPS && allAvailable))) {
        multiplexGroup = 0;
      }
      closeWaveData();
      this.channels.clear();
      java.util.Set<String> titles = new java.util.HashSet<>();
      double frequency;
      try {
        if (multiplexGroup == ALL_GROUPS) {
          List<CompositeData.Part> parts = new ArrayList<>();
          for (int g = 0; g < waveformSeq.size(); g++) {
            List<ChannelDefinition> list = new ArrayList<>();
            WaveDataReadable data =
                openGroup(dicomImageLoader, waveformSeq.get(g), g, titles, list);
            parts.add(new CompositeData.Part(data, groupFrequencies[g], groupOffsets[g], list));
          }
          CompositeData composite = new CompositeData(parts);
          this.waveData = composite;
          channels.addAll(composite.getChannels());
          frequency = composite.getSamplingFrequency();
          this.currentGroupLabel = null;
        } else {
          this.waveData =
              openGroup(
                  dicomImageLoader,
                  waveformSeq.get(multiplexGroup),
                  multiplexGroup,
                  titles,
                  channels);
          frequency = groupFrequencies[multiplexGroup];
        }
      } catch (Exception e) {
        openData.forEach(WaveDataReadable::close);
        openData.clear();
        throw e;
      }
      this.recordedData = waveData;
      this.sampleNumber = waveData.getNbSamplesPerChannel();
      markDepthElectrodes();
      recordedChannels.clear();
      recordedChannels.addAll(channels);
      applyMontage();
      this.channelNumber = channels.size();
      this.samplingFrequency = frequency;
      this.seconds = sampleNumber / frequency;
      this.samplesPerSecond = (int) Math.round(frequency);
      getMinMax(channels);
      this.traceExtent = isTraceLayout() ? usualTraceExtent() : 0;
      this.heartRate = profile.hasEcgTools() ? estimateHeartRate() : null;

      this.scrollPane = new JScrollPane();
      scrollPane.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
      scrollPane.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED);

      // The scales stay from one object to the next of the same kind
      boolean keep = previous == profile;
      double speed = keep ? waveLayoutManager.getSpeed() : WaveLayoutManager.AUTO_SPEED;
      int amplitude = keep ? waveLayoutManager.getAmplitude() : WaveLayoutManager.AUTO_AMPLITUDE;
      double page = keep ? waveLayoutManager.getPageSeconds() : 0;
      int rows = keep ? waveLayoutManager.getVisibleRows() : 0;
      boolean paperDefault = keep && waveLayoutManager.isPaperDefaultPending();
      if (!keep) {
        this.traceSensitivity = AUTO_SENSITIVITY;
        // Each kind of recording has its filters: the last ones chosen for it, or its defaults
        if (previous != null) {
          storeFilter(previous, filter);
          storeTypeFilters(previous);
        }
        this.filter = loadFilter(profile);
        loadTypeFilters();
        if (previous != null) {
          storePaging(previous);
          storeScale(previous);
        }
        Preferences p = preferences();
        if (profile.hasEcgTools()) {
          // The scale last chosen, or the one of the printout when the page fits the view
          if (p != null && p.get(P_SPEED, null) != null) {
            speed = p.getDouble(P_SPEED, WaveLayoutManager.AUTO_SPEED);
            amplitude = p.getInt(P_AMPLITUDE, WaveLayoutManager.AUTO_AMPLITUDE);
          } else {
            paperDefault = true;
          }
        }
        String suffix = filterKeySuffix(profile);
        page = profile.getDefaultPageSeconds();
        this.timeStep = 1;
        this.montage = null;
        this.montageName = "";
        if (p != null && isTraceLayout()) {
          page = p.getDouble(P_TRACE_PAGE + suffix, page);
          rows = p.getInt(P_TRACE_ROWS + suffix, 0);
          this.timeStep = p.getDouble(P_TRACE_STEP + suffix, 1);
          this.montageName = p.get(P_TRACE_MONTAGE + suffix, "");
          this.mapVisible = p.getBoolean(P_TRACE_MAP, false);
          double lastSpeed = p.getDouble(P_TRACE_SPEED + suffix, WaveLayoutManager.AUTO_SPEED);
          if (page <= 0) {
            speed = lastSpeed;
          }
        }
      }
      if (!profile.hasEcgTools()) {
        this.caliperLabel = null; // the interval labels belong to the ECG
      }

      // Beside the ECG it is compared with: the same scale, format and filters
      WaveView compared = peer();
      if (compared != null && compared.waveLayoutManager != null && compared.profile == profile) {
        speed = compared.getSpeed();
        amplitude = compared.getAmplitude();
        paperDefault = compared.waveLayoutManager.isPaperDefaultPending();
        this.cabrera = compared.cabrera;
        this.filter = compared.filter;
        this.calibrationPulse = compared.calibrationPulse;
        this.currentFormat = compared.currentFormat;
      }
      this.waveLayoutManager = new WaveLayoutManager(this, speed, amplitude);
      waveLayoutManager.setPaperDefaultPending(paperDefault && !isTraceLayout());
      waveLayoutManager.setPageSeconds(isTraceLayout() ? page : 0);
      waveLayoutManager.setVisibleRows(isTraceLayout() ? rows : 0);
      this.pane = new JPanel(waveLayoutManager);
      // absolute side: the leads start at the origin of the time axis
      JPanel channelWrap = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
      channelWrap.add(pane);
      scrollPane.setViewportView(channelWrap);

      addChannelPanels();
      this.traceLabels = null;
      if (isTraceLayout()) {
        // The names of the channels stay left of the traces while the time scrolls
        this.traceLabels = new TraceLabels(this, pane);
        scrollPane.setRowHeaderView(traceLabels);
        installTraceNavigation();
        this.currentFormat = Format.DEFAULT;
      } else if (!hasTwelveLeadFormats() && currentFormat != Format.SUPERIMPOSED) {
        this.currentFormat = Format.DEFAULT;
      }
      if (!isTraceLayout()) {
        bindNavigation("PAGE_UP", () -> scrollPages(-1)); // NON-NLS
        bindNavigation("PAGE_DOWN", () -> scrollPages(1)); // NON-NLS
      }
      scrollPane.getViewport().addChangeListener(e -> viewportMoved());
      setFormat(currentFormat);

      // Panel which includes the Buttons for zooming
      ToolPanel tools = new ToolPanel(this);
      this.toolPanel = tools;
      // Panel with information about the channel the mouse cursor is over
      this.infoPanel = new InfoPanel(zoomRatio);
      infoPanel.setHeartRate(heartRate);
      updatePageInfo();

      JPanel wrap = new JPanel(new BorderLayout());
      this.toolsWrap = wrap;
      wrap.add(tools, BorderLayout.NORTH);
      wrap.add(infoPanel, BorderLayout.SOUTH);

      // never mirrored: the time axis of the leads and of the overview runs left to right
      JPanel center = GuiUtils.fixOrientation(new JPanel(new BorderLayout()));
      this.overviewPanel = new OverviewPanel(this, scrollPane.getViewport(), pane);
      overviewPanel.setVisible(seconds > OverviewPanel.MIN_SECONDS);
      center.add(overviewPanel, BorderLayout.NORTH);
      center.add(scrollPane, BorderLayout.CENTER);
      this.voltageMap = null;
      if (mapVisible && isMapAvailable()) {
        this.voltageMap = new VoltageMap();
        List<String> electrodes = new ArrayList<>();
        for (ChannelDefinition c : mapChannels) {
          electrodes.add(c.getTitle());
        }
        voltageMap.setElectrodes(electrodes);
        center.add(voltageMap, BorderLayout.EAST); // absolute side: beside the traces
      }

      this.add(wrap, BorderLayout.NORTH);
      this.add(center, BorderLayout.CENTER);
    }
    updateMarkersTable();
    this.currentAttributes = attributes;
    readObjectAnnotations(attributes);
    if (annotationTool != null) {
      annotationTool.readAnnotations(attributes, multiplexGroup);
    }
    applyAnnotations();
  }

  /**
   * A channel of a recording displayed as traces: named by its label, a number appended when the
   * name is already taken (the rows are keyed by name), its voltage in microvolts. A body position
   * channel without sensitivity holds the enumerated positions.
   */
  private ChannelDefinition traceChannel(Attributes def, int index, java.util.Set<String> titles) {
    String title = ChannelDefinition.title(def);
    if (!StringUtil.hasText(title)) {
      title = Messages.getString("WaveView.channel") + " " + (index + 1);
    }
    String unique = title;
    for (int n = 2; !titles.add(unique.toUpperCase()); n++) {
      unique = title + " (" + n + ")";
    }
    ChannelDefinition channel = new ChannelDefinition(def, index, unique);
    channel.setMicrovolts(true);
    channel.setType(
        ChannelType.of(profile, currentGroupLabel, unique, channel.isCalibratedVoltage()));
    if (profile == WaveProfile.BODY_POSITION && !channel.isCalibrated()) {
      channel.setValueLabels(BodyPosition.labels());
    }
    return channel;
  }

  /**
   * The usual amplitude in microvolts of the voltage traces, the median over the channels so that
   * one noisy channel does not set the scale. For an EEG the amplitude of a channel is five
   * standard deviations of its first {@link #TRACE_SCAN_SECONDS} seconds (or its peak when
   * smaller): the background fills the rows and a rare transient is cut at the edge of its row.
   * Elsewhere it is the peak: the bursts of an EMG or the saccades of an EOG are the signal.
   */
  private double usualTraceExtent() {
    WaveDataReadable db = waveData;
    if (db == null) {
      return 0;
    }
    int count =
        (int)
            Math.min(
                Math.min(sampleNumber, TRACE_SCAN_SAMPLES),
                (long) TRACE_SCAN_SECONDS * Math.max(1, samplesPerSecond));
    if (count <= 0) {
      return 0;
    }
    boolean eeg = profile == WaveProfile.ROUTINE_EEG || profile == WaveProfile.SLEEP_EEG;
    int[] raw = new int[count];
    List<Double> extents = new ArrayList<>();
    for (ChannelDefinition c : channels) {
      if (!c.isCalibratedVoltage()) {
        continue;
      }
      db.readRaw(0, count, c, raw);
      double sum = 0;
      for (int i = 0; i < count; i++) {
        sum += raw[i];
      }
      double mean = sum / count;
      double squares = 0;
      for (int i = 0; i < count; i++) {
        double d = raw[i] - mean;
        squares += d * d;
      }
      double deviation = Math.sqrt(squares / count) * Math.abs(c.getAmplitudeUnitScalingFactor());
      double peak = Math.max(Math.abs(c.getMinValue()), Math.abs(c.getMaxValue()));
      double extent = eeg ? Math.min(peak, 5 * deviation) : peak;
      if (extent > 0) {
        extents.add(extent);
      }
    }
    if (extents.isEmpty()) {
      return 0;
    }
    extents.sort(null);
    return extents.get(extents.size() / 2);
  }

  /**
   * The heart rate estimated from lead II (or the first channel) over the first minute, baseline
   * removed and low-passed at 40 Hz; null when no regular beats are found.
   */
  private Double estimateHeartRate() {
    if (waveData == null || channels.isEmpty() || samplesPerSecond < 50) {
      return null;
    }
    ChannelDefinition reference = channels.get(0);
    for (ChannelDefinition c : channels) {
      if (Lead.II.equals(c.getLead())) {
        reference = c;
        break;
      }
    }
    if (!reference.isVoltage()) {
      return null;
    }
    int count = (int) Math.min(sampleNumber, (long) HEART_RATE_SECONDS * samplesPerSecond);
    int[] raw = new int[count];
    waveData.readRaw(0, count, reference, raw);
    double[] signal = new double[count];
    for (int i = 0; i < count; i++) {
      signal[i] = reference.toPhysical(raw[i]);
    }
    new SignalFilter(true, 40, 0).apply(signal, count, samplesPerSecond);
    try {
      return HeartRate.estimate(signal, samplesPerSecond);
    } catch (RuntimeException e) {
      LOGGER.warn("Heart rate estimate", e);
      return null;
    }
  }

  /** One label per item of the Waveform Sequence: its Multiplex Group Label and duration. */
  private void readMultiplexGroupLabels(Sequence waveformSeq) {
    multiplexGroupLabels.clear();
    groupFrequencies = new double[waveformSeq.size()];
    groupOffsets = new double[waveformSeq.size()];
    for (int i = 0; i < waveformSeq.size(); i++) {
      Attributes item = waveformSeq.get(i);
      groupFrequencies[i] = DicomUtils.getDoubleFromDicomElement(item, Tag.SamplingFrequency, 1.0);
      // Multiplex Group Time Offset is in milliseconds
      groupOffsets[i] = item.getDouble(Tag.MultiplexGroupTimeOffset, 0) / 1000;
      String label = item.getString(Tag.MultiplexGroupLabel);
      if (!StringUtil.hasText(label)) {
        label = Messages.getString("WaveView.group") + " " + (i + 1);
      }
      double frequency = DicomUtils.getDoubleFromDicomElement(item, Tag.SamplingFrequency, 0.0);
      int samples = DicomUtils.getIntegerFromDicomElement(item, Tag.NumberOfWaveformSamples, 0);
      if (frequency > 0 && samples > 0) {
        label += " (" + WaveFormats.SECONDS.format(samples / frequency) + ")";
      }
      multiplexGroupLabels.add(label);
    }
  }

  /** Whether the groups of the object can be displayed together: several groups of traces. */
  public boolean isAllGroupsAvailable() {
    return isTraceLayout() && multiplexGroupLabels.size() > 1;
  }

  /** The labels of the multiplex groups of the displayed object, in sequence order. */
  public List<String> getMultiplexGroupLabels() {
    return multiplexGroupLabels;
  }

  public int getMultiplexGroup() {
    return multiplexGroup;
  }

  /**
   * Displays another item of the Waveform Sequence (e.g. the median beat instead of the rhythm).
   */
  public void setMultiplexGroup(int index) {
    boolean all = index == ALL_GROUPS && isAllGroupsAvailable();
    if (index == multiplexGroup || (!all && (index < 0 || index >= multiplexGroupLabels.size()))) {
      return;
    }
    keepCalipers(multiplexGroup);
    this.multiplexGroup = index;
    this.pageStart = 0;
    try {
      displayECG(currentElement);
    } catch (Exception e) {
      LOGGER.error("Cannot display the multiplex group {}", index, e);
    }
    restoreCalipers(index);
    revalidate();
    repaint();
  }

  /** Keeps the calipers of the displayed leads, so that coming back to the group shows them. */
  private void keepCalipers(int group) {
    Map<Lead, List<Caliper>> kept = new HashMap<>();
    if (pane != null) {
      for (Component c : pane.getComponents()) {
        if (c instanceof LeadPanel lead && !lead.getCalipers().isEmpty()) {
          kept.put(lead.getChannels().getLead(), new ArrayList<>(lead.getCalipers()));
        }
      }
    }
    if (kept.isEmpty()) {
      groupCalipers.remove(group);
    } else {
      groupCalipers.put(group, kept);
    }
  }

  private void restoreCalipers(int group) {
    Map<Lead, List<Caliper>> kept = groupCalipers.remove(group);
    if (kept != null && pane != null) {
      for (Component c : pane.getComponents()) {
        if (c instanceof LeadPanel lead) {
          List<Caliper> list = kept.get(lead.getChannels().getLead());
          if (list != null) {
            lead.setCalipers(list);
          }
        }
      }
    }
    updateMarkersTable();
  }

  /** Rebuilds the markers coming from other objects (SR TCOORD items) after the model changed. */
  public void refreshAnnotations() {
    applyAnnotations();
  }

  /**
   * The temporal items of the object's Waveform Annotation Sequence: those with a Temporal Range
   * Type and sample positions, time offsets or date-times (numeric results and free text are listed
   * by the annotation tool instead).
   */
  private void readObjectAnnotations(Attributes attributes) {
    objectAnnotations.clear();
    Sequence seq =
        attributes == null ? null : attributes.getSequence(Tag.WaveformAnnotationSequence);
    if (seq == null) {
      return;
    }
    for (Attributes item : seq) {
      String type = item.getString(Tag.TemporalRangeType);
      if (!StringUtil.hasText(type)) {
        continue;
      }
      int[] positions = item.getInts(Tag.ReferencedSamplePositions);
      double[] offsets = item.getDoubles(Tag.ReferencedTimeOffsets);
      String[] dateTimes = item.getStrings(Tag.ReferencedDateTime);
      if ((positions == null || positions.length == 0)
          && (offsets == null || offsets.length == 0)
          && (dateTimes == null || dateTimes.length == 0)) {
        continue;
      }
      String label = null;
      Attributes name = item.getNestedDataset(Tag.ConceptNameCodeSequence);
      if (name != null) {
        label = name.getString(Tag.CodeMeaning);
      }
      if (!StringUtil.hasText(label)) {
        label = item.getString(Tag.UnformattedTextValue);
      }
      int[] channelRefs = item.getInts(Tag.ReferencedWaveformChannels);
      objectAnnotations.add(
          new WaveformAnnotation(
              label,
              type,
              positions == null || positions.length == 0 ? null : positions,
              offsets == null || offsets.length == 0 ? null : offsets,
              dateTimes == null || dateTimes.length == 0 ? null : dateTimes,
              channelRefs));
    }
  }

  /**
   * Draws the temporal annotations of the object and of the patient's {@link
   * WaveformAnnotationSource} elements (SR TCOORD items) on the matching leads, and lists the
   * external ones in the annotation tool.
   */
  private void applyAnnotations() {
    if (currentAttributes == null || pane == null) {
      return;
    }
    List<WaveformAnnotation> external = new ArrayList<>();
    if (series != null && series.getTagValue(TagW.ExplorerModel) instanceof DicomModel model) {
      MediaSeriesGroup patient = model.getParent(series, DicomModel.patient);
      String sopUID = currentAttributes.getString(Tag.SOPInstanceUID);
      for (WaveformAnnotationSource source :
          model.getSpecialElementsFromPatient(WaveformAnnotationSource.class, patient)) {
        external.addAll(source.getWaveformAnnotations(sopUID));
      }
    }
    Instant start = acquisitionStart(currentAttributes);
    // Stacked traces: an annotation over several channels is labelled on its first row only
    java.util.Set<WaveformAnnotation> labelled =
        isTraceLayout()
            ? java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>())
            : null;
    for (Component c : pane.getComponents()) {
      if (c instanceof LeadPanel lead) {
        List<LeadAnnotation> items = new ArrayList<>();
        for (WaveformAnnotation annotation : objectAnnotations) {
          if (appliesTo(annotation, lead.getChannels())) {
            boolean label = labelled == null || labelled.add(annotation);
            items.addAll(toLeadAnnotations(annotation, start, false, label));
          }
        }
        for (WaveformAnnotation annotation : external) {
          if (appliesTo(annotation, lead.getChannels())) {
            boolean label = labelled == null || labelled.add(annotation);
            items.addAll(toLeadAnnotations(annotation, start, true, label));
          }
        }
        lead.setAnnotations(items);
      }
    }
    // The events: every temporal annotation of the displayed group, in time order
    events.clear();
    for (int pass = 0; pass < 2; pass++) {
      for (WaveformAnnotation annotation : pass == 0 ? objectAnnotations : external) {
        boolean shown = false;
        for (ChannelDefinition channel : channels) {
          shown |= appliesTo(annotation, channel);
        }
        if (!shown) {
          continue;
        }
        for (LeadAnnotation item : toLeadAnnotations(annotation, start, pass == 1, true)) {
          double fs = Math.max(1, samplesPerSecond);
          events.add(new WaveEvent(item.start() / fs, item.end() / fs, item.label(), pass == 1));
        }
      }
    }
    java.util.Collections.sort(events);
    if (annotationTool != null) {
      List<Object[]> rows = new ArrayList<>();
      for (WaveformAnnotation annotation : external) {
        rows.add(new Object[] {annotation.label(), describe(annotation)});
      }
      annotationTool.setExternalAnnotations(rows);
      List<Object[]> eventRows = new ArrayList<>();
      for (WaveEvent event : events) {
        eventRows.add(new Object[] {event.time(), event.label() == null ? "" : event.label()});
      }
      annotationTool.setEvents(eventRows, this::goToEvent);
    }
  }

  /**
   * Whether an annotation refers to a channel a row shows: the recorded channel, or the electrodes
   * of a derivation (the active one only for a row against the average).
   */
  static boolean appliesTo(WaveformAnnotation annotation, ChannelDefinition channel) {
    List<ChannelDefinition> sources = channel.getSources();
    int count = sources.size() > 2 ? 1 : sources.size();
    for (int i = 0; i < count; i++) {
      ChannelDefinition source = sources.get(i);
      if (annotation.appliesToChannel(source.getGroup() + 1, source.getRecordedPosition() + 1)) {
        return true;
      }
    }
    return false;
  }

  /** The events of the displayed group, in time order. */
  public List<WaveEvent> getEvents() {
    return events;
  }

  /** Scrolls to an event of {@link #getEvents()}, a tenth of the view before its start. */
  public void goToEvent(int index) {
    if (index >= 0 && index < events.size()) {
      scrollToSeconds(Math.max(0, events.get(index).start() - getVisibleSeconds() / 10));
    }
  }

  // ---- montages ----------------------------------------------------------------------------

  /**
   * Replaces the recorded channels by the rows of the montage when one applies; marks the rows of
   * the bad channels and gives the rows their color.
   */
  private void applyMontage() {
    if (isMontageApplicable()) {
      if (montage == null && !montageName.isEmpty()) {
        for (Montage candidate : getMontages()) {
          if (candidate != null && montageName.equals(candidate.name())) {
            montage = candidate;
          }
        }
      }
      montageName = "";
    } else {
      montage = null;
    }
    List<Montage.Resolved> rows =
        montage == null ? List.of() : montage.resolve(recordedChannels, badChannels);
    if (rows.isEmpty()) {
      for (ChannelDefinition c : channels) {
        c.setColor(
            badChannels.contains(Montage.electrode(c.getTitle())) ? BAD_CHANNEL_COLOR : null);
      }
      return;
    }
    MontageData data = new MontageData(waveData, rows);
    this.waveData = data;
    channels.clear();
    channels.addAll(data.getChannels());
    for (int i = 0; i < rows.size(); i++) {
      Montage.Resolved row = rows.get(i);
      Color color = null;
      if (row.bad()) {
        color = BAD_CHANNEL_COLOR;
      } else if (row.row().color() != null) {
        try {
          color = Color.decode(row.row().color());
        } catch (NumberFormatException e) {
          LOGGER.debug("Montage color {}", row.row().color());
        }
      }
      channels.get(i).setColor(color);
    }
  }

  /**
   * Gives the type SEEG to the channels of an EEG whose names are those of depth electrodes (see
   * {@link Seeg}): they get their own filters and a bipolar montage along the shafts.
   */
  private void markDepthElectrodes() {
    if (profile != WaveProfile.ROUTINE_EEG && profile != WaveProfile.SLEEP_EEG) {
      return;
    }
    List<String> names = new ArrayList<>();
    for (ChannelDefinition c : channels) {
      if (c.getType() == ChannelType.EEG) {
        names.add(c.getTitle());
      }
    }
    java.util.Set<String> contacts = new java.util.HashSet<>();
    Seeg.shafts(names).values().forEach(contacts::addAll);
    for (ChannelDefinition c : channels) {
      if (contacts.contains(c.getTitle())) {
        c.setType(ChannelType.SEEG);
      }
    }
  }

  // ---- electrode positions ------------------------------------------------------------------

  /** The positions of the electrodes loaded for the displayed recording, or null. */
  public ElectrodePositions getElectrodes() {
    return electrodes;
  }

  /** Whether electrode positions make sense for the recording: an EEG displayed as traces. */
  public boolean isElectrodesApplicable() {
    return profile == WaveProfile.ROUTINE_EEG || profile == WaveProfile.SLEEP_EEG;
  }

  private String electrodesKey() {
    String uid = currentAttributes == null ? null : currentAttributes.getString(Tag.SOPInstanceUID);
    return uid == null ? null : P_ELECTRODES + "." + uid;
  }

  /**
   * Loads the positions of the electrodes from a BIDS {@code *_electrodes.tsv} (with its {@code
   * *_coordsystem.json}) and remembers the file for this recording.
   *
   * @param assumeScannerSpace takes the positions as scanner coordinates of the image of the
   *     patient although the file does not declare the ScanRAS system
   * @throws IllegalStateException when the file declares another system and it is not assumed
   */
  public ElectrodePositions loadElectrodes(java.nio.file.Path file, boolean assumeScannerSpace)
      throws IOException {
    ElectrodePositions positions = ElectrodePositions.read(file);
    if (!positions.isScannerSpace() && !assumeScannerSpace) {
      throw new IllegalStateException(String.valueOf(positions.system()));
    }
    this.electrodes = positions;
    Preferences p = preferences();
    String key = electrodesKey();
    if (p != null && key != null) {
      p.put(key, file.toAbsolutePath().toString());
      p.putBoolean(key + ".assumed", assumeScannerSpace); // NON-NLS
    }
    return positions;
  }

  /** Loads again the electrodes file remembered for the recording, when it is still there. */
  private void restoreElectrodes() {
    Preferences p = preferences();
    String key = electrodesKey();
    String path = p == null || key == null ? null : p.get(key, null);
    if (path == null || !isElectrodesApplicable()) {
      return;
    }
    try {
      java.nio.file.Path file = java.nio.file.Path.of(path);
      if (java.nio.file.Files.isRegularFile(file)) {
        ElectrodePositions positions = ElectrodePositions.read(file);
        if (positions.isScannerSpace() || p.getBoolean(key + ".assumed", false)) { // NON-NLS
          this.electrodes = positions;
        }
      }
    } catch (IOException | RuntimeException e) {
      LOGGER.warn("Cannot read the electrodes of {}", path, e);
    }
  }

  /**
   * The position of a row in the patient coordinate system (LPS, mm): its electrode, the middle of
   * its two electrodes for a bipolar row, its own electrode for a row against the average; null
   * when no position is known for it.
   */
  public double[] positionOf(ChannelDefinition channel) {
    if (electrodes == null || channel == null) {
      return null;
    }
    List<ChannelDefinition> sources = channel.getSources();
    int count = sources.size() > 2 ? 1 : sources.size();
    double[] sum = new double[3];
    for (int i = 0; i < count; i++) {
      double[] p = electrodes.position(sources.get(i).getTitle());
      if (p == null) {
        return null;
      }
      for (int k = 0; k < 3; k++) {
        sum[k] += p[k] / count;
      }
    }
    return sum;
  }

  /**
   * Shows the electrode of a row in the viewers of the images of the patient: every open viewer
   * that can show a position of the patient (the MPR moves its crosshair) is asked.
   *
   * @return the number of viewers that show it, or -1 when the row has no known position
   */
  public int locateElectrode(ChannelDefinition channel) {
    double[] p = positionOf(channel);
    if (p == null) {
      if (infoPanel != null && channel != null) {
        infoPanel.setLead(
            channel.getTitle() + ": " + Messages.getString("WaveView.no_position")); // NON-NLS
      }
      return -1;
    }
    Object pseudo =
        currentElement == null ? null : currentElement.getTagValue(TagW.PatientPseudoUID);
    int shown = 0;
    List<ViewerPlugin<?>> viewerPlugins = GuiUtils.getUICore().getViewerPlugins();
    synchronized (viewerPlugins) {
      for (ViewerPlugin<?> plugin : viewerPlugins) {
        if (plugin instanceof org.weasis.dicom.codec.PatientPositionTarget target
            && target.showPatientPosition(
                pseudo instanceof String uid ? uid : null, p[0], p[1], p[2])) {
          shown++;
        }
      }
    }
    if (infoPanel != null) {
      infoPanel.setLead(
          String.format(
              "%s: L %.1f  P %.1f  S %.1f mm%s", // NON-NLS
              channel.getTitle(),
              p[0],
              p[1],
              p[2],
              shown == 0 ? "  (" + Messages.getString("WaveView.no_image_view") + ")" : ""));
    }
    return shown;
  }

  // ---- voltage map --------------------------------------------------------------------------

  /**
   * Whether a map of the scalp potentials can be shown: a referential scalp EEG with at least four
   * electrodes of the 10-20 template that are not marked bad. Fills the channels of the map.
   */
  public boolean isMapAvailable() {
    mapChannels.clear();
    if (!isMontageApplicable()) {
      return false;
    }
    for (ChannelDefinition c : recordedChannels) {
      if (c.getType() == ChannelType.EEG
          && c.isCalibratedVoltage()
          && VoltageMap.hasPosition(c.getTitle())
          && !isBadChannel(c.getTitle())) {
        mapChannels.add(c);
      }
    }
    return mapChannels.size() >= 4;
  }

  public boolean isMapVisible() {
    return mapVisible;
  }

  /** Shows or hides the map of the scalp potentials at the cursor, beside the traces. */
  public void setMapVisible(boolean visible) {
    if (this.mapVisible != visible) {
      this.mapVisible = visible;
      redisplay();
    }
  }

  /**
   * The potentials of the map channels at a sample, in microvolts against their average, with the
   * display filters of the EEG applied.
   */
  double[] mapValues(int sample) {
    WaveDataReadable data = recordedData;
    double[] values = new double[mapChannels.size()];
    if (data == null || values.length == 0) {
      return values;
    }
    SignalFilter eeg = getFilter(ChannelType.EEG);
    int margin = eeg.isIdentity() ? 0 : Math.min(eeg.margin(samplesPerSecond), 1 << 14);
    int count = 2 * margin + 1;
    int[] raw = new int[count];
    double[] signal = new double[count];
    int last = data.getNbSamplesPerChannel() - 1;
    double mean = 0;
    for (int k = 0; k < values.length; k++) {
      ChannelDefinition c = mapChannels.get(k);
      data.readRaw(sample - margin, count, c, raw);
      for (int i = 0; i < count; i++) {
        int index = sample - margin + i;
        // beyond the ends the first or the last sample is repeated: no step for the filters
        int value =
            index < 0
                ? data.getRawSample(0, c)
                : index > last ? data.getRawSample(last, c) : raw[i];
        signal[i] = c.toAbsolute(value);
      }
      eeg.apply(signal, count, samplesPerSecond);
      values[k] = signal[margin];
      mean += values[k] / values.length;
    }
    for (int k = 0; k < values.length; k++) {
      values[k] -= mean;
    }
    return values;
  }

  /** Tells the sample under the cursor (negative: none), which the map follows. */
  public void setCursorSample(int sample) {
    double time = sample < 0 ? Double.NaN : sample / Math.max(1e-9, samplingFrequency);
    WaveView other = peer();
    if (other != null) {
      other.setLinkedCursor(time);
    }
    if (voltageMap != null && sample >= 0 && sample < sampleNumber) {
      voltageMap.setValues(
          mapValues(sample), WaveEvent.clock(sample / (double) Math.max(1, samplesPerSecond)));
    }
  }

  /** Whether the recording can be shown through a montage: a referential EEG. */
  public boolean isMontageApplicable() {
    return (profile == WaveProfile.ROUTINE_EEG || profile == WaveProfile.SLEEP_EEG)
        && Montage.isReferential(recordedChannels);
  }

  /** The montage displayed, or null for the channels as recorded. */
  public Montage getMontage() {
    return montage;
  }

  /** The channels as recorded, whatever the montage displays. */
  public List<ChannelDefinition> getRecordedChannels() {
    return recordedChannels;
  }

  /** The file of the montages of the user. */
  public java.nio.file.Path getMontageFile() {
    String plugInId = GuiUtils.getUICore().getPluginManager().getPluginId(this.getClass());
    return BundlePreferences.getFileInDataFolder(plugInId, MontageStore.FILE_NAME);
  }

  /**
   * The montages that apply to the recording: the average reference, the bipolar ones whose
   * electrodes it holds, then those of the user that give at least one row.
   */
  public List<Montage> getMontages() {
    List<Montage> list = new ArrayList<>();
    list.add(Montage.average(Messages.getString("Montage.average"), recordedChannels));
    Montage banana =
        Montage.bipolar(
            Messages.getString("Montage.double_banana"), Montage.DOUBLE_BANANA, recordedChannels);
    if (banana != null) {
      list.add(banana);
    }
    Montage transverse =
        Montage.bipolar(
            Messages.getString("Montage.transverse"), Montage.TRANSVERSE, recordedChannels);
    if (transverse != null) {
      list.add(transverse);
    }
    List<String> names = new ArrayList<>();
    for (ChannelDefinition c : recordedChannels) {
      names.add(c.getTitle());
    }
    Montage depth = Seeg.bipolar(Messages.getString("Montage.seeg_bipolar"), names);
    if (depth != null) {
      list.add(depth);
    }
    for (Montage user : MontageStore.load(getMontageFile())) {
      if (!user.resolve(recordedChannels, java.util.Set.of()).isEmpty()) {
        list.add(user);
      }
    }
    return list;
  }

  /** Displays the recording through a montage, or as recorded for null; the time is kept. */
  public void setMontage(Montage montage) {
    this.montage = montage;
    this.montageName = "";
    redisplay();
  }

  /** Whether a channel is marked bad: left out of the average, its rows grayed. */
  public boolean isBadChannel(String channelName) {
    return badChannels.contains(Montage.electrode(channelName));
  }

  /** Marks or clears a bad channel for the displayed recording and displays it again. */
  public void setBadChannel(String channelName, boolean bad) {
    String key = Montage.electrode(channelName);
    if (bad ? badChannels.add(key) : badChannels.remove(key)) {
      redisplay();
    }
  }

  /** Builds the display again (another montage, other bad channels), at the same time. */
  private void redisplay() {
    if (currentElement == null) {
      return;
    }
    holdTime();
    groupCalipers.clear();
    try {
      displayECG(currentElement);
    } catch (Exception e) {
      LOGGER.error("Cannot display the waveform again", e);
    }
    revalidate();
    repaint();
  }

  /** The lead annotations of one item: points, or segments when the range type pairs positions. */
  private List<LeadAnnotation> toLeadAnnotations(
      WaveformAnnotation annotation, Instant start, boolean external, boolean labelled) {
    String label = labelled ? annotation.label() : null;
    List<Integer> indexes = toSampleIndexes(annotation, start);
    List<LeadAnnotation> items = new ArrayList<>();
    String type = annotation.temporalRangeType();
    boolean segments = "SEGMENT".equals(type) || "MULTISEGMENT".equals(type); // NON-NLS
    if (segments && indexes.size() >= 2) {
      for (int i = 0; i + 1 < indexes.size(); i += 2) {
        int a = indexes.get(i);
        int b = indexes.get(i + 1);
        items.add(new LeadAnnotation(Math.min(a, b), Math.max(a, b), label, external));
      }
    } else {
      for (int index : indexes) {
        items.add(new LeadAnnotation(index, index, label, external));
      }
    }
    return items;
  }

  /** The 0-based sample indexes of an annotation, whatever its temporal encoding. */
  List<Integer> toSampleIndexes(WaveformAnnotation annotation, Instant start) {
    List<Integer> indexes = new ArrayList<>();
    if (annotation.samplePositions() != null) {
      // Sample numbers start at 1 and count the samples of the group the annotation refers to
      double scale = 1;
      double shift = 0;
      if (multiplexGroup == ALL_GROUPS) {
        int[] reference = annotation.channels();
        int g = reference.length >= 2 && reference[0] > 0 ? reference[0] - 1 : 0;
        if (g < groupFrequencies.length && groupFrequencies[g] > 0) {
          scale = samplingFrequency / groupFrequencies[g];
          shift = groupOffsets[g] * samplingFrequency;
        }
      }
      for (int position : annotation.samplePositions()) {
        indexes.add((int) Math.round((position - 1) * scale + shift));
      }
    } else if (annotation.timeOffsets() != null) {
      for (double seconds : annotation.timeOffsets()) {
        indexes.add((int) Math.round(seconds * samplesPerSecond));
      }
    } else if (annotation.dateTimes() != null && start != null) {
      for (String dt : annotation.dateTimes()) {
        Instant instant = toInstant(TagD.getDicomDateTime(dt));
        if (instant != null) {
          double seconds = Duration.between(start, instant).toNanos() / 1e9;
          indexes.add((int) Math.round(seconds * samplesPerSecond));
        }
      }
    }
    return indexes;
  }

  /** Start of the displayed multiplex group: Acquisition DateTime plus its time offset. */
  private Instant acquisitionStart(Attributes attributes) {
    Instant start = toInstant(TagD.getDicomDateTime(attributes.getString(Tag.AcquisitionDateTime)));
    if (start == null) {
      return null;
    }
    Sequence seq = attributes.getSequence(Tag.WaveformSequence);
    // Every group together: the time axis starts with the acquisition
    Attributes group =
        seq == null || multiplexGroup < 0 || multiplexGroup >= seq.size()
            ? null
            : seq.get(multiplexGroup);
    double offsetMs = group == null ? 0 : group.getDouble(Tag.MultiplexGroupTimeOffset, 0);
    return start.plusNanos(Math.round(offsetMs * 1_000_000));
  }

  private static Instant toInstant(Temporal temporal) {
    if (temporal instanceof ZonedDateTime zoned) {
      return zoned.toInstant();
    }
    if (temporal instanceof OffsetDateTime offset) {
      return offset.toInstant();
    }
    if (temporal instanceof LocalDateTime local) {
      return local.atZone(ZoneId.systemDefault()).toInstant();
    }
    return null;
  }

  /** The band of a trace filter, e.g. "0.5-70 Hz notch 50 Hz". */
  static String describe(SignalFilter f) {
    StringBuilder text = new StringBuilder();
    if (f.highPassHz() > 0 || f.lowPassHz() > 0) {
      text.append(f.highPassHz() > 0 ? WaveFormats.VALUE.format(f.highPassHz()) : "0")
          .append('-')
          .append(f.lowPassHz() > 0 ? WaveFormats.VALUE.format(f.lowPassHz()) : "\u221e")
          .append(" Hz"); // NON-NLS
    }
    if (f.notchHz() > 0) {
      text.append(text.isEmpty() ? "" : " ")
          .append("notch ") // NON-NLS
          .append(WaveFormats.VALUE.format(f.notchHz()))
          .append(" Hz"); // NON-NLS
    }
    return text.toString();
  }

  private static String describe(WaveformAnnotation annotation) {
    StringBuilder text = new StringBuilder(annotation.temporalRangeType());
    if (annotation.samplePositions() != null) {
      text.append(": ").append(Arrays.toString(annotation.samplePositions()));
    } else if (annotation.timeOffsets() != null) {
      text.append(": ").append(Arrays.toString(annotation.timeOffsets())).append(" s"); // NON-NLS
    } else if (annotation.dateTimes() != null) {
      text.append(": ").append(String.join(", ", annotation.dateTimes()));
    }
    return text.toString();
  }

  /**
   * Opens a multiplex group: its channels into {@code out} and its samples through a {@link
   * WaveformReader}. Native data is memory-mapped per window and T.261 streams (Supplement 253) are
   * decoded per frame sequence, so only the windows being displayed are in memory whatever the
   * length of the recording.
   */
  private WaveDataReadable openGroup(
      DicomMediaIO reader,
      Attributes dcm,
      int group,
      java.util.Set<String> titles,
      List<ChannelDefinition> out)
      throws IOException {
    this.currentGroupLabel = dcm.getString(Tag.MultiplexGroupLabel);
    int declared = DicomUtils.getIntegerFromDicomElement(dcm, Tag.NumberOfWaveformChannels, 0);
    Sequence chDefSeq = Optional.of(dcm.getSequence(Tag.ChannelDefinitionSequence)).get();
    List<ChannelDefinition> list = new ArrayList<>();
    for (int i = 0; i < chDefSeq.size(); i++) {
      Attributes def = chDefSeq.get(i);
      ChannelDefinition channel =
          profile.hasEcgTools() ? new ChannelDefinition(def, i) : traceChannel(def, i, titles);
      channel.setGroup(group);
      list.add(channel);
    }
    String tsuid = TagD.getTagValue(reader, Tag.TransferSyntaxUID, String.class);
    if (tsuid == null) {
      tsuid = UID.ExplicitVRLittleEndian;
    }
    WaveformReader waveformReader = WaveformReaders.open(dcm, tsuid);
    WaveformWindowData windowData = new WaveformWindowData(waveformReader);
    openData.add(windowData);
    // Once more of the recording is summarised, zoomed-out leads can be painted from the summary
    windowData.setSummaryListener(
        () ->
            GuiExecutor.execute(
                () -> {
                  if (pane != null && openData.contains(windowData)) {
                    pane.repaint();
                    if (overviewPanel != null) {
                      overviewPanel.repaint();
                    }
                  }
                }));
    for (ChannelDefinition channel : list) {
      channel.setRawOffset(windowData.rawOffset());
    }
    // Leads index the multiplexed samples by position: keep only the channels the data holds
    int dataChannels = windowData.getNbOfChannels();
    if (declared != dataChannels || list.size() != dataChannels) {
      LOGGER.warn(
          "Waveform channels mismatch: {} declared, {} definitions, {} in the data",
          declared,
          list.size(),
          dataChannels);
      if (list.size() > dataChannels) {
        list.subList(dataChannels, list.size()).clear();
      }
    }
    out.addAll(list);
    return windowData;
  }

  private void closeWaveData() {
    if (waveData != null) {
      waveData.close();
      waveData = null;
      recordedData = null;
      openData.clear();
    }
  }

  private void addChannelPanels() {
    for (ChannelDefinition channel : channels) {
      LeadPanel panel = new LeadPanel(this, waveData, channel);
      pane.add(channel.getTitle(), panel);

      Lead rhythm = Lead.rhythmOf(channel.getLead());
      if (rhythm != null) {
        LeadPanel strip =
            new LeadPanel(this, waveData, new ChannelDefinition(channel, rhythm.toString()));
        pane.add(rhythm.toString(), strip);
      }
    }
  }

  /** The smallest of 1, 2, 5 times a power of ten that is at least {@code value}. */
  static double niceCeil(double value) {
    if (value <= 0 || Double.isNaN(value) || Double.isInfinite(value)) {
      return 1;
    }
    double power = Math.pow(10, Math.floor(Math.log10(value)));
    for (double step : new double[] {1, 2, 5, 10}) {
      if (step * power >= value - 1e-9) {
        return step * power;
      }
    }
    return 10 * power;
  }

  /**
   * The amplitude range of the leads (sensitivity and baseline applied, in the display unit), from
   * the Channel Minimum / Maximum Value attributes when the object carries them, otherwise scanned
   * over at most {@link #MAX_SCAN_SECONDS} of signal so that opening a long recording never reads
   * it as a whole. A channel whose mean level exceeds its peak-to-peak span (a DC-coupled channel
   * with an electrode offset) is displayed around that level, which becomes its display offset.
   * Voltage channels share the millivolt grid; any other channel gets a round cell value so that
   * its range fills the same number of cells.
   */
  private void getMinMax(List<ChannelDefinition> channels) {
    WaveDataReadable db = waveData;
    if (db == null) {
      return;
    }
    double maxVoltage = 0;
    boolean anyVoltage = false;
    long scanLimit = (long) MAX_SCAN_SECONDS * samplesPerSecond;
    if (isTraceLayout()) {
      // Slow channels (a body position at 1 Hz, a respiration at 25 Hz) are short to read whole
      scanLimit = Math.max(scanLimit, TRACE_MIN_SCAN_SAMPLES);
    }
    int scanned = (int) Math.min(sampleNumber, scanLimit);
    int[] range = new int[2];
    for (int i = 0; i < channelNumber; i++) {
      ChannelDefinition c = channels.get(i);
      double min;
      double max;
      if (c.getStoredMinimum() != null && c.getStoredMaximum() != null) {
        min = c.toAbsolute(c.storedToRaw(c.getStoredMinimum()));
        max = c.toAbsolute(c.storedToRaw(c.getStoredMaximum()));
      } else {
        db.rawMinMax(0, scanned, c, range);
        min = c.toAbsolute(range[0]);
        max = c.toAbsolute(range[1]);
      }
      if (min > max) {
        double tmp = min;
        min = max;
        max = tmp;
      }
      double offset = 0;
      double level = db.rawMean(0, scanned, c);
      level = c.toAbsolute(level);
      if (Math.abs(level) > max - min) {
        offset = level;
        min -= offset;
        max -= offset;
      }
      c.setDisplayOffset(offset);
      c.setMinValue(c.toDisplay(min));
      c.setMaxValue(c.toDisplay(max));
      if (c.isCalibratedVoltage()) {
        anyVoltage = true;
        maxVoltage =
            Math.max(maxVoltage, Math.max(Math.abs(c.toDisplay(min)), Math.abs(c.toDisplay(max))));
      }
    }

    // Traces: four cells a row for the channels with a unit of their own, voltages follow the
    // sensitivity
    boolean trace = isTraceLayout();
    this.mvCells = anyVoltage && !trace ? Math.max(2, (int) Math.ceil(maxVoltage) * 2) : 4;
    for (int i = 0; i < channelNumber; i++) {
      ChannelDefinition c = channels.get(i);
      if (c.isCalibratedVoltage()) {
        c.setCellValue(1.0);
      } else {
        double extent = Math.max(Math.abs(c.getMinValue()), Math.abs(c.getMaxValue()));
        c.setCellValue(niceCeil(extent / (mvCells / 2.0)));
      }
    }
  }

  public void setSpeed(double mmPerSecond) {
    holdTime();
    this.waveLayoutManager.setPaperDefaultPending(false);
    this.waveLayoutManager.setSpeed(mmPerSecond);
    this.pane.revalidate();
    toPeer(p -> p.setSpeed(mmPerSecond));
  }

  /** The seconds of signal across the view, 0 when the time scale follows the speed. */
  public double getPageSeconds() {
    return waveLayoutManager == null ? 0 : waveLayoutManager.getPageSeconds();
  }

  /** Shows this many seconds of the traces across the view; paging then moves by that much. */
  public void setPageSeconds(double seconds) {
    holdTime();
    this.waveLayoutManager.setPageSeconds(seconds);
    this.pane.revalidate();
  }

  /** The trace rows sharing the height of the view, 0 for all of them. */
  public int getVisibleRows() {
    return waveLayoutManager == null ? 0 : waveLayoutManager.getVisibleRows();
  }

  /** Shows this many trace rows in the view, the others by scrolling (0: all of them). */
  public void setVisibleRows(int rows) {
    holdTime();
    this.waveLayoutManager.setVisibleRows(rows);
    this.pane.revalidate();
    if (traceLabels != null) {
      traceLabels.revalidate();
    }
  }

  /** Seconds moved by the arrow keys, or {@link #STEP_PAGE} / {@link #STEP_HALF_PAGE}. */
  public double getTimeStep() {
    return timeStep;
  }

  public void setTimeStep(double timeStep) {
    this.timeStep = timeStep;
  }

  /** The time step in seconds for the page currently displayed. */
  double timeStepSeconds() {
    return timeStepSeconds(timeStep, getVisibleSeconds());
  }

  /** A time step in seconds: itself, or its share of the page for the page steps. */
  static double timeStepSeconds(double timeStep, double visibleSeconds) {
    return timeStep > 0 ? timeStep : -timeStep * visibleSeconds;
  }

  /** The time in seconds at the left edge of the view. */
  public double getVisibleStartSeconds() {
    if (isPaperPaged()) {
      return pageStart;
    }
    double pps = getPixelsPerSecond();
    if (scrollPane == null || pps <= 0) {
      return 0;
    }
    int x = scrollPane.getViewport().getViewPosition().x - getGutterWidth();
    return Math.max(0, x / pps);
  }

  /** The seconds of signal the view shows at the current time scale. */
  public double getVisibleSeconds() {
    if (isPaperPaged()) {
      return Math.min(PAPER_PAGE_SECONDS, seconds - pageStart);
    }
    double pps = getPixelsPerSecond();
    return scrollPane == null || pps <= 0 ? 0 : scrollPane.getViewport().getWidth() / pps;
  }

  /** Scrolls the time by a number of seconds, forward or back. */
  public void scrollSeconds(double delta) {
    scrollToSeconds(getVisibleStartSeconds() + delta);
  }

  /**
   * Keeps the time at the left of the view while the layout follows a new time scale or row height:
   * the layout settles in a few passes (scroll bars appear, the viewport resizes), so the time is
   * held for a moment and applied at each resize of the traces.
   */
  private void holdTime() {
    if (!isTraceLayout() || scrollPane == null) {
      return;
    }
    if (Double.isNaN(anchorSeconds)) {
      anchorSeconds = getVisibleStartSeconds();
    }
    if (anchorRelease == null) {
      anchorRelease = new javax.swing.Timer(400, e -> anchorSeconds = Double.NaN);
      anchorRelease.setRepeats(false);
    }
    anchorRelease.restart();
  }

  /**
   * Paging keys of the traces, on the scroll pane so that they replace its own: the arrows move the
   * time by the step, Page Up / Down (or Shift and an arrow) by a page, Home / End go to the ends.
   * The traces are laid out again when the viewport resizes, since their page and their rows are
   * shares of it.
   */
  private void installTraceNavigation() {
    bindNavigation("LEFT", () -> navigate(-1, 0)); // NON-NLS
    bindNavigation("RIGHT", () -> navigate(1, 0)); // NON-NLS
    bindNavigation("shift LEFT", () -> navigate(-10, 0)); // NON-NLS
    bindNavigation("shift RIGHT", () -> navigate(10, 0)); // NON-NLS
    bindNavigation("PAGE_UP", () -> navigate(-10, 0)); // NON-NLS
    bindNavigation("PAGE_DOWN", () -> navigate(10, 0)); // NON-NLS
    bindNavigation("HOME", () -> scrollToSeconds(0)); // NON-NLS
    bindNavigation("END", () -> scrollToSeconds(seconds)); // NON-NLS
    bindNavigation("UP", () -> navigate(0, 1)); // NON-NLS
    bindNavigation("DOWN", () -> navigate(0, -1)); // NON-NLS
    JPanel traces = pane;
    scrollPane.getViewport().addChangeListener(e -> updatePageInfo());
    scrollPane
        .getViewport()
        .addComponentListener(
            new ComponentAdapter() {
              @Override
              public void componentResized(ComponentEvent e) {
                if (pane == traces) {
                  traces.revalidate();
                }
              }
            });
    traces.addComponentListener(
        new ComponentAdapter() {
          @Override
          public void componentResized(ComponentEvent e) {
            if (pane != traces) {
              return;
            }
            int rowHeight = waveLayoutManager.getTraceRowHeight();
            if (rowHeight > 0) {
              scrollPane.getVerticalScrollBar().setUnitIncrement(rowHeight);
            }
            if (!Double.isNaN(anchorSeconds)) {
              scrollToSeconds(anchorSeconds);
            }
          }
        });
  }

  /** Seconds of an epoch of a sleep recording. */
  static final double EPOCH_SECONDS = 30;

  /**
   * Tells where the view is in the recording: the epoch of 30 s at its left for a sleep recording,
   * the page for the other traces when a page length is set, with the span of time displayed.
   */
  private void updatePageInfo() {
    if (infoPanel == null || scrollPane == null) {
      return;
    }
    if (!isTraceLayout()) {
      if (isPaperPaged()) {
        int[] page = pageOf(pageStart, PAPER_PAGE_SECONDS, seconds);
        infoPanel.setPage(
            Messages.getString("WaveView.page"),
            page[0]
                + " / "
                + page[1]
                + "   "
                + WaveEvent.clock(pageStart)
                + " \u2013 "
                + WaveEvent.clock(Math.min(seconds, pageStart + PAPER_PAGE_SECONDS)));
      } else {
        infoPanel.setPage(null, null);
      }
      return;
    }
    double start = getVisibleStartSeconds();
    double visible = getVisibleSeconds();
    if (visible <= 0 || seconds <= 0) {
      infoPanel.setPage(null, null);
      return;
    }
    String span =
        WaveEvent.clock(start) + " \u2013 " + WaveEvent.clock(Math.min(seconds, start + visible));
    double unit = profile == WaveProfile.SLEEP_EEG ? EPOCH_SECONDS : getPageSeconds();
    if (unit <= 0) {
      infoPanel.setPage(Messages.getString("WaveView.time_span"), span);
      return;
    }
    int[] page = pageOf(start, unit, seconds);
    infoPanel.setPage(
        Messages.getString(profile == WaveProfile.SLEEP_EEG ? "WaveView.epoch" : "WaveView.page"),
        page[0] + " / " + page[1] + "   " + span);
  }

  /** The 1-based page holding a time and the number of pages of a recording. */
  static int[] pageOf(double startSeconds, double pageSeconds, double totalSeconds) {
    int count = Math.max(1, (int) Math.ceil(totalSeconds / pageSeconds - 1e-9));
    int page = (int) Math.floor(startSeconds / pageSeconds + 1e-6) + 1;
    return new int[] {Math.max(1, Math.min(count, page)), count};
  }

  private void bindNavigation(String keys, Runnable action) {
    scrollPane
        .getInputMap(javax.swing.JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
        .put(javax.swing.KeyStroke.getKeyStroke(keys), keys);
    scrollPane
        .getActionMap()
        .put(
            keys,
            new javax.swing.AbstractAction() {
              @Override
              public void actionPerformed(java.awt.event.ActionEvent e) {
                action.run();
              }
            });
  }

  /**
   * Moves the traces: in time by the step ({@code dx} of ±1) or a page (±10), across the rows by
   * one ({@code dy} of ±1, up is positive). Nothing on ECG paper.
   */
  public void navigate(int dx, int dy) {
    if (!isTraceLayout() || scrollPane == null) {
      return;
    }
    if (Math.abs(dx) >= 10) {
      scrollPages(Integer.signum(dx));
    } else if (dx != 0) {
      scrollSeconds(dx * timeStepSeconds());
    }
    if (dy != 0) {
      java.awt.Point position = scrollPane.getViewport().getViewPosition();
      int rowHeight = Math.max(1, waveLayoutManager.getTraceRowHeight());
      int max = Math.max(0, pane.getHeight() - scrollPane.getViewport().getHeight());
      int y = position.y - Integer.signum(dy) * rowHeight;
      scrollPane
          .getViewport()
          .setViewPosition(new java.awt.Point(position.x, Math.max(0, Math.min(y, max))));
    }
  }

  public void setAmplitude(int mmPerMilliVolt) {
    this.waveLayoutManager.setPaperDefaultPending(false);
    this.waveLayoutManager.setAmplitude(mmPerMilliVolt);
    this.pane.revalidate();
    toPeer(p -> p.setAmplitude(mmPerMilliVolt));
  }

  public boolean isCabrera() {
    return cabrera;
  }

  /** Switches between the standard and the Cabrera lead sequences (see {@link Format}). */
  public void setCabrera(boolean cabrera) {
    if (this.cabrera != cabrera) {
      this.cabrera = cabrera;
      if (pane != null) {
        setFormat(currentFormat);
      }
      toPeer(p -> p.setCabrera(cabrera));
    }
  }

  public boolean isCalibrationPulse() {
    return calibrationPulse;
  }

  /** Shows or hides the 1 mV calibration pulse in a gutter left of every lead. */
  public void setCalibrationPulse(boolean calibrationPulse) {
    if (this.calibrationPulse != calibrationPulse) {
      this.calibrationPulse = calibrationPulse;
      if (pane != null) {
        pane.revalidate();
        pane.repaint();
      }
      toPeer(p -> p.setCalibrationPulse(calibrationPulse));
    }
  }

  public SignalFilter getFilter() {
    return filter;
  }

  /**
   * The display filters of a channel: those of its type for a trace (none for enumerated values),
   * the filters of the view on ECG paper.
   */
  public SignalFilter getFilter(ChannelDefinition channel) {
    if (!isTraceLayout() || channel == null) {
      return filter;
    }
    if (channel.isEnumerated()) {
      return SignalFilter.NONE;
    }
    return typeFilters.getOrDefault(channel.getType(), SignalFilter.NONE);
  }

  /** The display filters of the traces of a channel type. */
  public SignalFilter getFilter(ChannelType type) {
    return typeFilters.getOrDefault(type, SignalFilter.NONE);
  }

  /** Sets the display filters of the traces of a channel type and measures the calipers again. */
  public void setFilter(ChannelType type, SignalFilter filter) {
    typeFilters.put(type, filter == null ? SignalFilter.NONE : filter);
    filtersChanged();
  }

  /** The types of the displayed channels, in the order of {@link ChannelType}. */
  public List<ChannelType> getChannelTypes() {
    java.util.Set<ChannelType> types = java.util.EnumSet.noneOf(ChannelType.class);
    for (ChannelDefinition c : channels) {
      if (!c.isEnumerated()) {
        types.add(c.getType());
      }
    }
    return new ArrayList<>(types);
  }

  /** Sets the display filters of every lead and measures the calipers again. */
  public void setFilter(SignalFilter filter) {
    this.filter = filter == null ? SignalFilter.NONE : filter;
    filtersChanged();
    SignalFilter applied = this.filter;
    toPeer(p -> p.setFilter(applied));
  }

  private void filtersChanged() {
    if (pane != null) {
      for (Component c : pane.getComponents()) {
        if (c instanceof LeadPanel lead) {
          lead.remeasure();
        }
      }
      updateMarkersTable();
      pane.repaint();
    }
  }

  private Caliper.Kind caliperKind = Caliper.Kind.TIME;
  private String caliperLabel;
  private boolean calipersOnAllLeads = true;

  /** The kind of the calipers the next press creates (Ctrl forces an amplitude caliper). */
  public Caliper.Kind getCaliperKind() {
    return caliperKind;
  }

  public void setCaliperKind(Caliper.Kind kind) {
    this.caliperKind = kind == null ? Caliper.Kind.TIME : kind;
  }

  /** The label given to the next calipers (RR, PR, QRS, QT...), or null. */
  public String getCaliperLabel() {
    return caliperLabel;
  }

  public void setCaliperLabel(String label) {
    this.caliperLabel = label == null || label.isBlank() ? null : label;
  }

  /** Whether the time calipers of a lead are drawn as guides on every other lead. */
  public boolean isCalipersOnAllLeads() {
    return calipersOnAllLeads;
  }

  public void setCalipersOnAllLeads(boolean on) {
    this.calipersOnAllLeads = on;
    if (pane != null) {
      pane.repaint();
    }
  }

  /** The complete time calipers of the other leads, drawn as guides. */
  public List<Caliper> getTimeCalipersOfOtherLeads(LeadPanel lead) {
    List<Caliper> result = new ArrayList<>();
    if (pane == null) {
      return result;
    }
    for (Component c : pane.getComponents()) {
      if (c instanceof LeadPanel other && other != lead && other.isVisible()) {
        for (Caliper caliper : other.getCalipers()) {
          if (caliper.isTime() && !caliper.isEmpty()) {
            result.add(caliper);
          }
        }
      }
    }
    return result;
  }

  /** Width in pixels of the calibration gutter of every lead (0 when the pulse is hidden). */
  public int getGutterWidth() {
    if (!calibrationPulse || isTraceLayout()) {
      return 0;
    }
    double speed = getSpeed();
    if (speed == WaveLayoutManager.AUTO_SPEED) {
      // The speed is known after the layout only: keep room for the fastest one it may choose
      speed = WaveLayoutManager.maxAutoSpeed(currentFormat);
    }
    return (int) Math.round(gutterMillimeters(speed) * getPixelPerMm());
  }

  /**
   * The width in millimetres of the gutter at a paper speed: the 200 ms of the calibration pulse (5
   * mm at 25 mm/s, 10 mm at 50 mm/s) and its two margins, never less than 6 mm.
   */
  static double gutterMillimeters(double mmPerSecond) {
    return Math.max(GUTTER_MM, PULSE_SECONDS * mmPerSecond + 2 * PULSE_MARGIN_MM);
  }

  /** Screen pixels per millimetre of paper at the current zoom. */
  public double getPixelPerMm() {
    return WaveLayoutManager.pixelPerMm(zoomRatio);
  }

  /** Pixels of one second of signal at the current speed and zoom. */
  public double getPixelsPerSecond() {
    return waveLayoutManager == null ? 0 : waveLayoutManager.getPixelsPerSecond();
  }

  /** The title of the superimposed lead at a position, for the shared legend. */
  public String getOverlayTitle(int index) {
    if (waveLayoutManager != null) {
      List<LeadPanel> ordered = waveLayoutManager.getSortedComponents();
      if (index >= 0 && index < ordered.size()) {
        return ordered.get(index).getDisplayTitle();
      }
    }
    return "";
  }

  /** The profile of the displayed object: the kind of recording, see {@link WaveProfile}. */
  public WaveProfile getProfile() {
    return profile;
  }

  /** Whether the channels are displayed as traces, one row each, instead of on ECG paper. */
  public boolean isTraceLayout() {
    return profile.getLayout() == WaveProfile.Layout.TRACE;
  }

  /** Whether the ECG tools apply: heart rate, beats and intervals of the calipers. */
  public boolean hasEcgTools() {
    return profile.hasEcgTools();
  }

  /** The sensitivity chosen for the voltage traces in µV/mm, or {@link #AUTO_SENSITIVITY}. */
  public double getTraceSensitivitySetting() {
    return traceSensitivity;
  }

  /** Sets the microvolts per millimeter of the voltage traces ({@link #AUTO_SENSITIVITY}: auto). */
  public void setTraceSensitivity(double microvoltsPerMm) {
    this.traceSensitivity = microvoltsPerMm > 0 ? microvoltsPerMm : AUTO_SENSITIVITY;
    if (pane != null) {
      pane.repaint();
    }
    if (traceLabels != null) {
      traceLabels.repaint();
    }
  }

  /**
   * The microvolts per millimeter of the voltage traces: the chosen value, or the smallest of the
   * usual values at which the usual amplitude of the channels fits half a row.
   */
  public double getTraceSensitivity() {
    if (traceSensitivity > 0) {
      return traceSensitivity;
    }
    int rowHeight = waveLayoutManager == null ? 0 : waveLayoutManager.getTraceRowHeight();
    double halfRowMm = rowHeight / getPixelPerMm() / 2;
    return autoSensitivity(traceExtent, halfRowMm);
  }

  /** The usual sensitivities in µV/mm, in increasing order. */
  static final double[] SENSITIVITIES = {
    1, 2, 3, 5, 7, 10, 15, 20, 30, 50, 70, 100, 150, 200, 300, 500, 700, 1000, 2000, 5000
  };

  /** The smallest usual sensitivity at which an amplitude in microvolts fits a height in mm. */
  static double autoSensitivity(double microvolts, double millimeters) {
    if (microvolts <= 0 || millimeters <= 0) {
      return 10;
    }
    double needed = microvolts / millimeters;
    for (double sensitivity : SENSITIVITIES) {
      if (sensitivity >= needed - 1e-9) {
        return sensitivity;
      }
    }
    return niceCeil(needed);
  }

  /** The scale of a channel displayed as a trace, e.g. "7 µV/mm" or "±2 cmH2O"; may be empty. */
  public String getTraceScale(ChannelDefinition channel) {
    if (channel.isEnumerated()) {
      return "";
    }
    if (channel.isCalibratedVoltage()) {
      return WaveFormats.VALUE.format(getTraceSensitivity()) + " µV/mm"; // NON-NLS
    }
    return "±" + WaveFormats.value(channel.getCellValue() * mvCells / 2, channel.getDisplayUnit());
  }

  /** Whether the 12-lead formats and the Cabrera sequence apply to the displayed channels. */
  public boolean hasTwelveLeadFormats() {
    return profile.hasEcgTools() && channelNumber >= 12;
  }

  /** The heart rate estimated from the signal, or null. */
  public Double getHeartRate() {
    return heartRate;
  }

  public void setFormat(Format format) {
    currentFormat = format == null ? Format.DEFAULT : format;
    for (Component c : pane.getComponents()) {
      if (c instanceof LeadPanel lead) {
        lead.setInverted(cabrera && Lead.AVR.equals(lead.getChannels().getLead()));
      }
    }
    double column = currentFormat.getColumnSeconds();
    // A paper format shows 10 s: the page of a longer recording starts at pageStart
    double origin = isPaperPaged() ? pageStart : 0;
    List<LeadPanel> ordered = waveLayoutManager.getSortedComponents();
    int i = 0;
    for (LeadPanel lead : ordered) {
      if (lead.getChannels().getLead().isRhythm()) {
        lead.setTime(column < 0 ? 0 : origin, column < 0 ? Integer.MAX_VALUE : PAPER_PAGE_SECONDS);
      } else if (column < 0) {
        lead.setTime(0, Integer.MAX_VALUE);
      } else {
        int columns = currentFormat.getXlayoutSize();
        lead.setTime(origin + (i % columns) * column, column);
        i++;
      }
    }
    this.pane.revalidate();
    this.pane.repaint();
    if (overviewPanel != null) {
      overviewPanel.repaint();
    }
    updatePageInfo();
    Format applied = currentFormat;
    toPeer(
        p -> {
          if (applied == Format.DEFAULT
              || applied == Format.SUPERIMPOSED
              || p.hasTwelveLeadFormats()) {
            p.setFormat(applied);
          }
        });
  }

  /**
   * Whether the format shows the recording 10 s at a time: a paper format in columns on a recording
   * longer than its page.
   */
  public boolean isPaperPaged() {
    return !isTraceLayout()
        && currentFormat != null
        && currentFormat.getColumnSeconds() > 0
        && seconds > PAPER_PAGE_SECONDS + 0.5;
  }

  /** The first second of the page a paged paper format shows. */
  public double getPageStart() {
    return isPaperPaged() ? pageStart : 0;
  }

  /** Shows the page of a paged paper format holding a time; the pages start every 10 s. */
  public void setPageStart(double time) {
    if (!isPaperPaged() || pane == null) {
      return;
    }
    double start = pageStartOf(time, seconds);
    if (start != pageStart) {
      this.pageStart = start;
      setFormat(currentFormat);
      toPeer(p -> p.setPageStart(start));
    }
  }

  /** The start of the 10 s page holding a time, within a recording of {@code total} seconds. */
  static double pageStartOf(double time, double total) {
    double last = Math.floor(Math.max(0, total - 1e-6) / PAPER_PAGE_SECONDS) * PAPER_PAGE_SECONDS;
    double start = Math.floor(Math.max(0, time) / PAPER_PAGE_SECONDS + 1e-9) * PAPER_PAGE_SECONDS;
    return Math.min(start, last);
  }

  // ---- comparison ---------------------------------------------------------------------------

  /** Links two series shown side by side: their views share scale, format, filters and time. */
  static void link(Series<?> a, Series<?> b) {
    if (a != null && b != null && a != b) {
      unlink(a);
      unlink(b);
      LINKS.put(a, b);
      LINKS.put(b, a);
    }
  }

  private static void unlink(Series<?> series) {
    Series<?> other = LINKS.remove(series);
    if (other != null) {
      LINKS.remove(other);
    }
  }

  /** The view of the series this one is compared with, or null. */
  WaveView peer() {
    Series<?> other = series == null ? null : LINKS.get(series);
    if (other == null) {
      return null;
    }
    List<ViewerPlugin<?>> plugins = GuiUtils.getUICore().getViewerPlugins();
    synchronized (plugins) {
      for (ViewerPlugin<?> plugin : plugins) {
        if (plugin instanceof WaveContainer container
            && container.ecgView != null
            && container.ecgView != this
            && container.ecgView.series == other) {
          return container.ecgView;
        }
      }
    }
    return null;
  }

  /** Applies a change made here to the compared view, which does not send it back. */
  private void toPeer(java.util.function.Consumer<WaveView> change) {
    if (syncing) {
      return;
    }
    WaveView other = peer();
    if (other == null || other.pane == null || other.isTraceLayout() != isTraceLayout()) {
      return;
    }
    other.syncing = true;
    try {
      change.accept(other);
      other.refreshTools();
    } catch (RuntimeException e) {
      LOGGER.warn("Synchronizing the compared waveform", e);
    } finally {
      other.syncing = false;
    }
  }

  /** Takes the scale, the format and the filters of the view this one is compared with. */
  public void matchCompared() {
    WaveView other = peer();
    if (other == null || other.waveLayoutManager == null || waveLayoutManager == null) {
      return;
    }
    if (other.profile != profile) {
      return;
    }
    syncing = true;
    try {
      if (!isTraceLayout()) {
        setCabrera(other.cabrera);
        setCalibrationPulse(other.calibrationPulse);
        setFilter(other.filter);
        if (!other.waveLayoutManager.isPaperDefaultPending()) {
          setSpeed(other.getSpeed());
          setAmplitude(other.getAmplitude());
        }
        if (other.currentFormat == Format.DEFAULT
            || other.currentFormat == Format.SUPERIMPOSED
            || hasTwelveLeadFormats()) {
          setFormat(other.currentFormat);
        }
      }
    } finally {
      syncing = false;
    }
    refreshTools();
  }

  /** The viewport moved: the page indicator follows, and the compared view shows the same time. */
  private void viewportMoved() {
    if (syncing || pane == null || isPaperPaged()) {
      return;
    }
    double start = getVisibleStartSeconds();
    toPeer(
        p -> {
          if (!p.isPaperPaged() && Math.abs(p.getVisibleStartSeconds() - start) > 1e-3) {
            p.scrollToSeconds(start);
          }
        });
  }

  /** The sample of this recording at the time under the pointer of the compared view, or -1. */
  int getLinkedCursorSample() {
    if (Double.isNaN(linkedCursorSeconds)) {
      return -1;
    }
    long sample = Math.round(linkedCursorSeconds * samplingFrequency);
    return sample < 0 || sample >= sampleNumber ? -1 : (int) sample;
  }

  private void setLinkedCursor(double time) {
    int before = getLinkedCursorSample();
    this.linkedCursorSeconds = time;
    int after = getLinkedCursorSample();
    if (before != after && pane != null) {
      for (Component c : pane.getComponents()) {
        if (c instanceof LeadPanel lead && lead.isVisible()) {
          lead.repaintLine(before);
          lead.repaintLine(after);
        }
      }
    }
  }

  // ---- tools --------------------------------------------------------------------------------

  /** Rebuilds the controls above the leads after a change they did not make themselves. */
  public void refreshTools() {
    if (toolsWrap == null || toolsRefreshPending) {
      return;
    }
    toolsRefreshPending = true;
    javax.swing.SwingUtilities.invokeLater(
        () -> {
          toolsRefreshPending = false;
          if (toolsWrap != null && toolPanel != null && toolPanel.getParent() == toolsWrap) {
            toolsWrap.remove(toolPanel);
            this.toolPanel = new ToolPanel(this);
            toolsWrap.add(toolPanel, BorderLayout.NORTH);
            toolsWrap.revalidate();
            toolsWrap.repaint();
          }
        });
  }

  /** The layout chose the scale a new ECG opens with: the controls show it. */
  void scaleResolved() {
    refreshTools();
  }

  /** The QT correction listed first with the intervals and carried by a report. */
  public QtcFormula getQtcFormula() {
    return qtcFormula;
  }

  public void setQtcFormula(QtcFormula formula) {
    this.qtcFormula = formula == null ? QtcFormula.BAZETT : formula;
    Settings.set(WaveSettings.QTC_FORMULA, qtcFormula.name().toLowerCase(java.util.Locale.ROOT));
    updateMarkersTable();
  }

  /** The paper of the screen: light, dark, or as the theme. */
  public WavePalette.Tone getPaperTone() {
    return paperTone;
  }

  public void setPaperTone(WavePalette.Tone tone) {
    this.paperTone = tone == null ? WavePalette.Tone.THEME : tone;
    Settings.set(WaveSettings.PAPER_TONE, paperTone.name().toLowerCase(java.util.Locale.ROOT));
    repaint();
  }

  /** The colors of the leads: those of the screen, the light paper for a file or a printer. */
  WavePalette palette() {
    if (lightRendering || paperRendering) {
      return WavePalette.LIGHT;
    }
    return WavePalette.of(paperTone, com.formdev.flatlaf.FlatLaf.isLafDark());
  }

  // ---- calipers of the session ----------------------------------------------------------------

  private String sessionKey() {
    return currentAttributes == null ? null : currentAttributes.getString(Tag.SOPInstanceUID);
  }

  /** Keeps the calipers of the displayed object for the session. */
  private void keepSessionCalipers() {
    String key = sessionKey();
    if (key == null || pane == null) {
      return;
    }
    keepCalipers(multiplexGroup);
    if (groupCalipers.isEmpty()) {
      SESSION_CALIPERS.remove(key);
    } else {
      SESSION_CALIPERS.put(key, new HashMap<>(groupCalipers));
    }
  }

  /** Shows again the calipers drawn on the object earlier in the session. */
  private void restoreSessionCalipers() {
    String key = sessionKey();
    Map<Integer, Map<Lead, List<Caliper>>> kept = key == null ? null : SESSION_CALIPERS.get(key);
    if (kept != null) {
      groupCalipers.putAll(kept);
      restoreCalipers(multiplexGroup);
    }
  }

  /** The interval summary of the calipers drawn on the displayed leads. */
  public IntervalSummary getIntervalSummary() {
    if (waveLayoutManager == null || !profile.hasEcgTools()) {
      return IntervalSummary.EMPTY;
    }
    List<Caliper> all = new ArrayList<>();
    for (LeadPanel lead : waveLayoutManager.getSortedComponents()) {
      all.addAll(lead.getCalipers());
    }
    return IntervalSummary.of(all, heartRate);
  }

  /** The lead panels in reading order, empty before a series is displayed. */
  public List<LeadPanel> getLeadPanels() {
    return waveLayoutManager == null ? List.of() : waveLayoutManager.getSortedComponents();
  }

  /** The exact sampling frequency of the displayed samples, in Hz. */
  public double getSamplingFrequency() {
    return samplingFrequency;
  }

  /** The attributes of the displayed object, or null. */
  public Attributes getDicomObject() {
    return currentAttributes;
  }

  public int getChannelNumber() {
    return channelNumber;
  }

  public int getMvCells() {
    return mvCells;
  }

  public double getSeconds() {
    return seconds;
  }

  public int getSamplesPerSecond() {
    return samplesPerSecond;
  }

  public Format getCurrentFormat() {
    return currentFormat;
  }

  public double getSpeed() {
    if (waveLayoutManager != null) {
      return waveLayoutManager.getSpeed();
    }
    return WaveLayoutManager.AUTO_SPEED;
  }

  public int getAmplitude() {
    if (waveLayoutManager != null) {
      return waveLayoutManager.getAmplitude();
    }
    return WaveLayoutManager.AUTO_AMPLITUDE;
  }

  public InfoPanel getInfoPanel() {
    return infoPanel;
  }

  /** The channels of the displayed multiplex group. */
  public List<ChannelDefinition> getChannels() {
    return channels;
  }

  /** The samples of the displayed multiplex group, or null before a series is displayed. */
  public WaveDataReadable getWaveData() {
    return waveData;
  }

  /** The panel holding the leads, or null before a series is displayed. */
  JPanel getLeadPane() {
    return pane;
  }

  /** Scrolls the leads so that the given time is at the left of the viewport. */
  public void scrollToSeconds(double time) {
    if (scrollPane == null || pane == null || seconds <= 0) {
      return;
    }
    if (isPaperPaged()) {
      setPageStart(time);
      return;
    }
    int gutter = getGutterWidth();
    int x = gutter + (int) Math.round(time * getPixelsPerSecond());
    int max = Math.max(0, pane.getWidth() - scrollPane.getViewport().getWidth());
    scrollPane
        .getViewport()
        .setViewPosition(
            new java.awt.Point(
                Math.max(0, Math.min(x, max)), scrollPane.getViewport().getViewPosition().y));
  }

  /** Scrolls by a share of the viewport width (1 = one page forward, -1 = one page back). */
  public void scrollPages(double pages) {
    if (scrollPane == null || pane == null) {
      return;
    }
    if (isPaperPaged()) {
      setPageStart(pageStart + Math.signum(pages) * PAPER_PAGE_SECONDS);
      return;
    }
    java.awt.Point position = scrollPane.getViewport().getViewPosition();
    int width = scrollPane.getViewport().getWidth();
    int max = Math.max(0, pane.getWidth() - width);
    int x = (int) Math.round(position.x + pages * width);
    scrollPane
        .getViewport()
        .setViewPosition(new java.awt.Point(Math.max(0, Math.min(x, max)), position.y));
  }

  /** Width in pixels of an exported page: the leads as laid out. */
  public int getPageWidth() {
    return pane == null ? 0 : labelsWidth() + pane.getWidth();
  }

  /** Width in pixels of the column of channel names left of the traces, 0 on ECG paper. */
  private int labelsWidth() {
    return traceLabels == null ? 0 : traceLabels.getPreferredSize().width;
  }

  /** Height in pixels of an exported page: the patient header above the leads. */
  public int getPageHeight() {
    return pane == null ? 0 : pane.getHeight() + HEADER_HEIGHT;
  }

  /** Paints the patient header and the leads at their current size, pixel units. */
  public void paintPage(Graphics2D g2d) {
    if (pane == null) {
      return;
    }
    AffineTransform transform = g2d.getTransform();
    // A file or a printed page is on light paper, whatever the screen shows
    boolean wasLight = lightRendering;
    lightRendering = true;
    try {
      g2d.setColor(Color.WHITE);
      g2d.fillRect(0, 0, getPageWidth(), HEADER_HEIGHT);
      printHeader(g2d, getPageWidth() / 2);
      g2d.translate(0, HEADER_HEIGHT);
      if (traceLabels != null) {
        traceLabels.paintLabels(g2d, pane.getHeight());
        g2d.translate(labelsWidth(), 0);
      }
      boolean wasBuffered = ExportImage.disableDoubleBuffering(pane);
      // The page is white where no lead is drawn, not the color of the theme
      boolean opaque = pane.isOpaque();
      pane.setOpaque(false);
      try {
        pane.paint(g2d);
      } finally {
        pane.setOpaque(opaque);
        ExportImage.restoreDoubleBuffering(pane, wasBuffered);
      }
    } finally {
      lightRendering = wasLight;
      g2d.setTransform(transform);
    }
  }

  /**
   * Prints the page at the paper scale when it fits (one screen millimetre is one printed
   * millimetre, so 25 mm/s and 10 mm/mV stay true), scaled down to the page otherwise.
   */
  public void printWave(Graphics2D g2d, PageFormat f) {
    if ((f == null) || (g2d == null) || pane == null) {
      return;
    }
    double pointsPerPixel = 72.0 / 25.4 / getPixelPerMm();
    double headerPoints = HEADER_HEIGHT * pointsPerPixel;
    double canvasWidth = getPageWidth();
    double canvasHeight = pane.getHeight();
    double fit =
        Math.min(
            f.getImageableWidth() / canvasWidth,
            (f.getImageableHeight() - headerPoints) / canvasHeight);
    double scale = Math.min(pointsPerPixel, fit);

    AffineTransform originalTransform = g2d.getTransform();
    g2d.translate(f.getImageableX(), f.getImageableY());
    g2d.scale(scale, scale);
    // On paper the grid sits on the white of the sheet: neither the panel nor the leads fill
    boolean opaque = pane.isOpaque();
    paperRendering = true;
    pane.setOpaque(false);
    try {
      paintPage(g2d);
    } finally {
      pane.setOpaque(opaque);
      paperRendering = false;
      g2d.setTransform(originalTransform);
    }
  }

  /** Whether the leads are being drawn for a printed page; see {@link #printWave}. */
  boolean isPaperRendering() {
    return paperRendering;
  }

  private void printHeader(Graphics2D g2, int midWidth) {
    DataExplorerView dicomView = GuiUtils.getUICore().getExplorerPlugin(DicomExplorer.NAME);
    DicomModel model = null;
    if (dicomView != null) {
      model = (DicomModel) dicomView.getDataExplorerModel();
    }
    if (model != null) {
      MediaSeriesGroup study = model.getParent(series, DicomModel.study);
      MediaSeriesGroup patient = model.getParent(series, DicomModel.patient);

      DicomSpecialElement dcm =
          DicomModel.getFirstSpecialElement(series, DicomSpecialElement.class);
      if (dcm != null && patient != null && study != null) {
        g2.setColor(Color.black);
        // The application font, a real one: a print job spaces the letters of a logical font
        // unevenly
        g2.setFont(PrintFonts.font(Font.PLAIN, 11f));
        FontMetrics fontMetrics = g2.getFontMetrics();
        final int fontHeight = fontMetrics.getHeight();
        float drawY = fontHeight;
        TagW patNameTag = TagD.get(Tag.PatientName);
        g2.drawString(
            patNameTag.getFormattedTagValue(
                IdentityMask.maskValue(patNameTag, patient.getTagValue(patNameTag)), null),
            0,
            drawY);
        StringBuilder studyDate =
            new StringBuilder(
                new TagView(
                        TagD.getTagFromIDs(
                            Tag.AcquisitionDate,
                            Tag.ContentDate,
                            Tag.DateOfSecondaryCapture,
                            Tag.SeriesDate,
                            Tag.StudyDate))
                    .getFormattedText(dcm));
        studyDate.append(" - ");
        studyDate.append(
            new TagView(
                    TagD.getTagFromIDs(
                        Tag.AcquisitionTime,
                        Tag.ContentTime,
                        Tag.TimeOfSecondaryCapture,
                        Tag.SeriesTime,
                        Tag.StudyTime))
                .getFormattedText(dcm));
        g2.drawString(studyDate.toString(), midWidth, drawY);
        drawY += fontHeight;

        TagW patBirthTag = TagD.get(Tag.PatientBirthDate);
        StringBuilder birthDate =
            new StringBuilder(
                patBirthTag.getFormattedTagValue(
                    IdentityMask.maskValue(patBirthTag, patient.getTagValue(patBirthTag)), null));
        TagW patSexTag = TagD.get(Tag.PatientSex);
        birthDate.append(" - ");
        birthDate.append(
            patSexTag.getFormattedTagValue(
                IdentityMask.maskValue(patSexTag, patient.getTagValue(patSexTag)), null));
        g2.drawString(birthDate.toString(), 0, drawY);
        TagW studyDesTag = TagD.get(Tag.StudyDescription);
        g2.drawString(
            studyDesTag.getFormattedTagValue(
                IdentityMask.maskValue(studyDesTag, study.getTagValue(studyDesTag)),
                "$V:l$40$"), // NON-NLS
            midWidth,
            drawY);
        drawY += fontHeight;

        TagW patIDTag = TagD.get(Tag.PatientID);
        g2.drawString(
            patIDTag.getFormattedTagValue(
                IdentityMask.maskValue(patIDTag, patient.getTagValue(patIDTag)),
                "ID: $V"), // NON-NLS
            0,
            drawY);
        StringBuilder settings = new StringBuilder();
        settings.append(
            getSpeed() == WaveLayoutManager.AUTO_SPEED
                ? String.format("%.1f mm/s", getPixelsPerSecond() / getPixelPerMm()) // NON-NLS
                : String.format("%.0f mm/s", getSpeed())); // NON-NLS
        settings.append("  ");
        if (isTraceLayout()) {
          settings.append(WaveFormats.VALUE.format(getTraceSensitivity())).append(" µV/mm");
        } else {
          settings.append(
              getAmplitude() == WaveLayoutManager.AUTO_AMPLITUDE
                  ? "auto mm/mV" // NON-NLS
                  : getAmplitude() + " mm/mV"); // NON-NLS
        }
        if (isTraceLayout()) {
          for (ChannelType type : getChannelTypes()) {
            SignalFilter f = getFilter(type);
            if (!f.isIdentity()) {
              settings.append("  ").append(type).append(' ').append(describe(f)); // NON-NLS
            }
          }
        } else if (!filter.isIdentity()) {
          settings.append("  "); // NON-NLS
          if (filter.baseline()) {
            settings.append(Messages.getString("ToolPanel.baseline")).append(' ');
          }
          if (filter.lowPassHz() > 0) {
            settings.append(String.format("LP %.0f Hz ", filter.lowPassHz())); // NON-NLS
          }
          if (filter.notchHz() > 0) {
            settings.append(String.format("notch %.0f Hz", filter.notchHz())); // NON-NLS
          }
        }
        g2.drawString(settings.toString(), midWidth, drawY);
      }
    }
  }
}
