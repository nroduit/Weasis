/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.hp;

import jakarta.json.JsonArray;
import jakarta.json.JsonArrayBuilder;
import jakarta.json.JsonObject;
import jakarta.json.JsonObjectBuilder;
import jakarta.json.JsonReader;
import jakarta.json.JsonString;
import jakarta.json.JsonValue;
import jakarta.json.JsonWriter;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;
import org.dcm4che3.data.Tag;
import org.pf4j.Extension;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.command.AbstractVerb;
import org.weasis.core.api.command.CommandContext;
import org.weasis.core.api.command.CommandExtension;
import org.weasis.core.api.command.CommandFailure;
import org.weasis.core.api.command.CommandManager;
import org.weasis.core.api.command.CommandOrigin;
import org.weasis.core.api.command.CommandResult;
import org.weasis.core.api.command.InputPath;
import org.weasis.core.api.command.OutputPath;
import org.weasis.core.api.command.ResultSchema;
import org.weasis.core.api.command.Returns;
import org.weasis.core.api.command.Since;
import org.weasis.core.api.gui.util.AppProperties;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.IdentityMask;
import org.weasis.core.api.media.data.MediaElement;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.core.api.util.LayeredDocument.Entry;
import org.weasis.core.ui.docking.Shell;
import org.weasis.core.ui.docking.ShellState;
import org.weasis.core.ui.docking.ws.WorkspaceManager;
import org.weasis.core.ui.docking.ws.WorkspaceView;
import org.weasis.core.ui.docking.ws.setup.Setup;
import org.weasis.core.ui.docking.ws.setup.Setup.Part;
import org.weasis.core.ui.docking.ws.setup.Setup.Slot;
import org.weasis.core.ui.docking.ws.setup.Setups;
import org.weasis.core.ui.docking.ws.snapshot.WorkspaceSnapshot;
import org.weasis.core.ui.docking.ws.snapshot.WorkspaceSnapshotIO;
import org.weasis.core.ui.editor.Relevance;
import org.weasis.core.ui.editor.SeriesViewerFactory;
import org.weasis.core.ui.editor.UiProfile;
import org.weasis.core.ui.editor.UiProfiles;
import org.weasis.core.ui.editor.ViewerRestorer;
import org.weasis.core.ui.editor.image.ImageViewerPlugin;
import org.weasis.core.ui.editor.image.ViewCanvas;
import org.weasis.core.ui.editor.image.ViewerPlugin;
import org.weasis.core.ui.util.ToolBarContainer;
import org.weasis.core.ui.util.Toolbar;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.pref.node.DicomEcho;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.ParentCommand;

/**
 * Command namespace {@code setup}: how the interface is arranged, saved to a file or under a name
 * and opened again, on the same images or on others. See {@link Setup} for the document.
 */
@Extension
@Command(
    name = "setup",
    description =
        "Setups: the arrangement of the interface (what is around the viewers, the windows and "
            + "the grids, the display of each pane) saved as one document and opened again. "
            + "Without data it names no study and other images fill it; with data it also names "
            + "the series of each pane and holds the drawings.",
    subcommands = {
      SetupCommands.Save.class,
      SetupCommands.Open.class,
      SetupCommands.ListSetups.class,
      SetupCommands.Delete.class
    })
@Since("5.0")
public class SetupCommands implements CommandExtension {

  private static final Logger LOGGER = LoggerFactory.getLogger(SetupCommands.class);

  static final String SOURCES = "sources"; // NON-NLS
  static final String PROTOCOL = "protocol"; // NON-NLS
  private static final String VIEWER_2D = "2d"; // NON-NLS

  private Supplier<DicomModel> modelSupplier = HpCommands::findModel;

  @Override
  public String getNamespace() {
    return "setup"; // NON-NLS
  }

  @Override
  public Object getCommandModel() {
    return this;
  }

  /** Replaces the model lookup, for headless tests. */
  SetupCommands with(Supplier<DicomModel> model) {
    this.modelSupplier = Objects.requireNonNull(model);
    return this;
  }

  abstract static class Verb extends AbstractVerb implements Returns {
    @ParentCommand SetupCommands parent;
  }

  // ------------------------------------------------------------------------------- capture

  /**
   * The display as a setup. On the event dispatch thread.
   *
   * @throws IllegalStateException when data is asked and no loaded study is displayed
   */
  static JsonObject capture(
      DicomModel model, WorkspaceManager manager, String label, Set<Part> parts, boolean widths) {
    WorkspaceSnapshot snapshot = manager.capture();
    Shell shell = Shell.current();
    if (shell != null) {
      snapshot = snapshot.withShell(ShellState.capture(shell));
    }
    JsonObject sources = null;
    JsonObject graphics = null;
    if (parts.contains(Part.DATA)) {
      if (model == null) {
        throw new IllegalStateException("No loaded study is displayed");
      }
      Session session = SessionActions.capture(model, manager, label, false);
      // a setup is a file that travels: it names no file of this machine
      JsonObject json = session.withoutPaths().toJson();
      JsonObjectBuilder extra = JsonUtil.createObjectBuilder();
      for (String key : List.of(SOURCES, PROTOCOL, "step", "bindings", "derived")) { // NON-NLS
        if (json.containsKey(key)) {
          extra.add(key, json.get(key));
        }
      }
      sources = extra.build();
      if (parts.contains(Part.GRAPHICS)) {
        JsonObjectBuilder g = JsonUtil.createObjectBuilder();
        CheckpointService.graphicsOf(manager).forEach(g::add);
        graphics = g.build();
      }
    }
    return Setup.compose(
        label,
        Instant.now().toString(),
        AppProperties.WEASIS_VERSION,
        CommandManager.current() == null ? "" : apiVersion(),
        parts,
        WorkspaceSnapshotIO.toJson(snapshot),
        around(),
        widths,
        sources,
        graphics);
  }

  private static String apiVersion() {
    // read at run time: a constant of another module would be copied here by the compiler
    try {
      return String.valueOf(CommandManager.class.getField("API_VERSION").get(null)); // NON-NLS
    } catch (ReflectiveOperationException e) {
      return "";
    }
  }

  /** What is around the viewers now, as a UI profile writes it, without the shell. */
  private static JsonObject around() {
    JsonObjectBuilder json = JsonUtil.createObjectBuilder();
    ToolBarContainer container = GuiUtils.getUICore().getToolbarContainer();
    if (container != null) {
      JsonArrayBuilder row = JsonUtil.createArrayBuilder();
      container.shownBars().stream().map(Toolbar::getToolbarId).forEach(row::add);
      json.add(UiProfile.TOOLBARS, row);
    }
    UiProfiles.active()
        .ifPresent(
            profile -> {
              JsonObject p = profile.toJson();
              for (String key :
                  List.of(
                      UiProfile.MENUS,
                      UiProfile.MOUSE,
                      UiProfile.MEASUREMENT_PROFILE,
                      UiProfile.TOOLS_ONCE)) {
                if (p.containsKey(key)) {
                  json.add(key, p.get(key));
                }
              }
            });
    return json.build();
  }

  // ------------------------------------------------------------------------------- open

  /** What an open did. */
  record Opened(
      Set<Part> parts,
      List<JsonObject> filled,
      List<JsonObject> empty,
      List<String> skipped,
      List<String> missing,
      List<String> retrieved,
      List<String> views) {}

  /**
   * Applies a setup. Off the event dispatch thread: a study of a setup with data that is not loaded
   * is retrieved first when its archive is a DICOM node of this installation.
   */
  static Opened open(
      JsonObject setup, Set<Part> asked, DicomModel model, CommandOrigin origin, String label) {
    Set<Part> parts = Setup.parts(setup);
    parts.retainAll(asked);
    boolean withData = Setup.withData(setup) && parts.contains(Part.DATA);
    List<String> missing = new ArrayList<>();
    List<String> retrieved = new ArrayList<>();
    JsonObject data = withData ? setup.getJsonObject(Part.DATA.key()) : null;
    if (data != null && model != null) {
      fetch(data, model, origin, missing, retrieved);
    }
    // the previous display is one rollback away
    CommandManager.stateBoundary().checkpoint("before the setup " + label, origin); // NON-NLS
    if (data != null && missing.isEmpty()) {
      rebuildDerived(data);
    }
    List<JsonObject> filled = new ArrayList<>();
    List<JsonObject> empty = new ArrayList<>();
    List<String> skipped = new ArrayList<>();
    List<String> views = new ArrayList<>();
    WorkspaceManager manager = StateCommands.manager();
    GuiExecutor.invokeAndRethrow(
        () -> {
          JsonObject snapshot = Setup.snapshot(setup, parts);
          if (snapshot != null && model != null) {
            hang(snapshot, model, manager, filled, empty, skipped);
          }
          if (parts.contains(Part.AROUND)
              && setup.get(Part.AROUND.key()) instanceof JsonObject around) {
            Relevance.settle();
            skipped.addAll(applyAround(around, label));
          }
          if (data != null
              && missing.isEmpty()
              && parts.contains(Part.GRAPHICS)
              && setup.get(Part.GRAPHICS.key()) instanceof JsonObject graphics) {
            skipped.addAll(applyGraphics(graphics, snapshot, model, manager, origin));
          }
          if (data != null && missing.isEmpty() && data.containsKey(PROTOCOL)) {
            reattach(data, snapshot, model, manager);
          }
          manager.getViews().stream().map(WorkspaceView::viewId).forEach(views::add);
        });
    return new Opened(parts, filled, empty, skipped, missing, retrieved, views);
  }

  /** Retrieves the studies of the data part that are not loaded, when their archive is a node. */
  private static void fetch(
      JsonObject data,
      DicomModel model,
      CommandOrigin origin,
      List<String> missing,
      List<String> retrieved) {
    JsonArray sources = data.getJsonArray(SOURCES);
    if (sources == null) {
      return;
    }
    for (JsonObject source : sources.getValuesAs(JsonObject.class)) {
      String archive = source.getString("archive", Session.LOCAL); // NON-NLS
      JsonArray studies = source.getJsonArray("studies"); // NON-NLS
      for (int i = 0; studies != null && i < studies.size(); i++) {
        String uid = studies.getString(i);
        if (model.getStudyNode(uid) != null) {
          continue;
        }
        if (!Session.LOCAL.equals(archive) && DicomEcho.findNode(archive).isPresent()) {
          // through the verb, so the policy of the caller and the rights of the user apply
          CommandResult result =
              CommandManager.current()
                  .run(
                      List.of(
                          "dicom:retrieve", // NON-NLS
                          "--node", // NON-NLS
                          archive,
                          "--study", // NON-NLS
                          uid,
                          "--wait", // NON-NLS
                          "all"), // NON-NLS
                      origin);
          if (result.status() == CommandResult.OK && model.getStudyNode(uid) != null) {
            retrieved.add(uid);
            continue;
          }
          LOGGER.info("The study of a setup could not be retrieved from {}", archive);
        }
        missing.add(uid);
      }
    }
  }

  private static void rebuildDerived(JsonObject data) {
    try {
      SessionActions.rebuildDerived(session(data, null));
    } catch (RuntimeException e) {
      LOGGER.warn("Cannot derive the series of the setup", e);
    }
  }

  /** The data part as a session, for the code that restores one. */
  private static Session session(JsonObject data, JsonObject snapshot) {
    Instant now = Instant.now();
    JsonObjectBuilder json =
        JsonUtil.createObjectBuilder()
            .add(Setup.ID, now.toString())
            .add("created", now.toString()) // NON-NLS
            .add("updated", now.toString()); // NON-NLS
    for (String key : List.of(SOURCES, PROTOCOL, "step", "bindings", "derived")) { // NON-NLS
      if (data.containsKey(key)) {
        json.add(key, data.get(key));
      }
    }
    json.add(
        "workspace", // NON-NLS
        snapshot == null
            ? JsonUtil.createObjectBuilder().add("windows", JsonUtil.createArrayBuilder()).build()
            : snapshot);
    return Session.fromJson(json.build());
  }

  /**
   * Hangs the layout: the places whose series is loaded keep it, the others are filled in order
   * with the series the viewers showed before, then with the other series of the selected study.
   */
  private static void hang(
      JsonObject merged,
      DicomModel model,
      WorkspaceManager manager,
      List<JsonObject> filled,
      List<JsonObject> empty,
      List<String> skipped) {
    List<Slot> slots = Setup.slots(merged);
    Set<String> named = new LinkedHashSet<>();
    for (Slot slot : slots) {
      if (slot.series() != null && model.findSeries(slot.series()).isPresent()) {
        named.add(slot.series());
      }
    }
    List<String> candidates = new ArrayList<>();
    for (String id : candidates(model, manager)) {
      if (!named.contains(id) && !candidates.contains(id)) {
        candidates.add(id);
      }
    }
    Map<String, SeriesViewerFactory> factories = new LinkedHashMap<>();
    for (SeriesViewerFactory factory : GuiUtils.getUICore().getSeriesViewerFactories()) {
      factories.putIfAbsent(factory.getViewerTypeId(), factory);
    }
    Map<String, Integer> viewers = new LinkedHashMap<>();
    List<String> used = new ArrayList<>(named);
    JsonObject snapshot =
        Setup.fill(
            merged,
            slot -> {
              int viewer = viewers.computeIfAbsent(slot.path(), k -> viewers.size() + 1);
              JsonObjectBuilder place =
                  JsonUtil.createObjectBuilder()
                      .add("viewer", viewer) // NON-NLS
                      .add("viewerType", slot.viewerType()); // NON-NLS
              if (slot.pane() > 0) {
                place.add("pane", slot.pane()); // NON-NLS
              }
              if (slot.series() != null && named.contains(slot.series())) {
                return slot.series();
              }
              SeriesViewerFactory factory = factories.get(slot.viewerType());
              String picked = null;
              for (String id : candidates) {
                MediaSeries<? extends MediaElement> series = model.findSeries(id).orElse(null);
                if (series != null && fits(series, slot, factory)) {
                  picked = id;
                  break;
                }
              }
              if (picked == null && slot.pane() == 0) {
                // a viewer that builds a volume may take a series a pane already shows
                for (String id : used) {
                  MediaSeries<? extends MediaElement> series = model.findSeries(id).orElse(null);
                  if (series != null && fits(series, slot, factory)) {
                    picked = id;
                    break;
                  }
                }
              }
              if (picked == null) {
                empty.add(place.build());
                return null;
              }
              if (candidates.remove(picked)) {
                used.add(picked);
              }
              MediaSeries<? extends MediaElement> series = model.findSeries(picked).orElseThrow();
              String modality = TagD.getTagValue(series, Tag.Modality, String.class);
              if (slot.modality() != null && !slot.modality().equals(modality)) {
                skipped.add(
                    "viewer "
                        + viewer
                        + " pane "
                        + slot.pane()
                        + ": the window of "
                        + slot.modality()
                        + " is not applied to "
                        + modality); // NON-NLS
              }
              String shown = picked;
              filled.add(place.add(Setup.SERIES, shown).build());
              return shown;
            });
    List<String> dropped = new ArrayList<>();
    JsonObject shown = Setup.withoutEmptyViewers(snapshot, dropped);
    if (shown == null) {
      return; // nothing to show: the layout waits, the viewers that are open stay
    }
    List<WorkspaceView> pool = manager.getViews();
    manager.restore(WorkspaceSnapshotIO.fromJson(shown), new ViewerRestorer(pool));
    for (WorkspaceView leftover : pool) {
      if (!manager.isShowing(leftover) && leftover instanceof ViewerPlugin<?> plugin) {
        plugin.close();
        plugin.handleFocusAfterClosing();
      }
    }
  }

  private static boolean fits(
      MediaSeries<? extends MediaElement> series, Slot slot, SeriesViewerFactory factory) {
    if (factory == null || !factory.canReadSeries(series)) {
      return false;
    }
    // a viewer that shows one series builds a volume from it
    return slot.pane() > 0 || VIEWER_2D.equals(slot.viewerType()) || series.isSuitableFor3d();
  }

  /**
   * The series that fill a mould, in order: those the selected viewer shows, pane by pane, then
   * those of the other viewers, then the other series of the study selected in the explorer (the
   * study of the first shown series otherwise), in the order of the explorer. All of one patient,
   * the one of the first: a viewer never mixes two.
   */
  static List<String> candidates(DicomModel model, WorkspaceManager manager) {
    List<MediaSeries<?>> shown = new ArrayList<>();
    List<WorkspaceView> views = new ArrayList<>(manager.getViews());
    manager
        .selectedView()
        .ifPresent(
            selected -> {
              if (views.remove(selected)) {
                views.addFirst(selected);
              }
            });
    for (WorkspaceView view : views) {
      if (view instanceof ImageViewerPlugin<?> plugin) {
        for (ViewCanvas<?> pane : plugin.getImagePanels()) {
          if (pane.getSeries() != null) {
            shown.add(pane.getSeries());
          }
        }
      }
      if (view instanceof ViewerPlugin<?> plugin && plugin.getOpenSeries() != null) {
        shown.addAll(plugin.getOpenSeries());
      }
    }
    List<String> ids = new ArrayList<>();
    MediaSeriesGroup patient = null;
    MediaSeriesGroup study = null;
    for (MediaSeries<?> series : shown) {
      String id = idOf(series);
      if (id == null || ids.contains(id) || model.findSeries(id).isEmpty()) {
        continue;
      }
      MediaSeriesGroup owner = model.getParent(series, DicomModel.patient);
      if (patient == null) {
        patient = owner;
        study = model.getParent(series, DicomModel.study);
      }
      if (owner == patient) {
        ids.add(id);
      }
    }
    for (DicomSeries selected : HpCommands.explorerSelection()) {
      MediaSeriesGroup parent = model.getParent(selected, DicomModel.study);
      if (parent != null
          && (patient == null || model.getParent(selected, DicomModel.patient) == patient)) {
        study = parent;
        break;
      }
    }
    if (study != null) {
      for (MediaSeriesGroup item : model.getChildren(study)) {
        if (item instanceof MediaSeries<?> series) {
          String id = idOf(series);
          if (id != null && !ids.contains(id)) {
            ids.add(id);
          }
        }
      }
    }
    return ids;
  }

  private static String idOf(MediaSeries<?> series) {
    Object id = series.getTagValue(series.getTagID());
    return id == null ? null : id.toString();
  }

  /**
   * Lays the part around the viewers: the shell, then the toolbars, the menu entries, the mouse
   * bindings and the measurement profile as a profile the setup holds until it is released.
   *
   * @return what could not be applied
   */
  private static List<String> applyAround(JsonObject around, String label) {
    List<String> skipped = new ArrayList<>();
    Shell shell = Shell.current();
    ShellState state =
        around.get(ShellState.SHELL) instanceof JsonObject s ? ShellState.fromJson(s) : null;
    JsonObjectBuilder json = JsonUtil.createObjectBuilder(around).add(Setup.ID, "setup"); // NON-NLS
    json.remove(ShellState.SHELL);
    json.add(UiProfile.NAME, label);
    UiProfile profile;
    try {
      profile = UiProfile.fromJson(json.build());
    } catch (RuntimeException e) {
      skipped.add("around: " + e.getMessage()); // NON-NLS
      profile = null;
    }
    if (profile != null
        && (profile.toolbars() != null
            || profile.menus() != null
            || profile.mouse() != null
            || profile.measurementProfile() != null)) {
      UiProfiles.pin(profile, GuiUtils.getUICore().getSelectedPlugin().orElse(null));
      ToolBarContainer container = GuiUtils.getUICore().getToolbarContainer();
      if (container != null) {
        container.applyContext(org.weasis.core.ui.editor.ViewContexts.current(), profile);
      }
    }
    if (shell != null && state != null) {
      for (String tool : ShellState.apply(state, shell)) {
        skipped.add("tool " + tool + ": not offered here"); // NON-NLS
      }
    }
    return skipped;
  }

  private static List<String> applyGraphics(
      JsonObject graphics,
      JsonObject snapshot,
      DicomModel model,
      WorkspaceManager manager,
      CommandOrigin origin) {
    Map<String, String> byImage = new LinkedHashMap<>();
    graphics.forEach(
        (key, value) -> {
          if (value instanceof JsonString xml) {
            byImage.put(key, xml.getString());
          }
        });
    Instant now = Instant.now();
    Checkpoint holder =
        new Checkpoint(
            now.toString(),
            0,
            now,
            "setup", // NON-NLS
            origin,
            snapshot == null ? manager.capture() : WorkspaceSnapshotIO.fromJson(snapshot),
            byImage,
            Set.of(),
            null,
            null,
            0,
            Map.of(),
            List.of(),
            false);
    return CheckpointService.applyGraphics(holder, model, manager);
  }

  private static void reattach(
      JsonObject data, JsonObject snapshot, DicomModel model, WorkspaceManager manager) {
    try {
      StateCommands.reattach(session(data, snapshot), model, manager);
    } catch (RuntimeException e) {
      LOGGER.warn("Cannot give the setup its protocol back", e);
    }
  }

  // ------------------------------------------------------------------------------- files

  static JsonObject read(Path file) throws IOException {
    try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8);
        JsonReader reader = JsonUtil.createReader(in)) {
      return Setup.check(reader.readObject());
    } catch (jakarta.json.JsonException | IllegalStateException e) {
      throw new IllegalArgumentException("Not a setup file: " + e.getMessage(), e);
    }
  }

  static void write(JsonObject setup, Path file) throws IOException {
    if (file.getParent() != null) {
      Files.createDirectories(file.getParent());
    }
    try (Writer out = Files.newBufferedWriter(file, StandardCharsets.UTF_8);
        JsonWriter writer = JsonUtil.createWriter(out)) {
      writer.writeObject(setup);
    }
  }

  private static JsonArrayBuilder strings(Iterable<String> values) {
    JsonArrayBuilder array = JsonUtil.createArrayBuilder();
    values.forEach(array::add);
    return array;
  }

  private static JsonArrayBuilder partNames(Set<Part> parts) {
    JsonArrayBuilder array = JsonUtil.createArrayBuilder();
    parts.forEach(p -> array.add(p.key()));
    return array;
  }

  // ------------------------------------------------------------------------------- verbs

  @Command(
      name = "save",
      description =
          "Saves the arrangement of the interface as a setup, to a file (--out) or under a name "
              + "of the user (--name). By default it holds three parts and names no study: "
              + "'around' (the tools of each slot, the toolbars, the menu entries, the mouse "
              + "bindings, the measurement profile), 'layout' (the windows, the viewers and "
              + "their grid) and 'views' (the display of each pane). --with-data adds 'data' "
              + "(the series and the image of each pane, the studies and their archives) and "
              + "'graphics' (the drawings of the shown images): such a file is patient data, "
              + "it is not kept under a name and its owner deletes it.")
  @Since("5.0")
  static class Save extends Verb {
    @Option(
        names = "--out",
        paramLabel = "<output-path>",
        description = "Write the setup to this file (" + Setup.EXTENSION + " by convention).")
    OutputPath file;

    @Option(
        names = "--force",
        description = "Replace the file when it exists and was not written by this session.")
    boolean force;

    @Option(
        names = "--name",
        paramLabel = "<setup-id>",
        description = "Keep the setup under this id in the settings of the user; never with data.")
    String name;

    @Option(
        names = "--label",
        paramLabel = "<text>",
        description = "A label for the lists and for the entry that restores the display.")
    String label;

    @Option(
        names = "--with-data",
        description = "Adds the series of each pane, the studies and the drawings.")
    boolean withData;

    @Option(
        names = "--parts",
        split = ",",
        paramLabel = "<part>",
        description =
            "The parts to save: around, layout, views, and with --with-data data, graphics "
                + "(default: all the parts allowed).")
    List<String> partNames;

    @Option(
        names = "--widths",
        description =
            "Keeps the widths and the ratios of the two sides, which a setup leaves to each "
                + "user otherwise.")
    boolean widths;

    @Override
    protected void run() throws IOException {
      if ((file == null) == (name == null)) {
        throw invalid("Give --out <output-path> or --name <setup-id>");
      }
      if (name != null && withData) {
        throw invalid("A setup with data is saved to a file, not under a name");
      }
      Set<Part> parts = withData ? Part.all() : Part.arrangement();
      if (partNames != null) {
        Set<Part> asked = Part.parse(partNames);
        if (!withData && asked.stream().anyMatch(Part::identifies)) {
          throw invalid("The parts data and graphics need --with-data");
        }
        parts = asked;
      }
      if (parts.contains(Part.GRAPHICS) && !parts.contains(Part.DATA)) {
        throw invalid("The drawings belong to their images: the part graphics needs data");
      }
      if ((parts.contains(Part.VIEWS) || parts.contains(Part.DATA))
          && !parts.contains(Part.LAYOUT)) {
        throw invalid("The parts views and data are places of the layout: add the part layout");
      }
      Set<Part> chosen = parts;
      String text = label != null ? label : name;
      DicomModel model = parent.modelSupplier.get();
      JsonObject setup =
          GuiExecutor.invokeAndRethrow(
              () ->
                  IdentityMask.callForCommand(
                      () -> capture(model, StateCommands.manager(), text, chosen, widths)));
      Setup.check(setup);
      JsonObjectBuilder json = JsonUtil.createObjectBuilder();
      if (file != null) {
        write(setup, file.value());
        CommandContext.current().addFile(file.value());
        json.add("file", file.toAbsolutePath().toString()); // NON-NLS
      } else {
        Setups.put(name, setup);
        json.add("setup", name); // NON-NLS
      }
      json.add("parts", partNames(Setup.parts(setup))) // NON-NLS
          .add("data", Setup.withData(setup)); // NON-NLS
      print(
          isJson()
              ? json.build().toString()
              : "saved "
                  + (file != null ? file.toAbsolutePath() : name)
                  + (Setup.withData(setup)
                      ? " (with data: this file names studies, delete it when it is no longer"
                          + " needed)"
                      : "")); // NON-NLS
    }

    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field("file", String.class, "the file written, with --out") // NON-NLS
          .field("setup", String.class, "the id kept, with --name") // NON-NLS
          .field("parts", "array", "the parts the setup holds") // NON-NLS
          .field("data", boolean.class, "whether it names studies") // NON-NLS
          .build();
    }
  }

  @Command(
      name = "open",
      description =
          "Opens a setup from a file (--file) or by its name (--name): the parts it holds are "
              + "applied, the others leave the interface as it is. A place of the layout whose "
              + "series is loaded shows it again; the other places are filled in order with the "
              + "series the viewers showed, then with the other series of the selected study, "
              + "and take the display saved for the place (a window saved on another modality "
              + "is not applied). A study of a setup with data that is not loaded is retrieved "
              + "first when its archive is a DICOM node of this installation. The display "
              + "before is kept: 'state:rollback' or Window > Restore the display brings it "
              + "back. A link may only open a setup without data.")
  @Since("5.0")
  static class Open extends Verb {
    @Option(names = "--file", paramLabel = "<input-path>", description = "Setup file to open.")
    InputPath file;

    @Option(
        names = "--name",
        paramLabel = "<setup-id>",
        description = "Setup id from 'setup:list'.")
    String name;

    @Option(
        names = "--parts",
        split = ",",
        paramLabel = "<part>",
        description = "Apply these parts only: around, layout, views, data, graphics.")
    List<String> partNames;

    @Override
    protected void run() throws IOException {
      if ((file == null) == (name == null)) {
        throw invalid("Give --file <input-path> or --name <setup-id>");
      }
      JsonObject setup =
          file != null
              ? read(file.value())
              : Setups.find(name)
                  .orElseThrow(
                      () ->
                          CommandFailure.unknownHandle(
                              "Unknown setup: " + name, "setup:list")); // NON-NLS
      CommandOrigin origin = CommandContext.current().origin();
      if (origin == CommandOrigin.URI && Setup.withData(setup)) {
        throw new IllegalArgumentException("A link may only open a setup without data");
      }
      Set<Part> asked = partNames == null ? Part.all() : Part.parse(partNames);
      String text =
          setup.getString(Setup.LABEL, file != null ? file.value().getFileName().toString() : name);
      Opened opened = open(setup, asked, parent.modelSupplier.get(), origin, text);
      JsonObjectBuilder json =
          JsonUtil.createObjectBuilder()
              .add("label", text) // NON-NLS
              .add("parts", partNames(opened.parts())) // NON-NLS
              .add("data", Setup.withData(setup) && opened.parts().contains(Part.DATA)); // NON-NLS
      JsonArrayBuilder filled = JsonUtil.createArrayBuilder();
      opened.filled().forEach(filled::add);
      JsonArrayBuilder empty = JsonUtil.createArrayBuilder();
      opened.empty().forEach(empty::add);
      json.add("filled", filled) // NON-NLS
          .add("empty", empty) // NON-NLS
          .add("skipped", strings(opened.skipped())) // NON-NLS
          .add("missing", strings(opened.missing())) // NON-NLS
          .add("retrieved", strings(opened.retrieved())) // NON-NLS
          .add("views", strings(opened.views())); // NON-NLS
      JsonObject result = json.build();
      print(
          isJson()
              ? result.toString()
              : "opened "
                  + text
                  + ": "
                  + opened.filled().size()
                  + " filled, "
                  + opened.empty().size()
                  + " empty"
                  + (opened.skipped().isEmpty()
                      ? ""
                      : "; skipped: " + String.join("; ", opened.skipped()))
                  + (opened.missing().isEmpty()
                      ? ""
                      : "; missing studies: " + String.join(", ", opened.missing()))); // NON-NLS
    }

    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field("label", String.class, "the label of the setup") // NON-NLS
          .field("parts", "array", "the parts applied") // NON-NLS
          .field("data", boolean.class, "whether its data part was applied") // NON-NLS
          .field(
              "filled",
              "array",
              "the places of the layout filled by a series that was open: viewer and pane "
                  + "numbers, viewer type, series") // NON-NLS
          .field("empty", "array", "the places left without a series") // NON-NLS
          .field("skipped", "array", "what was not applied, in words") // NON-NLS
          .field("missing", "array", "study UIDs of the setup that are not loaded") // NON-NLS
          .field("retrieved", "array", "study UIDs retrieved from their archive") // NON-NLS
          .field("views", "array", "ids of the views shown afterwards") // NON-NLS
          .build();
    }
  }

  @Command(
      name = "list",
      description =
          "The named setups of this installation, by layer (built-in, site, user); they hold no "
              + "data.")
  @Since("5.0")
  static class ListSetups extends Verb {
    @Override
    protected void run() {
      JsonArrayBuilder array = JsonUtil.createArrayBuilder();
      StringBuilder text = new StringBuilder();
      for (Entry entry : Setups.entries()) {
        JsonObject setup = entry.json();
        JsonObjectBuilder json =
            JsonUtil.createObjectBuilder()
                .add("setup", entry.id()) // NON-NLS
                .add("origin", entry.origin().name().toLowerCase(java.util.Locale.ROOT)) // NON-NLS
                .add("locked", entry.locked()) // NON-NLS
                .add("parts", partNames(Setup.parts(setup))); // NON-NLS
        JsonValue label = setup.get(Setup.LABEL);
        if (label != null) {
          json.add("label", label); // NON-NLS
        }
        array.add(json);
        text.append(entry.id())
            .append('\t')
            .append(entry.origin().name().toLowerCase(java.util.Locale.ROOT))
            .append('\t')
            .append(setup.getString(Setup.LABEL, ""))
            .append(System.lineSeparator());
      }
      print(
          isJson()
              ? JsonUtil.createObjectBuilder().add("setups", array).build().toString() // NON-NLS
              : text.toString().stripTrailing());
    }

    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field("setups", "array", "the setups: id, layer, locked flag, parts, label") // NON-NLS
          .build();
    }
  }

  @Command(name = "delete", description = "Deletes a named setup of the user.")
  @Since("5.0")
  static class Delete extends Verb {
    @Option(
        names = "--name",
        required = true,
        paramLabel = "<setup-id>",
        description = "Setup id from 'setup:list'.")
    String name;

    @Override
    protected void run() throws IOException {
      if (!Setups.remove(name)) {
        throw CommandFailure.unknownHandle(
            "No setup of the user with id: " + name, "setup:list"); // NON-NLS
      }
      print(
          isJson()
              ? JsonUtil.createObjectBuilder()
                  .add("setup", name) // NON-NLS
                  .add("deleted", true) // NON-NLS
                  .build()
                  .toString()
              : "deleted " + name); // NON-NLS
    }

    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field("setup", String.class, "the id deleted") // NON-NLS
          .field("deleted", boolean.class, "always true") // NON-NLS
          .build();
    }
  }
}
