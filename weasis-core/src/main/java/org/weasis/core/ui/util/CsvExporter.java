/*
 * Copyright (c) 2024 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.util;

import java.awt.Toolkit;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.StringSelection;
import java.util.regex.Pattern;
import org.weasis.core.util.StringUtil;

public class CsvExporter {
  public static final char separator = ',';
  public static final char quote = '"';

  /** First characters that make a spreadsheet run a text cell as a formula. */
  private static final String FORMULA_START = "=+-@\t";

  private static final Pattern LINE_BREAK = Pattern.compile("\\R");

  private final StringBuilder sb;

  public CsvExporter() {
    this.sb = new StringBuilder();
  }

  public void addQuotedNameAndSeparator(String name) {
    addQuotedName(name);
    addSeparator();
  }

  public void addQuotedName(String name) {
    if (StringUtil.hasText(name)) {
      sb.append(quoted(name));
    }
  }

  /**
   * Returns the text as one quoted CSV field: made safe by {@link #safeText(String)}, with every
   * quote inside written twice (RFC 4180).
   */
  public static String quoted(String text) {
    return quote + safeText(text).replace("\"", "\"\"") + quote;
  }

  /**
   * Returns the text as one CSV field, made safe by {@link #safeText(String)} and quoted only when
   * it holds the separator or a quote. For text only: a negative number would get the formula
   * guard.
   *
   * @param text the text, null writes an empty field
   */
  public static String field(String text) {
    if (text == null) {
      return "";
    }
    String safe = safeText(text);
    return safe.indexOf(separator) >= 0 || safe.indexOf(quote) >= 0
        ? quote + safe.replace("\"", "\"\"") + quote
        : safe;
  }

  /**
   * Returns text that stays in its own cell. Line breaks become spaces, as many readers split rows
   * on them even inside quotes. A text that a spreadsheet would run as a formula (starting with =,
   * +, -, @ or a tab) gets a leading apostrophe: labels come from the files and are not trusted.
   */
  public static String safeText(String text) {
    String safe = LINE_BREAK.matcher(text).replaceAll(" ");
    if (!safe.isEmpty() && FORMULA_START.indexOf(safe.charAt(0)) >= 0) {
      return "'" + safe;
    }
    return safe;
  }

  public void adName(String name) {
    if (StringUtil.hasText(name)) {
      sb.append(name);
    }
  }

  public StringBuilder getBuilder() {
    return sb;
  }

  public void addSeparator() {
    sb.append(separator);
  }

  public void addEndOfLine() {
    sb.append(System.lineSeparator());
  }

  public void copyToClipboard() {
    StringSelection stringSelection = new StringSelection(sb.toString());
    Clipboard clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();
    clipboard.setContents(stringSelection, null);
  }
}
