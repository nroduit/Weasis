/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.api.gui.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.nio.file.Paths;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AppPropertiesTempDirectoryTest {

  @Test
  @DisplayName("Redundant segments of the temporary folder are removed")
  void redundantSegmentsAreRemoved(@TempDir Path dir) {
    // As declared by a portable setup: -Djava.io.tmpdir=$APPDIR/../../WeasisProfile/Temp
    Path declared =
        dir.resolve("app").resolve("Weasis").resolve("..").resolve("..").resolve("Profile");

    Path resolved = AppProperties.resolveTempDirectory(declared.toString(), "home");

    assertEquals(dir.resolve("Profile").toAbsolutePath(), resolved);
    assertTrue(resolved.toString().length() < declared.toString().length());
    for (Path segment : resolved) {
      assertFalse("..".equals(segment.toString()) || ".".equals(segment.toString()));
    }
  }

  @Test
  @DisplayName("A relative temporary folder becomes absolute")
  void relativeFolderBecomesAbsolute() {
    Path resolved = AppProperties.resolveTempDirectory(Paths.get("a", ".", "tmp").toString(), "h");

    assertTrue(resolved.isAbsolute());
    assertEquals(Paths.get("a", "tmp").toAbsolutePath(), resolved);
  }

  @Test
  @DisplayName("A normalized absolute temporary folder is unchanged")
  void normalizedFolderIsUnchanged(@TempDir Path dir) {
    Path absolute = dir.toAbsolutePath().normalize();

    assertEquals(absolute, AppProperties.resolveTempDirectory(absolute.toString(), "home"));
  }

  @Test
  @DisplayName("The user home is used when the temporary folder is missing or a bare root")
  void userHomeIsTheFallback(@TempDir Path home) {
    assertEquals(home, AppProperties.resolveTempDirectory(null, home.toString()));
    assertEquals(home, AppProperties.resolveTempDirectory("", home.toString()));
    assertEquals(home, AppProperties.resolveTempDirectory("/", home.toString()));
  }
}
