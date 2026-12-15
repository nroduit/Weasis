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
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.dcm4che3.data.Attributes;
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

    DicomSeries series = new DicomSeries(SERIES_UID);
    series.setTag(TagD.get(Tag.SeriesInstanceUID), SERIES_UID);
    series.setTag(TagD.get(Tag.Modality), "CT");
    series.addMedia(image(SERIES_UID, "1.2.826.0.1.3680043.8.498.1.1.1"));
    model.addHierarchyNode(study, series);
    return model;
  }

  /** An image as the loader builds it: the tags a KO reference needs, behind a reader. */
  private static DicomImageElement image(String seriesUid, String sopUid) {
    Attributes a = new Attributes();
    a.setString(Tag.SOPClassUID, VR.UI, "1.2.840.10008.5.1.4.1.1.2");
    a.setString(Tag.SOPInstanceUID, VR.UI, sopUid);
    a.setString(Tag.SeriesInstanceUID, VR.UI, seriesUid);
    a.setString(Tag.StudyInstanceUID, VR.UI, STUDY_UID);
    a.setString(Tag.PatientName, VR.PN, "Patient^Test");
    a.setString(Tag.PatientID, VR.LO, "P001");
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
