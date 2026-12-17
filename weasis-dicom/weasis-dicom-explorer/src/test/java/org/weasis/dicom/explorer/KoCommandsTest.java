/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import jakarta.json.JsonObject;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Sequence;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;
import org.dcm4che3.data.VR;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.command.CommandModel;
import org.weasis.core.api.command.CommandResult;
import org.weasis.core.api.command.CommandVocabulary;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.MediaSeriesGroupNode;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.dicom.codec.DcmMediaReader;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.TagD.Level;

class KoCommandsTest {

  private static final String STUDY_UID = "1.2.826.0.1.3680043.8.498.1";
  private static final String CT_SERIES = STUDY_UID + ".1";
  private static final String US_SERIES = STUDY_UID + ".2";
  private static final String CT_1 = CT_SERIES + ".1";
  private static final String CT_2 = CT_SERIES + ".2";
  private static final String US_CINE = US_SERIES + ".1";

  private final DicomModel model = loadedStudy();
  private final List<Attributes> loaded = new ArrayList<>();
  private final KoCommands commands = new KoCommands().with(() -> model, (m, ko) -> loaded.add(ko));

  private CommandResult create(String... args) {
    String[] argv = new String[args.length + 1];
    System.arraycopy(args, 0, argv, 0, args.length);
    argv[args.length] = "--json";
    return CommandModel.execute(commands, "create", argv);
  }

  private JsonObject ok(String... args) {
    CommandResult result = create(args);
    assertEquals(CommandResult.OK, result.status(), result.error());
    assertEquals(1, loaded.size());
    return JsonUtil.readObject(result.body());
  }

  private void refused(String expected, String... args) {
    CommandResult result = create(args);
    assertNotEquals(CommandResult.OK, result.status(), result.body());
    assertTrue(
        String.valueOf(result.error()).contains(expected), expected + " in " + result.error());
    assertTrue(loaded.isEmpty(), "nothing is added to the model");
  }

  /** The IMAGE content items of the document, as SOP Instance UID → frames. */
  private static Map<String, int[]> images(Attributes ko) {
    Map<String, int[]> map = new HashMap<>();
    for (Attributes item : ko.getSequence(Tag.ContentSequence)) {
      if ("IMAGE".equals(item.getString(Tag.ValueType))) {
        Attributes sop = item.getNestedDataset(Tag.ReferencedSOPSequence);
        map.put(
            sop.getString(Tag.ReferencedSOPInstanceUID), sop.getInts(Tag.ReferencedFrameNumber));
      }
    }
    return map;
  }

  private static String modifierOf(Attributes ko) {
    for (Attributes item : ko.getSequence(Tag.ContentSequence)) {
      if ("HAS CONCEPT MOD".equals(item.getString(Tag.RelationshipType))) {
        return item.getNestedDataset(Tag.ConceptCodeSequence).getString(Tag.CodeValue);
      }
    }
    return null;
  }

  @Test
  void theNamespaceFollowsTheVocabulary() {
    assertEquals(List.of(), CommandVocabulary.allViolations("ko", new KoCommands()));
    assertEquals(List.of(), CommandVocabulary.resultViolations("ko", new KoCommands()));
  }

  @Test
  void oneTargetIsNeeded() {
    refused("one of --study, --series and --instance", "--title", "113000");
    refused(
        "one of --study, --series and --instance",
        "--study",
        STUDY_UID,
        "--series",
        CT_SERIES,
        "--title",
        "113000");
  }

  @Test
  void anUnknownInstanceIsRefused() {
    refused("Not a loaded image", "--instance", "1.2.3.4.5", "--title", "113000");
  }

  @Test
  void theVideoRenditionTitlesAreRefused() {
    for (String title : List.of("130370", "130371", "130372", "130373")) {
      refused("video rendition", "--study", STUDY_UID, "--title", title);
    }
  }

  @Test
  void aStudyIsSelectedOncePerInstance() {
    JsonObject body = ok("--study", STUDY_UID, "--title", "113004");

    assertEquals("113004", body.getString("title"));
    assertEquals("For Teaching", body.getString("label"));
    assertEquals(STUDY_UID, body.getString("study"));
    // the multiframe cine is three elements in the model, one instance in the document
    assertEquals(3, body.getInt("references"));
    Attributes ko = loaded.getFirst();
    assertEquals(body.getString("object"), ko.getString(Tag.SOPInstanceUID));
    assertEquals(body.getString("series"), ko.getString(Tag.SeriesInstanceUID));
    Map<String, int[]> images = images(ko);
    assertEquals(3, images.size());
    assertNull(images.get(US_CINE), "the whole instance, no frame list");
    assertEquals("For Teaching", ko.getString(Tag.SeriesDescription));
    Sequence evidence = ko.getSequence(Tag.CurrentRequestedProcedureEvidenceSequence);
    assertEquals(1, evidence.size());
    assertEquals(2, evidence.getFirst().getSequence(Tag.ReferencedSeriesSequence).size());
  }

  @Test
  void aSeriesIsSelectedWithItsInstances() {
    JsonObject body =
        ok("--series", CT_SERIES, "--title", "for conference", "--description", "Tumor board");

    assertEquals("113005", body.getString("title"));
    assertEquals(2, body.getInt("references"));
    Attributes ko = loaded.getFirst();
    assertEquals(List.of(CT_1, CT_2).size(), images(ko).size());
    assertEquals("Tumor board", ko.getString(Tag.SeriesDescription));
  }

  @Test
  void aFrameOfAnInstanceIsSelected() {
    JsonObject body = ok("--instance", US_CINE, "--title", "113000", "--frame", "2");

    assertEquals(1, body.getInt("references"));
    assertArrayEquals(new int[] {2}, images(loaded.getFirst()).get(US_CINE));
  }

  @Test
  void aFrameBeyondTheInstanceIsRefused() {
    refused("has 3", "--instance", US_CINE, "--title", "113000", "--frame", "4");
  }

  @Test
  void aFrameNeedsAnInstance() {
    refused("--frame needs --instance", "--study", STUDY_UID, "--title", "113000", "--frame", "1");
  }

  @Test
  void bestInSetTakesItsModifierFromTheTarget() {
    ok("--series", CT_SERIES, "--title", "113013");
    assertEquals("113015", modifierOf(loaded.getFirst()));
  }

  @Test
  void bestInSetOfAStudy() {
    JsonObject body = ok("--study", STUDY_UID, "--title", "Best In Set");
    assertEquals("113014", body.getString("modifier"));
  }

  @Test
  void bestInSetIsRefusedForAnInstance() {
    refused("needs --study or --series", "--instance", CT_1, "--title", "113013");
  }

  @Test
  void qualityIssueTakesAnOptionalReason() {
    JsonObject body =
        ok(
            "--instance",
            CT_1,
            "--title",
            "Quality Issue",
            "--modifier",
            "Inappropriate image processing");
    assertEquals("111219", body.getString("modifier"));
    assertEquals("111219", modifierOf(loaded.getFirst()));
  }

  @Test
  void qualityIssueWithoutReason() {
    JsonObject body = ok("--instance", CT_1, "--title", "113010");
    assertTrue(body.isNull("modifier"));
    assertNull(modifierOf(loaded.getFirst()));
  }

  @Test
  void aModifierOfAnotherGroupIsRefused() {
    refused(
        "Unknown modifier of CID 7011",
        "--instance",
        CT_1,
        "--title",
        "113010",
        "--modifier",
        "113014");
  }

  @Test
  void aTitleWithoutModifierRefusesOne() {
    refused("takes no --modifier", "--instance", CT_1, "--title", "113004", "--modifier", "111219");
  }

  @Test
  void theRejectionTitlesAreRefused() {
    for (String title : List.of("113001", "113037", "113038", "113039")) {
      refused("rejection note", "--study", STUDY_UID, "--title", title);
    }
    refused("withdraws", "--study", STUDY_UID, "--title", "131360");
  }

  @Test
  void theTitlesNeedingOtherContentAreRefused() {
    refused("signature", "--study", STUDY_UID, "--title", "113031");
    refused("complete", "--study", STUDY_UID, "--title", "113032");
    refused("presentation states", "--study", STUDY_UID, "--title", "113022");
    refused("image library", "--study", STUDY_UID, "--title", "131560");
  }

  @Test
  void anUnknownTitleIsRefused() {
    refused("Unknown title", "--study", STUDY_UID, "--title", "Favorites");
  }

  @Test
  void anRtTitleIsAccepted() {
    assertEquals(
        "128190", ok("--study", STUDY_UID, "--title", "Dosimetric Result").getString("title"));
  }

  @Test
  void anUnknownTargetIsRefused() {
    refused("Not a loaded study", "--study", "1.2.3.4.5", "--title", "113000");
  }

  private static DicomModel loadedStudy() {
    DicomModel model = new DicomModel();
    MediaSeriesGroup patient =
        new MediaSeriesGroupNode(
            TagW.PatientPseudoUID, "1.2.826.0.1.3680043.8.498.9", DicomModel.patient.tagView());
    patient.setTag(TagD.get(Tag.PatientID), "P001");
    MediaSeriesGroup study =
        new MediaSeriesGroupNode(TagD.getUID(Level.STUDY), STUDY_UID, DicomModel.study.tagView());
    study.setTag(TagD.get(Tag.StudyInstanceUID), STUDY_UID);
    model.addHierarchyNode(MediaSeriesGroupNode.rootNode, patient);
    model.addHierarchyNode(patient, study);

    DicomSeries ct = series(CT_SERIES, "CT");
    ct.addMedia(image(CT_SERIES, CT_1, UID.CTImageStorage, 1, 0));
    ct.addMedia(image(CT_SERIES, CT_2, UID.CTImageStorage, 1, 0));
    model.addHierarchyNode(study, ct);

    DicomSeries us = series(US_SERIES, "US");
    for (int frame = 0; frame < 3; frame++) {
      us.addMedia(image(US_SERIES, US_CINE, UID.UltrasoundMultiFrameImageStorage, 3, frame));
    }
    model.addHierarchyNode(study, us);
    return model;
  }

  private static DicomSeries series(String uid, String modality) {
    DicomSeries series = new DicomSeries(uid);
    series.setTag(TagD.get(Tag.SeriesInstanceUID), uid);
    series.setTag(TagD.get(Tag.Modality), modality);
    return series;
  }

  /** An element as the loader builds it: one per frame, behind the reader of its file. */
  private static DicomImageElement image(
      String seriesUid, String sopUid, String sopClass, int frames, int frame) {
    Attributes a = new Attributes();
    a.setString(Tag.SOPClassUID, VR.UI, sopClass);
    a.setString(Tag.SOPInstanceUID, VR.UI, sopUid);
    a.setString(Tag.SeriesInstanceUID, VR.UI, seriesUid);
    a.setString(Tag.StudyInstanceUID, VR.UI, STUDY_UID);
    a.setString(Tag.PatientName, VR.PN, "Patient^Test");
    a.setString(Tag.PatientID, VR.LO, "P001");
    if (frames > 1) {
      a.setInt(Tag.NumberOfFrames, VR.IS, frames);
    }
    Map<TagW, Object> tags = new HashMap<>();
    for (int tag : new int[] {Tag.SOPClassUID, Tag.SOPInstanceUID}) {
      tags.put(TagD.get(tag), a.getString(tag));
    }
    DcmMediaReader reader = mock(DcmMediaReader.class);
    when(reader.getMediaFragmentTags(any())).thenReturn(tags);
    when(reader.getTagValue(any())).thenAnswer(inv -> ((TagW) inv.getArgument(0)).getValue(a));
    when(reader.getDicomObject()).thenReturn(a);
    return new DicomImageElement(reader, frame);
  }
}
