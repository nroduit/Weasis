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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Stage 1 uses the launcher set of a remote configuration only when a release installation can
 * trust it: signed by a key of the installation, not expired, not older than the floor of the
 * installed launcher. Otherwise an old launcher set, genuine and signed, could be replayed.
 */
class ConfigTrustTest {

  private static final Instant NOW = Instant.parse("2026-12-05T10:00:00Z");

  @TempDir Path appDir;

  private KeyPair release;
  private KeyPair site;

  @BeforeEach
  void installation() throws Exception {
    release = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
    site = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
    installLauncher("5.0.2");
    Path keys = Files.createDirectories(appDir.resolve("launcher/integrity-keys"));
    Files.writeString(
        keys.resolve("site-example.pub"),
        Base64.getEncoder().encodeToString(site.getPublic().getEncoded()));
  }

  @AfterEach
  void clear() {
    System.clearProperty(ConfigTrust.P_LEVEL);
    System.clearProperty(ConfigTrust.P_KEYS_DIR);
  }

  /** The installed launcher jar carries the release keys and the floor. */
  private void installLauncher(String floor) throws Exception {
    Path jar = Files.createDirectories(appDir.resolve("launcher")).resolve("weasis-launcher.jar");
    try (OutputStream out = Files.newOutputStream(jar);
        ZipOutputStream zip = new ZipOutputStream(out)) {
      zip.putNextEntry(new ZipEntry(ConfigTrust.RELEASE_KEYS));
      zip.write(
          ("{\"floor\": \""
                  + floor
                  + "\", \"keys\": [{\"id\": \"weasis-release-test\", \"publicKey\": \""
                  + Base64.getEncoder().encodeToString(release.getPublic().getEncoded())
                  + "\"}]}")
              .getBytes(StandardCharsets.UTF_8));
      zip.closeEntry();
    }
  }

  private static byte[] config(String version, String expires) {
    String integrity =
        expires == null
            ? ""
            : "\"integrity\": {\"algorithm\": \"sha256\", \"files\": {}, \"expires\": \""
                + expires
                + "\"}, ";
    return ("{"
            + integrity
            + "\"weasisPreferences\": [{\"code\": \"weasis.version\", \"value\": \""
            + version
            + "\"}]}")
        .getBytes(StandardCharsets.UTF_8);
  }

  private static byte[] sign(KeyPair pair, String id, byte[] bytes) throws Exception {
    Signature signer = Signature.getInstance("Ed25519");
    signer.initSign(pair.getPrivate());
    signer.update(bytes);
    return (id + ":" + Base64.getEncoder().encodeToString(signer.sign()) + "\n")
        .getBytes(StandardCharsets.UTF_8);
  }

  private Optional<String> refusal(byte[] json, byte[] sig, String installed) {
    return ConfigTrust.refusal(json, sig, appDir, installed, NOW);
  }

  @Test
  void aSignedFreshConfigurationIsTrusted() throws Exception {
    byte[] released = config("5.0.3", null);
    byte[] hub = config("5.0.3", "2026-12-06T00:00:00Z");

    assertEquals(
        Optional.empty(),
        refusal(released, sign(release, "weasis-release-test", released), "5.0.3"));
    assertEquals(Optional.empty(), refusal(hub, sign(site, "site-example", hub), "5.0.3"));
  }

  @Test
  void aReleaseInstallationRefusesWhatItCannotTrust() throws Exception {
    byte[] json = config("5.0.3", "2026-12-06T00:00:00Z");
    byte[] other =
        sign(KeyPairGenerator.getInstance("Ed25519").generateKeyPair(), "site-example", json);
    byte[] expired = config("5.0.3", "2026-12-04T00:00:00Z");
    byte[] old = config("5.0.1", null);

    assertTrue(refusal(json, null, "5.0.3").orElseThrow().contains("not signed"));
    assertTrue(refusal(json, other, "5.0.3").orElseThrow().contains("does not verify"));
    assertTrue(
        refusal(expired, sign(site, "site-example", expired), "5.0.3")
            .orElseThrow()
            .contains("expired"));
    // A genuine old release, replayed: older than the floor of the installed launcher
    assertTrue(
        refusal(old, sign(release, "weasis-release-test", old), "5.0.3")
            .orElseThrow()
            .contains("older than the floor 5.0.2"));
  }

  @Test
  void aPreviewOrALoweredLevelAcceptsAnUnsignedConfiguration() {
    byte[] json = config("5.0.3", null);

    assertEquals(Optional.empty(), refusal(json, null, "5.1.0-beta.1"));
    System.setProperty(ConfigTrust.P_LEVEL, "digest");
    assertEquals(Optional.empty(), refusal(json, null, "5.0.3"));
  }

  @Test
  void versionsAreOrderedAsReleases() {
    assertTrue(ConfigTrust.compare("5.0.1", "5.0.0") > 0);
    assertTrue(ConfigTrust.compare("5.0.0", "5.0.0-rc.1") > 0);
    assertTrue(ConfigTrust.compare("5.0.0-beta.10", "5.0.0-beta.2") > 0);
    assertTrue(ConfigTrust.compare("5.0", "5.0.0") == 0);
    assertTrue(ConfigTrust.compare("4.9.9", "5.0.0-beta.1") < 0);
  }

  @Test
  void theExtendedConfigurationMayNotChangeTheLauncherSet() {
    PackageConfig signed =
        PackageConfig.parse(
            ("{\"weasisPreferences\": [{\"code\": \"weasis.launcher.url\", \"value\": \"a.jar\"},"
                    + " {\"code\": \"weasis.name\", \"value\": \"Weasis\"}]}")
                .getBytes(StandardCharsets.UTF_8),
            "");
    byte[] extended =
        ("{\"weasisPreferences\": [{\"code\": \"weasis.launcher.url\", \"value\": \"old.jar\"},"
                + " {\"code\": \"weasis.name\", \"value\": \"Site\"}]}")
            .getBytes(StandardCharsets.UTF_8);

    PackageConfig merged = signed.merge(extended, key -> !ConfigTrust.isProtectedKey(key));

    assertEquals(Optional.of("a.jar"), merged.value("weasis.launcher.url"));
    assertEquals(Optional.of("Site"), merged.value("weasis.name"));
  }

  @Test
  void theSignedConfigurationNamesItsLauncherSet() {
    byte[] json =
        "{\"integrity\": {\"algorithm\": \"sha256\", \"launcherManifest\": \"ab12\", \"files\": {}}}"
            .getBytes(StandardCharsets.UTF_8);

    assertEquals(Optional.of("ab12"), ConfigTrust.launcherManifest(json));
    assertEquals(Optional.empty(), ConfigTrust.launcherManifest(config("5.0.3", null)));
    assertTrue(ConfigTrust.required("5.0.3"));
    assertTrue(!ConfigTrust.required("5.1.0-beta.1"));
  }
}
