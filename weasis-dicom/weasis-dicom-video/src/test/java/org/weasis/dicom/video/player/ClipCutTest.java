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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(ReplaceUnderscores.class)
class ClipCutTest {
  private static final long F = 40;

  @Test
  void a_clip_begins_on_the_key_frame_at_or_before_its_start() {
    long[] keys = {0, 400, 800};
    assertEquals(400, ClipCut.startKey(keys, 400, F));
    assertEquals(400, ClipCut.startKey(keys, 390, F)); // within half a frame
    assertEquals(400, ClipCut.startKey(keys, 760, F));
    assertEquals(0, ClipCut.startKey(keys, 120, F));
    assertEquals(800, ClipCut.startKey(keys, 5000, F));
    assertEquals(-1, ClipCut.startKey(new long[0], 100, F));
    assertEquals(100, ClipCut.startKey(new long[] {100, 500}, 0, F));
  }

  @Test
  void frames_in_display_order_are_kept_from_the_key_to_the_end_asked() {
    ClipCut cut = new ClipCut(400, 520, F);
    List<Long> kept = new ArrayList<>();
    for (long t = 0; t <= 800; t += F) {
      if (cut.keepVideo(t)) {
        kept.add(t);
      }
    }
    assertEquals(List.of(400L, 440L, 480L, 520L), kept);
    assertEquals(4, cut.frames());
    assertEquals(520, cut.lastTime());
  }

  @Test
  void frames_predicted_from_a_later_one_stay_with_the_frame_that_ends_the_clip() {
    // Display order I0 B40 B80 P120 B160 B200 P240; the stream tells P before its B frames
    long[] stream = {0, 120, 40, 80, 240, 160, 200, 360, 280, 320};
    ClipCut cut = new ClipCut(0, 160, F);
    List<Long> kept = new ArrayList<>();
    for (long t : stream) {
      if (cut.keepVideo(t)) {
        kept.add(t);
      }
    }
    // The clip ends on P240, the frame the one asked for (B160) is predicted from
    assertEquals(List.of(0L, 120L, 40L, 80L, 240L, 160L, 200L), kept);
    assertEquals(240, cut.lastTime());
  }

  @Test
  void frames_shown_before_the_first_key_are_left_out() {
    // An open group of pictures: the B frames told after the key are displayed before it
    ClipCut cut = new ClipCut(400, 480, F);
    assertTrue(cut.keepVideo(400));
    assertFalse(cut.keepVideo(320));
    assertFalse(cut.keepVideo(360));
    assertTrue(cut.keepVideo(440));
  }

  @Test
  void the_sound_follows_the_range_of_the_picture() {
    ClipCut cut = new ClipCut(400, 520, F);
    assertFalse(cut.keepSound(300));
    assertTrue(cut.keepSound(400));
    assertTrue(cut.keepSound(550));
    assertFalse(cut.keepSound(560));
  }
}
