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
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.command.ScriptValues;
import org.weasis.core.ui.guide.LessonTexts.Kind;
import org.weasis.core.ui.guide.LessonTexts.Text;
import org.weasis.launcher.SourceTexts;

class LessonTextsTest {

  private static final Path GUIDES = Path.of("src/main/resources/guides"); // NON-NLS
  private static final Path MESSAGES = GUIDES.resolve("messages.properties"); // NON-NLS

  static final String HEADER =
      "# The texts of the lessons of this folder, for their translation. Generated from the"
          + " scripts, do not edit by hand. After a change of a lesson: mvn test -pl weasis-core"
          + " -Dtest=LessonTextsTest -Dweasis.lessons.update=true";

  private static final List<String> SCRIPT =
      List.of(
          "# Measure: draw a line",
          "# a second comment",
          "$cp = state:checkpoint --label \"before the lesson\"",
          "@section \"Your turn\"",
          "guide:show --tool measure --title \"Tools\" --text \"Pick the line tool, it's here.\"",
          "@wait graphic:completed --timeout 60",
          "@hint \"No line yet.\"",
          "guide:show --text \"Your line measures ${g.value:1} ${g.unit}.\"",
          "guide:show --text \"Pick the line tool, it's here.\"",
          "@end");

  @Test
  void everyTextShownIsFoundOnceWithItsKind() {
    List<Text> texts = LessonTexts.of("measure", SCRIPT);
    assertEquals(
        List.of(
            Kind.TITLE,
            Kind.LABEL,
            Kind.SECTION,
            Kind.CAPTION,
            Kind.CAPTION,
            Kind.HINT,
            Kind.CAPTION),
        texts.stream().map(Text::kind).toList());
    assertEquals("Measure: draw a line", texts.get(0).english());
    assertEquals("Tools", texts.get(3).english());
    assertEquals("Your turn", texts.get(5).section());
  }

  @Test
  void aReferenceIsANumberInThePatternAndAnApostropheIsDoubledThere() {
    Text measured = LessonTexts.of("measure", SCRIPT).get(6);
    assertEquals(List.of("${g.value:1}", "${g.unit}"), measured.references());
    assertEquals("Your line measures {0} {1}.", measured.pattern());
    // without a reference the text is no pattern: it stays as it is written
    assertEquals(
        "Pick the line tool, it's here.", LessonTexts.of("measure", SCRIPT).get(4).pattern());
    assertEquals("It''s {0}", LessonTexts.pattern("It's ${a}", List.of("${a}")));
  }

  @Test
  void theKeyFollowsTheLessonAndTheWording() {
    String key = LessonTexts.key("measure", "No line yet.");
    assertTrue(key.matches("Lesson\\.measure\\.[0-9a-f]{8}"), key);
    assertEquals(key, LessonTexts.key("measure", "No line yet."));
    assertNotEquals(key, LessonTexts.key("measure", "No line yet"));
    assertNotEquals(key, LessonTexts.key("tour", "No line yet."));
  }

  @Test
  void aTranslatedScriptKeepsItsCommandsAndItsReferences() {
    Map<String, String> french =
        Map.of(
            LessonTexts.key("measure", "Measure: draw a line"), "Mesurer : tracer une ligne",
            LessonTexts.key("measure", "Your turn"), "À vous",
            LessonTexts.key("measure", "No line yet."), "Pas encore de \"ligne\".",
            LessonTexts.key("measure", "Your line measures ${g.value:1} ${g.unit}."),
                "L''unité est {1}, la valeur {0}.",
            LessonTexts.key("measure", "Tools"), "Outils");
    List<String> out = LessonTexts.translate("measure", SCRIPT, french::get);

    assertEquals(SCRIPT.size(), out.size());
    assertEquals("# Mesurer : tracer une ligne", out.get(0));
    assertEquals(SCRIPT.get(1), out.get(1));
    // no translation: the English of the script
    assertEquals(SCRIPT.get(2), out.get(2));
    assertEquals("@section \"À vous\"", out.get(3));
    assertEquals(
        "guide:show --tool measure --title \"Outils\" --text \"Pick the line tool, it's here.\"",
        out.get(4));
    assertEquals(SCRIPT.get(5), out.get(5));
    // a quote of the translation cannot end the argument
    assertEquals("@hint \"Pas encore de ”ligne”.\"", out.get(6));
    assertEquals(
        "guide:show --text \"L'unité est ${g.unit}, la valeur ${g.value:1}.\"", out.get(7));
    assertEquals(SCRIPT.get(9), out.get(9));
  }

  @Test
  void aTranslationThatIsNoPatternIsNotShown() {
    String english = "Your line measures ${g.value:1} ${g.unit}.";
    Map<String, String> broken = Map.of(LessonTexts.key("measure", english), "Valeur {0");
    assertEquals(SCRIPT.get(7), LessonTexts.translate("measure", SCRIPT, broken::get).get(7));
  }

  /**
   * The messages of the lessons hold one entry per text of the packaged lessons, so the lessons are
   * translated like the interface. Run with {@code -Dweasis.lessons.update=true} to write the
   * section again after a lesson changed.
   */
  @Test
  void theMessagesHoldEveryTextOfThePackagedLessons() throws IOException {
    List<String> expected = section();
    if (Boolean.getBoolean("weasis.lessons.update")) { // NON-NLS
      Files.write(MESSAGES, expected, StandardCharsets.UTF_8);
      return;
    }
    assertTrue(Files.isRegularFile(MESSAGES), "no " + MESSAGES);
    assertEquals(
        String.join("\n", expected),
        String.join("\n", Files.readAllLines(MESSAGES, StandardCharsets.UTF_8)),
        "the lessons changed: run this test with -Dweasis.lessons.update=true");
  }

  @Test
  void everyEntryOfTheLessonsIsAValidPatternOrAPlainText() throws IOException {
    for (String file : GuideLessons.packagedFiles()) {
      String lesson = file.substring(0, file.length() - ".weasis".length()); // NON-NLS
      for (Text text :
          LessonTexts.of(
              lesson, Files.readAllLines(GUIDES.resolve(file), StandardCharsets.UTF_8))) {
        if (!text.references().isEmpty()) {
          String back =
              new java.text.MessageFormat(text.pattern()).format(text.references().toArray());
          assertEquals(text.english(), back, text.key());
        }
        assertEquals(
            text.translatable() ? text.pattern() : null,
            GuideLessons.message(text.key()),
            text.key());
      }
    }
  }

  /** The generated section: a note for the translator, then the entry, for every text. */
  private static List<String> section() throws IOException {
    List<String> lines = new ArrayList<>();
    lines.add(HEADER);
    for (String file : GuideLessons.packagedFiles().stream().sorted().toList()) {
      String lesson = file.substring(0, file.length() - ".weasis".length()); // NON-NLS
      List<String> script = Files.readAllLines(GUIDES.resolve(file), StandardCharsets.UTF_8);
      List<Text> texts = LessonTexts.of(lesson, script);
      String title = texts.isEmpty() ? lesson : named(texts.get(0).english());
      for (Text text : texts) {
        if (!text.translatable()) {
          continue;
        }
        lines.add("# " + note(text, title)); // NON-NLS
        lines.add(text.key() + "=" + text.pattern());
      }
    }
    return lines;
  }

  private static String note(Text text, String title) {
    String where = "Lesson \"" + title + "\"";
    if (text.section() != null && text.kind() != Kind.SECTION) {
      where += ", section \"" + named(text.section()) + "\"";
    }
    String what =
        switch (text.kind()) {
          case TITLE ->
              "Title of a lesson (a guided script that shows a task in the window), listed in the"
                  + " menu Help > Show me: the part before the colon is the entry of the menu,"
                  + " keep the colon";
          case SECTION -> where + ": title of a section, shown in the guide bar";
          case CAPTION -> where + ": caption shown to the user while the lesson plays";
          case HINT -> where + ": shown when the user did not do what the lesson waits for";
          case LABEL ->
              where
                  + ": name of the display saved before the lesson, shown after 'Restore the"
                  + " display' in the Window menu";
        };
    List<String> names = new ArrayList<>();
    for (int i = 0; i < text.references().size(); i++) {
      String reference = text.references().get(i);
      if (isLabel(reference)) {
        names.add("{" + i + "} = \"" + named(reference) + "\"");
      } else {
        what += "; {" + i + "} is a value read from the viewer (" + reference + ")";
      }
    }
    if (!names.isEmpty()) {
      String first = names.getFirst().substring(0, names.getFirst().indexOf('}') + 1);
      what +=
          "; "
              + String.join(", ", names)
              + ": the exact text shown in the interface, already translated. Its ending cannot"
              + " change: if your language needs that, write for example: the menu «"
              + first
              + "»";
    }
    return what;
  }

  @Test
  void aNameOfTheInterfaceIsAReferenceTheTranslatorDoesNotWrite() {
    List<String> script =
        List.of(
            "# Open: with the ${ui:common.file} menu",
            "$a = guide:ask --text \"Which?\" --choice \"${ui:common.file > common.open}\"");
    List<Text> texts = LessonTexts.of("open", script);
    assertEquals("Open: with the {0} menu", texts.get(0).pattern());
    assertEquals(
        List.of(true, true, false), texts.stream().map(Text::translatable).toList(), "a path");

    Map<String, String> french =
        Map.of(texts.get(0).key(), "Ouvrir : avec le menu « {0} »", texts.get(1).key(), "Lequel ?");
    assertEquals(
        List.of(
            "# Ouvrir : avec le menu « ${ui:common.file} »",
            "$a = guide:ask --text \"Lequel ?\" --choice \"${ui:common.file > common.open}\""),
        LessonTexts.translate("open", script, french::get));
    // the title is read by the menu, outside a run: its labels are filled in
    String file = org.weasis.core.Messages.common("file");
    assertEquals(
        "Ouvrir : avec le menu « " + file + " »",
        LessonTexts.title("open", texts.get(0).english(), french::get));
    assertEquals(
        "Open: with the " + file + " menu",
        LessonTexts.title("open", texts.get(0).english(), key -> null));
  }

  /** A label that was renamed or removed in any module fails the build here, not a lesson. */
  @Test
  void everyNameOfTheInterfaceInALessonIsOneMessageOfAModule() throws IOException {
    for (String file : GuideLessons.packagedFiles()) {
      for (String line : Files.readAllLines(GUIDES.resolve(file), StandardCharsets.UTF_8)) {
        Matcher matcher = REFERENCE.matcher(line);
        while (matcher.find()) {
          if (isLabel(matcher.group())) {
            for (String key : ScriptValues.labelKeys(matcher.group(1))) {
              assertEquals(
                  1, ENGLISH.getOrDefault(key, Set.of()).size(), file + ": " + key); // NON-NLS
            }
          }
        }
      }
    }
  }

  private static final Pattern REFERENCE = Pattern.compile("\\$\\{([^}]+)}");

  /** The English texts of every key of every module, without the ellipsis of a label. */
  private static final Map<String, Set<String>> ENGLISH = english();

  private static Map<String, Set<String>> english() {
    Map<String, Set<String>> texts = new HashMap<>();
    try (Stream<Path> files =
        Files.find(
            Path.of(".."),
            14,
            (path, attributes) ->
                path.endsWith("messages.properties")
                    && path.toString().contains("src" + File.separator + "main")
                    && !path.toString().contains(File.separator + "target" + File.separator))) {
      for (Path path : files.toList()) {
        Properties bundle = new Properties();
        try (Reader in = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
          bundle.load(in);
        }
        bundle.forEach(
            (key, value) ->
                texts
                    .computeIfAbsent((String) key, k -> new HashSet<>())
                    .add(SourceTexts.name((String) value)));
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return texts;
  }

  private static boolean isLabel(String reference) {
    return reference.startsWith("${" + ScriptValues.LABEL);
  }

  /** A text with its names of the interface in English, as the note of a translator says them. */
  private static String named(String text) {
    return REFERENCE
        .matcher(text)
        .replaceAll(
            match ->
                Matcher.quoteReplacement(
                    isLabel(match.group())
                        ? ScriptValues.labelKeys(match.group(1)).stream()
                            .map(key -> String.join("|", ENGLISH.getOrDefault(key, Set.of(key))))
                            .collect(Collectors.joining(" > "))
                        : match.group()));
  }
}
