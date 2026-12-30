/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.wado;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.MediaSeriesGroupNode;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.explorer.DicomModel;

/**
 * Starts the downloads a hanging protocol decides: the series it shows, in the order it shows them,
 * and every series of a patient nothing hangs. Only the series of a load that follows the protocol
 * are touched ({@link DownloadStrategy}): a series the user stopped, or one of a load that starts
 * nothing by itself, stays as it is.
 */
public final class SelectiveDownload {

  private SelectiveDownload() {}

  /** The series of a patient with a download attached, by Series Instance UID. */
  private static Map<String, List<LoadSeries>> loaders(DicomModel model, MediaSeriesGroup patient) {
    Map<String, List<LoadSeries>> loaders = new LinkedHashMap<>();
    if (model == null || patient == null) {
      return loaders;
    }
    for (MediaSeriesGroup study : model.getChildren(patient)) {
      for (MediaSeriesGroup group : model.getChildren(study)) {
        if (group instanceof DicomSeries series
            && series.getSeriesLoader() instanceof LoadSeries loader) {
          Object uid = series.getTagValue(series.getTagID());
          loaders.computeIfAbsent(String.valueOf(uid), _ -> new ArrayList<>()).add(loader);
        }
      }
    }
    return loaders;
  }

  /** Whether the probes of a patient are still running: what its studies hold is not known yet. */
  public static boolean isProbing(DicomModel model, MediaSeriesGroup patient) {
    return loaders(model, patient).values().stream()
        .flatMap(List::stream)
        .anyMatch(LoadSeries::isProbing);
  }

  /**
   * Downloads the series a hanging shows, the first given first, ahead of what is in the queue.
   *
   * @param seriesUids Series Instance UIDs in the order they are shown
   */
  public static void request(DicomModel model, MediaSeriesGroup patient, List<String> seriesUids) {
    if (seriesUids == null || seriesUids.isEmpty()) {
      return;
    }
    List<String> order = List.copyOf(seriesUids);
    GuiExecutor.invokeAndWait(
        () -> {
          Map<String, List<LoadSeries>> loaders = loaders(model, patient);
          // one block of ranks, so that a later request, such as a series the user opens, is ahead
          int first = DownloadPriority.COUNTER.addAndGet(-order.size()) + 1;
          for (int i = 0; i < order.size(); i++) {
            for (LoadSeries loader : loaders.getOrDefault(order.get(i), List.of())) {
              loader.request(first + i);
            }
          }
        });
  }

  /**
   * Downloads every series of a patient that was waiting for a hanging protocol: nothing hangs its
   * studies, so nothing tells which series matter.
   */
  public static void requestAll(DicomModel model, MediaSeriesGroup patient) {
    requestOthers(model, patient, _ -> false);
  }

  /**
   * Downloads, behind what is asked for by name, the series of a patient that were waiting for a
   * hanging protocol, but for the ones left out.
   *
   * @param except tells the series left waiting, by Series Instance UID
   */
  public static void requestOthers(
      DicomModel model, MediaSeriesGroup patient, Predicate<String> except) {
    GuiExecutor.execute(
        () ->
            loaders(model, patient)
                .forEach(
                    (uid, list) -> {
                      if (!except.test(uid)) {
                        list.stream()
                            .filter(SelectiveDownload::waitsForProtocol)
                            .forEach(loader -> loader.request(Integer.MAX_VALUE));
                      }
                    }));
  }

  /**
   * Starts, behind what is asked for by name, the series of a patient whose load brings the other
   * series after the ones a hanging shows ({@link DownloadStrategy#PROTOCOL_THEN_REST}): the
   * hanging is planned, so their turn has come.
   *
   * @param except tells the series left waiting, by Series Instance UID
   */
  public static void releaseRest(
      DicomModel model, MediaSeriesGroup patient, Predicate<String> except) {
    GuiExecutor.execute(
        () ->
            loaders(model, patient)
                .forEach(
                    (uid, list) -> {
                      if (!except.test(uid)) {
                        list.stream()
                            .filter(LoadSeries::followsRest)
                            .forEach(loader -> loader.request(Integer.MAX_VALUE));
                      }
                    }));
  }

  /**
   * Leaves for later the series of a patient a hanging protocol does not want ahead of their
   * display, as far as their download has not begun: they stay in the explorer, counted as not
   * downloaded, and showing one downloads it.
   *
   * @param seriesUid tells the series to leave, by Series Instance UID
   */
  public static void hold(DicomModel model, MediaSeriesGroup patient, Predicate<String> seriesUid) {
    GuiExecutor.invokeAndWait(
        () ->
            loaders(model, patient)
                .forEach(
                    (uid, list) -> {
                      if (seriesUid.test(uid)) {
                        list.forEach(LoadSeries::hold);
                      }
                    }));
  }

  private static boolean waitsForProtocol(LoadSeries loader) {
    return loader.isProbing()
        || loader.getDicomSeries().getTagValue(LoadSeries.HELD_FOR_PROTOCOL) != null;
  }

  /** Whether every transfer of a list waits for the protocol: nothing else is left to download. */
  public static boolean onlyHeld(List<LoadSeries> tasks) {
    // the list of the downloads copies itself at each change: a copy needs no lock
    List<LoadSeries> copy = List.copyOf(tasks);
    return !copy.isEmpty() && copy.stream().allMatch(SelectiveDownload::isHeld);
  }

  /** Whether a series is listed but left for later because no hanging shows it. */
  public static boolean isHeld(LoadSeries loader) {
    return loader.isStopped()
        && !loader.isStoppedByUser()
        && loader.getDicomSeries().getTagValue(LoadSeries.HELD_FOR_PROTOCOL) != null;
  }

  /** The number of series of the model left for later because no hanging shows them. */
  public static long heldCount(DicomModel model) {
    long count = 0;
    for (MediaSeriesGroup patient : model.getChildren(MediaSeriesGroupNode.rootNode)) {
      count +=
          loaders(model, patient).values().stream()
              .flatMap(List::stream)
              .distinct()
              .filter(SelectiveDownload::isHeld)
              .count();
    }
    return count;
  }
}
