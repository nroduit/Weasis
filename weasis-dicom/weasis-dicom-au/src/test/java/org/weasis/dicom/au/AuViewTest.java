/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.au;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(ReplaceUnderscores.class)
class AuViewTest {

  @Test
  void the_time_tells_what_is_played_and_the_whole() {
    assertAll(
        () -> assertEquals("0:00 / 0:00", AuView.timeText(0, 0)),
        () -> assertEquals("0:07 / 1:23", AuView.timeText(7_200, 82_900)),
        () -> assertEquals("1:00 / 61:05", AuView.timeText(59_600, 3_665_000)));
  }
}
