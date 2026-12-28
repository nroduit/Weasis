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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class CinePlayerTest {

  private static long ms(double ms) {
    return (long) (ms * 1_000_000);
  }

  /** Asks for the frame due and shows it at once, as a view that keeps the rate. */
  private static int play(CinePlayer player, double atMs) {
    int frame = player.frameDue(ms(atMs));
    player.shown(ms(atMs));
    return frame;
  }

  @Test
  void a_loop_follows_the_clock_and_skips_late_frames() {
    CinePlayer player = new CinePlayer(CineTimeline.constant(10, 10)); // 100 ms a frame
    player.start(2, ms(1000));
    assertEquals(2, play(player, 1050));
    assertEquals(3, play(player, 1100));
    assertEquals(7, play(player, 1520), "the frames 4 to 6 are skipped");
    assertEquals(1, play(player, 1950), "wraps around");
  }

  @Test
  void every_frame_plays_slower_instead_of_skipping() {
    CinePlayer player = new CinePlayer(CineTimeline.constant(10, 10));
    player.setEveryFrame(true);
    player.start(0, ms(0));
    assertEquals(1, play(player, 450));
    assertEquals(1, play(player, 500), "the clock restarted at the frame shown");
    assertEquals(2, play(player, 560));
  }

  @Test
  void a_frame_not_shown_yet_is_asked_again() {
    CinePlayer player = new CinePlayer(CineTimeline.constant(10, 10));
    player.start(0, ms(0));
    assertEquals(1, player.frameDue(ms(110)));
    assertEquals(1, player.frameDue(ms(350)), "still decoding: the same frame");
    assertEquals(0, player.getFrame());
    player.shown(ms(360));
    assertEquals(1, player.getFrame());
    assertEquals(3, player.frameDue(ms(370)), "then the frame due now");
  }

  @Test
  void a_factor_change_goes_on_from_the_frame_shown() {
    CinePlayer player = new CinePlayer(CineTimeline.constant(100, 10));
    player.start(0, ms(0));
    assertEquals(5, play(player, 510));
    player.setFactor(2.0, ms(510));
    assertEquals(20, player.getRate(), 1e-9);
    assertEquals(5, play(player, 540));
    assertEquals(7, play(player, 610), "two frames in 100 ms");
    player.setFactor(-1, ms(700));
    assertEquals(2.0, player.getFactor(), "an invalid factor is ignored");
  }

  @Test
  void a_suspended_loop_resumes_without_a_jump() {
    CinePlayer player = new CinePlayer(CineTimeline.constant(100, 10));
    player.start(0, ms(0));
    assertEquals(3, play(player, 310));
    player.suspend();
    assertTrue(player.isSuspended());
    assertEquals(3, player.frameDue(ms(5000)));
    player.resume(ms(60_000));
    assertEquals(3, play(player, 60_050));
    assertEquals(4, play(player, 60_110));
  }

  @Test
  void a_stopped_player_keeps_its_frame() {
    CinePlayer player = new CinePlayer(CineTimeline.constant(10, 10));
    player.start(4, ms(0));
    play(player, 210);
    player.stop();
    assertFalse(player.isRunning());
    assertEquals(6, player.frameDue(ms(9000)));
    assertEquals(0.0, player.getReachedRate());
  }

  @Test
  void the_sweep_and_the_range_of_the_user_stay_over_a_new_timing() {
    CinePlayer player = new CinePlayer(CineTimeline.constant(10, 10));
    player.setUserSweep(true, 0);
    player.setUserRange(new int[] {2, 6}, 0);
    assertTrue(player.getTimeline().isSweep());
    player.setNominal(CineTimeline.constant(12, 30), 0);
    assertTrue(player.getTimeline().isSweep());
    assertEquals(2, player.getTimeline().first());
    assertEquals(6, player.getTimeline().last());
    assertEquals(30, player.getRate(), 1e-9);
    player.setUserSweep(null, 0);
    player.setUserRange(null, 0);
    assertFalse(player.getTimeline().isSweep());
    assertTrue(player.getTimeline().isWholeRange());
  }

  @Test
  void a_start_outside_the_range_begins_at_its_first_frame() {
    CinePlayer player = new CinePlayer(CineTimeline.constant(10, 10).withRange(3, 6));
    player.start(8, ms(0));
    assertEquals(3, player.getFrame());
    assertEquals(4, play(player, 110));
  }

  @Test
  void a_sweep_change_while_going_back_keeps_the_frame() {
    CinePlayer player = new CinePlayer(CineTimeline.constant(5, 10).withSweep(true));
    player.start(0, ms(0));
    assertEquals(3, play(player, 510), "0 1 2 3 4 3: on the way back");
    player.setUserSweep(false, ms(510));
    assertEquals(3, player.getFrame());
    assertEquals(4, play(player, 620));
  }

  @Test
  void the_rate_reached_is_measured_over_a_second() {
    CinePlayer player = new CinePlayer(CineTimeline.constant(1000, 50)); // 20 ms a frame
    player.start(0, ms(0));
    // a view that shows one frame every 40 ms
    for (int t = 40; t <= 1040; t += 40) {
      play(player, t);
    }
    assertEquals(25, player.getReachedRate(), 1.5);
  }
}
