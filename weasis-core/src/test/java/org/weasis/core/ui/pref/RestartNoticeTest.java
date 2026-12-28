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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(ReplaceUnderscores.class)
class RestartNoticeTest {

  @Test
  void the_line_shows_only_while_the_value_differs_from_the_one_in_force() {
    RestartNotice notice = new RestartNotice("test");
    notice.follow("en");
    assertFalse(notice.isVisible());
    notice.follow("fr");
    assertTrue(notice.isVisible());
    RestartNotice reopened = new RestartNotice("test");
    reopened.follow("fr");
    assertTrue(reopened.isVisible(), "still waiting for the restart");
    reopened.follow("en");
    assertFalse(reopened.isVisible());
  }
}
