/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.wave;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(ReplaceUnderscores.class)
class ToolPanelFilterTest {

  @Test
  void the_button_names_the_filters_in_use() {
    assertEquals("", ToolPanel.filterText(List.of(SignalFilter.NONE)));
    assertEquals(
        "Baseline, ≤ 40 Hz, Notch 50 Hz",
        ToolPanel.filterText(List.of(new SignalFilter(true, 40, 50))));
    assertEquals(
        "≥ 5 Hz, ≤ 35 Hz",
        ToolPanel.filterText(List.of(SignalFilter.band(5, 35, 0), SignalFilter.band(5, 35, 0))),
        "each once for several types of channels");
  }
}
