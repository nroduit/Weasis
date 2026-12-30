/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.video.player;

import java.util.Arrays;

/**
 * The time of every frame of a video, in display order. An MP4 file holds such an index; an MPEG-2
 * program stream and a bare H.264 sequence do not, so it is built by decoding the stream once. With
 * it a time is turned into a frame number and back, which is what showing the frame before the
 * current one needs.
 */
public final class FrameIndex {
  private static final long SECOND = 1_000_000_000L;

  private final long[] times;

  private FrameIndex(long[] times) {
    this.times = times;
  }

  /**
   * @param scanned the times read from the stream, -1 where a frame has none
   * @param frameRate the rate that dates the frames of a stream without times
   * @return null when there is no frame, or no way to date the frames
   */
  public static FrameIndex of(long[] scanned, double frameRate) {
    if (scanned == null || scanned.length == 0) {
      return null;
    }
    long[] times = scanned.clone();
    boolean dated = true;
    for (int i = 0; i < times.length && dated; i++) {
      // The times of a stream that has them never go back in display order
      dated = times[i] >= 0 && (i == 0 || times[i] > times[i - 1]);
    }
    if (!dated) {
      if (frameRate <= 0) {
        return null;
      }
      for (int i = 0; i < times.length; i++) {
        times[i] = Math.round(i * SECOND / frameRate);
      }
    }
    return new FrameIndex(times);
  }

  public int size() {
    return times.length;
  }

  /** Time of a frame; the number is brought into the range of the index. */
  public long time(int frame) {
    return times[Math.clamp(frame, 0, times.length - 1)];
  }

  /** The frame shown at a time: the last one that starts at or before it. */
  public int frameAt(long nanos) {
    int found = Arrays.binarySearch(times, nanos);
    if (found >= 0) {
      return found;
    }
    int before = -found - 2;
    return Math.clamp(before, 0, times.length - 1);
  }

  /** The frame whose time is the closest to a time read from a decoded frame. */
  public int nearest(long nanos) {
    int before = frameAt(nanos);
    if (before + 1 < times.length && times[before + 1] - nanos < nanos - times[before]) {
      return before + 1;
    }
    return before;
  }

  /** Time at which the last frame ends, taking the gap before it as its length. */
  public long end() {
    int last = times.length - 1;
    return times[last] + (last > 0 ? times[last] - times[last - 1] : 0);
  }
}
