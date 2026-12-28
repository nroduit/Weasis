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

import jakarta.json.JsonArrayBuilder;
import jakarta.json.JsonObject;
import jakarta.json.JsonObjectBuilder;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.pf4j.Extension;
import org.weasis.core.api.command.AbstractVerb;
import org.weasis.core.api.command.CommandExtension;
import org.weasis.core.api.command.CommandFailure;
import org.weasis.core.api.command.OutputPath;
import org.weasis.core.api.command.Since;
import org.weasis.core.api.command.Term;
import org.weasis.core.api.command.ViewId;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.Series;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.core.ui.docking.ws.WorkspaceManager;
import org.weasis.core.ui.docking.ws.WorkspaceView;
import org.weasis.dicom.codec.TagD;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;

/** The {@code wave:} namespace: what a waveform viewer shows and what was measured on it. */
@Extension
@Command(
    name = "wave",
    description =
        "Waveforms (ECG, hemodynamic and electrophysiology recordings, EEG, EMG, EOG, respiration)"
            + " shown in the waveform viewer: the layout and scale of the leads, the display"
            + " filters, the calipers and the intervals they give, the comparison with a previous"
            + " ECG, and the export of the page or of the measurements.",
    subcommands = {
      WaveCommands.Info.class,
      WaveCommands.FormatVerb.class,
      WaveCommands.Cabrera.class,
      WaveCommands.Scale.class,
      WaveCommands.Filter.class,
      WaveCommands.GoTo.class,
      WaveCommands.MontageVerb.class,
      WaveCommands.Events.class,
      WaveCommands.CaliperVerb.class,
      WaveCommands.Summary.class,
      WaveCommands.Compare.class,
      WaveCommands.Export.class
    })
public class WaveCommands implements CommandExtension {

  @Override
  public String getNamespace() {
    return "wave"; // NON-NLS
  }

  @Override
  public List<Term> getTerms() {
    return List.of(
        Term.of("lead", "a channel of a waveform as displayed, by its name"), // NON-NLS
        Term.of("speed", "the time scale of the leads, in millimeters per second"), // NON-NLS
        Term.of(
            "amplitude", "the voltage scale of ECG paper, in millimeters per millivolt"), // NON-NLS
        Term.of(
            "sensitivity", "the voltage scale of traces, in microvolts per millimeter"), // NON-NLS
        Term.of(
            "baseline", // NON-NLS
            "the level a signal is read from: the slow wander of an ECG a display filter removes,"
                + " or the mean of the leading phases of a curve over time"),
        Term.of("highpass", "a display filter that removes the frequencies below its cut-off"),
        Term.of("lowpass", "a display filter that removes the frequencies above its cut-off"),
        Term.of("notch", "a display filter that removes the mains frequency"), // NON-NLS
        Term.of("qtc", "the QT interval corrected for the heart rate by a named formula"),
        Term.of("later", "a waveform acquired after the displayed one")); // NON-NLS
  }

  @Override
  public Object getCommandModel() {
    return this;
  }

  /** Selects the waveform viewer: an id from 'workspace:list', else the selected viewer. */
  public static class ViewerOptions {
    @Option(
        names = "--view",
        paramLabel = "<view-id>",
        description = "View id from 'workspace:list' (default: the selected view).")
    ViewId viewId;

    WaveContainer resolve() {
      WaveContainer container;
      if (viewId == null) {
        container =
            GuiUtils.getUICore()
                .getSelectedPlugin()
                .filter(WaveContainer.class::isInstance)
                .map(WaveContainer.class::cast)
                .orElseThrow(() -> new IllegalStateException("No waveform viewer selected"));
      } else {
        WorkspaceManager manager = GuiUtils.getUICore().getWorkspaceManager();
        if (manager == null) {
          throw new IllegalStateException("No workspace available");
        }
        container =
            manager
                .findView(viewId.value())
                .filter(WaveContainer.class::isInstance)
                .map(WaveContainer.class::cast)
                .orElseThrow(
                    () ->
                        CommandFailure.unknownHandle(
                            "Unknown waveform viewer id: " + viewId.value(),
                            "workspace:list")); // NON-NLS
      }
      WaveView view = container.getWaveView();
      if (view == null || view.getDicomObject() == null) {
        throw new IllegalStateException("The viewer shows no waveform");
      }
      return container;
    }
  }

  /** A verb that changes, or only reports, the display of a waveform viewer. */
  abstract static class DisplayVerb extends AbstractVerb {
    @Mixin ViewerOptions target;

    @Override
    protected void run() {
      print(
          GuiExecutor.invokeAndRethrow(
              () -> {
                WaveContainer container = target.resolve();
                apply(container.getWaveView());
                container.getWaveView().refreshTools();
                // The scale shown is known once the leads are laid out again
                container.validate();
                return state(container).toString();
              }));
    }

    /** Applies the arguments of the call; nothing when it has none. */
    abstract void apply(WaveView view);
  }

  // ---- state --------------------------------------------------------------------------------

  /** The state of a waveform viewer: the recording, its display and its measurements. */
  static JsonObject state(WaveContainer container) {
    WaveView view = container.getWaveView();
    JsonObjectBuilder target = JsonUtil.createObjectBuilder();
    if (container instanceof WorkspaceView workspaceView) {
      target.add("view", workspaceView.viewId()); // NON-NLS
    }
    Attributes dcm = view.getDicomObject();
    Series<?> series = view.getSeries();
    JsonObjectBuilder recording =
        JsonUtil.createObjectBuilder()
            .add("profile", view.getProfile().name().toLowerCase(Locale.ROOT)) // NON-NLS
            .add("seconds", round(view.getSeconds())) // NON-NLS
            .add("frequency", round(view.getSamplingFrequency())) // NON-NLS
            .add("channels", channels(view)); // NON-NLS
    String seriesUid =
        series == null ? null : TagD.getTagValue(series, Tag.SeriesInstanceUID, String.class);
    if (seriesUid != null) {
      recording.add("series", seriesUid); // NON-NLS
    }
    if (dcm != null && dcm.getString(Tag.SOPInstanceUID) != null) {
      recording.add("object", dcm.getString(Tag.SOPInstanceUID)); // NON-NLS
    }
    List<String> groups = view.getMultiplexGroupLabels();
    if (groups.size() > 1) {
      recording
          .add("groups", groups.size()) // NON-NLS
          .add("group", view.getMultiplexGroup() + 1); // NON-NLS
    }
    JsonObjectBuilder display =
        JsonUtil.createObjectBuilder()
            .add("layout", view.isTraceLayout() ? "trace" : "paper") // NON-NLS
            .add("start", round(view.getVisibleStartSeconds())) // NON-NLS
            .add(
                "visible", // NON-NLS
                round(
                    Math.min(
                        view.getVisibleSeconds(),
                        Math.max(0, view.getSeconds() - view.getVisibleStartSeconds()))))
            .add("paper", view.palette().dark() ? "dark" : "light"); // NON-NLS
    if (view.isTraceLayout()) {
      display
          .add("pageSeconds", round(view.getPageSeconds())) // NON-NLS
          .add("sensitivity", round(view.getTraceSensitivity())) // NON-NLS
          .add("rows", view.getVisibleRows()); // NON-NLS
      display.add(
          "montage", view.getMontage() == null ? "none" : montageId(view.getMontage())); // NON-NLS
      if (view.isMontageApplicable()) {
        JsonArrayBuilder montages = JsonUtil.createArrayBuilder().add("none"); // NON-NLS
        view.getMontages().forEach(m -> montages.add(montageId(m)));
        display.add("montages", montages); // NON-NLS
      }
      JsonObjectBuilder filters = JsonUtil.createObjectBuilder();
      for (ChannelType type : view.getChannelTypes()) {
        filters.add(typeId(type), filter(view.getFilter(type)));
      }
      display.add("filters", filters); // NON-NLS
      display.add("events", view.getEvents().size()); // NON-NLS
    } else {
      double pxPerMm = view.getPixelPerMm();
      display
          .add("format", formatName(view.getCurrentFormat())) // NON-NLS
          .add("cabrera", view.isCabrera()) // NON-NLS
          .add("calibrationPulse", view.isCalibrationPulse()) // NON-NLS
          .add("speed", scaleText(view.getSpeed())) // NON-NLS
          .add("amplitude", scaleText(view.getAmplitude())) // NON-NLS
          .add(
              "shownSpeed", // NON-NLS
              round(pxPerMm <= 0 ? 0 : view.getPixelsPerSecond() / pxPerMm))
          .add("paged", view.isPaperPaged()) // NON-NLS
          .add("filter", filter(view.getFilter())); // NON-NLS
    }
    JsonObjectBuilder json =
        JsonUtil.createObjectBuilder()
            .add("target", target) // NON-NLS
            .add("recording", recording) // NON-NLS
            .add("display", display) // NON-NLS
            .add("calipers", WaveMeasurements.calipers(view).size()); // NON-NLS
    if (view.getHeartRate() != null) {
      json.add("heartRate", round(view.getHeartRate())); // NON-NLS
    }
    WaveView compared = view.peer();
    if (compared != null && compared.getDicomObject() != null) {
      json.add("comparedWith", compared.getDicomObject().getString(Tag.SOPInstanceUID, ""));
    }
    return json.build();
  }

  private static JsonArrayBuilder channels(WaveView view) {
    JsonArrayBuilder array = JsonUtil.createArrayBuilder();
    for (LeadPanel lead : view.getLeadPanels()) {
      array.add(lead.getDisplayTitle());
    }
    return array;
  }

  /** The name a command gives a channel type: eeg, seeg, eog, emg, ecg, other. */
  static String typeId(ChannelType type) {
    return type.name().toLowerCase(Locale.ROOT);
  }

  static ChannelType typeOf(String id) {
    for (ChannelType type : ChannelType.values()) {
      if (typeId(type).equalsIgnoreCase(id.trim())) {
        return type;
      }
    }
    return null;
  }

  /**
   * The name a command gives a montage: a fixed one for the montages Weasis builds, whatever the
   * language of the interface, and its own name for a montage of the user.
   */
  static String montageId(Montage montage) {
    String name = montage.name();
    if (name.equals(Messages.getString("Montage.average"))) {
      return "average"; // NON-NLS
    }
    if (name.equals(Messages.getString("Montage.double_banana"))) {
      return "double-banana"; // NON-NLS
    }
    if (name.equals(Messages.getString("Montage.transverse"))) {
      return "transverse"; // NON-NLS
    }
    if (name.equals(Messages.getString("Montage.seeg_bipolar"))) {
      return "seeg-bipolar"; // NON-NLS
    }
    return name;
  }

  private static JsonObjectBuilder filter(SignalFilter f) {
    return JsonUtil.createObjectBuilder()
        .add("baseline", f.baseline()) // NON-NLS
        .add("highPass", f.highPassHz()) // NON-NLS
        .add("lowPass", f.lowPassHz()) // NON-NLS
        .add("notch", f.notchHz()); // NON-NLS
  }

  static String formatName(Format format) {
    return format.name().toLowerCase(Locale.ROOT).replace('_', '-');
  }

  static Format formatOf(String name) {
    for (Format format : Format.values()) {
      if (formatName(format).equalsIgnoreCase(name.trim())) {
        return format;
      }
    }
    return null;
  }

  private static String scaleText(double value) {
    return value < 0 ? "fit" : String.valueOf(round(value)); // NON-NLS
  }

  /** A scale argument: a positive number, or "fit" (-1). */
  static double scaleOf(String text) {
    if ("fit".equalsIgnoreCase(text.trim()) || "auto".equalsIgnoreCase(text.trim())) { // NON-NLS
      return -1;
    }
    double value = Double.parseDouble(text.trim());
    if (!(value > 0)) {
      throw new NumberFormatException(text);
    }
    return value;
  }

  static double round(double value) {
    return Math.round(value * 1000.0) / 1000.0;
  }

  static JsonObjectBuilder summary(WaveView view) {
    IntervalSummary summary = view.getIntervalSummary();
    JsonObjectBuilder json = JsonUtil.createObjectBuilder();
    if (summary.rr() != null) {
      json.add("heartRate", round(summary.heartRate())); // NON-NLS
      json.add("rrSource", summary.rrSource()); // NON-NLS
    }
    addMillis(json, "rr", summary.rr()); // NON-NLS
    addMillis(json, "pr", summary.pr()); // NON-NLS
    addMillis(json, "qrs", summary.qrs()); // NON-NLS
    addMillis(json, "qt", summary.qt()); // NON-NLS
    JsonObjectBuilder qtc = JsonUtil.createObjectBuilder();
    for (QtcFormula formula : QtcFormula.values()) {
      addMillis(qtc, formula.name().toLowerCase(Locale.ROOT), summary.qtc(formula));
    }
    json.add("qtc", qtc); // NON-NLS
    json.add("qtcFormula", view.getQtcFormula().name().toLowerCase(Locale.ROOT)); // NON-NLS
    json.add("unit", "ms"); // NON-NLS
    json.add("complete", WaveMeasurements.isComplete(summary)); // NON-NLS
    return json;
  }

  private static void addMillis(JsonObjectBuilder json, String name, Double seconds) {
    if (seconds != null) {
      json.add(name, round(seconds * 1000));
    }
  }

  static JsonArrayBuilder calipers(WaveView view) {
    JsonArrayBuilder array = JsonUtil.createArrayBuilder();
    double fs = Math.max(1e-9, view.getSamplingFrequency());
    for (WaveMeasurements.CaliperRow row : WaveMeasurements.calipers(view)) {
      Caliper c = row.caliper();
      JsonObjectBuilder json =
          JsonUtil.createObjectBuilder()
              .add("lead", row.lead()) // NON-NLS
              .add("kind", c.isTime() ? "time" : "amplitude"); // NON-NLS
      if (c.getLabel() != null) {
        json.add("label", c.getLabel()); // NON-NLS
      }
      if (c.isTime()) {
        json.add("from", round(c.getStart() / fs)).add("to", round(c.getStop() / fs)); // NON-NLS
        addMillis(json, "duration", c.getDuration()); // NON-NLS
        if (c.getBeats() >= 2) {
          json.add("beats", c.getBeats()); // NON-NLS
          addMillis(json, "meanRR", c.getMeanRR()); // NON-NLS
        }
      }
      if (c.getDelta() != null) {
        json.add("difference", round(c.getDelta())).add("unit", row.unit()); // NON-NLS
      }
      array.add(json);
    }
    return array;
  }

  // ---- verbs --------------------------------------------------------------------------------

  @Command(
      name = "info",
      description =
          "Describes the waveform of a viewer: the kind of recording, its length, sampling"
              + " frequency and channels, and its display (layout, format, scale, filters, the"
              + " seconds shown), the number of calipers and the estimated heart rate.")
  @Since("5.0")
  static class Info extends DisplayVerb {
    @Override
    void apply(WaveView view) {
      // read only
    }
  }

  @Command(
      name = "format",
      description =
          "Sets the paper format of an ECG: default (the leads stacked over the whole recording),"
              + " two, two-rhythm, four, four-rhythm, four-rhythm3 (columns of 5 s or 2.5 s, with"
              + " rhythm strips) or superimposed; --page shows a page of 10 s of a longer"
              + " recording in the formats in columns. With no argument the display comes back"
              + " unchanged.")
  @Since("5.0")
  static class FormatVerb extends DisplayVerb {
    @Option(
        names = "--set",
        paramLabel = "<format>",
        description = "default, two, two-rhythm, four, four-rhythm, four-rhythm3 or superimposed.")
    String name;

    @Option(
        names = "--page",
        paramLabel = "<number>",
        description = "Page of 10 s shown by a format in columns, from 1.")
    Integer page;

    @Override
    void apply(WaveView view) {
      if (name == null && page == null) {
        return;
      }
      if (view.isTraceLayout()) {
        throw new IllegalStateException("The recording is displayed as traces, not on ECG paper");
      }
      if (name != null) {
        Format format = formatOf(name);
        if (format == null) {
          throw invalid("Unknown format: " + name);
        }
        if (format != Format.DEFAULT
            && format != Format.SUPERIMPOSED
            && !view.hasTwelveLeadFormats()) {
          throw new IllegalStateException("The recording has not the twelve leads of the format");
        }
        view.setFormat(format);
      }
      if (page != null) {
        if (page < 1) {
          throw invalid("--page counts from 1");
        }
        if (!view.isPaperPaged()) {
          throw new IllegalStateException("The format shows the whole recording: it has no page");
        }
        view.setPageStart((page - 1) * WaveView.PAPER_PAGE_SECONDS);
      }
    }
  }

  @Command(
      name = "cabrera",
      description =
          "Switches the limb leads of a 12-lead ECG between the standard sequence and the Cabrera"
              + " sequence (aVL, I, -aVR, II, aVF, III).")
  @Since("5.0")
  static class Cabrera extends DisplayVerb {
    @Option(names = "--on", description = "Cabrera sequence.")
    boolean on;

    @Option(names = "--off", description = "Standard sequence.")
    boolean off;

    @Override
    void apply(WaveView view) {
      if (on && off) {
        throw invalid("Give --on or --off, not both");
      }
      if (on || off) {
        if (view.isTraceLayout()) {
          throw new IllegalStateException(
              "The recording is displayed as traces: it has no limb lead sequence");
        }
        view.setCabrera(on);
      }
    }
  }

  @Command(
      name = "scale",
      description =
          "Sets the scale of the leads: --speed in mm/s and --amplitude in mm/mV on ECG paper"
              + " ('fit' for the largest scale showing the whole page, at most 25 mm/s and 10"
              + " mm/mV); for traces, --speed in mm/s or --page-seconds for the seconds across the"
              + " view, and --sensitivity in µV/mm. With no argument the display comes back"
              + " unchanged.")
  @Since("5.0")
  static class Scale extends DisplayVerb {
    @Option(names = "--speed", paramLabel = "<text>", description = "Time scale in mm/s, or 'fit'.")
    String speed;

    @Option(
        names = "--amplitude",
        paramLabel = "<text>",
        description = "Amplitude scale of ECG paper in mm/mV (a whole number), or 'fit'.")
    String amplitude;

    @Option(
        names = "--page-seconds",
        paramLabel = "<number>",
        description = "Seconds of signal across the view (traces).")
    Double pageSeconds;

    @Option(
        names = "--sensitivity",
        paramLabel = "<number>",
        description = "Sensitivity of the voltage traces in µV/mm, 0 for the automatic one.")
    Double sensitivity;

    @Override
    void apply(WaveView view) {
      try {
        if (speed != null) {
          view.setSpeed(scaleOf(speed));
        }
        if (amplitude != null) {
          if (view.isTraceLayout()) {
            throw new IllegalStateException("Traces have a --sensitivity, not an amplitude");
          }
          view.setAmplitude((int) Math.round(scaleOf(amplitude)));
        }
      } catch (NumberFormatException e) {
        throw invalid("A scale is a positive number or 'fit'");
      }
      if (pageSeconds != null || sensitivity != null) {
        if (!view.isTraceLayout()) {
          throw new IllegalStateException(
              "--page-seconds and --sensitivity apply to traces, not to ECG paper");
        }
        if (pageSeconds != null) {
          if (pageSeconds <= 0) {
            throw invalid("--page-seconds must be positive");
          }
          view.setPageSeconds(pageSeconds);
        }
        if (sensitivity != null) {
          view.setTraceSensitivity(sensitivity <= 0 ? WaveView.AUTO_SENSITIVITY : sensitivity);
        }
      }
    }
  }

  @Command(
      name = "filter",
      description =
          "Sets the display filters. Of an ECG: the baseline wander removal, a low-pass and a"
              + " mains notch, in Hz (0 removes one); they hold for the recording shown, the next"
              + " one opens unfiltered. Of traces (EEG, EMG...): a high-pass, a low-pass and a"
              + " notch for the channels of --type, or of every type displayed. The stored"
              + " samples are never changed; the calipers are measured again. With no argument"
              + " the display comes back unchanged.")
  @Since("5.0")
  static class Filter extends DisplayVerb {
    @Option(names = "--baseline", description = "Remove the baseline wander.")
    boolean baseline;

    @Option(names = "--no-baseline", description = "Keep the baseline as recorded.")
    boolean noBaseline;

    @Option(
        names = "--lowpass",
        paramLabel = "<number>",
        description = "Low-pass cut-off in Hz, 0 for none.")
    Double lowPass;

    @Option(
        names = "--notch",
        paramLabel = "<number>",
        description = "Mains frequency removed, 50 or 60 Hz, 0 for none.")
    Double notch;

    @Option(
        names = "--highpass",
        paramLabel = "<number>",
        description = "High-pass cut-off of traces in Hz, 0 for none.")
    Double highPass;

    @Option(
        names = "--type",
        paramLabel = "<channel-type>",
        description =
            "For traces, the channels the filters apply to: eeg, seeg, eog, emg, ecg or other"
                + " (default: every type displayed).")
    String type;

    @Override
    void apply(WaveView view) {
      if (baseline && noBaseline) {
        throw invalid("Give --baseline or --no-baseline, not both");
      }
      if (!baseline && !noBaseline && lowPass == null && notch == null && highPass == null) {
        if (type != null) {
          throw invalid("--type names the channels a filter applies to: give a filter");
        }
        return;
      }
      if ((lowPass != null && lowPass < 0)
          || (notch != null && notch < 0)
          || (highPass != null && highPass < 0)) {
        throw invalid("A frequency is 0 or positive");
      }
      if (view.isTraceLayout()) {
        applyToTraces(view);
        return;
      }
      if (highPass != null || type != null) {
        throw new IllegalStateException(
            "--highpass and --type apply to traces; an ECG has --baseline");
      }
      SignalFilter f = view.getFilter();
      if (baseline || noBaseline) {
        f = f.withBaseline(baseline);
      }
      if (lowPass != null) {
        f = f.withLowPass(lowPass);
      }
      if (notch != null) {
        f = f.withNotch(notch);
      }
      view.setFilter(f);
    }

    private void applyToTraces(WaveView view) {
      if (baseline || noBaseline) {
        throw new IllegalStateException("Traces have a --highpass, not a baseline removal");
      }
      List<ChannelType> types = view.getChannelTypes();
      if (type != null) {
        ChannelType one = typeOf(type);
        if (one == null) {
          throw invalid("--type is eeg, seeg, eog, emg, ecg or other, not " + type);
        }
        if (!types.contains(one)) {
          throw new IllegalStateException(
              "No channel of the type "
                  + typeId(one)
                  + " is displayed (displayed: "
                  + types.stream().map(WaveCommands::typeId).toList()
                  + ")");
        }
        types = List.of(one);
      }
      for (ChannelType t : types) {
        SignalFilter f = view.getFilter(t);
        if (highPass != null) {
          f = f.withHighPass(highPass);
        }
        if (lowPass != null) {
          f = f.withLowPass(lowPass);
        }
        if (notch != null) {
          f = f.withNotch(notch);
        }
        view.setFilter(t, f);
      }
    }
  }

  @Command(
      name = "goto",
      description =
          "Shows a time of the recording: the view scrolls so that it starts at --time, or shows"
              + " the page of 10 s holding it in a paper format in columns; --event shows an"
              + " event of 'wave:events', a tenth of the view before its start.")
  @Since("5.0")
  static class GoTo extends DisplayVerb {
    @Option(
        names = "--time",
        paramLabel = "<number>",
        description = "Seconds from the start of the recording.")
    Double time;

    @Option(
        names = "--event",
        paramLabel = "<n>",
        description = "Index of an event from 'wave:events', counting from 1.")
    Integer event;

    @Override
    void apply(WaveView view) {
      if ((time == null) == (event == null)) {
        throw invalid("Give --time or --event, one of them");
      }
      if (event != null) {
        if (event < 1 || event > view.getEvents().size()) {
          throw invalid(
              "--event is between 1 and " + view.getEvents().size() + ", see wave:events");
        }
        view.goToEvent(event - 1);
        return;
      }
      if (time < 0 || time > view.getSeconds()) {
        throw invalid("--time is between 0 and the length of the recording");
      }
      view.scrollToSeconds(time);
    }
  }

  @Command(
      name = "montage",
      description =
          "Displays a referential EEG through a montage: 'none' for the channels as recorded,"
              + " 'average', 'double-banana', 'transverse', 'seeg-bipolar', or a montage of the"
              + " user by its name; the state lists those that apply (display.montages). With no"
              + " argument the display comes back unchanged.")
  @Since("5.0")
  static class MontageVerb extends DisplayVerb {
    @Option(
        names = "--set",
        paramLabel = "<name>",
        description = "The montage to display, or none.")
    String set;

    @Override
    void apply(WaveView view) {
      if (set == null) {
        return;
      }
      if (!view.isMontageApplicable()) {
        throw new IllegalStateException(
            "A montage applies to a referential EEG displayed as traces");
      }
      if ("none".equalsIgnoreCase(set.trim())) { // NON-NLS
        view.setMontage(null);
        return;
      }
      List<Montage> montages = view.getMontages();
      Montage chosen =
          montages.stream()
              .filter(m -> montageId(m).equalsIgnoreCase(set.trim()))
              .findFirst()
              .orElseThrow(
                  () ->
                      invalid(
                          "No montage "
                              + set
                              + " for this recording (none, "
                              + String.join(
                                  ", ", montages.stream().map(WaveCommands::montageId).toList())
                              + ")"));
      view.setMontage(chosen);
    }
  }

  @Command(
      name = "events",
      description =
          "Lists the events of the displayed recording in time order: the annotations of the"
              + " waveform and those of a structured report that refers to it, each with its"
              + " index for 'wave:goto --event', its start and end in seconds and its label.")
  @Since("5.0")
  static class Events extends AbstractVerb {
    @Mixin ViewerOptions target;

    @Override
    protected void run() {
      print(
          GuiExecutor.invokeAndRethrow(
              () -> {
                WaveView view = target.resolve().getWaveView();
                JsonArrayBuilder events = JsonUtil.createArrayBuilder();
                int index = 1;
                for (WaveEvent e : view.getEvents()) {
                  JsonObjectBuilder json =
                      JsonUtil.createObjectBuilder()
                          .add("index", index++) // NON-NLS
                          .add("start", round(e.start())) // NON-NLS
                          .add("end", round(e.end())); // NON-NLS
                  if (e.label() != null) {
                    json.add("label", e.label()); // NON-NLS
                  }
                  events.add(json.add("external", e.external())); // NON-NLS
                }
                return JsonUtil.createObjectBuilder()
                    .add("count", view.getEvents().size()) // NON-NLS
                    .add("events", events) // NON-NLS
                    .build()
                    .toString();
              }));
    }
  }

  @Command(
      name = "caliper",
      description =
          "Lists the calipers of the leads with their measures, adds a time caliper on a lead"
              + " between two instants (--lead, --from, --to in seconds, --label RR, PR, QRS, QT,"
              + " ST, P or T so that it feeds the interval summary), or removes them all"
              + " (--clear).")
  @Since("5.0")
  static class CaliperVerb extends AbstractVerb {
    @Mixin ViewerOptions target;

    @Option(
        names = "--lead",
        paramLabel = "<text>",
        description = "Name of the lead as displayed ('channels' of 'wave:info').")
    String lead;

    @Option(
        names = "--from",
        paramLabel = "<number>",
        description = "First instant, in seconds from the start of the recording.")
    Double from;

    @Option(
        names = "--to",
        paramLabel = "<number>",
        description = "Second instant, in seconds from the start of the recording.")
    Double to;

    @Option(
        names = "--label",
        paramLabel = "<text>",
        description = "Interval measured: RR, PR, QRS, QT, ST, P or T.")
    String label;

    @Option(names = "--clear", description = "Remove every caliper of the viewer.")
    boolean clear;

    @Override
    protected void run() {
      boolean add = lead != null || from != null || to != null;
      if (add && (lead == null || from == null || to == null)) {
        throw invalid("A caliper needs --lead, --from and --to");
      }
      if (add && clear) {
        throw invalid("Give --clear or a caliper, not both");
      }
      if (label != null && !List.of(Caliper.LABELS).contains(label.toUpperCase(Locale.ROOT))) {
        throw invalid("Unknown label: " + label);
      }
      print(
          GuiExecutor.invokeAndRethrow(
              () -> {
                WaveContainer container = target.resolve();
                WaveView view = container.getWaveView();
                if (clear) {
                  view.clearMeasurements();
                }
                if (add) {
                  LeadPanel panel =
                      view.getLeadPanels().stream()
                          .filter(p -> p.getDisplayTitle().equalsIgnoreCase(lead.trim()))
                          .findFirst()
                          .orElseThrow(
                              () ->
                                  CommandFailure.unknownHandle(
                                      "Unknown lead: " + lead, "wave:info")); // NON-NLS
                  double fs = view.getSamplingFrequency();
                  if (from < 0 || to > view.getSeconds() || from >= to) {
                    throw new IllegalStateException(
                        "--from and --to are two instants of the recording, in order");
                  }
                  panel.addTimeCaliper(
                      (int) Math.round(from * fs),
                      (int) Math.round(to * fs),
                      label == null ? null : label.toUpperCase(Locale.ROOT));
                  view.updateMarkersTable();
                }
                JsonObject viewTarget = state(container).getJsonObject("target"); // NON-NLS
                return JsonUtil.createObjectBuilder()
                    .add("target", viewTarget) // NON-NLS
                    .add("calipers", calipers(view)) // NON-NLS
                    .build()
                    .toString();
              }));
    }
  }

  @Command(
      name = "summary",
      description =
          "Gives the intervals of an ECG from its calipers, in milliseconds: heart rate, R-R (from"
              + " the RR calipers, else the caliper holding the most beats, else the estimate), PR,"
              + " QRS, QT and the QTc of the four formulas; --qtc picks the reference formula,"
              + " listed first in the viewer and carried by the report of 'wave:export'.")
  @Since("5.0")
  static class Summary extends AbstractVerb {
    @Mixin ViewerOptions target;

    @Option(
        names = "--qtc",
        paramLabel = "<text>",
        description = "Reference QT correction: bazett, fridericia, framingham or hodges.")
    String qtc;

    @Override
    protected void run() {
      QtcFormula formula = null;
      if (qtc != null) {
        formula = QtcFormula.of(qtc);
        if (!formula.name().equalsIgnoreCase(qtc.trim())) {
          throw invalid("Unknown formula: " + qtc);
        }
      }
      QtcFormula chosen = formula;
      print(
          GuiExecutor.invokeAndRethrow(
              () -> {
                WaveContainer container = target.resolve();
                WaveView view = container.getWaveView();
                if (!view.hasEcgTools()) {
                  throw new IllegalStateException("The intervals belong to cardiac recordings");
                }
                if (chosen != null) {
                  view.setQtcFormula(chosen);
                }
                JsonObject viewTarget = state(container).getJsonObject("target"); // NON-NLS
                return JsonUtil.createObjectBuilder()
                    .add("target", viewTarget) // NON-NLS
                    .add("intervals", summary(view)) // NON-NLS
                    .build()
                    .toString();
              }));
    }
  }

  @Command(
      name = "compare",
      description =
          "Puts the previous ECG of the patient beside the one of the viewer (the latest loaded"
              + " one acquired before it), at the same scale and format; the two views then follow"
              + " each other. Nothing is queried: only loaded series are candidates. --later"
              + " accepts a later ECG when none is earlier.")
  @Since("5.0")
  static class Compare extends AbstractVerb {
    @Mixin ViewerOptions target;

    @Option(names = "--later", description = "Accept a later ECG when the patient has none before.")
    boolean later;

    @Override
    protected void run() {
      print(
          GuiExecutor.invokeAndRethrow(
              () -> {
                WaveContainer container = target.resolve();
                WaveContainer.Compared found = container.findCompared();
                if (found == null || found.series() == null) {
                  throw new IllegalStateException("No other waveform of this patient is loaded");
                }
                if (!found.earlier() && !later) {
                  throw new IllegalStateException(
                      "No waveform of this patient is earlier; give --later to compare with a"
                          + " later one");
                }
                container.openCompared(found.series());
                String uid = TagD.getTagValue(found.series(), Tag.SeriesInstanceUID, String.class);
                JsonObject viewTarget = state(container).getJsonObject("target"); // NON-NLS
                return JsonUtil.createObjectBuilder()
                    .add("target", viewTarget) // NON-NLS
                    .add("series", uid == null ? "" : uid) // NON-NLS
                    .add("earlier", found.earlier()) // NON-NLS
                    .build()
                    .toString();
              }));
    }
  }

  @Command(
      name = "export",
      description =
          "Writes what a waveform viewer shows, the kind following the extension of --out: the"
              + " page of the leads with its patient header as .pdf (vector, at the paper scale),"
              + " .png or .jpg; the intervals and every caliper as a .csv table; the intervals as"
              + " a DICOM Structured Report (.dcm, TID 3700 ECG Report with the global"
              + " measurements and the QTc of the reference formula).")
  @Since("5.0")
  static class Export extends AbstractVerb {
    @Mixin ViewerOptions target;

    @Option(
        names = "--out",
        required = true,
        paramLabel = "<output-path>",
        description = "The file to write: .pdf, .png, .jpg, .csv or .dcm.")
    OutputPath out;

    @Option(
        names = "--force",
        description = "Replace the file when it exists and was not written by this session.")
    boolean force;

    @Override
    protected void run() throws IOException {
      java.nio.file.Path file = out.toAbsolutePath();
      String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
      String kind;
      if (name.endsWith(".csv")) { // NON-NLS
        kind = "csv"; // NON-NLS
      } else if (name.endsWith(".dcm")) { // NON-NLS
        kind = "sr"; // NON-NLS
      } else if (name.endsWith(".pdf") // NON-NLS
          || name.endsWith(".png") // NON-NLS
          || name.endsWith(".jpg") // NON-NLS
          || name.endsWith(".jpeg")) { // NON-NLS
        kind = "page"; // NON-NLS
      } else {
        throw invalid("--out ends with .pdf, .png, .jpg, .csv or .dcm");
      }
      print(
          GuiExecutor.invokeAndRethrow(
              () -> {
                WaveContainer container = target.resolve();
                WaveView view = container.getWaveView();
                JsonObjectBuilder json =
                    JsonUtil.createObjectBuilder()
                        .add("target", state(container).getJsonObject("target")) // NON-NLS
                        .add("file", file.toString()) // NON-NLS
                        .add("kind", kind); // NON-NLS
                try {
                  switch (kind) {
                    case "csv" -> json.add("rows", WaveMeasurements.writeCsv(view, file));
                    case "sr" -> {
                      if (!view.hasEcgTools()) {
                        throw new IllegalStateException(
                            "The ECG report belongs to cardiac recordings");
                      }
                      Attributes report = WaveMeasurements.writeReport(view, file);
                      json.add("sopInstanceUID", report.getString(Tag.SOPInstanceUID)) // NON-NLS
                          .add(
                              "complete", // NON-NLS
                              WaveMeasurements.isComplete(view.getIntervalSummary()));
                    }
                    default -> {
                      if (file.getParent() != null) {
                        java.nio.file.Files.createDirectories(file.getParent());
                      }
                      WaveExport.write(view, file.toFile());
                      json.add("width", view.getPageWidth()) // NON-NLS
                          .add("height", view.getPageHeight()); // NON-NLS
                    }
                  }
                } catch (IOException e) {
                  throw new java.io.UncheckedIOException(e);
                }
                return json.build().toString();
              }));
    }
  }
}
