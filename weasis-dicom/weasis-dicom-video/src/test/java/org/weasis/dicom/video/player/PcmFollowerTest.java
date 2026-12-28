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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import org.weasis.dicom.video.player.PcmFollower.Next;

class PcmFollowerTest {

  @Test
  void the_loudness_scales_samples_of_sixteen_bits_with_their_sign() {
    // 1000 and -1000, low byte first
    byte[] samples = {(byte) 0xE8, 0x03, 0x18, (byte) 0xFC};
    PcmFollower.scale(samples, 4, 0.5);
    assertArrayEquals(new byte[] {(byte) 0xF4, 0x01, 0x0C, (byte) 0xFE}, samples);

    byte[] untouched = {(byte) 0xE8, 0x03};
    PcmFollower.scale(untouched, 2, 1.0);
    assertArrayEquals(new byte[] {(byte) 0xE8, 0x03}, untouched);
  }

  private static final long MILLI = 1_000_000L;
  private static final long NOW = 30_000 * MILLI;

  @Test
  void sound_in_step_with_the_picture_is_read_and_waits_when_it_is_ahead() {
    assertEquals(Next.READ, PcmFollower.next(NOW, NOW, false));
    assertEquals(Next.READ, PcmFollower.next(NOW - 100 * MILLI, NOW, false));
    assertEquals(Next.WAIT, PcmFollower.next(NOW + 100 * MILLI, NOW, false));
  }

  @Test
  void the_track_goes_to_the_picture_at_first_and_when_the_two_are_apart() {
    assertEquals(Next.MOVE, PcmFollower.next(-1, NOW, false));
    assertEquals(Next.MOVE, PcmFollower.next(NOW - 400 * MILLI, NOW, false));
    assertEquals(Next.MOVE, PcmFollower.next(NOW + 400 * MILLI, NOW, false));
  }

  @Test
  void sound_that_came_out_after_the_time_asked_waits_for_the_picture() {
    // A program stream moved to a time gives its sound from up to half a second later
    assertEquals(Next.WAIT, PcmFollower.next(NOW + 450 * MILLI, NOW, true));
    assertEquals(Next.WRITE, PcmFollower.next(NOW + 450 * MILLI, NOW + 400 * MILLI, true));
    assertEquals(Next.MOVE, PcmFollower.next(NOW + 5_000 * MILLI, NOW, true));
    assertEquals(Next.MOVE, PcmFollower.next(NOW - 400 * MILLI, NOW, true));
  }
}
