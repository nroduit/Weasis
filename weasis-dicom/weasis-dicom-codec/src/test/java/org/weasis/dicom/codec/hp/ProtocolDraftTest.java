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
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.json.JsonObject;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.dicom.codec.hp.FeatureSelector.Key;
import org.weasis.dicom.codec.hp.ProtocolDraft.Cell;
import org.weasis.dicom.codec.hp.ProtocolDraft.Rule;
import org.weasis.dicom.codec.hp.ProtocolDraft.Step;
import org.weasis.dicom.codec.hp.ProtocolJson.Document;

class ProtocolDraftTest {

  private static JsonObject chest() {
    return ProtocolScaffold.entry(
        "user.chest", // NON-NLS
        "Chest", // NON-NLS
        List.of("CT"), // NON-NLS
        List.of(
            List.of("Soft tissue", "Lung"), // NON-NLS
            List.of("Soft tissue", "prior: Soft tissue"))); // NON-NLS
  }

  @Test
  void everyBuiltInProtocolIsWrittenBackAsItWasRead() {
    for (JsonObject entry : BuiltInProtocols.entries()) {
      JsonObject written = ProtocolDraft.of(entry).toJson();
      // but for the place of the image boxes, which the draft states from the grid of the step
      Document before = ProtocolJson.fromJson(ImageBoxPositions.write(entry));
      Document after = ProtocolJson.fromJson(written);
      String id = before.id();
      assertAll(
          () -> assertEquals(before.weasis().toJson(), after.weasis().toJson(), id),
          () ->
              assertEquals(
                  ProtocolJson.toJson(before).getJsonObject(ProtocolJson.DICOM),
                  ProtocolJson.toJson(after).getJsonObject(ProtocolJson.DICOM),
                  id));
    }
  }

  @Test
  void theDraftShowsTheStepsTheCellsAndTheirRules() {
    ProtocolDraft draft = ProtocolDraft.of(chest());
    List<Step> steps = draft.steps();
    assertAll(
        () -> assertEquals("Chest", draft.name()), // NON-NLS
        () -> assertEquals(List.of("CT"), draft.modalities()), // NON-NLS
        () -> assertTrue(draft.enabled()),
        () -> assertEquals(2, steps.size()),
        () -> assertEquals("1x2", steps.get(0).grid()), // NON-NLS
        () -> assertEquals("Lung", steps.get(0).cells().get(1).label()), // NON-NLS
        () -> assertEquals(3, draft.rules().size()),
        () ->
            assertTrue(
                steps.get(0).cells().get(0).rule() == steps.get(1).cells().get(0).rule(),
                "the same label is the same rule"),
        () -> assertEquals(0, steps.get(0).cells().get(0).rule().prior()),
        () -> assertEquals(1, steps.get(1).cells().get(1).rule().prior()),
        () -> assertEquals(1, steps.get(0).cells().get(0).link(), "the cells of a step scroll"),
        () ->
            assertEquals(
                List.of("Modality = CT"), // NON-NLS
                steps.get(0).cells().get(0).rule().dicomSelectors()));
  }

  @Test
  void removingACellRenumbersWhatRefersToTheOthers() {
    ProtocolDraft draft = ProtocolDraft.of(chest());
    Step first = draft.steps().get(0);
    // the lung cell goes, and its rule with it: the prior image set becomes number 2
    assertTrue(draft.removeCell(first, first.cells().get(1)));
    Document document = draft.document();
    assertAll(
        () -> assertEquals(2, draft.rules().size()),
        () -> assertEquals(2, document.protocol().getImageSets().size()),
        () -> assertEquals(3, document.protocol().getDisplaySets().size()),
        () -> assertEquals(2, document.weasis().displaySets().get(2).onlyWith(), "follows"),
        () -> assertTrue(document.weasis().imageSets().get(2).sameAnatomy()),
        () -> assertEquals(1, document.protocol().getScrollingGroups().size(), "one cell alone"),
        () -> assertFalse(draft.removeCell(first, first.cells().get(0)), "the last cell stays"));
  }

  @Test
  void stepsAndCellsAreAddedMovedAndNamed() {
    ProtocolDraft draft = ProtocolDraft.of(chest());
    Step added = draft.addStep("Bone"); // NON-NLS
    added.setLabel("Bones"); // NON-NLS
    added.setUiProfile("weasis.ct"); // NON-NLS
    Cell second = draft.addCell(added, "Bone coronal", added.cells().get(0).rule()); // NON-NLS
    assertTrue(draft.moveCell(added, second, -1));
    assertTrue(draft.moveStep(added, -2));
    assertFalse(draft.moveStep(added, -1), "already the first");
    Document document = draft.document();
    assertAll(
        () -> assertEquals(3, document.protocol().getNumberOfPresentationGroups()),
        () ->
            assertEquals("Bones", document.protocol().getDisplaySetPresentationGroupDescription(1)),
        () ->
            assertEquals(
                "Bone coronal", document.protocol().getDisplaySets().get(0).getDisplaySetLabel()),
        () -> assertEquals("weasis.ct", document.weasis().steps().get(1)), // NON-NLS
        () -> assertEquals(4, document.protocol().getImageSets().size()),
        () -> assertEquals(3, document.weasis().displaySets().get(5).onlyWith(), "kept"));
  }

  @Test
  void aCellTakesItsPresentationAndTheRuleItsSelectors() {
    ProtocolDraft draft = ProtocolDraft.of(chest());
    Cell lung = draft.steps().get(0).cells().get(1);
    lung.setDisplay("preset", "ct.lung"); // NON-NLS
    lung.setDisplay("zoomMode", "best_fit"); // NON-NLS
    lung.setDisplay("zoomMode", null);
    lung.setInverted(true);
    lung.setSort("instance", true); // NON-NLS
    lung.setTiles(3, 2);
    lung.setHorizontalJustification("LEFT"); // NON-NLS
    lung.setViewer("MPR"); // NON-NLS
    lung.setLink(null);
    Rule rule = lung.rule();
    rule.setSelectors(
        List.of(
            FeatureSelector.match(Key.ORIENTATION, "AXIAL"), // NON-NLS
            FeatureSelector.prefer(Key.CT_KERNEL_FAMILY, 2, "LUNG"))); // NON-NLS
    rule.setRequired(true);
    rule.setPrior(2);

    ProtocolDraft read = ProtocolDraft.of(draft.toJson());
    Cell cell = read.steps().get(0).cells().get(1);
    Document document = read.document();
    assertAll(
        () -> assertEquals("ct.lung", cell.display("preset")), // NON-NLS
        () -> assertNull(cell.display("zoomMode")), // NON-NLS
        () -> assertTrue(cell.inverted()),
        () -> assertEquals("instance", cell.sort()), // NON-NLS
        () -> assertTrue(cell.sortDecreasing()),
        () -> assertEquals(3, cell.tileColumns()),
        () -> assertEquals(2, cell.tileRows()),
        () -> assertEquals("LEFT", cell.horizontalJustification()), // NON-NLS
        () -> assertEquals("MPR", cell.viewer()), // NON-NLS
        () -> assertNull(cell.link()),
        () -> assertNull(read.steps().get(0).cells().get(0).link(), "a group of one is no group"),
        () -> assertEquals(2, cell.rule().selectors().size()),
        () -> assertTrue(cell.rule().required()),
        () -> assertEquals(2, cell.rule().prior()),
        () -> assertEquals(1, document.protocol().getNumberOfPriorsReferenced()),
        () ->
            assertEquals(
                WeasisExtensions.ViewerType.MPR,
                document.weasis().displaySets().get(2).viewerType()));
    cell.setTiles(1, 1);
    cell.setSort(null, false);
    assertAll(() -> assertEquals(1, cell.tileColumns()), () -> assertNull(cell.sort()));
  }

  @Test
  void otherModalitiesReachTheRules() {
    ProtocolDraft draft = ProtocolDraft.of(chest());
    draft.setModalities(List.of("mr")); // NON-NLS
    Rule rule = draft.steps().get(0).cells().get(0).rule();
    assertEquals(List.of("Modality = MR"), rule.dicomSelectors()); // NON-NLS
    draft.setModalities(List.of("PT", "CT")); // NON-NLS
    assertAll(
        () -> assertEquals(List.of("PT", "CT"), draft.modalities()), // NON-NLS
        () -> assertEquals(List.of(), rule.dicomSelectors()),
        () -> assertEquals(Key.MODALITY, rule.selectors().getFirst().feature()),
        () ->
            assertEquals(
                2, ProtocolJson.fromJson(draft.toJson()).protocol().getImageSets().size() - 1));
  }

  @Test
  void aRuleWithAModalityOfItsOwnKeepsItWhenTheModalitiesOfTheProtocolChange() {
    JsonObject petCt =
        BuiltInProtocols.entries().stream()
            .filter(e -> "weasis.pt.ct".equals(e.getString("id"))) // NON-NLS
            .findFirst()
            .orElseThrow();
    ProtocolDraft draft = ProtocolDraft.of(petCt);
    List<List<String>> before = draft.rules().stream().map(Rule::dicomSelectors).toList();
    assertTrue(
        before.stream().anyMatch(r -> r.contains("Modality = CT")), // NON-NLS
        String.valueOf(before));

    // what the editor does while "PT, NM" is typed after PT
    draft.setModalities(List.of("PT", "N")); // NON-NLS
    draft.setModalities(List.of("PT", "NM")); // NON-NLS

    List<List<String>> after = draft.rules().stream().map(Rule::dicomSelectors).toList();
    assertAll(
        () -> assertEquals(List.of("PT", "NM"), draft.modalities()), // NON-NLS
        () ->
            assertEquals(
                before.stream().filter(r -> r.contains("Modality = CT")).count(), // NON-NLS
                after.stream().filter(r -> r.contains("Modality = CT")).count(), // NON-NLS
                "the CT rules still ask for CT"),
        () ->
            assertTrue(
                after.stream().noneMatch(r -> r.contains("Modality = PT")), // NON-NLS
                "the rules that followed the protocol follow it again: " + after));
  }

  @Test
  void aSharedRuleIsDetachedForOneCellAndWhatTheDraftDoesNotModelIsKept() {
    JsonObject entry =
        JsonUtil.createObjectBuilder(chest())
            .add("note", "kept") // NON-NLS
            .add(HangingEngine.ENABLED, false)
            .build();
    ProtocolDraft draft = ProtocolDraft.of(entry);
    Cell again = draft.steps().get(1).cells().get(0);
    Rule shared = again.rule();
    Rule own = draft.detachRule(again);
    draft.setEnabled(true);
    JsonObject written = draft.toJson();
    assertAll(
        () -> assertFalse(own == shared),
        () -> assertEquals(shared.selectors(), own.selectors()),
        () -> assertEquals(4, draft.rules().size()),
        () -> assertEquals("kept", written.getString("note")), // NON-NLS
        () -> assertFalse(written.containsKey(HangingEngine.ENABLED)),
        () -> assertTrue(draft.detachRule(again) == own, "already on its own"));
  }

  @Test
  void aCellIsSplitMergedAndSizedInTheGridOfItsStep() {
    ProtocolDraft draft = ProtocolDraft.blank("user.grid", "Grid", List.of("CT"), "A"); // NON-NLS
    ProtocolDraft.Step step = draft.steps().getFirst();
    ProtocolDraft.Cell a = step.cells().getFirst();
    assertEquals("1x1", step.grid()); // NON-NLS

    ProtocolDraft.Cell b = draft.splitCell(step, a, false, "B"); // NON-NLS
    assertEquals("1x2", step.grid(), "two halves side by side"); // NON-NLS
    ProtocolDraft.Cell c = draft.splitCell(step, b, true, "C"); // NON-NLS
    assertAll(
        () -> assertEquals("2x2_m1.1-2x1", step.grid(), "A keeps its size over both rows"),
        () -> assertEquals(List.of(a, b, c), step.cells()),
        () -> assertTrue(step.hasOwnGrid()));

    ProtocolDraft.Cell d = draft.splitCell(step, a, true, "D"); // NON-NLS
    assertAll(
        () -> assertEquals("2x2", step.grid(), "the merged place is cut where the rows are"),
        () -> assertEquals(List.of(a, b, d, c), step.cells(), "D takes the place under A"));

    assertTrue(step.setSizes(List.of(60, 40), List.of()));
    assertEquals("2x2_c3-2", step.grid()); // NON-NLS
    JsonObject stored = draft.toJson();
    assertEquals(
        "2x2_c3-2", // NON-NLS
        stored.getJsonObject("weasis").getJsonObject("layouts").getString("1")); // NON-NLS
    ProtocolDraft read = ProtocolDraft.of(stored);
    assertEquals("2x2_c3-2", read.steps().getFirst().grid()); // NON-NLS
    assertEquals(stored, read.toJson());

    assertEquals(List.of(d), draft.mergeDrops(step, a, true).orElseThrow());
    assertTrue(draft.mergeCell(step, a, true));
    assertAll(
        () -> assertEquals("2x2_m1.1-2x1_c3-2", step.grid()), // NON-NLS
        () -> assertEquals(List.of(a, b, c), step.cells()),
        () -> assertEquals(3, draft.rules().size(), "the rule of D left with it"));
    assertTrue(draft.mergeCell(step, b, true));
    assertEquals("1x2_c3-2", step.grid(), "the row no place separates is gone"); // NON-NLS
    assertTrue(draft.mergeDrops(step, b, false).isEmpty(), "nothing on the right of B");
    assertTrue(draft.mergeCell(step, a, false));
    assertAll(
        () -> assertEquals("1x1", step.grid()), // NON-NLS
        () -> assertEquals(List.of(a), step.cells()),
        () ->
            assertFalse(
                draft.toJson().getJsonObject("weasis").containsKey("layouts"), // NON-NLS
                "the grid the engine derives is not stored"));
  }

  @Test
  void aSplitInANarrowColumnWidensThePlacesBesideIt() {
    ProtocolDraft draft = ProtocolDraft.blank("user.grid", "Grid", List.of("CT"), "A"); // NON-NLS
    ProtocolDraft.Step step = draft.steps().getFirst();
    ProtocolDraft.Cell a = step.cells().getFirst();
    ProtocolDraft.Cell b = draft.splitCell(step, a, true, "B"); // NON-NLS
    assertEquals("2x1", step.grid(), "one above the other, kept as the grid of the step");
    draft.splitCell(step, b, false, "C"); // NON-NLS
    assertEquals("2x2_m1.1-1x2", step.grid()); // NON-NLS
    draft.splitCell(step, b, false, "D"); // NON-NLS
    assertAll(
        () -> assertEquals("2x3_m1.1-1x3_c1-1-2", step.grid(), "B and D share the half of B"),
        () -> assertEquals(4, step.cells().size()));
    ProtocolDraft.Cell e = draft.addCell(step, "E"); // NON-NLS
    assertEquals("3x3_m1.1-1x3_c1-1-2", step.grid(), "a row more for the cell without a place");
    assertEquals(5, draft.rules().size());
    draft.assignRule(e, a.rule());
    assertEquals(4, draft.rules().size(), "the rule E left is shown by no cell");
    step.resetGrid();
    assertEquals("2x3", step.grid()); // NON-NLS
  }

  @Test
  void theCellsOfAStepAreLinkedInGroups() {
    ProtocolDraft draft = ProtocolDraft.blank("user.links", "links", List.of("CT"), "a"); // NON-NLS
    ProtocolDraft.Step step = draft.steps().getFirst();
    for (String label : List.of("b", "c", "d", "e")) { // NON-NLS
      draft.addCell(step, label);
    }
    List<ProtocolDraft.Cell> cells = step.cells();
    int first = draft.newLink();
    cells.get(0).setLink(first);
    cells.get(2).setLink(first);
    int second = draft.newLink();
    cells.get(1).setLink(second);
    cells.get(3).setLink(second);
    cells.get(4).setLink(draft.newLink()); // alone: not written
    JsonObject written = draft.toJson();
    ProtocolDraft read = ProtocolDraft.of(written);
    ProtocolDraft.Step again = read.steps().getFirst();
    assertAll(
        () -> assertEquals(3, draft.linksOf(step).size()),
        () -> assertEquals(List.of(cells.get(0), cells.get(2)), draft.linked(step, first)),
        () ->
            assertEquals(
                "[{\"DisplaySetScrollingGroup\":[1,3]},{\"DisplaySetScrollingGroup\":[2,4]}]",
                written
                    .getJsonObject("dicom") // NON-NLS
                    .getJsonArray("SynchronizedScrollingSequence") // NON-NLS
                    .toString()),
        () -> assertEquals(2, read.linksOf(again).size()),
        () ->
            assertEquals(
                again.cells().get(0).link(), again.cells().get(2).link(), "the first group"),
        () -> assertNull(again.cells().get(4).link()));
  }

  @Test
  void aProtocolIsAutomaticUnlessItsEntrySaysOtherwise() {
    ProtocolDraft draft = ProtocolDraft.blank("user.knee", "knee", List.of("MR"), "a"); // NON-NLS
    boolean atFirst = draft.automatic();
    draft.setAutomatic(false);
    JsonObject written = draft.toJson();
    draft.setAutomatic(true);
    assertAll(
        () -> assertTrue(atFirst),
        () ->
            assertFalse(
                written.getJsonObject(ProtocolJson.WEASIS).getBoolean(WeasisExtensions.AUTOMATIC)),
        () -> assertFalse(ProtocolJson.fromJson(written).weasis().automatic()),
        () -> assertFalse(ProtocolDraft.of(written).automatic()),
        () -> assertTrue(ProtocolDraft.of(written).enabled(), "it stays a candidate"),
        () ->
            assertFalse(
                draft
                    .toJson()
                    .getJsonObject(ProtocolJson.WEASIS)
                    .containsKey(WeasisExtensions.AUTOMATIC)));
  }

  @Test
  void theDefinitionsNameTheAnatomyAndTheSide() {
    ProtocolDraft draft =
        ProtocolDraft.blank("user.knee", "knee", List.of("MR", "CT"), "a"); // NON-NLS
    draft.setAnatomy(new ProtocolDraft.Region("SCT", "61685007", "Lower limb")); // NON-NLS
    draft.setLaterality("l"); // NON-NLS
    JsonObject written = draft.toJson();
    ProtocolDraft read = ProtocolDraft.of(written);
    List<org.weasis.dicom.hp.HPDefinition> definitions =
        ProtocolJson.fromJson(written).protocol().getHangingProtocolDefinitions();
    read.setAnatomy(null);
    read.setLaterality(null);
    ProtocolDraft lastResort = ProtocolDraft.of(chest());
    lastResort.setModalities(List.of("CT")); // NON-NLS
    assertAll(
        () -> assertNull(ProtocolDraft.of(chest()).laterality()),
        () -> assertEquals(2, definitions.size(), "one per modality"),
        () ->
            assertTrue(
                definitions.stream()
                    .allMatch(
                        d ->
                            "L".equals(d.getLaterality())
                                && d.getAnatomicRegionCode().size() == 1
                                && "61685007"
                                    .equals(
                                        d.getAnatomicRegionCode()
                                            .iterator()
                                            .next()
                                            .getExistingCodeValue()))),
        () -> assertEquals("Lower limb", ProtocolDraft.of(written).anatomy().meaning()),
        () -> assertEquals("L", ProtocolDraft.of(written).laterality()),
        () -> assertNull(read.anatomy()),
        () -> assertNull(read.laterality()),
        () -> assertEquals(List.of("MR", "CT"), read.modalities(), "the modalities stay"),
        () ->
            assertThrows(
                IllegalArgumentException.class, () -> draft.setLaterality("left"))); // NON-NLS
  }
}
