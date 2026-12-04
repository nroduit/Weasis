/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.guide;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Scripts among the files dropped on the window. */
class DroppedScriptsTest {

  @TempDir Path dir;

  @Test
  void theFirstScriptIsPlayedAndTheOtherFilesAreLeftToTheCaller() throws IOException {
    Path image = Files.writeString(dir.resolve("image.dcm"), "x"); // NON-NLS
    Path first = Files.writeString(dir.resolve("first.weasis"), "# a"); // NON-NLS
    Path second = Files.writeString(dir.resolve("second.WEASIS"), "# b"); // NON-NLS
    List<Path> played = new ArrayList<>();

    List<Path> others = GuidedScriptStarter.takeScripts(List.of(image, first, second), played::add);

    assertEquals(List.of(image), others);
    assertEquals(List.of(first), played);
  }

  @Test
  void filesWithNoScriptAreUntouched() throws IOException {
    List<Path> files = List.of(Files.writeString(dir.resolve("image.dcm"), "x")); // NON-NLS
    List<Path> played = new ArrayList<>();

    assertSame(files, GuidedScriptStarter.takeScripts(files, played::add));
    assertTrue(played.isEmpty());
  }

  @Test
  void aFolderNamedLikeAScriptIsNotAScript() throws IOException {
    Path folder = Files.createDirectory(dir.resolve("folder.weasis")); // NON-NLS
    List<Path> played = new ArrayList<>();

    assertEquals(List.of(folder), GuidedScriptStarter.takeScripts(List.of(folder), played::add));
    assertTrue(played.isEmpty());
  }
}
