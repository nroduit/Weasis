/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.viewer2d;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;
import org.dcm4che3.data.VR;
import org.junit.jupiter.api.Test;

class FrameCaptureTest {

  private static Attributes video() {
    Attributes video = new Attributes();
    video.setString(Tag.SOPClassUID, VR.UI, UID.VideoEndoscopicImageStorage);
    video.setString(Tag.SOPInstanceUID, VR.UI, "1.2.3.4");
    video.setString(Tag.PatientID, VR.LO, "P1");
    video.setString(Tag.Modality, VR.CS, "ES");
    video.setString(Tag.SeriesDescription, VR.LO, "Colonoscopy");
    video.setInt(Tag.SeriesNumber, VR.IS, 4);
    video.setString(Tag.BurnedInAnnotation, VR.CS, "YES");
    video.setString(Tag.AcquisitionDate, VR.DA, "20140505");
    video.setString(Tag.ContentDate, VR.DA, "20140505");
    video.setDouble(Tag.WindowCenter, VR.DS, 127.5);
    return video;
  }

  @Test
  void aCaptureNamesTheVideoAndTheFrameItComesFrom() {
    Attributes capture =
        FrameCapture.baseAttributes(video(), UID.MPEG4HP41, "1.9", "1.2.3.4", 251, 8.342);
    Attributes source = capture.getNestedDataset(Tag.SourceImageSequence);
    assertAll(
        () -> assertEquals(UID.SecondaryCaptureImageStorage, capture.getString(Tag.SOPClassUID)),
        () -> assertEquals("P1", capture.getString(Tag.PatientID)),
        () -> assertEquals("ES", capture.getString(Tag.Modality)),
        () -> assertEquals("1.9", capture.getString(Tag.SeriesInstanceUID)),
        () -> assertEquals("Colonoscopy [Frame capture]", capture.getString(Tag.SeriesDescription)),
        () -> assertEquals(3004, capture.getInt(Tag.SeriesNumber, 0)),
        () ->
            assertArrayEquals(
                new String[] {"DERIVED", "SECONDARY"}, capture.getStrings(Tag.ImageType)),
        () -> assertEquals("WSD", capture.getString(Tag.ConversionType)),
        () -> assertEquals("YES", capture.getString(Tag.BurnedInAnnotation)),
        () -> assertFalse(capture.contains(Tag.WindowCenter)),
        () -> assertEquals("01", capture.getString(Tag.LossyImageCompression)),
        () -> assertEquals("ISO_14496_10", capture.getString(Tag.LossyImageCompressionMethod)),
        // The dates of the video stay: the age of the patient is read from them
        () -> assertEquals("20140505", capture.getString(Tag.AcquisitionDate)),
        () -> assertEquals("20140505", capture.getString(Tag.ContentDate)),
        () -> assertTrue(capture.containsValue(Tag.DateOfSecondaryCapture)),
        () ->
            assertEquals(
                UID.VideoEndoscopicImageStorage, source.getString(Tag.ReferencedSOPClassUID)),
        () -> assertEquals("1.2.3.4", source.getString(Tag.ReferencedSOPInstanceUID)),
        () -> assertEquals(251, source.getInt(Tag.ReferencedFrameNumber, 0)),
        () ->
            assertEquals(
                "121322",
                source
                    .getNestedDataset(Tag.PurposeOfReferenceCodeSequence)
                    .getString(Tag.CodeValue)),
        () ->
            assertEquals(
                "Frame 251 of a video, at 8.342 s from its start",
                capture.getString(Tag.DerivationDescription)),
        () -> assertEquals(1, capture.getSequence(Tag.ContributingEquipmentSequence).size()));
  }

  @Test
  void theLossyMethodIsTheOneOfTheHeaderThenOfTheSyntax() {
    Attributes told = new Attributes();
    told.setString(Tag.LossyImageCompressionMethod, VR.CS, "ISO_13818_2");
    assertAll(
        () -> assertEquals("ISO_13818_2", FrameCapture.lossyMethod(told, UID.MPEG4HP41)),
        () ->
            assertEquals("ISO_13818_2", FrameCapture.lossyMethod(new Attributes(), UID.MPEG2MPML)),
        () -> assertEquals("ISO_23008_2", FrameCapture.lossyMethod(new Attributes(), UID.HEVCMP51)),
        () -> assertNull(FrameCapture.lossyMethod(new Attributes(), UID.ExplicitVRLittleEndian)),
        () -> assertNull(FrameCapture.lossyMethod(new Attributes(), null)));
  }

  @Test
  void theTimeIsLeftOutWhenItIsNotKnown() {
    assertEquals("Frame 3 of a video", FrameCapture.derivationText(3, -1));
  }

  @Test
  void theSameFrameGivesTheSameInstance() {
    assertAll(
        () ->
            assertEquals(
                FrameCapture.instanceUid("1.2.3.4", 7), FrameCapture.instanceUid("1.2.3.4", 7)),
        () ->
            assertNotEquals(
                FrameCapture.instanceUid("1.2.3.4", 7), FrameCapture.instanceUid("1.2.3.4", 8)),
        () -> assertEquals(FrameCapture.seriesUid("1.2"), FrameCapture.seriesUid("1.2")),
        () -> assertNotEquals(FrameCapture.seriesUid("1.2"), FrameCapture.seriesUid("1.3")));
  }

  @Test
  void thePixelAspectRatioIsVerticalThenHorizontal() {
    assertAll(
        () -> assertNull(FrameCapture.aspectRatio(1.0, 1.0)),
        () -> assertNull(FrameCapture.aspectRatio(0, 1.0)),
        // MPEG-2 PAL 4:3 on 720 columns: pixels 12/11 wider than high
        () -> assertArrayEquals(new int[] {11, 12}, FrameCapture.aspectRatio(12.0 / 11.0, 1.0)),
        () -> assertArrayEquals(new int[] {4, 3}, FrameCapture.aspectRatio(1.0, 4.0 / 3.0)));
  }
}
