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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Sequence;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;
import org.dcm4che3.data.VR;
import org.dcm4che3.util.UIDUtils;

/**
 * Builds a Key Object Selection Document (SOP Class {@code 1.2.840.10008.5.1.4.1.1.88.59}, PS3.3
 * A.35.4) from the Patient and Study modules of a reference instance and a list of referenced SOPs,
 * for any CID 7010 title the builder can produce (PS3.16 TID 2010).
 *
 * <p>The document is title-agnostic: every CID 7010 code whose TID 2010 content the builder
 * writes is accepted, including the rejection titles (IOCM) — the receiving server decides how it
 * reacts to each title, the builder only writes it. The few titles the builder cannot write
 * conformantly (signed, complete-content, presentation-state collection, Manifest with
 * Description) are rejected in {@link #build(Attributes, String, String, Collection)}. There is no
 * curated default: the caller names the title code and meaning.
 * <p>The builder selects composite IMAGE instances only (the image reference row of TID 2010,
 * PS3.16): a non-image SOP Class is not supported and {@code ValueType} is always IMAGE. */
public final class KoBuilder {

  private KoBuilder() {}

  /** One referenced composite instance: a SOP, or one frame of a SOP. */
  public record Reference(
      String studyUid,
      String seriesUid,
      String sopClassUid,
      String sopInstanceUid,
      Integer frame) {}

  /**
   * The Patient and Study attributes carried over from the reference instance. The Study Instance
   * UID binds the document to the study it bookmarks; the Patient attributes keep the document
   * self-describing like any composite of the study (PS3.3 C.7.1, C.7.2.1).
   */
  private static final int[] PATIENT_STUDY_TAGS = {
    Tag.SpecificCharacterSet,
    Tag.StudyDate,
    Tag.StudyTime,
    Tag.AccessionNumber,
    Tag.IssuerOfAccessionNumberSequence,
    Tag.ReferringPhysicianName,
    Tag.PatientName,
    Tag.PatientID,
    Tag.IssuerOfPatientID,
    Tag.PatientBirthDate,
    Tag.PatientSex,
    Tag.StudyInstanceUID,
    Tag.StudyID
  };

  static {
    Arrays.sort(PATIENT_STUDY_TAGS);
  }

  /**
   * The CID 7010 titles whose TID 2010 content requires a Document Title Modifier: 113013 (Best
   * In Set, TID 2010) and 113001 (Rejected for Quality Reasons, whose CID 7011 reason IHE RAD-66
   * makes mandatory). 113010 (Quality Issue) keeps the modifier User-optional (TID 2010), so it
   * is not listed. Without the required modifier the document claims a qualified title whose scope
   * or reason no receiver can resolve, so the caller has to supply it.
   */
  private static final Set<String> MODIFIER_REQUIRED_TITLES =
      Set.of("113001", "113013");

  /**
   * The CID 7010 titles the builder cannot write conformantly (PS3.16 TID 2010): the signed
   * titles need a digital signature, the complete-content titles need a completeness the builder
   * cannot verify, 113022 names Presentation State instances where the builder selects IMAGE
   * instances, and 131560 needs the TID 2010 Image Library. {@link #build(Attributes, String,
   * String, Collection)} rejects them, so the eligibility lives with the builder and every caller
   * gets the same rule.
   */
  static final Set<String> UNSUPPORTED_TITLES =
      Set.of("113022", "113031", "113032", "113033", "113034", "113035", "131560");

  /**
   * Builds the KO document for a plain title (no Document Title Modifier).
   *
   * @param source the reference instance: only its Patient and Study modules are read
   * @param titleCodeValue the CID 7010 title code value, e.g. {@code 113004} (For Teaching)
   * @param titleCodeMeaning the Code Meaning of the title, written to Series Description
   * @param references the composite instances the document selects, at least one
   */
  public static Attributes build(
      Attributes source,
      String titleCodeValue,
      String titleCodeMeaning,
      Collection<Reference> references) {
    return build(source, titleCodeValue, titleCodeMeaning, null, null, references);
  }

  /**
   * Builds the KO document, with the optional Document Title Modifier required by some titles.
   *
   * @param source the reference instance: only its Patient and Study modules are read
   * @param titleCodeValue the CID 7010 title code value, e.g. {@code 113004} (For Teaching)
   * @param titleCodeMeaning the Code Meaning of the title, written to Series Description
   * @param modifierCodeValue the Document Title Modifier code value, or {@code null}: a CID 7012
   *     value for 113013 (Best In Set), a CID 7011 value for 113001 and 113010
   * @param modifierCodeMeaning the Code Meaning of the modifier, or {@code null}
   * @param references the composite instances the document selects, at least one
   */
  public static Attributes build(
      Attributes source,
      String titleCodeValue,
      String titleCodeMeaning,
      String modifierCodeValue,
      String modifierCodeMeaning,
      Collection<Reference> references) {
    // The builder produces a subset of TID 2010 (PS3.16): the signed titles need a digital
    // signature, the complete-content titles need a completeness no caller verified, 113022 names
    // Presentation State instances while the builder selects IMAGE instances, and 131560 needs the
    // Image Library. Reject them up front so no half-conformant document leaves the builder.
    if (UNSUPPORTED_TITLES.contains(titleCodeValue)) {
      throw new IllegalArgumentException(
          titleCodeValue + " requires TID 2010 content this builder does not produce");
    }
    // 113013 (Best In Set) requires a Document Title Modifier by TID 2010 (PS3.16); 113001
    // (Rejected for Quality Reasons) requires the CID 7011 reason by IHE RAD-66. 113010 (Quality
    // Issue) keeps the modifier User-optional (TID 2010), so a missing modifier is not an error
    // there. Without the required modifier the document claims a qualified title whose scope or
    // reason no receiver can resolve.
    if (modifierCodeValue == null && MODIFIER_REQUIRED_TITLES.contains(titleCodeValue)) {
      throw new IllegalArgumentException(
          titleCodeValue + " requires a Document Title Modifier (TID 2010 / IHE RAD-66)");
    }
    // A Key Object Selection Document selects one study (PS3.3 C.17.6.2): the Current Requested
    // Procedure Evidence Sequence is a single study with its series and SOPs, and the builder
    // writes no Identical Documents Sequence, so a reference from another study would leave it
    // without one. The command paths are single-study; reject the cross-study reference.
    String studyUid = source.getString(Tag.StudyInstanceUID);
    for (Reference reference : references) {
      if (!studyUid.equals(reference.studyUid())) {
        throw new IllegalArgumentException(
            "A Key Object Selection Document references one study only");
      }
    }
    // The KOS is an SR document: the dataset itself is the root CONTAINER content item of the SR
    // Document Content Module (PS3.3 C.17.3), the title lives in its Concept Name Code Sequence.
    Attributes ko = new Attributes(source, PATIENT_STUDY_TAGS);

    // Patient (PS3.3 C.7.1.1) and General Study (PS3.3 C.7.2.1) mark these attributes Type 2:
    // present even when the source does not carry them. The copy above keeps only what the source
    // carries, so fill each gap with an empty value, otherwise a strict receiver could reject the
    // document for a missing Type 2 attribute.
    ensureType2(ko, Tag.StudyDate, VR.DA);
    ensureType2(ko, Tag.StudyTime, VR.TM);
    ensureType2(ko, Tag.AccessionNumber, VR.SH);
    ensureType2(ko, Tag.ReferringPhysicianName, VR.PN);
    ensureType2(ko, Tag.PatientID, VR.LO);
    ensureType2(ko, Tag.PatientBirthDate, VR.DA);
    ensureType2(ko, Tag.PatientSex, VR.CS);
    ensureType2(ko, Tag.StudyID, VR.SH);

    ko.setString(Tag.SOPClassUID, VR.UI, UID.KeyObjectSelectionDocumentStorage);
    ko.setString(Tag.SOPInstanceUID, VR.UI, UIDUtils.createUID());
    ko.setDate(Tag.ContentDateAndTime, new Date());
    // Key Object Document Series: Modality is KO and the series is separate from image series
    // (PS3.3 C.17.6.1).
    ko.setString(Tag.Modality, VR.CS, "KO");
    ko.setString(Tag.SeriesInstanceUID, VR.UI, UIDUtils.createUID());
    ko.setString(Tag.SeriesNumber, VR.IS, "999");
    ko.setString(Tag.InstanceNumber, VR.IS, "1");
    ko.setString(Tag.SeriesDescription, VR.LO, titleCodeMeaning);
    ko.setNull(Tag.ReferencedPerformedProcedureStepSequence, VR.SQ);
    // The document is produced by this viewer: the General Equipment module
    // (PS3.3 C.7.5.1) requires Manufacturer (0008,0070), Type 2.
    ko.setString(Tag.Manufacturer, VR.LO, "Weasis");

    ko.setString(Tag.ValueType, VR.CS, "CONTAINER");
    ko.setString(Tag.ContinuityOfContent, VR.CS, "SEPARATE");
    ko.newSequence(Tag.ConceptNameCodeSequence, 1).add(titleItem(titleCodeValue, titleCodeMeaning));

    // TID 2010 Key Object Selection (PS3.16): the template identifies the structure of the
    // document, the title being the Concept Name of the root content item.
    Attributes template = new Attributes(2);
    template.setString(Tag.MappingResource, VR.CS, "DCMR");
    template.setString(Tag.TemplateIdentifier, VR.CS, "2010");
    ko.newSequence(Tag.ContentTemplateSequence, 1).add(template);

    ko.newSequence(Tag.CurrentRequestedProcedureEvidenceSequence, 1);
    addEvidence(ko, references);
    addContent(ko, references, modifierCodeValue, modifierCodeMeaning);
    return ko;
  }

  /**
   * Writes an empty value for a Type 2 attribute only when the copied source left it absent
   * (PS3.3 C.7.1.1, C.7.2.1); a value carried by the source is kept unchanged.
   */
  private static void ensureType2(Attributes ko, int tag, VR vr) {
    if (ko.getString(tag) == null) {
      ko.setString(tag, vr, "");
    }
  }

  /**
   * The content items under the root CONTAINER: one IMAGE per referenced SOP, the same SOP and
   * frame as the evidence. The IMAGE content item references its instance through the Referenced
   * SOP Sequence (PS3.3 C.17.3, Image Reference Macro), which is the reference the Content
   * Sequence must carry.
   */
  private static void addContent(
      Attributes ko,
      Collection<Reference> references,
      String modifierCodeValue,
      String modifierCodeMeaning) {
    Sequence content =
        ko.newSequence(
            Tag.ContentSequence, references.size() + (modifierCodeValue == null ? 0 : 1));
    if (modifierCodeValue != null) {
      // TID 2010 (PS3.16): a title with a Document Title Modifier makes the root CONTAINER carry
      // a HAS CONCEPT MOD CODE child whose Concept Name is (113011, DCM, "Document Title
      // Modifier") and whose Concept Code is the CID 7012 scope for Best In Set or the CID 7011
      // reason for the quality titles. It precedes the IMAGE items.
      Attributes modifier = new Attributes(4);
      modifier.setString(Tag.RelationshipType, VR.CS, "HAS CONCEPT MOD");
      modifier.setString(Tag.ValueType, VR.CS, "CODE");
      modifier
          .newSequence(Tag.ConceptNameCodeSequence, 1)
          .add(titleItem("113011", "Document Title Modifier"));
      modifier.newSequence(Tag.ConceptCodeSequence, 1)
          .add(titleItem(modifierCodeValue, modifierCodeMeaning));
      content.add(modifier);
    }
    for (Reference reference : references) {
      Attributes item = new Attributes(3);
      item.setString(Tag.RelationshipType, VR.CS, "CONTAINS");
      item.setString(Tag.ValueType, VR.CS, "IMAGE");
      item.newSequence(Tag.ReferencedSOPSequence, 1).add(sopItem(reference));
      content.add(item);
    }
  }

  /**
   * Current Requested Procedure Evidence Sequence (0040,A375): the Type 1 list of every composite
   * instance referenced in the Content Sequence, in the Hierarchical SOP Instance Reference Macro
   * shape (PS3.3 C.17.6.2, Table C.17-3) — Study Instance UID, Referenced Series Sequence, and
   * within each series the Referenced SOP Sequence.
   */
  private static void addEvidence(Attributes ko, Collection<Reference> references) {
    Map<String, Map<String, List<Reference>>> byStudy = new LinkedHashMap<>();
    for (Reference reference : references) {
      byStudy
          .computeIfAbsent(reference.studyUid(), k -> new LinkedHashMap<>())
          .computeIfAbsent(reference.seriesUid(), k -> new ArrayList<>())
          .add(reference);
    }
    Sequence evidence = ko.getSequence(Tag.CurrentRequestedProcedureEvidenceSequence);
    for (Map.Entry<String, Map<String, List<Reference>>> studyEntry : byStudy.entrySet()) {
      Attributes studyItem = new Attributes(2);
      studyItem.setString(Tag.StudyInstanceUID, VR.UI, studyEntry.getKey());
      Sequence seriesSeq =
          studyItem.newSequence(Tag.ReferencedSeriesSequence, studyEntry.getValue().size());
      for (Map.Entry<String, List<Reference>> seriesEntry : studyEntry.getValue().entrySet()) {
        Attributes seriesItem = new Attributes(2);
        seriesItem.setString(Tag.SeriesInstanceUID, VR.UI, seriesEntry.getKey());
        Sequence sopSeq =
            seriesItem.newSequence(Tag.ReferencedSOPSequence, seriesEntry.getValue().size());
        for (Reference reference : seriesEntry.getValue()) {
          sopSeq.add(sopItem(reference));
        }
        seriesSeq.add(seriesItem);
      }
      evidence.add(studyItem);
    }
  }

  private static Attributes sopItem(Reference reference) {
    Attributes item = new Attributes(3);
    item.setString(Tag.ReferencedSOPClassUID, VR.UI, reference.sopClassUid());
    item.setString(Tag.ReferencedSOPInstanceUID, VR.UI, reference.sopInstanceUid());
    if (reference.frame() != null) {
      item.setInt(Tag.ReferencedFrameNumber, VR.IS, reference.frame());
    }
    return item;
  }

  /** The Concept Name Code Sequence item of the root content item: the CID 7010 title code. */
  private static Attributes titleItem(String codeValue, String codeMeaning) {
    Attributes item = new Attributes(3);
    item.setString(Tag.CodeValue, VR.SH, codeValue);
    item.setString(Tag.CodingSchemeDesignator, VR.SH, "DCM");
    item.setString(Tag.CodeMeaning, VR.LO, codeMeaning);
    return item;
  }
}
