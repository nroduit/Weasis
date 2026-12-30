/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.hp;

import jakarta.json.JsonObject;
import jakarta.json.JsonObjectBuilder;
import jakarta.json.JsonValue;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.weasis.core.api.hp.HangingProtocolDocuments;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.core.api.util.LayeredDocument;
import org.weasis.core.api.util.LayeredDocument.Entry;
import org.weasis.core.api.util.LayeredEntries.Origin;
import org.weasis.core.api.util.ListDocument;
import org.weasis.dicom.codec.hp.HangingEngine;
import org.weasis.dicom.codec.hp.ProtocolJson;
import org.weasis.dicom.codec.hp.ProtocolNames;
import org.weasis.dicom.codec.hp.WeasisExtensions;

/**
 * The protocols as the preferences page lists and edits them: one row per entry of the layers with
 * its name, layer, enabled flag and automatic flag; changing a flag and duplicating write to the
 * user layer (a built-in or site protocol is never modified, its user copy of the same id takes its
 * place).
 */
public final class ProtocolEntries {

  /**
   * One protocol of the layers.
   *
   * @param automatic whether the protocol hangs by itself the studies it fits best ({@link
   *     WeasisExtensions#automatic}); true for an entry that cannot be read
   */
  public record Row(
      String id, String name, Origin origin, boolean locked, boolean enabled, boolean automatic) {}

  private ProtocolEntries() {}

  private static LayeredDocument document() {
    return HangingProtocolDocuments.protocols();
  }

  public static List<Row> rows() {
    List<Row> rows = new ArrayList<>();
    for (Entry entry : document().entries()) {
      JsonObject json = entry.json();
      String name = null;
      boolean automatic = true;
      try {
        ProtocolJson.Document document = ProtocolJson.fromJson(json);
        name = ProtocolNames.name(entry.id(), document.protocol().getHangingProtocolName());
        automatic = document.weasis().automatic();
      } catch (RuntimeException e) {
        // an invalid entry is listed by its id
      }
      rows.add(
          new Row(
              entry.id(),
              name == null ? entry.id() : name,
              entry.origin(),
              entry.locked(),
              json.getBoolean(HangingEngine.ENABLED, true),
              automatic));
    }
    return rows;
  }

  /**
   * Makes a protocol apply automatically, or wait to be asked for: the user entry gets the flag in
   * its {@code weasis} block, a built-in or site protocol gets a user copy carrying it (the same
   * protocol, under the same id).
   *
   * @return false when the id is unknown or the entry is locked by the site
   */
  public static boolean setAutomatic(String id, boolean automatic) throws IOException {
    Entry entry = document().find(id).orElse(null);
    if (entry == null || entry.locked()) {
      return false;
    }
    JsonObject block = entry.json().get(ProtocolJson.WEASIS) instanceof JsonObject o ? o : null;
    boolean now = block == null || !JsonValue.FALSE.equals(block.get(WeasisExtensions.AUTOMATIC));
    if (now == automatic) {
      return true;
    }
    JsonObjectBuilder weasis =
        block == null ? JsonUtil.createObjectBuilder() : JsonUtil.createObjectBuilder(block);
    if (automatic) {
      weasis.remove(WeasisExtensions.AUTOMATIC);
    } else {
      weasis.add(WeasisExtensions.AUTOMATIC, false);
    }
    document()
        .put(JsonUtil.createObjectBuilder(entry.json()).add(ProtocolJson.WEASIS, weasis).build());
    return true;
  }

  /**
   * Stores a protocol in the user layer in place of the one of that id. A protocol the user turned
   * off stays off: an import of its newer version, a save under its name or a rule applied to it
   * says what the protocol is, not whether it is used here.
   */
  public static void store(JsonObject entry) throws IOException {
    document().put(keepingState(entry, document().find(entry.getString(ListDocument.ID, ""))));
  }

  static JsonObject keepingState(JsonObject entry, Optional<Entry> replaced) {
    boolean off =
        replaced
            .filter(e -> e.origin() == Origin.USER)
            .map(e -> !e.json().getBoolean(HangingEngine.ENABLED, true))
            .orElse(false);
    return off && !entry.containsKey(HangingEngine.ENABLED)
        ? JsonUtil.createObjectBuilder(entry).add(HangingEngine.ENABLED, false).build()
        : entry;
  }

  /**
   * Enables or disables a protocol: the user entry gets the flag, a built-in or site protocol gets
   * a user copy carrying it (the same protocol, under the same id).
   *
   * @return false when the id is unknown or the entry is locked by the site
   */
  public static boolean setEnabled(String id, boolean enabled) throws IOException {
    Entry entry = document().find(id).orElse(null);
    if (entry == null || entry.locked()) {
      return false;
    }
    if (entry.origin() == Origin.USER
        && enabled
        && !entry.json().containsKey(HangingEngine.ENABLED)) {
      return true;
    }
    JsonObject json =
        JsonUtil.createObjectBuilder(entry.json()).add(HangingEngine.ENABLED, enabled).build();
    document().put(json);
    return true;
  }

  /**
   * Copies a protocol of any layer into the user layer under a new id, to edit it there.
   *
   * @return the id of the copy, {@code <id>.copy} or {@code <id>.copy2}… when taken
   */
  public static String duplicate(String id) throws IOException {
    Entry entry =
        document()
            .find(id)
            .orElseThrow(() -> new IllegalArgumentException("Unknown protocol: " + id));
    String copy = id + ".copy"; // NON-NLS
    for (int i = 2; document().find(copy).isPresent(); i++) {
      copy = id + ".copy" + i; // NON-NLS
    }
    document().put(JsonUtil.createObjectBuilder(entry.json()).add(ListDocument.ID, copy).build());
    return copy;
  }

  /** Removes the user entry of a protocol; false when the user layer has none. */
  public static boolean delete(String id) throws IOException {
    return document().remove(id);
  }
}
