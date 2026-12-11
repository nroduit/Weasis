/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.tests.i18n;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The translatability rules of the English sources of every module ({@code messages.properties}
 * under {@code src/main/java}), run on the repository itself: valid {@code MessageFormat} patterns
 * and no {@code printf} placeholder, every key referenced by the code exists, every key of a bundle
 * is used, a developer note on the strings that are ambiguous out of context (one word, arguments,
 * a character limit), no text with arguments read without them, no text joined to another or to a
 * value, no exception shown by its message alone, commands and exceptions in English, American
 * spelling, the words of {@code interface-glossary.txt}, notes that Transifex accepts and that tell
 * more than a class or a component, no hard-coded label in the Swing code, the common words defined
 * once, and every file in UTF-8 with real characters rather than {@code \\uXXXX} escapes.
 */
class I18nSourcesTest {

  /** A module with a bundle: its root, the package of its {@code Messages} class, its sources. */
  record Module(Path root, String pkg, MessageSource bundle, String mainJava, String allJava) {
    String name() {
      return root.getFileName().toString();
    }
  }

  private static final Pattern KEY_CALL =
      Pattern.compile("Messages\\.(getString|format|common)\\(\\s*\"([^\"]+)\"\\s*[),]");
  private static final Pattern QUALIFIED_CALL =
      Pattern.compile(
          "(org\\.weasis(?:\\.[a-z0-9]+)+)\\.Messages\\.(getString|format)\\(\\s*\"([^\"]+)\"\\s*[),]");
  private static final Pattern IMPORTED_MESSAGES =
      Pattern.compile("^import (org\\.weasis(?:\\.[a-z0-9]+)+)\\.Messages;", Pattern.MULTILINE);
  private static final Pattern DYNAMIC_PREFIX = Pattern.compile("\"([A-Za-z0-9_.]+\\.)\"\\s*\\+");
  private static final Pattern ONE_WORD = Pattern.compile("[A-Za-z][A-Za-z-]*\\.?");
  private static final Pattern HARD_CODED =
      Pattern.compile(
          "(?:\\.(?:setText|setToolTipText|setTitle|setAccessibleName|setAccessibleDescription)|new (?:JLabel|JButton|JCheckBox|JRadioButton|JMenuItem|JMenu|JToggleButton|JCheckBoxMenuItem|JRadioButtonMenuItem|TitledBorder))\\(\\s*\"([A-Za-z][^\"]*[a-z]{2}[^\"]*)\"");

  /** A {@code \\uXXXX} escape, not itself escaped by a preceding backslash. */
  private static final Pattern UNICODE_ESCAPE =
      Pattern.compile("(?<!\\\\)(?:\\\\\\\\)*\\\\u([0-9a-fA-F]{4})");

  /** A translated text followed by a space or a parenthesis and something else. */
  private static final Pattern JOINED =
      Pattern.compile(
          "Messages\\.(?:getString|common|format)\\((?:[^()]|\\([^()]*\\))*\\)\\s*\\+\\s*"
              + "(?:StringUtil\\.SPACE|StringUtil\\.COLON_AND_SPACE\\s*\\+|' '|\" (?:\\(?\"|\\([^)\"]*\"))");

  private static final Pattern GET_STRING =
      Pattern.compile("(?<![.\\w])Messages\\.getString\\(\\s*\"([^\"]+)\"\\s*\\)");

  private static final Pattern BRITISH =
      Pattern.compile(
          "(?i)\\b(colour\\w*|grey\\w*|centre\\w*|millimetre\\w*|catalogue\\w*"
              + "|behaviour\\w*|favourite\\w*|neighbour\\w*|licence\\w*|analyse\\w*|cancell(?:ed|ing)"
              + "|labell(?:ed|ing)|dialogue\\w*|\\w{3,}(?:isation|ising|ised))\\b");

  /** A dialog or a label that shows the message of an exception and nothing else. */
  private static final Pattern RAW_FAILURE =
      Pattern.compile(
          "(?:showMessageDialog\\((?:[^();]|\\([^()]*\\))*?,|\\.setText\\()\\s*"
              + "(?:e|ex|error|cause|exception)\\.get(?:Localized)?Message\\(\\)\\s*[,)]");

  /** The message of an exception read in the language of the interface. */
  private static final Pattern TRANSLATED_FAILURE =
      Pattern.compile(
          "new (?!Localized)\\w*Exception\\(\\s*Messages\\.(?:getString|format|common)\\(");

  /** A text of the interface in a command, other than to compare it. */
  private static final Pattern TRANSLATED_ANSWER =
      Pattern.compile("(?<!equals\\()Messages\\.(?:getString|format|common)\\(");

  /** An action named in the code rather than in the bundle. */
  private static final Pattern NAMED_ACTION =
      Pattern.compile("new \\w*(?:ListenerValue|StateValue)\\(\\s*\"[A-Z][a-z][^\"]*\"");

  /** A method that reads the key it is given, with an optional prefix and suffix. */
  private static final Pattern KEY_PARAMETER =
      Pattern.compile(
          "Messages\\.(?:getString|format)\\(\\s*(?:\"([\\w.]+)\"\\s*\\+\\s*)?([a-z]\\w*)"
              + "(?:\\s*\\+\\s*\"([\\w.]+)\")?\\s*[,)]");

  private static final Pattern METHOD =
      Pattern.compile("\\b(\\w+)\\(([^();{}]*\\bString \\w+[^();{}]*)\\)[^;{}()]*\\{");

  /** The longest note Transifex accepts as the instructions of a text. */
  private static final int NOTE_LIMIT = 1000;

  private static final Pattern MAX_ANYWHERE = Pattern.compile("\\bmax:\\d+");

  /** A word written like the name of a class: {@code PrintDialog}, {@code View3DFactory}. */
  private static final Pattern CLASS_LIKE =
      Pattern.compile("\\b[A-Z]\\w*(?:[a-z0-9][A-Z]|[A-Z]{2}[a-z])\\w*\\b");

  private static final Pattern CLASS_FILE = Pattern.compile("(\\w+)\\.java");

  /** The kind of component and nothing about the text: "Tooltip", "Button or menu item". */
  private static final Pattern ONLY_A_SLOT =
      Pattern.compile(
          "(?i)(?:(?:or|of|a|the|text|title|tooltip|button|label|menu|item|entry|message|dialog"
              + "|section|check|radio|box|column|header|choice|list|tab|action|component|shown)"
              + "[ .]*)+");

  private static Path repo;
  private static List<Module> modules;

  @BeforeAll
  static void readSources() throws IOException {
    repo = Path.of(System.getProperty("weasis.repo.root", "..")).toAbsolutePath().normalize();
    modules = new ArrayList<>();
    try (Stream<Path> files = Files.walk(repo)) {
      for (Path p :
          files
              .filter(f -> f.getFileName().toString().equals("messages.properties"))
              .filter(f -> f.toString().contains("/src/main/java/"))
              .filter(
                  f -> !f.toString().contains("/target/") && !f.toString().contains("/archetype/"))
              .sorted()
              .toList()) {
        String s = p.toString();
        Path root = Path.of(s.substring(0, s.indexOf("/src/")));
        Path javaRoot = root.resolve("src/main/java");
        String pkg = javaRoot.relativize(p.getParent()).toString().replace('/', '.');
        modules.add(
            new Module(
                root,
                pkg,
                MessageSource.read(p),
                concat(root.resolve("src/main/java")),
                concat(root.resolve("src"))));
      }
    }
    assertTrue(modules.size() >= 15, "modules with a bundle found under " + repo);
  }

  private static String concat(Path dir) throws IOException {
    if (!Files.isDirectory(dir)) {
      return "";
    }
    StringBuilder out = new StringBuilder();
    try (Stream<Path> files = Files.walk(dir)) {
      for (Path f : files.filter(p -> p.toString().endsWith(".java")).sorted().toList()) {
        out.append(withoutComments(Files.readString(f, StandardCharsets.UTF_8))).append('\n');
      }
    }
    return out.toString();
  }

  /** The source without its line and block comments, so that commented-out code does not count. */
  static String withoutComments(String java) {
    return java.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("(?m)^\\s*//.*$", "");
  }

  private static Module core() {
    return modules.stream()
        .filter(m -> m.pkg().equals("org.weasis.core"))
        .findFirst()
        .orElseThrow();
  }

  @Test
  void every_pattern_is_a_valid_message_format_without_printf_placeholders() {
    List<String> findings = new ArrayList<>();
    for (Module m : modules) {
      TranslationChecks.checkSource(m.bundle()).forEach(f -> findings.add(m.name() + " " + f));
    }
    assertEquals(List.of(), findings);
  }

  @Test
  void every_key_the_code_asks_for_exists_in_its_bundle() throws IOException {
    Map<String, Module> byPackage = new HashMap<>();
    modules.forEach(m -> byPackage.put(m.pkg(), m));
    MessageSource common = core().bundle();
    List<String> missing = new ArrayList<>();
    for (Module m : modules) {
      try (Stream<Path> files = Files.walk(m.root().resolve("src/main/java"))) {
        for (Path f : files.filter(p -> p.toString().endsWith(".java")).sorted().toList()) {
          String java = withoutComments(Files.readString(f, StandardCharsets.UTF_8));
          Matcher imported = IMPORTED_MESSAGES.matcher(java);
          Module own = imported.find() ? byPackage.getOrDefault(imported.group(1), m) : m;
          Matcher c = KEY_CALL.matcher(java);
          while (c.find()) {
            String key = c.group(2);
            if (c.group(1).equals("common")) {
              if (common.get("common." + key) == null) {
                missing.add(f.getFileName() + ": common." + key);
              }
            } else if (own.bundle().get(key) == null && !qualified(java, c.start())) {
              missing.add(f.getFileName() + ": " + key);
            }
          }
          Matcher q = QUALIFIED_CALL.matcher(java);
          while (q.find()) {
            Module target = byPackage.get(q.group(1));
            if (target != null && target.bundle().get(q.group(3)) == null) {
              missing.add(f.getFileName() + ": " + q.group(1) + " " + q.group(3));
            }
          }
        }
      }
    }
    assertEquals(List.of(), missing);
  }

  /**
   * A method that takes a key and reads {@code key + ".tip"} too: each text must exist for each key
   * it is called with in its file.
   */
  @Test
  void the_keys_built_in_the_code_exist() throws IOException {
    List<String> missing = new ArrayList<>();
    int checked = 0;
    for (Module m : modules) {
      try (Stream<Path> files = Files.walk(m.root().resolve("src/main/java"))) {
        for (Path f : files.filter(p -> p.toString().endsWith(".java")).sorted().toList()) {
          String java = withoutComments(Files.readString(f, StandardCharsets.UTF_8));
          if (IMPORTED_MESSAGES
              .matcher(java)
              .results()
              .anyMatch(i -> !i.group(1).equals(m.pkg()))) {
            continue;
          }
          Matcher read = KEY_PARAMETER.matcher(java);
          while (read.find()) {
            if (qualified(java, read.start())) {
              continue;
            }
            String prefix = read.group(1) == null ? "" : read.group(1);
            String suffix = read.group(3) == null ? "" : read.group(3);
            for (String key : argumentsOf(java, read.start(), read.group(2))) {
              checked++;
              if (m.bundle().get(prefix + key + suffix) == null) {
                missing.add(f.getFileName() + ": " + prefix + key + suffix);
              }
            }
          }
        }
      }
    }
    assertEquals(List.of(), missing);
    assertTrue(checked > 50, "keys found in the calls: " + checked);
  }

  /** The literals given to {@code parameter} of the method around {@code position}. */
  private static List<String> argumentsOf(String java, int position, String parameter) {
    Matcher method = METHOD.matcher(java).region(0, position);
    String name = null;
    String parameters = null;
    while (method.find()) {
      name = method.group(1);
      parameters = method.group(2);
    }
    List<String> keys = new ArrayList<>();
    if (name == null) {
      return keys;
    }
    List<String> names =
        arguments(parameters + ")", 0).stream()
            .map(p -> p.substring(p.lastIndexOf(' ') + 1))
            .toList();
    int index = names.indexOf(parameter);
    if (index < 0) {
      return keys;
    }
    Matcher call = Pattern.compile("(?<![\\w.])" + name + "\\(").matcher(java);
    while (call.find()) {
      List<String> given = arguments(java, call.end());
      if (given.size() == names.size() && given.get(index).matches("\"[\\w.]+\"")) {
        keys.add(given.get(index).substring(1, given.get(index).length() - 1));
      }
    }
    return keys;
  }

  /** The arguments of a call, from the character after its opening parenthesis. */
  private static List<String> arguments(String java, int start) {
    List<String> out = new ArrayList<>();
    int depth = 0;
    boolean text = false;
    int from = start;
    for (int i = start; i < java.length(); i++) {
      char c = java.charAt(i);
      if (c == '"' && java.charAt(i - 1) != '\\') {
        text = !text;
      } else if (!text && (c == '(' || c == '{' || c == '[')) {
        depth++;
      } else if (!text && (c == ')' || c == '}' || c == ']')) {
        if (depth-- == 0) {
          out.add(java.substring(from, i).strip());
          return out;
        }
      } else if (!text && depth == 0 && c == ',') {
        out.add(java.substring(from, i).strip());
        from = i + 1;
      }
    }
    return out;
  }

  /**
   * A failure is told in the language of the user first, its technical detail after ({@code
   * WinUtil.showError}).
   */
  @Test
  void a_failure_is_not_shown_by_its_message_alone() {
    assertEquals(List.of(), matches(RAW_FAILURE));
  }

  /**
   * The message of an exception may be the answer of a command, always in English: {@code
   * Bundles.english}, or {@code LocalizedIOException} when a dialog shows it too.
   */
  @Test
  void the_message_of_an_exception_is_in_english() {
    assertEquals(List.of(), matches(TRANSLATED_FAILURE));
  }

  @Test
  void an_action_is_not_named_in_the_code() {
    assertEquals(List.of(), matches(NAMED_ACTION));
  }

  private static List<String> matches(Pattern pattern) {
    List<String> findings = new ArrayList<>();
    for (Module m : modules) {
      Matcher f = pattern.matcher(m.mainJava());
      while (f.find()) {
        findings.add(m.name() + ": " + f.group().replaceAll("\\s+", " "));
      }
    }
    return findings;
  }

  @Test
  void a_command_answers_in_english() throws IOException {
    List<String> findings = new ArrayList<>();
    for (Module m : modules) {
      try (Stream<Path> files = Files.walk(m.root().resolve("src/main/java"))) {
        for (Path f :
            files
                .filter(p -> p.toString().matches(".*(?:Commands|Verbs)\\.java"))
                .sorted()
                .toList()) {
          String java = withoutComments(Files.readString(f, StandardCharsets.UTF_8));
          Matcher a = TRANSLATED_ANSWER.matcher(java);
          while (a.find()) {
            findings.add(f.getFileName() + ": " + java.substring(a.start(), a.end() + 30));
          }
        }
      }
    }
    assertEquals(List.of(), findings);
  }

  /** A call written {@code org.weasis.x.Messages.getString} targets another module's bundle. */
  private static boolean qualified(String java, int callStart) {
    return callStart > 0 && java.charAt(callStart - 1) == '.';
  }

  @Test
  void every_key_of_a_bundle_is_used() {
    String allJava = modules.stream().map(Module::allJava).reduce("", String::concat);
    List<String> unused = new ArrayList<>();
    for (Module m : modules) {
      Set<String> prefixes = new HashSet<>();
      Matcher d = DYNAMIC_PREFIX.matcher(m.mainJava());
      while (d.find()) {
        prefixes.add(d.group(1));
      }
      for (String key : m.bundle().entries().keySet()) {
        if (key.startsWith("common.") && m.pkg().equals("org.weasis.core")) {
          continue;
        }
        boolean used =
            m.allJava().contains("\"" + key + "\"")
                || allJava.contains(m.pkg() + ".Messages.getString(\"" + key + "\")")
                || allJava.contains(m.pkg() + ".Messages.format(\"" + key + "\"")
                || prefixes.stream().anyMatch(key::startsWith);
        if (!used) {
          unused.add(m.name() + ": " + key);
        }
      }
    }
    assertEquals(List.of(), unused);
  }

  @Test
  void ambiguous_strings_carry_a_developer_note() {
    List<String> without = new ArrayList<>();
    for (Module m : modules) {
      for (MessageSource.Entry e : m.bundle().entries().values()) {
        boolean ambiguous =
            e.hasArguments() || e.max().isPresent() || ONE_WORD.matcher(e.value()).matches();
        if (!ambiguous) {
          continue;
        }
        List<String> note = e.note();
        if (note.isEmpty()) {
          without.add(m.name() + ": " + e.key() + " (" + e.value() + ")");
        } else if (e.hasArguments() && note.stream().noneMatch(n -> n.contains("{0}"))) {
          without.add(m.name() + ": " + e.key() + " says nothing about {0}");
        }
      }
    }
    assertEquals(List.of(), without);
  }

  /**
   * A label that is the same in every language may carry {@code NON-NLS}: a name, a default value.
   */
  private static final Set<String> NAMES = Set.of("OpenID Connect", "localhost");

  @Test
  void a_visible_label_is_not_marked_as_untranslatable() {
    List<String> findings = new ArrayList<>();
    for (Module m : modules) {
      for (String line : m.mainJava().split("\n")) {
        Matcher h = HARD_CODED.matcher(line);
        if (line.contains("NON-NLS") && h.find() && !NAMES.contains(h.group(1))) {
          findings.add(m.name() + ": " + line.strip());
        }
      }
    }
    assertEquals(List.of(), findings);
  }

  /** A pattern kept in a constant and filled by {@code Bundles.format} where it is used. */
  private static final Set<String> PATTERNS = Set.of("ImageViewerPlugin.2");

  /** {@code getString} on a text with arguments shows the {@code {0}} to the user. */
  @Test
  void a_text_with_arguments_is_read_with_them() {
    List<String> findings = new ArrayList<>();
    for (Module m : modules) {
      Matcher c = GET_STRING.matcher(m.mainJava());
      while (c.find()) {
        MessageSource.Entry e = m.bundle().get(c.group(1));
        if (e != null && e.hasArguments() && !PATTERNS.contains(e.key())) {
          findings.add(m.name() + ": " + e.key() + " is read without its arguments");
        }
      }
    }
    assertEquals(List.of(), findings);
  }

  /**
   * A translated text is filled through {@code Messages.format} or {@code Bundles.format}, never by
   * {@link String#format} or {@link java.text.MessageFormat} directly: a broken translation would
   * throw in the middle of the interface instead of showing its values.
   */
  @Test
  void a_translated_text_is_formatted_with_a_fallback() {
    List<String> findings = new ArrayList<>();
    for (Module m : modules) {
      Matcher f = UNSAFE_FORMAT.matcher(m.mainJava());
      while (f.find()) {
        findings.add(m.name() + ": " + f.group().replaceAll("\\s+", " "));
      }
    }
    assertEquals(List.of(), findings);
  }

  private static final Pattern UNSAFE_FORMAT =
      Pattern.compile(
          "(?:String\\.format|MessageFormat\\.format|new MessageFormat)\\(\\s*(?:[\\w.]*\\.)?"
              + "Messages\\.(?:getString|common)\\("
              + "|Messages\\.(?:getString|common)\\(\"[^\"]*\"\\)\\s*\\.formatted\\(");

  /**
   * The order of the words belongs to the translator: a value inside a text is an argument, and a
   * value after a label goes through {@code Bundles.labeled}. A unit after a label, {@code "
   * (mm)"}, is accepted.
   */
  @Test
  void texts_are_not_joined() {
    List<String> findings = new ArrayList<>();
    for (Module m : modules) {
      Matcher j = JOINED.matcher(m.mainJava());
      while (j.find()) {
        findings.add(m.name() + ": " + j.group().replaceAll("\\s+", " "));
      }
    }
    assertEquals(List.of(), findings);
  }

  @Test
  void the_sources_are_in_american_english() {
    List<String> findings = new ArrayList<>();
    for (Module m : modules) {
      for (MessageSource.Entry e : m.bundle().entries().values()) {
        Matcher b = BRITISH.matcher(e.value());
        if (b.find()) {
          findings.add(m.name() + ": " + e.key() + " " + b.group());
        }
      }
    }
    assertEquals(List.of(), findings);
  }

  /** The note goes to Transifex as the instructions of the text, its limit apart. */
  @Test
  void notes_fit_transifex_and_start_with_their_limit() {
    List<String> findings = new ArrayList<>();
    for (Module m : modules) {
      for (MessageSource.Entry e : m.bundle().entries().values()) {
        String note = String.join("\n", e.note());
        if (note.length() > NOTE_LIMIT) {
          findings.add(m.name() + ": " + e.key() + " has a note over " + NOTE_LIMIT);
        }
        if (e.max().isEmpty() && MAX_ANYWHERE.matcher(note).find()) {
          findings.add(m.name() + ": " + e.key() + " has a max:N that does not start its line");
        }
      }
    }
    assertEquals(List.of(), findings);
  }

  /**
   * A translator knows neither the code nor the screen: the note tells where the text shows and
   * what it does, never the class that reads it ("Button of PrintDialog") nor the component alone
   * ("Tooltip").
   */
  @Test
  void a_note_tells_more_than_a_class_or_a_component() throws IOException {
    Set<String> classes = new HashSet<>();
    for (Module m : modules) {
      try (Stream<Path> files = Files.walk(m.root().resolve("src/main/java"))) {
        files
            .map(f -> CLASS_FILE.matcher(f.getFileName().toString()))
            .filter(Matcher::matches)
            .forEach(f -> classes.add(f.group(1)));
      }
    }
    List<String> findings = new ArrayList<>();
    for (Module m : modules) {
      for (MessageSource.Entry e : m.bundle().entries().values()) {
        String note = String.join(" ", e.note()).replaceFirst("^max:\\d+\\s*", "");
        CLASS_LIKE
            .matcher(note)
            .results()
            .map(r -> r.group())
            .filter(classes::contains)
            .forEach(c -> findings.add(m.name() + ": " + e.key() + " names the class " + c));
        if (ONLY_A_SLOT.matcher(note).matches()) {
          findings.add(m.name() + ": " + e.key() + " says only \"" + note + "\"");
        }
      }
    }
    assertEquals(List.of(), findings);
  }

  /** A term of the interface with the words not to use for it, and where these words are right. */
  record Term(String name, List<String> avoid, List<String> allowed) {
    static Term of(String line) {
      String[] f = line.split("\\s*\\|\\s*", -1);
      return new Term(f[0].strip(), words(f, 2), words(f, 3));
    }

    private static List<String> words(String[] fields, int index) {
      if (fields.length <= index || fields[index].isBlank()) {
        return List.of();
      }
      // a comma inside parentheses belongs to the phrase
      return List.of(fields[index].strip().split("\\s*,\\s*(?![^(]*(?:PR|SEG))"));
    }

    /** The words of {@code text} this term replaces. */
    List<String> wrongWords(String key, String text) {
      if (allowed.contains(key)) {
        return List.of();
      }
      String rest = text;
      for (String phrase : allowed) {
        rest =
            Pattern.compile(Pattern.quote(phrase), Pattern.CASE_INSENSITIVE)
                .matcher(rest)
                .replaceAll(" ");
      }
      String searched = rest;
      return avoid.stream()
          .filter(
              w ->
                  Pattern.compile(
                          "(?<![\\w-])" + Pattern.quote(w) + "s?(?![\\w-])",
                          Pattern.CASE_INSENSITIVE)
                      .matcher(searched)
                      .find())
          .toList();
    }
  }

  private static List<Term> glossary() throws IOException {
    try (InputStream in = I18nSourcesTest.class.getResourceAsStream("interface-glossary.txt")) {
      return new String(in.readAllBytes(), StandardCharsets.UTF_8)
          .lines()
          .filter(l -> !l.isBlank() && !l.startsWith("#"))
          .map(Term::of)
          .toList();
    }
  }

  @Test
  void a_term_replaces_the_words_to_avoid_only() {
    Term map = Term.of("color map | a table | LUT, lookup table | Modality LUT");
    assertEquals(List.of("LUT"), map.wrongWords("a.key", "Volume LUTs"));
    assertEquals(List.of("lookup table"), map.wrongWords("a.key", "Lookup Table Bar"));
    assertEquals(List.of(), map.wrongWords("a.key", "Only with a Modality LUT"));
    assertEquals(List.of(), map.wrongWords("a.key", "Absolute"));
  }

  @Test
  void the_texts_and_the_lessons_use_the_words_of_the_glossary() throws IOException {
    List<Term> terms = glossary();
    assertTrue(terms.size() >= 40, "the terms of the interface");
    assertEquals(
        terms.size(), terms.stream().map(Term::name).distinct().count(), "a term defined twice");
    List<String> findings = new ArrayList<>();
    for (Module m : modules) {
      checkWords(m.name(), m.bundle(), terms, findings);
    }
    Path lessons = core().root().resolve("src/main/resources/guides/messages.properties");
    checkWords("lessons", MessageSource.read(lessons), terms, findings);
    assertEquals(List.of(), findings);
  }

  @Test
  void a_key_is_defined_once() {
    List<String> findings = new ArrayList<>();
    for (Module m : modules) {
      m.bundle().duplicates().forEach(d -> findings.add(m.name() + ": " + d));
    }
    assertEquals(List.of(), findings);
  }

  @Test
  void the_dots_are_one_character() {
    List<String> findings = new ArrayList<>();
    for (Module m : modules) {
      for (MessageSource.Entry e : m.bundle().entries().values()) {
        if (e.value().contains("...")) {
          findings.add(m.name() + ": " + e.key() + " has three dots, use …");
        }
      }
    }
    assertEquals(List.of(), findings);
  }

  private static void checkWords(
      String name, MessageSource source, List<Term> terms, List<String> findings) {
    for (MessageSource.Entry e : source.entries().values()) {
      for (Term term : terms) {
        for (String wrong : term.wrongWords(e.key(), e.value())) {
          findings.add(
              name + ": " + e.key() + " says \"" + wrong + "\", use \"" + term.name() + "\"");
        }
      }
    }
  }

  @Test
  void swing_labels_are_not_hard_coded() {
    List<String> findings = new ArrayList<>();
    for (Module m : modules) {
      for (String line : m.mainJava().split("\n")) {
        String s = line.strip();
        if (s.startsWith("//") || s.startsWith("*") || s.contains("NON-NLS")) {
          continue;
        }
        Matcher h = HARD_CODED.matcher(s);
        if (h.find()) {
          findings.add(m.name() + ": " + s);
        }
      }
    }
    assertEquals(List.of(), findings);
  }

  /**
   * The sources are UTF-8 with real characters: the files, the diffs and the developer notes read
   * as text, and Transifex receives them as such ({@code UNICODEPROPERTIES} resources of {@code
   * weasis}). Since Java 9 a {@code PropertyResourceBundle} reads UTF-8 (JEP 226). An escape stays
   * allowed for a character that cannot be seen: a control, format or space character other than
   * the plain space (a non-breaking space, a zero-width joiner).
   */
  @Test
  void sources_are_utf8_without_unicode_escapes() throws IOException {
    List<String> findings = new ArrayList<>();
    for (Module m : modules) {
      Path file = m.bundle().path();
      try {
        StandardCharsets.UTF_8
            .newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(Files.readAllBytes(file)));
      } catch (CharacterCodingException e) {
        findings.add(m.name() + ": not valid UTF-8");
        continue;
      }
      List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
      for (int i = 0; i < lines.size(); i++) {
        Matcher u = UNICODE_ESCAPE.matcher(lines.get(i));
        while (u.find()) {
          int c = Integer.parseInt(u.group(1), 16);
          if (visible(c)) {
            findings.add(
                m.name()
                    + ":"
                    + (i + 1)
                    + " \\u"
                    + u.group(1)
                    + " is printable, write "
                    + Character.toString(c));
          }
        }
      }
    }
    assertEquals(List.of(), findings);
  }

  private static boolean visible(int c) {
    return switch (Character.getType(c)) {
      case Character.CONTROL,
          Character.FORMAT,
          Character.SURROGATE,
          Character.PRIVATE_USE,
          Character.UNASSIGNED,
          Character.LINE_SEPARATOR,
          Character.PARAGRAPH_SEPARATOR ->
          false;
      case Character.SPACE_SEPARATOR -> c == ' ';
      default -> true;
    };
  }

  @Test
  void the_common_words_are_defined_once() {
    MessageSource common = core().bundle();
    Map<String, String> commonByText = new LinkedHashMap<>();
    common.entries().values().stream()
        .filter(e -> e.key().startsWith("common."))
        .forEach(e -> commonByText.put(e.value(), e.key()));
    assertTrue(commonByText.size() >= 60, "the common section of weasis-core");
    // A module key that repeats a common word is reported: it is either a context the common word
    // does not fit (an overlay, an action label, a measurement name) or a key to move.
    Map<String, List<String>> repeats = new TreeMap<>();
    for (Module m : modules) {
      for (MessageSource.Entry e : m.bundle().entries().values()) {
        String c = commonByText.get(e.value());
        if (c != null && !e.key().startsWith("common.")) {
          repeats.computeIfAbsent(c, k -> new ArrayList<>()).add(m.name() + ":" + e.key());
        }
      }
    }
    repeats.forEach((c, keys) -> System.out.println("common word repeated " + c + " <- " + keys));
    assertTrue(repeats.size() < 80, "too many common words repeated in the modules: " + repeats);
  }
}
