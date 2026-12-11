/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.wave;

import jakarta.json.JsonArrayBuilder;
import jakarta.json.JsonObject;
import jakarta.json.JsonObjectBuilder;
import jakarta.json.JsonReader;
import jakarta.json.JsonValue;
import jakarta.json.JsonWriter;
import jakarta.json.stream.JsonGenerator;
import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.util.JsonUtil;

/**
 * The montages of the user, kept as JSON in the data folder of the plugin (montages.json): {@code
 * {"montages": [{"name": ..., "rows": [{"label", "active", "reference", "type", "color"}]}]}}.
 */
public final class MontageStore {
  private static final Logger LOGGER = LoggerFactory.getLogger(MontageStore.class);

  public static final String FILE_NAME = "montages.json"; // NON-NLS

  private MontageStore() {}

  public static String toJson(List<Montage> montages) {
    JsonArrayBuilder array = JsonUtil.createArrayBuilder();
    for (Montage montage : montages) {
      JsonArrayBuilder rows = JsonUtil.createArrayBuilder();
      for (Montage.Row row : montage.rows()) {
        JsonObjectBuilder object = JsonUtil.createObjectBuilder();
        add(object, "label", row.label()); // NON-NLS
        add(object, "active", row.active()); // NON-NLS
        add(object, "reference", row.reference()); // NON-NLS
        add(object, "type", row.type() == null ? null : row.type().name()); // NON-NLS
        add(object, "color", row.color()); // NON-NLS
        rows.add(object);
      }
      array.add(
          JsonUtil.createObjectBuilder().add("name", montage.name()).add("rows", rows)); // NON-NLS
    }
    StringWriter text = new StringWriter();
    try (JsonWriter writer =
        JsonUtil.createWriterFactory(Map.of(JsonGenerator.PRETTY_PRINTING, true))
            .createWriter(text)) {
      writer.writeObject(JsonUtil.createObjectBuilder().add("montages", array).build()); // NON-NLS
    }
    return text.toString();
  }

  private static void add(JsonObjectBuilder object, String key, String value) {
    if (value != null && !value.isBlank()) {
      object.add(key, value);
    }
  }

  /** The montages of a JSON text; rows without an active electrode are skipped. */
  public static List<Montage> fromJson(String json) {
    List<Montage> montages = new ArrayList<>();
    try (JsonReader reader = JsonUtil.createReader(new StringReader(json))) {
      JsonObject root = reader.readObject();
      for (JsonValue value : root.getJsonArray("montages")) { // NON-NLS
        JsonObject object = value.asJsonObject();
        List<Montage.Row> rows = new ArrayList<>();
        for (JsonValue item : object.getJsonArray("rows")) { // NON-NLS
          JsonObject row = item.asJsonObject();
          String active = row.getString("active", null); // NON-NLS
          if (active == null || active.isBlank()) {
            continue;
          }
          rows.add(
              new Montage.Row(
                  row.getString("label", null), // NON-NLS
                  active,
                  row.getString("reference", null), // NON-NLS
                  type(row.getString("type", null)), // NON-NLS
                  row.getString("color", null))); // NON-NLS
        }
        montages.add(new Montage(object.getString("name", "?"), rows)); // NON-NLS
      }
    }
    return montages;
  }

  private static ChannelType type(String name) {
    try {
      return name == null ? null : ChannelType.valueOf(name);
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  /** The montages of a file, none when it is missing or unreadable. */
  public static List<Montage> load(Path file) {
    if (file == null || !Files.isRegularFile(file)) {
      return new ArrayList<>();
    }
    try {
      return fromJson(Files.readString(file, StandardCharsets.UTF_8));
    } catch (IOException | RuntimeException e) {
      LOGGER.warn("Cannot read the montages of {}", file, e);
      return new ArrayList<>();
    }
  }

  public static void save(Path file, List<Montage> montages) throws IOException {
    if (file.getParent() != null) {
      Files.createDirectories(file.getParent());
    }
    Files.writeString(file, toJson(montages), StandardCharsets.UTF_8);
  }
}
