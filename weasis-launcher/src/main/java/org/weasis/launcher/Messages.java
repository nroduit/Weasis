/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.launcher;

import java.io.PrintStream;
import java.text.MessageFormat;
import java.util.Arrays;
import java.util.Locale;
import java.util.MissingResourceException;
import java.util.ResourceBundle;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * The strings of the launcher. The English {@code messages.properties} is in the launcher jar; the
 * other languages come from the {@code weasis-launcher-i18n} translation package, set by {@link
 * Translations#loadLauncher} before the first string is displayed; the pseudo-locale {@code en-XA}
 * is derived from the English base ({@link PseudoLocale}).
 */
public class Messages {
  static final String BUNDLE_NAME = "org.weasis.launcher.messages"; // NON-NLS

  private static volatile ResourceBundle bundle; // NOSONAR replaced as a whole, only read

  /** The broken patterns already reported, so that a view repainted often logs them once. */
  private static final Set<String> REPORTED = ConcurrentHashMap.newKeySet();

  private Messages() {}

  /** Replaces the bundle, e.g. by the one of the translation package for the default locale. */
  static void setBundle(ResourceBundle resourceBundle) {
    bundle = resourceBundle;
  }

  private static ResourceBundle getBundle() {
    ResourceBundle b = bundle;
    if (b == null) {
      // Only the English base is in the launcher jar
      b = ResourceBundle.getBundle(BUNDLE_NAME, Locale.ROOT);
      if (PseudoLocale.isPseudo(Locale.getDefault())) {
        b = PseudoLocale.wrap(b, Locale.getDefault());
      }
      bundle = b;
    }
    return b;
  }

  public static String getString(String key) {
    try {
      return getBundle().getString(key);
    } catch (MissingResourceException e) {
      return '!' + key + '!';
    }
  }

  /**
   * The string of a key with its {@code {0}} arguments filled by {@link MessageFormat} in the
   * default locale, isolated when the interface is right to left ({@link UiOrientation#format}). A
   * pattern that cannot be parsed gives {@link #fallback(String, Object...)}.
   */
  public static String format(String key, Object... args) {
    String pattern = getString(key);
    try {
      return UiOrientation.format(new MessageFormat(pattern, Locale.getDefault()), args);
    } catch (IllegalArgumentException e) {
      if (REPORTED.add(pattern)) {
        PrintStream err = System.err; // NOSONAR may be read before the logger is set
        err.println("Invalid translated pattern: " + pattern); // NON-NLS
      }
      return fallback(pattern, args);
    }
  }

  /**
   * What a translated pattern that cannot be filled shows: its text without the arguments,
   * followed by the arguments, so that a translation error never breaks the view nor hides a value:
   * {@code Supprimer CT} for the broken pattern {@code "Supprimer {0"} and the argument {@code CT}.
   */
  public static String fallback(String pattern, Object... args) {
    String text = pattern.replaceAll("\\{\\d+[^}]*}?", "").replace("{", "").replace("}", "").trim();
    String values =
        Arrays.stream(args).map(UiOrientation::isolate).collect(Collectors.joining(", "));
    if (values.isEmpty()) {
      return text;
    }
    return text.isEmpty() ? values : text + " " + values;
  }
}
