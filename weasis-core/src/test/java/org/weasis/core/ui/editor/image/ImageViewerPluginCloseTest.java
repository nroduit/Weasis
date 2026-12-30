/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.editor.image;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ImageViewerPluginCloseTest {

  /** A step that fails must not leave the views of a closed viewer undisposed. */
  @Test
  void aFailingStepDoesNotStopTheClosing() {
    List<String> done = new ArrayList<>();

    assertDoesNotThrow(
        () -> {
          ImageViewerPlugin.closingStep("first", () -> done.add("first")); // NON-NLS
          ImageViewerPlugin.closingStep(
              "fail", // NON-NLS
              () -> {
                throw new IllegalStateException("a list that takes no null"); // NON-NLS
              });
          ImageViewerPlugin.closingStep("last", () -> done.add("last")); // NON-NLS
        });

    assertEquals(List.of("first", "last"), done); // NON-NLS
  }
}
