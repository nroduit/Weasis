/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.pref.node;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.weasis.dicom.explorer.pref.node.AbstractDicomNode.UsageType;
import org.weasis.dicom.explorer.pref.node.DicomWebNode.WebType;

class StorageNodesTest {

  private static DefaultDicomNode dicom(String id, String description, String aet) {
    DefaultDicomNode node =
        new DefaultDicomNode(description, aet, "localhost", 11112, UsageType.STORAGE); // NON-NLS
    node.setId(id);
    return node;
  }

  private static DicomWebNode web(String id, String description) throws Exception {
    DicomWebNode node =
        new DicomWebNode(
            description,
            WebType.STOWRS,
            URI.create("http://localhost:8080/rs").toURL(), // NON-NLS
            UsageType.STORAGE);
    node.setId(id);
    return node;
  }

  @Test
  void aNodeIsFoundByItsIdThenItsDescriptionThenItsAeTitle() throws Exception {
    DefaultDicomNode archive = dicom("n1", "Archive", "ARCHIVE_AE"); // NON-NLS
    // its description is the AE title of the first one, and its id the description of the third
    DefaultDicomNode second = dicom("n2", "archive_ae", "OTHER"); // NON-NLS
    DicomWebNode third = web("n3", "n2"); // NON-NLS
    List<AbstractDicomNode> nodes = List.of(archive, second, third);

    assertSame(archive, StorageNodes.find(nodes, "n1").orElseThrow());
    assertSame(archive, StorageNodes.find(nodes, " archive ").orElseThrow());
    assertSame(second, StorageNodes.find(nodes, "n2").orElseThrow(), "the id wins");
    assertSame(second, StorageNodes.find(nodes, "ARCHIVE_AE").orElseThrow(), "then a description");
    assertSame(second, StorageNodes.find(nodes, "other").orElseThrow());
    assertSame(third, StorageNodes.find(nodes, "n3").orElseThrow());
  }

  @Test
  void aDicomWebNodeIsFoundByItsDescription() throws Exception {
    DicomWebNode stow = web("w1", "Web archive"); // NON-NLS
    assertSame(stow, StorageNodes.find(List.of(stow), "web archive").orElseThrow());
  }

  @Test
  void nothingIsFoundForAnEmptyOrUnknownKey() {
    List<AbstractDicomNode> nodes = List.of(dicom("n1", "Archive", "ARCHIVE_AE")); // NON-NLS
    assertTrue(StorageNodes.find(nodes, null).isEmpty());
    assertTrue(StorageNodes.find(nodes, "  ").isEmpty());
    assertTrue(StorageNodes.find(nodes, "PACS").isEmpty());
    assertEquals(0, StorageNodes.find(List.<AbstractDicomNode>of(), "n1").stream().count());
  }
}
