/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.api.net;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.weasis.core.api.net.FileServerPolicy.Decision;

class FileServerPolicyTest {
  private static final String SHARE = "\\\\nas\\share\\a.dcm";

  @TempDir Path dir;
  private final List<String> asked = new CopyOnWriteArrayList<>();

  private FileServerPolicy policy(String admin, Decision answer) {
    return new FileServerPolicy(
        true,
        admin,
        dir.resolve("conf").resolve(FileServerPolicy.STORE_FILE),
        server -> {
          asked.add(server);
          return answer;
        });
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "\\\\nas\\share\\a.dcm",
        "//nas/share/a.dcm",
        "\\/NAS\\share",
        "///nas/share",
        "  \\\\nas\\share",
        "\\\\?\\UNC\\nas\\share",
        "//./unc/nas/share",
        "file://nas/share/a.dcm",
        "FILE://nas/share/a.dcm",
        "file:////nas/share/a.dcm",
        "file://///nas/share/a.dcm",
        "file:\\\\nas\\share",
        "file:/%5Cnas/share",
        "file:///%5C%5Cnas/share",
        "file:%2F%2Fnas/share",
        "file://localhost//nas/share",
        "url:file://nas/share/a.dcm",
        "jar:file://nas/share/a.jar!/a.dcm",
      })
  void everySpellingOfAShareNamesItsServer(String location) {
    assertEquals(Optional.of("nas"), FileServerPolicy.server(location));
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(
      strings = {
        "C:\\data\\a.dcm",
        "Z:/a.dcm",
        "/data/a.dcm",
        "a.dcm",
        "\\\\?\\C:\\data\\a.dcm",
        "file:///C:/data/a.dcm",
        "file:/C:/data/a.dcm",
        "file:C:/data/a.dcm",
        "file://localhost/C:/data/a.dcm",
        "https://nas/share/a.dcm",
        "//",
      })
  void aLocalFileOrAnHttpUrlNamesNoServer(String location) {
    assertEquals(Optional.empty(), FileServerPolicy.server(location));
  }

  @Test
  void anAnswerForTheSessionIsAskedOnceAndNotKept() {
    FileServerPolicy policy = policy(null, Decision.ONCE);
    assertTrue(policy.allows(SHARE));
    assertTrue(policy.allows("file://NAS/other/b.dcm"));
    assertEquals(List.of("nas"), asked);
    assertTrue(policy(null, Decision.ONCE).allows(SHARE));
    assertEquals(List.of("nas", "nas"), asked);
  }

  @Test
  void anAnswerForAlwaysIsKeptForTheNextSessions() {
    assertTrue(policy(null, Decision.ALWAYS).allows(SHARE));
    FileServerPolicy next = policy(null, Decision.REFUSE);
    assertTrue(next.allows(SHARE));
    assertEquals(List.of("nas"), asked);
    assertFalse(next.allows("//other/share"));
  }

  @Test
  void aRefusalIsNotAskedAgainAtOnceNorKept() {
    FileServerPolicy policy = policy(null, Decision.REFUSE);
    assertFalse(policy.allows(SHARE));
    assertFalse(policy.allows(SHARE));
    assertEquals(List.of("nas"), asked);
    assertFalse(Files.exists(dir.resolve("conf")));
  }

  @Test
  void theServersOfTheAdministratorAreNotAsked() {
    FileServerPolicy policy = policy(" NAS , *.hospital.org", Decision.REFUSE);
    assertTrue(policy.allows(SHARE));
    assertTrue(policy.allows("//archive.hospital.org/share"));
    assertEquals(List.of(), asked);
    assertFalse(policy.allows("//evilhospital.org/share"));
    assertFalse(policy.allows("//nas.evil.org/share"));
    assertTrue(policy("*", Decision.REFUSE).allows("//any/share"));
  }

  @Test
  void aNameThatIsNoServerNameIsRefusedWithoutAsking() {
    FileServerPolicy policy = policy(null, Decision.ALWAYS);
    for (String location :
        List.of("//<b>x</b>/share", "//nas:80/share", "\\\\?\\GLOBALROOT\\x", "//a b/share")) {
      assertFalse(policy.allows(location), location);
    }
    assertEquals(List.of(), asked);
  }

  @Test
  void onlyWindowsOpensAShareByName() {
    FileServerPolicy policy =
        new FileServerPolicy(
            false,
            null,
            dir.resolve("none"),
            server -> {
              throw new AssertionError("asked for " + server);
            });
    assertTrue(policy.allows("//mnt/share/a.dcm"));
  }
}
