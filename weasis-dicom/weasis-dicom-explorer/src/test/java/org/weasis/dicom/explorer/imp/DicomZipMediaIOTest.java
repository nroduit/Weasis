/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.imp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import net.lingala.zip4j.ZipFile;
import net.lingala.zip4j.model.ZipParameters;
import net.lingala.zip4j.model.ZipParameters.SymbolicLinkAction;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedConstruction;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.HangingProtocols.OpeningViewer;
import org.weasis.dicom.explorer.LoadLocalDicom;
import org.weasis.dicom.explorer.PluginOpeningStrategy;

/**
 * A readable directory named DICOMDIR is not a PS3.10 index. {@code canRead()} alone selects the
 * index reader and skips the recursive import. An archive may come from a link: symbolic links are
 * skipped and a zip bomb is refused before anything is written.
 */
@DisplayNameGeneration(ReplaceUnderscores.class)
class DicomZipMediaIOTest {

  @TempDir Path tempDir;

  @Test
  void a_DICOMDIR_directory_is_imported_recursively() throws Exception {
    Path zip = tempDir.resolve("archive.zip");
    try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip))) {
      out.putNextEntry(new ZipEntry("DICOMDIR/image.dcm"));
      out.write(0);
      out.closeEntry();
    }

    File[] roots = importArchive(zip);

    assertTrue(Files.isRegularFile(roots[0].toPath().resolve("DICOMDIR/image.dcm")));
  }

  @Test
  void a_symbolic_link_is_not_extracted() throws Exception {
    Path source = Files.createDirectory(tempDir.resolve("source"));
    Path image = Files.writeString(source.resolve("image.dcm"), "x");
    Path link;
    try {
      link = Files.createSymbolicLink(source.resolve("link.dcm"), image.getFileName());
    } catch (IOException | UnsupportedOperationException e) {
      assumeTrue(false, "symbolic links cannot be created here: " + e);
      return;
    }
    Path zip = tempDir.resolve("archive.zip");
    try (ZipFile out = new ZipFile(zip.toFile())) {
      ZipParameters params = new ZipParameters();
      params.setSymbolicLinkAction(SymbolicLinkAction.INCLUDE_LINK_ONLY);
      out.addFiles(List.of(image.toFile(), link.toFile()), params);
    }

    File[] roots = importArchive(zip);

    assertTrue(Files.isRegularFile(roots[0].toPath().resolve("image.dcm")));
    assertFalse(Files.exists(roots[0].toPath().resolve("link.dcm"), LinkOption.NOFOLLOW_LINKS));
  }

  @Test
  void a_zip_bomb_is_refused_and_nothing_is_imported() throws Exception {
    Path zip = tempDir.resolve("bomb.zip");
    try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip))) {
      out.putNextEntry(new ZipEntry("image.dcm"));
      byte[] zeros = new byte[1 << 20];
      for (int i = 0; i < 32; i++) {
        out.write(zeros);
      }
      out.closeEntry();
    }

    try (MockedConstruction<LoadLocalDicom> local = mockConstruction(LoadLocalDicom.class);
        MockedConstruction<DicomDirLoader> index = mockConstruction(DicomDirLoader.class)) {
      load(zip);

      assertEquals(0, local.constructed().size());
      assertEquals(0, index.constructed().size());
    }
  }

  /** Imports the archive and returns the folders handed to the recursive import. */
  private static File[] importArchive(Path zip) throws Exception {
    List<List<?>> localArgs = new ArrayList<>();
    try (MockedConstruction<LoadLocalDicom> local =
            mockConstruction(
                LoadLocalDicom.class,
                (constructed, context) -> localArgs.add(List.copyOf(context.arguments())));
        MockedConstruction<DicomDirLoader> index = mockConstruction(DicomDirLoader.class)) {
      load(zip);

      assertEquals(0, index.constructed().size());
      assertEquals(1, local.constructed().size());
      List<?> args = localArgs.getFirst();
      assertEquals(Boolean.TRUE, args.get(1));
      return (File[]) args.getFirst();
    }
  }

  private static void load(Path zip) {
    // mockConstruction is thread-local: run the extraction on this thread, not the executor.
    DicomZipMediaIO.extractAndLoad(
        zip.toFile(),
        zip.toString(),
        mock(DicomModel.class),
        new PluginOpeningStrategy(OpeningViewer.ALL_PATIENTS, false, false),
        null);
  }
}
