/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.sr;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.net.URISyntaxException;
import java.util.HashMap;
import java.util.Map;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;
import org.dcm4che3.data.VR;
import org.dcm4che3.util.UIDUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.MediaSeriesGroupNode;
import org.weasis.core.api.media.data.TagW;
import org.weasis.dicom.codec.DcmMediaReader;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.DicomMediaIO;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.HiddenSpecialElement;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.TagD.Level;
import org.weasis.dicom.explorer.DicomModel;

/** The images an SR link opens for an RT Dose whose plan and structure set are not loaded. */
@DisplayNameGeneration(ReplaceUnderscores.class)
class SRViewTest {

  private static final String FRAME = "1.2.3.1";
  private static final String OTHER_FRAME = "1.2.3.2";

  private final DicomModel model = new DicomModel();
  private MediaSeriesGroup patient;
  private MediaSeriesGroup doseStudy;

  @BeforeEach
  void setUp() {
    patient =
        new MediaSeriesGroupNode(
            TagW.PatientPseudoUID, UIDUtils.createUID(), DicomModel.patient.tagView());
    model.addHierarchyNode(MediaSeriesGroupNode.rootNode, patient);
    doseStudy = addStudy();
  }

  @Test
  void a_dose_opens_the_image_series_of_its_frame_of_reference() throws URISyntaxException {
    addCt(doseStudy, OTHER_FRAME);
    DicomSeries planningCt = addCt(doseStudy, FRAME);

    assertSame(planningCt, SRView.findSeriesSharingFrameOfReference(model, doseStudy, dose(FRAME)));
  }

  @Test
  void the_study_of_the_dose_comes_before_the_other_studies() throws URISyntaxException {
    MediaSeriesGroup otherStudy = addStudy();
    DicomSeries otherCt = addCt(otherStudy, FRAME);
    assertSame(otherCt, SRView.findSeriesSharingFrameOfReference(model, doseStudy, dose(FRAME)));

    DicomSeries planningCt = addCt(doseStudy, FRAME);
    assertSame(planningCt, SRView.findSeriesSharingFrameOfReference(model, doseStudy, dose(FRAME)));
  }

  @Test
  void nothing_opens_without_a_common_frame_of_reference() throws URISyntaxException {
    addCt(doseStudy, OTHER_FRAME);

    assertNull(SRView.findSeriesSharingFrameOfReference(model, doseStudy, dose(FRAME)));
    assertNull(SRView.findSeriesSharingFrameOfReference(model, doseStudy, dose(null)));
    assertNull(SRView.findSeriesSharingFrameOfReference(model, null, dose(FRAME)));
  }

  private static HiddenSpecialElement dose(String frame) throws URISyntaxException {
    Attributes a = new Attributes();
    a.setString(Tag.SOPClassUID, VR.UI, UID.RTDoseStorage);
    a.setString(Tag.SOPInstanceUID, VR.UI, UIDUtils.createUID());
    a.setString(Tag.Modality, VR.CS, "RTDOSE");
    if (frame != null) {
      a.setString(Tag.FrameOfReferenceUID, VR.UI, frame);
    }
    HiddenSpecialElement element = mock(HiddenSpecialElement.class);
    DicomMediaIO reader = new DicomMediaIO(a);
    when(element.getMediaReader()).thenReturn(reader);
    return element;
  }

  private MediaSeriesGroup addStudy() {
    MediaSeriesGroup study =
        new MediaSeriesGroupNode(
            TagD.getUID(Level.STUDY), UIDUtils.createUID(), DicomModel.study.tagView());
    model.addHierarchyNode(patient, study);
    return study;
  }

  private DicomSeries addCt(MediaSeriesGroup study, String frame) {
    String uid = UIDUtils.createUID();
    Attributes a = new Attributes();
    a.setString(Tag.SOPInstanceUID, VR.UI, uid + ".1");
    a.setString(Tag.FrameOfReferenceUID, VR.UI, frame);
    a.setInt(Tag.InstanceNumber, VR.IS, 1);
    a.setInt(Tag.Rows, VR.US, 16);
    a.setInt(Tag.Columns, VR.US, 16);
    a.setDouble(Tag.ImageOrientationPatient, VR.DS, 1, 0, 0, 0, 1, 0);
    a.setDouble(Tag.ImagePositionPatient, VR.DS, 0, 0, 0);
    a.setDouble(Tag.PixelSpacing, VR.DS, 1, 1);
    DicomSeries series = new DicomSeries(uid);
    series.setTag(TagD.get(Tag.SeriesInstanceUID), uid);
    series.setTag(TagD.get(Tag.Modality), "CT");
    series.addMedia(image(a));
    model.addHierarchyNode(study, series);
    return series;
  }

  private static DicomImageElement image(Attributes a) {
    Map<TagW, Object> tags = new HashMap<>();
    for (int tag : a.tags()) {
      TagW key = TagD.get(tag);
      Object value = key == null ? null : key.getValue(a);
      if (value != null) {
        tags.put(key, value);
      }
    }
    DcmMediaReader reader = mock(DcmMediaReader.class);
    when(reader.getMediaFragmentTags(any())).thenReturn(tags);
    when(reader.getTagValue(any())).thenAnswer(inv -> ((TagW) inv.getArgument(0)).getValue(a));
    when(reader.getDicomObject()).thenReturn(a);
    return new DicomImageElement(reader, 0);
  }
}
