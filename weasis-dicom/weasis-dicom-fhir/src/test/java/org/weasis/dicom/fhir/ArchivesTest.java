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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.MalformedURLException;
import java.net.URI;
import java.util.List;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.weasis.dicom.explorer.DicomWebOrigin;
import org.weasis.dicom.explorer.pref.node.AbstractDicomNode.UsageType;
import org.weasis.dicom.explorer.pref.node.DicomWebNode;
import org.weasis.dicom.explorer.pref.node.DicomWebNode.WebType;

@DisplayNameGeneration(ReplaceUnderscores.class)
class ArchivesTest {

  static DicomWebNode node(String id, String url, String auth) {
    try {
      DicomWebNode node =
          new DicomWebNode(id, WebType.DICOMWEB, URI.create(url).toURL(), UsageType.BOTH);
      node.setId(id);
      node.setAuthMethodUid(auth);
      return node;
    } catch (MalformedURLException e) {
      throw new IllegalArgumentException(e);
    }
  }

  private final Archives archives =
      new Archives(() -> List.of(node("pacs", "https://pacs.example.org/arc", "auth-1")));

  @Test
  void an_address_under_a_configured_node_takes_its_authentication() {
    DicomWebOrigin origin =
        archives.ofAddress("https://pacs.example.org/arc/aets/MAIN/rs/").orElseThrow();

    assertAll(
        () -> assertEquals("https://pacs.example.org/arc/aets/MAIN/rs", origin.baseUrl()),
        () -> assertEquals("auth-1", origin.authMethodUid()),
        () -> assertEquals("pacs", origin.nodeId()));
  }

  @Test
  void an_address_under_no_configured_node_is_no_archive() {
    assertAll(
        () -> assertTrue(archives.ofAddress("https://other.example.org/arc").isEmpty()),
        () -> assertTrue(archives.ofAddress("https://pacs.example.org.evil.test/arc").isEmpty()),
        () -> assertTrue(archives.ofAddress("https://pacs.example.org/arc2").isEmpty()),
        () -> assertTrue(archives.ofAddress("http://pacs.example.org/arc").isEmpty()),
        () -> assertTrue(archives.ofAddress("file:///tmp/arc").isEmpty()),
        () -> assertTrue(archives.ofAddress(null).isEmpty()));
  }

  @Test
  void the_archive_of_an_entry_is_a_node_by_its_id() {
    assertAll(
        () ->
            assertEquals(
                "https://pacs.example.org/arc", archives.ofNode("pacs").orElseThrow().baseUrl()),
        () -> assertTrue(archives.ofNode("unknown").isEmpty()),
        () -> assertTrue(archives.ofNode(null).isEmpty()));
  }
}
