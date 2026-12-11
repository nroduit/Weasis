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

import static org.junit.jupiter.api.Assertions.assertEquals;

import jakarta.json.JsonObject;
import jakarta.json.JsonReader;
import jakarta.json.JsonWriter;
import jakarta.json.stream.JsonParser;
import java.io.StringReader;
import java.io.StringWriter;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class JsonUtilTest {

  @Test
  void documentsBuiltWithTheSharedProviderReadBack() {
    JsonObject json =
        JsonUtil.createObjectBuilder(Map.of("name", "axial"))
            .add("sizes", JsonUtil.createArrayBuilder(List.of(1, 2)))
            .add("ratio", JsonUtil.createValue(new BigDecimal("0.5")))
            .add("copy", JsonUtil.createObjectBuilder(JsonUtil.createObjectBuilder().build()))
            .build();

    StringWriter text = new StringWriter();
    try (JsonWriter writer = JsonUtil.createWriter(text)) {
      writer.write(json);
    }
    try (JsonReader reader = JsonUtil.createReader(new StringReader(text.toString()))) {
      assertEquals(json, reader.readObject());
    }
    assertEquals(json, JsonUtil.readObject(text.toString()));
  }

  @Test
  void parserReadsTheEventsOfADocument() {
    try (JsonParser parser = JsonUtil.createParser(new StringReader("[\"a\"]"))) {
      assertEquals(JsonParser.Event.START_ARRAY, parser.next());
      assertEquals(JsonParser.Event.VALUE_STRING, parser.next());
      assertEquals("a", parser.getString());
    }
  }
}
