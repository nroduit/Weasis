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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.GroupPrincipal;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SiteSettingsTest {

  private static final List<String> KEYS =
      List.of(
          OriginPolicy.P_TRUSTED_ORIGINS,
          "weasis.pref.url",
          "https.proxyHost",
          "weasis.path",
          "felix.cm.dir",
          "java.library.path.extra",
          "weasis.empty");

  @TempDir Path tmp;

  @AfterEach
  void clear() {
    KEYS.forEach(
        k -> {
          if (!k.equals("java.library.path.extra")) {
            System.clearProperty(k);
          }
        });
  }

  @Test
  void appliesLauncherKeysWithoutOverridingJavaOptions() throws Exception {
    KEYS.forEach(System::clearProperty);
    System.setProperty("weasis.pref.url", "https://set-by-weasis-cfg"); // NON-NLS
    Path file = tmp.resolve(SiteSettings.FILE_NAME);
    Files.writeString(
        file,
        """
        # Deployed by the administrator
        [site]
        weasis.trusted.origins=https://pacs.intranet, http://hub.intranet:8080
        weasis.pref.url=https://other
        https.proxyHost=proxy.intranet
        weasis.path=/tmp/elsewhere
        felix.cm.dir=/tmp/elsewhere
        java.library.path.extra=/tmp/elsewhere
        weasis.empty=
        """);
    List<String> applied = SiteSettings.apply(file, f -> Optional.empty());
    assertAll(
        () ->
            assertEquals(
                Set.of(OriginPolicy.P_TRUSTED_ORIGINS, "https.proxyHost"), Set.copyOf(applied)),
        () ->
            assertEquals(
                "https://pacs.intranet, http://hub.intranet:8080",
                System.getProperty(OriginPolicy.P_TRUSTED_ORIGINS)),
        () -> assertEquals("https://set-by-weasis-cfg", System.getProperty("weasis.pref.url")),
        () -> assertEquals("proxy.intranet", System.getProperty("https.proxyHost")),
        () -> assertNull(System.getProperty("weasis.path")),
        () -> assertNull(System.getProperty("felix.cm.dir")),
        () -> assertNull(System.getProperty("java.library.path.extra")),
        () -> assertNull(System.getProperty("weasis.empty")));
  }

  @Test
  void anUnprotectedFileIsIgnored() throws Exception {
    System.clearProperty(OriginPolicy.P_TRUSTED_ORIGINS);
    Path file = tmp.resolve(SiteSettings.FILE_NAME);
    Files.writeString(file, "weasis.trusted.origins=http://attacker.lab\n");
    // Created by the user running the test, not by root. When the build itself runs as root (a
    // container), the file is owned by root: make it writable by its group to keep it unprotected.
    if (Files.getFileAttributeView(file, PosixFileAttributeView.class) != null) {
      Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-rw-r--")); // NON-NLS
    }
    // Without POSIX permissions (Windows), the reference is a folder only administrators can write
    Path installDir =
        Files.getFileAttributeView(file, PosixFileAttributeView.class) != null
            ? tmp
            : Path.of(System.getenv("SystemRoot"));
    Optional<String> problem = SiteSettings.checkProtected(file, installDir);
    assertAll(
        () -> assertTrue(problem.isPresent()),
        () -> assertTrue(SiteSettings.apply(file, f -> problem).isEmpty()),
        () -> assertNull(System.getProperty(OriginPolicy.P_TRUSTED_ORIGINS)),
        () ->
            assertTrue(
                SiteSettings.apply(tmp.resolve("missing"), f -> Optional.empty()).isEmpty()));
  }

  /** A file of the system, owned by root and not writable by the others, is protected. */
  @Test
  void aRootFileIsProtected() {
    Path hosts = Path.of("/etc/hosts");
    Assumptions.assumeTrue(isRootOnly(hosts) && isRootOnly(hosts.getParent()), "needs /etc/hosts");
    assertEquals(Optional.empty(), SiteSettings.checkProtected(hosts, tmp));
  }

  private static boolean isRootOnly(Path p) {
    try {
      PosixFileAttributes a = Files.readAttributes(p, PosixFileAttributes.class);
      Set<PosixFilePermission> perms = a.permissions();
      return "root".equals(a.owner().getName())
          && !perms.contains(PosixFilePermission.GROUP_WRITE)
          && !perms.contains(PosixFilePermission.OTHERS_WRITE);
    } catch (Exception e) {
      return false;
    }
  }

  @Test
  void posixRules() {
    assertAll(
        () -> assertTrue(SiteSettings.checkPosix(tmp, attributes("root", "rw-r--r--")).isEmpty()),
        () -> assertTrue(SiteSettings.checkPosix(tmp, attributes("root", "rwxr-xr-x")).isEmpty()),
        () -> assertFalse(SiteSettings.checkPosix(tmp, attributes("root", "rw-rw-r--")).isEmpty()),
        () -> assertFalse(SiteSettings.checkPosix(tmp, attributes("root", "rw-r--rw-")).isEmpty()),
        () ->
            assertFalse(SiteSettings.checkPosix(tmp, attributes("alice", "rw-r--r--")).isEmpty()));
  }

  @Test
  void aclWritersIgnoreReadInheritOnlyAndDeny() {
    UserPrincipal admins = principal("Administrators");
    UserPrincipal users = principal("Users");
    UserPrincipal creator = principal("CREATOR OWNER");
    List<AclEntry> acl =
        List.of(
            entry(admins, AclEntryType.ALLOW, Set.of(AclEntryPermission.WRITE_DATA), Set.of()),
            entry(users, AclEntryType.ALLOW, Set.of(AclEntryPermission.READ_DATA), Set.of()),
            entry(
                creator,
                AclEntryType.ALLOW,
                Set.of(AclEntryPermission.WRITE_DATA),
                Set.of(AclEntryFlag.INHERIT_ONLY)),
            entry(users, AclEntryType.DENY, Set.of(AclEntryPermission.WRITE_DATA), Set.of()));
    assertEquals(Set.of(admins), SiteSettings.writers(acl));
    List<AclEntry> open =
        List.of(entry(users, AclEntryType.ALLOW, Set.of(AclEntryPermission.APPEND_DATA), Set.of()));
    assertEquals(Set.of(users), SiteSettings.writers(open));
  }

  @Test
  void defaultFilePerSystem() {
    String os = System.getProperty("os.name");
    try {
      System.setProperty("os.name", "Linux");
      assertEquals(Path.of("/etc/weasis", SiteSettings.FILE_NAME), SiteSettings.defaultFile());
      System.setProperty("os.name", "Mac OS X");
      assertEquals(
          Path.of("/Library/Application Support/Weasis", SiteSettings.FILE_NAME),
          SiteSettings.defaultFile());
      System.setProperty("os.name", "Windows 11");
      assertTrue(SiteSettings.defaultFile().endsWith(Path.of("Weasis", SiteSettings.FILE_NAME)));
    } finally {
      System.setProperty("os.name", os);
    }
  }

  private static UserPrincipal principal(String name) {
    return new UserPrincipal() {
      @Override
      public String getName() {
        return name;
      }

      @Override
      public String toString() {
        return name;
      }
    };
  }

  private static AclEntry entry(
      UserPrincipal p, AclEntryType type, Set<AclEntryPermission> perms, Set<AclEntryFlag> flags) {
    return AclEntry.newBuilder()
        .setPrincipal(p)
        .setType(type)
        .setPermissions(perms)
        .setFlags(flags)
        .build();
  }

  private static PosixFileAttributes attributes(String owner, String perms) {
    Set<PosixFilePermission> set = PosixFilePermissions.fromString(perms);
    return new PosixFileAttributes() {
      @Override
      public UserPrincipal owner() {
        return principal(owner);
      }

      @Override
      public GroupPrincipal group() {
        return null;
      }

      @Override
      public Set<PosixFilePermission> permissions() {
        return set;
      }

      @Override
      public FileTime lastModifiedTime() {
        return null;
      }

      @Override
      public FileTime lastAccessTime() {
        return null;
      }

      @Override
      public FileTime creationTime() {
        return null;
      }

      @Override
      public boolean isRegularFile() {
        return true;
      }

      @Override
      public boolean isDirectory() {
        return false;
      }

      @Override
      public boolean isSymbolicLink() {
        return false;
      }

      @Override
      public boolean isOther() {
        return false;
      }

      @Override
      public long size() {
        return 0;
      }

      @Override
      public Object fileKey() {
        return null;
      }
    };
  }
}
