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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StreamedVideoTest {

  @TempDir Path folder;

  /** A server that answers the ranges of an object, or fails past a number of requests. */
  private static final class Server implements RangeRequester {
    final byte[] content = new byte[3 * RangeSource.BLOCK + 1234];
    int failAfter = Integer.MAX_VALUE;
    int requests;

    Server() {
      new Random(3).nextBytes(content);
    }

    @Override
    public synchronized Answer get(long first, long last, String eTag) throws IOException {
      if (++requests > failAfter) {
        throw new IOException("the server is gone"); // NON-NLS
      }
      int end = (int) Math.min(last, content.length - 1L);
      byte[] part = Arrays.copyOfRange(content, (int) first, end + 1);
      return new Answer(
          206,
          "bytes " + first + "-" + end + "/" + content.length,
          "v1",
          part.length,
          new ByteArrayInputStream(part));
    }
  }

  @Test
  void a_stream_that_cannot_be_played_by_pieces_is_given_whole_as_a_file_of_its_container()
      throws IOException {
    Server server = new Server();
    try (RangeSource source = new RangeSource(server, folder.resolve("stream_1.video"))) {
      // What a player read before it gave up is not asked again
      byte[] some = new byte[100];
      assertEquals(100, source.read(RangeSource.BLOCK + 5L, some, 0, 100));
      Path file = StreamedVideo.whole(source, true);
      assertTrue(file.getFileName().toString().endsWith(".mp4"), file.toString());
      assertArrayEquals(server.content, Files.readAllBytes(file));
      assertTrue(source.complete());
      assertTrue(StreamedVideo.whole(source, false).getFileName().toString().endsWith(".mpg"));
    }
  }

  @Test
  void a_server_that_stops_answering_gives_no_file() throws IOException {
    Server server = new Server();
    // The first request tells the length; the server answers no other
    server.failAfter = 1;
    try (RangeSource source = new RangeSource(server, folder.resolve("stream_2.video"))) {
      assertThrows(IOException.class, () -> StreamedVideo.whole(source, true));
      try (var list = Files.list(folder)) {
        assertEquals(1, list.count(), "only the cache file");
      }
    }
  }
}
