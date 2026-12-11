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

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.MissingResourceException;
import java.util.ResourceBundle;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The English text of a text of the interface, found back through the bundles it was read from. An
 * identifier made from a label (the id of an action, of a menu) is made from this text, so it is
 * the same in every language and a script written in one runs in another.
 *
 * <p>Every bundle of the interface is registered when it is loaded ({@link Translations#getBundle},
 * the bundles of the modules). A text that no bundle holds as it is (a name of the data, a label
 * built with arguments) is returned unchanged, and so is one that two keys translate alike from
 * different English texts: nothing says which one was meant.
 */
public final class SourceTexts {

  private record Loaded(String baseName, ClassLoader loader, ResourceBundle bundle) {}

  private static final List<Loaded> BUNDLES = new CopyOnWriteArrayList<>();

  /** The text that stands for "two English texts": no answer. */
  private static final String AMBIGUOUS = "\u0000"; // NON-NLS

  private static Map<String, String> index = Map.of();
  private static int indexed;

  private SourceTexts() {}

  /** Records a bundle the interface reads; the English base is read from the same loader. */
  public static void register(String baseName, ClassLoader loader, ResourceBundle bundle) {
    if (bundle != null) {
      BUNDLES.add(new Loaded(baseName, loader, bundle));
    }
  }

  /** The English text of {@code text}, or {@code text} itself when it cannot be told. */
  public static String of(String text) {
    if (text == null || text.isEmpty() || BUNDLES.isEmpty()) {
      return text;
    }
    Map<String, String> known = index();
    String source = known.get(text);
    if (source == null) {
      // a label is often the text of a key followed by an ellipsis or a colon
      Matcher tail = TAIL.matcher(text);
      if (tail.matches()) {
        String head = known.get(tail.group(1));
        if (head != null && !AMBIGUOUS.equals(head)) {
          return head + tail.group(2);
        }
      }
    }
    return source == null || AMBIGUOUS.equals(source) ? text : source;
  }

  /**
   * The text of the interface under {@code key} in the language shown, as a sentence names it:
   * without the ellipsis or the colon that ends a label. Null when no bundle loaded so far has the
   * key.
   */
  public static String shown(String key) {
    for (Loaded loaded : BUNDLES) {
      if (loaded.bundle().containsKey(key)) {
        return name(loaded.bundle().getString(key));
      }
    }
    return null;
  }

  /** A label without the ellipsis or the colon that ends it. */
  public static String name(String label) {
    Matcher tail = TAIL.matcher(label);
    return (tail.matches() ? tail.group(1) : label).strip();
  }

  private static final Pattern TAIL = Pattern.compile("(?s)(.+?)(\\s*(?:\\.{3}|…|:))");

  private static synchronized Map<String, String> index() {
    int size = BUNDLES.size();
    if (size == indexed) {
      return index;
    }
    Map<String, String> built = new HashMap<>();
    for (Loaded loaded : BUNDLES.subList(0, size)) {
      ResourceBundle english;
      try {
        english = ResourceBundle.getBundle(loaded.baseName(), Locale.ROOT, loaded.loader());
      } catch (MissingResourceException e) {
        continue;
      }
      for (String key : loaded.bundle().keySet()) {
        if (!english.containsKey(key)) {
          continue;
        }
        String shown = loaded.bundle().getString(key);
        String source = english.getString(key);
        if (!shown.equals(source)) {
          built.merge(shown, source, (a, b) -> a.equals(b) ? a : AMBIGUOUS);
        }
      }
    }
    index = built;
    indexed = size;
    return built;
  }
}
