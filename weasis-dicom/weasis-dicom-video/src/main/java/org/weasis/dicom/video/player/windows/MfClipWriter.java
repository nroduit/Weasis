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

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.dicom.video.player.ClipCut;

/**
 * Cuts a clip out of an MP4 video without decoding it: a source reader gives the coded frames of
 * the range as they are in the file, and a sink writer puts them in a new MP4 file, picture and
 * sound.
 *
 * <p>Times are in nanoseconds, 0 being the first frame of the video, as in the player.
 */
public final class MfClipWriter {
  private static final Logger LOGGER = LoggerFactory.getLogger(MfClipWriter.class);

  /** Media Foundation counts the time in units of 100 nanoseconds. */
  private static final long HNS = 100;

  private static final int NO_STREAM = -1;

  private MfClipWriter() {}

  /** A coded frame or a piece of sound, as the reader gives it. */
  private record Piece(MemorySegment sample, int stream, long time, boolean key) {}

  /** Reads the streams of a file as they are coded. */
  private static final class Source implements AutoCloseable {
    private final Arena arena = Arena.ofConfined();
    private final MemorySegment flags = arena.allocate(I);
    private final MemorySegment index = arena.allocate(I);
    private final MemorySegment time = arena.allocate(J);
    private final MemorySegment pointer = arena.allocate(P);
    private MemorySegment reader = MemorySegment.NULL;
    private int video = NO_STREAM;
    private int audio = NO_STREAM;

    /** Timestamp of the first frame of the file, in the unit of Media Foundation. */
    private long origin;

    private final MemorySegment clean = arena.allocate(I);
    private boolean videoEnded;
    private boolean audioEnded;

    Source(Path file, boolean sound) throws IOException {
      try {
        check(
            (int)
                Mf.createSourceReaderFromUrl.invoke(
                    Mf.wide(arena, file.toAbsolutePath().toString()), MemorySegment.NULL, pointer),
            "MFCreateSourceReaderFromURL"); // NON-NLS
        reader = Mf.out(pointer);
        Mf.call(reader, Mf.READER_SET_SELECTION, Mf.D_PII, Mf.ALL_STREAMS, 0);
        check(
            Mf.call(reader, Mf.READER_SET_SELECTION, Mf.D_PII, Mf.FIRST_VIDEO_STREAM, 1),
            "no video stream"); // NON-NLS
        if (sound) {
          check(
              Mf.call(reader, Mf.READER_SET_SELECTION, Mf.D_PII, Mf.FIRST_AUDIO_STREAM, 1),
              "no sound stream"); // NON-NLS
        }
        findStreams();
        audioEnded = audio == NO_STREAM;
        // The first frame tells the time the video begins at
        Piece first = read();
        while (first != null && first.stream() != video) {
          Mf.release(first.sample());
          first = read();
        }
        if (first == null) {
          throw new IOException("no frame"); // NON-NLS
        }
        origin = first.time() / HNS;
        Mf.release(first.sample());
        moveTo(0);
      } catch (IOException e) {
        close();
        throw e;
      } catch (Throwable e) {
        close();
        throw new IOException(e.toString(), e);
      }
    }

    /** Finds which of the streams of the file are the selected picture and sound. */
    private void findStreams() throws Throwable {
      MemorySegment selected = arena.allocate(I);
      MemorySegment major = arena.allocate(Mf.GUID_BYTES, 4);
      for (int stream = 0;
          Mf.call(reader, Mf.READER_GET_SELECTION, Mf.D_PIP, stream, selected) >= 0;
          stream++) {
        MemorySegment type = type(stream);
        if (selected.get(I, 0) == 0 || MemorySegment.NULL.equals(type)) {
          Mf.release(type);
          continue;
        }
        try {
          Mf.call(type, Mf.GET_GUID, Mf.D_PPP, Mf.MT_MAJOR_TYPE, major);
          if (major.mismatch(Mf.MEDIATYPE_VIDEO) < 0) {
            video = stream;
          } else if (major.mismatch(Mf.MEDIATYPE_AUDIO) < 0) {
            audio = stream;
          }
        } finally {
          Mf.release(type);
        }
      }
      if (video == NO_STREAM) {
        throw new IOException("no video stream"); // NON-NLS
      }
    }

    /** The type of the coded samples of a stream; the caller releases it. */
    MemorySegment type(int stream) throws Throwable {
      pointer.set(P, 0, MemorySegment.NULL);
      Mf.call(reader, Mf.READER_GET_CURRENT_TYPE, Mf.D_PIP, stream, pointer);
      return Mf.out(pointer);
    }

    /** Moves the reader to the key frame of a time of the video. */
    void moveTo(long nanos) throws Throwable {
      // A stream that ended is selected again before the move: selected after it, the stream
      // would begin on its next key frame
      if (videoEnded) {
        Mf.call(reader, Mf.READER_SET_SELECTION, Mf.D_PII, video, 1);
        videoEnded = false;
      }
      if (audioEnded && audio != NO_STREAM) {
        Mf.call(reader, Mf.READER_SET_SELECTION, Mf.D_PII, audio, 1);
        audioEnded = false;
      }
      MemorySegment variant = arena.allocate(Mf.PROPVARIANT_BYTES, 8);
      variant.set(ValueLayout.JAVA_SHORT, 0, Mf.VT_I8);
      variant.set(J, 8, nanos / HNS + origin);
      check(
          Mf.call(reader, Mf.READER_SET_POSITION, Mf.D_PPP, Mf.GUID_NULL, variant),
          "SetCurrentPosition"); // NON-NLS
    }

    /**
     * Reads the next piece of the selected streams, in the order of the file.
     *
     * @return null at the end of the file; the caller releases the sample of a piece
     */
    Piece read() throws Throwable {
      while (!videoEnded || !audioEnded) {
        pointer.set(P, 0, MemorySegment.NULL);
        int hr =
            Mf.call(
                reader,
                Mf.READER_READ_SAMPLE,
                Mf.D_PIIPPPP,
                Mf.ANY_STREAM,
                0,
                index,
                flags,
                time,
                pointer);
        int state = flags.get(I, 0);
        MemorySegment sample = Mf.out(pointer);
        if (hr < 0 || (state & Mf.READERF_ERROR) != 0) {
          Mf.release(sample);
          throw new IOException("ReadSample " + Mf.hex(hr)); // NON-NLS
        }
        if (!MemorySegment.NULL.equals(sample)) {
          boolean key =
              Mf.call(sample, Mf.GET_UINT32, Mf.D_PPP, Mf.SAMPLE_CLEAN_POINT, clean) >= 0
                  && clean.get(I, 0) != 0;
          return new Piece(sample, index.get(I, 0), (time.get(J, 0) - origin) * HNS, key);
        }
        if ((state & Mf.READERF_ENDOFSTREAM) != 0) {
          // The end of one stream: the others are read to their end
          Mf.call(reader, Mf.READER_SET_SELECTION, Mf.D_PII, index.get(I, 0), 0);
          if (index.get(I, 0) == video) {
            videoEnded = true;
          } else {
            audioEnded = true;
          }
        }
      }
      return null;
    }

    /** The time a piece is decoded at, in the unit of Media Foundation, as the file tells it. */
    long decodeTime(Piece piece) throws Throwable {
      long shown = piece.time() / HNS + origin;
      return Mf.call(piece.sample(), Mf.GET_UINT64, Mf.D_PPP, Mf.SAMPLE_DECODE_TIME, time) >= 0
          ? Math.min(shown, time.get(J, 0))
          : shown;
    }

    /** Counts the times of a piece from a time of the file. */
    void rebase(Piece piece, long base) throws Throwable {
      MemorySegment sample = piece.sample();
      long shown = piece.time() / HNS + origin;
      Mf.call(sample, Mf.SAMPLE_SET_TIME, Mf.D_PJ, Math.max(0, shown - base));
      if (Mf.call(sample, Mf.GET_UINT64, Mf.D_PPP, Mf.SAMPLE_DECODE_TIME, time) >= 0) {
        Mf.call(
            sample,
            Mf.SET_UINT64,
            Mf.D_PPJ,
            Mf.SAMPLE_DECODE_TIME,
            Math.max(0, time.get(J, 0) - base));
      }
    }

    @Override
    public void close() {
      Mf.release(reader);
      reader = MemorySegment.NULL;
      arena.close();
    }
  }

  private static void check(int hr, String what) throws IOException {
    if (hr < 0) {
      throw new IOException(what + " " + Mf.hex(hr));
    }
  }

  /** Times of the key frames of an MP4 video, in increasing order; empty when it has none. */
  public static long[] keyTimes(Path source) throws IOException {
    long[] times = new long[256];
    int count = 0;
    try (Source in = new Source(source, false)) {
      Piece piece;
      while ((piece = in.read()) != null) {
        Mf.release(piece.sample());
        if (piece.key()) {
          if (count == times.length) {
            times = Arrays.copyOf(times, count * 2);
          }
          times[count++] = piece.time();
        }
      }
    } catch (IOException e) {
      throw e;
    } catch (Throwable e) {
      throw new IOException(e.toString(), e);
    }
    long[] result = Arrays.copyOf(times, count);
    Arrays.sort(result);
    return result;
  }

  /**
   * Writes the frames that {@code cut} keeps to a new MP4 file.
   *
   * @param first time of the key frame the clip begins on
   * @param sound whether the sound track goes with the picture
   */
  public static void write(Path source, Path target, ClipCut cut, long first, boolean sound)
      throws IOException {
    Path file = target.toAbsolutePath();
    // The writer chooses the container by the extension of the file
    Path part =
        file.resolveSibling(
            "." + file.getFileName() + "." + Long.toHexString(System.nanoTime()) + ".part.mp4");
    MemorySegment writer = MemorySegment.NULL;
    try (Source in = new Source(source, sound);
        Arena a = Arena.ofConfined()) {
      MemorySegment pointer = a.allocate(P);
      check(
          (int)
              Mf.createSinkWriterFromUrl.invoke(
                  Mf.wide(a, part.toString()), MemorySegment.NULL, MemorySegment.NULL, pointer),
          "MFCreateSinkWriterFromURL"); // NON-NLS
      writer = Mf.out(pointer);
      int video = in.video;
      int audio = in.audio;
      int videoOut = addStream(a, writer, in, video);
      int audioOut = audio == NO_STREAM ? NO_STREAM : addStream(a, writer, in, audio);
      check(Mf.call(writer, Mf.WRITER_BEGIN, Mf.D_P), "BeginWriting"); // NON-NLS
      in.moveTo(first);
      // The clip begins at time 0: the time its first frame is decoded at, which the sound that
      // comes before this frame in the file waits for
      long base = Long.MIN_VALUE;
      Deque<Piece> waiting = new ArrayDeque<>();
      boolean pictures = true;
      boolean sounds = audio != NO_STREAM;
      try {
        while (pictures || sounds) {
          Piece piece = base == Long.MIN_VALUE || waiting.isEmpty() ? in.read() : waiting.poll();
          if (piece == null) {
            break;
          }
          if (base == Long.MIN_VALUE) {
            if (piece.stream() != video) {
              waiting.add(piece);
              continue;
            }
            base = in.decodeTime(piece);
            waiting.addFirst(piece);
            continue;
          }
          try {
            boolean keep;
            if (piece.stream() == video) {
              keep = pictures && cut.keepVideo(piece.time());
              // After the range, a key frame is followed by nothing that is shown in the range
              pictures &= keep || !piece.key() || cut.frames() == 0;
            } else {
              keep = sounds && cut.keepSound(piece.time());
              sounds &= keep || cut.frames() == 0 || pictures;
            }
            if (keep) {
              in.rebase(piece, base);
              int stream = piece.stream() == video ? videoOut : audioOut;
              check(
                  Mf.call(writer, Mf.WRITER_WRITE_SAMPLE, Mf.D_PIP, stream, piece.sample()),
                  "WriteSample"); // NON-NLS
            }
          } finally {
            Mf.release(piece.sample());
          }
        }
      } finally {
        waiting.forEach(piece -> Mf.release(piece.sample()));
      }
      if (cut.frames() > 0) {
        check(Mf.call(writer, Mf.WRITER_FINALIZE, Mf.D_P), "Finalize"); // NON-NLS
      }
    } catch (IOException e) {
      Mf.release(writer);
      delete(part);
      throw e;
    } catch (Throwable e) {
      Mf.release(writer);
      delete(part);
      throw new IOException(e.toString(), e);
    }
    Mf.release(writer);
    if (cut.frames() == 0) {
      delete(part);
      return;
    }
    try {
      Mp4Index.moveFirst(part);
    } catch (IOException e) {
      // The file is complete, with its index last
      LOGGER.debug("Putting the index of {} first", part, e); // NON-NLS
    }
    Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
  }

  /** Adds to the writer a stream that takes the coded samples of a stream of the source. */
  private static int addStream(Arena a, MemorySegment writer, Source in, int stream)
      throws Throwable {
    MemorySegment type = in.type(stream);
    if (MemorySegment.NULL.equals(type)) {
      throw new IOException("no type for the stream " + stream); // NON-NLS
    }
    try {
      MemorySegment index = a.allocate(I);
      check(Mf.call(writer, Mf.WRITER_ADD_STREAM, Mf.D_PPP, type, index), "AddStream");
      check(
          Mf.call(
              writer,
              Mf.WRITER_SET_INPUT_TYPE,
              Mf.D_PIPP,
              index.get(I, 0),
              type,
              MemorySegment.NULL),
          "SetInputMediaType"); // NON-NLS
      return index.get(I, 0);
    } finally {
      Mf.release(type);
    }
  }

  private static void delete(Path file) {
    try {
      Files.deleteIfExists(file);
    } catch (IOException e) {
      LOGGER.debug("Deleting {}", file, e); // NON-NLS
    }
  }
}
