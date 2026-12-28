/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.base.ui.gui;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class RestoreLabelTest {
  private static final ZoneId ZONE = ZoneOffset.ofHours(1);
  private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 26, 11, 0);

  private static String label(String label) {
    return WeasisWin.restoreLabel(label, NOW, ZONE);
  }

  @Test
  void the_commands_of_another_program_are_named_by_their_local_time() {
    String today = label("before remote batch 2026-12-26T08:37:18Z");
    assertTrue(today.contains("9:37") || today.contains("09:37"), today);
    assertFalse(today.contains("2026"), today);
    assertFalse(today.contains("batch"), today);

    String yesterday = label("before remote batch 2026-12-25T08:37:18Z");
    assertTrue(yesterday.contains("25"), yesterday);
  }

  @Test
  void a_hanging_is_named_by_its_protocol() {
    String hanging = label("before hp:apply weasis.ct");
    assertTrue(hanging.endsWith("weasis.ct"), hanging);
    assertFalse(hanging.contains("hp:apply"), hanging);
  }

  @Test
  void any_other_label_is_shown_as_it_is() {
    assertTrue(label("before the setup A").endsWith("before the setup A"));
    assertTrue(label("before remote batch x").endsWith("before remote batch x"));
  }
}
