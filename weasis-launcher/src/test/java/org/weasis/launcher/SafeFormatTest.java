/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.launcher;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * A translated text is never given to {@link String#format} or {@link java.text.MessageFormat}
 * directly: a broken translation would throw in the middle of the interface. It goes through {@code
 * Bundles.format} or {@code Bundles.message} (weasis-core), or {@link Messages#format} in the
 * launcher.
 */
class SafeFormatTest {

  private static final Pattern UNSAFE =
      Pattern.compile(
          "(?:String\\.format|MessageFormat\\.format)\\(\\s*(?:[\\w.]*\\.)?Messages\\.getString\\("
              + "|Messages\\.getString\\(\"[^\"]*\"\\)\\s*\\.formatted\\(");

  @Test
  void translated_texts_are_formatted_safely() throws IOException {
    Path repo = Path.of("").toAbsolutePath().getParent();
    List<String> findings = new ArrayList<>();
    int files = 0;
    try (Stream<Path> paths = Files.walk(repo)) {
      for (Path file :
          paths
              .filter(p -> p.toString().endsWith(".java"))
              .filter(p -> p.toString().replace('\\', '/').contains("/src/main/"))
              .filter(p -> !p.toString().replace('\\', '/').contains("/target/"))
              .toList()) {
        files++;
        String text = Files.readString(file, StandardCharsets.UTF_8);
        Matcher m = UNSAFE.matcher(text);
        while (m.find()) {
          int line = (int) text.substring(0, m.start()).chars().filter(c -> c == '\n').count() + 1;
          findings.add(repo.relativize(file) + ":" + line);
        }
      }
    }
    assertTrue(files > 500, () -> "java sources found under " + repo);
    assertEquals(List.of(), findings, "translated texts formatted without a fallback");
  }

  @Test
  void the_launcher_format_fills_its_arguments() {
    assertEquals(
        String.format(Messages.getString("WeasisLauncher.first"), "Weasis"),
        Messages.format("WeasisLauncher.first", "Weasis"));
  }
}
