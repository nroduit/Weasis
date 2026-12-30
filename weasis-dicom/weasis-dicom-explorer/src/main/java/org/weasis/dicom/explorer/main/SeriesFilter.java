/*
 * Copyright (c) 2025 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.main;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.VR;
import org.weasis.core.api.media.data.IdentityMask;
import org.weasis.core.api.media.data.MediaElement;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.TagUtil;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.ObjectKind;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.explorer.items.DownloadState;
import org.weasis.dicom.explorer.items.FacetCounts.Facet;
import org.weasis.dicom.explorer.items.Interest;
import org.weasis.dicom.explorer.items.InterestSource;
import org.weasis.dicom.explorer.items.SeriesItem;
import org.weasis.dicom.explorer.items.StudyContents;
import org.weasis.dicom.ref.AnatomicRegion;
import org.weasis.dicom.ref.RegionGroup;

/**
 * Stateful filter of the series shown by the DICOM explorer, made of <b>facets</b> combined with
 * AND: free text over series and study attributes, the studies, the modalities, the kinds of
 * non-image objects referencing the series, the images of interest and the download state. The
 * search field of the explorer edits the text, the menu of the filter button every other facet; the
 * timeline strip sets the same studies as that menu.
 */
public class SeriesFilter {

  private static final int[] SERIES_TEXT_TAGS = {
    Tag.SeriesDescription, Tag.Modality, Tag.BodyPartExamined, Tag.ProtocolName
  };
  private static final int[] STUDY_TEXT_TAGS = {
    Tag.StudyDescription, Tag.StudyID, Tag.AccessionNumber
  };

  private static final Pattern SHORT_WORD = Pattern.compile("[a-z0-9]{1,2}"); // NON-NLS
  private static final Pattern UID_PART = Pattern.compile("[0-9]*\\.[0-9.]*|[0-9]{10,}"); // NON-NLS
  private static final DateTimeFormatter LONG_DATE =
      DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG);

  private String text = StringUtil.EMPTY_STRING;
  private final Set<String> modalities = new LinkedHashSet<>();
  private final Set<MediaSeriesGroup> studies = new LinkedHashSet<>();
  private final Set<ObjectKind> objectKinds = EnumSet.noneOf(ObjectKind.class);
  private final Set<DownloadState> downloadStates = EnumSet.noneOf(DownloadState.class);
  private boolean interestAny;
  private final Set<InterestSource> interestSources = EnumSet.noneOf(InterestSource.class);

  /** Returns true when at least one facet carries a criterion. */
  public boolean isActive() {
    return !text.isEmpty() || countMenuValues() > 0;
  }

  /** True when a criterion looks at the series themselves: any facet but the selected studies. */
  public boolean hasSeriesCriteria() {
    return !text.isEmpty() || countMenuValues() > studies.size();
  }

  /** The number of values chosen in the menu of the filter button: every facet but the text. */
  public int countMenuValues() {
    return studies.size()
        + modalities.size()
        + objectKinds.size()
        + downloadStates.size()
        + (interestAny ? 1 : 0)
        + interestSources.size();
  }

  /**
   * The images-of-interest facet: {@code any} keeps the series with at least one image of interest
   * whatever points at it, {@code sources} those pointed at by one of these sources; both empty
   * means no such criterion.
   */
  public boolean isInterestAny() {
    return interestAny;
  }

  public Set<InterestSource> getInterestSources() {
    return Collections.unmodifiableSet(interestSources);
  }

  public void setInterest(boolean any, Collection<InterestSource> sources) {
    // Copy first: the caller may pass the view returned by getInterestSources()
    Set<InterestSource> kept = EnumSet.noneOf(InterestSource.class);
    if (sources != null) {
      sources.stream().filter(Objects::nonNull).forEach(kept::add);
    }
    interestAny = any;
    interestSources.clear();
    interestSources.addAll(kept);
  }

  /**
   * The studies selected on the timeline strip or in the menu: a series must belong to one of them;
   * empty means no such criterion.
   */
  public Set<MediaSeriesGroup> getStudies() {
    return Collections.unmodifiableSet(studies);
  }

  public void setStudies(Collection<MediaSeriesGroup> selected) {
    studies.clear();
    if (selected != null) {
      selected.stream().filter(Objects::nonNull).forEach(studies::add);
    }
  }

  /** Forgets the selected studies that are not in {@code existing}; true when there were some. */
  boolean retainStudies(Collection<MediaSeriesGroup> existing) {
    return studies.retainAll(existing);
  }

  /** The kinds of objects a series must be referenced by; empty means no such criterion. */
  public Set<ObjectKind> getObjectKinds() {
    return Collections.unmodifiableSet(objectKinds);
  }

  public void setObjectKinds(Collection<ObjectKind> kinds) {
    objectKinds.clear();
    if (kinds != null) {
      kinds.stream().filter(Objects::nonNull).forEach(objectKinds::add);
    }
  }

  /** The download states a series must be in; empty means no such criterion. */
  public Set<DownloadState> getDownloadStates() {
    return Collections.unmodifiableSet(downloadStates);
  }

  public void setDownloadStates(Collection<DownloadState> states) {
    downloadStates.clear();
    if (states != null) {
      states.stream().filter(Objects::nonNull).forEach(downloadStates::add);
    }
  }

  public String getText() {
    return text;
  }

  /** The words to find, in any order: a series must match every one of them. */
  public void setText(String value) {
    this.text = value == null ? StringUtil.EMPTY_STRING : value.trim().toLowerCase();
  }

  public Set<String> getModalities() {
    return Set.copyOf(modalities);
  }

  public void setModalities(Collection<String> values) {
    modalities.clear();
    if (values != null) {
      values.stream().filter(StringUtil::hasText).forEach(modalities::add);
    }
  }

  /** Clears every facet. */
  public void clear() {
    text = StringUtil.EMPTY_STRING;
    modalities.clear();
    studies.clear();
    objectKinds.clear();
    downloadStates.clear();
    interestAny = false;
    interestSources.clear();
  }

  /**
   * @param series the series to test
   * @param study the study owning the series (used for study-level text search and date selection)
   * @return true if the series passes every active facet
   */
  public boolean test(MediaSeriesGroup series, MediaSeriesGroup study) {
    return (studies.isEmpty() || studies.contains(study)) && testSeries(series, study);
  }

  /**
   * The test without the selected studies: which studies have something to show, whichever is
   * selected.
   */
  public boolean testSeries(MediaSeriesGroup series, MediaSeriesGroup study) {
    if (series == null) {
      return false;
    }
    return (text.isEmpty() || matchesText(series, study))
        && (modalities.isEmpty() || modalities.contains(modalityOf(series)))
        && matchesObjects(series)
        && matchesDownloadState(series)
        && matchesInterest(series);
  }

  /** The facets the series does not pass, for the counts of the menu. */
  Set<Facet> failedFacets(MediaSeriesGroup series, MediaSeriesGroup study) {
    Set<Facet> failed = EnumSet.noneOf(Facet.class);
    if (!text.isEmpty() && !matchesText(series, study)) {
      failed.add(Facet.TEXT);
    }
    if (!studies.isEmpty() && !studies.contains(study)) {
      failed.add(Facet.STUDY);
    }
    if (!modalities.isEmpty() && !modalities.contains(modalityOf(series))) {
      failed.add(Facet.MODALITY);
    }
    if (!matchesObjects(series)) {
      failed.add(Facet.OBJECTS);
    }
    if (!matchesInterest(series)) {
      failed.add(Facet.INTEREST);
    }
    if (!matchesDownloadState(series)) {
      failed.add(Facet.STATE);
    }
    return failed;
  }

  /**
   * Whether the explorer shows a study: one of the selected studies, with a series the filter
   * keeps. Its objects alone keep it only while no criterion looks at the series, as the timeline
   * strip dims it otherwise.
   */
  boolean keepsStudy(MediaSeriesGroup study, boolean anySeries, boolean hasObjects) {
    return (studies.isEmpty() || studies.contains(study))
        && (anySeries || (hasObjects && !hasSeriesCriteria()));
  }

  private boolean matchesInterest(MediaSeriesGroup series) {
    if (!interestAny && interestSources.isEmpty()) {
      return true;
    }
    if (!(series instanceof DicomSeries dicomSeries)) {
      return false;
    }
    Interest interest = Interest.of(dicomSeries);
    if (interest.isEmpty()) {
      return false;
    }
    if (interestAny) {
      return true;
    }
    for (InterestSource source : interestSources) {
      if (interest.count(source) > 0) {
        return true;
      }
    }
    return false;
  }

  private boolean matchesObjects(MediaSeriesGroup series) {
    if (objectKinds.isEmpty()) {
      return true;
    }
    Set<ObjectKind> kinds =
        StudyContents.kindsReferencing(
            TagD.getTagValue(series, Tag.SeriesInstanceUID, String.class));
    for (ObjectKind kind : objectKinds) {
      if (kinds.contains(kind)) {
        return true;
      }
    }
    return false;
  }

  private boolean matchesDownloadState(MediaSeriesGroup series) {
    if (downloadStates.isEmpty()) {
      return true;
    }
    return series instanceof DicomSeries dicomSeries
        && downloadStates.contains(SeriesItem.downloadStateOf(dicomSeries));
  }

  private boolean matchesText(MediaSeriesGroup series, MediaSeriesGroup study) {
    for (String word : text.split("\\s+")) { // NON-NLS
      if (!matchesWord(word, series, study)) {
        return false;
      }
    }
    return true;
  }

  private static boolean matchesWord(String word, MediaSeriesGroup series, MediaSeriesGroup study) {
    for (int tag : SERIES_TEXT_TAGS) {
      if (contains(shown(series, tag), word)) {
        return true;
      }
    }
    Integer number = TagD.getTagValue(series, Tag.SeriesNumber, Integer.class);
    if (number != null && contains(number.toString(), word)) {
      return true;
    }
    if (matchesAnatomy(anatomyOf(series), word)) {
      return true;
    }
    for (int tag : STUDY_TEXT_TAGS) {
      if (contains(shown(study, tag), word)) {
        return true;
      }
    }
    return matchesDate(study, word) || matchesUid(series, study, word);
  }

  /**
   * The text of an attribute as the identity policy shows it: a filter on the value the policy
   * hides (an accession number) would tell a caller, by its count, what the value is.
   */
  private static String shown(MediaSeriesGroup group, int tag) {
    return group == null
        ? null
        : IdentityMask.maskText(TagD.get(tag), TagD.getTagValue(group, tag, String.class));
  }

  /**
   * The date of the study as the explorer shows it (masked under the identity policy), with the
   * name of the month in full, or as 2024-03-15 and 20240315.
   */
  private static boolean matchesDate(MediaSeriesGroup study, String word) {
    LocalDate date = study == null ? null : StudyStripPane.maskedDate(study);
    return date != null
        && (contains(TagUtil.formatDateTime(date), word)
            || contains(LONG_DATE.format(date), word)
            || date.toString().startsWith(word)
            || DateTimeFormatter.BASIC_ISO_DATE.format(date).startsWith(word));
  }

  /** Only a word that looks like a part of a UID: a year or a number is found in most of them. */
  private static boolean matchesUid(MediaSeriesGroup series, MediaSeriesGroup study, String word) {
    return UID_PART.matcher(word).matches()
        && (contains(shown(series, Tag.SeriesInstanceUID), word)
            || contains(shown(study, Tag.StudyInstanceUID), word));
  }

  // The meaning of the region, or the name of a region group it lies in: "chest" finds a lung CT
  private static boolean matchesAnatomy(AnatomicRegion anatomy, String word) {
    if (anatomy == null) {
      return false;
    }
    if (contains(anatomy.getRegion().getCodeMeaning(), word)) {
      return true;
    }
    for (RegionGroup group : RegionGroup.values()) {
      if (anatomy.isIn(group)
          && (contains(group.getLabel(), word) || contains(group.name().replace('_', ' '), word))) {
        return true;
      }
    }
    return false;
  }

  /**
   * The anatomy of the first image when loaded (Anatomic Region Sequence, else Body Part Examined),
   * otherwise the Body Part Examined of the series.
   */
  static AnatomicRegion anatomyOf(MediaSeriesGroup series) {
    if (series instanceof MediaSeries<?> images
        && images.getMedia(MediaSeries.MEDIA_POSITION.FIRST, null, null) instanceof MediaElement m
        && m.getTagValue(TagW.AnatomicRegion) instanceof AnatomicRegion region) {
      return region;
    }
    String bodyPart = TagD.getTagValue(series, Tag.BodyPartExamined, String.class);
    if (!StringUtil.hasText(bodyPart)) {
      return null;
    }
    Attributes attributes = new Attributes(1);
    attributes.setString(Tag.BodyPartExamined, VR.CS, bodyPart);
    return AnatomicRegion.read(attributes);
  }

  private static String modalityOf(MediaSeriesGroup series) {
    return TagD.getTagValue(series, Tag.Modality, String.class);
  }

  /**
   * True when the value holds the word. One or two Latin letters or digits must start a word of the
   * value: "ct" finds a CT, not a "reconstruction".
   */
  static boolean contains(String value, String word) {
    if (value == null) {
      return false;
    }
    String lower = value.toLowerCase();
    if (!SHORT_WORD.matcher(word).matches()) {
      return lower.contains(word);
    }
    for (int i = lower.indexOf(word); i >= 0; i = lower.indexOf(word, i + 1)) {
      if (i == 0 || !Character.isLetterOrDigit(lower.charAt(i - 1))) {
        return true;
      }
    }
    return false;
  }
}
