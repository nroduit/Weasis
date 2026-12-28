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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

@DisplayNameGeneration(ReplaceUnderscores.class)
class DicomDirImportTest {

  @TempDir Path media;

  @Test
  void the_DICOMDIR_at_the_root_of_the_media_is_found() throws Exception {
    Path dicomdir = Files.createFile(media.resolve("DICOMDIR"));

    assertEquals(dicomdir, DicomDirImport.findDicomDir(media));
  }

  @Test
  @EnabledOnOs(OS.LINUX)
  void a_lower_case_DICOMDIR_as_on_a_cdrom_mounted_on_linux_is_found() throws Exception {
    Path dicomdir = Files.createFile(media.resolve("dicomdir"));

    assertEquals(dicomdir, DicomDirImport.findDicomDir(media));
  }

  @Test
  void a_DICOMDIR_file_is_told_from_the_rest_of_a_selection_by_its_name() throws Exception {
    Path plain = Files.createFile(media.resolve("DICOMDIR"));
    Path dotted = Files.createFile(media.resolve("dicomdir.bak"));
    Path image = Files.createFile(media.resolve("IM000001"));
    Path folder = Files.createDirectory(media.resolve("sub")).resolve("DICOMDIR");
    Files.createDirectory(folder);

    assertTrue(DicomDirImport.isDicomDir(plain));
    assertTrue(DicomDirImport.isDicomDir(dotted));
    assertFalse(DicomDirImport.isDicomDir(image), "an image");
    assertFalse(DicomDirImport.isDicomDir(folder), "a folder of that name");
    assertFalse(DicomDirImport.isDicomDir(media.resolve("missing")), "a missing file");
    assertFalse(DicomDirImport.isDicomDir(null));
  }

  @Test
  void a_media_without_DICOMDIR_yields_nothing() throws Exception {
    Files.createFile(media.resolve("README.TXT"));

    assertNull(DicomDirImport.findDicomDir(media));
  }

  @Test
  void a_disc_is_searched_off_the_event_thread_and_once_at_a_time() throws Exception {
    File dicomdir = media.resolve("DICOMDIR").toFile();
    CountDownLatch release = new CountDownLatch(1);
    CompletableFuture<Boolean> searchedOnEventThread = new CompletableFuture<>();
    CompletableFuture<Boolean> answeredOnEventThread = new CompletableFuture<>();
    List<File> answers = new CopyOnWriteArrayList<>();
    Consumer<File> then =
        file -> {
          answers.add(file);
          answeredOnEventThread.complete(SwingUtilities.isEventDispatchThread());
        };

    SwingUtilities.invokeAndWait(
        () ->
            DicomDirImport.findDisc(
                () -> {
                  searchedOnEventThread.complete(SwingUtilities.isEventDispatchThread());
                  try {
                    release.await();
                  } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                  }
                  return dicomdir;
                },
                then));
    assertFalse(searchedOnEventThread.get(10, TimeUnit.SECONDS));
    DicomDirImport.findDisc(() -> media.toFile(), then);
    release.countDown();

    assertTrue(answeredOnEventThread.get(10, TimeUnit.SECONDS));
    SwingUtilities.invokeAndWait(() -> {});
    assertEquals(List.of(dicomdir), answers, "the second search was ignored");
  }

  @Test
  void a_search_that_fails_answers_as_no_disc() throws Exception {
    CompletableFuture<Boolean> none = new CompletableFuture<>();

    DicomDirImport.findDisc(
        () -> {
          throw new IllegalStateException("drive");
        },
        file -> none.complete(file == null));

    assertTrue(none.get(10, TimeUnit.SECONDS));
  }
}
