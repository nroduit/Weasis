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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a script knows while it runs: the parameters it was given and the body of each step kept
 * under a name. A reference {@code ${name.path[0].key}} reads inside a body — handles such as a
 * view id exist only at run time, so a script names them rather than writing them down. An array is
 * indexed by position, or by the value of one of its fields ({@code [key=length]}), which is how a
 * measurement is picked out of a list. A reference that ends with {@code :n} gives a number with n
 * decimals, for a text shown to a person: {@code ${m.value:1}}.
 */
public final class ScriptValues {

  private static final Pattern REFERENCE = Pattern.compile("\\$\\{([^}]+)}");
  private static final Pattern STEP = Pattern.compile("([A-Za-z_][A-Za-z0-9_]*)|\\[([^]]+)]");

  /** A reference that ends with a number of decimals, outside any index: {@code a.b[k=v]:1}. */
  private static final Pattern ROUNDED = Pattern.compile("^(.*[A-Za-z0-9_\\]])\\s*:([0-6])$");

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

  @SuppressWarnings("unchecked")
  private static Object field(Object value, String name) {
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
