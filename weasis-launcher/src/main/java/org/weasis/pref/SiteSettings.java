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
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The settings an administrator gives to every user of a workstation, in a file outside the
 * installation folder, so that an upgrade keeps them:
 *
 * <ul>
 *   <li>Windows: {@code %ProgramData%\Weasis\weasis-site.properties} (the installer can write it,
 *       see the {@code WEASIS_TRUSTED_ORIGINS} property of the MSI)
 *   <li>Linux: {@code /etc/weasis/weasis-site.properties}
 *   <li>macOS: {@code /Library/Application Support/Weasis/weasis-site.properties}
 * </ul>
 *
 * <p>The keys are applied as Java properties before the launch arguments are read, unless a Java
 * option of {@code Weasis.cfg} already sets them: the {@code weasis.*} properties (for instance
 * {@code weasis.trusted.origins}) and the proxy properties.
 *
 * <p>The file decides which servers may install plug-ins, so it is ignored unless only an
 * administrator can change it: owned by root and not writable by the group or the others on Linux
 * and macOS; on Windows, owned and writable only by the accounts that can write the installation
 * folder (Administrators, SYSTEM, TrustedInstaller).
 */
public final class SiteSettings {
  private static final Logger LOGGER = LoggerFactory.getLogger(SiteSettings.class);

  public static final String FILE_NAME = "weasis-site.properties"; // NON-NLS

  /** Computed by the launcher: a site setting cannot replace them. */
  private static final Set<String> COMPUTED =
      Set.of(
          ConfigData.P_WEASIS_SOURCE_ID,
          ConfigData.P_WEASIS_PATH,
          ConfigData.P_WEASIS_CODEBASE_LOCAL,
          ConfigData.P_WEASIS_CONFIG_HASH,
          ConfigData.P_WEASIS_CONFIG_DIR,
          ConfigData.P_WEASIS_DATA_DIR,
          ConfigData.P_WEASIS_CACHE_DIR,
          ConfigData.P_WEASIS_LOG_DIR);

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

  private SiteSettings() {}

  /** The site file of this operating system. */
  public static Path defaultFile() {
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

  /** Applies the site file of this workstation, when it exists and is protected. */
  public static void applyDefault() {
    Path installDir = ConfigData.findLocalCodebase().toPath();
    apply(defaultFile(), f -> checkProtected(f, installDir));
  }

  /**
   * Applies the keys of the file as Java properties, the ones already set excepted.
   *
   * @param file the site file
   * @param check returns why the file is not protected, or empty
   * @return the keys applied
   */
  static List<String> apply(Path file, Function<Path, Optional<String>> check) {
    List<String> applied = new ArrayList<>();
    if (file == null || !Files.isRegularFile(file)) {
      return applied;
    }
    try {
      Optional<String> problem = check.apply(file);
      if (problem.isPresent()) {
        LOGGER.warn("Ignore the site settings {}: {}", file, problem.get());
        return applied;
      }
      Properties props = new Properties();
      try (InputStream in = Files.newInputStream(file)) {
        props.load(in);
      }
      for (String key : props.stringPropertyNames()) {
        String value = props.getProperty(key).strip();
        if (key.startsWith("[")) {
          // The section line the Windows installer writes (an INI file is read as properties)
          continue;
        }
        if (!isAllowedKey(key)) {
          LOGGER.warn("Ignore the site setting {}: not a launcher property", key);
        } else if (System.getProperty(key) != null) {
          LOGGER.info("Site setting {} not applied: a Java option sets it", key);
        } else if (!value.isEmpty()) {
          System.setProperty(key, value);
          applied.add(key);
        }
      }
      LOGGER.info("Site settings {}: {}", file, applied);
    } catch (Exception e) {
      LOGGER.error("Cannot read the site settings {}", file, e);
    }
    return applied;
  }

  static boolean isAllowedKey(String key) {
    return (key.startsWith("weasis.") // NON-NLS
            && !COMPUTED.contains(key)
            && !key.startsWith("weasis.bootstrap.")) // NON-NLS
        || NETWORK.contains(key);
  }

  /**
   * Returns why the file could be changed by a user who is not an administrator, or empty. The file
   * and its folder are checked (a user who can write the folder can replace the file).
   */
  static Optional<String> checkProtected(Path file, Path installDir) {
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
        if (acl == null) {
          return Optional.of("cannot read the permissions of " + p);
        }
        Optional<String> problem = checkAcl(p, acl, installDir);
        if (problem.isPresent()) {
          return problem;
        }
      }
      return Optional.empty();
    } catch (IOException | RuntimeException e) {
      return Optional.of("cannot read the permissions: " + e.getMessage());
    }
  }

  static Optional<String> checkPosix(Path p, PosixFileAttributes attributes) {
    if (!"root".equals(attributes.owner().getName())) { // NON-NLS
      return Optional.of(p + " is not owned by root");
    }
    Set<PosixFilePermission> perms = attributes.permissions();
    if (perms.contains(PosixFilePermission.GROUP_WRITE)
        || perms.contains(PosixFilePermission.OTHERS_WRITE)) {
      return Optional.of(p + " is writable by its group or by the others");
    }
    return Optional.empty();
  }

  /**
   * The accounts allowed to change the file are the ones that can write the installation folder
   * (protected by the system), compared as principals so that localized account names do not
   * matter.
   */
  private static Optional<String> checkAcl(Path p, AclFileAttributeView acl, Path installDir)
      throws IOException {
    AclFileAttributeView reference =
        Files.getFileAttributeView(installDir, AclFileAttributeView.class);
    if (reference == null) {
      return Optional.of("cannot read the permissions of " + installDir);
    }
    Set<UserPrincipal> admins = writers(reference.getAcl());
    admins.add(reference.getOwner());
    UserPrincipal owner = acl.getOwner();
    if (!admins.contains(owner)) {
      return Optional.of(p + " is owned by " + owner.getName() + ", not by an administrator");
    }
    for (UserPrincipal writer : writers(acl.getAcl())) {
      if (!admins.contains(writer)) {
        return Optional.of(p + " can be changed by " + writer.getName());
      }
    }
    return Optional.empty();
  }

  /** The principals an ACL allows to change the object itself (inherit-only entries excluded). */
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
