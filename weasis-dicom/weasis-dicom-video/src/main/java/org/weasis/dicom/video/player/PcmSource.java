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
 * The sound track of a video, decoded by the framework of the system to samples of 16 bits with
 * their sign, low byte first, the channels side by side. After its creation it is used by one
 * thread, the one of {@link PcmFollower}, which also closes it.
 */
public interface PcmSource extends AutoCloseable {

  /** Samples read from the track. */
  final class Chunk {
    /** The samples; the array is replaced by a larger one when it is too small. */
    public byte[] bytes = new byte[0];

    /** Bytes of {@link #bytes} that hold samples. */
    public int count;

    /** Makes room for this number of bytes. */
    public byte[] room(int size) {
      if (bytes.length < size) {
        bytes = new byte[size];
      }
      return bytes;
    }
  }

  int channels();

  /** Samples of one channel in a second. */
  int sampleRate();

  /**
   * Moves to a stream time in nanoseconds: the next read gives the sound from about that time.
   *
   * @return false when the track cannot move now
   */
  boolean moveTo(long nanos) throws Throwable;

  /**
   * Reads the next samples.
   *
   * @return the stream time of the first sample in nanoseconds, or -1 at the end of the track or in
   *     a gap
   */
  long read(Chunk chunk) throws Throwable;

  @Override
  void close();
}
