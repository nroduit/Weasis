/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.video.player;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A video whose framework only gives the frames one after the other, as fast as it is asked (the
 * source reader of Windows, the asset reader of macOS). The stream then keeps the time itself.
 *
 * <p>While it plays, a frame is given when the clock of the computer reaches its time, at the speed
 * that was set. Suspended, it stays on one frame, which is given once after the stream was opened,
 * moved or suspended. A seek goes to a key frame before the time asked for and decodes up to the
 * frame shown at that time.
 *
 * <p>A backend gives the frames and copies their pixels; all the rest is here.
 */
public abstract class PacedVideoStream implements VideoStream {
  private static final Logger LOGGER = LoggerFactory.getLogger(PacedVideoStream.class);

  private static final long MILLI = 1_000_000L;
  private static final long SECOND = 1_000_000_000L;

  /** A frame later than this is shown at once and the clock starts again from it. */
  private static final long LATE = 200 * MILLI;

  private static final ValueLayout.OfInt PIXEL = ValueLayout.JAVA_INT_UNALIGNED;

  /**
   * A decoded frame.
   *
   * @param handle what the framework gave, released by {@link #free}
   * @param time stream time in nanoseconds, 0 being the first frame of the video
   * @param duration how long the frame is shown, or 0 when unknown
   */
  public record Frame(MemorySegment handle, long time, long duration) {}

  /** The frame the stream is on, and whether it is still to be given as a still frame. */
  private Frame current;

  private boolean stillReady;

  /** The frame decoded ahead of its time while playing. */
  private Frame next;

  private volatile boolean playing;
  private boolean replay;
  private volatile double rate = 1.0;
  private long clockWall;
  private long clockStream;

  /** The clock as a sound thread reads it: the time of the computer and the one of the video. */
  private volatile long[] clock = {0, 0}; // NOSONAR replaced as a whole

  private boolean ended;
  private String error;
  private volatile boolean closed;

  /** False for a stream whose frames carry no time: the player then paces them. */
  protected boolean timed = true;

  // ------------------------------------------------------------ the backend

  /**
   * Decodes the next frame.
   *
   * @return null at the end of the video, or after an error told by {@link #fail}
   */
  protected abstract Frame decodeNext() throws Throwable;

  /** Releases what the framework gave for a frame. */
  protected abstract void free(MemorySegment handle);

  /**
   * Copies the picture of a frame as rows of blue, green, red bytes without padding; see {@link
   * #copyRows}.
   */
  protected abstract void copy(MemorySegment handle, MemorySegment pixels) throws Throwable;

  /**
   * Moves the source so that the next frame decoded is, as a rule, at or before a time. A source
   * that comes out after the time is asked again for an earlier one.
   *
   * @return false when the source cannot move
   */
  protected abstract boolean moveTo(long nanos) throws Throwable;

  /** Opens the source again on the first frame of the video. */
  protected abstract void restart() throws Throwable;

  /** Releases the source; the frames are already released. */
  protected abstract void closeSource();

  /** Tells an error of the framework: the player stops the video with it. */
  protected final void fail(String message) {
    error = message;
  }

  protected final String failure() {
    return error;
  }

  protected final boolean isClosed() {
    return closed;
  }

  /** The first frame of the video, on which an opened stream stays. */
  protected final void begin(Frame first) {
    current = first;
    stillReady = true;
  }

  /**
   * The time of the picture for a sound track that follows it: only while the video plays at the
   * speed of the recording, faster or slower the sound would be noise.
   *
   * @return the stream time in nanoseconds, or -1
   */
  protected final long soundTime() {
    if (!playing || closed || rate != 1.0) {
      return -1;
    }
    long[] now = clock;
    return now[1] + System.nanoTime() - now[0];
  }

  /**
   * Copies the shown part of a picture in memory as rows of three bytes without padding.
   *
   * @param first address of the top row of the picture in memory
   * @param pitch bytes from a row to the one under it, negative when the rows are stored bottom up
   * @param bytesPerPixel 3 for blue, green, red; 4 when a fourth byte follows them
   * @param codedWidth pixels of a row in memory
   * @param left first column shown
   * @param top first row shown
   */
  protected static void copyRows(
      MemorySegment first,
      long pitch,
      int bytesPerPixel,
      int codedWidth,
      int left,
      int top,
      int width,
      int height,
      MemorySegment pixels) {
    long rowBytes = (long) codedWidth * bytesPerPixel;
    long outRow = width * 3L;
    long start = (long) left * bytesPerPixel;
    for (int y = 0; y < height; y++) {
      MemorySegment row =
          MemorySegment.ofAddress(first.address() + (top + y) * pitch).reinterpret(rowBytes);
      long out = y * outRow;
      if (bytesPerPixel == 3) {
        MemorySegment.copy(row, start, pixels, out, outRow);
      } else {
        // Four bytes are written for a pixel of three: the fourth is covered by the next pixel,
        // but for the last pixel of the picture
        int count = y == height - 1 ? width - 1 : width;
        for (int x = 0; x < count; x++) {
          pixels.set(PIXEL, out + 3L * x, row.get(PIXEL, start + 4L * x));
        }
        if (count < width) {
          int value = row.get(PIXEL, start + 4L * count);
          long at = out + 3L * count;
          pixels.set(ValueLayout.JAVA_BYTE, at, (byte) value);
          pixels.set(ValueLayout.JAVA_BYTE, at + 1, (byte) (value >> 8));
          pixels.set(ValueLayout.JAVA_BYTE, at + 2, (byte) (value >> 16));
        }
      }
    }
  }

  // ------------------------------------------------------------ the stream

  private Frame pull() throws Throwable {
    Frame frame = decodeNext();
    if (frame == null && error == null) {
      ended = true;
    }
    return frame;
  }

  private void setCurrent(Frame frame) {
    if (current != null) {
      free(current.handle());
    }
    current = frame;
  }

  private void dropNext() {
    if (next != null) {
      free(next.handle());
      next = null;
    }
  }

  /** Makes the next frame the current one; false at the end of the video. */
  private boolean advance() throws Throwable {
    Frame frame = next != null ? next : pull();
    next = null;
    if (frame == null) {
      return false;
    }
    setCurrent(frame);
    return true;
  }

  private void startClock(long streamTime) {
    clockWall = System.nanoTime();
    clockStream = streamTime;
    clock = new long[] {clockWall, clockStream};
  }

  @Override
  public boolean timed() {
    return timed;
  }

  @Override
  public synchronized boolean stepForward(long frames) {
    if (closed || frames <= 0) {
      return false;
    }
    try {
      boolean moved = false;
      for (long i = 0; i < frames; i++) {
        if (!advance()) {
          break;
        }
        moved = true;
      }
      stillReady = moved;
      return moved;
    } catch (Throwable e) {
      LOGGER.error("Stepping in the video", e);
      return false;
    }
  }

  @Override
  public synchronized int setPlaying(boolean play) {
    if (closed || playing == play) {
      return 0;
    }
    playing = play;
    if (play) {
      // The frame the stream stays on is the first one of the playback
      replay = true;
      startClock(current == null ? 0 : current.time());
    } else {
      replay = false;
      try {
        // As the other backends do: the stream stops on the frame after the last one given
        stillReady = advance();
      } catch (Throwable e) {
        LOGGER.error("Suspending the video", e);
      }
    }
    return 0;
  }

  @Override
  public synchronized boolean setRate(double newRate) {
    if (closed || newRate <= 0) {
      return false;
    }
    rate = newRate;
    startClock(current == null ? 0 : current.time());
    return true;
  }

  @Override
  public synchronized boolean seek(long nanos) {
    if (closed || !seekable()) {
      return false;
    }
    long target = Math.clamp(nanos, 0L, Math.max(0L, duration() - 1));
    try {
      // The source starts again from a key frame, as a rule the one before the time. A source
      // without an index can come out after it, give nothing, refuse a time near the end of the
      // video or leave frames out at first: ask for an earlier time then, and as a last resort
      // read the video again from its first frame.
      Frame frame = null;
      long request = target;
      long back = SECOND;
      while (true) {
        if (moveTo(request)) {
          dropNext();
          ended = false;
          frame = shownAt(pull(), target, true);
          if (error != null) {
            return false;
          }
        }
        if (frame != null || request == 0) {
          break;
        }
        request = Math.max(0, request - back);
        back *= 2;
      }
      if (frame == null) {
        restart();
        dropNext();
        ended = false;
        frame = shownAt(pull(), target, false);
      }
      if (frame == null) {
        return false;
      }
      setCurrent(frame);
      // The last frame of the video when the time is after it
      ended = false;
      stillReady = true;
      if (playing) {
        replay = true;
        startClock(current.time());
      }
      return true;
    } catch (Throwable e) {
      LOGGER.error("Seeking in the video", e);
      return false;
    }
  }

  /**
   * Decodes from a frame up to the one shown at a time.
   *
   * @param frame the first frame the source gave, or null
   * @param checked true to give up when the source did not start before the time, or left out
   *     frames around it
   * @return the frame, the last one of the video when the time is after it, or null
   */
  private Frame shownAt(Frame frame, long target, boolean checked) throws Throwable {
    if (frame == null) {
      return null;
    }
    if (checked && frame.time() > target) {
      free(frame.handle());
      return null;
    }
    while (frame.time() + Math.max(1, frame.duration()) <= target) {
      Frame following = pull();
      if (following == null) {
        break;
      }
      boolean hole = frame.duration() > 0 && following.time() > frame.time() + 2 * frame.duration();
      free(frame.handle());
      if (checked && hole && following.time() > target) {
        free(following.handle());
        return null;
      }
      frame = following;
    }
    return frame;
  }

  @Override
  public synchronized long readFrame(MemorySegment pixels, boolean still, long timeoutNanos) {
    if (closed || current == null) {
      return -1;
    }
    try {
      if (still) {
        if (!stillReady) {
          LockSupport.parkNanos(Math.min(timeoutNanos, 10 * MILLI));
          return -1;
        }
        stillReady = false;
        give(pixels);
        return current.time();
      }
      if (replay) {
        replay = false;
        stillReady = false;
        give(pixels);
        return current.time();
      }
      if (next == null) {
        next = pull();
        if (next == null) {
          return -1;
        }
      }
      long now = System.nanoTime();
      long wait = timed ? clockWall + (long) ((next.time() - clockStream) / rate) - now : 0;
      if (wait > timeoutNanos) {
        LockSupport.parkNanos(timeoutNanos);
        return -1;
      }
      if (wait > 0) {
        LockSupport.parkNanos(wait);
      } else if (wait < -LATE) {
        startClock(next.time());
      }
      setCurrent(next);
      next = null;
      stillReady = false;
      give(pixels);
      return current.time();
    } catch (Throwable e) {
      LOGGER.error("Reading a frame of the video", e);
      error = e.toString();
      return -1;
    }
  }

  private void give(MemorySegment pixels) throws Throwable {
    if (pixels != null) {
      copy(current.handle(), pixels);
    }
  }

  /**
   * The time of every frame from the one the stream is on, read by decoding the video once.
   *
   * @return null when the scan was cancelled or failed, or when the frames carry no time
   */
  protected final synchronized long[] scanTimes(BooleanSupplier cancelled) {
    if (!timed || current == null) {
      return null;
    }
    try {
      long[] times = new long[4096];
      int count = 0;
      do {
        if (cancelled.getAsBoolean()) {
          return null;
        }
        if (count == times.length) {
          times = java.util.Arrays.copyOf(times, 2 * count);
        }
        times[count++] = current.time();
      } while (advance());
      return error == null ? java.util.Arrays.copyOf(times, count) : null;
    } catch (Throwable e) {
      LOGGER.error("Reading the frame times of the video", e);
      return null;
    }
  }

  @Override
  public synchronized long frameDuration() {
    return current == null ? 0 : current.duration();
  }

  @Override
  public synchronized boolean ended() {
    return ended && next == null && !replay && !stillReady;
  }

  @Override
  public synchronized String pollError() {
    String message = error;
    error = null;
    return message;
  }

  @Override
  public synchronized void close() {
    if (!closed) {
      closed = true;
      if (current != null) {
        free(current.handle());
        current = null;
      }
      dropNext();
      closeSource();
    }
  }
}
