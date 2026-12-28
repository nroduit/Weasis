/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.wado;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;
import org.dcm4che3.data.VR;
import org.dcm4che3.io.DicomInputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.weasis.core.api.net.URLParameters;

/** The headers of a slide read from a DICOMweb server into files. */
@DisplayNameGeneration(ReplaceUnderscores.class)
class SlideHeadersTest {

  private static final String SERIES = "/rs/studies/1/series/2";
  private static final byte[] PROFILE = {1, 2, 3, 4};

  /** The body of each path; the others are refused with 501. */
  private final Map<String, String> bodies = new HashMap<>();

  private final List<String> requests = new CopyOnWriteArrayList<>();
  private final List<String> accepts = new CopyOnWriteArrayList<>();
  private final List<String> ranged = new CopyOnWriteArrayList<>();
  private HttpServer server;

  @TempDir Path dir;

  @BeforeEach
  void start() throws IOException {
    server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    server.createContext(
        "/",
        exchange -> {
          String path = exchange.getRequestURI().getPath();
          requests.add(path);
          accepts.add(exchange.getRequestHeaders().getFirst("Accept"));
          String body = bodies.get(path);
          try (exchange) {
            if (path.endsWith("/rendered")) {
              // A server that answers ranges on the first video only
              boolean ranges = path.contains("/1.1/");
              ranged.add(exchange.getRequestHeaders().getFirst("Range"));
              if (ranges) {
                exchange.getResponseHeaders().set("Content-Range", "bytes 0-0/5000");
              }
              exchange.sendResponseHeaders(ranges ? 206 : 200, 1);
              exchange.getResponseBody().write(0);
            } else if (path.contains("/bulk/")) {
              exchange.getResponseHeaders().set("Content-Type", "multipart/related; boundary=XX");
              byte[] head = "--XX\r\nContent-Type: a/b\r\n\r\n".getBytes(StandardCharsets.US_ASCII);
              byte[] tail = "\r\n--XX--\r\n".getBytes(StandardCharsets.US_ASCII);
              exchange.sendResponseHeaders(200, head.length + PROFILE.length + tail.length);
              exchange.getResponseBody().write(head);
              exchange.getResponseBody().write(PROFILE);
              exchange.getResponseBody().write(tail);
            } else if (body == null) {
              exchange.sendResponseHeaders(501, -1);
            } else {
              byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
              exchange.sendResponseHeaders(200, bytes.length);
              exchange.getResponseBody().write(bytes);
            }
          }
        });
    server.start();
  }

  @AfterEach
  void stop() {
    server.stop(0);
  }

  private String url() {
    return "http://localhost:" + server.getAddress().getPort() + SERIES;
  }

  private SlideHeaders reader(Predicate<String> wanted) {
    StreamedSeries series =
        new StreamedSeries(url(), new URLParameters(Map.of("Accept", "multipart/related")), null);
    return new SlideHeaders(
        series, dir, wanted, d -> d.setString(Tag.PatientID, VR.LO, "changed"), () -> false);
  }

  private static String instance(String uid, String sopClass, String type, String more) {
    return """
    {"00080016":{"vr":"UI","Value":["%s"]},
     "00080018":{"vr":"UI","Value":["%s"]},
     "00080008":{"vr":"CS","Value":["ORIGINAL","PRIMARY","%s","NONE"]},
     "00280008":{"vr":"IS","Value":[12]}%s}"""
        .formatted(sopClass, uid, type, more);
  }

  private static String slide(String uid, String type, String more) {
    return instance(uid, UID.VLWholeSlideMicroscopyImageStorage, type, more);
  }

  private static String profile(String uri) {
    return """
    ,"00480105":{"vr":"SQ","Value":[{
       "00480106":{"vr":"SH","Value":["1"]},
       "00282000":{"vr":"OB","BulkDataURI":"%s"}}]},
     "7FE00010":{"vr":"OW","BulkDataURI":"file:///etc/hostname"},
     "00091010":{"vr":"OB","BulkDataURI":"file:///etc/hostname"}"""
        .formatted(uri);
  }

  private static Attributes header(Path file) throws IOException {
    try (DicomInputStream in = new DicomInputStream(file.toFile())) {
      return in.readDataset();
    }
  }

  private long files() throws IOException {
    try (var files = Files.list(dir)) {
      return files.count();
    }
  }

  @Test
  void one_request_gives_the_headers_of_the_series_as_files_without_pixels() throws IOException {
    String bulk = "http://other.example/dicom" + SERIES.substring(3) + "/instances/%s/bulk/1";
    bodies.put(
        SERIES + "/metadata",
        "["
            + String.join(
                ",",
                slide("1.1", "VOLUME", profile(bulk.formatted("1.1"))),
                slide("1.2", "VOLUME", profile(bulk.formatted("1.2"))),
                slide("1.3", "THUMBNAIL", ""),
                instance("1.4", UID.VLMicroscopicImageStorage, "X", ""),
                slide("1.5", "VOLUME", ""))
            + "]");
    List<SlideHeaders.Header> headers = reader(uid -> !"1.5".equals(uid)).read();
    Attributes first = header(headers.getFirst().file());
    Attributes path = first.getNestedDataset(Tag.OpticalPathSequence);
    assertAll(
        () -> assertEquals(4, headers.size()),
        () -> assertEquals("application/dicom+json", accepts.getFirst()),
        () ->
            assertEquals(
                List.of(SERIES + "/metadata", SERIES + "/instances/1.1/bulk/1"),
                requests,
                "the levels share the profile, asked on the server Weasis reaches"),
        () -> assertArrayEquals(PROFILE, path.getBytes(Tag.ICCProfile)),
        () -> assertFalse(first.contains(Tag.PixelData)),
        () -> assertFalse(first.contains(0x00091010)),
        () -> assertEquals(12, first.getInt(Tag.NumberOfFrames, 0)),
        () -> assertEquals("changed", first.getString(Tag.PatientID)),
        () -> assertTrue(headers.get(2).thumbnail()),
        () -> assertNull(headers.get(3).file(), "not a slide: downloaded as before"),
        () -> assertEquals(3, files()));
  }

  @Test
  void the_header_of_a_video_tells_the_syntax_of_its_stream() throws IOException {
    bodies.put(
        SERIES + "/metadata",
        "["
            + instance(
                "1.1",
                UID.VideoPhotographicImageStorage,
                "X",
                ",\"7FE00010\":{\"vr\":\"OB\",\"BulkDataURI\":\"file:///etc/hostname\"}")
            + "]");
    StreamedSeries series = new StreamedSeries(url(), new URLParameters(Map.of()), null);
    List<SlideHeaders.Header> headers =
        new SlideHeaders(series, dir, _ -> true, _ -> {}, () -> false, UID.MPEG4HP41).read();
    Path file = headers.getFirst().file();
    String syntax;
    try (DicomInputStream in = new DicomInputStream(file.toFile())) {
      syntax = in.readFileMetaInformation().getString(Tag.TransferSyntaxUID);
    }
    assertAll(
        () -> assertEquals(1, headers.size(), "any SOP class: the syntax tells a video"),
        () -> assertEquals(UID.MPEG4HP41, syntax),
        () -> assertFalse(header(file).contains(Tag.PixelData)));
  }

  @Test
  void a_video_is_left_on_a_server_that_answers_a_range_with_the_total_length() {
    StreamedSeries series = new StreamedSeries(url(), new URLParameters(Map.of()), null);
    assertAll(
        () -> assertTrue(series.answersRanges(series.videoUrl("1.1"), "video/mp4")),
        () -> assertFalse(series.answersRanges(series.videoUrl("1.2"), "video/mp4"), "200"),
        () -> assertFalse(series.answersRanges(url() + "/nothing", "video/mp4"), "501"),
        () -> assertEquals("bytes=0-0", ranged.getFirst()),
        () -> assertEquals("video/mp4", StreamedSeries.videoType(UID.MPEG4HP41)),
        () -> assertEquals("video/mp4", StreamedSeries.videoType(UID.HEVCMP51)),
        () -> assertEquals("video/mpeg", StreamedSeries.videoType(UID.MPEG2MPML)),
        () -> assertTrue(StreamedSeries.isVideoSyntax(UID.MPEG2MPHL)),
        () -> assertTrue(StreamedSeries.isVideoSyntax(UID.MPEG4HP41BD)),
        () -> assertTrue(StreamedSeries.isVideoSyntax(UID.HEVCM10P51)),
        () -> assertFalse(StreamedSeries.isVideoSyntax(UID.JPEG2000)),
        () -> assertFalse(StreamedSeries.isVideoSyntax(UID.JPEGLSLossless)),
        () -> assertFalse(StreamedSeries.isVideoSyntax(null)));
  }

  @Test
  void each_instance_is_asked_when_the_series_is_refused() throws IOException {
    bodies.put(
        SERIES + "/instances",
        "[" + slide("1.1", "VOLUME", "") + "," + slide("1.2", "VOLUME", "") + "]");
    bodies.put(SERIES + "/instances/1.1/metadata", "[" + slide("1.1", "VOLUME", "") + "]");
    bodies.put(SERIES + "/instances/1.2/metadata", "[" + slide("1.2", "VOLUME", "") + "]");
    List<SlideHeaders.Header> headers = reader(_ -> true).read();
    assertEquals(
        List.of("1.1", "1.2"), headers.stream().map(SlideHeaders.Header::sopInstanceUID).toList());
  }

  @Test
  void nothing_stays_on_the_disk_when_an_answer_is_cut() {
    bodies.put(SERIES + "/metadata", "[" + slide("1.1", "VOLUME", "") + ", {\"0008");
    assertAll(
        () -> assertThrows(IOException.class, () -> reader(_ -> true).read()),
        () -> assertEquals(0, files()));
  }

  @Test
  void a_value_is_only_read_from_the_server_of_the_series() {
    String series = "https://pacs.example/rs/studies/1/series/2";
    String instance = series + "/instances/3";
    assertAll(
        () ->
            assertEquals(
                instance + "/bulk/4",
                SlideHeaders.bulkDataUrl(
                    series, instance, "http://inner:80/x/studies/1/series/2/instances/3/bulk/4")),
        () ->
            assertEquals(
                instance + "/bulk/4", SlideHeaders.bulkDataUrl(series, instance, "bulk/4")),
        () ->
            assertEquals(
                "https://pacs.example/bulk/4",
                SlideHeaders.bulkDataUrl(series, instance, "https://pacs.example/bulk/4")),
        () -> assertNull(SlideHeaders.bulkDataUrl(series, instance, "https://evil.example/4")),
        () -> assertNull(SlideHeaders.bulkDataUrl(series, instance, "file:///etc/passwd")),
        () -> assertNull(SlideHeaders.bulkDataUrl(series, instance, "not an address")),
        () -> assertNull(SlideHeaders.bulkDataUrl(series, instance, "")));
  }
}
