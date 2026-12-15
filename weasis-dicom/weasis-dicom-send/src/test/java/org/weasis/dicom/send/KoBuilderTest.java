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
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Sequence;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;
import org.dcm4che3.data.VR;
import org.dcm4che3.data.Value;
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
        KoBuilder.build(referenceInstance(), "113000", "Of Interest", List.of(reference()));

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

  @Test
  void setsTheManufacturerTheGeneralEquipmentModuleRequires() {
    Attributes ko =
        KoBuilder.build(referenceInstance(), "113004", "For Teaching", List.of(reference()));

    // The General Equipment module (PS3.3 C.7.5.1) makes Manufacturer (0008,0070) Type 2:
    // present and non-empty even when the producing viewer is the only source.
    assertEquals("Weasis", ko.getString(Tag.Manufacturer));
  }

  @Test
  void bestInSetEmitsTheDocumentTitleModifierBeforeTheImages() {
    Attributes ko =
        KoBuilder.build(
            referenceInstance(),
            "113013",
            "Best In Set",
            "113014",
            "Study",
            List.of(reference()));

    Sequence content = ko.getSequence(Tag.ContentSequence);
    assertEquals(2, content.size());

    // TID 2010 (PS3.16): the modifier precedes the IMAGE items, a HAS CONCEPT MOD CODE child
    // whose Concept Name is (113011, DCM, "Document Title Modifier") and whose Concept Code is
    // the CID 7012 value.
    Attributes modifier = content.get(0);
    assertEquals("HAS CONCEPT MOD", modifier.getString(Tag.RelationshipType));
    assertEquals("CODE", modifier.getString(Tag.ValueType));
    Attributes name = modifier.getNestedDataset(Tag.ConceptNameCodeSequence);
    assertEquals("113011", name.getString(Tag.CodeValue));
    assertEquals("DCM", name.getString(Tag.CodingSchemeDesignator));
    assertEquals("Document Title Modifier", name.getString(Tag.CodeMeaning));
    Attributes code = modifier.getNestedDataset(Tag.ConceptCodeSequence);
    assertEquals("113014", code.getString(Tag.CodeValue));
    assertEquals("Study", code.getString(Tag.CodeMeaning));

    Attributes image = content.get(1);
    assertEquals("CONTAINS", image.getString(Tag.RelationshipType));
    assertEquals("IMAGE", image.getString(Tag.ValueType));
  }

  @Test
  void bestInSetWithoutAModifierIsRejected() {
    // Best In Set must carry a Document Title Modifier (PS3.16 TID 2010); the plain 4-arg build
    // cannot supply one, so it is rejected instead of writing a document with no scope.
    assertThrows(
        IllegalArgumentException.class,
        () -> KoBuilder.build(referenceInstance(), "113013", "Best In Set", List.of(reference())));
  }

  @Test
  void rejectedForQualityReasonsWithoutAModifierIsRejected() {
    // Rejected for Quality Reasons (113001) requires the CID 7011 reason by IHE RAD-66; the plain
    // 4-arg build cannot supply one, so it is rejected instead of writing a document with no
    // reason.
    assertThrows(
        IllegalArgumentException.class,
        () ->
            KoBuilder.build(
                referenceInstance(),
                "113001",
                "Rejected for Quality Reasons",
                List.of(reference())));
  }

  @Test
  void qualityIssueWithoutAModifierBuilds() {
    // Quality Issue (113010) keeps the Document Title Modifier User-optional (TID 2010): the plain
    // 4-arg build writes the document without a modifier item.
    Attributes ko =
        KoBuilder.build(referenceInstance(), "113010", "Quality Issue", List.of(reference()));

    Sequence content = ko.getSequence(Tag.ContentSequence);
    assertEquals(1, content.size());
    assertEquals("IMAGE", content.get(0).getString(Tag.ValueType));
  }

  @Test
  void rejectsReferencesFromAnotherStudy() {
    // A Key Object Selection Document references one study (PS3.3 C.17.6.2): the builder writes
    // no Identical Documents Sequence, so a reference from another study cannot be listed
    // conformantly and is rejected instead.
    KoBuilder.Reference other =
        new KoBuilder.Reference(
            "1.2.826.0.1.3680043.8.498.9",
            SERIES_UID,
            "1.2.840.10008.5.1.4.1.1.2",
            SOP_UID,
            null);
    assertThrows(
        IllegalArgumentException.class,
        () ->
            KoBuilder.build(
                referenceInstance(), "113004", "For Teaching", List.of(reference(), other)));
  }

  @Test
  void rejectsTitlesWhoseTid2010ContentTheBuilderDoesNotProduce() {
    // The builder produces a subset of TID 2010 (PS3.16): the signed, complete-content,
    // presentation-state and Manifest-with-Description titles are rejected in build so every
    // caller gets the same eligibility rule. The codes are named explicitly so the test is not
    // vacuous against the very set it checks.
    for (String title :
        new String[] {"113022", "113031", "113032", "113033", "113034", "113035", "131560"}) {
      assertThrows(
          IllegalArgumentException.class,
          () -> KoBuilder.build(referenceInstance(), title, "Unsupported", List.of(reference())));
    }
  }

  @Test
  void qualityTitlesEmitTheDocumentTitleModifierBeforeTheImages() {
    record Title(String code, String meaning, String modifierCode, String modifierMeaning) {}
    for (Title title :
        List.of(
            new Title(
                "113001",
                "Rejected for Quality Reasons",
                "111219",
                "Inappropriate image processing"),
            new Title("113010", "Quality Issue", "111220", "Other failure"))) {
      Attributes ko =
          KoBuilder.build(
              referenceInstance(),
              title.code(),
              title.meaning(),
              title.modifierCode(),
              title.modifierMeaning(),
              List.of(reference()));

      Sequence content = ko.getSequence(Tag.ContentSequence);
      assertEquals(2, content.size());

      // TID 2010 (PS3.16): the modifier precedes the IMAGE items, a HAS CONCEPT MOD CODE child
      // whose Concept Name is (113011, DCM, "Document Title Modifier") and whose Concept Code is
      // the CID 7011 rejection reason.
      Attributes modifier = content.get(0);
      assertEquals("HAS CONCEPT MOD", modifier.getString(Tag.RelationshipType));
      assertEquals("CODE", modifier.getString(Tag.ValueType));
      Attributes name = modifier.getNestedDataset(Tag.ConceptNameCodeSequence);
      assertEquals("113011", name.getString(Tag.CodeValue));
      assertEquals("Document Title Modifier", name.getString(Tag.CodeMeaning));
      Attributes code = modifier.getNestedDataset(Tag.ConceptCodeSequence);
      assertEquals(title.modifierCode(), code.getString(Tag.CodeValue));
      assertEquals(title.modifierMeaning(), code.getString(Tag.CodeMeaning));

      Attributes image = content.get(1);
      assertEquals("CONTAINS", image.getString(Tag.RelationshipType));
      assertEquals("IMAGE", image.getString(Tag.ValueType));
    }
  }

  @Test
  void aNullModifierEmitsNoDocumentTitleModifierItem() {
    Attributes ko =
        KoBuilder.build(referenceInstance(), "113004", "For Teaching", List.of(reference()));

    Sequence content = ko.getSequence(Tag.ContentSequence);
    assertEquals(1, content.size());
    assertEquals("CONTAINS", content.get(0).getString(Tag.RelationshipType));
  }

  @Test
  void writesEmptyType2PatientAndStudyAttributesWhenTheSourceLacksThem() {
    // The source carries only the Type 1 identifiers; none of the eight Type 2 attributes.
    Attributes source = new Attributes();
    source.setString(Tag.PatientName, VR.PN, "Patient^Test");
    source.setString(Tag.StudyInstanceUID, VR.UI, STUDY_UID);

    Attributes ko = KoBuilder.build(source, "113004", "For Teaching", List.of(reference()));

    // Patient (PS3.3 C.7.1.1) and General Study (PS3.3 C.7.2.1) Type 2 attributes must be present
    // and empty when the source does not carry them; dcm4che stores an empty value as Value.NULL.
    int[] type2Tags = {
      Tag.StudyDate,
      Tag.StudyTime,
      Tag.AccessionNumber,
      Tag.ReferringPhysicianName,
      Tag.PatientID,
      Tag.PatientBirthDate,
      Tag.PatientSex,
      Tag.StudyID
    };
    for (int tag : type2Tags) {
      assertSame(Value.NULL, ko.getValue(tag), () -> Integer.toHexString(tag));
    }
  }

  @Test
  void keepsType2PatientAndStudyValuesPresentInTheSource() {
    Attributes source = new Attributes();
    source.setString(Tag.PatientName, VR.PN, "Patient^Test");
    source.setString(Tag.StudyInstanceUID, VR.UI, STUDY_UID);
    source.setString(Tag.PatientID, VR.LO, "P001");
    source.setString(Tag.PatientSex, VR.CS, "F");

    Attributes ko = KoBuilder.build(source, "113004", "For Teaching", List.of(reference()));

    // A Type 2 value copied from the source is preserved, not overwritten by the empty default.
    assertEquals("P001", ko.getString(Tag.PatientID));
    assertEquals("F", ko.getString(Tag.PatientSex));
  }
}
