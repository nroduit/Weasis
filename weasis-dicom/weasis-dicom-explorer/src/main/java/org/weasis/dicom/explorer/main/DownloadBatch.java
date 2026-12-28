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

import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.dcm4che3.data.Tag;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.wado.LoadSeries;

/**
 * The downloads since the queue was last empty: a finished series leaves the queue, and still
 * counts in "4 of 12 series" until all of them are done.
 */
final class DownloadBatch {

  /** One series: its last task, as a resumed transfer is another one, and its instances. */
  private record Entry(LoadSeries task, int done, int total) {}

  /**
   * @param active the series downloading or waiting
   * @param stopped the series never started, or stopped
   * @param missing the series whose download ended without some instances
   * @param started some instances have been received
   * @param images the instances received
   * @param totalImages the instances to receive, 0 when the number of one series is unknown
   * @param objects the modality of each series of objects (KO, PR, SEG...) that misses some of
   *     them; not in the other numbers, as the explorer does not list these series
   */
  record Progress(
      int series,
      int complete,
      int active,
      int stopped,
      int missing,
      boolean started,
      int images,
      int totalImages,
      List<String> objects) {

    static final Progress NONE = new Progress(0, 0, 0, 0, 0, false, 0, 0, List.of());

    boolean isEmpty() {
      return series == 0 && objects.isEmpty();
    }

    /** The series the explorer lists that are not complete. */
    int unfinished() {
      return remaining() + missing;
    }

    int remaining() {
      return active + stopped;
    }

    /** From 0 to 1, by instance when their number is known, else by series. */
    double fraction() {
      if (totalImages > 0) {
        return Math.clamp((double) images / totalImages, 0.0, 1.0);
      }
      return series == 0 ? 0 : (double) complete / series;
    }
  }

  private final Map<DicomSeries, Entry> entries = new LinkedHashMap<>();

  /** The transfers of hidden series that ended without some objects; they are never queued. */
  private final Set<LoadSeries> objects = new LinkedHashSet<>();

  /** Reads the queue; called on the event thread. */
  Progress update(Collection<LoadSeries> tasks) {
    objects.removeIf(t -> !isMissing(t));
    if (tasks.isEmpty() && !hasMissing()) {
      entries.clear();
      return Progress.NONE;
    }
    Map<DicomSeries, LoadSeries> queued = new LinkedHashMap<>();
    // While a transfer is resumed its former task is still there: the last one counts
    tasks.forEach(t -> queued.merge(t.getDicomSeries(), t, (a, b) -> a.isStopped() ? b : a));
    leave(queued);
    queued.forEach((series, task) -> entries.put(series, entry(series, task)));
    return sum(queued);
  }

  /** Counts a series that ended, maybe too fast for its task to be seen in the queue. */
  void ended(LoadSeries task) {
    if (!isMissing(task)) {
      return;
    }
    if (DicomModel.isHiddenModality(task.getDicomSeries())) {
      objects.add(task);
    } else {
      entries.put(task.getDicomSeries(), entry(task.getDicomSeries(), task));
    }
  }

  /** Forgets the series counted so far; those of objects are kept, only this class knows them. */
  void clearSeries() {
    entries.clear();
  }

  void clear() {
    entries.clear();
    objects.clear();
  }

  boolean hasMissing() {
    return !missing().isEmpty();
  }

  /** The transfers to start again to get the instances missing. */
  List<LoadSeries> missing() {
    return Stream.concat(entries.values().stream().map(Entry::task), objects.stream())
        .filter(DownloadBatch::isMissing)
        .toList();
  }

  /** The transfer is detached from its series when the patient is closed. */
  private static boolean isMissing(LoadSeries task) {
    return task.isIncomplete() && task.getDicomSeries().getSeriesLoader() == task;
  }

  /** A series no longer queued is complete, misses images, or was removed with its patient. */
  private void leave(Map<DicomSeries, LoadSeries> queued) {
    Iterator<Map.Entry<DicomSeries, Entry>> it = entries.entrySet().iterator();
    while (it.hasNext()) {
      Map.Entry<DicomSeries, Entry> e = it.next();
      if (!queued.containsKey(e.getKey())) {
        LoadSeries task = e.getValue().task();
        if (task.isStopped() || !task.isDone() || (task.isIncomplete() && !isMissing(task))) {
          it.remove();
        } else if (isMissing(task)) {
          e.setValue(entry(e.getKey(), task));
        } else {
          int total = e.getValue().total();
          e.setValue(new Entry(task, total, total));
        }
      }
    }
  }

  private static Entry entry(DicomSeries series, LoadSeries task) {
    int done = task.getProgressBar() == null ? 0 : task.getProgressBar().getValue();
    Integer announced = TagD.getTagValue(series, Tag.NumberOfSeriesRelatedInstances, Integer.class);
    int total = announced == null ? 0 : announced;
    if (total <= 0) {
      Transfer transfer = Transfer.of(series);
      total = transfer == null ? 0 : transfer.total();
    }
    return new Entry(task, total > 0 ? Math.min(done, total) : done, total);
  }

  private Progress sum(Map<DicomSeries, LoadSeries> queued) {
    int stopped = (int) queued.values().stream().filter(LoadSeries::isStopped).count();
    int images = entries.values().stream().mapToInt(Entry::done).sum();
    boolean known = entries.values().stream().allMatch(e -> e.total() > 0);
    int total = known ? entries.values().stream().mapToInt(Entry::total).sum() : 0;
    int missing =
        (int)
            entries.entrySet().stream()
                .filter(e -> !queued.containsKey(e.getKey()) && isMissing(e.getValue().task()))
                .count();
    int complete = entries.size() - queued.size() - missing;
    return new Progress(
        entries.size(),
        complete,
        queued.size() - stopped,
        stopped,
        missing,
        images > 0 || complete > 0,
        images,
        total,
        objects.stream()
            .map(t -> TagD.getTagValue(t.getDicomSeries(), Tag.Modality, String.class))
            .toList());
  }
}
