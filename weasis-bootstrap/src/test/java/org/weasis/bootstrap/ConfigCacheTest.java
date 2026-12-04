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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Stage 2 checks the integrity of the cached configuration and looks for its signature beside the
 * cached file: the signature served beside the remote configuration must be cached there.
 */
class ConfigCacheTest {

  private static final URI CONFIG =
      URI.create("https://hub.example/overrideConfig/5/2/1/base.json");

  private static final byte[] JSON = "{\"weasisPreferences\":[]}".getBytes(StandardCharsets.UTF_8);

  @TempDir Path dir;

  @Test
  void signatureIsAskedBesideTheConfiguration() {
    assertEquals(
        URI.create("https://hub.example/overrideConfig/5/2/1/base.json.sig"),
        ConfigCache.signatureUri(CONFIG));
  }

  @Test
  void signatureIsCachedBesideTheConfiguration() throws Exception {
    byte[] signature = "site-hug:AAAA\n".getBytes(StandardCharsets.UTF_8);

    Path file = ConfigCache.write(List.of(dir), CONFIG, JSON, signature);

    assertArrayEquals(JSON, Files.readAllBytes(file));
    // Where stage 2 looks for it: the address of the cached file plus ".sig"
    Path sig = Path.of(URI.create(file.toUri() + ConfigCache.SIG_SUFFIX));
    assertArrayEquals(signature, Files.readAllBytes(sig));
  }

  @Test
  void previousSignatureIsRemovedWhenTheServerNoLongerSigns() throws Exception {
    Path file = ConfigCache.write(List.of(dir), CONFIG, JSON, "site-hug:AAAA".getBytes());
    Path sig = file.resolveSibling(file.getFileName() + ConfigCache.SIG_SUFFIX);
    assertTrue(Files.exists(sig));

    ConfigCache.write(List.of(dir), CONFIG, JSON, null);

    assertFalse(Files.exists(sig));
    assertTrue(Files.exists(file));
  }

  @Test
  void nextFolderIsUsedWhenTheFirstIsNotWritable() throws Exception {
    Path notAFolder = Files.writeString(dir.resolve("file"), "x");
    Path fallback = dir.resolve("fallback");

    Path file =
        ConfigCache.write(List.of(notAFolder.resolve("config"), fallback), CONFIG, JSON, null);

    assertEquals(fallback, file.getParent());
  }
}
