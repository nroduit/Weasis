/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.video.player.linux;

import static org.weasis.dicom.video.player.linux.Gst.I;
import static org.weasis.dicom.video.player.linux.Gst.J;
import static org.weasis.dicom.video.player.linux.Gst.P;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.file.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.dicom.video.player.VideoStream;
import org.weasis.dicom.video.player.VideoUnavailableException;

/**
 * A video file decoded by a GStreamer pipeline that ends in an {@code appsink}: the frames are
 * converted to BGR by GStreamer and copied once, from its buffer into the pixels of the image that
 * the viewer displays.
 *
 * <p>The sink follows the clock of the pipeline, so a playing stream gives each frame at the time
 * it must be shown, and the speed is the one of the seek that was done last.
 */
public final class GstVideoStream implements VideoStream {
  private static final Logger LOGGER = LoggerFactory.getLogger(GstVideoStream.class);

  private static final long SECOND = 1_000_000_000L;
  private static final long OPEN_TIMEOUT = 15 * SECOND;
  private static final long END_MARGIN = SECOND / 100;

  /** GST_PLAY_FLAG_AUDIO of playbin: the sound track is played. */
  private static final int PLAY_FLAG_AUDIO = 0x2;

  /**
   * The sound outputs that are tried, in this order. The choice is not left to GStreamer: without
   * an output of ours, playbin opens every sound output it has while it reads the streams (OpenAL,
   * JACK, OSS), each with its own way to fail on a computer without sound.
   */
  private static final String[] AUDIO_SINKS = {"pulsesink", "alsasink"}; // NON-NLS

  private static volatile String audioSink;
  private static volatile boolean silenceTold;

  private final Arena arena = Arena.ofShared();
  private final MemorySegment mapInfo = arena.allocate(Gst.MAP_INFO_BYTES);
  private final MemorySegment pipeline;
  private MemorySegment sink;
  private final MemorySegment bus;

  private int width;
  private int height;
  private double pixelAspectRatio = 1.0;
  private double frameRate;
  private long duration = -1;
  private boolean seekable;
  private boolean timed = true;
  private boolean sound;
  private boolean muted;
  private long frames;
  private double rate = 1.0;
  private long position;
  private long frameDuration;
  private volatile boolean closed;

  /** The frame the pipeline stopped on when it was opened: a sink gives each such frame once. */
  private MemorySegment firstSample = MemorySegment.NULL;

  public GstVideoStream(Path file) throws VideoUnavailableException {
    this(file.toAbsolutePath().toUri().toASCIIString(), false);
  }

  /**
   * @param uri the address of the stream, of a file or of a server that answers range requests
   * @param fromStartOnly true for a stream whose decoder gives no frame after a seek: it is then
   *     told as not seekable, and the player reaches a frame from the start
   */
  public GstVideoStream(String uri, boolean fromStartOnly) throws VideoUnavailableException {
    if (uri.indexOf('"') >= 0) {
      throw new VideoUnavailableException("address"); // NON-NLS
    }
    // playbin plays the sound track, when there is one, in time with the picture; the picture
    // goes to a sink of ours. A file URI is percent-encoded, so it holds no quote.
    String output = audioSink();
    String description =
        "playbin uri=\"" // NON-NLS
            + uri
            + '"'
            + " audio-sink=" // NON-NLS
            + (output == null ? "fakesink" : output) // NON-NLS
            + " video-sink=\"videoconvert ! video/x-raw,format=BGR" // NON-NLS
            + " ! appsink name=sink sync=true max-buffers=2 enable-last-sample=false\""; // NON-NLS
    MemorySegment pipe = MemorySegment.NULL;
    try {
      try (Arena a = Arena.ofConfined()) {
        MemorySegment error = a.allocate(P);
        pipe = (MemorySegment) Gst.parseLaunch.invoke(a.allocateFrom(description), error);
        String message = Gst.takeError(error.get(P, 0));
        if (MemorySegment.NULL.equals(pipe) || message != null) {
          throw new VideoUnavailableException(message == null ? description : message);
        }
        pipeline = pipe;
        bus = (MemorySegment) Gst.getBus.invoke(pipeline);
        if (output == null) {
          // No sound output on this computer: the sound track goes to an output that drops it
          MemorySegment flags = a.allocate(I);
          MemorySegment name = a.allocateFrom("flags"); // NON-NLS
          Gst.objectGetInt.invoke(pipeline, name, flags, MemorySegment.NULL);
          Gst.objectSetInt.invoke(
              pipeline, name, flags.get(I, 0) & ~PLAY_FLAG_AUDIO, MemorySegment.NULL);
        }

        // Suspended, the pipeline decodes up to the first frame and waits
        int change = (int) Gst.setState.invoke(pipeline, Gst.STATE_PAUSED);
        if (change != Gst.STATE_CHANGE_FAILURE) {
          change =
              (int)
                  Gst.getState.invoke(
                      pipeline, MemorySegment.NULL, MemorySegment.NULL, OPEN_TIMEOUT);
        }
        String failure = pollError();
        if (change == Gst.STATE_CHANGE_FAILURE || failure != null) {
          throw new VideoUnavailableException(failure == null ? "no decoder" : failure); // NON-NLS
        }
        // The sink is put in the pipeline when the streams are known
        MemorySegment appSink =
            (MemorySegment) Gst.binGetByName.invoke(pipeline, a.allocateFrom("sink"));
        if (MemorySegment.NULL.equals(appSink)) {
          throw new VideoUnavailableException("no video stream"); // NON-NLS
        }
        sink = appSink;
        readFormat(a);
        MemorySegment count = a.allocate(I);
        Gst.objectGetInt.invoke(
            pipeline, a.allocateFrom("n-audio"), count, MemorySegment.NULL); // NON-NLS
        sound = output != null && count.get(I, 0) > 0;
        MemorySegment value = a.allocate(J);
        if ((int) Gst.queryDuration.invoke(pipeline, Gst.FORMAT_TIME, value) != 0) {
          duration = value.get(J, 0);
        }
        seekable = duration > 0 && !fromStartOnly;
      }
    } catch (VideoUnavailableException e) {
      release(pipe);
      throw e;
    } catch (Throwable e) {
      release(pipe);
      throw new VideoUnavailableException(e.toString(), e);
    }
    LOGGER.debug(
        "Video {}x{} at {} fps, {} s, seekable {}",
        width,
        height,
        frameRate,
        duration / 1e9,
        seekable);
  }

  /**
   * The sound output of this computer, or null when it has none that opens. One that opened is
   * kept; a computer without any is asked again at each video, as a sound server may start later.
   */
  static String audioSink() {
    String known = audioSink;
    if (known != null) {
      return known;
    }
    for (String name : AUDIO_SINKS) {
      if (Gst.hasElement(name) && opens(name)) {
        audioSink = name;
        return name;
      }
    }
    if (!silenceTold) {
      silenceTold = true;
      LOGGER.info("No sound output opens on this computer: the videos play without sound");
    }
    return null;
  }

  /** Whether an output reaches its device or its server, as GStreamer checks it itself. */
  private static boolean opens(String element) {
    try (Arena a = Arena.ofConfined()) {
      MemorySegment error = a.allocate(P);
      MemorySegment sink = (MemorySegment) Gst.parseLaunch.invoke(a.allocateFrom(element), error);
      String message = Gst.takeError(error.get(P, 0));
      if (MemorySegment.NULL.equals(sink)) {
        return false;
      }
      try {
        return message == null
            && (int) Gst.setState.invoke(sink, Gst.STATE_READY) != Gst.STATE_CHANGE_FAILURE;
      } finally {
        Gst.setState.invoke(sink, Gst.STATE_NULL);
        Gst.objectUnref.invoke(sink);
      }
    } catch (Throwable e) {
      return false;
    }
  }

  private void readFormat(Arena a) throws Throwable {
    MemorySegment sample = (MemorySegment) Gst.pullPreroll.invoke(sink, OPEN_TIMEOUT);
    if (MemorySegment.NULL.equals(sample)) {
      String failure = pollError();
      throw new VideoUnavailableException(failure == null ? "no frame" : failure); // NON-NLS
    }
    try {
      MemorySegment caps = (MemorySegment) Gst.sampleGetCaps.invoke(sample);
      MemorySegment structure = (MemorySegment) Gst.capsGetStructure.invoke(caps, 0);
      MemorySegment n = a.allocate(I);
      MemorySegment d = a.allocate(I);
      Gst.structureGetInt.invoke(structure, a.allocateFrom("width"), n); // NON-NLS
      width = n.get(I, 0);
      Gst.structureGetInt.invoke(structure, a.allocateFrom("height"), n); // NON-NLS
      height = n.get(I, 0);
      if ((int) Gst.structureGetFraction.invoke(structure, a.allocateFrom("framerate"), n, d) != 0
          && d.get(I, 0) > 0) {
        frameRate = n.get(I, 0) / (double) d.get(I, 0);
      }
      if ((int)
                  Gst.structureGetFraction.invoke(
                      structure, a.allocateFrom("pixel-aspect-ratio"), n, d) // NON-NLS
              != 0
          && n.get(I, 0) > 0
          && d.get(I, 0) > 0) {
        pixelAspectRatio = n.get(I, 0) / (double) d.get(I, 0);
      }
    } catch (Throwable e) {
      Gst.miniObjectUnref.invoke(sample);
      throw e;
    }
    if (width <= 0 || height <= 0) {
      Gst.miniObjectUnref.invoke(sample);
      throw new VideoUnavailableException("no frame size"); // NON-NLS
    }
    MemorySegment buffer = ((MemorySegment) Gst.sampleGetBuffer.invoke(sample)).reinterpret(128);
    // A bare sequence has no frame rate and stamps its first frame only
    timed = frameRate > 0 && buffer.get(J, Gst.BUFFER_PTS) != Gst.CLOCK_TIME_NONE;
    firstSample = sample;
  }

  @Override
  public int width() {
    return width;
  }

  @Override
  public int height() {
    return height;
  }

  @Override
  public double pixelAspectRatio() {
    return pixelAspectRatio;
  }

  @Override
  public double frameRate() {
    return frameRate;
  }

  @Override
  public long duration() {
    return duration;
  }

  @Override
  public boolean seekable() {
    return seekable;
  }

  @Override
  public boolean timed() {
    return timed;
  }

  @Override
  public boolean hasSound() {
    return sound;
  }

  @Override
  public void setMuted(boolean mute) {
    muted = mute;
    applyMute();
  }

  /** The sound is only played at the speed of the recording: faster or slower it is noise. */
  private void applyMute() {
    if (sound && !closed) {
      try (Arena a = Arena.ofConfined()) {
        Gst.objectSetInt.invoke(
            pipeline,
            a.allocateFrom("mute"), // NON-NLS
            muted || rate != 1.0 ? 1 : 0,
            MemorySegment.NULL);
      } catch (Throwable e) {
        LOGGER.error("Muting the video", e);
      }
    }
  }

  @Override
  public void setVolume(double volume) {
    if (sound && !closed) {
      try (Arena a = Arena.ofConfined()) {
        Gst.objectSetDouble.invoke(
            pipeline,
            a.allocateFrom("volume"), // NON-NLS
            Math.clamp(volume, 0.0, 1.0),
            MemorySegment.NULL);
      } catch (Throwable e) {
        LOGGER.error("Setting the volume of the video", e);
      }
    }
  }

  @Override
  public boolean stepForward(long count) {
    if (count <= 0) {
      return false;
    }
    try {
      dropFirstSample(firstSample);
      firstSample = MemorySegment.NULL;
      long amount = count;
      if (!timed) {
        // Frames without time are not counted by the sink: each step passes one of them
        for (long i = 1; i < count; i++) {
          MemorySegment one =
              (MemorySegment) Gst.eventNewStep.invoke(Gst.FORMAT_BUFFERS, 1L, 1.0, 1, 0);
          if ((int) Gst.sendEvent.invoke(sink, one) == 0) {
            return false;
          }
          MemorySegment passed = (MemorySegment) Gst.pullPreroll.invoke(sink, 2 * SECOND);
          if (MemorySegment.NULL.equals(passed)) {
            return false;
          }
          Gst.miniObjectUnref.invoke(passed);
        }
        amount = 1;
      }
      MemorySegment event =
          (MemorySegment) Gst.eventNewStep.invoke(Gst.FORMAT_BUFFERS, amount, 1.0, 1, 0);
      return (int) Gst.sendEvent.invoke(sink, event) != 0;
    } catch (Throwable e) {
      LOGGER.error("Stepping in the video", e);
      return false;
    }
  }

  @Override
  public int setPlaying(boolean playing) {
    int dropped = 0;
    try {
      Gst.setState.invoke(pipeline, playing ? Gst.STATE_PLAYING : Gst.STATE_PAUSED);
      if (!playing) {
        // The frames already given to the sink would come back, late, when playing again
        MemorySegment sample;
        while (!MemorySegment.NULL.equals(
            sample = (MemorySegment) Gst.pullSample.invoke(sink, 0L))) {
          Gst.miniObjectUnref.invoke(sample);
          dropped++;
        }
      }
    } catch (Throwable e) {
      LOGGER.error("Changing the state of the pipeline", e);
    }
    return dropped;
  }

  @Override
  public boolean setRate(double newRate) {
    if (newRate <= 0 || !seekable) {
      return false;
    }
    double previous = rate;
    rate = newRate;
    if (seek(position)) {
      applyMute();
      return true;
    }
    rate = previous;
    return false;
  }

  @Override
  public boolean seek(long nanos) {
    if (!seekable) {
      return false;
    }
    try {
      dropFirstSample(firstSample);
    } catch (Throwable e) {
      LOGGER.error("Releasing the first frame", e);
    }
    firstSample = MemorySegment.NULL;
    // Not into the last instant: a stream without index that finds no frame there fails for good
    long target = Math.clamp(nanos, 0L, Math.max(0L, duration - END_MARGIN));
    try {
      // The position is a stream time, not the raw timestamp of a buffer: with reordered
      // frames the two differ by the reorder delay.
      return (int)
              Gst.seek.invoke(
                  pipeline,
                  rate,
                  Gst.FORMAT_TIME,
                  Gst.SEEK_FLAG_FLUSH | Gst.SEEK_FLAG_ACCURATE,
                  Gst.SEEK_TYPE_SET,
                  target,
                  Gst.SEEK_TYPE_NONE,
                  Gst.CLOCK_TIME_NONE)
          != 0;
    } catch (Throwable e) {
      LOGGER.error("Seeking in the video", e);
      return false;
    }
  }

  @Override
  public long readFrame(MemorySegment pixels, boolean still, long timeoutNanos) {
    if (closed) {
      return -1;
    }
    try {
      MemorySegment sample = firstSample;
      firstSample = MemorySegment.NULL;
      if (!still || MemorySegment.NULL.equals(sample)) {
        dropFirstSample(sample);
        sample =
            (MemorySegment) (still ? Gst.pullPreroll : Gst.pullSample).invoke(sink, timeoutNanos);
      }
      if (MemorySegment.NULL.equals(sample)) {
        return -1;
      }
      try {
        MemorySegment buffer =
            ((MemorySegment) Gst.sampleGetBuffer.invoke(sample)).reinterpret(128);
        long raw = buffer.get(J, Gst.BUFFER_PTS);
        long length = buffer.get(J, Gst.BUFFER_DURATION);
        MemorySegment segment = (MemorySegment) Gst.sampleGetSegment.invoke(sample);
        long time = (long) Gst.segmentToStreamTime.invoke(segment, Gst.FORMAT_TIME, raw);
        if (pixels != null && (int) Gst.bufferMap.invoke(buffer, mapInfo, Gst.MAP_READ) != 0) {
          try {
            long size = mapInfo.get(J, Gst.MAP_INFO_SIZE);
            // GStreamer pads each row of a raw frame to a multiple of four bytes
            long row = width * 3L;
            long stride = (row + 3) & ~3L;
            if (size >= stride * (height - 1) + row && pixels.byteSize() >= row * height) {
              MemorySegment data = mapInfo.get(P, Gst.MAP_INFO_DATA).reinterpret(size);
              if (stride == row) {
                MemorySegment.copy(data, 0, pixels, 0, row * height);
              } else {
                for (int y = 0; y < height; y++) {
                  MemorySegment.copy(data, y * stride, pixels, y * row, row);
                }
              }
            }
          } finally {
            Gst.bufferUnmap.invoke(buffer, mapInfo);
          }
        }
        long nominal = frameRate > 0 ? (long) (SECOND / frameRate) : 0;
        boolean clipped =
            length != Gst.CLOCK_TIME_NONE && nominal > 0 && length < nominal - nominal / 8;
        if (!clipped) {
          frameDuration = length == Gst.CLOCK_TIME_NONE ? 0 : length;
        }
        if (raw != Gst.CLOCK_TIME_NONE && time != Gst.CLOCK_TIME_NONE) {
          // The first frame after a seek into a frame is cut at the time asked for: its time is
          // then that time and its duration what is left of it. Its own time is told, so that the
          // frame is numbered as the one it is.
          position = clipped ? Math.max(0, time + length - nominal) : time;
        } else {
          // No time in the stream: the frames are counted
          position = frames * frameDuration();
        }
        frames++;
        return position;
      } finally {
        Gst.miniObjectUnref.invoke(sample);
      }
    } catch (Throwable e) {
      LOGGER.error("Reading a video frame", e);
      return -1;
    }
  }

  private static void dropFirstSample(MemorySegment sample) throws Throwable {
    if (!MemorySegment.NULL.equals(sample)) {
      Gst.miniObjectUnref.invoke(sample);
    }
  }

  @Override
  public long frameDuration() {
    if (frameDuration > 0) {
      return frameDuration;
    }
    return frameRate > 0 ? (long) (SECOND / frameRate) : 0;
  }

  @Override
  public boolean ended() {
    try {
      return !closed && (int) Gst.isEos.invoke(sink) != 0;
    } catch (Throwable e) {
      return true;
    }
  }

  @Override
  public String pollError() {
    try (Arena a = Arena.ofConfined()) {
      MemorySegment message = (MemorySegment) Gst.busPop.invoke(bus, Gst.MESSAGE_ERROR);
      if (MemorySegment.NULL.equals(message)) {
        return null;
      }
      MemorySegment error = a.allocate(P);
      MemorySegment debug = a.allocate(P);
      Gst.messageParseError.invoke(message, error, debug);
      String text = Gst.takeError(error.get(P, 0));
      Gst.free.invoke(debug.get(P, 0));
      Gst.miniObjectUnref.invoke(message);
      return text == null ? "error" : text; // NON-NLS
    } catch (Throwable e) {
      return e.toString();
    }
  }

  @Override
  public void close() {
    if (closed) {
      return;
    }
    closed = true;
    release(pipeline);
  }

  private void release(MemorySegment pipe) {
    try {
      if (pipe != null && !MemorySegment.NULL.equals(pipe)) {
        Gst.setState.invoke(pipe, Gst.STATE_NULL);
        dropFirstSample(firstSample);
        firstSample = MemorySegment.NULL;
        if (sink != null) {
          Gst.objectUnref.invoke(sink);
        }
        if (bus != null) {
          Gst.objectUnref.invoke(bus);
        }
        Gst.objectUnref.invoke(pipe);
      }
    } catch (Throwable e) {
      LOGGER.error("Closing the video pipeline", e);
    } finally {
      arena.close();
    }
  }
}
