/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.model.layer;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ScaleRoomTest {

  @Test
  void aScaleIsCenteredAndMovedOnlyToStayInItsRoom() {
    assertAll(
        () -> assertEquals(150.0, AbstractInfoLayer.centered(400, 100, 0, 400), "centered"),
        () -> assertEquals(180.0, AbstractInfoLayer.centered(400, 100, 180, 400), "leading text"),
        () -> assertEquals(120.0, AbstractInfoLayer.centered(400, 100, 0, 220), "trailing text"));
  }
}
