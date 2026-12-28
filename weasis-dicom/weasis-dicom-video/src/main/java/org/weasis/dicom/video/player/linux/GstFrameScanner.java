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

import static org.weasis.dicom.video.player.linux.Gst.J;
import static org.weasis.dicom.video.player.linux.Gst.P;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.file.Path;
import java.util.function.BooleanSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Reads the time of every frame of a video by decoding it once, as fast as the decoder goes and
 * without converting or showing anything. It is the index of a stream that has none.
 */
public final class GstFrameScanner {
  private static final Logger LOGGER = LoggerFactory.getLogger(GstFrameScanner.class);

  private static final long WAIT = 200_000_000L;
  private static final long FIRST_FRAME_TIMEOUT = 15_000_000_000L;

  private GstFrameScanner() {}

  /**
   * @return the stream time of each frame in display order, -1 for a frame without time; null when
   *     the scan was cancelled or failed
   */
  public static long[] scan(Path file, BooleanSupplier cancelled) {
    String location = file.toAbsolutePath().toString().replace("\\", "\\\\").replace("\"", "\\\"");
    String description =
        "filesrc location=\"" // NON-NLS
            + location
            + "\" ! decodebin ! video/x-raw ! appsink name=sink sync=false max-buffers=16"; // NON-NLS
    MemorySegment pipeline = MemorySegment.NULL;
    MemorySegment sink = MemorySegment.NULL;
    long[] times = new long[4096];
    int count = 0;
    try (Arena a = Arena.ofConfined()) {
      MemorySegment error = a.allocate(P);
      pipeline = (MemorySegment) Gst.parseLaunch.invoke(a.allocateFrom(description), error);
      String message = Gst.takeError(error.get(P, 0));
      if (MemorySegment.NULL.equals(pipeline) || message != null) {
        LOGGER.warn("Cannot scan {}: {}", file, message);
        return null;
      }
      sink = (MemorySegment) Gst.binGetByName.invoke(pipeline, a.allocateFrom("sink"));
      Gst.setState.invoke(pipeline, Gst.STATE_PLAYING);
      long start = System.nanoTime();
      while (true) {
        if (cancelled.getAsBoolean()) {
          return null;
        }
        MemorySegment sample = (MemorySegment) Gst.pullSample.invoke(sink, WAIT);
        if (MemorySegment.NULL.equals(sample)) {
          if ((int) Gst.isEos.invoke(sink) != 0) {
            break;
          }
          MemorySegment bus = (MemorySegment) Gst.getBus.invoke(pipeline);
          MemorySegment failure = (MemorySegment) Gst.busPop.invoke(bus, Gst.MESSAGE_ERROR);
          Gst.objectUnref.invoke(bus);
          if (!MemorySegment.NULL.equals(failure)) {
            Gst.miniObjectUnref.invoke(failure);
            LOGGER.warn("Scan of {} stopped by an error after {} frames", file, count);
            return null;
          }
          if (count == 0 && System.nanoTime() - start > FIRST_FRAME_TIMEOUT) {
            // A stream without decoder here gives neither a frame, nor an end, nor an error
            LOGGER.warn("Scan of {} given up: no frame", file);
            return null;
          }
          continue;
        }
        MemorySegment buffer =
            ((MemorySegment) Gst.sampleGetBuffer.invoke(sample)).reinterpret(128);
        long raw = buffer.get(J, Gst.BUFFER_PTS);
        long time = Gst.CLOCK_TIME_NONE;
        if (raw != Gst.CLOCK_TIME_NONE) {
          MemorySegment segment = (MemorySegment) Gst.sampleGetSegment.invoke(sample);
          time = (long) Gst.segmentToStreamTime.invoke(segment, Gst.FORMAT_TIME, raw);
        }
        Gst.miniObjectUnref.invoke(sample);
        if (count == times.length) {
          times = java.util.Arrays.copyOf(times, count * 2);
        }
        times[count++] = time;
      }
      return java.util.Arrays.copyOf(times, count);
    } catch (Throwable e) {
      LOGGER.error("Scanning {}", file, e);
      return null;
    } finally {
      try {
        if (!MemorySegment.NULL.equals(pipeline)) {
          Gst.setState.invoke(pipeline, Gst.STATE_NULL);
          if (!MemorySegment.NULL.equals(sink)) {
            Gst.objectUnref.invoke(sink);
          }
          Gst.objectUnref.invoke(pipeline);
        }
      } catch (Throwable e) {
        LOGGER.error("Closing the scan of {}", file, e);
      }
    }
  }
}
