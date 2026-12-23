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

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads a script: one command per line, {@code #} comments, blank lines ignored, a trailing
 * backslash continuing a line, {@code $name = <command>} keeping the body of a step under a name,
 * {@code @expect} lines, {@code @wait} lines and {@code @fails} commands, {@code @section} titles
 * and {@code @hint} texts. No loop, no condition: a script is a list of commands, of the values
 * they are expected to return, of the refusals it expects and of the events it waits for.
 */
public final class ScriptParser {

  /** Prefix of an expectation line. */
  public static final String EXPECT = "@expect"; // NON-NLS

  /**
   * Prefix of a line that waits for an event: {@code @wait <event-glob> [--timeout s] [--where
   * k=v]}.
   */
  public static final String WAIT = "@wait"; // NON-NLS

  /**
   * Prefix of a command that must be refused: {@code $bad = @fails view2d:hang --grid 2x2 --cell
   * 9=…}; the step passes when the command fails, and its error object is what the variable holds
   * ({@code ${bad.code}}), so a script can pin a refusal the way it pins an answer.
   */
  public static final String FAILS = "@fails"; // NON-NLS

  /**
   * Prefix of the title of a section: {@code @section "The lung window"}. The lines below belong to
   * it until the next one; a guided run counts the sections and can play one again.
   */
  public static final String SECTION = "@section"; // NON-NLS

  /**
   * Prefix of the text a guided run shows when the {@code @expect} above it fails, or when the
   * {@code @wait} above it runs out of time: {@code @hint "Measure from edge to edge."}; any other
   * run ignores it.
   */
  public static final String HINT = "@hint"; // NON-NLS

  /**
   * Opens the demonstration of a section: {@code @show}, or {@code @show 2} to offer it from the
   * second failed check only. The lines below it, to the next section or to {@code @end}, show the
   * right way; a guided run plays them when the person asks for it after a failed check and then
   * plays the section again, any other run skips them.
   */
  public static final String SHOW = "@show"; // NON-NLS

  /**
   * Closes the last section: {@code @end}. The lines below it put things back (a rollback, a clear)
   * and are played like the lines above the first section, whatever sections the run is limited to;
   * a guided run does not play them again with the section.
   */
  public static final String END = "@end"; // NON-NLS

  private static final Pattern ASSIGNMENT =
      Pattern.compile("\\$([A-Za-z_][A-Za-z0-9_]*+)\\s*+=\\s*+(.+)");

  private ScriptParser() {}

  /** The steps of {@code text}, in order, with the line each one comes from. */
  public static List<ScriptStep> parse(String text) {
    List<ScriptStep> steps = new ArrayList<>();
    String[] lines = text.split("\\R", -1);
    StringBuilder joined = new StringBuilder();
    int start = 0;
    for (int i = 0; i < lines.length; i++) {
      String line = lines[i].strip();
      if (joined.isEmpty() && (line.isEmpty() || line.startsWith("#"))) {
        continue;
      }
      if (joined.isEmpty()) {
        start = i + 1;
      }
      if (line.endsWith("\\")) {
        joined.append(line, 0, line.length() - 1).append(' ');
        continue;
      }
      joined.append(line);
      steps.add(step(start, joined.toString().strip()));
      joined.setLength(0);
    }
    if (!joined.isEmpty()) {
      steps.add(step(start, joined.toString().strip()));
    }
    return steps;
  }

  private static ScriptStep step(int line, String text) {
    if (text.startsWith(EXPECT)) {
      return new ScriptStep(
          line, ScriptStep.Kind.EXPECT, null, text.substring(EXPECT.length()).strip());
    }
    if (text.startsWith(SECTION)) {
      return new ScriptStep(
          line, ScriptStep.Kind.SECTION, null, unquoted(text.substring(SECTION.length())));
    }
    if (text.equals(END) || text.startsWith(END + " ")) {
      return new ScriptStep(line, ScriptStep.Kind.END, null, text.substring(END.length()).strip());
    }
    if (text.equals(SHOW) || text.startsWith(SHOW + " ")) {
      return new ScriptStep(
          line, ScriptStep.Kind.SHOW, null, text.substring(SHOW.length()).strip());
    }
    if (text.startsWith(HINT)) {
      return new ScriptStep(
          line, ScriptStep.Kind.HINT, null, unquoted(text.substring(HINT.length())));
    }
    String variable = null;
    Matcher assignment = ASSIGNMENT.matcher(text);
    if (assignment.matches()) {
      variable = assignment.group(1);
      text = assignment.group(2).strip();
    }
    if (text.startsWith(WAIT)) {
      return new ScriptStep(
          line, ScriptStep.Kind.WAIT, variable, text.substring(WAIT.length()).strip());
    }
    if (text.startsWith(FAILS)) {
      return new ScriptStep(
          line, ScriptStep.Kind.FAILS, variable, text.substring(FAILS.length()).strip());
    }
    return new ScriptStep(line, ScriptStep.Kind.COMMAND, variable, text);
  }

  /** A title or a hint as written, without the quotes around it. */
  private static String unquoted(String text) {
    String value = text.strip();
    if (value.length() >= 2
        && (value.charAt(0) == '"' || value.charAt(0) == '\'')
        && value.charAt(value.length() - 1) == value.charAt(0)) {
      value = value.substring(1, value.length() - 1);
    }
    return value.strip();
  }
}
