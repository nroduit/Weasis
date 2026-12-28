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

import java.util.Arrays;

/**
 * The timing of one cine loop: which frame is due at a position of the media time. A loop is a
 * sequence of steps played again and again, a step showing one frame for its duration. Played as a
 * loop, the steps are the frames of the range in order; played as a sweep, they go to the last
 * frame and come back, the two ends being shown once per turn.
 *
 * <p>The object is immutable and holds no clock: the position is given by the caller, in
 * milliseconds of the media (the wall time multiplied by the rate factor of the player).
 */
public final class CineTimeline {

  /** The rate used when nothing else gives one, in frames per second. */
  public static final double DEFAULT_RATE = 20.0;

  /** The lowest rate taken from an object or from the user, in frames per second. */
  public static final double MIN_RATE = 0.5;

  /** The highest rate taken from an object or from the user, in frames per second. */
  public static final double MAX_RATE = 120.0;

  private final int count;
  private final int first;
  private final int last;
  private final boolean sweep;
  // The duration of each frame of the series in milliseconds, null for a constant rate
  private final double[] frameMs;
  private final double constantMs;
  // The end time of each step from the start of a turn, null for a constant rate
  private final double[] stepEnds;
  private final double turnMs;

  private CineTimeline(
      int count, int first, int last, boolean sweep, double[] frameMs, double constantMs) {
    this.count = Math.max(count, 1);
    int lo = Math.clamp(first, 0, this.count - 1);
    int hi = Math.clamp(last, 0, this.count - 1);
    this.first = Math.min(lo, hi);
    this.last = Math.max(lo, hi);
    this.sweep = sweep;
    this.frameMs = frameMs;
    this.constantMs = constantMs;
    int steps = steps();
    if (frameMs == null) {
      this.stepEnds = null;
      this.turnMs = steps * constantMs;
    } else {
      this.stepEnds = new double[steps];
      double sum = 0;
      for (int i = 0; i < steps; i++) {
        sum += frameMs[frameOfStep(i)];
        stepEnds[i] = sum;
      }
      this.turnMs = sum;
    }
  }

  /**
   * A loop at a constant rate over all the frames.
   *
   * @param count the number of frames
   * @param rate the frames per second; a value outside {@link #MIN_RATE} – {@link #MAX_RATE} is
   *     replaced by {@link #DEFAULT_RATE}
   */
  public static CineTimeline constant(int count, double rate) {
    return new CineTimeline(count, 0, count - 1, false, null, 1000.0 / validRate(rate));
  }

  /**
   * A loop where each frame has its own duration.
   *
   * @param durationsMs the time each frame stays on screen, in milliseconds, one value per frame; a
   *     value that is not positive takes the mean of the others
   */
  public static CineTimeline variable(double[] durationsMs) {
    double sum = 0;
    int valid = 0;
    for (double d : durationsMs) {
      if (d > 0 && Double.isFinite(d)) {
        sum += d;
        valid++;
      }
    }
    if (valid == 0) {
      return constant(durationsMs.length, DEFAULT_RATE);
    }
    double mean = sum / valid;
    double[] copy = new double[durationsMs.length];
    for (int i = 0; i < copy.length; i++) {
      double d = durationsMs[i];
      copy[i] = d > 0 && Double.isFinite(d) ? d : mean;
    }
    return new CineTimeline(copy.length, 0, copy.length - 1, false, copy, mean);
  }

  /** Whether the rate is one this class accepts from an object or from the user. */
  public static boolean isValidRate(double rate) {
    return Double.isFinite(rate) && rate >= MIN_RATE && rate <= MAX_RATE;
  }

  private static double validRate(double rate) {
    return isValidRate(rate) ? rate : DEFAULT_RATE;
  }

  /** The same timing played forth and back, or as a loop. */
  public CineTimeline withSweep(boolean sweeping) {
    return sweeping == sweep
        ? this
        : new CineTimeline(count, first, last, sweeping, frameMs, constantMs);
  }

  /**
   * The same timing bounded to a range of frames, from 0. The bounds are kept inside the frames and
   * put in order.
   */
  public CineTimeline withRange(int firstFrame, int lastFrame) {
    return new CineTimeline(count, firstFrame, lastFrame, sweep, frameMs, constantMs);
  }

  /**
   * The same timing for another number of frames (a series still being received): the range follows
   * the end when it reached it, the durations of the new frames take the mean.
   */
  public CineTimeline withCount(int frames) {
    if (frames == count) {
      return this;
    }
    int n = Math.max(frames, 1);
    double[] durations = frameMs;
    if (durations != null) {
      durations = Arrays.copyOf(frameMs, n);
      for (int i = frameMs.length; i < n; i++) {
        durations[i] = constantMs;
      }
    }
    int end = last == count - 1 ? n - 1 : last;
    return new CineTimeline(n, first, end, sweep, durations, constantMs);
  }

  /** The number of frames of the series. */
  public int count() {
    return count;
  }

  /** The first frame played, from 0. */
  public int first() {
    return first;
  }

  /** The last frame played, from 0. */
  public int last() {
    return last;
  }

  public boolean isSweep() {
    return sweep;
  }

  /** Whether the range holds the whole series. */
  public boolean isWholeRange() {
    return first == 0 && last == count - 1;
  }

  /** The number of frames of the range. */
  public int length() {
    return last - first + 1;
  }

  /** The number of steps of one turn. */
  public int steps() {
    int n = length();
    return sweep && n > 2 ? 2 * n - 2 : n;
  }

  /** The duration of one turn in milliseconds. */
  public double turnMs() {
    return turnMs;
  }

  /** The mean rate of the loop, in frames per second. */
  public double rate() {
    return turnMs <= 0 ? DEFAULT_RATE : 1000.0 * steps() / turnMs;
  }

  /** The shortest time a frame stays on screen, in milliseconds. */
  public double shortestFrameMs() {
    if (frameMs == null) {
      return constantMs;
    }
    double min = Double.MAX_VALUE;
    for (int i = first; i <= last; i++) {
      min = Math.min(min, frameMs[i]);
    }
    return min;
  }

  /** The frame a step shows, from 0. */
  public int frameOfStep(int step) {
    int n = length();
    int s = Math.floorMod(step, steps());
    return first + (s < n ? s : 2 * n - 2 - s);
  }

  /**
   * The step due at a position of the media time.
   *
   * @param positionMs the media time in milliseconds, of any sign and size: it is taken modulo the
   *     turn
   * @return the step, from 0 to {@link #steps()} − 1
   */
  public int stepAt(double positionMs) {
    int steps = steps();
    if (steps <= 1 || turnMs <= 0) {
      return 0;
    }
    double p = positionMs % turnMs;
    if (p < 0) {
      p += turnMs;
    }
    if (stepEnds == null) {
      return Math.min((int) (p / constantMs), steps - 1);
    }
    int found = Arrays.binarySearch(stepEnds, p);
    // An exact end time belongs to the next step
    int step = found >= 0 ? found + 1 : -found - 1;
    return Math.min(step, steps - 1);
  }

  /** The frame due at a position of the media time, from 0. */
  public int frameAt(double positionMs) {
    return frameOfStep(stepAt(positionMs));
  }

  /** The media time at which a step starts, within the first turn. */
  public double startOfStep(int step) {
    int s = Math.floorMod(step, steps());
    if (stepEnds == null) {
      return s * constantMs;
    }
    return s == 0 ? 0 : stepEnds[s - 1];
  }

  /**
   * The step that shows a frame. A frame outside the range gives the first step; in a sweep the way
   * back is chosen when {@code backward} is true and the frame is not one of the two ends.
   */
  public int stepOfFrame(int frame, boolean backward) {
    if (frame < first || frame > last) {
      return 0;
    }
    int offset = frame - first;
    int n = length();
    if (backward && sweep && n > 2 && offset > 0 && offset < n - 1) {
      return 2 * n - 2 - offset;
    }
    return offset;
  }

  /** Whether a step belongs to the way back of a sweep. */
  public boolean isBackward(int step) {
    return Math.floorMod(step, steps()) >= length();
  }
}
