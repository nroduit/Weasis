/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.compare;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.IntConsumer;
import java.util.stream.Collectors;
import org.dcm4che3.data.Tag;
import org.weasis.core.api.media.data.IdentityMask;
import org.weasis.core.api.media.data.MediaElement;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.TagReadable;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.compare.AttributeDifference;
import org.weasis.dicom.codec.compare.AttributeMask;
import org.weasis.dicom.codec.compare.AttributePath;
import org.weasis.dicom.codec.compare.AttributePath.Step;
import org.weasis.dicom.codec.compare.AttributeTopic;
import org.weasis.dicom.codec.compare.AttributeVariation;
import org.weasis.dicom.codec.compare.AttributeVariation.Range;
import org.weasis.dicom.codec.compare.ComparisonRules;
import org.weasis.dicom.codec.compare.ComparisonScope;
import org.weasis.dicom.codec.compare.Content;
import org.weasis.dicom.codec.compare.DifferenceClass;
import org.weasis.dicom.codec.compare.DifferenceState;
import org.weasis.dicom.codec.compare.ElementValue;
import org.weasis.dicom.codec.compare.PatientConsistency.Agreement;
import org.weasis.dicom.codec.compare.PatientConsistency.ValueInStudies;
import org.weasis.dicom.codec.compare.SeriesComparison;
import org.weasis.dicom.codec.compare.SeriesMatcher.Pair;
import org.weasis.dicom.codec.compare.SeriesProfile;
import org.weasis.dicom.codec.compare.SeriesProfiles;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.Messages;
import org.weasis.dicom.explorer.compare.ComparisonReport.Row;
import org.weasis.dicom.explorer.compare.ComparisonReport.Section;
import org.weasis.dicom.explorer.compare.ComparisonReport.Tint;
import org.weasis.dicom.explorer.compare.MetadataComparisons.PatientCheck;
import org.weasis.dicom.explorer.compare.MetadataComparisons.RelatedPatient;
import org.weasis.dicom.explorer.compare.MetadataComparisons.Resemblance;
import org.weasis.dicom.explorer.compare.MetadataComparisons.StudyComparison;
import org.weasis.dicom.explorer.items.SeriesItem;

/** Turns the results of the comparisons into what the table shows, under the mask in force. */
public final class ComparisonReports {

  private static final int MAX_LISTED = 5;
  private static final String LIST_SEPARATOR = ", ";

  /** An attribute that is there without a value; an absent one leaves its cell empty. */
  private static final String NO_VALUE = "∅";

  private ComparisonReports() {}

  // ---- labels

  /** Masked and formatted value of a tag, empty when absent. */
  private static String formatted(TagReadable taggable, int tagId) {
    TagW tag = TagD.get(tagId);
    Object masked = IdentityMask.maskValue(tag, taggable.getTagValue(tag));
    String text = masked == null ? null : tag.getFormattedTagValue(masked, null);
    return StringUtil.hasText(text) ? text.strip() : "";
  }

  private static String join(String... parts) {
    return Arrays.stream(parts).filter(StringUtil::hasText).collect(Collectors.joining(" · "));
  }

  /** The number, the description and the date of a series. */
  public static String seriesLabel(MediaSeries<?> series) {
    String number = formatted(series, Tag.SeriesNumber);
    String label =
        join(
            number.isEmpty() ? "" : "#" + number,
            formatted(series, Tag.SeriesDescription),
            formatted(series, Tag.Modality),
            formatted(series, Tag.SeriesDate));
    return label.isEmpty() ? Messages.common("series") : label;
  }

  static String imageLabel(MediaSeries<?> series, MediaElement media) {
    return imageLabel(series, media, SeriesProfiles.objectsOf(series));
  }

  /** The rank of an image among those of its view, when it is one of them, and its series. */
  public static String imageLabel(
      MediaSeries<?> series, MediaElement media, List<? extends MediaElement> order) {
    int rank = order.indexOf(media);
    // the number first: it stays in sight when the label is cut
    return rank < 0
        ? seriesLabel(series)
        : join(Messages.format("DicomCompare.image", rank + 1, order.size()), seriesLabel(series));
  }

  static String studyLabel(MediaSeriesGroup study) {
    String label = join(formatted(study, Tag.StudyDate), formatted(study, Tag.StudyDescription));
    return label.isEmpty() ? Messages.common("study") : label;
  }

  static String patientLabel(MediaSeriesGroup patient) {
    String label =
        join(
            formatted(patient, Tag.PatientName),
            formatted(patient, Tag.PatientID),
            formatted(patient, Tag.PatientBirthDate));
    return label.isEmpty() ? Messages.common("patient") : label;
  }

  static String topicLabel(AttributeTopic topic) {
    return Messages.getString("DicomCompare.topic." + topic.name());
  }

  // ---- values

  private static String number(double value) {
    NumberFormat format = NumberFormat.getNumberInstance(Locale.getDefault());
    format.setGroupingUsed(false);
    format.setMaximumFractionDigits(4);
    return format.format(value);
  }

  static String text(AttributePath path, Content content) {
    return switch (content) {
      case null -> "";
      case ElementValue value -> valueText(path, value);
      case AttributeVariation variation -> summary(variation);
    };
  }

  private static String valueText(AttributePath path, ElementValue value) {
    if (value.isEmpty()) {
      return NO_VALUE;
    }
    if (value.isBinary()) {
      return Messages.format("DicomCompare.binary", value.byteLength());
    }
    return AttributeMask.text(path, value).orElse("");
  }

  /** What the values of a series span: their range, their list, or their number. */
  private static String summary(AttributeVariation variation) {
    String text;
    Range range = variation.range();
    // the value of the odd images matters, not the span it gives to the others
    boolean listed = !variation.oddObjects().isEmpty() && variation.distinct() <= MAX_LISTED;
    if (range != null && !listed && AttributeMask.isKept(variation.path())) {
      String min = number(range.min());
      String max = number(range.max());
      text =
          range.step() > 0
              ? Messages.format("DicomCompare.range_step", min, max, number(range.step()))
              : Messages.format("DicomCompare.range", min, max);
    } else if (!variation.more() && variation.distinct() <= MAX_LISTED) {
      text =
          variation.values().stream()
              .map(v -> valueText(variation.path(), v.value()))
              .collect(Collectors.joining(" | "));
    } else {
      text =
          Messages.format(
              "DicomCompare.distinct", variation.distinct() + (variation.more() ? "+" : ""));
    }
    int missing = variation.missing().cardinality();
    return missing == 0 ? text : join(text, Messages.format("DicomCompare.missing", missing));
  }

  private static String name(AttributePath path) {
    Step leaf = path.leaf();
    String keyword = leaf.keyword();
    if (!keyword.isEmpty()) {
      return keyword;
    }
    return leaf.creator() == null ? leaf.tagText() : leaf.tagText() + ' ' + leaf.creator();
  }

  /** The tag, after an arrow for each sequence that holds it, as in the table of all attributes. */
  private static String tag(AttributePath path) {
    int depth = path.depth();
    return depth == 0
        ? path.leaf().tagText()
        : "--".repeat(depth - 1) + "-->" + path.leaf().tagText();
  }

  /** The sequences that hold an attribute, to name it in full. */
  private static String fullName(AttributePath path) {
    if (path.depth() == 0) {
      return name(path);
    }
    Step parent = path.steps().get(path.steps().size() - 2);
    String holder = parent.keyword().isEmpty() ? parent.tagText() : parent.keyword();
    return holder + " [" + parent.item() + "] › " + name(path);
  }

  private static Tint tint(DifferenceState state) {
    return switch (state) {
      case EQUAL -> Tint.NONE;
      case DIFFERENT, EMPTY -> Tint.CHANGED;
      case ONLY_REFERENCE -> Tint.REMOVED;
      case ONLY_COMPARED -> Tint.ADDED;
    };
  }

  /** Keeps the paths the mask hides apart: whether they are equal is not told either. */
  private static List<Row> rows(
      Collection<AttributeDifference> differences, Set<AttributePath> hidden) {
    List<Row> rows = new ArrayList<>();
    differences.stream()
        .sorted(Comparator.comparing(AttributeDifference::topic))
        .forEach(
            d -> {
              if (AttributeMask.isHidden(d.path())) {
                hidden.add(d.path());
                return;
              }
              rows.add(
                  new Row(
                      topicLabel(d.topic()),
                      d.type(),
                      d.isEqual(),
                      tint(d.state()),
                      d.isEqual() ? "" : d.state().marker(),
                      tag(d.path()),
                      fullName(d.path()),
                      d.vr().name(),
                      text(d.path(), d.reference()),
                      text(d.path(), d.compared()),
                      null));
            });
    return rows;
  }

  // ---- reports

  /** Two objects; the notice tells why they face each other. */
  static ComparisonReport objects(
      String reference, String compared, List<String> notices, List<AttributeDifference> result) {
    Set<AttributePath> hidden = new HashSet<>();
    List<Section> sections = List.of(new Section(null, true, rows(result, hidden)));
    return new ComparisonReport(
        ComparisonScope.OBJECTS, reference, compared, notices, sections, hidden.size());
  }

  /** The images present, and the images expected while a transfer goes on. */
  static void addCount(MediaSeries<?> series, List<String> notices) {
    if (series instanceof DicomSeries dicom && dicom.getSeriesLoader() != null) {
      SeriesItem item = SeriesItem.of(dicom, null);
      if (item.expectedImageCount() > item.imageCount()) {
        notices.add(
            Messages.format(
                "DicomCompare.partial",
                seriesLabel(series),
                item.imageCount(),
                item.expectedImageCount()));
      }
    }
  }

  static ComparisonReport series(
      MediaSeries<?> reference, MediaSeries<?> compared, SeriesComparison result) {
    List<String> notices = new ArrayList<>();
    addCount(reference, notices);
    addCount(compared, notices);
    if (!formatted(reference, Tag.Modality).equals(formatted(compared, Tag.Modality))) {
      notices.add(Messages.getString("DicomCompare.other_modality"));
    }
    Set<AttributePath> hidden = new HashSet<>();
    List<Section> sections =
        List.of(
            new Section(
                Messages.getString("DicomCompare.settings"), true, rows(result.settings(), hidden)),
            new Section(
                Messages.getString("DicomCompare.mixed"), true, rows(result.mixed(), hidden)),
            new Section(
                Messages.getString("DicomCompare.varying_both"),
                false,
                rows(result.varying(), hidden)));
    return new ComparisonReport(
        ComparisonScope.SERIES,
        seriesLabel(reference),
        seriesLabel(compared),
        notices,
        sections,
        hidden.size());
  }

  /**
   * What changes inside a series.
   *
   * @param showImage shows an image of the series by its rank, from 0
   */
  static ComparisonReport variation(
      MediaSeries<?> series, SeriesProfile profile, IntConsumer showImage) {
    List<String> notices = new ArrayList<>();
    notices.add(seriesLabel(series));
    addCount(series, notices);
    if (profile.unread() > 0) {
      notices.add(Messages.format("DicomCompare.unread", profile.unread()));
    }
    Set<AttributePath> hidden = new HashSet<>();
    List<Section> sections =
        List.of(
            new Section(
                Messages.getString("DicomCompare.odd"),
                true,
                variationRows(profile.odd(), hidden, showImage)),
            new Section(
                Messages.getString("DicomCompare.varying"),
                true,
                variationRows(profile.varying(), hidden, null)),
            new Section(
                Messages.getString("DicomCompare.constant"),
                false,
                variationRows(profile.constant(), hidden, null)));
    return new ComparisonReport(
        ComparisonScope.SERIES,
        Messages.getString("DicomCompare.values"),
        Messages.getString("DicomCompare.images"),
        notices,
        sections,
        hidden.size());
  }

  private static List<Row> variationRows(
      List<AttributeVariation> variations, Set<AttributePath> hidden, IntConsumer showImage) {
    ComparisonRules rules = ComparisonRules.getInstance();
    List<Row> rows = new ArrayList<>();
    variations.stream()
        .sorted(Comparator.comparing(v -> rules.topicOf(v.path())))
        .forEach(
            v -> {
              if (AttributeMask.isHidden(v.path())) {
                hidden.add(v.path());
                return;
              }
              BitSet odd = v.oddObjects();
              boolean constant = v.isConstant();
              rows.add(
                  new Row(
                      topicLabel(rules.topicOf(v.path())),
                      rules.classOf(v),
                      false,
                      constant || odd.isEmpty() ? Tint.NONE : Tint.CHANGED,
                      odd.isEmpty() ? "" : DifferenceState.DIFFERENT.marker(),
                      tag(v.path()),
                      fullName(v.path()),
                      v.vr().name(),
                      constant ? valueText(v.path(), v.mainValue().value()) : summary(v),
                      odd.isEmpty() ? "" : imageNumbers(odd),
                      odd.isEmpty() || showImage == null
                          ? null
                          : () -> showImage.accept(odd.nextSetBit(0))));
            });
    return rows;
  }

  private static String imageNumbers(BitSet objects) {
    String numbers =
        objects.stream()
            .limit(MAX_LISTED)
            .mapToObj(i -> String.valueOf(i + 1))
            .collect(Collectors.joining(LIST_SEPARATOR));
    return objects.cardinality() > MAX_LISTED ? numbers + "…" : numbers;
  }

  /**
   * Two studies side by side.
   *
   * @param openPair compares two series that face each other
   */
  static ComparisonReport studies(
      MediaSeriesGroup reference,
      MediaSeriesGroup compared,
      StudyComparison result,
      BiConsumer<DicomSeries, DicomSeries> openPair) {
    Set<AttributePath> hidden = new HashSet<>();
    List<Row> series = new ArrayList<>();
    for (Pair<DicomSeries> pair : result.series()) {
      Tint tint = Tint.NONE;
      String marker = DifferenceState.EQUAL.marker();
      if (pair.compared() == null) {
        tint = Tint.REMOVED;
        marker = DifferenceState.ONLY_REFERENCE.marker();
      } else if (pair.reference() == null) {
        tint = Tint.ADDED;
        marker = DifferenceState.ONLY_COMPARED.marker();
      }
      series.add(
          Row.plain(
              tint,
              marker,
              pair.kind(),
              pair.reference() == null ? "" : seriesLabel(pair.reference()),
              pair.compared() == null ? "" : seriesLabel(pair.compared()),
              pair.isMatched() ? () -> openPair.accept(pair.reference(), pair.compared()) : null));
    }
    return new ComparisonReport(
        ComparisonScope.STUDIES,
        studyLabel(reference),
        studyLabel(compared),
        List.of(Messages.getString("DicomCompare.open_pair")),
        List.of(
            new Section(
                Messages.getString("DicomCompare.study_attributes"),
                true,
                rows(result.attributes(), hidden)),
            new Section(Messages.getString("DicomCompare.matched_series"), true, series)),
        hidden.size());
  }

  /** The identity of a patient over its studies. */
  static ComparisonReport patient(DicomModel model, MediaSeriesGroup patient, PatientCheck check) {
    int hidden = 0;
    List<Row> rows = new ArrayList<>();
    for (var row : check.consistency().rows()) {
      if (AttributeMask.isHidden(row.path())) {
        hidden++;
        continue;
      }
      boolean first = true;
      for (ValueInStudies value : row.values()) {
        rows.add(
            new Row(
                null,
                DifferenceClass.SETTING,
                row.agreement() == Agreement.SAME,
                row.agreement() == Agreement.SAME || row.agreement() == Agreement.OVER_TIME
                    ? Tint.NONE
                    : Tint.CHANGED,
                marker(row.agreement()),
                first ? tag(row.path()) : "",
                first ? join(name(row.path()), agreementLabel(row.agreement())) : "",
                null,
                value.value() == null ? NO_VALUE : text(row.path(), value.value()),
                studies(model, value.studyUids()),
                null));
        first = false;
      }
    }
    List<Row> related = new ArrayList<>();
    for (RelatedPatient other : check.related()) {
      related.add(
          Row.plain(
              Tint.CHANGED,
              "?",
              Messages.getString(
                  other.reason() == Resemblance.SAME_ID
                      ? "DicomCompare.same_id"
                      : "DicomCompare.same_name"),
              patientLabel(other.patient()),
              "",
              null));
    }
    List<Section> sections = new ArrayList<>();
    sections.add(new Section(Messages.getString("DicomCompare.patient_attributes"), true, rows));
    if (!related.isEmpty()) {
      sections.add(new Section(Messages.getString("DicomCompare.related_patients"), true, related));
    }
    return new ComparisonReport(
        ComparisonScope.STUDIES,
        Messages.common("value"),
        Messages.getString("DicomCompare.studies"),
        List.of(
            patientLabel(patient),
            Messages.format("DicomCompare.checked_studies", check.studies())),
        sections,
        hidden);
  }

  private static String marker(Agreement agreement) {
    return switch (agreement) {
      case SAME, OVER_TIME -> "";
      case WRITING -> "≈";
      case MISSING -> DifferenceState.EMPTY.marker();
      case DIFFERENT -> DifferenceState.DIFFERENT.marker();
    };
  }

  private static String agreementLabel(Agreement agreement) {
    return switch (agreement) {
      case WRITING -> Messages.getString("DicomCompare.writing");
      case OVER_TIME -> Messages.getString("DicomCompare.over_time");
      default -> "";
    };
  }

  private static String studies(DicomModel model, Collection<String> uids) {
    return uids.stream()
        .map(model::getStudyNode)
        .filter(Objects::nonNull)
        .map(ComparisonReports::studyLabel)
        .collect(Collectors.joining(LIST_SEPARATOR));
  }
}
