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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.dcm4che3.data.Tag;
import org.dcm4che3.util.UIDUtils;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.MediaSeriesGroupNode;
import org.weasis.core.api.media.data.TagW;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.DicomMediaIO;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.TagD.Level;
import org.weasis.dicom.explorer.items.Interest;

/** Images reach a series from several threads: every instance downloads on its own. */
@DisplayNameGeneration(ReplaceUnderscores.class)
class ParallelLoadingTest {
  private static final int GROUPS = 3;
  private static final int IMAGES = 15;

  @Test
  void images_loaded_in_parallel_split_into_one_part_by_group() throws Exception {
    for (int round = 0; round < 100; round++) {
      String uid = UIDUtils.createUID();
      DicomModel model = new DicomModel();
      MediaSeriesGroup study = study(model);
      DicomSeries original = series(uid);
      model.addHierarchyNode(study, original);

      List<Callable<Void>> tasks = new ArrayList<>();
      CountDownLatch start = new CountDownLatch(1);
      for (int i = 0; i < IMAGES; i++) {
        DicomImageElement image = image(uid, i);
        tasks.add(
            () -> {
              start.await();
              model.applySplittingRules(original, image);
              return null;
            });
      }
      try (ExecutorService pool = Executors.newFixedThreadPool(IMAGES)) {
        List<Future<Void>> results = tasks.stream().map(pool::submit).toList();
        start.countDown();
        for (Future<Void> result : results) {
          result.get();
        }
      }

      List<Integer> sizes =
          model.getChildren(study).stream().map(s -> ((DicomSeries) s).size(null)).toList();
      assertEquals(List.of(5, 5, 5), sizes, "round " + round);
      for (MediaSeriesGroup part : model.getChildren(study)) {
        assertEquals(
            1,
            ((DicomSeries) part)
                .copyOfMedias(null, null).stream()
                    .map(m -> m.getTagValue(TagD.get(Tag.RepetitionTime)))
                    .distinct()
                    .count(),
            "one group by part");
      }
    }
  }

  @Test
  void the_images_of_interest_are_read_while_images_arrive() throws Exception {
    String uid = UIDUtils.createUID();
    DicomSeries series = series(uid);
    List<DicomImageElement> images = new ArrayList<>();
    for (int i = 0; i < 300; i++) {
      images.add(image(uid, i));
    }
    try (ExecutorService pool = Executors.newSingleThreadExecutor()) {
      Future<?> loading = pool.submit(() -> images.forEach(series::addMedia));
      while (!loading.isDone()) {
        assertTrue(Interest.of(series).isEmpty());
      }
      loading.get();
    }
    assertEquals(300, series.size(null));
  }

  private static MediaSeriesGroup study(DicomModel model) {
    MediaSeriesGroup patient =
        new MediaSeriesGroupNode(TagW.PatientPseudoUID, "P", DicomModel.patient.tagView());
    MediaSeriesGroup study =
        new MediaSeriesGroupNode(TagD.getUID(Level.STUDY), "1.1", DicomModel.study.tagView());
    model.addHierarchyNode(MediaSeriesGroupNode.rootNode, patient);
    model.addHierarchyNode(patient, study);
    return study;
  }

  private static DicomSeries series(String uid) {
    DicomSeries series = new DicomSeries(uid);
    series.setTag(TagD.get(Tag.SeriesInstanceUID), uid);
    series.setTag(TagD.get(Tag.Modality), "MR");
    return series;
  }

  /** An MR image whose repetition time, a splitting rule of MR, tells its group. */
  private static DicomImageElement image(String seriesUID, int index) {
    DicomMediaIO reader = mock(DicomMediaIO.class, withSettings().stubOnly());
    when(reader.getTagValue(TagD.get(Tag.SeriesInstanceUID))).thenReturn(seriesUID);
    when(reader.getMediaElementNumber()).thenReturn(1);
    when(reader.buildSeries(anyString())).thenAnswer(i -> new DicomSeries(i.getArgument(0)));
    DicomImageElement image = mock(DicomImageElement.class, withSettings().stubOnly());
    when(image.getMediaReader()).thenReturn(reader);
    when(image.getTagValue(TagD.get(Tag.InstanceNumber))).thenReturn(index + 1);
    when(image.getTagValue(TagD.get(Tag.RepetitionTime))).thenReturn(100.0 * (index % GROUPS));
    return image;
  }
}
