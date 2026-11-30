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
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.UserPrincipal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;

/**
 * The site settings of the administrator ({@code weasis-site.properties}), read before the
 * configuration of the launch: the trusted origins and the proxy must be known before anything is
 * downloaded. The rules are those of the launcher's {@code org.weasis.pref.SiteSettings}: the file
 * is used only when an administrator alone can change it, and a Java option wins over it. The keys
 * applied become Java properties, which the stage-2 JVM receives with the other {@code weasis.*}.
 */
final class SiteFile {

  static final String FILE_NAME = "weasis-site.properties"; // NON-NLS

  private static final Set<String> COMPUTED =
      Set.of(
          "weasis.path", // NON-NLS
          "weasis.source.id", // NON-NLS
          Contract.P_CODEBASE_LOCAL,
          "weasis.config.hash", // NON-NLS
          "weasis.config.dir", // NON-NLS
          "weasis.data.dir", // NON-NLS
          "weasis.cache.dir", // NON-NLS
          "weasis.log.dir"); // NON-NLS

  private static final Set<String> NETWORK =
      Set.of(
          "http.proxyHost", // NON-NLS
          "http.proxyPort", // NON-NLS
          "https.proxyHost", // NON-NLS
          "https.proxyPort", // NON-NLS
          "http.nonProxyHosts", // NON-NLS
          "socksProxyHost", // NON-NLS
          "socksProxyPort", // NON-NLS
          "java.net.useSystemProxies"); // NON-NLS

  private static final Set<AclEntryPermission> WRITE =
      Set.of(
          AclEntryPermission.WRITE_DATA,
          AclEntryPermission.APPEND_DATA,
          AclEntryPermission.WRITE_ACL,
          AclEntryPermission.WRITE_OWNER,
          AclEntryPermission.DELETE,
          AclEntryPermission.DELETE_CHILD);

  private SiteFile() {}

  static Path defaultFile() {
    String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT); // NON-NLS
    if (os.startsWith("win")) { // NON-NLS
      String data = System.getenv("ProgramData"); // NON-NLS
      return Path.of(data == null ? "C:\\ProgramData" : data, "Weasis", FILE_NAME); // NON-NLS
    }
    if (os.startsWith("mac")) { // NON-NLS
      return Path.of("/Library/Application Support/Weasis", FILE_NAME); // NON-NLS
    }
    return Path.of("/etc/weasis", FILE_NAME); // NON-NLS
  }

  /** Applies the site file of this workstation; {@code appDir} is the protected install folder. */
  static List<String> apply(Path appDir) {
    return apply(defaultFile(), checkProtected(defaultFile(), appDir));
  }

  static List<String> apply(Path file, Optional<String> problem) {
    List<String> applied = new ArrayList<>();
    if (file == null || !Files.isRegularFile(file)) {
      return applied;
    }
    if (problem.isPresent()) {
      BootLog.note("site settings ignored: " + problem.get()); // NON-NLS
      return applied;
    }
    Properties props = new Properties();
    try (InputStream in = Files.newInputStream(file)) {
      props.load(in);
    } catch (IOException e) {
      BootLog.note("site settings unreadable: " + e.getMessage()); // NON-NLS
      return applied;
    }
    for (String key : props.stringPropertyNames()) {
      String value = props.getProperty(key).strip();
      if (key.startsWith("[") || !isAllowedKey(key) || value.isEmpty()) {
        continue;
      }
      if (System.getProperty(key) == null) {
        System.setProperty(key, value);
        applied.add(key);
      }
    }
    BootLog.note("site settings " + file + ": " + applied); // NON-NLS
    return applied;
  }

  static boolean isAllowedKey(String key) {
    return (key.startsWith("weasis.") // NON-NLS
            && !COMPUTED.contains(key)
            && !key.startsWith("weasis.bootstrap.")) // NON-NLS
        || NETWORK.contains(key);
  }

  /** Why the file could be changed by someone who is not an administrator, or empty. */
  static Optional<String> checkProtected(Path file, Path appDir) {
    if (file == null || !Files.isRegularFile(file)) {
      return Optional.empty();
    }
    try {
      Path real = file.toRealPath();
      for (Path p : List.of(real, real.getParent())) {
        PosixFileAttributeView posix = Files.getFileAttributeView(p, PosixFileAttributeView.class);
        if (posix != null) {
          Optional<String> problem = checkPosix(p, posix.readAttributes());
          if (problem.isPresent()) {
            return problem;
          }
          continue;
        }
        AclFileAttributeView acl = Files.getFileAttributeView(p, AclFileAttributeView.class);
        AclFileAttributeView reference =
            appDir == null ? null : Files.getFileAttributeView(appDir, AclFileAttributeView.class);
        if (acl == null || reference == null) {
          return Optional.of("cannot read the permissions of " + p); // NON-NLS
        }
        Set<UserPrincipal> admins = writers(reference.getAcl());
        admins.add(reference.getOwner());
        if (!admins.contains(acl.getOwner())) {
          return Optional.of(p + " is not owned by an administrator"); // NON-NLS
        }
        for (UserPrincipal writer : writers(acl.getAcl())) {
          if (!admins.contains(writer)) {
            return Optional.of(p + " can be changed by " + writer.getName()); // NON-NLS
          }
        }
      }
      return Optional.empty();
    } catch (IOException | RuntimeException e) {
      return Optional.of("cannot read the permissions: " + e.getMessage()); // NON-NLS
    }
  }

  static Optional<String> checkPosix(Path p, PosixFileAttributes attributes) {
    if (!"root".equals(attributes.owner().getName())) { // NON-NLS
      return Optional.of(p + " is not owned by root"); // NON-NLS
    }
    Set<PosixFilePermission> perms = attributes.permissions();
    if (perms.contains(PosixFilePermission.GROUP_WRITE)
        || perms.contains(PosixFilePermission.OTHERS_WRITE)) {
      return Optional.of(p + " is writable by its group or by the others"); // NON-NLS
    }
    return Optional.empty();
  }

  static Set<UserPrincipal> writers(List<AclEntry> entries) {
    Set<UserPrincipal> set = new HashSet<>();
    for (AclEntry e : entries) {
      if (e.type() == AclEntryType.ALLOW
          && !e.flags().contains(AclEntryFlag.INHERIT_ONLY)
          && e.permissions().stream().anyMatch(WRITE::contains)) {
        set.add(e.principal());
      }
    }
    return set;
  }
}
