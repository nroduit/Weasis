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

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.LongSupplier;
import javax.swing.Timer;

/**
 * The clock of the cine loops of one viewer: a single timer for all the views that play. It runs
 * only while a loop plays; on each tick it asks every running {@link CinePlayer} for the frame due
 * and moves the view when that frame changed. One timer keeps the loops of a layout in step and
 * wakes the event dispatch thread once for all of them.
 *
 * <p>Each view has its own player. Views linked by the scroll synchronization share one: the linked
 * views follow the one that plays, and starting or stopping any of them acts on that player.
 *
 * <p>The clock never queues work: a frame that is not ready (still decoding) is asked for and the
 * view is skipped until it is, then the frame due at that time is taken.
 *
 * <p>All methods are called on the event dispatch thread.
 *
 * @param <V> the type of a view
 */
public final class CineClock<V> {

  /** What the clock needs from the viewer. */
  public interface Driver<V> {

    /**
     * The timing of what a view shows: the frames, the rate and the range of its object.
     *
     * @return the timing, or null when the view has nothing to play
     */
    CineTimeline timeline(V view);

    /** The number of frames the view can show now, 0 when it shows nothing. */
    int frameCount(V view);

    /** The frame the view shows, from 0; −1 when it shows nothing. */
    int frame(V view);

    /** Whether the view is on screen; a loop waits while it is not. */
    boolean isShowing(V view);

    /**
     * Whether a frame can be shown without waiting. When it cannot, the implementation starts
     * getting it ready and the clock asks again at the next tick.
     */
    boolean prepare(V view, int frame);

    /** Shows a frame, from 0. */
    void show(V view, int frame);

    /** Whether the view is the selected one: it leads the loops linked to it. */
    boolean isSelected(V view);

    /** Whether two views are linked by the scroll synchronization. */
    boolean isLinked(V view, V other);

    /** Tells that a view started or stopped playing. */
    void playStateChanged(V view);
  }

  /** How the loops of the views that play are linked, besides the scroll synchronization. */
  public enum Link {
    /** Each loop at its own rate. */
    NONE,
    /**
     * One position for all: each loop shows the same step of its range, at the rate of the selected
     * view. For loops of the same length acquired together (biplane runs).
     */
    FRAME;

    @Override
    public String toString() {
      return name().toLowerCase(java.util.Locale.ROOT);
    }
  }

  private static final int MIN_DELAY_MS = 10;
  private static final int MAX_DELAY_MS = 50;
  private static final long COUNT_CHECK_NANOS = 1_000_000_000L;

  private final Driver<V> driver;
  private final LongSupplier nanoTime;
  private final Map<V, CinePlayer> players = new WeakHashMap<>();
  private final Timer timer;
  private long lastCountCheck;
  private Link link = Link.NONE;
  // Linked loops: the view that leads, the step all the loops are at, and the views paused together
  private V leader;
  private long groupStep;
  private final List<V> pausedGroup = new ArrayList<>();
  private boolean defaultEveryFrame;
  private double defaultFactor = 1.0;

  public CineClock(Driver<V> driver) {
    this(driver, System::nanoTime);
  }

  CineClock(Driver<V> driver, LongSupplier nanoTime) {
    this.driver = driver;
    this.nanoTime = nanoTime;
    this.timer = new Timer(MAX_DELAY_MS, _ -> tick());
    this.timer.setCoalesce(true);
  }

  /** The option <i>play every frame</i> given to the players created from now on. */
  public void setDefaultEveryFrame(boolean everyFrame) {
    this.defaultEveryFrame = everyFrame;
  }

  /** The rate factor given to the players created from now on. */
  public void setDefaultFactor(double factor) {
    if (factor > 0 && Double.isFinite(factor)) {
      this.defaultFactor = factor;
    }
  }

  public Link getLink() {
    return link;
  }

  /** Links the loops that play, or lets each one go at its own rate again. */
  public void setLink(Link link) {
    this.link = link == null ? Link.NONE : link;
    leader = null;
    pausedGroup.clear();
    long now = now();
    for (CinePlayer p : players.values()) {
      if (p.isRunning()) {
        // Each loop goes on from the frame it shows
        p.moveToStep(p.getStep(), now);
      }
    }
  }

  /** The current time of the clock, in nanoseconds. */
  public long now() {
    return nanoTime.getAsLong();
  }

  /**
   * The player of a view, created with the timing of what the view shows.
   *
   * @return the player, or null when the view has nothing to play
   */
  public CinePlayer player(V view) {
    if (view == null) {
      return null;
    }
    CinePlayer player = players.get(view);
    if (player == null) {
      CineTimeline timeline = driver.timeline(view);
      if (timeline == null) {
        return null;
      }
      player = new CinePlayer(timeline);
      player.setEveryFrame(defaultEveryFrame);
      player.setFactor(defaultFactor, now());
      players.put(view, player);
    }
    return player;
  }

  /** The player of a view when it has one, without creating it. */
  public CinePlayer existingPlayer(V view) {
    return view == null ? null : players.get(view);
  }

  /**
   * The view whose player moves a view: the view itself when its player runs, else a view linked to
   * it by the scroll synchronization whose player runs.
   *
   * @return the view, or null when nothing plays the view
   */
  public V playingView(V view) {
    if (view == null) {
      return null;
    }
    CinePlayer own = players.get(view);
    if (own != null && own.isRunning()) {
      return view;
    }
    for (Map.Entry<V, CinePlayer> entry : players.entrySet()) {
      V other = entry.getKey();
      if (other != view && entry.getValue().isRunning() && driver.isLinked(other, view)) {
        return other;
      }
    }
    return null;
  }

  /** Whether a view plays, by its own player or by the one of a linked view. */
  public boolean isPlaying(V view) {
    return playingView(view) != null;
  }

  /** Whether the player of this very view runs. */
  public boolean isPlayer(V view) {
    CinePlayer own = existingPlayer(view);
    return own != null && own.isRunning();
  }

  /** Whether any loop runs. */
  public boolean isAnyPlaying() {
    for (CinePlayer p : players.values()) {
      if (p.isRunning()) {
        return true;
      }
    }
    return false;
  }

  /** The views whose player runs. */
  public List<V> playingViews() {
    List<V> list = new ArrayList<>();
    for (Map.Entry<V, CinePlayer> entry : players.entrySet()) {
      if (entry.getValue().isRunning()) {
        list.add(entry.getKey());
      }
    }
    return list;
  }

  /**
   * Starts the loop of a view from the frame it shows. Nothing happens when the view already plays,
   * by itself or by a linked view, or when it has fewer than two frames.
   *
   * @return true when the view plays after the call
   */
  public boolean start(V view) {
    if (link != Link.NONE && pausedGroup.contains(view)) {
      // Linked loops resume as one
      List<V> group = List.copyOf(pausedGroup);
      pausedGroup.clear();
      boolean started = false;
      for (V member : group) {
        started |= startOne(member) && member == view;
      }
      return started;
    }
    pausedGroup.clear();
    return startOne(view);
  }

  private boolean startOne(V view) {
    if (isPlaying(view)) {
      CinePlayer own = players.get(view);
      if (own != null && own.isRunning() && own.getFrame() != driver.frame(view)) {
        // The view was moved under its loop (a layout hung again): the loop goes on from there
        own.start(driver.frame(view), now());
      }
      return true;
    }
    CinePlayer player = player(view);
    if (player == null) {
      return false;
    }
    CineTimeline nominal = driver.timeline(view);
    if (nominal == null) {
      return false;
    }
    long now = now();
    player.setNominal(nominal, now);
    if (player.getTimeline().length() < 2) {
      return false;
    }
    int frame = driver.frame(view);
    player.start(frame, now);
    if (player.getFrame() != frame) {
      // The view stands outside the range of the loop: it goes to its first frame
      driver.show(view, player.getFrame());
    }
    adjustTimer();
    driver.playStateChanged(view);
    return true;
  }

  /**
   * Stops the loop that plays a view: its own, or the one of a linked view. Linked loops pause as
   * one.
   */
  public void stop(V view) {
    V playing = playingView(view);
    if (playing == null) {
      return;
    }
    if (link != Link.NONE) {
      List<V> group = playingViews();
      pausedGroup.clear();
      pausedGroup.addAll(group);
      for (V member : group) {
        stopOne(member);
      }
    } else {
      stopOne(playing);
    }
  }

  private void stopOne(V playing) {
    CinePlayer player = players.get(playing);
    if (player != null && player.isRunning()) {
      player.stop();
      adjustTimer();
      driver.playStateChanged(playing);
    }
  }

  /** Plays the view when it stands still, pauses it on its frame otherwise. */
  public void toggle(V view) {
    if (isPlaying(view)) {
      stop(view);
    } else {
      start(view);
    }
  }

  /** Starts every view of the collection that has more than one frame. */
  public void startAll(Collection<? extends V> views) {
    for (V view : views) {
      start(view);
    }
  }

  /** Stops every loop of the collection. */
  public void stopAll(Collection<? extends V> views) {
    for (V view : views) {
      stop(view);
    }
  }

  /** Stops every loop. */
  public void stopAll() {
    for (V view : playingViews()) {
      stopOne(view);
    }
    pausedGroup.clear();
  }

  /** Forgets the player of a view: its series changed or the view is gone. */
  public void release(V view) {
    pausedGroup.remove(view);
    CinePlayer player = players.remove(view);
    if (player != null && player.isRunning()) {
      player.stop();
      adjustTimer();
      driver.playStateChanged(view);
    }
  }

  /**
   * Gives the loop of a group of linked views to the view that becomes selected, so that the
   * selected view is the one that plays and the others follow it as they follow a scroll.
   */
  public void selected(V view) {
    V playing = playingView(view);
    if (playing == null || playing == view) {
      return;
    }
    CinePlayer from = players.get(playing);
    CinePlayer to = player(view);
    if (to == null) {
      return;
    }
    from.stop();
    long now = now();
    to.setEveryFrame(from.isEveryFrame());
    to.setFactor(from.getFactor(), now);
    to.setUserSweep(from.getUserSweep(), now);
    if (to.getTimeline().length() >= 2) {
      to.start(driver.frame(view), now);
    }
    adjustTimer();
    driver.playStateChanged(playing);
    driver.playStateChanged(view);
  }

  /** Changes the rate factor of the player of a view. */
  public void setFactor(V view, double factor) {
    CinePlayer player = player(view);
    if (player != null) {
      player.setFactor(factor, now());
      adjustTimer();
    }
  }

  /** Takes again the timing of what a view shows, after a change of its content. */
  public void refresh(V view) {
    CinePlayer player = existingPlayer(view);
    if (player != null) {
      CineTimeline nominal = driver.timeline(view);
      if (nominal == null) {
        release(view);
      } else {
        player.setNominal(nominal, now());
        adjustTimer();
      }
    }
  }

  /** Sets the timer to the shortest period the running loops need, or stops it. */
  public void adjustTimer() {
    double shortest = Double.MAX_VALUE;
    for (CinePlayer p : players.values()) {
      if (p.isRunning()) {
        shortest = Math.min(shortest, p.getTimeline().shortestFrameMs() / p.getFactor());
      }
    }
    if (shortest == Double.MAX_VALUE) {
      timer.stop();
      return;
    }
    // Half the frame period: a frame is then shown at most half a period late
    int delay = (int) Math.clamp(shortest / 2.0, MIN_DELAY_MS, MAX_DELAY_MS);
    if (timer.getDelay() != delay) {
      timer.setDelay(delay);
    }
    if (!timer.isRunning()) {
      timer.setInitialDelay(delay);
      timer.start();
    }
  }

  void tick() {
    long now = now();
    boolean checkCount = now - lastCountCheck >= COUNT_CHECK_NANOS;
    if (checkCount) {
      lastCountCheck = now;
    }
    // A copy: showing a frame may release a player
    List<Map.Entry<V, CinePlayer>> running = new ArrayList<>();
    for (Map.Entry<V, CinePlayer> entry : players.entrySet()) {
      if (entry.getValue().isRunning()) {
        running.add(Map.entry(entry.getKey(), entry.getValue()));
      }
    }
    if (link == Link.NONE || running.size() < 2) {
      leader = null;
      for (Map.Entry<V, CinePlayer> entry : running) {
        if (entry.getValue().isRunning()) {
          step(entry.getKey(), entry.getValue(), now, checkCount);
        }
      }
      return;
    }
    tickLinked(running, now, checkCount);
  }

  /**
   * Linked loops: the selected view leads at its rate (the first one that shows when it does not
   * play), and each other loop shows the same step of its own range.
   */
  private void tickLinked(List<Map.Entry<V, CinePlayer>> running, long now, boolean checkCount) {
    Map.Entry<V, CinePlayer> lead = null;
    Map.Entry<V, CinePlayer> previous = null;
    Map.Entry<V, CinePlayer> first = null;
    for (Map.Entry<V, CinePlayer> entry : running) {
      V view = entry.getKey();
      if (!driver.isShowing(view)) {
        continue;
      }
      if (first == null) {
        first = entry;
      }
      if (view == leader) {
        previous = entry;
      }
      if (driver.isSelected(view)) {
        lead = entry;
      }
    }
    if (lead == null) {
      lead = previous != null ? previous : first;
    }
    if (lead == null) {
      for (Map.Entry<V, CinePlayer> entry : running) {
        entry.getValue().suspend();
      }
      return;
    }
    CinePlayer leadPlayer = lead.getValue();
    if (lead.getKey() != leader) {
      leader = lead.getKey();
      groupStep = leadPlayer.getStep();
      // The new leader goes on from the frame it shows, at its own rate from now
      leadPlayer.moveToStep(groupStep, now);
    }
    int before = leadPlayer.getStep();
    step(lead.getKey(), leadPlayer, now, checkCount);
    if (!leadPlayer.isRunning()) {
      return; // the group paused with its leader
    }
    groupStep += Math.floorMod(leadPlayer.getStep() - before, leadPlayer.getTimeline().steps());
    for (Map.Entry<V, CinePlayer> entry : running) {
      V view = entry.getKey();
      CinePlayer player = entry.getValue();
      if (entry == lead || !player.isRunning()) {
        continue;
      }
      if (!driver.isShowing(view)) {
        player.suspend();
        continue;
      }
      if (player.isSuspended()) {
        player.resume(now);
      }
      int actual = driver.frame(view);
      if (actual != player.getFrame()) {
        stop(view); // a step by hand pauses the group
        return;
      }
      CineTimeline timeline = player.getTimeline();
      int target = timeline.frameOfStep((int) Math.floorMod(groupStep, (long) timeline.steps()));
      if (target != actual && driver.prepare(view, target)) {
        driver.show(view, target);
        if (player.isRunning()) {
          player.moveToStep(groupStep, now);
        }
      }
    }
  }

  private void step(V view, CinePlayer player, long now, boolean checkCount) {
    if (!driver.isShowing(view)) {
      player.suspend();
      return;
    }
    if (player.isSuspended()) {
      player.resume(now);
    }
    if (checkCount) {
      int count = driver.frameCount(view);
      if (count < 2) {
        stop(view);
        return;
      }
      if (count != player.getTimeline().count()) {
        player.setNominal(player.getNominal().withCount(count), now);
      }
    }
    int actual = driver.frame(view);
    if (actual != player.getFrame()) {
      // Something else moved the view (a step by hand): this loop pauses where the view is
      stop(view);
      return;
    }
    int due = player.frameDue(now);
    if (due == actual) {
      return;
    }
    if (!driver.prepare(view, due)) {
      return;
    }
    driver.show(view, due);
    if (player.isRunning()) {
      player.shown(now());
    }
  }
}
