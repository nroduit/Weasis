/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.pref;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLConnection;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.weasis.launcher.FileUtil;
import org.weasis.pref.OriginPolicy.Decision;

/** Security: what the user preferences and a remote preferences service cannot set. */
class LauncherOwnedKeysTest {

  @TempDir Path tmp;

  @Test
  void preferencesCannotConfigureTheFramework() {
    List<String> framework =
        List.of(
            "weasis.plugins.policy",
            "weasis.plugins.dir",
            "weasis.plugins.lock",
            "weasis.plugin.cache.dir",
            "weasis.integrity",
            "weasis.integrity.keys.dir",
            "weasis.config.cache",
            "weasis.bootstrap.origins.allowed",
            "jogamp.primary.library.path",
            "flatlaf.nativeLibraryPath");
    List<String> remoteOnly =
        List.of(
            "weasis.commands.remote.enabled",
            "weasis.commands.policy.files.write.roots",
            "org.apache.sling.commons.log.file",
            "org.apache.sling.commons.log.file.pattern",
            "weasis.pref.dir",
            "weasis.pref.url",
            "weasis.package.refused",
            "weasis.resources.path",
            "weasis.resources.url",
            "weasis.codebase.url",
            "weasis.i18n",
            "weasis.path",
            "weasis.config.dir",
            "weasis.portable.dir",
            "weasis.stat.url",
            "weasis.settings.locked",
            "http.authorization",
            "http.proxyAuth",
            "user.home",
            "java.library.path");
    List<String> userPreferences =
        List.of(
            "weasis.theme",
            "flatlaf.uiScale",
            "locale.lang.code",
            "org.apache.sling.commons.log.level",
            "org.apache.sling.commons.log.file.activate",
            "org.apache.sling.commons.log.file.number",
            "weasis.show.update.next.release",
            "flatlaf.useSystemFileChooser");
    assertAll(
        () -> framework.forEach(k -> assertTrue(ConfigData.isFrameworkKey(k), k)),
        () -> framework.forEach(k -> assertTrue(ConfigData.isLauncherOwned(k), k)),
        () -> remoteOnly.forEach(k -> assertFalse(ConfigData.isFrameworkKey(k), k)),
        () -> remoteOnly.forEach(k -> assertTrue(ConfigData.isLauncherOwned(k), k)),
        () -> userPreferences.forEach(k -> assertFalse(ConfigData.isLauncherOwned(k), k)));
  }

  @Test
  void credentialsGoOnlyToTrustedOrigins() throws Exception {
    Map<String, String> received = new ConcurrentHashMap<>();
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/",
        exchange -> {
          String auth = exchange.getRequestHeaders().getFirst("Authorization");
          String proxy = exchange.getRequestHeaders().getFirst("Proxy-Authorization");
          received.put(
              exchange.getRequestURI().getPath(),
              (auth == null ? "-" : auth) + "|" + (proxy == null ? "-" : proxy));
          exchange.sendResponseHeaders(204, -1);
          exchange.close();
        });
    server.start();
    int port = server.getAddress().getPort();
    String trusted = "http://127.0.0.1:" + port; // NON-NLS
    String untrusted = "http://localhost:" + port; // NON-NLS, another origin, same server
    System.setProperty(ConfigData.P_HTTP_AUTHORIZATION, "Bearer secret"); // NON-NLS
    System.setProperty("http.proxyAuth", "user:pass"); // NON-NLS
    try {
      OriginPolicy.set(new OriginPolicy(tmp, trusted, null, o -> Decision.REFUSE));
      request(untrusted + "/attacker");
      request(trusted + "/pacs");
      OriginPolicy.set(null);
      request(untrusted + "/nolink");
      assertAll(
          () -> assertEquals("-|-", received.get("/attacker")),
          () -> assertTrue(received.get("/pacs").startsWith("Bearer secret|")),
          () -> assertTrue(received.get("/nolink").startsWith("Bearer secret|")));
    } finally {
      server.stop(0);
      OriginPolicy.set(null);
      System.clearProperty(ConfigData.P_HTTP_AUTHORIZATION);
      System.clearProperty("http.proxyAuth"); // NON-NLS
    }
  }

  private static void request(String url) throws Exception {
    URLConnection c = FileUtil.getAdaptedConnection(URI.create(url).toURL(), false);
    ((HttpURLConnection) c).getResponseCode();
  }

  @Test
  void trustedNeverAsks() {
    OriginPolicy policy =
        new OriginPolicy(
            tmp,
            "https://pacs.org",
            null,
            o -> {
              throw new AssertionError("asked for " + o);
            });
    assertAll(
        () -> assertTrue(policy.isTrusted("https://pacs.org/a")),
        () -> assertFalse(policy.isTrusted("https://attacker.lab/a")),
        () -> assertTrue(policy.isTrusted(tmp.resolve("conf/base.json").toUri().toString())),
        () -> assertFalse(policy.isTrusted("file:/etc/passwd")));
  }
}
