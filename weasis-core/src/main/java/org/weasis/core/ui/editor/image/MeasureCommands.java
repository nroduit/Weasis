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

import jakarta.json.JsonArrayBuilder;
import jakarta.json.JsonObjectBuilder;
import java.awt.geom.Point2D;
import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import org.pf4j.Extension;
import org.weasis.core.api.command.AbstractVerb;
import org.weasis.core.api.command.CommandContext;
import org.weasis.core.api.command.CommandExtension;
import org.weasis.core.api.command.CommandFailure;
import org.weasis.core.api.command.CommandModel;
import org.weasis.core.api.command.GraphicId;
import org.weasis.core.api.command.ImagePoint;
import org.weasis.core.api.command.InputPath;
import org.weasis.core.api.command.LayerName;
import org.weasis.core.api.command.OutputPath;
import org.weasis.core.api.command.ResultSchema;
import org.weasis.core.api.command.Returns;
import org.weasis.core.api.command.Since;
import org.weasis.core.api.command.Term;
import org.weasis.core.api.gui.util.ActionW;
import org.weasis.core.api.gui.util.Filter;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.image.util.Unit;
import org.weasis.core.api.media.data.ImageElement;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.util.BuiltInNames;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.core.ui.model.graphic.DragGraphic;
import org.weasis.core.ui.model.graphic.Graphic;
import org.weasis.core.ui.model.graphic.GraphicRegistry;
import org.weasis.core.ui.model.graphic.GraphicToolDescriptor;
import org.weasis.core.ui.model.graphic.GraphicsExporter;
import org.weasis.core.ui.model.graphic.MidpointHandles;
import org.weasis.core.ui.model.graphic.imp.line.LineGraphic;
import org.weasis.core.ui.model.graphic.profile.MeasurementProfile;
import org.weasis.core.ui.model.graphic.profile.MeasurementProfileRegistry;
import org.weasis.core.ui.model.layer.LayerType;
import org.weasis.core.ui.model.utils.bean.GraphicClipboard;
import org.weasis.core.ui.model.utils.bean.GraphicClipboard.PasteMode;
import org.weasis.core.ui.model.utils.bean.MeasureItem;
import org.weasis.core.ui.model.utils.bean.Measurement;
import org.weasis.core.ui.serialize.XmlSerializer;
import org.weasis.launcher.SourceTexts;
import picocli.CommandLine.ArgGroup;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;

/**
 * Command namespace {@code measure}: the tools of the registry, the measurement profiles, the
 * export of the graphics of a pane and the manual calibration, the headless side of the measurement
 * tools. Drawing and reading the graphics of a pane stay the {@code view2d:} verbs.
 */
@Extension
@Command(
    name = "measure",
    description =
        "Measurement tools: the tool registry, the profiles, the export of the graphics of a pane,"
            + " the manual calibration, and the editing of graphics (copy, cut, paste, vertices).",
    subcommands = {
      MeasureCommands.Tools.class,
      MeasureCommands.Profiles.class,
      MeasureCommands.Profile.class,
      MeasureCommands.Export.class,
      MeasureCommands.Calibrate.class,
      MeasureCommands.Copy.class,
      MeasureCommands.Cut.class,
      MeasureCommands.Paste.class,
      MeasureCommands.Vertex.class
    })
@Since("5.0")
public class MeasureCommands implements CommandExtension {

  static final String XML = "xml"; // NON-NLS
  static final String CSV = "csv"; // NON-NLS

  @Override
  public String getNamespace() {
    return "measure"; // NON-NLS
  }

  @Override
  public Object getCommandModel() {
    return this;
  }

  @Override
  public List<Term> getTerms() {
    return List.of(
        Term.of("tool key", "the stable id of a measurement or drawing tool, from measure:tools"));
  }

  @Override
  public boolean isRelevantFor(String viewerTypeId) {
    return viewerTypeId == null || !"3d".equals(viewerTypeId); // NON-NLS
  }

  /** The formats the core and the plugins offer, by id. */
  static Map<String, GraphicsExporter> exporters() {
    Map<String, GraphicsExporter> formats = new TreeMap<>();
    formats.put(XML, new XmlExporter());
    formats.put(CSV, new CsvExporter());
    var manager = GuiUtils.getUICore().getPluginManager();
    if (manager != null) {
      for (GraphicsExporter exporter : manager.getExtensions(GraphicsExporter.class)) {
        formats.putIfAbsent(exporter.format().toLowerCase(Locale.ROOT), exporter);
      }
    }
    return formats;
  }

  @Command(
      name = "tools",
      description =
          "The measurement and drawing tools of the registry: key, category, label, the"
              + " measurements each one computes and the points it takes.")
  @Since("5.0")
  static class Tools extends AbstractVerb implements Returns {
    @Option(
        names = "--category",
        paramLabel = "<measure|draw>",
        description = "Only the tools of this category.")
    String category;

    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field("tools", "array", "the tools, in the order of the palette") // NON-NLS
          .field("tools[].tool", String.class, "the tool key") // NON-NLS
          .field("tools[].category", String.class, "measure or draw") // NON-NLS
          .field("tools[].label", String.class, "English label") // NON-NLS
          .field("tools[].points", int.class, "points the tool takes at least") // NON-NLS
          .field(
              "tools[].measurements", "array", "the measurement keys the tool computes") // NON-NLS
          .field(
              "tools[].measurements[].key",
              String.class,
              "stable name of the measurement") // NON-NLS
          .field("tools[].measurements[].name", String.class, "English name") // NON-NLS
          .build();
    }

    @Override
    protected void run() {
      JsonArrayBuilder tools = JsonUtil.createArrayBuilder();
      GraphicRegistry registry = GraphicRegistry.getInstance();
      Class<?> selection = registry.selectionGraphic().getClass();
      for (GraphicToolDescriptor d : registry.descriptors()) {
        String cat = d.category().name().toLowerCase(Locale.ROOT);
        if (category != null && !category.equalsIgnoreCase(cat)) {
          continue;
        }
        Graphic prototype = d.prototype().get();
        if (selection.isInstance(prototype)) {
          continue; // the selection rectangle draws nothing
        }
        JsonArrayBuilder measurements = JsonUtil.createArrayBuilder();
        for (Measurement m : prototype.getMeasurementList()) {
          measurements.add(
              JsonUtil.createObjectBuilder()
                  .add("key", m.getKey()) // NON-NLS
                  .add("name", SourceTexts.of(m.getName()))); // NON-NLS
        }
        tools.add(
            JsonUtil.createObjectBuilder()
                .add("tool", d.key()) // NON-NLS
                .add("category", cat) // NON-NLS
                .add(
                    "label",
                    prototype.getUIName() == null
                        ? d.key()
                        : SourceTexts.of(prototype.getUIName())) // NON-NLS
                .add("points", d.minPoints()) // NON-NLS
                .add("measurements", measurements)); // NON-NLS
      }
      print(JsonUtil.createObjectBuilder().add("tools", tools).build().toString()); // NON-NLS
    }
  }

  @Command(
      name = "profiles",
      description = "The measurement profiles: built-in, site and user, and the one in use.")
  @Since("5.0")
  static class Profiles extends AbstractVerb implements Returns {
    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field(
              "selected",
              String.class,
              "the profile chosen by hand, absent when automatic") // NON-NLS
          .field(
              "automatic", boolean.class, "true when the modality chooses the profile") // NON-NLS
          .field("profiles", "array", "the profiles") // NON-NLS
          .field("profiles[].id", String.class, "the profile id") // NON-NLS
          .field("profiles[].name", String.class, "English name") // NON-NLS
          .field("profiles[].modalities", "array", "the modalities it binds to") // NON-NLS
          .field("profiles[].tools", "array", "the tool keys of its palette") // NON-NLS
          .field("profiles[].origin", String.class, "built-in, site or user") // NON-NLS
          .field("profiles[].locked", boolean.class, "true when the site locks it") // NON-NLS
          .build();
    }

    @Override
    protected void run() {
      MeasurementProfileRegistry registry = MeasurementProfileRegistry.getInstance();
      JsonArrayBuilder profiles = JsonUtil.createArrayBuilder();
      for (MeasurementProfile p : registry.profiles()) {
        JsonArrayBuilder modalities = JsonUtil.createArrayBuilder();
        if (p.modalities() != null) {
          p.modalities().forEach(modalities::add);
        }
        JsonArrayBuilder tools = JsonUtil.createArrayBuilder();
        if (p.tools() != null) {
          p.tools().forEach(tools::add);
        }
        profiles.add(
            JsonUtil.createObjectBuilder()
                .add("id", p.id()) // NON-NLS
                .add(
                    "name", // NON-NLS
                    BuiltInNames.source(BuiltInNames.MEASUREMENT, p.id(), p.name()))
                .add("modalities", modalities) // NON-NLS
                .add("tools", tools) // NON-NLS
                .add("origin", registry.origin(p.id()).name().toLowerCase(Locale.ROOT)) // NON-NLS
                .add("locked", registry.isLocked(p.id()))); // NON-NLS
      }
      JsonObjectBuilder json = JsonUtil.createObjectBuilder();
      if (registry.selectedId() != null) {
        json.add("selected", registry.selectedId()); // NON-NLS
      }
      print(
          json.add("automatic", registry.isAutomatic()) // NON-NLS
              .add("profiles", profiles) // NON-NLS
              .build()
              .toString());
    }
  }

  /** Exactly one action on the profiles. */
  static class ProfileAction {
    @Option(
        names = "--select",
        paramLabel = "<id>",
        description = "Use this profile whatever the modality.")
    String select;

    @Option(names = "--automatic", description = "Let the modality choose the profile again.")
    boolean automatic;

    @Option(
        names = "--export",
        paramLabel = "<output-path>",
        description = "Write the user profiles (or --id) as a JSON file.")
    OutputPath export;

    @Option(
        names = "--import",
        paramLabel = "<input-path>",
        description = "Read profiles from a JSON file into the user layer.")
    InputPath importFile;
  }

  @Command(
      name = "profile",
      description =
          "Chooses the measurement profile in use, or exports and imports profiles as JSON.")
  @Since("5.0")
  static class Profile extends AbstractVerb implements Returns {
    @ArgGroup(exclusive = true, multiplicity = "1")
    ProfileAction action;

    @Option(
        names = "--id",
        paramLabel = "<id>",
        description = "With --export: the profiles to write, by id (default: the user profiles).")
    List<String> ids;

    @Option(names = CommandModel.FORCE, description = "Replace an existing file.")
    boolean force;

    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field(
              "selected",
              String.class,
              "the profile chosen by hand, absent when automatic") // NON-NLS
          .field(
              "automatic", boolean.class, "true when the modality chooses the profile") // NON-NLS
          .field("file", String.class, "the file written or read") // NON-NLS
          .field("profiles", "array", "the ids written or read") // NON-NLS
          .build();
    }

    @Override
    protected void run() throws IOException {
      MeasurementProfileRegistry registry = MeasurementProfileRegistry.getInstance();
      JsonObjectBuilder json = JsonUtil.createObjectBuilder();
      if (action.select != null) {
        if (registry.profile(action.select).isEmpty()) {
          throw CommandFailure.unknownHandle(
              "Unknown profile: " + action.select, "measure:profiles"); // NON-NLS
        }
        GuiExecutor.invokeAndRethrow(() -> registry.select(action.select));
      } else if (action.automatic) {
        GuiExecutor.invokeAndRethrow(() -> registry.select(null));
      } else if (action.export != null) {
        Path file = action.export.value();
        if (Files.exists(file) && !force && !CommandContext.wasWritten(file)) {
          throw invalid("The file exists: " + file + " (--force replaces it)");
        }
        List<MeasurementProfile> profiles =
            ids == null || ids.isEmpty()
                ? registry.userProfiles()
                : ids.stream()
                    .map(
                        id ->
                            registry
                                .profile(id)
                                .orElseThrow(
                                    () ->
                                        CommandFailure.unknownHandle(
                                            "Unknown profile: " + id,
                                            "measure:profiles"))) // NON-NLS
                    .toList();
        registry.exportTo(file, profiles);
        CommandContext.current().addFile(file);
        json.add("file", file.toAbsolutePath().toString()); // NON-NLS
        JsonArrayBuilder written = JsonUtil.createArrayBuilder();
        profiles.forEach(p -> written.add(p.id()));
        json.add("profiles", written); // NON-NLS
      } else if (action.importFile != null) {
        List<MeasurementProfile> read = registry.importFrom(action.importFile.value());
        json.add("file", action.importFile.value().toAbsolutePath().toString()); // NON-NLS
        JsonArrayBuilder imported = JsonUtil.createArrayBuilder();
        read.forEach(p -> imported.add(p.id()));
        json.add("profiles", imported); // NON-NLS
      }
      if (registry.selectedId() != null) {
        json.add("selected", registry.selectedId()); // NON-NLS
      }
      print(json.add("automatic", registry.isAutomatic()).build().toString()); // NON-NLS
    }
  }

  @Command(
      name = "export",
      description =
          "Writes the graphics of a pane to a file: xml (the presentation model of Weasis), csv (the"
              + " measured values, one row per value) or a format a plugin adds, sr and pr with the"
              + " DICOM plugins ('measure:export --format ?' lists them).")
  @Since("5.0")
  static class Export extends AbstractVerb implements Returns {
    @Mixin PaneOptions target;

    @Option(
        names = "--format",
        paramLabel = "<format>",
        required = true,
        description = "xml, csv, or a format of a plugin; '?' lists the formats of this instance.")
    String format;

    @Option(names = "--out", paramLabel = "<output-path>", description = "The file to write.")
    OutputPath out;

    @Option(
        names = "--layer",
        paramLabel = "<layer-name>",
        description =
            "Only the graphics of this layer (default: the measurement and drawing layers).")
    LayerName layer;

    @Option(names = CommandModel.FORCE, description = "Replace an existing file.")
    boolean force;

    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field("formats", "array", "with --format ?: the formats of this instance") // NON-NLS
          .field("formats[].format", String.class, "the format id") // NON-NLS
          .field("formats[].description", String.class, "what it writes") // NON-NLS
          .field("format", String.class, "the format written") // NON-NLS
          .field("file", String.class, "the file written") // NON-NLS
          .field("graphics", int.class, "graphics written") // NON-NLS
          .field("skipped", int.class, "graphics the format could not take") // NON-NLS
          .field(
              "details",
              "object",
              "what the format says about the file, e.g. its SOP Instance UID") // NON-NLS
          .build();
    }

    @Override
    protected void run() throws IOException {
      Map<String, GraphicsExporter> exporters = exporters();
      if ("?".equals(format)) {
        JsonArrayBuilder formats = JsonUtil.createArrayBuilder();
        exporters.forEach(
            (id, e) ->
                formats.add(
                    JsonUtil.createObjectBuilder()
                        .add("format", id) // NON-NLS
                        .add("description", e.description()))); // NON-NLS
        print(JsonUtil.createObjectBuilder().add("formats", formats).build().toString()); // NON-NLS
        return;
      }
      GraphicsExporter exporter = exporters.get(format.toLowerCase(Locale.ROOT));
      if (exporter == null) {
        throw invalid(
            "Unknown format '"
                + format
                + "'; this instance writes "
                + String.join(", ", exporters.keySet()));
      }
      if (out == null) {
        throw invalid("Give --out, the file to write");
      }
      Path file = out.value();
      if (Files.exists(file) && !force && !CommandContext.wasWritten(file)) {
        throw invalid("The file exists: " + file + " (--force replaces it)");
      }
      GraphicsExporter.Written written =
          GuiExecutor.invokeAndRethrow(
              () -> {
                ViewCanvas<?> view =
                    target.resolve().orElseThrow(() -> invalid("No view is selected: give --view"));
                List<Graphic> graphics = graphicsOf(view, layer);
                if (graphics.isEmpty()) {
                  throw new IllegalStateException("The pane has no graphic to export");
                }
                try {
                  return exporter.export(view, graphics, file);
                } catch (IOException e) {
                  throw new IllegalStateException(
                      "Cannot write " + file + ": " + e.getMessage(), e);
                }
              });
      CommandContext.current().addFile(written.file());
      JsonObjectBuilder details = JsonUtil.createObjectBuilder();
      written.details().forEach(details::add);
      print(
          JsonUtil.createObjectBuilder()
              .add("format", exporter.format()) // NON-NLS
              .add("file", written.file().toAbsolutePath().toString()) // NON-NLS
              .add("graphics", written.graphics()) // NON-NLS
              .add("skipped", written.skipped()) // NON-NLS
              .add("details", details) // NON-NLS
              .build()
              .toString());
    }
  }

  /** The graphics of the measurement and drawing layers of a pane, or of one layer by name. */
  static List<Graphic> graphicsOf(ViewCanvas<?> view, LayerName layer) {
    List<Graphic> graphics = new ArrayList<>();
    for (Graphic graphic : view.getGraphicManager().getAllGraphics()) {
      if (graphic.getLayer() == null) {
        continue;
      }
      if (layer != null) {
        if (layer.value().equals(graphic.getLayer().getName())) {
          graphics.add(graphic);
        }
      } else if (graphic.getLayer().getType() == LayerType.MEASURE
          || graphic.getLayer().getType() == LayerType.DRAW) {
        graphics.add(graphic);
      }
    }
    return graphics;
  }

  /** The spatial unit of the image of a pane: its calibration, else pixels. */
  static Unit spatialUnit(ViewCanvas<?> view) {
    ImageElement image = view.getImage();
    Unit unit = image == null ? null : image.getPixelSpacingUnit();
    return unit == null ? Unit.PIXEL : unit;
  }

  /** The presentation model of Weasis, every graphic of the image. */
  static final class XmlExporter implements GraphicsExporter {
    @Override
    public String format() {
      return XML;
    }

    @Override
    public String description() {
      return "The presentation model of Weasis, read back by the open of a study";
    }

    @Override
    public Written export(ViewCanvas<?> view, List<Graphic> graphics, Path file)
        throws IOException {
      try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
        XmlSerializer.writePresentation(view.getGraphicManager(), writer);
      } catch (jakarta.xml.bind.JAXBException e) {
        throw new IOException(e.getMessage(), e);
      }
      return new Written(file, view.getGraphicManager().getAllGraphics().size(), 0, Map.of());
    }
  }

  /** One row per measured value: graphic, tool, layer, key, name, value, unit. */
  static final class CsvExporter implements GraphicsExporter {
    @Override
    public String format() {
      return CSV;
    }

    @Override
    public String description() {
      return "The measured values, one row per value, with the graphic id, tool, layer and unit";
    }

    @Override
    public Written export(ViewCanvas<?> view, List<Graphic> graphics, Path file)
        throws IOException {
      Unit spatial = spatialUnit(view);
      var measurable = view.getMeasurableLayer();
      StringBuilder sb = new StringBuilder("graphic,tool,layer,key,name,value,unit\n"); // NON-NLS
      int skipped = 0;
      for (Graphic graphic : graphics) {
        List<MeasureItem> items =
            Measurement.computingAll(() -> graphic.computeMeasurements(measurable, true, spatial));
        if (items.isEmpty()) {
          skipped++;
          continue;
        }
        String tool =
            GraphicRegistry.getInstance().keyOf(graphic).orElse(graphic.getClass().getSimpleName());
        for (MeasureItem item : items) {
          if (!(item.getValue() instanceof Number n)) {
            continue;
          }
          sb.append(graphic.getUuid())
              .append(',')
              .append(cell(tool))
              .append(',')
              .append(cell(graphic.getLayer().getName()))
              .append(',')
              .append(cell(item.getMeasurement().getKey()))
              .append(',')
              .append(cell(SourceTexts.of(item.getMeasurement().getName())))
              .append(',')
              .append(Double.toString(n.doubleValue()))
              .append(',')
              .append(cell(item.getUnit() == null ? "" : item.getUnit()))
              .append('\n');
        }
      }
      Files.writeString(file, sb.toString(), StandardCharsets.UTF_8);
      return new Written(file, graphics.size() - skipped, skipped, Map.of());
    }

    private static String cell(String text) {
      if (text == null) {
        return "";
      }
      return text.contains(",") || text.contains("\"") || text.contains("\n")
          ? "\"" + text.replace("\"", "\"\"") + "\""
          : text;
    }
  }

  @Command(
      name = "calibrate",
      description =
          "Calibrates the image of a pane from a line of known length: the pixel size follows the"
              + " line, the series with --series; --remove drops the user's calibration.")
  @Since("5.0")
  static class Calibrate extends AbstractVerb implements Returns {
    @Mixin PaneOptions target;

    @Option(
        names = "--graphic",
        paramLabel = "<graphic-id>",
        description = "A line graphic of the pane, from view2d:measure or view2d:graphics.")
    GraphicId graphic;

    @Option(
        names = "--length",
        paramLabel = "<n>",
        description = "The real length of the line, in --unit.")
    Double length;

    @Option(
        names = "--unit",
        paramLabel = "<unit>",
        description = "mm, cm, inch, micrometer… (default: mm).")
    String unit = "mm"; // NON-NLS

    @Option(names = "--series", description = "Calibrate every image of the series.")
    boolean series;

    @Option(names = "--remove", description = "Drop the user's calibration instead.")
    boolean remove;

    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field("pixelSize", double.class, "the size of one pixel after the call") // NON-NLS
          .field("unit", String.class, "the unit of pixelSize") // NON-NLS
          .field("series", boolean.class, "true when the series was calibrated") // NON-NLS
          .field(
              "removed", boolean.class, "true when the user's calibration was dropped") // NON-NLS
          .build();
    }

    @Override
    protected void run() {
      if (!remove && (graphic == null || length == null)) {
        throw invalid("Give --graphic and --length, or --remove");
      }
      if (length != null && !(length > 0)) {
        throw invalid("--length is a positive number");
      }
      Unit spatial = remove ? null : unitOf(unit);
      String body =
          GuiExecutor.invokeAndRethrow(
              () -> {
                ViewCanvas<?> view =
                    target.resolve().orElseThrow(() -> invalid("No view is selected: give --view"));
                ImageElement image = view.getImage();
                if (image == null) {
                  throw new IllegalStateException("The pane shows no image");
                }
                if (remove) {
                  Calibration.remove(view, series);
                } else {
                  LineGraphic line =
                      view.getGraphicManager().getAllGraphics().stream()
                          .filter(g -> g.getUuid().equals(graphic.value()))
                          .filter(LineGraphic.class::isInstance)
                          .map(LineGraphic.class::cast)
                          .findFirst()
                          .orElseThrow(
                              () ->
                                  CommandFailure.unknownHandle(
                                      "No line graphic " + graphic + " in the pane", // NON-NLS
                                      "view2d:graphics")); // NON-NLS
                  Calibration.apply(view, Calibration.ratio(line, length), spatial, series);
                }
                return JsonUtil.createObjectBuilder()
                    .add("pixelSize", image.getPixelSize()) // NON-NLS
                    .add(
                        "unit",
                        String.valueOf(image.getPixelSpacingUnit().getAbbreviation())) // NON-NLS
                    .add("series", series) // NON-NLS
                    .add("removed", remove) // NON-NLS
                    .build()
                    .toString();
              });
      print(body);
    }

    private static Unit unitOf(String text) {
      for (Unit u : Unit.values()) {
        if (u != Unit.PIXEL
            && (u.getAbbreviation().equalsIgnoreCase(text)
                || u.name().equalsIgnoreCase(text)
                || u.getFullName().equalsIgnoreCase(text))) {
          return u;
        }
      }
      throw new IllegalArgumentException(
          "Unknown unit '" + text + "': mm, cm, m, inch, micrometer…"); // NON-NLS
    }
  }

  /**
   * Closes the undo entry in progress on a view, so that an edit made by a command is one step of
   * its own: without it two commands sent within the settle delay of the history would be undone
   * together.
   */
  static void settleUndo(ViewCanvas<?> view) {
    if (view instanceof DefaultView2d<?> view2d) {
      view2d.settleGraphicUndo();
    }
  }

  /** The graphics a verb works on: those named, or the selection of the pane. */
  static List<Graphic> chosen(ViewCanvas<?> view, List<GraphicId> ids) {
    if (ids == null || ids.isEmpty()) {
      return List.copyOf(view.getGraphicManager().getSelectedGraphics());
    }
    List<Graphic> all = view.getGraphicManager().getAllGraphics();
    List<Graphic> chosen = new ArrayList<>();
    for (GraphicId id : ids) {
      chosen.add(
          all.stream()
              .filter(g -> g.getUuid().equals(id.value()))
              .findFirst()
              .orElseThrow(
                  () ->
                      CommandFailure.unknownHandle(
                          "No graphic " + id + " in the pane", "view2d:graphics"))); // NON-NLS
    }
    return chosen;
  }

  @Command(
      name = "copy",
      description =
          "Copies graphics of a pane to the clipboard: those named with --graphic, or the selected"
              + " ones. The copies are detached, so a later edit of the originals does not change"
              + " what 'paste' puts back; another running Weasis can paste them, and a text editor"
              + " receives the measured values as tab-separated lines.")
  @Since("5.0")
  static class Copy extends AbstractVerb implements Returns {
    @Mixin PaneOptions target;

    @Option(
        names = "--graphic",
        paramLabel = "<graphic-id>",
        description =
            "A graphic of the pane, from view2d:graphics; repeat it for several (default: the"
                + " selected graphics).")
    List<GraphicId> graphics = new ArrayList<>();

    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field("graphics", int.class, "graphics now on the clipboard") // NON-NLS
          .build();
    }

    @Override
    protected void run() {
      int copied =
          GuiExecutor.invokeAndRethrow(
              () -> {
                ViewCanvas<?> view =
                    target.resolve().orElseThrow(() -> invalid("No view is selected: give --view"));
                List<Graphic> chosen = chosen(view, graphics);
                if (chosen.isEmpty()) {
                  throw invalid("No graphic is selected: give --graphic");
                }
                DefaultView2d.GRAPHIC_CLIPBOARD.copy(
                    chosen, GraphicClipboard.valuesAsText(view, chosen));
                return chosen.size();
              });
      print(JsonUtil.createObjectBuilder().add("graphics", copied).build().toString()); // NON-NLS
    }
  }

  @Command(
      name = "cut",
      description =
          "Copies graphics of a pane to the clipboard as 'copy' does, then removes them from the"
              + " image. A graphic of a locked layer, such as one read from a DICOM object, is"
              + " copied and left in place.")
  @Since("5.0")
  static class Cut extends AbstractVerb implements Returns {
    @Mixin PaneOptions target;

    @Option(
        names = "--graphic",
        paramLabel = "<graphic-id>",
        description =
            "A graphic of the pane, from view2d:graphics; repeat it for several (default: the"
                + " selected graphics).")
    List<GraphicId> graphics = new ArrayList<>();

    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field("graphics", int.class, "graphics now on the clipboard") // NON-NLS
          .field("removed", int.class, "graphics removed from the image") // NON-NLS
          .build();
    }

    @Override
    protected void run() {
      int[] counts =
          GuiExecutor.invokeAndRethrow(
              () -> {
                ViewCanvas<?> view =
                    target.resolve().orElseThrow(() -> invalid("No view is selected: give --view"));
                List<Graphic> chosen = chosen(view, graphics);
                if (chosen.isEmpty()) {
                  throw invalid("No graphic is selected: give --graphic");
                }
                int removable = (int) chosen.stream().filter(GraphicClipboard::isEditable).count();
                settleUndo(view);
                DefaultView2d.GRAPHIC_CLIPBOARD.cut(chosen, view);
                settleUndo(view);
                return new int[] {chosen.size(), removable};
              });
      print(
          JsonUtil.createObjectBuilder()
              .add("graphics", counts[0]) // NON-NLS
              .add("removed", counts[1]) // NON-NLS
              .build()
              .toString());
    }
  }

  @Command(
      name = "paste",
      description =
          "Pastes the graphics of the clipboard on the image of a pane, at the image coordinates"
              + " they were copied from, or centered on --at. With --frames the copies also go on"
              + " every image of that range of the series, each image keeping its own. The"
              + " measurements are computed again with the pixel size and the values of the image"
              + " they land on.")
  @Since("5.0")
  static class Paste extends AbstractVerb implements Returns {
    @Mixin PaneOptions target;

    @Option(
        names = "--at",
        paramLabel = "<image-point>",
        description =
            "Center the pasted graphics on this point x,y in image pixels (default: where they"
                + " were on the image they come from).")
    ImagePoint at;

    @Option(
        names = "--frames",
        paramLabel = "<first>-<last>",
        description =
            "Paste on the images of this range of the series, counting from 1 in the order the"
                + " pane scrolls them (default: the image shown).")
    String frames;

    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field("graphics", "array", "ids of the graphics pasted on the image shown") // NON-NLS
          .field("graphics[]", GraphicId.class, "a graphic id") // NON-NLS
          .field("images", int.class, "images that received the graphics") // NON-NLS
          .build();
    }

    @Override
    protected void run() {
      int[] range = frames == null ? null : range(frames);
      String body =
          GuiExecutor.invokeAndRethrow(
              () -> {
                ViewCanvas<?> view =
                    target.resolve().orElseThrow(() -> invalid("No view is selected: give --view"));
                if (view.getImage() == null) {
                  throw new IllegalStateException("The pane shows no image");
                }
                GraphicClipboard clipboard = DefaultView2d.GRAPHIC_CLIPBOARD;
                if (!clipboard.hasContent()) {
                  throw new IllegalStateException(
                      "The clipboard holds no graphic: copy or cut one first");
                }
                PasteMode mode = at == null ? PasteMode.IN_PLACE : PasteMode.CURSOR;
                Point2D point = at == null ? null : at.toPoint();
                List<ImageElement> images = range == null ? List.of() : imagesOf(view, range);
                boolean shown = range == null || images.contains(view.getImage());
                // the other images first: a paste from another Weasis reads the same clipboard
                int others = clipboard.pasteOn(view, images, mode, point);
                settleUndo(view);
                List<Graphic> pasted = shown ? clipboard.paste(view, mode, point) : List.of();
                settleUndo(view);
                JsonArrayBuilder ids = JsonUtil.createArrayBuilder();
                pasted.forEach(g -> ids.add(g.getUuid()));
                return JsonUtil.createObjectBuilder()
                    .add("graphics", ids) // NON-NLS
                    .add("images", others + (shown ? 1 : 0)) // NON-NLS
                    .build()
                    .toString();
              });
      print(body);
    }

    /** The two bounds of {@code first-last}, from 1. */
    private int[] range(String text) {
      String[] parts = text.trim().split("-", -1);
      try {
        int first = Integer.parseInt(parts[0].trim());
        int last = parts.length == 1 ? first : Integer.parseInt(parts[1].trim());
        if (parts.length > 2 || first < 1 || last < first) {
          throw new NumberFormatException(text);
        }
        return new int[] {first, last};
      } catch (NumberFormatException e) {
        throw invalid("--frames is a range first-last, counting from 1: " + text);
      }
    }

    /** The images of a range of the series, in the order the pane scrolls them. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private List<ImageElement> imagesOf(ViewCanvas view, int[] range) {
      MediaSeries series = view.getSeries();
      if (series == null) {
        throw new IllegalStateException("The pane shows no series");
      }
      List<?> all =
          series.copyOfMedias(
              (Filter) view.getActionValue(ActionW.FILTERED_SERIES.cmd()),
              view.getCurrentSortComparator());
      if (range[1] > all.size()) {
        throw invalid("--frames ends after the last image of the series (" + all.size() + ")");
      }
      List<ImageElement> images = new ArrayList<>();
      for (Object media : all.subList(range[0] - 1, range[1])) {
        if (media instanceof ImageElement image) {
          images.add(image);
        }
      }
      return images;
    }
  }

  @Command(
      name = "vertex",
      description =
          "Adds or removes a vertex of a graphic with a free number of points (polyline, polygon,"
              + " open or closed path): --add puts one on a segment, at its middle or at the point"
              + " of the segment closest to --at; --remove takes one out, as long as the graphic"
              + " keeps the points it needs.")
  @Since("5.0")
  static class Vertex extends AbstractVerb implements Returns {
    @Mixin PaneOptions target;

    @Option(
        names = "--graphic",
        paramLabel = "<graphic-id>",
        required = true,
        description = "A graphic of the pane, from view2d:graphics.")
    GraphicId graphic;

    @ArgGroup(multiplicity = "1")
    Action action;

    static class Action {
      @Option(names = "--add", description = "Insert a vertex on --segment.")
      boolean add;

      @Option(names = "--remove", description = "Remove the vertex --index.")
      boolean remove;
    }

    @Option(
        names = "--segment",
        paramLabel = "<n>",
        description =
            "With --add, the segment that receives the vertex, from 1: segment n joins the points"
                + " n and n+1, the last one of a closed path closes it.")
    Integer segment;

    @Option(
        names = "--index",
        paramLabel = "<n>",
        description = "With --remove, the vertex to remove, from 1.")
    Integer index;

    @Option(
        names = "--at",
        paramLabel = "<image-point>",
        description =
            "With --add, a point x,y in image pixels: the vertex lands on the point of the"
                + " segment closest to it (default: the middle of the segment).")
    ImagePoint at;

    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field("graphic", GraphicId.class, "the graphic") // NON-NLS
          .field("index", int.class, "the vertex added or removed, from 1") // NON-NLS
          .field("point", ImagePoint.class, "where it is, or was, in image pixels") // NON-NLS
          .field("points", int.class, "points of the graphic afterwards") // NON-NLS
          .build();
    }

    @Override
    protected void run() {
      if (action.add && segment == null) {
        throw invalid("--add needs --segment");
      }
      if (action.remove && index == null) {
        throw invalid("--remove needs --index");
      }
      String body =
          GuiExecutor.invokeAndRethrow(
              () -> {
                ViewCanvas<?> view =
                    target.resolve().orElseThrow(() -> invalid("No view is selected: give --view"));
                Graphic found = chosen(view, List.of(graphic)).getFirst();
                if (!GraphicClipboard.isEditable(found)) {
                  throw new IllegalStateException(
                      "The graphic " + graphic + " is on a locked layer");
                }
                if (!(found instanceof DragGraphic path) || !MidpointHandles.accepts(found)) {
                  throw new IllegalStateException(
                      "The graphic " + graphic + " has a fixed number of points");
                }
                int position;
                Point2D point;
                settleUndo(view);
                if (action.add) {
                  point =
                      MidpointHandles.pointOnSegment(
                          path, segment - 1, at == null ? null : at.toPoint());
                  if (point == null) {
                    throw invalid("The graphic has no segment " + segment);
                  }
                  Point2D[] ends = path.getSegment(segment - 1);
                  if (ends != null && (point.equals(ends[0]) || point.equals(ends[1]))) {
                    throw invalid(
                        "The point of segment "
                            + segment
                            + " closest to --at is one of its ends: a vertex is already there");
                  }
                  position = path.insertHandlePoint(segment - 1, point);
                  if (position < 0) {
                    throw invalid("The graphic has no segment " + segment);
                  }
                  path.buildShape(null);
                } else {
                  if (!path.canRemoveHandlePoint(index - 1)) {
                    throw invalid(
                        "The vertex "
                            + index
                            + " cannot be removed: no such vertex, or the graphic needs every"
                            + " point it has");
                  }
                  position = index - 1;
                  point = path.removeHandlePoint(position, null);
                }
                found.anchorOn(view);
                view.getJComponent().repaint();
                settleUndo(view);
                return JsonUtil.createObjectBuilder()
                    .add("graphic", found.getUuid()) // NON-NLS
                    .add("index", position + 1) // NON-NLS
                    .add("point", point.getX() + "," + point.getY()) // NON-NLS
                    .add("points", found.getPts().size()) // NON-NLS
                    .build()
                    .toString();
              });
      print(body);
    }
  }
}
