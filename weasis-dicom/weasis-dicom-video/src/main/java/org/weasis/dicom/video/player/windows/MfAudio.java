/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.video.player.windows;

import static org.weasis.dicom.video.player.windows.Mf.I;
import static org.weasis.dicom.video.player.windows.Mf.J;
import static org.weasis.dicom.video.player.windows.Mf.P;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import org.weasis.dicom.video.player.PcmSource;

/**
 * The sound track of a video on Windows: a source reader of its own decodes the track to PCM. It is
 * played by a {@link org.weasis.dicom.video.player.PcmFollower}.
 */
final class MfAudio implements PcmSource {

  private final long origin;
  private final MemorySegment reader;
  private final int channels;
  private final int sampleRate;

  /**
   * @param location the file or the address of the video
   * @param origin the timestamp of the first picture, which is time 0 of the stream, in the unit of
   *     Media Foundation
   * @throws Exception when the video has no sound track that can be decoded to samples of 16 bits
   */
  MfAudio(String location, long origin) throws Exception {
    this.origin = origin;
    MemorySegment made = MemorySegment.NULL;
    try (Arena a = Arena.ofConfined()) {
      MemorySegment pointer = a.allocate(P);
      check(
          (int)
              Mf.createSourceReaderFromUrl.invoke(
                  Mf.wide(a, location), MemorySegment.NULL, pointer));
      made = Mf.out(pointer);
      Mf.call(made, Mf.READER_SET_SELECTION, Mf.D_PII, Mf.ALL_STREAMS, 0);
      check(Mf.call(made, Mf.READER_SET_SELECTION, Mf.D_PII, Mf.FIRST_AUDIO_STREAM, 1));
      // The reader adds the decoder of the track when PCM is asked for
      check((int) Mf.createMediaType.invoke(pointer));
      MemorySegment type = Mf.out(pointer);
      try {
        Mf.call(type, Mf.SET_GUID, Mf.D_PPP, Mf.MT_MAJOR_TYPE, Mf.MEDIATYPE_AUDIO);
        Mf.call(type, Mf.SET_GUID, Mf.D_PPP, Mf.MT_SUBTYPE, Mf.AUDIOFORMAT_PCM);
        check(
            Mf.call(
                made,
                Mf.READER_SET_CURRENT_TYPE,
                Mf.D_PIPP,
                Mf.FIRST_AUDIO_STREAM,
                MemorySegment.NULL,
                type));
      } finally {
        Mf.release(type);
      }
      check(Mf.call(made, Mf.READER_GET_CURRENT_TYPE, Mf.D_PIP, Mf.FIRST_AUDIO_STREAM, pointer));
      type = Mf.out(pointer);
      int bits;
      try {
        channels = number(a, type, Mf.MT_AUDIO_NUM_CHANNELS);
        sampleRate = number(a, type, Mf.MT_AUDIO_SAMPLES_PER_SECOND);
        bits = number(a, type, Mf.MT_AUDIO_BITS_PER_SAMPLE);
      } finally {
        Mf.release(type);
      }
      if (bits != 16) {
        throw new IllegalStateException("sound of " + bits + " bits"); // NON-NLS
      }
    } catch (Throwable e) {
      Mf.release(made);
      throw e instanceof Exception known ? known : new IllegalStateException(e);
    }
    reader = made;
  }

  private static void check(int hr) {
    if (hr < 0) {
      throw new IllegalStateException(Mf.hex(hr));
    }
  }

  private static int number(Arena a, MemorySegment type, MemorySegment key) throws Throwable {
    MemorySegment value = a.allocate(I);
    return Mf.call(type, Mf.GET_UINT32, Mf.D_PPP, key, value) < 0 ? 0 : value.get(I, 0);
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
    try (Arena a = Arena.ofConfined()) {
      MemorySegment variant = a.allocate(Mf.PROPVARIANT_BYTES, 8);
      variant.set(ValueLayout.JAVA_SHORT, 0, Mf.VT_I8);
      variant.set(J, 8, nanos / 100 + origin);
      return Mf.call(reader, Mf.READER_SET_POSITION, Mf.D_PPP, Mf.GUID_NULL, variant) >= 0;
    }
  }

  @Override
  public long read(Chunk chunk) throws Throwable {
    try (Arena a = Arena.ofConfined()) {
      MemorySegment flags = a.allocate(I);
      MemorySegment time = a.allocate(J);
      MemorySegment pointer = a.allocate(P);
      int hr =
          Mf.call(
              reader,
              Mf.READER_READ_SAMPLE,
              Mf.D_PIIPPPP,
              Mf.FIRST_AUDIO_STREAM,
              0,
              MemorySegment.NULL,
              flags,
              time,
              pointer);
      MemorySegment sample = Mf.out(pointer);
      if (hr < 0 || MemorySegment.NULL.equals(sample)) {
        return -1;
      }
      try {
        if (Mf.call(sample, Mf.SAMPLE_TO_CONTIGUOUS, Mf.D_PP, pointer) < 0) {
          return -1;
        }
        MemorySegment buffer = Mf.out(pointer);
        try {
          MemorySegment data = a.allocate(P);
          MemorySegment length = a.allocate(I);
          if (Mf.call(buffer, Mf.BUFFER_LOCK, Mf.D_PPPP, data, MemorySegment.NULL, length) < 0) {
            return -1;
          }
          int count = length.get(I, 0);
          try {
            MemorySegment.copy(
                Mf.out(data).reinterpret(count),
                ValueLayout.JAVA_BYTE,
                0,
                chunk.room(count),
                0,
                count);
            chunk.count = count;
          } finally {
            Mf.call(buffer, Mf.BUFFER_UNLOCK, Mf.D_P);
          }
        } finally {
          Mf.release(buffer);
        }
        return (time.get(J, 0) - origin) * 100;
      } finally {
        Mf.release(sample);
      }
    }
  }

  @Override
  public void close() {
    Mf.release(reader);
  }
}
