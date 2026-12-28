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

class CineTimelineTest {

  @Test
  void a_constant_rate_gives_one_frame_per_period_and_wraps_around() {
    CineTimeline t = CineTimeline.constant(10, 20); // 50 ms a frame
    assertEquals(0, t.frameAt(0));
    assertEquals(0, t.frameAt(49.9));
    assertEquals(1, t.frameAt(50));
    assertEquals(9, t.frameAt(499));
    assertEquals(0, t.frameAt(500));
    assertEquals(3, t.frameAt(10 * 500 + 151));
    assertEquals(500, t.turnMs(), 1e-9);
    assertEquals(20, t.rate(), 1e-9);
  }

  @Test
  void a_rate_out_of_bounds_takes_the_default() {
    assertEquals(CineTimeline.DEFAULT_RATE, CineTimeline.constant(5, 0).rate(), 1e-9);
    assertEquals(CineTimeline.DEFAULT_RATE, CineTimeline.constant(5, 500).rate(), 1e-9);
    assertEquals(CineTimeline.DEFAULT_RATE, CineTimeline.constant(5, Double.NaN).rate(), 1e-9);
    assertTrue(CineTimeline.isValidRate(0.5));
    assertTrue(CineTimeline.isValidRate(120));
    assertFalse(CineTimeline.isValidRate(0.4));
  }

  @Test
  void a_sweep_turns_at_both_ends_and_shows_them_once() {
    CineTimeline t = CineTimeline.constant(4, 10).withSweep(true); // 0 1 2 3 2 1 | 0 ...
    assertEquals(6, t.steps());
    int[] expected = {0, 1, 2, 3, 2, 1, 0, 1, 2, 3, 2, 1, 0};
    for (int i = 0; i < expected.length; i++) {
      assertEquals(expected[i], t.frameAt(i * 100 + 1), "step " + i);
    }
    assertFalse(t.isBackward(3));
    assertTrue(t.isBackward(4));
    assertEquals(4, t.stepOfFrame(2, true));
    assertEquals(2, t.stepOfFrame(2, false));
    assertEquals(3, t.stepOfFrame(3, true), "an end has a single step");
  }

  @Test
  void a_sweep_of_two_frames_is_a_loop() {
    CineTimeline t = CineTimeline.constant(2, 10).withSweep(true);
    assertEquals(2, t.steps());
    assertEquals(0, t.frameAt(1));
    assertEquals(1, t.frameAt(101));
    assertEquals(0, t.frameAt(201));
  }

  @Test
  void a_range_bounds_the_loop() {
    CineTimeline t = CineTimeline.constant(10, 10).withRange(3, 5);
    assertEquals(3, t.length());
    assertFalse(t.isWholeRange());
    assertEquals(3, t.frameAt(0));
    assertEquals(5, t.frameAt(250));
    assertEquals(3, t.frameAt(300));
    assertEquals(0, t.stepOfFrame(8, false), "a frame outside starts at the first one");

    CineTimeline clamped = CineTimeline.constant(10, 10).withRange(7, 40);
    assertEquals(7, clamped.first());
    assertEquals(9, clamped.last());
    CineTimeline swapped = CineTimeline.constant(10, 10).withRange(6, 2);
    assertEquals(2, swapped.first());
    assertEquals(6, swapped.last());
  }

  @Test
  void a_vector_gives_each_frame_its_duration() {
    CineTimeline t = CineTimeline.variable(new double[] {10, 30, 60}); // ends 10, 40, 100
    assertEquals(100, t.turnMs(), 1e-9);
    assertEquals(0, t.frameAt(0));
    assertEquals(0, t.frameAt(9.9));
    assertEquals(1, t.frameAt(10), "an end time belongs to the next frame");
    assertEquals(1, t.frameAt(39));
    assertEquals(2, t.frameAt(40));
    assertEquals(2, t.frameAt(99.9));
    assertEquals(0, t.frameAt(100));
    assertEquals(1, t.frameAt(215));
    assertEquals(30, t.rate(), 1e-9);
    assertEquals(10, t.shortestFrameMs(), 1e-9);
    assertEquals(40, t.startOfStep(2), 1e-9);
  }

  @Test
  void a_vector_sweeps_with_the_duration_of_each_frame() {
    CineTimeline t = CineTimeline.variable(new double[] {10, 30, 60}).withSweep(true);
    // steps 0 1 2 1 : ends 10, 40, 100, 130
    assertEquals(130, t.turnMs(), 1e-9);
    assertEquals(2, t.frameAt(99));
    assertEquals(1, t.frameAt(101));
    assertEquals(0, t.frameAt(131));
  }

  @Test
  void a_wrong_duration_takes_the_mean_of_the_others() {
    CineTimeline t = CineTimeline.variable(new double[] {20, 0, 40, Double.NaN});
    assertEquals(120, t.turnMs(), 1e-9);
    assertEquals(CineTimeline.DEFAULT_RATE, CineTimeline.variable(new double[] {0, 0}).rate());
  }

  @Test
  void a_series_that_grows_keeps_its_range_at_the_end() {
    CineTimeline whole = CineTimeline.constant(5, 10).withCount(8);
    assertEquals(7, whole.last());
    CineTimeline bounded = CineTimeline.constant(5, 10).withRange(1, 3).withCount(8);
    assertEquals(3, bounded.last());
    CineTimeline vector = CineTimeline.variable(new double[] {10, 30}).withCount(4);
    assertEquals(80, vector.turnMs(), 1e-9);
  }

  @Test
  void a_single_frame_never_moves() {
    CineTimeline t = CineTimeline.constant(1, 10);
    assertEquals(0, t.frameAt(12345));
    assertEquals(1, t.steps());
  }
}
