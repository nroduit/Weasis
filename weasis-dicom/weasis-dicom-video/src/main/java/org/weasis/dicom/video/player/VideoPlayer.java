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
import java.nio.file.Path;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.opencv.core.CvType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.opencv.data.ImageCV;
import org.weasis.opencv.data.PlanarImage;

/**
 * Plays one video on its own thread: opens the stream, obeys the transport requests and hands each
 * decoded frame to the view as an image.
 *
 * <p>A frame is an OpenCV image of 8-bit BGR, the form the display pipeline of the viewer takes.
 * Two of them are filled in turn, so the one being displayed is never the one being written, and a
 * frame is passed without being copied while the view has not finished with the one before. The
 * requests may come from any thread; the stream itself is only touched by the player thread.
 *
 * <p>How a frame is reached depends on the file:
 *
 * <ul>
 *   <li>an MP4 file has an index, the framework goes to any frame by itself;
 *   <li>an MPEG-2 program stream is seekable but lands near the time asked for: the player goes a
 *       little before the frame and steps forward to it, once a {@link FrameIndex} has been built
 *       by a scan in the background;
 *   <li>a bare H.264 sequence cannot go back at all: the player opens it again and steps forward
 *       from its first frame, and paces it since its frames carry no time.
 * </ul>
 */
public final class VideoPlayer implements AutoCloseable {
  /** How long a step waits for a frame later than the one it started from. */
  private static final long STEP_WAIT = 500 * 1_000_000L;

  private static final Logger LOGGER = LoggerFactory.getLogger(VideoPlayer.class);

  private static final long MILLI = 1_000_000L;
  private static final long SECOND = 1_000_000_000L;
  private static final double DEFAULT_PACED_RATE = 25.0;

  /** How far before a frame the player lands, tried in turn, to step forward to it. */
  private static final long[] RUN_UPS = {1_500 * MILLI, 4 * SECOND, Long.MAX_VALUE};

  /**
   * A seek of such a stream may land this much after the time asked for: never ask so near the end.
   */
  private static final long LATE_LANDING = 1_500 * MILLI;

  private static final int STILL_TRIES = 60;

  /** What the view is told; every method is called on the player thread. */
  public interface Listener {
    /** The stream is open: its size, rate and duration can be read. */
    void opened(VideoPlayer player);

    /** The video cannot be played. */
    void failed(String reason);

    /** A new frame is ready in {@link VideoPlayer#frame()}. */
    void frameReady();

    /**
     * False while the frame given last is still being displayed: the next frames of a playing video
     * are then passed, so that the image being read is not written.
     */
    default boolean readyForFrame() {
      return true;
    }

    /** Playing, suspended or ended has changed, or what the transport can do. */
    void stateChanged();
  }

  private enum Access {
    /** The file has an index: any frame is reached by a seek. */
    INDEXED,
    /** Seekable, but a seek lands near the time asked for. */
    APPROXIMATE,
    /** Not seekable: an earlier frame is reached from the start. */
    RESTART
  }

  private final VideoLocation location;
  private final Listener listener;
  private final double nominalFrameRate;
  private final long nominalDuration;
  private final Thread thread;
  private final BlockingQueue<Runnable> requests = new LinkedBlockingQueue<>();
  private final AtomicLong seekRequest = new AtomicLong(-1);
  private final ImageCV[] images = new ImageCV[2];
  private final MemorySegment[] pixels = new MemorySegment[2];

  private VideoStream stream;
  private Access access = Access.INDEXED;
  private volatile int front = -1;
  private int written = -1;
  private boolean still;
  private boolean paced;
  private boolean duplicate;
  private boolean stepped;
  private long pendingSteps;

  /** Time of the frame a step started from, -1 when no step waits for its frame. */
  private long stepFrom = -1;

  private long stepDeadline;
  private long frameNumber;
  private long nextFrameDue;
  private boolean muted;
  private double volume = 1.0;
  private volatile FrameIndex index; // NOSONAR immutable
  private volatile boolean closed;
  private volatile boolean playing;
  private volatile boolean atEnd;
  private volatile long position;
  private volatile long duration = -1;
  private volatile double frameRate;
  private volatile double pixelAspectRatio = 1.0;
  private volatile boolean seekable;
  private volatile boolean sound;
  private volatile double rate = 1.0;
  private volatile boolean loop;

  public VideoPlayer(Path file, Listener listener) {
    this(file, listener, 0, -1);
  }

  public VideoPlayer(Path file, Listener listener, double nominalFrameRate, long nominalDuration) {
    this(VideoLocation.of(file), listener, nominalFrameRate, nominalDuration);
  }

  /**
   * @param nominalFrameRate the frame rate the DICOM object tells, used when the stream has none
   * @param nominalDuration the duration the DICOM object tells in nanoseconds, used when the stream
   *     has none; -1 when unknown
   */
  public VideoPlayer(
      VideoLocation location, Listener listener, double nominalFrameRate, long nominalDuration) {
    this.location = location;
    this.listener = listener;
    this.nominalFrameRate = nominalFrameRate;
    this.nominalDuration = nominalDuration;
    this.thread = new Thread(this::run, "video-player"); // NON-NLS
    this.thread.setDaemon(true);
  }

  public void start() {
    thread.start();
  }

  // ------------------------------------------------------------ requests, from any thread

  public void play() {
    requests.add(
        () -> {
          if (atEnd) {
            if (access == Access.RESTART) {
              if (!reopen()) {
                return;
              }
            } else if (stream.seek(0)) {
              atEnd = false;
              stepped = false;
            }
          } else if (stepped && access == Access.INDEXED && sound) {
            // Frames were stepped on the picture alone: bring the sound to the same place
            stream.seek(position);
          }
          stepped = false;
          setPlaying(true);
        });
  }

  public void pause() {
    requests.add(() -> setPlaying(false));
  }

  public void togglePlaying() {
    if (playing) {
      pause();
    } else {
      play();
    }
  }

  /** Goes to a time; of several requests waiting, only the last one is served. */
  public void seek(long nanos) {
    seekRequest.set(Math.max(0, nanos));
    requests.add(() -> {});
  }

  /** Shows the next or the previous frame and stays suspended on it. */
  public void step(boolean forward) {
    requests.add(
        () -> {
          setPlaying(false);
          if (forward) {
            if (!atEnd && stream.stepForward(1)) {
              // Added to the frame a stream just suspended has still to show
              pendingSteps += 1;
              stepped = true;
              still = true;
              if (access != Access.RESTART) {
                // The frame of the step is later than the one shown: the sink may still hand
                // out the frame it held before the step
                stepFrom = position;
                stepDeadline = System.nanoTime() + STEP_WAIT;
              }
            }
          } else if (canStepBack()) {
            long current = frameIndex();
            if (current > 0) {
              goToFrame(current - 1);
            }
          }
        });
  }

  /**
   * Shows this frame, counted from 0, and stays suspended on it. A stream whose frames are not
   * indexed yet goes to the time of the frame, which may land beside it.
   */
  public void seekToFrame(long frame) {
    requests.add(
        () -> {
          setPlaying(false);
          long target = Math.max(0, frame);
          if (access == Access.INDEXED || index != null) {
            goToFrame(target);
          } else if (frameRate > 0) {
            doSeek((long) ((target + 0.5) * SECOND / frameRate));
          }
        });
  }

  /** Goes forward, or back with a negative value, by this time from the frame shown. */
  public void jump(long nanos) {
    requests.add(
        () -> {
          long target = position + nanos;
          if (duration > 0) {
            target = Math.min(target, duration - MILLI);
          }
          doSeek(Math.max(0, target));
        });
  }

  /** Whether the video starts again from its first frame when it reaches its end. */
  public void setLoop(boolean again) {
    loop = again;
  }

  public void seekToEnd() {
    requests.add(
        () -> {
          setPlaying(false);
          FrameIndex frames = index;
          if (access != Access.INDEXED && frames != null) {
            goToFrame(frames.size() - 1L);
          } else if (duration > 0) {
            // The middle of the last frame: a seek shows the frame that covers its time
            doSeek(duration - Math.max(stream.frameDuration(), 2 * MILLI) / 2);
          }
        });
  }

  public void setRate(double newRate) {
    requests.add(
        () -> {
          if (paced && newRate > 0) {
            rate = newRate;
          } else if (stream.setRate(newRate)) {
            rate = newRate;
            still = !playing;
          }
        });
  }

  public void setMuted(boolean mute) {
    requests.add(
        () -> {
          muted = mute;
          stream.setMuted(mute);
        });
  }

  /** Sets how loud the sound is, from 0 to 1. */
  public void setVolume(double level) {
    requests.add(
        () -> {
          volume = level;
          stream.setVolume(level);
        });
  }

  // ------------------------------------------------------------ state, from any thread

  public boolean isPlaying() {
    return playing;
  }

  public boolean isAtEnd() {
    return atEnd;
  }

  /** Time of the frame shown, in nanoseconds. */
  public long position() {
    return position;
  }

  /** Duration in nanoseconds, or -1 when unknown. */
  public long duration() {
    return duration;
  }

  public double frameRate() {
    return frameRate;
  }

  public double pixelAspectRatio() {
    return pixelAspectRatio;
  }

  public double rate() {
    return rate;
  }

  public boolean hasSound() {
    return sound;
  }

  /** Whether the video can go to a time: a bare sequence can once its frames are counted. */
  public boolean canSeek() {
    return seekable || index != null;
  }

  /**
   * Whether the frame before the current one can be shown: at once for an MP4 file, once the index
   * is built for the other streams.
   */
  public boolean canStepBack() {
    return access == Access.INDEXED ? frameRate > 0 : index != null;
  }

  /** Whether the frames of this stream had to be indexed by a scan, done or not. */
  public boolean needsIndex() {
    return access != Access.INDEXED;
  }

  /** Number of frames, or -1 while it is not known. */
  public long frameCount() {
    FrameIndex frames = index;
    if (frames != null) {
      return frames.size();
    }
    return access == Access.INDEXED && frameRate > 0 && duration > 0
        ? Math.round(duration * frameRate / SECOND)
        : -1;
  }

  /** Number of the frame shown, from 0, or -1 when it cannot be told. */
  public long frameIndex() {
    FrameIndex frames = index;
    if (access == Access.RESTART) {
      return frameNumber;
    }
    if (access == Access.APPROXIMATE) {
      return frames == null ? -1 : frames.nearest(position);
    }
    double fps = frameRate;
    // A quarter of a frame absorbs the rounding of the times, exact or in the middle of a frame
    return fps > 0 ? (long) Math.floor(position * fps / SECOND + 0.25) : -1;
  }

  /** The frame to display, or null before the first one. */
  public PlanarImage frame() {
    int shown = front;
    return shown < 0 ? null : images[shown];
  }

  /** True once the player has stopped, by a request or by an error. */
  public boolean isClosed() {
    return closed;
  }

  @Override
  public void close() {
    closed = true;
    requests.add(() -> {});
  }

  // ------------------------------------------------------------ player thread

  private void run() {
    if (!open()) {
      return;
    }
    try { // NOSONAR the stream is a field that the other methods use
      long bytes = stream.width() * 3L * stream.height();
      for (int i = 0; i < 2; i++) {
        images[i] = new ImageCV(stream.height(), stream.width(), CvType.CV_8UC3);
        pixels[i] = MemorySegment.ofAddress(images[i].dataAddr()).reinterpret(bytes);
      }
      listener.opened(this);
      // The index of a stream without one is made by reading it all: not for a video on its server
      if (access != Access.INDEXED && location.file() != null) {
        startScan();
      }
      while (!closed) {
        Runnable request =
            playing || still ? requests.poll() : requests.poll(250, TimeUnit.MILLISECONDS);
        if (request != null) {
          request.run();
          continue;
        }
        long target = seekRequest.getAndSet(-1);
        if (target >= 0) {
          doSeek(target);
        } else if (still) {
          // Short waits, so that a request is never kept behind a frame that is slow to come
          if (readFrame(true, 50 * MILLI, true)) {
            still = false;
          } else if (stream.ended()) {
            still = false;
            pendingSteps = 0;
            atEnd = true;
            listener.stateChanged();
          }
        } else if (playing) {
          pace();
          if (!readFrame(false, 100 * MILLI, true) && stream.ended() && !(loop && restart())) {
            atEnd = true;
            setPlaying(false);
          }
        }
        String error = stream.pollError();
        if (error != null) {
          LOGGER.warn("Video error on {}: {}", location, error);
          listener.failed(error);
          break;
        }
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    } catch (RuntimeException e) {
      LOGGER.error("Playing {}", location, e);
      listener.failed(e.toString());
    } finally {
      closed = true;
      stream.close();
    }
  }

  private boolean open() {
    try {
      stream = VideoBackends.open(location);
    } catch (VideoUnavailableException e) {
      LOGGER.warn("Cannot play {}: {}", location, e.getMessage());
      listener.failed(e.getLocalizedMessage());
      return false;
    }
    frameRate = stream.frameRate() > 0 ? stream.frameRate() : Math.max(0, nominalFrameRate);
    pixelAspectRatio = stream.pixelAspectRatio();
    seekable = stream.seekable();
    sound = stream.hasSound();
    paced = !stream.timed();
    if (paced && frameRate <= 0) {
      // Neither the stream nor the DICOM object tells: the time shown is then an estimate
      frameRate = DEFAULT_PACED_RATE;
    }
    if (!seekable) {
      access = Access.RESTART;
    } else if (frameRate > 0 && location.isoMedia()) {
      access = Access.INDEXED;
    } else {
      access = Access.APPROXIMATE;
    }
    FrameIndex frames = index;
    if (stream.duration() > 0) {
      duration = stream.duration();
    } else {
      duration = frames != null ? frames.end() : nominalDuration;
    }
    stream.setMuted(muted);
    stream.setVolume(volume);
    nextFrameDue = 0;
    frameNumber = 0;
    pendingSteps = 0;
    duplicate = false;
    stepped = false;
    still = true;
    return true;
  }

  /** Opens again a stream that cannot go back, on its first frame. */
  private boolean reopen() {
    boolean wasPlaying = playing;
    stream.close();
    if (!open()) {
      closed = true;
      return false;
    }
    atEnd = false;
    position = 0;
    if (wasPlaying) {
      playing = false;
    }
    return true;
  }

  /** Plays again from the first frame, for a video that loops. */
  private boolean restart() {
    if (access == Access.RESTART) {
      if (!reopen()) {
        return false;
      }
      setPlaying(true);
      return true;
    }
    stepped = false;
    return stream.seek(0);
  }

  private void startScan() {
    double rateOfFrames = frameRate;
    Thread scan =
        new Thread(
            () -> {
              long start = System.nanoTime();
              long[] times = VideoBackends.scanFrameTimes(location.file(), () -> closed);
              FrameIndex frames = FrameIndex.of(times, rateOfFrames);
              if (frames != null && !closed) {
                LOGGER.debug(
                    "Index of {}: {} frames in {} ms",
                    location.file().getFileName(),
                    frames.size(),
                    (System.nanoTime() - start) / MILLI);
                requests.add(
                    () -> {
                      index = frames;
                      if (stream.duration() <= 0) {
                        duration = frames.end();
                      }
                      listener.stateChanged();
                    });
              }
            },
            "video-index"); // NON-NLS
    scan.setDaemon(true);
    scan.setPriority(Thread.MIN_PRIORITY);
    scan.start();
  }

  /** Waits for the time of the next frame of a stream that carries no time. */
  private void pace() throws InterruptedException {
    if (!paced) {
      return;
    }
    long now = System.nanoTime();
    long period = (long) (SECOND / (frameRate * rate));
    if (nextFrameDue == 0 || now - nextFrameDue > 4 * period) {
      nextFrameDue = now;
    }
    long wait = nextFrameDue - now;
    if (wait > 0) {
      TimeUnit.NANOSECONDS.sleep(wait);
    }
    nextFrameDue += period;
  }

  private void doSeek(long nanos) {
    FrameIndex frames = index;
    if (access == Access.INDEXED || (access == Access.APPROXIMATE && (frames == null || playing))) {
      long target = nanos;
      if (access == Access.APPROXIMATE && duration > 0) {
        target = Math.clamp(nanos, 0L, Math.max(0L, duration - LATE_LANDING));
      }
      if (stream.seek(target)) {
        atEnd = false;
        stepped = false;
        stepFrom = -1;
        // A playing stream goes on from the new place; a suspended one shows the frame there
        still = !playing;
      }
    } else if (frames != null) {
      boolean wasPlaying = playing;
      setPlaying(false);
      goToFrame(frames.frameAt(nanos));
      if (wasPlaying) {
        setPlaying(true);
      }
    }
  }

  /** Shows this frame of a suspended stream, whatever the way to reach it. */
  private void goToFrame(long frame) {
    FrameIndex frames = index;
    if (access == Access.INDEXED) {
      // The middle of the frame: a seek shows the frame that covers its time
      doSeek((long) ((frame + 0.5) * SECOND / frameRate));
      return;
    }
    if (frames == null) {
      return;
    }
    int target = (int) Math.clamp(frame, 0, frames.size() - 1L);
    boolean reached = access == Access.RESTART ? restartTo(target) : runUpTo(frames, target);
    if (reached) {
      atEnd = false;
      still = false;
      pendingSteps = 0;
      if (access == Access.RESTART) {
        frameNumber = target;
        position = frames.time(target);
      }
      stepped = true;
      publish();
    }
  }

  /** Lands a little before the frame, then steps forward to it. */
  private boolean runUpTo(FrameIndex frames, int target) {
    long time = frames.time(target);
    for (long runUp : RUN_UPS) {
      long start = runUp == Long.MAX_VALUE ? 0 : Math.max(0, time - runUp);
      if (!stream.seek(start)) {
        return false;
      }
      long landed = readStill();
      if (landed < 0) {
        return false;
      }
      int at = frames.nearest(landed);
      if (at == target) {
        return true;
      }
      if (at < target) {
        return stream.stepForward(target - at) && readStill() >= 0; // NOSONAR frame numbers
      }
      if (start == 0) {
        break;
      }
    }
    return false;
  }

  /** Steps forward to the frame, from the current one or from the start when it is behind. */
  private boolean restartTo(int target) {
    if (target < frameNumber || atEnd) {
      if (!reopen() || readStill() < 0) {
        return false;
      }
    }
    if (target == frameNumber) {
      return true;
    }
    return stream.stepForward(target - frameNumber) && readStill() >= 0;
  }

  /** Reads the frame a suspended stream stays on, without showing it. */
  private long readStill() {
    for (int i = 0; i < STILL_TRIES && !closed; i++) {
      if (readFrame(true, 50 * MILLI, false)) {
        return position;
      }
      if (stream.ended()) {
        return -1;
      }
    }
    return -1;
  }

  private void setPlaying(boolean play) {
    if (playing != play) {
      playing = play;
      // The frame a suspended stream stays on comes once more when it plays again
      duplicate = play;
      int dropped = stream.setPlaying(play);
      if (!play && !atEnd) {
        // Show the frame the stream stopped on: the next step starts from it
        if (access == Access.RESTART) {
          frameNumber += dropped;
        }
        pendingSteps = 1;
        still = true;
      }
      listener.stateChanged();
    }
  }

  private boolean readFrame(boolean suspended, long timeout, boolean show) {
    int back = front == 0 ? 1 : 0;
    // Only a playing video drops frames: a frame asked for by a step or a seek is always shown
    boolean copy = suspended || !show || listener.readyForFrame();
    long time = stream.readFrame(copy ? pixels[back] : null, suspended, timeout);
    if (time < 0) {
      return false;
    }
    if (stepFrom >= 0) {
      if (suspended && time <= stepFrom && System.nanoTime() < stepDeadline) {
        // The frame held before the step: the one of the step is still to come
        return false;
      }
      stepFrom = -1;
    }
    if (copy) {
      written = back;
    }
    if (access == Access.RESTART) {
      if (suspended) {
        frameNumber += pendingSteps;
      } else if (!duplicate) {
        frameNumber++;
      }
      FrameIndex frames = index;
      position =
          frames != null
              ? frames.time((int) frameNumber)
              : (long) (frameNumber * SECOND / frameRate);
    } else {
      position = time;
    }
    pendingSteps = 0;
    duplicate = false;
    if (show && copy) {
      publish();
    }
    return true;
  }

  private void publish() {
    if (written >= 0) {
      front = written;
      listener.frameReady();
    }
  }
}
