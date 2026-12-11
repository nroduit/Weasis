/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.pref;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class JLocaleLanguageTest {

  private static final String LANGUAGES = "weasis.languages";
  private static final String PERCENTAGES = "weasis.languages.percentage";

  private final Locale locale = Locale.getDefault();
  private final String languages = System.getProperty(LANGUAGES);
  private final String percentages = System.getProperty(PERCENTAGES);

  @BeforeEach
  void setUp() {
    System.setProperty(LANGUAGES, "ar,de,en,fr,uk");
    System.setProperty(PERCENTAGES, "ar.0,de.11,en.100,fr.10,uk.26");
  }

  @AfterEach
  void tearDown() {
    Locale.setDefault(locale);
    restore(LANGUAGES, languages);
    restore(PERCENTAGES, percentages);
  }

  @Test
  void aLanguageHardlyTranslatedIsNotOffered() {
    Locale.setDefault(Locale.ENGLISH);
    assertEquals(Set.of("de", "en", "uk"), offered());
  }

  @Test
  void theLanguageInUseIsAlwaysOffered() {
    Locale.setDefault(Locale.of("ar"));
    assertEquals(Set.of("ar", "de", "en", "uk"), offered());
  }

  private static Set<String> offered() {
    JLocaleLanguage list = new JLocaleLanguage();
    Set<String> codes = new TreeSet<>();
    for (int i = 0; i < list.getItemCount(); i++) {
      codes.add(list.getItemAt(i).getLocale().getLanguage());
    }
    return codes;
  }

  private static void restore(String key, String value) {
    if (value == null) {
      System.clearProperty(key);
    } else {
      System.setProperty(key, value);
    }
  }
}
