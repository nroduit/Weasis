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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.weasis.pref.OriginPolicy.Decision;

class OriginPolicyTest {

  @TempDir Path tmp;

  @Test
  void installedFilesAndAdminOriginsNeedNoQuestion() throws Exception {
    Path install = Files.createDirectories(tmp.resolve("weasis/lib/app"));
    List<String> asked = new ArrayList<>();
    OriginPolicy policy =
        new OriginPolicy(
            install,
            "https://pacs.org, https://hub.org:8443/weasis, file:" + tmp.resolve("share") + "/",
            tmp.resolve("store.properties"),
            o -> {
              asked.add(o);
              return Decision.REFUSE;
            });
    assertAll(
        () ->
            assertTrue(policy.allows(install.resolve("bundle/core.jar.xz").toUri().toString(), "")),
        () -> assertTrue(policy.allows(install.resolve("conf/base.json").toString(), "")),
        () -> assertTrue(policy.allows("https://PACS.org:443/weasis/conf/base.json", "")),
        () -> assertTrue(policy.allows("https://hub.org:8443/weasis/package/x.jar", "")),
        () -> assertTrue(policy.allows(tmp.resolve("share/conf/base.json").toUri().toString(), "")),
        () -> assertTrue(asked.isEmpty(), asked.toString()));
  }

  @Test
  void trustedFolderAcceptsTheOpaqueFileForm() {
    OriginPolicy policy = new OriginPolicy(tmp.resolve("app"), null, null, null);
    Path repo = tmp.resolve("m2 repo/repository");
    // The form of base.json, file:${maven.localRepository}/...: opaque on Windows (file:C:/...)
    String opaque = "file:" + repo.toString().replace('\\', '/').replace(" ", "%20");
    assertFalse(policy.allows(opaque + "/a/a.jar", ""));
    policy.trustFolder(repo);
    assertAll(
        () -> assertTrue(policy.allows(opaque + "/a/1.0/a-1.0.jar", "")),
        () -> assertTrue(policy.allows(repo.resolve("b.jar").toUri().toString(), "")),
        () -> assertFalse(policy.allows(opaque + "/../evil.jar", "")),
        () -> assertFalse(policy.allows(tmp.resolve("other/a.jar").toUri().toString(), "")),
        () -> assertFalse(policy.allows("file:repository/a.jar", "")));
  }

  @Test
  void otherLocationsAreAskedOnceOrRefused() {
    Path install = tmp.resolve("app");
    List<String> asked = new ArrayList<>();
    OriginPolicy policy =
        new OriginPolicy(
            install,
            null,
            tmp.resolve("store.properties"),
            o -> {
              asked.add(o);
              return Decision.REFUSE;
            });
    assertAll(
        () -> assertFalse(policy.allows("http://attacker.lab:8000/ext.json", "")),
        () -> assertFalse(policy.allows("http://attacker.lab:8000/evil.jar", "")),
        () -> assertFalse(policy.allows("https://hub.org:8443/x.jar", "")),
        () -> assertEquals(List.of("http://attacker.lab:8000", "https://hub.org:8443"), asked),
        // Never asked: another local folder, the parent of the package, other schemes
        () -> assertFalse(policy.allows(tmp.resolve("Downloads/evil.jar").toUri().toString(), "")),
        () -> assertFalse(policy.allows(install.resolve("../evil.jar").toString(), "")),
        () -> assertFalse(policy.allows("ftp://attacker.lab/evil.jar", "")),
        () -> assertFalse(policy.allows("jar:http://attacker.lab/a.jar!/b.jar", "")),
        () -> assertFalse(policy.allows("", "")),
        () -> assertEquals(2, asked.size()));
  }

  @Test
  void alwaysIsKeptForTheNextLaunches() {
    Path store = tmp.resolve("store.properties");
    OriginPolicy first = new OriginPolicy(tmp, null, store, o -> Decision.ALWAYS);
    assertTrue(first.allows("https://hub.org/weasis/conf/base.json", ""));
    OriginPolicy next =
        new OriginPolicy(
            tmp,
            null,
            store,
            o -> {
              throw new AssertionError("asked again for " + o);
            });
    assertTrue(next.allows("https://hub.org/weasis/bundle/a.jar", ""));
    assertFalse(
        new OriginPolicy(tmp, null, store, o -> Decision.REFUSE).allows("https://x.org", ""));
  }

  @Test
  void onceIsNotKept() {
    Path store = tmp.resolve("store.properties");
    OriginPolicy first = new OriginPolicy(tmp, null, store, o -> Decision.ONCE);
    assertTrue(first.allows("https://hub.org/a.jar", ""));
    assertTrue(first.allows("https://hub.org/b.jar", ""));
    assertFalse(Files.exists(store));
  }

  /** The servers the installation names in its own options need no question from a link. */
  @Test
  void theServersOfTheInstallationOptionsAreTrusted() {
    String before = System.getProperty(OriginPolicy.P_TRUSTED_ORIGINS);
    System.setProperty(OriginPolicy.P_TRUSTED_ORIGINS, "https://pacs.org");
    System.setProperty(ConfigData.P_WEASIS_CONFIG_URL, "https://hub.org/ws/launchConfig");
    System.setProperty(ConfigData.P_WEASIS_CODEBASE_URL, "file:/opt/elsewhere");
    try {
      List<String> asked = new ArrayList<>();
      OriginPolicy policy =
          new OriginPolicy(
              tmp,
              OriginPolicy.adminList(),
              tmp.resolve("none.properties"), // NON-NLS
              o -> {
                asked.add(o);
                return Decision.REFUSE;
              });
      assertAll(
          () -> assertTrue(policy.allows("https://hub.org/other/path", "configuration service")),
          () -> assertTrue(policy.allows("https://pacs.org/x", "plugin")),
          () -> assertFalse(policy.allows("http://hub.org/x", "plugin")),
          () -> assertEquals(List.of("http://hub.org"), asked));
    } finally {
      System.clearProperty(ConfigData.P_WEASIS_CONFIG_URL);
      System.clearProperty(ConfigData.P_WEASIS_CODEBASE_URL);
      if (before == null) {
        System.clearProperty(OriginPolicy.P_TRUSTED_ORIGINS);
      } else {
        System.setProperty(OriginPolicy.P_TRUSTED_ORIGINS, before);
      }
    }
  }

  @Test
  void originIgnoresCaseDefaultPortAndPath() {
    assertAll(
        () ->
            assertEquals(
                "https://pacs.org", OriginPolicy.origin(URI.create("HTTPS://Pacs.ORG:443/a?b"))),
        () ->
            assertEquals(
                "http://pacs.org:8080", OriginPolicy.origin(URI.create("http://pacs.org:8080/"))));
  }

  @Test
  void aNetworkPathGivesItsUriWithoutLookingAtTheFile() throws Exception {
    assertEquals(
        URI.create("file://nas/a%20b/x.json"), OriginPolicy.shareUri("\\\\nas\\a b\\x.json"));
    assertEquals(URI.create("file://nas/"), OriginPolicy.shareUri("//nas"));
  }

  @Test
  void anInvalidUrlIsNeverReadAsAFileOfTheInstalledPackage() {
    Path install = tmp.resolve("app");
    List<String> asked = new ArrayList<>();
    OriginPolicy policy =
        new OriginPolicy(
            install,
            null,
            null,
            o -> {
              asked.add(o);
              return Decision.REFUSE;
            });
    // java.net.URI refuses these characters and java.net.URL accepts them: read as a relative
    // file name, the location would normalize into the installed package (GHSA-jj22-6698-5c9f)
    String up =
        "/" + "../".repeat(40) + install.toString().replace('\\', '/').replaceFirst("^/", "");
    for (String bad : List.of("^", "|", "{", "`", "[", "%zz", "a b")) {
      String location = "http://evil.test:8080/" + bad + up + "/bundle/core.jar.xz";
      assertFalse(policy.allows(location, ""), location);
      assertFalse(policy.isTrusted(location), location);
    }
    assertAll(
        () -> assertFalse(policy.allows("HTTPS://evil.test/^" + up + "/resources.zip", "")),
        () -> assertFalse(policy.allows("jar:http://evil.test/^" + up + "/a.jar!/", "")),
        () -> assertFalse(policy.allows("url:http://evil.test/^" + up + "/a.jar", "")),
        () -> assertFalse(policy.allows("ftp://evil.test/^" + up + "/a.jar", "")),
        // java.net.URL drops the leading control characters
        () -> assertFalse(policy.allows("\u0001http://evil.test/^" + up + "/a.jar", "")),
        // No host to show to the user
        () -> assertFalse(policy.allows("http:/evil.test/a.jar", "")),
        () -> assertFalse(policy.allows("http://a@b@evil.test/a.jar", "")),
        () -> assertTrue(asked.isEmpty(), asked.toString()),
        // A plain path of the installed package is still a file
        () -> assertTrue(policy.allows(install.resolve("bundle/core.jar.xz").toString(), "")));
  }

  @Test
  void aLinkOpensOnlyAValidUri() throws Exception {
    assertEquals("evil.test", OriginPolicy.toUrl("http://evil.test/^/a.jar").getHost());
    OriginPolicy.set(new OriginPolicy(tmp.resolve("app"), null, null, null));
    try {
      assertThrows(
          java.net.MalformedURLException.class,
          () -> OriginPolicy.toUrl("http://evil.test/^/a.jar"));
      assertEquals("pacs.org", OriginPolicy.toUrl(" https://pacs.org/a.jar").getHost());
    } finally {
      OriginPolicy.set(null);
    }
  }
}
