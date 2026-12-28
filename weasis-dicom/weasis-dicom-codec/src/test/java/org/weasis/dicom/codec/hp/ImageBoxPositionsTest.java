/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.codec.hp;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.json.JsonObject;
import jakarta.json.JsonObjectBuilder;
import jakarta.json.JsonValue;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.dicom.codec.hp.ProtocolJson.Document;
import org.weasis.dicom.hp.HPDisplaySet;
import org.weasis.dicom.hp.HPImageBox;
import org.weasis.dicom.hp.HPScreenDefinition;
import org.weasis.dicom.hp.HangingProtocol;

class ImageBoxPositionsTest {

  private static final String MERGED = "2x2_m1.1-2x1_c3-2"; // NON-NLS

  /** Three cells of CT series in a step, from the authoring scaffold. */
  private static JsonObject entry(String layout) {
    JsonObject entry =
        ProtocolScaffold.entry(
            "user.positions", "Positions", List.of("CT"), List.of(List.of("a", "b", "c")));
    if (layout == null) {
      return entry;
    }
    JsonObject weasis =
        JsonUtil.createObjectBuilder(entry.getJsonObject("weasis")) // NON-NLS
            .add("layouts", JsonUtil.createObjectBuilder().add("1", layout)) // NON-NLS
            .build();
    return ImageBoxPositions.write(
        JsonUtil.createObjectBuilder(entry).add("weasis", weasis).build()); // NON-NLS
  }

  private static double[] position(Document document, int displaySet) {
    HPDisplaySet ds = document.protocol().getDisplaySets().get(displaySet);
    return ds.getImageBoxes().getFirst().getDisplayEnvironmentSpatialPosition();
  }

  private static Document withoutLayouts(Document document) {
    WeasisExtensions w = document.weasis();
    return new Document(
        document.id(),
        document.protocol(),
        new WeasisExtensions(
            w.imageSets(),
            w.displaySets(),
            w.steps(),
            w.placement(),
            w.maskingProfile(),
            w.loading(),
            w.uiProfile(),
            w.extra(),
            Map.of()));
  }

  @Test
  void aGridHasEightCellsOnASideAtMost() {
    assertAll(
        () -> assertEquals(64, ImageBoxPositions.gridOf("8x8").cellCount()), // NON-NLS
        () -> assertNull(ImageBoxPositions.gridOf("9x8")), // NON-NLS
        () -> assertNull(ImageBoxPositions.gridOf("0x3")), // NON-NLS
        () -> assertEquals(64, ImageBoxPositions.derivedGrid(64).cellCount()),
        () ->
            assertThrows(
                IllegalArgumentException.class,
                () -> ImageBoxPositions.derivedGrid(65),
                "said in words, where a missing grid broke the writing of the positions"));
  }

  @Test
  void theImageBoxesStateThePlaceOfTheirCellInTheGridOfTheStep() {
    Document derived = ProtocolJson.fromJson(entry(null));
    Document merged = ProtocolJson.fromJson(entry(MERGED));
    assertAll(
        // the derived grid of three cells is one row: thirds of the width, the whole height
        () -> assertArrayEquals(new double[] {0, 1, 0.3333, 0}, position(derived, 0), 1e-9),
        () -> assertArrayEquals(new double[] {0.6667, 1, 1, 0}, position(derived, 2), 1e-9),
        // a tall cell on the left, three fifths wide, the upper left corner first
        () -> assertArrayEquals(new double[] {0, 1, 0.6, 0}, position(merged, 0), 1e-9),
        () -> assertArrayEquals(new double[] {0.6, 1, 1, 0.5}, position(merged, 1), 1e-9),
        () -> assertArrayEquals(new double[] {0.6, 0.5, 1, 0}, position(merged, 2), 1e-9));
  }

  @Test
  void aStepWithoutANamedGridTakesTheOneItsImageBoxesDescribe() {
    Document merged = withoutLayouts(ProtocolJson.fromJson(entry(MERGED)));
    Document column = withoutLayouts(ProtocolJson.fromJson(entry("3x1"))); // NON-NLS
    Document derived = ProtocolJson.fromJson(entry(null));
    assertAll(
        () -> assertEquals(MERGED, HangingEngine.gridOf(merged, 1, 3)),
        () ->
            assertEquals(
                "1x2", // NON-NLS
                HangingEngine.gridOf(merged, 1, 2),
                "a grid with a merged cell is meant for all the cells of the step"),
        () -> assertEquals("3x1", HangingEngine.gridOf(column, 1, 3)), // NON-NLS
        () -> assertEquals("3x1", HangingEngine.gridOf(column, 1, 2)), // NON-NLS
        () ->
            assertTrue(
                ImageBoxPositions.askedGrid(derived.protocol(), 1).isEmpty(),
                "the positions of the derived grid ask for nothing"),
        () -> assertEquals("1x2", HangingEngine.gridOf(derived, 1, 2))); // NON-NLS
  }

  @Test
  void theEditorReadsTheGridOfTheImageBoxesAndWritesThemAgain() {
    JsonObject foreign = ProtocolJson.toJson(withoutLayouts(ProtocolJson.fromJson(entry(MERGED))));
    ProtocolDraft draft = ProtocolDraft.of(foreign);
    ProtocolDraft.Step step = draft.steps().getFirst();
    String read = step.layout().id();
    step.setSizes(List.of(1, 1), List.of(1, 3));
    Document saved = ProtocolJson.fromJson(draft.toJson());
    assertAll(
        () -> assertNull(foreign.getJsonObject("weasis").get("layouts")), // NON-NLS
        () -> assertEquals(MERGED, read),
        () -> assertEquals("2x2_m1.1-2x1_r1-3", saved.weasis().layouts().get(1)), // NON-NLS
        () -> assertArrayEquals(new double[] {0.5, 1, 1, 0.75}, position(saved, 1), 1e-9),
        () -> assertArrayEquals(new double[] {0.5, 0.75, 1, 0}, position(saved, 2), 1e-9));
  }

  @Test
  void theDicomObjectStatesThePlaceOfEveryImageBox() {
    for (JsonObject entry : BuiltInProtocols.entries()) {
      Document document = ProtocolJson.fromJson(entry);
      Attributes dcm = ProtocolExchange.toDicom(document, false);
      for (Attributes displaySet : dcm.getSequence(Tag.DisplaySetsSequence)) {
        Attributes box = displaySet.getSequence(Tag.ImageBoxesSequence).getFirst();
        double[] p = box.getDoubles(Tag.DisplayEnvironmentSpatialPosition);
        assertTrue(
            p != null && p.length == 4 && p[0] < p[2] && p[1] > p[3],
            document.id() + ": upper left corner, then lower right"); // NON-NLS
      }
    }
  }

  /** Two screens side by side: one cell on the left one, two cells one above the other beside. */
  static HangingProtocol twoScreens() {
    HangingProtocol protocol = new HangingProtocol();
    // the right screen is defined first: the order of the definitions does not rank the screens
    for (double[] place : List.of(new double[] {0.5, 1, 1, 0}, new double[] {0, 1, 0.5, 0})) {
      HPScreenDefinition screen = new HPScreenDefinition();
      screen.setDisplayEnvironmentSpatialPosition(place);
      protocol.addNominalScreenDefinition(screen);
    }
    List<double[]> boxes =
        List.of(
            new double[] {0, 1, 0.5, 0},
            new double[] {0.5, 1, 1, 0.5},
            new double[] {0.5, 0.5, 1, 0});
    for (int i = 0; i < boxes.size(); i++) {
      HPDisplaySet displaySet = new HPDisplaySet();
      displaySet.setDisplaySetNumber(i + 1);
      displaySet.setDisplaySetPresentationGroup(1);
      HPImageBox box = new HPImageBox();
      box.setImageBoxNumber(1);
      box.setDisplayEnvironmentSpatialPosition(boxes.get(i));
      displaySet.addImageBox(box);
      protocol.addDisplaySet(displaySet);
    }
    return protocol;
  }

  @Test
  void theNominalScreensSayWhichScreenAnImageBoxSitsOn() {
    HangingProtocol protocol = twoScreens();
    HangingProtocol undefined = twoScreens();
    undefined.removeAllNominalScreenDefinitions();
    assertAll(
        () -> assertEquals(Map.of(1, 1, 2, 2, 3, 2), ImageBoxPositions.screens(protocol, 1)),
        () ->
            assertEquals(
                "2x1", // NON-NLS
                ImageBoxPositions.grid(protocol, Set.of(2, 3)).orElseThrow().id(),
                "the grid of the second screen alone"),
        () -> assertEquals("1x1", ImageBoxPositions.grid(protocol, Set.of(1)).orElseThrow().id()),
        () ->
            assertEquals(
                "2x2_m1.1-2x1", // NON-NLS
                ImageBoxPositions.askedGrid(protocol, 1).orElseThrow(),
                "in one window the step is folded into one grid"),
        () -> assertTrue(ImageBoxPositions.screens(undefined, 1).isEmpty()),
        () -> assertTrue(ImageBoxPositions.screens(protocol, 2).isEmpty(), "no such step"));
  }

  /** The scaffold of three cells whose third one, and the given others, name a screen role. */
  private static JsonObject onScreens(Map<Integer, String> roles) {
    JsonObject entry = entry(null);
    JsonObject weasis = entry.getJsonObject("weasis"); // NON-NLS
    JsonObjectBuilder displaySets =
        JsonUtil.createObjectBuilder(
            weasis.get("displaySets") instanceof JsonObject o // NON-NLS
                ? o
                : JsonValue.EMPTY_JSON_OBJECT);
    roles.forEach(
        (number, role) ->
            displaySets.add(
                String.valueOf(number),
                JsonUtil.createObjectBuilder().add("screen", role))); // NON-NLS
    return ImageBoxPositions.write(
        JsonUtil.createObjectBuilder(entry)
            .add(
                "weasis", // NON-NLS
                JsonUtil.createObjectBuilder(weasis).add("displaySets", displaySets)) // NON-NLS
            .build());
  }

  @Test
  void theScreensTheCellsNameAreWrittenAsNominalScreens() {
    JsonObject two = onScreens(Map.of(3, "viewer-2")); // NON-NLS
    Document document = ProtocolJson.fromJson(two);
    List<HPScreenDefinition> screens = document.protocol().getNominalScreenDefinitions();
    Document three = ProtocolJson.fromJson(onScreens(Map.of(2, "portrait", 3, "color"))); // NON-NLS
    List<HPScreenDefinition> roles = three.protocol().getNominalScreenDefinitions();
    Attributes dcm = ProtocolExchange.toDicom(document, false);
    // the entry no longer names a screen: the strips written for the roles go
    JsonObject back =
        ImageBoxPositions.write(
            JsonUtil.createObjectBuilder(two)
                .add(
                    "weasis", // NON-NLS
                    JsonUtil.createObjectBuilder(two.getJsonObject("weasis")) // NON-NLS
                        .remove("displaySets")) // NON-NLS
                .build());
    assertAll(
        () -> assertEquals(2, screens.size()),
        () ->
            assertArrayEquals(
                new double[] {0, 1, 0.5, 0},
                screens.get(0).getDisplayEnvironmentSpatialPosition(),
                1e-9,
                "the screen of the step first"),
        () ->
            assertArrayEquals(
                new double[] {0.5, 1, 1, 0},
                screens.get(1).getDisplayEnvironmentSpatialPosition(),
                1e-9),
        () -> assertEquals(1080, screens.get(1).getNumberOfVerticalPixels()),
        () -> assertEquals(8, screens.get(1).getScreenMinimumGrayscaleBitDepth()),
        // two cells side by side on the first screen, the third fills the second
        () -> assertArrayEquals(new double[] {0, 1, 0.25, 0}, position(document, 0), 1e-9),
        () -> assertArrayEquals(new double[] {0.25, 1, 0.5, 0}, position(document, 1), 1e-9),
        () -> assertArrayEquals(new double[] {0.5, 1, 1, 0}, position(document, 2), 1e-9),
        () ->
            assertEquals(
                Map.of(1, 1, 2, 1, 3, 2),
                ImageBoxPositions.screens(document.protocol(), 1),
                "a reader without the weasis block finds the screens again"),
        () ->
            assertEquals(
                "1x3", // NON-NLS
                HangingEngine.gridOf(document, 1, 3),
                "in one window the step keeps its derived grid, not the strips"),
        () -> assertEquals("1x3", ProtocolDraft.of(two).steps().getFirst().layout().id()),
        // the roles in their order: the step, the color screen, the upright one
        () -> assertEquals(3, roles.size()),
        () -> assertEquals(8, roles.get(1).getScreenMinimumColorBitDepth()),
        () -> assertEquals(1920, roles.get(2).getNumberOfVerticalPixels()),
        () -> assertEquals(1080, roles.get(2).getNumberOfHorizontalPixels()),
        () -> assertArrayEquals(new double[] {0.6667, 1, 1, 0}, position(three, 1), 1e-9),
        () -> assertArrayEquals(new double[] {0.3333, 1, 0.6667, 0}, position(three, 2), 1e-9),
        () -> assertEquals(2, dcm.getInt(Tag.NumberOfScreens, 0)),
        () -> assertEquals(2, dcm.getSequence(Tag.NominalScreenDefinitionSequence).size()),
        () ->
            assertNull(
                back.getJsonObject("dicom").get("NominalScreenDefinitionSequence")), // NON-NLS
        () ->
            assertArrayEquals(
                new double[] {0.6667, 1, 1, 0},
                position(ProtocolJson.fromJson(back), 2),
                1e-9,
                "one screen again: the whole environment"));
  }

  @Test
  void aDicomObjectOfAnEntryThatStatesNoScreenGetsItsDefinitions() {
    // an entry stored before the screens were written: roles in the weasis block only
    Document stored = ProtocolJson.fromJson(onScreens(Map.of(3, "viewer-2"))); // NON-NLS
    stored.protocol().removeAllNominalScreenDefinitions();
    Attributes dcm = ProtocolExchange.toDicom(stored, true);
    Attributes plain = ProtocolExchange.toDicom(ProtocolJson.fromJson(entry(null)), true);
    assertAll(
        () -> assertEquals(2, dcm.getSequence(Tag.NominalScreenDefinitionSequence).size()),
        () -> assertEquals(2, dcm.getInt(Tag.NumberOfScreens, 0)),
        () ->
            assertNull(
                plain.getSequence(Tag.NominalScreenDefinitionSequence),
                "a protocol on one screen defines none"));
  }

  @Test
  void theEditorIsToldTheScreensOfAStep() {
    ProtocolDraft named = ProtocolDraft.of(onScreens(Map.of(3, "viewer-2"))); // NON-NLS
    List<ProtocolDraft.ScreenView> roles = named.screensOf(named.steps().getFirst());
    // a protocol of another application: two screens defined, no role named
    JsonObject merged = entry(MERGED);
    JsonObject foreign =
        JsonUtil.createObjectBuilder(merged)
            .add(
                "dicom", // NON-NLS
                JsonUtil.createObjectBuilder(merged.getJsonObject("dicom")) // NON-NLS
                    .add(
                        "NominalScreenDefinitionSequence", // NON-NLS
                        JsonUtil.createArrayBuilder().add(screen(0.6, 1)).add(screen(0, 0.6))))
            .build();
    ProtocolDraft read = ProtocolDraft.of(foreign);
    List<ProtocolDraft.ScreenView> nominal = read.screensOf(read.steps().getFirst());
    ProtocolDraft plain = ProtocolDraft.of(merged);
    assertAll(
        () -> assertEquals(2, roles.size()),
        () -> assertEquals("", roles.get(0).role(), "the screen of the step first"),
        () -> assertEquals("viewer-2", roles.get(1).role()), // NON-NLS
        () -> assertEquals("1x2", roles.get(0).grid().id()), // NON-NLS
        () -> assertEquals("1x1", roles.get(1).grid().id()), // NON-NLS
        () -> assertEquals(2, roles.get(0).cells().size()),
        () -> assertArrayEquals(new double[] {0.5, 0, 1, 1}, roles.get(1).area(), 1e-9),
        () -> assertEquals(2, nominal.size()),
        () -> assertEquals("", nominal.get(0).role()),
        () -> assertEquals("viewer-1", nominal.get(1).role(), "as it is hung"), // NON-NLS
        () -> assertNull(nominal.get(0).grid(), "the cells keep their place in the grid"),
        () -> assertEquals(1, nominal.get(0).cells().size()),
        () -> assertEquals(2, nominal.get(1).cells().size()),
        () -> assertArrayEquals(new double[] {0.6, 0, 1, 1}, nominal.get(1).area(), 1e-9),
        () -> assertTrue(plain.screensOf(plain.steps().getFirst()).isEmpty()));
  }

  @Test
  void theScreenOfACellIsSetAndTakenBack() {
    ProtocolDraft draft = ProtocolDraft.of(onScreens(Map.of()));
    ProtocolDraft.Step step = draft.steps().getFirst();
    ProtocolDraft.Cell last = step.cells().getLast();
    draft.setScreen(last, "VIEWER-1"); // NON-NLS
    JsonObject named = draft.toJson();
    ProtocolDraft read = ProtocolDraft.of(named);
    ProtocolDraft.Cell again = read.steps().getFirst().cells().getLast();
    read.setScreen(again, null);
    assertAll(
        () -> assertEquals("viewer-1", last.screen()), // NON-NLS
        () -> assertEquals(2, draft.screensOf(step).size()),
        () ->
            assertEquals(
                2,
                named
                    .getJsonObject("dicom") // NON-NLS
                    .getJsonArray("NominalScreenDefinitionSequence") // NON-NLS
                    .size()),
        () -> assertNull(again.screen()),
        () ->
            assertTrue(
                read.screensOf(read.steps().getFirst()).isEmpty(),
                "the strips of the roles are gone with the last role"),
        () ->
            assertFalse(
                read.toJson()
                    .getJsonObject("dicom") // NON-NLS
                    .containsKey("NominalScreenDefinitionSequence")), // NON-NLS
        () ->
            assertThrows(
                IllegalArgumentException.class, () -> draft.setScreen(last, "left"))); // NON-NLS
  }

  private static JsonObjectBuilder screen(double left, double right) {
    return JsonUtil.createObjectBuilder()
        .add("NumberOfVerticalPixels", 1080) // NON-NLS
        .add("NumberOfHorizontalPixels", 1920) // NON-NLS
        .add(
            ImageBoxPositions.POSITION,
            JsonUtil.createArrayBuilder().add(left).add(1).add(right).add(0));
  }
}
