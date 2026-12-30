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
import jakarta.json.JsonException;
import jakarta.json.JsonObject;
import jakarta.json.JsonObjectBuilder;
import jakarta.json.JsonReader;
import jakarta.json.JsonString;
import jakarta.json.JsonValue;
import jakarta.json.JsonWriter;
import jakarta.json.JsonWriterFactory;
import jakarta.json.stream.JsonGenerator;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.dcm4che3.data.Tag;
import org.pf4j.Extension;
import org.weasis.core.api.command.AbstractVerb;
import org.weasis.core.api.command.CommandContext;
import org.weasis.core.api.command.CommandError;
import org.weasis.core.api.command.CommandExtension;
import org.weasis.core.api.command.CommandFailure;
import org.weasis.core.api.command.InputPath;
import org.weasis.core.api.command.OutputPath;
import org.weasis.core.api.command.Renamed;
import org.weasis.core.api.command.ResultSchema;
import org.weasis.core.api.command.Returns;
import org.weasis.core.api.command.ScreenRole;
import org.weasis.core.api.command.Since;
import org.weasis.core.api.command.Term;
import org.weasis.core.api.command.ViewId;
import org.weasis.core.api.explorer.DataExplorerView;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.hp.HangingProtocolDocuments;
import org.weasis.core.api.media.data.IdentityMask;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.MediaSeriesGroupNode;
import org.weasis.core.api.provenance.Provenance;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.core.api.util.LayeredEntries.Origin;
import org.weasis.core.ui.editor.ExternalDisplay;
import org.weasis.core.ui.editor.PromptPolicy;
import org.weasis.core.ui.editor.ViewerPlacement;
import org.weasis.core.ui.editor.image.HangingLayout;
import org.weasis.core.ui.editor.image.ImageViewerPlugin;
import org.weasis.core.ui.editor.image.ViewerPlugin;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.hp.CorpusStudies;
import org.weasis.dicom.codec.hp.FeatureSelector.Key;
import org.weasis.dicom.codec.hp.HangingEngine;
import org.weasis.dicom.codec.hp.HangingEngine.Candidate;
import org.weasis.dicom.codec.hp.HangingEngine.ProtocolScore;
import org.weasis.dicom.codec.hp.HangingPlan;
import org.weasis.dicom.codec.hp.PriorStudy;
import org.weasis.dicom.codec.hp.ProtocolDeriver;
import org.weasis.dicom.codec.hp.ProtocolExchange;
import org.weasis.dicom.codec.hp.ProtocolExchange.Imported;
import org.weasis.dicom.codec.hp.ProtocolJson;
import org.weasis.dicom.codec.hp.ProtocolJson.Document;
import org.weasis.dicom.codec.hp.ProtocolNames;
import org.weasis.dicom.codec.hp.ProtocolScaffold;
import org.weasis.dicom.codec.hp.ProtocolVocabulary;
import org.weasis.dicom.codec.hp.ReasonProvenance;
import org.weasis.dicom.codec.hp.SeriesFeatureExtractor;
import org.weasis.dicom.codec.hp.SeriesFeatures;
import org.weasis.dicom.codec.hp.StudySeries;
import org.weasis.dicom.codec.hp.ValidationReport;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.StudyUid;
import org.weasis.dicom.explorer.main.DicomExplorer;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;
import picocli.CommandLine.ParentCommand;

/** Command namespace {@code hp}: the hanging protocols and their matching against a study. */
@Extension
@Command(
    name = "hp",
    description =
        "Hanging protocols: the protocols of every layer, the plan the engine computes for a "
            + "loaded study, its hanging on live viewers, the active hanging of a viewer, the "
            + "validation of the protocols over a folder of studies, and what it takes to write "
            + "one: the vocabulary, a draft, the check of a file and its import.",
    subcommands = {
      HpCommands.ListProtocols.class,
      HpCommands.Match.class,
      HpCommands.Apply.class,
      HpCommands.Open.class,
      HpCommands.Compare.class,
      HpCommands.Sets.class,
      HpCommands.Group.class,
      HpCommands.Explain.class,
      HpCommands.Correct.class,
      HpCommands.CorrectionLog.class,
      HpCommands.Show.class,
      HpCommands.Save.class,
      HpCommands.Delete.class,
      HpCommands.Features.class,
      HpCommands.Feature.class,
      HpCommands.Validate.class,
      HpCommands.Export.class,
      HpCommands.Import.class,
      HpCommands.Vocabulary.class,
      HpCommands.Draft.class,
      HpCommands.Edit.class
    })
@Since("5.0")
public class HpCommands implements CommandExtension {

  private Supplier<DicomModel> modelSupplier = HpCommands::findModel;
  private Supplier<List<Candidate>> candidateSupplier = HangingEngine::candidates;
  private java.util.function.Consumer<String> editorOpener = HpCommands::openEditor;
  private Supplier<List<DicomSeries>> selectionSupplier = HpCommands::explorerSelection;
  private Supplier<HangingPlanApplier> applier = HangingPlanApplier::new;
  private Supplier<ProtocolLint.Known> known = ProtocolLint.Known::ofInstance;

  @Override
  public List<Term> getTerms() {
    return List.of(Term.of("current", "the study being read, as opposed to a prior")); // NON-NLS
  }

  @Override
  public String getNamespace() {
    return "hp"; // NON-NLS
  }

  @Override
  public Object getCommandModel() {
    return this;
  }

  /** Replaces the lookups, for headless tests. */
  HpCommands with(
      Supplier<DicomModel> model,
      Supplier<List<Candidate>> candidates,
      Supplier<List<DicomSeries>> selection) {
    this.modelSupplier = Objects.requireNonNull(model);
    this.candidateSupplier = Objects.requireNonNull(candidates);
    this.selectionSupplier = Objects.requireNonNull(selection);
    return this;
  }

  /** Replaces the registries the ids of a protocol are checked against, for headless tests. */
  HpCommands withKnown(Supplier<ProtocolLint.Known> known) {
    this.known = Objects.requireNonNull(known);
    return this;
  }

  /** Replaces the applier, for headless tests. */
  HpCommands withApplier(Supplier<HangingPlanApplier> applier) {
    this.applier = Objects.requireNonNull(applier);
    return this;
  }

  /** Asks the event dispatch thread for the editor, on a protocol or on a new one (null). */
  private static void openEditor(String protocolId) {
    if (java.awt.GraphicsEnvironment.isHeadless()) {
      throw new IllegalStateException("The protocol editor needs a display");
    }
    javax.swing.SwingUtilities.invokeLater(
        () -> {
          if (protocolId == null) {
            ProtocolEditor.create(null);
          } else {
            ProtocolEditor.edit(null, protocolId);
          }
        });
  }

  /** For the tests: what opens the editor. */
  HpCommands withEditorOpener(java.util.function.Consumer<String> opener) {
    this.editorOpener = opener;
    return this;
  }

  static DicomModel findModel() {
    for (DataExplorerView view : GuiUtils.getUICore().getExplorerPlugins()) {
      if (view.getDataExplorerModel() instanceof DicomModel model) {
        return model;
      }
    }
    return null;
  }

  static List<DicomSeries> explorerSelection() {
    for (DataExplorerView view : GuiUtils.getUICore().getExplorerPlugins()) {
      if (view instanceof DicomExplorer explorer) {
        return List.copyOf(explorer.getSelectionList());
      }
    }
    return List.of();
  }

  DicomModel model() {
    DicomModel model = modelSupplier.get();
    if (model == null) {
      throw new IllegalStateException("No DICOM model available");
    }
    return model;
  }

  abstract static class Verb extends AbstractVerb {
    @ParentCommand HpCommands parent;
  }

  // ---------------------------------------------------------------------------------------------

  @Command(
      name = "list",
      description =
          "The protocols of every layer (built-in, site, user) with their level, whether they are "
              + "enabled, and the number of image sets and display sets they declare.")
  @Since("5.0")
  static class ListProtocols extends Verb {
    @Override
    protected void run() {
      List<Candidate> candidates = parent.candidateSupplier.get();
      if (isJson()) {
        JsonArrayBuilder array = JsonUtil.createArrayBuilder();
        candidates.forEach(c -> array.add(candidate(c)));
        print(JsonUtil.createObjectBuilder().add("protocols", array).build().toString()); // NON-NLS
        return;
      }
      if (candidates.isEmpty()) {
        print("No hanging protocol in any layer");
        return;
      }
      StringBuilder out = new StringBuilder();
      for (Candidate c : candidates) {
        JsonObject json = candidate(c).build();
        out.append(json.getString("protocol")) // NON-NLS
            .append(": ") // NON-NLS
            .append(json.getString("name", "-")) // NON-NLS
            .append(" [") // NON-NLS
            .append(json.getString("layer")) // NON-NLS
            .append(c.enabled() ? "" : ", disabled") // NON-NLS
            .append(c.automatic() ? "" : ", on request") // NON-NLS
            .append("] ") // NON-NLS
            .append(json.getInt("imageSets")) // NON-NLS
            .append(" image sets, ") // NON-NLS
            .append(json.getInt("displaySets")) // NON-NLS
            .append(" display sets\n"); // NON-NLS
      }
      print(out.toString().stripTrailing());
    }

    static JsonObjectBuilder candidate(Candidate c) {
      JsonObjectBuilder json =
          JsonUtil.createObjectBuilder().add("protocol", c.document().id()); // NON-NLS
      String name = c.document().protocol().getHangingProtocolName();
      if (name != null) {
        json.add("name", name); // NON-NLS
      }
      String level = c.document().protocol().getHangingProtocolLevel();
      if (level != null) {
        json.add("level", level); // NON-NLS
      }
      return json.add("layer", layer(c.origin())) // NON-NLS
          .add("enabled", c.enabled()) // NON-NLS
          .add("automatic", c.automatic()) // NON-NLS
          .add("imageSets", c.document().protocol().getImageSets().size()) // NON-NLS
          .add("displaySets", c.document().protocol().getDisplaySets().size()); // NON-NLS
    }
  }

  static String layer(Origin origin) {
    return origin == null
        ? "built-in"
        : origin.name().toLowerCase(Locale.ROOT).replace('_', '-'); // NON-NLS
  }

  // ---------------------------------------------------------------------------------------------

  @Command(
      name = "match",
      description =
          "The hanging plan of a loaded study: the protocols that apply, best first, and the plan "
              + "of the best one (or of --protocol): per reading step the layout to hang and, per "
              + "cell, the series chosen, how it matched, why, and the alternatives. The study is "
              + "--study, else the one of the series selected in the explorer, else the only "
              + "loaded one.")
  @Since("5.0")
  static class Match extends Verb {
    @Option(
        names = "--study",
        paramLabel = "<study-uid>",
        description = "Study Instance UID from 'dicom:list'.")
    StudyUid studyUid;

    @Option(
        names = "--protocol",
        paramLabel = "<protocol-id>",
        description = "Plans this protocol from 'list' even when another one scores better.")
    String protocolId;

    @Option(
        names = "--protocols",
        paramLabel = "<input-path>",
        description =
            "A JSON file of protocol entries matched instead of the layers, to try a draft.")
    InputPath protocols;

    @Override
    protected void run() {
      List<Candidate> candidates =
          protocols == null
              ? parent.candidateSupplier.get()
              : Validate.readProtocols(protocols.value());
      print(
          GuiExecutor.invokeAndRethrow(
              () ->
                  IdentityMask.callForCommand(
                      () -> {
                        DicomModel model = parent.model();
                        MediaSeriesGroup study = parent.resolveStudy(model, studyUid);
                        List<StudySeries> series = studySeries(model, study);
                        JsonObject result =
                            match(
                                candidates,
                                study,
                                series,
                                priorsOf(model, study, series),
                                protocolId);
                        return isJson() ? result.toString() : text(result);
                      })));
    }

    static JsonObject match(
        List<Candidate> candidates,
        MediaSeriesGroup study,
        List<StudySeries> series,
        List<PriorStudy> priors,
        String protocolId) {
      List<ProtocolScore> scores = HangingEngine.select(candidates, series, priors);
      JsonObjectBuilder json =
          JsonUtil.createObjectBuilder()
              .add("study", String.valueOf(study.getTagValue(study.getTagID()))) // NON-NLS
              .add("series", series.size()); // NON-NLS
      JsonArrayBuilder priorsJson = JsonUtil.createArrayBuilder();
      for (PriorStudy prior : priors) {
        JsonObjectBuilder p = JsonUtil.createObjectBuilder().add("rank", prior.rank()); // NON-NLS
        if (prior.uid() != null) {
          p.add("study", prior.uid()); // NON-NLS
        }
        String date = shownDate(prior.date());
        if (date != null) {
          p.add("date", date); // NON-NLS
        }
        priorsJson.add(p.add("series", prior.series().size())); // NON-NLS
      }
      json.add("priors", priorsJson); // NON-NLS
      JsonArrayBuilder ranking = JsonUtil.createArrayBuilder();
      for (ProtocolScore score : scores) {
        JsonObjectBuilder s =
            JsonUtil.createObjectBuilder()
                .add("protocol", score.document().id()) // NON-NLS
                .add("layer", layer(score.candidate().origin())) // NON-NLS
                .add("score", Math.round(score.score() * 1000) / 1000.0) // NON-NLS
                .add("automatic", score.candidate().automatic()); // NON-NLS
        String name = score.document().protocol().getHangingProtocolName();
        if (name != null) {
          s.add("name", name); // NON-NLS
        }
        JsonArrayBuilder reasons = JsonUtil.createArrayBuilder();
        score.reasons().forEach(reasons::add);
        ranking.add(s.add("reasons", reasons)); // NON-NLS
      }
      json.add("candidates", ranking); // NON-NLS
      planOf(candidates, scores, series, priors, protocolId)
          .ifPresent(p -> json.add("plan", p.toJson())); // NON-NLS
      return json.build();
    }

    static String text(JsonObject result) {
      StringBuilder out = new StringBuilder();
      out.append("study ")
          .append(result.getString("study")) // NON-NLS
          .append(": ")
          .append(result.getInt("series"))
          .append(" series\n"); // NON-NLS
      JsonArray candidates = result.getJsonArray("candidates"); // NON-NLS
      if (candidates.isEmpty()) {
        out.append("no protocol applies"); // NON-NLS
      }
      for (JsonObject c : candidates.getValuesAs(JsonObject.class)) {
        out.append(c.getString("protocol")) // NON-NLS
            .append(" [")
            .append(c.getString("layer"))
            .append("] ") // NON-NLS
            .append(c.getJsonNumber("score").doubleValue()) // NON-NLS
            .append(' ')
            .append(c.getJsonArray("reasons").getValuesAs(JsonValue::toString)) // NON-NLS
            .append('\n');
      }
      JsonObject plan = result.getJsonObject("plan"); // NON-NLS
      if (plan != null) {
        out.append("plan ").append(plan.getString("protocol", "-")).append('\n'); // NON-NLS
        for (JsonObject step :
            plan.getJsonArray("steps").getValuesAs(JsonObject.class)) { // NON-NLS
          out.append("  step ")
              .append(step.getInt("group")) // NON-NLS
              .append(" grid ")
              .append(step.getJsonObject("layout").getString("grid", "-")) // NON-NLS
              .append('\n');
          for (JsonObject cell :
              step.getJsonArray("cells").getValuesAs(JsonObject.class)) { // NON-NLS
            out.append("    cell ")
                .append(cell.getInt("cell")) // NON-NLS
                .append(' ')
                .append(cell.getString("label", "")) // NON-NLS
                .append(": ")
                .append(cell.getString("match")) // NON-NLS
                .append(' ')
                .append(cell.getString("series", "-")) // NON-NLS
                .append(' ')
                .append(cell.getJsonArray("reasons").getValuesAs(JsonValue::toString)) // NON-NLS
                .append('\n');
          }
        }
        for (JsonObject u :
            plan.getJsonArray("unresolved").getValuesAs(JsonObject.class)) { // NON-NLS
          out.append("  unresolved image set ")
              .append(u.getInt("imageSet")) // NON-NLS
              .append(": ")
              .append(u.getString("reason"))
              .append('\n'); // NON-NLS
        }
      }
      return out.toString().stripTrailing();
    }
  }

  /** The study asked for, else the one of the explorer selection, else the only loaded one. */
  MediaSeriesGroup resolveStudy(DicomModel model, StudyUid studyUid) {
    if (studyUid != null) {
      MediaSeriesGroup study = model.getStudyNode(studyUid.value());
      if (study == null) {
        throw CommandFailure.unknownHandle(
            "Unknown study UID: " + studyUid, "dicom:list"); // NON-NLS
      }
      return study;
    }
    for (DicomSeries selected : selectionSupplier.get()) {
      MediaSeriesGroup study = model.getParent(selected, DicomModel.study);
      if (study != null) {
        return study;
      }
    }
    List<MediaSeriesGroup> studies = ProtocolEditing.studies(model);
    if (studies.size() == 1) {
      return studies.getFirst();
    }
    throw new IllegalArgumentException(
        studies.isEmpty()
            ? "No study is loaded"
            : "Several studies are loaded: give --study <study-uid> from 'dicom:list'");
  }

  @SuppressWarnings("unchecked")
  static List<StudySeries> studySeries(DicomModel model, MediaSeriesGroup study) {
    List<MediaSeries<DicomImageElement>> series = new ArrayList<>();
    for (MediaSeriesGroup child : model.getChildren(study)) {
      // the image series, and the series a viewer of its own shows (waveform, report, audio,
      // video, document), which only a display set of that viewer type takes
      if (child instanceof MediaSeries<?> s
          && (StudySeries.viewerOf(s) != null
              || (s.size(null) > 0 && s.getMedia(0, null, null) instanceof DicomImageElement))) {
        series.add((MediaSeries<DicomImageElement>) s);
      }
    }
    return StudySeries.of(series, HpStudies.extractor());
  }

  /**
   * The priors of a study: the older loaded studies of its patient, most recent first, for the
   * time-based image sets.
   */
  static List<PriorStudy> priorsOf(
      DicomModel model, MediaSeriesGroup study, List<StudySeries> current) {
    MediaSeriesGroup patient = model.getParent(study, DicomModel.patient);
    if (patient == null) {
      return List.of();
    }
    List<List<StudySeries>> others = new ArrayList<>();
    for (MediaSeriesGroup other : model.getChildren(patient)) {
      if (other != study) {
        others.add(studySeries(model, other));
      }
    }
    return PriorStudy.of(current, others);
  }

  /**
   * The plan of the protocol asked for, planned even when it does not apply, else the plan of the
   * best candidate, empty when none applies.
   */
  static Optional<HangingPlan> planOf(
      List<Candidate> candidates,
      List<ProtocolScore> scores,
      List<StudySeries> series,
      List<PriorStudy> priors,
      String protocolId) {
    if (protocolId == null) {
      // what opening the study hangs; when every protocol waits to be asked for, the best one
      return HangingEngine.automatic(scores)
          .or(() -> scores.stream().findFirst())
          .map(s -> HangingEngine.plan(s, series, priors));
    }
    Candidate wanted = candidateOf(candidates, protocolId);
    return scores.stream()
        .filter(s -> s.candidate() == wanted)
        .findFirst()
        .map(s -> HangingEngine.plan(s, series, priors))
        .or(() -> Optional.of(HangingEngine.plan(wanted.document(), series, priors)));
  }

  /** The protocol of that id, from 'hp:list'. */
  static Candidate candidateOf(List<Candidate> candidates, String protocolId) {
    return candidates.stream()
        .filter(c -> protocolId.equals(c.document().id()))
        .findFirst()
        .orElseThrow(
            () ->
                CommandFailure.unknownHandle(
                    "Unknown protocol id: " + protocolId, "hp:list")); // NON-NLS
  }

  // ---------------------------------------------------------------------------------------------

  @Command(
      name = "apply",
      description =
          "Hangs a protocol on a loaded study: computes its plan as 'match' does and opens the "
              + "viewers of one reading step, the 2D cells in one viewer and each MPR or 3D cell "
              + "in its own. A 2D viewer of the same patient is re-hung unless --new-tab. Returns "
              + "the cells with the view ids they went to, so 'view2d:' verbs can address them. "
              + "An MPR or 3D cell whose volume needs a rectification asks the user in a dialog "
              + "and the command waits for the answer: run it with -y to accept.")
  @Since("5.0")
  static class Apply extends Verb {
    @Option(
        names = "--study",
        paramLabel = "<study-uid>",
        description = "Study Instance UID from 'dicom:list'.")
    StudyUid studyUid;

    @Option(
        names = "--protocol",
        paramLabel = "<protocol-id>",
        description = "Hangs this protocol from 'list' even when another one scores better.")
    String protocolId;

    @Option(
        names = "--protocols",
        paramLabel = "<input-path>",
        description = "A JSON file of protocol entries used instead of the layers, to try a draft.")
    InputPath protocols;

    @Option(
        names = "--step",
        paramLabel = "<step>",
        description = "The reading step to hang, from 1 (default: the first).")
    Integer step;

    @Option(
        names = "--new-tab",
        description = "Opens new viewers instead of re-hanging the one of the same patient.")
    boolean newTab;

    @Option(
        names = "--screen",
        paramLabel = "<screen-role>",
        description =
            "Opens the viewers of the step in a viewer window on the screen of this role "
                + "(${COMPLETION-CANDIDATES}, see 'workspace:screens').")
    ScreenRole screen;

    @Override
    protected void run() {
      if (screen != null && newTab) {
        throw new IllegalArgumentException("--screen opens new viewers; drop --new-tab");
      }
      List<Candidate> candidates =
          protocols == null
              ? parent.candidateSupplier.get()
              : Validate.readProtocols(protocols.value());
      int index = step == null ? 0 : step - 1;
      if (index < 0) {
        throw new IllegalArgumentException("--step counts from 1");
      }
      HangingPlanApplier.Applied applied =
          hang(parent, candidates, studyUid, null, protocolId, index, placement());
      print(isJson() ? applied.toJson().toString() : applied.text());
    }

    private ViewerPlacement placement() {
      if (screen != null) {
        return ViewerPlacement.external(ExternalDisplay.onRole(screen));
      }
      return newTab ? ViewerPlacement.newTab() : ViewerPlacement.reuseViewer();
    }
  }

  /**
   * Plans and hangs a loaded study on the event thread: the priors are the older loaded studies of
   * the patient, or only those of {@code priorUids} when given.
   */
  static HangingPlanApplier.Applied hang(
      HpCommands parent,
      List<Candidate> candidates,
      StudyUid studyUid,
      Set<String> priorUids,
      String protocolId,
      int index,
      ViewerPlacement placement) {
    Planned planned = plan(parent, candidates, studyUid, priorUids, protocolId);
    // The previous display is one rollback away
    CheckpointService.global()
        .checkpoint(
            "before hp:apply " + planned.plan().protocolId(), // NON-NLS
            CommandContext.current().origin());
    // The derivations compute pixels: done here, off the event thread, before the hanging
    HangingPlan prepared = HangingPlanApplier.prepare(planned.plan(), index);
    // With -y a volume that asks to be rectified is, instead of waiting on a dialog
    PromptPolicy policy =
        CommandContext.current().assumeYes() ? PromptPolicy.ACCEPT : PromptPolicy.ASK;
    HangingPlanApplier.Applied applied =
        GuiExecutor.invokeAndRethrow(
            () ->
                IdentityMask.callForCommand(
                    () ->
                        parent
                            .applier
                            .get()
                            .withPromptPolicy(policy)
                            .apply(prepared, index, planned.context(), placement, null)));
    // with the priors of the archive asked for in the settings, as at an opening
    PriorLookup.afterHanging(planned.context(), planned.plan());
    return applied;
  }

  private static Planned plan(
      HpCommands parent,
      List<Candidate> candidates,
      StudyUid studyUid,
      Set<String> priorUids,
      String protocolId) {
    return GuiExecutor.invokeAndRethrow(
        () ->
            IdentityMask.callForCommand(
                () -> {
                  DicomModel model = parent.model();
                  MediaSeriesGroup study = parent.resolveStudy(model, studyUid);
                  List<StudySeries> series = studySeries(model, study);
                  List<PriorStudy> priors = priorsOf(model, study, series);
                  if (priorUids != null) {
                    List<PriorStudy> kept =
                        priors.stream().filter(p -> priorUids.contains(p.uid())).toList();
                    if (kept.size() != priorUids.size()) {
                      Set<String> missing = new LinkedHashSet<>(priorUids);
                      kept.forEach(p -> missing.remove(p.uid()));
                      throw CommandFailure.unknownHandle(
                          "Not a loaded prior study of this patient: " + missing,
                          "dicom:list"); // NON-NLS
                    }
                    priors = kept;
                  }
                  List<ProtocolScore> scores = HangingEngine.select(candidates, series, priors);
                  HangingPlan plan =
                      planOf(candidates, scores, series, priors, protocolId)
                          .orElseThrow(
                              () ->
                                  new IllegalArgumentException(
                                      "No protocol applies to this study; give --protocol"));
                  if (plan.steps().isEmpty()) {
                    throw new IllegalArgumentException(
                        "The protocol "
                            + plan.protocolId()
                            + " shows none of the series of this study");
                  }
                  MediaSeriesGroup patient = model.getParent(study, DicomModel.patient);
                  HangingPlanApplier.Context context =
                      new HangingPlanApplier.Context(model, patient, study, candidates, scores);
                  return new Planned(plan, context);
                }));
  }

  /** A plan and its context, between the planning on the event thread and the hanging. */
  private record Planned(HangingPlan plan, HangingPlanApplier.Context context) {}

  @Command(
      name = "open",
      description =
          "Opens a study hung by a protocol, the reading workflow in one call: the best protocol "
              + "(or --protocol) is matched on the study with its priors, the older loaded studies "
              + "of the patient, or only the ones --prior names, and its first step is hung. The "
              + "study and its priors must be loaded ('dicom:get' first); the selective download "
              + "of the hung series is not there yet.")
  @Since("5.0")
  static class Open extends Verb {
    @Option(
        names = "--study",
        paramLabel = "<study-uid>",
        description = "Study Instance UID from 'dicom:list'.")
    StudyUid studyUid;

    @Option(
        names = "--protocol",
        paramLabel = "<protocol-id>",
        description = "Hangs this protocol from 'list' even when another one scores better.")
    String protocolId;

    @Option(
        names = "--prior",
        paramLabel = "<study-uid>",
        description = "A prior study to compare with; repeatable. Default: every loaded prior.")
    List<StudyUid> priors;

    @Option(
        names = "--new-tab",
        description = "Opens new viewers instead of re-hanging the one of the same patient.")
    boolean newTab;

    @Override
    protected void run() {
      Set<String> priorUids =
          priors == null
              ? null
              : priors.stream()
                  .map(StudyUid::value)
                  .collect(Collectors.toCollection(LinkedHashSet::new));
      HangingPlanApplier.Applied applied =
          hang(
              parent,
              parent.candidateSupplier.get(),
              studyUid,
              priorUids,
              protocolId,
              0,
              newTab ? ViewerPlacement.newTab() : ViewerPlacement.reuseViewer());
      print(isJson() ? applied.toJson().toString() : applied.text());
    }
  }

  @Command(
      name = "compare",
      description =
          "Hangs a study against the priors you name: the protocol (the best comparison one, or "
              + "--protocol) is matched on --current with --prior as its only priors, and its first "
              + "step is hung. Every study must be loaded.")
  @Since("5.0")
  static class Compare extends Verb {
    @Option(
        names = "--current",
        required = true,
        paramLabel = "<study-uid>",
        description = "The current study, from 'dicom:list'.")
    StudyUid current;

    @Option(
        names = "--prior",
        required = true,
        paramLabel = "<study-uid>",
        description = "A prior study of the same patient; repeatable.")
    List<StudyUid> priors;

    @Option(
        names = "--protocol",
        paramLabel = "<protocol-id>",
        description = "Hangs this protocol from 'list' even when another one scores better.")
    String protocolId;

    @Override
    protected void run() {
      Set<String> priorUids =
          priors.stream().map(StudyUid::value).collect(Collectors.toCollection(LinkedHashSet::new));
      if (priorUids.contains(current.value())) {
        throw invalid("--prior must differ from --current");
      }
      HangingPlanApplier.Applied applied =
          hang(
              parent,
              parent.candidateSupplier.get(),
              current,
              priorUids,
              protocolId,
              0,
              ViewerPlacement.reuseViewer());
      print(isJson() ? applied.toJson().toString() : applied.text());
    }
  }

  /** The hanging of the viewer asked for, else of the selected viewer. */
  static HangingPlanApplier.Applied activeHanging(ViewId viewId) {
    ViewerPlugin<?> viewer = viewId == null ? null : findViewer(viewId);
    return ActiveHanging.of(viewer)
        .orElseThrow(
            () ->
                new IllegalStateException(
                    viewId == null
                        ? "The selected viewer was not hung by a protocol"
                        : "The viewer " + viewId + " was not hung by a protocol"));
  }

  /** Selects the hanging to act on: a viewer from 'workspace:list' or the selected one. */
  static class HangingOptions {
    @Option(
        names = "--view",
        paramLabel = "<view-id>",
        description = "View id from 'workspace:list' (default: the selected view).")
    ViewId viewId;
  }

  // ---------------------------------------------------------------------------------------------

  @Command(
      name = "sets",
      description =
          "The hanging a viewer is part of: the protocol, the reading step shown of how many, "
              + "the display sets with their view ids, the candidates of the study.")
  @Since("5.0")
  static class Sets extends Verb {
    @Mixin HangingOptions target;

    @Override
    protected void run() {
      JsonObject result =
          GuiExecutor.invokeAndRethrow(
              () -> {
                HangingPlanApplier.Applied applied = activeHanging(target.viewId);
                JsonObjectBuilder json = JsonUtil.createObjectBuilder(applied.toJson());
                JsonArrayBuilder candidates = JsonUtil.createArrayBuilder();
                for (ProtocolScore score : ActiveHanging.candidates(applied)) {
                  JsonObjectBuilder c =
                      JsonUtil.createObjectBuilder()
                          .add("protocol", score.document().id()) // NON-NLS
                          .add("score", Math.round(score.score() * 1000) / 1000.0); // NON-NLS
                  String name = score.document().protocol().getHangingProtocolName();
                  if (name != null) {
                    c.add("name", name); // NON-NLS
                  }
                  candidates.add(c);
                }
                return json.add("candidates", candidates).build(); // NON-NLS
              });
      print(isJson() ? result.toString() : text(result));
    }

    static String text(JsonObject json) {
      StringBuilder out = new StringBuilder();
      out.append(json.getString("protocol", "-")) // NON-NLS
          .append(" step ") // NON-NLS
          .append(json.getInt("step")) // NON-NLS
          .append(" of ") // NON-NLS
          .append(json.getInt("steps")) // NON-NLS
          .append('\n');
      for (JsonObject d : json.getJsonArray("displaySets").getValuesAs(JsonObject.class)) {
        out.append("  cell ") // NON-NLS
            .append(d.getInt("index")) // NON-NLS
            .append(' ')
            .append(d.getString("label", "")) // NON-NLS
            .append(": ")
            .append(d.getString("match")) // NON-NLS
            .append(' ')
            .append(d.getString("series", "-")) // NON-NLS
            .append(d.containsKey("viewId") ? " in " + d.getString("viewId") : "") // NON-NLS
            .append('\n');
      }
      for (JsonObject c : json.getJsonArray("candidates").getValuesAs(JsonObject.class)) {
        out.append("  candidate ") // NON-NLS
            .append(c.getString("protocol")) // NON-NLS
            .append(' ')
            .append(c.getJsonNumber("score").doubleValue()) // NON-NLS
            .append('\n');
      }
      return out.toString().stripTrailing();
    }
  }

  // ---------------------------------------------------------------------------------------------

  @Command(
      name = "group",
      description =
          "Shows another reading step (presentation group) of the active hanging, or hangs "
              + "another candidate protocol, on the same viewers.")
  @Since("5.0")
  static class Group extends Verb {
    @Mixin HangingOptions target;

    @Option(names = "--next", description = "The next step, the first one again after the last.")
    boolean next;

    @Option(names = "--previous", description = "The previous step.")
    boolean previous;

    @Option(names = "--step", paramLabel = "<step>", description = "The step to show, from 1.")
    Integer index;

    /** The step is {@code --step} in every verb; this verb called it {@code --index}. */
    @Option(names = "--index", hidden = true, paramLabel = "<step>")
    @Renamed("--step")
    void setLegacyIndex(Integer value) {
      this.index = value;
    }

    @Option(
        names = "--protocol",
        paramLabel = "<protocol-id>",
        description = "Hangs this candidate of the study instead, from its first step.")
    String protocolId;

    @Override
    protected void run() {
      int asked = (next ? 1 : 0) + (previous ? 1 : 0) + (index != null ? 1 : 0);
      asked += protocolId != null ? 1 : 0;
      if (asked != 1) {
        throw new IllegalArgumentException(
            "Give one of --next, --previous, --step <step> or --protocol <protocol-id>");
      }
      HangingPlanApplier.Applied current =
          GuiExecutor.invokeAndRethrow(() -> activeHanging(target.viewId));
      // The derivations compute pixels: done here, off the event thread, before the hanging
      ActiveHanging.Ready ready = ready(current);
      // With -y a volume that asks to be rectified is, instead of waiting on a dialog
      PromptPolicy policy =
          CommandContext.current().assumeYes() ? PromptPolicy.ACCEPT : PromptPolicy.ASK;
      HangingPlanApplier.Applied applied = GuiExecutor.invokeAndRethrow(() -> ready.hang(policy));
      print(isJson() ? applied.toJson().toString() : applied.text());
    }

    private ActiveHanging.Ready ready(HangingPlanApplier.Applied current) {
      if (protocolId != null) {
        return ActiveHanging.protocol(current, protocolId);
      }
      if (next) {
        return ActiveHanging.next(current);
      }
      if (previous) {
        return ActiveHanging.previous(current);
      }
      if (index < 1 || index > current.plan().steps().size()) {
        throw new IllegalArgumentException(
            "The plan has " + current.plan().steps().size() + " steps, no step " + index);
      }
      return ActiveHanging.step(current, index - 1);
    }
  }

  // ---------------------------------------------------------------------------------------------

  @Command(
      name = "explain",
      description =
          "Why the cells of the active hanging show what they show: per cell the rules that "
              + "selected the series, its score and the alternatives; the why of a hanging.")
  @Since("5.0")
  static class Explain extends Verb implements Returns {
    @Mixin HangingOptions target;

    @Option(names = "--cell", paramLabel = "<cell>", description = "Only this cell, from 1.")
    Integer cell;

    @Override
    protected void run() {
      JsonObject result =
          GuiExecutor.invokeAndRethrow(
              () -> {
                HangingPlanApplier.Applied applied = activeHanging(target.viewId);
                JsonObjectBuilder json = JsonUtil.createObjectBuilder();
                if (applied.plan().protocolId() != null) {
                  json.add("protocol", applied.plan().protocolId()); // NON-NLS
                }
                JsonArrayBuilder reasons = JsonUtil.createArrayBuilder();
                applied.plan().reasons().forEach(reasons::add);
                json.add("reasons", reasons).add("step", applied.step() + 1); // NON-NLS
                JsonArrayBuilder cells = JsonUtil.createArrayBuilder();
                JsonObject step =
                    applied.plan().toJson().getJsonArray("steps").getJsonObject(applied.step());
                for (JsonObject c : step.getJsonArray("cells").getValuesAs(JsonObject.class)) {
                  if (cell == null || c.getInt("cell") == cell) { // NON-NLS
                    // the evidence: each rule with the value it tested and where that value came
                    // from
                    SeriesFeatures features =
                        ActiveHanging.featuresOf(applied, c.getString("series", null)).orElse(null);
                    List<String> rules =
                        c.getJsonArray("reasons").getValuesAs(JsonString.class).stream()
                            .map(JsonString::getString)
                            .toList();
                    cells.add(
                        JsonUtil.createObjectBuilder(c)
                            .add(
                                "evidence", ReasonProvenance.evidence(rules, features))); // NON-NLS
                  }
                }
                return json.add("cells", cells).build(); // NON-NLS
              });
      if (cell != null && result.getJsonArray("cells").isEmpty()) { // NON-NLS
        throw new IllegalArgumentException("No cell " + cell + " in this step");
      }
      print(isJson() ? result.toString() : text(result));
    }

    static String text(JsonObject json) {
      StringBuilder out = new StringBuilder();
      out.append(json.getString("protocol", "-")) // NON-NLS
          .append(' ')
          .append(json.getJsonArray("reasons").getValuesAs(JsonValue::toString)) // NON-NLS
          .append('\n');
      for (JsonObject c : json.getJsonArray("cells").getValuesAs(JsonObject.class)) {
        out.append("  cell ") // NON-NLS
            .append(c.getInt("cell")) // NON-NLS
            .append(' ')
            .append(c.getString("label", "")) // NON-NLS
            .append(": ")
            .append(c.getString("match")) // NON-NLS
            .append(' ')
            .append(c.getString("series", "-")) // NON-NLS
            .append(' ')
            .append(c.getJsonArray("reasons").getValuesAs(JsonValue::toString)) // NON-NLS
            .append('\n');
        for (JsonObject a : c.getJsonArray("alternatives").getValuesAs(JsonObject.class)) {
          out.append("    alternative ") // NON-NLS
              .append(a.getString("series")) // NON-NLS
              .append(' ')
              .append(a.getJsonNumber("score").doubleValue()) // NON-NLS
              .append(' ')
              .append(a.getString("description", "")) // NON-NLS
              .append('\n');
        }
      }
      return out.toString().stripTrailing();
    }

    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field("protocol", String.class, "the protocol that hung the viewer") // NON-NLS
          .field("step", int.class, "its step, 1-based") // NON-NLS
          .field("reasons", "array", "why the protocol was chosen, one line each") // NON-NLS
          .field(
              "cells",
              "array",
              "per cell: the series, the rules that selected it and the 'evidence' of each rule "
                  + "(feature, value, provenance), the alternatives")
          .build();
    }
  }

  /**
   * The date of a study as the caller may read it: shifted or left out as the identity policy says
   * for Study Date and Study Time, like the dates {@code dicom:list} gives.
   */
  static String shownDate(java.time.LocalDateTime date) {
    if (date == null) {
      return null;
    }
    if (IdentityMask.active().isEmpty()) {
      return date.toString();
    }
    if (!(IdentityMask.maskValue(TagD.get(Tag.StudyDate), date.toLocalDate())
        instanceof java.time.LocalDate day)) {
      return null;
    }
    return IdentityMask.maskValue(TagD.get(Tag.StudyTime), date.toLocalTime())
            instanceof java.time.LocalTime time
        ? day.atTime(time).toString()
        : day.toString();
  }

  // ---------------------------------------------------------------------------------------------

  @Command(
      name = "correct",
      description =
          "Puts another series of the study in a cell of the active hanging: the cell is re-hung "
              + "with it, the correction is recorded with the rule that would have produced the "
              + "choice, and --apply writes that rule into the protocol when it is a user one.")
  @Since("5.0")
  static class Correct extends Verb {
    @Mixin HangingOptions target;

    @Option(
        names = "--cell",
        required = true,
        paramLabel = "<cell>",
        description = "The cell to correct, from 1.")
    Integer cell;

    @Option(
        names = "--series",
        required = true,
        paramLabel = "<series-uid>",
        description = "Series Instance UID of the study, from 'dicom:list' or 'explain'.")
    String seriesUid;

    @Option(
        names = "--apply",
        description = "Writes the proposed rule into the protocol (user protocols only).")
    boolean apply;

    @Override
    protected void run() {
      if (cell < 1) {
        throw new IllegalArgumentException("--cell counts from 1");
      }
      JsonObject result =
          GuiExecutor.invokeAndRethrow(
              () -> {
                HangingPlanApplier.Applied current = activeHanging(target.viewId);
                ActiveHanging.Corrected corrected =
                    ActiveHanging.correct(current, cell - 1, seriesUid);
                boolean applied = apply && ActiveHanging.applyProposal(corrected.correction());
                JsonObjectBuilder json =
                    JsonUtil.createObjectBuilder(corrected.correction().toJson())
                        .add("userProtocol", corrected.userProtocol()) // NON-NLS
                        .add("applied", applied); // NON-NLS
                JsonArrayBuilder rule = JsonUtil.createArrayBuilder();
                corrected.correction().proposal().forEach(s -> rule.add(s.describe()));
                return json.add("proposalText", rule).build(); // NON-NLS
              });
      print(isJson() ? result.toString() : text(result));
    }

    static String text(JsonObject json) {
      StringBuilder out = new StringBuilder();
      out.append("cell ") // NON-NLS
          .append(json.getInt("cell")) // NON-NLS
          .append(" now shows ") // NON-NLS
          .append(json.getString("chosen")) // NON-NLS
          .append(json.containsKey("expected") ? " instead of " + json.getString("expected") : "")
          .append('\n')
          .append("proposed rule for image set ") // NON-NLS
          .append(json.getInt("imageSet")) // NON-NLS
          .append(": ")
          .append(json.getJsonArray("proposalText").getValuesAs(JsonValue::toString)) // NON-NLS
          .append('\n')
          .append(
              json.getBoolean("applied")
                  ? "applied to the protocol" // NON-NLS
                  : json.getBoolean("userProtocol")
                      ? "not applied (use --apply)" // NON-NLS
                      : "not applicable: not a user protocol"); // NON-NLS
      return out.toString();
    }
  }

  // ---------------------------------------------------------------------------------------------

  @Command(
      name = "corrections",
      description =
          "The correction log: what users put in the cells instead of what the protocols chose, "
              + "with the rule each correction proposes; --stats gives the anonymous counts per "
              + "protocol, cell, display set and proposed rule (no study or series), the figures "
              + "an administrator or the Viewer Hub collects to see which rules fail most.")
  @Since("5.0")
  static class CorrectionLog extends Verb {
    @Option(
        names = "--protocol",
        paramLabel = "<protocol-id>",
        description = "Only the corrections of this protocol.")
    String protocolId;

    @Option(names = "--stats", description = "The anonymous statistics instead of the log.")
    boolean stats;

    @Override
    protected void run() {
      List<Corrections.Correction> list =
          protocolId == null ? Corrections.all() : Corrections.of(protocolId);
      if (stats) {
        print(Corrections.statistics(list).toString());
        return;
      }
      JsonArrayBuilder array = JsonUtil.createArrayBuilder();
      list.forEach(c -> array.add(c.toJson()));
      JsonObject result =
          JsonUtil.createObjectBuilder().add("corrections", array).build(); // NON-NLS
      if (isJson()) {
        print(result.toString());
        return;
      }
      StringBuilder out = new StringBuilder();
      for (Corrections.Correction c : list) {
        out.append(c.id())
            .append(' ')
            .append(c.protocol())
            .append(" cell ") // NON-NLS
            .append(c.cell())
            .append(": ")
            .append(c.chosen())
            .append(c.expected() == null ? "" : " instead of " + c.expected()) // NON-NLS
            .append('\n');
      }
      print(list.isEmpty() ? "No correction recorded" : out.toString().stripTrailing());
    }
  }

  // ---------------------------------------------------------------------------------------------

  @Command(
      name = "show",
      description =
          "A protocol of the layers as its JSON entry: the DICOM part by keyword and the Weasis "
              + "extensions (feature selectors, viewer types, display by reference).")
  @Since("5.0")
  static class Show extends Verb {
    @Option(
        names = "--id",
        required = true,
        paramLabel = "<protocol-id>",
        description = "Protocol id from 'list'.")
    String protocolId;

    @Override
    protected void run() {
      Candidate candidate = candidateOf(parent.candidateSupplier.get(), protocolId);
      print(
          ProtocolJson.toJson(
                  candidate.document().id(),
                  candidate.document().protocol(),
                  candidate.document().weasis())
              .toString());
    }
  }

  // ---------------------------------------------------------------------------------------------

  @Command(
      name = "save",
      description =
          "Save as protocol: derives a user protocol from the display of a 2D viewer, per cell "
              + "the smallest set of feature selectors that singles its series out among the "
              + "study and the presentation of the cell (preset, color map, inversion, sort, "
              + "tiling, synchronization), and stores it in the user layer; --dry-run only "
              + "returns the rules and which loaded studies the protocol would apply to.")
  @Since("5.0")
  static class Save extends Verb {
    @Mixin HangingOptions target;

    @Option(
        names = "--name",
        required = true,
        paramLabel = "<text>",
        description = "The protocol name; the id is derived from it unless --id.")
    String name;

    @Option(names = "--id", paramLabel = "<protocol-id>", description = "The entry id.")
    String protocolId;

    @Option(
        names = "--dry-run",
        description = "Derives and reports without storing; matches the loaded studies.")
    boolean dryRun;

    @Override
    protected void run() {
      if (name.isBlank()) {
        throw invalid("--name must not be blank");
      }
      // an id the caller gives replaces the protocol that has it; a derived one never replaces a
      // protocol of another name
      String id = protocolId == null ? ProtocolEditing.idForName(name) : protocolId;
      JsonObject result =
          GuiExecutor.invokeAndRethrow(
              () ->
                  IdentityMask.callForCommand(
                      () -> {
                        DicomModel model = parent.model();
                        ImageViewerPlugin<?> viewer = viewerOf(target.viewId);
                        HangingLayout layout = viewer.captureShownLayout();
                        MediaSeriesGroup study = studyOf(model, layout);
                        List<StudySeries> series = studySeries(model, study);
                        ProtocolDeriver.Derivation derivation =
                            ActiveHanging.withUiProfile(
                                ProtocolDeriver.derive(id, name, "SINGLE_USER", layout, series));
                        JsonObject entry = ProtocolJson.toJson(derivation.document());
                        JsonObjectBuilder json =
                            JsonUtil.createObjectBuilder().add("protocol", id).add("name", name);
                        JsonArrayBuilder cells = JsonUtil.createArrayBuilder();
                        for (ProtocolDeriver.CellRule rule : derivation.rules()) {
                          JsonArrayBuilder selectors = JsonUtil.createArrayBuilder();
                          rule.selectors().forEach(s -> selectors.add(s.describe()));
                          JsonArrayBuilder matching = JsonUtil.createArrayBuilder();
                          rule.matching().forEach(matching::add);
                          cells.add(
                              JsonUtil.createObjectBuilder()
                                  .add("cell", rule.cell() + 1) // NON-NLS
                                  .add("series", rule.series()) // NON-NLS
                                  .add("label", ProtocolNames.englishLabel(rule.label())) // NON-NLS
                                  .add("unique", rule.unique()) // NON-NLS
                                  .add("selectors", selectors) // NON-NLS
                                  .add("matching", matching)); // NON-NLS
                        }
                        json.add("cells", cells); // NON-NLS
                        Candidate candidate =
                            new Candidate(derivation.document(), Origin.USER, true);
                        json.add("dryRun", dryRun(model, candidate).toJson()); // NON-NLS
                        if (!dryRun) {
                          try {
                            ProtocolEntries.store(entry);
                          } catch (IOException e) {
                            throw new IllegalStateException(
                                "Cannot store the protocol: " + e.getMessage(), e);
                          }
                        }
                        return json.add("saved", !dryRun).add("entry", entry).build(); // NON-NLS
                      }));
      print(isJson() ? result.toString() : text(result));
    }

    /** The protocol matched against every loaded study. */
    static ValidationReport dryRun(DicomModel model, Candidate candidate) {
      List<ValidationReport.Input> inputs = new ArrayList<>();
      for (MediaSeriesGroup patient : model.getChildren(MediaSeriesGroupNode.rootNode)) {
        for (MediaSeriesGroup study : model.getChildren(patient)) {
          String description =
              TagD.getTagValue(study, Tag.StudyDescription, String.class); // NON-NLS
          inputs.add(
              new ValidationReport.Input(
                  uidOf(study),
                  description == null ? uidOf(study) : description,
                  studySeries(model, study)));
        }
      }
      return ValidationReport.run(List.of(candidate), inputs);
    }

    static String text(JsonObject json) {
      StringBuilder out = new StringBuilder();
      out.append(json.getBoolean("saved") ? "saved " : "derived ") // NON-NLS
          .append(json.getString("protocol")) // NON-NLS
          .append('\n');
      for (JsonObject c : json.getJsonArray("cells").getValuesAs(JsonObject.class)) {
        out.append("  cell ") // NON-NLS
            .append(c.getInt("cell")) // NON-NLS
            .append(' ')
            .append(c.getString("label")) // NON-NLS
            .append(c.getBoolean("unique") ? "" : " (not unique)") // NON-NLS
            .append(": ")
            .append(c.getJsonArray("selectors").getValuesAs(JsonValue::toString)) // NON-NLS
            .append('\n');
      }
      JsonObject dry = json.getJsonObject("dryRun"); // NON-NLS
      for (JsonObject s : dry.getJsonArray("studies").getValuesAs(JsonObject.class)) {
        out.append("  ")
            .append(s.getString("description", s.getString("study"))) // NON-NLS
            .append(": ")
            .append(s.containsKey("protocol") ? "applies" : "does not apply") // NON-NLS
            .append('\n');
      }
      return out.toString().stripTrailing();
    }
  }

  private static ViewerPlugin<?> findViewer(ViewId viewId) {
    return GuiUtils.getUICore()
        .getWorkspaceManager()
        .findView(viewId.value())
        .filter(ViewerPlugin.class::isInstance)
        .map(v -> (ViewerPlugin<?>) v)
        .orElseThrow(
            () ->
                CommandFailure.unknownHandle(
                    "Unknown viewer id: " + viewId, "workspace:list")); // NON-NLS
  }

  /** The 2D viewer asked for, else the selected one. */
  static ImageViewerPlugin<?> viewerOf(ViewId viewId) {
    ViewerPlugin<?> viewer =
        viewId != null
            ? findViewer(viewId)
            : GuiUtils.getUICore()
                .getSelectedPlugin()
                .orElseThrow(() -> new IllegalStateException("No viewer is selected"));
    if (!(viewer instanceof ImageViewerPlugin<?> image) || !image.supportsViewportPanes()) {
      throw new IllegalArgumentException("The viewer is not a 2D viewer");
    }
    return image;
  }

  /** The study of the first series a layout shows. */
  static MediaSeriesGroup studyOf(DicomModel model, HangingLayout layout) {
    return HpStudies.studyOf(model, layout)
        .orElseThrow(
            () -> new IllegalStateException("The viewer shows no series of a loaded study"));
  }

  // ---------------------------------------------------------------------------------------------

  @Command(
      name = "delete",
      description =
          "Deletes a protocol of the user layer, one saved with 'save'; a built-in or site "
              + "protocol cannot be deleted, only disabled.")
  @Since("5.0")
  static class Delete extends Verb {
    @Option(
        names = "--id",
        required = true,
        paramLabel = "<protocol-id>",
        description = "Protocol id from 'list'.")
    String protocolId;

    @Override
    protected void run() {
      boolean removed;
      try {
        removed = HangingProtocolDocuments.protocols().remove(protocolId);
      } catch (IOException e) {
        throw new IllegalStateException("Cannot store the protocols: " + e.getMessage(), e);
      }
      if (!removed) {
        throw CommandFailure.unknownHandle(
            "No user protocol with id " + protocolId, "hp:list"); // NON-NLS
      }
      print(
          JsonUtil.createObjectBuilder()
              .add("protocol", protocolId) // NON-NLS
              .add("deleted", true) // NON-NLS
              .build()
              .toString());
    }
  }

  // ---------------------------------------------------------------------------------------------

  @Command(
      name = "features",
      description =
          "The series features the matching works on (modality, role, orientation, anatomy, "
              + "laterality, view, contrast, MR weighting, CT kernel and family, thickness, "
              + "spacing, temporal, images of interest...), per series of a loaded study or of a "
              + "folder of studies: what a selector can test, and why a series matched or not.")
  @Since("5.0")
  static class Features extends Verb implements Returns {
    @Option(
        names = "--study",
        paramLabel = "<study-uid>",
        description = "Study Instance UID from 'dicom:list'.")
    StudyUid studyUid;

    @Option(
        names = "--corpus",
        paramLabel = "<input-path>",
        description = "A folder of DICOM studies read without a viewer, walked recursively.")
    InputPath corpus;

    @Override
    protected void run() {
      JsonArray studies;
      if (corpus != null) {
        Path root = corpus.value();
        if (!Files.isDirectory(root)) {
          throw new IllegalArgumentException("Not a folder: " + root);
        }
        studies = corpusFeatures(root);
      } else {
        studies =
            GuiExecutor.invokeAndRethrow(
                () ->
                    IdentityMask.callForCommand(
                        () -> {
                          DicomModel model = parent.model();
                          MediaSeriesGroup study = parent.resolveStudy(model, studyUid);
                          return JsonUtil.createArrayBuilder()
                              .add(
                                  study(
                                      uidOf(study),
                                      String.valueOf(
                                          study.getTagValue(
                                              TagD.get(Tag.StudyDescription))), // NON-NLS
                                      studySeries(model, study)))
                              .build();
                        }));
      }
      JsonObject result = JsonUtil.createObjectBuilder().add("studies", studies).build(); // NON-NLS
      print(isJson() ? result.toString() : text(result));
    }

    static JsonArray corpusFeatures(Path root) {
      List<CorpusStudies.Study> studies = readCorpus(root);
      SeriesFeatureExtractor extractor = HpStudies.extractor();
      JsonArrayBuilder array = JsonUtil.createArrayBuilder();
      try {
        for (CorpusStudies.Study study : studies) {
          array.add(
              study(study.uid(), study.describe(), StudySeries.of(study.series(), extractor)));
        }
      } finally {
        studies.forEach(CorpusStudies.Study::close);
      }
      return array.build();
    }

    static JsonObjectBuilder study(String uid, String description, List<StudySeries> series) {
      JsonObjectBuilder json = JsonUtil.createObjectBuilder().add("study", uid); // NON-NLS
      if (description != null && !"null".equals(description)) { // NON-NLS
        json.add("description", description); // NON-NLS
      }
      JsonArrayBuilder list = JsonUtil.createArrayBuilder();
      for (StudySeries s : series) {
        JsonObjectBuilder entry = JsonUtil.createObjectBuilder().add("series", s.uid()); // NON-NLS
        String seriesDescription =
            TagD.getTagValue(s.series(), Tag.SeriesDescription, String.class);
        if (seriesDescription != null) {
          entry.add("description", seriesDescription); // NON-NLS
        }
        Integer number = TagD.getTagValue(s.series(), Tag.SeriesNumber, Integer.class);
        if (number != null) {
          entry.add("number", number); // NON-NLS
        }
        list.add(
            entry
                .add("features", s.features().toJson()) // NON-NLS
                .add("provenance", s.features().provenanceJson()) // NON-NLS
                .add("contests", s.features().contestsJson())); // NON-NLS
      }
      return json.add("series", list); // NON-NLS
    }

    static String text(JsonObject result) {
      StringBuilder out = new StringBuilder();
      for (JsonObject study : result.getJsonArray("studies").getValuesAs(JsonObject.class)) {
        out.append(study.getString("description", study.getString("study"))).append('\n');
        for (JsonObject s : study.getJsonArray("series").getValuesAs(JsonObject.class)) {
          JsonObject f = s.getJsonObject("features"); // NON-NLS
          out.append("  ")
              .append(s.containsKey("number") ? s.getInt("number") + " " : "") // NON-NLS
              .append(s.getString("description", "")) // NON-NLS
              .append(" [") // NON-NLS
              .append(s.getString("series")) // NON-NLS
              .append("]: "); // NON-NLS
          f.forEach(
              (k, v) ->
                  out.append(k)
                      .append('=')
                      .append(v instanceof JsonString str ? str.getString() : v.toString())
                      .append(' '));
          out.append('\n');
        }
      }
      return out.toString().stripTrailing();
    }

    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field(
              "studies",
              "array",
              "per study: its series with 'features', the 'provenance' of each derived feature "
                  + "(kind, source, detail, confidence, version) and the 'contests' of the providers")
          .build();
    }
  }

  // ---------------------------------------------------------------------------------------------

  @Command(
      name = "feature",
      description =
          "Sets a derived feature of a loaded series by hand (role, orientation, anatomy, "
              + "laterality, view, contrast, mrWeighting, ctKernel.family, temporal), as a USER "
              + "value that outranks every header, table, classifier and heuristic; the next "
              + "matching uses it. '--by agent' records the caller as 'agent:<origin>', so a "
              + "correction of an agent stays distinguishable from the radiologist's. In memory "
              + "for the series, until it is loaded again.")
  @Since("5.0")
  static class Feature extends Verb implements Returns {
    @Option(
        names = "--series",
        required = true,
        paramLabel = "<series-uid>",
        description = "Series Instance UID, from 'dicom:list' or 'features'.")
    String seriesUid;

    @Option(
        names = "--set",
        required = true,
        paramLabel = "<feature=value>",
        description = "A feature and its value, repeatable: orientation=CORONAL, mrWeighting=T2.")
    List<String> values;

    @Option(
        names = "--by",
        paramLabel = "<who>",
        description = "'user' (default) or 'agent': who states the value.")
    String by;

    @Override
    protected void run() {
      Map<Key, String> settings = new LinkedHashMap<>();
      for (String value : values) {
        int equals = value.indexOf('=');
        if (equals <= 0) {
          throw new IllegalArgumentException("A setting is feature=value: " + value);
        }
        Key key =
            Key.of(value.substring(0, equals).trim())
                .orElseThrow(
                    () ->
                        new IllegalArgumentException(
                            "Unknown feature " + value.substring(0, equals)));
        settings.put(key, value.substring(equals + 1).trim());
      }
      if (by != null && !"user".equalsIgnoreCase(by) && !"agent".equalsIgnoreCase(by)) { // NON-NLS
        throw invalid("--by is user or agent, not '" + by + "'");
      }
      String source =
          "agent".equalsIgnoreCase(by) // NON-NLS
              ? "agent:" + CommandContext.current().origin().name().toLowerCase(Locale.ROOT)
              : "user"; // NON-NLS
      JsonObject result =
          GuiExecutor.invokeAndRethrow(
              () ->
                  IdentityMask.callForCommand(
                      () -> {
                        DicomModel model = parent.model();
                        DicomSeries series =
                            findSeries(model, seriesUid)
                                .orElseThrow(
                                    () ->
                                        new CommandFailure(
                                            CommandError.of(
                                                CommandError.UNKNOWN_HANDLE,
                                                "Unknown series: " + seriesUid)));
                        SeriesFeatures features = HpStudies.extractor().of(series);
                        for (Map.Entry<Key, String> setting : settings.entrySet()) {
                          Object value = features.parse(setting.getKey(), setting.getValue());
                          features =
                              features.with(
                                  setting.getKey(),
                                  value,
                                  Provenance.user(
                                      source, setting.getKey().id() + "=" + setting.getValue()));
                        }
                        SeriesFeatureExtractor.override(series, features);
                        return JsonUtil.createObjectBuilder()
                            .add("series", seriesUid) // NON-NLS
                            .add("by", source) // NON-NLS
                            .add("features", features.toJson()) // NON-NLS
                            .add("provenance", features.provenanceJson()) // NON-NLS
                            .build();
                      }));
      print(isJson() ? result.toString() : "set " + values + " on " + seriesUid); // NON-NLS
    }

    /** A loaded image series by its UID, over every patient and study of the model. */
    static Optional<DicomSeries> findSeries(DicomModel model, String uid) {
      for (MediaSeriesGroup patient : model.getChildren(MediaSeriesGroupNode.rootNode)) {
        for (MediaSeriesGroup study : model.getChildren(patient)) {
          for (MediaSeriesGroup series : model.getChildren(study)) {
            if (series instanceof DicomSeries dicom
                && uid.equals(TagD.getTagValue(dicom, Tag.SeriesInstanceUID, String.class))) {
              return Optional.of(dicom);
            }
          }
        }
      }
      return Optional.empty();
    }

    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field("series", String.class, "the series set") // NON-NLS
          .field("by", String.class, "'user' or 'agent:<origin>', the source recorded") // NON-NLS
          .field("features", "object", "the features after the change") // NON-NLS
          .field("provenance", "object", "the provenance of each derived feature") // NON-NLS
          .build();
    }
  }

  @Command(
      name = "validate",
      description =
          "Runs the matching over a folder of studies without a viewer and reports, per protocol, "
              + "how many studies it applies to and how its cells matched (exact, preferred, "
              + "fallback, shared, empty) and, per study, the protocol chosen: the regression test "
              + "of a protocol library. The protocols are those of every layer, or the entries of "
              + "--protocols.")
  @Since("5.0")
  static class Validate extends Verb {
    @Option(
        names = "--corpus",
        paramLabel = "<input-path>",
        description = "A folder of DICOM studies, walked recursively.")
    InputPath corpus;

    @Option(
        names = "--file",
        paramLabel = "<input-path>",
        description =
            "A JSON file of protocol entries checked without any study, against 'vocabulary': "
                + "members, features, usages and values that are not known (the reader would "
                + "drop them without a word), image set numbers unique and referenced, one "
                + "time-based item per set, grids the viewer offers. 'errors' counts what must "
                + "be fixed, 'warnings' what is kept but has no effect: a member this version does "
                + "not act on, a preset, color map or UI profile id this instance does not "
                + "know.")
    InputPath file;

    @Option(
        names = "--protocols",
        paramLabel = "<input-path>",
        description =
            "A JSON file holding protocol entries (one, an array, or an object with a "
                + "'protocols' array) validated instead of the layers.")
    InputPath protocols;

    @Option(names = "--protocol", paramLabel = "<protocol-id>", description = "Only this protocol.")
    String protocolId;

    @Option(
        names = "--expected",
        paramLabel = "<input-path>",
        description =
            "A JSON file of expected hangings, {\"studies\": {\"<study-uid>\": {\"protocol\": "
                + "<id>, \"cells\": {\"1\": <series-uid>}}}}: the report says per study whether "
                + "the chosen protocol and the cells of its first step are the expected ones.")
    InputPath expected;

    @Override
    protected void run() {
      if (file != null) {
        JsonObject lint = ProtocolLint.check(file.value(), parent.known.get());
        print(isJson() ? lint.toString() : ProtocolLint.text(lint));
        return;
      }
      if (corpus == null) {
        throw new IllegalArgumentException("Give --corpus <folder> or --file <protocol file>");
      }
      Path root = corpus.value();
      if (!Files.isDirectory(root)) {
        throw new IllegalArgumentException("Not a folder: " + root);
      }
      List<Candidate> candidates =
          protocols == null ? parent.candidateSupplier.get() : readProtocols(protocols.value());
      if (protocolId != null) {
        candidates = candidates.stream().filter(c -> protocolId.equals(c.document().id())).toList();
        if (candidates.isEmpty()) {
          throw CommandFailure.unknownHandle(
              "Unknown protocol id: " + protocolId, "hp:list"); // NON-NLS
        }
      }
      if (candidates.isEmpty()) {
        throw new IllegalArgumentException("No protocol to validate");
      }
      Map<String, ValidationReport.Expectation> expectations =
          expected == null ? Map.of() : readExpectations(expected.value());
      ValidationReport report = validate(candidates, root, expectations);
      print(isJson() ? report.toJson().toString() : report.text());
    }

    static Map<String, ValidationReport.Expectation> readExpectations(Path file) {
      try (JsonReader reader = JsonUtil.createReader(Files.newBufferedReader(file))) {
        return ValidationReport.Expectation.read(reader.readObject());
      } catch (IOException | JsonException | ClassCastException | NumberFormatException e) {
        throw new IllegalArgumentException("Cannot read " + file + ": " + e.getMessage());
      }
    }

    static ValidationReport validate(List<Candidate> candidates, Path root) {
      return validate(candidates, root, Map.of());
    }

    static ValidationReport validate(
        List<Candidate> candidates,
        Path root,
        Map<String, ValidationReport.Expectation> expectations) {
      List<CorpusStudies.Study> studies = readCorpus(root);
      SeriesFeatureExtractor extractor = HpStudies.extractor();
      List<ValidationReport.Input> inputs = new ArrayList<>();
      try {
        for (CorpusStudies.Study study : studies) {
          inputs.add(
              new ValidationReport.Input(
                  study.uid(),
                  study.describe(),
                  StudySeries.of(study.series(), extractor),
                  expectations.get(study.uid())));
        }
        return ValidationReport.run(candidates, inputs);
      } finally {
        studies.forEach(CorpusStudies.Study::close);
      }
    }

    static List<Candidate> readProtocols(Path file) {
      List<Candidate> candidates = new ArrayList<>();
      for (JsonValue value : ProtocolLint.entries(file)) {
        if (!(value instanceof JsonObject entry)) {
          throw new IllegalArgumentException("Expected protocol entries in " + file);
        }
        candidates.add(
            new Candidate(
                ProtocolJson.fromJson(entry),
                Origin.USER,
                entry.getBoolean(HangingEngine.ENABLED, true)));
      }
      return candidates;
    }
  }

  // ---------------------------------------------------------------------------------------------

  @Command(
      name = "export",
      description =
          "Writes a protocol of any layer to a file: its JSON entry, or with --dicom a DICOM "
              + "Hanging Protocol Storage object (also when the file ends with .dcm). The Weasis "
              + "extensions (feature selectors, viewer types, display by reference, UI profile) "
              + "travel in a private block of the object, or are dropped with --plain for a "
              + "reader that must not see them.")
  @Since("5.0")
  static class Export extends Verb {
    @Option(
        names = "--id",
        required = true,
        paramLabel = "<protocol-id>",
        description = "Protocol id from 'list'.")
    String protocolId;

    @Option(
        names = "--out",
        required = true,
        paramLabel = "<output-path>",
        description = "Target file.")
    OutputPath out;

    @Option(names = "--dicom", description = "Writes a DICOM object instead of JSON.")
    boolean dicom;

    @Option(names = "--plain", description = "Leaves the Weasis extensions out.")
    boolean plain;

    @Override
    protected void run() throws IOException {
      Candidate candidate = candidateOf(parent.candidateSupplier.get(), protocolId);
      Path target = out.value();
      boolean asDicom =
          dicom || target.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".dcm");
      if (asDicom) {
        ProtocolExchange.writeDicom(candidate.document(), target, !plain);
      } else {
        ProtocolExchange.writeJson(candidate.document(), target, !plain);
      }
      JsonArrayBuilder warnings = JsonUtil.createArrayBuilder();
      if (plain && !candidate.document().weasis().toJson().isEmpty()) {
        warnings.add(
            "The Weasis extensions were left out: another Weasis imports the DICOM selectors "
                + "alone");
      }
      print(
          JsonUtil.createObjectBuilder()
              .add("protocol", protocolId) // NON-NLS
              .add("file", target.toAbsolutePath().toString()) // NON-NLS
              .add("format", asDicom ? "dicom" : "json") // NON-NLS
              .add("warnings", warnings) // NON-NLS
              .build()
              .toString());
    }
  }

  @Command(
      name = "import",
      description =
          "Reads a protocol file, a DICOM Hanging Protocol Storage object or a JSON entry (one, "
              + "an array, or an object with 'protocols'), and stores the protocols in the user "
              + "layer with their level; a protocol of the same id in the built-in or site layer "
              + "is overridden by it. A JSON file is checked first as 'validate --file' does and "
              + "refused when it has errors, unless --force; --dry-run stores nothing and returns "
              + "the check with the loaded studies each protocol would apply to. An object "
              + "without the Weasis private block imports with its DICOM selectors alone, with a "
              + "warning.")
  @Since("5.0")
  static class Import extends Verb {
    @Option(
        names = "--file",
        required = true,
        paramLabel = "<input-path>",
        description = "Source file.")
    InputPath file;

    @Option(
        names = "--id",
        paramLabel = "<protocol-id>",
        description = "The id to store a single imported protocol under.")
    String protocolId;

    @Option(
        names = "--dry-run",
        description = "Checks and reports without storing; matches the loaded studies.")
    boolean dryRun;

    @Option(names = "--force", description = "Stores a JSON file although its check has errors.")
    boolean force;

    @Override
    protected void run() throws IOException {
      Path source = file.value();
      if (!Files.isRegularFile(source)) {
        throw invalid("No such file: " + source);
      }
      JsonObject lint =
          ProtocolExchange.isDicom(source) ? null : ProtocolLint.check(source, parent.known.get());
      boolean broken = lint != null && lint.getInt("errors") > 0; // NON-NLS
      if (broken && !dryRun && !force) {
        throw invalid(
            "Not stored, the file has errors (--force stores it anyway):\n"
                + ProtocolLint.text(lint));
      }
      List<Document> documents = new ArrayList<>();
      JsonArrayBuilder warnings = JsonUtil.createArrayBuilder();
      try {
        List<Imported> imported = ProtocolExchange.read(source);
        if (protocolId != null && imported.size() != 1) {
          throw invalid(
              "--id applies to a file holding one protocol, this one holds " + imported.size());
        }
        for (Imported item : imported) {
          Document document =
              protocolId == null
                  ? item.document()
                  : new Document(protocolId, item.document().protocol(), item.document().weasis());
          documents.add(document);
          item.warnings().forEach(w -> warnings.add(document.id() + ": " + w));
        }
      } catch (IllegalArgumentException | ClassCastException e) {
        if (!dryRun) {
          throw e;
        }
        // a dry run of a file that cannot be read answers its check
      }
      Map<String, JsonObject> matches = dryRun ? matches(documents) : Map.of();
      JsonArrayBuilder list = JsonUtil.createArrayBuilder();
      for (Document document : documents) {
        if (!dryRun) {
          ProtocolEntries.store(ProtocolJson.toJson(document));
        }
        JsonObjectBuilder entry =
            JsonUtil.createObjectBuilder().add("protocol", document.id()); // NON-NLS
        String name = document.protocol().getHangingProtocolName();
        if (name != null) {
          entry.add("name", name); // NON-NLS
        }
        String level = document.protocol().getHangingProtocolLevel();
        if (level != null) {
          entry.add("level", level); // NON-NLS
        }
        if (matches.containsKey(document.id())) {
          entry.add("dryRun", matches.get(document.id())); // NON-NLS
        }
        list.add(entry);
      }
      JsonObjectBuilder json =
          JsonUtil.createObjectBuilder()
              .add("imported", list) // NON-NLS
              .add("saved", !dryRun) // NON-NLS
              .add("warnings", warnings); // NON-NLS
      if (lint != null) {
        json.add("check", lint); // NON-NLS
      }
      print(json.build().toString());
    }

    /** Each protocol matched against every loaded study, nothing when no study is loaded. */
    private Map<String, JsonObject> matches(List<Document> documents) {
      DicomModel model = parent.modelSupplier.get();
      if (model == null || documents.isEmpty()) {
        return Map.of();
      }
      return GuiExecutor.invokeAndRethrow(
          () ->
              IdentityMask.callForCommand(
                  () -> {
                    Map<String, JsonObject> result = new LinkedHashMap<>();
                    for (Document document : documents) {
                      Candidate candidate = new Candidate(document, Origin.USER, true);
                      result.put(document.id(), Save.dryRun(model, candidate).toJson());
                    }
                    return result;
                  }));
    }
  }

  // ---------------------------------------------------------------------------------------------

  @Command(
      name = "vocabulary",
      description =
          "What the author of a protocol writes in the 'weasis' block of an entry: the features "
              + "a selector tests, each with its type and the values it takes, the usages of a "
              + "selector, and the members of an image set, a display set, its display, a "
              + "derivation, a fusion, a projection and a loading strategy; 'grids' gives the "
              + "grid of a step by its number of cells. 'validate --file' checks a protocol "
              + "against the same tables; 'features' gives the values of the loaded series.")
  @Since("5.0")
  static class Vocabulary extends Verb {
    @Override
    protected void run() {
      JsonObject json = ProtocolVocabulary.toJson();
      print(isJson() ? json.toString() : ProtocolVocabulary.text(json));
    }
  }

  @Command(
      name = "edit",
      description =
          "Opens the visual editor of the preferences on a protocol, or on a new one without "
              + "--id: the reading steps as tabs, the cells of each step in their grid, the rule "
              + "and the presentation of the selected cell, and what every cell shows of a "
              + "loaded study. A built-in or site protocol opens read-only, to be duplicated "
              + "there. The verb returns once the editor is asked for; the user saves or closes "
              + "it. To write a protocol without the interface, use 'draft', 'validate --file' "
              + "and 'import'.")
  @Since("5.0")
  static class Edit extends Verb {
    @Option(names = "--id", paramLabel = "<protocol-id>", description = "Protocol id from 'list'.")
    String protocolId;

    @Override
    protected void run() {
      if (protocolId != null
          && parent.candidateSupplier.get().stream()
              .noneMatch(c -> c.document().id().equals(protocolId))) {
        throw CommandFailure.unknownHandle(
            "No protocol with id " + protocolId, "hp:list"); // NON-NLS
      }
      parent.editorOpener.accept(protocolId);
      JsonObjectBuilder json = JsonUtil.createObjectBuilder().add("editor", "opened"); // NON-NLS
      JsonUtil.addIfPresent(json, "protocol", protocolId); // NON-NLS
      print(json.build().toString());
    }
  }

  @Command(
      name = "draft",
      description =
          "Writes the entry of a new protocol from its reading steps: per --cells the labels of "
              + "its cells, the same label naming the same image set wherever it appears and a "
              + "label 'prior:<label>' an image set of the most recent prior, whose step is left "
              + "out for a patient without one. The entry holds the DICOM part (image sets, "
              + "display sets, scrolling groups, definitions) and one image set per label in the "
              + "'weasis' block, where the selectors and the display of each cell are then "
              + "written by hand with the words of 'vocabulary'. Nothing is stored: check the "
              + "file with 'validate --file', try it with 'match --protocols' and 'apply "
              + "--protocols', store it with 'import'.")
  @Since("5.0")
  static class Draft extends Verb {
    private static final JsonWriterFactory PRETTY =
        JsonUtil.createWriterFactory(Map.of(JsonGenerator.PRETTY_PRINTING, true));

    @Option(
        names = "--name",
        required = true,
        paramLabel = "<text>",
        description = "The protocol name; the id is derived from it unless --id.")
    String name;

    @Option(names = "--id", paramLabel = "<protocol-id>", description = "The entry id.")
    String protocolId;

    @Option(
        names = "--modality",
        required = true,
        paramLabel = "<modality>",
        description = "A modality the protocol applies to (CT, MR...); repeatable.")
    List<String> modalities = new ArrayList<>();

    @Option(
        names = "--cells",
        required = true,
        paramLabel = "<labels>",
        description =
            "A reading step: the labels of its cells separated by commas, in reading order; "
                + "repeatable, one per step.")
    List<String> steps = new ArrayList<>();

    @Option(
        names = "--out",
        paramLabel = "<output-path>",
        description = "Writes the entry to this file, which 'import --file' reads.")
    OutputPath out;

    @Override
    protected void run() throws IOException {
      String id = protocolId == null ? ProtocolDeriver.idOf(name) : protocolId;
      List<List<String>> cells =
          steps.stream().map(step -> List.of(step.split(","))).toList(); // NON-NLS
      JsonObject entry;
      try {
        entry = ProtocolScaffold.entry(id, name, modalities, cells);
      } catch (IllegalArgumentException e) {
        throw invalid(e.getMessage());
      }
      JsonObjectBuilder json = JsonUtil.createObjectBuilder().add("protocol", id); // NON-NLS
      JsonArrayBuilder list = JsonUtil.createArrayBuilder();
      for (int i = 0; i < cells.size(); i++) {
        list.add(
            JsonUtil.createObjectBuilder()
                .add("step", i + 1) // NON-NLS
                .add("grid", HangingEngine.gridFor(cells.get(i).size())) // NON-NLS
                .add("cells", cells.get(i).size())); // NON-NLS
      }
      json.add("steps", list); // NON-NLS
      if (out != null) {
        Path target = out.value();
        try (JsonWriter writer = PRETTY.createWriter(Files.newBufferedWriter(target))) {
          writer.writeObject(entry);
        }
        json.add("file", target.toAbsolutePath().toString()); // NON-NLS
      }
      print(json.add("entry", entry).build().toString()); // NON-NLS
    }
  }

  /** The Study Instance UID of a study group. */
  /** The studies of a folder of DICOM files, to close after use. */
  private static List<CorpusStudies.Study> readCorpus(Path root) {
    try {
      return CorpusStudies.read(root, null);
    } catch (IOException e) {
      throw new IllegalArgumentException("Cannot read " + root + ": " + e.getMessage());
    }
  }

  static String uidOf(MediaSeriesGroup study) {
    return TagD.getTagValue(study, Tag.StudyInstanceUID, String.class);
  }
}
