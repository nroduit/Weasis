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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.formdev.flatlaf.util.SystemInfo;
import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.weasis.dicom.video.player.ClipCut;
import org.weasis.dicom.video.player.VideoEncoder;
import org.weasis.dicom.video.player.VideoEncoder.Quality;

/** Runs on macOS with its H.264 encoder, which writes the video the clips are cut from. */
class AvClipWriterTest {

  private static final int WIDTH = 160;
  private static final int HEIGHT = 120;
  private static final long FRAME = 40_000_000L;
  private static final long SECOND = 1_000_000_000L;

  @TempDir Path folder;

  @BeforeAll
  static void needsAnEncoder() {
    assumeTrue(SystemInfo.isMacOS && AvVideoEncoder.encoderName() != null);
  }

  /** A picture whose gray level is the index of the frame. */
  private static byte[] picture(int index) {
    byte[] bgr = new byte[WIDTH * HEIGHT * 3];
    java.util.Arrays.fill(bgr, (byte) (20 + 2 * index));
    return bgr;
  }

  /** A video of 100 frames at 25 frames a second: four seconds, a key frame every two. */
  private Path video() throws IOException {
    Path file = folder.resolve("source.mp4");
    try (VideoEncoder encoder = new AvVideoEncoder(file, WIDTH, HEIGHT, 25, 1, Quality.BALANCED)) {
      for (int i = 0; i < 100; i++) {
        encoder.write(picture(i), FRAME);
      }
    }
    return file;
  }

  @Test
  void the_encoder_writes_a_key_frame_every_two_seconds() throws IOException {
    assertArrayEquals(new long[] {0, 2 * SECOND}, AvClipWriter.keyTimes(video()));
  }

  @Test
  void a_clip_begins_on_its_key_frame_at_time_zero_and_plays_back() throws Exception {
    Path source = video();
    Path clip = folder.resolve("clip.mp4");
    long first = ClipCut.startKey(AvClipWriter.keyTimes(source), 2 * SECOND + 10 * FRAME, FRAME);
    assertEquals(2 * SECOND, first);
    ClipCut cut = new ClipCut(first, 3 * SECOND, FRAME);

    AvClipWriter.write(source, clip, cut, first, false);

    // From the frame 50 to the frame 75, or to the next one when the encoder made the frame 75
    // depend on it
    int last = (int) (cut.lastTime() / FRAME);
    assertTrue(last == 75 || last == 76, "last frame: " + last);
    int frames = last - 50 + 1;
    assertEquals(frames, cut.frames());
    List<String> boxes = AvVideoEncoderTest.boxes(clip);
    assertTrue(boxes.indexOf("moov") < boxes.indexOf("mdat"), "index first: " + boxes);
    long[] times = AvVideoStream.scan(clip, () -> false);
    assertNotNull(times);
    assertEquals(frames, times.length);
    try (Arena arena = Arena.ofConfined()) {
      AvVideoStream stream = new AvVideoStream(clip);
      try {
        assertEquals(frames * FRAME / 1e9, stream.duration() / 1e9, 0.05, "no time before");
        MemorySegment pixels = arena.allocate((long) WIDTH * HEIGHT * 3);
        assertEquals(0, stream.readFrame(pixels, true, 5 * SECOND));
        int level = pixels.get(ValueLayout.JAVA_BYTE, (60L * WIDTH + 80) * 3 + 1) & 0xFF;
        assertEquals(20 + 2 * 50, level, 4, "the picture of the frame 50");
        assertTrue(stream.seek((frames - 1) * FRAME));
        assertEquals((frames - 1) * FRAME, stream.readFrame(pixels, true, 5 * SECOND), FRAME / 2.0);
        level = pixels.get(ValueLayout.JAVA_BYTE, (60L * WIDTH + 80) * 3 + 1) & 0xFF;
        assertEquals(20 + 2 * last, level, 4, "the picture of the last frame");
      } finally {
        stream.close();
      }
    }
    try (var list = Files.list(folder)) {
      assertEquals(2, list.count(), "nothing is left beside the two files");
    }
  }
}
