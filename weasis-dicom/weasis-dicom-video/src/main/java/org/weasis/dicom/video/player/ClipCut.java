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

/**
 * Which frames of a video make a clip that is cut without decoding. A clip can only begin on a key
 * frame, the kind of frame that is decoded alone, so it begins on the last one at or before the
 * start asked for: a clip may be longer than asked at its start, never shorter. It ends on the
 * frame asked for.
 *
 * <p>Frames are told in the order of the stream, which is not the order of display when the video
 * has frames predicted from a later one. The frame that ends the clip is the first one told at or
 * after the end asked for; the frames told after it that are displayed before it are kept too, as
 * they are what lies between.
 *
 * <p>Times are in nanoseconds.
 */
public final class ClipCut {
  private static final long NONE = -1;

  private final long first;
  private final long stop;
  private final long soundEnd;
  private long limit = NONE;
  private long lastKept = NONE;
  private int frames;

  /**
   * @param first time of the key frame the clip begins on, see {@link #startKey}
   * @param stop time of the last frame asked for
   * @param frameDuration duration of a frame; half of it is the tolerance on a time
   */
  public ClipCut(long first, long stop, long frameDuration) {
    long half = Math.max(0, frameDuration) / 2;
    this.first = first - half;
    this.stop = stop - half;
    this.soundEnd = stop + Math.max(0, frameDuration);
  }

  /**
   * The key frame a clip begins on.
   *
   * @param keyTimes times of the key frames, in increasing order
   * @return the last key frame at or before {@code start} (within half a frame), the first one when
   *     {@code start} is before all of them, -1 when there is no key frame
   */
  public static long startKey(long[] keyTimes, long start, long frameDuration) {
    if (keyTimes == null || keyTimes.length == 0) {
      return NONE;
    }
    long from = start + Math.max(0, frameDuration) / 2;
    long key = keyTimes[0];
    for (long time : keyTimes) {
      if (time > from) {
        break;
      }
      key = time;
    }
    return key;
  }

  /** Whether the frame of this time, told in the order of the stream, is in the clip. */
  public synchronized boolean keepVideo(long time) {
    if (time < first) {
      return false;
    }
    if (limit == NONE) {
      if (time >= stop) {
        limit = time;
      }
    } else if (time > limit) {
      return false;
    }
    frames++;
    lastKept = Math.max(lastKept, time);
    return true;
  }

  /** Whether the piece of sound of this time is in the clip. */
  public boolean keepSound(long time) {
    return time >= first && time < soundEnd;
  }

  /** Number of frames kept so far. */
  public synchronized int frames() {
    return frames;
  }

  /** Time of the last frame of the clip, -1 while no frame is kept. */
  public synchronized long lastTime() {
    return lastKept;
  }
}
