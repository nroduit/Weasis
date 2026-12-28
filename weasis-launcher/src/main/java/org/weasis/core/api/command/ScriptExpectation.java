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

import java.util.List;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * What a script asserts about what a step returned: {@code @expect <value> <operator> <value>},
 * with a tolerance for a measured number ({@code ~ 61.5 +-0.2}) and a regular expression for text.
 * A failed expectation fails its step, which is what makes a script a test.
 *
 * @param actual the left side, once its references are resolved
 * @param expected the right side
 * @param tolerance the {@code +-} of a {@code ~} comparison
 */
public record ScriptExpectation(String actual, String operator, String expected, double tolerance) {

  /** Operators a script may use, longest first so {@code <=} is not read as {@code <}. */
  private static final List<String> OPERATORS =
      List.of("==", "!=", "<=", ">=", "matches", "~", "<", ">"); // NON-NLS

  private static final String TOLERANCE = "+-"; // NON-NLS

  /** {@code ${list[key=value]} is absent}: whether an answer holds something, not its value. */
  private static final Pattern PRESENCE =
      Pattern.compile("^\\$\\{([^}]+)}\\s+is\\s+(absent|present)$");

  /**
   * An expectation on the presence of a value.
   *
   * @param reference what is looked for, without its braces
   */
  public record Presence(String reference, boolean present) {
    /** Why it does not hold, or {@code null} when it does. */
    public String failure(ScriptValues values) {
      if (!values.names().contains(ScriptValues.nameOf(reference))) {
        // a name nobody gave would make every 'is absent' hold
        return "Nothing named '" + ScriptValues.nameOf(reference) + "'";
      }
      Object value = values.value(reference);
      if (present) {
        return value == null ? "nothing at '" + reference + "'" : null;
      }
      return value == null ? null : "expected nothing at '" + reference + "', got " + value;
    }
  }

  /** The expectation on a presence that {@code text} is, or {@code null}. */
  public static Presence presence(String text) {
    Matcher matcher = PRESENCE.matcher(text.strip());
    return matcher.matches()
        ? new Presence(matcher.group(1).strip(), "present".equals(matcher.group(2))) // NON-NLS
        : null;
  }

  /** Reads the two sides and the operator of an expectation that holds no reference. */
  public static ScriptExpectation parse(String text) {
    return parse(text, UnaryOperator.identity());
  }

  /**
   * Reads an expectation as it is written, then resolves the references of its two sides: a value
   * that contains an operator (a description {@code "T1 <= 5 mm"}) cannot move the comparison.
   *
   * @param resolve replaces the references of a side by their values
   */
  public static ScriptExpectation parse(String text, UnaryOperator<String> resolve) {
    int at = -1;
    String operator = null;
    for (String candidate : OPERATORS) {
      int found = indexOf(text, candidate);
      // the first of the line; at the same place the longest, which the list names first
      if (found >= 0 && (at < 0 || found < at)) {
        at = found;
        operator = candidate;
      }
    }
    if (operator == null) {
      throw new IllegalArgumentException(
          "An expectation compares two values: " + String.join(" ", OPERATORS));
    }
    String left = text.substring(0, at).strip();
    String right = text.substring(at + operator.length()).strip();
    double tolerance = 0;
    int plusMinus = right.indexOf(TOLERANCE);
    if (plusMinus >= 0 && !"matches".equals(operator)) { // NON-NLS
      if (!"~".equals(operator)) {
        throw new IllegalArgumentException("A tolerance (+-) goes with ~, not with " + operator);
      }
      tolerance = number(resolve.apply(right.substring(plusMinus + TOLERANCE.length()).strip()));
      right = right.substring(0, plusMinus).strip();
    }
    return new ScriptExpectation(resolve.apply(left), operator, resolve.apply(right), tolerance);
  }

  /** Why the expectation does not hold, or {@code null} when it does. */
  public String failure() {
    return switch (operator) {
      case "==" -> sameValue() ? null : "expected " + expected + ", got " + actual;
      case "!=" -> sameValue() ? "expected anything but " + expected : null;
      case "matches" -> matches() ? null : actual + " does not match " + expected;
      case "~" -> close() ? null : "expected " + expected + " +-" + tolerance + ", got " + actual;
      default -> compared();
    };
  }

  private boolean sameValue() {
    if (isNumber(actual) && isNumber(expected)) {
      return Double.compare(number(actual), number(expected)) == 0;
    }
    return actual.equals(expected);
  }

  private boolean matches() {
    try {
      return Pattern.compile(expected).matcher(actual).find();
    } catch (PatternSyntaxException e) {
      throw new IllegalArgumentException("Not a regular expression: " + expected);
    }
  }

  private boolean close() {
    return Math.abs(number(actual) - number(expected)) <= Math.abs(tolerance);
  }

  private String compared() {
    double left = number(actual);
    double right = number(expected);
    boolean held =
        switch (operator) {
          case "<" -> left < right;
          case "<=" -> left <= right;
          case ">" -> left > right;
          default -> left >= right;
        };
    return held ? null : actual + " is not " + operator + " " + expected;
  }

  /** Where an operator stands outside the references, whose indexes may hold one, or -1. */
  private static int indexOf(String text, String operator) {
    boolean word = "matches".equals(operator); // NON-NLS
    int from = 0;
    while (true) {
      int at = text.indexOf(operator, from);
      if (at < 0) {
        return -1;
      }
      int end = at + operator.length();
      if (!insideReference(text, at)
          && (!word
              || ((at == 0 || Character.isWhitespace(text.charAt(at - 1)))
                  && (end >= text.length() || Character.isWhitespace(text.charAt(end)))))) {
        return at;
      }
      from = at + 1;
    }
  }

  private static boolean insideReference(String text, int at) {
    int open = text.lastIndexOf("${", at);
    return open >= 0 && text.indexOf('}', open) > at;
  }

  private static boolean isNumber(String text) {
    try {
      Double.parseDouble(text);
      return true;
    } catch (NumberFormatException | NullPointerException e) {
      return false;
    }
  }

  private static double number(String text) {
    try {
      return Double.parseDouble(text);
    } catch (NumberFormatException | NullPointerException e) {
      throw new IllegalArgumentException("Not a number: " + text);
    }
  }
}
