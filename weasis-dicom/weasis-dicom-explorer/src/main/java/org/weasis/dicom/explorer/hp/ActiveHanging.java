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

import jakarta.json.JsonValue;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.hp.HangingProtocolDocuments;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.util.LayeredDocument;
import org.weasis.core.api.util.LayeredEntries.Origin;
import org.weasis.core.ui.editor.PromptPolicy;
import org.weasis.core.ui.editor.SeriesResolver;
import org.weasis.core.ui.editor.UiProfiles;
import org.weasis.core.ui.editor.ViewerPlacement;
import org.weasis.core.ui.editor.image.HangingLayout;
import org.weasis.core.ui.editor.image.ViewState;
import org.weasis.core.ui.editor.image.ViewerPlugin;
import org.weasis.dicom.codec.hp.FeatureSelector;
import org.weasis.dicom.codec.hp.HangingEngine;
import org.weasis.dicom.codec.hp.HangingEngine.ProtocolScore;
import org.weasis.dicom.codec.hp.HangingPlan;
import org.weasis.dicom.codec.hp.HangingPlan.CellPlan;
import org.weasis.dicom.codec.hp.HangingPlan.Match;
import org.weasis.dicom.codec.hp.PriorStudy;
import org.weasis.dicom.codec.hp.ProtocolDeriver;
import org.weasis.dicom.codec.hp.ProtocolJson;
import org.weasis.dicom.codec.hp.SeriesFeatures;
import org.weasis.dicom.codec.hp.StudySeries;
import org.weasis.dicom.codec.hp.WeasisExtensions;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.hp.HangingPlanApplier.Applied;
import org.weasis.dicom.explorer.hp.HangingPlanApplier.Context;

/**
 * The hanging a viewer is part of, and what can be done with it: another reading step, another
 * candidate protocol, the same step again. Each comes in two parts: the step is made {@link Ready}
 * off the event dispatch thread, since its derivations compute pixels, then {@link Ready#hang()}
 * re-hangs the 2D container of the hanging in place and attaches the new hanging to the viewers, on
 * the event dispatch thread.
 */
public final class ActiveHanging {

  private static final Logger LOGGER = LoggerFactory.getLogger(ActiveHanging.class);

  private ActiveHanging() {}

  /** The hanging of a viewer, of the selected viewer when null. */
  public static Optional<Applied> of(ViewerPlugin<?> viewer) {
    ViewerPlugin<?> target =
        viewer != null ? viewer : GuiUtils.getUICore().getSelectedPlugin().orElse(null);
    return target == null ? Optional.empty() : HangingPlanApplier.activeOn(target);
  }

  /** The features of a series of the hanging's study or priors, as the engine saw them. */
  public static Optional<SeriesFeatures> featuresOf(Applied applied, String seriesUid) {
    if (seriesUid == null
        || !(applied.context().model() instanceof DicomModel model)
        || applied.context().study() == null) {
      return Optional.empty();
    }
    List<StudySeries> all =
        new ArrayList<>(HpCommands.studySeries(model, applied.context().study()));
    HpCommands.priorsOf(model, applied.context().study(), all).forEach(p -> all.addAll(p.series()));
    return all.stream()
        .filter(s -> seriesUid.equals(s.uid()))
        .map(StudySeries::features)
        .filter(Objects::nonNull)
        .findFirst();
  }

  /**
   * A step whose derivations are built, ready to hang.
   *
   * @param container the 2D container to re-hang, may be null
   */
  public record Ready(HangingPlan plan, int step, Context context, ViewerPlugin<?> container) {

    /** Re-hangs the viewers with the step, as a gesture of the user; on the event thread. */
    public Applied hang() {
      return hang(PromptPolicy.ASK);
    }

    /**
     * Re-hangs the viewers with the step; on the event dispatch thread.
     *
     * @param prompts what a viewer does with a question it would ask (a volume to rectify): a
     *     command with {@code -y} and a hanging nobody asked for at that moment take the
     *     recommended answer, they never wait on a dialog
     */
    public Applied hang(PromptPolicy prompts) {
      Applied applied =
          new HangingPlanApplier()
              .withPromptPolicy(prompts)
              .apply(plan, step, context, ViewerPlacement.reuseViewer(), container);
      // a comparison protocol chosen by hand gets its priors as one chosen at the opening
      PriorLookup.afterHanging(context, plan);
      return applied;
    }
  }

  /**
   * Makes a step ready on a background thread, then hangs it on the event dispatch thread.
   *
   * @param done gets the hanging on the event dispatch thread, null when the step failed
   */
  public static void inBackground(Supplier<Ready> step, Consumer<Applied> done) {
    Thread.ofPlatform()
        .daemon()
        .name("hanging-step") // NON-NLS
        .start(
            () -> {
              Ready ready = null;
              try {
                ready = step.get();
              } catch (RuntimeException | Error e) { // NOSONAR the caller must hear of the end
                LOGGER.warn("Cannot prepare the hanging", e);
              }
              Ready prepared = ready;
              GuiExecutor.execute(() -> done.accept(hangOrNull(prepared)));
            });
  }

  private static Applied hangOrNull(Ready ready) {
    if (ready == null) {
      return null;
    }
    try {
      return ready.hang();
    } catch (RuntimeException e) {
      LOGGER.warn("Cannot change the hanging", e);
      return null;
    }
  }

  /**
   * Another step of the same plan, from 0, on the same viewers. The derivations of the step (a
   * reformat, a subtraction) are built here, as {@code hp:apply} does: a cell that derives its
   * series must not fall back to the acquired one because the step was reached by navigation. Off
   * the event dispatch thread.
   */
  public static Ready step(Applied current, int step) {
    return new Ready(
        HangingPlanApplier.prepare(current.plan(), step),
        step,
        current.context(),
        current.container().orElse(null));
  }

  /** The next step, or the first one again after the last. */
  public static Ready next(Applied current) {
    return step(current, (current.step() + 1) % current.plan().steps().size());
  }

  /** The previous step, or the last one before the first. */
  public static Ready previous(Applied current) {
    int count = current.plan().steps().size();
    return step(current, (current.step() + count - 1) % count);
  }

  /**
   * A correction and what it proposes.
   *
   * @param applied the hanging with the corrected cell
   * @param correction the correction recorded
   * @param userProtocol whether the protocol is in the user layer, where the proposal can apply
   */
  public record Corrected(
      Applied applied, Corrections.Correction correction, boolean userProtocol) {}

  /**
   * Puts another series of the study in a cell of the hanging: the cell is re-hung with it, the
   * correction is recorded with the rule that would have produced it, and the hanging keeps the
   * cell as corrected. The cell must be shown by a 2D viewer of the hanging.
   *
   * @param planCell the 0-based number of the cell in the step, as the plan counts them ({@code
   *     hp:sets}, {@code hp:explain}): not its rank in a viewer, which differs when the step has an
   *     MPR cell or several windows
   * @param seriesUid the series to show, one of the study
   */
  public static Corrected correct(Applied current, int planCell, String seriesUid) {
    HangingPlanApplier.Placed placed =
        current.placed().stream()
            .filter(p -> p.cell().cell() == planCell && p.viewer() != null)
            .findFirst()
            .orElseThrow(
                () ->
                    new IllegalArgumentException("No cell " + (planCell + 1) + " in this hanging"));
    if (!HangingPlanApplier.TYPE_2D.equals(placed.viewer().typeId())) {
      throw new IllegalArgumentException(
          "Cell " + (planCell + 1) + " is not in a 2D viewer: it cannot be corrected");
    }
    return correct(current, placed.viewer(), placed.cell(), seriesUid);
  }

  /**
   * Corrects the cell shown at a layout position of a viewer of the hanging, as the reader points
   * at it: a position counts the components of the grid (information, histogram) the plan does not.
   */
  public static Corrected correctAt(
      Applied current, ViewerPlugin<?> viewer, int position, String seriesUid) {
    CellPlan cell =
        current
            .cellAt(viewer, position)
            .orElseThrow(() -> new IllegalArgumentException("No cell of the hanging there"));
    return correct(current, viewer, cell, seriesUid);
  }

  private static Corrected correct(
      Applied current, ViewerPlugin<?> container, CellPlan previous, String seriesUid) {
    Context context = current.context();
    if (!(context.model() instanceof DicomModel model) || context.study() == null) {
      throw new IllegalArgumentException("The hanging keeps no study to correct");
    }
    // the rank of the cell among the viewports of its viewer, where its layout position comes from
    int cell = current.cellsOn(container).indexOf(previous);
    List<StudySeries> study = new ArrayList<>(HpCommands.studySeries(model, context.study()));
    // a cell of a prior is corrected with a series of a prior
    HpCommands.priorsOf(model, context.study(), study).forEach(p -> study.addAll(p.series()));
    StudySeries chosen =
        study.stream()
            .filter(s -> seriesUid.equals(s.uid()))
            .findFirst()
            .orElseThrow(() -> new IllegalArgumentException("The series is not one of the study"));
    StudySeries expected =
        previous.series() == null
            ? null
            : study.stream()
                .filter(s -> previous.series().equals(s.uid()))
                .findFirst()
                .orElse(null);

    HangingLayout.Cell layoutCell =
        current.stepPlan().layout().cells().stream()
            .filter(c -> c.position() == previous.cell())
            .findFirst()
            .orElse(null);
    ViewState pane =
        layoutCell == null || layoutCell.panes().isEmpty()
            ? ViewState.EMPTY
            : layoutCell.panes().getFirst();
    HangingLayout one =
        HangingLayout.builder()
            .cell(
                new HangingLayout.Cell(
                    Applied.positionOfViewport(container, cell),
                    layoutCell == null ? null : layoutCell.tiling(),
                    List.of(
                        new ViewState(
                            new ViewState.ViewData(seriesUid, 0, null, null),
                            pane.view(),
                            pane.blend())),
                    layoutCell == null ? null : layoutCell.cine()))
            .build();
    if (!container.restoreState(one.toJson(), SeriesResolver.ofModels(List.of(model)))) {
      throw new IllegalStateException("The viewer did not take the series");
    }

    List<FeatureSelector> proposal = ProtocolDeriver.rule(cell, chosen, study).selectors();
    Corrections.Correction correction =
        new Corrections.Correction(
            Corrections.newId(),
            current.plan().protocolId(),
            previous.imageSet(),
            previous.displaySet(),
            previous.cell() + 1,
            previous.series(),
            seriesUid,
            expected == null || expected.features() == null
                ? JsonValue.EMPTY_JSON_OBJECT
                : expected.features().toJson(),
            chosen.features() == null ? JsonValue.EMPTY_JSON_OBJECT : chosen.features().toJson(),
            proposal,
            Corrections.overriddenKind(expected == null ? null : expected.features(), proposal));
    Corrections.record(correction);

    List<HangingPlan.Alternative> alternatives = new ArrayList<>();
    if (previous.series() != null) {
      alternatives.add(
          new HangingPlan.Alternative(
              previous.series(), previous.score(), expected == null ? null : expected.describe()));
    }
    previous.alternatives().stream()
        .filter(a -> !a.series().equals(seriesUid))
        .forEach(alternatives::add);
    CellPlan corrected =
        new CellPlan(
            previous.cell(),
            previous.displaySet(),
            previous.label(),
            previous.imageSet(),
            seriesUid,
            Match.CORRECTED,
            0,
            previous.viewer(),
            List.of("chosen by the user"), // NON-NLS
            alternatives);
    Applied applied = current.withCell(corrected);
    HangingPlanApplier.replace(applied);
    boolean user =
        context.candidates().stream()
            .anyMatch(
                c ->
                    c.document().id().equals(current.plan().protocolId())
                        && c.origin() == Origin.USER);
    return new Corrected(applied, correction, user);
  }

  /**
   * Applies the rule a correction proposes to the protocol, when it is a user protocol: the
   * selectors of the image set become the proposal.
   *
   * @return whether the protocol was changed
   */
  public static boolean applyProposal(Corrections.Correction correction) {
    LayeredDocument protocols = HangingProtocolDocuments.protocols();
    LayeredDocument.Entry entry = protocols.find(correction.protocol()).orElse(null);
    if (entry == null || entry.origin() != Origin.USER || correction.proposal().isEmpty()) {
      return false;
    }
    ProtocolJson.Document document = ProtocolJson.fromJson(entry.json());
    Map<Integer, WeasisExtensions.ImageSet> sets =
        new LinkedHashMap<>(document.weasis().imageSets());
    WeasisExtensions.ImageSet old = sets.get(correction.imageSet());
    sets.put(correction.imageSet(), withRule(old, correction.proposal()));
    WeasisExtensions weasis = document.weasis();
    WeasisExtensions edited = weasis.withImageSets(sets);
    // another rule makes another object than the one the protocol may have been read from
    document.protocol().getAttributes().remove(org.dcm4che3.data.Tag.SOPInstanceUID);
    try {
      ProtocolEntries.store(ProtocolJson.toJson(document.id(), document.protocol(), edited));
    } catch (IOException e) {
      throw new IllegalStateException("Cannot store the protocol: " + e.getMessage(), e);
    }
    return true;
  }

  /** The image set with another rule: what the protocol asks of the set stays as it was. */
  static WeasisExtensions.ImageSet withRule(
      WeasisExtensions.ImageSet old, List<FeatureSelector> rule) {
    return new WeasisExtensions.ImageSet(
        old == null ? null : old.label(),
        rule,
        old != null && old.required(),
        old != null && old.sameAnatomy());
  }

  /**
   * Attaches a hanging to a restored 2D container without hanging anything: the plan of the
   * protocol is computed on the study as it is now and its step is marked with the bindings the
   * session kept, a cell whose binding differs from the plan counting as corrected. Empty when the
   * protocol is not in the layers any more or the study has no plan.
   *
   * @param bindings the series shown per display set number
   */
  public static Optional<Applied> attach(
      ViewerPlugin<?> container,
      DicomModel model,
      MediaSeriesGroup patient,
      MediaSeriesGroup study,
      String protocolId,
      int step,
      Map<Integer, String> bindings) {
    List<HangingEngine.Candidate> candidates = HangingEngine.candidates();
    List<StudySeries> series = HpCommands.studySeries(model, study);
    List<PriorStudy> priors = HpCommands.priorsOf(model, study, series);
    List<ProtocolScore> ranking = HangingEngine.select(candidates, series, priors);
    Optional<HangingPlan> plan;
    try {
      plan = HpCommands.planOf(candidates, ranking, series, priors, protocolId);
    } catch (RuntimeException e) {
      return Optional.empty(); // the protocol is gone
    }
    if (plan.isEmpty() || step < 0 || step >= plan.get().steps().size()) {
      return Optional.empty();
    }
    Context context = new Context(model, patient, study, candidates, ranking);
    List<HangingPlanApplier.Placed> placed = new ArrayList<>();
    for (CellPlan cell : plan.get().steps().get(step).cells()) {
      placed.add(new HangingPlanApplier.Placed(cell, container));
    }
    Applied applied = new Applied(plan.get(), step, List.of(container), placed, List.of(), context);
    for (CellPlan cell : plan.get().steps().get(step).cells()) {
      String bound = bindings.get(cell.displaySet());
      if (bound != null && !bound.equals(cell.series())) {
        applied =
            applied.withCell(
                new CellPlan(
                    cell.cell(),
                    cell.displaySet(),
                    cell.label(),
                    cell.imageSet(),
                    bound,
                    Match.CORRECTED,
                    0,
                    cell.viewer(),
                    List.of("kept by the session"), // NON-NLS
                    cell.alternatives()));
      }
    }
    HangingPlanApplier.replace(applied);
    return Optional.of(applied);
  }

  /**
   * The UI profile a hanging asks for: the one its protocol names for the presentation group of the
   * step, else for the whole protocol; empty when the protocol names none or is gone.
   */
  public static Optional<String> uiProfileOf(Applied current) {
    return documentOf(current.context(), current.plan().protocolId())
        .flatMap(d -> d.weasis().uiProfileOf(current.stepPlan().group()));
  }

  /** The protocol of a hanging: among the candidates of its context, else from the layers. */
  static Optional<ProtocolJson.Document> documentOf(
      HangingPlanApplier.Context context, String protocolId) {
    if (protocolId == null) {
      return Optional.empty();
    }
    Optional<ProtocolJson.Document> document =
        context.candidates().stream()
            .map(HangingEngine.Candidate::document)
            .filter(d -> protocolId.equals(d.id()))
            .findFirst();
    if (document.isPresent()) {
      return document;
    }
    return HangingProtocolDocuments.protocols()
        .find(protocolId)
        .map(
            entry -> {
              try {
                return ProtocolJson.fromJson(entry.json());
              } catch (RuntimeException e) {
                return null;
              }
            });
  }

  /**
   * A derivation ({@code Save as protocol}) completed with the UI profile in force, the one the
   * display was read with; unchanged when none is active or the protocol names one already.
   */
  public static ProtocolDeriver.Derivation withUiProfile(ProtocolDeriver.Derivation derivation) {
    String active = UiProfiles.activeId();
    ProtocolJson.Document document = derivation.document();
    if (active == null || document.weasis().uiProfile() != null) {
      return derivation;
    }
    return new ProtocolDeriver.Derivation(
        new ProtocolJson.Document(
            document.id(), document.protocol(), document.weasis().withUiProfile(active)),
        derivation.rules());
  }

  /**
   * The protocols that apply to the study of a hanging, best first: matched again on the protocols
   * as they are now, so that a protocol saved, edited or enabled since the study was hung is
   * listed. The ranking kept with the hanging answers when it keeps no study to match.
   */
  public static List<ProtocolScore> candidates(Applied current) {
    Context context = current.context();
    if (!(context.model() instanceof DicomModel model) || context.study() == null) {
      return context.ranking();
    }
    List<StudySeries> series = HpCommands.studySeries(model, context.study());
    List<PriorStudy> priors = HpCommands.priorsOf(model, context.study(), series);
    return HangingEngine.select(protocols(context), series, priors);
  }

  /**
   * The protocols a hung study chooses from: those of the layers as they are now, then the ones the
   * hanging was matched against that no layer holds (a protocol read from a file).
   */
  static List<HangingEngine.Candidate> protocols(Context context) {
    List<HangingEngine.Candidate> protocols = new ArrayList<>(HangingEngine.candidates());
    Set<String> ids = new HashSet<>();
    protocols.forEach(c -> ids.add(c.document().id()));
    for (HangingEngine.Candidate kept : context.candidates()) {
      if (ids.add(kept.document().id())) {
        protocols.add(kept);
      }
    }
    return protocols;
  }

  /**
   * Hangs another candidate on the same viewers: its plan is computed on the series of the study as
   * they are now.
   *
   * @throws IllegalArgumentException when the id is not a candidate or the context has no study
   */
  public static Ready protocol(Applied current, String protocolId) {
    Context context = current.context();
    if (!(context.model() instanceof DicomModel model) || context.study() == null) {
      throw new IllegalArgumentException("The hanging keeps no study to re-plan");
    }
    List<StudySeries> series = HpCommands.studySeries(model, context.study());
    List<PriorStudy> priors = HpCommands.priorsOf(model, context.study(), series);
    List<HangingEngine.Candidate> protocols = protocols(context);
    List<ProtocolScore> ranking = HangingEngine.select(protocols, series, priors);
    HangingPlan plan =
        HpCommands.planOf(protocols, ranking, series, priors, protocolId)
            .orElseThrow(() -> new IllegalArgumentException("Unknown protocol " + protocolId));
    if (plan.steps().isEmpty()) {
      throw new IllegalArgumentException(
          "The protocol " + protocolId + " shows none of the series of this study");
    }
    Context next = new Context(model, context.patient(), context.study(), protocols, ranking);
    return new Ready(
        HangingPlanApplier.prepare(plan, 0), 0, next, current.container().orElse(null));
  }
}
