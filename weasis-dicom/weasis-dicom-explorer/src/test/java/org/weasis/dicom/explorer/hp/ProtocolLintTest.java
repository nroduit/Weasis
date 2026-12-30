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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.json.Json;
import jakarta.json.JsonObject;
import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.weasis.dicom.codec.hp.BuiltInProtocols;
import org.weasis.dicom.codec.hp.ProtocolDraft;
import org.weasis.dicom.codec.hp.ProtocolJson;

class ProtocolLintTest {

  @Test
  void theBuiltInLibraryHasNoRuleError() {
    assertAll(
        BuiltInProtocols.entries().stream()
            .map(
                e ->
                    (org.junit.jupiter.api.function.Executable)
                        () ->
                            assertEquals(
                                List.of(),
                                ProtocolLint.check(ProtocolJson.fromJson(e)),
                                e.getString("id"))) // NON-NLS
            .toList());
  }

  private static List<String> fusionErrors(String fusion) {
    return ProtocolLint.check(twoImageSets("{\"display\": {\"fusion\": %s}}".formatted(fusion)));
  }

  /** A CT and a PT image set, one display set on the CT with the given extension. */
  private static ProtocolJson.Document twoImageSets(String displaySet) {
    String entry =
        """
        {"id": "fused", "schema": 1,
         "dicom": {"HangingProtocolName": "Fused",
           "ImageSetsSequence": [
             {"ImageSetSelectorSequence": [],
              "TimeBasedImageSetsSequence": [{"ImageSetNumber": 1, "ImageSetSelectorCategory": "RELATIVE_TIME", "RelativeTime": [0, 0], "RelativeTimeUnits": "DAYS"}]},
             {"ImageSetSelectorSequence": [],
              "TimeBasedImageSetsSequence": [{"ImageSetNumber": 2, "ImageSetSelectorCategory": "RELATIVE_TIME", "RelativeTime": [0, 0], "RelativeTimeUnits": "DAYS"}]}],
           "DisplaySetsSequence": [
             {"ImageSetNumber": 1, "DisplaySetNumber": 1, "DisplaySetPresentationGroup": 1, "ImageBoxesSequence": [{"ImageBoxNumber": 1}]}]},
         "weasis": {
           "imageSets": {
             "1": {"selectors": [{"feature": "modality", "usage": "MATCH", "values": ["CT"]}]},
             "2": {"selectors": [{"feature": "modality", "usage": "MATCH", "values": ["PT"]}]}},
           "displaySets": {"1": %s}}}
        """
            .formatted(displaySet);
    try (var reader = Json.createReader(new StringReader(entry))) {
      return ProtocolJson.fromJson(reader.readObject());
    }
  }

  /** The editor keeps the rule a derivation reads when its last cell is removed. */
  @Test
  void anImageSetADerivationIsBuiltFromIsUsed() {
    assertAll(
        () ->
            assertEquals(
                List.of(),
                ProtocolLint.check(
                    twoImageSets(
                        "{\"derive\": {\"kind\": \"subtraction\", \"maskImageSet\": 2}}"))),
        () ->
            assertTrue(
                ProtocolLint.check(twoImageSets("{}")).stream()
                    .anyMatch(e -> e.contains("image set 2 is shown by no"))));
  }

  /** A cell given another rule kept the base of the rule it left, which the lint refuses. */
  @Test
  void aCellGivenAnotherRuleWritesItsOwnImageSetAsTheFusionBase() {
    ProtocolDraft draft =
        ProtocolDraft.of(
            ProtocolJson.toJson(
                twoImageSets("{\"display\": {\"fusion\": {\"base\": 1, \"overlay\": 2}}}")));
    ProtocolDraft.Cell cell = draft.steps().get(0).cells().get(0);

    // another cell keeps the rule the first one leaves
    draft.addCell(draft.steps().get(0), "CT", cell.rule()); // NON-NLS
    draft.assignRule(cell, draft.rules().get(1));

    ProtocolJson.Document written = draft.document();
    assertAll(
        () -> assertEquals(2, written.protocol().getImageSets().size()),
        () -> assertEquals(2, written.weasis().displaySets().get(1).display().fusion().base()),
        () ->
            assertTrue(
                ProtocolLint.check(written).stream().noneMatch(e -> e.contains("fusion base")),
                String.valueOf(ProtocolLint.check(written))));
  }

  @Test
  void anImageSetUsedOnlyAsAFusionOverlayIsShownAndAWrongFusionIsReported() {
    List<String> unknown = fusionErrors("{\"overlay\": 7}"); // NON-NLS
    List<String> wrongBase = fusionErrors("{\"base\": 2, \"overlay\": 2}"); // NON-NLS
    assertAll(
        () -> assertEquals(List.of(), fusionErrors("{\"overlay\": 2}")), // NON-NLS
        () -> assertEquals(List.of(), fusionErrors("{\"base\": 1, \"overlay\": 2}")),
        () ->
            assertTrue(
                unknown.stream().anyMatch(e -> e.contains("unknown image set 7")),
                String.valueOf(unknown)),
        () ->
            assertTrue(
                unknown.stream().anyMatch(e -> e.contains("image set 2 is shown by no")),
                String.valueOf(unknown)),
        () ->
            assertTrue(
                wrongBase.stream().anyMatch(e -> e.contains("fusion base")),
                String.valueOf(wrongBase)),
        () ->
            assertTrue(
                fusionErrors("{}").stream()
                    .anyMatch(e -> e.contains("needs an overlay")))); // NON-NLS
  }

  @Test
  void aBrokenFileReportsEachRuleError(@TempDir Path dir) throws IOException {
    String broken =
        """
        {"protocols": [
          {"id": "bad", "schema": 1,
           "dicom": {"HangingProtocolName": "Bad",
             "ImageSetsSequence": [
               {"ImageSetSelectorSequence": [],
                "TimeBasedImageSetsSequence": [{"ImageSetNumber": 1, "ImageSetSelectorCategory": "RELATIVE_TIME", "RelativeTime": [0, 0], "RelativeTimeUnits": "DAYS"}]},
               {"ImageSetSelectorSequence": [],
                "TimeBasedImageSetsSequence": [{"ImageSetNumber": 2, "ImageSetSelectorCategory": "RELATIVE_TIME", "RelativeTime": [0, 0], "RelativeTimeUnits": "DAYS"}]}],
             "DisplaySetsSequence": [
               {"ImageSetNumber": 1, "DisplaySetNumber": 1, "DisplaySetPresentationGroup": 1, "ImageBoxesSequence": [{"ImageBoxNumber": 1}]},
               {"ImageSetNumber": 1, "DisplaySetNumber": 2, "DisplaySetPresentationGroup": 1, "ImageBoxesSequence": [{"ImageBoxNumber": 1, "ImageBoxLayoutType": "TILED"}]}],
             "PartialDataDisplayHandling": "WHATEVER"},
           "weasis": {"imageSets": {"1": {"selectors": [{"feature": "orientation", "usage": "MATCH", "values": ["AXIAL"]}]}}}},
          {"id": "bad", "schema": 1, "dicom": {"HangingProtocolName": "Twice"}, "weasis": {}}
        ]}
        """;
    Path file = dir.resolve("bad.json"); // NON-NLS
    Files.writeString(file, broken);
    JsonObject report = ProtocolLint.check(file);
    List<String> first =
        report
            .getJsonArray("protocols")
            .getJsonObject(0)
            .getJsonArray("errors")
            .getValuesAs(jakarta.json.JsonString.class)
            .stream()
            .map(jakarta.json.JsonString::getString)
            .toList();
    String text = ProtocolLint.text(report);
    assertAll(
        () -> assertTrue(report.getInt("errors") >= 5, text), // NON-NLS
        () -> assertTrue(first.stream().anyMatch(e -> e.contains("tile dimensions")), text),
        () -> assertTrue(first.stream().anyMatch(e -> e.contains("selects everything")), text),
        () -> assertTrue(first.stream().anyMatch(e -> e.contains("shown by no display set")), text),
        () -> assertTrue(first.stream().anyMatch(e -> e.contains("WHATEVER")), text), // NON-NLS
        () ->
            assertTrue(
                report
                    .getJsonArray("protocols")
                    .getJsonObject(1)
                    .getJsonArray("errors")
                    .toString()
                    .contains("duplicate id"), // NON-NLS
                text),
        () -> assertTrue(Json.createObjectBuilder(report).build().containsKey("file"))); // NON-NLS
  }

  private static JsonObject entry(String weasis) {
    String entry =
        """
        {"id": "draft", "schema": 1,
         "dicom": {"HangingProtocolName": "Draft",
           "ImageSetsSequence": [
             {"ImageSetSelectorSequence": [],
              "TimeBasedImageSetsSequence": [{"ImageSetNumber": 1, "ImageSetSelectorCategory": "RELATIVE_TIME", "RelativeTime": [0, 0], "RelativeTimeUnits": "DAYS"}]}],
           "DisplaySetsSequence": [
             {"ImageSetNumber": 1, "DisplaySetNumber": 1, "DisplaySetPresentationGroup": 1, "ImageBoxesSequence": [{"ImageBoxNumber": 1}]}]},
         "weasis": %s}
        """
            .formatted(weasis);
    try (var reader = Json.createReader(new StringReader(entry))) {
      return reader.readObject();
    }
  }

  private static List<String> list(JsonObject report, String member) {
    return report
        .getJsonArray("protocols") // NON-NLS
        .getJsonObject(0)
        .getJsonArray(member)
        .getValuesAs(jakarta.json.JsonString.class)
        .stream()
        .map(jakarta.json.JsonString::getString)
        .toList();
  }

  private static JsonObject lint(String weasis) {
    return ProtocolLint.check("test", List.of(entry(weasis))); // NON-NLS
  }

  @Test
  void aMemberNothingActsOnIsToldAsAWarning() {
    JsonObject report =
        lint(
            """
            {"maskingProfile": "anonymous", "placement": {},
             "loading": {"strategy": "protocol", "skip": true},
             "displaySets": {"1": {"display": {"measurementProfile": "radiography"},
               "loading": {"strategy": "all", "skip": true}}}}
            """);
    List<String> warnings = list(report, "warnings"); // NON-NLS
    assertAll(
        // the one error is the image set of the fixture, which has no selector
        () -> assertEquals(1, report.getInt("errors"), ProtocolLint.text(report)), // NON-NLS
        () -> assertEquals(5, warnings.size(), String.valueOf(warnings)),
        () ->
            assertTrue(
                warnings.stream().anyMatch(w -> w.contains("'maskingProfile' is kept")),
                "an author must not count on a masking that is not applied"),
        () -> assertTrue(warnings.stream().anyMatch(w -> w.contains("'placement' is kept"))),
        () ->
            assertTrue(warnings.stream().anyMatch(w -> w.contains("'measurementProfile' is kept"))),
        () -> assertTrue(warnings.stream().anyMatch(w -> w.startsWith("loading: 'skip'"))),
        () ->
            assertTrue(
                warnings.stream().anyMatch(w -> w.contains("loading: 'strategy' has an effect"))));
  }

  @Test
  void theBuiltInLibraryIsWrittenWithTheVocabulary() {
    JsonObject report = ProtocolLint.check("built-in", List.copyOf(BuiltInProtocols.entries()));
    assertEquals(0, report.getInt("errors"), ProtocolLint.text(report)); // NON-NLS
  }

  @Test
  void theExamplesOfTheSkillHaveNoErrorAndNoWarning() throws IOException {
    Path examples = Path.of("../../skills/weasis-hanging-protocols/examples"); // NON-NLS
    List<Path> files;
    try (var stream = Files.list(examples)) {
      files = stream.filter(f -> f.toString().endsWith(".json")).toList(); // NON-NLS
    }
    assertTrue(files.size() >= 2, "the examples the skill names");
    for (Path file : files) {
      JsonObject report = ProtocolLint.check(file);
      assertAll(
          () -> assertEquals(0, report.getInt("errors"), ProtocolLint.text(report)), // NON-NLS
          () -> assertEquals(0, report.getInt("warnings"), ProtocolLint.text(report))); // NON-NLS
    }
  }

  @Test
  void whatTheReaderWouldDropWithoutAWordIsAnError() {
    JsonObject report =
        lint(
            """
            {"imageSet": {},
             "imageSets": {"1": {"labl": "x", "required": "true", "selectors": [
               {"feature": "kernel", "usage": "MATCH", "values": ["SOFT"]},
               {"feature": "orientation", "usage": "MATCH", "values": ["AXIAL", "TRANSVERSE"]},
               {"feature": "role", "usage": "EXCLUDE", "values": ["LOCALIZER"]},
               {"feature": "role", "usage": "PREFER", "prefer": "MIN"},
               {"feature": "sliceThickness", "usage": "PREFER"},
               {"feature": "volume", "usage": "MATCH", "values": [true]}]}},
             "displaySets": {
               "1": {"viewer": "mpr", "dock": "below", "repeat": "2", "shard": true,
                     "derive": {"kind": "mpr", "imageSet": 4},
                     "display": {"zoomMode": "fit", "position": "center", "window": 400,
                                 "projection": {"mode": "MAX"}}},
               "9": {"shared": true}},
             "steps": {"3": "weasis.ct"}}
            """);
    List<String> errors = list(report, "errors"); // NON-NLS
    String text = ProtocolLint.text(report);
    assertAll(
        () -> assertTrue(errors.stream().anyMatch(e -> e.contains("'imageSet' is not")), text),
        () -> assertTrue(errors.stream().anyMatch(e -> e.contains("'labl' is not")), text),
        () -> assertTrue(errors.stream().anyMatch(e -> e.contains("required is true or")), text),
        () -> assertTrue(errors.stream().anyMatch(e -> e.contains("'kernel' is not a")), text),
        () -> assertTrue(errors.stream().anyMatch(e -> e.contains("'TRANSVERSE' is not")), text),
        () -> assertTrue(errors.stream().anyMatch(e -> e.contains("usage 'EXCLUDE'")), text),
        () -> assertTrue(errors.stream().anyMatch(e -> e.contains("needs a number")), text),
        () -> assertTrue(errors.stream().anyMatch(e -> e.contains("needs values, or")), text),
        () -> assertTrue(errors.stream().anyMatch(e -> e.contains("viewer 'mpr'")), text),
        () -> assertTrue(errors.stream().anyMatch(e -> e.contains("dock 'below'")), text),
        () -> assertTrue(errors.stream().anyMatch(e -> e.contains("repeat is a number")), text),
        () -> assertTrue(errors.stream().anyMatch(e -> e.contains("'shard' is not")), text),
        () -> assertTrue(errors.stream().anyMatch(e -> e.contains("needs a plane")), text),
        () -> assertTrue(errors.stream().anyMatch(e -> e.contains("unknown image set 4")), text),
        () -> assertTrue(errors.stream().anyMatch(e -> e.contains("zoomMode 'fit'")), text),
        () -> assertTrue(errors.stream().anyMatch(e -> e.contains("'window' is not")), text),
        () -> assertTrue(errors.stream().anyMatch(e -> e.contains("unknown display set 9")), text),
        () -> assertTrue(errors.stream().anyMatch(e -> e.contains("presentation group 3")), text),
        () -> assertTrue(errors.stream().noneMatch(e -> e.contains("position '")), text),
        () -> assertTrue(errors.stream().noneMatch(e -> e.contains("'MAX'")), text),
        () -> assertTrue(errors.stream().noneMatch(e -> e.contains("volume")), text));
  }

  @Test
  void whatIsKeptWithoutEffectIsAWarning() {
    JsonObject report =
        lint(
            """
            {"imageSets": {"1": {"selectors": [{"feature": "modality", "usage": "MATCH", "values": ["CT"]}]}},
             "displaySets": {"1": {"derive": {"kind": "perfusion-map"}}}}
            """);
    List<String> warnings = list(report, "warnings"); // NON-NLS
    String text = ProtocolLint.text(report);
    assertAll(
        () -> assertEquals(0, report.getInt("errors"), text), // NON-NLS
        () -> assertEquals(1, report.getInt("warnings"), text), // NON-NLS
        () -> assertTrue(warnings.stream().anyMatch(w -> w.contains("perfusion-map")), text),
        () -> assertTrue(text.contains("warning: "), text)); // NON-NLS
  }

  @Test
  void theNonImageCellsAndThePlanesAreChecked() {
    ProtocolLint.Known known =
        new ProtocolLint.Known(
            id -> true, id -> true, id -> true, id -> true, "histogram"::equals); // NON-NLS
    String sets =
        """
        {"imageSets": {"1": {"selectors": [{"feature": "modality", "usage": "MATCH", "values": ["CT"]}]}},
         "displaySets": {"1": %s}}
        """;
    JsonObject right =
        ProtocolLint.check(
            "test", // NON-NLS
            List.of(
                entry(
                    sets.formatted(
                        """
                        {"cells": [{"type": "HISTOGRAM", "follows": 1}],
                         "display": {"mpr": {"planes": ["CORONAL", "AXIAL", "SAGITTAL"]}}}
                        """))),
            known);
    JsonObject wrong =
        ProtocolLint.check(
            "test", // NON-NLS
            List.of(
                entry(
                    sets.formatted(
                        """
                        {"viewer": "MPR",
                         "cells": [{"type": "PROFILE"}, {"kind": "x"}, {"type": "HISTOGRAM", "follows": 0}],
                         "display": {"mpr": {"planes": ["OBLIQUE"]}}}
                        """))),
            known);
    List<String> errors = list(wrong, "errors"); // NON-NLS
    List<String> warnings = list(wrong, "warnings"); // NON-NLS
    String text = ProtocolLint.text(wrong);
    assertAll(
        () -> assertEquals(0, right.getInt("errors"), ProtocolLint.text(right)), // NON-NLS
        () -> assertEquals(0, right.getInt("warnings"), ProtocolLint.text(right)), // NON-NLS
        () -> assertTrue(errors.stream().anyMatch(e -> e.contains("OBLIQUE")), text),
        () -> assertTrue(errors.stream().anyMatch(e -> e.contains("'kind' is not a member")), text),
        () -> assertTrue(errors.stream().anyMatch(e -> e.contains("type is missing")), text),
        () -> assertTrue(errors.stream().anyMatch(e -> e.contains("follows")), text),
        () -> assertTrue(warnings.stream().anyMatch(w -> w.contains("'PROFILE'")), text),
        () -> assertTrue(warnings.stream().anyMatch(w -> w.contains("on a MPR cell")), text));
  }

  @Test
  void aFileHoldsOneEntryAnArrayOrAProtocolsObject(@TempDir Path dir) throws IOException {
    String entry = entry("{}").toString();
    Path one = dir.resolve("one.json"); // NON-NLS
    Path array = dir.resolve("array.json"); // NON-NLS
    Path text = dir.resolve("text.json"); // NON-NLS
    Files.writeString(one, entry);
    Files.writeString(array, "[" + entry + "]"); // NON-NLS
    Files.writeString(text, "\"protocol\""); // NON-NLS
    assertAll(
        () -> assertEquals(1, ProtocolLint.entries(one).size()),
        () -> assertEquals(1, ProtocolLint.entries(array).size()),
        () -> assertThrows(IllegalArgumentException.class, () -> ProtocolLint.entries(text)));
  }

  @Test
  void anIdTheInstanceDoesNotKnowIsAWarning() {
    ProtocolLint.Known known =
        new ProtocolLint.Known(
            "weasis.ct.lung"::equals, // NON-NLS
            "weasis.turbo"::equals, // NON-NLS
            "weasis.vr.bone"::equals, // NON-NLS
            "weasis.ct"::equals, // NON-NLS
            id -> true);
    String block =
        """
        {"uiProfile": "%s", "steps": {"1": "weasis.ct"},
         "imageSets": {"1": {"selectors": [{"feature": "modality", "usage": "MATCH", "values": ["CT"]}]}},
         "displaySets": {"1": {"display": {"preset": "%s", "colorMap": "%s", "preset3d": "%s",
           "fusion": {"overlay": 1, "colorMap": "%s"}}}}}
        """;
    JsonObject right =
        ProtocolLint.check(
            "test", // NON-NLS
            List.of(
                entry(
                    block.formatted(
                        "weasis.ct", // NON-NLS
                        "weasis.ct.lung", // NON-NLS
                        "weasis.turbo", // NON-NLS
                        "weasis.vr.bone", // NON-NLS
                        "weasis.turbo"))), // NON-NLS
            known);
    JsonObject wrong =
        ProtocolLint.check(
            "test", // NON-NLS
            List.of(entry(block.formatted("ct", "lung", "weasis.vr.bone", "weasis.turbo", "hot"))),
            known);
    List<String> warnings = list(wrong, "warnings"); // NON-NLS
    String text = ProtocolLint.text(wrong);
    assertAll(
        () -> assertEquals(0, right.getInt("warnings"), ProtocolLint.text(right)), // NON-NLS
        () -> assertEquals(0, wrong.getInt("errors"), text), // NON-NLS
        () -> assertEquals(5, wrong.getInt("warnings"), text), // NON-NLS
        () -> assertTrue(warnings.stream().anyMatch(w -> w.contains("UI profile 'ct'")), text),
        () -> assertTrue(warnings.stream().anyMatch(w -> w.contains("preset 'lung'")), text),
        () ->
            assertTrue(
                warnings.stream().anyMatch(w -> w.contains("volume preset 'weasis.turbo'")),
                "a 2D map is no volume preset: " + text),
        () -> assertTrue(warnings.stream().anyMatch(w -> w.contains("color:maps --volume")), text));
  }

  /** A step of two cells whose image boxes state those positions. */
  private static ProtocolJson.Document positioned(String layout, String first, String second) {
    String entry =
        org.weasis.dicom.codec.hp.ProtocolScaffold.entry(
                "user.positions", "Positions", List.of("CT"), List.of(List.of("a", "b")))
            .toString();
    int one = entry.indexOf("\"DisplayEnvironmentSpatialPosition\":[");
    int two = entry.indexOf("\"DisplayEnvironmentSpatialPosition\":[", one + 1);
    String text =
        entry.substring(0, entry.indexOf('[', one))
            + first
            + entry.substring(entry.indexOf(']', one) + 1, entry.indexOf('[', two))
            + second
            + entry.substring(entry.indexOf(']', two) + 1);
    if (layout != null) {
      text = text.replace("\"weasis\":{", "\"weasis\":{\"layouts\":{\"1\":\"" + layout + "\"},");
    }
    return ProtocolJson.fromJson(Json.createReader(new StringReader(text)).readObject());
  }

  @Test
  void positionsOfImageBoxesThatAreNotFollowedAreNoted() {
    String left = "[0, 1, 0.5, 0]"; // NON-NLS
    String right = "[0.5, 1, 1, 0]"; // NON-NLS
    List<String> swapped = ProtocolLint.positionNotes(positioned(null, right, left));
    List<String> other = ProtocolLint.positionNotes(positioned("2x1", left, right)); // NON-NLS
    assertAll(
        () -> assertEquals(List.of(), ProtocolLint.positionNotes(positioned(null, left, right))),
        () ->
            assertEquals(
                List.of(),
                ProtocolLint.positionNotes(
                    positioned("2x1", "[0, 1, 1, 0.5]", "[0, 0.5, 1, 0]"))), // NON-NLS
        () ->
            assertTrue(
                swapped.size() == 1 && swapped.getFirst().contains("describe no grid"),
                String.valueOf(swapped)),
        () ->
            assertTrue(
                other.size() == 1
                    && other.getFirst().contains("describe the grid 1x2, layouts names 2x1"),
                String.valueOf(other)));
  }
}
