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
import static org.weasis.dicom.video.player.windows.Mf.P;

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
 * Encodes pictures to an MP4 file with the sink writer of Media Foundation and the H.264 encoder of
 * Windows: High Profile, 4:2:0, in the limited range and with the BT.709 matrix that the DICOM
 * video objects declare, the index first.
 *
 * <p>The pictures are converted to 4:2:0 here, so that the levels do not depend on the converter
 * Windows would choose. The file is written beside its place under another name and takes its name
 * when it is finished: an MP4 file that was not finished cannot be read.
 */
public final class MfVideoEncoder implements VideoEncoder {
  private static final Logger LOGGER = LoggerFactory.getLogger(MfVideoEncoder.class);

  /** Media Foundation counts the time in units of 100 nanoseconds. */
  private static final long HNS = 100;

  /** Hundredths of a bit for each pixel of each picture, for the three qualities. */
  private static final int[] BITS = {5, 10, 20};

  // eAVEncH264VProfile_High, MFVideoInterlace_Progressive, MFVideoTransferMatrix_BT709,
  // MFNominalRange_16_235, MFVideoPrimaries_BT709, MFVideoTransFunc_709
  private static final int PROFILE_HIGH = 100;
  private static final int PROGRESSIVE = 2;
  private static final int MATRIX_BT709 = 1;
  private static final int RANGE_16_235 = 2;
  private static final int PRIMARIES_BT709 = 2;
  private static final int TRANSFER_709 = 5;

  private final Path target;
  private final Path part;
  private final int width;
  private final int height;
  private final byte[] planes;
  private MemorySegment writer = MemorySegment.NULL;
  private int stream;
  private long time;
  private boolean done;

  /** The H.264 encoder of Windows, or null when this computer has none. */
  public static String encoderName() {
    return Mf.isAvailable() ? Mf.encoder() : null;
  }

  /**
   * @param width of the pictures, even
   * @param height of the pictures, even
   * @param rateNum pictures in {@code rateDen} seconds
   */
  public MfVideoEncoder(Path file, int width, int height, int rateNum, int rateDen, Quality quality)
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
    // The writer chooses the container by the extension of the file
    this.part =
        target.resolveSibling(
            "." + target.getFileName() + "." + Long.toHexString(System.nanoTime()) + ".part.mp4");
    int rateDivisor = Math.max(1, rateDen);
    double rate = rateNum / (double) rateDivisor;
    long bitRate =
        Math.clamp(
            (long) (width * (double) height * rate * BITS[quality.ordinal()] / 100),
            200_000,
            80_000_000);
    // A key picture every two seconds: a player goes to any place fast enough
    int keyEvery = (int) Math.clamp(Math.round(rate * 2), 1, 300);
    long size = (long) width << 32 | height;
    long frameRate = (long) rateNum << 32 | rateDivisor;
    try (Arena a = Arena.ofConfined()) {
      MemorySegment pointer = a.allocate(P);
      check(
          (int)
              Mf.createSinkWriterFromUrl.invoke(
                  Mf.wide(a, part.toString()), MemorySegment.NULL, MemorySegment.NULL, pointer),
          "MFCreateSinkWriterFromURL"); // NON-NLS
      writer = Mf.out(pointer);

      MemorySegment coded = videoType(a, Mf.VIDEOFORMAT_H264, size, frameRate);
      try {
        Mf.call(coded, Mf.SET_UINT32, Mf.D_PPI, Mf.MT_AVG_BITRATE, (int) bitRate);
        Mf.call(coded, Mf.SET_UINT32, Mf.D_PPI, Mf.MT_MPEG2_PROFILE, PROFILE_HIGH);
        MemorySegment index = a.allocate(I);
        check(Mf.call(writer, Mf.WRITER_ADD_STREAM, Mf.D_PPP, coded, index), "AddStream");
        stream = index.get(I, 0);
      } finally {
        Mf.release(coded);
      }

      MemorySegment raw = videoType(a, Mf.VIDEOFORMAT_NV12, size, frameRate);
      MemorySegment settings = MemorySegment.NULL;
      try {
        Mf.call(raw, Mf.SET_UINT32, Mf.D_PPI, Mf.MT_DEFAULT_STRIDE, width);
        if ((int) Mf.createAttributes.invoke(pointer, 1) >= 0) {
          settings = Mf.out(pointer);
          Mf.call(settings, Mf.SET_UINT32, Mf.D_PPI, Mf.ENCODER_GOP_SIZE, keyEvery);
        }
        check(
            Mf.call(writer, Mf.WRITER_SET_INPUT_TYPE, Mf.D_PIPP, stream, raw, settings),
            "SetInputMediaType"); // NON-NLS
      } finally {
        Mf.release(settings);
        Mf.release(raw);
      }
      check(Mf.call(writer, Mf.WRITER_BEGIN, Mf.D_P), "BeginWriting"); // NON-NLS
      LOGGER.debug(
          "Video encoder: {}x{} at {} fps, {} bits a second", width, height, rate, bitRate);
    } catch (IOException e) {
      abort();
      throw e;
    } catch (Throwable e) {
      abort();
      throw new IOException(e.toString(), e);
    }
  }

  private static void check(int hr, String what) throws IOException {
    if (hr < 0) {
      throw new IOException(what + " " + Mf.hex(hr));
    }
  }

  /** A type of progressive pictures with square pixels, BT.709 in the limited range. */
  private static MemorySegment videoType(Arena a, MemorySegment subtype, long size, long frameRate)
      throws Throwable {
    MemorySegment pointer = a.allocate(P);
    check((int) Mf.createMediaType.invoke(pointer), "MFCreateMediaType"); // NON-NLS
    MemorySegment type = Mf.out(pointer);
    Mf.call(type, Mf.SET_GUID, Mf.D_PPP, Mf.MT_MAJOR_TYPE, Mf.MEDIATYPE_VIDEO);
    Mf.call(type, Mf.SET_GUID, Mf.D_PPP, Mf.MT_SUBTYPE, subtype);
    Mf.call(type, Mf.SET_UINT64, Mf.D_PPJ, Mf.MT_FRAME_SIZE, size);
    Mf.call(type, Mf.SET_UINT64, Mf.D_PPJ, Mf.MT_FRAME_RATE, frameRate);
    Mf.call(type, Mf.SET_UINT64, Mf.D_PPJ, Mf.MT_PIXEL_ASPECT_RATIO, 1L << 32 | 1);
    Mf.call(type, Mf.SET_UINT32, Mf.D_PPI, Mf.MT_INTERLACE_MODE, PROGRESSIVE);
    Mf.call(type, Mf.SET_UINT32, Mf.D_PPI, Mf.MT_YUV_MATRIX, MATRIX_BT709);
    Mf.call(type, Mf.SET_UINT32, Mf.D_PPI, Mf.MT_VIDEO_NOMINAL_RANGE, RANGE_16_235);
    Mf.call(type, Mf.SET_UINT32, Mf.D_PPI, Mf.MT_VIDEO_PRIMARIES, PRIMARIES_BT709);
    Mf.call(type, Mf.SET_UINT32, Mf.D_PPI, Mf.MT_TRANSFER_FUNCTION, TRANSFER_709);
    return type;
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
    long length = Math.max(1, duration);
    MemorySegment buffer = MemorySegment.NULL;
    MemorySegment sample = MemorySegment.NULL;
    try (Arena a = Arena.ofConfined()) {
      MemorySegment pointer = a.allocate(P);
      check(
          (int) Mf.createMemoryBuffer.invoke(planes.length, pointer),
          "MFCreateMemoryBuffer"); // NON-NLS
      buffer = Mf.out(pointer);
      check(
          Mf.call(
              buffer, Mf.BUFFER_LOCK, Mf.D_PPPP, pointer, MemorySegment.NULL, MemorySegment.NULL),
          "Lock"); // NON-NLS
      MemorySegment.copy(
          planes,
          0,
          Mf.out(pointer).reinterpret(planes.length),
          ValueLayout.JAVA_BYTE,
          0,
          planes.length);
      Mf.call(buffer, Mf.BUFFER_UNLOCK, Mf.D_P);
      Mf.call(buffer, Mf.BUFFER_SET_LENGTH, Mf.D_PI, planes.length);
      check((int) Mf.createSample.invoke(pointer), "MFCreateSample"); // NON-NLS
      sample = Mf.out(pointer);
      Mf.call(sample, Mf.SAMPLE_ADD_BUFFER, Mf.D_PP, buffer);
      Mf.call(sample, Mf.SAMPLE_SET_TIME, Mf.D_PJ, time / HNS);
      Mf.call(sample, Mf.SAMPLE_SET_DURATION, Mf.D_PJ, Math.max(1, length / HNS));
      // The writer waits here while the encoder is behind
      check(
          Mf.call(writer, Mf.WRITER_WRITE_SAMPLE, Mf.D_PIP, stream, sample),
          "WriteSample"); // NON-NLS
      time += length;
    } catch (IOException e) {
      throw e;
    } catch (Throwable e) {
      throw new IOException(e.toString(), e);
    } finally {
      Mf.release(sample);
      Mf.release(buffer);
    }
  }

  @Override
  public synchronized void close() throws IOException {
    if (done) {
      return;
    }
    done = true;
    String failure = null;
    try {
      // The index is written when the stream ends
      int hr = time == 0 ? 0 : Mf.call(writer, Mf.WRITER_FINALIZE, Mf.D_P);
      if (hr < 0) {
        failure = "Finalize " + Mf.hex(hr); // NON-NLS
      }
    } catch (Throwable e) {
      failure = e.toString();
    }
    release();
    if (failure != null || time == 0) {
      Files.deleteIfExists(part);
      throw new IOException(failure == null ? "no picture" : failure); // NON-NLS
    }
    try {
      Mp4Index.moveFirst(part);
    } catch (IOException e) {
      // The file is complete, with its index last
      LOGGER.debug("Putting the index of {} first", part, e); // NON-NLS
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

  private void release() {
    Mf.release(writer);
    writer = MemorySegment.NULL;
  }
}
