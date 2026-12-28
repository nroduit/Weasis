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
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.gui.util.AppProperties;
import org.weasis.dicom.video.player.PacedVideoStream;
import org.weasis.dicom.video.player.PcmFollower;
import org.weasis.dicom.video.player.TransportStream;
import org.weasis.dicom.video.player.VideoUnavailableException;

/**
 * A video decoded by Media Foundation, through a source reader: the reader gives the frames one
 * after the other, as fast as it is asked, converted to RGB by the video processor of Windows. The
 * time is kept by {@link PacedVideoStream}.
 *
 * <p>The frames are those of the video, one for one: the video processor is told neither to convert
 * the frame rate nor to stretch pixels that are not square. A bare stream is read through {@link
 * TransportStream}; its frames carry no time and the stream cannot be moved in.
 *
 * <p>The sound track is decoded by {@link MfAudio} and played by a {@link PcmFollower}, which
 * follows the clock of the picture.
 */
public final class MfVideoStream extends PacedVideoStream {
  private static final Logger LOGGER = LoggerFactory.getLogger(MfVideoStream.class);

  /** Media Foundation counts the time in units of 100 nanoseconds. */
  private static final long HNS = 100;

  /** The file, or the address of a video left on its server, as Media Foundation takes it. */
  private final String location;

  /** The container written for a bare stream, deleted with this stream. */
  private final Path temporary;

  private MemorySegment reader = MemorySegment.NULL;

  /** Size of the pictures in memory, and the part of them that is shown. */
  private int codedWidth;

  private int codedHeight;
  private int left;
  private int top;
  private int width;
  private int height;
  private int bytesPerPixel;

  /** Bytes from a row to the next as the type tells them: negative for rows stored bottom up. */
  private int stride;

  private double pixelAspectRatio = 1.0;
  private double frameRate;
  private long duration = -1;
  private boolean seekable;

  /** Frames read since the stream was opened, to count the time of a stream that has none. */
  private long framesRead;

  /** Timestamp of the first frame of the file, in the unit of Media Foundation. */
  private long origin;

  /** The sound track, or null when the video has none that can be played. */
  private PcmFollower audio;

  private boolean muted;

  /** What a read gave beside the sample. */
  private long readTime;

  public MfVideoStream(Path file) throws VideoUnavailableException {
    this(file, true);
  }

  /**
   * Opens an MP4 video at an address, which Media Foundation reads by range requests. A bare stream
   * cannot be played that way: it has no container. Neither can a program or transport stream: its
   * duration is told from its first bytes, and a seek goes no further.
   */
  public MfVideoStream(URI address) throws VideoUnavailableException {
    this(address.toASCIIString(), null, true);
  }

  private MfVideoStream(Path file, boolean sound) throws VideoUnavailableException {
    Path container = contained(file);
    this((container == null ? file : container).toAbsolutePath().toString(), container, sound);
  }

  /**
   * Media Foundation reads a video only from a container: a stream without one (the bare sequence
   * of an encoder, which a DICOM object may hold) is first put into a transport stream.
   *
   * @return the file written, or null for a video that has its container
   */
  private static Path contained(Path file) throws VideoUnavailableException {
    TransportStream.Coding coding = TransportStream.coding(file);
    if (coding == null) {
      return null;
    }
    Path container = null;
    try {
      container = Files.createTempFile(AppProperties.FILE_CACHE_DIR, "video_", ".ts"); // NON-NLS
      int pictures = TransportStream.wrap(file, container, coding);
      LOGGER.debug("Bare {} stream of {} pictures put in {}", coding, pictures, container);
      return container;
    } catch (IOException e) {
      delete(container);
      throw new VideoUnavailableException(e.toString(), e);
    }
  }

  private static void delete(Path file) {
    if (file != null) {
      try {
        Files.deleteIfExists(file);
      } catch (IOException e) {
        LOGGER.debug("Deleting {}", file, e); // NON-NLS
      }
    }
  }

  /**
   * @param location the file or the address of the video
   * @param temporary the file to delete with the stream, or null
   * @param sound false to leave the sound track alone, when the frames are only read
   */
  private MfVideoStream(String location, Path temporary, boolean sound)
      throws VideoUnavailableException {
    this.location = location;
    this.temporary = temporary;
    try (Arena a = Arena.ofConfined()) {
      openReader(a);
      readFormat(a);
      readSource(a);

      MemorySegment first = read(a);
      if (MemorySegment.NULL.equals(first)) {
        String reason = failure();
        throw new VideoUnavailableException(reason == null ? "no frame" : reason); // NON-NLS
      }
      timed = duration > 0 && readTime >= 0;
      origin = timed ? readTime : 0;
      begin(new Frame(first, 0, sampleDuration(a, first)));
      if (sound && timed) {
        try {
          audio = new PcmFollower(new MfAudio(location, origin), this::soundTime);
          audio.setMuted(muted);
        } catch (Exception e) {
          // A video without a sound track, or one that this computer cannot decode or play
          LOGGER.debug("No sound for {}: {}", location, e.toString()); // NON-NLS
        }
      }
    } catch (VideoUnavailableException e) {
      close();
      throw e;
    } catch (Throwable e) {
      close();
      throw new VideoUnavailableException(e.toString(), e);
    }
    LOGGER.debug(
        "Video {}: {}x{} at {} fps, {} bytes a pixel, seekable {}", // NON-NLS
        location,
        width,
        height,
        frameRate,
        bytesPerPixel,
        seekable);
  }

  /** Makes the reader of the file, on its first frame, giving RGB pictures. */
  private void openReader(Arena a) throws Throwable {
    // The video processor of Windows 8 and later converts what the decoder gives to any RGB layout
    // and deinterlaces; the older one is the fallback. Windows refuses a reader asked for both.
    VideoUnavailableException refused = null;
    for (MemorySegment processing :
        new MemorySegment[] {
          Mf.READER_ENABLE_ADVANCED_VIDEO_PROCESSING, Mf.READER_ENABLE_VIDEO_PROCESSING
        }) {
      try {
        openReader(a, processing);
        return;
      } catch (VideoUnavailableException e) {
        Mf.release(reader);
        reader = MemorySegment.NULL;
        refused = refused == null ? e : refused;
      }
    }
    throw refused;
  }

  private void openReader(Arena a, MemorySegment processing) throws Throwable {
    MemorySegment pointer = a.allocate(P);
    check((int) Mf.createAttributes.invoke(pointer, 1), "MFCreateAttributes"); // NON-NLS
    MemorySegment attributes = Mf.out(pointer);
    try {
      Mf.call(attributes, Mf.SET_UINT32, Mf.D_PPI, processing, 1);
      check(
          (int) Mf.createSourceReaderFromUrl.invoke(Mf.wide(a, location), attributes, pointer),
          "MFCreateSourceReaderFromURL"); // NON-NLS
      reader = Mf.out(pointer);
    } finally {
      Mf.release(attributes);
    }
    // The picture alone: the other streams are not decoded
    Mf.call(reader, Mf.READER_SET_SELECTION, Mf.D_PII, Mf.ALL_STREAMS, 0);
    check(
        Mf.call(reader, Mf.READER_SET_SELECTION, Mf.D_PII, Mf.FIRST_VIDEO_STREAM, 1),
        "no video stream"); // NON-NLS
    // Three bytes a pixel is the layout of the image the frames go to; the older video
    // processor only gives four
    if (!setOutput(a, Mf.VIDEOFORMAT_RGB24, 3) && !setOutput(a, Mf.VIDEOFORMAT_RGB32, 4)) {
      throw new VideoUnavailableException("no decoder"); // NON-NLS
    }
    keepEveryFrame(a);
  }

  private static void check(int hr, String what) throws VideoUnavailableException {
    if (hr < 0) {
      throw new VideoUnavailableException(what + " " + Mf.hex(hr));
    }
  }

  private boolean setOutput(Arena a, MemorySegment subtype, int bytes) throws Throwable {
    return setOutput(a, subtype, bytes, true) || setOutput(a, subtype, bytes, false);
  }

  /**
   * @param coded true to ask for the pictures in the size they are coded in
   */
  private boolean setOutput(Arena a, MemorySegment subtype, int bytes, boolean coded)
      throws Throwable {
    MemorySegment pointer = a.allocate(P);
    if ((int) Mf.createMediaType.invoke(pointer) < 0) {
      return false;
    }
    MemorySegment type = Mf.out(pointer);
    try {
      Mf.call(type, Mf.SET_GUID, Mf.D_PPP, Mf.MT_MAJOR_TYPE, Mf.MEDIATYPE_VIDEO);
      Mf.call(type, Mf.SET_GUID, Mf.D_PPP, Mf.MT_SUBTYPE, subtype);
      if (coded && !copyCodedSize(a, type)) {
        return false;
      }
      int hr =
          Mf.call(
              reader,
              Mf.READER_SET_CURRENT_TYPE,
              Mf.D_PIPP,
              Mf.FIRST_VIDEO_STREAM,
              MemorySegment.NULL,
              type);
      if (hr < 0) {
        LOGGER.debug("Output of {} bytes a pixel refused: {}", bytes, Mf.hex(hr)); // NON-NLS
        return false;
      }
      bytesPerPixel = bytes;
      return true;
    } finally {
      Mf.release(type);
    }
  }

  /**
   * Gives a type the size and the pixel shape of the coded pictures. Left to itself, the video
   * processor stretches pixels that are not square into square ones: the pictures are kept as they
   * are coded, and the view applies {@link #pixelAspectRatio()}.
   *
   * @return false when the stream does not tell its size
   */
  private boolean copyCodedSize(Arena a, MemorySegment type) throws Throwable {
    MemorySegment pointer = a.allocate(P);
    if (Mf.call(reader, Mf.READER_GET_NATIVE_TYPE, Mf.D_PIIP, Mf.FIRST_VIDEO_STREAM, 0, pointer)
        < 0) {
      return false;
    }
    MemorySegment coded = Mf.out(pointer);
    try {
      MemorySegment value = a.allocate(J);
      if (Mf.call(coded, Mf.GET_UINT64, Mf.D_PPP, Mf.MT_FRAME_SIZE, value) < 0) {
        return false;
      }
      Mf.call(type, Mf.SET_UINT64, Mf.D_PPJ, Mf.MT_FRAME_SIZE, value.get(J, 0));
      if (Mf.call(coded, Mf.GET_UINT64, Mf.D_PPP, Mf.MT_PIXEL_ASPECT_RATIO, value) >= 0) {
        Mf.call(type, Mf.SET_UINT64, Mf.D_PPJ, Mf.MT_PIXEL_ASPECT_RATIO, value.get(J, 0));
      }
      return true;
    } finally {
      Mf.release(coded);
    }
  }

  /**
   * Tells the video processor not to convert the frame rate. Left to itself it repeats or drops
   * frames whose times do not follow the rate the stream declares: every coded frame is to be shown
   * once, at its own time.
   */
  private void keepEveryFrame(Arena a) throws Throwable {
    MemorySegment pointer = a.allocate(P);
    if (Mf.call(reader, Mf.QUERY_INTERFACE, Mf.D_PPP, Mf.IID_SOURCE_READER_EX, pointer) < 0) {
      return;
    }
    MemorySegment extended = Mf.out(pointer);
    try {
      MemorySegment category = a.allocate(Mf.GUID_BYTES, 4);
      // The decoder then the video processor: the setting means nothing to the first
      for (int index = 0; index < 8; index++) {
        if (Mf.call(
                extended,
                Mf.READER_GET_TRANSFORM,
                Mf.D_PIIPP,
                Mf.FIRST_VIDEO_STREAM,
                index,
                category,
                pointer)
            < 0) {
          break;
        }
        MemorySegment transform = Mf.out(pointer);
        try {
          if (Mf.call(transform, Mf.TRANSFORM_GET_ATTRIBUTES, Mf.D_PP, pointer) >= 0) {
            MemorySegment attributes = Mf.out(pointer);
            Mf.call(attributes, Mf.SET_UINT32, Mf.D_PPI, Mf.XVP_DISABLE_FRC, 1);
            Mf.release(attributes);
          }
        } finally {
          Mf.release(transform);
        }
      }
    } finally {
      Mf.release(extended);
    }
  }

  /** Reads the size, the rate and the row layout of the pictures the reader gives. */
  private void readFormat(Arena a) throws Throwable {
    MemorySegment pointer = a.allocate(P);
    check(
        Mf.call(reader, Mf.READER_GET_CURRENT_TYPE, Mf.D_PIP, Mf.FIRST_VIDEO_STREAM, pointer),
        "GetCurrentMediaType"); // NON-NLS
    MemorySegment type = Mf.out(pointer);
    try {
      MemorySegment value = a.allocate(J);
      check(Mf.call(type, Mf.GET_UINT64, Mf.D_PPP, Mf.MT_FRAME_SIZE, value), "frame size");
      codedWidth = (int) (value.get(J, 0) >>> 32);
      codedHeight = (int) value.get(J, 0);
      left = 0;
      top = 0;
      width = codedWidth;
      height = codedHeight;
      // MFVideoArea: two offsets of four bytes (a fraction then a whole number, two bytes each)
      // and a size; a coded picture is often larger than the one to show (1088 rows for 1080)
      MemorySegment area = a.allocate(16);
      if (Mf.call(
              type,
              Mf.GET_BLOB,
              Mf.D_PPPIP,
              Mf.MT_MINIMUM_DISPLAY_APERTURE,
              area,
              16,
              MemorySegment.NULL)
          >= 0) {
        int x = area.get(ValueLayout.JAVA_SHORT, 2);
        int y = area.get(ValueLayout.JAVA_SHORT, 6);
        int w = area.get(I, 8);
        int h = area.get(I, 12);
        if (x >= 0 && y >= 0 && w > 0 && h > 0 && x + w <= codedWidth && y + h <= codedHeight) {
          left = x;
          top = y;
          width = w;
          height = h;
        }
      }
      if (Mf.call(type, Mf.GET_UINT64, Mf.D_PPP, Mf.MT_FRAME_RATE, value) >= 0) {
        long denominator = value.get(J, 0) & 0xFFFFFFFFL;
        frameRate = denominator == 0 ? 0 : (double) (value.get(J, 0) >>> 32) / denominator;
      }
      if (Mf.call(type, Mf.GET_UINT64, Mf.D_PPP, Mf.MT_PIXEL_ASPECT_RATIO, value) >= 0) {
        long denominator = value.get(J, 0) & 0xFFFFFFFFL;
        long numerator = value.get(J, 0) >>> 32;
        pixelAspectRatio =
            denominator == 0 || numerator == 0 ? 1.0 : (double) numerator / denominator;
      }
      MemorySegment number = a.allocate(I);
      // Rows padded to four bytes, top row first, when the type does not tell
      stride = (codedWidth * bytesPerPixel + 3) & ~3;
      if (Mf.call(type, Mf.GET_UINT32, Mf.D_PPP, Mf.MT_DEFAULT_STRIDE, number) >= 0
          && Math.abs(number.get(I, 0)) >= codedWidth * bytesPerPixel) {
        stride = number.get(I, 0);
      }
    } finally {
      Mf.release(type);
    }
    if (width <= 0 || height <= 0) {
      throw new VideoUnavailableException("no picture size"); // NON-NLS
    }
  }

  /** Reads what the file tells of the whole video: its duration and whether it can be moved in. */
  private void readSource(Arena a) throws Throwable {
    if (temporary != null) {
      // The times of the container written for a bare stream are not those of the video
      return;
    }
    MemorySegment variant = a.allocate(Mf.PROPVARIANT_BYTES, 8);
    if (Mf.call(
            reader, Mf.READER_GET_ATTRIBUTE, Mf.D_PIPP, Mf.MEDIA_SOURCE, Mf.PD_DURATION, variant)
        >= 0) {
      long length = variant.get(J, 8);
      duration = length > 0 ? length * HNS : -1;
    }
    variant.fill((byte) 0);
    if (Mf.call(
            reader,
            Mf.READER_GET_ATTRIBUTE,
            Mf.D_PIPP,
            Mf.MEDIA_SOURCE,
            Mf.READER_SOURCE_CHARACTERISTICS,
            variant)
        >= 0) {
      seekable = duration > 0 && (variant.get(I, 8) & Mf.SOURCE_CAN_SEEK) != 0;
    }
  }

  /**
   * Decodes the next frame.
   *
   * @return the sample, its time being in {@link #readTime}; the null pointer at the end of the
   *     video or after an error, which {@link #error} then tells
   */
  private MemorySegment read(Arena a) throws Throwable {
    MemorySegment flags = a.allocate(I);
    MemorySegment time = a.allocate(J);
    MemorySegment pointer = a.allocate(P);
    while (true) {
      pointer.set(P, 0, MemorySegment.NULL);
      int hr =
          Mf.call(
              reader,
              Mf.READER_READ_SAMPLE,
              Mf.D_PIIPPPP,
              Mf.FIRST_VIDEO_STREAM,
              0,
              MemorySegment.NULL,
              flags,
              time,
              pointer);
      int state = flags.get(I, 0);
      if (hr < 0 || (state & Mf.READERF_ERROR) != 0) {
        fail("ReadSample " + Mf.hex(hr)); // NON-NLS
        Mf.release(Mf.out(pointer));
        return MemorySegment.NULL;
      }
      if ((state & Mf.READERF_CURRENTMEDIATYPECHANGED) != 0) {
        int shownWidth = width;
        int shownHeight = height;
        readFormat(a);
        if (width != shownWidth || height != shownHeight) {
          // The images the frames are copied to have the size told when the video was opened
          fail("the size of the pictures changes in the video"); // NON-NLS
          Mf.release(Mf.out(pointer));
          return MemorySegment.NULL;
        }
      }
      MemorySegment sample = Mf.out(pointer);
      if (!MemorySegment.NULL.equals(sample)) {
        // Without times the frames are counted: the player paces them
        readTime =
            timed ? time.get(J, 0) : (long) (framesRead * (frameRate > 0 ? 1e7 / frameRate : 0));
        framesRead++;
        return sample;
      }
      if ((state & Mf.READERF_ENDOFSTREAM) != 0) {
        return MemorySegment.NULL;
      }
      // A gap in the stream: the reader tells it without a frame
    }
  }

  private long sampleDuration(Arena a, MemorySegment sample) throws Throwable {
    long nominal = frameRate > 0 ? (long) (1e9 / frameRate) : 0;
    if (!timed && nominal > 0) {
      return nominal;
    }
    MemorySegment value = a.allocate(J);
    if (Mf.call(sample, Mf.SAMPLE_GET_DURATION, Mf.D_PP, value) >= 0 && value.get(J, 0) > 0) {
      return value.get(J, 0) * HNS;
    }
    return nominal;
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
  public boolean hasSound() {
    return audio != null;
  }

  @Override
  public void setMuted(boolean mute) {
    muted = mute;
    if (audio != null) {
      audio.setMuted(mute);
    }
  }

  @Override
  public void setVolume(double volume) {
    if (audio != null) {
      audio.setVolume(volume);
    }
  }

  @Override
  protected Frame decodeNext() throws Throwable {
    try (Arena a = Arena.ofConfined()) {
      MemorySegment sample = read(a);
      return MemorySegment.NULL.equals(sample)
          ? null
          : new Frame(sample, (readTime - origin) * HNS, sampleDuration(a, sample));
    }
  }

  @Override
  protected void free(MemorySegment handle) {
    Mf.release(handle);
  }

  /** Moves the reader to the key frame of a time. */
  @Override
  protected boolean moveTo(long nanos) throws Throwable {
    try (Arena a = Arena.ofConfined()) {
      MemorySegment variant = a.allocate(Mf.PROPVARIANT_BYTES, 8);
      variant.set(ValueLayout.JAVA_SHORT, 0, Mf.VT_I8);
      variant.set(J, 8, nanos / HNS + origin);
      int hr = Mf.call(reader, Mf.READER_SET_POSITION, Mf.D_PPP, Mf.GUID_NULL, variant);
      if (hr < 0) {
        LOGGER.debug("Seek refused: {}", Mf.hex(hr)); // NON-NLS
        return false;
      }
      return true;
    }
  }

  @Override
  protected void restart() throws Throwable {
    try (Arena a = Arena.ofConfined()) {
      Mf.release(reader);
      reader = MemorySegment.NULL;
      framesRead = 0;
      openReader(a);
    }
  }

  @Override
  protected void closeSource() {
    if (audio != null) {
      audio.close();
    }
    Mf.release(reader);
    reader = MemorySegment.NULL;
    delete(temporary);
  }

  /** Copies the shown part of a picture as rows of blue, green, red bytes without padding. */
  @Override
  protected void copy(MemorySegment sample, MemorySegment pixels) throws Throwable {
    try (Arena a = Arena.ofConfined()) {
      copy(a, sample, pixels);
    }
  }

  private void copy(Arena a, MemorySegment sample, MemorySegment pixels) throws Throwable {
    MemorySegment pointer = a.allocate(P);
    if (Mf.call(sample, Mf.SAMPLE_TO_CONTIGUOUS, Mf.D_PP, pointer) < 0) {
      return;
    }
    MemorySegment buffer = Mf.out(pointer);
    try {
      MemorySegment data = a.allocate(P);
      MemorySegment number = a.allocate(I);
      long rowBytes = (long) codedWidth * bytesPerPixel;
      // The picture interface tells where the top row is and the bytes from a row to the next
      if (Mf.call(buffer, Mf.QUERY_INTERFACE, Mf.D_PPP, Mf.IID_2D_BUFFER, pointer) >= 0) {
        MemorySegment picture = Mf.out(pointer);
        try {
          if (Mf.call(picture, Mf.BUFFER2D_LOCK, Mf.D_PPP, data, number) >= 0) {
            try {
              copyRows(Mf.out(data), number.get(I, 0), rowBytes, pixels);
            } finally {
              Mf.call(picture, Mf.BUFFER2D_UNLOCK, Mf.D_P);
            }
            return;
          }
        } finally {
          Mf.release(picture);
        }
      }
      if (Mf.call(buffer, Mf.BUFFER_LOCK, Mf.D_PPPP, data, MemorySegment.NULL, number) >= 0) {
        try {
          long rows = Math.abs((long) stride) * codedHeight;
          if (number.get(I, 0) >= rows - Math.abs(stride) + rowBytes) {
            MemorySegment first = Mf.out(data);
            if (stride < 0) {
              first = MemorySegment.ofAddress(first.address() + rows + stride);
            }
            copyRows(first, stride, rowBytes, pixels);
          }
        } finally {
          Mf.call(buffer, Mf.BUFFER_UNLOCK, Mf.D_P);
        }
      }
    } finally {
      Mf.release(buffer);
    }
  }

  private void copyRows(MemorySegment first, int pitch, long rowBytes, MemorySegment pixels) {
    copyRows(first, pitch, bytesPerPixel, codedWidth, left, top, width, height, pixels);
  }

  /**
   * The time of every frame of a video, read by decoding it once.
   *
   * @return null when the scan was cancelled or failed, or when the frames carry no time
   */
  public static long[] scan(Path file, java.util.function.BooleanSupplier cancelled) {
    if (TransportStream.coding(file) != null) {
      // A bare stream: its frames carry no time
      return null;
    }
    MfVideoStream stream;
    try {
      stream = new MfVideoStream(file, false);
    } catch (VideoUnavailableException e) {
      return null;
    }
    try {
      return stream.scanTimes(cancelled);
    } finally {
      stream.close();
    }
  }
}
