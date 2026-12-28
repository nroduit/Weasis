/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.api.command;

import com.formdev.flatlaf.json.Json;
import com.formdev.flatlaf.json.ParseException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.weasis.launcher.SourceTexts;
import org.weasis.launcher.UiOrientation;

/**
 * What a script knows while it runs: the parameters it was given and the body of each step kept
 * under a name. A reference {@code ${name.path[0].key}} reads inside a body — handles such as a
 * view id exist only at run time, so a script names them rather than writing them down. An array is
 * indexed by position, or by the value of one of its fields ({@code [key=length]}), which is how a
 * measurement is picked out of a list; {@code list.count} is the number of its elements. A
 * reference that ends with {@code :n} gives a number with n decimals, for a text shown to a person:
 * {@code ${m.value:1}}.
 *
 * <p>A reference that starts with {@value #LABEL} gives a label of the interface in the language
 * shown, by the key of its message: {@code ${ui:common.file > WeasisWin.open_files}} is the path of
 * a menu entry. A caption then says the very words the person sees on the screen.
 */
public final class ScriptValues {

  private static final Pattern REFERENCE = Pattern.compile("\\$\\{([^}]+)}");
  private static final Pattern STEP = Pattern.compile("([A-Za-z_][A-Za-z0-9_]*)|\\[([^]]+)]");

  /** A reference that ends with a number of decimals, outside any index: {@code a.b[k=v]:1}. */
  private static final Pattern ROUNDED = Pattern.compile("^(.*[A-Za-z0-9_\\]])\\s*:([0-6])$");

  /** The field of an array that gives the number of its elements. */
  private static final String COUNT = "count"; // NON-NLS

  /** What a reference to labels of the interface starts with. */
  public static final String LABEL = "ui:"; // NON-NLS

  private final Map<String, Object> parameters = new LinkedHashMap<>();
  private final Map<String, Object> bodies = new LinkedHashMap<>();

  public void setParameter(String name, String value) {
    parameters.put(name, value);
  }

  /** Keeps the body of a step under {@code name}; a body that is not JSON is kept as text. */
  public void setBody(String name, String body) {
    bodies.put(name, parse(body));
  }

  /** The value a reference points at, or {@code null} when nothing does. */
  public Object value(String reference) {
    Matcher matcher = STEP.matcher(reference);
    Object current = null;
    boolean first = true;
    while (matcher.find()) {
      String name = matcher.group(1);
      String index = matcher.group(2);
      if (first) {
        if (name == null) {
          return null;
        }
        current = bodies.containsKey(name) ? bodies.get(name) : parameters.get(name);
        first = false;
        continue;
      }
      current = name != null ? field(current, name) : element(current, index);
    }
    return first ? null : current;
  }

  /** {@code text} with every reference replaced by what it points at. */
  public String substitute(String text) {
    Matcher matcher = REFERENCE.matcher(text);
    StringBuilder out = new StringBuilder();
    while (matcher.find()) {
      String reference = matcher.group(1).strip();
      if (reference.startsWith(LABEL)) {
        String label = label(reference);
        if (label == null) {
          throw new IllegalArgumentException("No text of the interface at '" + reference + "'");
        }
        matcher.appendReplacement(out, Matcher.quoteReplacement(label));
        continue;
      }
      Matcher rounded = ROUNDED.matcher(reference);
      int decimals = -1;
      if (rounded.matches()) {
        reference = rounded.group(1).strip();
        decimals = Integer.parseInt(rounded.group(2));
      }
      Object value = value(reference);
      if (value == null) {
        throw new IllegalArgumentException("Nothing named '" + reference + "'");
      }
      matcher.appendReplacement(out, Matcher.quoteReplacement(rounded(value, decimals)));
    }
    matcher.appendTail(out);
    return out.toString();
  }

  /**
   * {@code text} with its references to labels of the interface replaced, for a text read outside a
   * run (the title of a script, of a section). The other references, and a label that is not known,
   * are left as they are written.
   */
  public static String withLabels(String text) {
    return withLabels(text, false);
  }

  /** {@link #withLabels(String)} with the labels in English, for the answer of a command. */
  public static String withEnglishLabels(String text) {
    return withLabels(text, true);
  }

  private static String withLabels(String text, boolean english) {
    return REFERENCE
        .matcher(text)
        .replaceAll(
            match -> {
              String reference = match.group(1).strip();
              String label = reference.startsWith(LABEL) ? label(reference, english) : null;
              return Matcher.quoteReplacement(label == null ? match.group() : label);
            });
  }

  /** The references of {@code text} to a label that no loaded message of the interface has. */
  static List<String> unknownLabels(String text) {
    return REFERENCE
        .matcher(text)
        .results()
        .map(match -> match.group(1).strip())
        .filter(reference -> reference.startsWith(LABEL) && label(reference) == null)
        .toList();
  }

  /** The keys a reference to labels names, in the order of the path. */
  public static List<String> labelKeys(String reference) {
    return Arrays.stream(reference.substring(LABEL.length()).split(">", -1))
        .map(String::strip)
        .toList();
  }

  /**
   * The labels of a reference, joined as a menu path, or null when one is not known. A quote or a
   * backslash is taken out, so that a label cannot end the argument it stands in.
   */
  private static String label(String reference) {
    return label(reference, false);
  }

  private static String label(String reference, boolean english) {
    List<String> labels = new ArrayList<>();
    for (String key : labelKeys(reference)) {
      String shown = SourceTexts.shown(key);
      if (shown == null) {
        return null;
      }
      String label = english ? SourceTexts.of(shown) : shown;
      labels.add(label.replace('"', '\u201d').replace("\\", ""));
    }
    String path = String.join(" > ", labels);
    // in a right-to-left sentence a label that is not translated keeps its own order
    return !english && UiOrientation.isRightToLeft()
        ? UiOrientation.FSI + path + UiOrientation.PDI
        : path;
  }

  /**
   * A number with the decimals a reference asks for, {@code ${m.value:1}}: what a caption shows a
   * person, where the full precision of a measurement is noise. Anything else is left as it is.
   */
  private static String rounded(Object value, int decimals) {
    String text = asText(value);
    if (decimals < 0) {
      return text;
    }
    try {
      return new java.math.BigDecimal(text)
          .setScale(decimals, java.math.RoundingMode.HALF_UP)
          .toPlainString();
    } catch (NumberFormatException e) {
      return text;
    }
  }

  /** The text of a value: a whole number keeps no decimal point, so it reads back as an index. */
  public static String asText(Object value) {
    if (value instanceof Double number && number == Math.floor(number) && !number.isInfinite()) {
      return String.valueOf(number.longValue());
    }
    return String.valueOf(value);
  }

  /** The name a reference starts with, the one a step or a parameter gave. */
  static String nameOf(String reference) {
    Matcher matcher = STEP.matcher(reference);
    return matcher.find() && matcher.group(1) != null ? matcher.group(1) : reference;
  }

  @SuppressWarnings("unchecked")
  private static Object field(Object value, String name) {
    if (value instanceof List<?> list && COUNT.equals(name)) {
      return (long) list.size();
    }
    return value instanceof Map<?, ?> map ? ((Map<String, Object>) map).get(name) : null;
  }

  private static Object element(Object value, String index) {
    if (!(value instanceof List<?> list)) {
      return null;
    }
    int equals = index.indexOf('=');
    if (equals < 0) {
      try {
        int position = Integer.parseInt(index.strip());
        return position >= 0 && position < list.size() ? list.get(position) : null;
      } catch (NumberFormatException e) {
        return null;
      }
    }
    String field = index.substring(0, equals).strip();
    String expected = index.substring(equals + 1).strip();
    return list.stream()
        .filter(item -> expected.equals(asText(field(item, field))))
        .findFirst()
        .orElse(null);
  }

  /** The body as a structure, or as text when it is not JSON. */
  private static Object parse(String body) {
    String text = body == null ? "" : body.strip();
    if (!text.startsWith("{") && !text.startsWith("[")) {
      return text;
    }
    try (StringReader reader = new StringReader(text)) {
      return Json.parse(reader);
    } catch (ParseException | java.io.IOException e) {
      return text;
    }
  }

  /** What the script knows now, to come back to when a section is played again. */
  public ScriptValues snapshot() {
    ScriptValues copy = new ScriptValues();
    copy.parameters.putAll(parameters);
    copy.bodies.putAll(bodies);
    return copy;
  }

  /** Puts back what {@link #snapshot()} kept: the values bound since then are forgotten. */
  public void restore(ScriptValues snapshot) {
    parameters.clear();
    parameters.putAll(snapshot.parameters);
    bodies.clear();
    bodies.putAll(snapshot.bodies);
  }

  /** The names a script knows, for an error that says what it could have meant. */
  public List<String> names() {
    List<String> names = new ArrayList<>(bodies.keySet());
    names.addAll(parameters.keySet());
    return names;
  }
}
