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

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(ReplaceUnderscores.class)
class FrameIndexTest {
  private static final long MS = 1_000_000L;

  @Test
  void the_times_of_the_stream_are_kept_when_they_go_forward() {
    // An MPEG-2 program stream: 25 frames per second, the first frame not at zero
    FrameIndex index = FrameIndex.of(new long[] {217 * MS, 257 * MS, 297 * MS, 337 * MS}, 25);
    assertAll(
        () -> assertEquals(4, index.size()),
        () -> assertEquals(257 * MS, index.time(1)),
        () -> assertEquals(377 * MS, index.end()),
        // before the first frame, inside a frame, on a frame, after the last one
        () -> assertEquals(0, index.frameAt(0)),
        () -> assertEquals(1, index.frameAt(280 * MS)),
        () -> assertEquals(2, index.frameAt(297 * MS)),
        () -> assertEquals(3, index.frameAt(900 * MS)),
        () -> assertEquals(2, index.nearest(280 * MS)),
        () -> assertEquals(1, index.nearest(270 * MS)),
        () -> assertEquals(337 * MS, index.time(99)));
  }

  @Test
  void a_stream_without_times_is_dated_by_the_frame_rate() {
    // A bare H.264 sequence: the first frame at zero, no time on the others
    FrameIndex index = FrameIndex.of(new long[] {0, -1, -1, -1, -1}, 25);
    assertAll(
        () -> assertEquals(5, index.size()),
        () -> assertEquals(80 * MS, index.time(2)),
        () -> assertEquals(200 * MS, index.end()),
        () -> assertEquals(3, index.frameAt(130 * MS)));
  }

  @Test
  void there_is_no_index_without_frames_or_without_a_way_to_date_them() {
    assertAll(
        () -> assertNull(FrameIndex.of(null, 25)),
        () -> assertNull(FrameIndex.of(new long[0], 25)),
        () -> assertNull(FrameIndex.of(new long[] {0, -1, -1}, 0)));
  }

  @Test
  void an_mp4_file_is_told_from_the_other_streams_by_its_first_box() {
    assertAll(
        () -> assertTrue(VideoFiles.isIsoMedia(new byte[] {0, 0, 0, 24, 'f', 't', 'y', 'p'})),
        // MPEG-2 program stream pack header, then an H.264 start code
        () -> assertFalse(VideoFiles.isIsoMedia(new byte[] {0, 0, 1, (byte) 0xBA, 0x44, 0, 4, 0})),
        () -> assertFalse(VideoFiles.isIsoMedia(new byte[] {0, 0, 0, 1, 0x67, 0x64, 0, 0x1f})),
        () -> assertFalse(VideoFiles.isIsoMedia(new byte[] {0, 0})));
  }
}
