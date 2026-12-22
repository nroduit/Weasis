/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.pref;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

/** The screen Weasis opens on: the one the user chose, else the main one of the system. */
class MonitorTest {

  private static final List<String> SCREENS = List.of("left", "main", "right");

  @Test
  void theChosenScreenIsKept() {
    assertEquals(0, Monitor.indexOrMain(0, SCREENS, "main"));
    assertEquals(2, Monitor.indexOrMain(2, SCREENS, "main"));
  }

  @Test
  void withoutChoiceTheMainScreenIsUsedWhateverItsPlaceInTheList() {
    assertEquals(1, Monitor.indexOrMain(-1, SCREENS, "main"));
  }

  @Test
  void aScreenNoLongerPresentFallsBackToTheMainOne() {
    assertEquals(1, Monitor.indexOrMain(3, SCREENS, "main"));
  }

  @Test
  void anUnlistedMainScreenFallsBackToTheFirst() {
    assertEquals(0, Monitor.indexOrMain(-1, SCREENS, "other"));
  }
}
