/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.fhir;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.dicom.fhir.FhirNodes.Node;

@DisplayNameGeneration(ReplaceUnderscores.class)
class FhirNodesTest {

  @TempDir Path folder;

  @Test
  void the_document_gives_the_servers_and_their_hub() throws IOException {
    Path file = folder.resolve("fhirNodes.json");
    Files.writeString(
        file,
        """
        {"nodes": [
          {"id": "ehr", "url": "https://ehr.example.org/fhir/", "auth": "auth-1", "enabled": true,
           "archive": "pacs",
           "cast": {"hubUrl": "https://ehr.example.org/hub", "topic": "{user}", "follow": true}},
          {"id": "off", "url": "https://off.example.org/fhir"}
        ]}
        """);
    Path previous = FhirNodes.install(file);
    try {
      Node ehr = FhirNodes.find("ehr").orElseThrow();
      assertAll(
          () -> assertEquals(2, FhirNodes.all().size()),
          () -> assertEquals("https://ehr.example.org/fhir", ehr.url()),
          () -> assertEquals("auth-1", ehr.authUid()),
          () -> assertEquals("pacs", ehr.archive()),
          () -> assertTrue(ehr.cast().usable()),
          () -> assertFalse(ehr.cast().publish()),
          () -> assertEquals(System.getProperty("user.name"), ehr.cast().resolvedTopic()),
          () -> assertTrue(FhirNodes.find("off").isEmpty(), "a disabled entry is not found"));
    } finally {
      FhirNodes.restore(previous);
    }
  }

  @Test
  void an_entry_is_usable_only_with_an_http_address_and_no_credentials_in_it() {
    assertAll(
        () -> assertTrue(node("https://ehr.example.org/fhir").usable()),
        () -> assertFalse(node("ftp://ehr.example.org/fhir").usable()),
        () -> assertFalse(node("https://user:secret@ehr.example.org/fhir").usable()),
        () -> assertFalse(node(null).usable()));
  }

  @Test
  void an_entry_written_to_the_document_is_read_back_the_same() {
    Node node =
        new Node(
            "ehr",
            "https://ehr.example.org/fhir",
            "auth-1",
            true,
            "pacs",
            new FhirNodes.Cast(
                "https://ehr.example.org/hub", "{user}", true, true, false, true, "urn:site:mrn"));
    Node plain = new Node("open", "https://open.example.org/fhir", null, false, null, null);

    assertAll(
        () -> assertEquals(node, Node.of(node.toJson())),
        () -> assertEquals(plain, Node.of(plain.toJson())),
        () -> assertFalse(plain.toJson().containsKey("cast"), "no hub, no cast object"),
        () ->
            assertFalse(
                node.cast().toJson().containsKey("patientSystem"),
                "the verb output keeps its fields"));
  }

  private static Node node(String url) {
    var json = JsonUtil.createObjectBuilder().add("id", "n").add("enabled", true);
    JsonUtil.addIfPresent(json, "url", url);
    return Node.of(json.build());
  }

  @Test
  void a_follow_only_hub_keeps_everything_but_publish() {
    FhirNodes.Cast cast =
        new FhirNodes.Cast("https://hub.test/cast", "t", true, true, true, true, "urn:mrn");

    assertEquals(
        new FhirNodes.Cast("https://hub.test/cast", "t", false, true, true, true, "urn:mrn"),
        cast.followOnly());
  }
}
