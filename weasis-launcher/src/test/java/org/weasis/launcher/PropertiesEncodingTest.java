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
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The English {@code messages.properties} of all the modules are in ASCII: their Transifex
 * resources have the ISO-8859-1 format, so any other character must be written as a Unicode escape.
 * The translations are delivered by Transifex in ISO-8859-1 and are not checked.
 */
class PropertiesEncodingTest {

  private static final Path MAIN = Path.of("src", "main");

  @Test
  void messageSourcesAreAscii() throws IOException {
    Path repo = Path.of("").toAbsolutePath().getParent();
    List<Path> files = messageSources(repo);
    assertTrue(files.size() >= 15, () -> "message files found under " + repo);

    List<String> findings = new ArrayList<>();
    for (Path file : files) {
      // One character per byte, so a file in any encoding can be read
      List<String> lines = Files.readAllLines(file, StandardCharsets.ISO_8859_1);
      for (int i = 0; i < lines.size(); i++) {
        if (lines.get(i).chars().anyMatch(c -> c > 127)) {
          findings.add(repo.relativize(file) + ":" + (i + 1));
        }
      }
    }
    assertEquals(List.of(), findings, "lines with a character to write as \\uXXXX");
  }

  private static List<Path> messageSources(Path repo) throws IOException {
    List<Path> files = new ArrayList<>();
    Files.walkFileTree(
        repo,
        new SimpleFileVisitor<>() {
          @Override
          public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
            String name = dir.getFileName().toString();
            boolean skipped = !dir.equals(repo) && (name.equals("target") || name.startsWith("."));
            return skipped ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
          }

          @Override
          public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
            if (file.endsWith("messages.properties")
                && repo.relativize(file).toString().contains(MAIN.toString())) {
              files.add(file);
            }
            return FileVisitResult.CONTINUE;
          }

          @Override
          public FileVisitResult visitFileFailed(Path file, IOException exc) {
            // A file deleted by a module built in parallel
            return FileVisitResult.CONTINUE;
          }
        });
    return files;
  }
}
