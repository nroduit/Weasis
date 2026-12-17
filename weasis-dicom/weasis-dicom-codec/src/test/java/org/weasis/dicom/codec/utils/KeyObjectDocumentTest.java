/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.codec.utils;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Sequence;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;
import org.dcm4che3.data.VR;
import org.junit.jupiter.api.Test;
import org.weasis.dicom.codec.AbstractKOSpecialElement;
import org.weasis.dicom.codec.AbstractKOSpecialElement.Reference;
import org.weasis.dicom.codec.DicomMediaIO;
import org.weasis.dicom.codec.KOSpecialElement;
import org.weasis.dicom.codec.utils.KeyObjectCodes.Code;

/** The Key Object Selection Document written by {@link DicomMediaUtils#createDicomKeyObject}. */
class KeyObjectDocumentTest {

  private static final String STUDY_UID = "1.2.826.0.1.3680043.2.1.1";

  private final KeyObjectCodes codes = KeyObjectCodes.builtIn();

  private static Attributes source() {
    Attributes a = new Attributes();
    a.setString(Tag.StudyInstanceUID, VR.UI, STUDY_UID);
    a.setString(Tag.PatientName, VR.PN, "Doe^Jane");
    a.setString(Tag.PatientID, VR.LO, "P1");
    a.setString(Tag.StudyDate, VR.DA, "20260101");
    a.setString(Tag.Manufacturer, VR.LO, "Scanner Inc");
    return a;
  }

  private static Attributes title(Attributes ko) {
    return ko.getNestedDataset(Tag.ConceptNameCodeSequence);
  }

  @Test
  void theThreeArgumentCallWritesOfInterestWithoutModifier() {
    Attributes ko = DicomMediaUtils.createDicomKeyObject(source(), "Key images", null);

    assertEquals(UID.KeyObjectSelectionDocumentStorage, ko.getString(Tag.SOPClassUID));
    assertEquals("113000", title(ko).getString(Tag.CodeValue));
    assertEquals("Of Interest", title(ko).getString(Tag.CodeMeaning));
    Sequence content = ko.getSequence(Tag.ContentSequence);
    assertEquals(1, content.size());
    assertEquals(
        "113012",
        content.getFirst().getNestedDataset(Tag.ConceptNameCodeSequence).getString(Tag.CodeValue));
    assertEquals("Key images", ko.getString(Tag.SeriesDescription));
  }

  @Test
  void theTitleAndItsModifierAreWritten() {
    Code quality = codes.title("113010").orElseThrow();
    Code reason = codes.modifier(quality, "111219").orElseThrow();

    Attributes ko = DicomMediaUtils.createDicomKeyObject(source(), null, null, quality, reason);

    assertEquals("113010", title(ko).getString(Tag.CodeValue));
    Sequence content = ko.getSequence(Tag.ContentSequence);
    assertEquals(1, content.size());
    Attributes modifier = content.getFirst();
    assertEquals("HAS CONCEPT MOD", modifier.getString(Tag.RelationshipType));
    assertEquals("CODE", modifier.getString(Tag.ValueType));
    assertEquals(
        "113011", modifier.getNestedDataset(Tag.ConceptNameCodeSequence).getString(Tag.CodeValue));
    assertEquals(
        "111219", modifier.getNestedDataset(Tag.ConceptCodeSequence).getString(Tag.CodeValue));
  }

  @Test
  void theModifierPrecedesTheDescription() {
    Code bestInSet = codes.title("113013").orElseThrow();
    Code series = codes.modifier(bestInSet, "113015").orElseThrow();

    Attributes ko = DicomMediaUtils.createDicomKeyObject(source(), "best", null, bestInSet, series);

    Sequence content = ko.getSequence(Tag.ContentSequence);
    assertEquals("HAS CONCEPT MOD", content.get(0).getString(Tag.RelationshipType));
    assertEquals("CONTAINS", content.get(1).getString(Tag.RelationshipType));
  }

  @Test
  void aModifierIsOptionalForTheQualityTitles() {
    Attributes ko =
        DicomMediaUtils.createDicomKeyObject(
            source(), null, null, codes.title("113010").orElseThrow(), null);

    assertTrue(ko.getSequence(Tag.ContentSequence).isEmpty());
  }

  @Test
  void bestInSetRequiresItsModifier() {
    Code bestInSet = codes.title("113013").orElseThrow();

    assertThrows(
        IllegalArgumentException.class,
        () -> DicomMediaUtils.createDicomKeyObject(source(), null, null, bestInSet, null));
  }

  @Test
  void aModifierOfAnotherGroupIsRefused() {
    Code quality = codes.title("113010").orElseThrow();
    Code study = codes.modifier(codes.title("113013").orElseThrow(), "113014").orElseThrow();

    assertThrows(
        IllegalArgumentException.class,
        () -> DicomMediaUtils.createDicomKeyObject(source(), null, null, quality, study));
  }

  @Test
  void theType2AttributesArePresent() {
    Attributes ko = DicomMediaUtils.createDicomKeyObject(source(), null, null);

    // copied from the source
    assertEquals("Doe^Jane", ko.getString(Tag.PatientName));
    assertEquals("20260101", ko.getString(Tag.StudyDate));
    // absent from the source: present and empty
    for (int tag :
        new int[] {
          Tag.PatientBirthDate,
          Tag.PatientSex,
          Tag.StudyTime,
          Tag.AccessionNumber,
          Tag.ReferringPhysicianName,
          Tag.StudyID
        }) {
      assertTrue(ko.contains(tag), Integer.toHexString(tag));
      assertNull(ko.getString(tag));
    }
    // the equipment that made the document, not the one of the source
    assertEquals("Weasis", ko.getString(Tag.Manufacturer));
    assertFalse(ko.contains(Tag.SeriesDescription));
  }

  @Test
  void theDescriptionStaysTheLabelAfterAModifier() throws Exception {
    Code bestInSet = codes.title("113013").orElseThrow();
    Code series = codes.modifier(bestInSet, "113015").orElseThrow();
    Attributes ko = DicomMediaUtils.createDicomKeyObject(source(), "best", null, bestInSet, series);

    KOSpecialElement element = new KOSpecialElement(new DicomMediaIO(ko));

    assertEquals("best", element.getLabelWithoutPrefix());
  }

  @Test
  void theContentListsTheReferencesOfTheEvidence() throws Exception {
    Attributes ko = DicomMediaUtils.createDicomKeyObject(source(), "key", null);
    KOSpecialElement element = new KOSpecialElement(new DicomMediaIO(ko));
    String ct = UID.CTImageStorage;
    String us = UID.UltrasoundMultiFrameImageStorage;

    element.addKeyObject(new Reference(STUDY_UID, "1.2.3.1", "1.2.3.1.1", ct, 1, null));
    element.addKeyObject(new Reference(STUDY_UID, "1.2.3.1", "1.2.3.1.2", ct, 2, null));
    element.addKeyObject(new Reference(STUDY_UID, "1.2.3.2", "1.2.3.2.1", us, 1, new int[] {3}));
    element.addKeyObject(new Reference(STUDY_UID, "1.2.3.2", "1.2.3.2.1", us, 1, new int[] {5}));

    Sequence content = ko.getSequence(Tag.ContentSequence);
    // the description first, then one IMAGE item per instance, the frames merged
    assertEquals(4, content.size());
    assertEquals("TEXT", content.get(0).getString(Tag.ValueType));
    Attributes multiframe = content.get(3);
    assertEquals("IMAGE", multiframe.getString(Tag.ValueType));
    Attributes sop = multiframe.getNestedDataset(Tag.ReferencedSOPSequence);
    assertEquals("1.2.3.2.1", sop.getString(Tag.ReferencedSOPInstanceUID));
    assertEquals(us, sop.getString(Tag.ReferencedSOPClassUID));
    assertArrayEquals(new int[] {3, 5}, sop.getInts(Tag.ReferencedFrameNumber));

    element.removeKeyObject(new Reference(STUDY_UID, "1.2.3.1", "1.2.3.1.1", ct, 1, null));

    assertEquals(3, content.size());
    assertEquals(
        "1.2.3.1.2",
        content
            .get(1)
            .getNestedDataset(Tag.ReferencedSOPSequence)
            .getString(Tag.ReferencedSOPInstanceUID));
    assertEquals(2, element.getReferencedSOPInstanceUIDSet().size());
  }

  @Test
  void theEvidenceOfAWholeInstanceHasNoFrameNumber() throws Exception {
    Attributes ko = DicomMediaUtils.createDicomKeyObject(source(), "key", null);
    KOSpecialElement element = new KOSpecialElement(new DicomMediaIO(ko));
    String us = UID.UltrasoundMultiFrameImageStorage;

    element.addKeyObject(new Reference(STUDY_UID, "1.2.3.2", "1.2.3.2.1", us, 4, null));
    element.addKeyObject(new Reference(STUDY_UID, "1.2.3.2", "1.2.3.2.2", us, 5, new int[] {2}));

    Attributes series =
        ko.getNestedDataset(Tag.CurrentRequestedProcedureEvidenceSequence)
            .getNestedDataset(Tag.ReferencedSeriesSequence);
    Sequence sops = series.getSequence(Tag.ReferencedSOPSequence);
    assertEquals(2, sops.size());
    // Type 1C: absent for a whole instance, never empty; Instance Number is not in the macro
    assertFalse(sops.get(0).contains(Tag.ReferencedFrameNumber));
    assertFalse(sops.get(0).contains(Tag.InstanceNumber));
    assertArrayEquals(new int[] {2}, sops.get(1).getInts(Tag.ReferencedFrameNumber));
    assertFalse(sops.get(1).contains(Tag.InstanceNumber));
    // a whole instance still selects every frame
    assertTrue(element.containsSopInstanceUIDReference("1.2.3.2", "1.2.3.2.1", 7));
    assertFalse(element.containsSopInstanceUIDReference("1.2.3.2", "1.2.3.2.2", 7));
  }

  @Test
  void aDescriptionOutsideAsciiSwitchesToUtf8AndKeepsTheCopiedNames() {
    Attributes source = source();
    source.setString(Tag.SpecificCharacterSet, VR.CS, "ISO_IR 100");
    source.setBytes(
        Tag.PatientName, VR.PN, "M\u00fcller^Hans".getBytes(StandardCharsets.ISO_8859_1));

    Attributes ko = DicomMediaUtils.createDicomKeyObject(source, "\u00c9cho cardiaque", null);

    assertEquals("ISO_IR 192", ko.getString(Tag.SpecificCharacterSet));
    assertEquals("M\u00fcller^Hans", ko.getString(Tag.PatientName));
    assertEquals("\u00c9cho cardiaque", ko.getString(Tag.SeriesDescription));
  }

  @Test
  void anAsciiDescriptionKeepsTheCharacterSetOfTheSource() {
    Attributes ko = DicomMediaUtils.createDicomKeyObject(source(), "key", null);

    assertNull(ko.getString(Tag.SpecificCharacterSet));
  }

  @Test
  void theSeriesDescriptionIsCutToTheLengthOfLo() {
    String text = "x".repeat(70);

    Attributes ko = DicomMediaUtils.createDicomKeyObject(source(), text, null);

    assertEquals(64, ko.getString(Tag.SeriesDescription).length());
    Attributes description = ko.getSequence(Tag.ContentSequence).get(0);
    assertEquals(text, description.getString(Tag.TextValue));
  }

  @Test
  void theSyncKeepsTheItemsAndTakesTheValueTypeFromTheSopClass() {
    Attributes ko = DicomMediaUtils.createDicomKeyObject(source(), "key", null);
    Sequence sops = evidence(ko);
    sops.add(sop("1.9.1", UID.TwelveLeadECGWaveformStorage, null));
    sops.add(sop("1.9.2", UID.CTImageStorage, null));
    sops.add(sop("1.9.3", UID.EncapsulatedPDFStorage, null));
    sops.add(sop("1.9.4", UID.WaveformAnnotationSRStorage, null));
    sops.add(sop("1.9.5", UID.SegmentationStorage, null));
    Sequence content = ko.getSequence(Tag.ContentSequence);
    // an item of the author, before the others, that carries a presentation state
    Attributes ct = reference("IMAGE", sop("1.9.2", UID.CTImageStorage, null));
    ct.getNestedDataset(Tag.ReferencedSOPSequence)
        .newSequence(Tag.ReferencedSOPSequence, 1)
        .add(sop("1.9.9", UID.GrayscaleSoftcopyPresentationStateStorage, null));
    content.add(ct);
    // an item whose instance is no longer in the evidence
    content.add(reference("IMAGE", sop("1.9.8", UID.CTImageStorage, null)));

    AbstractKOSpecialElement.syncContentItems(ko);

    assertEquals(6, content.size());
    assertEquals("TEXT", content.get(0).getString(Tag.ValueType));
    Attributes kept = content.get(1).getNestedDataset(Tag.ReferencedSOPSequence);
    assertEquals("1.9.2", kept.getString(Tag.ReferencedSOPInstanceUID));
    assertTrue(kept.contains(Tag.ReferencedSOPSequence));
    assertEquals("WAVEFORM", valueTypeOf(content, "1.9.1"));
    assertEquals("COMPOSITE", valueTypeOf(content, "1.9.3"));
    assertEquals("COMPOSITE", valueTypeOf(content, "1.9.4"));
    assertEquals("IMAGE", valueTypeOf(content, "1.9.5"));
    assertNull(valueTypeOf(content, "1.9.8"));
  }

  @Test
  void theSyncFollowsTheFramesOfTheEvidence() {
    Attributes ko = DicomMediaUtils.createDicomKeyObject(source(), null, null);
    Sequence sops = evidence(ko);
    sops.add(sop("1.9.1", UID.UltrasoundMultiFrameImageStorage, new int[] {2, 4}));
    ko.getSequence(Tag.ContentSequence)
        .add(reference("IMAGE", sop("1.9.1", UID.UltrasoundMultiFrameImageStorage, new int[] {2})));

    AbstractKOSpecialElement.syncContentItems(ko);

    Attributes ref =
        ko.getSequence(Tag.ContentSequence).get(0).getNestedDataset(Tag.ReferencedSOPSequence);
    assertArrayEquals(new int[] {2, 4}, ref.getInts(Tag.ReferencedFrameNumber));

    sops.get(0).remove(Tag.ReferencedFrameNumber);
    AbstractKOSpecialElement.syncContentItems(ko);

    assertFalse(ref.contains(Tag.ReferencedFrameNumber));
  }

  private static Sequence evidence(Attributes ko) {
    Attributes study = new Attributes(2);
    study.setString(Tag.StudyInstanceUID, VR.UI, STUDY_UID);
    Attributes series = new Attributes(2);
    series.setString(Tag.SeriesInstanceUID, VR.UI, "1.9");
    study.newSequence(Tag.ReferencedSeriesSequence, 1).add(series);
    ko.getSequence(Tag.CurrentRequestedProcedureEvidenceSequence).add(study);
    return series.newSequence(Tag.ReferencedSOPSequence, 5);
  }

  private static Attributes sop(String iuid, String cuid, int[] frames) {
    Attributes sop = new Attributes(3);
    sop.setString(Tag.ReferencedSOPClassUID, VR.UI, cuid);
    sop.setString(Tag.ReferencedSOPInstanceUID, VR.UI, iuid);
    if (frames != null) {
      sop.setInt(Tag.ReferencedFrameNumber, VR.IS, frames);
    }
    return sop;
  }

  private static Attributes reference(String valueType, Attributes sop) {
    Attributes item = new Attributes(3);
    item.setString(Tag.RelationshipType, VR.CS, "CONTAINS");
    item.setString(Tag.ValueType, VR.CS, valueType);
    item.newSequence(Tag.ReferencedSOPSequence, 1).add(sop);
    return item;
  }

  private static String valueTypeOf(Sequence content, String iuid) {
    for (Attributes item : content) {
      Attributes ref = item.getNestedDataset(Tag.ReferencedSOPSequence);
      if (ref != null && iuid.equals(ref.getString(Tag.ReferencedSOPInstanceUID))) {
        return item.getString(Tag.ValueType);
      }
    }
    return null;
  }
}
