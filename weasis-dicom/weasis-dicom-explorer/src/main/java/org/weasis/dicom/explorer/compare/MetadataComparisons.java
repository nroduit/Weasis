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

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import org.dcm4che3.data.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.media.data.MediaElement;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.codec.DicomMediaIO;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.compare.AttributeComparator;
import org.weasis.dicom.codec.compare.AttributeDifference;
import org.weasis.dicom.codec.compare.ObjectHeader;
import org.weasis.dicom.codec.compare.PatientConsistency;
import org.weasis.dicom.codec.compare.PatientConsistency.Source;
import org.weasis.dicom.codec.compare.SeriesComparison;
import org.weasis.dicom.codec.compare.SeriesMatcher;
import org.weasis.dicom.codec.compare.SeriesMatcher.Pair;
import org.weasis.dicom.codec.compare.SeriesProfile;
import org.weasis.dicom.codec.compare.SeriesProfiles;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.hp.HpStudies;
import org.weasis.dicom.explorer.items.SeriesItem;
import org.weasis.dicom.explorer.items.StudyContents;

/**
 * The comparisons of DICOM attributes on the loaded data, as the commands and the windows ask them.
 * They read the headers of the files: only {@link #objects} is quick enough for the event dispatch
 * thread.
 */
public final class MetadataComparisons {

  private static final Logger LOGGER = LoggerFactory.getLogger(MetadataComparisons.class);

  private MetadataComparisons() {}

  /**
   * How two studies stand.
   *
   * @param attributes the attributes that tell how the studies were made
   * @param series the series of both studies, matched by their kind
   */
  public record StudyComparison(
      List<AttributeDifference> attributes, List<Pair<DicomSeries>> series) {}

  /** Why another patient of the explorer may be the same person. */
  public enum Resemblance {
    SAME_ID,
    SAME_NAME_AND_BIRTH_DATE
  }

  /** Another patient of the explorer that may be the same person. */
  public record RelatedPatient(MediaSeriesGroup patient, Resemblance reason) {}

  /** The identity of a patient over the studies, and the other patients that look the same. */
  public record PatientCheck(
      PatientConsistency consistency, int studies, List<RelatedPatient> related) {}

  /** Every attribute of two objects, the equal ones included. */
  public static List<AttributeDifference> objects(MediaElement reference, MediaElement compared) {
    return AttributeComparator.compare(header(reference), header(compared));
  }

  private static ObjectHeader header(MediaElement media) {
    return ObjectHeader.of(media)
        .orElseThrow(() -> new IllegalStateException("The DICOM header cannot be read"));
  }

  /**
   * Compares two series.
   *
   * @param progress told the number of objects read, over both series
   */
  public static SeriesComparison series(
      MediaSeries<?> reference,
      MediaSeries<?> compared,
      BooleanSupplier cancelled,
      IntConsumer progress) {
    SeriesProfile a = SeriesProfiles.of(reference, cancelled, progress);
    SeriesProfile b = SeriesProfiles.of(compared, cancelled, n -> progress.accept(a.objects() + n));
    return SeriesComparison.of(a, b);
  }

  /** Compares two studies: how they were made, and which series face each other. */
  public static StudyComparison studies(
      DicomModel model, MediaSeriesGroup reference, MediaSeriesGroup compared) {
    List<DicomSeries> a = seriesOf(model, reference);
    List<DicomSeries> b = seriesOf(model, compared);
    return new StudyComparison(
        SeriesMatcher.compareStudies(sample(a), sample(b)),
        SeriesMatcher.match(a, b, MetadataComparisons::kindOf));
  }

  private static List<DicomSeries> seriesOf(DicomModel model, MediaSeriesGroup study) {
    return StudyContents.of(model, study).series().stream().map(SeriesItem::series).toList();
  }

  /** One object of each series stands for its study. */
  private static SeriesProfile sample(List<DicomSeries> series) {
    SeriesProfile.Builder builder = new SeriesProfile.Builder();
    series.stream()
        .map(MetadataComparisons::transientHeader)
        .filter(Objects::nonNull)
        .forEach(builder::add);
    return builder.build();
  }

  /** The header of the first object, not kept in memory; null when it cannot be read. */
  private static ObjectHeader transientHeader(MediaSeries<?> series) {
    List<MediaElement> objects = SeriesProfiles.objectsOf(series);
    if (objects.isEmpty()) {
      return null;
    }
    MediaElement first = objects.getFirst();
    if (first.getMediaReader() instanceof DicomMediaIO reader) {
      return reader
          .readTransientMetaData()
          .filter(m -> m.getDicomObject() != null)
          .map(m -> new ObjectHeader(m.getFileMetaInformation(), m.getDicomObject(), 0))
          .orElse(null);
    }
    return ObjectHeader.of(first).orElse(null);
  }

  private static String kindOf(DicomSeries series) {
    String modality = TagD.getTagValue(series, Tag.Modality, String.class);
    if (series.size(null) == 0) {
      return modality;
    }
    try {
      return SeriesMatcher.kindOf(HpStudies.extractor().of(series));
    } catch (RuntimeException e) {
      LOGGER.debug("No features for the series", e);
      return modality;
    }
  }

  /**
   * Checks how the identity of a patient is written in each series of the loaded studies.
   *
   * @param patients the patient, or the several ones the explorer holds under one identifier
   */
  public static PatientCheck patient(DicomModel model, List<MediaSeriesGroup> patients) {
    List<Source> sources = new ArrayList<>();
    List<MediaSeriesGroup> studies =
        patients.stream().flatMap(p -> StudyContents.studiesOf(model, p).stream()).toList();
    for (MediaSeriesGroup study : studies) {
      String uid = TagD.getTagValue(study, Tag.StudyInstanceUID, String.class);
      for (DicomSeries series : seriesOf(model, study)) {
        ObjectHeader header = transientHeader(series);
        if (header != null) {
          sources.add(new Source(uid, header.dataset()));
        }
      }
    }
    return new PatientCheck(
        PatientConsistency.of(sources), studies.size(), relatedPatients(model, patients));
  }

  private static List<RelatedPatient> relatedPatients(
      DicomModel model, List<MediaSeriesGroup> patients) {
    List<RelatedPatient> related = new ArrayList<>();
    for (MediaSeriesGroup other : StudyContents.patientsOf(model)) {
      if (patients.contains(other)) {
        continue;
      }
      if (patients.stream().anyMatch(p -> isSameId(p, other))) {
        related.add(new RelatedPatient(other, Resemblance.SAME_ID));
      } else if (patients.stream()
          .anyMatch(
              p -> isSame(p, other, Tag.PatientName) && isSame(p, other, Tag.PatientBirthDate))) {
        related.add(new RelatedPatient(other, Resemblance.SAME_NAME_AND_BIRTH_DATE));
      }
    }
    return List.copyOf(related);
  }

  /** The same identifier given by two known issuers names two persons. */
  private static boolean isSameId(MediaSeriesGroup a, MediaSeriesGroup b) {
    String issuerA = plain(a, Tag.IssuerOfPatientID);
    String issuerB = plain(b, Tag.IssuerOfPatientID);
    return isSame(a, b, Tag.PatientID)
        && (issuerA.isEmpty() || issuerB.isEmpty() || issuerA.equals(issuerB));
  }

  private static boolean isSame(MediaSeriesGroup a, MediaSeriesGroup b, int tag) {
    String text = plain(a, tag);
    return StringUtil.hasText(text) && !TagW.NO_VALUE.equals(text) && text.equals(plain(b, tag));
  }

  private static String plain(MediaSeriesGroup group, int tag) {
    Object value = group.getTagValue(TagD.get(tag));
    return PatientConsistency.plainWriting(value == null ? null : value.toString());
  }

  /** The studies of the patient of a study, the study itself left out, the latest first. */
  public static List<MediaSeriesGroup> otherStudies(DicomModel model, MediaSeriesGroup study) {
    MediaSeriesGroup patient = model.getParent(study, DicomModel.patient);
    return patient == null
        ? List.of()
        : StudyContents.studiesOf(model, patient).stream().filter(s -> !s.equals(study)).toList();
  }
}
