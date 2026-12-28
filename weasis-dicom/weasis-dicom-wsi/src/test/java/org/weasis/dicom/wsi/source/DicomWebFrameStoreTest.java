/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.wsi.source;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;
import org.dcm4che3.data.VR;
import org.dcm4che3.image.PhotometricInterpretation;
import org.dcm4che3.img.stream.BytesWithImageDescriptor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.weasis.core.api.net.HttpStatusException;
import org.weasis.core.api.net.URLParameters;
import org.weasis.dicom.explorer.wado.StreamedSeries;
import org.weasis.dicom.wsi.model.SyntheticSlides;

/** Frames read from DICOMweb servers that understand the media types each in their own way. */
@DisplayNameGeneration(ReplaceUnderscores.class)
class DicomWebFrameStoreTest {

  private static final String ANY_SYNTAX =
      "multipart/related; type=\"application/octet-stream\"; transfer-syntax=*";
  private static final int TILE = 4;
  private static final int NATIVE_LENGTH = TILE * TILE * 3;

  /** What the server answers to a request, by its Accept header. */
  private interface Answer {
    void send(HttpExchange exchange, List<Integer> frames, String accept) throws IOException;
  }

  private record Asked(String path, String accept) {}

  private final List<Asked> requests = new CopyOnWriteArrayList<>();
  private final ExecutorService executor = Executors.newCachedThreadPool();
  private HttpServer server;
  private volatile Answer answer;

  @TempDir Path dir;

  @BeforeEach
  void start() throws IOException {
    server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    server.setExecutor(executor);
    server.createContext(
        "/rs",
        exchange -> {
          String path = exchange.getRequestURI().getPath();
          String accept = exchange.getRequestHeaders().getFirst("Accept");
          requests.add(new Asked(path.substring(path.indexOf("/frames/") + 8), accept));
          List<Integer> frames = new ArrayList<>();
          for (String n :
              path.replace("/rendered", "").substring(path.indexOf("/frames/") + 8).split(",")) {
            frames.add(Integer.valueOf(n));
          }
          try (exchange) {
            answer.send(exchange, frames, accept);
          }
        });
    server.start();
  }

  @AfterEach
  void stop() {
    server.stop(0);
    executor.shutdownNow();
  }

  // ---- The server

  private static byte[] jpeg(int frame) {
    return new byte[] {
      (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xC0, 0, 4, 1, 2, (byte) frame
    };
  }

  private static byte[] jpeg2000(int frame) {
    return new byte[] {(byte) 0xFF, 0x4F, (byte) 0xFF, 0x51, 0, 4, 1, 2, (byte) frame};
  }

  private static byte[] pixels(int frame) {
    byte[] b = new byte[NATIVE_LENGTH];
    b[0] = (byte) frame;
    return b;
  }

  private interface Frames {
    byte[] of(int frame);
  }

  private static void multipart(
      HttpExchange exchange, List<Integer> frames, String type, Frames source) throws IOException {
    ByteArrayOutputStream body = new ByteArrayOutputStream();
    for (int frame : frames) {
      body.writeBytes(
          ("--XX\r\nContent-Type: " + type + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
      body.writeBytes(source.of(frame));
      body.writeBytes("\r\n".getBytes(StandardCharsets.US_ASCII));
    }
    body.writeBytes("--XX--\r\n".getBytes(StandardCharsets.US_ASCII));
    exchange
        .getResponseHeaders()
        .set("Content-Type", "multipart/related; type=\"application/octet-stream\"; boundary=XX");
    exchange.sendResponseHeaders(200, body.size());
    exchange.getResponseBody().write(body.toByteArray());
  }

  private static void status(HttpExchange exchange, int code) throws IOException {
    exchange.sendResponseHeaders(code, -1);
  }

  /** Gives the stored frame for any syntax, transcodes for any type. */
  private static void likeOrthanc(HttpExchange exchange, List<Integer> frames, String accept)
      throws IOException {
    if (ANY_SYNTAX.equals(accept)) {
      multipart(
          exchange,
          frames,
          "image/jpeg; transfer-syntax=" + UID.JPEGBaseline8Bit,
          DicomWebFrameStoreTest::jpeg);
    } else {
      multipart(exchange, frames, "application/octet-stream", DicomWebFrameStoreTest::pixels);
    }
  }

  /** Decompresses for any syntax, gives the stored frame for any type. */
  private static void likeDcm4chee(HttpExchange exchange, List<Integer> frames, String accept)
      throws IOException {
    if ("*/*".equals(accept)) {
      multipart(
          exchange,
          frames,
          "image/jp2;transfer-syntax=1.2.840.10008.1.2.4.91",
          DicomWebFrameStoreTest::jpeg2000);
    } else {
      multipart(exchange, frames, "application/octet-stream", DicomWebFrameStoreTest::pixels);
    }
  }

  // ---- The store

  private static Attributes level(String uid, int side, String photometric) {
    Attributes dcm = SyntheticSlides.tiledFull(uid, side, side, TILE);
    dcm.setInt(Tag.SamplesPerPixel, VR.US, 3);
    dcm.setString(Tag.PhotometricInterpretation, VR.CS, photometric);
    dcm.setInt(Tag.PlanarConfiguration, VR.US, 0);
    dcm.setInt(Tag.BitsAllocated, VR.US, 8);
    dcm.setInt(Tag.BitsStored, VR.US, 8);
    dcm.setInt(Tag.HighBit, VR.US, 7);
    dcm.setInt(Tag.PixelRepresentation, VR.US, 0);
    return dcm;
  }

  private DicomWebFrameStore store(long cacheSize, String photometric) {
    StreamedSeries series =
        new StreamedSeries(
            "http://localhost:%d/rs/studies/1/series/2".formatted(server.getAddress().getPort()),
            new URLParameters(Map.of("accept", "application/dicom", "X-Key", "k")),
            null);
    return new DicomWebFrameStore(
        series,
        List.of(level("1.1", 40, photometric), level("1.2", 20, photometric)),
        dir,
        cacheSize);
  }

  private static Map<Integer, BytesWithImageDescriptor> read(
      FrameStore store, String uid, Integer... frames) throws IOException {
    Map<Integer, BytesWithImageDescriptor> read = new TreeMap<>();
    store.frames(uid, List.of(frames), read::put, ReadTicket.none());
    return read;
  }

  private static int lastByte(BytesWithImageDescriptor frame) throws IOException {
    byte[] bytes = frame.getBytes(0).array();
    return bytes[bytes.length - 1];
  }

  @Test
  void the_slide_is_built_from_the_headers() {
    try (DicomWebFrameStore store = store(0, "YBR_FULL_422")) {
      assertAll(
          () -> assertEquals(1, store.slides().size()),
          () -> assertEquals(2, store.slides().getFirst().levels().size()),
          () -> assertTrue(store.isRemote()),
          () -> assertTrue(requests.isEmpty()));
    }
  }

  @Test
  void the_first_answer_with_a_codestream_is_kept_and_the_rest_asked_in_one_ordered_request()
      throws IOException {
    answer = DicomWebFrameStoreTest::likeOrthanc;
    try (DicomWebFrameStore store = store(0, "YBR_FULL_422")) {
      Map<Integer, BytesWithImageDescriptor> read = read(store, "1.1", 5, 4, 9, 7);
      assertAll(
          () ->
              assertEquals(
                  List.of(
                      new Asked("5", ANY_SYNTAX),
                      new Asked("4", ANY_SYNTAX), // timed, to compare the lists with
                      new Asked("7,9", ANY_SYNTAX)),
                  requests),
          () -> assertEquals(4, read.size()),
          () -> assertEquals(9, lastByte(read.get(9))),
          () -> assertEquals(7, lastByte(read.get(7))),
          () -> assertEquals(UID.JPEGBaseline8Bit, read.get(5).getTransferSyntax()),
          () -> assertFalse(store.isRendered()));
    }
  }

  @Test
  void a_server_that_decompresses_is_asked_another_way() throws IOException {
    answer = DicomWebFrameStoreTest::likeDcm4chee;
    try (DicomWebFrameStore store = store(0, "YBR_ICT")) {
      Map<Integer, BytesWithImageDescriptor> read = read(store, "1.1", 1, 2);
      assertEquals(
          List.of(new Asked("1", ANY_SYNTAX), new Asked("1", "*/*"), new Asked("2", "*/*")),
          requests);
      requests.clear();
      read(store, "1.2", 3);
      assertAll(
          () -> assertEquals(UID.JPEG2000, read.get(1).getTransferSyntax()),
          () -> assertEquals(2, lastByte(read.get(2))),
          () ->
              assertEquals(
                  List.of(new Asked("3", "*/*")),
                  requests,
                  "the way that worked is tried first for the other instances"));
    }
  }

  @Test
  void native_frames_are_read_with_the_colors_the_server_gives() throws IOException {
    answer =
        (exchange, frames, _) ->
            multipart(exchange, frames, "application/octet-stream", DicomWebFrameStoreTest::pixels);
    try (DicomWebFrameStore stored = store(0, "RGB");
        DicomWebFrameStore decompressed = store(0, "YBR_ICT")) {
      BytesWithImageDescriptor rgb = stored.frame("1.1", 3);
      BytesWithImageDescriptor changed = decompressed.frame("1.1", 3);
      assertAll(
          () -> assertEquals(UID.ExplicitVRLittleEndian, rgb.getTransferSyntax()),
          () -> assertArrayEquals(pixels(3), rgb.getBytes(2).array()),
          () -> assertEquals(100, rgb.getImageDescriptor().getFrames()),
          () ->
              assertEquals(
                  PhotometricInterpretation.RGB,
                  changed.getImageDescriptor().getPhotometricInterpretation()));
    }
  }

  @Test
  void a_named_syntax_is_asked_when_the_open_requests_are_refused() throws IOException {
    answer =
        (exchange, frames, accept) -> {
          if (accept.contains(UID.JPEG2000)) {
            multipart(exchange, frames, "image/jp2", DicomWebFrameStoreTest::jpeg2000);
          } else {
            status(exchange, 406);
          }
        };
    try (DicomWebFrameStore store = store(0, "YBR_ICT")) {
      Map<Integer, BytesWithImageDescriptor> read = read(store, "1.1", 1, 2, 3);
      assertAll(
          () -> assertEquals(3, read.size()),
          () -> assertEquals(UID.JPEG2000, read.get(3).getTransferSyntax()),
          () -> assertFalse(store.isRendered()));
    }
  }

  @Test
  void the_rendering_of_the_server_is_the_last_resort_and_says_so() throws IOException {
    answer =
        (exchange, frames, _) -> {
          if (exchange.getRequestURI().getPath().endsWith("/rendered")) {
            byte[] body = jpeg(frames.getFirst());
            exchange.getResponseHeaders().set("Content-Type", "image/jpeg");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
          } else {
            status(exchange, 406);
          }
        };
    try (DicomWebFrameStore store = store(0, "RGB")) {
      Map<Integer, BytesWithImageDescriptor> read = read(store, "1.1", 1, 2);
      assertAll(
          () -> assertEquals(2, lastByte(read.get(2))),
          () -> assertEquals("2/rendered", requests.getLast().path()),
          () -> assertEquals("image/jpeg", requests.getLast().accept()),
          () -> assertTrue(store.isRendered()),
          () ->
              assertEquals(
                  PhotometricInterpretation.YBR_FULL_422,
                  read.get(1).getImageDescriptor().getPhotometricInterpretation()));
    }
  }

  @Test
  void a_server_out_of_order_is_not_asked_another_way() throws IOException {
    answer = (exchange, _, _) -> status(exchange, 503);
    try (DicomWebFrameStore store = store(0, "YBR_FULL_422")) {
      HttpStatusException e = assertThrows(HttpStatusException.class, () -> store.frame("1.1", 1));
      assertEquals(503, e.getStatusCode());
      assertEquals(1, requests.size());

      answer = DicomWebFrameStoreTest::likeOrthanc;
      assertEquals(UID.JPEGBaseline8Bit, store.frame("1.1", 1).getTransferSyntax());
    }
  }

  @Test
  void a_server_that_refuses_lists_is_asked_one_frame_at_a_time() throws IOException {
    answer =
        (exchange, frames, accept) -> {
          if (frames.size() > 1) {
            status(exchange, 400);
          } else {
            likeOrthanc(exchange, frames, accept);
          }
        };
    try (DicomWebFrameStore store = store(0, "YBR_FULL_422")) {
      assertEquals(4, read(store, "1.1", 1, 2, 3, 4).size());
      requests.clear();
      assertEquals(2, read(store, "1.1", 5, 6).size());
      assertEquals(List.of("5", "6"), requests.stream().map(Asked::path).toList());
    }
  }

  private List<String> pathsAfterTrial(int singleMillis, int listMillis) throws IOException {
    answer =
        (exchange, frames, accept) -> {
          LockSupport.parkNanos(
              TimeUnit.MILLISECONDS.toNanos(frames.size() > 1 ? listMillis : singleMillis));
          likeOrthanc(exchange, frames, accept);
        };
    try (DicomWebFrameStore store = store(0, "YBR_FULL_422")) {
      read(store, "1.1", 1, 2, 3, 4);
      requests.clear();
      assertEquals(6, read(store, "1.1", 5, 6, 7, 8, 9, 10).size());
      return requests.stream().map(Asked::path).toList();
    }
  }

  @Test
  void the_frames_are_asked_the_way_the_server_is_the_fastest() throws IOException {
    assertEquals(List.of("5", "6", "7", "8", "9", "10"), pathsAfterTrial(0, 400));
    assertEquals(List.of("5,6,7,8,9,10"), pathsAfterTrial(100, 0));
  }

  @Test
  void the_frames_a_short_answer_leaves_out_are_asked_again() throws IOException {
    answer = (exchange, frames, accept) -> likeOrthanc(exchange, frames.subList(0, 1), accept);
    try (DicomWebFrameStore store = store(0, "YBR_FULL_422")) {
      Map<Integer, BytesWithImageDescriptor> read = read(store, "1.1", 1, 2, 3);
      assertEquals(3, read.size());
      assertEquals(3, lastByte(read.get(3)));
    }
  }

  @Test
  void a_broken_connection_is_tried_again_once() throws IOException {
    answer = DicomWebFrameStoreTest::likeOrthanc;
    try (DicomWebFrameStore store = store(0, "YBR_FULL_422")) {
      store.frame("1.1", 1);
      requests.clear();
      answer =
          (exchange, frames, accept) -> {
            if (requests.size() == 1) {
              exchange.getResponseHeaders().set("Content-Type", "multipart/related; boundary=XX");
              exchange.sendResponseHeaders(200, 1000);
              exchange.getResponseBody().write("--XX\r\n".getBytes(StandardCharsets.US_ASCII));
            } else {
              likeOrthanc(exchange, frames, accept);
            }
          };
      assertEquals(2, lastByte(store.frame("1.1", 2)));
      assertEquals(2, requests.size());
    }
  }

  @Test
  void a_frame_received_is_read_from_the_disk_until_the_store_is_closed() throws Exception {
    answer = DicomWebFrameStoreTest::likeOrthanc;
    DicomWebFrameStore store = store(1000, "YBR_FULL_422");
    read(store, "1.1", 1, 2);
    requests.clear();
    Map<Integer, BytesWithImageDescriptor> read = read(store, "1.1", 1, 2, 3);
    assertAll(
        () -> assertEquals(List.of("3"), requests.stream().map(Asked::path).toList()),
        () -> assertArrayEquals(jpeg(2), read.get(2).getBytes(1).array()),
        () -> assertEquals(UID.JPEGBaseline8Bit, read.get(2).getTransferSyntax()));
    store.close();
    long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
    while (countFiles() > 0 && System.nanoTime() < end) {
      Thread.sleep(10);
    }
    assertEquals(0, countFiles());
  }

  @Test
  void a_full_cache_takes_no_more_frames() throws IOException {
    answer = DicomWebFrameStoreTest::likeOrthanc;
    try (DicomWebFrameStore store = store(jpeg(1).length, "YBR_FULL_422")) {
      read(store, "1.1", 1, 2);
      requests.clear();
      read(store, "1.1", 1, 2);
      assertEquals(List.of("2"), requests.stream().map(Asked::path).toList());
    }
  }

  private long countFiles() throws IOException {
    try (var files = Files.list(dir)) {
      return files.count();
    }
  }

  @Test
  void a_read_given_up_ends_at_once_without_an_error() throws Exception {
    CountDownLatch asked = new CountDownLatch(1);
    CountDownLatch done = new CountDownLatch(1);
    answer =
        (exchange, frames, accept) -> {
          if (frames.contains(1)) {
            likeOrthanc(exchange, frames, accept);
            return;
          }
          asked.countDown();
          try {
            done.await(20, TimeUnit.SECONDS);
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          }
        };
    try (DicomWebFrameStore store = store(0, "YBR_FULL_422")) {
      store.frame("1.1", 1);
      ReadTicket ticket = new ReadTicket();
      List<Integer> received = new CopyOnWriteArrayList<>();
      CompletableFuture<Boolean> read =
          CompletableFuture.supplyAsync(
              () -> {
                try {
                  store.frames("1.1", List.of(2, 3), (n, _) -> received.add(n), ticket);
                } catch (IOException e) {
                  throw new IllegalStateException(e);
                }
                return Thread.currentThread().isInterrupted();
              },
              executor);
      assertTrue(asked.await(10, TimeUnit.SECONDS));
      ticket.cancel();
      assertFalse(read.get(10, TimeUnit.SECONDS), "the thread goes back to its pool as it was");
      assertTrue(received.isEmpty());
    } finally {
      done.countDown();
    }
  }

  @Test
  void the_bytes_tell_the_transfer_syntax_when_the_server_does_not() {
    byte[] lossless = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xC3, 0, 4, 1, 2};
    byte[] whitePixels = pixels(0);
    whitePixels[0] = (byte) 0xFF;
    whitePixels[1] = 0x0A;
    assertAll(
        () ->
            assertEquals(
                UID.JPEGBaseline8Bit, RemoteFrame.transferSyntaxOf(jpeg(1), null, NATIVE_LENGTH)),
        () ->
            assertEquals(
                UID.JPEGLosslessSV1, RemoteFrame.transferSyntaxOf(lossless, "", NATIVE_LENGTH)),
        () ->
            assertEquals(
                UID.JPEG2000Lossless,
                RemoteFrame.transferSyntaxOf(jpeg2000(1), UID.JPEG2000Lossless, NATIVE_LENGTH)),
        () ->
            assertEquals(
                UID.ExplicitVRLittleEndian,
                RemoteFrame.transferSyntaxOf(pixels(1), UID.JPEG2000, NATIVE_LENGTH),
                "decompressed, whatever the server says"),
        () ->
            assertEquals(
                UID.ExplicitVRLittleEndian,
                RemoteFrame.transferSyntaxOf(whitePixels, null, NATIVE_LENGTH)));
  }
}
