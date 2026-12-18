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

import java.util.Arrays;
import java.util.IllegalFormatException;
import java.util.MissingResourceException;
import java.util.ResourceBundle;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class Messages {
  private static final Logger LOGGER = LoggerFactory.getLogger(Messages.class);
  private static final String BUNDLE_NAME = "org.weasis.launcher.messages"; // NON-NLS

  private static final ResourceBundle RESOURCE_BUNDLE = ResourceBundle.getBundle(BUNDLE_NAME);

  private Messages() {}

  public static String getString(String key) {
    try {
      return RESOURCE_BUNDLE.getString(key);
    } catch (MissingResourceException e) {
      return '!' + key + '!';
    }
  }

  /**
   * The string of a key with its {@code %s} arguments filled by {@link String#format}. A
   * translation that does not match its arguments never stops the launch: the error is logged, and
   * the text is shown without its conversions, followed by the arguments.
   */
  public static String format(String key, Object... args) {
    String pattern = getString(key);
    try {
      return String.format(pattern, args);
    } catch (IllegalFormatException e) {
      LOGGER.warn("Invalid translated pattern \"{}\": {}", pattern, e.getMessage());
      String text =
          pattern
              .replaceAll("%(\\d++\\$)?[-#+0,(<]*+\\d*+(\\.\\d++)?[sSdfxXeEgGcCbBhHno]", "")
              .trim();
      String values = Arrays.stream(args).map(String::valueOf).collect(Collectors.joining(", "));
      return text.isEmpty() ? values : text + " " + values;
    }
  }
}
