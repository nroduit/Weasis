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
import java.util.Random;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.weasis.dicom.video.player.VideoBackends;
import org.weasis.dicom.video.player.VideoEncoder;
import org.weasis.dicom.video.player.VideoEncoder.Quality;
import org.weasis.dicom.video.player.VideoLocation;
import org.weasis.dicom.video.player.VideoStream;
import org.weasis.dicom.video.player.VideoUnavailableException;
import org.weasis.dicom.video.stream.LocalStreamServer;
import org.weasis.dicom.video.stream.RangeRequester;
import org.weasis.dicom.video.stream.RangeSource;

/** Runs on macOS: a video is read at an address of this computer, by range requests. */
class AvResourceTest {

  private static final int WIDTH = 320;
  private static final int HEIGHT = 240;
  private static final long FRAME = 40_000_000L;
  private static final long SECOND = 1_000_000_000L;

  @TempDir Path folder;

  @BeforeAll
  static void needsMacOs() {
    assumeTrue(SystemInfo.isMacOS && Av.isAvailable());
  }

  /**
   * A picture whose upper half has the gray level of its index, over a lower half that does not
   * compress: the file is then longer than a block of the source.
   */
  private static byte[] picture(int index, Random noise) {
    byte[] bgr = new byte[WIDTH * HEIGHT * 3];
    noise.nextBytes(bgr);
    Arrays.fill(bgr, 0, bgr.length / 2, (byte) (20 + 2 * index));
    return bgr;
  }

  /** A video of 100 frames at 25 frames a second. */
  private Path video() throws IOException {
    Path file = folder.resolve("source.mp4");
    Random noise = new Random(7);
    try (VideoEncoder encoder = new AvVideoEncoder(file, WIDTH, HEIGHT, 25, 1, Quality.HIGHER)) {
      for (int i = 0; i < 100; i++) {
        encoder.write(picture(i, noise), FRAME);
      }
    }
    return file;
  }

  /** A server that answers the ranges of a file, and counts them. */
  private static final class Server implements RangeRequester {
    private final byte[] content;
    int requests;

    Server(Path file) throws IOException {
      content = Files.readAllBytes(file);
    }

    @Override
    public synchronized Answer get(long first, long last, String eTag) {
      requests++;
      int to = (int) Math.min(last, content.length - 1);
      byte[] part = Arrays.copyOfRange(content, (int) first, to + 1);
      return new Answer(
          206,
          "bytes " + first + "-" + to + "/" + content.length,
          "\"v1\"",
          part.length,
          new ByteArrayInputStream(part));
    }
  }

  private static int level(MemorySegment pixels) {
    return pixels.get(ValueLayout.JAVA_BYTE, (60L * WIDTH + 160) * 3 + 1) & 0xFF;
  }

  @Test
  void a_video_at_an_address_is_read_by_pieces_and_moved_in() throws Exception {
    assertTrue(VideoBackends.opensAddresses());
    Server server = new Server(video());
    try (RangeSource source = new RangeSource(server, folder.resolve("cache"));
        Arena arena = Arena.ofConfined()) {
      URI address = LocalStreamServer.get().publish(source, "video.mp4", "video/mp4");
      VideoStream stream = VideoBackends.open(new VideoLocation(null, address, true));
      try {
        assertEquals(WIDTH, stream.width());
        assertEquals(HEIGHT, stream.height());
        assertEquals(4.0, stream.duration() / 1e9, 0.05);
        assertTrue(stream.seekable());
        MemorySegment pixels = arena.allocate((long) WIDTH * HEIGHT * 3);
        assertEquals(0, stream.readFrame(pixels, true, 5 * SECOND));
        assertEquals(20, level(pixels), 4, "the picture of the first frame");
        assertTrue(stream.seek(80 * FRAME));
        assertEquals(80 * FRAME, stream.readFrame(pixels, true, 5 * SECOND), FRAME / 2.0);
        assertEquals(20 + 2 * 80, level(pixels), 4, "the picture of the frame 80");
        assertTrue(stream.seek(10 * FRAME));
        assertEquals(10 * FRAME, stream.readFrame(pixels, true, 5 * SECOND), FRAME / 2.0);
        assertEquals(20 + 2 * 10, level(pixels), 4, "the picture of the frame 10");
        assertTrue(server.requests > 0);
      } finally {
        stream.close();
        LocalStreamServer.get().withdraw(address);
      }
    }
  }

  @Test
  void an_address_that_gives_nothing_tells_that_the_video_cannot_play() throws Exception {
    Server server = new Server(video());
    URI address;
    try (RangeSource source = new RangeSource(server, folder.resolve("cache"))) {
      address = LocalStreamServer.get().publish(source, "video.mp4", "video/mp4");
      LocalStreamServer.get().withdraw(address);
    }
    VideoLocation gone = new VideoLocation(null, address, true);
    assertThrows(VideoUnavailableException.class, () -> VideoBackends.open(gone));
  }
}
