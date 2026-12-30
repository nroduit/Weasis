/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.codec;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Function;
import org.dcm4che3.data.Tag;
import org.dcm4che3.util.TagUtils;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.media.data.TagW.TagType;
import org.weasis.core.api.provenance.Provenance;
import org.weasis.dicom.codec.utils.DicomMediaUtils;

/**
 * The time axis of a series acquired several times over the same anatomy: its phases, their times
 * and what decided the grouping.
 *
 * <p>The phases of a series stored as one series are found in this order: the frames sharing one
 * Temporal Position Index, else the images sharing one Temporal Position Identifier, else one
 * Trigger Time, else the k-th acquisition at every slice position when every position was acquired
 * the same number of times. A phase is handed out as a transient series of the parent's images, so
 * it pairs, previews and builds like a series of its own; the same axis comes back for the same
 * series until its images change.
 *
 * <p>The series is navigated along time only when {@link #isNavigable()}: several phases, each of
 * several slices, all covering the same slice positions. A series of one image per phase stays a
 * plain stack, which already is its time axis, and still gives its times to a curve.
 */
public final class TimeAxis {

  /** What decided the phases of a series. */
  public enum Grouping {
    TEMPORAL_POSITION_INDEX(
        Tag.TemporalPositionIndex, "frames sharing one Temporal Position Index"),
    TEMPORAL_POSITION_IDENTIFIER(
        Tag.TemporalPositionIdentifier, "images sharing one Temporal Position Identifier"),
    TRIGGER_TIME(Tag.TriggerTime, "images sharing one Trigger Time"),
    REPEATED_POSITIONS(
        Tag.ImagePositionPatient, "every slice position acquired the same number of times"),
    SERIES_GROUP(Tag.SeriesInstanceUID, "one series per phase, grouped by the reader"),
    NONE(0, "no temporal mark and no repeated position");

    private final int tag;
    private final String detail;

    Grouping(int tag, String detail) {
      this.tag = tag;
      this.detail = detail;
    }

    /** The attribute that decided, {@code 0} when nothing did. */
    public int tag() {
      return tag;
    }

    public String detail() {
      return detail;
    }
  }

  /** What the positions on the axis are. */
  public enum Kind {
    /** Seconds from the origin. */
    TIME,
    /** Milliseconds from the R wave of a gated acquisition: the axis wraps around when played. */
    CARDIAC,
    /** No time found: the phase index alone, shown without a unit. */
    INDEX
  }

  /** Where the zero of the axis is. */
  public enum Origin {
    /** Contrast/Bolus Start Time: phases before the injection have a negative time. */
    INJECTION,
    /** Frame Reference Time counts from the start of the acquisition. */
    ACQUISITION_START,
    FIRST_PHASE,
    R_WAVE,
    NONE
  }

  /**
   * One phase of a dynamic series.
   *
   * @param parent the series the phase belongs to
   * @param index 1-based index along the axis
   * @param images the images of the phase, ordered along the slice normal
   * @param time the time of day of the phase, null when the images carry none
   * @param offset the position on the axis, seconds from the origin or milliseconds from the R wave
   *     by the {@link Kind} of the axis; null when no time was found
   * @param series the phase as a series of its own; the parent itself when it has one phase
   */
  public record Phase(
      MediaSeries<DicomImageElement> parent,
      int index,
      List<DicomImageElement> images,
      LocalTime time,
      Double offset,
      MediaSeries<DicomImageElement> series) {

    public int count() {
      return images.size();
    }
  }

  private record Kept(int imageCount, TimeAxis axis) {}

  /** The axis kept on the series itself: two series with one UID are two axes. */
  private static final TagW AXIS = new TagW("TimeAxis", TagType.OBJECT); // NON-NLS

  /** The phase a transient phase series stands for, kept on that series. */
  private static final TagW PHASE = new TagW("TimeAxisPhase", TagType.OBJECT); // NON-NLS

  /** Two slices closer than this, in mm, are at the same position. */
  private static final double POSITION_SCALE = 100.0;

  private final MediaSeries<DicomImageElement> series;
  private final List<Phase> phases;
  private final Grouping grouping;
  private final Kind kind;
  private final Origin origin;
  private final int timeTag;
  private final String plainReason;
  private final List<MediaSeries<DicomImageElement>> members;
  private final Map<DicomImageElement, Integer> phaseOfImage = new IdentityHashMap<>();

  private TimeAxis(
      MediaSeries<DicomImageElement> series,
      List<Phase> phases,
      Grouping grouping,
      Kind kind,
      Origin origin,
      int timeTag,
      String plainReason,
      List<MediaSeries<DicomImageElement>> members) {
    this.series = series;
    this.phases = List.copyOf(phases);
    this.grouping = grouping;
    this.kind = kind;
    this.origin = origin;
    this.timeTag = timeTag;
    this.plainReason = plainReason;
    this.members = members == null ? List.of() : List.copyOf(members);
    for (Phase phase : phases) {
      for (DicomImageElement image : phase.images()) {
        phaseOfImage.put(image, phase.index());
      }
    }
  }

  /** The time axis of the series; an axis of one phase holding every image when it has none. */
  public static synchronized TimeAxis of(MediaSeries<DicomImageElement> series) {
    int count = series.size(null);
    if (series.getTagValue(AXIS) instanceof Kept kept
        && kept.imageCount() == count
        && kept.axis().series == series) {
      return kept.axis();
    }
    TimeAxis axis = build(series);
    keep(series, axis, count);
    return axis;
  }

  private static void keep(MediaSeries<DicomImageElement> series, TimeAxis axis, int count) {
    series.setTag(AXIS, new Kept(count, axis));
    if (!axis.members.isEmpty()) {
      // The members of a group are real series: they keep their own identity
      return;
    }
    for (Phase phase : axis.phases) {
      if (phase.series() != series) {
        phase.series().setTag(PHASE, phase);
      }
    }
  }

  /** The phases of the series; one phase holding every image when it is not dynamic. */
  public static List<Phase> phases(MediaSeries<DicomImageElement> series) {
    return of(series).phases();
  }

  /** Whether the series holds several phases. */
  public static boolean isDynamic(MediaSeries<DicomImageElement> series) {
    return phases(series).size() > 1;
  }

  /** The phase a transient phase series stands for, empty for a real series. */
  public static Optional<Phase> phaseOf(MediaSeries<?> series) {
    return series != null && series.getTagValue(PHASE) instanceof Phase phase
        ? Optional.of(phase)
        : Optional.empty();
  }

  /** The phase of the series, or the series when no phase is named. */
  public static MediaSeries<DicomImageElement> operand(
      MediaSeries<DicomImageElement> series, Integer phase) {
    if (phase == null) {
      return series;
    }
    List<Phase> phases = phases(series);
    if (phase > phases.size()) {
      throw new IllegalStateException(
          "The series has " + phases.size() + " phase(s), not " + phase); // NON-NLS
    }
    return phases.get(phase - 1).series();
  }

  /**
   * The series of one acquisition stored as one series per phase, read as one dynamic series: a
   * transient series of all their images whose phases are the members, in the order of their times.
   * The members are never merged on their own; the reader or a rule asks for it.
   *
   * @throws IllegalArgumentException when fewer than two series are given or one is empty
   */
  public static synchronized MediaSeries<DicomImageElement> group(
      List<? extends MediaSeries<DicomImageElement>> seriesList) {
    if (seriesList == null || seriesList.size() < 2) {
      throw new IllegalArgumentException("A dynamic group needs two series or more"); // NON-NLS
    }
    List<MediaSeries<DicomImageElement>> ordered = new ArrayList<>(seriesList);
    List<List<DicomImageElement>> groups = new ArrayList<>();
    Map<MediaSeries<DicomImageElement>, List<DicomImageElement>> slices = new IdentityHashMap<>();
    for (MediaSeries<DicomImageElement> member : ordered) {
      List<DicomImageElement> images = sortedSlices(member);
      if (images.isEmpty()) {
        throw new IllegalArgumentException("A series of the group has no image"); // NON-NLS
      }
      slices.put(member, images);
    }
    ordered.sort(
        Comparator.comparing(
            (MediaSeries<DicomImageElement> s) -> timeOfDay(slices.get(s)),
            Comparator.nullsLast(Comparator.naturalOrder())));
    StringBuilder uid = new StringBuilder("group"); // NON-NLS
    for (MediaSeries<DicomImageElement> member : ordered) {
      groups.add(slices.get(member));
      uid.append('+').append(uidOf(member));
    }
    MediaSeries<DicomImageElement> first = ordered.getFirst();
    DicomSeries group = new DicomSeries(uid.toString());
    copyTags(first, group);
    group.setTag(TagW.SubseriesInstanceUID, uid.toString());
    for (List<DicomImageElement> images : groups) {
      group.addAll(images);
    }
    TimeAxis axis = assemble(group, groups, Grouping.SERIES_GROUP, ordered);
    keep(group, axis, group.size(null));
    return group;
  }

  /** The series the axis describes. */
  public MediaSeries<DicomImageElement> series() {
    return series;
  }

  public List<Phase> phases() {
    return phases;
  }

  public int size() {
    return phases.size();
  }

  /** The phase at the 1-based index, clamped to the axis. */
  public Phase phase(int index) {
    return phases.get(Math.clamp(index, 1, phases.size()) - 1);
  }

  public Grouping grouping() {
    return grouping;
  }

  public Kind kind() {
    return kind;
  }

  public Origin origin() {
    return origin;
  }

  /** The member series of a dynamic group across series, empty for a series of its own. */
  public List<MediaSeries<DicomImageElement>> members() {
    return members;
  }

  /** The 1-based phase of the image, {@code 0} when the image is not of this series. */
  public int phaseOf(DicomImageElement image) {
    Integer index = image == null ? null : phaseOfImage.get(image);
    return index == null ? 0 : index;
  }

  /**
   * Whether the series is read along two axes: several phases of several slices that cover the same
   * slice positions.
   */
  public boolean isNavigable() {
    return plainReason == null;
  }

  /** Why the series stays a plain stack, null when it is navigated along time. */
  public String plainReason() {
    return plainReason;
  }

  /** Whether every phase has a position on the axis, so a curve has real times. */
  public boolean hasTimes() {
    return kind != Kind.INDEX;
  }

  /** The positions of the phases on the axis; the 1-based indexes when no time was found. */
  public double[] offsets() {
    double[] values = new double[phases.size()];
    for (int i = 0; i < values.length; i++) {
      Double offset = phases.get(i).offset();
      values[i] = offset == null ? i + 1.0 : offset;
    }
    return values;
  }

  /**
   * The milliseconds each phase stays on screen when the axis is played in real time: the gap to
   * the next phase, the mean gap for the last one. Null when the axis has no times.
   */
  public double[] durations() {
    if (!hasTimes() || phases.size() < 2) {
      return null;
    }
    double[] offsets = offsets();
    double toMs = kind == Kind.CARDIAC ? 1.0 : 1000.0;
    double[] durations = new double[offsets.length];
    double sum = 0;
    for (int i = 0; i < offsets.length - 1; i++) {
      durations[i] = Math.max(1.0, (offsets[i + 1] - offsets[i]) * toMs);
      sum += durations[i];
    }
    durations[offsets.length - 1] = sum / (offsets.length - 1);
    return durations;
  }

  /** The position of a phase as the reader sees it: {@code +48 s}, {@code 320 ms}, empty. */
  public String label(int index) {
    Double offset = phase(index).offset();
    if (offset == null || kind == Kind.INDEX) {
      return "";
    }
    if (kind == Kind.CARDIAC) {
      return Math.round(offset) + " ms"; // NON-NLS
    }
    double rounded = Math.abs(offset) < 100 ? Math.round(offset * 10.0) / 10.0 : Math.round(offset);
    String text =
        rounded == Math.rint(rounded) ? String.valueOf((long) rounded) : String.valueOf(rounded);
    return (rounded > 0 ? "+" : "") + text + " s"; // NON-NLS
  }

  /** What decided the phases and their times, for the reader who asks where a value comes from. */
  public Provenance provenance() {
    String times =
        switch (kind) {
          case INDEX -> "no time found, phases shown by index";
          case CARDIAC ->
              "times from " + TagUtils.toString(Tag.TriggerTime) + " (ms from the R wave)";
          case TIME ->
              "times from "
                  + TagUtils.toString(timeTag)
                  + (origin == Origin.INJECTION
                      ? ", zero at " + TagUtils.toString(Tag.ContrastBolusStartTime)
                      : origin == Origin.ACQUISITION_START
                          ? ", zero at the start of the acquisition"
                          : ", zero at the first phase");
        };
    String detail =
        phases.size()
            + " phase(s): "
            + grouping.detail()
            + "; "
            + times
            + (plainReason == null ? "" : "; " + plainReason);
    return grouping == Grouping.NONE
        ? Provenance.heuristic("time.axis.none", detail) // NON-NLS
        : Provenance.header(TagUtils.toString(grouping.tag()), detail);
  }

  private static TimeAxis build(MediaSeries<DicomImageElement> series) {
    // Positions computed and ordered along the normal, as the pairing of the slices needs them
    List<DicomImageElement> images = sortedSlices(series);
    if (images.isEmpty()) {
      return assemble(series, List.of(images), Grouping.NONE, null);
    }
    // The frames of an enhanced multi-frame image carry the Temporal Position Index of their
    // Frame Content macro; single-frame images the Temporal Position Identifier
    Grouping grouping = Grouping.TEMPORAL_POSITION_INDEX;
    List<List<DicomImageElement>> groups =
        byTag(images, img -> TagD.getTagValue(img, Tag.TemporalPositionIndex, Integer.class));
    if (groups == null) {
      grouping = Grouping.TEMPORAL_POSITION_IDENTIFIER;
      groups =
          byTag(
              images, img -> TagD.getTagValue(img, Tag.TemporalPositionIdentifier, Integer.class));
    }
    if (groups == null) {
      grouping = Grouping.TRIGGER_TIME;
      groups = byTag(images, img -> TagD.getTagValue(img, Tag.TriggerTime, Double.class));
    }
    if (groups == null) {
      grouping = Grouping.REPEATED_POSITIONS;
      groups = byRepeatedPositions(images);
    }
    if (groups == null) {
      grouping = Grouping.NONE;
      groups = List.of(images);
    }
    return assemble(series, groups, grouping, null);
  }

  private static TimeAxis assemble(
      MediaSeries<DicomImageElement> series,
      List<List<DicomImageElement>> groups,
      Grouping grouping,
      List<MediaSeries<DicomImageElement>> members) {
    int count = groups.size();
    for (List<DicomImageElement> group : groups) {
      group.sort(Comparator.comparingDouble(DicomMediaUtils::getSlicePositionValue));
    }
    Times times = times(groups, grouping);
    List<Phase> phases = new ArrayList<>(count);
    for (int i = 0; i < count; i++) {
      List<DicomImageElement> group = groups.get(i);
      MediaSeries<DicomImageElement> phaseSeries;
      if (count == 1) {
        phaseSeries = series;
      } else if (members != null) {
        phaseSeries = members.get(i);
      } else {
        phaseSeries = phaseSeries(series, i + 1, group);
      }
      phases.add(
          new Phase(
              series,
              i + 1,
              List.copyOf(group),
              group.isEmpty() ? null : timeOfDay(group),
              times.offsets == null ? null : times.offsets[i],
              phaseSeries));
    }
    return new TimeAxis(
        series,
        phases,
        grouping,
        times.kind,
        times.origin,
        times.tag,
        plainReason(groups),
        members);
  }

  /** Why the groups are not read along two axes, null when they are. */
  private static String plainReason(List<List<DicomImageElement>> groups) {
    if (groups.size() < 2) {
      return "the series has one phase";
    }
    List<DicomImageElement> first = groups.getFirst();
    if (first.size() < 2) {
      return "one image per phase: the stack is the time axis";
    }
    long[] positions = positions(first);
    for (int i = 1; i < positions.length; i++) {
      if (positions[i] == positions[i - 1]) {
        return "the images carry no distinct slice positions";
      }
    }
    for (int g = 1; g < groups.size(); g++) {
      List<DicomImageElement> group = groups.get(g);
      if (group.size() != first.size()) {
        return "phase " + (g + 1) + " has " + group.size() + " images, not " + first.size();
      }
      long[] other = positions(group);
      for (int i = 0; i < other.length; i++) {
        if (other[i] != positions[i]) {
          return "phase " + (g + 1) + " does not cover the slice positions of the first phase";
        }
      }
    }
    return null;
  }

  private static long[] positions(List<DicomImageElement> images) {
    long[] positions = new long[images.size()];
    for (int i = 0; i < positions.length; i++) {
      positions[i] =
          Math.round(DicomMediaUtils.getSlicePositionValue(images.get(i)) * POSITION_SCALE);
    }
    return positions;
  }

  private record Times( // NOSONAR a carrier, never compared
      double[] offsets, Kind kind, Origin origin, int tag) {
    static final Times NONE = new Times(null, Kind.INDEX, Origin.NONE, 0);
  }

  /**
   * The position of each phase, from the first source every phase has: Frame Reference Time, Frame
   * Acquisition DateTime, Trigger Time, then Acquisition Time and Content Time.
   */
  private static Times times(List<List<DicomImageElement>> groups, Grouping grouping) {
    int count = groups.size();
    if (count < 2 || groups.stream().anyMatch(List::isEmpty)) {
      return Times.NONE;
    }
    // Frame Reference Time: milliseconds from the start of the acquisition (dynamic PET and NM)
    double[] offsets =
        numbers(groups, img -> TagD.getTagValue(img, Tag.FrameReferenceTime, Double.class));
    if (increasing(offsets)) {
      for (int i = 0; i < count; i++) {
        offsets[i] /= 1000.0;
      }
      return new Times(offsets, Kind.TIME, Origin.ACQUISITION_START, Tag.FrameReferenceTime);
    }
    DicomImageElement firstImage = groups.getFirst().getFirst();
    LocalDateTime[] dateTimes = new LocalDateTime[count];
    boolean allDateTimes = true;
    for (int i = 0; i < count && allDateTimes; i++) {
      for (DicomImageElement image : groups.get(i)) {
        LocalDateTime value =
            TagD.getTagValue(image, Tag.FrameAcquisitionDateTime, LocalDateTime.class);
        if (value != null && (dateTimes[i] == null || value.isBefore(dateTimes[i]))) {
          dateTimes[i] = value;
        }
      }
      allDateTimes = dateTimes[i] != null;
    }
    if (allDateTimes) {
      offsets = new double[count];
      for (int i = 0; i < count; i++) {
        Duration elapsed = Duration.between(dateTimes[0], dateTimes[i]); // NOSONAR no zone here
        offsets[i] = elapsed.toMillis() / 1000.0;
      }
      if (increasing(offsets)) {
        return fromInjection(
            offsets, dateTimes[0].toLocalTime(), firstImage, Tag.FrameAcquisitionDateTime);
      }
    }
    offsets = numbers(groups, img -> TagD.getTagValue(img, Tag.TriggerTime, Double.class));
    if (increasing(offsets)) {
      if (grouping == Grouping.TRIGGER_TIME || isGated(firstImage)) {
        return new Times(offsets, Kind.CARDIAC, Origin.R_WAVE, Tag.TriggerTime);
      }
      // Some scanners write the time from the start of a dynamic acquisition in Trigger Time
      double start = offsets[0];
      for (int i = 0; i < count; i++) {
        offsets[i] = (offsets[i] - start) / 1000.0;
      }
      return new Times(offsets, Kind.TIME, Origin.FIRST_PHASE, Tag.TriggerTime);
    }
    for (int tag : new int[] {Tag.AcquisitionTime, Tag.ContentTime}) {
      LocalTime[] timesOfDay = new LocalTime[count];
      boolean all = true;
      for (int i = 0; i < count && all; i++) {
        timesOfDay[i] = earliest(groups.get(i), tag);
        all = timesOfDay[i] != null;
      }
      if (!all) {
        continue;
      }
      offsets = new double[count];
      for (int i = 1; i < count; i++) {
        double gap = Duration.between(timesOfDay[i - 1], timesOfDay[i]).toNanos() / 1e9;
        // An acquisition that goes over midnight
        offsets[i] = offsets[i - 1] + (gap < -43200 ? gap + 86400 : gap);
      }
      if (increasing(offsets)) {
        return fromInjection(offsets, timesOfDay[0], firstImage, tag);
      }
    }
    return Times.NONE;
  }

  /** Moves the zero of the axis to the injection when the object gives it near the phases. */
  private static Times fromInjection(
      double[] offsets, LocalTime first, DicomImageElement image, int tag) {
    LocalTime injection = TagD.getTagValue(image, Tag.ContrastBolusStartTime, LocalTime.class);
    if (injection != null && first != null) {
      double shift = Duration.between(injection, first).toNanos() / 1e9;
      double last = offsets[offsets.length - 1];
      // An injection after the last phase or hours before the first is not of this acquisition
      if (shift > -last && shift < 3600) {
        for (int i = 0; i < offsets.length; i++) {
          offsets[i] += shift;
        }
        return new Times(offsets, Kind.TIME, Origin.INJECTION, tag);
      }
    }
    return new Times(offsets, Kind.TIME, Origin.FIRST_PHASE, tag);
  }

  private static boolean isGated(DicomImageElement image) {
    return TagD.getTagValue(image, Tag.CardiacNumberOfImages, Integer.class) != null
        || TagD.getTagValue(image, Tag.NominalInterval, Integer.class) != null
        || TagD.getTagValue(image, Tag.HeartRate, Integer.class) != null;
  }

  /** The smallest value of each group, null when an image of a group has none. */
  private static double[] numbers(
      List<List<DicomImageElement>> groups, Function<DicomImageElement, Double> value) {
    double[] numbers = new double[groups.size()];
    for (int i = 0; i < numbers.length; i++) {
      double min = Double.POSITIVE_INFINITY;
      for (DicomImageElement image : groups.get(i)) {
        Double v = value.apply(image);
        if (v == null) {
          return null;
        }
        min = Math.min(min, v);
      }
      numbers[i] = min;
    }
    return numbers;
  }

  private static boolean increasing(double[] values) {
    if (values == null) {
      return false;
    }
    for (int i = 1; i < values.length; i++) {
      if (!(values[i] > values[i - 1])) {
        return false;
      }
    }
    return true;
  }

  private static LocalTime earliest(Collection<DicomImageElement> images, int tag) {
    LocalTime earliest = null;
    for (DicomImageElement image : images) {
      LocalTime time = TagD.getTagValue(image, tag, LocalTime.class);
      if (time != null && (earliest == null || time.isBefore(earliest))) {
        earliest = time;
      }
    }
    return earliest;
  }

  /** The time of day a phase was acquired: its earliest Acquisition Time, else Content Time. */
  private static LocalTime timeOfDay(List<DicomImageElement> images) {
    LocalTime time = earliest(images, Tag.AcquisitionTime);
    return time != null ? time : earliest(images, Tag.ContentTime);
  }

  /** The images of a series with their slice positions computed, ordered along the normal. */
  public static List<DicomImageElement> sortedSlices(MediaSeries<DicomImageElement> series) {
    List<DicomImageElement> images = new ArrayList<>(series.copyOfMedias(null, null));
    images.forEach(DicomMediaUtils::computeSlicePosition);
    images.sort(Comparator.comparingDouble(DicomMediaUtils::getSlicePositionValue));
    return images;
  }

  /** Groups by a temporal tag, in its order; null when the tag does not split the series. */
  private static <T extends Comparable<T>> List<List<DicomImageElement>> byTag(
      List<DicomImageElement> images, Function<DicomImageElement, T> key) {
    TreeMap<T, List<DicomImageElement>> groups = new TreeMap<>();
    for (DicomImageElement image : images) {
      T value = key.apply(image);
      if (value == null) {
        return null;
      }
      groups.computeIfAbsent(value, v -> new ArrayList<>()).add(image);
    }
    return groups.size() > 1 ? new ArrayList<>(groups.values()) : null;
  }

  /**
   * Every position acquired k times gives k phases, the acquisitions at one position ordered by
   * their time; null when the positions were not all acquired the same number of times.
   */
  private static List<List<DicomImageElement>> byRepeatedPositions(List<DicomImageElement> images) {
    TreeMap<Long, List<DicomImageElement>> atPosition = new TreeMap<>();
    for (DicomImageElement image : images) {
      long key = Math.round(DicomMediaUtils.getSlicePositionValue(image) * 1000);
      atPosition.computeIfAbsent(key, k -> new ArrayList<>()).add(image);
    }
    int repeats = atPosition.firstEntry().getValue().size();
    if (repeats < 2 || atPosition.values().stream().anyMatch(l -> l.size() != repeats)) {
      return null;
    }
    Comparator<DicomImageElement> order =
        Comparator.comparing(
                TimeAxis::acquisitionTime, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(
                img -> TagD.getTagValue(img, Tag.InstanceNumber, Integer.class),
                Comparator.nullsLast(Comparator.naturalOrder()));
    List<List<DicomImageElement>> phases = new ArrayList<>(repeats);
    for (int i = 0; i < repeats; i++) {
      phases.add(new ArrayList<>(atPosition.size()));
    }
    for (List<DicomImageElement> acquisitions : atPosition.values()) {
      acquisitions.sort(order);
      for (int i = 0; i < repeats; i++) {
        phases.get(i).add(acquisitions.get(i));
      }
    }
    return phases;
  }

  /** A series of the phase's images that carries the tags of its parent and names the phase. */
  private static MediaSeries<DicomImageElement> phaseSeries(
      MediaSeries<DicomImageElement> parent, int index, List<DicomImageElement> images) {
    String uid = uidOf(parent);
    DicomSeries phase = new DicomSeries(uid + "#" + index); // NON-NLS
    copyTags(parent, phase);
    phase.setTag(TagD.get(Tag.SeriesInstanceUID), uid);
    String description = TagD.getTagValue(parent, Tag.SeriesDescription, String.class);
    phase.setTag(
        TagD.get(Tag.SeriesDescription),
        (description == null ? "" : description + " ") + "p" + index); // NON-NLS
    phase.setTag(TagW.SubseriesInstanceUID, uid + "#" + index); // NON-NLS
    phase.addAll(images);
    return phase;
  }

  private static void copyTags(MediaSeries<DicomImageElement> from, DicomSeries to) {
    for (Iterator<Entry<TagW, Object>> it = from.getTagEntrySetIterator(); it.hasNext(); ) {
      Entry<TagW, Object> entry = it.next();
      if (entry.getKey() != AXIS && entry.getKey() != PHASE) {
        to.setTag(entry.getKey(), entry.getValue());
      }
    }
  }

  /**
   * The identifier a series is named by: the one of its parent for a phase, the sub-series one for
   * a split or derived series, else the Series Instance UID.
   */
  public static String uidOf(MediaSeries<?> series) {
    Optional<Phase> phase = phaseOf(series);
    if (phase.isPresent()) {
      // a phase taken out of a series is named by its parent and its index
      return uidOf(phase.get().parent());
    }
    if (series.getTagValue(TagW.SubseriesInstanceUID) instanceof String sub && !sub.isBlank()) {
      return sub;
    }
    return TagD.getTagValue(series, Tag.SeriesInstanceUID, String.class);
  }

  private static LocalTime acquisitionTime(DicomImageElement image) {
    LocalTime time = TagD.getTagValue(image, Tag.AcquisitionTime, LocalTime.class);
    return time != null ? time : TagD.getTagValue(image, Tag.ContentTime, LocalTime.class);
  }
}
