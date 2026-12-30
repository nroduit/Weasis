/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.bootstrap;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.weasis.bootstrap.Origins.Decision;

/** Security of a launch from a weasis:// link in the bootstrap (GHSA-6xv9, GHSA-395q). */
class LinkOriginsTest {

  @TempDir Path tmp;

  @AfterEach
  void reset() {
    Origins.disable();
    List.of(Origins.P_ALLOWED, Origins.P_REFUSED, Origins.P_TRUSTED, "weasis.pref.url")
        .forEach(System::clearProperty);
  }

  @Test
  void installedFilesAndAdminOriginsPassOthersAreAskedOnce() throws IOException {
    Path app = Files.createDirectories(tmp.resolve("app"));
    List<String> asked = new ArrayList<>();
    Origins o =
        new Origins(
            app,
            "https://pacs.org, http://hub.org:8080",
            tmp.resolve("store.properties"),
            origin -> {
              asked.add(origin);
              return Decision.REFUSE;
            });
    assertAll(
        () -> assertTrue(o.check(app.resolve("conf/base.json").toUri(), "")),
        () -> assertTrue(o.check(URI.create("https://PACS.org:443/weasis/conf/base.json"), "")),
        () -> assertTrue(o.check(URI.create("http://hub.org:8080/set/launcher.jar"), "")),
        () -> assertFalse(o.check(URI.create("http://attacker.lab/conf/base.json"), "")),
        () -> assertFalse(o.check(URI.create("http://attacker.lab/set/launcher.jar"), "")),
        () -> assertFalse(o.check(tmp.resolve("Downloads/wcfg.xml").toUri(), "")),
        () -> assertFalse(o.check(URI.create("ftp://attacker.lab/x"), "")),
        () -> assertEquals(List.of("http://attacker.lab"), asked),
        // The launcher receives the decision and does not ask again
        () -> assertEquals("http://attacker.lab", System.getProperty(Origins.P_REFUSED)),
        () -> assertEquals("", System.getProperty(Origins.P_ALLOWED)));
  }

  @Test
  void alwaysIsKeptOnceIsNot() {
    Path store = tmp.resolve("store.properties");
    assertTrue(
        new Origins(tmp, null, store, o -> Decision.ONCE).check(URI.create("https://a.org/x"), ""));
    assertFalse(Files.exists(store));
    assertTrue(
        new Origins(tmp, null, store, o -> Decision.ALWAYS)
            .check(URI.create("https://b.org/x"), ""));
    Origins next =
        new Origins(
            tmp,
            null,
            store,
            o -> {
              throw new AssertionError("asked again for " + o);
            });
    assertTrue(next.check(URI.create("https://b.org/other"), ""));
  }

  @Test
  void httpRefusesAnUntrustedOriginBeforeConnecting() {
    Origins.set(new Origins(tmp, null, null, o -> Decision.REFUSE));
    assertThrows(
        IOException.class,
        () -> new Http(Map.of()).fetch(URI.create("http://127.0.0.1:9/conf/base.json")));
  }

  @Test
  void withoutALinkNothingIsChecked() {
    Origins.disable();
    assertTrue(Origins.allows(URI.create("http://anything.org/x"), ""));
    assertTrue(ConfigSource.isLink(new String[] {"weasis://?%24dicom%3Aload"}));
    assertFalse(ConfigSource.isLink(new String[] {"$dicom:load", "-l", "/tmp/x"}));
  }

  /** The servers the installation names in its own options need no question from a link. */
  @Test
  void theServersOfTheInstallationOptionsAreTrusted() {
    System.clearProperty(Origins.P_TRUSTED);
    System.setProperty(Contract.P_CONFIG_URL, "https://hub.org/weasisconfig/ws/launchConfig");
    System.setProperty(Contract.P_CODEBASE_URL, "file:/opt/elsewhere");
    try {
      Set<String> trusted = Origins.parseList(Origins.adminList());
      assertEquals(Set.of("https://hub.org"), trusted);
      // the service a link names stays a property of the launch, never an option of the JVM
      String config = "$weasis:config wcfg=\"http://attacker.lab/cfg\""; // NON-NLS
      String link = "weasis://?" + URLEncoder.encode(config, StandardCharsets.UTF_8);
      ConfigSource.resolve(new String[] {link}, tmp, null);
      assertEquals(Set.of("https://hub.org"), Origins.parseList(Origins.adminList()));
    } finally {
      System.clearProperty(Contract.P_CONFIG_URL);
      System.clearProperty(Contract.P_CODEBASE_URL);
    }
  }

  @Test
  void aLinkCannotSetTheTrustedOriginsNorTheBootstrapKeys() {
    System.clearProperty(Origins.P_TRUSTED);
    String config =
        "$weasis:config pro=\"weasis.trusted.origins http://attacker.lab\"" // NON-NLS
            + " pro=\"weasis.bootstrap.integrity digest\""
            + " pro=\"weasis.config.cache /tmp/x\""
            + " pro=\"weasis.integrity none\""
            + " pro=\"weasis.pref.url https://pacs.org/prefs\"";
    String link = "weasis://?" + URLEncoder.encode(config, StandardCharsets.UTF_8);
    // The service is not fetched without an Http; the properties of the link are read
    ConfigSource source = ConfigSource.resolve(new String[] {link}, tmp, null);
    assertTrue(source.configUri().isEmpty());
    assertNull(System.getProperty(Origins.P_TRUSTED));
  }

  @Test
  void siteFileKeysAndRules() throws IOException {
    Path file = tmp.resolve(SiteFile.FILE_NAME);
    Files.writeString(
        file,
        "[site]\nweasis.trusted.origins=https://pacs.org\nweasis.bootstrap.integrity=digest\n"
            + "weasis.config.dir=/tmp/x\nhttps.proxyHost=proxy.lan\nfelix.cm.dir=/tmp/x\n");
    System.clearProperty(Origins.P_TRUSTED);
    System.clearProperty("https.proxyHost");
    try {
      List<String> applied = SiteFile.apply(file, Optional.empty());
      assertAll(
          () ->
              assertEquals(
                  List.of("https.proxyHost", Origins.P_TRUSTED),
                  applied.stream().sorted().toList()),
          () -> assertEquals("https://pacs.org", System.getProperty(Origins.P_TRUSTED)),
          () -> assertNull(System.getProperty("weasis.bootstrap.integrity")),
          () -> assertNull(System.getProperty("weasis.config.dir")),
          // Created by the user running the test, not by root: ignored
          () -> assertTrue(SiteFile.checkProtected(file, tmp).isPresent()),
          () -> assertTrue(SiteFile.apply(file, Optional.of("not protected")).isEmpty()));
    } finally {
      System.clearProperty(Origins.P_TRUSTED);
      System.clearProperty("https.proxyHost");
    }
  }

  /** A trusted server cannot send the download to a server that is not. */
  @Test
  void aRedirectIsCheckedLikeTheFirstAddress() throws IOException {
    List<String> requested = new CopyOnWriteArrayList<>();
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    int port = server.getAddress().getPort();
    server.createContext(
        "/",
        ex -> {
          String path = ex.getRequestURI().getPath();
          requested.add(path);
          if ("/ok".equals(path)) {
            ex.sendResponseHeaders(200, 2);
            ex.getResponseBody().write(new byte[] {'o', 'k'});
          } else {
            String host = "/away".equals(path) ? "http://localhost:" + port : "";
            ex.getResponseHeaders().add("Location", host + "/ok");
            ex.sendResponseHeaders(302, -1);
          }
          ex.close();
        });
    server.start();
    try {
      String trusted = "http://127.0.0.1:" + port;
      Origins.set(new Origins(tmp, trusted, null, o -> Decision.REFUSE));
      Http http = new Http(Map.of());
      assertThrows(IOException.class, () -> http.fetch(URI.create(trusted + "/away")));
      assertFalse(requested.contains("/ok"));
      assertEquals("ok", new String(http.fetch(URI.create(trusted + "/near"))));
    } finally {
      server.stop(0);
    }
  }
}
