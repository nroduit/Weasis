/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.codec.compare;

import java.lang.ref.SoftReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import org.dcm4che3.img.DicomMetaData;
import org.weasis.core.api.media.data.MediaElement;
import org.weasis.core.api.media.data.MediaReader;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.TagW;
import org.weasis.dicom.codec.DicomMediaIO;

/**
 * Builds the {@link SeriesProfile} of the loaded series and keeps it while memory allows and no
 * object is added. Reading the headers takes time: never call it on the event dispatch thread.
 */
public final class SeriesProfiles {

  private record Cached(List<Integer> content, SeriesProfile profile) {}

  private static final Map<MediaSeries<?>, SoftReference<Cached>> CACHE = new WeakHashMap<>();

  private SeriesProfiles() {}

  /**
   * The objects of a series in its own order: its images, else the objects it keeps beside them.
   */
  public static List<MediaElement> objectsOf(MediaSeries<?> series) {
    List<MediaElement> objects = new ArrayList<>();
    for (Object media : series.copyOfMedias(null, null)) {
      objects.add((MediaElement) media);
    }
    if (objects.isEmpty()
        && series.getTagValue(TagW.DicomSpecialElementList) instanceof List<?> list) {
      list.stream()
          .filter(MediaElement.class::isInstance)
          .map(MediaElement.class::cast)
          .forEach(objects::add);
    }
    return objects;
  }

  /**
   * The profile of a series, from memory when its objects have not changed.
   *
   * @param cancelled asked before each object
   * @param progress told the number of objects read
   * @throws CancellationException when {@code cancelled} says so
   */
  public static SeriesProfile of(
      MediaSeries<?> series, BooleanSupplier cancelled, IntConsumer progress) {
    List<MediaElement> objects = objectsOf(series);
    List<Integer> content = objects.stream().map(System::identityHashCode).toList();
    synchronized (CACHE) {
      SoftReference<Cached> reference = CACHE.get(series);
      Cached cached = reference == null ? null : reference.get();
      if (cached != null && cached.content().equals(content)) {
        return cached.profile();
      }
    }
    SeriesProfile profile = read(objects, cancelled, progress);
    synchronized (CACHE) {
      CACHE.put(series, new SoftReference<>(new Cached(content, profile)));
    }
    return profile;
  }

  static SeriesProfile read(
      List<? extends MediaElement> objects, BooleanSupplier cancelled, IntConsumer progress) {
    SeriesProfile.Builder builder = new SeriesProfile.Builder();
    MediaReader lastReader = null;
    Optional<DicomMetaData> header = Optional.empty();
    int read = 0;
    for (MediaElement object : objects) {
      if (cancelled.getAsBoolean()) {
        throw new CancellationException();
      }
      if (object.getMediaReader() instanceof DicomMediaIO reader) {
        // the frames of a multi-frame object follow each other and share its header
        if (reader != lastReader) {
          lastReader = reader;
          header = reader.readTransientMetaData();
        }
        int frame = ObjectHeader.frameOf(object);
        header.flatMap(h -> ObjectHeader.of(h, frame)).ifPresentOrElse(builder::add, builder::skip);
      } else {
        ObjectHeader.of(object).ifPresentOrElse(builder::add, builder::skip);
      }
      progress.accept(++read);
    }
    return builder.build();
  }
}
