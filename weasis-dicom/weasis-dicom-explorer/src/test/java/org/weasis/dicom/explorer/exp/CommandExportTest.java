/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.exp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;
import org.dcm4che3.data.VR;
import org.dcm4che3.io.DicomOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CommandExportTest {

  private static Path write(Path dir, String name, String tsuid, String lossy) throws IOException {
    Attributes data = new Attributes();
    data.setString(Tag.SOPClassUID, VR.UI, UID.SecondaryCaptureImageStorage);
    data.setString(Tag.SOPInstanceUID, VR.UI, "2.25.1");
    if (lossy != null) {
      data.setString(Tag.LossyImageCompression, VR.CS, lossy);
    }
    // the header only: what follows the pixel data is not read
    data.setBytes(Tag.PixelData, VR.OB, new byte[4]);
    Path file = dir.resolve(name);
    try (DicomOutputStream out = new DicomOutputStream(file.toFile())) {
      out.writeDataset(data.createFileMetaInformation(tsuid), data);
    }
    return file;
  }

  @Test
  void aFileMarkedLossyInALosslessSyntaxWasChangedByAConversion(@TempDir Path dir)
      throws IOException {
    var header = CommandExport.headerOf(write(dir, "a", UID.JPEGLSLossless, "01"));

    assertEquals(UID.JPEGLSLossless, header.tsuid());
    assertTrue(header.changedByConversion());
    assertTrue(
        CommandExport.headerOf(write(dir, "b", UID.ExplicitVRLittleEndian, "01"))
            .changedByConversion());
  }

  @Test
  void aLossySyntaxOrAnUnmarkedFileIsNotReportedAsConverted(@TempDir Path dir) throws IOException {
    assertFalse(
        CommandExport.headerOf(write(dir, "a", UID.JPEGBaseline8Bit, "01")).changedByConversion());
    assertFalse(
        CommandExport.headerOf(write(dir, "b", UID.JPEGLSLossless, "00")).changedByConversion());
    assertFalse(
        CommandExport.headerOf(write(dir, "c", UID.ExplicitVRLittleEndian, null))
            .changedByConversion());
  }

  @Test
  void aFileThatIsNotDicomHasNoHeader(@TempDir Path dir) throws IOException {
    Path file = Files.writeString(dir.resolve("notes.txt"), "not DICOM");

    assertNull(CommandExport.headerOf(file));
  }
}
