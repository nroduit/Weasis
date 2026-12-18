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

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.gui.layout.MigCell;
import org.weasis.core.api.gui.layout.MigLayoutModel;

class ComponentGridTest {

  private static final String VIEWPORT = "viewport"; // NON-NLS

  @Test
  void theIdNamesTheComponentsOfTheGrid() {
    ComponentGrid grid =
        new ComponentGrid(2, 2, Map.of(1, LayoutComponents.HISTOGRAM, 3, "dicom-information"));
    ComponentGrid read = ComponentGrid.parse(grid.id()).orElseThrow();
    assertAll(
        () -> assertEquals("2x2+histogram@2+dicom-information@4", grid.id()), // NON-NLS
        () -> assertEquals(grid, read),
        () -> assertEquals(0, read.positionOfViewport(0)),
        () -> assertEquals(2, read.positionOfViewport(1)),
        () -> assertEquals(-1, read.positionOfViewport(2)),
        () -> assertEquals(1, read.viewportRank(2)),
        () -> assertEquals(-1, read.viewportRank(1), "a component is no viewport"));
  }

  @Test
  void anIdThatIsNotAGridWithComponentsIsRefused() {
    assertAll(
        () -> assertTrue(ComponentGrid.parse("2x2").isEmpty(), "a plain grid"), // NON-NLS
        () -> assertTrue(ComponentGrid.parse("1x2+histogram@3").isEmpty(), "outside"), // NON-NLS
        () -> assertTrue(ComponentGrid.parse("1x1+histogram@1").isEmpty(), "no viewport left"),
        () -> assertTrue(ComponentGrid.parse("1x2+histogram@1+x@1").isEmpty(), "twice"), // NON-NLS
        () -> assertTrue(ComponentGrid.parse(null).isEmpty()));
  }

  @Test
  void theModelHoldsTheComponentAtItsPosition() {
    MigLayoutModel model = ImageViewerPlugin.gridOf("1x3+histogram@2").orElseThrow(); // NON-NLS
    String histogram = LayoutComponents.typeOf(LayoutComponents.HISTOGRAM);
    assertAll(
        () -> assertEquals("1x3+histogram@2", model.getId()), // NON-NLS
        () -> assertEquals(3, model.getCells().size()),
        () ->
            assertEquals(
                histogram,
                model.getCells().stream()
                    .filter(c -> c.position() == 1)
                    .map(MigCell::type)
                    .findFirst()
                    .orElseThrow()),
        () ->
            assertEquals(
                2, model.getCells().stream().filter(c -> !histogram.equals(c.type())).count()),
        () ->
            assertEquals(
                3,
                new ComponentGrid(1, 3, Map.of(1, "absent-kind")) // NON-NLS
                    .toModel(VIEWPORT).getCells().stream()
                        .filter(c -> VIEWPORT.equals(c.type()))
                        .count(),
                "an undeclared kind leaves a viewport"));
  }
}
