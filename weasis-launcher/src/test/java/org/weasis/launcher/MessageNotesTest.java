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
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * The comment above a key of an English {@code messages.properties} is the note for the
 * translators: the maintainers send it to Transifex as the instructions of the text, with the
 * character limit and the documentation link it holds.
 *
 * <ul>
 *   <li>Every key has a note, on the lines just above it.
 *   <li>{@code max:N} starts the first line of the note, and the English text fits in it (the
 *       arguments {@code %s}, {@code %d}, {@code %1$s} and {@code {0}} not counted, as on
 *       Transifex).
 *   <li>A link to the documentation is the last line of the note: {@code See:} and one address of
 *       the user documentation.
 *   <li>The note fits the 1000 characters of the instructions of Transifex.
 * </ul>
 */
class MessageNotesTest {

  private static final int NOTE_LIMIT = 1000;
  private static final Pattern MAX = Pattern.compile("^max:(\\d+)\\s");
  private static final Pattern MAX_ANYWHERE = Pattern.compile("\\bmax:\\d+");
  private static final Pattern SEE = Pattern.compile("^See: https://weasis\\.org/en/\\S*$");
  private static final Pattern ARGUMENT = Pattern.compile("%(\\d+\\$)?[sdn]|\\{\\d+[^}]*}");

  @Test
  void every_key_has_a_note_that_transifex_accepts() throws IOException {
    Path repo = Path.of("").toAbsolutePath().getParent();
    List<Path> files = PropertiesEncodingTest.messageSources(repo);
    assertTrue(files.size() >= 15, () -> "message files found under " + repo);

    List<String> findings = new ArrayList<>();
    for (Path file : files) {
      String name = repo.relativize(file).toString();
      List<String> lines = Files.readAllLines(file, StandardCharsets.ISO_8859_1);
      List<String> note = new ArrayList<>();
      for (int i = 0; i < lines.size(); i++) {
        String line = lines.get(i).strip();
        if (line.isEmpty()) {
          note.clear();
        } else if (line.startsWith("#") || line.startsWith("!")) {
          note.add(line.substring(1).strip());
        } else {
          StringBuilder entry = new StringBuilder(line);
          while (endsWithContinuation(lines.get(i)) && i + 1 < lines.size()) {
            entry.append('\n').append(lines.get(++i));
          }
          check(name + ":" + (i + 1), entry.toString(), note, findings);
          note.clear();
        }
      }
    }
    assertEquals(List.of(), findings);
  }

  private static void check(String where, String entry, List<String> note, List<String> findings)
      throws IOException {
    Properties p = new Properties();
    p.load(new StringReader(entry));
    String key = p.stringPropertyNames().iterator().next();
    String text = p.getProperty(key);
    where = where + " " + key;
    if (note.isEmpty()) {
      findings.add(where + ": no note");
      return;
    }
    for (int i = 0; i < note.size(); i++) {
      String line = note.get(i);
      if (line.startsWith("See:")) {
        if (i != note.size() - 1 || !SEE.matcher(line).matches()) {
          findings.add(where + ": a link is the last line, 'See: https://weasis.org/en/...'");
        }
      } else if (MAX_ANYWHERE.matcher(line).find() && (i > 0 || !MAX.matcher(line).find())) {
        findings.add(where + ": max:N must start the first line of the note");
      }
    }
    if (String.join("\n", note).length() > NOTE_LIMIT) {
      findings.add(where + ": note over " + NOTE_LIMIT + " characters");
    }
    Matcher max = MAX.matcher(note.getFirst());
    if (max.find()) {
      String shown = ARGUMENT.matcher(text).replaceAll("");
      int length = shown.codePointCount(0, shown.length());
      if (length > Integer.parseInt(max.group(1))) {
        findings.add(where + ": English text longer than its max");
      }
    }
  }

  private static boolean endsWithContinuation(String line) {
    int backslashes = 0;
    for (int i = line.length() - 1; i >= 0 && line.charAt(i) == '\\'; i--) {
      backslashes++;
    }
    return backslashes % 2 == 1;
  }
}
