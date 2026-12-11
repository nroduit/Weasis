/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.api.gui.util;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.util.LocalizedIOException;

class WinUtilTest {

  @Test
  void aFailureIsToldFirstAndItsDetailAfter() {
    IOException translated = new LocalizedIOException("No frame was captured.", "Aucune image");
    assertAll(
        () ->
            assertEquals(
                "The import failed: No preset in a.json",
                WinUtil.errorLine("The import failed", new IOException("No preset in a.json"))),
        () -> assertEquals("Aucune image", WinUtil.detail(translated)),
        () -> assertEquals("No frame was captured.", translated.getMessage()),
        () -> assertEquals("IOException", WinUtil.detail(new IOException())));
  }
}
