/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.items;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.dcm4che3.data.Tag;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.MediaSeriesGroupNode;
import org.weasis.core.api.util.ResourceUtil.ResourceIconPath;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.HiddenSeriesManager;
import org.weasis.dicom.codec.HiddenSpecialElement;
import org.weasis.dicom.codec.ObjectDescriptor;
import org.weasis.dicom.codec.ObjectKind;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.DicomSorter;

/**
 * Everything a study holds as the explorer lists it: its image series and the non-image objects
 * (KO, PR, SEG, RT...) that belong to it or reference its series. A headless snapshot read from the
 * {@link DicomModel} and the {@link HiddenSeriesManager} index, which the display modes, the verbs
 * and the filters share so they never disagree on what a study contains.
 */
public final class StudyContents {

  private final MediaSeriesGroup study;
  private final String studyUID;
  private final List<SeriesItem> series;
  private final List<ObjectItem> objects;

  private StudyContents(
      MediaSeriesGroup study, String studyUID, List<SeriesItem> series, List<ObjectItem> objects) {
    this.study = study;
    this.studyUID = studyUID;
    this.series = Collections.unmodifiableList(series);
    this.objects = Collections.unmodifiableList(objects);
  }

  /** Reads the contents of {@code study} from the model and the hidden-series index. */
  public static StudyContents of(DicomModel model, MediaSeriesGroup study) {
    Objects.requireNonNull(model);
    Objects.requireNonNull(study);
    return of(study, seriesOf(model, study), described(model, study));
  }

  /**
   * The contents of every study of a patient, in the order the explorer shows them. The objects of
   * the patient are described once for all the studies, where asking each study describes them
   * again: what a pane that lists the patient wants.
   */
  public static Map<MediaSeriesGroup, StudyContents> ofPatient(
      DicomModel model, MediaSeriesGroup patient) {
    Objects.requireNonNull(model);
    Map<MediaSeriesGroup, StudyContents> contents = new LinkedHashMap<>();
    if (patient == null) {
      return contents;
    }
    List<Described> objects = null;
    for (MediaSeriesGroup study : studiesOf(model, patient)) {
      if (objects == null) {
        objects = described(patient);
      }
      contents.put(study, of(study, seriesOf(model, study), objects));
    }
    return contents;
  }

  /**
   * The image series of a study in the order of the explorer, without its objects: enough for a
   * count or a picture, and nothing of the patient is described.
   */
  public static List<SeriesItem> seriesOf(DicomModel model, MediaSeriesGroup study) {
    List<SeriesItem> series = new ArrayList<>();
    for (MediaSeriesGroup child : model.getChildren(study)) {
      if (child instanceof DicomSeries dicomSeries && !DicomModel.isHiddenModality(dicomSeries)) {
        series.add(SeriesItem.of(dicomSeries, study));
      }
    }
    // The order of the explorer: series number, then the sorting rules of DicomSorter
    series.sort((a, b) -> DicomSorter.SERIES_COMPARATOR.compare(a.series(), b.series()));
    return series;
  }

  /** An object of a patient with its description. */
  private record Described(HiddenSpecialElement element, ObjectDescriptor descriptor) {}

  private static List<Described> described(DicomModel model, MediaSeriesGroup study) {
    return described(model.getParent(study, DicomModel.patient));
  }

  private static List<Described> described(MediaSeriesGroup patient) {
    List<Described> objects = new ArrayList<>();
    for (HiddenSpecialElement element :
        HiddenSeriesManager.getHiddenElementsFromPatient(HiddenSpecialElement.class, patient)) {
      objects.add(new Described(element, ObjectDescriptor.describe(element)));
    }
    return objects;
  }

  private static StudyContents of(
      MediaSeriesGroup study, List<SeriesItem> series, List<Described> described) {
    String studyUID = TagD.getTagValue(study, Tag.StudyInstanceUID, String.class);
    Set<String> seriesUIDs = new LinkedHashSet<>();
    for (SeriesItem item : series) {
      String uid = TagD.getTagValue(item.series(), Tag.SeriesInstanceUID, String.class);
      if (StringUtil.hasText(uid)) {
        seriesUIDs.add(uid);
      }
    }
    List<ObjectItem> objects = new ArrayList<>();
    for (Described d : described) {
      if (belongsTo(d.descriptor(), studyUID, seriesUIDs)) {
        objects.add(new ObjectItem(d.element(), d.descriptor(), study));
      }
    }
    objects.sort(StudyContents::byDateThenLabel);
    return new StudyContents(study, studyUID, series, objects);
  }

  /**
   * The object of that SOP Instance UID among the loaded studies, empty when none: what {@code
   * dicom:open --object} and {@code explorer:select --object} resolve.
   */
  public static Optional<ObjectItem> findObject(DicomModel model, String sopInstanceUID) {
    if (!StringUtil.hasText(sopInstanceUID)) {
      return Optional.empty();
    }
    for (MediaSeriesGroup patient : patientsOf(model)) {
      for (MediaSeriesGroup study : studiesOf(model, patient)) {
        for (ObjectItem item : of(model, study).objects()) {
          if (sopInstanceUID.equals(item.descriptor().sopInstanceUID())) {
            return Optional.of(item);
          }
        }
      }
    }
    return Optional.empty();
  }

  /** The studies of a patient in the order the explorer shows them. */
  public static List<MediaSeriesGroup> studiesOf(DicomModel model, MediaSeriesGroup patient) {
    List<MediaSeriesGroup> studies = new ArrayList<>(model.getChildren(patient));
    studies.sort(DicomSorter.STUDY_COMPARATOR);
    return studies;
  }

  /** The patients of the model in the order the explorer lists them. */
  public static List<MediaSeriesGroup> patientsOf(DicomModel model) {
    List<MediaSeriesGroup> patients =
        new ArrayList<>(model.getChildren(MediaSeriesGroupNode.rootNode));
    patients.sort(DicomSorter.PATIENT_COMPARATOR);
    return patients;
  }

  /**
   * An object belongs to the study it is stored in, and to any study whose series it references.
   */
  private static boolean belongsTo(
      ObjectDescriptor descriptor, String studyUID, Set<String> seriesUIDs) {
    if (studyUID != null && studyUID.equals(descriptor.studyUID())) {
      return true;
    }
    for (String uid : descriptor.referencedSeriesUIDs()) {
      if (seriesUIDs.contains(uid)) {
        return true;
      }
    }
    return false;
  }

  private static int byDateThenLabel(ObjectItem a, ObjectItem b) {
    if (a.date() != null && b.date() != null) {
      int c = b.date().compareTo(a.date()); // most recent first
      if (c != 0) {
        return c;
      }
    } else if (a.date() != null || b.date() != null) {
      return a.date() == null ? 1 : -1;
    }
    return String.CASE_INSENSITIVE_ORDER.compare(
        StringUtil.getEmptyStringIfNull(a.label()), StringUtil.getEmptyStringIfNull(b.label()));
  }

  public MediaSeriesGroup study() {
    return study;
  }

  public String studyUID() {
    return studyUID;
  }

  /** The image series of the study, in the order the explorer shows them. */
  public List<SeriesItem> series() {
    return series;
  }

  /** The series behind {@link #series()}, in the same order. */
  public List<DicomSeries> dicomSeries() {
    return series.stream().map(SeriesItem::series).toList();
  }

  /** The non-image objects of the study, most recent first. */
  public List<ObjectItem> objects() {
    return objects;
  }

  public boolean hasObjects() {
    return !objects.isEmpty();
  }

  /** Series and objects, series first. */
  public List<ExplorerItem> items() {
    List<ExplorerItem> items = new ArrayList<>(series.size() + objects.size());
    items.addAll(series);
    items.addAll(objects);
    return items;
  }

  /** The objects of the given kind. */
  public List<ObjectItem> objects(ObjectKind kind) {
    return objects.stream().filter(o -> o.kind() == kind).toList();
  }

  /** The objects that reference the given image series, most recent first. */
  public List<ObjectItem> objectsReferencing(String seriesInstanceUID) {
    return objects.stream().filter(o -> o.references(seriesInstanceUID)).toList();
  }

  /**
   * The objects as the explorer shows them: every object, or every object but the rejection notes
   * when the site does not list them ({@code weasis.dicom.explorer.rejected}).
   */
  public List<ObjectItem> visibleObjects(boolean rejectionsListed) {
    return rejectionsListed
        ? objects
        : objects.stream().filter(o -> o.kind() != ObjectKind.REJECTION_NOTE).toList();
  }

  /** {@link #countByKind()} over {@link #visibleObjects(boolean)}. */
  public Map<ObjectKind, Integer> visibleCountByKind(boolean rejectionsListed) {
    Map<ObjectKind, Integer> counts = new EnumMap<>(ObjectKind.class);
    for (ObjectItem item : visibleObjects(rejectionsListed)) {
      counts.merge(item.kind(), 1, Integer::sum);
    }
    return counts;
  }

  /** How many objects of each kind the study holds; kinds without objects are absent. */
  public Map<ObjectKind, Integer> countByKind() {
    return visibleCountByKind(true);
  }

  /**
   * The kinds of the objects that reference the image series {@code seriesInstanceUID}, read from
   * the hidden-series index alone (no study needed); empty when none.
   */
  public static Set<ObjectKind> kindsReferencing(String seriesInstanceUID) {
    List<HiddenSpecialElement> elements = elementsReferencing(seriesInstanceUID);
    if (elements.isEmpty()) {
      return Set.of();
    }
    Set<ObjectKind> kinds = EnumSet.noneOf(ObjectKind.class);
    for (HiddenSpecialElement element : elements) {
      kinds.add(ObjectDescriptor.kindOf(element));
    }
    return kinds;
  }

  /** The hidden objects that reference the image series, read from the hidden-series index. */
  static List<HiddenSpecialElement> elementsReferencing(String seriesInstanceUID) {
    if (!StringUtil.hasText(seriesInstanceUID)) {
      return List.of();
    }
    HiddenSeriesManager manager = HiddenSeriesManager.getInstance();
    List<HiddenSpecialElement> elements = new ArrayList<>();
    for (String origin : manager.reference2Series.getOrDefault(seriesInstanceUID, Set.of())) {
      elements.addAll(manager.series2Elements.getOrDefault(origin, Set.of()));
    }
    return elements;
  }

  /**
   * The kinds of the objects behind an icon that marks the image series; empty when the icon comes
   * from elsewhere, e.g. a plugin.
   */
  public static Set<ObjectKind> kindsOfIcon(String seriesInstanceUID, ResourceIconPath icon) {
    Set<ObjectKind> kinds = EnumSet.noneOf(ObjectKind.class);
    for (HiddenSpecialElement element : elementsReferencing(seriesInstanceUID)) {
      if (icon.equals(element.getIconPath())) {
        kinds.add(ObjectDescriptor.kindOf(element));
      }
    }
    return kinds;
  }

  /** The series items whose download is not complete. */
  public List<SeriesItem> notDownloaded() {
    return series.stream().filter(s -> s.downloadState() != DownloadState.COMPLETE).toList();
  }
}
