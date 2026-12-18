/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.api.util;

import java.text.MessageFormat;
import java.util.Arrays;
import java.util.IllegalFormatException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.Messages;
import org.weasis.core.util.StringUtil;

/**
 * Helpers for the translated texts. A value is never joined to a translated text: it is an argument
 * of the text, or it follows its label through {@link #labeled(String, Object)}.
 */
public final class Bundles {
  private static final Logger LOGGER = LoggerFactory.getLogger(Bundles.class);

  /** An argument conversion of {@link java.util.Formatter}, with its index, flags and width. */
  private static final Pattern CONVERSION =
      Pattern.compile("%(\\d++\\$)?[-#+0,(<]*+\\d*+(\\.\\d++)?[sSdfxXeEgGcCbBhHno]"); // NON-NLS

  private static final Set<String> REPORTED = ConcurrentHashMap.newKeySet();

  /** The pattern that joins a label and its value, translated: {@code %s : %s} in French. */
  private static final String LABELED_PATTERN =
      usablePattern(Messages.getString("Bundles.labeled"), 2);

  /** The pattern of the label of a field, translated: {@code %s :} in French. */
  private static final String FIELD_PATTERN = usablePattern(Messages.getString("Bundles.field"), 1);

  private Bundles() {}

  /**
   * A translated text with its {@code %s} arguments filled by {@link String#format}. A translation
   * that does not match its arguments (a lone {@code %}, a lost or extra argument, {@code %d} for a
   * text) never breaks the view: the error is logged once per pattern, and the text is shown
   * without its conversions, followed by the arguments.
   */
  public static String format(String pattern, Object... args) {
    try {
      return String.format(pattern, args);
    } catch (IllegalFormatException e) {
      if (REPORTED.add(pattern)) {
        LOGGER.warn("Invalid translated pattern \"{}\": {}", pattern, e.getMessage());
      }
      return fallback(pattern, args);
    }
  }

  /**
   * A translated text with its {@code {0}} arguments filled by {@link MessageFormat}. A translation
   * that cannot be parsed (an unbalanced brace) never breaks the view: the error is logged once per
   * pattern, and the text is shown without its arguments, followed by them.
   */
  public static String message(String pattern, Object... args) {
    try {
      return MessageFormat.format(pattern, args);
    } catch (IllegalArgumentException e) {
      if (REPORTED.add(pattern)) {
        LOGGER.warn("Invalid translated pattern \"{}\": {}", pattern, e.getMessage());
      }
      String text = pattern.replaceAll("\\{\\d+[^}]*}?", "").replace("{", "").replace("}", "");
      return fallback(text, args);
    }
  }

  static String fallback(String pattern, Object... args) {
    String text = CONVERSION.matcher(pattern).replaceAll("").replace("%%", "%").trim();
    String values = Arrays.stream(args).map(String::valueOf).collect(Collectors.joining(", "));
    if (values.isEmpty()) {
      return text;
    }
    return text.isEmpty() ? values : text + " " + values;
  }

  /**
   * A translated label followed by its value: {@code Zoom: 100 %} in English. The separator, the
   * spaces around it and the order belong to the translation of {@code Bundles.labeled}.
   */
  public static String labeled(String label, Object value) {
    return labeled(LABELED_PATTERN, label, value);
  }

  /**
   * The label of a field, before the component that holds its value: {@code Name:} in English. The
   * separator and the space before it belong to the translation of {@code Bundles.field}.
   */
  public static String field(String label) {
    return field(FIELD_PATTERN, label);
  }

  /**
   * What the translation of {@code Bundles.labeled} writes between a label and its value, for a
   * text written in pieces (a label, then later its value): {@code ": "} in English, {@code " : "}
   * in French. A language that puts the value first cannot be written in pieces, so it gets the
   * English separator.
   */
  public static String separator() {
    return separator(LABELED_PATTERN);
  }

  static String separator(String pattern) {
    if (pattern != null) {
      String text = String.format(pattern, "\u0001", "\u0002");
      int label = text.indexOf('\u0001');
      int value = text.indexOf('\u0002');
      if (label == 0 && value > label) {
        return text.substring(1, value);
      }
    }
    return StringUtil.COLON_AND_SPACE;
  }

  static String field(String pattern, String label) {
    return pattern == null ? label + StringUtil.COLON : String.format(pattern, label);
  }

  static String labeled(String pattern, String label, Object value) {
    if (pattern == null) {
      return label + StringUtil.COLON_AND_SPACE + value;
    }
    return String.format(pattern, label, value);
  }

  /**
   * The pattern when it places each of its arguments once, otherwise {@code null}: a translation
   * that loses an argument must not hide the label or the value.
   */
  static String usablePattern(String pattern, int arguments) {
    Object[] marks = new Object[arguments];
    for (int i = 0; i < arguments; i++) {
      marks[i] = String.valueOf((char) (1 + i));
    }
    try {
      String text = String.format(pattern, marks);
      for (Object mark : marks) {
        int at = text.indexOf((String) mark);
        if (at < 0 || at != text.lastIndexOf((String) mark)) {
          return null;
        }
      }
      return pattern;
    } catch (IllegalFormatException e) {
      return null;
    }
  }
}
