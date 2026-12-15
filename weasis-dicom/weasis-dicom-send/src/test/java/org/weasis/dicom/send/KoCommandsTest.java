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
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Sequence;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.VR;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.command.CommandFailure;
import org.weasis.core.api.command.CommandModel;
import org.weasis.core.api.command.CommandResult;
import org.weasis.core.api.command.CommandVocabulary;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.MediaSeriesGroupNode;
import org.weasis.core.api.media.data.TagW;
import org.weasis.dicom.codec.DcmMediaReader;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.TagD.Level;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.pref.node.AbstractDicomNode;
import org.weasis.dicom.explorer.pref.node.DefaultDicomNode;

/** Tests that the {@code ko:create} verb builds a bookmark for a loaded study, headlessly. */
class KoCommandsTest {

  private static final String STUDY_UID = "1.2.826.0.1.3680043.8.498.1";
  private static final String SERIES_UID = "1.2.826.0.1.3680043.8.498.1.1";
  private static final String SOP_UID = "1.2.826.0.1.3680043.8.498.1.1.1";

  @Test
  void theNamespaceFollowsTheVocabulary() {
    assertEquals(List.of(), CommandVocabulary.allViolations("ko", new KoCommands()));
  }

  @Test
  void createBuildsTheBookmarkForAStudy() {
    DicomModel model = loadedStudy();

    CommandResult result =
        CommandModel.execute(
            new KoCommands().with(() -> model),
            "create", // NON-NLS
            new String[] {STUDY_UID, "--title", "113004"});

    assertEquals(CommandResult.OK, result.status(), result.error());
    assertTrue(result.body().contains("\"study\":\"" + STUDY_UID + "\""), result.body());
    assertTrue(result.body().contains("\"title\":\"For Teaching\""), result.body());
    assertTrue(result.body().contains("\"titleValue\":\"113004\""), result.body());
    assertTrue(result.body().contains("\"references\":1"), result.body());
    assertTrue(result.body().contains("\"sent\":false"), result.body());
  }

  @Test
  void createResolvesTitleByMeaning() {
    DicomModel model = loadedStudy();

    CommandResult result =
        CommandModel.execute(
            new KoCommands().with(() -> model),
            "create", // NON-NLS
            new String[] {SERIES_UID, "--title", "For Conference"});

    assertEquals(CommandResult.OK, result.status(), result.error());
    assertTrue(result.body().contains("\"title\":\"For Conference\""), result.body());
    assertTrue(result.body().contains("\"titleValue\":\"113005\""), result.body());
  }

  @Test
  void createRejectsAnUnknownTitleCode() {
    DicomModel model = loadedStudy();

    CommandResult result =
        CommandModel.execute(
            new KoCommands().with(() -> model),
            "create", // NON-NLS
            new String[] {STUDY_UID, "--title", "999999"});

    assertNotEquals(CommandResult.OK, result.status(), String.valueOf(result));
  }

  @Test
  void createRejectsANonPositiveFrame() {
    DicomModel model = loadedStudy();

    CommandResult result =
        CommandModel.execute(
            new KoCommands().with(() -> model),
            "create", // NON-NLS
            new String[] {SOP_UID, "--frame", "0", "--title", "113004"});

    assertNotEquals(CommandResult.OK, result.status(), String.valueOf(result));
  }

  @Test
  void createRejectsAFrameBeyondTheNumberOfFrames() {
    DicomModel model = loadedStudy(2);

    CommandResult result =
        CommandModel.execute(
            new KoCommands().with(() -> model),
            "create", // NON-NLS
            new String[] {SOP_UID, "--frame", "3", "--title", "113004"});

    assertNotEquals(CommandResult.OK, result.status(), String.valueOf(result));
  }

  @Test
  void createAcceptsFramesWithinTheNumberOfFrames() {
    DicomModel model = loadedStudy(2);

    for (String frame : new String[] {"1", "2"}) {
      CommandResult result =
          CommandModel.execute(
              new KoCommands().with(() -> model),
              "create", // NON-NLS
              new String[] {SOP_UID, "--frame", frame, "--title", "113004"});
      assertEquals(CommandResult.OK, result.status(), result.error());
    }
  }

  @Test
  void createProducesAKosReferencingTheSelectedFrame() {
    DicomModel model = loadedStudy(2);

    CommandResult result =
        CommandModel.execute(
            new KoCommands().with(() -> model),
            "create", // NON-NLS
            new String[] {SOP_UID, "--frame", "2", "--title", "113004"});
    assertEquals(CommandResult.OK, result.status(), result.error());

    // The command path resolves the SOP target with its frame; the KO it builds must reference
    // that frame through the IMAGE content item's Referenced SOP Sequence (PS3.3 C.17.3, Image
    // Reference Macro).
    KoCommands.Create create = new KoCommands.Create();
    create.target = SOP_UID;
    create.frame = 2;
    KoCommands.Resolution resolution = create.sopResolution(model);
    Attributes ko =
        KoCommands.Create.buildDocument(
            resolution, new String[] {"113004", "For Teaching"}, null);

    Sequence content = ko.getSequence(Tag.ContentSequence);
    assertEquals(1, content.size());
    assertEquals("IMAGE", content.get(0).getString(Tag.ValueType));
    Attributes referenced = content.get(0).getNestedDataset(Tag.ReferencedSOPSequence);
    assertEquals(2, referenced.getInt(Tag.ReferencedFrameNumber, -1));
  }

  @Test
  void createResolvesTheCompleteCid7010TitleList() {
    DicomModel model = loadedStudy();

    for (String title : new String[] {"113000", "113018", "For Printing"}) {
      CommandResult result =
          CommandModel.execute(
              new KoCommands().with(() -> model),
              "create", // NON-NLS
              new String[] {STUDY_UID, "--title", title});
      assertEquals(CommandResult.OK, result.status(), result.error());
    }
  }

  @Test
  void createBuildsBestInSetForAStudy() {
    DicomModel model = loadedStudy();

    CommandResult result =
        CommandModel.execute(
            new KoCommands().with(() -> model),
            "create", // NON-NLS
            new String[] {STUDY_UID, "--title", "113013"});

    assertEquals(CommandResult.OK, result.status(), result.error());
    assertTrue(result.body().contains("\"titleValue\":\"113013\""), result.body());
  }

  @Test
  void bestInSetTitleDerivesTheModifierFromTheTargetScope() {
    record Scope(String scope, String codeValue, String codeMeaning) {}
    for (Scope scope :
        List.of(
            new Scope("study", "113014", "Study"),
            new Scope("series", "113015", "Series"))) {
      KoCommands.Resolution resolution =
          new KoCommands.Resolution(
              null,
              STUDY_UID,
              referenceHeader(),
              scope.scope(),
              List.of(
                  new KoBuilder.Reference(
                      STUDY_UID, SERIES_UID, "1.2.840.10008.5.1.4.1.1.2", SOP_UID, null)));

      // The modifier now resolves in resolveModifier; buildDocument only writes the resolved pair.
      String[] modifier = new KoCommands.Create().resolveModifier("113013", scope.scope());
      Attributes ko =
          KoCommands.Create.buildDocument(
              resolution, new String[] {"113013", "Best In Set"}, modifier);

      Sequence content = ko.getSequence(Tag.ContentSequence);
      assertEquals(2, content.size());
      Attributes code = content.get(0).getNestedDataset(Tag.ConceptCodeSequence);
      assertEquals(scope.codeValue(), code.getString(Tag.CodeValue));
      assertEquals(scope.codeMeaning(), code.getString(Tag.CodeMeaning));
    }
  }

  @Test
  void bestInSetTitleRejectsASingleInstanceTarget() {
    // Best In Set has no CID 7012 value for a single instance: the modifier is derived from the
    // target scope and a "sop" target is rejected instead of guessed (PS3.16 CID 7012).
    assertThrows(
        IllegalArgumentException.class,
        () -> new KoCommands.Create().resolveModifier("113013", "sop"));
  }

  @Test
  void createRejectsBestInSetForASopTarget() {
    DicomModel model = loadedStudy();

    CommandResult result =
        CommandModel.execute(
            new KoCommands().with(() -> model),
            "create", // NON-NLS
            new String[] {SOP_UID, "--title", "113013"});

    assertNotEquals(CommandResult.OK, result.status(), String.valueOf(result));
  }

  @Test
  void createRejectsTitlesWhoseContentTheCommandDoesNotBuild() {
    DicomModel model = loadedStudy();

    for (String title :
        new String[] {"113022", "113031", "113032", "113033", "113034", "113035", "131560"}) {
      CommandResult result =
          CommandModel.execute(
              new KoCommands().with(() -> model),
              "create", // NON-NLS
              new String[] {STUDY_UID, "--title", title});
      assertNotEquals(CommandResult.OK, result.status(), String.valueOf(result));
      // The command names the title it cannot build, not a generic failure: the builder rejects
      // these too, so the friendly usage error is what proves the command's own eligibility map.
      assertTrue(result.error().contains("is not supported by this command"), result.error());
    }
  }

  @Test
  void createStillResolvesTheUnsignedCounterpartsOfRejectedTitles() {
    DicomModel model = loadedStudy();

    for (String title : new String[] {"113030", "113004", "113000"}) {
      CommandResult result =
          CommandModel.execute(
              new KoCommands().with(() -> model),
              "create", // NON-NLS
              new String[] {STUDY_UID, "--title", title});
      assertEquals(CommandResult.OK, result.status(), result.error());
    }
  }

  @Test
  void nonBestInSetTitlePassesNoModifier() {
    KoCommands.Resolution resolution =
        new KoCommands.Resolution(
            null,
            STUDY_UID,
            referenceHeader(),
            "study",
            List.of(
                new KoBuilder.Reference(
                    STUDY_UID, SERIES_UID, "1.2.840.10008.5.1.4.1.1.2", SOP_UID, null)));

    Attributes ko =
        KoCommands.Create.buildDocument(
            resolution, new String[] {"113004", "For Teaching"}, null);

    Sequence content = ko.getSequence(Tag.ContentSequence);
    assertEquals(1, content.size());
    assertEquals("IMAGE", content.get(0).getString(Tag.ValueType));
  }

  @Test
  void createBuildsAQualityTitleWithAModifierCode() {
    DicomModel model = loadedStudy();

    CommandResult result =
        CommandModel.execute(
            new KoCommands().with(() -> model),
            "create", // NON-NLS
            new String[] {STUDY_UID, "--title", "113010", "--modifier", "111219"});

    assertEquals(CommandResult.OK, result.status(), result.error());
    assertTrue(result.body().contains("\"titleValue\":\"113010\""), result.body());
  }

  @Test
  void createBuildsAQualityTitleWithAModifierMeaning() {
    DicomModel model = loadedStudy();

    CommandResult result =
        CommandModel.execute(
            new KoCommands().with(() -> model),
            "create", // NON-NLS
            new String[] {STUDY_UID, "--title", "113001", "--modifier", "Other failure"});

    assertEquals(CommandResult.OK, result.status(), result.error());
    assertTrue(result.body().contains("\"titleValue\":\"113001\""), result.body());
  }

  @Test
  void rejectedForQualityReasonsWithoutAModifierFails() {
    // Rejected for Quality Reasons (113001) requires the CID 7011 reason (IHE RAD-66); the
    // command refuses it without --modifier.
    DicomModel model = loadedStudy();

    CommandResult result =
        CommandModel.execute(
            new KoCommands().with(() -> model),
            "create", // NON-NLS
            new String[] {STUDY_UID, "--title", "113001"});

    assertNotEquals(CommandResult.OK, result.status(), String.valueOf(result));
    assertTrue(result.error().contains("requires --modifier"), result.error());
  }

  @Test
  void qualityIssueWithoutAModifierBuildsAndEmitsNoModifier() {
    // Quality Issue (113010) keeps the Document Title Modifier User-optional (TID 2010): the
    // command accepts 113010 without --modifier and the built document carries no modifier item.
    DicomModel model = loadedStudy();

    CommandResult result =
        CommandModel.execute(
            new KoCommands().with(() -> model),
            "create", // NON-NLS
            new String[] {STUDY_UID, "--title", "113010"});
    assertEquals(CommandResult.OK, result.status(), result.error());

    String[] modifier = new KoCommands.Create().resolveModifier("113010", "study");
    Attributes ko =
        KoCommands.Create.buildDocument(
            studyResolution(), new String[] {"113010", "Quality Issue"}, modifier);
    Sequence content = ko.getSequence(Tag.ContentSequence);
    assertEquals(1, content.size());
    assertEquals("IMAGE", content.get(0).getString(Tag.ValueType));
  }

  @Test
  void modifierOnANonQualityTitleFails() {
    DicomModel model = loadedStudy();

    CommandResult result =
        CommandModel.execute(
            new KoCommands().with(() -> model),
            "create", // NON-NLS
            new String[] {STUDY_UID, "--title", "113000", "--modifier", "111219"});

    assertNotEquals(CommandResult.OK, result.status(), String.valueOf(result));
    assertTrue(
        result.error().contains("only valid with --title 113001 or 113010"), result.error());
  }

  @Test
  void unknownModifierCodeFails() {
    DicomModel model = loadedStudy();

    CommandResult result =
        CommandModel.execute(
            new KoCommands().with(() -> model),
            "create", // NON-NLS
            new String[] {STUDY_UID, "--title", "113010", "--modifier", "999999"});

    assertNotEquals(CommandResult.OK, result.status(), String.valueOf(result));
    assertTrue(result.error().contains("is a CID 7011 code"), result.error());
  }

  @Test
  void bestInSetRejectsAnExplicitModifier() {
    DicomModel model = loadedStudy();

    CommandResult result =
        CommandModel.execute(
            new KoCommands().with(() -> model),
            "create", // NON-NLS
            new String[] {STUDY_UID, "--title", "113013", "--modifier", "111219"});

    assertNotEquals(CommandResult.OK, result.status(), String.valueOf(result));
    assertTrue(result.error().contains("not used with Best In Set"), result.error());
  }

  @Test
  void qualityTitleModifierIsEmittedBeforeTheImages() {
    KoCommands.Create create = new KoCommands.Create();
    create.modifier = "111219";

    String[] modifier = create.resolveModifier("113010", "study");
    Attributes ko =
        KoCommands.Create.buildDocument(
            studyResolution(), new String[] {"113010", "Quality Issue"}, modifier);

    Sequence content = ko.getSequence(Tag.ContentSequence);
    assertEquals(2, content.size());
    Attributes item = content.get(0);
    assertEquals("HAS CONCEPT MOD", item.getString(Tag.RelationshipType));
    Attributes code = item.getNestedDataset(Tag.ConceptCodeSequence);
    assertEquals("111219", code.getString(Tag.CodeValue));
    assertEquals("Inappropriate image processing", code.getString(Tag.CodeMeaning));
  }

  @Test
  void destinationNodeReturnsTheSavedNodeById() {
    DefaultDicomNode first = node("PACS-A", "WEASIS", "localhost", 104);
    DefaultDicomNode second = node("PACS-B", "REMOTE", "remote-host", 104);
    first.setId("first-id");
    List<AbstractDicomNode> nodes = List.of(first, second);

    assertEquals(first, KoCommands.Create.destinationNode(nodes, "first-id"));
  }

  @Test
  void destinationNodeReturnsTheSavedNodeByDescription() {
    DefaultDicomNode first = node("PACS-A", "WEASIS", "localhost", 104);
    DefaultDicomNode second = node("PACS-B", "REMOTE", "remote-host", 104);
    List<AbstractDicomNode> nodes = List.of(first, second);

    assertEquals(second, KoCommands.Create.destinationNode(nodes, "PACS-B"));
  }

  @Test
  void destinationNodeFallsBackToTheFirstStorageNodeWithoutASelection() {
    DefaultDicomNode first = node("PACS-A", "WEASIS", "localhost", 104);
    DefaultDicomNode second = node("PACS-B", "REMOTE", "remote-host", 104);
    List<AbstractDicomNode> nodes = List.of(first, second);

    assertEquals(first, KoCommands.Create.destinationNode(nodes, null));
  }

  @Test
  void destinationNodeRejectsASelectionThatNamesNoConfiguredNode() {
    DefaultDicomNode node = node("PACS-A", "WEASIS", "localhost", 104);
    List<AbstractDicomNode> nodes = List.of(node);

    assertThrows(
        CommandFailure.class,
        () -> KoCommands.Create.destinationNode(nodes, "removed-node"));
  }

  private static DefaultDicomNode node(String description, String aeTitle, String host, int port) {
    return new DefaultDicomNode(
        description, aeTitle, host, port, AbstractDicomNode.UsageType.STORAGE);
  }

  private static KoCommands.Resolution studyResolution() {
    return new KoCommands.Resolution(
        null,
        STUDY_UID,
        referenceHeader(),
        "study",
        List.of(
            new KoBuilder.Reference(
                STUDY_UID, SERIES_UID, "1.2.840.10008.5.1.4.1.1.2", SOP_UID, null)));
  }

  private static DicomModel loadedStudy() {
    return loadedStudy(1);
  }

  private static DicomModel loadedStudy(int numberOfFrames) {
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

    DicomSeries series = new DicomSeries(SERIES_UID);
    series.setTag(TagD.get(Tag.SeriesInstanceUID), SERIES_UID);
    series.setTag(TagD.get(Tag.Modality), "CT");
    series.addMedia(image(SERIES_UID, SOP_UID, numberOfFrames));
    model.addHierarchyNode(study, series);
    return model;
  }

  /** The header attributes a KO reference reads from the instance. */
  private static Attributes referenceHeader() {
    Attributes a = new Attributes();
    a.setString(Tag.SOPClassUID, VR.UI, "1.2.840.10008.5.1.4.1.1.2");
    a.setString(Tag.SOPInstanceUID, VR.UI, SOP_UID);
    a.setString(Tag.SeriesInstanceUID, VR.UI, SERIES_UID);
    a.setString(Tag.StudyInstanceUID, VR.UI, STUDY_UID);
    a.setString(Tag.PatientName, VR.PN, "Patient^Test");
    a.setString(Tag.PatientID, VR.LO, "P001");
    return a;
  }

  /** An image as the loader builds it: the tags a KO reference needs, behind a reader. */
  private static DicomImageElement image(String seriesUid, String sopUid, int numberOfFrames) {
    Attributes a = referenceHeader();
    a.setString(Tag.SOPInstanceUID, VR.UI, sopUid);
    if (numberOfFrames > 1) {
      a.setInt(Tag.NumberOfFrames, VR.IS, numberOfFrames);
    }
    Map<TagW, Object> tags = new HashMap<>();
    for (int tag : new int[] {Tag.SOPClassUID, Tag.SOPInstanceUID}) {
      tags.put(TagD.get(tag), a.getString(tag));
    }
    DcmMediaReader reader = mock(DcmMediaReader.class);
    when(reader.getMediaFragmentTags(any())).thenReturn(tags);
    when(reader.getTagValue(any())).thenAnswer(inv -> ((TagW) inv.getArgument(0)).getValue(a));
    when(reader.getDicomObject()).thenReturn(a);
    return new DicomImageElement(reader, 0);
  }
}
