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

import static org.weasis.dicom.video.player.macosx.Av.P;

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
 * Encodes pictures to an MP4 file with the asset writer of AVFoundation and the H.264 encoder of
 * macOS (VideoToolbox): High Profile, 4:2:0, in the limited range and with the BT.709 matrix that
 * the DICOM video objects declare, the index first.
 *
 * <p>The pictures are converted to 4:2:0 here, so that the levels do not depend on the converter
 * macOS would choose. The file is written beside its place under another name and takes its name
 * when it is finished: an MP4 file that was not finished cannot be read.
 */
public final class AvVideoEncoder implements VideoEncoder {
  private static final Logger LOGGER = LoggerFactory.getLogger(AvVideoEncoder.class);

  /** Hundredths of a bit for each pixel of each picture, for the three qualities. */
  private static final int[] BITS = {5, 10, 20};

  /** The unit of the times of the file: every usual rate of pictures counts whole in it. */
  private static final int TIME_SCALE = 90_000;

  private final Path target;
  private final Path part;
  private final int width;
  private final int height;
  private final byte[] planes;
  private AvWriter writer;
  private MemorySegment input = MemorySegment.NULL;
  private MemorySegment adaptor = MemorySegment.NULL;
  private long time;
  private boolean done;

  /** The H.264 encoder of macOS, or null when this system lacks a part of what writes a file. */
  public static String encoderName() {
    return Av.encodes() ? "VideoToolbox H.264" : null; // NON-NLS
  }

  /**
   * @param width of the pictures, even
   * @param height of the pictures, even
   * @param rateNum pictures in {@code rateDen} seconds
   */
  public AvVideoEncoder(Path file, int width, int height, int rateNum, int rateDen, Quality quality)
      throws IOException {
    if (encoderName() == null) {
      throw new IOException("no H.264 encoder"); // NON-NLS
    }
    if (width <= 0 || height <= 0 || (width & 1) != 0 || (height & 1) != 0 || rateNum <= 0) {
      throw new IOException("picture size or rate"); // NON-NLS
    }
    this.target = file.toAbsolutePath();
    this.width = width;
    this.height = height;
    this.planes = new byte[width * height * 3 / 2];
    this.part =
        target.resolveSibling(
            "." + target.getFileName() + "." + Long.toHexString(System.nanoTime()) + ".part.mp4");
    double rate = rateNum / (double) Math.max(1, rateDen);
    long bitRate =
        Math.clamp(
            (long) (width * (double) height * rate * BITS[quality.ordinal()] / 100),
            200_000,
            80_000_000);
    // A key picture every two seconds: a player goes to any place fast enough
    int keyEvery = (int) Math.clamp(Math.round(rate * 2), 1, 300);
    MemorySegment pool = MemorySegment.NULL;
    try (Arena a = Arena.ofConfined()) {
      pool = (MemorySegment) Av.poolPush.invoke();
      writer = new AvWriter(a, part);

      MemorySegment compression = Av.table();
      Av.put(compression, Av.constant(a, "AVVideoAverageBitRateKey"), Av.number(bitRate));
      Av.put(compression, Av.constant(a, "AVVideoMaxKeyFrameIntervalKey"), Av.number(keyEvery));
      Av.put(
          compression,
          Av.constant(a, "AVVideoProfileLevelKey"), // NON-NLS
          Av.value("AVVideoProfileLevelH264HighAutoLevel")); // NON-NLS
      MemorySegment color = Av.table();
      Av.put(
          color,
          Av.constant(a, "AVVideoColorPrimariesKey"), // NON-NLS
          Av.value("AVVideoColorPrimaries_ITU_R_709_2")); // NON-NLS
      Av.put(
          color,
          Av.constant(a, "AVVideoTransferFunctionKey"), // NON-NLS
          Av.value("AVVideoTransferFunction_ITU_R_709_2")); // NON-NLS
      Av.put(
          color,
          Av.constant(a, "AVVideoYCbCrMatrixKey"), // NON-NLS
          Av.value("AVVideoYCbCrMatrix_ITU_R_709_2")); // NON-NLS
      MemorySegment settings = Av.table();
      Av.put(settings, Av.constant(a, "AVVideoCodecKey"), Av.value("AVVideoCodecTypeH264"));
      Av.put(settings, Av.constant(a, "AVVideoWidthKey"), Av.number(width)); // NON-NLS
      Av.put(settings, Av.constant(a, "AVVideoHeightKey"), Av.number(height)); // NON-NLS
      Av.put(settings, Av.constant(a, "AVVideoCompressionPropertiesKey"), compression);
      Av.put(settings, Av.constant(a, "AVVideoColorPropertiesKey"), color); // NON-NLS

      MemorySegment pictures = Av.text(a, "vide"); // NON-NLS
      if (!writer.accepts(settings, pictures)) {
        throw new IOException("the encoder refuses these pictures"); // NON-NLS
      }
      input =
          Av.object(
              Av.ID_PP,
              Av.object(Av.ID, Av.type("AVAssetWriterInput"), "alloc"), // NON-NLS
              "initWithMediaType:outputSettings:", // NON-NLS
              pictures,
              settings);
      if (MemorySegment.NULL.equals(input)) {
        throw new IOException("no input for the pictures"); // NON-NLS
      }
      // The pictures come as fast as they are made, and the writer may make them wait
      Av.send(Av.VOID_Z, input, "setExpectsMediaDataInRealTime:", false); // NON-NLS
      Av.send(Av.VOID_I, input, "setMediaTimeScale:", TIME_SCALE); // NON-NLS
      adaptor =
          Av.object(
              Av.ID_PP,
              Av.object(Av.ID, Av.type("AVAssetWriterInputPixelBufferAdaptor"), "alloc"), // NON-NLS
              "initWithAssetWriterInput:sourcePixelBufferAttributes:", // NON-NLS
              input,
              MemorySegment.NULL);
      if (MemorySegment.NULL.equals(adaptor) || !writer.add(input)) {
        throw new IOException("the writer refuses the pictures"); // NON-NLS
      }
      writer.start(a, 0);
      LOGGER.debug(
          "Video encoder: {}x{} at {} fps, {} bits a second", width, height, rate, bitRate);
    } catch (IOException e) {
      abort();
      throw e;
    } catch (Throwable e) {
      abort();
      throw new IOException(e.toString(), e);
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

  /** A time in nanoseconds as a time of the file, in its unit. */
  private static MemorySegment fileTime(Arena a, long nanos) {
    MemorySegment time = a.allocate(Av.CMTIME);
    time.set(Av.J, 0, Math.round(nanos * (TIME_SCALE / 1e9)));
    time.set(Av.I, 8, TIME_SCALE);
    time.set(Av.I, 12, Av.CMTIME_VALID);
    return time;
  }

  @Override
  public synchronized void write(byte[] bgr, long duration) throws IOException {
    if (done) {
      throw new IOException("closed"); // NON-NLS
    }
    if (bgr.length < width * height * 3) {
      throw new IOException("picture too small"); // NON-NLS
    }
    VideoEncoder.toPlanes(bgr, width, height, planes);
    MemorySegment picture = MemorySegment.NULL;
    MemorySegment pool = MemorySegment.NULL;
    try (Arena a = Arena.ofConfined()) {
      pool = (MemorySegment) Av.poolPush.invoke();
      MemorySegment pointer = a.allocate(P);
      int status =
          (int)
              Av.pixelCreate.invoke(
                  MemorySegment.NULL,
                  (long) width,
                  (long) height,
                  Av.PIXEL_FORMAT_NV12,
                  MemorySegment.NULL,
                  pointer);
      picture = pointer.get(P, 0);
      if (status != 0 || MemorySegment.NULL.equals(picture)) {
        throw new IOException("CVPixelBufferCreate " + status); // NON-NLS
      }
      if ((int) Av.pixelLock.invoke(picture, 0L) != 0) {
        throw new IOException("the picture cannot be written"); // NON-NLS
      }
      try {
        fill(picture, 0, 0, height);
        fill(picture, 1, width * height, height / 2);
      } finally {
        Av.pixelUnlock.invoke(picture, 0L);
      }
      // What the levels mean, so that nothing converts them on the way to the encoder
      tag(picture, "kCVImageBufferYCbCrMatrixKey", "kCVImageBufferYCbCrMatrix_ITU_R_709_2");
      tag(picture, "kCVImageBufferColorPrimariesKey", "kCVImageBufferColorPrimaries_ITU_R_709_2");
      tag(
          picture,
          "kCVImageBufferTransferFunctionKey", // NON-NLS
          "kCVImageBufferTransferFunction_ITU_R_709_2"); // NON-NLS
      writer.awaitReady(input);
      if (!(boolean)
          Av.send(
              Av.BOOL_P_TIME,
              adaptor,
              "appendPixelBuffer:withPresentationTime:", // NON-NLS
              picture,
              fileTime(a, time))) {
        throw new IOException(writer.failure("the picture was refused")); // NON-NLS
      }
      time += Math.max(1, duration);
    } catch (IOException e) {
      throw e;
    } catch (Throwable e) {
      throw new IOException(e.toString(), e);
    } finally {
      if (!MemorySegment.NULL.equals(picture)) {
        try {
          Av.cfRelease.invoke(picture);
        } catch (Throwable e) {
          // Nothing more can be done with it
        }
      }
      pop(pool);
    }
  }

  /** Copies the rows of a plane, which the system may have made longer than the picture. */
  private void fill(MemorySegment picture, long plane, int from, int rows) throws Throwable {
    MemorySegment first = (MemorySegment) Av.pixelPlaneAddress.invoke(picture, plane);
    long pitch = (long) Av.pixelPlaneBytesPerRow.invoke(picture, plane);
    if (MemorySegment.NULL.equals(first) || pitch < width) {
      throw new IOException("no plane " + plane); // NON-NLS
    }
    MemorySegment bytes = first.reinterpret(pitch * rows);
    for (int row = 0; row < rows; row++) {
      MemorySegment.copy(
          planes, from + row * width, bytes, ValueLayout.JAVA_BYTE, row * pitch, width);
    }
  }

  private static void tag(MemorySegment picture, String key, String value) throws Throwable {
    Av.bufferSetAttachment.invoke(
        picture, Av.value(key), Av.value(value), Av.ATTACHMENT_PROPAGATES);
  }

  @Override
  public synchronized void close() throws IOException {
    if (done) {
      return;
    }
    done = true;
    String failure = time == 0 ? "no picture" : null; // NON-NLS
    MemorySegment pool = MemorySegment.NULL;
    if (failure == null) {
      try (Arena a = Arena.ofConfined()) {
        pool = (MemorySegment) Av.poolPush.invoke();
        Av.send(Av.VOID, input, "markAsFinished"); // NON-NLS
        // The index is written when the file ends, after the last picture was shown its time
        writer.finish(a, time);
      } catch (Throwable e) {
        failure = e instanceof IOException ? e.getMessage() : e.toString();
      } finally {
        pop(pool);
      }
    }
    release();
    if (failure != null) {
      Files.deleteIfExists(part);
      throw new IOException(failure);
    }
    Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
  }

  @Override
  public synchronized void abort() {
    done = true;
    release();
    try {
      Files.deleteIfExists(part);
    } catch (IOException e) {
      LOGGER.debug("Deleting {}", part, e); // NON-NLS
    }
  }

  /**
   * Releases the writer and what feeds it. The writer keeps a file of its own beside the one it
   * writes, which goes when nothing holds the writer any more.
   */
  private void release() {
    Av.pooled(
        () -> {
          Av.release(adaptor);
          Av.release(input);
          if (writer != null) {
            writer.close();
            writer = null;
          }
        });
    adaptor = MemorySegment.NULL;
    input = MemorySegment.NULL;
  }
}
