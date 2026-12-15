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

      Attributes ko =
          KoCommands.Create.buildDocument(resolution, new String[] {"113013", "Best In Set"});

      Sequence content = ko.getSequence(Tag.ContentSequence);
      assertEquals(2, content.size());
      Attributes code = content.get(0).getNestedDataset(Tag.ConceptCodeSequence);
      assertEquals(scope.codeValue(), code.getString(Tag.CodeValue));
      assertEquals(scope.codeMeaning(), code.getString(Tag.CodeMeaning));
    }
  }

  @Test
  void bestInSetTitleRejectsASingleInstanceTarget() {
    KoCommands.Resolution resolution =
        new KoCommands.Resolution(
            null,
            STUDY_UID,
            referenceHeader(),
            "sop",
            List.of(
                new KoBuilder.Reference(
                    STUDY_UID, SERIES_UID, "1.2.840.10008.5.1.4.1.1.2", SOP_UID, null)));

    assertThrows(
        IllegalArgumentException.class,
        () -> KoCommands.Create.buildDocument(resolution, new String[] {"113013", "Best In Set"}));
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

    for (String title : new String[] {"131560", "113031", "113001"}) {
      CommandResult result =
          CommandModel.execute(
              new KoCommands().with(() -> model),
              "create", // NON-NLS
              new String[] {STUDY_UID, "--title", title});
      assertNotEquals(CommandResult.OK, result.status(), String.valueOf(result));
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
        KoCommands.Create.buildDocument(resolution, new String[] {"113004", "For Teaching"});

    Sequence content = ko.getSequence(Tag.ContentSequence);
    assertEquals(1, content.size());
    assertEquals("IMAGE", content.get(0).getString(Tag.ValueType));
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
