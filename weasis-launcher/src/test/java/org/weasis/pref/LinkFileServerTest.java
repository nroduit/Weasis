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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.weasis.core.api.command.Capability;
import org.weasis.core.api.command.CommandOrigin;
import org.weasis.core.api.command.CommandPolicy;
import org.weasis.core.api.command.RemoteUrl;

/** The command policy asks for the file servers a link names, and only for a link. */
class LinkFileServerTest {
  private static final String SHARE = "\\\\nas\\share\\a.dcm";

  private final CommandPolicy policy = CommandPolicy.defaults();

  @BeforeEach
  void refuseAll(@TempDir Path dir) {
    FileServerPolicy.testInstance =
        new FileServerPolicy(
            true, "trusted", dir.resolve("store"), s -> FileServerPolicy.Decision.REFUSE);
  }

  @AfterEach
  void reset() {
    FileServerPolicy.testInstance = null;
  }

  private static CommandPolicy.Request request(List<Path> reads, List<RemoteUrl> urls) {
    return new CommandPolicy.Request(
        Set.of(Capability.FILE_READ, Capability.NETWORK_READ), reads, List.of(), urls);
  }

  private String refusal(CommandOrigin origin, CommandPolicy.Request request) {
    return policy.check(origin, request).map(CommandPolicy.Refusal::key).orElse("");
  }

  @Test
  void aPathOrAUrlOfAnUntrustedServerIsRefusedToALink() {
    var path = request(List.of(Path.of(SHARE)), List.of());
    var url = request(List.of(), List.of(RemoteUrl.parse("file://nas/share/m.xml")));
    assertEquals("link.file.server", refusal(CommandOrigin.URI, path));
    assertEquals("link.file.server", refusal(CommandOrigin.URI, url));
    assertEquals("", refusal(CommandOrigin.LAUNCH_ARGS, path));
    assertEquals("", refusal(CommandOrigin.LAUNCH_ARGS, url));
  }

  @Test
  void aTrustedServerALocalFileAndAnHttpUrlAreOpen() {
    var request =
        request(
            List.of(Path.of("a.dcm"), Path.of("\\\\trusted\\share\\a.dcm")),
            List.of(RemoteUrl.parse("http://pacs/a"), RemoteUrl.parse("file:///C:/a.dcm")));
    assertEquals("", refusal(CommandOrigin.URI, request));
  }

  @Test
  void aLocationFoundInAManifestFollowsTheSameRule() {
    assertTrue(policy.checkLocation(CommandOrigin.URI, "file://nas/a.dcm", false).isPresent());
    assertTrue(policy.checkLocation(CommandOrigin.URI, "https://pacs/wado", false).isEmpty());
    assertTrue(policy.checkLocation(CommandOrigin.URI, null, false).isEmpty());
    assertTrue(policy.checkLocation(CommandOrigin.LAUNCH_ARGS, SHARE, false).isEmpty());
  }
}
