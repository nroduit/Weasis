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

import com.formdev.flatlaf.json.Json;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Whether a signed remote configuration may still be used, against the replay of an old one: its
 * signature has not expired ({@code integrity.expires}, written by a server that signs what it
 * serves) and its package is not older than the floor of this launcher ({@code floor} of {@code
 * release-keys.json}, the oldest version without a known security issue, raised by a release that
 * fixes one).
 */
public final class Freshness {

  /** The tolerance on the clock of the workstation. */
  static final Duration CLOCK_SKEW = Duration.ofMinutes(5);

  private Freshness() {}

  /**
   * Why a signed configuration may not be used.
   *
   * @param baseJson the exact bytes of the configuration
   * @param floor the oldest package version allowed, empty for none
   * @param now the current time
   * @return the reason, empty when it may be used
   */
  public static Optional<String> refusal(byte[] baseJson, String floor, Instant now) {
    Map<?, ?> root;
    try {
      Object json =
          Json.parse(
              new InputStreamReader(
                  new java.io.ByteArrayInputStream(baseJson), StandardCharsets.UTF_8));
      if (!(json instanceof Map<?, ?> map)) {
        return Optional.of("unreadable configuration");
      }
      root = map;
    } catch (Exception e) {
      return Optional.of("unreadable configuration");
    }
    if (root.get("integrity") instanceof Map<?, ?> integrity // NON-NLS
        && integrity.get("expires") instanceof String expires) { // NON-NLS
      try {
        Instant end = Instant.parse(expires.strip());
        if (now.isAfter(end.plus(CLOCK_SKEW))) {
          return Optional.of("the signature expired on " + expires); // NON-NLS
        }
      } catch (DateTimeParseException e) {
        return Optional.of("unreadable expiry " + expires); // NON-NLS
      }
    }
    if (floor != null && !floor.isBlank()) {
      String version = packageVersion(root);
      if (version == null) {
        return Optional.of("no package version to compare with the floor " + floor); // NON-NLS
      }
      if (compare(version, floor.strip()) < 0) {
        return Optional.of(
            "the package " + version + " is older than the floor " + floor); // NON-NLS
      }
    }
    return Optional.empty();
  }

  private static String packageVersion(Map<?, ?> root) {
    if (root.get("weasisPreferences") instanceof List<?> list) { // NON-NLS
      for (Object item : list) {
        if (item instanceof Map<?, ?> pref
            && "weasis.version".equals(pref.get("code")) // NON-NLS
            && pref.get("value") instanceof String value
            && !value.isBlank()) {
          return value.strip();
        }
      }
    }
    return null;
  }

  /**
   * Orders versions as {@code 5.0.1 > 5.0.0 > 5.0.0-rc.1 > 5.0.0-beta.2 > 5.0.0-beta.1}: numbers
   * first, a release after its previews, then the identifiers of the suffix, a number by its value.
   */
  public static int compare(String a, String b) {
    String[] va = split(a);
    String[] vb = split(b);
    int c = compareIdentifiers(va[0].split("\\."), vb[0].split("\\."), true);
    if (c != 0) {
      return c;
    }
    if (va[1].isEmpty() || vb[1].isEmpty()) {
      return Boolean.compare(va[1].isEmpty(), vb[1].isEmpty());
    }
    return compareIdentifiers(va[1].split("[.-]"), vb[1].split("[.-]"), false);
  }

  private static String[] split(String version) {
    String v = version.strip();
    int dash = v.indexOf('-');
    return dash < 0
        ? new String[] {v, ""}
        : new String[] {v.substring(0, dash), v.substring(dash + 1)};
  }

  private static int compareIdentifiers(String[] a, String[] b, boolean padWithZero) {
    int n = Math.max(a.length, b.length);
    for (int i = 0; i < n; i++) {
      if (!padWithZero && (i >= a.length || i >= b.length)) {
        return Integer.compare(a.length, b.length);
      }
      String x = i < a.length ? a[i] : "0";
      String y = i < b.length ? b[i] : "0";
      boolean nx = x.matches("\\d+"); // NON-NLS
      boolean ny = y.matches("\\d+"); // NON-NLS
      int c;
      if (nx && ny) {
        c = new java.math.BigInteger(x).compareTo(new java.math.BigInteger(y));
      } else if (nx != ny) {
        c = nx ? -1 : 1;
      } else {
        c = x.toLowerCase(Locale.ROOT).compareTo(y.toLowerCase(Locale.ROOT));
      }
      if (c != 0) {
        return c;
      }
    }
    return 0;
  }
}
