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
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.Path;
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

  private static Reading status(Path dir, String name, String sopClass, Attributes dcm)
      throws Exception {
    Path file = dir.resolve(name);
    try (DicomOutputStream out = new DicomOutputStream(file.toFile())) {
      out.writeDataset(
          Attributes.createFileMetaInformation("1.2.3", sopClass, UID.ExplicitVRLittleEndian), dcm);
    }
    return new DicomMediaIO(file).getReadingStatus();
  }
}
