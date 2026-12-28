/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.compare;

import java.lang.ref.WeakReference;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import org.weasis.core.api.media.data.MediaElement;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.dicom.codec.compare.SeriesProfiles;

/**
 * The image pinned to be compared with the others, one for all the viewers: it is set in one of
 * them and read in another. A series that is closed releases it.
 */
final class ComparisonReference {

  /** The pinned image and its series. */
  record Pinned(MediaSeries<?> series, MediaElement media) {}

  private static final List<Runnable> LISTENERS = new CopyOnWriteArrayList<>();

  private static WeakReference<MediaSeries<?>> pinnedSeries = new WeakReference<>(null);
  private static WeakReference<MediaElement> pinnedMedia = new WeakReference<>(null);
  private static boolean set;

  private ComparisonReference() {}

  static void set(MediaSeries<?> series, MediaElement media) {
    pinnedSeries = new WeakReference<>(Objects.requireNonNull(series));
    pinnedMedia = new WeakReference<>(Objects.requireNonNull(media));
    set = true;
    LISTENERS.forEach(Runnable::run);
  }

  /** The pinned image, empty when none is or when its series was closed. */
  static Optional<Pinned> get() {
    MediaSeries<?> series = pinnedSeries.get();
    MediaElement media = pinnedMedia.get();
    return series == null || media == null || !SeriesProfiles.objectsOf(series).contains(media)
        ? Optional.empty()
        : Optional.of(new Pinned(series, media));
  }

  /** Whether an image was pinned, even when its series is closed since. */
  static boolean wasSet() {
    return set;
  }

  static void addListener(Runnable listener) {
    LISTENERS.add(listener);
  }

  static void removeListener(Runnable listener) {
    LISTENERS.remove(listener);
  }
}
