/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.codec.vps;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.color.ColorSpace;
import java.awt.color.ICC_Profile;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Date;
import java.util.List;
import java.util.Set;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Sequence;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;
import org.dcm4che3.data.VR;
import org.dcm4che3.io.DicomInputStream;
import org.dcm4che3.io.DicomOutputStream;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.weasis.core.api.image.op.ByteLutCollection;
import org.weasis.dicom.codec.vps.MprPresentation.Display;
import org.weasis.dicom.codec.vps.MprPresentation.Payload;
import org.weasis.dicom.codec.vps.MprPresentation.Projection;
import org.weasis.dicom.codec.vps.MprPresentationIO.Author;
import org.weasis.dicom.codec.vps.MprPresentationIO.Content;
import org.weasis.dicom.codec.vps.VolumeInput.Instance;
import org.weasis.dicom.codec.vps.VolumetricAnnotation.Type;
import org.weasis.opencv.op.lut.ByteLut;
import org.weasis.opencv.op.lut.ColorLut;
import org.weasis.opencv.op.lut.colormap.ColorMap;

class MprPresentationIOTest {

  private static final Author AUTHOR =
      new Author("Doe^Jane", "Weasis", "5.0", "a-long-station-name", new Date(1_798_000_000_000L));

  private static MprPresentation view(double slab, Payload payload) {
    return new MprPresentation(
        "Hanche gauche, étape 2",
        "1.2.9",
        "1.2.3",
        new VolumeInput(
            "1.2.4",
            List.of(
                new Instance(UID.EnhancedCTImageStorage, "1.2.4.1", new int[] {1, 2, 3}),
                new Instance(UID.EnhancedCTImageStorage, "1.2.4.2", null))),
        new MprViewGeometry(
            new Vector3d(-120.25, 30.5, 400.125),
            new Vector3d(1, 0, 0),
            new Vector3d(0, 0.6, -0.8),
            240.5,
            180.25,
            slab),
        slab > 0 ? Projection.AVERAGE_IP : null,
        new Display(400.0, 40.0, "SIGMOID", true),
        List.of(
            new VolumetricAnnotation(
                Type.POLYLINE,
                List.of(new Vector3d(1, 2, 3), new Vector3d(4, 5, 6.5)),
                "Length: 5.4 mm",
                true),
            new VolumetricAnnotation(Type.POINT, List.of(new Vector3d(7, 8, 9)), null, true)),
        payload);
  }

  private static Attributes source() {
    Attributes source = new Attributes();
    source.setString(Tag.PatientID, VR.LO, "P1");
    source.setString(Tag.PatientName, VR.PN, "Test^Volume");
    source.setString(Tag.StudyInstanceUID, VR.UI, "1.2");
    source.setString(Tag.SeriesInstanceUID, VR.UI, "1.2.4");
    source.setString(Tag.KVP, VR.DS, "120");
    return source;
  }

  /** Through the bytes of a file, as another application reads it. */
  private static Attributes file(Attributes dataset) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (DicomOutputStream out = new DicomOutputStream(bytes, UID.ExplicitVRLittleEndian)) {
      out.writeDataset(dataset.createFileMetaInformation(UID.ExplicitVRLittleEndian), dataset);
    }
    try (DicomInputStream in =
        new DicomInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
      return in.readDataset();
    }
  }

  @Test
  void aViewComesBackFromItsFile() throws IOException {
    MprPresentation saved = view(5, new Payload("{\"mpr\":{}}", "<presentation/>"));
    Attributes pr = file(MprPresentationIO.write(saved, source(), "1.2.5", 2, AUTHOR));
    Content content = MprPresentationIO.read(pr);
    MprPresentation read = content.presentation();
    assertAll(
        () -> assertEquals(Set.of(), content.unapplied()),
        () -> assertEquals(saved.name(), read.name()),
        () -> assertEquals(saved.collectionUID(), read.collectionUID()),
        () -> assertEquals(saved.frameOfReferenceUID(), read.frameOfReferenceUID()),
        () -> assertEquals(saved.geometry(), read.geometry()),
        () -> assertEquals(saved.projection(), read.projection()),
        () -> assertEquals(saved.display(), read.display()),
        () -> assertEquals(saved.annotations(), read.annotations()),
        () -> assertEquals(saved.payload(), read.payload()),
        () -> assertEquals("1.2.4", read.input().seriesInstanceUID()),
        () -> assertArrayEquals(new int[] {1, 2, 3}, read.input().instances().get(0).frames()),
        () -> assertNull(read.input().instances().get(1).frames()));
  }

  @Test
  void theObjectHoldsWhatTheStandardRequires() throws IOException {
    Attributes pr = file(MprPresentationIO.write(view(0, null), source(), "1.2.5", 1, AUTHOR));
    for (int tag :
        new int[] {
          Tag.SOPClassUID,
          Tag.SOPInstanceUID,
          Tag.Modality,
          Tag.SeriesInstanceUID,
          Tag.StudyInstanceUID,
          Tag.FrameOfReferenceUID,
          Tag.Manufacturer,
          Tag.ManufacturerModelName,
          Tag.DeviceSerialNumber,
          Tag.SoftwareVersions,
          Tag.InstanceNumber,
          Tag.ContentLabel,
          Tag.PresentationCreationDate,
          Tag.PresentationCreationTime,
          Tag.VolumetricPresentationInputSetSequence,
          Tag.VolumetricPresentationStateInputSequence,
          Tag.GlobalCrop,
          Tag.AnatomicRegionSequence,
          Tag.MultiPlanarReconstructionStyle,
          Tag.MPRThicknessType,
          Tag.MPRTopLeftHandCorner,
          Tag.MPRViewWidthDirection,
          Tag.MPRViewWidth,
          Tag.MPRViewHeightDirection,
          Tag.MPRViewHeight,
          Tag.PixelPresentation,
          Tag.PresentationLUTShape,
          Tag.ReferencedSeriesSequence,
          Tag.GraphicLayerSequence
        }) {
      assertTrue(pr.containsValue(tag), () -> "missing " + Integer.toHexString(tag));
    }
    // part of no module of this object: an IOD validator reports them
    for (int tag : new int[] {Tag.ContentDate, Tag.ContentTime, Tag.ViewModifierCodeSequence}) {
      assertFalse(pr.contains(tag), () -> "unexpected " + Integer.toHexString(tag));
    }
    Attributes text =
        pr.getNestedDataset(Tag.VolumetricAnnotationSequence)
            .getNestedDataset(Tag.TextObjectSequence);
    assertFalse(text.contains(Tag.BoundingBoxAnnotationUnits), "always fractions of the view");
    // type 2: present, with or without a value
    for (int tag :
        new int[] {
          Tag.PositionReferenceIndicator,
          Tag.ViewCodeSequence,
          Tag.ImageLaterality,
          Tag.ContentDescription,
          Tag.ContentCreatorName
        }) {
      assertTrue(pr.contains(tag), () -> "missing " + Integer.toHexString(tag));
    }
    Attributes input = pr.getNestedDataset(Tag.VolumetricPresentationStateInputSequence);
    assertAll(
        () -> assertEquals("PR", pr.getString(Tag.Modality)),
        () -> assertEquals("THIN", pr.getString(Tag.MPRThicknessType)),
        () -> assertFalse(pr.contains(Tag.MPRSlabThickness)),
        () -> assertFalse(input.contains(Tag.RenderingMethod)),
        () -> assertEquals("HANCHE_GAUCHE_ET", pr.getString(Tag.ContentLabel)),
        () -> assertEquals("a-long-station-n", pr.getString(Tag.StationName)),
        () -> assertEquals("P1", pr.getString(Tag.PatientID)),
        () -> assertFalse(pr.contains(Tag.KVP)),
        () -> assertFalse(pr.contains(MprPresentationIO.PRIVATE_CREATOR_TAG)));
  }

  private static MprPresentation colored(boolean inverse, ColorMap map) {
    MprPresentation view = view(0, null);
    return new MprPresentation(
        view.name(),
        view.collectionUID(),
        view.frameOfReferenceUID(),
        view.input(),
        view.geometry(),
        view.projection(),
        new Display(400.0, 40.0, "LINEAR", inverse, map),
        view.annotations(),
        view.payload());
  }

  private static ColorMap hue() {
    return ColorMap.fromByteLut(ColorLut.HUE.getByteLut());
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void aColorMapComesBackFromItsPalette(boolean inverse) throws IOException {
    MprPresentation saved = colored(inverse, hue());
    Attributes pr = file(MprPresentationIO.write(saved, source(), "1.2.5", 1, AUTHOR));
    Content content = MprPresentationIO.read(pr);
    Display read = content.presentation().display();
    byte[][] hue = ColorLut.HUE.getByteLut().lutTable();
    assertAll(
        () -> assertEquals(Set.of(), content.unapplied()),
        () -> assertArrayEquals(inverse ? ByteLutCollection.invert(hue) : hue, read.palette()),
        () -> assertFalse(read.inverse(), "the palette is written as it is shown"),
        () -> assertTrue(read.hasColorsOf(saved.display())),
        () -> assertFalse(read.hasColorsOf(colored(!inverse, hue()).display())),
        () -> assertEquals(400.0, read.window()),
        () -> assertEquals(saved.name(), read.colorMap().name()));
  }

  @Test
  void aStateInColorsHoldsWhatTheStandardRequires() throws IOException {
    Attributes pr =
        file(MprPresentationIO.write(colored(false, hue()), source(), "1.2.5", 1, AUTHOR));
    Attributes component =
        pr.getNestedDataset(Tag.PresentationStateClassificationComponentSequence);
    assertAll(
        () ->
            assertEquals(
                UID.CompositingPlanarMPRVolumetricPresentationStateStorage,
                pr.getString(Tag.SOPClassUID)),
        () -> assertEquals("TRUE_COLOR", pr.getString(Tag.PixelPresentation)),
        () -> assertFalse(pr.contains(Tag.PresentationLUTShape), "only for gray levels"),
        () -> assertTrue(pr.contains(Tag.PresentationStateCompositorComponentSequence)),
        () -> assertFalse(pr.containsValue(Tag.PresentationStateCompositorComponentSequence)),
        () -> assertTrue(pr.containsValue(Tag.ICCProfile)),
        () -> assertEquals("SRGB", pr.getString(Tag.ColorSpace)),
        () -> assertEquals("ONE_TO_RGBA", component.getString(Tag.ComponentType)),
        () -> assertEquals("TABLE", component.getString(Tag.RGBLUTTransferFunction)),
        () ->
            assertEquals(
                1,
                component
                    .getNestedDataset(Tag.ComponentInputSequence)
                    .getInt(Tag.VolumetricPresentationInputIndex, 0)),
        () ->
            assertArrayEquals(
                new int[] {256, 0, 8}, component.getInts(Tag.RedPaletteColorLookupTableDescriptor)),
        () ->
            assertArrayEquals(
                ColorLut.HUE.getByteLut().lutTable()[2],
                component.getBytes(Tag.RedPaletteColorLookupTableData)));
  }

  @Test
  void aMapOfGrayLevelsIsNoColorMap() {
    Display gray = new Display(400.0, 40.0, null, true, ColorMap.fromByteLut(gray()));
    Attributes pr =
        MprPresentationIO.write(colored(true, gray.colorMap()), source(), "1", 1, AUTHOR);
    assertAll(
        () -> assertNull(gray.colorMap()),
        () ->
            assertEquals(
                UID.GrayscalePlanarMPRVolumetricPresentationStateStorage,
                pr.getString(Tag.SOPClassUID)),
        () -> assertEquals("INVERSE", pr.getString(Tag.PresentationLUTShape)));
  }

  private static ByteLut gray() {
    return ColorLut.GRAY.getByteLut();
  }

  @Test
  void colorsThatNeedMoreThanOnePaletteAreReported() {
    Attributes several = MprPresentationIO.write(colored(false, hue()), source(), "1", 1, AUTHOR);
    Sequence components = several.getSequence(Tag.PresentationStateClassificationComponentSequence);
    components.add(new Attributes(components.getFirst()));

    Attributes otherInput =
        MprPresentationIO.write(colored(false, hue()), source(), "1", 1, AUTHOR);
    otherInput
        .getNestedDataset(Tag.PresentationStateClassificationComponentSequence)
        .getNestedDataset(Tag.ComponentInputSequence)
        .setInt(Tag.VolumetricPresentationInputIndex, VR.US, 2);

    Attributes noTable = MprPresentationIO.write(colored(false, hue()), source(), "1", 1, AUTHOR);
    noTable
        .getNestedDataset(Tag.PresentationStateClassificationComponentSequence)
        .remove(Tag.RedPaletteColorLookupTableData);

    for (Attributes pr : List.of(several, otherInput, noTable)) {
      Content content = MprPresentationIO.read(pr);
      assertEquals(Set.of(Unapplied.COLOR), content.unapplied());
      assertNull(content.presentation().display().colorMap());
    }
  }

  @Test
  void colorsOfGrayLevelsNeedNoPalette() {
    Attributes pr = MprPresentationIO.write(colored(false, hue()), source(), "1", 1, AUTHOR);
    pr.getNestedDataset(Tag.PresentationStateClassificationComponentSequence)
        .setString(Tag.RGBLUTTransferFunction, VR.CS, "EQUAL_RGB");
    Content content = MprPresentationIO.read(pr);
    assertEquals(Set.of(), content.unapplied());
    assertNull(content.presentation().display().colorMap());
  }

  @Test
  void thePaletteOfAnotherProfileIsReadInSrgb() {
    Attributes pr = MprPresentationIO.write(colored(false, hue()), source(), "1", 1, AUTHOR);
    byte[] linear = ICC_Profile.getInstance(ColorSpace.CS_LINEAR_RGB).getData();
    pr.setBytes(Tag.ICCProfile, VR.OB, linear);
    pr.remove(Tag.ColorSpace);
    byte[][] read = MprPresentationIO.read(pr).presentation().display().palette();
    byte[][] written = ColorLut.HUE.getByteLut().lutTable();
    // a linear value of 64 / 255 is about 137 in sRGB; the primaries stay what they are
    int green = 0;
    while (Byte.toUnsignedInt(written[1][green]) < 64) {
      green++;
    }
    assertEquals(137, Byte.toUnsignedInt(read[1][green]), 4);
    assertEquals(255, Byte.toUnsignedInt(read[2][0]), 2);
  }

  @Test
  void whatIsNotShownIsReported() {
    Attributes pr = MprPresentationIO.write(view(5, null), source(), "1.2.5", 1, AUTHOR);
    pr.setString(
        Tag.SOPClassUID, VR.UI, UID.CompositingPlanarMPRVolumetricPresentationStateStorage);
    pr.setString(Tag.PixelPresentation, VR.CS, "TRUE_COLOR");
    pr.setString(Tag.GlobalCrop, VR.CS, "YES");
    Sequence inputs = pr.getSequence(Tag.VolumetricPresentationStateInputSequence);
    Attributes second = new Attributes(inputs.getFirst());
    second.setInt(Tag.VolumetricPresentationInputNumber, VR.US, 2);
    inputs.add(second);
    assertEquals(
        Set.of(Unapplied.COLOR, Unapplied.CROPPING, Unapplied.SEVERAL_INPUTS),
        MprPresentationIO.read(pr).unapplied());
  }

  @Test
  void aViewWithoutAPlaneIsRefused() {
    Attributes pr = MprPresentationIO.write(view(5, null), source(), "1.2.5", 1, AUTHOR);
    Attributes curved = new Attributes(pr);
    curved.setString(Tag.MultiPlanarReconstructionStyle, VR.CS, "CURVED");
    Attributes flat = new Attributes(pr);
    flat.setDouble(Tag.MPRViewHeightDirection, VR.FD, 1, 0, 0);
    Attributes other = new Attributes(pr);
    other.setString(Tag.SOPClassUID, VR.UI, UID.VolumeRenderingVolumetricPresentationStateStorage);
    assertAll(
        () -> assertThrows(IllegalArgumentException.class, () -> MprPresentationIO.read(curved)),
        () -> assertThrows(IllegalArgumentException.class, () -> MprPresentationIO.read(flat)),
        () -> assertThrows(IllegalArgumentException.class, () -> MprPresentationIO.read(other)));
  }

  @Test
  void aDamagedPrivatePartIsIgnored() {
    Attributes pr =
        MprPresentationIO.write(view(5, new Payload("{}", null)), source(), "1.2.5", 1, AUTHOR);
    pr.setBytes(MprPresentationIO.STATE_TAG, VR.OB, new byte[] {1, 2, 3, 4});
    assertNull(MprPresentationIO.read(pr).presentation().payload().state());
  }
}
