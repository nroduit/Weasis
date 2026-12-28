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
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.dicom.video.player.VideoEncoder;

/**
 * Encodes pictures to an MP4 file with a GStreamer pipeline fed by an {@code appsrc}: H.264 High
 * Profile, 4:2:0, in the limited range that the DICOM video objects declare, the index first.
 *
 * <p>The file is written beside its place under another name and takes its name when it is
 * finished: an MP4 file that was not finished cannot be read.
 */
public final class GstVideoEncoder implements VideoEncoder {
  private static final Logger LOGGER = LoggerFactory.getLogger(GstVideoEncoder.class);

  // GstMessage: its type follows the mini object
  private static final long MESSAGE_TYPE = 64;
  private static final int MESSAGE_EOS = 1;
  private static final long END_TIMEOUT = 120L * 1_000_000_000L;

  /** The encoders known, by order of preference, with their settings for the three qualities. */
  private static final String[][] ENCODERS = {
    // The constant quality of x264: the lower, the better
    {"x264enc", "pass=qual quantizer=%d speed-preset=medium key-int-max=%d", "28", "23", "18"},
    // OpenH264 is driven by its bit rate, in bits per second for each pixel and picture
    {"openh264enc", "rate-control=bitrate bitrate=%d gop-size=%d complexity=high", "5", "10", "20"},
  };

  private final Arena arena = Arena.ofShared();
  private final Path target;
  private final Path part;
  private final int width;
  private final int height;
  private final int rowBytes;
  private final MemorySegment pixels;
  private MemorySegment pipeline = MemorySegment.NULL;
  private MemorySegment source = MemorySegment.NULL;
  private MemorySegment bus = MemorySegment.NULL;
  private long time;
  private boolean done;

  /** The H.264 encoder element of this computer, or null when it has none that is known. */
  public static String encoderName() {
    if (!Gst.isAvailable() || !Gst.hasElement("mp4mux") || !Gst.hasElement("appsrc")) { // NON-NLS
      return null;
    }
    for (String[] encoder : ENCODERS) {
      if (Gst.hasElement(encoder[0])) {
        return encoder[0];
      }
    }
    return null;
  }

  /**
   * @param width of the pictures, even
   * @param height of the pictures, even
   * @param rateNum pictures in {@code rateDen} seconds
   */
  public GstVideoEncoder(
      Path file, int width, int height, int rateNum, int rateDen, Quality quality)
      throws IOException {
    String name = encoderName();
    if (name == null) {
      throw new IOException("no H.264 encoder"); // NON-NLS
    }
    if (width <= 0 || height <= 0 || (width & 1) != 0 || (height & 1) != 0 || rateNum <= 0) {
      throw new IOException("picture size or rate"); // NON-NLS
    }
    this.target = file.toAbsolutePath();
    this.width = width;
    this.height = height;
    // A row of raw video begins on a multiple of four bytes
    this.rowBytes = (width * 3 + 3) & ~3;
    this.pixels = arena.allocate((long) rowBytes * height);
    // The pipeline makes the file, with the rights of any file the user writes
    this.part =
        target.resolveSibling(
            "." + target.getFileName() + "." + Long.toHexString(System.nanoTime()) + ".part");
    double rate = rateNum / (double) Math.max(1, rateDen);
    // A key picture every two seconds: a player goes to any place fast enough
    int keyEvery = (int) Math.clamp(Math.round(rate * 2), 1, 300);
    String settings = null;
    for (String[] encoder : ENCODERS) {
      if (encoder[0].equals(name)) {
        int level = Integer.parseInt(encoder[2 + quality.ordinal()]);
        long value =
            "openh264enc".equals(name) // NON-NLS
                ? Math.clamp(
                    (long) (width * (double) height * rate * level / 100), 200_000, 80_000_000)
                : level;
        settings = encoder[1].formatted(value, keyEvery);
      }
    }
    String description =
        "appsrc name=src format=time block=true max-bytes=" // NON-NLS
            + (long) rowBytes * height * 4
            + " caps=\"video/x-raw,format=BGR,width=" // NON-NLS
            + width
            + ",height=" // NON-NLS
            + height
            + ",framerate=" // NON-NLS
            + rateNum
            + "/"
            + Math.max(1, rateDen)
            + "\" ! videoconvert ! video/x-raw,format=I420,colorimetry=bt709 ! " // NON-NLS
            + name
            + " "
            + settings
            + " ! video/x-h264,profile=high ! h264parse ! mp4mux faststart=true" // NON-NLS
            + " ! filesink location=\"" // NON-NLS
            + part.toString().replace("\\", "\\\\").replace("\"", "\\\"")
            + "\"";
    try (Arena a = Arena.ofConfined()) {
      MemorySegment error = a.allocate(P);
      MemorySegment pipe =
          (MemorySegment) Gst.parseLaunch.invoke(a.allocateFrom(description), error);
      String message = Gst.takeError(error.get(P, 0));
      if (MemorySegment.NULL.equals(pipe) || message != null) {
        if (!MemorySegment.NULL.equals(pipe)) {
          Gst.objectUnref.invoke(pipe);
        }
        throw new IOException(message == null ? "no pipeline" : message); // NON-NLS
      }
      pipeline = pipe;
      bus = (MemorySegment) Gst.getBus.invoke(pipeline);
      source = (MemorySegment) Gst.binGetByName.invoke(pipeline, a.allocateFrom("src")); // NON-NLS
      if ((int) Gst.setState.invoke(pipeline, Gst.STATE_PLAYING) == Gst.STATE_CHANGE_FAILURE) {
        String failure = error(0);
        throw new IOException(failure == null ? "the encoder does not start" : failure); // NON-NLS
      }
      LOGGER.debug("Video encoder: {}", description); // NON-NLS
    } catch (IOException e) {
      release();
      throw e;
    } catch (Throwable e) {
      release();
      throw new IOException(e);
    }
  }

  @Override
  public synchronized void write(byte[] bgr, long duration) throws IOException {
    if (done) {
      throw new IOException("closed"); // NON-NLS
    }
    int row = width * 3;
    if (bgr.length < row * height) {
      throw new IOException("picture too small"); // NON-NLS
    }
    try {
      for (int y = 0; y < height; y++) {
        MemorySegment.copy(bgr, y * row, pixels, ValueLayout.JAVA_BYTE, (long) y * rowBytes, row);
      }
      long size = pixels.byteSize();
      MemorySegment buffer =
          (MemorySegment)
              Gst.bufferNewAllocate.invoke(MemorySegment.NULL, size, MemorySegment.NULL);
      if (MemorySegment.NULL.equals(buffer)) {
        throw new IOException("no memory for a picture"); // NON-NLS
      }
      Gst.bufferFill.invoke(buffer, 0L, pixels, size);
      MemorySegment header = buffer.reinterpret(Gst.BUFFER_DURATION + J.byteSize());
      header.set(J, Gst.BUFFER_PTS, time);
      header.set(J, Gst.BUFFER_DURATION, Math.max(1, duration));
      time += Math.max(1, duration);
      // The source takes the buffer, and waits while the encoder is behind
      int flow = (int) Gst.appSrcPush.invoke(source, buffer);
      String failure = error(0);
      if (flow != 0 || failure != null) {
        throw new IOException(failure == null ? "the encoder refuses the picture" : failure);
      }
    } catch (IOException e) {
      throw e;
    } catch (Throwable e) {
      throw new IOException(e);
    }
  }

  /** The error the pipeline told, waiting for the end of the stream when a time is given. */
  private String error(long endTimeout) throws Throwable {
    MemorySegment message =
        endTimeout > 0
            ? (MemorySegment)
                Gst.busTimedPop.invoke(bus, endTimeout, MESSAGE_EOS | Gst.MESSAGE_ERROR)
            : (MemorySegment) Gst.busPop.invoke(bus, Gst.MESSAGE_ERROR);
    if (MemorySegment.NULL.equals(message)) {
      return endTimeout > 0 ? "the encoder does not end" : null; // NON-NLS
    }
    try (Arena a = Arena.ofConfined()) {
      int type = message.reinterpret(MESSAGE_TYPE + I.byteSize()).get(I, MESSAGE_TYPE);
      if (type == MESSAGE_EOS) {
        return null;
      }
      MemorySegment problem = a.allocate(P);
      MemorySegment debug = a.allocate(P);
      Gst.messageParseError.invoke(message, problem, debug);
      String text = Gst.takeError(problem.get(P, 0));
      Gst.free.invoke(debug.get(P, 0));
      return text == null ? "error" : text; // NON-NLS
    } finally {
      Gst.miniObjectUnref.invoke(message);
    }
  }

  @Override
  public synchronized void close() throws IOException {
    if (done) {
      return;
    }
    done = true;
    String failure;
    try {
      Gst.appSrcEnd.invoke(source);
      // The index is written when the stream ends
      failure = error(END_TIMEOUT);
    } catch (Throwable e) {
      failure = e.toString();
    }
    release();
    if (failure != null || time == 0) {
      Files.deleteIfExists(part);
      throw new IOException(failure == null ? "no picture" : failure); // NON-NLS
    }
    Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
  }

  @Override
  public synchronized void abort() {
    if (!done) {
      done = true;
      release();
    }
    try {
      Files.deleteIfExists(part);
    } catch (IOException e) {
      LOGGER.debug("Deleting {}", part, e); // NON-NLS
    }
  }

  private void release() {
    try {
      if (!MemorySegment.NULL.equals(pipeline)) {
        Gst.setState.invoke(pipeline, Gst.STATE_NULL);
        if (!MemorySegment.NULL.equals(source)) {
          Gst.objectUnref.invoke(source);
        }
        if (!MemorySegment.NULL.equals(bus)) {
          Gst.objectUnref.invoke(bus);
        }
        Gst.objectUnref.invoke(pipeline);
      }
    } catch (Throwable e) {
      LOGGER.error("Closing the video encoder", e);
    } finally {
      pipeline = MemorySegment.NULL;
      source = MemorySegment.NULL;
      bus = MemorySegment.NULL;
      arena.close();
    }
  }
}
