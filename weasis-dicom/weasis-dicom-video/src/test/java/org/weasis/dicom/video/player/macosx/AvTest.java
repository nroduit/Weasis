/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.video.player.macosx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.formdev.flatlaf.util.SystemInfo;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import org.junit.jupiter.api.Test;

class AvTest {

  private static long nanos(long value, int scale, int flags) {
    try (Arena a = Arena.ofConfined()) {
      MemorySegment time = a.allocate(Av.CMTIME);
      time.set(Av.J, 0, value);
      time.set(Av.I, 8, scale);
      time.set(Av.I, 12, flags);
      return Av.nanos(time);
    }
  }

  @Test
  void a_time_of_the_framework_has_twenty_four_bytes_and_a_range_two_of_them() {
    assertEquals(24, Av.CMTIME.byteSize());
    assertEquals(48, Av.CMTIMERANGE.byteSize());
  }

  @Test
  void a_time_is_read_in_nanoseconds_whatever_its_unit() {
    // Frame 30 of a video at 29.97 frames a second
    assertEquals(1_001_000_000L, nanos(30_030, 30_000, Av.CMTIME_VALID));
    // A rounded time is still a time
    assertEquals(500_000_000L, nanos(300, 600, Av.CMTIME_VALID | 2));
    // A count too large for a product by a billion
    assertEquals(9_000_000_000_000_000L, nanos(9_000_000L * 90_000, 90_000, Av.CMTIME_VALID));
  }

  @Test
  void a_time_that_is_not_a_number_is_told() {
    assertEquals(-1, nanos(0, 0, 0));
    assertEquals(-1, nanos(0, 1, Av.CMTIME_VALID | Av.CMTIME_POSITIVE_INFINITY));
    assertEquals(-1, nanos(10, 0, Av.CMTIME_VALID));
  }

  @Test
  void a_time_in_nanoseconds_is_written_and_read_back() {
    try (Arena a = Arena.ofConfined()) {
      MemorySegment time = a.allocate(Av.CMTIME);
      Av.setTime(time, 2_133_333_300L);
      assertEquals(2_133_333_300L, Av.nanos(time));
    }
  }

  @Test
  void this_macos_answers_all_that_each_feature_asks_of_it() {
    assumeTrue(SystemInfo.isMacOS);
    assertTrue(Av.isAvailable(), Av.unavailableReason());
    assertTrue(Av.encodes(), "the encoder");
    assertTrue(Av.cutsClips(), "the clips");
    assertTrue(Av.readsAddresses(), "the videos at an address");
  }

  @Test
  void off_macos_the_framework_is_absent_and_tells_why() {
    assumeFalse(SystemInfo.isMacOS);
    assertFalse(Av.isAvailable());
    assertFalse(Av.encodes());
    assertFalse(Av.cutsClips());
    assertFalse(Av.readsAddresses());
    assertNotNull(Av.unavailableReason());
  }
}
