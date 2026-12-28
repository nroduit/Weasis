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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RangeSourceTest {

  private static final int BLOCK = 1000;

  @TempDir Path folder;

  /** A server that holds one object and answers as told. */
  private static final class Server implements RangeRequester {
    byte[] content;
    String eTag = "v1";
    boolean ranges = true;
    boolean wholeToNextRange;
    final List<String> asked = new ArrayList<>();

    Server(int size) {
      content = new byte[size];
      new Random(size).nextBytes(content);
    }

    @Override
    public synchronized Answer get(long first, long last, String validator) {
      asked.add(first + "-" + last);
      if (!ranges || wholeToNextRange) {
        wholeToNextRange = false;
        return new Answer(200, null, eTag, content.length, new ByteArrayInputStream(content));
      }
      int end = (int) Math.min(last, content.length - 1L);
      byte[] part = Arrays.copyOfRange(content, (int) first, end + 1);
      return new Answer(
          206,
          "bytes " + first + "-" + end + "/" + content.length,
          eTag,
          part.length,
          new ByteArrayInputStream(part));
    }
  }

  private static byte[] read(RangeSource source, long position, int count) throws IOException {
    byte[] bytes = new byte[count];
    int done = 0;
    while (done < count) {
      int read = source.read(position + done, bytes, done, count - done);
      if (read <= 0) {
        break;
      }
      done += read;
    }
    return Arrays.copyOf(bytes, done);
  }

  private static void settle(RangeSource source) throws InterruptedException {
    // The blocks ahead are asked for by another thread
    for (int i = 0; i < 200 && !source.complete(); i++) {
      Thread.sleep(5);
    }
  }

  @Test
  void the_first_request_tells_the_length_and_keeps_the_first_block() throws Exception {
    Server server = new Server(10_500);
    try (RangeSource source = new RangeSource(server, folder.resolve("a"), BLOCK)) {
      assertTrue(source.ranged());
      assertEquals(10_500, source.length());
      assertEquals(List.of("0-999"), server.asked);
      // From the cache: the only request it leads to is for the blocks ahead
      assertArrayEquals(Arrays.copyOfRange(server.content, 10, 500), read(source, 10, 490));
      Thread.sleep(100);
      assertEquals(List.of("0-999", "1000-3999"), server.asked);
    }
  }

  @Test
  void a_read_far_into_the_stream_asks_for_its_blocks_only() throws Exception {
    Server server = new Server(50_000);
    try (RangeSource source = new RangeSource(server, folder.resolve("b"), BLOCK)) {
      // Two blocks, 20 and 21, in one request
      assertArrayEquals(
          Arrays.copyOfRange(server.content, 20_500, 21_500), read(source, 20_500, 1000));
      assertEquals("20000-21999", server.asked.get(1));
      Thread.sleep(100);
      // A few blocks ahead were asked for, not the whole stream
      assertFalse(source.complete());
      assertTrue(source.bytesReceived() <= 6L * BLOCK, "received " + source.bytesReceived());
    }
  }

  @Test
  void the_end_of_the_stream_is_read_short_and_nothing_past_it() throws Exception {
    Server server = new Server(2_300);
    try (RangeSource source = new RangeSource(server, folder.resolve("c"), BLOCK)) {
      assertArrayEquals(Arrays.copyOfRange(server.content, 2_000, 2_300), read(source, 2_000, 900));
      assertEquals(-1, source.read(2_300, new byte[10], 0, 10));
      // No request ever names a byte past the end
      assertTrue(server.asked.stream().allMatch(r -> Long.parseLong(r.split("-")[1]) < 2_300));
    }
  }

  @Test
  void a_stream_read_to_its_end_is_a_whole_file() throws Exception {
    Server server = new Server(4_700);
    Path file = folder.resolve("d");
    try (RangeSource source = new RangeSource(server, file, BLOCK)) {
      assertArrayEquals(server.content, read(source, 0, 4_700));
      settle(source);
      assertTrue(source.complete());
      assertArrayEquals(server.content, Files.readAllBytes(source.file()));
    }
    assertFalse(Files.exists(file), "the cache does not outlive the source");
  }

  @Test
  void a_server_without_ranges_gives_the_whole_stream_once() throws Exception {
    Server server = new Server(30_000);
    server.ranges = false;
    try (RangeSource source = new RangeSource(server, folder.resolve("e"), BLOCK)) {
      assertFalse(source.ranged());
      assertArrayEquals(
          Arrays.copyOfRange(server.content, 25_000, 26_000), read(source, 25_000, 1000));
      settle(source);
      assertTrue(source.complete());
      assertEquals(30_000, source.length());
      assertEquals(1, server.asked.size());
    }
  }

  @Test
  void the_whole_stream_answered_to_a_range_is_not_taken_for_the_range() throws Exception {
    Server server = new Server(20_000);
    try (RangeSource source = new RangeSource(server, folder.resolve("f"), BLOCK)) {
      server.wholeToNextRange = true;
      assertThrows(IOException.class, () -> source.read(10_000, new byte[100], 0, 100));
      // The next request is answered as a range again
      assertArrayEquals(
          Arrays.copyOfRange(server.content, 10_000, 10_100), read(source, 10_000, 100));
    }
  }

  @Test
  void an_object_that_changed_on_the_server_starts_the_cache_again() throws Exception {
    Server server = new Server(20_000);
    try (RangeSource source = new RangeSource(server, folder.resolve("g"), BLOCK)) {
      read(source, 0, 500);
      Thread.sleep(100);
      byte[] other = new byte[20_000];
      new Random(7).nextBytes(other);
      synchronized (server) {
        server.content = other;
        server.eTag = "v2";
      }
      // A block not in the cache is asked for: its answer tells the change
      assertArrayEquals(Arrays.copyOfRange(other, 15_000, 15_100), read(source, 15_000, 100));
      // The first block is read again from the server, not from the old cache
      assertArrayEquals(Arrays.copyOfRange(other, 0, 500), read(source, 0, 500));
    }
  }

  @Test
  void the_total_length_is_read_from_the_content_range() {
    assertEquals(14_417_560, RangeSource.totalOf("bytes 0-1023/14417560"));
    assertEquals(-1, RangeSource.totalOf("bytes 0-1023/*"));
    assertEquals(-1, RangeSource.totalOf(null));
  }

  @Test
  void the_framework_reads_ranges_from_the_local_address() throws Exception {
    Server server = new Server(9_000);
    try (RangeSource source = new RangeSource(server, folder.resolve("h"), BLOCK)) {
      LocalStreamServer local = LocalStreamServer.get();
      URI address = local.publish(source, "video.mp4", "video/mp4");
      assertEquals("127.0.0.1", address.getHost());

      assertArrayEquals(
          Arrays.copyOfRange(server.content, 3_000, 5_000), get(address, "bytes=3000-4999", 206));
      assertArrayEquals(
          Arrays.copyOfRange(server.content, 8_000, 9_000), get(address, "bytes=8000-", 206));
      assertArrayEquals(
          Arrays.copyOfRange(server.content, 8_900, 9_000), get(address, "bytes=-100", 206));
      assertArrayEquals(server.content, get(address, null, 200));
      get(address, "bytes=9000-", 416);

      // Another address of the same server tells nothing
      get(URI.create(address.toString().replace("video.mp4", "other.mp4")), null, 404);
      local.withdraw(address);
      get(address, null, 404);
    }
  }

  private static byte[] get(URI address, String range, int expected) throws IOException {
    HttpURLConnection connection = (HttpURLConnection) address.toURL().openConnection();
    if (range != null) {
      connection.setRequestProperty("Range", range);
    }
    assertEquals(expected, connection.getResponseCode());
    if (expected >= 400) {
      return new byte[0];
    }
    if (expected == 206) {
      assertTrue(connection.getHeaderField("Content-Range").endsWith("/9000"));
    }
    assertEquals("bytes", connection.getHeaderField("Accept-Ranges"));
    try (var in = connection.getInputStream()) {
      return in.readAllBytes();
    }
  }

  @Test
  void a_range_header_is_read_in_its_three_forms() {
    assertEquals(
        new LocalStreamServer.Range(0, 1023), LocalStreamServer.parse("bytes=0-1023", 5000));
    assertEquals(
        new LocalStreamServer.Range(100, 4999), LocalStreamServer.parse("bytes=100-", 5000));
    assertEquals(
        new LocalStreamServer.Range(4900, 4999), LocalStreamServer.parse("bytes=-100", 5000));
    assertEquals(
        new LocalStreamServer.Range(100, 4999), LocalStreamServer.parse("bytes=100-9999", 5000));
    assertEquals(null, LocalStreamServer.parse("bytes=5000-", 5000));
    assertEquals(null, LocalStreamServer.parse("bytes=0-10,20-30", 5000));
    assertEquals(null, LocalStreamServer.parse("items=0-10", 5000));
  }
}
