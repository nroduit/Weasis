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

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.media.data.SeriesThumbnail;
import org.weasis.core.api.media.data.TagW;
import org.weasis.dicom.codec.DicomSeries;

class CardThumbnailsTest {

  @Test
  void a_series_that_never_gets_a_picture_is_not_drawn_again_without_end() throws Exception {
    SeriesThumbnail thumbnail = mock(SeriesThumbnail.class);
    when(thumbnail.getRevision()).thenReturn(1);
    DicomSeries series = new DicomSeries("1.2.3"); // NON-NLS
    series.setTag(TagW.Thumbnail, thumbnail);
    AtomicLong now = new AtomicLong(1_000);
    AtomicInteger drawnAgain = new AtomicInteger();
    CardThumbnails thumbnails = new CardThumbnails(drawnAgain::incrementAndGet, now::get);
    try {
      assertNull(thumbnails.get(series, 96));
      boolean first = thumbnails.isPolling(); // the picture may be on its way
      long end = System.currentTimeMillis() + 3000;
      while (drawnAgain.get() == 0 && System.currentTimeMillis() < end) {
        Thread.sleep(20);
      }
      now.addAndGet(11_000);
      thumbnails.get(series, 96);
      boolean later = thumbnails.isPolling();
      when(thumbnail.getRevision()).thenReturn(2);
      thumbnails.get(series, 96);
      boolean rebuilt = thumbnails.isPolling();
      assertAll(
          () -> assertTrue(first, "asked again while the picture may come"),
          () -> assertEquals(1, drawnAgain.get()),
          () -> assertFalse(later, "after ten seconds the pane is left alone"),
          () -> assertTrue(rebuilt, "a thumbnail built again is waited for again"));
    } finally {
      thumbnails.dispose();
    }
  }
}
