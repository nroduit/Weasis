/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.video.player.linux;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.formdev.flatlaf.util.SystemInfo;
import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.weasis.dicom.video.player.VideoEncoder;
import org.weasis.dicom.video.player.VideoEncoder.Quality;

/** Runs where GStreamer has an H.264 encoder; skipped elsewhere. */
class GstVideoEncoderTest {

  private static final int WIDTH = 320;
  private static final int HEIGHT = 240;
  private static final long FRAME = 40_000_000L;

  @TempDir Path folder;

  @BeforeAll
  static void needsAnEncoder() {
    assumeTrue(SystemInfo.isLinux && GstVideoEncoder.encoderName() != null);
  }

  /** A gray ramp from black on the left to white on the right, with a bar that moves. */
  private static byte[] picture(int index) {
    byte[] bgr = new byte[WIDTH * HEIGHT * 3];
    for (int y = 0; y < HEIGHT; y++) {
      for (int x = 0; x < WIDTH; x++) {
        int value = x * 255 / (WIDTH - 1);
        if (y > 200 && x / 8 == index % (WIDTH / 8)) {
          value = 255 - value;
        }
        int at = (y * WIDTH + x) * 3;
        bgr[at] = (byte) value;
        bgr[at + 1] = (byte) value;
        bgr[at + 2] = (byte) value;
      }
    }
    return bgr;
  }

  private Path write(String name, int frames, Quality quality) throws IOException {
    Path file = folder.resolve(name);
    try (VideoEncoder encoder = new GstVideoEncoder(file, WIDTH, HEIGHT, 25, 1, quality)) {
      for (int i = 0; i < frames; i++) {
        encoder.write(picture(i), FRAME);
      }
    }
    return file;
  }

  /** The boxes of an ISO base media file, in their order. */
  private static List<String> boxes(Path file) throws IOException {
    byte[] bytes = Files.readAllBytes(file);
    List<String> names = new ArrayList<>();
    long at = 0;
    while (at + 8 <= bytes.length) {
      int p = (int) at;
      long size =
          ((bytes[p] & 0xFFL) << 24)
              | ((bytes[p + 1] & 0xFFL) << 16)
              | ((bytes[p + 2] & 0xFFL) << 8)
              | (bytes[p + 3] & 0xFFL);
      names.add(new String(bytes, p + 4, 4, StandardCharsets.ISO_8859_1));
      if (size < 8) {
        break;
      }
      at += size;
    }
    return names;
  }

  @Test
  void the_file_is_an_mp4_with_its_index_first_and_plays_back() throws Exception {
    Path file = write("ramp.mp4", 50, Quality.BALANCED);
    List<String> boxes = boxes(file);
    assertEquals("ftyp", boxes.getFirst());
    assertTrue(boxes.indexOf("moov") < boxes.indexOf("mdat"), "index first: " + boxes);
    try (Arena arena = Arena.ofConfined()) {
      GstVideoStream stream = new GstVideoStream(file);
      try {
        assertEquals(WIDTH, stream.width());
        assertEquals(HEIGHT, stream.height());
        assertEquals(25.0, stream.frameRate(), 0.01);
        assertEquals(2.0, stream.duration() / 1e9, 0.05);
        MemorySegment pixels = arena.allocate((long) WIDTH * HEIGHT * 3);
        assertTrue(stream.readFrame(pixels, true, 5_000_000_000L) >= 0);
        // The range of the levels comes back: black stays black and white stays white
        int row = 100 * WIDTH * 3;
        for (int x : new int[] {2, 80, 160, 240, 317}) {
          int expected = x * 255 / (WIDTH - 1);
          int read = pixels.get(ValueLayout.JAVA_BYTE, row + x * 3L + 1) & 0xFF;
          assertEquals(expected, read, 6, "gray at column " + x);
        }
      } finally {
        stream.close();
      }
    }
    try (var list = Files.list(folder)) {
      assertEquals(1, list.count(), "nothing is left beside the file");
    }
  }

  @Test
  void a_higher_quality_gives_a_larger_file() throws Exception {
    long smaller = Files.size(write("s.mp4", 30, Quality.SMALLER));
    long higher = Files.size(write("h.mp4", 30, Quality.HIGHER));
    // An encoder driven by its bit rate (OpenH264) spends no more on pictures that need less
    boolean byRate = "openh264enc".equals(GstVideoEncoder.encoderName()); // NON-NLS
    assertTrue(byRate ? higher >= smaller : higher > smaller, smaller + " < " + higher);
  }

  @Test
  void a_file_given_up_leaves_nothing() throws Exception {
    Path file = folder.resolve("gone.mp4");
    VideoEncoder encoder = new GstVideoEncoder(file, WIDTH, HEIGHT, 25, 1, Quality.BALANCED);
    encoder.write(picture(0), FRAME);
    encoder.abort();
    try (var list = Files.list(folder)) {
      assertEquals(0, list.count());
    }
    assertFalse(Files.exists(file));
  }

  @Test
  void an_odd_size_is_refused() {
    assertThrows(
        IOException.class,
        () -> new GstVideoEncoder(folder.resolve("odd.mp4"), 321, HEIGHT, 25, 1, Quality.BALANCED));
  }
}
