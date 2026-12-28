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

import java.lang.foreign.MemorySegment;

/**
 * One opened video, decoded by the video framework of the system. All the methods but {@link
 * #close()} are called from one thread, the one of the {@link VideoPlayer}.
 *
 * <p>Times are stream times in nanoseconds: 0 is the first frame whatever the timestamps written in
 * the file.
 */
public interface VideoStream extends AutoCloseable {

  int width();

  int height();

  /** Width of a pixel divided by its height: 1 for square pixels. */
  double pixelAspectRatio();

  /** Frames per second, or 0 when the stream does not tell. */
  double frameRate();

  /** Duration in nanoseconds, or -1 when the stream does not tell. */
  long duration();

  /** Whether {@link #seek(long)} can work: false for a bare stream without an index. */
  boolean seekable();

  /**
   * Whether the frames carry their time. A stream that has none (a bare H.264 sequence) is given as
   * fast as it is decoded, and the player paces it.
   */
  boolean timed();

  /**
   * Moves a suspended stream forward by this number of frames; the frame reached is then read by
   * {@link #readFrame}. Works on every stream, seekable or not.
   */
  boolean stepForward(long frames);

  /** Whether the video has a sound track that is played with it. */
  boolean hasSound();

  /** Turns the sound off or on. */
  void setMuted(boolean muted);

  /** Sets how loud the sound is, from 0 to 1. */
  void setVolume(double volume);

  /**
   * Starts or suspends the playback. A stream that is suspended stops on the frame after the last
   * ones it had ready, which is then read by {@link #readFrame}.
   *
   * @return the number of frames that were ready and are dropped when the stream is suspended
   */
  int setPlaying(boolean playing);

  /** Sets the playback speed, 1 being the speed of the recording. */
  boolean setRate(double rate);

  /** Goes to the frame shown at this time; the frame is then read by {@link #readFrame}. */
  boolean seek(long nanos);

  /**
   * Copies the next frame into native memory, as {@code height} rows of {@code width} pixels of
   * three bytes, blue, green, red, without padding: the layout of an OpenCV image of 8-bit BGR.
   *
   * @param pixels where to copy, or null to pass the frame without copying it
   * @param still true to read the frame a suspended stream stays on (after opening or a seek),
   *     false to read the next frame of a playing stream at the time it must be shown
   * @return the time of the frame, or -1 when no frame came within the timeout
   */
  long readFrame(MemorySegment pixels, boolean still, long timeoutNanos);

  /** Duration of the frame read last, in nanoseconds, or 0 when unknown. */
  long frameDuration();

  /** True once the last frame has been read. */
  boolean ended();

  /** The error the framework reported since the last call, or null. */
  String pollError();

  @Override
  void close();
}
