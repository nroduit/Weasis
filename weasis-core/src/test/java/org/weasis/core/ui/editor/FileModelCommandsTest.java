/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.editor;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.weasis.core.api.command.CommandModel;
import org.weasis.core.api.command.CommandResult;

/** Validation and result of the {@code image} verbs, on the model the application really fills. */
class FileModelCommandsTest {

  private static CommandResult run(String verb, String... args) {
    return CommandModel.execute(new FileModel(), verb, args);
  }

  @Test
  void closeReportsWhatItClosedAndRefusesUnknownHandles() {
    CommandResult nothing = run("close");
    CommandResult unknown = run("close", "--group", "nope");
    CommandResult unknownSeries = run("close", "--series", "nope");
    assertAll(
        () -> assertEquals(CommandResult.USAGE, nothing.status()),
        () -> assertEquals(CommandResult.ERROR, unknown.status()),
        () -> assertTrue(unknown.error().contains("Nothing closed"), unknown.error()),
        () -> assertEquals(CommandResult.ERROR, unknownSeries.status()),
        () -> assertTrue(unknownSeries.error().contains("nope"), unknownSeries.error()));
  }

  @Test
  void openingAnUnreadableFileIsReportedInsteadOfIgnored() {
    CommandResult noSource = run("get");
    CommandResult missing = run("get", "--file", "/does/not/exist.png");
    assertAll(
        () -> assertEquals(CommandResult.USAGE, noSource.status()),
        () -> assertEquals(CommandResult.OK, missing.status(), missing.error()),
        () ->
            assertEquals(
                "{\"opened\":[],\"failed\":[\"/does/not/exist.png\"]}", missing.body().strip()));
  }

  @ParameterizedTest
  @ValueSource(
      ints = {
        BufferedImage.TYPE_BYTE_GRAY,
        BufferedImage.TYPE_USHORT_GRAY,
        BufferedImage.TYPE_BYTE_INDEXED,
        BufferedImage.TYPE_BYTE_BINARY,
        BufferedImage.TYPE_3BYTE_BGR,
        BufferedImage.TYPE_INT_ARGB
      })
  void thePixelsOfAComparedPictureAreThoseOfGetRgb(int type) {
    BufferedImage image = new BufferedImage(20, 13, type);
    int[] expected = new int[20 * 13];
    for (int i = 0; i < expected.length; i++) {
      image
          .getRaster()
          .setSample(i % 20, i / 20, 0, type == BufferedImage.TYPE_BYTE_BINARY ? i % 2 : i % 256);
    }
    for (int i = 0; i < expected.length; i++) {
      expected[i] = image.getRGB(i % 20, i / 20);
    }
    assertArrayEquals(expected, FileModel.Compare.pixels(image));
  }
}
