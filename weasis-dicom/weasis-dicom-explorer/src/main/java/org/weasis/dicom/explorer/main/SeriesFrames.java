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

import java.awt.Dimension;
import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.media.data.SeriesThumbnail;
import org.weasis.core.api.media.data.TagW;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.Redaction;
import org.weasis.opencv.data.PlanarImage;
import org.weasis.opencv.op.ImageConversion;
import org.weasis.opencv.op.ImageIOHandler;

/**
 * The images of a series shown while the pointer scrubs a picture (preview, cards): each one is
 * rendered like a thumbnail (default window, redaction applied) at a few fixed sizes, one at a time
 * on a worker thread. Only the last request waits: scrubbing faster than the decoding skips the
 * images in between. Only the images already in the series are shown, nothing is downloaded.
 */
final class SeriesFrames {
  private static final Logger LOGGER = LoggerFactory.getLogger(SeriesFrames.class);

  /** Sizes in device pixels: a picture draws the next larger one scaled down. */
  private static final int STEP = 128;

  /** Memory kept for the rendered images, in bytes. */
  private static final long BUDGET = 48L * 1024 * 1024;

  /** The revision is the one of the thumbnail: a redaction change makes the old images useless. */
  private record Key(DicomImageElement media, int size, int revision) {}

  private record Request(DicomSeries series, Key key) {}

  private final Runnable repaint;
  private final LinkedHashMap<Key, BufferedImage> cache = new LinkedHashMap<>(64, 0.75f, true);
  private final Map<DicomSeries, List<DicomImageElement>> orders = new HashMap<>();
  private final AtomicReference<Request> next = new AtomicReference<>();
  private final ExecutorService worker =
      Executors.newSingleThreadExecutor(
          r -> {
            Thread t = new Thread(r, "explorer-frames"); // NON-NLS
            t.setDaemon(true);
            return t;
          });
  private long bytes;
  private boolean disposed;

  SeriesFrames(Runnable repaint) {
    this.repaint = repaint;
  }

  /** The images of the series in their default order (the order of a view opening it). */
  List<DicomImageElement> medias(DicomSeries series) {
    List<DicomImageElement> list = orders.get(series);
    if (list == null || list.size() != series.size(null)) {
      list = series.copyOfMedias(null, null);
      orders.put(series, list);
    }
    return list;
  }

  /** The number of images to scrub through. */
  int count(DicomSeries series) {
    return medias(series).size();
  }

  /** The index of the image under a horizontal position from 0 (left) to 1 (right). */
  static int indexAt(double fraction, int count) {
    if (count <= 1) {
      return 0;
    }
    return Math.clamp((int) (fraction * count), 0, count - 1);
  }

  /**
   * The image at the index, at least {@code size} device pixels wide; null while it is rendered
   * (the repaint callback runs when it is ready).
   */
  BufferedImage get(DicomSeries series, int index, int size) {
    List<DicomImageElement> list = medias(series);
    if (disposed || index < 0 || index >= list.size()) {
      return null;
    }
    int bucket = Math.max(STEP, (size + STEP - 1) / STEP * STEP);
    Key key = new Key(list.get(index), bucket, revisionOf(series));
    BufferedImage image = cache.get(key);
    if (image == null && next.getAndSet(new Request(series, key)) == null) {
      worker.execute(this::renderNext);
    }
    return image;
  }

  /** Changes when the pixels to show changed, see {@link SeriesThumbnail#getRevision()}. */
  static int revisionOf(DicomSeries series) {
    return series.getTagValue(TagW.Thumbnail) instanceof SeriesThumbnail thumbnail
        ? thumbnail.getRevision()
        : 0;
  }

  private void renderNext() {
    Request request = next.getAndSet(null);
    if (request == null) {
      return;
    }
    BufferedImage image = render(request);
    SwingUtilities.invokeLater(
        () -> {
          if (!disposed && image != null) {
            put(request.key(), image);
            repaint.run();
          }
        });
  }

  private static BufferedImage render(Request request) {
    DicomImageElement media = request.key().media();
    PlanarImage thumb = null;
    try {
      // A new operation manager each time: one keeps its last output for the same source
      PlanarImage source = media.getImage(Redaction.thumbnailOps(request.series()));
      if (source == null) {
        return null;
      }
      PlanarImage rendered = media.getRenderedImage(source);
      if (rendered == null) {
        return null;
      }
      int size = request.key().size();
      thumb = ImageIOHandler.buildThumbnail(rendered, new Dimension(size, size), true);
      return thumb == null ? null : ImageConversion.toBufferedImage(thumb);
    } catch (Exception e) {
      LOGGER.debug("Cannot render the image {}", media, e);
      return null;
    } finally {
      if (thumb != null) {
        ImageConversion.releasePlanarImage(thumb);
      }
    }
  }

  private void put(Key key, BufferedImage image) {
    BufferedImage old = cache.put(key, image);
    bytes += weight(image) - (old == null ? 0 : weight(old));
    Iterator<BufferedImage> it = cache.values().iterator();
    while (bytes > BUDGET && cache.size() > 1 && it.hasNext()) {
      bytes -= weight(it.next());
      it.remove();
    }
  }

  private static long weight(BufferedImage image) {
    return 4L * image.getWidth() * image.getHeight();
  }

  /** Forgets the series that are no longer shown. */
  void retain(java.util.Collection<DicomSeries> series) {
    orders.keySet().retainAll(series);
  }

  void dispose() {
    disposed = true;
    next.set(null);
    worker.shutdownNow();
    cache.clear();
    orders.clear();
    bytes = 0;
  }
}
