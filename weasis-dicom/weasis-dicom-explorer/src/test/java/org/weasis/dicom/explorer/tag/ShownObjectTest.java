/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.tag;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.Test;
import org.weasis.core.api.media.data.MediaElement;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.dicom.explorer.tag.ShownObject.Source;

/** Which object the DICOM information shows. */
class ShownObjectTest {

  private final MediaSeries<?> ct = mock(MediaSeries.class);
  private final MediaSeries<?> mr = mock(MediaSeries.class);
  private final MediaElement first = mock(MediaElement.class);
  private final MediaElement second = mock(MediaElement.class);
  private final ShownObject shown = new ShownObject();

  @Test
  void theImageScrolledToIsShown() {
    shown.follow(ct, first);
    shown.follow(ct, second);
    assertSame(second, shown.get().media());
  }

  @Test
  void aPinnedObjectStaysThenTheViewIsShownAsItIsNow() {
    shown.follow(ct, first);
    shown.setPinned(true);
    shown.follow(mr, second);
    shown.viewSelected();
    assertEquals(Source.PINNED, shown.source());
    assertSame(first, shown.get().media());

    shown.setPinned(false);
    assertEquals(Source.VIEW, shown.source());
    assertSame(second, shown.get().media());
  }

  @Test
  void aSeriesOfTheExplorerStaysWhileTheViewScrollsUntilAViewIsSelected() {
    shown.follow(ct, first);
    shown.showFromExplorer(mr, second);
    shown.follow(ct, first);
    assertSame(second, shown.get().media());

    shown.viewSelected();
    assertSame(first, shown.get().media());
  }

  @Test
  void aSeriesOfTheExplorerReplacesThePinnedObjectAndCanBePinned() {
    shown.follow(ct, first);
    shown.setPinned(true);
    shown.showFromExplorer(mr, second);
    assertEquals(Source.EXPLORER, shown.source());

    shown.setPinned(true);
    shown.viewSelected();
    assertSame(second, shown.get().media());
  }

  @Test
  void nothingIsNotPinned() {
    shown.follow(null, null);
    shown.setPinned(true);
    assertEquals(Source.VIEW, shown.source());
    assertTrue(shown.get().isEmpty());
  }

  @Test
  void aClosedSeriesIsReleasedWhetherPinnedOrFollowed() {
    shown.follow(mr, second);
    shown.showFromExplorer(ct, first);
    shown.setPinned(true);
    shown.remove(series -> series == ct);
    assertSame(second, shown.get().media());

    shown.remove(series -> series == mr);
    assertTrue(shown.get().isEmpty());
  }
}
