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

import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.codec.ObjectKind;
import org.weasis.dicom.explorer.DicomModel;

/**
 * How many image series of a patient each value of a filter facet keeps: what a filter menu or an
 * agent can choose from before setting the facets. Built over {@link StudyContents}, so the hidden
 * series are left out and each value is counted the way the filter tests it.
 *
 * <p>With a filter, a value counts the series that pass every other facet: what choosing it would
 * show. The values of its own facet do not count, since they widen the choice. A value that keeps
 * nothing stays, with 0.
 *
 * @param total the image series of the patient, whatever the filter
 * @param modalities series per modality, in alphabetical order
 * @param studies series per study, in the order the explorer shows the studies
 * @param objectKinds series referenced by at least one object of the kind
 * @param interestAny series with at least one image of interest
 * @param interestSources series with an image of interest pointed at by the source
 * @param downloadStates series per download state
 */
public record FacetCounts(
    int total,
    Map<MediaSeriesGroup, Integer> studies,
    Map<String, Integer> modalities,
    Map<ObjectKind, Integer> objectKinds,
    int interestAny,
    Map<InterestSource, Integer> interestSources,
    Map<DownloadState, Integer> downloadStates) {

  /** The criteria of the filter, combined with AND. */
  public enum Facet {
    TEXT,
    STUDY,
    MODALITY,
    OBJECTS,
    INTEREST,
    STATE
  }

  /** The filter as the counts see it. */
  @FunctionalInterface
  public interface Criteria {
    /** The facets the series does not pass, empty when it is shown. */
    Set<Facet> failed(MediaSeriesGroup series, MediaSeriesGroup study);
  }

  public static final FacetCounts EMPTY =
      new FacetCounts(0, Map.of(), Map.of(), Map.of(), 0, Map.of(), Map.of());

  public FacetCounts {
    studies = Collections.unmodifiableMap(new LinkedHashMap<>(studies));
    modalities = Collections.unmodifiableMap(new TreeMap<>(modalities));
    objectKinds = unmodifiable(ObjectKind.class, objectKinds);
    interestSources = unmodifiable(InterestSource.class, interestSources);
    downloadStates = unmodifiable(DownloadState.class, downloadStates);
  }

  /** Counts the facet values over the image series of the patient; empty without a patient. */
  public static FacetCounts of(DicomModel model, MediaSeriesGroup patient) {
    return of(model, patient, (_, _) -> Set.of());
  }

  /** Counts the facet values given the criteria set in the other facets. */
  public static FacetCounts of(DicomModel model, MediaSeriesGroup patient, Criteria criteria) {
    if (model == null || patient == null) {
      return EMPTY;
    }
    int total = 0;
    int interestAny = 0;
    Map<MediaSeriesGroup, Integer> studies = new LinkedHashMap<>();
    Map<String, Integer> modalities = new TreeMap<>();
    Map<ObjectKind, Integer> kinds = new EnumMap<>(ObjectKind.class);
    Map<InterestSource, Integer> sources = new EnumMap<>(InterestSource.class);
    Map<DownloadState, Integer> states = new EnumMap<>(DownloadState.class);
    for (MediaSeriesGroup study : StudyContents.studiesOf(model, patient)) {
      List<SeriesItem> series = StudyContents.seriesOf(model, study); // no object is counted
      studies.put(study, 0);
      for (SeriesItem item : series) {
        total++;
        Set<Facet> failed = criteria.failed(item.series(), study);
        studies.merge(study, passes(failed, Facet.STUDY), Integer::sum);
        if (StringUtil.hasText(item.modality())) {
          modalities.merge(item.modality(), passes(failed, Facet.MODALITY), Integer::sum);
        }
        for (ObjectKind kind : StudyContents.kindsReferencing(item.seriesUID())) {
          kinds.merge(kind, passes(failed, Facet.OBJECTS), Integer::sum);
        }
        Interest interest = Interest.of(item.series());
        if (!interest.isEmpty()) {
          int kept = passes(failed, Facet.INTEREST);
          interestAny += kept;
          for (InterestSource source : interest.sources()) {
            sources.merge(source, kept, Integer::sum);
          }
        }
        states.merge(item.downloadState(), passes(failed, Facet.STATE), Integer::sum);
      }
    }
    return new FacetCounts(total, studies, modalities, kinds, interestAny, sources, states);
  }

  /** 1 when no other facet than this one rejects the series. */
  private static int passes(Set<Facet> failed, Facet facet) {
    return failed.isEmpty() || (failed.size() == 1 && failed.contains(facet)) ? 1 : 0;
  }

  public boolean isEmpty() {
    return total == 0;
  }

  /** True when some series have images of interest, even if the filter hides them. */
  public boolean hasInterest() {
    return interestAny > 0 || !interestSources.isEmpty();
  }

  /**
   * True when some series are not downloaded or being downloaded, even if the filter hides them.
   */
  public boolean hasTransfers() {
    return downloadStates.containsKey(DownloadState.PENDING)
        || downloadStates.containsKey(DownloadState.INCOMPLETE)
        || downloadStates.containsKey(DownloadState.DOWNLOADING);
  }

  private static <K extends Enum<K>> Map<K, Integer> unmodifiable(
      Class<K> type, Map<K, Integer> map) {
    Map<K, Integer> copy = new EnumMap<>(type);
    copy.putAll(map);
    return Collections.unmodifiableMap(copy);
  }
}
