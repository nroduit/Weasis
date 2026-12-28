/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.video.player.macosx;

import static org.weasis.dicom.video.player.macosx.Av.I;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import org.weasis.dicom.video.player.PcmSource;

/**
 * The sound track of a video on macOS: an asset reader of its own decodes the first sound track to
 * PCM. It is played by a {@link org.weasis.dicom.video.player.PcmFollower}.
 *
 * <p>An asset reader cannot move: going to a time makes a new reader that starts there.
 */
final class AvAudio implements PcmSource {

  /** kAudioFormatLinearPCM: the letters lpcm. */
  private static final int FORMAT_LINEAR_PCM = 0x6C70636D;

  // AudioStreamBasicDescription: the sample rate, then numbers of four bytes
  private static final long ASBD_BYTES = 40;
  private static final long ASBD_CHANNELS = 28;
  private static final long ASBD_BITS = 32;

  private final long origin;
  private MemorySegment asset = MemorySegment.NULL;
  private MemorySegment track = MemorySegment.NULL;
  private MemorySegment reader = MemorySegment.NULL;
  private MemorySegment output = MemorySegment.NULL;
  private final int channels;
  private final int sampleRate;

  /**
   * @param asset the video, kept for the readers made of it
   * @param origin time in the file of the first picture, which is time 0 of the stream
   * @throws Exception when the video has no sound track that can be decoded to samples of 16 bits
   */
  AvAudio(MemorySegment asset, long origin) throws Exception {
    this.origin = origin;
    MemorySegment pool = MemorySegment.NULL;
    try (Arena a = Arena.ofConfined()) {
      Av.retain(asset);
      this.asset = asset;
      pool = (MemorySegment) Av.poolPush.invoke();
      // "soun" is the media type of the sound tracks
      MemorySegment tracks =
          Av.object(Av.ID_P, asset, "tracksWithMediaType:", Av.text(a, "soun")); // NON-NLS
      if (MemorySegment.NULL.equals(tracks) || (long) Av.send(Av.LONG, tracks, "count") == 0) {
        throw new IllegalStateException("no sound track"); // NON-NLS
      }
      track = Av.object(Av.ID, tracks, "firstObject"); // NON-NLS
      Av.retain(track);
      if (!open(0)) {
        throw new IllegalStateException("the sound track cannot be read"); // NON-NLS
      }
      // The first samples tell the format; the follower then goes to the time of the picture
      MemorySegment sample = Av.object(Av.ID, output, "copyNextSampleBuffer"); // NON-NLS
      if (MemorySegment.NULL.equals(sample)) {
        throw new IllegalStateException("no sound"); // NON-NLS
      }
      try {
        MemorySegment description = (MemorySegment) Av.sampleFormat.invoke(sample);
        MemorySegment format =
            MemorySegment.NULL.equals(description)
                ? MemorySegment.NULL
                : (MemorySegment) Av.audioDescription.invoke(description);
        if (MemorySegment.NULL.equals(format)) {
          throw new IllegalStateException("no sound format"); // NON-NLS
        }
        format = format.reinterpret(ASBD_BYTES);
        sampleRate = (int) Math.round(format.get(ValueLayout.JAVA_DOUBLE, 0));
        channels = format.get(I, ASBD_CHANNELS);
        int bits = format.get(I, ASBD_BITS);
        if (bits != 16) {
          throw new IllegalStateException("sound of " + bits + " bits"); // NON-NLS
        }
      } finally {
        Av.cfRelease.invoke(sample);
      }
    } catch (Throwable e) {
      close();
      throw e instanceof Exception known ? known : new IllegalStateException(e);
    } finally {
      pop(pool);
    }
  }

  private static void pop(MemorySegment pool) {
    if (!MemorySegment.NULL.equals(pool)) {
      try {
        Av.poolPop.invoke(pool);
      } catch (Throwable e) {
        // The objects of the pool stay until the thread ends
      }
    }
  }

  /** Makes a reader that gives the sound from a time of the file on, as samples of 16 bits. */
  private boolean open(long from) throws Throwable {
    MemorySegment pool = (MemorySegment) Av.poolPush.invoke();
    try (Arena a = Arena.ofConfined()) {
      closeReader();
      MemorySegment made =
          Av.object(
              Av.ID_PP,
              Av.object(Av.ID, Av.type("AVAssetReader"), "alloc"), // NON-NLS
              "initWithAsset:error:", // NON-NLS
              asset,
              MemorySegment.NULL);
      if (MemorySegment.NULL.equals(made)) {
        return false;
      }
      reader = made;
      MemorySegment settings =
          Av.object(Av.ID, Av.type("NSMutableDictionary"), "dictionary"); // NON-NLS
      put(a, settings, "AVFormatIDKey", FORMAT_LINEAR_PCM); // NON-NLS
      put(a, settings, "AVLinearPCMBitDepthKey", 16); // NON-NLS
      put(a, settings, "AVLinearPCMIsFloatKey", 0); // NON-NLS
      put(a, settings, "AVLinearPCMIsBigEndianKey", 0); // NON-NLS
      put(a, settings, "AVLinearPCMIsNonInterleaved", 0); // NON-NLS
      output =
          Av.object(
              Av.ID_PP,
              Av.object(Av.ID, Av.type("AVAssetReaderTrackOutput"), "alloc"), // NON-NLS
              "initWithTrack:outputSettings:", // NON-NLS
              track,
              settings);
      if (MemorySegment.NULL.equals(output)
          || !(boolean) Av.send(Av.BOOL_P, reader, "canAddOutput:", output)) { // NON-NLS
        return false;
      }
      Av.send(Av.VOID_P, reader, "addOutput:", output); // NON-NLS
      if (from > 0) {
        Av.send(Av.VOID_RANGE, reader, "setTimeRange:", Av.rangeFrom(a, from)); // NON-NLS
      }
      return (boolean) Av.send(Av.BOOL, reader, "startReading"); // NON-NLS
    } finally {
      pop(pool);
    }
  }

  private static void put(Arena a, MemorySegment settings, String key, int value) throws Throwable {
    MemorySegment number =
        Av.object(Av.ID_I, Av.type("NSNumber"), "numberWithInt:", value); // NON-NLS
    Av.send(Av.VOID_PP, settings, "setObject:forKey:", number, Av.constant(a, key)); // NON-NLS
  }

  private void closeReader() {
    if (!MemorySegment.NULL.equals(reader)) {
      try {
        Av.send(Av.VOID, reader, "cancelReading"); // NON-NLS
      } catch (Throwable e) {
        // It is released just after
      }
    }
    Av.release(output);
    Av.release(reader);
    output = MemorySegment.NULL;
    reader = MemorySegment.NULL;
  }

  @Override
  public int channels() {
    return channels;
  }

  @Override
  public int sampleRate() {
    return sampleRate;
  }

  @Override
  public boolean moveTo(long nanos) throws Throwable {
    return open(Math.max(0, nanos + origin));
  }

  @Override
  public long read(Chunk chunk) throws Throwable {
    if (MemorySegment.NULL.equals(output)) {
      return -1;
    }
    MemorySegment pool = (MemorySegment) Av.poolPush.invoke();
    try (Arena a = Arena.ofConfined()) {
      MemorySegment sample = Av.object(Av.ID, output, "copyNextSampleBuffer"); // NON-NLS
      if (MemorySegment.NULL.equals(sample)) {
        return -1;
      }
      try {
        MemorySegment block = (MemorySegment) Av.sampleData.invoke(sample);
        if (MemorySegment.NULL.equals(block)) {
          return -1;
        }
        long length = (long) Av.blockLength.invoke(block);
        if (length <= 0 || length > Integer.MAX_VALUE) {
          return -1;
        }
        MemorySegment bytes = a.allocate(length);
        if ((int) Av.blockCopy.invoke(block, 0L, length, bytes) != 0) {
          return -1;
        }
        MemorySegment.copy(
            bytes, ValueLayout.JAVA_BYTE, 0, chunk.room((int) length), 0, (int) length);
        chunk.count = (int) length;
        long time = Av.nanos((MemorySegment) Av.samplePresentationTime.invoke(a, sample));
        return time < 0 ? -1 : Math.max(0, time - origin);
      } finally {
        Av.cfRelease.invoke(sample);
      }
    } finally {
      pop(pool);
    }
  }

  @Override
  public void close() {
    closeReader();
    Av.release(track);
    Av.release(asset);
    track = MemorySegment.NULL;
    asset = MemorySegment.NULL;
  }
}
