/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.qr;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.weasis.dicom.op.StorageOffer;

/** The list of storage contexts shipped with Weasis fits in one association. */
class StorageContextListTest {
  private static final Path LIST =
      Path.of("../../weasis-distributions/resources/store-tcs.properties"); // NON-NLS

  @Test
  void noContextOfTheListIsDropped() throws IOException {
    List<String> entries =
        Files.readAllLines(LIST).stream()
            .filter(line -> !line.isBlank() && !line.startsWith("#"))
            .toList();
    int contexts = entries.stream().mapToInt(line -> line.split(";").length).sum();
    assertAll(
        () ->
            assertTrue(
                contexts <= StorageOffer.MAX_STORAGE_CONTEXTS,
                () -> contexts + " contexts: remove one for each SOP class added"),
        () ->
            assertEquals(contexts, StorageOffer.load(LIST.toUri().toURL()).size(), "all offered"));
  }
}
