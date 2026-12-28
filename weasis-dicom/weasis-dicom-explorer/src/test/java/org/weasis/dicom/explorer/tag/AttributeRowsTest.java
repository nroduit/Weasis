/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.tag;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.VR;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.media.data.MediaElement;
import org.weasis.dicom.codec.DcmMediaReader;

/** The rows of the table of all the attributes, and their short form for a narrow panel. */
class AttributeRowsTest {

  private static List<String[]> rows() {
    Attributes code = new Attributes();
    code.setString(Tag.CodeValue, VR.SH, "T-D1100");
    Attributes object = new Attributes();
    object.setString(Tag.Modality, VR.CS, "CT");
    object.newSequence(Tag.AnatomicRegionSequence, 1).add(code);
    object.newSequence(Tag.ProcedureCodeSequence, 0);
    DcmMediaReader reader = mock(DcmMediaReader.class);
    when(reader.getDicomObject()).thenReturn(object);
    MediaElement media = mock(MediaElement.class);
    doReturn(reader).when(media).getMediaReader();
    return AttributeRows.of(media);
  }

  @Test
  void nestedAttributesFollowTheirItem() {
    List<String> names = rows().stream().map(r -> AttributeRows.nameWithLevel(r[0], r[2])).toList();
    assertEquals(
        List.of(
            "Modality",
            "ProcedureCodeSequence",
            "AnatomicRegionSequence",
            "--> ITEM #1",
            "-->CodeValue"),
        names);
  }

  @Test
  void theTooltipHoldsWhatTheNarrowTableLeavesOut() {
    String[] modality = rows().getFirst();
    String[] item = rows().get(3);
    assertAll(
        () ->
            assertEquals(
                "(0008,0060) CS Modality: CT",
                AttributeRows.describe(modality[0], modality[1], modality[2], modality[3])),
        () ->
            assertEquals(
                "--> ITEM #1", AttributeRows.describe(item[0], item[1], item[2], item[3])));
  }

  @Test
  void nothingGivesNoRow() {
    assertTrue(AttributeRows.of(null).isEmpty());
  }
}
