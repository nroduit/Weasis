/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.launcher;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.weasis.pref.ConfigData;
import org.weasis.pref.OriginPolicyAccess;

/** Security: with a link, a trusted server cannot send a download to a server that is not. */
class LinkRedirectTest {

  @TempDir Path tmp;

  private final Map<String, String> received = new ConcurrentHashMap<>();
  private HttpServer server;
  private String trusted;
  private String other;

  @BeforeEach
  void start() throws IOException {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    int port = server.getAddress().getPort();
    trusted = "http://127.0.0.1:" + port;
    other = "http://localhost:" + port; // another origin, same server
    server.createContext(
        "/",
        ex -> {
          String path = ex.getRequestURI().getPath();
          var h = ex.getRequestHeaders();
          received.put(path, h.getFirst("Authorization") + "|" + h.getFirst("Accept"));
          String location =
              switch (path) {
                case "/away" -> other + "/file";
                case "/near" -> "file";
                case "/local" -> tmp.toUri().toString();
                case "/loop" -> "/loop";
                default -> null;
              };
          if (location == null) {
            byte[] body = "content".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, body.length);
            ex.getResponseBody().write(body);
          } else {
            ex.getResponseHeaders().add("Location", location);
            ex.sendResponseHeaders(302, -1);
          }
          ex.close();
        });
    server.start();
    System.setProperty(ConfigData.P_HTTP_AUTHORIZATION, "Bearer x");
  }

  @AfterEach
  void stop() {
    server.stop(0);
    OriginPolicyAccess.reset();
    System.clearProperty(ConfigData.P_HTTP_AUTHORIZATION);
  }

  private static String read(String url) throws IOException {
    try (InputStream in = FileUtil.openStream(URI.create(url).toURL(), false)) {
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  @Test
  void aRedirectToAnUntrustedOriginIsRefusedBeforeConnecting() throws IOException {
    OriginPolicyAccess.trustOnly(tmp, trusted);
    assertAll(
        () -> assertThrows(IOException.class, () -> read(trusted + "/away")),
        () -> assertEquals(null, received.get("/file")),
        () -> assertThrows(IOException.class, () -> read(trusted + "/local")),
        () -> assertThrows(IOException.class, () -> read(trusted + "/loop")),
        () -> assertEquals("content", read(trusted + "/near")),
        () -> assertTrue(received.get("/file").startsWith("Bearer x|")));
  }

  @Test
  void anotherTrustedServerGetsTheHeadersWithoutTheCredentials() throws IOException {
    OriginPolicyAccess.trustOnly(tmp, trusted + "," + other);
    URLConnection connection =
        FileUtil.getAdaptedConnection(URI.create(trusted + "/away").toURL(), false);
    connection.setRequestProperty("Accept", "application/xml");
    try (InputStream in = FileUtil.followRedirects(connection).getInputStream()) {
      assertEquals("content", new String(in.readAllBytes(), StandardCharsets.UTF_8));
    }
    assertEquals("Bearer x|application/xml", received.get("/away"));
    assertEquals("null|application/xml", received.get("/file"));
  }

  @Test
  void withoutALinkTheRedirectsAreFollowed() throws IOException {
    assertEquals("content", read(trusted + "/away"));
  }
}
