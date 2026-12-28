/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.video;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(ReplaceUnderscores.class)
class VideoControlsTest {

  @Test
  void the_time_tells_the_position_and_the_duration() {
    assertAll(
        () -> assertEquals("0:00 / 0:00", VideoControls.timeText(0, 0)),
        () -> assertEquals("0:07 / 0:36", VideoControls.timeText(7_200, 36_037)),
        () -> assertEquals("61:05 / 90:00", VideoControls.timeText(3_665_000, 5_400_000)));
  }

  @Test
  void the_frame_number_follows_the_time_counted_from_one() {
    assertAll(
        () ->
            assertEquals(
                "0:07 / 0:36  \u00B7  frame 211 / 1080",
                VideoControls.positionText(7_000, 36_037, 210, 1080)),
        // the number of frames is not known while a stream is being indexed
        () -> assertEquals("0:00 / 0:00  \u00B7  frame 1", VideoControls.positionText(0, 0, 0, -1)),
        () -> assertEquals("0:07 / 0:36", VideoControls.positionText(7_000, 36_037, -1, -1)));
  }

  @Test
  void the_speed_is_written_without_a_useless_decimal() {
    assertAll(
        () -> assertEquals("1\u00D7", VideoControls.rateText(1.0)),
        () -> assertEquals("0.25\u00D7", VideoControls.rateText(0.25)));
  }

  @Test
  void the_coding_is_named_by_the_transfer_syntax() {
    assertAll(
        () -> assertEquals("MPEG-2", VideoControls.codingOf("1.2.840.10008.1.2.4.100")),
        () -> assertEquals("MPEG-2", VideoControls.codingOf("1.2.840.10008.1.2.4.101")),
        () -> assertEquals("H.264", VideoControls.codingOf("1.2.840.10008.1.2.4.102")),
        () -> assertEquals("H.264", VideoControls.codingOf("1.2.840.10008.1.2.4.106")),
        () -> assertEquals("HEVC", VideoControls.codingOf("1.2.840.10008.1.2.4.108")),
        // JPEG baseline is not a video
        () -> assertNull(VideoControls.codingOf("1.2.840.10008.1.2.4.50")),
        () -> assertNull(VideoControls.codingOf(null)));
  }

  @Test
  void the_stream_line_leaves_out_what_is_not_known() {
    assertAll(
        () -> assertEquals("H.264  \u00B7  30 fps", VideoControls.streamText("H.264", 30.0)),
        () ->
            assertEquals("MPEG-2  \u00B7  29.97 fps", VideoControls.streamText("MPEG-2", 29.97003)),
        () -> assertEquals("HEVC", VideoControls.streamText("HEVC", 0)),
        () -> assertEquals("25 fps", VideoControls.streamText(null, 25)));
  }

  @Test
  void the_key_frame_before_or_after_a_frame() {
    int[] keys = {12, 40, 300};
    assertAll(
        () -> assertEquals(40, VideoControls.neighbor(keys, 12, true)),
        () -> assertEquals(12, VideoControls.neighbor(keys, 13, false)),
        () -> assertEquals(300, VideoControls.neighbor(keys, 1000, false)),
        // none on that side
        () -> assertEquals(0, VideoControls.neighbor(keys, 300, true)),
        () -> assertEquals(0, VideoControls.neighbor(keys, 12, false)),
        () -> assertEquals(0, VideoControls.neighbor(new int[0], 5, true)));
  }

  @Test
  void only_the_key_frames_show_the_nearest_one_and_its_rank() {
    int[] keys = {12, 40, 300};
    assertAll(
        () -> assertEquals(40, VideoControls.nearestKey(keys, 40)),
        () -> assertEquals(40, VideoControls.nearestKey(keys, 13)),
        () -> assertEquals(12, VideoControls.nearestKey(keys, 1)),
        // past the last one
        () -> assertEquals(300, VideoControls.nearestKey(keys, 900)),
        () -> assertEquals(2, VideoControls.rankOf(keys, 40)),
        () -> assertEquals(0, VideoControls.rankOf(keys, 41)),
        () -> assertEquals("key image 2 / 3", VideoControls.keyText(2, 3)));
  }
}
