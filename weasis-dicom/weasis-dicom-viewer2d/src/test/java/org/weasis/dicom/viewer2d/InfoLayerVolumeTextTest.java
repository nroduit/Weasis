/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.viewer2d;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.weasis.dicom.viewer2d.mpr.MprView;

@DisplayNameGeneration(ReplaceUnderscores.class)
class InfoLayerVolumeTextTest {

  private static MprView view(boolean showing) {
    MprView view = mock(MprView.class);
    when(view.isShowing()).thenReturn(showing);
    return view;
  }

  @Test
  void the_first_view_on_the_screen_tells_what_concerns_the_volume() {
    MprView hidden = view(false);
    MprView first = view(true);
    MprView second = view(true);
    List<MprView> views = List.of(hidden, first, second);
    assertAll(
        () -> assertTrue(InfoLayer.isFirstShown(first, views)),
        () -> assertFalse(InfoLayer.isFirstShown(second, views)),
        () -> assertTrue(InfoLayer.isFirstShown(hidden, List.of(hidden)), "none is on the screen"));
  }
}
