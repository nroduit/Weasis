/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.editor.image.export;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The output formats a plugin adds to the ones the export of an animation always has: a video file,
 * where the computer has an encoder. A format that is not registered is not offered.
 */
public final class FrameSinks {

  private static final List<FrameSinkFactory> EXTRA = new CopyOnWriteArrayList<>();

  private FrameSinks() {}

  /** Adds a format; a format of the same extension is replaced. */
  public static void register(FrameSinkFactory factory) {
    EXTRA.removeIf(f -> f.extension().equalsIgnoreCase(factory.extension()));
    EXTRA.add(factory);
  }

  public static void unregister(String extension) {
    EXTRA.removeIf(f -> f.extension().equalsIgnoreCase(extension));
  }

  /** The formats the plugins added. */
  public static List<FrameSinkFactory> extra() {
    return List.copyOf(EXTRA);
  }

  /** The formats given, followed by the ones the plugins added. */
  public static List<FrameSinkFactory> with(List<FrameSinkFactory> formats) {
    List<FrameSinkFactory> all = new ArrayList<>(formats);
    for (FrameSinkFactory factory : EXTRA) {
      if (all.stream().noneMatch(f -> f.extension().equalsIgnoreCase(factory.extension()))) {
        all.add(factory);
      }
    }
    return List.copyOf(all);
  }

  /** The format a plugin added for this extension, or null. */
  public static FrameSinkFactory forExtension(String extension) {
    String wanted = extension == null ? "" : extension.toLowerCase(Locale.ROOT);
    for (FrameSinkFactory factory : EXTRA) {
      if (factory.extension().equalsIgnoreCase(wanted)) {
        return factory;
      }
    }
    return null;
  }

  /** The extensions of the formats, as a message lists them: {@code .apng, .gif or .mp4}. */
  public static String extensions(List<String> always) {
    List<String> names = new ArrayList<>(always);
    for (FrameSinkFactory factory : EXTRA) {
      String name = "." + factory.extension();
      if (!names.contains(name)) {
        names.add(name);
      }
    }
    if (names.size() < 2) {
      return String.join("", names);
    }
    return String.join(", ", names.subList(0, names.size() - 1)) + " or " + names.getLast();
  }
}
