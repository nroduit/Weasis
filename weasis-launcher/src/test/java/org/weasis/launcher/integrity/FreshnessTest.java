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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** A signed configuration may not be replayed after its expiry, nor below the floor. */
class FreshnessTest {

  private static final Instant NOW = Instant.parse("2026-12-05T10:00:00Z");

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

  @Test
  void anExpiredSignatureIsRefusedBeyondTheClockSkew() {
    assertEquals(
        Optional.empty(), Freshness.refusal(config("5.0.0", "2026-12-06T00:00:00Z"), "", NOW));
    // Within the tolerance on the clock of the workstation
    assertEquals(
        Optional.empty(), Freshness.refusal(config("5.0.0", "2026-12-05T09:57:00Z"), "", NOW));
    assertTrue(
        Freshness.refusal(config("5.0.0", "2026-12-05T09:00:00Z"), "", NOW)
            .orElseThrow()
            .contains("expired"));
    assertTrue(
        Freshness.refusal(config("5.0.0", "tomorrow"), "", NOW).orElseThrow().contains("expiry"));
  }

  @Test
  void aPackageOlderThanTheFloorIsRefused() {
    assertEquals(Optional.empty(), Freshness.refusal(config("5.0.2", null), "5.0.2", NOW));
    assertTrue(
        Freshness.refusal(config("5.0.1", null), "5.0.2", NOW).orElseThrow().contains("floor"));
    assertTrue(
        Freshness.refusal(config("5.0.2-beta.1", null), "5.0.2", NOW)
            .orElseThrow()
            .contains("floor"));
    // No floor in this launcher: any version
    assertEquals(Optional.empty(), Freshness.refusal(config("4.0.0", null), "", NOW));
  }

  @Test
  void versionsAreOrderedAsReleases() {
    assertTrue(Freshness.compare("5.0.1", "5.0.0") > 0);
    assertTrue(Freshness.compare("5.0.0", "5.0.0-rc.1") > 0);
    assertTrue(Freshness.compare("5.0.0-rc.1", "5.0.0-beta.2") > 0);
    assertTrue(Freshness.compare("5.0.0-beta.10", "5.0.0-beta.2") > 0);
    assertEquals(0, Freshness.compare("5.0", "5.0.0"));
  }
}
