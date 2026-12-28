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

import jakarta.json.JsonArray;
import jakarta.json.JsonArrayBuilder;
import jakarta.json.JsonNumber;
import jakarta.json.JsonObject;
import jakarta.json.JsonObjectBuilder;
import jakarta.json.JsonReader;
import jakarta.json.JsonString;
import jakarta.json.JsonStructure;
import jakarta.json.JsonValue;
import jakarta.json.JsonWriter;
import jakarta.json.JsonWriterFactory;
import jakarta.json.spi.JsonProvider;
import jakarta.json.stream.JsonGenerator;
import jakarta.json.stream.JsonParser;
import jakarta.json.stream.JsonParserFactory;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.Reader;
import java.io.StringReader;
import java.io.Writer;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.weasis.core.api.command.ListOptions;
import org.weasis.core.util.StringUtil;

/**
 * Helpers for the JSON-P (jakarta.json) documents read and written by Weasis. Reading is lenient:
 * missing, null or mistyped values fall back to the given default instead of failing.
 *
 * <p>The {@code create*} methods stand in for those of {@link jakarta.json.Json}, which looks the
 * provider up through a {@link java.util.ServiceLoader} at every call: here it is looked up once.
 */
public final class JsonUtil {

  /** MIME type of the JSON documents Weasis writes and exchanges with the preference service. */
  public static final String CONTENT_TYPE = "application/json;charset=UTF-8"; // NON-NLS

  private static final JsonProvider PROVIDER = JsonProvider.provider();

  private static final JsonWriterFactory PRETTY_WRITER =
      createWriterFactory(Map.of(JsonGenerator.PRETTY_PRINTING, Boolean.TRUE));

  /** The parser gives up after 15 million values, a protection for the documents read whole. */
  private static final JsonParserFactory STREAM_PARSER =
      PROVIDER.createParserFactory(
          Map.of("org.eclipse.parsson.maxParsingLimit", Integer.MAX_VALUE)); // NON-NLS

  private JsonUtil() {}

  public static JsonObjectBuilder createObjectBuilder() {
    return PROVIDER.createObjectBuilder();
  }

  public static JsonObjectBuilder createObjectBuilder(JsonObject object) {
    return PROVIDER.createObjectBuilder(object);
  }

  public static JsonObjectBuilder createObjectBuilder(Map<String, ?> map) {
    return PROVIDER.createObjectBuilder(map);
  }

  public static JsonArrayBuilder createArrayBuilder() {
    return PROVIDER.createArrayBuilder();
  }

  public static JsonArrayBuilder createArrayBuilder(JsonArray array) {
    return PROVIDER.createArrayBuilder(array);
  }

  public static JsonArrayBuilder createArrayBuilder(Collection<?> collection) {
    return PROVIDER.createArrayBuilder(collection);
  }

  public static JsonReader createReader(Reader reader) {
    return PROVIDER.createReader(reader);
  }

  public static JsonReader createReader(InputStream in) {
    return PROVIDER.createReader(in);
  }

  public static JsonWriter createWriter(Writer writer) {
    return PROVIDER.createWriter(writer);
  }

  public static JsonWriter createWriter(OutputStream out) {
    return PROVIDER.createWriter(out);
  }

  public static JsonWriterFactory createWriterFactory(Map<String, ?> config) {
    return PROVIDER.createWriterFactory(config);
  }

  public static JsonParser createParser(Reader reader) {
    return PROVIDER.createParser(reader);
  }

  public static JsonParser createParser(InputStream in) {
    return PROVIDER.createParser(in);
  }

  /**
   * A parser for a document of any length, to use only when what is read is not kept in memory: the
   * metadata of a large DICOM series has tens of millions of values.
   */
  public static JsonParser createStreamParser(Reader reader) {
    return STREAM_PARSER.createParser(reader);
  }

  public static JsonString createValue(String value) {
    return PROVIDER.createValue(value);
  }

  public static JsonNumber createValue(int value) {
    return PROVIDER.createValue(value);
  }

  public static JsonNumber createValue(long value) {
    return PROVIDER.createValue(value);
  }

  public static JsonNumber createValue(double value) {
    return PROVIDER.createValue(value);
  }

  public static JsonNumber createValue(BigDecimal value) {
    return PROVIDER.createValue(value);
  }

  public static JsonNumber createValue(BigInteger value) {
    return PROVIDER.createValue(value);
  }

  public static JsonNumber createValue(Number value) {
    return PROVIDER.createValue(value);
  }

  /**
   * Adds the entries of a listing under {@code name}, as many as the caller asked for: the window
   * {@code bounds} describes, and next to it how many entries there are, whether the listing
   * stopped short and where the next call starts.
   */
  public static JsonObjectBuilder window(
      JsonObjectBuilder json, String name, List<JsonObject> entries, ListOptions bounds) {
    int total = entries.size();
    int from = Math.min(bounds.from(), total);
    int to = Math.max(from, bounds.to(total));
    JsonArrayBuilder array = createArrayBuilder();
    entries.subList(from, to).forEach(array::add);
    json.add(name, array);
    if (bounds.bounded() || to < total) {
      json.add("total", total); // NON-NLS
      json.add("truncated", to < total); // NON-NLS
      if (to < total) {
        json.add("next", to); // NON-NLS
      }
    }
    return json;
  }

  /**
   * @throws jakarta.json.JsonException if the content is not a JSON object
   */
  public static JsonObject readObject(byte[] content) {
    try (JsonReader reader = createReader(new ByteArrayInputStream(content))) {
      return reader.readObject();
    }
  }

  /**
   * @throws jakarta.json.JsonException if the content is not a JSON object
   */
  public static JsonObject readObject(String content) {
    try (JsonReader reader = createReader(new StringReader(content))) {
      return reader.readObject();
    }
  }

  /**
   * @throws jakarta.json.JsonException if the stream does not contain a JSON array
   */
  public static JsonArray readArray(InputStream in) {
    try (JsonReader reader = createReader(in)) {
      return reader.readArray();
    }
  }

  public static JsonArray readArray(Path path) throws IOException {
    try (InputStream in = Files.newInputStream(path)) {
      return readArray(in);
    }
  }

  /** Writes an indented document, in UTF-8. */
  public static void write(Path path, JsonStructure json) throws IOException {
    try (OutputStream out = Files.newOutputStream(path);
        JsonWriter writer = PRETTY_WRITER.createWriter(out, StandardCharsets.UTF_8)) {
      writer.write(json);
    }
  }

  /** Objects of the array, skipping any element which is not a JSON object. */
  public static List<JsonObject> objects(JsonArray array) {
    if (array == null) {
      return List.of();
    }
    return array.stream().filter(JsonObject.class::isInstance).map(JsonObject.class::cast).toList();
  }

  /** Adds the value only when it has text, so that absent and empty stay interchangeable. */
  public static void addIfPresent(JsonObjectBuilder builder, String name, String value) {
    if (StringUtil.hasText(value)) {
      builder.add(name, value);
    }
  }

  public static void addIfPresent(JsonObjectBuilder builder, String name, Float value) {
    if (value != null) {
      builder.add(name, decimal(value));
    }
  }

  /** Keeps the shortest decimal form of the float, which its double expansion would not. */
  public static BigDecimal decimal(float value) {
    return new BigDecimal(Float.toString(value));
  }

  /** Accepts a JSON boolean as well as its string form, as written by older releases. */
  public static boolean getBoolean(JsonObject json, String name, boolean defaultValue) {
    JsonValue value = json.get(name);
    if (value instanceof JsonString text) {
      return Boolean.parseBoolean(text.getString());
    }
    if (JsonValue.TRUE.equals(value) || JsonValue.FALSE.equals(value)) {
      return JsonValue.TRUE.equals(value);
    }
    return defaultValue;
  }

  /** Accepts a JSON number as well as its string form, as written by older releases. */
  public static int getInt(JsonObject json, String name, int defaultValue) {
    Number value = number(json.get(name));
    return value == null ? defaultValue : value.intValue();
  }

  public static float getFloat(JsonObject json, String name, float defaultValue) {
    Float value = getFloat(json, name);
    return value == null ? defaultValue : value;
  }

  /** Returns {@code null} when the member is absent or is not an ISO-8601 instant. */
  public static Instant getInstant(JsonObject json, String name) {
    String value = json.getString(name, null);
    if (value == null) {
      return null;
    }
    try {
      return Instant.parse(value);
    } catch (DateTimeParseException e) {
      return null;
    }
  }

  /** Returns {@code null} when the member is absent or holds no readable number. */
  public static Float getFloat(JsonObject json, String name) {
    Number value = number(json.get(name));
    return value == null ? null : value.floatValue();
  }

  private static Number number(JsonValue value) {
    if (value instanceof JsonNumber jsonNumber) {
      return jsonNumber.bigDecimalValue();
    }
    if (value instanceof JsonString text) {
      try {
        return new BigDecimal(text.getString().trim());
      } catch (NumberFormatException e) {
        return null;
      }
    }
    return null;
  }

  /** Returns a mutable list, empty when the member is absent or not an array of strings. */
  public static List<String> getStringList(JsonObject json, String name) {
    List<String> values = new ArrayList<>();
    JsonValue value = json.get(name);
    if (value instanceof JsonArray array) {
      for (JsonValue item : array) {
        if (item instanceof JsonString text) {
          values.add(text.getString());
        }
      }
    }
    return values;
  }

  /** Returns a mutable list, empty when the member is absent or not an array of numbers. */
  public static List<Double> getNumberList(JsonObject json, String name) {
    List<Double> values = new ArrayList<>();
    JsonValue value = json.get(name);
    if (value instanceof JsonArray array) {
      for (JsonValue item : array) {
        if (item instanceof JsonNumber number) {
          values.add(number.doubleValue());
        }
      }
    }
    return values;
  }

  /** Returns a mutable map, empty when the member is absent or not an object of strings. */
  public static Map<String, String> getStringMap(JsonObject json, String name) {
    Map<String, String> values = new LinkedHashMap<>();
    JsonValue value = json.get(name);
    if (value instanceof JsonObject object) {
      object.forEach(
          (key, item) -> {
            if (item instanceof JsonString text) {
              values.put(key, text.getString());
            }
          });
    }
    return values;
  }
}
