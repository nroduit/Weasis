/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.codec;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;
import org.dcm4che3.data.VR;
import org.dcm4che3.io.DicomOutputStream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.service.UICore;
import org.weasis.core.api.service.WProperties;
import org.weasis.dicom.codec.DicomMediaIO.Reading;

@DisplayNameGeneration(ReplaceUnderscores.class)
class DicomMediaIOReadingTest {

  @BeforeAll
  static void loadOpenCV() {
    try {
      System.loadLibrary("opencv_java");
    } catch (UnsatisfiedLinkError e) {
      assumeTrue(false, "OpenCV native library unavailable");
    }
  }

  @Test
  void a_damaged_file_is_an_error_each_time_it_is_asked(@TempDir Path dir) throws Exception {
    DicomMediaIO reader = new DicomMediaIO(Files.writeString(dir.resolve("image.dcm"), "damaged"));
    assertFalse(reader.isReadableDicom());
    assertEquals(Reading.ERROR, reader.getReadingStatus());
  }

  @Test
  void an_image_cut_before_its_pixel_data_is_an_error(@TempDir Path dir) throws Exception {
    Attributes cut = new Attributes();
    cut.setString(Tag.SOPClassUID, VR.UI, UID.CTImageStorage);
    cut.setString(Tag.SOPInstanceUID, VR.UI, "1.2.3");
    assertEquals(Reading.ERROR, status(dir, "ct.dcm", UID.CTImageStorage, cut));
    // cut before the SOP class: only the file header tells it
    assertEquals(Reading.ERROR, status(dir, "header.dcm", UID.CTImageStorage, new Attributes()));

    Attributes report = new Attributes();
    report.setString(Tag.SOPClassUID, VR.UI, UID.SpatialRegistrationStorage);
    assertEquals(
        Reading.UNSUPPORTED, status(dir, "reg.dcm", UID.SpatialRegistrationStorage, report));
  }

  @Test
  void the_header_of_a_slide_is_an_instance_without_pixels_to_show_or_write(@TempDir Path dir)
      throws Exception {
    Attributes header = new Attributes();
    header.setString(Tag.SOPClassUID, VR.UI, UID.VLWholeSlideMicroscopyImageStorage);
    header.setString(Tag.SOPInstanceUID, VR.UI, "1.2.3");
    header.setString(Tag.Modality, VR.CS, "SM");
    header.setString(Tag.ImageType, VR.CS, "ORIGINAL", "PRIMARY", "THUMBNAIL", "NONE");
    header.setInt(Tag.TotalPixelMatrixColumns, VR.UL, 1000);
    header.setInt(Tag.NumberOfFrames, VR.IS, 12);
    Path file = write(dir, "slide.dcm", UID.VLWholeSlideMicroscopyImageStorage, header);
    // The same file taken for a whole instance is a damaged one
    assertEquals(Reading.ERROR, new DicomMediaIO(file).getReadingStatus());

    DicomMediaIO reader = DicomMediaIO.ofSlideHeader(file);
    UICore core = mock(UICore.class);
    when(core.getSystemPreferences()).thenReturn(new WProperties());
    try (MockedStatic<GuiUtils> gui = mockStatic(GuiUtils.class, CALLS_REAL_METHODS)) {
      gui.when(GuiUtils::getUICore).thenReturn(core);
      assertTrue(reader.isReadableDicom());
    }
    assertTrue(reader.isHeaderOnly());
    assertEquals(DicomMediaIO.SERIES_WSI_MIMETYPE, reader.getMimeType());
    assertNull(TagD.getTagValue(reader, Tag.TransferSyntaxUID));
    DicomMediaIO.ResultContainer result = reader.getMediaElement(null);
    assertEquals(0, result.getImage().length);
    DicomSpecialElement element = result.getSpecialElement();
    assertEquals(1000, TagD.getTagValue(element, Tag.TotalPixelMatrixColumns, Integer.class));

    Path output = dir.resolve("copy.dcm");
    assertNull(DicomSpecialElement.saveToFile(element, output.toFile(), List.of()));
    assertFalse(Files.exists(output));
  }

  @Test
  void only_a_slide_is_known_by_its_header(@TempDir Path dir) throws Exception {
    Attributes ct = new Attributes();
    ct.setString(Tag.SOPClassUID, VR.UI, UID.CTImageStorage);
    DicomMediaIO reader = DicomMediaIO.ofSlideHeader(write(dir, "ct.dcm", UID.CTImageStorage, ct));
    assertEquals(Reading.UNSUPPORTED, reader.getReadingStatus());
  }

  private static Reading status(Path dir, String name, String sopClass, Attributes dcm)
      throws Exception {
    return new DicomMediaIO(write(dir, name, sopClass, dcm)).getReadingStatus();
  }

  private static Path write(Path dir, String name, String sopClass, Attributes dcm)
      throws Exception {
    Path file = dir.resolve(name);
    try (DicomOutputStream out = new DicomOutputStream(file.toFile())) {
      out.writeDataset(
          Attributes.createFileMetaInformation("1.2.3", sopClass, UID.ExplicitVRLittleEndian), dcm);
    }
    return file;
  }
}
