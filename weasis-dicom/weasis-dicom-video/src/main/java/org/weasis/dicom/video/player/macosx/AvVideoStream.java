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
 * A video decoded by AVFoundation, through an asset reader: the reader gives the decoded frames of
 * the video track one after the other, as BGRA pictures. The time is kept by {@link
 * PacedVideoStream}.
 *
 * <p>An asset reader cannot move: a seek makes a new reader that starts at the time asked for,
 * which the framework decodes from the key frame before it.
 *
 * <p>AVFoundation reads a video only from a container it knows. A bare H.264 or HEVC sequence, as a
 * DICOM object may hold, is not one: it is first put into a transport stream ({@link
 * TransportStream}); its frames then carry no time and the stream cannot be moved in.
 *
 * <p>A video left on its server is read at an address, by pieces: see {@link AvResource}.
 *
 * <p>The sound track is decoded by {@link AvAudio} and played by a {@link PcmFollower}, which
 * follows the clock of the picture.
 */
public final class AvVideoStream extends PacedVideoStream {
  private static final Logger LOGGER = LoggerFactory.getLogger(AvVideoStream.class);

  /** The asset and its video track, kept for the readers made of them. */
  private MemorySegment asset = MemorySegment.NULL;

  /** The container written for a bare stream, deleted with this stream. */
  private Path temporary;

  /** What gives the bytes of a video read at an address, or null for a file. */
  private AvResource resource;

  /** How many times the mean rate of the stream it may be read ahead at, for a playback rate 1. */
  private static final int READ_AHEAD = 3;

  private MemorySegment track = MemorySegment.NULL;
  private MemorySegment reader = MemorySegment.NULL;
  private MemorySegment output = MemorySegment.NULL;

  private int width;
  private int height;
  private double frameRate;
  private long duration = -1;

  /** Time of the first frame of the file: it is time 0 of the stream. */
  private long origin;

  /** The sound track, or null when the video has none that can be played. */
  private PcmFollower audio;

  private boolean muted;

  public AvVideoStream(Path file) throws VideoUnavailableException {
    this(file, null, true);
  }

  /**
   * Opens a video at an address, which is read by range requests as the frames are asked for. A
   * bare stream cannot be played that way: it has no container.
   */
  public AvVideoStream(URI address) throws VideoUnavailableException {
    this(null, address, true);
  }

  /**
   * @param file the file of the video, or null for a video at an address
   * @param sound false to leave the sound track alone, when the frames are only read
   */
  private AvVideoStream(Path file, URI address, boolean sound) throws VideoUnavailableException {
    MemorySegment pool = MemorySegment.NULL;
    try (Arena a = Arena.ofConfined()) {
      pool = (MemorySegment) Av.poolPush.invoke();
      if (file == null) {
        resource = new AvResource(address);
        if (!openAsset(a, resource.url(a))) {
          throw new VideoUnavailableException("no video track that macOS can read"); // NON-NLS
        }
      } else if (!openAsset(a, Av.fileUrl(a, file))) {
        // A stream without container, which the framework does not take as it is
        temporary = contained(file);
        if (temporary == null || !openAsset(a, Av.fileUrl(a, temporary))) {
          throw new VideoUnavailableException("no video track that macOS can read"); // NON-NLS
        }
        timed = false;
      }
      // The times of the container written for a bare stream are not those of the video
      frameRate = timed ? (float) Av.send(Av.FLOAT, track, "nominalFrameRate") : 0; // NON-NLS
      // The duration is a structure: it is read through its boxed value
      MemorySegment boxed =
          timed
              ? Av.object(Av.ID_P, asset, "valueForKey:", Av.text(a, "duration")) // NON-NLS
              : MemorySegment.NULL;
      if (!MemorySegment.NULL.equals(boxed)) {
        MemorySegment time = a.allocate(Av.CMTIME);
        Av.send(Av.VOID_PL, boxed, "getValue:size:", time, Av.CMTIME.byteSize()); // NON-NLS
        duration = Av.nanos(time);
      }
      pace(1.0);
      if (!open(0)) {
        throw new VideoUnavailableException(reason("the video cannot be read")); // NON-NLS
      }
      Frame first = decodeNext();
      if (first == null) {
        throw new VideoUnavailableException(reason("no frame")); // NON-NLS
      }
      // Time 0 is the first frame, whatever the times written in the file
      origin = first.time();
      MemorySegment picture = (MemorySegment) Av.sampleImageBuffer.invoke(first.handle());
      width = (int) (long) Av.pixelWidth.invoke(picture);
      height = (int) (long) Av.pixelHeight.invoke(picture);
      begin(new Frame(first.handle(), 0, first.duration()));
      if (width <= 0 || height <= 0) {
        throw new VideoUnavailableException("no picture size"); // NON-NLS
      }
      if (sound && timed) {
        try {
          audio = new PcmFollower(new AvAudio(asset, origin), this::soundTime);
          audio.setMuted(muted);
        } catch (Exception e) {
          // A video without a sound track, or one that this computer cannot decode or play
          LOGGER.debug("No sound for {}: {}", file, e.toString()); // NON-NLS
        }
      }
    } catch (VideoUnavailableException e) {
      close();
      throw e;
    } catch (Throwable e) {
      close();
      throw new VideoUnavailableException(e.toString(), e);
    } finally {
      pop(pool);
    }
    LOGGER.debug(
        "Video {}: {}x{} at {} fps, {} s", // NON-NLS
        file == null ? address : file,
        width,
        height,
        frameRate,
        duration / 1e9);
  }

  /**
   * Opens a video and its first video track.
   *
   * @param url the address of a file, or the one of {@link #resource}
   * @return false when the framework finds no video track in it
   */
  private boolean openAsset(Arena a, MemorySegment url) throws Throwable {
    Av.release(asset);
    asset =
        Av.object(
            Av.ID_PP,
            Av.type("AVURLAsset"), // NON-NLS
            "URLAssetWithURL:options:", // NON-NLS
            url,
            MemorySegment.NULL);
    if (MemorySegment.NULL.equals(asset)) {
      return false;
    }
    Av.retain(asset);
    if (resource != null) {
      // Before the first thing asked of the asset, which makes it read its bytes
      resource.attach(asset);
    }
    // "vide" is the media type of the video tracks
    MemorySegment tracks =
        Av.object(Av.ID_P, asset, "tracksWithMediaType:", Av.text(a, "vide")); // NON-NLS
    if (MemorySegment.NULL.equals(tracks) || (long) Av.send(Av.LONG, tracks, "count") == 0) {
      return false;
    }
    track = Av.object(Av.ID, tracks, "firstObject"); // NON-NLS
    Av.retain(track);
    return true;
  }

  /**
   * Puts a stream without container into a transport stream.
   *
   * @return the file written, or null for a file that is not such a stream
   */
  private static Path contained(Path file) throws VideoUnavailableException {
    TransportStream.Coding coding = TransportStream.coding(file);
    if (coding == null) {
      return null;
    }
    Path container = null;
    try {
      // The framework chooses its reader by the extension of the file
      container = Files.createTempFile(AppProperties.FILE_CACHE_DIR, "video_", ".ts"); // NON-NLS
      int pictures = TransportStream.wrap(file, container, coding, true);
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
   * Keeps the stream of a video at an address from being read far ahead of what is played: a few
   * times the bytes a second of the video take, at the rate it is played.
   */
  private void pace(double rate) {
    if (resource != null && duration > 0 && resource.length() > 0) {
      double mean = resource.length() / (duration / 1e9);
      resource.setPace((long) (READ_AHEAD * Math.max(1.0, rate) * mean));
    }
  }

  @Override
  public synchronized boolean setRate(double rate) {
    pace(rate);
    return super.setRate(rate);
  }

  private String reason(String fallback) {
    String told = failure();
    return told == null ? fallback : told;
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

  /**
   * Makes a reader that gives the frames from a time of the file on.
   *
   * @param from time in the file, in nanoseconds; 0 for the whole video
   */
  private boolean open(long from) throws Throwable {
    MemorySegment pool = (MemorySegment) Av.poolPush.invoke();
    try (Arena a = Arena.ofConfined()) {
      closeReader();
      MemorySegment made =
          Av.object(
              Av.ID_PP,
              Av.object(Av.ID, Av.type("AVAssetReader"), "alloc"), // NON-NLS
              "initWithAsset:error:", // NON-NLS
              asset,
              MemorySegment.NULL);
      if (MemorySegment.NULL.equals(made)) {
        return false;
      }
      reader = made;
      // Pictures of four bytes a pixel, blue first: the layout nearest to the one of the images
      MemorySegment format =
          Av.object(
              Av.ID_I, Av.type("NSNumber"), "numberWithInt:", Av.PIXEL_FORMAT_BGRA); // NON-NLS
      MemorySegment settings =
          Av.object(
              Av.ID_PP,
              Av.type("NSDictionary"), // NON-NLS
              "dictionaryWithObject:forKey:", // NON-NLS
              format,
              Av.pixelFormatKey);
      output =
          Av.object(
              Av.ID_PP,
              Av.object(Av.ID, Av.type("AVAssetReaderTrackOutput"), "alloc"), // NON-NLS
              "initWithTrack:outputSettings:", // NON-NLS
              track,
              settings);
      if (MemorySegment.NULL.equals(output)
          || !(boolean) Av.send(Av.BOOL_P, reader, "canAddOutput:", output)) { // NON-NLS
        return false;
      }
      Av.send(Av.VOID_P, reader, "addOutput:", output); // NON-NLS
      if (from > 0) {
        Av.send(Av.VOID_RANGE, reader, "setTimeRange:", Av.rangeFrom(a, from)); // NON-NLS
      }
      return (boolean) Av.send(Av.BOOL, reader, "startReading"); // NON-NLS
    } finally {
      pop(pool);
    }
  }

  private void closeReader() {
    if (!MemorySegment.NULL.equals(reader)) {
      try {
        Av.send(Av.VOID, reader, "cancelReading"); // NON-NLS
      } catch (Throwable e) {
        LOGGER.debug("Stopping the reader", e); // NON-NLS
      }
    }
    Av.release(output);
    Av.release(reader);
    output = MemorySegment.NULL;
    reader = MemorySegment.NULL;
  }

  @Override
  protected Frame decodeNext() throws Throwable {
    if (MemorySegment.NULL.equals(output)) {
      return null;
    }
    // The framework leaves objects to a pool of the thread: one for each frame
    MemorySegment pool = (MemorySegment) Av.poolPush.invoke();
    try (Arena a = Arena.ofConfined()) {
      while (true) {
        MemorySegment sample = Av.object(Av.ID, output, "copyNextSampleBuffer"); // NON-NLS
        if (MemorySegment.NULL.equals(sample)) {
          if ((long) Av.send(Av.LONG, reader, "status") == Av.READER_FAILED) { // NON-NLS
            fail("the video could not be decoded"); // NON-NLS
          }
          return null;
        }
        if (MemorySegment.NULL.equals((MemorySegment) Av.sampleImageBuffer.invoke(sample))) {
          // A sample without a picture: a mark in the stream
          Av.cfRelease.invoke(sample);
          continue;
        }
        long time = Av.nanos((MemorySegment) Av.samplePresentationTime.invoke(a, sample));
        long length = Av.nanos((MemorySegment) Av.sampleDuration.invoke(a, sample));
        if (length <= 0) {
          length = frameRate > 0 ? (long) (1e9 / frameRate) : 0;
        }
        return new Frame(sample, Math.max(0, time - origin), length);
      }
    } finally {
      pop(pool);
    }
  }

  @Override
  protected void free(MemorySegment handle) {
    try {
      Av.cfRelease.invoke(handle);
    } catch (Throwable e) {
      // Nothing more can be done with it
    }
  }

  @Override
  protected void copy(MemorySegment handle, MemorySegment pixels) throws Throwable {
    MemorySegment picture = (MemorySegment) Av.sampleImageBuffer.invoke(handle);
    if (MemorySegment.NULL.equals(picture)
        || (int) Av.pixelLock.invoke(picture, Av.LOCK_READ_ONLY) != 0) {
      return;
    }
    try {
      int codedWidth = (int) (long) Av.pixelWidth.invoke(picture);
      int codedHeight = (int) (long) Av.pixelHeight.invoke(picture);
      MemorySegment first = (MemorySegment) Av.pixelBaseAddress.invoke(picture);
      long pitch = (long) Av.pixelBytesPerRow.invoke(picture);
      // The images the frames are copied to have the size of the first picture
      if (!MemorySegment.NULL.equals(first) && codedWidth >= width && codedHeight >= height) {
        copyRows(first, pitch, 4, codedWidth, 0, 0, width, height, pixels);
      }
    } finally {
      Av.pixelUnlock.invoke(picture, Av.LOCK_READ_ONLY);
    }
  }

  @Override
  protected boolean moveTo(long nanos) throws Throwable {
    return open(nanos + origin);
  }

  @Override
  protected void restart() throws Throwable {
    open(0);
  }

  @Override
  protected void closeSource() {
    if (audio != null) {
      audio.close();
    }
    closeReader();
    Av.release(track);
    Av.release(asset);
    track = MemorySegment.NULL;
    asset = MemorySegment.NULL;
    if (resource != null) {
      resource.close();
      resource = null;
    }
    delete(temporary);
    temporary = null;
  }

  /**
   * The time of every frame of a video, read by decoding it once.
   *
   * @return null when the scan was cancelled or failed
   */
  public static long[] scan(Path file, java.util.function.BooleanSupplier cancelled) {
    AvVideoStream stream;
    try {
      stream = new AvVideoStream(file, null, false);
    } catch (VideoUnavailableException e) {
      return null;
    }
    try {
      return stream.scanTimes(cancelled);
    } finally {
      stream.close();
    }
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
    return 1.0;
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
    return duration > 0;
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
}
