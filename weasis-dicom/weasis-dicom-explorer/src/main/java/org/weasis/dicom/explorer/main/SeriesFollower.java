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
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.SeriesThumbnail;
import org.weasis.core.api.media.data.TagW;
import org.weasis.dicom.codec.DicomSeries;

/**
 * Tells a card pane when a series it shows is opened, closed, activated, downloaded or redacted.
 * These changes only reach the thumbnail of the series, which the card modes do not display.
 */
final class SeriesFollower {

  private final Consumer<MediaSeries<?>> listener;
  private final Set<SeriesThumbnail> followed = new HashSet<>();

  SeriesFollower(Consumer<MediaSeries<?>> listener) {
    this.listener = Objects.requireNonNull(listener);
  }

  /** Follows these series and no other one. */
  void follow(Collection<DicomSeries> series) {
    Set<SeriesThumbnail> wanted = new HashSet<>();
    for (DicomSeries s : series) {
      if (s.getTagValue(TagW.Thumbnail) instanceof SeriesThumbnail thumbnail) {
        wanted.add(thumbnail);
      }
    }
    followed.stream()
        .filter(t -> !wanted.contains(t))
        .forEach(t -> t.removeChangeListener(listener));
    wanted.stream().filter(t -> !followed.contains(t)).forEach(t -> t.addChangeListener(listener));
    followed.clear();
    followed.addAll(wanted);
  }

  void dispose() {
    followed.forEach(t -> t.removeChangeListener(listener));
    followed.clear();
  }
}
