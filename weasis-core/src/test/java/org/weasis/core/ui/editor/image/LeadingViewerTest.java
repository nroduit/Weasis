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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.Test;

/** The viewer a hanging starts the reading in keeps the lead of the linked scrolling. */
class LeadingViewerTest {

  private final ImageViewerEventManager<?> manager =
      mock(ImageViewerEventManager.class, CALLS_REAL_METHODS);
  private final ViewerPlugin<?> first = mock(ViewerPlugin.class);
  private final ViewerPlugin<?> second = mock(ViewerPlugin.class);

  @Test
  void anyViewerLeadsWhenNoneWasNamed() {
    assertTrue(manager.mayLead(first));
    assertTrue(manager.mayLead(second));
  }

  @Test
  void onlyTheNamedViewerLeadsDuringTheDelay() {
    manager.leadFrom(first, 60_000);

    assertTrue(manager.mayLead(first));
    assertFalse(manager.mayLead(second), "a viewer selected after it does not move it");
  }

  @Test
  void theOthersLeadAgainOnceTheDelayIsOver() throws InterruptedException {
    manager.leadFrom(first, 1);
    Thread.sleep(20);

    assertTrue(manager.mayLead(second));
  }

  @Test
  void theHoldEndsWhenNoViewerIsNamed() {
    manager.leadFrom(first, 60_000);
    manager.leadFrom(null, 0);

    assertTrue(manager.mayLead(second));
  }
}
