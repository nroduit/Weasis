/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.video.stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.formdev.flatlaf.util.SystemInfo;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.weasis.dicom.video.player.VideoEncoder;
import org.weasis.dicom.video.player.VideoEncoder.Quality;
import org.weasis.dicom.video.player.VideoUnavailableException;
import org.weasis.dicom.video.player.windows.MfVideoEncoder;
import org.weasis.dicom.video.player.windows.MfVideoStream;

/**
 * Media Foundation reads a video at the address of {@link LocalStreamServer}, by range requests.
 * Runs on Windows with its H.264 encoder, which writes the video; skipped elsewhere.
 */
class MfStreamingTest {

  private static final int WIDTH = 640;
  private static final int HEIGHT = 480;
  private static final int FRAMES = 250;
  private static final long FRAME = 40_000_000L;
  private static final long SECOND = 1_000_000_000L;
  private static final int BLOCK = 1 << 16;

  @TempDir Path folder;

  @BeforeAll
  static void needsAnEncoder() {
    assumeTrue(SystemInfo.isWindows && MfVideoEncoder.encoderName() != null);
  }

  private static int level(int index) {
    return 20 + index * 200 / FRAMES;
  }

  /** A picture whose gray level tells the index of the frame, with a texture that costs bits. */
  private static byte[] picture(int index) {
    byte[] bgr = new byte[WIDTH * HEIGHT * 3];
    Arrays.fill(bgr, (byte) level(index));
    for (int y = HEIGHT / 2; y < HEIGHT; y++) {
      for (int x = 0; x < WIDTH; x++) {
        byte value = (byte) ((x * 7 + y * 13 + index * 31) * 2654435761L >>> 24);
        int at = (y * WIDTH + x) * 3;
        bgr[at] = value;
        bgr[at + 1] = value;
        bgr[at + 2] = value;
      }
    }
    return bgr;
  }

  /** Ten seconds at 25 frames a second. */
  private byte[] video() throws IOException {
    Path file = folder.resolve("source.mp4");
    try (VideoEncoder encoder = new MfVideoEncoder(file, WIDTH, HEIGHT, 25, 1, Quality.HIGHER)) {
      for (int i = 0; i < FRAMES; i++) {
        encoder.write(picture(i), FRAME);
      }
    }
    return Files.readAllBytes(file);
  }

  /** A server that answers the ranges of an object. */
  private static RangeRequester server(byte[] content) {
    return (first, last, eTag) -> {
      int end = (int) Math.min(last, content.length - 1L);
      byte[] part = Arrays.copyOfRange(content, (int) first, end + 1);
      return new RangeRequester.Answer(
          206,
          "bytes " + first + "-" + end + "/" + content.length,
          "v1",
          part.length,
          new ByteArrayInputStream(part));
    };
  }

  private static int gray(MemorySegment pixels) {
    return pixels.get(ValueLayout.JAVA_BYTE, (50L * WIDTH + 50) * 3 + 1) & 0xFF;
  }

  @Test
  void a_video_at_the_local_address_opens_and_goes_to_a_time() throws Exception {
    byte[] content = video();
    assertTrue(content.length > 8 * BLOCK, "several blocks: " + content.length);
    try (RangeSource source = new RangeSource(server(content), folder.resolve("s.video"), BLOCK);
        Arena arena = Arena.ofConfined()) {
      URI address = LocalStreamServer.get().publish(source, "video.mp4", "video/mp4");
      MfVideoStream stream = new MfVideoStream(address);
      try {
        assertEquals(WIDTH, stream.width());
        assertEquals(HEIGHT, stream.height());
        assertEquals(10.0, stream.duration() / 1e9, 0.1);
        assertTrue(stream.seekable(), "seekable");
        MemorySegment pixels = arena.allocate((long) WIDTH * HEIGHT * 3);
        assertEquals(0, stream.readFrame(pixels, true, 5 * SECOND));
        assertEquals(level(0), gray(pixels), 6);

        assertTrue(stream.seek(6 * SECOND), "seek");
        long time = stream.readFrame(pixels, true, 10 * SECOND);
        assertEquals(6.0, time / 1e9, 0.05);
        assertEquals(level((int) (time / FRAME)), gray(pixels), 6);
      } finally {
        stream.close();
        LocalStreamServer.get().withdraw(address);
      }
      assertTrue(source.requests() > 1, "read by pieces: " + source.requests());
    }
  }

  @Test
  void an_address_that_is_withdrawn_is_refused_without_delay() throws Exception {
    byte[] content = video();
    try (RangeSource source = new RangeSource(server(content), folder.resolve("w.video"), BLOCK)) {
      URI address = LocalStreamServer.get().publish(source, "video.mp4", "video/mp4");
      LocalStreamServer.get().withdraw(address);
      long start = System.nanoTime();
      assertThrows(VideoUnavailableException.class, () -> new MfVideoStream(address));
      assertTrue(System.nanoTime() - start < 20 * SECOND, "the view gets its message");
    }
  }
}
