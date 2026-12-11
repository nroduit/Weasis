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

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.util.Locale;
import java.util.ResourceBundle;
import org.junit.jupiter.api.Test;

class SourceTextsTest {

  @Test
  void aShownTextGivesBackItsEnglishText() {
    ClassLoader loader = SourceTextsTest.class.getClassLoader();
    ResourceBundle english = ResourceBundle.getBundle(Messages.BUNDLE_NAME, Locale.ROOT, loader);
    ResourceBundle shown = PseudoLocale.wrap(english);
    SourceTexts.register(Messages.BUNDLE_NAME, loader, shown);
    String key =
        english.keySet().stream()
            .sorted()
            .filter(k -> english.getString(k).matches("[A-Za-z ]{6,}"))
            .findFirst()
            .orElseThrow();
    String text = shown.getString(key);
    assertAll(
        () -> assertNotEquals(english.getString(key), text),
        () -> assertEquals(english.getString(key), SourceTexts.of(text)),
        () -> assertEquals("CT thorax 2026", SourceTexts.of("CT thorax 2026"), "not a text of it"),
        () -> assertEquals(english.getString(key) + "...", SourceTexts.of(text + "...")),
        () -> assertEquals("", SourceTexts.of("")));

    // a text filled with a name of the data, and with another text of the interface
    String first = Messages.format("WeasisLauncher.first", "Weasis");
    String pattern = shown.getString("WeasisLauncher.first");
    assertAll(
        () -> assertEquals(first, SourceTexts.of(pattern.replace("{0}", "Weasis"))),
        () ->
            assertEquals(
                "First time launch of " + english.getString(key),
                SourceTexts.of(pattern.replace("{0}", text))),
        () ->
            assertEquals(english.getString(key) + " * (:0.0)", SourceTexts.of(text + " * (:0.0)")));

    SourceTexts.record("[Öpéñ]: [Fïlé]", "Open: File");
    assertEquals("Open: File", SourceTexts.of("[Öpéñ]: [Fïlé]"));
  }
}
