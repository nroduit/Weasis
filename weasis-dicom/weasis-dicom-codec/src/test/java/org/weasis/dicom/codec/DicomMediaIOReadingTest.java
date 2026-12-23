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
}
