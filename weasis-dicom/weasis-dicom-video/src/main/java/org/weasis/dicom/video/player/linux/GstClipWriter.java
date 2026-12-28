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

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.function.LongPredicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.dicom.video.player.ClipCut;

/**
 * Cuts a clip out of an MP4 video without decoding it: the frames of the range are taken out of the
 * file and written to a new MP4 file as they are, picture and sound.
 *
 * <p>The whole file goes through the pipeline and a probe on the way lets through only what {@link
 * ClipCut} keeps. A seek to the range would read less, but the writer of MP4 files does not stand a
 * seek passing through it (the file it writes then has no index).
 */
public final class GstClipWriter {
  private static final Logger LOGGER = LoggerFactory.getLogger(GstClipWriter.class);

  // GstPadProbeType, GstPadProbeReturn
  private static final int PROBE_BUFFER = 1 << 4;
  private static final int PROBE_DROP = 0;
  private static final int PROBE_OK = 1;
  // GstBufferFlags, in the flags of the mini object
  private static final long BUFFER_FLAGS = 16;
  private static final int BUFFER_DELTA_UNIT = 1 << 13;
  // GstPadProbeInfo: type, id, then the data
  private static final long PROBE_INFO_DATA = 16;
  // GstMessage: its type follows the mini object
  private static final long MESSAGE_TYPE = 64;
  private static final int MESSAGE_EOS = 1;

  private static final long END_TIMEOUT = 600L * 1_000_000_000L;

  private static final FunctionDescriptor PROBE = FunctionDescriptor.of(I, P, P, P);
  private static final MethodHandle ON_BUFFER;

  static {
    try {
      ON_BUFFER =
          MethodHandles.lookup()
              .findVirtual(
                  Probe.class,
                  "onBuffer", // NON-NLS
                  MethodType.methodType(
                      int.class, MemorySegment.class, MemorySegment.class, MemorySegment.class));
    } catch (ReflectiveOperationException e) {
      throw new ExceptionInInitializerError(e);
    }
  }

  private GstClipWriter() {}

  /** What decides of each buffer that passes a pad; called on a thread of GStreamer. */
  private static final class Probe {
    private final Decision decision;

    Probe(Decision decision) {
      this.decision = decision;
    }

    @SuppressWarnings("unused") // called from native code
    int onBuffer(MemorySegment pad, MemorySegment info, MemorySegment data) {
      try {
        MemorySegment buffer =
            info.reinterpret(PROBE_INFO_DATA + P.byteSize())
                .get(P, PROBE_INFO_DATA)
                .reinterpret(Gst.BUFFER_DURATION + J.byteSize());
        long time = buffer.get(J, Gst.BUFFER_PTS);
        boolean key = (buffer.get(I, BUFFER_FLAGS) & BUFFER_DELTA_UNIT) == 0;
        return time != Gst.CLOCK_TIME_NONE && decision.keep(time, key) ? PROBE_OK : PROBE_DROP;
      } catch (Throwable e) {
        // Nothing may be thrown into native code
        return PROBE_DROP;
      }
    }
  }

  @FunctionalInterface
  private interface Decision {
    boolean keep(long time, boolean key);
  }

  /** Times of the key frames of an MP4 video, in increasing order; empty when it has none. */
  public static long[] keyTimes(Path source) throws IOException {
    long[] times = new long[256];
    int[] count = {0};
    long[][] holder = {times};
    String description =
        "filesrc location=" // NON-NLS
            + quoted(source)
            + " ! qtdemux name=d d.video_0 ! queue name=qv ! fakesink sync=false"; // NON-NLS
    run(
        description,
        (time, key) -> {
          if (key) {
            synchronized (count) {
              if (count[0] == holder[0].length) {
                holder[0] = Arrays.copyOf(holder[0], count[0] * 2);
              }
              holder[0][count[0]++] = time;
            }
          }
          return false;
        },
        null);
    long[] result = Arrays.copyOf(holder[0], count[0]);
    Arrays.sort(result);
    return result;
  }

  /**
   * Writes the frames that {@code cut} keeps to a new MP4 file.
   *
   * @param sound whether the sound track goes with the picture
   */
  public static void write(Path source, Path target, ClipCut cut, boolean sound)
      throws IOException {
    StringBuilder description =
        new StringBuilder("filesrc location=") // NON-NLS
            .append(quoted(source))
            .append(" ! qtdemux name=d mp4mux name=m ! filesink location=") // NON-NLS
            .append(quoted(target))
            .append(" d.video_0 ! queue name=qv ! m.video_0"); // NON-NLS
    if (sound) {
      description.append(" d.audio_0 ! queue name=qa ! m.audio_0"); // NON-NLS
    }
    try {
      run(
          description.toString(),
          (time, key) -> cut.keepVideo(time),
          sound ? cut::keepSound : null);
    } catch (IOException | RuntimeException e) {
      try {
        Files.deleteIfExists(target);
      } catch (IOException ignored) {
        // the first failure is the one told
      }
      throw e;
    }
  }

  /** A path as a quoted value of a pipeline description. */
  private static String quoted(Path path) {
    return '"' + path.toAbsolutePath().toString().replace("\\", "\\\\").replace("\"", "\\\"") + '"';
  }

  /** Runs a pipeline to its end, with the probes on the queues named qv and qa. */
  private static void run(String description, Decision video, LongPredicate sound)
      throws IOException {
    MemorySegment pipe = MemorySegment.NULL;
    MemorySegment bus = MemorySegment.NULL;
    // The arena holds the entry points of the probes: it is closed after the pipeline is stopped
    Arena a = Arena.ofShared();
    try {
      MemorySegment error = a.allocate(P);
      pipe = (MemorySegment) Gst.parseLaunch.invoke(a.allocateFrom(description), error);
      String message = Gst.takeError(error.get(P, 0));
      if (MemorySegment.NULL.equals(pipe)) {
        throw new IOException(message == null ? "no pipeline" : message); // NON-NLS
      }
      addProbe(a, pipe, "qv", new Probe(video)); // NON-NLS
      if (sound != null) {
        addProbe(a, pipe, "qa", new Probe((time, key) -> sound.test(time))); // NON-NLS
      }
      bus = (MemorySegment) Gst.getBus.invoke(pipe);
      int change = (int) Gst.setState.invoke(pipe, Gst.STATE_PLAYING);
      if (change == Gst.STATE_CHANGE_FAILURE) {
        throw new IOException("the pipeline does not start"); // NON-NLS
      }
      MemorySegment end =
          (MemorySegment) Gst.busTimedPop.invoke(bus, END_TIMEOUT, MESSAGE_EOS | Gst.MESSAGE_ERROR);
      if (MemorySegment.NULL.equals(end)) {
        throw new IOException("the pipeline does not end"); // NON-NLS
      }
      int type = end.reinterpret(MESSAGE_TYPE + I.byteSize()).get(I, MESSAGE_TYPE);
      if (type != MESSAGE_EOS) {
        MemorySegment problem = a.allocate(P);
        MemorySegment debug = a.allocate(P);
        Gst.messageParseError.invoke(end, problem, debug);
        String text = Gst.takeError(problem.get(P, 0));
        Gst.free.invoke(debug.get(P, 0));
        Gst.miniObjectUnref.invoke(end);
        throw new IOException(text == null ? "error" : text); // NON-NLS
      }
      Gst.miniObjectUnref.invoke(end);
    } catch (IOException | RuntimeException e) {
      throw e;
    } catch (Throwable e) {
      throw new IOException(e.toString(), e);
    } finally {
      // The pipeline is stopped while the probes can still be called
      try {
        if (!MemorySegment.NULL.equals(pipe)) {
          Gst.setState.invoke(pipe, Gst.STATE_NULL);
          if (!MemorySegment.NULL.equals(bus)) {
            Gst.objectUnref.invoke(bus);
          }
          Gst.objectUnref.invoke(pipe);
        }
      } catch (Throwable e) {
        LOGGER.debug("Closing the pipeline of a clip", e);
      }
      a.close();
    }
  }

  private static void addProbe(Arena a, MemorySegment pipe, String queue, Probe probe)
      throws Throwable {
    MemorySegment element = (MemorySegment) Gst.binGetByName.invoke(pipe, a.allocateFrom(queue));
    if (MemorySegment.NULL.equals(element)) {
      throw new IOException("no element " + queue); // NON-NLS
    }
    MemorySegment pad =
        (MemorySegment) Gst.getStaticPad.invoke(element, a.allocateFrom("sink")); // NON-NLS
    MemorySegment stub = Linker.nativeLinker().upcallStub(ON_BUFFER.bindTo(probe), PROBE, a);
    Gst.padAddProbe.invoke(pad, PROBE_BUFFER, stub, MemorySegment.NULL, MemorySegment.NULL);
    Gst.objectUnref.invoke(pad);
    Gst.objectUnref.invoke(element);
  }
}
