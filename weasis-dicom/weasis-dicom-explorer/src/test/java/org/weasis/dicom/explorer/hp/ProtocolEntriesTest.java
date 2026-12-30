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

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.json.JsonObject;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.weasis.core.api.hp.HangingProtocolDocuments;
import org.weasis.core.api.util.LayeredDocument;
import org.weasis.core.api.util.LayeredEntries.Origin;
import org.weasis.dicom.codec.hp.BuiltInProtocols;
import org.weasis.dicom.codec.hp.HangingEngine;
import org.weasis.dicom.explorer.hp.ProtocolEntries.Row;

class ProtocolEntriesTest {

  @BeforeEach
  void installLayers(@TempDir Path dir) {
    HangingProtocolDocuments.protocols().setBuiltIn(BuiltInProtocols.entries());
    HangingProtocolDocuments.protocols()
        .configure(Optional.empty(), dir.resolve(HangingProtocolDocuments.PROTOCOLS));
  }

  @AfterEach
  void clear(@TempDir Path dir) {
    HangingProtocolDocuments.protocols().configure(Optional.empty(), dir.resolve("x.json"));
  }

  @Test
  void aProtocolWaitsToBeAskedForThroughItsUserEntry() throws IOException {
    assertTrue(row("weasis.ct").automatic());

    assertTrue(ProtocolEntries.setAutomatic("weasis.ct", false));
    Row waiting = row("weasis.ct");
    assertAll(
        () -> assertFalse(waiting.automatic()),
        () -> assertTrue(waiting.enabled(), "it stays a candidate"),
        () -> assertEquals(Origin.USER, waiting.origin(), "a user copy carries the flag"),
        () ->
            assertTrue(
                HangingEngine.candidates().stream()
                    .filter(c -> c.document().id().equals("weasis.ct"))
                    .noneMatch(HangingEngine.Candidate::automatic),
                "the engine sees it"));

    assertTrue(ProtocolEntries.setEnabled("weasis.ct", false));
    assertFalse(row("weasis.ct").automatic(), "the other flag leaves it");
    assertTrue(ProtocolEntries.setAutomatic("weasis.ct", true));
    assertAll(
        () -> assertTrue(row("weasis.ct").automatic()),
        () -> assertFalse(row("weasis.ct").enabled()),
        () -> assertFalse(ProtocolEntries.setAutomatic("nope", false)));
  }

  @Test
  void aProtocolTurnedOffStaysOffWhenItIsReplaced() {
    JsonObject incoming = BuiltInProtocols.entries().getFirst(); // as an import or a save gives it
    String id = incoming.getString("id"); // NON-NLS
    JsonObject off =
        org.weasis.core.api.util.JsonUtil.createObjectBuilder(incoming)
            .add(HangingEngine.ENABLED, false)
            .build();
    java.util.function.BiFunction<JsonObject, Origin, Optional<LayeredDocument.Entry>> held =
        (json, origin) -> Optional.of(new LayeredDocument.Entry(id, origin, json, false));
    assertAll(
        () ->
            assertFalse(
                ProtocolEntries.keepingState(incoming, held.apply(off, Origin.USER))
                    .getBoolean(HangingEngine.ENABLED, true),
                "the newer version of a protocol the user turned off"),
        () ->
            assertTrue(
                ProtocolEntries.keepingState(incoming, held.apply(incoming, Origin.USER))
                    .getBoolean(HangingEngine.ENABLED, true)),
        () ->
            assertTrue(
                ProtocolEntries.keepingState(incoming, Optional.empty())
                    .getBoolean(HangingEngine.ENABLED, true),
                "a new protocol"),
        () ->
            assertFalse(
                ProtocolEntries.keepingState(off, Optional.empty())
                    .getBoolean(HangingEngine.ENABLED, true),
                "what the entry says itself is kept"));
  }

  private static Row row(String id) {
    return ProtocolEntries.rows().stream().filter(r -> r.id().equals(id)).findFirst().orElseThrow();
  }

  @Test
  void aBuiltInIsDisabledThroughAUserCopyAndDuplicatedUnderANewId() throws IOException {
    List<Row> rows = ProtocolEntries.rows();
    Row ct = rows.stream().filter(r -> r.id().equals("weasis.ct")).findFirst().orElseThrow();
    assertAll(
        () -> assertEquals(BuiltInProtocols.entries().size(), rows.size()),
        () -> assertEquals(Origin.BUILT_IN, ct.origin()),
        () -> assertTrue(ct.enabled()));

    assertTrue(ProtocolEntries.setEnabled("weasis.ct", false));
    Row disabled =
        ProtocolEntries.rows().stream()
            .filter(r -> r.id().equals("weasis.ct"))
            .findFirst()
            .orElseThrow();
    assertAll(
        () -> assertFalse(disabled.enabled()),
        () -> assertEquals(Origin.USER, disabled.origin(), "a user copy carries the flag"),
        () -> assertEquals("CT", disabled.name().substring(0, 2)),
        () ->
            assertTrue(
                HangingEngine.candidates().stream()
                    .filter(c -> c.document().id().equals("weasis.ct"))
                    .noneMatch(HangingEngine.Candidate::enabled),
                "the engine sees it disabled"));
    assertTrue(ProtocolEntries.delete("weasis.ct"), "the user copy goes, the built-in is back");
    assertTrue(
        ProtocolEntries.rows().stream()
            .filter(r -> r.id().equals("weasis.ct"))
            .findFirst()
            .orElseThrow()
            .enabled());

    String copy = ProtocolEntries.duplicate("weasis.mr");
    String second = ProtocolEntries.duplicate("weasis.mr");
    assertAll(
        () -> assertEquals("weasis.mr.copy", copy),
        () -> assertEquals("weasis.mr.copy2", second),
        () -> assertEquals(BuiltInProtocols.entries().size() + 2, ProtocolEntries.rows().size()),
        () -> assertFalse(ProtocolEntries.setEnabled("nope", true)),
        () -> assertFalse(ProtocolEntries.delete("weasis.us"), "not a user entry"));
  }
}
