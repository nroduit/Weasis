/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(ReplaceUnderscores.class)
class WindowNoticeTest {

  @Test
  void a_message_shows_as_written() {
    assertEquals("<html>a &lt;b&gt;<br>c</html>", WindowNotice.toHtml("a <b>\nc", 0));
    assertEquals("<html><b>x</b></html>", WindowNotice.toHtml("<html><b>x</b></html>", 0));
  }

  @Test
  void a_long_message_stays_longer_up_to_a_limit() {
    assertTrue(WindowNotice.duration("a".repeat(100)) > WindowNotice.duration("a"));
    assertEquals(15000, WindowNotice.duration("a".repeat(5000)));
  }
}
