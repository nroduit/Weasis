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

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Whether stage 1 may use the launcher set a remote configuration names. The launcher set decides
 * which launcher checks everything else, so a release installation trusts a remote configuration
 * only when it is signed by a key of the installation (the release keys of the installed launcher,
 * the site keys of {@code launcher/integrity-keys}), its signature has not expired, and its package
 * is not older than the floor of the installed launcher: otherwise an old launcher set, signed and
 * genuine, could be replayed with an old configuration to skip the checks of a newer one. The same
 * rules as {@code Integrity} and {@code Freshness} of the launcher, which stage 1 cannot load.
 */
final class ConfigTrust {

  static final String P_LEVEL = "weasis.integrity"; // NON-NLS
  static final String P_KEYS_DIR = "weasis.integrity.keys.dir"; // NON-NLS
  static final String RELEASE_KEYS = "org/weasis/launcher/integrity/release-keys.json"; // NON-NLS
  static final Duration CLOCK_SKEW = Duration.ofMinutes(5);

  private static final Pattern PREVIEW =
      Pattern.compile("[0-9]++(?:\\.[0-9]++)*+-([A-Za-z]++)(?:[.-]?+([0-9]++))?+.*");

  /**
   * The keys a signed configuration vouches for, which the unsigned extended configuration may not
   * add or change: the list of {@code Integrity.PROTECTED_PREFIXES} of the launcher.
   */
  static final List<String> PROTECTED_PREFIXES =
      List.of(
          "weasis.plugins.", // NON-NLS
          "weasis.plugin.", // NON-NLS
          "weasis.commands.", // NON-NLS
          "weasis.integrity", // NON-NLS
          "weasis.config.", // NON-NLS
          "weasis.bootstrap.", // NON-NLS
          "weasis.launcher.", // NON-NLS
          "weasis.codebase", // NON-NLS
          "weasis.i18n", // NON-NLS
          "weasis.resources.", // NON-NLS
          "weasis.requires.", // NON-NLS
          "weasis.version", // NON-NLS
          "flatlaf.", // NON-NLS
          "jogamp.", // NON-NLS
          "jnlp.", // NON-NLS
          "jogl.", // NON-NLS
          "nativewindow.", // NON-NLS
          "newt.", // NON-NLS
          "java.", // NON-NLS
          "javax.", // NON-NLS
          "jdk.", // NON-NLS
          "sun.", // NON-NLS
          "com.sun.", // NON-NLS
          "http.", // NON-NLS
          "https.", // NON-NLS
          "ftp.", // NON-NLS
          "socksproxy", // NON-NLS
          "jna.", // NON-NLS
          "felix.", // NON-NLS
          "org.osgi."); // NON-NLS

  static boolean isProtectedKey(String key) {
    String k = key == null ? "" : key.strip().toLowerCase(Locale.ROOT);
    return PROTECTED_PREFIXES.stream().anyMatch(k::startsWith);
  }

  record Key(String id, PublicKey publicKey) {}

  /** The release keys and the floor of the installed launcher. */
  record Installed(List<Key> releaseKeys, String floor) {}

  private ConfigTrust() {}

  /** True for a preview or a development build ({@code 5.0.0-beta.1}, {@code 5.0.0-SNAPSHOT}). */
  static boolean isPreview(String version) {
    return version != null && PREVIEW.matcher(version.strip()).matches();
  }

  /**
   * Why the launcher set of a remote configuration may not be used.
   *
   * @param json the exact bytes of the remote configuration
   * @param signatureFile its {@code .sig}, null when the server serves none
   * @param appDir the application folder
   * @param installedVersion the version of the installed package
   * @param now the current time
   * @return the reason, empty when it may be used
   */
  static Optional<String> refusal(
      byte[] json, byte[] signatureFile, Path appDir, String installedVersion, Instant now) {
    if (!required(installedVersion)) {
      return Optional.empty();
    }
    Installed installed = installed(appDir);
    List<Key> keys = new ArrayList<>(installed.releaseKeys());
    keys.addAll(siteKeys(keysDir(appDir)));
    if (signatureFile == null || signatureFile.length == 0) {
      return Optional.of("the configuration is not signed"); // NON-NLS
    }
    if (verify(json, signatureFile, keys).isEmpty()) {
      return Optional.of(
          "the signature of the configuration does not verify with a key of the installation"); // NON-NLS
    }
    return freshness(json, installed.floor(), now);
  }

  /**
   * Whether the installation requires a signed remote configuration: a release, unless {@value
   * #P_LEVEL} lowers it; a preview installation accepts an unsigned one, as its launcher does.
   */
  static boolean required(String installedVersion) {
    String lowered = System.getProperty(P_LEVEL, "").strip().toLowerCase(Locale.ROOT);
    if (lowered.equals("digest") || lowered.equals("none")) { // NON-NLS
      BootLog.note("configuration trust lowered by " + P_LEVEL + "=" + lowered); // NON-NLS
      return false;
    }
    return !isPreview(installedVersion) || lowered.equals("signed"); // NON-NLS
  }

  /**
   * The SHA-256 of the manifest of the launcher set, as the signed configuration names it ({@code
   * integrity.launcherManifest}): the launcher set is bound to the signature by it.
   */
  static Optional<String> launcherManifest(byte[] json) {
    try {
      if (JsonMini.parse(new String(json, StandardCharsets.UTF_8)) instanceof Map<?, ?> root
          && root.get("integrity") instanceof Map<?, ?> integrity // NON-NLS
          && integrity.get("launcherManifest") instanceof String sha // NON-NLS
          && !sha.isBlank()) {
        return Optional.of(sha.strip());
      }
    } catch (RuntimeException e) {
      // unreadable: no manifest named
    }
    return Optional.empty();
  }

  /** Expiry of the signature and floor of the package, as {@code Freshness} of the launcher. */
  static Optional<String> freshness(byte[] json, String floor, Instant now) {
    Map<?, ?> root;
    try {
      if (!(JsonMini.parse(new String(json, StandardCharsets.UTF_8)) instanceof Map<?, ?> map)) {
        return Optional.of("unreadable configuration"); // NON-NLS
      }
      root = map;
    } catch (RuntimeException e) {
      return Optional.of("unreadable configuration"); // NON-NLS
    }
    if (root.get("integrity") instanceof Map<?, ?> integrity // NON-NLS
        && integrity.get("expires") instanceof String expires) { // NON-NLS
      try {
        if (now.isAfter(Instant.parse(expires.strip()).plus(CLOCK_SKEW))) {
          return Optional.of("the signature expired on " + expires); // NON-NLS
        }
      } catch (DateTimeParseException e) {
        return Optional.of("unreadable expiry " + expires); // NON-NLS
      }
    }
    if (floor != null && !floor.isBlank()) {
      String version = null;
      if (root.get("weasisPreferences") instanceof List<?> list) { // NON-NLS
        for (Object item : list) {
          if (item instanceof Map<?, ?> pref
              && "weasis.version".equals(pref.get("code")) // NON-NLS
              && pref.get("value") instanceof String value
              && !value.isBlank()) {
            version = value.strip();
          }
        }
      }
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

  static Optional<String> verify(byte[] bytes, byte[] signatureFile, List<Key> keys) {
    String text = new String(signatureFile, StandardCharsets.UTF_8).strip();
    String id = null;
    int colon = text.indexOf(':');
    if (colon > 0) {
      id = text.substring(0, colon);
      text = text.substring(colon + 1).strip();
    }
    byte[] signature;
    try {
      signature = Base64.getDecoder().decode(text);
    } catch (IllegalArgumentException e) {
      return Optional.empty();
    }
    for (Key key : keys) {
      if (id != null && !id.equals(key.id())) {
        continue;
      }
      try {
        Signature verifier = Signature.getInstance("Ed25519"); // NON-NLS
        verifier.initVerify(key.publicKey());
        verifier.update(bytes);
        if (verifier.verify(signature)) {
          return Optional.of(key.id());
        }
      } catch (GeneralSecurityException e) {
        // not this key
      }
    }
    return Optional.empty();
  }

  /** The release keys and the floor in {@code release-keys.json} of the installed launcher jar. */
  static Installed installed(Path appDir) {
    Path dir = appDir.resolve("launcher"); // NON-NLS
    try (Stream<Path> files = Files.list(dir)) {
      Optional<Path> jar =
          files
              .filter(
                  p -> {
                    String name = p.getFileName().toString();
                    return name.startsWith("weasis-launcher") // NON-NLS
                        && (name.endsWith(".jar") // NON-NLS
                            || name.endsWith(".jar" + Contract.EMBEDDED_SUFFIX)); // NON-NLS
                  })
              .findFirst();
      if (jar.isPresent()) {
        try (ZipFile zip = new ZipFile(jar.get().toFile())) {
          ZipEntry entry = zip.getEntry(RELEASE_KEYS);
          if (entry != null) {
            try (InputStream in = zip.getInputStream(entry)) {
              return parseReleaseKeys(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
          }
        }
      }
    } catch (IOException | RuntimeException e) {
      BootLog.note("cannot read the release keys of the installed launcher: " + e); // NON-NLS
    }
    return new Installed(List.of(), "");
  }

  static Installed parseReleaseKeys(String json) {
    List<Key> keys = new ArrayList<>();
    String floor = "";
    if (JsonMini.parse(json) instanceof Map<?, ?> root) {
      if (root.get("floor") instanceof String f) { // NON-NLS
        floor = f.strip();
      }
      if (root.get("keys") instanceof List<?> list) { // NON-NLS
        for (Object item : list) {
          if (item instanceof Map<?, ?> key
              && key.get("id") instanceof String id // NON-NLS
              && key.get("publicKey") instanceof String publicKey) { // NON-NLS
            key(id, publicKey).ifPresent(keys::add);
          }
        }
      }
    }
    return new Installed(List.copyOf(keys), floor);
  }

  static Path keysDir(Path appDir) {
    String property = System.getProperty(P_KEYS_DIR);
    if (property != null && !property.isBlank()) {
      return Path.of(property);
    }
    return appDir.resolve("launcher").resolve("integrity-keys"); // NON-NLS
  }

  static List<Key> siteKeys(Path dir) {
    List<Key> keys = new ArrayList<>();
    if (!Files.isDirectory(dir)) {
      return keys;
    }
    try (Stream<Path> files = Files.list(dir)) {
      for (Path f :
          files
              .filter(f -> f.getFileName().toString().endsWith(".pub"))
              .sorted()
              .toList()) { // NON-NLS
        String name = f.getFileName().toString();
        key(name.substring(0, name.length() - 4), Files.readString(f)).ifPresent(keys::add);
      }
    } catch (IOException e) {
      BootLog.note("cannot read the site keys of " + dir + ": " + e); // NON-NLS
    }
    return keys;
  }

  static Optional<Key> key(String id, String base64) {
    try {
      return Optional.of(
          new Key(
              id,
              KeyFactory.getInstance("Ed25519") // NON-NLS
                  .generatePublic(
                      new X509EncodedKeySpec(Base64.getDecoder().decode(base64.strip())))));
    } catch (GeneralSecurityException | IllegalArgumentException e) {
      return Optional.empty();
    }
  }

  /** The order of {@code Freshness.compare} of the launcher. */
  static int compare(String a, String b) {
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
