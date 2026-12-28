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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.json.Json;
import jakarta.json.JsonObject;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.weasis.core.ui.editor.image.HangingLayout.Cell;
import org.weasis.core.ui.editor.image.HangingLayout.Tiling;

class HangingLayoutTest {

  @Test
  void aLayoutSurvivesJsonWithItsCellsInOrder() {
    HangingLayout layout =
        HangingLayout.builder()
            .grid("2x2") // NON-NLS
            .synch("stack") // NON-NLS
            .select(2)
            .series(3, "1.2.3") // NON-NLS
            .tiled(3, new Tiling(2, 2))
            .series(1, "1.2.1") // NON-NLS
            .build();
    JsonObject json = layout.toJson();
    HangingLayout read = HangingLayout.fromJson(json);
    assertAll(
        () -> assertEquals(layout, read),
        () -> assertEquals(List.of(1, 3), read.cells().stream().map(Cell::position).toList()),
        () ->
            assertEquals(
                "2x2",
                json.getJsonArray("cells").getJsonObject(1).getJsonObject("tiled").getInt("cols")
                    + "x"
                    + json.getJsonArray("cells")
                        .getJsonObject(1)
                        .getJsonObject("tiled")
                        .getInt("rows")), // NON-NLS
        () -> assertEquals("1.2.3", read.cells().get(1).seriesId().orElseThrow()), // NON-NLS
        () -> assertNull(read.cells().getFirst().tiling()),
        () -> assertEquals(2, read.selected()));
  }

  @Test
  void missingFieldsKeepTheViewerAsItIs() {
    HangingLayout read = HangingLayout.fromJson(Json.createObjectBuilder().build());
    assertAll(
        () -> assertNull(read.grid()),
        () -> assertNull(read.synch()),
        () -> assertEquals(0, read.selected()),
        () -> assertTrue(read.cells().isEmpty()),
        () -> assertFalse(read.toJson().containsKey("grid"))); // NON-NLS
  }

  @Test
  void aTilingIsReadFromRowsByColsWithinTheTileLimits() {
    assertAll(
        () -> assertEquals(new Tiling(3, 2), Tiling.parse("2x3")), // NON-NLS
        () -> assertEquals(new Tiling(10, 10), Tiling.parse("10X10")), // NON-NLS
        () -> assertEquals(new Tiling(1, 1), new Tiling(0, 0)),
        () -> assertEquals("2x3", new Tiling(3, 2).toString()), // NON-NLS
        () -> assertThrows(IllegalArgumentException.class, () -> Tiling.parse("2")), // NON-NLS
        () -> assertThrows(IllegalArgumentException.class, () -> Tiling.parse("0x1")), // NON-NLS
        () -> assertThrows(IllegalArgumentException.class, () -> Tiling.parse("-1x2")), // NON-NLS
        () -> assertThrows(IllegalArgumentException.class, () -> Tiling.parse("11x1")), // NON-NLS
        () -> assertThrows(IllegalArgumentException.class, () -> Tiling.parse("axb"))); // NON-NLS
  }

  @Test
  void anEmptyCellHasNoSeriesAndASeriesCellCarriesTheDefaultPresentation() {
    Cell empty = new Cell(1, null, List.of(ViewState.EMPTY));
    Cell shown = Cell.of(2, "1.2"); // NON-NLS
    assertAll(
        () -> assertTrue(empty.seriesId().isEmpty()),
        () -> assertEquals("1.2", shown.seriesId().orElseThrow()), // NON-NLS
        () -> assertEquals(ViewState.ViewPresentation.DEFAULT, shown.panes().getFirst().view()),
        () -> assertFalse(shown.toJson().containsKey("tiled"))); // NON-NLS
  }

  @Test
  void theLoopBelongsToTheCell() {
    HangingLayout layout =
        HangingLayout.builder()
            .series(0, "1.1") // NON-NLS
            .series(1, "1.2") // NON-NLS
            .cine(1, true)
            .cine(5, true) // no such cell: ignored
            .build();
    HangingLayout read = HangingLayout.fromJson(layout.toJson());
    assertAll(
        () -> assertTrue(layout.cine()),
        () -> assertNull(read.cells().get(0).cine()),
        () -> assertEquals(HangingLayout.Cine.PLAY, read.cells().get(1).cine()),
        () -> assertEquals(2, read.cells().size()),
        () ->
            assertEquals(
                HangingLayout.Cine.PLAY,
                read.cells().get(1).withSeries("1.3").cine(), // NON-NLS
                "kept when the series of the cell changes"),
        () -> assertEquals(HangingLayout.Cine.PLAY, read.cells().get(1).at(3).cine()),
        () -> assertNull(read.cells().get(1).withCine(null).cine()));
  }

  @Test
  void theChoicesOfTheUserAreKeptWithTheLoop() {
    HangingLayout.Cine cine = new HangingLayout.Cine(false, 0.5, true, true, 3, 12);
    Cell cell = Cell.of(0, "1.1").withCine(cine); // NON-NLS
    HangingLayout.Cine read = Cell.fromJson(cell.toJson()).cine();
    assertAll(
        () -> assertEquals(cine, read),
        () -> assertFalse(new HangingLayout(null, null, 0, List.of(cell)).cine()));
  }

  @Test
  void aLayoutLevelFlagOfAnOlderFileMeansEveryCell() {
    jakarta.json.JsonObject old =
        org.weasis.core.api.util.JsonUtil.createObjectBuilder(
                HangingLayout.builder().series(0, "1.1").series(1, "1.2").build().toJson())
            .add("cine", true) // NON-NLS
            .build();
    HangingLayout read = HangingLayout.fromJson(old);
    assertTrue(read.cells().stream().allMatch(c -> HangingLayout.Cine.PLAY.equals(c.cine())));
  }
}
