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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class CineClockTest {

  /** A view of the test: a stack of frames at a rate. */
  private static final class View {
    final String name;
    int count;
    double rate;
    int frame;
    boolean showing = true;
    boolean ready = true;
    String group;
    final List<Integer> shown = new ArrayList<>();

    View(String name, int count, double rate) {
      this.name = name;
      this.count = count;
      this.rate = rate;
    }

    @Override
    public String toString() {
      return name;
    }
  }

  private long nowMs;
  private View selected;
  private final Set<View> changed = new HashSet<>();
  private final CineClock<View> clock =
      new CineClock<>(
          new CineClock.Driver<>() {
            @Override
            public CineTimeline timeline(View view) {
              return view.count < 1 ? null : CineTimeline.constant(view.count, view.rate);
            }

            @Override
            public int frameCount(View view) {
              return view.count;
            }

            @Override
            public int frame(View view) {
              return view.frame;
            }

            @Override
            public boolean isShowing(View view) {
              return view.showing;
            }

            @Override
            public boolean prepare(View view, int frame) {
              return view.ready;
            }

            @Override
            public void show(View view, int frame) {
              view.frame = frame;
              view.shown.add(frame);
            }

            @Override
            public boolean isSelected(View view) {
              return view == selected;
            }

            @Override
            public boolean isLinked(View view, View other) {
              return view.group != null && view.group.equals(other.group);
            }

            @Override
            public void playStateChanged(View view) {
              changed.add(view);
            }
          },
          () -> nowMs * 1_000_000L);

  @AfterEach
  void stop() {
    clock.stopAll();
  }

  private void tickAt(long ms) {
    nowMs = ms;
    clock.tick();
  }

  @Test
  void each_view_plays_at_its_own_rate() {
    View slow = new View("slow", 100, 10);
    View fast = new View("fast", 100, 40);
    assertTrue(clock.start(slow));
    assertTrue(clock.start(fast));
    for (int t = 10; t <= 1000; t += 10) {
      tickAt(t);
    }
    assertEquals(10, slow.frame);
    assertEquals(40, fast.frame);
    assertEquals(10, slow.shown.size());
    assertEquals(40, fast.shown.size());
  }

  @Test
  void a_view_with_one_frame_does_not_start() {
    assertFalse(clock.start(new View("single", 1, 10)));
    assertFalse(clock.start(new View("empty", 0, 10)));
    assertFalse(clock.isAnyPlaying());
  }

  @Test
  void a_step_by_hand_pauses_that_view_only() {
    View a = new View("a", 100, 10);
    View b = new View("b", 100, 10);
    clock.start(a);
    clock.start(b);
    tickAt(210);
    a.frame = 50; // the user scrolled the view
    tickAt(320);
    assertFalse(clock.isPlaying(a));
    assertEquals(50, a.frame, "paused where the user put it");
    assertTrue(clock.isPlaying(b));
    assertEquals(3, b.frame);
  }

  @Test
  void a_hidden_view_waits_and_resumes_from_its_frame() {
    View a = new View("a", 100, 10);
    clock.start(a);
    tickAt(310);
    assertEquals(3, a.frame);
    a.showing = false;
    tickAt(5000);
    assertEquals(3, a.frame);
    assertTrue(clock.isPlaying(a), "still playing for the controls");
    a.showing = true;
    tickAt(60_000);
    assertEquals(3, a.frame);
    tickAt(60_110);
    assertEquals(4, a.frame);
  }

  @Test
  void a_frame_not_ready_is_waited_for_then_the_latest_wins() {
    View a = new View("a", 100, 10);
    clock.start(a);
    a.ready = false;
    tickAt(110);
    tickAt(400);
    assertEquals(0, a.frame, "nothing queued");
    a.ready = true;
    tickAt(410);
    assertEquals(1, a.frame, "the frame asked for is shown when it is ready");
    tickAt(420);
    assertEquals(4, a.frame, "then the frame due now");
  }

  @Test
  void linked_views_share_one_player() {
    View a = new View("a", 100, 10);
    View b = new View("b", 100, 10);
    a.group = b.group = "for"; // same frame of reference
    clock.start(a);
    assertTrue(clock.isPlaying(b), "b follows a");
    assertFalse(clock.isPlayer(b));
    assertSame(a, clock.playingView(b));
    assertTrue(clock.start(b), "already playing: no second player");
    assertFalse(clock.isPlayer(b));
    clock.toggle(b);
    assertFalse(clock.isPlaying(a), "the button of b stops the player of a");
  }

  @Test
  void the_selected_view_of_a_linked_group_takes_the_loop() {
    View a = new View("a", 100, 10);
    View b = new View("b", 100, 10);
    a.group = b.group = "for";
    clock.start(a);
    clock.setFactor(a, 2.0);
    b.frame = 7; // b followed a
    clock.selected(b);
    assertTrue(clock.isPlayer(b));
    assertFalse(clock.isPlayer(a));
    assertEquals(2.0, clock.player(b).getFactor());
    nowMs += 60;
    clock.tick();
    assertEquals(8, b.frame);
  }

  @Test
  void selecting_an_independent_view_stops_nothing() {
    View a = new View("a", 100, 10);
    View b = new View("b", 100, 10);
    clock.start(a);
    clock.selected(b);
    assertTrue(clock.isPlayer(a));
    assertFalse(clock.isPlaying(b));
  }

  @Test
  void play_all_and_stop_all() {
    View a = new View("a", 100, 10);
    View b = new View("b", 1, 10);
    View c = new View("c", 30, 25);
    clock.startAll(List.of(a, b, c));
    assertEquals(Set.of(a, c), new HashSet<>(clock.playingViews()));
    assertEquals(Set.of(a, c), changed);
    clock.stopAll(List.of(a, b, c));
    assertFalse(clock.isAnyPlaying());
  }

  @Test
  void a_released_view_stops_and_forgets_its_player() {
    View a = new View("a", 100, 10);
    clock.start(a);
    clock.setFactor(a, 3.0);
    clock.release(a);
    assertFalse(clock.isPlaying(a));
    assertNull(clock.existingPlayer(a));
    assertEquals(1.0, clock.player(a).getFactor(), "a new series starts at the default factor");
  }

  @Test
  void a_series_that_grows_plays_its_new_frames() {
    View a = new View("a", 3, 10);
    clock.start(a);
    a.count = 6;
    tickAt(1010); // the count is checked once a second
    for (int t = 1020; t <= 1700; t += 10) {
      tickAt(t);
    }
    assertTrue(a.shown.contains(5));
  }

  @Test
  void a_view_left_with_one_frame_stops() {
    View a = new View("a", 10, 10);
    clock.start(a);
    a.count = 1;
    tickAt(1010);
    assertFalse(clock.isPlaying(a));
  }

  @Test
  void loops_linked_by_frame_show_the_same_step_at_the_rate_of_the_selected_view() {
    View a = new View("a", 20, 10);
    View b = new View("b", 20, 40);
    View c = new View("c", 8, 25); // shorter: wraps around on its own range
    selected = a;
    clock.startAll(List.of(a, b, c));
    clock.setLink(CineClock.Link.FRAME);
    for (int t = 10; t <= 1250; t += 10) {
      tickAt(t);
    }
    assertEquals(12, a.frame);
    assertEquals(12, b.frame, "at the rate of a, not its own 40 fps");
    assertEquals(4, c.frame, "12 modulo 8");

    selected = b; // the selected view leads: the group goes on from its step, at 40 fps
    for (int t = 1260; t <= 1510; t += 10) {
      tickAt(t);
    }
    assertEquals(a.frame, b.frame);
    assertEquals(2, b.frame, "12 + 10 steps in 250 ms, modulo 20");
  }

  @Test
  void linked_loops_pause_and_resume_as_one() {
    View a = new View("a", 20, 10);
    View b = new View("b", 20, 10);
    View still = new View("still", 20, 10);
    selected = a;
    clock.startAll(List.of(a, b));
    clock.setLink(CineClock.Link.FRAME);
    tickAt(310);
    clock.stop(b);
    assertFalse(clock.isAnyPlaying());
    clock.start(a);
    assertTrue(clock.isPlayer(a));
    assertTrue(clock.isPlayer(b));
    assertFalse(clock.isPlaying(still));

    tickAt(nowMs + 110);
    b.frame = 15; // a step by hand in one view
    tickAt(nowMs + 110);
    assertFalse(clock.isAnyPlaying(), "the group pauses");
    assertEquals(15, b.frame);

    clock.setLink(CineClock.Link.NONE);
    clock.start(a);
    assertFalse(clock.isPlaying(b), "without the link a view starts alone");
  }

  @Test
  void starting_a_playing_view_that_was_moved_goes_on_from_its_new_frame() {
    View a = new View("a", 20, 10);
    clock.start(a);
    tickAt(510);
    a.frame = 2; // a layout hung again puts the view back on another image
    clock.start(a);
    tickAt(nowMs + 10);
    assertTrue(clock.isPlaying(a), "not taken for a step by hand");
    tickAt(nowMs + 200);
    assertEquals(4, a.frame);
  }
}
