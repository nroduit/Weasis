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
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.net.service.QueryRetrieveLevel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.command.CommandManager;
import org.weasis.core.api.command.CommandOrigin;
import org.weasis.core.api.command.CommandResult;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.net.auth.AuthMethod;
import org.weasis.core.api.setting.Settings;
import org.weasis.core.ui.editor.image.ViewerPlugin;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.hp.HangingEngine;
import org.weasis.dicom.codec.hp.HangingEngine.Candidate;
import org.weasis.dicom.codec.hp.HangingEngine.ProtocolScore;
import org.weasis.dicom.codec.hp.HangingPlan;
import org.weasis.dicom.codec.hp.HangingPlan.CellPlan;
import org.weasis.dicom.codec.hp.PriorStudy;
import org.weasis.dicom.codec.hp.ProtocolJson.Document;
import org.weasis.dicom.codec.hp.StudySeries;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.DicomWebOrigin;
import org.weasis.dicom.explorer.PluginOpeningStrategy;
import org.weasis.dicom.explorer.hp.HangingPlanApplier.Applied;
import org.weasis.dicom.explorer.hp.HangingPlanApplier.Context;
import org.weasis.dicom.explorer.pref.node.AuthenticationPersistence;
import org.weasis.dicom.explorer.pref.node.DefaultDicomNode;
import org.weasis.dicom.explorer.pref.node.DicomEcho;
import org.weasis.dicom.explorer.pref.node.DicomWebNode;
import org.weasis.dicom.explorer.rs.RsQueryParams;
import org.weasis.dicom.explorer.rs.RsQueryResult;
import org.weasis.dicom.explorer.wado.SelectiveDownload;
import org.weasis.dicom.op.CFind;
import org.weasis.dicom.param.AdvancedParams;
import org.weasis.dicom.param.ConnectOptions;
import org.weasis.dicom.param.DicomNode;
import org.weasis.dicom.param.DicomParam;
import org.weasis.dicom.param.DicomState;
import org.weasis.dicom.web.InvokeImageDisplay;

/**
 * The priors of a study that are not loaded: the archive the study came from is asked for the older
 * studies of the patient, the ones the prior image sets of its protocol take are loaded without
 * touching the display, and the hanging is planned again with them.
 *
 * <p>The archive is the DICOM node a study was retrieved from (a C-FIND at the study level, then a
 * C-GET of the whole study) or its DICOMweb service (QIDO-RS, then a load whose downloads follow
 * the {@linkplain org.weasis.dicom.explorer.wado.DownloadStrategy download strategy}). A study read
 * from files has no archive: its priors are the loaded studies.
 */
public final class PriorLookup {

  private static final Logger LOGGER = LoggerFactory.getLogger(PriorLookup.class);

  /** The longest wait for the first image of each series of the priors, before planning again. */
  static final long ARRIVAL_WAIT_MILLIS = 30_000;

  private static final int CONNECT_TIMEOUT_MILLIS = 10_000;

  /**
   * On a study, the protocols whose priors were asked for, with the time from which they may be
   * asked again: never after an answer, a minute after a failure. Kept on the study itself, so a
   * study closed and loaded again is asked again, and by protocol, so a comparison protocol chosen
   * after another one still gets its priors.
   */
  private static final TagW ASKED = new TagW("HangingPriorsAsked", TagW.TagType.OBJECT); // NON-NLS

  static final long RETRY_MILLIS = 60_000;

  private PriorLookup() {}

  /**
   * A study an archive lists for the patient.
   *
   * @param date the study date and time, null when the archive gives none
   * @param modalities Modalities in Study, empty when the archive does not return it
   * @param series Number of Study Related Series, 0 when unknown
   * @param instances Number of Study Related Instances, 0 when unknown
   */
  public record Found(
      String uid,
      LocalDateTime date,
      List<String> modalities,
      String description,
      int series,
      int instances) {
    public Found {
      modalities = modalities == null ? List.of() : List.copyOf(modalities);
    }

    static Found of(Attributes study) {
      LocalDateTime date = null;
      if (study.containsValue(Tag.StudyDate)) {
        Date value = study.getDate(Tag.StudyDateAndTime);
        date =
            value == null
                ? null
                : LocalDateTime.ofInstant(value.toInstant(), ZoneId.systemDefault());
      }
      String[] modalities = study.getStrings(Tag.ModalitiesInStudy);
      return new Found(
          study.getString(Tag.StudyInstanceUID),
          date,
          modalities == null ? List.of() : List.of(modalities),
          study.getString(Tag.StudyDescription),
          study.getInt(Tag.NumberOfStudyRelatedSeries, 0),
          study.getInt(Tag.NumberOfStudyRelatedInstances, 0));
    }
  }

  /** Where the priors of a study are asked for. */
  public sealed interface Source {
    /** {@code node} or {@code dicomweb}. */
    String kind();

    /** How the archive is named to the user: never an address with its path or its query. */
    String name();
  }

  /**
   * A DICOM node of the preferences.
   *
   * @param key how {@code dicom:retrieve} names it
   */
  public record NodeSource(String key, DefaultDicomNode node) implements Source {
    @Override
    public String kind() {
      return "node"; // NON-NLS
    }

    @Override
    public String name() {
      return key;
    }
  }

  /** The DICOMweb service a study was loaded from. */
  public record WebSource(DicomWebOrigin origin) implements Source {
    @Override
    public String kind() {
      return "dicomweb"; // NON-NLS
    }

    @Override
    public String name() {
      Optional<DicomWebNode> node = origin.findNode();
      if (node.isPresent() && StringUtil.hasText(node.get().getDescription())) {
        return node.get().getDescription();
      }
      try {
        return String.valueOf(URI.create(origin.baseUrl()).getHost());
      } catch (IllegalArgumentException e) {
        return kind();
      }
    }
  }

  /** The DICOM node of the preferences named as {@code dicom:echo} does. */
  public static Optional<Source> node(String name) {
    return DicomEcho.findNode(name).map(n -> new NodeSource(name, n));
  }

  /**
   * The archive a study came from: the DICOM node it was retrieved from in this run, else its
   * DICOMweb service; empty for a study read from files.
   */
  public static Optional<Source> sourceOf(DicomModel model, MediaSeriesGroup study) {
    String uid = TagD.getTagValue(study, Tag.StudyInstanceUID, String.class);
    Optional<Source> node = StateCommands.retrievedNode(uid).flatMap(PriorLookup::node);
    if (node.isPresent()) {
      return node;
    }
    DicomWebOrigin origin = DicomWebOrigin.of(model, study);
    return origin == null ? Optional.empty() : Optional.of(new WebSource(origin));
  }

  /**
   * Asks an archive for the studies of a patient. Off the event dispatch thread.
   *
   * @param issuer Issuer of Patient ID, added to the query when the study has one
   * @throws IOException when the archive cannot be asked or refuses the query
   */
  public static List<Found> find(Source source, String patientId, String issuer)
      throws IOException {
    if (!StringUtil.hasText(patientId)) {
      return List.of();
    }
    List<Attributes> studies =
        switch (source) {
          case NodeSource node -> findOnNode(node.node(), patientId, issuer);
          case WebSource web -> findOnWeb(web.origin(), patientId, issuer);
        };
    List<Found> found = new ArrayList<>();
    for (Attributes study : studies) {
      Found f = Found.of(study);
      if (StringUtil.hasText(f.uid())) {
        found.add(f);
      }
    }
    return found;
  }

  private static List<Attributes> findOnNode(DefaultDicomNode node, String patientId, String issuer)
      throws IOException {
    AdvancedParams params = new AdvancedParams();
    ConnectOptions connect = new ConnectOptions();
    connect.setConnectTimeout(CONNECT_TIMEOUT_MILLIS);
    connect.setAcceptTimeout(CONNECT_TIMEOUT_MILLIS);
    params.setConnectOptions(connect);
    node.applyTls(params);
    List<DicomParam> keys = new ArrayList<>();
    keys.add(new DicomParam(Tag.PatientID, patientId));
    if (StringUtil.hasText(issuer)) {
      keys.add(new DicomParam(Tag.IssuerOfPatientID, issuer));
    }
    for (int tag :
        new int[] {
          Tag.StudyInstanceUID,
          Tag.StudyDate,
          Tag.StudyTime,
          Tag.ModalitiesInStudy,
          Tag.StudyDescription,
          Tag.NumberOfStudyRelatedSeries,
          Tag.NumberOfStudyRelatedInstances
        }) {
      keys.add(new DicomParam(tag));
    }
    DicomState state =
        CFind.process(
            params,
            new DicomNode(DicomEcho.defaultCallingAet()),
            node.getDicomNode(),
            0,
            QueryRetrieveLevel.STUDY,
            keys.toArray(new DicomParam[0]));
    List<Attributes> responses = state.getDicomRSP();
    if ((responses == null || responses.isEmpty()) && StringUtil.hasText(state.getErrorMessage())) {
      throw new IOException(state.getErrorMessage());
    }
    return responses == null ? List.of() : responses;
  }

  private static List<Attributes> findOnWeb(DicomWebOrigin origin, String patientId, String issuer)
      throws IOException {
    StringBuilder url = new StringBuilder(origin.baseUrl());
    url.append("/studies?PatientID=") // NON-NLS
        .append(URLEncoder.encode(patientId, StandardCharsets.UTF_8));
    if (StringUtil.hasText(issuer)) {
      url.append("&IssuerOfPatientID=") // NON-NLS
          .append(URLEncoder.encode(issuer, StandardCharsets.UTF_8));
    }
    // Study Description, Modalities in Study, the numbers of related series and instances
    url.append("&includefield=00081030,00080061,00201206,00201208"); // NON-NLS
    AuthMethod auth =
        origin.authMethodUid() == null
            ? null
            : AuthenticationPersistence.getAuthMethod(origin.authMethodUid());
    try {
      return RsQueryResult.parseJSON(
          url.toString(), auth, RsQueryResult.jsonQueryParameters(queryHeaders(origin)));
    } catch (IOException e) {
      throw e;
    } catch (Exception e) {
      throw new IOException(e.getMessage(), e);
    }
  }

  /** The headers of the node of the service, without the Accept of its downloads. */
  private static Map<String, String> queryHeaders(DicomWebOrigin origin) {
    Map<String, String> headers = new HashMap<>();
    origin.findNode().map(DicomWebNode::getHeaders).ifPresent(headers::putAll);
    headers.keySet().removeIf("Accept"::equalsIgnoreCase); // NON-NLS
    return headers;
  }

  /**
   * The studies that can be a prior of the current one: dated, older, and sharing a modality with
   * it when both sides tell theirs (a chest CT does not take a knee radiograph as its most recent
   * prior). Most recent first.
   */
  public static List<Found> relevant(
      List<Found> found, String currentUid, LocalDateTime now, Set<String> modalities) {
    if (now == null) {
      return List.of();
    }
    Map<String, Found> kept = new LinkedHashMap<>();
    for (Found f : found) {
      boolean shares =
          modalities.isEmpty()
              || f.modalities().isEmpty()
              || f.modalities().stream().anyMatch(modalities::contains);
      if (!f.uid().equals(currentUid) && f.date() != null && f.date().isBefore(now) && shares) {
        kept.putIfAbsent(f.uid(), f);
      }
    }
    return kept.values().stream().sorted(Comparator.comparing(Found::date).reversed()).toList();
  }

  /** The modalities of the series of a study. */
  public static Set<String> modalitiesOf(List<StudySeries> study) {
    Set<String> modalities = new LinkedHashSet<>();
    for (StudySeries series : study) {
      String modality = series.dataset().getString(Tag.Modality);
      if (StringUtil.hasText(modality)) {
        modalities.add(modality);
      }
    }
    return modalities;
  }

  /**
   * The studies of the archive the prior image sets of a protocol take, the ones no loaded study
   * fills: at most {@code max}, in the order of the image sets.
   *
   * @param relevant the studies of the archive that can be a prior ({@link #relevant})
   */
  public static List<String> wanted(
      Document document,
      List<StudySeries> study,
      List<PriorStudy> loaded,
      List<Found> relevant,
      int max) {
    Map<String, LocalDateTime> archive = new LinkedHashMap<>();
    relevant.forEach(f -> archive.put(f.uid(), f.date()));
    List<PriorStudy> known = PriorStudy.withKnown(loaded, archive, PriorStudy.dateOf(study));
    List<String> fetch = HangingEngine.priorsToFetch(document, study, loaded, known);
    return fetch.size() > max ? fetch.subList(0, Math.max(0, max)) : fetch;
  }

  /**
   * A study of the archive, for {@code dicom:priors}.
   *
   * @param loaded whether the study is in the explorer
   * @param wanted whether a prior image set of the protocol takes it, no loaded study filling it
   */
  public record Listed(Found study, boolean loaded, boolean wanted) {}

  /**
   * What an archive holds for the patient of a study.
   *
   * @param protocol the protocol the study opens with, null when none applies
   */
  public record Report(Source source, String protocol, List<Listed> priors) {}

  /**
   * Lists the older studies of the patient of a loaded study, as its archive tells them. Off the
   * event dispatch thread.
   *
   * @param source the archive to ask, null for the one the study came from
   * @param everyModality also the studies that share no modality with the current one
   * @throws IllegalStateException when the study has no archive and none is given
   */
  public static Report list(
      DicomModel model, MediaSeriesGroup study, Source source, boolean everyModality)
      throws IOException {
    Source archive = source == null ? sourceOf(model, study).orElse(null) : source;
    if (archive == null) {
      throw new IllegalStateException(
          "The study was not loaded from an archive: name a DICOM node with --node");
    }
    MediaSeriesGroup patient = model.getParent(study, DicomModel.patient);
    List<StudySeries> series = HpCommands.studySeries(model, study);
    List<PriorStudy> loaded = HpCommands.priorsOf(model, study, series);
    List<Found> found =
        find(
            archive,
            TagD.getTagValue(patient, Tag.PatientID, String.class),
            TagD.getTagValue(patient, Tag.IssuerOfPatientID, String.class));
    String currentUid = PriorStudy.uidOf(series);
    LocalDateTime now = PriorStudy.dateOf(series);
    List<Found> relevant = relevant(found, currentUid, now, modalitiesOf(series));
    Optional<Document> document =
        HangingEngine.automatic(HangingEngine.select(HangingEngine.candidates(), series, loaded))
            .map(score -> score.candidate().document());
    List<String> wanted =
        document
            .map(d -> wanted(d, series, loaded, relevant, Settings.get(HpSettings.PRIORS_MAX)))
            .orElse(List.of());
    List<Listed> priors = new ArrayList<>();
    for (Found f : everyModality ? relevant(found, currentUid, now, Set.of()) : relevant) {
      priors.add(new Listed(f, model.getStudyNode(f.uid()) != null, wanted.contains(f.uid())));
    }
    return new Report(archive, document.map(Document::id).orElse(null), priors);
  }

  /**
   * A study was hung by a protocol: when a prior image set stays empty and the setting allows it,
   * its priors are looked for in the background. One lookup per study and run.
   */
  public static void afterHanging(
      DicomModel model, MediaSeriesGroup patient, MediaSeriesGroup study, Document document) {
    if (document == null || Settings.get(HpSettings.PRIORS) != HpSettings.Priors.ARCHIVE) {
      return;
    }
    String uid = TagD.getTagValue(study, Tag.StudyInstanceUID, String.class);
    if (uid == null || !ask(study, document.id(), System.currentTimeMillis())) {
      return;
    }
    Thread.ofPlatform()
        .daemon()
        .name("hanging-priors") // NON-NLS
        .start(
            () -> {
              try {
                List<String> loaded = load(model, patient, study, document, null);
                if (!loaded.isEmpty()) {
                  rehang(model, patient, study, document.id());
                }
              } catch (IOException | RuntimeException e) {
                LOGGER.warn("The priors of study {} could not be fetched: {}", uid, e.getMessage());
                failed(study, document.id(), System.currentTimeMillis());
              }
            });
  }

  /**
   * A study was hung by hand (a protocol chosen in the bar, in the explorer or by a command): its
   * priors are looked for as at an opening.
   */
  public static void afterHanging(HangingPlanApplier.Context context, HangingPlan plan) {
    if (!(context.model() instanceof DicomModel model)
        || context.study() == null
        || plan.protocolId() == null) {
      return;
    }
    context.candidates().stream()
        .map(Candidate::document)
        .filter(d -> plan.protocolId().equals(d.id()))
        .findFirst()
        .ifPresent(d -> afterHanging(model, context.patient(), context.study(), d));
  }

  /** Whether the priors of the study are to be asked for this protocol now; marks them asked. */
  @SuppressWarnings("unchecked")
  static boolean ask(MediaSeriesGroup study, String protocolId, long now) {
    synchronized (ASKED) {
      Map<String, Long> asked = (Map<String, Long>) study.getTagValue(ASKED);
      if (asked == null) {
        asked = new HashMap<>();
        study.setTag(ASKED, asked);
      }
      Long again = asked.get(protocolId);
      if (again != null && now < again) {
        return false;
      }
      asked.put(protocolId, Long.MAX_VALUE);
      return true;
    }
  }

  /** The archive did not answer: the next hanging of the study asks again, not before a minute. */
  @SuppressWarnings("unchecked")
  static void failed(MediaSeriesGroup study, String protocolId, long now) {
    synchronized (ASKED) {
      if (study.getTagValue(ASKED) instanceof Map<?, ?> asked) {
        ((Map<String, Long>) asked).put(protocolId, now + RETRY_MILLIS);
      }
    }
  }

  /**
   * Loads the priors a protocol misses for a study. Off the event dispatch thread; returns once one
   * image of each of their series is here, or the wait is over.
   *
   * @param source the archive to ask, null for the one the study came from
   * @return the Study Instance UIDs loaded, empty when nothing is missing or nothing fits
   */
  public static List<String> load(
      DicomModel model,
      MediaSeriesGroup patient,
      MediaSeriesGroup study,
      Document document,
      Source source)
      throws IOException {
    List<StudySeries> series = HpCommands.studySeries(model, study);
    List<PriorStudy> loaded = HpCommands.priorsOf(model, study, series);
    if (!HangingEngine.lacksPriors(document, series, loaded)) {
      return List.of();
    }
    Source archive = source == null ? sourceOf(model, study).orElse(null) : source;
    if (archive == null) {
      return List.of();
    }
    List<Found> found =
        relevant(
            find(
                archive,
                TagD.getTagValue(patient, Tag.PatientID, String.class),
                TagD.getTagValue(patient, Tag.IssuerOfPatientID, String.class)),
            PriorStudy.uidOf(series),
            PriorStudy.dateOf(series),
            modalitiesOf(series));
    List<String> wanted =
        wanted(document, series, loaded, found, Settings.get(HpSettings.PRIORS_MAX));
    List<String> fetched = new ArrayList<>();
    for (String uid : wanted) {
      if (model.getStudyNode(uid) != null || fetch(archive, uid, model)) {
        fetched.add(uid);
      }
    }
    LOGGER.info("{} prior studies of {} loaded from {}", fetched.size(), study, archive.name());
    awaitArrival(model, patient, fetched);
    return fetched;
  }

  /** Loads a study of the archive without opening it; true when it is in the model afterwards. */
  static boolean fetch(Source source, String studyUid, DicomModel model) {
    switch (source) {
      case NodeSource node -> {
        CommandManager commands = CommandManager.current();
        if (commands == null) {
          return false;
        }
        // through the verb, so the rights of the user and the storage offer of today apply
        CommandResult result =
            commands.run(
                List.of(
                    "dicom:retrieve", // NON-NLS
                    "--node", // NON-NLS
                    node.key(),
                    "--study", // NON-NLS
                    studyUid,
                    "--background", // NON-NLS
                    "--wait", // NON-NLS
                    "all"), // NON-NLS
                CommandOrigin.LAUNCH_ARGS);
        if (result.status() != CommandResult.OK) {
          LOGGER.info("A prior study could not be retrieved from {}", node.key());
        }
      }
      case WebSource web -> {
        DicomWebOrigin origin = web.origin();
        Properties properties = new Properties();
        properties.setProperty(RsQueryParams.P_DICOMWEB_URL, origin.baseUrl());
        if (origin.authMethodUid() != null) {
          properties.setProperty(RsQueryParams.P_AUTH_UID, origin.authMethodUid());
        }
        Map<String, List<String>> request = new HashMap<>();
        request.put(InvokeImageDisplay.STUDY_UID, new ArrayList<>(List.of(studyUid)));
        Map<String, String> headers = queryHeaders(origin);
        RsQueryParams task =
            new RsQueryParams(
                model, properties, request, headers, headers, PluginOpeningStrategy.forPriors());
        DicomModel.LOADING_EXECUTOR.execute(task);
        try {
          task.get();
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
        } catch (ExecutionException | CancellationException e) {
          LOGGER.info("A prior study could not be loaded from {}", web.name(), e);
        }
      }
    }
    return model.getStudyNode(studyUid) != null;
  }

  /**
   * Waits for what the hanging needs of the priors: one instance of each series being asked for,
   * then one image in each series, so the plan binds them.
   */
  private static void awaitArrival(
      DicomModel model, MediaSeriesGroup patient, List<String> studyUids) {
    long end = System.currentTimeMillis() + ARRIVAL_WAIT_MILLIS;
    while (System.currentTimeMillis() < end
        && (SelectiveDownload.isProbing(model, patient) || !arrived(model, studyUids))) {
      try {
        Thread.sleep(200);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return;
      }
    }
  }

  private static boolean arrived(DicomModel model, List<String> studyUids) {
    for (String uid : studyUids) {
      MediaSeriesGroup study = model.getStudyNode(uid);
      if (study == null) {
        continue;
      }
      for (MediaSeriesGroup child : model.getChildren(study)) {
        if (child instanceof DicomSeries series
            && !DicomModel.isHiddenModality(series)
            && series.size(null) == 0) {
          return false;
        }
      }
    }
    return true;
  }

  /** The hanging a study is shown with, null when no viewer shows one. */
  static Applied activeOf(MediaSeriesGroup study) {
    for (ViewerPlugin<?> viewer : new ArrayList<>(GuiUtils.getUICore().getViewerPlugins())) {
      Applied applied = HangingPlanApplier.activeOn(viewer).orElse(null);
      if (applied != null && applied.context() != null && study.equals(applied.context().study())) {
        return applied;
      }
    }
    return null;
  }

  /**
   * Plans the hanging of a study again, now that its priors are loaded. The step being read is hung
   * again only when its cells change; otherwise the plan is replaced under the display, and the
   * comparison step shows the priors when the user reaches it. Nothing changes when the user chose
   * another protocol meanwhile. Off the event dispatch thread.
   */
  static void rehang(
      DicomModel model, MediaSeriesGroup patient, MediaSeriesGroup study, String protocolId) {
    Applied current = activeOf(study);
    if (current == null || !protocolId.equals(current.plan().protocolId())) {
      return;
    }
    List<StudySeries> series = HpCommands.studySeries(model, study);
    List<PriorStudy> priors = HpCommands.priorsOf(model, study, series);
    List<Candidate> protocols = ActiveHanging.protocols(current.context());
    List<ProtocolScore> ranking = HangingEngine.select(protocols, series, priors);
    HangingPlan plan =
        HpCommands.planOf(protocols, ranking, series, priors, protocolId).orElse(null);
    if (plan == null || plan.steps().isEmpty()) {
      return;
    }
    // the series of the priors the plan shows are downloaded, the others stay on demand
    SelectiveDownload.request(model, patient, HangingOpener.seriesInReadingOrder(plan));
    Context context = new Context(model, patient, study, protocols, ranking);
    int step = current.step() < plan.steps().size() ? current.step() : 0;
    if (step == current.step() && cellSeries(current.plan(), step).equals(cellSeries(plan, step))) {
      GuiExecutor.execute(
          () -> {
            if (activeOf(study) == current) {
              HangingPlanApplier.replace(
                  new Applied(
                      plan,
                      step,
                      current.viewers(),
                      current.placed(),
                      current.warnings(),
                      context));
            }
          });
      return;
    }
    HangingPlan prepared = HangingPlanApplier.prepare(plan, step);
    GuiExecutor.execute(
        () -> {
          if (activeOf(study) == current) {
            // the priors arrive while the user reads: no dialog comes with them
            new ActiveHanging.Ready(prepared, step, context, current.container().orElse(null))
                .hang(org.weasis.core.ui.editor.PromptPolicy.ACCEPT);
          }
        });
  }

  /** The series of the cells of a step, in the order of the cells; null for an empty cell. */
  static List<String> cellSeries(HangingPlan plan, int step) {
    List<String> series = new ArrayList<>();
    if (step >= 0 && step < plan.steps().size()) {
      for (CellPlan cell : plan.steps().get(step).cells()) {
        series.add(cell.series());
      }
    }
    return series;
  }
}
