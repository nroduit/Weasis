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

import jakarta.json.JsonArrayBuilder;
import jakarta.json.JsonObject;
import jakarta.json.JsonObjectBuilder;
import java.awt.EventQueue;
import java.awt.Window;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.dcm4che3.data.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.command.ScreenRole;
import org.weasis.core.api.explorer.model.DataExplorerModel;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.gui.util.WinUtil;
import org.weasis.core.api.media.data.MediaElement;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.core.ui.docking.ws.WorkspaceManager;
import org.weasis.core.ui.editor.DerivedSeriesProvider;
import org.weasis.core.ui.editor.ExternalDisplay;
import org.weasis.core.ui.editor.PromptPolicy;
import org.weasis.core.ui.editor.ScreenRoles;
import org.weasis.core.ui.editor.SeriesResolver;
import org.weasis.core.ui.editor.SeriesViewer;
import org.weasis.core.ui.editor.SeriesViewerFactory;
import org.weasis.core.ui.editor.SplitLayout;
import org.weasis.core.ui.editor.SplitPosition;
import org.weasis.core.ui.editor.ViewContexts;
import org.weasis.core.ui.editor.ViewerOpenOptions;
import org.weasis.core.ui.editor.ViewerPlacement;
import org.weasis.core.ui.editor.VolumePrefetcher;
import org.weasis.core.ui.editor.image.ComponentGrid;
import org.weasis.core.ui.editor.image.HangingLayout;
import org.weasis.core.ui.editor.image.ImageViewerPlugin;
import org.weasis.core.ui.editor.image.Justification;
import org.weasis.core.ui.editor.image.LayoutComponents;
import org.weasis.core.ui.editor.image.LineProfileView;
import org.weasis.core.ui.editor.image.ViewCanvas;
import org.weasis.core.ui.editor.image.ViewState;
import org.weasis.core.ui.editor.image.ViewerPlugin;
import org.weasis.dicom.codec.DicomVideoElement;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.hp.HangingEngine;
import org.weasis.dicom.codec.hp.HangingEngine.Candidate;
import org.weasis.dicom.codec.hp.HangingEngine.ProtocolScore;
import org.weasis.dicom.codec.hp.HangingPlan;
import org.weasis.dicom.codec.hp.HangingPlan.CellPlan;
import org.weasis.dicom.codec.hp.HangingPlan.Derivation;
import org.weasis.dicom.codec.hp.HangingPlan.Step;
import org.weasis.dicom.codec.hp.ImageBoxPositions;
import org.weasis.dicom.codec.hp.ProtocolJson.Document;
import org.weasis.dicom.codec.hp.ProtocolNames;
import org.weasis.dicom.codec.hp.WeasisExtensions;
import org.weasis.dicom.codec.hp.WeasisExtensions.Display;
import org.weasis.dicom.codec.hp.WeasisExtensions.Dock;
import org.weasis.dicom.codec.hp.WeasisExtensions.ViewerType;
import org.weasis.dicom.explorer.DicomModel;

/**
 * Hangs one step of a {@link HangingPlan} on live viewers, headlessly: the 2D cells of the step
 * become one 2D container that takes the step's {@link HangingLayout}; a display set whose viewer
 * is MPR or 3D opens its own container on its series, docked where the display set says: a tab, a
 * split of the window on a side of the 2D viewer, or a viewer window on another screen. A container
 * of the same patient is reused when the placement says so, otherwise the viewers are created by
 * their factories and docked as the placement asks; hanging again keeps the MPR and 3D viewers that
 * still show their series and closes the ones the new step does not use. The plan stays attached to
 * the viewers it produced, for the verbs that read the active hanging.
 */
public final class HangingPlanApplier {

  private static final Logger LOGGER = LoggerFactory.getLogger(HangingPlanApplier.class);

  /** The viewer type ids of the factories, as {@code workspace:} snapshots name them. */
  static final String TYPE_2D = "2d"; // NON-NLS

  static final String TYPE_MPR = "mpr"; // NON-NLS
  static final String TYPE_3D = "3d"; // NON-NLS
  static final String TYPE_WAVEFORM = "waveform"; // NON-NLS
  static final String TYPE_SR = "sr"; // NON-NLS
  static final String TYPE_AUDIO = "audio"; // NON-NLS

  // An entry leaves with forget(): its value names its key, so the weak key alone never frees it
  private static final Map<ViewerPlugin<?>, Applied> ACTIVE =
      Collections.synchronizedMap(new WeakHashMap<>());

  /**
   * The screen role a 2D container was opened for by a hanging; the container of the step, the one
   * a hanging is hung again in, has none.
   */
  private static final Map<ViewerPlugin<?>, String> ROLE_SCREEN =
      Collections.synchronizedMap(new WeakHashMap<>());

  private static final List<Consumer<Applied>> LISTENERS = new CopyOnWriteArrayList<>();

  /** Told of every hanging applied, on the thread that applied it (the event dispatch thread). */
  public static void addListener(Consumer<Applied> listener) {
    LISTENERS.add(Objects.requireNonNull(listener));
  }

  public static void removeListener(Consumer<Applied> listener) {
    LISTENERS.remove(listener);
  }

  /** A cell of the step and the viewer that shows it, null when nothing could show it. */
  public record Placed(CellPlan cell, ViewerPlugin<?> viewer) {}

  /**
   * What a hanging was computed from, kept with it so the protocol bar and the verbs can re-plan:
   * another step, another candidate.
   *
   * @param model the explorer model holding the series
   * @param patient the patient group the viewers belong to, may be null
   * @param study the study the plan was matched on, may be null
   * @param candidates the protocols the study was matched against
   * @param ranking the candidates that apply to the study, best first
   */
  public record Context(
      DataExplorerModel model,
      MediaSeriesGroup patient,
      MediaSeriesGroup study,
      List<Candidate> candidates,
      List<ProtocolScore> ranking) {
    public Context {
      candidates = candidates == null ? List.of() : List.copyOf(candidates);
      ranking = ranking == null ? List.of() : List.copyOf(ranking);
    }
  }

  /**
   * What a step produced.
   *
   * @param plan the plan applied
   * @param step the index of the step in the plan, from 0
   * @param viewers the viewers used or created, the 2D container first
   * @param placed every cell of the step with its viewer
   * @param warnings what could not be done
   */
  public record Applied(
      HangingPlan plan,
      int step,
      List<ViewerPlugin<?>> viewers,
      List<Placed> placed,
      List<String> warnings,
      Context context) {

    public Applied {
      viewers = List.copyOf(viewers);
      placed = List.copyOf(placed);
      warnings = List.copyOf(warnings);
    }

    /** The 2D container of the hanging, the one a step change re-hangs. */
    public Optional<ViewerPlugin<?>> container() {
      List<ViewerPlugin<?>> flat =
          viewers.stream().filter(v -> TYPE_2D.equals(v.typeId())).toList();
      // not a container opened on the screen some display sets name, when the step has its own
      return flat.stream()
          .filter(v -> !ROLE_SCREEN.containsKey(v))
          .findFirst()
          .or(() -> flat.stream().findFirst());
    }

    /** The cells placed on a viewer, in the order of its layout positions. */
    public List<CellPlan> cellsOn(ViewerPlugin<?> viewer) {
      return placed.stream().filter(p -> p.viewer() == viewer).map(Placed::cell).toList();
    }

    /** The cell at a layout position of a viewer of this hanging. */
    public Optional<CellPlan> cellAt(ViewerPlugin<?> viewer, int position) {
      List<CellPlan> cells = cellsOn(viewer);
      int rank = viewportRank(viewer, position);
      return rank >= 0 && rank < cells.size() ? Optional.of(cells.get(rank)) : Optional.empty();
    }

    /**
     * The rank of a layout position among the viewports of a viewer: the position itself unless the
     * grid holds components ({@link ComponentGrid}), which are not cells of the plan.
     */
    public static int viewportRank(ViewerPlugin<?> viewer, int position) {
      return gridOf(viewer).map(grid -> grid.viewportRank(position)).orElse(position);
    }

    /** The layout position of the viewport of that rank in a viewer. */
    public static int positionOfViewport(ViewerPlugin<?> viewer, int rank) {
      return gridOf(viewer).map(grid -> grid.positionOfViewport(rank)).orElse(rank);
    }

    private static Optional<ComponentGrid> gridOf(ViewerPlugin<?> viewer) {
      return viewer instanceof ImageViewerPlugin<?> image && image.getLayoutModel() != null
          ? ComponentGrid.parse(image.getLayoutModel().getId())
          : Optional.empty();
    }

    /** This hanging with one cell of its step replaced, in the plan and in the placement. */
    public Applied withCell(CellPlan replaced) {
      Step old = stepPlan();
      List<CellPlan> cells = new ArrayList<>();
      for (CellPlan cell : old.cells()) {
        cells.add(cell.cell() == replaced.cell() ? replaced : cell);
      }
      HangingLayout.Builder layout =
          HangingLayout.builder().grid(old.layout().grid()).synch(old.layout().synch());
      layout.select(old.layout().selected());
      for (HangingLayout.Cell cell : old.layout().cells()) {
        if (cell.position() == replaced.cell() && !cell.panes().isEmpty()) {
          ViewState pane = cell.panes().getFirst();
          layout.cell(
              cell.withPanes(
                  List.of(
                      new ViewState(
                          new ViewState.ViewData(replaced.series(), 0, null, null),
                          pane.view(),
                          pane.blend()))));
        } else {
          layout.cell(cell);
        }
      }
      Step step = new Step(old.group(), old.label(), layout.build(), cells);
      List<Step> steps = new ArrayList<>(plan.steps());
      steps.set(this.step, step);
      HangingPlan newPlan =
          new HangingPlan(
              plan.protocolId(),
              plan.name(),
              plan.level(),
              plan.score(),
              plan.reasons(),
              steps,
              plan.unresolved());
      List<Placed> newPlaced = new ArrayList<>();
      for (Placed p : placed) {
        newPlaced.add(p.cell().cell() == replaced.cell() ? new Placed(replaced, p.viewer()) : p);
      }
      return new Applied(newPlan, this.step, viewers, newPlaced, warnings, context);
    }

    public Step stepPlan() {
      return plan.steps().get(step);
    }

    /** The body of {@code hp:apply}: the cells with their view ids, the unmatched, the warnings. */
    public JsonObject toJson() {
      JsonObjectBuilder json = JsonUtil.createObjectBuilder();
      if (plan.protocolId() != null) {
        json.add("protocol", plan.protocolId()); // NON-NLS
      }
      if (plan.name() != null) {
        json.add("name", ProtocolNames.englishName(plan.protocolId(), plan.name())); // NON-NLS
      }
      Step s = stepPlan();
      json.add("step", step + 1).add("steps", plan.steps().size()); // NON-NLS
      json.add("group", s.group()); // NON-NLS
      if (s.label() != null) {
        json.add("label", ProtocolNames.englishLabel(s.label())); // NON-NLS
      }
      if (!viewers.isEmpty()) {
        json.add("window", viewers.getFirst().viewId()); // NON-NLS
      }
      JsonArrayBuilder displaySets = JsonUtil.createArrayBuilder();
      JsonArrayBuilder unmatched = JsonUtil.createArrayBuilder();
      for (Placed p : placed) {
        CellPlan cell = p.cell();
        JsonObjectBuilder d =
            JsonUtil.createObjectBuilder()
                .add("index", cell.cell() + 1) // NON-NLS
                .add("displaySet", cell.displaySet()) // NON-NLS
                .add("imageSet", cell.imageSet()) // NON-NLS
                .add("group", s.group()) // NON-NLS
                .add("match", cell.match().name().toLowerCase(Locale.ROOT)); // NON-NLS
        if (cell.label() != null) {
          d.add("label", ProtocolNames.englishLabel(cell.label())); // NON-NLS
        }
        if (cell.viewer() != null) {
          d.add("viewType", cell.viewer().name().toLowerCase(Locale.ROOT)); // NON-NLS
        }
        if (cell.series() != null) {
          d.add("series", cell.series()); // NON-NLS
        }
        if (p.viewer() != null) {
          d.add("viewId", p.viewer().viewId()); // NON-NLS
        }
        displaySets.add(d);
        if (cell.isEmpty()) {
          unmatched.add(describe(cell));
        }
      }
      // the image sets no cell of this step shows, so a later step's gap is reported too
      for (HangingPlan.Unresolved u : plan.unresolved()) {
        if (placed.stream().noneMatch(p -> p.cell().imageSet() == u.imageSet())) {
          unmatched.add(
              (u.label() == null
                      ? "image set " + u.imageSet() // NON-NLS
                      : ProtocolNames.englishLabel(u.label()))
                  + ": " // NON-NLS
                  + u.reason());
        }
      }
      JsonArrayBuilder warningsJson = JsonUtil.createArrayBuilder();
      warnings.forEach(warningsJson::add);
      return json.add("displaySets", displaySets) // NON-NLS
          .add("unmatched", unmatched) // NON-NLS
          .add("warnings", warningsJson) // NON-NLS
          .build();
    }

    /** A line per cell, then the warnings. */
    public String text() {
      StringBuilder out = new StringBuilder();
      out.append("hung ") // NON-NLS
          .append(plan.protocolId() == null ? "-" : plan.protocolId())
          .append(" step ") // NON-NLS
          .append(step + 1)
          .append(" on ") // NON-NLS
          .append(viewers.isEmpty() ? "no viewer" : viewers.getFirst().viewId()) // NON-NLS
          .append('\n');
      for (Placed p : placed) {
        CellPlan cell = p.cell();
        out.append("  cell ") // NON-NLS
            .append(cell.cell() + 1)
            .append(' ')
            .append(cell.label() == null ? "" : ProtocolNames.englishLabel(cell.label()))
            .append(": ")
            .append(cell.match().name().toLowerCase(Locale.ROOT))
            .append(' ')
            .append(cell.series() == null ? "-" : cell.series())
            .append(p.viewer() == null ? "" : " in " + p.viewer().viewId()) // NON-NLS
            .append('\n');
      }
      for (String warning : warnings) {
        out.append("  warning: ").append(warning).append('\n'); // NON-NLS
      }
      return out.toString().stripTrailing();
    }

    private static String describe(CellPlan cell) {
      String label =
          cell.label() == null
              ? "display set " + cell.displaySet() // NON-NLS
              : ProtocolNames.englishLabel(cell.label());
      List<String> reasons =
          cell.reasons().stream()
              .map(r -> r.startsWith("expected: ") ? r.substring("expected: ".length()) : r)
              .toList(); // NON-NLS
      return reasons.isEmpty() ? label : label + ": " + String.join(", ", reasons);
    }
  }

  /** The synchronization command of a layout whose synchronization is off. */
  static final String NO_SYNCH = "none"; // NON-NLS

  private static final String SIDE_BY_SIDE = "1x2"; // NON-NLS
  private static final String ONE_ABOVE_THE_OTHER = "2x1"; // NON-NLS

  private Predicate<ScreenRole> monitors = HangingPlanApplier::hasMonitor;
  private Supplier<ExternalDisplay> otherScreen = HangingPlanApplier::anotherScreen;
  private java.util.function.Function<ScreenRole, ExternalDisplay> displayOfRole =
      ExternalDisplay::onRole;
  private final Supplier<List<SeriesViewerFactory>> factories;
  private final Supplier<List<ViewerPlugin<?>>> viewers;
  private final BiConsumer<ViewerPlugin<?>, ViewerOpenOptions> show;
  private PromptPolicy promptPolicy = PromptPolicy.ASK;
  private Map<Integer, List<WeasisExtensions.Cell>> components = Map.of();

  /** Whether the protocol names the grid of the step being hung, which is then kept as it is. */
  private boolean gridNamed;

  /** Applies against the factories, viewers and workspace of the application. */
  public HangingPlanApplier() {
    this(
        () -> GuiUtils.getUICore().getSeriesViewerFactories(),
        () -> List.copyOf(GuiUtils.getUICore().getViewerPlugins()),
        HangingPlanApplier::showInApplication);
  }

  HangingPlanApplier(
      Supplier<List<SeriesViewerFactory>> factories,
      Supplier<List<ViewerPlugin<?>>> viewers,
      BiConsumer<ViewerPlugin<?>, ViewerOpenOptions> show) {
    this.factories = Objects.requireNonNull(factories);
    this.viewers = Objects.requireNonNull(viewers);
    this.show = Objects.requireNonNull(show);
  }

  /**
   * The selected viewer was hung: its view context changes (protocol, step), so the tools and
   * toolbars that depend on it follow at once instead of at the next selection.
   */
  private static void publishContext(Applied applied) {
    try {
      SeriesViewer<?> selected = GuiUtils.getUICore().getSelectedPlugin().orElse(null);
      if (selected != null && applied.viewers().contains(selected)) {
        GuiExecutor.execute(() -> ViewContexts.publish(selected));
      }
    } catch (RuntimeException e) {
      LOGGER.debug("No context published for the hanging", e);
    }
  }

  /** The hanging a viewer is part of, when a plan produced it. */
  public static Optional<Applied> activeOn(ViewerPlugin<?> viewer) {
    return Optional.ofNullable(ACTIVE.get(viewer));
  }

  /** Drops the hanging of a viewer that was closed, with what it keeps of the patient. */
  public static void forget(ViewerPlugin<?> viewer) {
    ACTIVE.remove(viewer);
    ROLE_SCREEN.remove(viewer);
  }

  /** Drops the hangings of the viewers that are not among the open ones any more. */
  public static void forgetClosed(Collection<? extends ViewerPlugin<?>> open) {
    List<ViewerPlugin<?>> known;
    synchronized (ACTIVE) {
      known = new ArrayList<>(ACTIVE.keySet());
    }
    known.stream().filter(viewer -> !open.contains(viewer)).forEach(HangingPlanApplier::forget);
  }

  /** Attaches a hanging to its viewers in place of the one they had, and tells the listeners. */
  public static void replace(Applied applied) {
    applied.viewers().forEach(v -> ACTIVE.put(v, applied));
    publishContext(applied);
    for (Consumer<Applied> listener : LISTENERS) {
      try {
        listener.accept(applied);
      } catch (RuntimeException e) {
        LOGGER.warn("A hanging listener failed", e);
      }
    }
  }

  /**
   * Hangs a step on the viewers. Must run on the event dispatch thread.
   *
   * @param plan the plan
   * @param step the index of the step, from 0
   * @param model the explorer model holding the series
   * @param group the patient group the viewers belong to, names their tab; may be null
   * @param placement where new viewers go; {@link ViewerPlacement.ReuseViewer} re-hangs a 2D
   *     container of the same group when one is open
   */
  public Applied apply(
      HangingPlan plan,
      int step,
      DataExplorerModel model,
      MediaSeriesGroup group,
      ViewerPlacement placement) {
    return apply(
        plan, step, new Context(model, group, null, List.of(), List.of()), placement, null);
  }

  /**
   * Hangs a step on the viewers, keeping the context with the result.
   *
   * @param preferred the 2D container to re-hang when the placement reuses a viewer, else the
   *     latest one of the patient; may be null
   */
  /**
   * Does the derivations of a step before it is hung: every cell that derives its series gets the
   * series its plugin builds from the two the plan matched; a derivation that fails leaves the
   * acquired series in the cell with the reason. Off the event dispatch thread, since a derivation
   * computes pixels.
   *
   * @return the plan with the derived series in the cells of the step
   */
  public static HangingPlan prepare(HangingPlan plan, int step) {
    HangingPlan prepared =
        prepare(
            plan,
            step,
            GuiUtils.getUICore().getPluginManager().getExtensions(DerivedSeriesProvider.class));
    prefetchVolumes(
        plan, step, GuiUtils.getUICore().getPluginManager().getExtensions(VolumePrefetcher.class));
    return prepared;
  }

  /**
   * Starts, in the background, the volumes the other steps of the plan will reslice: the series of
   * the MPR and volume-rendering cells and of the cells deriving a reformat, so the next step hangs
   * on a ready volume. The current step builds its own as it is hung.
   */
  static void prefetchVolumes(HangingPlan plan, int step, List<VolumePrefetcher> prefetchers) {
    if (prefetchers.isEmpty()) {
      return;
    }
    SeriesResolver resolver = SeriesResolver.ofApplication();
    for (int i = 0; i < plan.steps().size(); i++) {
      if (i == step) {
        continue;
      }
      for (CellPlan cell : plan.steps().get(i).cells()) {
        if (cell.series() == null || !needsVolume(cell)) {
          continue;
        }
        resolver
            .resolve(cell.series())
            .ifPresent(series -> prefetchers.forEach(p -> p.prefetch(series)));
      }
    }
  }

  private static boolean needsVolume(CellPlan cell) {
    return cell.viewer() == ViewerType.MPR
        || cell.viewer() == ViewerType.VOLUME_3D
        || (cell.derivation() != null && "mpr".equals(cell.derivation().kind())); // NON-NLS
  }

  static HangingPlan prepare(HangingPlan plan, int step, List<DerivedSeriesProvider> providers) {
    if (step < 0 || step >= plan.steps().size()) {
      return plan;
    }
    Step stepPlan = plan.steps().get(step);
    if (stepPlan.cells().stream().noneMatch(c -> c.derivation() != null)) {
      return plan;
    }
    List<CellPlan> cells = new ArrayList<>();
    HangingLayout layout = stepPlan.layout();
    for (CellPlan cell : stepPlan.cells()) {
      Derivation derivation = cell.derivation();
      if (derivation == null) {
        cells.add(cell);
        continue;
      }
      DerivedSeriesProvider provider =
          providers.stream()
              .filter(p -> p.kind().equals(derivation.kind()))
              .findFirst()
              .orElse(null);
      if (provider == null) {
        cells.add(
            cell.withDerivation(
                null,
                List.of(
                    "derivation " + derivation.kind() + " skipped: no plugin does it"))); // NON-NLS
        continue;
      }
      try {
        JsonObjectBuilder params = JsonUtil.createObjectBuilder();
        if (derivation.factor() != null) {
          params.add("factor", derivation.factor()); // NON-NLS
        }
        if (derivation.plane() != null) {
          params.add("plane", derivation.plane()); // NON-NLS
        }
        MediaSeries<? extends MediaElement> derived =
            provider.derive(derivation.source(), derivation.mask(), params.build());
        String uid = String.valueOf(derived.getTagValue(derived.getTagID()));
        cells.add(cell.withSeries(uid));
        layout = layout.withCellSeries(cell.cell(), uid);
      } catch (IOException | RuntimeException e) {
        LOGGER.warn("Cannot derive the series of cell {}", cell.cell() + 1, e);
        cells.add(
            cell.withDerivation(
                null,
                List.of(
                    "derivation " // NON-NLS
                        + derivation.kind()
                        + " failed, the acquired series is shown: "
                        + e.getMessage()))); // NON-NLS
      }
    }
    List<Step> steps = new ArrayList<>(plan.steps());
    steps.set(step, new Step(stepPlan.group(), stepPlan.label(), layout, cells));
    return new HangingPlan(
        plan.protocolId(),
        plan.name(),
        plan.level(),
        plan.score(),
        plan.reasons(),
        steps,
        plan.unresolved());
  }

  public Applied apply(
      HangingPlan plan,
      int step,
      Context context,
      ViewerPlacement placement,
      ViewerPlugin<?> preferred) {
    if (step < 0 || step >= plan.steps().size()) {
      throw new IllegalArgumentException(
          "The plan has " + plan.steps().size() + " steps, no step " + (step + 1));
    }
    DataExplorerModel model = context.model();
    MediaSeriesGroup group = context.patient();
    Step stepPlan = plan.steps().get(step);
    SeriesResolver resolver = SeriesResolver.ofModels(List.of(model));
    List<ViewerPlugin<?>> used = new ArrayList<>();
    List<Placed> placed = new ArrayList<>();
    List<String> warnings = new ArrayList<>();

    // the cells by the screen their display set asks for: "" for the screen of the step
    Map<String, List<CellPlan>> flatByScreen = new LinkedHashMap<>();
    Map<String, List<CellPlan>> ownByScreen = new LinkedHashMap<>();
    boolean oneWindow = placement instanceof ViewerPlacement.External;
    Map<Integer, String> screens =
        oneWindow ? Map.of() : new LinkedHashMap<>(screensOf(context, plan));
    // the screens the image boxes sit on, when the protocol defines them and names none itself
    Map<String, AskedGrid> screenGrids =
        oneWindow ? Map.of() : nominalScreens(context, plan, stepPlan, screens, warnings);
    for (CellPlan cell : stepPlan.cells()) {
      ViewerType type = cell.viewer() == null ? ViewerType.VIEWER_2D : cell.viewer();
      if (type == ViewerType.VIDEO && DicomVideoElement.hasFrameSource()) {
        // a video is played in a cell of the 2D viewer where this computer decodes it
        type = ViewerType.VIEWER_2D;
      }
      String screen = screens.getOrDefault(cell.displaySet(), "");
      switch (type) {
        case VIEWER_2D -> flatByScreen.computeIfAbsent(screen, k -> new ArrayList<>()).add(cell);
        case MPR, VOLUME_3D, WAVEFORM, SR, AUDIO ->
            ownByScreen.computeIfAbsent(screen, k -> new ArrayList<>()).add(cell);
        default -> {
          // a video without a decoder and an encapsulated document open in an application of the
          // system, which has no place in the layout; a curved reformat needs a path drawn by the
          // reader
          warnings.add(
              "cell "
                  + (cell.cell() + 1)
                  + ": viewer type "
                  + type.name().toLowerCase(Locale.ROOT)
                  + " is not hung"); // NON-NLS
          placed.add(new Placed(cell, null));
        }
      }
    }
    Map<String, ViewerPlacement> placements = new LinkedHashMap<>();
    for (String screen : screens.values()) {
      placements.computeIfAbsent(screen, s -> placementOn(s, placement, warnings));
    }
    Map<Integer, Dock> docks = docksOf(context, plan);
    Map<Integer, Display> displays = displaysOf(context, plan);
    components = componentsOf(context, plan);
    gridNamed =
        ActiveHanging.documentOf(context, plan.protocolId())
            .map(document -> document.weasis().layouts().get(stepPlan.group()))
            .isPresent();
    // the hanging this one replaces: its MPR and 3D viewers are kept or closed, never doubled
    Applied previous =
        placement instanceof ViewerPlacement.ReuseViewer ? previousOf(preferred, group) : null;
    Map<Integer, Dock> previousDocks =
        previous == null ? Map.of() : docksOf(previous.context(), previous.plan());
    // per screen, the viewer the own viewers dock beside: the 2D container, else the first one
    Map<String, ViewerPlugin<?>> anchors = new LinkedHashMap<>();

    flatByScreen.forEach(
        (screen, flat) -> {
          boolean onStep = screen.isEmpty();
          ViewerPlugin<?> container =
              hang2d(
                  stepPlan,
                  flat,
                  model,
                  group,
                  onStep ? placement : placements.get(screen),
                  onStep ? preferred : roleContainer(previous, screen, used),
                  resolver,
                  screenGrids.get(screen),
                  warnings);
          if (container != null) {
            if (used.isEmpty() && flatByScreen.size() > 1) {
              // the viewer of the first cell: the ones hung after it must not move it
              lead(container);
            }
            used.add(container);
            anchors.put(screen, container);
            if (onStep) {
              ROLE_SCREEN.remove(container);
            } else {
              ROLE_SCREEN.put(container, screen);
            }
          }
          flat.forEach(cell -> placed.add(new Placed(cell, container)));
        });
    List<ViewerPlugin<?>> beside = new ArrayList<>();
    List<ViewerPlugin<?>> behind = new ArrayList<>();
    ownByScreen.forEach(
        (screen, own) -> {
          ViewerPlacement where = screen.isEmpty() ? placement : placements.get(screen);
          for (CellPlan cell : own) {
            Dock dock = docks.get(cell.displaySet());
            ViewerPlugin<?> viewer = kept(previous, previousDocks, cell, dock, used);
            if (viewer == null) {
              ViewerPlugin<?> anchor = dock == null ? null : anchors.get(screen);
              ViewerPlacement at = dockOf(dock, cell, where, anchor, warnings);
              viewer =
                  hangOwn(
                      cell,
                      displays.get(cell.displaySet()),
                      model,
                      group,
                      at,
                      anchor,
                      resolver,
                      warnings);
              if (viewer != null && anchor != null && dock != Dock.TAB) {
                if (!beside.contains(anchor)) {
                  beside.add(anchor);
                }
                if (at instanceof ViewerPlacement.External && !behind.contains(anchor)) {
                  behind.add(anchor);
                }
              }
            }
            if (viewer != null) {
              used.add(viewer);
              anchors.putIfAbsent(screen, viewer);
            }
            placed.add(new Placed(cell, viewer));
          }
        });
    // several 2D viewers: the reading starts in the one of the first cell, which keeps the lead
    // while the windows of the others gain the focus
    if (flatByScreen.size() > 1 && !used.isEmpty() && viewers.get().contains(used.getFirst())) {
      ViewerPlugin<?> first = used.getFirst();
      lead(first);
      first.setSelectedAndGetFocus();
      EventQueue.invokeLater(first::setSelectedAndGetFocus);
    }
    // a viewer docked beside the 2D viewer leaves the selection to it
    beside.forEach(ViewerPlugin::setSelectedAndGetFocus);
    // a new window takes the focus once it is shown, after this method
    behind.forEach(anchor -> EventQueue.invokeLater(anchor::setSelectedAndGetFocus));
    closeUnused(previous, used);
    placed.sort((a, b) -> Integer.compare(a.cell().cell(), b.cell().cell()));

    Applied applied = new Applied(plan, step, used, placed, warnings, context);
    used.forEach(v -> ACTIVE.put(v, applied));
    publishContext(applied);
    for (Consumer<Applied> listener : LISTENERS) {
      try {
        listener.accept(applied);
      } catch (RuntimeException e) {
        LOGGER.warn("A hanging listener failed", e);
      }
    }
    return applied;
  }

  /** How long the viewer of the first cell keeps the lead of the linked scrolling, in ms. */
  private static final int LEAD_MILLIS = 2000;

  private static void lead(ViewerPlugin<?> viewer) {
    if (viewer instanceof ImageViewerPlugin<?> image && image.getEventManager() != null) {
      image.getEventManager().leadFrom(viewer, LEAD_MILLIS);
    }
  }

  /**
   * The grid the cells of a screen were declared in.
   *
   * @param grid the id of the grid
   * @param declared the display sets it was declared for
   */
  record AskedGrid(String grid, int declared) {}

  /**
   * The screens the image boxes of a step sit on, from the nominal screen definitions of its
   * protocol. The first screen is the one of the step; the display sets of the second get the role
   * {@code viewer-1} in {@code screens} and those of the third {@code viewer-2}, when a monitor
   * fills the role, else the last role one fills. Every screen gets the grid its own image boxes
   * describe. Nothing when the protocol names screens itself, which win, or when no monitor fills a
   * viewer role: the step then stays in one window, in the grid all its image boxes describe
   * together.
   */
  private Map<String, AskedGrid> nominalScreens(
      Context context,
      HangingPlan plan,
      Step step,
      Map<Integer, String> screens,
      List<String> warnings) {
    Document document = ActiveHanging.documentOf(context, plan.protocolId()).orElse(null);
    if (document == null) {
      return Map.of();
    }
    Map<Integer, Integer> nominal = ImageBoxPositions.screens(document.protocol(), step.group());
    if (nominal.isEmpty() || nominal.keySet().stream().anyMatch(screens::containsKey)) {
      return Map.of();
    }
    // the first screen is the one of the step; the next ones are the viewer screens that exist
    List<ScreenRole> others =
        java.util.stream.Stream.of(ScreenRole.VIEWER_1, ScreenRole.VIEWER_2)
            .filter(monitors)
            .toList();
    if (others.isEmpty()) {
      return Map.of();
    }
    if (nominal.values().stream().anyMatch(rank -> rank - 1 > others.size())) {
      warnings.add(
          "the step spreads over more screens than the workstation has, the cells of the last"
              + " ones join the screen "
              + others.getLast().key());
    }
    Map<String, Set<Integer>> onScreen = new LinkedHashMap<>();
    nominal.forEach(
        (number, rank) -> {
          String screen = rank == 1 ? "" : others.get(Math.min(rank - 2, others.size() - 1)).key();
          if (rank > 1) {
            screens.put(number, screen);
          }
          onScreen.computeIfAbsent(screen, k -> new java.util.LinkedHashSet<>()).add(number);
        });
    Map<String, AskedGrid> grids = new LinkedHashMap<>();
    onScreen.forEach(
        (screen, numbers) ->
            ImageBoxPositions.grid(document.protocol(), numbers)
                .map(ComponentGrid::id)
                // the grid derived from the number of cells asks for nothing
                .filter(id -> !id.equals(HangingEngine.gridFor(numbers.size())))
                .ifPresent(id -> grids.put(screen, new AskedGrid(id, numbers.size()))));
    return grids;
  }

  /** The screen role each display set of the plan's protocol asks for, by display set number. */
  static Map<Integer, String> screensOf(Context context, HangingPlan plan) {
    Map<Integer, String> screens = new LinkedHashMap<>();
    ActiveHanging.documentOf(context, plan.protocolId())
        .ifPresent(
            document ->
                document
                    .weasis()
                    .displaySets()
                    .forEach(
                        (number, ds) -> {
                          if (ds.screen() != null && !ds.screen().isBlank()) {
                            screens.put(number, ds.screen());
                          }
                        }));
    return screens;
  }

  /** The display each display set of the plan's protocol asks for, by display set number. */
  static Map<Integer, Display> displaysOf(Context context, HangingPlan plan) {
    Map<Integer, Display> displays = new LinkedHashMap<>();
    ActiveHanging.documentOf(context, plan.protocolId())
        .ifPresent(
            document ->
                document
                    .weasis()
                    .displaySets()
                    .forEach(
                        (number, ds) -> {
                          if (ds.display() != null) {
                            displays.put(number, ds.display());
                          }
                        }));
    return displays;
  }

  /**
   * The state the own viewer of a cell restores: its series and, from the display of its display
   * set, the slab of an MPR viewer (mode and thickness in mm, for the three planes) or the preset
   * of a volume rendering.
   */
  static JsonObject ownState(CellPlan cell, Display display) {
    JsonObjectBuilder state =
        JsonUtil.createObjectBuilder()
            .add("series", JsonUtil.createArrayBuilder().add(cell.series())); // NON-NLS
    if (display == null) {
      return state.build();
    }
    if (cell.viewer() == ViewerType.MPR && display.mpr() != null) {
      JsonObjectBuilder mpr = JsonUtil.createObjectBuilder();
      String mode = display.mpr().mode();
      if (mode != null) {
        mpr.add("mip", HangingEngine.projectionType(mode).toLowerCase(Locale.ROOT)); // NON-NLS
      }
      if (display.mpr().thickness() != null && display.mpr().thickness() > 0) {
        mpr.add("slab", display.mpr().thickness()); // NON-NLS
      }
      state.add("mpr", mpr); // NON-NLS
    }
    if (cell.viewer() == ViewerType.MPR && display.mpr() != null) {
      String grid = mprGrid(display.mpr().planes());
      if (grid != null) {
        state.add("grid", grid); // NON-NLS
      }
    }
    if (cell.viewer() == ViewerType.VOLUME_3D && display.preset3d() != null) {
      state.add(
          "volume", // NON-NLS
          JsonUtil.createObjectBuilder().add("preset", display.preset3d())); // NON-NLS
    }
    return state.build();
  }

  /**
   * The grid of the MPR viewer whose large pane shows the first plane a protocol lists; the three
   * planes are always shown. Null when no known plane leads the list: the viewer keeps its grid.
   */
  static String mprGrid(List<String> planes) {
    if (planes == null || planes.isEmpty() || planes.getFirst() == null) {
      return null;
    }
    return switch (planes.getFirst().trim().toUpperCase(Locale.ROOT)) {
      case "AXIAL" -> "mpr1"; // NON-NLS
      case "CORONAL" -> "mpr2"; // NON-NLS
      case "SAGITTAL" -> "mpr4"; // NON-NLS
      default -> null;
    };
  }

  /** The dock each display set of the plan's protocol asks for, by display set number. */
  static Map<Integer, Dock> docksOf(Context context, HangingPlan plan) {
    Map<Integer, Dock> docks = new LinkedHashMap<>();
    ActiveHanging.documentOf(context, plan.protocolId())
        .ifPresent(
            document ->
                document
                    .weasis()
                    .displaySets()
                    .forEach(
                        (number, ds) -> {
                          if (ds.dock() != null) {
                            docks.put(number, ds.dock());
                          }
                        }));
    return docks;
  }

  /**
   * Where the own viewer of a cell opens, from the dock of its display set: a tab, a split on a
   * side of the anchor (the 2D viewer of the step, else the first viewer hung), or a viewer window.
   * The window goes to the screen the display set names, else to another screen than the main
   * window; with a single screen it is shown as a tab, with a warning. Without a dock, or without
   * an anchor to split, the placement of the step applies.
   */
  private ViewerPlacement dockOf(
      Dock dock,
      CellPlan cell,
      ViewerPlacement where,
      ViewerPlugin<?> anchor,
      List<String> warnings) {
    if (dock == null) {
      return where;
    }
    if (dock.isSplit()) {
      SplitPosition side =
          switch (dock) {
            case BOTTOM -> SplitPosition.BOTTOM;
            case LEFT -> SplitPosition.LEFT;
            case TOP -> SplitPosition.TOP;
            default -> SplitPosition.RIGHT;
          };
      return anchor == null ? where : ViewerPlacement.split(SplitLayout.of(side));
    }
    if (where instanceof ViewerPlacement.External) {
      return where;
    }
    if (dock == Dock.WINDOW) {
      ExternalDisplay display = otherScreen.get();
      if (display != null) {
        return ViewerPlacement.external(display);
      }
      warnings.add(
          "cell " + (cell.cell() + 1) + ": no other screen for its window, shown as a tab");
    }
    return ViewerPlacement.newTab();
  }

  /** The hanging a new one replaces: the one of the 2D container that is hung again. */
  private Applied previousOf(ViewerPlugin<?> preferred, MediaSeriesGroup group) {
    if (preferred != null && viewers.get().contains(preferred)) {
      return ACTIVE.get(preferred);
    }
    return group == null ? null : stepContainer(group).map(ACTIVE::get).orElse(null);
  }

  /**
   * The open 2D viewer of a patient a hanging is hung again in: the last one opened that no hanging
   * opened for a screen role, so the cells of the step never land on the screen some display sets
   * name.
   */
  private Optional<ViewerPlugin<?>> stepContainer(MediaSeriesGroup group) {
    List<ViewerPlugin<?>> open = viewers.get();
    for (int i = open.size() - 1; i >= 0; i--) {
      ViewerPlugin<?> p = open.get(i);
      if (group.equals(p.getGroupID())
          && TYPE_2D.equals(p.typeId())
          && !ROLE_SCREEN.containsKey(p)) {
        return Optional.of(p);
      }
    }
    return Optional.empty();
  }

  /**
   * The 2D container the previous hanging opened for a screen role and that is still open, to hang
   * the cells of that screen in it again instead of opening a window more.
   */
  private ViewerPlugin<?> roleContainer(
      Applied previous, String screen, List<ViewerPlugin<?>> used) {
    if (previous == null) {
      return null;
    }
    List<ViewerPlugin<?>> open = viewers.get();
    return previous.viewers().stream()
        .filter(v -> screen.equals(ROLE_SCREEN.get(v)) && open.contains(v) && !used.contains(v))
        .findFirst()
        .orElse(null);
  }

  /**
   * The open MPR or 3D viewer the previous hanging made for the same series and docked the same
   * way, so a step hung again keeps it where the reader left it instead of opening a second one. A
   * viewer whose dock changes is not kept: it is closed and opened again at its new place.
   */
  private ViewerPlugin<?> kept(
      Applied previous,
      Map<Integer, Dock> previousDocks,
      CellPlan cell,
      Dock dock,
      List<ViewerPlugin<?>> used) {
    if (previous == null || cell.series() == null || !isVolumeViewer(cell)) {
      return null;
    }
    List<ViewerPlugin<?>> open = viewers.get();
    for (Placed p : previous.placed()) {
      if (p.viewer() != null
          && p.cell().viewer() == cell.viewer()
          && cell.series().equals(p.cell().series())
          && previousDocks.get(p.cell().displaySet()) == dock
          && !used.contains(p.viewer())
          && open.contains(p.viewer())) {
        return p.viewer();
      }
    }
    return null;
  }

  /**
   * Closes the viewers of the previous hanging that the new one does not use: its MPR and 3D
   * viewers, and the 2D containers it opened for a screen role.
   */
  private void closeUnused(Applied previous, List<ViewerPlugin<?>> used) {
    if (previous == null) {
      return;
    }
    List<ViewerPlugin<?>> open = viewers.get();
    for (Placed p : previous.placed()) {
      ViewerPlugin<?> viewer = p.viewer();
      if (viewer != null
          && (isVolumeViewer(p.cell()) || ROLE_SCREEN.containsKey(viewer))
          && !used.contains(viewer)) {
        ACTIVE.remove(viewer);
        ROLE_SCREEN.remove(viewer);
        if (open.contains(viewer)) {
          viewer.close();
        }
      }
    }
  }

  private static boolean isVolumeViewer(CellPlan cell) {
    return cell.viewer() == ViewerType.MPR || cell.viewer() == ViewerType.VOLUME_3D;
  }

  /** A screen the main window is not on, null with a single screen. */
  private static ExternalDisplay anotherScreen() {
    WorkspaceManager manager = GuiUtils.getUICore().getWorkspaceManager();
    Window main = manager == null ? null : manager.mainWindow();
    return main == null ? null : ExternalDisplay.onOtherScreen(main.getBounds());
  }

  /** Replaces the lookup of another screen, for tests. */
  HangingPlanApplier withOtherScreen(Supplier<ExternalDisplay> otherScreen) {
    this.otherScreen = Objects.requireNonNull(otherScreen);
    return this;
  }

  /**
   * Where the display sets of a screen role open: a viewer window on the monitor of that role, or,
   * when no monitor fills it, folded into the main window as a tab ({@code ADAPT_LAYOUT}), with a
   * warning; an unknown role is reported and takes the placement of the step.
   */
  private ViewerPlacement placementOn(
      String screen, ViewerPlacement fallback, List<String> warnings) {
    ScreenRole role;
    try {
      role = ScreenRole.parse(screen);
    } catch (IllegalArgumentException e) {
      warnings.add("screen " + screen + " is not a screen role, the step's screen is used");
      return fallback;
    }
    if (monitors.test(role)) {
      return ViewerPlacement.external(displayOfRole.apply(role));
    }
    warnings.add("no monitor for the screen " + role.key() + ", shown as a tab"); // NON-NLS
    return ViewerPlacement.newTab();
  }

  /** Replaces the display of a screen role, for tests. */
  HangingPlanApplier withDisplayOfRole(
      java.util.function.Function<ScreenRole, ExternalDisplay> displayOfRole) {
    this.displayOfRole = Objects.requireNonNull(displayOfRole);
    return this;
  }

  /** Replaces the monitor lookup, for tests. */
  HangingPlanApplier withMonitors(Predicate<ScreenRole> monitors) {
    this.monitors = Objects.requireNonNull(monitors);
    return this;
  }

  /**
   * Whether a monitor of its own fills the role: a role always resolves to the nearest screen, so a
   * role nothing fills would open beside the others instead of being folded.
   */
  private static boolean hasMonitor(ScreenRole role) {
    WorkspaceManager manager = GuiUtils.getUICore().getWorkspaceManager();
    return ScreenRoles.mapping(manager == null ? null : manager.mainWindow()).isFulfilled(role);
  }

  private ViewerPlugin<?> hang2d(
      Step step,
      List<CellPlan> cells,
      DataExplorerModel model,
      MediaSeriesGroup group,
      ViewerPlacement placement,
      ViewerPlugin<?> preferred,
      SeriesResolver resolver,
      AskedGrid asked,
      List<String> warnings) {
    SeriesViewerFactory factory = factoryOf(TYPE_2D).orElse(null);
    if (factory == null) {
      warnings.add("no 2D viewer is installed"); // NON-NLS
      return null;
    }
    ViewerPlugin<?> container = null;
    if (placement instanceof ViewerPlacement.ReuseViewer) {
      if (preferred != null && viewers.get().contains(preferred)) {
        container = preferred;
      } else if (group != null) {
        container = stepContainer(group).orElse(null);
      }
    } else if (preferred != null && viewers.get().contains(preferred)) {
      // the container the previous hanging opened on that screen
      container = preferred;
    }
    boolean created = container == null;
    if (created) {
      container = create(factory, model, group, placement, cells.size());
      if (container == null) {
        warnings.add("the 2D viewer could not be created"); // NON-NLS
        return null;
      }
    }
    HangingLayout layout =
        withComponents(
            layoutOf(step, cells, asked),
            cells,
            cells.size() == step.cells().size(),
            components,
            kind -> offers(kind, factory),
            warnings);
    if (container instanceof ImageViewerPlugin<?> image
        && layout.grid() != null
        && image.findLayout(layout.grid()).isEmpty()) {
      warnings.add("grid " + layout.grid() + " is not offered by the viewer, current grid kept");
    }
    if (created) {
      show.accept(container, options(placement, cells.size()));
    } else {
      container.setSelectedAndGetFocus();
    }
    if (!gridNamed && asked == null && isOnPortraitScreen(container, placement)) {
      layout = stacked(layout);
    }
    boolean hung;
    try {
      hung = container.restoreState(layout.toJson(), resolver);
    } catch (RuntimeException e) {
      LOGGER.error("Cannot hang the plan on {}", container.viewId(), e);
      hung = false;
    }
    if (!hung) {
      warnings.add("the viewer " + container.viewId() + " did not take the layout"); // NON-NLS
    } else if (layout.synch() != null && !NO_SYNCH.equalsIgnoreCase(layout.synch())) {
      synchAcrossStudies(container, cells, model);
    }
    return container;
  }

  /**
   * Scrolling across studies: the panes of a prior study whose frame of reference differs from the
   * current study's are synchronized manually with a pane of the current study, from the images the
   * plan put them on (a shared frame of reference scrolls together by itself).
   */
  static void synchAcrossStudies(
      ViewerPlugin<?> container, List<CellPlan> cells, DataExplorerModel model) {
    if (!(container instanceof ImageViewerPlugin<?> image)) {
      return;
    }
    String current =
        cells.stream()
            .filter(c -> c.prior() == 0 && c.study() != null)
            .map(CellPlan::study)
            .findFirst()
            .orElse(null);
    if (current == null || cells.stream().noneMatch(c -> c.prior() > 0)) {
      return;
    }
    List<ViewCanvas<?>> panes = new ArrayList<>();
    List<String> studies = new ArrayList<>();
    List<String> frames = new ArrayList<>();
    List<String> groups = new ArrayList<>();
    for (ViewCanvas<?> pane : image.getImagePanels()) {
      MediaSeries<?> series = pane.getSeries();
      if (series == null) {
        continue;
      }
      MediaSeriesGroup study =
          model instanceof DicomModel dicom ? dicom.getParent(series, DicomModel.study) : null;
      panes.add(pane);
      studies.add(
          study == null ? null : TagD.getTagValue(study, Tag.StudyInstanceUID, String.class));
      frames.add(
          series.getTagValue(TagW.get("FrameOfReferenceUID")) instanceof String f ? f : null);
      groups.add(pane.getActionValue(ViewCanvas.LINK_GROUP_CMD) instanceof String g ? g : null);
    }
    for (int[] pair : manualSynchPairs(studies, frames, groups, current)) {
      panes.get(pair[0]).synchManuallyWith(panes.get(pair[1]));
    }
  }

  /**
   * The pairs (prior pane, current pane) to synchronize manually: every pane of another study whose
   * frame of reference is not the one of the first pane of the current study.
   */
  static List<int[]> manualSynchPairs(List<String> studies, List<String> frames, String current) {
    return manualSynchPairs(
        studies, frames, java.util.Collections.nCopies(studies.size(), null), current);
  }

  /**
   * As {@link #manualSynchPairs(List, List, String)} with the link group of every pane: a pane of
   * another study is paired with the first pane of the current study in its own link group, and
   * with none when the current study has no pane there.
   */
  static List<int[]> manualSynchPairs(
      List<String> studies, List<String> frames, List<String> groups, String current) {
    List<int[]> pairs = new ArrayList<>();
    for (int i = 0; i < studies.size(); i++) {
      String study = studies.get(i);
      if (study == null || study.equals(current)) {
        continue;
      }
      int reference = -1;
      for (int k = 0; k < studies.size() && reference < 0; k++) {
        if (current.equals(studies.get(k)) && Objects.equals(groups.get(k), groups.get(i))) {
          reference = k;
        }
      }
      if (reference < 0) {
        continue;
      }
      String frame = frames.get(reference);
      if (frame == null || !frame.equals(frames.get(i))) {
        pairs.add(new int[] {i, reference});
      }
    }
    return pairs;
  }

  private ViewerPlugin<?> hangOwn(
      CellPlan cell,
      Display display,
      DataExplorerModel model,
      MediaSeriesGroup group,
      ViewerPlacement placement,
      ViewerPlugin<?> anchor,
      SeriesResolver resolver,
      List<String> warnings) {
    String type =
        switch (cell.viewer()) {
          case MPR -> TYPE_MPR;
          case WAVEFORM -> TYPE_WAVEFORM;
          case SR -> TYPE_SR;
          case AUDIO -> TYPE_AUDIO;
          default -> TYPE_3D;
        };
    String where = "cell " + (cell.cell() + 1) + " (" + type + ")"; // NON-NLS
    if (cell.series() == null) {
      warnings.add(where + ": no series to show"); // NON-NLS
      return null;
    }
    if (group != null && cell.viewer() != ViewerType.MPR && cell.viewer() != ViewerType.VOLUME_3D) {
      // a waveform, a report or an audio object already shown keeps its viewer
      Optional<ViewerPlugin<?>> open = showing(type, group, cell.series());
      if (open.isPresent()) {
        return open.get();
      }
    }
    SeriesViewerFactory factory = factoryOf(type).orElse(null);
    if (factory == null) {
      warnings.add(where + ": no such viewer is installed"); // NON-NLS
      return null;
    }
    ViewerPlugin<?> viewer = create(factory, model, group, placement, 1);
    if (viewer == null) {
      warnings.add(where + ": the viewer could not be created"); // NON-NLS
      return null;
    }
    if (anchor != null && !(placement instanceof ViewerPlacement.External)) {
      // a tab or a split is made beside the selected viewer
      anchor.setSelectedAndGetFocus();
    }
    show.accept(viewer, options(placement, 1));
    JsonObject state = ownState(cell, display);
    boolean hung;
    try {
      hung = viewer.restoreState(state, resolver);
    } catch (RuntimeException e) {
      LOGGER.error("Cannot open {} on {}", type, cell.series(), e);
      hung = false;
    }
    if (!hung) {
      viewer.close();
      warnings.add(where + ": the series " + cell.series() + " cannot be shown"); // NON-NLS
      return null;
    }
    return viewer;
  }

  /** The non-image cells each display set of the plan's protocol asks for, by its number. */
  static Map<Integer, List<WeasisExtensions.Cell>> componentsOf(Context context, HangingPlan plan) {
    Map<Integer, List<WeasisExtensions.Cell>> asked = new LinkedHashMap<>();
    ActiveHanging.documentOf(context, plan.protocolId())
        .ifPresent(
            document ->
                document
                    .weasis()
                    .displaySets()
                    .forEach(
                        (number, ds) -> {
                          if (ds.cells() != null && !ds.cells().isEmpty()) {
                            asked.put(number, ds.cells());
                          }
                        }));
    return asked;
  }

  /** Whether a kind of component is declared; the 2D viewer shows every declared kind. */
  private static boolean offers(String kind, SeriesViewerFactory factory) {
    return factory != null && LayoutComponents.find(kind).isPresent();
  }

  /**
   * The id of the kind of component ({@link LayoutComponents}) a non-image cell of a protocol
   * names: {@code INFO} is the attributes of the image, {@code HISTOGRAM} the histogram, {@code
   * PROFILE} the line profile, {@code TIME_CURVE} the curve of a region over time, any other type
   * the kind of that id in lower case, which a plugin declares: {@code WAVEFORM} and {@code
   * SR_TEXT} are the ones of the waveform and report plugins.
   */
  public static String componentKind(String type) {
    if (type == null || type.isBlank()) {
      return null;
    }
    return switch (type.trim().toUpperCase(Locale.ROOT)) {
      case "INFO" -> "dicom-information"; // NON-NLS
      case "HISTOGRAM" -> LayoutComponents.HISTOGRAM;
      case "PROFILE" -> LineProfileView.COMPONENT_ID;
      default -> type.trim().toLowerCase(Locale.ROOT).replace('_', '-');
    };
  }

  static final java.util.regex.Pattern PLAIN_GRID =
      java.util.regex.Pattern.compile("(\\d{1,2})x(\\d{1,2})"); // NON-NLS

  /**
   * The layout with the non-image cells of its display sets: each one takes the grid cell after the
   * image cell it follows, the cells behind move on and the grid grows when it has to. A display
   * set hung in several cells (repeated) gets its components once, after the cell {@code follows}
   * counts (the first by default). A type no declared component shows is left out with a warning,
   * and so are all of them when the grid is not a uniform one.
   *
   * @param whole whether the layout is the one of the step, its positions being the cell numbers of
   *     the plan; otherwise the cells are numbered from 0 in their order
   * @param offered whether the viewer shows a kind of component
   */
  static HangingLayout withComponents(
      HangingLayout layout,
      List<CellPlan> cells,
      boolean whole,
      Map<Integer, List<WeasisExtensions.Cell>> asked,
      Predicate<String> offered,
      List<String> warnings) {
    if (asked.isEmpty() || cells.stream().noneMatch(c -> asked.containsKey(c.displaySet()))) {
      return layout;
    }
    ComponentGrid base = baseGrid(layout.grid());
    if (base == null) {
      warnings.add("the non-image cells need a grid of viewports, left out"); // NON-NLS
      return layout;
    }
    Map<Integer, Integer> displaySetAt = new LinkedHashMap<>();
    for (int i = 0; i < cells.size(); i++) {
      displaySetAt.put(whole ? cells.get(i).cell() : i, cells.get(i).displaySet());
    }
    int last = layout.cells().stream().mapToInt(HangingLayout.Cell::position).max().orElse(-1);
    last =
        Math.max(last, displaySetAt.keySet().stream().mapToInt(Integer::intValue).max().orElse(-1));
    Map<Integer, Integer> moved = new LinkedHashMap<>();
    Map<Integer, String> kinds = new LinkedHashMap<>();
    Map<Integer, Integer> seen = new LinkedHashMap<>();
    int next = 0;
    for (int position = 0; position <= last; position++) {
      moved.put(position, next++);
      Integer displaySet = displaySetAt.get(position);
      List<WeasisExtensions.Cell> list = displaySet == null ? null : asked.get(displaySet);
      if (list == null) {
        continue;
      }
      int occurrence = seen.merge(displaySet, 1, Integer::sum);
      for (WeasisExtensions.Cell cell : list) {
        int follows = cell.follows() == null || cell.follows() < 1 ? 1 : cell.follows();
        if (follows != occurrence) {
          continue;
        }
        String kind = componentKind(cell.type());
        if (kind == null || !offered.test(kind)) {
          warnings.add(
              "display set " // NON-NLS
                  + displaySet
                  + ": no component shows a cell of type " // NON-NLS
                  + cell.type());
        } else {
          kinds.put(next++, kind);
        }
      }
    }
    if (kinds.isEmpty()) {
      return layout;
    }
    if (base.cellCount() < next) {
      // the grid of the protocol has no place for them: the uniform grid of that many cells
      base = baseGrid(HangingEngine.gridFor(next));
    }
    String id = base == null ? null : base.withComponents(kinds).id();
    if (base == null || base.cellCount() < next || ComponentGrid.parse(id).isEmpty()) {
      warnings.add("no grid holds the non-image cells with the " + cells.size() + " images");
      return layout;
    }
    HangingLayout.Builder builder =
        HangingLayout.builder().grid(id).synch(layout.synch()).select(layout.selected());
    for (HangingLayout.Cell cell : layout.cells()) {
      builder.cell(cell.at(moved.get(cell.position())));
    }
    return builder.build();
  }

  /** A grid of viewports only, uniform or with merged cells and sizes, null for another id. */
  /** Whether the viewer is on a portrait screen, or in a window about to open on one. */
  private static boolean isOnPortraitScreen(ViewerPlugin<?> container, ViewerPlacement placement) {
    if (container.getGraphicsConfiguration() == null
        && placement instanceof ViewerPlacement.External(ExternalDisplay display)) {
      return WinUtil.isPortrait(display.screenBounds());
    }
    return WinUtil.isOnPortraitScreen(container);
  }

  /**
   * The layout with its two cells one above the other instead of side by side, for a screen taller
   * than wide, where the images are then larger. Two images that face each other, as the breasts of
   * a mammography, stay side by side: their justification names the edge they meet on.
   */
  static HangingLayout stacked(HangingLayout layout) {
    if (!SIDE_BY_SIDE.equals(layout.grid())
        || layout.cells().stream()
            .flatMap(c -> c.panes().stream())
            .anyMatch(HangingPlanApplier::facesAnother)) {
      return layout;
    }
    return new HangingLayout(
        ONE_ABOVE_THE_OTHER, layout.synch(), layout.selected(), layout.cells());
  }

  private static boolean facesAnother(ViewState pane) {
    Justification justify = pane.view().justify();
    return justify != null
        && (justify.horizontal() == Justification.Horizontal.LEFT
            || justify.horizontal() == Justification.Horizontal.RIGHT);
  }

  private static ComponentGrid baseGrid(String id) {
    java.util.regex.Matcher plain = id == null ? null : PLAIN_GRID.matcher(id);
    if (plain != null && plain.matches()) {
      return new ComponentGrid(
          Integer.parseInt(plain.group(1)), Integer.parseInt(plain.group(2)), Map.of());
    }
    return ComponentGrid.parse(id).filter(grid -> grid.components().isEmpty()).orElse(null);
  }

  /** The step layout reduced to the given cells, renumbered from 0 in their order. */
  static HangingLayout layoutOf(Step step, List<CellPlan> cells) {
    return layoutOf(step, cells, null);
  }

  /**
   * @param asked the grid the cells of that screen were declared in, null for the derived one
   */
  static HangingLayout layoutOf(Step step, List<CellPlan> cells, AskedGrid asked) {
    HangingLayout full = step.layout();
    if (cells.size() == step.cells().size()) {
      return full;
    }
    HangingLayout.Builder builder =
        HangingLayout.builder()
            .grid(
                asked == null
                    ? HangingEngine.gridFor(cells.size())
                    : HangingEngine.fittingGrid(asked.grid(), cells.size(), asked.declared()))
            .synch(full.synch());
    int position = 0;
    int selected = 0;
    for (CellPlan cell : cells) {
      HangingLayout.Cell source =
          full.cells().stream().filter(c -> c.position() == cell.cell()).findFirst().orElse(null);
      if (source != null) {
        builder.cell(source.at(position));
      }
      if (full.selected() == cell.cell() + 1) {
        selected = position + 1;
      }
      position++;
    }
    return builder.select(selected == 0 && position > 0 ? 1 : selected).build();
  }

  private ViewerPlugin<?> create(
      SeriesViewerFactory factory,
      DataExplorerModel model,
      MediaSeriesGroup group,
      ViewerPlacement placement,
      int seriesCount) {
    SeriesViewer<?> viewer = factory.createSeriesViewer(options(placement, seriesCount), model);
    if (!(viewer instanceof ViewerPlugin<?> plugin)) {
      return null;
    }
    if (group != null) {
      plugin.setGroupID(group);
      plugin.setPluginName(group::toString);
    }
    return plugin;
  }

  /** The open viewer of a type and a patient that shows the series, if any. */
  private Optional<ViewerPlugin<?>> showing(String type, MediaSeriesGroup group, String seriesUid) {
    for (ViewerPlugin<?> p : viewers.get()) {
      if (group.equals(p.getGroupID()) && type.equals(p.typeId())) {
        for (MediaSeries<?> s : p.getOpenSeries()) {
          if (seriesUid.equals(String.valueOf(s.getTagValue(s.getTagID())))) {
            return Optional.of(p);
          }
        }
      }
    }
    return Optional.empty();
  }

  private Optional<SeriesViewerFactory> factoryOf(String typeId) {
    return factories.get().stream().filter(f -> typeId.equals(f.getViewerTypeId())).findFirst();
  }

  private ViewerOpenOptions options(ViewerPlacement placement, int seriesCount) {
    return ViewerOpenOptions.builder()
        .placement(placement)
        .seriesCount(seriesCount)
        .promptPolicy(promptPolicy)
        .build();
  }

  /**
   * How the viewers of the cells settle the questions they would ask while opening, such as the
   * rectification of a volume: a command run with {@code -y} accepts them instead of waiting on a
   * dialog. {@code ASK} by default.
   */
  public HangingPlanApplier withPromptPolicy(PromptPolicy policy) {
    this.promptPolicy = policy == null ? PromptPolicy.ASK : policy;
    return this;
  }

  private static void showInApplication(ViewerPlugin<?> plugin, ViewerOpenOptions options) {
    plugin.showDockable(options);
  }
}
