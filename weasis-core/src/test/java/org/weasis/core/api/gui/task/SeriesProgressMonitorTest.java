/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.api.gui.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.media.data.Series;
import org.weasis.core.api.media.data.SeriesImporter;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.media.data.Thumbnail;

@DisplayNameGeneration(ReplaceUnderscores.class)
class SeriesProgressMonitorTest {

  private static final int READS = 2_000;
  private static final int BLOCK = 64;

  private static Series<?> series(Thumbnail thumbnail) {
    Series<?> series = mock(Series.class, CALLS_REAL_METHODS);
    doReturn(mock(SeriesImporter.class)).when(series).getSeriesLoader();
    doReturn(thumbnail).when(series).getTagValue(TagW.Thumbnail);
    return series;
  }

  private static void readAll(Series<?> series) throws IOException {
    byte[] block = new byte[BLOCK];
    try (InputStream in =
        new SeriesProgressMonitor(series, new ByteArrayInputStream(new byte[READS * BLOCK]))) {
      while (in.read(block) > 0) {
        // read as a download does, block by block
      }
    }
  }

  @Test
  void the_size_adds_up_when_several_images_are_received_at_once() throws Exception {
    Series<?> series = series(null);
    int threads = 8;
    List<Callable<Void>> downloads = new ArrayList<>();
    for (int i = 0; i < threads; i++) {
      downloads.add(
          () -> {
            readAll(series);
            return null;
          });
    }
    try (var executor = Executors.newFixedThreadPool(threads)) {
      for (Future<Void> download : executor.invokeAll(downloads)) {
        download.get();
      }
    }
    assertEquals((long) threads * READS * BLOCK, series.getFileSize());
  }

  @Test
  void the_thumbnail_is_not_repainted_at_each_read() throws Exception {
    Thumbnail thumbnail = mock(Thumbnail.class);
    long start = System.nanoTime();
    readAll(series(thumbnail));
    long intervals = (System.nanoTime() - start) / 100_000_000L;
    SwingUtilities.invokeAndWait(() -> {});
    int repaints = mockingDetails(thumbnail).getInvocations().size();
    assertTrue(repaints <= intervals, repaints + " repaints in " + intervals + " intervals");
  }
}
