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

import org.junit.jupiter.api.Test;
import org.weasis.dicom.explorer.Messages;
import org.weasis.dicom.explorer.pref.node.AbstractDicomNode.Type;
import org.weasis.dicom.explorer.pref.node.AbstractDicomNode.UsageType;

class DicomNodeDisplayNameTest {

  private static AbstractDicomNode node(String description, Type type) {
    DefaultDicomNode node =
        new DefaultDicomNode(description, "AET", "localhost", 11113, UsageType.BOTH); // NON-NLS
    node.setType(type);
    return node;
  }

  @Test
  void providedCallingNodesHaveATranslatedNameAndKeepTheirDescription() {
    AbstractDicomNode both = node("Default", Type.DICOM_CALLING); // NON-NLS
    assertEquals(Messages.getString("AbstractDicomNode.default"), both.getDisplayName());
    assertEquals("Default", both.getDescription());

    AbstractDicomNode query = node("Default Query/Retrieve", Type.DICOM_CALLING); // NON-NLS
    assertEquals(Messages.getString("AbstractDicomNode.default_qr"), query.toString());
    assertEquals("Default Query/Retrieve", query.getDescription());
  }

  @Test
  void otherNodesShowTheirDescription() {
    assertEquals("My PACS", node("My PACS", Type.DICOM_CALLING).getDisplayName()); // NON-NLS
    assertEquals("Default", node("Default", Type.DICOM).getDisplayName());
  }
}
