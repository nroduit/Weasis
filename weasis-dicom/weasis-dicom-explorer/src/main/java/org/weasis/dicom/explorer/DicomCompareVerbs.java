/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer;

import jakarta.json.JsonArrayBuilder;
import jakarta.json.JsonObjectBuilder;
import java.util.BitSet;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import org.dcm4che3.data.Tag;
import org.weasis.core.api.command.CommandContext;
import org.weasis.core.api.command.CommandFailure;
import org.weasis.core.api.command.ImageIndex;
import org.weasis.core.api.command.ResultSchema;
import org.weasis.core.api.command.Returns;
import org.weasis.core.api.command.Since;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.media.data.IdentityMask;
import org.weasis.core.api.media.data.MediaElement;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.compare.AttributeDifference;
import org.weasis.dicom.codec.compare.AttributeMask;
import org.weasis.dicom.codec.compare.AttributePath;
import org.weasis.dicom.codec.compare.AttributeVariation;
import org.weasis.dicom.codec.compare.AttributeVariation.Range;
import org.weasis.dicom.codec.compare.AttributeVariation.ValueCount;
import org.weasis.dicom.codec.compare.ComparisonRules;
import org.weasis.dicom.codec.compare.ComparisonScope;
import org.weasis.dicom.codec.compare.Content;
import org.weasis.dicom.codec.compare.DifferenceClass;
import org.weasis.dicom.codec.compare.ElementValue;
import org.weasis.dicom.codec.compare.ImagePairing;
import org.weasis.dicom.codec.compare.PatientConsistency.Agreement;
import org.weasis.dicom.codec.compare.PatientConsistency.Row;
import org.weasis.dicom.codec.compare.PatientConsistency.ValueInStudies;
import org.weasis.dicom.codec.compare.SeriesComparison;
import org.weasis.dicom.codec.compare.SeriesMatcher.Pair;
import org.weasis.dicom.codec.compare.SeriesProfile;
import org.weasis.dicom.codec.compare.SeriesProfiles;
import org.weasis.dicom.explorer.compare.MetadataComparisons;
import org.weasis.dicom.explorer.compare.MetadataComparisons.PatientCheck;
import org.weasis.dicom.explorer.compare.MetadataComparisons.RelatedPatient;
import org.weasis.dicom.explorer.compare.MetadataComparisons.StudyComparison;
import org.weasis.dicom.explorer.items.StudyContents;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/** The verbs of the {@code dicom} namespace that compare attributes. */
final class DicomCompareVerbs {

  /** A longer value is cut in the answer; it is compared whole. */
  private static final int MAX_TEXT = 1024;

  /** The values and the images listed for an attribute. */
  private static final int MAX_LISTED = 20;

  private DicomCompareVerbs() {}

  /** Writes the differences and counts those that are not written. */
  private static final class Writer {
    private final ComparisonScope scope;
    private final boolean all;
    private final boolean remote = CommandContext.current().isRemote();
    private final Map<DifferenceClass, Integer> folded = new EnumMap<>(DifferenceClass.class);
    private final Set<AttributePath> hidden = new HashSet<>();

    Writer(ComparisonScope scope, boolean all) {
      this.scope = scope;
      this.all = all;
    }

    /** Never tells whether an attribute the identity policy removes is equal on both sides. */
    private boolean isHidden(AttributePath path) {
      boolean unclassified =
          remote
              && path.steps().stream()
                  .anyMatch(
                      s -> DicomModelCommands.UNCLASSIFIED_IDENTITY_KEYWORDS.contains(s.keyword()));
      if (unclassified || AttributeMask.isHidden(path)) {
        hidden.add(path);
        return true;
      }
      return false;
    }

    private boolean isFolded(DifferenceClass type) {
      // the private attributes are not exposed to a remote caller, as in dicom:tag
      if (type == DifferenceClass.PRIVATE && remote) {
        return true;
      }
      return !all && type.isFoldedByDefault(scope);
    }

    JsonArrayBuilder differences(Collection<AttributeDifference> differences) {
      JsonArrayBuilder list = JsonUtil.createArrayBuilder();
      for (AttributeDifference d : differences) {
        if (isHidden(d.path()) || d.isEqual()) {
          continue;
        }
        if (isFolded(d.type())) {
          folded.merge(d.type(), 1, Integer::sum);
          continue;
        }
        JsonObjectBuilder json = attribute(d.path());
        json.add("vr", d.vr().name()); // NON-NLS
        json.add("state", d.state().name().toLowerCase(Locale.ROOT).replace('_', '-')); // NON-NLS
        json.add("class", d.type().id()); // NON-NLS
        json.add("topic", d.topic().id()); // NON-NLS
        addContent(json, "reference", d.path(), d.reference()); // NON-NLS
        addContent(json, "compared", d.path(), d.compared()); // NON-NLS
        list.add(json);
      }
      return list;
    }

    JsonArrayBuilder variations(Collection<AttributeVariation> variations, boolean odd) {
      JsonArrayBuilder list = JsonUtil.createArrayBuilder();
      for (AttributeVariation v : variations) {
        DifferenceClass type = ComparisonRules.getInstance().classOf(v);
        if (isHidden(v.path())) {
          continue;
        }
        if (isFolded(type)) {
          folded.merge(type, 1, Integer::sum);
          continue;
        }
        JsonObjectBuilder json = attribute(v.path());
        json.add("vr", v.vr().name()); // NON-NLS
        json.add("class", type.id()); // NON-NLS
        summary(json, v);
        if (odd) {
          json.add("images", images(v.oddObjects())); // NON-NLS
        }
        list.add(json);
      }
      return list;
    }

    void finish(JsonObjectBuilder json) {
      JsonObjectBuilder counts = JsonUtil.createObjectBuilder();
      folded.forEach((type, count) -> counts.add(type.id(), count.intValue()));
      json.add("folded", counts); // NON-NLS
      json.add("hiddenByIdentityPolicy", hidden.size()); // NON-NLS
    }
  }

  private static JsonObjectBuilder attribute(AttributePath path) {
    JsonObjectBuilder json = JsonUtil.createObjectBuilder();
    json.add("path", path.toString()); // NON-NLS
    String keyword = path.leaf().keyword();
    if (!keyword.isEmpty()) {
      json.add("keyword", keyword); // NON-NLS
    }
    return json;
  }

  private static void addContent(
      JsonObjectBuilder json, String key, AttributePath path, Content content) {
    switch (content) {
      case null -> json.addNull(key);
      case ElementValue value -> json.add(key, text(path, value));
      case AttributeVariation variation -> {
        JsonObjectBuilder summary = JsonUtil.createObjectBuilder();
        summary(summary, variation);
        json.add(key, summary);
      }
    }
  }

  private static String text(AttributePath path, ElementValue value) {
    if (value.isBinary() && !value.isEmpty()) {
      return "binary of " + value.byteLength() + " byte(s)"; // NON-NLS
    }
    String text = AttributeMask.text(path, value).orElse("");
    return text.length() > MAX_TEXT ? text.substring(0, MAX_TEXT) + "…" : text;
  }

  private static void summary(JsonObjectBuilder json, AttributeVariation v) {
    json.add("distinct", v.distinct()); // NON-NLS
    if (v.more()) {
      json.add("moreValues", true); // NON-NLS
    }
    if (!v.missing().isEmpty()) {
      json.add("missing", v.missing().cardinality()); // NON-NLS
    }
    Range range = v.range();
    if (range != null && AttributeMask.isKept(v.path())) {
      json.add("min", range.min()); // NON-NLS
      json.add("max", range.max()); // NON-NLS
      if (range.step() > 0) {
        json.add("step", range.step()); // NON-NLS
      }
      return;
    }
    JsonArrayBuilder values = JsonUtil.createArrayBuilder();
    for (ValueCount value : v.values().stream().limit(MAX_LISTED).toList()) {
      values.add(
          JsonUtil.createObjectBuilder()
              .add("value", text(v.path(), value.value())) // NON-NLS
              .add("count", value.count())); // NON-NLS
    }
    json.add("values", values); // NON-NLS
  }

  /** The image numbers, from 1. */
  private static JsonArrayBuilder images(BitSet objects) {
    JsonArrayBuilder list = JsonUtil.createArrayBuilder();
    objects.stream().limit(MAX_LISTED).forEach(i -> list.add(i + 1));
    return list;
  }

  private static JsonObjectBuilder seriesJson(MediaSeries<?> series) {
    JsonObjectBuilder json = JsonUtil.createObjectBuilder();
    DicomModelCommands.put(json, "series", DicomModelCommands.seriesUid(series)); // NON-NLS
    DicomModelCommands.put(
        json, "seriesNumber", TagD.getTagValue(series, Tag.SeriesNumber, Integer.class)); // NON-NLS
    DicomModelCommands.put(
        json,
        "seriesDescription", // NON-NLS
        DicomModelCommands.text(series, Tag.SeriesDescription));
    json.add("imageCount", SeriesProfiles.objectsOf(series).size()); // NON-NLS
    return json;
  }

  private static MediaSeries<?> series(DicomModel model, SeriesUid uid) {
    return GuiExecutor.invokeAndRethrow(() -> DicomModelCommands.findSeries(model, uid.value()));
  }

  private static ResultSchema.Builder withCounts(ResultSchema.Builder schema) {
    return schema
        .field(
            "folded",
            "object",
            "differences not listed, counted by class (identifier, date-time, private...)") // NON-NLS
        .field(
            "hiddenByIdentityPolicy",
            int.class,
            "attributes the identity policy hides, equal or not"); // NON-NLS
  }

  @Command(
      name = "compare",
      description =
          "Compares the DICOM attributes of two series, or of two images when an image number is"
              + " given. Two series are compared by what is constant in each one (how they were"
              + " acquired). Identifiers, dates and private attributes always differ: they are"
              + " counted, not listed, unless --all is given.")
  @Since("5.0")
  static class Compare extends DicomModelCommands.Verb implements Returns {
    @Option(
        names = "--series",
        required = true,
        paramLabel = "<series-uid>",
        description = "The reference: Series Instance UID (or series id) from 'dicom:list'.")
    SeriesUid reference;

    @Option(
        names = "--with",
        required = true,
        paramLabel = "<series-uid>",
        description = "The series to compare; the reference itself to compare two of its images.")
    SeriesUid compared;

    @Option(
        names = "--image",
        paramLabel = "<image-index>",
        description =
            "Compares images: the image of the reference, from 1. Without --with-image, the image"
                + " that faces it (same position, else same view, else same rank).")
    ImageIndex image;

    @Option(
        names = "--with-image",
        paramLabel = "<image-index>",
        description = "The image of the compared series, from 1; needs --image.")
    ImageIndex withImage;

    @Option(names = "--all", description = "Lists the expected differences too.")
    boolean all;

    @Override
    public ResultSchema result() {
      return withCounts(
              ResultSchema.of()
                  .field("scope", String.class, "series or images") // NON-NLS
                  .field("reference", "object", "the reference series, and its image") // NON-NLS
                  .field("compared", "object", "the compared series, and its image") // NON-NLS
                  .field(
                      "pairing",
                      String.class,
                      "why the images face each other: position, view or rank") // NON-NLS
                  .field("sameStudy", boolean.class, "whether both belong to one study") // NON-NLS
                  .field(
                      "differences",
                      "array",
                      "the attributes that differ, constant in each series") // NON-NLS
                  .field(
                      "differences[].path",
                      String.class,
                      "the tag, with the sequence items that hold it") // NON-NLS
                  .field("differences[].keyword", String.class, "the DICOM keyword") // NON-NLS
                  .field(
                      "differences[].state",
                      String.class,
                      "different, only-reference, only-compared or empty") // NON-NLS
                  .field("differences[].reference", String.class, "the reference value") // NON-NLS
                  .field("differences[].compared", String.class, "the compared value") // NON-NLS
                  .field(
                      "constantOnOneSide",
                      "array",
                      "one value in one series, several in the other") // NON-NLS
                  .field(
                      "varyingInBoth",
                      "array",
                      "attributes that vary in both series, over other values")) // NON-NLS
          .build();
    }

    @Override
    protected void run() {
      if (withImage != null && image == null) {
        throw invalid("--with-image needs --image");
      }
      MediaSeries<?> a = series(parent.model, reference);
      MediaSeries<?> b = series(parent.model, compared);
      if (image == null && a == b) {
        throw invalid("Give two series, or --image and --with-image for two images of one series");
      }
      print(
          IdentityMask.callForCommand(
              () -> (image == null ? seriesAnswer(a, b) : imageAnswer(a, b)).build().toString()));
    }

    private JsonObjectBuilder seriesAnswer(MediaSeries<?> a, MediaSeries<?> b) {
      SeriesComparison result = MetadataComparisons.series(a, b, () -> false, _ -> {});
      Writer writer = new Writer(ComparisonScope.SERIES, all);
      JsonObjectBuilder json =
          JsonUtil.createObjectBuilder()
              .add("scope", "series") // NON-NLS
              .add("reference", seriesJson(a)) // NON-NLS
              .add("compared", seriesJson(b)) // NON-NLS
              .add("sameStudy", result.sameStudy()) // NON-NLS
              .add("differences", writer.differences(result.settings())) // NON-NLS
              .add("constantOnOneSide", writer.differences(result.mixed())) // NON-NLS
              .add("varyingInBoth", writer.differences(result.varying())); // NON-NLS
      writer.finish(json);
      return json;
    }

    private JsonObjectBuilder imageAnswer(MediaSeries<?> a, MediaSeries<?> b) {
      MediaElement shown = imageOf(a, image, "--image"); // NON-NLS
      ImagePairing pairing = null;
      MediaElement facing;
      if (withImage != null) {
        facing = imageOf(b, withImage, "--with-image"); // NON-NLS
      } else {
        if (a == b) {
          throw invalid("Give --with-image to compare two images of one series");
        }
        pairing =
            ImagePairing.find(shown, a, b)
                .orElseThrow(
                    () ->
                        new IllegalArgumentException("No image faces this one: give --with-image"));
        facing = pairing.image();
      }
      int facingNumber = pairing == null ? withImage.value() : pairing.index() + 1;
      Writer writer = new Writer(ComparisonScope.OBJECTS, all);
      JsonObjectBuilder json =
          JsonUtil.createObjectBuilder()
              .add("scope", "images") // NON-NLS
              .add("reference", seriesJson(a).add("image", image.value())) // NON-NLS
              .add("compared", seriesJson(b).add("image", facingNumber)); // NON-NLS
      if (pairing != null) {
        json.add("pairing", pairing.rule().name().toLowerCase(Locale.ROOT)); // NON-NLS
      }
      json.add(
          "differences", writer.differences(MetadataComparisons.objects(shown, facing))); // NON-NLS
      writer.finish(json);
      return json;
    }

    private static MediaElement imageOf(MediaSeries<?> series, ImageIndex index, String option) {
      List<MediaElement> objects = SeriesProfiles.objectsOf(series);
      if (index.toOffset() >= objects.size()) {
        throw new IllegalArgumentException(
            option + " out of range: " + index + " (" + objects.size() + " images)"); // NON-NLS
      }
      return objects.get(index.toOffset());
    }
  }

  @Command(
      name = "variation",
      description =
          "What changes inside a series: how many attributes are the same in every image, those"
              + " that vary with their values, and the images that depart from nearly all the"
              + " others on an attribute.")
  @Since("5.0")
  static class Variation extends DicomModelCommands.Verb implements Returns {
    @Option(
        names = "--series",
        required = true,
        paramLabel = "<series-uid>",
        description = "Series Instance UID (or series id) from 'dicom:list'.")
    SeriesUid seriesUid;

    @Option(names = "--all", description = "Lists the expected variations too.")
    boolean all;

    @Override
    public ResultSchema result() {
      return withCounts(
              ResultSchema.of()
                  .field("target", "object", "the series") // NON-NLS
                  .field(
                      "constant",
                      int.class,
                      "attributes with one value in all the images") // NON-NLS
                  .field(
                      "varying",
                      "array",
                      "attributes with several values, with min, max and step") // NON-NLS
                  .field(
                      "odd",
                      "array",
                      "attributes nearly all the images agree on, with the other images") // NON-NLS
                  .field("odd[].images", "array", "the odd images, from 1") // NON-NLS
                  .field("unread", int.class, "images whose header cannot be read")) // NON-NLS
          .build();
    }

    @Override
    protected void run() {
      MediaSeries<?> series = series(parent.model, seriesUid);
      print(IdentityMask.callForCommand(() -> answer(series)));
    }

    private String answer(MediaSeries<?> series) {
      SeriesProfile profile = SeriesProfiles.of(series, () -> false, _ -> {});
      Writer writer = new Writer(ComparisonScope.SERIES, all);
      JsonObjectBuilder json =
          JsonUtil.createObjectBuilder()
              .add("target", seriesJson(series)) // NON-NLS
              .add("constant", profile.constant().size()) // NON-NLS
              .add("varying", writer.variations(profile.varying(), false)) // NON-NLS
              .add("odd", writer.variations(profile.odd(), true)) // NON-NLS
              .add("unread", profile.unread()); // NON-NLS
      writer.finish(json);
      return json.build().toString();
    }
  }

  @Command(
      name = "compare-studies",
      description =
          "Compares two studies: the attributes that tell how they were made, and their series"
              + " matched by kind (modality, plane, kernel or weighting, contrast, thickness)."
              + " A matched pair is then compared with 'dicom:compare'.")
  @Since("5.0")
  static class CompareStudies extends DicomModelCommands.Verb implements Returns {
    @Option(
        names = "--study",
        required = true,
        paramLabel = "<study-uid>",
        description = "The reference: Study Instance UID from 'dicom:list'.")
    StudyUid reference;

    @Option(
        names = "--with-study",
        required = true,
        paramLabel = "<study-uid>",
        description = "The study to compare.")
    StudyUid compared;

    @Override
    public ResultSchema result() {
      return withCounts(
              ResultSchema.of()
                  .field("differences", "array", "study attributes that differ") // NON-NLS
                  .field("series", "array", "the series of both studies") // NON-NLS
                  .field("series[].kind", String.class, "what the matched series share") // NON-NLS
                  .field(
                      "series[].reference",
                      "object",
                      "the series of the reference study, absent when it has none") // NON-NLS
                  .field(
                      "series[].compared",
                      "object",
                      "the series of the other study, absent when it has none")) // NON-NLS
          .build();
    }

    @Override
    protected void run() {
      if (reference.value().equals(compared.value())) {
        throw invalid("Give two different studies");
      }
      MediaSeriesGroup a = study(reference);
      MediaSeriesGroup b = study(compared);
      print(IdentityMask.callForCommand(() -> answer(a, b)));
    }

    private MediaSeriesGroup study(StudyUid uid) {
      return GuiExecutor.invokeAndRethrow(
          () -> DicomModelCommands.findStudy(parent.model, uid.value()));
    }

    private String answer(MediaSeriesGroup a, MediaSeriesGroup b) {
      StudyComparison result = MetadataComparisons.studies(parent.model, a, b);
      Writer writer = new Writer(ComparisonScope.STUDIES, false);
      JsonArrayBuilder rows = JsonUtil.createArrayBuilder();
      for (Pair<DicomSeries> pair : result.series()) {
        JsonObjectBuilder row = JsonUtil.createObjectBuilder().add("kind", pair.kind()); // NON-NLS
        if (pair.reference() != null) {
          row.add("reference", seriesJson(pair.reference())); // NON-NLS
        }
        if (pair.compared() != null) {
          row.add("compared", seriesJson(pair.compared())); // NON-NLS
        }
        rows.add(row);
      }
      JsonObjectBuilder json =
          JsonUtil.createObjectBuilder()
              .add("differences", writer.differences(result.attributes())) // NON-NLS
              .add("series", rows); // NON-NLS
      writer.finish(json);
      return json.build().toString();
    }
  }

  @Command(
      name = "check-patient",
      description =
          "Checks whether the identity of a patient is written the same way in all the loaded"
              + " studies, and names the other loaded patients that may be the same person."
              + " Reports only; values follow the identity policy.")
  @Since("5.0")
  static class CheckPatient extends DicomModelCommands.Verb implements Returns {
    @Option(
        names = "--patient",
        required = true,
        paramLabel = "<patient-handle>",
        description = "Patient identifier, as 'dicom:list' returns it.")
    PatientHandle patient;

    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field(
              "patients",
              int.class,
              "the loaded patients with this identifier, checked together") // NON-NLS
          .field("studies", int.class, "the studies checked") // NON-NLS
          .field("consistent", boolean.class, "true when nothing is written in two ways") // NON-NLS
          .field("attributes", "array", "the attributes with several values") // NON-NLS
          .field(
              "attributes[].agreement",
              String.class,
              "writing (case, spaces), missing, different or over-time (age, weight)") // NON-NLS
          .field(
              "attributes[].values",
              "array",
              "each value with its studies; null when absent") // NON-NLS
          .field(
              "relatedPatients",
              "array",
              "other patients with the same ID, or the same name and birth date") // NON-NLS
          .field(
              "hiddenByIdentityPolicy",
              int.class,
              "attributes the identity policy hides, consistent or not") // NON-NLS
          .build();
    }

    @Override
    protected void run() {
      print(
          IdentityMask.callForCommand(
              () -> {
                List<MediaSeriesGroup> nodes = GuiExecutor.invokeAndRethrow(this::nodes);
                return answer(nodes.size(), MetadataComparisons.patient(parent.model, nodes));
              }));
    }

    /** Several patients when the explorer holds one identifier under two identities. */
    private List<MediaSeriesGroup> nodes() {
      // the handle is the masked identifier of the caller, whatever thread resolves it
      Predicate<MediaSeriesGroup> isAsked =
          p ->
              patient.value().equals(TagD.getTagValue(p, Tag.PatientID, String.class))
                  || patient.value().equals(handleOf(p));
      List<MediaSeriesGroup> nodes =
          StudyContents.patientsOf(parent.model).stream().filter(isAsked).toList();
      if (nodes.isEmpty()) {
        throw CommandFailure.unknownHandle("Unknown patient: " + patient, "dicom:list"); // NON-NLS
      }
      return nodes;
    }

    private static String handleOf(MediaSeriesGroup patient) {
      return IdentityMask.callForCommand(() -> DicomModelCommands.text(patient, Tag.PatientID));
    }

    private static String answer(int patients, PatientCheck check) {
      Writer writer = new Writer(ComparisonScope.STUDIES, true);
      JsonArrayBuilder attributes = JsonUtil.createArrayBuilder();
      boolean consistent = true;
      for (Row row : check.consistency().rows()) {
        if (writer.isHidden(row.path()) || row.agreement() == Agreement.SAME) {
          continue;
        }
        consistent &= row.agreement() == Agreement.OVER_TIME;
        JsonArrayBuilder values = JsonUtil.createArrayBuilder();
        for (ValueInStudies value : row.values()) {
          JsonObjectBuilder json = JsonUtil.createObjectBuilder();
          addContent(json, "value", row.path(), value.value()); // NON-NLS
          JsonArrayBuilder studies = JsonUtil.createArrayBuilder();
          value.studyUids().forEach(studies::add);
          values.add(json.add("studies", studies)); // NON-NLS
        }
        attributes.add(
            attribute(row.path())
                .add(
                    "agreement", // NON-NLS
                    row.agreement().name().toLowerCase(Locale.ROOT).replace('_', '-'))
                .add("values", values)); // NON-NLS
      }
      JsonArrayBuilder related = JsonUtil.createArrayBuilder();
      for (RelatedPatient other : check.related()) {
        JsonObjectBuilder json = JsonUtil.createObjectBuilder();
        DicomModelCommands.put(json, "patientID", handleOf(other.patient())); // NON-NLS
        json.add(
            "reason", other.reason().name().toLowerCase(Locale.ROOT).replace('_', '-')); // NON-NLS
        related.add(json);
      }
      return JsonUtil.createObjectBuilder()
          .add("patients", patients) // NON-NLS
          .add("studies", check.studies()) // NON-NLS
          .add("consistent", consistent) // NON-NLS
          .add("attributes", attributes) // NON-NLS
          .add("relatedPatients", related) // NON-NLS
          .add("hiddenByIdentityPolicy", writer.hidden.size()) // NON-NLS
          .build()
          .toString();
    }
  }
}
