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

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.AutomaticOpening;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.Series;
import org.weasis.core.ui.docking.ws.WorkspaceManager;
import org.weasis.core.ui.editor.PromptPolicy;
import org.weasis.core.ui.editor.ViewerPlacement;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.hp.HangingEngine;
import org.weasis.dicom.codec.hp.HangingEngine.Candidate;
import org.weasis.dicom.codec.hp.HangingEngine.ProtocolScore;
import org.weasis.dicom.codec.hp.HangingPlan;
import org.weasis.dicom.codec.hp.HangingPlan.CellPlan;
import org.weasis.dicom.codec.hp.PriorStudy;
import org.weasis.dicom.codec.hp.ProtocolJson;
import org.weasis.dicom.codec.hp.StudySeries;
import org.weasis.dicom.codec.hp.WeasisExtensions;
import org.weasis.dicom.codec.hp.WeasisExtensions.ViewerType;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.hp.HangingPlanApplier.Context;
import org.weasis.dicom.explorer.wado.DownloadStrategy;
import org.weasis.dicom.explorer.wado.SelectiveDownload;

/**
 * Opens a study through the hanging protocol engine instead of on its first series: the series of a
 * patient the engine can hang (images, waveforms, reports, audio) are collected while they arrive,
 * and once they stop arriving for a quiet period (or a maximum wait is reached) the best protocol
 * is matched on the most recent study of the patient, the older ones being its priors, and its
 * first step hung. A series arriving later re-checks the plan: a cell the hanging left empty is
 * filled by re-hanging the same viewer; a series already shown is never replaced. When no protocol
 * applies, or nothing could be hung, the study opens on its first series as before.
 */
public final class HangingOpener {

  private static final Logger LOGGER = LoggerFactory.getLogger(HangingOpener.class);

  /** The quiet period after the last series before the study is hung, in milliseconds. */
  public static final long QUIET_MILLIS = 400;

  /** The longest wait from the first series, so a slow source still gets a display. */
  public static final long MAX_WAIT_MILLIS = 2500;

  /**
   * The longest wait while one instance of each series is fetched to know what the study holds: the
   * hanging then starts from every series, not from the first ones that answered.
   */
  public static final long STAGE_MAX_WAIT_MILLIS = 20_000;

  /** What a patient shows when its kept session was restored instead of a protocol. */
  static final String RESTORED_SESSION = "session"; // NON-NLS

  private static final int MAX_FAILURES = 3;

  private static final ScheduledExecutorService SCHEDULER =
      Executors.newSingleThreadScheduledExecutor(
          r -> {
            Thread t = new Thread(r, "hanging-opener"); // NON-NLS
            t.setDaemon(true);
            return t;
          });

  /** Opens a series the old way: the first series of a patient in the default viewer. */
  public interface Legacy {
    void open(MediaSeriesGroup patient, DicomModel model, Series<?> series);
  }

  /** Hangs the first step of a plan; returns the series shown, empty when nothing was hung. */
  public interface Hanger {
    Set<String> hang(HangingPlan plan, Context context, ViewerPlacement placement);

    /**
     * Whether the study still shows what {@link #hang} produced with this protocol: its first step,
     * no cell corrected, the viewer open. A hanging the user changed is not hung again when a late
     * series arrives.
     */
    default boolean untouched(MediaSeriesGroup study, String protocolId) {
      return true;
    }
  }

  /** The hanger of the application: the viewers of the main window. */
  private static final Hanger APPLICATION =
      new Hanger() {
        @Override
        public Set<String> hang(HangingPlan plan, Context context, ViewerPlacement placement) {
          return hangInApplication(plan, context, placement);
        }

        @Override
        public boolean untouched(MediaSeriesGroup study, String protocolId) {
          return isUntouched(PriorLookup.activeOf(study), protocolId);
        }
      };

  static boolean isUntouched(HangingPlanApplier.Applied current, String protocolId) {
    return current != null
        && current.step() == 0
        && Objects.equals(protocolId, current.plan().protocolId())
        && current.placed().stream()
            .noneMatch(p -> p.cell().match() == HangingPlan.Match.CORRECTED);
  }

  /**
   * The downloads of a load that follows the hanging protocol: which series are fetched is decided
   * by what the study is hung with.
   */
  public interface Downloads {
    /** Whether what the studies of the patient hold is still being asked for. */
    boolean isProbing(DicomModel model, MediaSeriesGroup patient);

    /** Downloads the series a hanging shows, in the order it shows them. */
    void request(DicomModel model, MediaSeriesGroup patient, List<String> seriesUids);

    /** Downloads every series of the patient: no protocol says which ones matter. */
    void requestAll(DicomModel model, MediaSeriesGroup patient);

    /** Leaves for later the series named, as far as their download has not begun. */
    default void hold(DicomModel model, MediaSeriesGroup patient, Predicate<String> seriesUid) {
      // nothing is held
    }

    /**
     * Starts the series of the patient whose load brings them behind the ones a hanging shows, but
     * for the ones left out.
     */
    default void releaseRest(DicomModel model, MediaSeriesGroup patient, Predicate<String> except) {
      // nothing follows
    }

    /** Downloads the series of the patient that were waiting, but for the ones left out. */
    default void requestOthers(
        DicomModel model, MediaSeriesGroup patient, Predicate<String> except) {
      requestAll(model, patient);
    }
  }

  /** Looks for the priors a hung study misses. */
  public interface Priors {
    void lookFor(
        DicomModel model,
        MediaSeriesGroup patient,
        MediaSeriesGroup study,
        ProtocolJson.Document document);
  }

  private static final Downloads NO_DOWNLOADS =
      new Downloads() {
        @Override
        public boolean isProbing(DicomModel model, MediaSeriesGroup patient) {
          return false;
        }

        @Override
        public void request(DicomModel model, MediaSeriesGroup patient, List<String> seriesUids) {
          // nothing is downloaded
        }

        @Override
        public void requestAll(DicomModel model, MediaSeriesGroup patient) {
          // nothing is downloaded
        }
      };

  private static final Downloads SELECTIVE =
      new Downloads() {
        @Override
        public boolean isProbing(DicomModel model, MediaSeriesGroup patient) {
          return SelectiveDownload.isProbing(model, patient);
        }

        @Override
        public void request(DicomModel model, MediaSeriesGroup patient, List<String> seriesUids) {
          SelectiveDownload.request(model, patient, seriesUids);
        }

        @Override
        public void requestAll(DicomModel model, MediaSeriesGroup patient) {
          SelectiveDownload.requestAll(model, patient);
        }

        @Override
        public void hold(DicomModel model, MediaSeriesGroup patient, Predicate<String> seriesUid) {
          SelectiveDownload.hold(model, patient, seriesUid);
        }

        @Override
        public void requestOthers(
            DicomModel model, MediaSeriesGroup patient, Predicate<String> except) {
          SelectiveDownload.requestOthers(model, patient, except);
        }

        @Override
        public void releaseRest(
            DicomModel model, MediaSeriesGroup patient, Predicate<String> except) {
          SelectiveDownload.releaseRest(model, patient, except);
        }
      };

  private static final class Pending {
    final MediaSeriesGroup patient;
    final DicomModel model;
    Series<?> first;
    final Set<MediaSeriesGroup> studies = new LinkedHashSet<>();
    final long firstAt = System.currentTimeMillis();

    /** When the oldest arrival not evaluated yet came, 0 when every arrival was evaluated. */
    long waitingSince;

    ScheduledFuture<?> scheduled;
    boolean evaluating;
    boolean arrivedWhileEvaluating;
    boolean legacy;
    boolean probing;
    Set<String> shown;
    String protocolId;
    int failures;

    Pending(MediaSeriesGroup patient, DicomModel model, Series<?> first) {
      this.patient = patient;
      this.model = model;
      this.first = first;
    }
  }

  private final ScheduledExecutorService scheduler;
  private final Supplier<List<Candidate>> candidates;
  private final Hanger hanger;

  /** Tried before planning: true when it restored a kept session, so no protocol is hung. */
  private final BiPredicate<DicomModel, MediaSeriesGroup> restorer;

  private final Legacy legacy;
  private final Predicate<MediaSeriesGroup> patientOpen;
  private final Consumer<MediaSeriesGroup> markOpen;
  private final long quietMillis;
  private final long maxWaitMillis;
  private final Downloads downloads;

  /** Told that a study was hung by a protocol, which may miss priors that are not loaded. */
  private Priors priors = (model, patient, study, document) -> {};

  private final Map<MediaSeriesGroup, Pending> pending = new HashMap<>();
  private boolean finished;

  /**
   * An opener on the protocols of the layers and the viewers of the application.
   *
   * @param patientOpen whether a viewer already shows the patient (the legacy rule: one per
   *     patient)
   * @param markOpen records that the patient has its viewer
   * @param legacy opens a series the old way
   */
  public HangingOpener(
      Predicate<MediaSeriesGroup> patientOpen, Consumer<MediaSeriesGroup> markOpen, Legacy legacy) {
    this(
        SCHEDULER,
        HangingEngine::candidates,
        APPLICATION,
        legacy,
        patientOpen,
        markOpen,
        QUIET_MILLIS,
        MAX_WAIT_MILLIS,
        SessionActions::restoreAutomatically,
        SELECTIVE);
    this.priors = PriorLookup::afterHanging;
  }

  /** Replaces what looks for the priors of a hung study. */
  HangingOpener withPriors(Priors priors) {
    this.priors = Objects.requireNonNull(priors);
    return this;
  }

  HangingOpener(
      ScheduledExecutorService scheduler,
      Supplier<List<Candidate>> candidates,
      Hanger hanger,
      Legacy legacy,
      Predicate<MediaSeriesGroup> patientOpen,
      Consumer<MediaSeriesGroup> markOpen,
      long quietMillis,
      long maxWaitMillis) {
    this(
        scheduler,
        candidates,
        hanger,
        legacy,
        patientOpen,
        markOpen,
        quietMillis,
        maxWaitMillis,
        (model, study) -> false);
  }

  HangingOpener(
      ScheduledExecutorService scheduler,
      Supplier<List<Candidate>> candidates,
      Hanger hanger,
      Legacy legacy,
      Predicate<MediaSeriesGroup> patientOpen,
      Consumer<MediaSeriesGroup> markOpen,
      long quietMillis,
      long maxWaitMillis,
      BiPredicate<DicomModel, MediaSeriesGroup> restorer) {
    this(
        scheduler,
        candidates,
        hanger,
        legacy,
        patientOpen,
        markOpen,
        quietMillis,
        maxWaitMillis,
        restorer,
        NO_DOWNLOADS);
  }

  HangingOpener(
      ScheduledExecutorService scheduler,
      Supplier<List<Candidate>> candidates,
      Hanger hanger,
      Legacy legacy,
      Predicate<MediaSeriesGroup> patientOpen,
      Consumer<MediaSeriesGroup> markOpen,
      long quietMillis,
      long maxWaitMillis,
      BiPredicate<DicomModel, MediaSeriesGroup> restorer,
      Downloads downloads) {
    this.downloads = Objects.requireNonNull(downloads);
    this.restorer = Objects.requireNonNull(restorer);
    this.scheduler = Objects.requireNonNull(scheduler);
    this.candidates = Objects.requireNonNull(candidates);
    this.hanger = Objects.requireNonNull(hanger);
    this.legacy = Objects.requireNonNull(legacy);
    this.patientOpen = Objects.requireNonNull(patientOpen);
    this.markOpen = Objects.requireNonNull(markOpen);
    this.quietMillis = quietMillis;
    this.maxWaitMillis = maxWaitMillis;
  }

  /**
   * Whether the engine can hang this series: an image series the 2D viewer shows, or a video where
   * this computer decodes it. A whole slide series has its thumbnail as image but opens in the
   * slide viewer, and an encapsulated document opens in an application of the system.
   */
  public static boolean isImageSeries(Series<?> series) {
    return series instanceof DicomSeries ds
        && !DicomModel.isHiddenModality(ds)
        && !ds.isWholeSlide()
        && (StudySeries.viewerOf(ds) == null || StudySeries.playsInImageView(ds))
        && ds.size(null) > 0
        && ds.getMedia(0, null, null) instanceof DicomImageElement;
  }

  /**
   * Whether the series is shown by a viewer of its own that a protocol cell can hang: a waveform, a
   * structured report or an audio object.
   */
  public static boolean isOwnViewerSeries(Series<?> series) {
    if (!(series instanceof DicomSeries ds) || DicomModel.isHiddenModality(ds)) {
      return false;
    }
    ViewerType viewer = StudySeries.viewerOf(ds);
    return viewer == ViewerType.WAVEFORM || viewer == ViewerType.SR || viewer == ViewerType.AUDIO;
  }

  /**
   * Takes a series that just arrived. Returns {@code false} when the opener leaves it to the old
   * path: a series no protocol cell can hang, or one whose patient is already shown by a viewer
   * this opener did not produce.
   */
  public boolean offer(MediaSeriesGroup patient, DicomModel model, Series<?> series) {
    boolean image = isImageSeries(series);
    if (!image && !isOwnViewerSeries(series)) {
      return false;
    }
    if (isRestoring()) {
      return false; // a restore puts the viewers back itself; nothing is hung under it
    }
    MediaSeriesGroup study = model.getParent(series, DicomModel.study);
    if (study == null) {
      return false;
    }
    boolean probing = downloads.isProbing(model, patient);
    synchronized (this) {
      Pending p = pending.get(patient);
      if (p != null && p.patient != patient) {
        // an equal patient that is not the same node: the one hung here was closed and its study
        // is loaded again (a strategy that lives as long as a listener sees both)
        if (p.scheduled != null) {
          p.scheduled.cancel(false);
        }
        pending.remove(patient);
        p = null;
      }
      if (p == null) {
        if (patientOpen.test(patient) || finished) {
          return false;
        }
        p = new Pending(patient, model, series);
        pending.put(patient, p);
        markOpen.accept(patient);
      } else if (p.legacy) {
        return true; // the patient opened the old way, nothing more to do
      } else if (image && !isImageSeries(p.first)) {
        p.first = series; // without a protocol the study opens on its first image series
      }
      p.studies.add(study);
      p.probing = probing;
      if (p.evaluating) {
        p.arrivedWhileEvaluating = true;
      } else {
        schedule(patient, p, false);
      }
    }
    return true;
  }

  private static boolean isRestoring() {
    try {
      WorkspaceManager manager = GuiUtils.getUICore().getWorkspaceManager();
      return manager != null && manager.isRestoring();
    } catch (IllegalStateException e) {
      return false; // no UI core in a headless test
    }
  }

  /** The load is over: the studies still waiting are hung now, later series are left alone. */
  public void finish() {
    List<MediaSeriesGroup> waiting = new ArrayList<>();
    synchronized (this) {
      finished = true;
      for (Map.Entry<MediaSeriesGroup, Pending> e : pending.entrySet()) {
        Pending p = e.getValue();
        if (!p.legacy && !p.evaluating && p.scheduled != null) {
          p.scheduled.cancel(false);
          p.scheduled = null;
          waiting.add(e.getKey());
        }
      }
    }
    for (MediaSeriesGroup patient : waiting) {
      scheduler.execute(() -> evaluate(patient));
    }
  }

  /** Whether a study is waiting for its series or has been hung by this opener. */
  public synchronized boolean handles(MediaSeriesGroup study) {
    return pending.values().stream().anyMatch(p -> p.studies.contains(study));
  }

  private void schedule(MediaSeriesGroup patient, Pending p, boolean now) {
    if (p.scheduled != null) {
      p.scheduled.cancel(false);
    }
    long delay = now ? 0 : quietMillis;
    long time = System.currentTimeMillis();
    if (p.shown == null) {
      long longest = p.probing ? Math.max(maxWaitMillis, STAGE_MAX_WAIT_MILLIS) : maxWaitMillis;
      long remaining = longest - (time - p.firstAt);
      delay = Math.max(0, Math.min(delay, remaining));
    } else {
      // a download tells at every image: without a longest wait the quiet period only comes at
      // its end, and the series a cell waits for is hung when everything is there
      if (p.waitingSince == 0) {
        p.waitingSince = time;
      }
      delay = Math.max(0, Math.min(delay, maxWaitMillis - (time - p.waitingSince)));
    }
    p.scheduled = scheduler.schedule(() -> evaluate(patient), delay, TimeUnit.MILLISECONDS);
  }

  /**
   * The study to hang: the most recent dated study of the patient, among the studies that arrived
   * and those already loaded; the first study that arrived when none has a date.
   */
  static MediaSeriesGroup currentStudy(
      DicomModel model, MediaSeriesGroup patient, Set<MediaSeriesGroup> arrived) {
    Set<MediaSeriesGroup> studies = new LinkedHashSet<>(arrived);
    studies.addAll(model.getChildren(patient));
    MediaSeriesGroup current = arrived.iterator().next();
    LocalDateTime latest = null;
    for (MediaSeriesGroup study : studies) {
      LocalDateTime date = PriorStudy.dateOf(HpCommands.studySeries(model, study));
      if (date != null && (latest == null || date.isAfter(latest))) {
        latest = date;
        current = study;
      }
    }
    return current;
  }

  /**
   * Whether the first hanging of a patient waits: one instance of each of its series is being
   * fetched, and a series that has not answered yet may be the one a cell shows.
   */
  private boolean waitsForProbes(MediaSeriesGroup patient) {
    Pending p;
    synchronized (this) {
      p = pending.get(patient);
      if (p == null || p.shown != null || p.legacy || p.evaluating) {
        return false;
      }
    }
    boolean probing =
        System.currentTimeMillis() - p.firstAt < STAGE_MAX_WAIT_MILLIS
            && downloads.isProbing(p.model, patient);
    synchronized (this) {
      p.probing = probing;
      if (probing && !p.evaluating) {
        schedule(patient, p, false);
      }
    }
    return probing;
  }

  private void evaluate(MediaSeriesGroup patient) {
    if (waitsForProbes(patient)) {
      return;
    }
    Pending p;
    Set<MediaSeriesGroup> arrived;
    synchronized (this) {
      p = pending.get(patient);
      if (p == null || p.legacy || p.evaluating) {
        return;
      }
      p.evaluating = true;
      p.arrivedWhileEvaluating = false;
      p.waitingSince = 0;
      p.scheduled = null;
      arrived = new LinkedHashSet<>(p.studies);
    }
    boolean again = false;
    MediaSeriesGroup study = null;
    try {
      study = currentStudy(p.model, patient, arrived);
      if (p.shown == null && restorer.test(p.model, study)) {
        p.shown = Set.of(RESTORED_SESSION);
        LOGGER.info("Study {} restored from its kept session", study);
        downloads.releaseRest(p.model, patient, _ -> false);
        return;
      }
      List<StudySeries> series = HpCommands.studySeries(p.model, study);
      List<PriorStudy> priors = HpCommands.priorsOf(p.model, study, series);
      List<Candidate> protocols = candidates.get();
      List<ProtocolScore> ranking = HangingEngine.select(protocols, series, priors);
      // a protocol that waits to be asked for stays in the ranking, for the protocol bar
      Optional<ProtocolScore> best = HangingEngine.automatic(ranking);
      Optional<HangingPlan> plan = best.map(s -> HangingEngine.plan(s, series, priors));
      Context context = new Context(p.model, p.patient, study, protocols, ranking);
      Set<String> wanted = plan.map(HangingOpener::firstStepSeries).orElse(Set.of());
      // before the cells are filled: the series of every step are asked for in reading order
      plan.ifPresent(
          h -> download(p.model, patient, h, best.orElseThrow().candidate().document().weasis()));
      if (p.shown == null) {
        Set<String> shown =
            wanted.isEmpty()
                ? Set.of()
                : hanger.hang(plan.orElseThrow(), context, ViewerPlacement.reuseViewer());
        if (shown.isEmpty()) {
          LOGGER.debug("No protocol hangs study {}, opening its first series", study);
          p.legacy = true;
          downloads.requestAll(p.model, patient);
          legacy.open(p.patient, p.model, p.first);
        } else {
          p.shown = shown;
          p.protocolId = plan.orElseThrow().protocolId();
          LOGGER.info(
              "Study {} hung by {} with {} cells",
              study,
              plan.orElseThrow().protocolId(),
              shown.size());
          this.priors.lookFor(p.model, patient, study, best.orElseThrow().candidate().document());
        }
      } else if (!p.shown.containsAll(wanted)
          && wanted.containsAll(p.shown)
          && hanger.untouched(study, p.protocolId)) {
        // a series the hanging was waiting for arrived: hang again, in the same viewer, unless the
        // user moved on meanwhile (another step or protocol, a corrected cell, a closed viewer)
        Set<String> shown = hanger.hang(plan.orElseThrow(), context, ViewerPlacement.reuseViewer());
        if (!shown.isEmpty()) {
          p.shown = shown;
          p.protocolId = plan.orElseThrow().protocolId();
        }
      }
    } catch (RuntimeException e) {
      LOGGER.error("Cannot hang study {}", study, e);
      // tried again a few times, each later than the one before, then the study opens the old way:
      // a protocol or a series that always fails must not keep the patient closed
      again = ++p.failures < MAX_FAILURES && !finished;
      if (!again && p.shown == null && !p.legacy) {
        openTheOldWay(p, patient);
      }
    } finally {
      synchronized (this) {
        p.evaluating = false;
        if (!p.legacy && again) {
          retryLater(patient, p);
        } else if (!p.legacy && p.arrivedWhileEvaluating && !finished) {
          schedule(patient, p, false);
        }
      }
    }
  }

  private void openTheOldWay(Pending p, MediaSeriesGroup patient) {
    p.legacy = true;
    try {
      downloads.requestAll(p.model, patient);
      legacy.open(p.patient, p.model, p.first);
    } catch (RuntimeException e) {
      LOGGER.error("Cannot open the first series of {}", patient, e);
    }
  }

  private void retryLater(MediaSeriesGroup patient, Pending p) {
    if (p.scheduled != null) {
      p.scheduled.cancel(false);
    }
    long delay = Math.max(1, quietMillis) * p.failures;
    p.scheduled = scheduler.schedule(() -> evaluate(patient), delay, TimeUnit.MILLISECONDS);
  }

  /**
   * Asks for the series of a plan as the protocol says in its {@code loading} members. Without them
   * the series of every step are asked for in reading order and the load decides for the others. A
   * display set marked {@code skip} leaves its series for the time it is shown. The strategy of the
   * protocol stands in for the one of the load, for the loads that follow the protocols: {@code
   * ALL} and {@code PROTOCOL_THEN_REST} bring the other series behind the hung ones, {@code
   * PROTOCOL} leaves them until they are opened, {@code NONE} asks for nothing ahead (a series is
   * downloaded when a cell shows it). The other series of a load that brings them behind the hung
   * ones were waiting for this plan: they start now, unless the protocol keeps them back.
   */
  private void download(
      DicomModel model, MediaSeriesGroup patient, HangingPlan plan, WeasisExtensions extensions) {
    DownloadStrategy own = strategyOf(extensions);
    List<String> hung = seriesInReadingOrder(plan);
    List<String> ahead = own == DownloadStrategy.NONE ? List.of() : seriesAhead(plan, extensions);
    Set<String> skipped = new HashSet<>(hung);
    ahead.forEach(skipped::remove);
    downloads.request(model, patient, ahead);
    if (own == null) {
      if (!skipped.isEmpty()) {
        downloads.hold(model, patient, skipped::contains);
      }
      downloads.releaseRest(model, patient, skipped::contains);
    } else if (own == DownloadStrategy.ALL || own == DownloadStrategy.PROTOCOL_THEN_REST) {
      downloads.hold(model, patient, skipped::contains);
      downloads.requestOthers(model, patient, skipped::contains);
    } else {
      downloads.hold(model, patient, uid -> !ahead.contains(uid));
    }
  }

  /** The download strategy a protocol names for its studies, null when it names none. */
  static DownloadStrategy strategyOf(WeasisExtensions extensions) {
    if (extensions == null || extensions.loading() == null) {
      return null;
    }
    return DownloadStrategy.parse(extensions.loading().strategy()).orElse(null);
  }

  /** The series of a plan asked for before they are shown: not those of a skipped display set. */
  static List<String> seriesAhead(HangingPlan plan, WeasisExtensions extensions) {
    return seriesInReadingOrder(plan, cell -> !isSkipped(extensions, cell.displaySet()));
  }

  private static boolean isSkipped(WeasisExtensions extensions, int displaySet) {
    WeasisExtensions.DisplaySet set =
        extensions == null ? null : extensions.displaySets().get(displaySet);
    return set != null && set.loading() != null && Boolean.TRUE.equals(set.loading().skip());
  }

  /**
   * The series a plan needs, in the order they are read: the cells of the first step, then those of
   * the next ones; a cell computed from other series names them.
   */
  static List<String> seriesInReadingOrder(HangingPlan plan) {
    return seriesInReadingOrder(plan, _ -> true);
  }

  private static List<String> seriesInReadingOrder(HangingPlan plan, Predicate<CellPlan> wanted) {
    Set<String> series = new LinkedHashSet<>();
    for (HangingPlan.Step step : plan.steps()) {
      for (CellPlan cell : step.cells()) {
        if (!wanted.test(cell)) {
          continue;
        }
        if (cell.series() != null) {
          series.add(cell.series());
        }
        if (cell.derivation() != null) {
          if (cell.derivation().source() != null) {
            series.add(cell.derivation().source());
          }
          if (cell.derivation().mask() != null) {
            series.add(cell.derivation().mask());
          }
        }
      }
    }
    return List.copyOf(series);
  }

  /** The series ids shown by the cells of the first step. */
  static Set<String> firstStepSeries(HangingPlan plan) {
    Set<String> series = new HashSet<>();
    plan.firstStep()
        .ifPresent(
            step -> {
              for (CellPlan cell : step.cells()) {
                if (cell.series() != null) {
                  series.add(cell.series());
                }
              }
            });
    return series;
  }

  private static Set<String> hangInApplication(
      HangingPlan plan, Context context, ViewerPlacement placement) {
    HangingPlan prepared = HangingPlanApplier.prepare(plan, 0);
    HangingPlanApplier.Applied applied =
        GuiExecutor.invokeAndRethrow(
            () ->
                AutomaticOpening.get(
                    // nobody is asked at an opening: a dialog would hold every other patient
                    () ->
                        new HangingPlanApplier()
                            .withPromptPolicy(PromptPolicy.ACCEPT)
                            .apply(prepared, 0, context, placement, null)));
    if (applied.viewers().isEmpty()) {
      return Set.of();
    }
    Set<String> shown = new HashSet<>();
    for (HangingPlanApplier.Placed placed : applied.placed()) {
      if (placed.viewer() != null && placed.cell().series() != null) {
        shown.add(placed.cell().series());
      }
    }
    return shown;
  }
}
