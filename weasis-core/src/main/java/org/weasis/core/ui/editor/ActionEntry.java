/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.editor;

import jakarta.json.JsonObject;
import jakarta.json.JsonObjectBuilder;
import java.awt.Component;
import java.util.Arrays;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Collectors;
import org.weasis.core.api.util.JsonUtil;

/**
 * One action of the workspace as the command palette and {@code ui:actions} list it: a menu entry,
 * a toolbar button or a tool panel, under a stable id, with the group it belongs to, its shortcut
 * and action command when it has them, and whether the selected view shows it now.
 *
 * @param id a stable token such as {@code menu/file/open/dicom}, {@code toolbar/viewer/zoom},
 *     {@code tool/measure}
 * @param label the text the user sees
 * @param group the menu, toolbar or kind the action comes from
 * @param shortcut readable key binding, empty when none
 * @param command the action command, empty when none
 * @param relevant whether the selected view shows the action (a hidden one still runs)
 * @param run what the action does, on the event dispatch thread
 * @param anchor the component that stands for the action on screen (its button, the menu of the
 *     menu bar that holds it, its tool panel), or null: where a caption points at it
 */
public record ActionEntry(
    String id,
    String label,
    String group,
    String shortcut,
    String command,
    boolean relevant,
    Runnable run,
    Component anchor) {

  /** An action with nothing on screen to point at. */
  public ActionEntry(
      String id,
      String label,
      String group,
      String shortcut,
      String command,
      boolean relevant,
      Runnable run) {
    this(id, label, group, shortcut, command, relevant, run, null);
  }

  public ActionEntry {
    Objects.requireNonNull(id);
    Objects.requireNonNull(label);
    group = group == null ? "" : group;
    shortcut = shortcut == null ? "" : shortcut;
    command = command == null ? "" : command;
    Objects.requireNonNull(run);
  }

  /** Between the parts of a menu path in a label. */
  static final String SEPARATOR = " › "; // NON-NLS

  /** Between the name of a tool and the panel it belongs to. */
  private static final String DASH = " — "; // NON-NLS

  /**
   * The client property of a menu entry that names its path token itself, for an entry whose label
   * is not a message of a bundle (the title of a lesson, a file name) and yet has a name that does
   * not depend on the language.
   */
  public static final String SLUG_PROPERTY = "weasis.action.slug"; // NON-NLS

  /** The path token of a menu entry: the one it names itself, or the one of its label. */
  public static String slug(javax.swing.JMenuItem item) {
    if (item.getClientProperty(SLUG_PROPERTY) instanceof String named && !named.isBlank()) {
      return named;
    }
    // an entry made from an action whose label changes (a count) is named by the action
    return item.getAction() != null
            && item.getAction().getValue(SLUG_PROPERTY) instanceof String named
            && !named.isBlank()
        ? named
        : slug(item.getText());
  }

  /**
   * A path token from a label: lower case, letters and digits kept, the rest a dash. The token is
   * made from the English text of the label ({@link org.weasis.launcher.SourceTexts}), so an id is
   * the same in every language of the interface.
   */
  public static String slug(String text) {
    String slug = english(text).toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", "-");
    // each run is one dash now: at most one to drop at either end
    int start = slug.startsWith("-") ? 1 : 0;
    int end = slug.length() > start && slug.endsWith("-") ? slug.length() - 1 : slug.length();
    return slug.substring(start, end);
  }

  /** The label in English, each part of a menu path apart: what a command answers. */
  String englishLabel() {
    return Arrays.stream(label.split(SEPARATOR, -1))
        .map(ActionEntry::english)
        .collect(Collectors.joining(SEPARATOR));
  }

  private static String english(String text) {
    return Arrays.stream(text.split(DASH, -1))
        .map(org.weasis.launcher.SourceTexts::of)
        .collect(Collectors.joining(DASH));
  }

  public JsonObject toJson() {
    JsonObjectBuilder json =
        JsonUtil.createObjectBuilder()
            .add("id", id) // NON-NLS
            .add("label", englishLabel()) // NON-NLS
            .add("group", org.weasis.launcher.SourceTexts.of(group)) // NON-NLS
            .add("relevant", relevant); // NON-NLS
    if (!shortcut.isEmpty()) {
      json.add("shortcut", shortcut); // NON-NLS
    }
    if (!command.isEmpty()) {
      json.add("command", command); // NON-NLS
    }
    return json.build();
  }
}
