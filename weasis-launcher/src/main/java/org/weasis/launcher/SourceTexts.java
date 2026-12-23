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

import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.MissingResourceException;
import java.util.ResourceBundle;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The English text of a text of the interface, found back through the bundles it was read from. An
 * identifier made from a label (the id of an action, of a menu) is made from this text, so it is
 * the same in every language and a script written in one runs in another.
 *
 * <p>Every bundle of the interface is registered when it is loaded ({@link Translations#getBundle},
 * the bundles of the modules). A text filled with arguments is found by the pattern it comes from,
 * its arguments being looked up in turn. A text that no bundle holds (a name of the data) is
 * returned unchanged, and so is one that two keys translate alike from different English texts:
 * nothing says which one was meant.
 */
public final class SourceTexts {

  private record Loaded(String baseName, ClassLoader loader, ResourceBundle bundle) {}

  private static final List<Loaded> BUNDLES = new CopyOnWriteArrayList<>();

  /** The texts made of several messages, with their English text. */
  private static final Map<String, String> COMPOSED = new ConcurrentHashMap<>();

  /** The text that stands for "two English texts": no answer. */
  private static final String AMBIGUOUS = "\u0000"; // NON-NLS

  /** A message with arguments: the shown pattern as an expression, and the English one. */
  private record Filled( // NOSONAR carrier only, never compared
      Pattern shown, int[] arguments, int literals, String english) {}

  private static Map<String, String> index = Map.of();
  private static List<Filled> patterns = List.of();
  private static int indexed;

  private SourceTexts() {}

  /** Records a bundle the interface reads; the English base is read from the same loader. */
  public static void register(String baseName, ClassLoader loader, ResourceBundle bundle) {
    if (bundle != null) {
      BUNDLES.add(new Loaded(baseName, loader, bundle));
    }
  }

  /**
   * Records the English text of a text that no bundle holds as it is, because it was filled with
   * other texts of the interface (the title of a lesson that names a menu).
   */
  public static void record(String shown, String english) {
    if (shown != null && english != null && !shown.equals(english)) {
      COMPOSED.put(shown, english);
    }
  }

  /** The English text of {@code text}, or {@code text} itself when it cannot be told. */
  public static String of(String text) {
    if (text == null || text.isEmpty() || BUNDLES.isEmpty()) {
      return text;
    }
    String composed = COMPOSED.get(text);
    if (composed != null) {
      return composed;
    }
    Map<String, String> known = index();
    String source = known.get(text);
    if (source == null) {
      // a label is often the text of a key followed by an ellipsis or a colon
      int tail = tailStart(text);
      if (tail > 0) {
        String head = known.get(text.substring(0, tail));
        if (head != null && !AMBIGUOUS.equals(head)) {
          return head + text.substring(tail);
        }
      }
      return filled(text, 0);
    }
    return source == null || AMBIGUOUS.equals(source) ? text : source;
  }

  /**
   * The text of the interface under {@code key} in the language shown, as a sentence names it:
   * without the ellipsis or the colon that ends a label. Null when no bundle loaded so far has the
   * key.
   */
  public static String shown(String key) {
    for (Loaded loaded : BUNDLES) {
      if (loaded.bundle().containsKey(key)) {
        return name(loaded.bundle().getString(key));
      }
    }
    return null;
  }

  /** The English text of a message filled with arguments, or {@code text} itself. */
  private static String filled(String text, int depth) {
    String found = null;
    int literals = 0;
    for (Filled candidate : patterns) {
      if (found != null && candidate.literals() < literals) {
        break; // sorted: the most specific pattern wins
      }
      Matcher matcher = candidate.shown().matcher(text);
      if (!matcher.matches()) {
        continue;
      }
      Object[] values = new Object[MAX_ARGUMENTS];
      for (int i = 0; i < candidate.arguments().length; i++) {
        String value = matcher.group(i + 1);
        String known = index.get(value);
        values[candidate.arguments()[i]] =
            known != null && !AMBIGUOUS.equals(known)
                ? known
                : depth < 2 ? filled(value, depth + 1) : value;
      }
      String english = new MessageFormat(candidate.english(), Locale.ENGLISH).format(values);
      if (found != null && !found.equals(english)) {
        return text; // two messages are shown alike
      }
      found = english;
      literals = candidate.literals();
    }
    if (found != null) {
      return found;
    }
    Matcher detail = DETAIL.matcher(text);
    if (detail.matches()) {
      String head = index.get(detail.group(1));
      if (head != null && !AMBIGUOUS.equals(head)) {
        return head + detail.group(2);
      }
    }
    return text;
  }

  /** The pattern of a message with plain arguments, or null when it has none or too few words. */
  private static Filled pattern(String shown, String english) {
    if (!shown.contains("{") || shown.contains(",number") || shown.contains(",choice")) {
      return null;
    }
    String sample;
    try {
      Object[] marks = new Object[MAX_ARGUMENTS];
      for (int i = 0; i < marks.length; i++) {
        marks[i] = String.valueOf((char) (MARK + i));
      }
      sample = new MessageFormat(shown, Locale.ENGLISH).format(marks);
      new MessageFormat(english, Locale.ENGLISH);
    } catch (IllegalArgumentException e) {
      return null;
    }
    StringBuilder regex = new StringBuilder("(?s)");
    List<Integer> arguments = new ArrayList<>();
    StringBuilder literal = new StringBuilder();
    int letters = 0;
    for (int i = 0; i < sample.length(); i++) {
      char c = sample.charAt(i);
      if (c >= MARK && c < MARK + MAX_ARGUMENTS) {
        regex.append(Pattern.quote(literal.toString())).append(ARGUMENT);
        literal.setLength(0);
        arguments.add(c - MARK);
      } else {
        literal.append(c);
        letters += Character.isLetter(c) ? 1 : 0;
      }
    }
    if (arguments.isEmpty() || letters < 3) {
      return null;
    }
    regex.append(Pattern.quote(literal.toString()));
    return new Filled(
        Pattern.compile(regex.toString()),
        arguments.stream().mapToInt(Integer::intValue).toArray(),
        letters,
        english);
  }

  private static final int MAX_ARGUMENTS = 10;

  /** Stands for the argument 0 in a pattern, the next characters for the others: private use. */
  private static final char MARK = '\uE000';

  /** An argument, without the isolates it stands in when the interface is right to left. */
  private static final String ARGUMENT = "[\u2066-\u2069]*(.+?)[\u2066-\u2069]*"; // NON-NLS

  /** A label followed by a mark or by a detail that is not translated: {@code Color screen (1)}. */
  private static final Pattern DETAIL = Pattern.compile("(.+?)((?: \\*)?(?: \\([^()]*\\))?)");

  /** A label without the ellipsis or the colon that ends it. */
  public static String name(String label) {
    int tail = tailStart(label);
    return (tail > 0 ? label.substring(0, tail) : label).strip();
  }

  /**
   * Where the tail of a label starts: the spaces and the ellipsis or the colon that end it, after
   * at least one character; -1 without such a tail. A scan, not a regular expression, to stay
   * linear on long texts.
   */
  private static int tailStart(String label) {
    int mark;
    if (label.endsWith("...")) { // NON-NLS
      mark = 3;
    } else if (label.endsWith("…") || label.endsWith(":")) { // NON-NLS
      mark = 1;
    } else {
      return -1;
    }
    int start = label.length() - mark;
    if (start < 1) {
      return -1;
    }
    while (start > 1 && " \t\n\u000B\f\r".indexOf(label.charAt(start - 1)) >= 0) { // NON-NLS
      start--;
    }
    return start;
  }

  private static synchronized Map<String, String> index() {
    int size = BUNDLES.size();
    if (size == indexed) {
      return index;
    }
    Map<String, String> built = new HashMap<>();
    List<Filled> filled = new ArrayList<>();
    for (Loaded loaded : BUNDLES.subList(0, size)) {
      ResourceBundle english;
      try {
        english = ResourceBundle.getBundle(loaded.baseName(), Locale.ROOT, loaded.loader());
      } catch (MissingResourceException e) {
        continue;
      }
      for (String key : loaded.bundle().keySet()) {
        if (!english.containsKey(key)) {
          continue;
        }
        String shown = loaded.bundle().getString(key);
        String source = english.getString(key);
        if (!shown.equals(source)) {
          built.merge(shown, source, (a, b) -> a.equals(b) ? a : AMBIGUOUS);
          Filled pattern = pattern(shown, source);
          if (pattern != null) {
            filled.add(pattern);
          }
        }
      }
    }
    filled.sort(Comparator.comparingInt(Filled::literals).reversed());
    patterns = filled;
    index = built;
    indexed = size;
    return built;
  }
}
