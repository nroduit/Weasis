/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.video;

import org.pf4j.Extension;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.DicomVideoElement;
import org.weasis.dicom.codec.DicomVideoSeries;
import org.weasis.dicom.video.player.VideoBackends;
import org.weasis.dicom.viewer2d.SeriesPlaybackProvider;
import org.weasis.dicom.viewer2d.View2d;

/** Plays a DICOM video in a view of the image viewer. */
@Extension
public class VideoPlayback implements SeriesPlaybackProvider {

  @Override
  public boolean accepts(MediaSeries<?> series) {
    return series instanceof DicomVideoSeries && VideoBackends.available() != null;
  }

  @Override
  public Playback attach(View2d view, MediaSeries<DicomImageElement> series) {
    if (series.getMedia(MediaSeries.MEDIA_POSITION.FIRST, null, null)
        instanceof DicomVideoElement video) {
      return new VideoControls(view, video);
    }
    return null;
  }
}
