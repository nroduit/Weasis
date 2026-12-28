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

import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import org.dcm4che3.data.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.command.CommandManager;
import org.weasis.core.api.command.CommandOrigin;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.AutomaticOpening;
import org.weasis.core.api.media.data.MediaElement;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.setting.Settings;
import org.weasis.core.ui.docking.Shell;
import org.weasis.core.ui.docking.ShellState;
import org.weasis.core.ui.docking.ws.WorkspaceManager;
import org.weasis.core.ui.docking.ws.WorkspaceView;
import org.weasis.core.ui.docking.ws.snapshot.WorkspaceSnapshot;
import org.weasis.core.ui.editor.DerivedSeriesProvider;
import org.weasis.core.ui.editor.SeriesResolver;
import org.weasis.core.ui.editor.ViewerRestorer;
import org.weasis.core.ui.editor.image.ViewerPlugin;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.hp.HangingPlan.CellPlan;
import org.weasis.dicom.explorer.DicomModel;

/**
 * The reading-state actions behind the {@code state:} verbs and the preferences: capture the
 * display as a {@link Session}, restore one, keep the display when Weasis closes ({@code
 * weasis.hp.keepOnClose}), offer or restore the session of a study opened again ({@code
 * weasis.hp.restore}), open a session whose studies are not loaded and continue at the next start
 * where the last run stopped ({@code weasis.hp.restoreOnStart}).
 */
public final class SessionActions {

  private static final Logger LOGGER = LoggerFactory.getLogger(SessionActions.class);
  private static final DateTimeFormatter WHEN =
      DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT);

  private static volatile Supplier<SessionStore> store = // NOSONAR replaced as a whole
      SessionStore::new;

  private SessionActions() {}

  /** Replaces the store, for tests. */
  static void setStore(Supplier<SessionStore> supplier) {
    store = Objects.requireNonNull(supplier);
  }

  static SessionStore store() {
    return store.get();
  }

  /**
   * The display as a session: the workspace and the shell, the studies shown by archive, the active
   * hanging of the selected viewer. On the event dispatch thread.
   *
   * @throws IllegalStateException when no loaded study is displayed
   */
  public static Session capture(
      DicomModel model, WorkspaceManager manager, String label, boolean pin) {
    WorkspaceSnapshot snapshot = manager.capture();
    Shell shell = Shell.current();
    if (shell != null) {
      snapshot = snapshot.withShell(ShellState.capture(shell));
    }
    List<Session.Source> sources = StateCommands.sourcesOf(model, snapshot);
    if (sources.isEmpty()) {
      throw new IllegalStateException("No loaded study is displayed");
    }
    String protocol = null;
    int step = 0;
    Map<Integer, String> bindings = new LinkedHashMap<>();
    Optional<HangingPlanApplier.Applied> active =
        GuiUtils.getUICore().getSelectedPlugin().flatMap(ActiveHanging::of);
    if (active.isPresent()) {
      protocol = active.get().plan().protocolId();
      step = active.get().step() + 1;
      for (CellPlan cell : active.get().stepPlan().cells()) {
        if (cell.series() != null) {
          bindings.put(cell.displaySet(), cell.series());
        }
      }
    }
    List<Session.Source> others = StateCommands.othersOf(model, sources);
    Set<String> studies = new LinkedHashSet<>();
    sources.forEach(s -> studies.addAll(s.studies()));
    others.forEach(s -> studies.addAll(s.studies()));
    Session.Detail detail =
        new Session.Detail(
            CheckpointService.graphicsOf(manager),
            manager.selectedView().map(WorkspaceView::viewId).orElse(null),
            others,
            StateCommands.captionsOf(model, studies),
            false);
    Instant now = Instant.now();
    return new Session(
        now.toString(),
        label == null || label.isBlank() ? StateCommands.defaultLabel(model, sources) : label,
        pin,
        now,
        now,
        sources,
        protocol,
        step,
        bindings,
        snapshot,
        derivedOf(model, snapshot),
        detail);
  }

  /** The specs of the series of the snapshot that a plugin derived, so they can be built again. */
  static List<Session.Derived> derivedOf(DicomModel model, WorkspaceSnapshot snapshot) {
    List<Session.Derived> derived = new ArrayList<>();
    List<DerivedSeriesProvider> providers = providers();
    for (String id : StateCommands.seriesOf(snapshot)) {
      MediaSeries<? extends MediaElement> series = model.findSeries(id).orElse(null);
      if (series == null) {
        continue;
      }
      for (DerivedSeriesProvider provider : providers) {
        provider
            .describe(series)
            .ifPresent(spec -> derived.add(new Session.Derived(provider.kind(), spec)));
      }
    }
    return derived;
  }

  /**
   * Builds the derived series of a session again, from their specs, so the restore finds them; one
   * that cannot be built is logged and skipped. Off the event dispatch thread.
   */
  public static void rebuildDerived(Session session) {
    if (session.derived().isEmpty()) {
      return;
    }
    List<DerivedSeriesProvider> providers = providers();
    for (Session.Derived derived : session.derived()) {
      providers.stream()
          .filter(p -> p.kind().equals(derived.kind()))
          .findFirst()
          .ifPresentOrElse(
              provider -> {
                try {
                  provider.rebuild(derived.spec());
                } catch (IOException | RuntimeException e) {
                  LOGGER.warn("Cannot derive a {} series of the session", derived.kind(), e);
                }
              },
              () -> LOGGER.warn("No provider derives {} series", derived.kind()));
    }
  }

  private static List<DerivedSeriesProvider> providers() {
    return GuiUtils.getUICore().getPluginManager().getExtensions(DerivedSeriesProvider.class);
  }

  /**
   * Rebuilds the workspace of a session, closes the viewers it does not reuse, applies its shell
   * and gives its 2D viewer its hanging back. On the event dispatch thread.
   *
   * @return the view ids shown after the restore
   * @throws IllegalStateException when a study of the session is not loaded
   */
  public static List<String> restore(Session session, DicomModel model, WorkspaceManager manager) {
    return restore(session, model, manager, false);
  }

  /**
   * As {@link #restore(Session, DicomModel, WorkspaceManager)}; with {@code partial}, a session of
   * which some studies are loaded is restored with them, the panes of the others staying empty.
   *
   * @throws IllegalStateException when a study of the session is not loaded, or none with {@code
   *     partial}
   */
  public static List<String> restore(
      Session session, DicomModel model, WorkspaceManager manager, boolean partial) {
    List<String> missing = SessionLoader.missing(session, model);
    if (!missing.isEmpty() && (!partial || missing.size() == session.studies().size())) {
      throw new IllegalStateException(
          "Not loaded, load them first: " + String.join(", ", missing)); // NON-NLS
    }
    List<WorkspaceView> pool = manager.getViews();
    Set<String> reused = new LinkedHashSet<>();
    pool.forEach(view -> reused.add(view.viewId()));
    manager.restore(session.workspace(), new ViewerRestorer(pool));
    // a view kept open is reused as it is: its state comes from the session
    SeriesResolver resolver = SeriesResolver.ofApplication();
    Checkpoint.viewsOf(session.workspace())
        .forEach(
            (id, descriptor) -> {
              if (reused.contains(id) && descriptor.state() != null) {
                manager
                    .findView(id)
                    .filter(ViewerPlugin.class::isInstance)
                    .map(ViewerPlugin.class::cast)
                    .ifPresent(plugin -> plugin.restoreState(descriptor.state(), resolver));
              }
            });
    for (WorkspaceView leftover : pool) {
      if (!manager.isShowing(leftover) && leftover instanceof ViewerPlugin<?> plugin) {
        plugin.close();
        plugin.handleFocusAfterClosing();
      }
    }
    // the drawings the session holds; the ones of the other images stay as they are
    List<String> problems =
        CheckpointService.applyGraphics(
            session.detail().graphics(),
            StateCommands.seriesOf(session.workspace()),
            model,
            manager,
            false);
    if (!problems.isEmpty()) {
      LOGGER.info("{} drawing(s) of the session were not restored", problems.size());
    }
    if (session.detail().selectedView() != null) {
      manager.findView(session.detail().selectedView()).ifPresent(manager::select);
    }
    Shell shell = Shell.current();
    if (shell != null && session.workspace().shell() != null) {
      ShellState.apply(session.workspace().shell(), shell);
    }
    StateCommands.reattach(session, model, manager);
    return manager.getViews().stream().map(WorkspaceView::viewId).toList();
  }

  /**
   * What opening a session did.
   *
   * @param restored whether its display was restored
   * @param missing the studies it shows that could not be loaded
   */
  public record Opened(boolean restored, List<String> missing) {}

  /**
   * Opens a session whether its studies are loaded or not: they are loaded first from where they
   * came from ({@link SessionLoader}), asked for when that fails, then the display is restored on
   * the studies that are there. The previous display is one rollback away. Off the event dispatch
   * thread.
   *
   * @param interactive whether the user is asked: to agree to a retrieve from an archive, to give
   *     the folder of a study that is not found
   */
  public static Opened open(Session session, boolean interactive) {
    DicomModel model = HpCommands.findModel();
    WorkspaceManager manager = GuiUtils.getUICore().getWorkspaceManager();
    if (model == null || manager == null) {
      return new Opened(false, List.copyOf(session.studies()));
    }
    // the user asked for the session himself: the origin of what the interface runs
    List<String> missing =
        SessionLoader.load(session, model, interactive, CommandOrigin.LAUNCH_ARGS);
    if (missing.size() == session.studies().size()) {
      return new Opened(false, missing);
    }
    try {
      rebuildDerived(session);
      CommandManager.stateBoundary()
          .checkpoint("before the session " + label(session), CommandOrigin.LAUNCH_ARGS); // NON-NLS
      GuiExecutor.invokeAndRethrow(() -> restore(session, model, manager, true));
      store().touch(SessionLoader.relocated(session));
      return new Opened(true, missing);
    } catch (RuntimeException | IOException e) {
      LOGGER.warn("Cannot restore the session {}", session.id(), e);
      return new Opened(false, missing);
    }
  }

  /** Restores a session by id from any thread; false when it is unknown or cannot be restored. */
  public static boolean restore(String sessionId) {
    return restore(sessionId, false);
  }

  private static boolean restore(String sessionId, boolean automatic) {
    Optional<Session> session = store().find(sessionId);
    DicomModel model = HpCommands.findModel();
    WorkspaceManager manager = GuiUtils.getUICore().getWorkspaceManager();
    if (session.isEmpty() || model == null || manager == null) {
      return false;
    }
    try {
      rebuildDerived(session.get());
      GuiExecutor.invokeAndRethrow(
          () -> {
            if (automatic) {
              AutomaticOpening.run(() -> restore(session.get(), model, manager));
            } else {
              restore(session.get(), model, manager);
            }
          });
      store().touch(session.get());
      return true;
    } catch (RuntimeException | IOException e) {
      LOGGER.warn("Cannot restore the session {}", sessionId, e);
      return false;
    }
  }

  /** The latest session showing a study, when the setting lets it be offered or restored. */
  public static Optional<Session> offerFor(MediaSeriesGroup study) {
    String uid = study == null ? null : TagD.getTagValue(study, Tag.StudyInstanceUID, String.class);
    if (uid == null || Settings.get(HpSettings.RESTORE) == HpSettings.Restore.NEVER) {
      return Optional.empty();
    }
    return store().latestOf(uid);
  }

  /**
   * Restores the latest session of a study about to be hung when the setting says so and every
   * study of the session is loaded; what the opener tries before planning a protocol.
   *
   * @return true when the session was restored, so no protocol is hung
   */
  public static boolean restoreAutomatically(DicomModel model, MediaSeriesGroup study) {
    if (Settings.get(HpSettings.RESTORE) != HpSettings.Restore.AUTO) {
      return false;
    }
    Session session = offerFor(study).orElse(null);
    if (session == null
        || session.studies().stream().anyMatch(uid -> model.getStudyNode(uid) == null)) {
      return false;
    }
    return restore(session.id(), true);
  }

  /**
   * Keeps the display as a session of the user, what the <i>Keep this display</i> button and {@code
   * state:keep} do. On the event dispatch thread.
   *
   * @return the session kept, or empty when the display shows no loaded study or cannot be stored
   */
  public static Optional<Session> keepDisplay() {
    DicomModel model = HpCommands.findModel();
    WorkspaceManager manager = GuiUtils.getUICore().getWorkspaceManager();
    if (model == null || manager == null) {
      return Optional.empty();
    }
    try {
      Session session = capture(model, manager, null, false);
      List<String> forbidden = Session.forbiddenKeys(session.toJson());
      if (!forbidden.isEmpty()) {
        LOGGER.warn("The session would hold {}, not kept", forbidden);
        return Optional.empty();
      }
      store().keep(session);
      LOGGER.info("Display kept as session {}", session.id());
      return Optional.of(session);
    } catch (IllegalStateException e) {
      LOGGER.info("Nothing to keep: {}", e.getMessage());
    } catch (RuntimeException | IOException e) {
      LOGGER.warn("Cannot keep the display", e);
    }
    return Optional.empty();
  }

  /** Keeps the display as a session when the setting asks for it; nothing stops the close. */
  public static void keepOnClose() {
    if (!Settings.get(HpSettings.KEEP_ON_CLOSE) && !Settings.get(HpSettings.RESTORE_ON_START)) {
      return;
    }
    DicomModel model = HpCommands.findModel();
    WorkspaceManager manager = GuiUtils.getUICore().getWorkspaceManager();
    if (model == null || manager == null) {
      return;
    }
    try {
      Session captured = GuiExecutor.invokeAndRethrow(() -> capture(model, manager, null, false));
      Session session = captured.withDetail(captured.detail().withOnClose(true));
      if (Session.forbiddenKeys(session.toJson()).isEmpty()) {
        supersedeLastClosed(session.studies());
        store().keep(session);
        LOGGER.info("Display kept as session {} on close", session.id());
      }
    } catch (IllegalStateException e) {
      LOGGER.debug("Nothing to keep on close: {}", e.getMessage());
      try {
        // Weasis closes on an empty display: the next start has nothing to resume
        supersedeLastClosed(null);
      } catch (RuntimeException | IOException failure) {
        LOGGER.warn("Cannot update the sessions on close", failure);
      }
    } catch (RuntimeException | IOException e) {
      LOGGER.warn("Cannot keep the display on close", e);
    }
  }

  /**
   * Only one session is the display of the last close. The earlier ones lose the mark; the one that
   * showed the same studies is replaced by the new one, unless it is pinned.
   */
  private static void supersedeLastClosed(Set<String> studies) throws IOException {
    SessionStore sessions = store();
    for (Session earlier : sessions.all()) {
      if (!earlier.detail().onClose()) {
        continue;
      }
      if (!earlier.pinned() && earlier.studies().equals(studies)) {
        sessions.delete(earlier.id());
      } else {
        sessions.update(earlier.withDetail(earlier.detail().withOnClose(false)));
      }
    }
  }

  /**
   * Continue where the last run stopped: when the setting asks for it and Weasis started without
   * anything to open, the display kept at the last close is opened. Local files are read again
   * without a question; the user is asked for the rest. Off the event dispatch thread.
   *
   * @param arguments what Weasis was started with: a file, a link or a command means the user asked
   *     for something else
   */
  public static void resumeOnStart(List<String> arguments) {
    if (!Settings.get(HpSettings.RESTORE_ON_START) || (arguments != null && !arguments.isEmpty())) {
      return;
    }
    DicomModel model = HpCommands.findModel();
    if (model == null || !CheckpointService.studiesOf(model).isEmpty()) {
      return;
    }
    store()
        .lastClosed()
        .ifPresent(
            session -> {
              Opened opened = open(session, true);
              LOGGER.info(
                  "Session of the last close {}: {} study(ies) not loaded",
                  opened.restored() ? "restored" : "not restored", // NON-NLS
                  opened.missing().size());
            });
  }

  /** The session as a short line: its label, else when it was kept. */
  public static String label(Session session) {
    if (session.label() != null && !session.label().isBlank()) {
      return session.label();
    }
    return WHEN.format(session.updated().atZone(ZoneId.systemDefault()));
  }
}
