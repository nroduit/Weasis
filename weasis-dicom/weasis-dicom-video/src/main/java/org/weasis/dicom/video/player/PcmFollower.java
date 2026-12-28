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

import java.util.function.LongSupplier;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Plays the sound track of a video whose stream keeps the time itself (see {@link
 * PacedVideoStream}). A thread writes the samples of a {@link PcmSource} to the sound output of
 * Java, following the clock of the picture: the sound is read from the time the picture is at,
 * waits when it is ahead (also where the track comes out after the time it was moved to), and is
 * read again from the time of the picture when the two are apart (after a seek, or a picture that
 * was late).
 *
 * <p>The sound is the follower: the picture never waits for it. The two stay within about a tenth
 * of a second.
 */
public final class PcmFollower implements AutoCloseable {
  private static final Logger LOGGER = LoggerFactory.getLogger(PcmFollower.class);

  private static final long MILLI = 1_000_000L;

  /** Sound is written this long before its time, to cover the delay of the output. */
  private static final long LEAD = 60 * MILLI;

  /** Apart by more than this, the sound is read again from the time of the picture. */
  private static final long APART = 300 * MILLI;

  /**
   * A track moved to a time may come out this long after it (a program stream is entered at a
   * pack): its sound then waits for the picture instead of being asked again.
   */
  private static final long LANDING = 2000 * MILLI;

  /** The output keeps about this much sound ahead: what is heard after the picture stops. */
  private static final int OUTPUT_MILLIS = 120;

  private final PcmSource source;
  private final LongSupplier clock;
  private final SourceDataLine line;
  private final int frameBytes;
  private final Thread thread;

  private volatile boolean muted = true;
  private volatile double volume = 1.0;
  private volatile boolean closed;

  /**
   * @param source the track; it is closed by the thread of this follower, or here when the sound
   *     output cannot be opened
   * @param clock the time of the picture in nanoseconds while it plays at the speed of the
   *     recording, -1 otherwise
   * @throws Exception when the computer has no sound output for this track
   */
  public PcmFollower(PcmSource source, LongSupplier clock) throws Exception {
    this.source = source;
    this.clock = clock;
    SourceDataLine output = null;
    try {
      int channels = source.channels();
      int rate = source.sampleRate();
      if (channels < 1 || rate <= 0) {
        throw new IllegalStateException("sound of " + channels + " channels"); // NON-NLS
      }
      frameBytes = 2 * channels;
      AudioFormat format = new AudioFormat(rate, 16, channels, true, false);
      output = AudioSystem.getSourceDataLine(format);
      output.open(format, rate * OUTPUT_MILLIS / 1000 * frameBytes);
    } catch (Exception | Error e) {
      if (output != null) {
        output.close();
      }
      source.close();
      throw e;
    }
    line = output;
    thread = new Thread(this::run, "weasis-video-sound"); // NON-NLS
    thread.setDaemon(true);
    thread.start();
  }

  public void setMuted(boolean mute) {
    muted = mute;
  }

  /** Sets how loud the sound is, from 0 to 1. */
  public void setVolume(double level) {
    volume = Math.clamp(level, 0.0, 1.0);
  }

  /** What the thread does next with the track. */
  enum Next {
    MOVE,
    WAIT,
    READ,
    WRITE
  }

  /**
   * Tells what to do with the sound against the time of the picture.
   *
   * @param at time of the sound read last, or -1 when the track must first go to the picture
   * @param now time of the picture
   * @param held whether the sound read last is kept for its time, not written yet
   */
  static Next next(long at, long now, boolean held) {
    if (at < 0 || now - at > APART || at - now > (held ? LANDING : APART)) {
      return Next.MOVE;
    }
    if (at - now > LEAD) {
      return Next.WAIT;
    }
    return held ? Next.WRITE : Next.READ;
  }

  private void run() {
    // The time of the sound read last, or -1 when the track must first go to the picture
    long at = -1;
    // Sound read ahead of the picture and kept for its time, with the clock when it was read
    boolean held = false;
    long heldNow = 0;
    long heldWall = 0;
    boolean sounding = false;
    PcmSource.Chunk chunk = new PcmSource.Chunk();
    long sampleRate = (long) line.getFormat().getSampleRate();
    try {
      while (!closed) {
        long now = muted ? -1 : clock.getAsLong();
        if (now < 0) {
          if (sounding) {
            line.stop();
            line.flush();
            sounding = false;
          }
          at = -1;
          held = false;
          Thread.sleep(10);
          continue;
        }
        if (held && Math.abs(now - heldNow - (System.nanoTime() - heldWall)) > APART / 2) {
          // The picture went elsewhere while the sound waited for it
          at = -1;
        }
        Next next = next(at, now, held);
        if (next == Next.MOVE) {
          line.flush();
          if (held && at >= 0) {
            // The track came out far after the time asked: it is not asked at every turn
            Thread.sleep(50);
          }
          held = false;
          if (!source.moveTo(now)) {
            Thread.sleep(50);
            continue;
          }
          at = now;
          next = Next.READ;
        }
        if (next == Next.WAIT) {
          Thread.sleep(Math.min(20, (at - now - LEAD) / MILLI + 1));
          continue;
        }
        if (next == Next.READ) {
          chunk.count = 0;
          long time = source.read(chunk);
          if (time < 0) {
            // The end of the track, or a gap: wait for the picture to go elsewhere
            Thread.sleep(20);
            continue;
          }
          at = time;
          if (at < now - APART / 2) {
            // Sound from before the picture, after the track went to a key position: pass it
            continue;
          }
          if (at - now > LEAD) {
            // Sound from after the picture, where the track came out or after a gap: keep it
            held = true;
            heldNow = now;
            heldWall = System.nanoTime();
            continue;
          }
        }
        held = false;
        int count = chunk.count / frameBytes * frameBytes;
        scale(chunk.bytes, count, volume);
        if (!sounding) {
          line.start();
          sounding = true;
        }
        line.write(chunk.bytes, 0, count);
        at += count / frameBytes * 1_000_000_000L / sampleRate;
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    } catch (Throwable e) {
      LOGGER.error("Playing the sound of the video", e);
    } finally {
      line.stop();
      line.close();
      source.close();
    }
  }

  /** Makes samples of 16 bits, low byte first, louder or softer. */
  static void scale(byte[] samples, int count, double level) {
    if (level >= 1.0) {
      return;
    }
    int factor = (int) Math.round(level * 256);
    for (int i = 0; i + 1 < count; i += 2) {
      int value = ((samples[i + 1] << 8) | (samples[i] & 0xFF)) * factor >> 8;
      samples[i] = (byte) value;
      samples[i + 1] = (byte) (value >> 8);
    }
  }

  /** Stops the sound; the thread releases the track and the output. */
  @Override
  public void close() {
    closed = true;
    thread.interrupt();
  }
}
