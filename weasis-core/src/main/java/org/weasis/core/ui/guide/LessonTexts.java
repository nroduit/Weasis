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

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.weasis.core.api.command.ScriptValues;
import org.weasis.launcher.SourceTexts;

/**
 * The texts a packaged lesson shows to the person, and their translation.
 *
 * <p>A lesson is written in English, in its script. Every text shown (its title, the titles of its
 * sections, its captions, its hints, the label of its checkpoint) is also an entry of the messages
 * of the lessons ({@code guides/messages.properties}, beside the scripts), generated from them and
 * translated like the interface. The key of an entry comes from the name of the lesson and from the
 * English text: a caption that is reworded gets a new key, and a translation of the old wording can
 * never be shown for the new one.
 *
 * <p>A reference of the script ({@code ${g.graphics[0].value:1}}) is written {@code {0}}, {@code
 * {1}}... in the entry, which is then a {@link MessageFormat} pattern like the other messages with
 * arguments. When a lesson is unpacked to be played, each text is replaced by its translation with
 * the references put back.
 *
 * <p>A name the person reads on the screen, such as a menu entry, is written as a reference to its
 * label ({@code ${ui:common.file > WeasisWin.open_files}}, see {@link ScriptValues}): the script
 * engine fills it with the label in the language shown, so a lesson and the menus always say the
 * same, and the translator has only the sentence around it to write.
 */
public final class LessonTexts {

  /** Prefix of the keys, in the messages of the lessons. */
  public static final String PREFIX = "Lesson."; // NON-NLS

  /** What a text is, for the note the translator reads. */
  public enum Kind {
    TITLE,
    SECTION,
    CAPTION,
    HINT,
    LABEL
  }

  /**
   * One text of a lesson.
   *
   * @param key the key of its entry
   * @param kind what it is
   * @param english the text as the script writes it
   * @param pattern the value of the entry: the text with its references numbered
   * @param references the references of the text, in the order of their numbers
   * @param section the title of the section it is in, null before the first one
   */
  public record Text(
      String key,
      Kind kind,
      String english,
      String pattern,
      List<String> references,
      String section) {

    /**
     * False for a text made of references only, such as the path of a menu: nothing to translate.
     */
    public boolean translatable() {
      return REFERENCE.matcher(english).replaceAll("").codePoints().anyMatch(Character::isLetter);
    }
  }

  // Unrolled: no stack overflow on a long text
  private static final String QUOTED = "\"([^\"\\\\]*+(?:\\\\.[^\"\\\\]*+)*+)\""; // NON-NLS
  private static final Pattern DIRECTIVE =
      Pattern.compile("^\\s*@(section|hint)\\s+" + QUOTED); // NON-NLS
  private static final Pattern OPTION =
      Pattern.compile("(--text|--title|--label|--choice)(\\s+|=)" + QUOTED); // NON-NLS
  private static final Pattern REFERENCE = Pattern.compile("\\$\\{[^}]+}");

  private LessonTexts() {}

  /** The key of a text of a lesson. */
  public static String key(String lesson, String english) {
    try {
      byte[] digest =
          MessageDigest.getInstance("SHA-256") // NON-NLS
              .digest(english.getBytes(StandardCharsets.UTF_8));
      return "Lesson." + lesson + "." + HexFormat.of().formatHex(digest, 0, 4); // NON-NLS
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  /** The texts of a lesson, in the order of the script, each one once. */
  public static List<Text> of(String lesson, List<String> lines) {
    List<Text> texts = new ArrayList<>();
    String section = null;
    boolean titled = false;
    for (String line : lines) {
      String stripped = line.strip();
      if (stripped.startsWith("#")) { // NON-NLS
        String comment = stripped.substring(1).strip();
        if (!titled && !comment.isEmpty()) {
          titled = true;
          add(texts, lesson, Kind.TITLE, comment, null);
        }
        continue;
      }
      Matcher directive = DIRECTIVE.matcher(line);
      if (directive.find()) {
        boolean isSection = directive.group(1).equals("section"); // NON-NLS
        add(texts, lesson, isSection ? Kind.SECTION : Kind.HINT, directive.group(2), section);
        if (isSection) {
          section = directive.group(2);
        }
        continue;
      }
      Matcher option = OPTION.matcher(line);
      while (option.find()) {
        Kind kind = option.group(1).equals("--label") ? Kind.LABEL : Kind.CAPTION; // NON-NLS
        add(texts, lesson, kind, option.group(3), section);
      }
    }
    return texts;
  }

  private static void add(List<Text> texts, String lesson, Kind kind, String english, String in) {
    String key = key(lesson, english);
    if (texts.stream().anyMatch(text -> text.key().equals(key))) {
      return;
    }
    List<String> references = new ArrayList<>();
    Matcher matcher = REFERENCE.matcher(english);
    while (matcher.find()) {
      references.add(matcher.group());
    }
    texts.add(new Text(key, kind, english, pattern(english, references), references, in));
  }

  /**
   * The value of the entry of a text: itself, or with references a {@link MessageFormat} pattern
   * where each reference is its number and an apostrophe is doubled.
   */
  static String pattern(String english, List<String> references) {
    if (references.isEmpty()) {
      return english;
    }
    String pattern = english.replace("'", "''").replace("{", "'{'").replace("}", "'}'");
    for (int i = 0; i < references.size(); i++) {
      String quoted = references.get(i).replace("{", "'{'").replace("}", "'}'");
      pattern = pattern.replace(quoted, "{" + i + "}");
    }
    return pattern;
  }

  /**
   * The script with every text replaced by what {@code lookup} gives for its key.
   *
   * @param lookup the message of a key in the language of the interface, or null when there is none
   */
  public static List<String> translate(
      String lesson, List<String> lines, UnaryOperator<String> lookup) {
    List<Text> texts = of(lesson, lines);
    List<String> out = new ArrayList<>(lines.size());
    boolean titled = false;
    for (String line : lines) {
      String stripped = line.strip();
      if (stripped.startsWith("#")) { // NON-NLS
        String comment = stripped.substring(1).strip();
        if (!titled && !comment.isEmpty()) {
          titled = true;
          out.add("# " + oneLine(translated(texts, lesson, comment, lookup))); // NON-NLS
        } else {
          out.add(line);
        }
        continue;
      }
      Matcher directive = DIRECTIVE.matcher(line);
      if (directive.find()) {
        out.add(replaced(line, directive, 2, texts, lesson, lookup));
        continue;
      }
      Matcher option = OPTION.matcher(line);
      StringBuilder rebuilt = new StringBuilder();
      while (option.find()) {
        String text = quotable(translated(texts, lesson, option.group(3), lookup));
        option.appendReplacement(
            rebuilt,
            Matcher.quoteReplacement(option.group(1) + option.group(2) + '"' + text + '"'));
      }
      option.appendTail(rebuilt);
      out.add(rebuilt.toString());
    }
    return out;
  }

  private static String replaced(
      String line,
      Matcher matcher,
      int group,
      List<Text> texts,
      String lesson,
      UnaryOperator<String> lookup) {
    String text = quotable(translated(texts, lesson, matcher.group(group), lookup));
    return line.substring(0, matcher.start(group)) + text + line.substring(matcher.end(group));
  }

  /** The text of the title of a lesson in the language of the interface. */
  public static String title(String lesson, String english, UnaryOperator<String> lookup) {
    List<Text> texts = new ArrayList<>();
    add(texts, lesson, Kind.TITLE, english, null);
    String shown = ScriptValues.withLabels(oneLine(translated(texts, lesson, english, lookup)));
    SourceTexts.record(shown, ScriptValues.withEnglishLabels(oneLine(english)));
    return shown;
  }

  private static String translated(
      List<Text> texts, String lesson, String english, UnaryOperator<String> lookup) {
    String key = key(lesson, english);
    String found = lookup.apply(key);
    if (found == null || found.isBlank()) {
      return english;
    }
    Text text = texts.stream().filter(t -> t.key().equals(key)).findFirst().orElse(null);
    if (text == null || text.references().isEmpty()) {
      return found;
    }
    try {
      return new MessageFormat(found).format(text.references().toArray());
    } catch (IllegalArgumentException e) {
      // a translation that is not a valid pattern is not shown
      return english;
    }
  }

  /** A text that can stand between the quotes of a script line. */
  private static String quotable(String text) {
    return oneLine(text).replace('"', '”').replace("\\", ""); // NON-NLS
  }

  private static String oneLine(String text) {
    return text.replace('\r', ' ').replace('\n', ' ').strip();
  }
}
