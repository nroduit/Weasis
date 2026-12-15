/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.send;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.util.List;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Sequence;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;
import org.dcm4che3.data.VR;
import org.junit.jupiter.api.Test;

/** Tests that {@link KoBuilder} writes a TID 2010 / CID 7010 Key Object Selection Document. */
class KoBuilderTest {

  private static final String STUDY_UID = "1.2.826.0.1.3680043.8.498.1";
  private static final String SERIES_UID = "1.2.826.0.1.3680043.8.498.1.1";
  private static final String SOP_UID = "1.2.826.0.1.3680043.8.498.1.1.1";

  private static Attributes referenceInstance() {
    Attributes source = new Attributes();
    source.setString(Tag.PatientName, VR.PN, "Patient^Test");
    source.setString(Tag.PatientID, VR.LO, "P001");
    source.setString(Tag.StudyInstanceUID, VR.UI, STUDY_UID);
    source.setString(Tag.StudyDate, VR.DA, "20240101");
    source.setString(Tag.StudyTime, VR.TM, "120000");
    source.setString(Tag.AccessionNumber, VR.SH, "ACC1");
    return source;
  }

  private static KoBuilder.Reference reference() {
    return new KoBuilder.Reference(STUDY_UID, SERIES_UID, "1.2.840.10008.5.1.4.1.1.2", SOP_UID, 7);
  }

  @Test
  void buildsKeyObjectSelectionDocumentForAnyTitle() {
    Attributes ko =
        KoBuilder.build(referenceInstance(), "113004", "For Teaching", List.of(reference()));

    assertEquals(UID.KeyObjectSelectionDocumentStorage, ko.getString(Tag.SOPClassUID));
    assertEquals("KO", ko.getString(Tag.Modality));
    assertEquals("For Teaching", ko.getString(Tag.SeriesDescription));
    assertEquals(STUDY_UID, ko.getString(Tag.StudyInstanceUID));
    assertEquals("P001", ko.getString(Tag.PatientID));
    assertNotNull(ko.getString(Tag.SOPInstanceUID));
    assertNotNull(ko.getString(Tag.SeriesInstanceUID));

    // The title lives in the Concept Name Code Sequence of the root content item (PS3.3 C.17.3).
    Attributes title = ko.getNestedDataset(Tag.ConceptNameCodeSequence);
    assertEquals("113004", title.getString(Tag.CodeValue));
    assertEquals("DCM", title.getString(Tag.CodingSchemeDesignator));
    assertEquals("For Teaching", title.getString(Tag.CodeMeaning));

    // TID 2010 (PS3.16).
    Attributes template = ko.getNestedDataset(Tag.ContentTemplateSequence);
    assertEquals("DCMR", template.getString(Tag.MappingResource));
    assertEquals("2010", template.getString(Tag.TemplateIdentifier));
  }

  @Test
  void referencesEveryInstanceInEvidenceAndContent() {
    Attributes ko =
        KoBuilder.build(referenceInstance(), "113013", "Best In Set", List.of(reference()));

    // Current Requested Procedure Evidence Sequence, Hierarchical SOP Instance Reference Macro
    // (PS3.3 C.17.6.2, Table C.17-3): Study -> Series -> SOP -> frame.
    Sequence evidence = ko.getSequence(Tag.CurrentRequestedProcedureEvidenceSequence);
    assertEquals(1, evidence.size());
    Attributes studyItem = evidence.get(0);
    assertEquals(STUDY_UID, studyItem.getString(Tag.StudyInstanceUID));
    Sequence seriesSeq = studyItem.getSequence(Tag.ReferencedSeriesSequence);
    assertEquals(1, seriesSeq.size());
    Attributes seriesItem = seriesSeq.get(0);
    assertEquals(SERIES_UID, seriesItem.getString(Tag.SeriesInstanceUID));
    Sequence sopSeq = seriesItem.getSequence(Tag.ReferencedSOPSequence);
    assertEquals(1, sopSeq.size());
    Attributes sopItem = sopSeq.get(0);
    assertEquals(SOP_UID, sopItem.getString(Tag.ReferencedSOPInstanceUID));
    assertEquals(7, sopItem.getInt(Tag.ReferencedFrameNumber, -1));

    // Content Sequence: one IMAGE content item per referenced SOP, with the same SOP and frame.
    Sequence content = ko.getSequence(Tag.ContentSequence);
    assertEquals(1, content.size());
    Attributes contentItem = content.get(0);
    assertEquals("CONTAINS", contentItem.getString(Tag.RelationshipType));
    assertEquals("IMAGE", contentItem.getString(Tag.ValueType));
    Attributes referenced = contentItem.getNestedDataset(Tag.ReferencedSOPSequence);
    assertEquals(SOP_UID, referenced.getString(Tag.ReferencedSOPInstanceUID));
    assertEquals(7, referenced.getInt(Tag.ReferencedFrameNumber, -1));
  }
}
