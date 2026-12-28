/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.tag;

import java.util.function.Predicate;
import org.weasis.core.api.media.data.MediaElement;
import org.weasis.core.api.media.data.MediaSeries;

/**
 * Which object the DICOM information shows: the one of the selected view, unless the user pinned
 * another one or asked for a series of the explorer.
 */
final class ShownObject {

  /** Where the shown object comes from. */
  enum Source {
    VIEW,
    EXPLORER,
    PINNED
  }

  /** An object and its series, both null for nothing. */
  record Content(MediaSeries<?> series, MediaElement media, Source source) {
    static final Content NONE = new Content(null, null, Source.VIEW);

    boolean isEmpty() {
      return series == null || media == null;
    }
  }

  private Content followed = Content.NONE;
  private Content held;

  Content get() {
    return held == null ? followed : held;
  }

  Source source() {
    return get().source();
  }

  /** The object of the selected view; shown now, or once what is held is released. */
  void follow(MediaSeries<?> series, MediaElement media) {
    followed =
        series == null || media == null ? Content.NONE : new Content(series, media, Source.VIEW);
  }

  /** The user selected a view: it takes over from the explorer, not from a pinned object. */
  void viewSelected() {
    if (source() == Source.EXPLORER) {
      held = null;
    }
  }

  /** Shows an object of the explorer, in place of a pinned one too since the user asks for it. */
  void showFromExplorer(MediaSeries<?> series, MediaElement media) {
    held = new Content(series, media, Source.EXPLORER);
  }

  /** Keeps what is shown, or goes back to the selected view. */
  void setPinned(boolean pinned) {
    Content shown = get();
    held =
        pinned && !shown.isEmpty()
            ? new Content(shown.series(), shown.media(), Source.PINNED)
            : null;
  }

  /** Lets go of the series that are closed. */
  void remove(Predicate<MediaSeries<?>> closed) {
    if (held != null && closed.test(held.series())) {
      held = null;
    }
    if (!followed.isEmpty() && closed.test(followed.series())) {
      followed = Content.NONE;
    }
  }
}
