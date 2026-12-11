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
import java.util.Locale;
import java.util.MissingResourceException;
import java.util.ResourceBundle;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.util.StringUtil;
import org.weasis.launcher.PseudoLocale;
import org.weasis.launcher.UiOrientation;

/**
 * What the {@code Messages} class of every module delegates to: the bundle of the module for the
 * default locale, the lookup with the {@code !key!} fallback, the {@link MessageFormat} filling of
 * a string with arguments, and the common section of weasis-core.
 *
 * <p>A translation reaches a plugin through its class loader: the translation packages are
 * published on the shared library loader, so {@link ResourceBundle#getBundle} finds {@code
 * messages_<lang>.properties} by parent delegation. The pseudo-locales {@code en-XA} and {@code
 * ar-XB} are derived from the English base.
 */
public final class Bundles {
  private static final Logger LOGGER = LoggerFactory.getLogger(Bundles.class);

  /** The broken patterns already logged, so that a view repainted often reports them once. */
  private static final Set<String> REPORTED = ConcurrentHashMap.newKeySet();

  /** The prefix of the keys of the common section in the weasis-core bundle. */
  public static final String COMMON_PREFIX = "common."; // NON-NLS

  private Bundles() {}

  /**
   * The bundle of a module for the default locale.
   *
   * @param baseName the base name of the bundle, e.g. {@code org.weasis.dicom.viewer2d.messages}
   * @param owner a class of the module, whose class loader sees the English base and the packages
   */
  public static ResourceBundle of(String baseName, Class<?> owner) {
    ResourceBundle bundle = load(baseName, owner);
    org.weasis.launcher.SourceTexts.register(baseName, owner.getClassLoader(), bundle);
    return bundle;
  }

  private static ResourceBundle load(String baseName, Class<?> owner) {
    Locale locale = Locale.getDefault();
    ClassLoader loader = owner.getClassLoader();
    if (PseudoLocale.isPseudo(locale)) {
      return PseudoLocale.wrap(ResourceBundle.getBundle(baseName, Locale.ROOT, loader), locale);
    }
    return ResourceBundle.getBundle(baseName, locale, loader);
  }

  /** The string of a key, or {@code !key!} when the bundle has no such key. */
  public static String get(ResourceBundle bundle, String key) {
    try {
      return bundle.getString(key);
    } catch (MissingResourceException e) {
      return '!' + key + '!';
    }
  }

  /**
   * The string of a key with its {@code {0}} arguments filled by {@link MessageFormat} in the
   * default locale; when the interface is right to left, each argument is wrapped in Unicode
   * isolates so that a value of the other direction keeps its order ({@link UiOrientation#format}).
   * A pattern that cannot be parsed (an unbalanced brace, a lone apostrophe) never breaks the view:
   * it is logged once, and shown without its arguments, followed by them ({@link
   * org.weasis.launcher.Messages#fallback}).
   */
  public static String format(ResourceBundle bundle, String key, Object... args) {
    return format(get(bundle, key), args);
  }

  /** {@link #format(ResourceBundle, String, Object...)} on a pattern already resolved. */
  public static String format(String pattern, Object... args) {
    try {
      return UiOrientation.format(new MessageFormat(pattern, Locale.getDefault()), args);
    } catch (IllegalArgumentException e) {
      if (REPORTED.add(pattern)) {
        LOGGER.warn("Invalid message pattern \"{}\": {}", pattern, e.getMessage());
      }
      return org.weasis.launcher.Messages.fallback(pattern, args);
    }
  }

  /**
   * A translated label followed by its value: {@code Zoom: 100 %} in English. The separator, the
   * spaces around it and the order belong to the translation of {@code Bundles.labeled} ({@code {0}
   * : {1}} in French, a full-width colon in Chinese). The value is isolated when the interface is
   * right to left ({@link UiOrientation#isolate}).
   */
  public static String labeled(String label, Object value) {
    return labeled(LabeledPattern.FORMAT, label, value);
  }

  /**
   * The label of a field, before the component that holds its value: {@code Name:} in English. The
   * separator and the space before it belong to the translation of {@code Bundles.field} ({@code
   * {0} :} in French).
   */
  public static String field(String label) {
    return field(LabeledPattern.FIELD, label);
  }

  /**
   * What the translation of {@code Bundles.labeled} writes between a label and its value, for a
   * text written in pieces (a label, then later its value): {@code ": "} in English, {@code " : "}
   * in French. A language that puts the value first cannot be written in pieces, so it gets the
   * English separator.
   */
  public static String separator() {
    return separator(LabeledPattern.FORMAT);
  }

  static String separator(MessageFormat pattern) {
    if (pattern != null) {
      String text = pattern.format(new Object[] {"\u0001", "\u0002"});
      int label = text.indexOf('\u0001');
      int value = text.indexOf('\u0002');
      if (label == 0 && value > label) {
        return text.substring(1, value);
      }
    }
    return StringUtil.COLON_AND_SPACE;
  }

  static String field(MessageFormat pattern, String label) {
    return pattern == null ? label + StringUtil.COLON : pattern.format(new Object[] {label});
  }

  static String labeled(MessageFormat pattern, String label, Object value) {
    Object shown = UiOrientation.isolate(value);
    if (pattern == null) {
      return label + StringUtil.COLON_AND_SPACE + shown;
    }
    return pattern.format(new Object[] {label, shown});
  }

  /**
   * The pattern when it places each of its arguments once, otherwise {@code null}: a translation
   * that loses an argument must not hide the label or the value.
   */
  static MessageFormat usablePattern(String pattern, int arguments) {
    Object[] marks = new Object[arguments];
    for (int i = 0; i < arguments; i++) {
      marks[i] = String.valueOf((char) (1 + i));
    }
    try {
      MessageFormat format = new MessageFormat(pattern, Locale.getDefault());
      String text = format.format(marks);
      for (Object mark : marks) {
        int at = text.indexOf((String) mark);
        if (at < 0 || at != text.lastIndexOf((String) mark)) {
          return null;
        }
      }
      return format;
    } catch (IllegalArgumentException e) {
      LOGGER.warn("Invalid label pattern \"{}\": {}", pattern, e.getMessage());
      return null;
    }
  }

  private static final class LabeledPattern {
    static final MessageFormat FORMAT =
        usablePattern(org.weasis.core.Messages.getString("Bundles.labeled"), 2);
    static final MessageFormat FIELD =
        usablePattern(org.weasis.core.Messages.getString("Bundles.field"), 1);

    private LabeledPattern() {}
  }

  /**
   * The English text of a key, whatever the language of the interface: for a text that a dialog
   * shows translated and that a command, always in English, answers too.
   *
   * @param messages the {@code Messages} class of the module
   */
  public static String english(Class<?> messages, String key, Object... args) {
    String baseName = messages.getPackageName() + ".messages"; // NON-NLS
    String pattern =
        get(ResourceBundle.getBundle(baseName, Locale.ROOT, messages.getClassLoader()), key);
    return args.length == 0 ? pattern : new MessageFormat(pattern, Locale.ENGLISH).format(args);
  }

  /**
   * A string of the common section of weasis-core: the words every module shares (Cancel, Close,
   * Delete, Series...), translated once. The key is given without the {@value #COMMON_PREFIX}
   * prefix.
   */
  public static String common(String key) {
    return org.weasis.core.Messages.getString(COMMON_PREFIX + key);
  }
}
