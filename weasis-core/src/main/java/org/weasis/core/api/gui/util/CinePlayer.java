/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.api.gui.util;

/**
 * The cine state of one view: playing or not, the timing of its loop, the rate factor of the user
 * and the frame it reached. A player has no timer: the {@link CineClock} of its viewer gives it the
 * time and asks which frame is due.
 *
 * <p>A loop follows the clock: the frame due is computed from the time elapsed, so a view that
 * cannot keep the rate skips frames instead of playing slower. With {@link #setEveryFrame(boolean)}
 * the player shows each frame in turn and slows down instead.
 *
 * <p>Times are in nanoseconds of a monotonic clock and given by the caller; the class is used from
 * one thread (the event dispatch thread).
 */
public final class CinePlayer {

  private static final long RATE_WINDOW_NANOS = 1_000_000_000L;
  private static final double NANOS_PER_MS = 1_000_000.0;

  private CineTimeline nominal;
  private CineTimeline timeline;
  private Boolean userSweep;
  private int[] userRange;
  private double factor = 1.0;
  private boolean everyFrame;
  private boolean running;
  private boolean suspended;

  // The media position (ms) at baseNanos: the position at a time t is
  // basePosition + (t - baseNanos) * factor
  private long baseNanos;
  private double basePosition;
  private int shownStep;
  // A frame asked for and not shown yet (still decoding), -1 when none
  private int pendingStep = -1;

  private long windowStart;
  private long windowFirst;
  private long windowLast;
  private int windowFrames;
  private double reachedRate;

  public CinePlayer(CineTimeline timeline) {
    this.nominal = timeline;
    this.timeline = timeline;
  }

  public CineTimeline getTimeline() {
    return timeline;
  }

  public boolean isRunning() {
    return running;
  }

  /** Whether the player runs but waits for its view to be showing again. */
  public boolean isSuspended() {
    return running && suspended;
  }

  /** The factor applied to the rate of the object, 1.0 for the nominal rate. */
  public double getFactor() {
    return factor;
  }

  public boolean isEveryFrame() {
    return everyFrame;
  }

  public void setEveryFrame(boolean everyFrame) {
    this.everyFrame = everyFrame;
  }

  /** The rate asked for, in frames per second: the mean rate of the loop times the factor. */
  public double getRate() {
    return timeline.rate() * factor;
  }

  /**
   * The rate reached during the last second, in frames per second; 0 when the player does not run
   * or has not played for a second yet.
   */
  public double getReachedRate() {
    return running ? reachedRate : 0.0;
  }

  /** The step of its loop the player showed last, from 0. */
  public int getStep() {
    return shownStep;
  }

  /**
   * Puts the loop at a step given by another loop (linked loops), keeping it running; the step is
   * taken modulo the steps of this loop.
   */
  public void moveToStep(long step, long nowNanos) {
    shownStep = (int) Math.floorMod(step, (long) timeline.steps());
    pendingStep = -1;
    rebase(nowNanos);
  }

  /** The frame the player showed last, from 0. */
  public int getFrame() {
    return timeline.frameOfStep(shownStep);
  }

  /**
   * Starts from a frame. A frame outside the range of the loop starts at the first frame of the
   * range.
   */
  public void start(int frame, long nowNanos) {
    shownStep = timeline.stepOfFrame(frame, false);
    rebase(nowNanos);
    pendingStep = -1;
    running = true;
    suspended = false;
    windowStart = nowNanos;
    windowLast = nowNanos;
    windowFrames = 0;
    reachedRate = 0;
  }

  public void stop() {
    running = false;
    suspended = false;
    pendingStep = -1;
  }

  /** Holds the loop at its frame while its view is hidden. */
  public void suspend() {
    if (running) {
      suspended = true;
      pendingStep = -1;
    }
  }

  /** Goes on from the frame reached, without a jump for the time spent suspended. */
  public void resume(long nowNanos) {
    if (running && suspended) {
      suspended = false;
      rebase(nowNanos);
      windowStart = nowNanos;
      windowLast = nowNanos;
      windowFrames = 0;
    }
  }

  /** Changes the rate factor; a running loop goes on from the frame it shows. */
  public void setFactor(double factor, long nowNanos) {
    if (factor > 0 && Double.isFinite(factor)) {
      this.factor = factor;
      rebase(nowNanos);
    }
  }

  /**
   * Changes the timing (sweep, range, number of frames); a running loop goes on from the frame it
   * shows, or from the first frame of the new range when that frame is outside.
   */
  private void setTimeline(CineTimeline newTimeline, long nowNanos) {
    int frame = getFrame();
    boolean backward = timeline.isBackward(shownStep);
    this.timeline = newTimeline;
    shownStep = newTimeline.stepOfFrame(frame, backward);
    pendingStep = -1;
    rebase(nowNanos);
  }

  /**
   * The frame to show now, from 0. While a frame asked before is not shown yet (see {@link
   * #shown}), the same frame is returned: the latest frame wins only once the previous one is on
   * screen, which keeps a slow view moving.
   */
  public int frameDue(long nowNanos) {
    if (!running || suspended) {
      return getFrame();
    }
    updateRate(nowNanos);
    if (pendingStep < 0) {
      double position = basePosition + (nowNanos - baseNanos) / NANOS_PER_MS * factor;
      int due = timeline.stepAt(position);
      if (due == shownStep) {
        return getFrame();
      }
      if (everyFrame) {
        due = Math.floorMod(shownStep + 1, timeline.steps());
      }
      pendingStep = due;
    }
    return timeline.frameOfStep(pendingStep);
  }

  /** Tells that the frame returned by {@link #frameDue} is on screen. */
  public void shown(long nowNanos) {
    if (pendingStep < 0) {
      return;
    }
    shownStep = pendingStep;
    pendingStep = -1;
    if (everyFrame) {
      // The clock restarts at the frame shown: a slow view plays slower, it does not skip
      rebase(nowNanos);
    }
    windowFrames++;
    if (windowFrames == 1) {
      windowFirst = nowNanos;
    }
    windowLast = nowNanos;
    updateRate(nowNanos);
  }

  /**
   * The rate is the one between the first and the last frame shown in the window, so that it does
   * not depend on where the window starts between two frames.
   */
  private void updateRate(long nowNanos) {
    if (nowNanos - windowStart < RATE_WINDOW_NANOS) {
      return;
    }
    if (windowFrames >= 2 && windowLast > windowFirst) {
      reachedRate = (windowFrames - 1) * 1e9 / (windowLast - windowFirst);
      // The last frame of this window is the first of the next one
      windowFrames = 1;
      windowFirst = windowLast;
    } else if (windowFrames < 2 && nowNanos - windowLast >= 2 * RATE_WINDOW_NANOS) {
      reachedRate = windowFrames == 0 || windowLast == 0 ? 0 : 1e9 / (nowNanos - windowLast);
    }
    windowStart = nowNanos;
  }

  /** The sweep chosen by the user, null to follow the object. */
  public Boolean getUserSweep() {
    return userSweep;
  }

  /** The first and last frame chosen by the user, null to follow the object. */
  public int[] getUserRange() {
    return userRange == null ? null : userRange.clone();
  }

  /**
   * Sets what the user chose over the timing of the object.
   *
   * @param sweep true for forth and back, false for a loop, null to follow the object
   */
  public void setUserSweep(Boolean sweep, long nowNanos) {
    this.userSweep = sweep;
    setNominal(nominal, nowNanos);
  }

  /**
   * Bounds the loop to a range of frames, from 0; null plays the range of the object.
   *
   * @param range the first and the last frame, or null
   */
  public void setUserRange(int[] range, long nowNanos) {
    this.userRange = range == null ? null : range.clone();
    setNominal(nominal, nowNanos);
  }

  /** The timing of the object, before the choices of the user. */
  public CineTimeline getNominal() {
    return nominal;
  }

  /** Takes a new timing of the object and applies the choices of the user to it. */
  public void setNominal(CineTimeline nominalTimeline, long nowNanos) {
    this.nominal = nominalTimeline;
    CineTimeline t = nominalTimeline;
    if (userSweep != null) {
      t = t.withSweep(userSweep);
    }
    if (userRange != null) {
      t = t.withRange(userRange[0], userRange[1]);
    }
    setTimeline(t, nowNanos);
  }

  /**
   * Puts the loop at a frame shown by something else than the player (a linked loop), keeping it
   * running.
   */
  public void moveTo(int frame, long nowNanos) {
    shownStep = timeline.stepOfFrame(frame, timeline.isBackward(shownStep));
    pendingStep = -1;
    rebase(nowNanos);
  }

  private void rebase(long nowNanos) {
    baseNanos = nowNanos;
    basePosition = timeline.startOfStep(shownStep);
  }
}
