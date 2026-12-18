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

  @Test
  void theIdCarriesMergedCellsAndTheSizesOfColumnsAndRows() {
    ComponentGrid grid =
        ComponentGrid.parse("2x2_m1.1-2x1_c60-40+histogram@3").orElseThrow(); // NON-NLS
    MigLayoutModel model = ImageViewerPlugin.gridOf(grid.id()).orElseThrow();
    String histogram = LayoutComponents.typeOf(LayoutComponents.HISTOGRAM);
    assertAll(
        () -> assertEquals("2x2_m1.1-2x1_c60-40+histogram@3", grid.id()), // NON-NLS
        () -> assertEquals(3, grid.cellCount(), "the merged cell counts once"),
        () -> assertEquals(2, grid.viewportCount()),
        () -> assertEquals(1, grid.positionOfViewport(1)),
        () -> assertEquals(-1, grid.viewportRank(2)),
        () -> assertEquals(3, model.getCells().size()),
        () -> assertEquals(2, model.getCells().getFirst().spanY(), "two rows"),
        () -> assertEquals(histogram, model.getCells().get(2).type()),
        () -> assertTrue(model.getColumnConstraints().contains("grow 60"), "60% of the width"),
        () -> assertTrue(model.getColumnConstraints().contains("grow 40")), // NON-NLS
        () ->
            assertEquals(
                "1x3_c2-1-1_r1", // NON-NLS
                ComponentGrid.parse("1x3_c2-1-1_r1").orElseThrow().id())); // NON-NLS
  }

  @Test
  void aMergeOrASizeThatDoesNotFitTheGridIsRefused() {
    assertAll(
        () -> assertTrue(ComponentGrid.parse("2x2_m1.2-1x2").isEmpty(), "outside"), // NON-NLS
        () -> assertTrue(ComponentGrid.parse("2x2_m1.1-1x1").isEmpty(), "one cell"), // NON-NLS
        () ->
            assertTrue(
                ComponentGrid.parse("2x2_m1.1-2x1_m1.1-1x2").isEmpty(), "overlap"), // NON-NLS
        () -> assertTrue(ComponentGrid.parse("2x2_c50").isEmpty(), "one width, two columns"),
        () -> assertTrue(ComponentGrid.parse("2x2_c0-1").isEmpty(), "no width"), // NON-NLS
        () ->
            assertTrue(
                ComponentGrid.parse("2x2_m1.1-2x2+histogram@1").isEmpty(), "no viewport left"));
  }
}
