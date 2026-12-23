/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.launcher.integrity;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tukaani.xz.LZMA2Options;
import org.tukaani.xz.XZOutputStream;
import org.weasis.launcher.BootstrapContract;

class IntegrityTest {

  private static final String BASE =
      "{\n  \"weasisPreferences\": [\n    {\"code\": \"weasis.plugins.1\", \"value\": \"x\"}\n  ]\n}\n";

  @AfterEach
  void reset() {
    Integrity.reset();
    Integrity.setRequiredByDefault(Integrity.Level.SIGNED);
    System.clearProperty(Integrity.P_LEVEL);
    System.clearProperty(Integrity.P_KEYS_DIR);
    System.clearProperty(BootstrapContract.P_APPDIR);
  }

  private static Path setup(Path dir) throws IOException {
    Path jars = dir.resolve("bundle");
    Files.createDirectories(jars);
    Files.writeString(jars.resolve("weasis-core-5.0.0.jar"), "core bytes"); // NON-NLS
    Files.writeString(jars.resolve("weasis-dicom-codec-5.0.0.jar"), "codec bytes"); // NON-NLS
    Path base = dir.resolve("base.json");
    Files.writeString(base, BASE);
    return base;
  }

  @Test
  void theListIsWrittenSignedVerifiedAndATamperedFileIsRefused(@TempDir Path dir) throws Exception {
    Path base = setup(dir);
    int entries = IntegrityTool.digest(base, List.of(dir.resolve("bundle")));
    String text = Files.readString(base);
    Map<String, Integrity.Entry> parsed = Integrity.parse(Files.readAllBytes(base));
    Path keys = dir.resolve("keys");
    IntegrityTool.keygen(keys, "site-2026"); // NON-NLS
    Path sig = IntegrityTool.sign(base, keys.resolve("site-2026.key"));
    System.setProperty(Integrity.P_KEYS_DIR, keys.toString());

    Integrity.load(base.toUri(), true);
    Integrity.Report signed = Integrity.report();
    Path core = dir.resolve("bundle").resolve("weasis-core-5.0.0.jar");
    boolean good = Integrity.check(core, "weasis-core-5.0.0.jar");
    Files.writeString(core, "tampered"); // NON-NLS
    boolean bad = Integrity.check(core, "weasis-core-5.0.0.jar");
    assertAll(
        () -> assertEquals(2, entries),
        () -> assertTrue(text.contains("\"integrity\""), text),
        () -> assertTrue(text.contains("\"weasisPreferences\""), text),
        () -> assertEquals(2, parsed.size()),
        () -> assertEquals(10, parsed.get("weasis-core-5.0.0.jar").size()),
        () -> assertTrue(Files.readString(sig).startsWith("site-2026:")),
        () -> assertEquals(Integrity.Level.SIGNED, signed.level()),
        () -> assertEquals("site-2026", signed.keyId()),
        () -> assertTrue(good),
        () -> assertFalse(bad),
        () -> assertEquals(1, Integrity.report().failures().size()),
        // At the signed level, a file the list does not name is refused
        () -> assertFalse(Integrity.check(core, "unknown.jar"), "a file the list does not name"),
        () -> assertTrue(IntegrityTool.verify(base, keys.resolve("site-2026.pub")).isPresent()));

    // the list is rewritten in place, not duplicated
    IntegrityTool.digest(base, List.of(dir.resolve("bundle")));
    String again = Files.readString(base);
    assertEquals(1, again.split("\"integrity\"").length - 1, again);
  }

  @Test
  void aHubLauncherSetFindsTheSiteKeysOfTheInstallation(@TempDir Path dir) throws Exception {
    Path base = setup(dir);
    IntegrityTool.digest(base, List.of(dir.resolve("bundle")));
    // The installation: <app>/launcher holds the embedded launcher and the site keys
    Path app = dir.resolve("app");
    Path keys = app.resolve("launcher").resolve(Integrity.KEYS_FOLDER);
    IntegrityTool.keygen(keys, "site-hub"); // NON-NLS
    IntegrityTool.sign(base, keys.resolve("site-hub.key"));
    Files.delete(keys.resolve("site-hub.key"));
    // The launcher runs from a set of the hub in a cache folder, started by the bootstrap
    System.setProperty(BootstrapContract.P_APPDIR, app.toString());

    assertEquals(keys, Integrity.keysDir());
    Integrity.load(base.toUri(), true);
    assertAll(
        () -> assertEquals(Integrity.Level.SIGNED, Integrity.report().level()),
        () -> assertEquals("site-hub", Integrity.report().keyId())); // NON-NLS

    // The explicit folder still wins
    System.setProperty(Integrity.P_KEYS_DIR, dir.resolve("elsewhere").toString());
    assertEquals(dir.resolve("elsewhere"), Integrity.keysDir());
  }

  @Test
  void anExpiredSignedRemoteConfigurationIsRefusedAsReplayed(@TempDir Path dir) throws Exception {
    Path base = dir.resolve("base.json");
    Files.writeString(
        base,
        "{\"integrity\": {\"algorithm\": \"sha256\", \"files\": {}, \"expires\":"
            + " \"2026-12-05T00:00:00Z\"}, \"weasisPreferences\": []}\n");
    Path keys = dir.resolve("keys");
    IntegrityTool.keygen(keys, "site-hub"); // NON-NLS
    IntegrityTool.sign(base, keys.resolve("site-hub.key"));
    System.setProperty(Integrity.P_KEYS_DIR, keys.toString());
    try {
      Integrity.clock =
          java.time.Clock.fixed(Instant.parse("2026-12-04T12:00:00Z"), java.time.ZoneOffset.UTC);
      Integrity.load(base.toUri(), true);
      assertEquals(Integrity.Level.SIGNED, Integrity.report().level());

      Integrity.clock =
          java.time.Clock.fixed(Instant.parse("2026-12-06T12:00:00Z"), java.time.ZoneOffset.UTC);
      assertThrows(Integrity.Refused.class, () -> Integrity.load(base.toUri(), true));
      // The installed configuration is not concerned
      Integrity.load(base.toUri(), false);
      assertEquals(Integrity.Level.SIGNED, Integrity.report().level());
    } finally {
      Integrity.clock = java.time.Clock.systemUTC();
    }
  }

  /**
   * At the signed level the list is all that loads: a jar it does not name is refused, at its
   * download and in the cache, and the list binds the manifest of the launcher set.
   */
  @Test
  void onlyTheJarsOfASignedListAreAdmitted(@TempDir Path dir) throws Exception {
    Path base = setup(dir);
    Path launcher = Files.createDirectories(dir.resolve("launcher"));
    Files.writeString(launcher.resolve("launcher.sha256"), "ab12  weasis-launcher.jar\n");
    IntegrityTool.digest(base, List.of(dir.resolve("bundle"), launcher, dir.resolve("missing")));
    assertTrue(
        Files.readString(base)
            .contains(
                "\"launcherManifest\": \""
                    + Integrity.sha256(launcher.resolve("launcher.sha256"))
                    + "\""));
    Path cache = dir.resolve("cache");
    Path plugins = Files.createDirectories(cache.resolve("plugins"));
    Files.copy(
        dir.resolve("bundle/weasis-core-5.0.0.jar"), plugins.resolve("weasis-core-5.0.0.jar"));
    Path stale = Files.writeString(plugins.resolve("left-by-another-5.0.0.jar"), "stale bytes");

    // Unsigned: the list checks what it names, the rest passes
    Integrity.load(base.toUri(), false);
    assertFalse(Integrity.isStrict());
    assertTrue(Integrity.admits(stale));

    Path keys = dir.resolve("keys");
    IntegrityTool.keygen(keys, "site-2026"); // NON-NLS
    IntegrityTool.sign(base, keys.resolve("site-2026.key"));
    System.setProperty(Integrity.P_KEYS_DIR, keys.toString());
    Integrity.load(base.toUri(), false);
    assertAll(
        () -> assertTrue(Integrity.isStrict()),
        () -> assertTrue(Integrity.admits(plugins.resolve("weasis-core-5.0.0.jar"))),
        () -> assertFalse(Integrity.admits(stale)),
        () -> assertFalse(Integrity.check(stale, "left-by-another-5.0.0.jar")));
  }

  @Test
  void aPackedJarIsDigestedAsTheLauncherDecompressesIt(@TempDir Path dir) throws Exception {
    Path base = setup(dir);
    Path bundle = dir.resolve("bundle");
    // build-xz writes the jar again before packing it: the packed content differs from the jar
    byte[] packed =
        "core bytes written again without compression".getBytes(StandardCharsets.UTF_8); // NON-NLS
    try (OutputStream out =
        new XZOutputStream(
            Files.newOutputStream(bundle.resolve("weasis-core-5.0.0.jar.xz")),
            new LZMA2Options())) {
      out.write(packed);
    }

    // the launcher set holds the same jar, unpacked: the bundle, listed first, keeps its entry
    Path launcher = dir.resolve("launcher");
    Files.createDirectories(launcher);
    Files.writeString(launcher.resolve("weasis-core-5.0.0.jar"), "core bytes"); // NON-NLS

    int entries = IntegrityTool.digest(base, List.of(bundle, launcher));
    Map<String, Integrity.Entry> parsed = Integrity.parse(Files.readAllBytes(base));
    Integrity.Entry core = parsed.get("weasis-core-5.0.0.jar");
    assertAll(
        () -> assertEquals(2, entries, "the .xz and its .jar are one entry"),
        () -> assertFalse(parsed.containsKey("weasis-core-5.0.0.jar.xz")),
        () -> assertEquals(Integrity.sha256(packed), core.sha256()),
        () -> assertEquals(packed.length, core.size()),
        () ->
            assertEquals(
                Integrity.sha256(bundle.resolve("weasis-dicom-codec-5.0.0.jar")),
                parsed.get("weasis-dicom-codec-5.0.0.jar").sha256(),
                "a jar without .xz is digested as it is"));
  }

  /** A preview installation accepts the unsigned configuration a package server rewrites. */
  @Test
  void anUnsignedRemoteConfigurationIsAcceptedWhenTheInstallationDoesNotRequireASignature(
      @TempDir Path dir) throws Exception {
    Path base = setup(dir);
    Files.writeString(base, BASE);

    assertThrows(Integrity.Refused.class, () -> Integrity.load(base.toUri(), true));
    Integrity.setRequiredByDefault(Integrity.Level.NONE);
    Integrity.load(base.toUri(), true);
    Integrity.Report accepted = Integrity.report();
    // The property still decides when it is set
    System.setProperty(Integrity.P_LEVEL, "signed"); // NON-NLS
    assertAll(
        () -> assertEquals(Integrity.Level.NONE, accepted.level()),
        () -> assertTrue(accepted.lowered()),
        () -> assertThrows(Integrity.Refused.class, () -> Integrity.load(base.toUri(), true)));
  }

  @Test
  void aTamperedConfigurationOrAMissingSignatureIsRefusedRemotelyUnlessLowered(@TempDir Path dir)
      throws Exception {
    Path base = setup(dir);
    IntegrityTool.digest(base, List.of(dir.resolve("bundle")));
    Path keys = dir.resolve("keys");
    IntegrityTool.keygen(keys, "release"); // NON-NLS
    IntegrityTool.sign(base, keys.resolve("release.key"));
    System.setProperty(Integrity.P_KEYS_DIR, keys.toString());
    Files.writeString(base, Files.readString(base).replace("\"x\"", "\"y\""));

    assertThrows(Integrity.Refused.class, () -> Integrity.load(base.toUri(), true));
    Integrity.load(base.toUri(), false);
    Integrity.Level local = Integrity.report().level();
    System.setProperty(Integrity.P_LEVEL, "digest"); // NON-NLS
    Integrity.load(base.toUri(), true);
    Integrity.Report lowered = Integrity.report();
    Files.deleteIfExists(dir.resolve("base.json.sig"));
    Files.writeString(base, BASE);
    assertThrows(Integrity.Refused.class, () -> Integrity.load(base.toUri(), true));
    System.setProperty(Integrity.P_LEVEL, "none"); // NON-NLS
    Integrity.load(base.toUri(), true);
    assertAll(
        () -> assertEquals(Integrity.Level.DIGEST, local, "a local file is never refused"),
        () -> assertEquals(Integrity.Level.DIGEST, lowered.level()),
        () -> assertTrue(lowered.lowered()),
        () -> assertEquals(Integrity.Level.NONE, Integrity.report().level()));
  }

  @Test
  void aCachedFileIsHashedAgainWhenItChangedAndOnceADay(@TempDir Path dir) throws Exception {
    Path cache = dir.resolve("cache");
    Path plugins = cache.resolve("plugins");
    Files.createDirectories(plugins);
    Path jar = plugins.resolve("weasis-core-5.0.0.jar");
    Files.writeString(jar, "core bytes"); // NON-NLS
    Integrity.expect(
        Map.of("weasis-core-5.0.0.jar", new Integrity.Entry(Integrity.sha256(jar), 10)),
        Integrity.Level.DIGEST);
    boolean first = Integrity.verifyCached(cache, jar, "weasis-core-5.0.0.jar");
    int afterFirst = Integrity.report().verified();
    boolean second = Integrity.verifyCached(cache, jar, "weasis-core-5.0.0.jar");
    int afterSecond = Integrity.report().verified();
    FileTime written = Files.getLastModifiedTime(jar);
    Files.writeString(jar, "core byteX"); // NON-NLS same size, other content
    // The file system clock is coarse: a rewrite a few ms later can keep the same time
    Files.setLastModifiedTime(jar, FileTime.fromMillis(written.toMillis() + 2000));
    boolean changed = Integrity.verifyCached(cache, jar, "weasis-core-5.0.0.jar");
    assertAll(
        () -> assertTrue(first),
        () -> assertEquals(1, afterFirst),
        () -> assertTrue(second),
        () -> assertEquals(1, afterSecond, "the record of today spares the second hash"),
        () -> assertFalse(changed),
        () -> assertTrue(Files.isRegularFile(cache.resolve("integrity.properties"))));
  }
}
