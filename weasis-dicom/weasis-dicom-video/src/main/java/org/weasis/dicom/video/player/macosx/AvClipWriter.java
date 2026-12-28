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

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.dicom.video.player.ClipCut;

/**
 * Cuts a clip out of an MP4 video without decoding it: an asset reader gives the coded frames of
 * the range as they are in the file, and an asset writer puts them in a new MP4 file, picture and
 * sound. The clip starts at time 0: the writer counts the times from the one of its first frame.
 *
 * <p>The reader tells the times of the coded frames as they are written in the track, before the
 * edits of the file move them, and those of the sound likewise, with another shift. They are moved
 * here to the time of the video, the one of the decoded frames and of the range of a reader.
 *
 * <p>Times are in nanoseconds, 0 being the first frame of the video, as in the player.
 */
public final class AvClipWriter {
  private static final Logger LOGGER = LoggerFactory.getLogger(AvClipWriter.class);

  private AvClipWriter() {}

  /**
   * A coded frame or a piece of sound, as the reader gives it.
   *
   * @param time when it is shown or heard, 0 being the first frame of the video
   * @param order when it is decoded, in the time of the file: the order of the pieces in a file
   * @param end when it ends, in the time of the file
   */
  private record Piece(MemorySegment sample, long time, long order, long end, boolean key) {}

  /** Reads the tracks of a file as they are coded. */
  private static final class Source implements AutoCloseable {
    private MemorySegment asset = MemorySegment.NULL;
    private MemorySegment reader = MemorySegment.NULL;
    private MemorySegment video = MemorySegment.NULL;
    private MemorySegment audio = MemorySegment.NULL;
    private MemorySegment videoOut = MemorySegment.NULL;
    private MemorySegment audioOut = MemorySegment.NULL;
    private final MemorySegment notKey = Av.value("kCMSampleAttachmentKey_NotSync"); // NON-NLS

    /** What is added to the times written in a track to have the times of the file. */
    private long videoShift;

    private long audioShift;

    /** Time in the file of its first frame: it is time 0 of the video. */
    private long origin;

    /**
     * @param sound whether the sound track is read too, when the video has one
     */
    Source(Arena a, Path file, boolean sound) throws IOException {
      try {
        asset =
            Av.object(
                Av.ID_PP,
                Av.type("AVURLAsset"), // NON-NLS
                "URLAssetWithURL:options:", // NON-NLS
                Av.fileUrl(a, file),
                MemorySegment.NULL);
        if (MemorySegment.NULL.equals(asset)) {
          throw new IOException("no asset"); // NON-NLS
        }
        Av.retain(asset);
        video = track(a, "vide"); // NON-NLS
        if (MemorySegment.NULL.equals(video)) {
          throw new IOException("no video track"); // NON-NLS
        }
        videoShift = shift(a, video);
        if (sound) {
          audio = track(a, "soun"); // NON-NLS
          audioShift = MemorySegment.NULL.equals(audio) ? 0 : shift(a, audio);
        }
        // The first frame tells the time the video begins at
        open(a, 0, false);
        Piece first = picture();
        if (first == null) {
          throw new IOException("no frame"); // NON-NLS
        }
        origin = first.time();
        Av.cfRelease.invoke(first.sample());
      } catch (IOException e) {
        close();
        throw e;
      } catch (Throwable e) {
        close();
        throw new IOException(e.toString(), e);
      }
    }

    /** The first track of a media type, or the null pointer. */
    private MemorySegment track(Arena a, String type) throws Throwable {
      MemorySegment tracks =
          Av.object(Av.ID_P, asset, "tracksWithMediaType:", Av.text(a, type)); // NON-NLS
      if (MemorySegment.NULL.equals(tracks) || (long) Av.send(Av.LONG, tracks, "count") == 0) {
        return MemorySegment.NULL;
      }
      return Av.object(Av.ID, tracks, "firstObject"); // NON-NLS
    }

    /**
     * How the first edit of a track moves its times: the time it gives to the first piece it keeps,
     * less the time written with this piece. 0 for a track without edits.
     */
    private static long shift(Arena a, MemorySegment track) throws Throwable {
      MemorySegment segments = Av.object(Av.ID, track, "segments"); // NON-NLS
      long count =
          MemorySegment.NULL.equals(segments) ? 0 : (long) Av.send(Av.LONG, segments, "count");
      for (long i = 0; i < count; i++) {
        MemorySegment segment = Av.object(Av.ID_J, segments, "objectAtIndex:", i); // NON-NLS
        if ((boolean) Av.send(Av.BOOL, segment, "isEmpty")) { // NON-NLS
          continue;
        }
        // The mapping is a structure of two ranges: it is read through its boxed value
        MemorySegment boxed =
            Av.object(Av.ID_P, segment, "valueForKey:", Av.text(a, "timeMapping")); // NON-NLS
        if (MemorySegment.NULL.equals(boxed)) {
          break;
        }
        long size = 2 * Av.CMTIMERANGE.byteSize();
        MemorySegment mapping = a.allocate(size, 8);
        Av.send(Av.VOID_PL, boxed, "getValue:size:", mapping, size); // NON-NLS
        long written = Av.nanos(mapping.asSlice(0, Av.CMTIME.byteSize()));
        long given = Av.nanos(mapping.asSlice(Av.CMTIMERANGE.byteSize(), Av.CMTIME.byteSize()));
        return written < 0 || given < 0 ? 0 : given - written;
      }
      return 0;
    }

    /** What tells the coding of a track to the writer, or the null pointer. */
    MemorySegment format(MemorySegment track) throws Throwable {
      MemorySegment formats = Av.object(Av.ID, track, "formatDescriptions"); // NON-NLS
      return MemorySegment.NULL.equals(formats)
          ? MemorySegment.NULL
          : Av.object(Av.ID, formats, "firstObject"); // NON-NLS
    }

    /**
     * Makes a reader that gives the coded pieces from a time of the video on.
     *
     * @param withSound whether the sound track is read with the picture
     */
    void open(Arena a, long from, boolean withSound) throws Throwable {
      closeReader();
      reader =
          Av.object(
              Av.ID_PP,
              Av.object(Av.ID, Av.type("AVAssetReader"), "alloc"), // NON-NLS
              "initWithAsset:error:", // NON-NLS
              asset,
              MemorySegment.NULL);
      if (MemorySegment.NULL.equals(reader)) {
        throw new IOException("the video cannot be read"); // NON-NLS
      }
      videoOut = output(video);
      if (withSound && !MemorySegment.NULL.equals(audio)) {
        audioOut = output(audio);
      }
      if (from + origin > 0) {
        Av.send(Av.VOID_RANGE, reader, "setTimeRange:", Av.rangeFrom(a, from + origin)); // NON-NLS
      }
      if (!(boolean) Av.send(Av.BOOL, reader, "startReading")) { // NON-NLS
        throw new IOException("the video cannot be read"); // NON-NLS
      }
    }

    /** An output that gives the pieces of a track as they are in the file. */
    private MemorySegment output(MemorySegment track) throws Throwable {
      MemorySegment output =
          Av.object(
              Av.ID_PP,
              Av.object(Av.ID, Av.type("AVAssetReaderTrackOutput"), "alloc"), // NON-NLS
              "initWithTrack:outputSettings:", // NON-NLS
              track,
              MemorySegment.NULL);
      if (MemorySegment.NULL.equals(output)) {
        throw new IOException("no output"); // NON-NLS
      }
      try {
        // The pieces are passed on as they are: no copy of their bytes is needed
        Av.send(Av.VOID_Z, output, "setAlwaysCopiesSampleData:", false); // NON-NLS
        if (!(boolean) Av.send(Av.BOOL_P, reader, "canAddOutput:", output)) { // NON-NLS
          throw new IOException("the track cannot be read"); // NON-NLS
        }
        Av.send(Av.VOID_P, reader, "addOutput:", output); // NON-NLS
      } catch (Throwable e) {
        Av.release(output);
        throw e;
      }
      return output;
    }

    /** The next coded frame, or null at the end; the caller releases its sample. */
    Piece picture() throws Throwable {
      return read(videoOut, videoShift);
    }

    /** The next piece of sound, or null at the end; the caller releases its sample. */
    Piece sound() throws Throwable {
      return read(audioOut, audioShift);
    }

    /**
     * Reads the next piece of a track.
     *
     * @param shift what is added to the times written in the track
     */
    private Piece read(MemorySegment output, long shift) throws Throwable {
      if (MemorySegment.NULL.equals(output)) {
        return null;
      }
      try (Arena a = Arena.ofConfined()) {
        while (true) {
          MemorySegment sample = Av.object(Av.ID, output, "copyNextSampleBuffer"); // NON-NLS
          if (MemorySegment.NULL.equals(sample)) {
            if ((long) Av.send(Av.LONG, reader, "status") == Av.READER_FAILED) { // NON-NLS
              throw new IOException("the video could not be read"); // NON-NLS
            }
            return null;
          }
          long shown = Av.nanos((MemorySegment) Av.samplePresentationTime.invoke(a, sample));
          if ((long) Av.sampleCount.invoke(sample) == 0 || shown < 0) {
            // A mark in the stream
            Av.cfRelease.invoke(sample);
            continue;
          }
          long decoded = Av.nanos((MemorySegment) Av.sampleDecodeTime.invoke(a, sample));
          long length = Math.max(0, Av.nanos((MemorySegment) Av.sampleDuration.invoke(a, sample)));
          boolean key = isKey(sample);
          if (shift != 0) {
            sample = moved(a, sample, shift);
          }
          shown += shift;
          return new Piece(
              sample, shown - origin, decoded < 0 ? shown : decoded + shift, shown + length, key);
        }
      }
    }

    /**
     * The same piece with its times moved; the piece given is released.
     *
     * @return a sample that shares the bytes of the one given
     */
    private static MemorySegment moved(Arena a, MemorySegment sample, long shift) throws Throwable {
      try {
        // A time for each frame or packet of the piece, or one for all when they are alike:
        // how long it lasts, when it is shown, when it is decoded
        long entry = 3 * Av.CMTIME.byteSize();
        MemorySegment needed = a.allocate(Av.J);
        int status = (int) Av.sampleTimings.invoke(sample, 0L, MemorySegment.NULL, needed);
        long count = needed.get(Av.J, 0);
        if (status != 0 || count <= 0) {
          throw new IOException("no time for a piece " + status); // NON-NLS
        }
        MemorySegment timings = a.allocate(entry * count, 8);
        status = (int) Av.sampleTimings.invoke(sample, count, timings, needed);
        if (status != 0) {
          throw new IOException("no time for a piece " + status); // NON-NLS
        }
        for (long i = 0; i < count; i++) {
          Av.shift(timings.asSlice(i * entry + Av.CMTIME.byteSize(), Av.CMTIME.byteSize()), shift);
          Av.shift(
              timings.asSlice(i * entry + 2 * Av.CMTIME.byteSize(), Av.CMTIME.byteSize()), shift);
        }
        MemorySegment pointer = a.allocate(Av.P);
        status = (int) Av.sampleRetimed.invoke(MemorySegment.NULL, sample, count, timings, pointer);
        MemorySegment copy = pointer.get(Av.P, 0);
        if (status != 0 || MemorySegment.NULL.equals(copy)) {
          throw new IOException("the times of a piece cannot be moved " + status); // NON-NLS
        }
        return copy;
      } finally {
        Av.cfRelease.invoke(sample);
      }
    }

    /** Whether a frame is decoded alone: the file marks the ones that are not. */
    private boolean isKey(MemorySegment sample) throws Throwable {
      MemorySegment all = (MemorySegment) Av.sampleAttachments.invoke(sample, false);
      if (MemorySegment.NULL.equals(all) || (long) Av.send(Av.LONG, all, "count") == 0) {
        return true;
      }
      MemorySegment marks = Av.object(Av.ID, all, "firstObject"); // NON-NLS
      MemorySegment depends = Av.object(Av.ID_P, marks, "objectForKey:", notKey); // NON-NLS
      return MemorySegment.NULL.equals(depends)
          || !(boolean) Av.send(Av.BOOL, depends, "boolValue"); // NON-NLS
    }

    private void closeReader() {
      if (!MemorySegment.NULL.equals(reader)) {
        try {
          Av.send(Av.VOID, reader, "cancelReading"); // NON-NLS
        } catch (Throwable e) {
          // It is released just after
        }
      }
      Av.release(videoOut);
      Av.release(audioOut);
      Av.release(reader);
      videoOut = MemorySegment.NULL;
      audioOut = MemorySegment.NULL;
      reader = MemorySegment.NULL;
    }

    @Override
    public void close() {
      closeReader();
      Av.release(asset);
      asset = MemorySegment.NULL;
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

  private static void free(Piece piece) {
    if (piece != null) {
      try {
        Av.cfRelease.invoke(piece.sample());
      } catch (Throwable e) {
        // Nothing more can be done with it
      }
    }
  }

  /** Times of the key frames of an MP4 video, in increasing order; empty when it has none. */
  public static long[] keyTimes(Path source) throws IOException {
    long[] times = new long[256];
    int count = 0;
    MemorySegment pool = MemorySegment.NULL;
    try (Arena a = Arena.ofConfined()) {
      pool = (MemorySegment) Av.poolPush.invoke();
      try (Source in = new Source(a, source, false)) {
        in.open(a, 0, false);
        Piece piece;
        while ((piece = in.picture()) != null) {
          free(piece);
          if (piece.key()) {
            if (count == times.length) {
              times = Arrays.copyOf(times, count * 2);
            }
            times[count++] = piece.time();
          }
        }
      }
    } catch (IOException e) {
      throw e;
    } catch (Throwable e) {
      throw new IOException(e.toString(), e);
    } finally {
      pop(pool);
    }
    long[] result = Arrays.copyOf(times, count);
    Arrays.sort(result);
    return result;
  }

  /**
   * Writes the frames that {@code cut} keeps to a new MP4 file.
   *
   * @param first time of the key frame the clip begins on
   * @param sound whether the sound track goes with the picture, when the video has one
   */
  public static void write(Path source, Path target, ClipCut cut, long first, boolean sound)
      throws IOException {
    Path file = target.toAbsolutePath();
    Path part =
        file.resolveSibling(
            "." + file.getFileName() + "." + Long.toHexString(System.nanoTime()) + ".part.mp4");
    AvWriter writer = null;
    MemorySegment videoIn = MemorySegment.NULL;
    MemorySegment audioIn = MemorySegment.NULL;
    MemorySegment pool = MemorySegment.NULL;
    Piece picture = null;
    Piece piece = null;
    try (Arena a = Arena.ofConfined()) {
      pool = (MemorySegment) Av.poolPush.invoke();
      try (Source in = new Source(a, source, sound)) {
        writer = new AvWriter(a, part);
        videoIn = input(a, writer, in, in.video, "vide"); // NON-NLS
        if (MemorySegment.NULL.equals(videoIn)) {
          throw new IOException("the writer refuses the pictures"); // NON-NLS
        }
        if (!MemorySegment.NULL.equals(in.audio)) {
          audioIn = input(a, writer, in, in.audio, "soun"); // NON-NLS
          if (MemorySegment.NULL.equals(audioIn)) {
            // A sound that an MP4 file does not hold as it is coded
            LOGGER.info("The clip of {} is written without its sound", source);
          }
        }
        boolean sounds = !MemorySegment.NULL.equals(audioIn);
        in.open(a, first, sounds);
        // Time 0 of the clip is the time its first frame is shown at
        writer.start(a, first + in.origin);
        boolean pictures = true;
        long end = first + in.origin;
        long waiting = 0;
        while (pictures || sounds) {
          // One pool for each piece: the framework leaves objects to it
          MemorySegment inner = (MemorySegment) Av.poolPush.invoke();
          try {
            // The next frame of the clip, when the one before it was taken
            while (picture == null && pictures) {
              Piece frame = in.picture();
              if (frame != null && cut.keepVideo(frame.time())) {
                picture = frame;
              } else {
                // After the range, a key frame is followed by nothing that is shown in the range
                pictures = frame != null && (!frame.key() || cut.frames() == 0);
                free(frame);
                if (!pictures) {
                  Av.send(Av.VOID, videoIn, "markAsFinished"); // NON-NLS
                }
              }
            }
            // The next piece of sound: one that begins before the clip and ends in it is kept,
            // and the writer leaves out what is before its time 0
            while (piece == null && sounds) {
              Piece heard = in.sound();
              boolean before = heard != null && heard.time() < first;
              if (heard != null
                  && (before ? heard.end() - in.origin > first : cut.keepSound(heard.time()))) {
                piece = heard;
              } else {
                sounds = before;
                free(heard);
                if (!sounds) {
                  Av.send(Av.VOID, audioIn, "markAsFinished"); // NON-NLS
                }
              }
            }
            // Each input is given what it is ready for, the earlier piece first: the writer makes
            // one wait until the other has caught up, so neither may be held back for the other
            boolean pictureReady = picture != null && writer.isReady(videoIn);
            boolean soundReady = piece != null && writer.isReady(audioIn);
            if (pictureReady && (!soundReady || picture.order() <= piece.order())) {
              Piece frame = picture;
              picture = null;
              try {
                append(writer, videoIn, frame);
                end = Math.max(end, frame.end());
              } finally {
                free(frame);
              }
              waiting = 0;
            } else if (soundReady) {
              Piece heard = piece;
              piece = null;
              try {
                append(writer, audioIn, heard);
              } finally {
                free(heard);
              }
              waiting = 0;
            } else if (picture != null || piece != null) {
              waiting = writer.pause(waiting);
            }
          } finally {
            pop(inner);
          }
        }
        if (cut.frames() > 0) {
          writer.finish(a, end);
        }
      }
    } catch (Throwable e) {
      delete(part, writer, videoIn, audioIn);
      throw e instanceof IOException known ? known : new IOException(e.toString(), e);
    } finally {
      free(picture);
      free(piece);
      pop(pool);
    }
    if (cut.frames() > 0) {
      release(writer, videoIn, audioIn);
      Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
    } else {
      delete(part, writer, videoIn, audioIn);
    }
  }

  private static void append(AvWriter writer, MemorySegment input, Piece piece) throws Throwable {
    if (!(boolean) Av.send(Av.BOOL_P, input, "appendSampleBuffer:", piece.sample())) { // NON-NLS
      throw new IOException(writer.failure("a frame was refused")); // NON-NLS
    }
  }

  /**
   * Adds to the writer an input that takes the coded pieces of a track of the source.
   *
   * @return the null pointer when an MP4 file does not hold this coding
   */
  private static MemorySegment input(
      Arena a, AvWriter writer, Source in, MemorySegment track, String type) throws Throwable {
    MemorySegment format = in.format(track);
    if (MemorySegment.NULL.equals(format)) {
      return MemorySegment.NULL;
    }
    MemorySegment input =
        Av.object(
            Av.ID_PPP,
            Av.object(Av.ID, Av.type("AVAssetWriterInput"), "alloc"), // NON-NLS
            "initWithMediaType:outputSettings:sourceFormatHint:", // NON-NLS
            Av.text(a, type),
            MemorySegment.NULL,
            format);
    if (MemorySegment.NULL.equals(input)) {
      return MemorySegment.NULL;
    }
    Av.send(Av.VOID_Z, input, "setExpectsMediaDataInRealTime:", false); // NON-NLS
    if (!writer.add(input)) {
      Av.release(input);
      return MemorySegment.NULL;
    }
    return input;
  }

  /** Releases the writer and its inputs: the file the writer keeps beside its own goes then. */
  private static void release(AvWriter writer, MemorySegment videoIn, MemorySegment audioIn) {
    Av.pooled(
        () -> {
          Av.release(videoIn);
          Av.release(audioIn);
          if (writer != null) {
            writer.close();
          }
        });
  }

  private static void delete(
      Path file, AvWriter writer, MemorySegment videoIn, MemorySegment audioIn) {
    release(writer, videoIn, audioIn);
    try {
      Files.deleteIfExists(file);
    } catch (IOException e) {
      LOGGER.debug("Deleting {}", file, e); // NON-NLS
    }
  }
}
