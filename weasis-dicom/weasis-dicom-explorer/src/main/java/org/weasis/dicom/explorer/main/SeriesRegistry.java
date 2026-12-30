/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.main;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.DicomSorter;

/**
 * The studies and series the explorer lists, by patient: what the add events announced and no
 * remove event took back. A series can leave the list while the model still holds it (a transfer
 * that brought no image), and a study or a patient left with nothing is removed from the model. To
 * be used on the event thread.
 */
public final class SeriesRegistry {

  private final Map<MediaSeriesGroup, List<MediaSeriesGroup>> studiesByPatient = new HashMap<>();
  private final Map<MediaSeriesGroup, List<DicomSeries>> seriesByStudy = new HashMap<>();
  private final DicomModel model;
  private final Consumer<MediaSeriesGroup> patientRemoved;

  /**
   * @param patientRemoved told of every patient that leaves the registry
   */
  SeriesRegistry(DicomModel model, Consumer<MediaSeriesGroup> patientRemoved) {
    this.model = Objects.requireNonNull(model);
    this.patientRemoved = Objects.requireNonNull(patientRemoved);
  }

  /** The listed studies of a patient in the order the explorer shows them. */
  public List<MediaSeriesGroup> studiesOf(MediaSeriesGroup patient) {
    return sorted(studiesByPatient.get(patient), DicomSorter.STUDY_COMPARATOR);
  }

  /** The listed series of a study in the order the explorer shows them. */
  public List<DicomSeries> seriesOf(MediaSeriesGroup study) {
    return sorted(seriesByStudy.get(study), DicomSorter.SERIES_COMPARATOR);
  }

  // Sorted when read: the metadata of the first image or the settings change the order later
  private static <T> List<T> sorted(List<T> items, Comparator<Object> order) {
    return items == null ? List.of() : items.stream().sorted(order).toList();
  }

  public boolean containsStudy(MediaSeriesGroup study) {
    List<MediaSeriesGroup> studies = studiesByPatient.get(patientOf(study));
    return studies != null && studies.contains(study);
  }

  /** Whether the series is listed under that patient. */
  public boolean containsSeries(MediaSeriesGroup patient, MediaSeriesGroup series) {
    MediaSeriesGroup study = studyOf(series);
    if (patient == null || study == null || !patient.equals(patientOf(study))) {
      return false;
    }
    List<DicomSeries> listed = seriesByStudy.get(study);
    return listed != null && listed.contains(series);
  }

  public MediaSeriesGroup patientOf(MediaSeriesGroup study) {
    return model.getParent(study, DicomModel.patient);
  }

  public MediaSeriesGroup studyOf(MediaSeriesGroup series) {
    return model.getParent(series, DicomModel.study);
  }

  /** Lists a series of the model with its study; returns true when the study is a new one. */
  boolean add(DicomSeries series) {
    MediaSeriesGroup study = studyOf(series);
    MediaSeriesGroup patient = patientOf(study);
    if (patient == null) {
      return false;
    }
    List<MediaSeriesGroup> studies =
        studiesByPatient.computeIfAbsent(patient, _ -> new ArrayList<>());
    boolean newStudy = !studies.contains(study);
    if (newStudy) {
      studies.add(study);
    }
    List<DicomSeries> listed = seriesByStudy.computeIfAbsent(study, _ -> new ArrayList<>());
    if (!listed.contains(series)) {
      listed.add(series);
    }
    return newStudy;
  }

  void removePatient(MediaSeriesGroup patient) {
    if (patient != null) {
      List<MediaSeriesGroup> studies = studiesByPatient.remove(patient);
      if (studies != null) {
        studies.forEach(seriesByStudy::remove);
      }
      patientRemoved.accept(patient);
    }
  }

  /**
   * Takes a study out, and its patient out of the model when it was the last one.
   *
   * <p>The patient is looked for in the lists of the registry, not in the model: a loader thread
   * removes the node at once and its event is handled here later, when the model no longer knows
   * where the study was. Asking the model then left the study listed for good.
   */
  void removeStudy(MediaSeriesGroup study) {
    seriesByStudy.remove(study);
    MediaSeriesGroup patient = listedPatientOf(study);
    if (patient == null) {
      return;
    }
    List<MediaSeriesGroup> studies = studiesByPatient.get(patient);
    if (studies.remove(study) && studies.isEmpty()) {
      studiesByPatient.remove(patient);
      // a study merged into a new one leaves that one in the model before it is listed here
      if (model.getChildren(patient).stream().allMatch(study::equals)) {
        model.removePatient(patient);
      }
    }
  }

  /** Takes a series out, and its study out of the model when it was the last one. */
  void removeSeries(MediaSeriesGroup series) {
    MediaSeriesGroup study = listedStudyOf(series);
    if (study == null) {
      return;
    }
    List<DicomSeries> listed = seriesByStudy.get(study);
    if (listed.remove(series) && listed.isEmpty()) {
      seriesByStudy.remove(study);
      model.removeStudy(study);
    }
  }

  private MediaSeriesGroup listedPatientOf(MediaSeriesGroup study) {
    MediaSeriesGroup patient = patientOf(study);
    List<MediaSeriesGroup> studies = patient == null ? null : studiesByPatient.get(patient);
    if (studies != null && studies.contains(study)) {
      return patient;
    }
    for (Map.Entry<MediaSeriesGroup, List<MediaSeriesGroup>> entry : studiesByPatient.entrySet()) {
      if (entry.getValue().contains(study)) {
        return entry.getKey();
      }
    }
    return null;
  }

  private MediaSeriesGroup listedStudyOf(MediaSeriesGroup series) {
    MediaSeriesGroup study = studyOf(series);
    List<DicomSeries> listed = study == null ? null : seriesByStudy.get(study);
    if (listed != null && listed.contains(series)) {
      return study;
    }
    for (Map.Entry<MediaSeriesGroup, List<DicomSeries>> entry : seriesByStudy.entrySet()) {
      if (entry.getValue().contains(series)) {
        return entry.getKey();
      }
    }
    return null;
  }

  void clear() {
    studiesByPatient.clear();
    seriesByStudy.clear();
  }
}
