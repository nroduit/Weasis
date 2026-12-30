/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.hp;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.json.JsonObject;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.weasis.core.api.hp.HangingProtocolDocuments;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.core.api.util.LayeredEntries.Origin;
import org.weasis.dicom.codec.hp.BuiltInProtocols;
import org.weasis.dicom.codec.hp.DerivationTables;
import org.weasis.dicom.codec.hp.FeatureSelector;
import org.weasis.dicom.codec.hp.FeatureSelector.Key;
import org.weasis.dicom.codec.hp.HangingEngine;
import org.weasis.dicom.codec.hp.HangingPlan.CellPlan;
import org.weasis.dicom.codec.hp.HangingPlan.Match;
import org.weasis.dicom.codec.hp.InterestProvider;
import org.weasis.dicom.codec.hp.ProtocolDraft;
import org.weasis.dicom.codec.hp.ProtocolDraft.Cell;
import org.weasis.dicom.codec.hp.ProtocolDraft.Step;
import org.weasis.dicom.codec.hp.SeriesFeatureExtractor;
import org.weasis.dicom.codec.hp.StudySeries;
import org.weasis.dicom.explorer.hp.ProtocolEditing.Problems;
import org.weasis.dicom.explorer.hp.ProtocolEditing.Sample;
import org.weasis.dicom.explorer.hp.ProtocolLint.Known;

class ProtocolEditingTest {

  @BeforeEach
  void installLayers(@TempDir Path dir) {
    HangingProtocolDocuments.protocols().setBuiltIn(BuiltInProtocols.entries());
    HangingProtocolDocuments.protocols()
        .configure(Optional.empty(), dir.resolve(HangingProtocolDocuments.PROTOCOLS));
  }

  @AfterEach
  void clear(@TempDir Path dir) {
    HangingProtocolDocuments.protocols().configure(Optional.empty(), dir.resolve("x.json"));
  }

  private static Sample sample() {
    SeriesFeatureExtractor extractor =
        new SeriesFeatureExtractor(new DerivationTables(), InterestProvider.NONE);
    return new Sample(
        StudySeries.of(
            List.of(
                ExplorerFixtures.ctSeries("1.2.1", "B30f", 6, "CT"), // NON-NLS
                ExplorerFixtures.ctSeries("1.2.2", "B70f", 6, "CT")), // NON-NLS
            extractor),
        List.of());
  }

  @Test
  void aBuiltInIsEditedAsACopyOfTheUser() throws IOException {
    assertFalse(ProtocolEditing.isOwn("weasis.ct")); // NON-NLS
    ProtocolDraft draft = ProtocolEditing.open("weasis.ct"); // NON-NLS
    ProtocolEditing.toOwn(draft);
    draft.setName("My CT"); // NON-NLS
    String id = ProtocolEditing.save(draft, Known.ANY);
    assertAll(
        () -> assertEquals("weasis.ct.copy", id), // NON-NLS
        () -> assertTrue(ProtocolEditing.isOwn(id)),
        () ->
            assertEquals(
                Origin.USER, HangingProtocolDocuments.protocols().find(id).orElseThrow().origin()),
        () -> assertEquals("My CT", ProtocolEditing.open(id).name()), // NON-NLS
        () -> assertEquals("SINGLE_USER", ProtocolEditing.open(id).level()), // NON-NLS
        () -> assertEquals("weasis.ct.copy2", ProtocolEditing.freeId("weasis.ct.copy")), // NON-NLS
        () -> assertThrows(IllegalArgumentException.class, () -> ProtocolEditing.open("no.such")));
  }

  /**
   * The current series of a comparison is shown only beside its prior ({@code onlyWith}). Removing
   * the prior cell kept that condition and the image set of the prior, which no cell showed any
   * more: the lint refused the save, and the editor shows neither.
   */
  @Test
  void aComparisonWhosePriorCellIsRemovedCanBeSaved() throws IOException {
    ProtocolDraft draft = ProtocolEditing.open("weasis.ct"); // NON-NLS
    ProtocolEditing.toOwn(draft);
    int rules = draft.rules().size();
    boolean removed = false;
    for (ProtocolDraft.Step step : draft.steps()) {
      for (ProtocolDraft.Cell cell : List.copyOf(step.cells())) {
        if (cell.rule().prior() != 0 && step.cells().size() > 1) {
          removed |= draft.removeCell(step, cell);
        }
      }
    }
    assertTrue(removed, "the built-in CT protocol compares with a prior");

    String id = ProtocolEditing.save(draft, Known.ANY);
    ProtocolDraft saved = ProtocolEditing.open(id);
    assertAll(
        () -> assertEquals(rules - 1, saved.rules().size(), "the image set of the prior is gone"),
        () -> assertTrue(saved.rules().stream().allMatch(r -> r.prior() == 0)),
        () ->
            assertTrue(
                saved.document().weasis().displaySets().values().stream()
                    .allMatch(d -> d.onlyWith() == null),
                "no cell waits for a prior that nothing shows"));
  }

  @Test
  void aNameWhoseIdIsTakenByAnotherProtocolGetsAnIdOfItsOwn() {
    Map<String, String> library = new HashMap<>();
    library.put("user.ct-chest", "CT chest"); // NON-NLS
    library.put("user.protocol", "胸部"); // NON-NLS
    Function<String, Optional<String>> names = id -> Optional.ofNullable(library.get(id));
    assertAll(
        () -> assertEquals("user.new", ProtocolEditing.idForName("New", names)), // NON-NLS
        () ->
            assertEquals(
                "user.ct-chest",
                ProtocolEditing.idForName("CT chest", names), // NON-NLS
                "saved again under its name, the protocol is replaced"),
        () ->
            assertEquals(
                "user.ct-chest2",
                ProtocolEditing.idForName("ct-chest", names), // NON-NLS
                "another name with the same id does not replace it"),
        () ->
            assertEquals(
                "user.protocol2",
                ProtocolEditing.idForName("腹部", names), // NON-NLS
                "names without Latin letters all derive the same id"));
  }

  @Test
  void theDraftIsCheckedAndASaveWithAnErrorIsRefused() {
    ProtocolDraft draft = ProtocolEditing.create("Chest", "CT", "Soft"); // NON-NLS
    Problems clean = ProtocolEditing.check(draft, Known.ANY);
    draft.setName(" ");
    Problems unnamed = ProtocolEditing.check(draft, Known.ANY);
    assertAll(
        () -> assertEquals("user.chest", draft.id()), // NON-NLS
        () -> assertTrue(clean.errors().isEmpty(), clean.errors().toString()),
        () -> assertFalse(unnamed.errors().isEmpty()),
        () ->
            assertThrows(IllegalStateException.class, () -> ProtocolEditing.save(draft, Known.ANY)),
        () -> assertTrue(HangingProtocolDocuments.protocols().find("user.chest").isEmpty()));
  }

  @Test
  void thePreviewFollowsTheRuleOfACell() {
    ProtocolDraft draft = ProtocolEditing.create("Chest", "CT", "Soft"); // NON-NLS
    Step step = draft.steps().getFirst();
    Cell lung = draft.addCell(step, "Lung"); // NON-NLS
    Sample sample = sample();
    Map<Integer, List<CellPlan>> before = ProtocolEditing.preview(draft, sample);
    lung.rule().setSelectors(List.of(FeatureSelector.match(Key.MODALITY, "MR"))); // NON-NLS
    Map<Integer, List<CellPlan>> none = ProtocolEditing.preview(draft, sample);
    lung.rule().setSelectors(List.of(FeatureSelector.match(Key.CT_KERNEL, "B70F"))); // NON-NLS
    Map<Integer, List<CellPlan>> sharp = ProtocolEditing.preview(draft, sample);
    assertAll(
        () -> assertEquals("1.2.1", before.get(1).getFirst().series()), // NON-NLS
        () -> assertEquals("1.2.2", before.get(2).getFirst().series(), "the next series"),
        () -> assertNull(none.get(2), "a cell without a series is left out of the step"),
        () -> assertEquals("1.2.2", sharp.get(2).getFirst().series()), // NON-NLS
        () -> assertEquals(Match.EXACT, sharp.get(2).getFirst().match()),
        () -> assertFalse(sample.describe("1.2.2").isBlank())); // NON-NLS
  }

  @Test
  void theGridOfAStepIsHungWhenEveryCellHasASeries() {
    ProtocolDraft draft = ProtocolEditing.create("Chest", "CT", "Soft"); // NON-NLS
    Step step = draft.steps().getFirst();
    Cell soft = step.cells().getFirst();
    Cell lung = draft.splitCell(step, soft, true, "Lung"); // NON-NLS
    assertTrue(step.setSizes(List.of(), List.of(70, 30)));
    Sample sample = sample();
    String hung =
        HangingEngine.plan(draft.document(), sample.series(), sample.priors())
            .steps()
            .getFirst()
            .layout()
            .grid();
    Problems clean = ProtocolEditing.check(draft, Known.ANY);
    lung.rule().setSelectors(List.of(FeatureSelector.match(Key.MODALITY, "MR"))); // NON-NLS
    String partial =
        HangingEngine.plan(draft.document(), sample.series(), sample.priors())
            .steps()
            .getFirst()
            .layout()
            .grid();
    JsonObject entry = draft.toJson();
    JsonObject broken =
        JsonUtil.createObjectBuilder(entry)
            .add(
                "weasis", // NON-NLS
                JsonUtil.createObjectBuilder(entry.getJsonObject("weasis")) // NON-NLS
                    .add(
                        "layouts", // NON-NLS
                        JsonUtil.createObjectBuilder()
                            .add("1", "1x1") // NON-NLS
                            .add("2", "2x2"))) // NON-NLS
            .build();
    String report = ProtocolLint.check("test", List.of(broken), Known.ANY).toString(); // NON-NLS
    assertAll(
        () -> assertEquals("2x1_r7-3", hung), // NON-NLS
        () -> assertTrue(clean.errors().isEmpty(), clean.errors().toString()),
        () -> assertTrue(clean.warnings().isEmpty(), clean.warnings().toString()),
        () -> assertEquals("1x1", partial, "one cell left: the grid of one cell"), // NON-NLS
        () -> assertTrue(report.contains("layouts.1: 1x1 has 1 cells for the 2"), report),
        () -> assertTrue(report.contains("layouts.2: no display set"), report));
  }
}
