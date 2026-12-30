/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.codec.hp;

import jakarta.json.JsonObject;
import jakarta.json.JsonObjectBuilder;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Sequence;
import org.dcm4che3.data.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.hp.HangingProtocolDocuments;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.core.api.util.LayeredDocument;
import org.weasis.core.api.util.LayeredEntries.Origin;
import org.weasis.core.ui.editor.image.ComponentGrid;
import org.weasis.core.ui.editor.image.DefaultView2d.ZoomType;
import org.weasis.core.ui.editor.image.HangingLayout;
import org.weasis.core.ui.editor.image.Justification;
import org.weasis.core.ui.editor.image.ViewState;
import org.weasis.core.ui.editor.image.ViewState.ViewData;
import org.weasis.core.ui.editor.image.ViewState.ViewPresentation;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.codec.hp.HangingPlan.Alternative;
import org.weasis.dicom.codec.hp.HangingPlan.CellPlan;
import org.weasis.dicom.codec.hp.HangingPlan.Derivation;
import org.weasis.dicom.codec.hp.HangingPlan.Match;
import org.weasis.dicom.codec.hp.HangingPlan.Step;
import org.weasis.dicom.codec.hp.HangingPlan.Unresolved;
import org.weasis.dicom.codec.hp.ProtocolJson.Document;
import org.weasis.dicom.codec.hp.WeasisExtensions.Derive;
import org.weasis.dicom.codec.hp.WeasisExtensions.Display;
import org.weasis.dicom.codec.hp.WeasisExtensions.DisplaySet;
import org.weasis.dicom.codec.hp.WeasisExtensions.Fusion;
import org.weasis.dicom.codec.hp.WeasisExtensions.ImageSet;
import org.weasis.dicom.codec.hp.WeasisExtensions.ViewerType;
import org.weasis.dicom.hp.AbstractPriorValue;
import org.weasis.dicom.hp.HPComparator;
import org.weasis.dicom.hp.HPDefinition;
import org.weasis.dicom.hp.HPDisplaySet;
import org.weasis.dicom.hp.HPImageBox;
import org.weasis.dicom.hp.HPImageSet;
import org.weasis.dicom.hp.HPScrollingGroup;
import org.weasis.dicom.hp.HPSelector;
import org.weasis.dicom.hp.HPTimeBasedImageSet;
import org.weasis.dicom.hp.HangingProtocol;
import org.weasis.dicom.hp.RelativeTime;
import org.weasis.dicom.hp.enums.ImageBoxLayoutType;
import org.weasis.dicom.macro.Code;
import org.weasis.dicom.ref.AnatomicBuilder;
import org.weasis.dicom.ref.AnatomicItem;
import org.weasis.dicom.ref.AnatomicRegion;

/**
 * Matches hanging protocols against the series of a study, in the three steps of the specification,
 * and produces a {@link HangingPlan}:
 *
 * <ol>
 *   <li><b>Protocol selection</b>: the candidates are the enabled protocols with a definition that
 *       applies to a series of the study (modality, anatomy, laterality); each one is scored by the
 *       specificity of that definition, the share of its current image sets that resolve and its
 *       level (user over group over site over built-in).
 *   <li><b>Image set resolution</b>: the DICOM selectors ({@code MATCH} / {@code NO_MATCH}) and the
 *       feature filters are hard; the feature preferences rank the series that pass, so the engine
 *       proposes the best candidate instead of failing when several match.
 *   <li><b>Display set filling</b>: each display set of a presentation group takes the best series
 *       of its image set that no other display set of the group shows; an empty display set keeps
 *       its cell as a placeholder ({@code MAINTAIN_LAYOUT}) or is removed ({@code ADAPT_LAYOUT}).
 * </ol>
 *
 * <p>The time-based image sets bind each image set to one study of the patient: the current study,
 * or a {@link PriorStudy} chosen by a relative time window from the current study date or by an
 * abstract prior rank; within the studies a set accepts, the most recent one with a matching series
 * wins.
 *
 * <p>A display set with a Display Set Patient Orientation gets the rotation and flip that turn the
 * Patient Orientation of its first image into the requested one (e.g. mirrored mammography views).
 */
public final class HangingEngine {

  private static final Logger LOGGER = LoggerFactory.getLogger(HangingEngine.class);

  /** The key of a protocol entry that disables it; absent means enabled. */
  public static final String ENABLED = "enabled"; // NON-NLS

  /** The reason of a prior image set when the patient has no prior study the set accepts. */
  static final String NO_PRIOR = "no prior study of the patient fits"; // NON-NLS

  /**
   * A protocol the engine may apply, with the layer it comes from.
   *
   * @param enabled false leaves the protocol out of the selection
   */
  public record Candidate(Document document, Origin origin, boolean enabled) {
    public Candidate {
      Objects.requireNonNull(document, "document");
    }

    /**
     * Whether the protocol hangs a study by itself; a protocol that does not stays a candidate: it
     * is ranked and offered, and applied when asked ({@link WeasisExtensions#automatic}).
     */
    public boolean automatic() {
      return document.weasis() == null || document.weasis().automatic();
    }

    public static Candidate of(Document document) {
      return new Candidate(document, Origin.BUILT_IN, true);
    }
  }

  /** A protocol that applies to the study, with its score. */
  public record ProtocolScore(Candidate candidate, double score, List<String> reasons) {
    public ProtocolScore {
      reasons = reasons == null ? List.of() : List.copyOf(reasons);
    }

    public Document document() {
      return candidate.document();
    }
  }

  /** The score of one series for one image set. */
  record Scored(StudySeries series, double score, Match match, List<String> reasons) {}

  /**
   * The candidates of one image set, best first, or why there are none.
   *
   * @param prior the prior study the candidates come from, null for the current study
   */
  record Resolution(
      HPImageSet imageSet, List<Scored> candidates, String unresolved, PriorStudy prior) {
    Resolution(HPImageSet imageSet, List<Scored> candidates, String unresolved) {
      this(imageSet, candidates, unresolved, null);
    }

    boolean isResolved() {
      return !candidates.isEmpty();
    }
  }

  private HangingEngine() {}

  // ---- protocols ---------------------------------------------------------------------------

  /** The protocols of every layer of {@link HangingProtocolDocuments#protocols()}. */
  public static List<Candidate> candidates() {
    return candidates(HangingProtocolDocuments.protocols());
  }

  static List<Candidate> candidates(LayeredDocument document) {
    List<Candidate> list = new ArrayList<>();
    for (LayeredDocument.Entry entry : document.entries()) {
      JsonObject json = entry.json();
      try {
        list.add(
            new Candidate(
                ProtocolJson.fromJson(json), entry.origin(), json.getBoolean(ENABLED, true)));
      } catch (RuntimeException e) {
        LOGGER.warn("Protocol {} is not readable: {}", entry.id(), e.getMessage());
      }
    }
    return list;
  }

  // ---- step 1: protocol selection ----------------------------------------------------------

  /**
   * The enabled protocols that apply to the study, best first. A protocol applies when one of its
   * definitions holds for a series of the study; a protocol without definition applies to
   * everything with the lowest specificity.
   */
  public static List<ProtocolScore> select(List<Candidate> protocols, List<StudySeries> study) {
    return select(protocols, study, List.of());
  }

  /**
   * The enabled protocols that apply to the study, best first, the time-based image sets drawing
   * from the given priors of the patient.
   *
   * @param priors the prior studies of the patient, most recent first (see {@link PriorStudy#of})
   */
  public static List<ProtocolScore> select(
      List<Candidate> protocols, List<StudySeries> study, List<PriorStudy> priors) {
    List<ProtocolScore> scores = new ArrayList<>();
    for (Candidate candidate : protocols) {
      if (!candidate.enabled()) {
        continue;
      }
      try {
        score(candidate, study, priors).ifPresent(scores::add);
      } catch (RuntimeException e) {
        // a protocol written by hand or by another application: the others still hang
        LOGGER.warn("Protocol {} cannot be evaluated, skipped", candidate.document().id(), e);
      }
    }
    scores.sort(Comparator.comparingDouble(ProtocolScore::score).reversed());
    return scores;
  }

  /**
   * The protocol that hangs a study by itself: the best of a ranking that applies automatically,
   * empty when every protocol of the ranking waits to be asked for.
   */
  public static Optional<ProtocolScore> automatic(List<ProtocolScore> ranking) {
    return ranking.stream().filter(s -> s.candidate().automatic()).findFirst();
  }

  /**
   * Whether a definition applies to a series, on the same values the image sets select on: the
   * features, which also read the series level and the frames, and which a provider or the user may
   * have corrected. The image as stored answers for what the features do not tell.
   */
  static boolean applies(HPDefinition definition, StudySeries series) {
    Attributes image = series.dataset();
    SeriesFeatures features = series.features();
    if (features == null) {
      return definition.appliesTo(image);
    }
    AnatomicRegion region = regionOf(features.anatomy());
    return definition.appliesTo(
        features.modality() == null ? image.getString(Tag.Modality) : features.modality(),
        region == null ? AnatomicRegion.read(image) : region,
        features.laterality() == null
            ? image.getString(Tag.ImageLaterality, image.getString(Tag.Laterality))
            : features.laterality());
  }

  private static AnatomicRegion regionOf(SeriesFeatures.Anatomy anatomy) {
    if (anatomy == null) {
      return null;
    }
    AnatomicItem part = AnatomicBuilder.getBodyPartFromCode(anatomy.code());
    String notation = anatomy.notation();
    if (part == null && notation != null) {
      part = AnatomicBuilder.getBodyPartFromLegacyCode(notation);
      if (part == null && notation.contains(":")) {
        part = AnatomicBuilder.getBodyPartFromCode(notation.substring(notation.indexOf(':') + 1));
      }
    }
    return part == null ? null : new AnatomicRegion(part);
  }

  static Optional<ProtocolScore> score(
      Candidate candidate, List<StudySeries> study, List<PriorStudy> priors) {
    HangingProtocol protocol = candidate.document().protocol();
    List<String> reasons = new ArrayList<>();
    double specificity = -1;
    List<HPDefinition> definitions = protocol.getHangingProtocolDefinitions();
    boolean lastResort = definitions.isEmpty();
    if (lastResort) {
      specificity = 0;
      reasons.add("no definition: applies to every study, as a last resort"); // NON-NLS
    } else {
      for (HPDefinition definition : definitions) {
        if (study.stream().anyMatch(s -> applies(definition, s))) {
          double value = specificity(definition);
          if (value > specificity) {
            specificity = value;
          }
        }
      }
      if (specificity < 0) {
        return Optional.empty();
      }
      reasons.add("definition applies, specificity " + (int) specificity); // NON-NLS
    }

    Map<Integer, Resolution> resolutions = resolveImageSets(candidate.document(), study, priors);
    long current = 0;
    long resolved = 0;
    long priorSets = 0;
    long priorsResolved = 0;
    for (Resolution r : resolutions.values()) {
      if (isCurrent(r.imageSet())) {
        current++;
        resolved += r.isResolved() ? 1 : 0;
      } else {
        priorSets++;
        priorsResolved += r.isResolved() ? 1 : 0;
      }
    }
    if (current > 0 && resolved == 0) {
      return Optional.empty(); // it would hang nothing
    }
    long required = 0;
    for (Map.Entry<Integer, Resolution> entry : resolutions.entrySet()) {
      ImageSet extension = candidate.document().weasis().imageSets().get(entry.getKey());
      if (extension == null || !extension.required()) {
        continue;
      }
      if (!entry.getValue().isResolved()) {
        return Optional.empty(); // the study lacks a kind of series the protocol is made for
      }
      required++;
    }
    if (required > 0 && !lastResort) {
      specificity += REQUIRED_WEIGHT * required;
      reasons.add(required + " required image sets resolve"); // NON-NLS
    }
    double share = current == 0 ? 1 : (double) resolved / current;
    reasons.add(resolved + " of " + current + " image sets resolve"); // NON-NLS
    // available priors favour a comparison protocol; missing ones cost nothing
    double priorBonus = priorSets == 0 ? 0 : 0.5 * priorsResolved / priorSets;
    if (priorSets > 0) {
      reasons.add(priorsResolved + " of " + priorSets + " prior image sets resolve"); // NON-NLS
    }
    double levelBonus = levelBonus(candidate.origin(), protocol.getHangingProtocolLevel());
    if (levelBonus > 0) {
      reasons.add("level " + levelName(candidate.origin(), protocol)); // NON-NLS
    }
    Integer screens = protocol.getNumberOfScreens();
    // a protocol that shows no image comes after every protocol that hangs the images of the study
    boolean besideImages =
        study.stream().anyMatch(s -> s.viewer() == null) && !showsImages(candidate.document());
    if (besideImages) {
      reasons.add("shows none of the image series of the study"); // NON-NLS
    }
    // a last resort scores below any protocol whose definition applies (specificity >= 1)
    double score =
        (besideImages ? share - 1 : lastResort ? share : specificity + 3 * share)
            + priorBonus
            + levelBonus
            - (screens != null && screens > 1 ? 0.05 : 0);
    return Optional.of(new ProtocolScore(candidate, score, reasons));
  }

  /** What a required image set that resolves adds to the specificity: as much as a modality. */
  static final double REQUIRED_WEIGHT = 2;

  /** Modality and anatomy weigh two, laterality and procedure codes one. */
  static double specificity(HPDefinition definition) {
    double value = 0;
    if (StringUtil.hasText(definition.getModality())) {
      value += 2;
    }
    if (!definition.getAnatomicRegionCode().isEmpty()) {
      value += 2;
    }
    if (StringUtil.hasText(definition.getLaterality())) {
      value += 1;
    }
    if (!definition.getProcedureCodes().isEmpty()) {
      value += 1;
    }
    return value;
  }

  private static double levelBonus(Origin origin, String level) {
    if (origin == Origin.USER) {
      return 0.3;
    }
    if (origin == Origin.SITE) {
      return "USER_GROUP".equalsIgnoreCase(level) ? 0.2 : 0.1; // NON-NLS
    }
    return 0;
  }

  private static String levelName(Origin origin, HangingProtocol protocol) {
    String level = protocol.getHangingProtocolLevel();
    return StringUtil.hasText(level)
        ? level.toLowerCase(Locale.ROOT)
        : origin.name().toLowerCase(Locale.ROOT);
  }

  // ---- step 2: image set resolution ----------------------------------------------------------

  /** The candidates of every image set of the protocol, by Image Set Number. */
  static Map<Integer, Resolution> resolveImageSets(
      Document document, List<StudySeries> study, List<PriorStudy> priors) {
    Map<Integer, Resolution> result = new LinkedHashMap<>();
    Map<Integer, Set<ViewerType>> viewers = viewersByImageSet(document);
    for (HPImageSet imageSet : document.protocol().getImageSets()) {
      int number = imageSet.getImageSetNumber();
      ImageSet extension = document.weasis().imageSets().get(number);
      Set<ViewerType> kinds = viewers.getOrDefault(number, Set.of());
      List<PriorStudy> shown = priors.stream().map(p -> shownBy(p, kinds)).toList();
      result.put(number, resolve(imageSet, extension, shownBy(study, kinds), shown));
    }
    return result;
  }

  /** The viewer types that show a series holding no image. */
  static final Set<ViewerType> NON_IMAGE_VIEWERS =
      EnumSet.of(
          ViewerType.WAVEFORM,
          ViewerType.SR,
          ViewerType.AUDIO,
          ViewerType.VIDEO,
          ViewerType.DOCUMENT);

  /**
   * Whether a display set of the protocol shows images: one that is not for a viewer of objects.
   */
  static boolean showsImages(Document document) {
    Map<Integer, Set<ViewerType>> viewers = viewersByImageSet(document);
    return viewers.isEmpty()
        || viewers.values().stream()
            .anyMatch(v -> v.isEmpty() || !NON_IMAGE_VIEWERS.containsAll(v));
  }

  /** The viewer types of the display sets of each image set, by Image Set Number. */
  static Map<Integer, Set<ViewerType>> viewersByImageSet(Document document) {
    Map<Integer, Set<ViewerType>> viewers = new HashMap<>();
    int position = 0;
    for (HPDisplaySet displaySet : document.protocol().getDisplaySets()) {
      position++;
      HPImageSet imageSet = displaySet.getImageSet();
      if (imageSet == null) {
        continue;
      }
      int number =
          displaySet.getDisplaySetNumber() == null ? position : displaySet.getDisplaySetNumber();
      DisplaySet extension = document.weasis().displaySets().get(number);
      viewers
          .computeIfAbsent(imageSet.getImageSetNumber(), k -> EnumSet.noneOf(ViewerType.class))
          .add(viewerOf(displaySet, extension));
    }
    return viewers;
  }

  /**
   * The series the viewers of an image set can show: a series that holds no image (a waveform, a
   * report, an audio object, a video, a document) is a candidate only for a display set of its own
   * viewer type, and an image series only where an image viewer shows the set. So a protocol made
   * for images never hangs a report in an image cell. A video that an image view plays is the
   * exception: it is a candidate for an image display set as well.
   */
  private static PriorStudy shownBy(PriorStudy prior, Set<ViewerType> viewers) {
    List<StudySeries> series = shownBy(prior.series(), viewers);
    return series.size() == prior.series().size()
        ? prior
        : new PriorStudy(prior.uid(), prior.date(), prior.rank(), series);
  }

  static List<StudySeries> shownBy(List<StudySeries> study, Set<ViewerType> viewers) {
    boolean images = viewers.isEmpty() || !NON_IMAGE_VIEWERS.containsAll(viewers);
    return study.stream()
        .filter(
            s ->
                s.viewer() == null
                    ? images
                    : viewers.contains(s.viewer()) || (images && s.playsInImageView()))
        .toList();
  }

  /**
   * Resolves an image set on the studies its time-based items accept, the most recent first: the
   * first study with a matching series binds the set.
   */
  static Resolution resolve(
      HPImageSet imageSet, ImageSet extension, List<StudySeries> study, List<PriorStudy> priors) {
    if (isCurrent(imageSet)) {
      return resolve(imageSet, extension, study);
    }
    LocalDateTime now = PriorStudy.dateOf(study);
    List<Attributes> items = timeBasedItems(imageSet);
    if (items.stream().anyMatch(HangingEngine::acceptsCurrent)) {
      Resolution resolution = resolve(imageSet, extension, study);
      if (resolution.isResolved()) {
        return resolution;
      }
    }
    String unresolved = NO_PRIOR;
    for (PriorStudy prior : priors) {
      if (items.stream().noneMatch(i -> accepts(i, prior, priors.size(), now))) {
        continue;
      }
      List<StudySeries> series = prior.series();
      if (extension != null && extension.sameAnatomy()) {
        series = sameAnatomy(series, study);
        if (series.isEmpty()) {
          unresolved =
              "no series of the anatomy of the current study in the prior of " // NON-NLS
                  + (prior.date() == null ? prior.uid() : prior.date().toLocalDate());
          continue;
        }
      }
      Resolution resolution = resolve(imageSet, extension, series);
      if (resolution.isResolved()) {
        return new Resolution(imageSet, resolution.candidates(), null, prior);
      }
      unresolved =
          resolution.unresolved()
              + " in the prior of " // NON-NLS
              + (prior.date() == null ? prior.uid() : prior.date().toLocalDate());
    }
    return new Resolution(imageSet, List.of(), unresolved);
  }

  /**
   * Whether a protocol has a prior image set that none of the loaded studies fills: the reason to
   * ask the archive of the study for the older studies of the patient.
   */
  public static boolean lacksPriors(
      Document document, List<StudySeries> study, List<PriorStudy> loaded) {
    return resolveImageSets(document, study, loaded).values().stream()
        .anyMatch(r -> !r.isResolved() && !isCurrent(r.imageSet()));
  }

  /**
   * The studies to fetch for the prior image sets no loaded study fills: for each of these sets,
   * the most recent study its time-based items accept among the ones that are not loaded. What a
   * study holds is not known before it is here, so a set may stay empty after the fetch.
   *
   * @param loaded the loaded priors, as the plan got them
   * @param known every prior the patient has, loaded or not, most recent first and ranked as one
   *     list ({@link PriorStudy#withKnown}); a study that is not loaded has no series
   * @return the Study Instance UIDs, in the order of the image sets
   */
  public static List<String> priorsToFetch(
      Document document, List<StudySeries> study, List<PriorStudy> loaded, List<PriorStudy> known) {
    Set<String> here = new HashSet<>();
    loaded.forEach(p -> here.add(p.uid()));
    LocalDateTime now = PriorStudy.dateOf(study);
    Set<String> fetch = new LinkedHashSet<>();
    for (Resolution resolution : resolveImageSets(document, study, loaded).values()) {
      if (resolution.isResolved() || isCurrent(resolution.imageSet())) {
        continue;
      }
      List<Attributes> items = timeBasedItems(resolution.imageSet());
      for (PriorStudy prior : known) {
        if (!here.contains(prior.uid())
            && items.stream().anyMatch(i -> accepts(i, prior, known.size(), now))) {
          fetch.add(prior.uid());
          break;
        }
      }
    }
    return List.copyOf(fetch);
  }

  /**
   * The series of a prior whose anatomy is the one of the current study: the same region, or a
   * region of the same group (a lung beside a chest). Nothing is excluded on a missing value: a
   * series without known anatomy stays, and every series stays when the current study has none.
   */
  static List<StudySeries> sameAnatomy(List<StudySeries> prior, List<StudySeries> current) {
    Set<String> regions = new HashSet<>();
    for (StudySeries series : current) {
      SeriesFeatures.Anatomy anatomy =
          series.features() == null ? null : series.features().anatomy();
      if (anatomy != null) {
        regions.add(anatomy.notation());
        regions.addAll(anatomy.groups());
      }
    }
    if (regions.isEmpty()) {
      return prior;
    }
    return prior.stream()
        .filter(
            series -> {
              SeriesFeatures.Anatomy anatomy =
                  series.features() == null ? null : series.features().anatomy();
              return anatomy == null
                  || regions.contains(anatomy.notation())
                  || anatomy.groups().stream().anyMatch(regions::contains);
            })
        .toList();
  }

  /** Whether a time-based item accepts the current study (a window starting at 0). */
  private static boolean acceptsCurrent(Attributes item) {
    HPTimeBasedImageSet timeBased = new HPTimeBasedImageSet(item);
    if (timeBased.hasAbstractPriorValue() || timeBased.hasAbstractPriorCode()) {
      return false;
    }
    // Relative Time (0072,0038) is US: 0 as the start of the window means now
    return !timeBased.hasRelativeTime() || item.getInt(Tag.RelativeTime, 0) == 0;
  }

  /**
   * Whether a time-based item accepts a prior: an Abstract Prior Value range of ranks (1 the most
   * recent prior, -1 the oldest), an Abstract Prior Code read by its meaning (most recent, oldest
   * or first, else any prior), or a Relative Time window before the current study date.
   */
  static boolean accepts(Attributes item, PriorStudy prior, int count, LocalDateTime now) {
    HPTimeBasedImageSet timeBased = new HPTimeBasedImageSet(item);
    if (timeBased.hasAbstractPriorValue()) {
      AbstractPriorValue value = timeBased.getAbstractPriorValue();
      int start = absoluteRank(value.getStart(), count);
      int end = absoluteRank(value.getEnd(), count);
      return prior.rank() >= Math.min(start, end) && prior.rank() <= Math.max(start, end);
    }
    if (timeBased.hasAbstractPriorCode()) {
      Code code = timeBased.getAbstractPriorCode();
      String meaning =
          code == null || code.getCodeMeaning() == null
              ? ""
              : code.getCodeMeaning().toLowerCase(Locale.ROOT);
      if (meaning.contains("recent")) { // NON-NLS
        return prior.rank() == 1;
      }
      if (meaning.contains("oldest") || meaning.contains("first")) { // NON-NLS
        return prior.rank() == count;
      }
      return true;
    }
    if (timeBased.hasRelativeTime()) {
      if (now == null || prior.date() == null) {
        return false;
      }
      RelativeTime window = relativeTime(timeBased).orElse(null);
      if (window == null) {
        return false;
      }
      ChronoUnit unit =
          window.getUnits() == null ? ChronoUnit.DAYS : window.getUnits().getChronoUnit();
      LocalDateTime latest = now.minus(window.getStart(), unit);
      LocalDateTime earliest = now.minus(window.getEnd(), unit);
      return !prior.date().isAfter(latest) && !prior.date().isBefore(earliest);
    }
    return false;
  }

  /** A rank from the most recent prior (1); a negative rank counts from the oldest (-1). */
  private static int absoluteRank(int rank, int count) {
    return rank < 0 ? count + 1 + rank : rank;
  }

  static Resolution resolve(HPImageSet imageSet, ImageSet extension, List<StudySeries> study) {
    List<FeatureSelector> selectors = extension == null ? List.of() : extension.selectors();
    List<FeatureSelector> preferences = selectors.stream().filter(s -> !s.isFilter()).toList();

    List<StudySeries> passing = new ArrayList<>();
    Map<StudySeries, List<String>> reasons = new HashMap<>();
    for (StudySeries series : study) {
      List<String> why = new ArrayList<>();
      if (passesDicomSelectors(imageSet, series, why) && passesFilters(selectors, series, why)) {
        passing.add(series);
        reasons.put(series, why);
      }
    }
    if (passing.isEmpty()) {
      return new Resolution(
          imageSet, List.of(), "no series matches " + describe(imageSet, extension)); // NON-NLS
    }

    Map<StudySeries, Double> preferenceScore = new HashMap<>();
    Map<StudySeries, Integer> satisfied = new HashMap<>();
    for (StudySeries series : passing) {
      preferenceScore.put(series, 0.0);
      satisfied.put(series, 0);
    }
    for (FeatureSelector preference : preferences) {
      if (preference.isNumeric()) {
        rankNumeric(preference, passing, preferenceScore, satisfied, reasons);
      } else {
        for (StudySeries series : passing) {
          if (preference.accepts(series.features())) {
            preferenceScore.merge(series, preference.weight(), Double::sum);
            satisfied.merge(series, 1, Integer::sum);
            reasons.get(series).add(preference.describe());
          }
        }
      }
    }

    List<Scored> scored = new ArrayList<>();
    for (StudySeries series : passing) {
      int hits = satisfied.get(series);
      Match match =
          preferences.isEmpty() || hits == preferences.size()
              ? Match.EXACT
              : hits > 0 ? Match.PREFERRED : Match.FALLBACK;
      double tieBreak =
          (FeatureSelector.isOriginal(series.features()) ? 0.01 : 0)
              + Math.min(0.009, series.imageCount() * 1e-5);
      scored.add(
          new Scored(series, preferenceScore.get(series) + tieBreak, match, reasons.get(series)));
    }
    scored.sort(Comparator.comparingDouble(Scored::score).reversed());
    return new Resolution(imageSet, scored, null);
  }

  /**
   * A numeric preference gives its weight to the best candidates and a share to the others. Equal
   * values get the same share, whatever the order the series came in: the share goes down with the
   * rank of the value among the different values.
   */
  private static void rankNumeric(
      FeatureSelector preference,
      List<StudySeries> passing,
      Map<StudySeries, Double> scores,
      Map<StudySeries, Integer> satisfied,
      Map<StudySeries, List<String>> reasons) {
    List<StudySeries> measured =
        passing.stream().filter(s -> preference.number(s.features()).isPresent()).toList();
    if (measured.isEmpty()) {
      return;
    }
    Comparator<StudySeries> order =
        Comparator.comparingDouble(s -> preference.number(s.features()).orElse(0.0));
    if (preference.prefer() == FeatureSelector.Extreme.MAX) {
      order = order.reversed();
    }
    List<StudySeries> ranked = measured.stream().sorted(order).toList();
    double best = preference.number(ranked.getFirst().features()).orElse(0.0);
    List<Double> values =
        ranked.stream().map(s -> preference.number(s.features()).orElse(0.0)).distinct().toList();
    for (StudySeries series : ranked) {
      double value = preference.number(series.features()).orElse(0.0);
      double share = 1 - (double) values.indexOf(value) / values.size();
      scores.merge(series, preference.weight() * share, Double::sum);
      if (value == best) {
        satisfied.merge(series, 1, Integer::sum);
        reasons.get(series).add(preference.describe() + ": " + value); // NON-NLS
      }
    }
  }

  /** The DICOM selectors, each honoured by its usage flag. */
  static boolean passesDicomSelectors(HPImageSet imageSet, StudySeries series, List<String> why) {
    for (HPSelector selector : imageSet.getImageSetSelectors()) {
      boolean matches;
      try {
        matches = selector.matches(series.dataset(), 0);
      } catch (RuntimeException e) {
        matches = false;
      }
      boolean exclude =
          "NO_MATCH".equalsIgnoreCase(selector.getImageSetSelectorUsageFlag()); // NON-NLS
      if (matches == exclude) {
        return false;
      }
      why.add((exclude ? "not " : "") + describe(selector)); // NON-NLS
    }
    return true;
  }

  static boolean passesFilters(
      List<FeatureSelector> selectors, StudySeries series, List<String> why) {
    for (FeatureSelector selector : selectors) {
      if (selector.isFilter()) {
        if (!selector.passes(series.features())) {
          return false;
        }
        why.add(selector.describe());
      }
    }
    return true;
  }

  /**
   * The time-based items of an image set: its sequence, or, for a set the model read from a dataset
   * (weasis-dicom-tools 5.35.1 builds it on the time-based item itself), its own attributes.
   */
  public static List<Attributes> timeBasedItems(HPImageSet imageSet) {
    Sequence items = imageSet.getTimeBasedImageSetsSequence();
    if (items != null && !items.isEmpty()) {
      List<Attributes> list = new ArrayList<>();
      items.forEach(list::add);
      return list;
    }
    Attributes own = imageSet.getAttributes();
    return own != null && own.contains(Tag.ImageSetSelectorCategory) ? List.of(own) : List.of();
  }

  /** Current unless every time-based item of the set is a prior. */
  static boolean isCurrent(HPImageSet imageSet) {
    List<Attributes> items = timeBasedItems(imageSet);
    if (items.isEmpty()) {
      return true;
    }
    for (Attributes item : items) {
      HPTimeBasedImageSet timeBased = new HPTimeBasedImageSet(item);
      if (timeBased.hasAbstractPriorValue() || timeBased.hasAbstractPriorCode()) {
        continue;
      }
      if (!timeBased.hasRelativeTime()
          || relativeTime(timeBased).map(RelativeTime::isCurrentTime).orElse(false)) {
        return true;
      }
    }
    return false;
  }

  /** The window of a time-based item, empty without or with unknown Relative Time Units. */
  private static Optional<RelativeTime> relativeTime(HPTimeBasedImageSet timeBased) {
    try {
      return Optional.ofNullable(timeBased.getRelativeTime());
    } catch (RuntimeException e) {
      return Optional.empty();
    }
  }

  private static String describe(HPSelector selector) {
    Attributes a = selector.getAttributes();
    Integer tag = selector.getSelectorAttribute();
    if (tag == null) {
      return "selector"; // NON-NLS
    }
    String keyword = org.dcm4che3.data.ElementDictionary.keywordOf(tag, null);
    String[] values = null;
    for (int t :
        new int[] {
          Tag.SelectorCSValue,
          Tag.SelectorLOValue,
          Tag.SelectorSHValue,
          Tag.SelectorUIValue,
          Tag.SelectorISValue,
          Tag.SelectorDSValue
        }) {
      if (a.contains(t)) {
        values = a.getStrings(t);
        break;
      }
    }
    return keyword + (values == null ? "" : " in " + List.of(values)); // NON-NLS
  }

  private static String describe(HPImageSet imageSet, ImageSet extension) {
    if (extension != null && extension.label() != null) {
      return extension.label();
    }
    List<Attributes> items = timeBasedItems(imageSet);
    if (!items.isEmpty()) {
      String label = new HPTimeBasedImageSet(items.getFirst()).getImageSetLabel();
      if (StringUtil.hasText(label)) {
        return label;
      }
    }
    return "image set " + imageSet.getImageSetNumber(); // NON-NLS
  }

  // ---- step 3: display set filling -----------------------------------------------------------

  /** Matches the best automatic protocol and plans it, empty when none applies by itself. */
  public static Optional<HangingPlan> match(List<Candidate> protocols, List<StudySeries> study) {
    return match(protocols, study, List.of());
  }

  /** Matches the best automatic protocol with the priors of the patient and plans it. */
  public static Optional<HangingPlan> match(
      List<Candidate> protocols, List<StudySeries> study, List<PriorStudy> priors) {
    return automatic(select(protocols, study, priors)).map(best -> plan(best, study, priors));
  }

  /** The plan of a scored protocol. */
  public static HangingPlan plan(ProtocolScore scored, List<StudySeries> study) {
    return plan(scored, study, List.of());
  }

  /** The plan of a scored protocol, the prior image sets drawing from the given priors. */
  public static HangingPlan plan(
      ProtocolScore scored, List<StudySeries> study, List<PriorStudy> priors) {
    return plan(scored.document(), study, priors, scored.score(), scored.reasons());
  }

  /** The plan of a protocol, whether it applies to the study or not. */
  public static HangingPlan plan(Document document, List<StudySeries> study) {
    return plan(document, study, List.of());
  }

  /** The plan of a protocol with the priors of the patient, whether it applies or not. */
  public static HangingPlan plan(
      Document document, List<StudySeries> study, List<PriorStudy> priors) {
    return plan(document, study, priors, 0, List.of());
  }

  private static HangingPlan plan(
      Document document,
      List<StudySeries> study,
      List<PriorStudy> priors,
      double score,
      List<String> reasons) {
    HangingProtocol protocol = document.protocol();
    Map<Integer, Resolution> resolutions = resolveImageSets(document, study, priors);
    boolean adapt =
        "ADAPT_LAYOUT".equalsIgnoreCase(protocol.getPartialDataDisplayHandling()); // NON-NLS
    Set<HPDisplaySet> scrolled = new HashSet<>();
    for (HPScrollingGroup group : protocol.getScrollingGroups()) {
      scrolled.addAll(group.getDisplaySets());
    }

    TreeMap<Integer, List<HPDisplaySet>> groups = new TreeMap<>();
    for (HPDisplaySet displaySet : protocol.getDisplaySets()) {
      Integer group = displaySet.getDisplaySetPresentationGroup();
      groups.computeIfAbsent(group == null ? 1 : group, g -> new ArrayList<>()).add(displaySet);
    }

    List<Step> steps = new ArrayList<>();
    Set<StudySeries> earlier = new HashSet<>();
    for (Map.Entry<Integer, List<HPDisplaySet>> entry : groups.entrySet()) {
      Set<StudySeries> shown = new HashSet<>();
      Step step =
          step(
              document,
              entry.getKey(),
              entry.getValue(),
              resolutions,
              adapt,
              scrolled,
              earlier,
              shown);
      earlier.addAll(shown);
      if (adapt && step.cells().isEmpty()) {
        continue; // ADAPT_LAYOUT: a step with nothing to show is skipped
      }
      steps.add(step);
      // the series a catch-all display set could not show continue over further steps
      List<HPDisplaySet> remaining =
          entry.getValue().stream().filter(d -> isRemaining(document, d)).toList();
      for (int more = 0; !remaining.isEmpty() && more < MAX_CONTINUATION_STEPS; more++) {
        shown.clear();
        Step next =
            step(document, entry.getKey(), remaining, resolutions, true, scrolled, earlier, shown);
        if (next.cells().isEmpty()) {
          break;
        }
        earlier.addAll(shown);
        steps.add(next);
      }
    }

    List<Unresolved> unresolved = new ArrayList<>();
    resolutions.forEach(
        (number, resolution) -> {
          if (!resolution.isResolved()) {
            unresolved.add(
                new Unresolved(
                    number,
                    describe(resolution.imageSet(), document.weasis().imageSets().get(number)),
                    resolution.unresolved()));
          }
        });
    return new HangingPlan(
        document.id(),
        ProtocolNames.name(document.id(), protocol.getHangingProtocolName()),
        protocol.getHangingProtocolLevel(),
        score,
        reasons,
        steps,
        unresolved);
  }

  /** The steps a catch-all display set may add to show what its first step could not. */
  static final int MAX_CONTINUATION_STEPS = 20;

  private static boolean isRemaining(Document document, HPDisplaySet displaySet) {
    Integer number = displaySet.getDisplaySetNumber();
    DisplaySet extension = number == null ? null : document.weasis().displaySets().get(number);
    return extension != null && extension.remaining();
  }

  /**
   * Plans one step.
   *
   * @param earlier the series the earlier steps show, which a {@code remaining} display set leaves
   *     out
   * @param used receives the series this step shows
   */
  private static Step step(
      Document document,
      int group,
      List<HPDisplaySet> displaySets,
      Map<Integer, Resolution> resolutions,
      boolean adapt,
      Set<HPDisplaySet> scrolled,
      Set<StudySeries> earlier,
      Set<StudySeries> used) {
    HangingProtocol protocol = document.protocol();
    List<CellPlan> cells = new ArrayList<>();
    HangingLayout.Builder layout = HangingLayout.builder();
    String synch = null;
    for (HPDisplaySet displaySet : displaySets) {
      HPImageSet imageSet = displaySet.getImageSet();
      int imageSetNumber = imageSet == null ? -1 : imageSet.getImageSetNumber();
      Resolution resolution = resolutions.get(imageSetNumber);
      int displaySetNumber =
          displaySet.getDisplaySetNumber() == null
              ? cells.size() + 1
              : displaySet.getDisplaySetNumber();
      DisplaySet extension = document.weasis().displaySets().get(displaySetNumber);
      ViewerType viewer = viewerOf(displaySet, extension);
      String label =
          ProtocolNames.label(
              document.id(), protocol.getHangingProtocolName(), displaySet.getDisplaySetLabel());
      if (synch == null) {
        synch = synchOf(displaySet, extension, scrolled);
      }
      Fused fused = fusedWith(extension, resolutions);
      if (extension != null && extension.onlyWith() != null) {
        Resolution needed = resolutions.get(extension.onlyWith());
        if (needed == null || !needed.isResolved()) {
          continue; // the cell has a meaning only beside the series of that image set
        }
      }

      if (resolution == null || !resolution.isResolved()) {
        String expected = resolution == null ? "no image set" : resolution.unresolved(); // NON-NLS
        CellPlan fallback =
            fallback(
                cells.size(),
                displaySetNumber,
                label,
                imageSetNumber,
                viewer,
                expected,
                extension,
                resolutions);
        if (fallback != null) {
          addCell(
              cells,
              layout,
              displaySet,
              extension,
              fallback,
              resolutions.get(extension.derive().imageSet()).candidates().getFirst().series(),
              fused);
          continue;
        }
        if (adapt) {
          continue; // ADAPT_LAYOUT removes the cell and the grid re-flows
        }
        addCell(
            cells,
            layout,
            displaySet,
            extension,
            new CellPlan(
                cells.size(),
                displaySetNumber,
                label,
                imageSetNumber,
                null,
                Match.EMPTY,
                0,
                viewer,
                List.of("expected: " + expected), // NON-NLS
                List.of(),
                null,
                0),
            null,
            null);
        continue;
      }

      boolean derives =
          extension != null && extension.derive() != null && !extension.derive().fallback();
      boolean sharing = extension != null && extension.shared();
      if (derives || fused != null || sharing) {
        // A deriving, fused or shared cell works on the best series of its image set, shown or
        // not by another cell
        Scored best =
            derives
                ? sourceOf(extension.derive(), resolution, resolutions)
                : resolution.candidates().getFirst();
        addCell(
            cells,
            layout,
            displaySet,
            extension,
            derived(
                new CellPlan(
                    cells.size(),
                    displaySetNumber,
                    label,
                    imageSetNumber,
                    best.series().uid(),
                    best.match(),
                    best.score(),
                    viewer,
                    best.reasons(),
                    alternatives(resolution, best),
                    studyOf(best.series(), resolution),
                    rankOf(resolution)),
                extension,
                resolutions),
            best.series(),
            fused);
        if (sharing) {
          used.add(best.series());
        }
        continue;
      }
      boolean remaining = extension != null && extension.remaining();
      List<Scored> fresh =
          resolution.candidates().stream()
              .filter(c -> !used.contains(c.series()))
              .filter(c -> !remaining || !earlier.contains(c.series()))
              .toList();
      Integer repeat = extension == null ? null : extension.repeat();
      int max = repeat == null ? 1 : repeat <= 0 ? Integer.MAX_VALUE : repeat;
      if (fresh.isEmpty()) {
        if (adapt || remaining) {
          continue; // nothing new to show: ADAPT_LAYOUT drops the cell
        }
        // every candidate is already shown by this step: show the best one again
        Scored shared = resolution.candidates().getFirst();
        List<String> reasons = new ArrayList<>();
        reasons.add("already shown by another cell of this step"); // NON-NLS
        reasons.addAll(shared.reasons());
        addCell(
            cells,
            layout,
            displaySet,
            extension,
            derived(
                new CellPlan(
                    cells.size(),
                    displaySetNumber,
                    label,
                    imageSetNumber,
                    shared.series().uid(),
                    Match.SHARED,
                    shared.score(),
                    viewer,
                    reasons,
                    alternatives(resolution, shared),
                    studyOf(shared.series(), resolution),
                    rankOf(resolution)),
                extension,
                resolutions),
            shared.series(),
            null);
        continue;
      }
      int shown = 0;
      for (Scored chosen : fresh) {
        if (shown++ >= max) {
          break;
        }
        used.add(chosen.series());
        addCell(
            cells,
            layout,
            displaySet,
            extension,
            derived(
                new CellPlan(
                    cells.size(),
                    displaySetNumber,
                    label,
                    imageSetNumber,
                    chosen.series().uid(),
                    chosen.match(),
                    chosen.score(),
                    viewer,
                    chosen.reasons(),
                    alternatives(resolution, chosen),
                    studyOf(chosen.series(), resolution),
                    rankOf(resolution)),
                extension,
                resolutions),
            chosen.series(),
            null);
      }
    }
    layout.grid(gridOf(document, group, cells.size())).synch(synch).select(cells.isEmpty() ? 0 : 1);
    for (CellPlan cell : cells) {
      // Each cell of runs or clips plays its own loop
      layout.cine(cell.cell(), startsCine(document, cell));
    }
    return new Step(
        group,
        protocol.getDisplaySetPresentationGroupDescription(group),
        PetLevel.align(linked(layout.build(), cells, protocol), cells, document, resolutions),
        cells);
  }

  /**
   * The layout with the link group of every 2D cell, when the scrolling groups of the protocol do
   * not link them all together: the cells of a scrolling group share an id, a cell in none has its
   * own, and a viewer scrolls a pane only with the panes of its id. A step whose 2D cells are all
   * in one group, or in none, names no group and follows the synchronization of the viewer.
   */
  static HangingLayout linked(
      HangingLayout layout, List<CellPlan> cells, HangingProtocol protocol) {
    Map<Integer, Integer> groupOf = new HashMap<>();
    List<HPScrollingGroup> groups = protocol.getScrollingGroups();
    for (int i = 0; i < groups.size(); i++) {
      for (HPDisplaySet displaySet : groups.get(i).getDisplaySets()) {
        if (displaySet.getDisplaySetNumber() != null) {
          groupOf.putIfAbsent(displaySet.getDisplaySetNumber(), i + 1);
        }
      }
    }
    Map<Integer, String> ids = new HashMap<>();
    boolean linked = false;
    for (CellPlan cell : cells) {
      if (cell.viewer() == ViewerType.VIEWER_2D) {
        Integer scrolling = groupOf.get(cell.displaySet());
        linked |= scrolling != null;
        ids.put(
            cell.cell(),
            scrolling == null ? "alone-" + cell.displaySet() : "group-" + scrolling); // NON-NLS
      }
    }
    if (!linked || new HashSet<>(ids.values()).size() < 2) {
      return layout;
    }
    List<HangingLayout.Cell> placed = new ArrayList<>();
    for (HangingLayout.Cell cell : layout.cells()) {
      String id = ids.get(cell.position());
      placed.add(
          id == null
              ? cell
              : cell.withPanes(
                  cell.panes().stream()
                      .map(
                          pane ->
                              new ViewState(
                                  pane.data(), pane.view().withLinkGroup(id), pane.blend()))
                      .toList()));
    }
    return new HangingLayout(layout.grid(), layout.synch(), layout.selected(), placed);
  }

  /** Whether the display set of a cell asks its stack to start playing. */
  private static boolean startsCine(Document document, CellPlan cell) {
    DisplaySet extension = document.weasis().displaySets().get(cell.displaySet());
    return extension != null
        && extension.display() != null
        && Boolean.TRUE.equals(extension.display().cine());
  }

  /** Appends the plan of a cell and the matching layout cell with its presentation. */
  /**
   * The series a derivation starts from: the best of the image set it names, else the best of the
   * display set's own.
   */
  private static Scored sourceOf(
      Derive derive, Resolution own, Map<Integer, Resolution> resolutions) {
    if (derive.imageSet() != null) {
      Resolution source = resolutions.get(derive.imageSet());
      if (source != null && source.isResolved()) {
        return source.candidates().getFirst();
      }
    }
    return own.candidates().getFirst();
  }

  /**
   * The cell a display set gets when its image set resolves nothing and its derivation is a
   * fallback: the series of the source image set, derived; null when nothing can be derived.
   */
  private static CellPlan fallback(
      int cell,
      int displaySetNumber,
      String label,
      int imageSetNumber,
      ViewerType viewer,
      String expected,
      DisplaySet extension,
      Map<Integer, Resolution> resolutions) {
    Derive derive = extension == null ? null : extension.derive();
    if (derive == null || !derive.fallback() || derive.imageSet() == null) {
      return null;
    }
    Resolution source = resolutions.get(derive.imageSet());
    if (source == null || !source.isResolved()) {
      return null;
    }
    Scored best = source.candidates().getFirst();
    List<String> reasons = new ArrayList<>();
    reasons.add("expected: " + expected); // NON-NLS
    reasons.add(
        "fallback: " // NON-NLS
            + derive.kind()
            + (derive.plane() == null ? "" : " " + derive.plane())
            + " from the series of image set "
            + derive.imageSet()); // NON-NLS
    return derived(
        new CellPlan(
            cell,
            displaySetNumber,
            label,
            imageSetNumber,
            best.series().uid(),
            Match.FALLBACK,
            best.score(),
            viewer,
            reasons,
            alternatives(source, best),
            studyOf(best.series(), source),
            rankOf(source)),
        extension,
        resolutions);
  }

  /**
   * The cell with the derivation its display set asks for: the best series of the mask image set is
   * the mask; without one the acquired series is shown and the reason says why. A kind without a
   * mask (a reformat) derives from the cell's series alone.
   */
  private static CellPlan derived(
      CellPlan cell, DisplaySet extension, Map<Integer, Resolution> resolutions) {
    Derive derive = extension == null ? null : extension.derive();
    if (derive == null || (derive.fallback() && cell.match() != Match.FALLBACK)) {
      // A fallback derivation is planned by fallback() alone: an acquired series wins
      return cell;
    }
    if (derive.maskImageSet() == null) {
      return cell.withDerivation(
          new Derivation(derive.kind(), cell.series(), 0, null, derive.factor(), derive.plane()),
          List.of(
              "derived: " // NON-NLS
                  + derive.kind()
                  + (derive.plane() == null ? "" : " " + derive.plane())
                  + " of the series")); // NON-NLS
    }
    Resolution mask = resolutions.get(derive.maskImageSet());
    if (mask == null || !mask.isResolved()) {
      return cell.withDerivation(
          null,
          List.of(
              "derivation " // NON-NLS
                  + derive.kind()
                  + " skipped: image set "
                  + derive.maskImageSet()
                  + " gives no mask, the acquired series is shown")); // NON-NLS
    }
    String maskUid = mask.candidates().getFirst().series().uid();
    if (maskUid.equals(cell.series())) {
      return cell.withDerivation(
          null,
          List.of(
              "derivation " // NON-NLS
                  + derive.kind()
                  + " skipped: the mask image set gives the same series")); // NON-NLS
    }
    return cell.withDerivation(
        new Derivation(
            derive.kind(), cell.series(), derive.maskImageSet(), maskUid, derive.factor()),
        List.of(
            "derived: " // NON-NLS
                + derive.kind()
                + " minus the series of image set "
                + derive.maskImageSet()));
  }

  /**
   * What a fused cell blends over its series.
   *
   * @param blend the overlay series and how it is blended, null when the cell stays alone
   * @param reason what the plan says of the fusion
   */
  record Fused(ViewState.Blend blend, String reason) {}

  /**
   * The fusion a display set asks for, null when it asks for none: the overlay is the best series
   * of the image set it names; without one the base is shown alone and the reason says why.
   */
  private static Fused fusedWith(DisplaySet extension, Map<Integer, Resolution> resolutions) {
    Fusion fusion =
        extension == null || extension.display() == null ? null : extension.display().fusion();
    if (fusion == null || fusion.overlay() == null) {
      return null;
    }
    Resolution overlay = resolutions.get(fusion.overlay());
    if (overlay == null || !overlay.isResolved()) {
      return new Fused(
          null,
          "fusion skipped: image set " // NON-NLS
              + fusion.overlay()
              + " gives no overlay, the base is shown alone"); // NON-NLS
    }
    JsonObjectBuilder params = JsonUtil.createObjectBuilder();
    if (StringUtil.hasText(fusion.colorMap())) {
      params.add("colorMap", fusion.colorMap()); // NON-NLS
    }
    if (fusion.opacity() != null) {
      params.add("overlayOpacity", Math.clamp(fusion.opacity(), 0.0, 1.0)); // NON-NLS
    }
    return new Fused(
        new ViewState.Blend(overlay.candidates().getFirst().series().uid(), params.build()),
        "fused: the series of image set " + fusion.overlay() + " as overlay"); // NON-NLS
  }

  private static void addCell(
      List<CellPlan> cells,
      HangingLayout.Builder layout,
      HPDisplaySet displaySet,
      DisplaySet extension,
      CellPlan cell,
      StudySeries series,
      Fused fused) {
    ViewState.Blend blend = fused == null ? null : fused.blend();
    CellPlan planned = cell;
    if (fused != null) {
      boolean same = blend != null && blend.overlay().equals(cell.series());
      if (same) {
        blend = null;
      }
      planned =
          cell.withReasons(
              List.of(
                  same
                      ? "fusion skipped: the overlay image set gives the same series" // NON-NLS
                      : fused.reason()));
    }
    ViewState state =
        viewState(cell.series(), series, planeOf(cell, series), displaySet, extension);
    layout.cell(
        new HangingLayout.Cell(
            cell.cell(),
            tiling(displaySet),
            List.of(blend == null ? state : new ViewState(state.data(), state.view(), blend))));
    cells.add(planned);
  }

  /**
   * The plane the cell shows: the plane of its reformat, else the orientation of its series; null
   * when unknown.
   */
  private static SeriesFeatures.Orientation planeOf(CellPlan cell, StudySeries series) {
    Derivation derivation = cell.derivation();
    if (derivation != null && derivation.plane() != null) {
      try {
        return SeriesFeatures.Orientation.valueOf(derivation.plane().toUpperCase(Locale.ROOT));
      } catch (IllegalArgumentException e) {
        return null;
      }
    }
    return series == null || series.features() == null ? null : series.features().orientation();
  }

  /** The Study Instance UID of a cell's series, from its dataset or the prior it comes from. */
  private static String studyOf(StudySeries series, Resolution resolution) {
    String uid = series.dataset().getString(Tag.StudyInstanceUID);
    if (uid == null && resolution.prior() != null) {
      uid = resolution.prior().uid();
    }
    return uid;
  }

  private static int rankOf(Resolution resolution) {
    return resolution.prior() == null ? 0 : resolution.prior().rank();
  }

  /** The other candidates of the image set, best first. */
  private static List<Alternative> alternatives(Resolution resolution, Scored chosen) {
    List<Alternative> alternatives = new ArrayList<>();
    for (Scored candidate : resolution.candidates()) {
      if (candidate != chosen) {
        alternatives.add(
            new Alternative(
                candidate.series().uid(), candidate.score(), candidate.series().describe()));
      }
    }
    return alternatives;
  }

  private static ViewerType viewerOf(HPDisplaySet displaySet, DisplaySet extension) {
    if (extension != null && extension.viewerType() != null) {
      return extension.viewerType();
    }
    String reformatting = displaySet.getReformattingOperationType();
    if ("MPR".equalsIgnoreCase(reformatting)) { // NON-NLS
      return ViewerType.MPR;
    }
    if ("3D_RENDERING".equalsIgnoreCase(reformatting)) { // NON-NLS
      return ViewerType.VOLUME_3D;
    }
    return ViewerType.VIEWER_2D;
  }

  private static HangingLayout.Tiling tiling(HPDisplaySet displaySet) {
    List<HPImageBox> boxes = displaySet.getImageBoxes();
    if (boxes.isEmpty()) {
      return null;
    }
    HPImageBox box = boxes.getFirst();
    // the typed getter refuses an absent Image Box Layout Type (type 1 in DICOM, lenient here)
    String type = box.getAttributes().getString(Tag.ImageBoxLayoutType);
    if (!ImageBoxLayoutType.TILED.name().equalsIgnoreCase(type)) {
      return null;
    }
    Integer cols = box.getImageBoxTileHorizontalDimension();
    Integer rows = box.getImageBoxTileVerticalDimension();
    int c = cols == null ? 1 : cols;
    int r = rows == null ? 1 : rows;
    return c == 1 && r == 1 ? null : new HangingLayout.Tiling(c, r);
  }

  /** The presentation of a cell: the display state by reference and the DICOM intent. */
  static ViewState viewState(String seriesUid, HPDisplaySet displaySet, DisplaySet extension) {
    return viewState(seriesUid, null, null, displaySet, extension);
  }

  /**
   * The presentation of a cell, with the rotation and flip that give the first image of the series
   * (may be null) the Display Set Patient Orientation; one view of a multi-view series starts on
   * its own image.
   */
  static ViewState viewState(
      String seriesUid,
      StudySeries series,
      SeriesFeatures.Orientation plane,
      HPDisplaySet displaySet,
      DisplaySet extension) {
    Attributes dataset = series == null ? null : series.dataset();
    Display display = extension == null ? null : extension.display();
    String sort = null;
    boolean inverse = false;
    List<HPComparator> sorting = displaySet.getSortingOperations();
    if (!sorting.isEmpty()) {
      Attributes a = sorting.getFirst().getAttributes();
      String category = a.getString(Tag.SortByCategory);
      Integer tag = sorting.getFirst().getSelectorAttribute();
      if ("ALONG_AXIS".equalsIgnoreCase(category)) { // NON-NLS
        sort = "slice-position"; // NON-NLS
      } else if ("BY_ACQ_TIME".equalsIgnoreCase(category)) { // NON-NLS
        sort = "acquisition-time"; // NON-NLS
      } else if (tag != null && tag == Tag.InstanceNumber) {
        sort = "instance"; // NON-NLS
      } else if (tag != null && tag == Tag.ContentTime) {
        sort = "content-time"; // NON-NLS
      } else if (tag != null && tag == Tag.DiffusionBValue) {
        sort = "b-value"; // NON-NLS
      }
      inverse = "DECREASING".equalsIgnoreCase(a.getString(Tag.SortingDirection)); // NON-NLS
    }
    ZoomType zoomType = ZoomType.BEST_FIT;
    if (display != null && display.zoomMode() != null) {
      try {
        zoomType = ZoomType.valueOf(display.zoomMode().toUpperCase(Locale.ROOT));
      } catch (IllegalArgumentException e) {
        zoomType = ZoomType.BEST_FIT;
      }
    } else if ("Y".equalsIgnoreCase(displaySet.getShowImageTrueSizeFlag())) { // NON-NLS
      zoomType = ZoomType.REAL;
    }
    DisplayOrientation.Framing framing =
        dataset == null
            ? DisplayOrientation.Framing.NONE
            : DisplayOrientation.framing(
                dataset.getStrings(Tag.PatientOrientation),
                displaySet.getAttributes().getStrings(Tag.DisplaySetPatientOrientation));
    ViewPresentation view =
        new ViewPresentation(
            display == null || (display.position() == null && display.phase() == null)
                ? null
                : new ViewState.Position(
                    display.position() == null ? 0 : display.position().relativeFor(plane),
                    null,
                    display.phase()),
            null,
            zoomType,
            0,
            0,
            0,
            framing.rotation(),
            framing.flip(),
            null,
            null,
            display == null ? null : display.preset(),
            display == null ? null : display.lutShape(),
            display == null ? null : display.colorMap(),
            "Y".equalsIgnoreCase(displaySet.getShowGrayscaleInverted()), // NON-NLS
            sort,
            inverse,
            Justification.of(
                displaySet.getAttributes().getString(Tag.DisplaySetHorizontalJustification),
                displaySet.getAttributes().getString(Tag.DisplaySetVerticalJustification)),
            display == null ? null : display.scaleGroup(),
            projectionOf(displaySet, display));
    ViewData data =
        seriesUid == null
            ? ViewData.NONE
            : series != null && series.isView()
                ? new ViewData(seriesUid, series.image(), series.instance(), null)
                : new ViewData(seriesUid, 0, firstOfInterest(series, display), null);
    return new ViewState(data, view);
  }

  /**
   * The image of interest a cell starts on: the first one of its series when the display asks for
   * it; null otherwise, the cell then starts where its relative position says.
   */
  static String firstOfInterest(StudySeries series, Display display) {
    if (series == null
        || display == null
        || display.position() == null
        || !display.position().interest()
        || series.features() == null
        || series.features().interest() == null) {
      return null;
    }
    return series.features().interest().first();
  }

  /**
   * The slab projection of a 2D cell: a {@code SLAB} Reformatting Operation Type, or the Weasis
   * {@code projection} extension; the thickness is the Reformatting Thickness unless the extension
   * gives one, the rendering is the extension's mode, a plain slab being a mean.
   */
  private static ViewState.Projection projectionOf(HPDisplaySet displaySet, Display display) {
    WeasisExtensions.Projection extension = display == null ? null : display.projection();
    boolean slab = "SLAB".equalsIgnoreCase(displaySet.getReformattingOperationType()); // NON-NLS
    if (extension == null && !slab) {
      return null;
    }
    Double thickness =
        extension != null && extension.thickness() != null
            ? extension.thickness()
            : displaySet.getReformattingThickness();
    String mode = extension == null ? null : extension.mode();
    if (mode == null) {
      // Departs from PS3.3 C.23.4: Three-D Rendering Type belongs to 3D_RENDERING only, but a
      // SLAB that carries one is read as the rendering of the slab rather than ignored
      String[] rendering = displaySet.get3DRenderingType();
      mode = rendering == null || rendering.length == 0 ? null : rendering[0];
    }
    return new ViewState.Projection(projectionType(mode), null, thickness);
  }

  public static String projectionType(String mode) {
    if (mode == null) {
      return "MEAN"; // NON-NLS
    }
    return switch (mode.toUpperCase(Locale.ROOT)) {
      case "MIP", "MAX", "MAXIMUM" -> "MAX"; // NON-NLS
      case "MINIP", "MIN", "MINIMUM" -> "MIN"; // NON-NLS
      default -> "MEAN"; // NON-NLS
    };
  }

  private static String synchOf(
      HPDisplaySet displaySet, DisplaySet extension, Set<HPDisplaySet> scrolled) {
    if (extension != null && extension.display() != null && extension.display().synch() != null) {
      return extension.display().synch();
    }
    return scrolled.contains(displaySet) ? "stack" : null; // NON-NLS
  }

  /**
   * The grid of a reading step: the one the protocol names for its presentation group when it holds
   * the cells hung, else the grid derived from their number. A grid with merged cells or sizes is
   * meant for the cells the protocol declares, so it is left when the study drops or repeats some.
   */
  static String gridOf(Document document, int group, int cells) {
    String named = document.weasis().layouts().get(group);
    // a step that names no grid takes the one the positions of its image boxes describe
    String asked =
        named != null
            ? named
            : namesScreens(document, group)
                ? null // the positions then spread the step over the strips of its screens
                : ImageBoxPositions.askedGrid(document.protocol(), group).orElse(null);
    long declared =
        document.protocol().getDisplaySets().stream()
            .filter(
                ds ->
                    ds.getDisplaySetPresentationGroup() != null
                        && ds.getDisplaySetPresentationGroup() == group)
            .count();
    return fittingGrid(asked, cells, (int) declared);
  }

  /** Whether a display set of a step names the screen it opens on. */
  private static boolean namesScreens(Document document, int group) {
    List<HPDisplaySet> displaySets = document.protocol().getDisplaySets();
    for (int i = 0; i < displaySets.size(); i++) {
      HPDisplaySet displaySet = displaySets.get(i);
      Integer g = displaySet.getDisplaySetPresentationGroup();
      Integer number = displaySet.getDisplaySetNumber();
      DisplaySet extension = document.weasis().displaySets().get(number == null ? i + 1 : number);
      if ((g == null ? 1 : g) == group
          && extension != null
          && !ImageBoxPositions.roleOf(extension.screen()).isEmpty()) {
        return true;
      }
    }
    return false;
  }

  /**
   * The grid that many cells are hung in: the asked one when it holds them, a grid with merged
   * cells or sizes only when they are all the cells it was declared for, else the derived grid.
   *
   * @param asked the id of the grid asked for, null for none
   * @param cells the cells hung
   * @param declared the cells the grid was asked for
   */
  public static String fittingGrid(String asked, int cells, int declared) {
    if (asked != null) {
      java.util.regex.Matcher plain = ImageBoxPositions.PLAIN_GRID.matcher(asked);
      if (plain.matches()) {
        int rows = Integer.parseInt(plain.group(1));
        int cols = Integer.parseInt(plain.group(2));
        if (rows >= 1 && cols >= 1 && rows * cols >= cells && rows <= 8 && cols <= 8) {
          return asked;
        }
      } else {
        ComponentGrid grid = ComponentGrid.parse(asked).orElse(null);
        if (grid != null
            && grid.components().isEmpty()
            && cells == declared
            && grid.cellCount() >= cells) {
          return grid.id();
        }
      }
    }
    return gridFor(cells);
  }

  /** The grid id of the 2D viewer for that many cells, rows first. */
  public static String gridFor(int cells) {
    if (cells <= 1) {
      return "1x1"; // NON-NLS
    }
    if (cells == 2) {
      return "1x2"; // NON-NLS
    }
    if (cells == 3) {
      return "1x3"; // NON-NLS
    }
    if (cells == 4) {
      return "2x2"; // NON-NLS
    }
    if (cells <= 6) {
      return "2x3"; // NON-NLS
    }
    if (cells <= 8) {
      return "2x4"; // NON-NLS
    }
    int rows = (int) Math.ceil(Math.sqrt(cells));
    int cols = (int) Math.ceil((double) cells / rows);
    return rows + "x" + cols; // NON-NLS
  }
}
