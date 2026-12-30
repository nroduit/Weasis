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
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import jakarta.json.Json;
import jakarta.json.JsonObject;
import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;
import org.weasis.core.api.command.CommandFailure;
import org.weasis.core.api.command.CommandModel;
import org.weasis.core.api.command.CommandResult;
import org.weasis.core.api.command.CommandVocabulary;
import org.weasis.core.api.hp.HangingProtocolDocuments;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.MediaSeriesGroupNode;
import org.weasis.core.api.util.LayeredEntries.Origin;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.hp.BuiltInProtocols;
import org.weasis.dicom.codec.hp.HangingEngine.Candidate;
import org.weasis.dicom.codec.hp.ProtocolExchange;
import org.weasis.dicom.codec.hp.ProtocolJson;
import org.weasis.dicom.codec.hp.ProtocolScaffold;
import org.weasis.dicom.codec.hp.WeasisExtensions;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.StudyUid;
import org.weasis.dicom.hp.HangingProtocol;

class HpCommandsTest {

  private static final List<String> LINES =
      List.of(
          "hp:list",
          "hp:list --json",
          "hp:match",
          "hp:match --study 1.2.3 --protocol ct-chest",
          "hp:match --protocols /tmp/draft.json",
          "hp:apply",
          "hp:apply --study 1.2.3 --protocol ct-chest --step 2 --new-tab",
          "hp:apply --protocols /tmp/draft.json --json",
          "hp:open",
          "hp:open --study 1.2.3 --protocol weasis.ct --prior 1.2.4 --prior 1.2.5 --new-tab --json",
          "hp:compare --current 1.2.3 --prior 1.2.4",
          "hp:compare --current 1.2.3 --prior 1.2.4 --prior 1.2.5 --protocol weasis.ct --json",
          "hp:features",
          "hp:features --study 1.2.3",
          "hp:features --corpus /tmp/corpus --json",
          "hp:feature --series 1.2.3.4 --set mrWeighting=T2",
          "hp:feature --series 1.2.3.4 --set orientation=AXIAL --set laterality=L --by agent --json",
          "hp:sets",
          "hp:sets --view v1 --json",
          "hp:group --next",
          "hp:group --view v1 --index 2",
          "hp:group --view v1 --step 2",
          "hp:group --protocol weasis.ct",
          "hp:explain --cell 2",
          "hp:show --id weasis.ct",
          "hp:save --name \"CT reading\" --dry-run",
          "hp:save --name chest --id user.chest --view v1 --json",
          "hp:delete --id user.chest",
          "hp:correct --cell 2 --series 1.2.3.4",
          "hp:correct --view v1 --cell 1 --series 1.2.3.4 --apply --json",
          "hp:corrections",
          "hp:corrections --protocol weasis.ct --json",
          "hp:corrections --stats",
          "hp:validate --file /tmp/draft.json",
          "hp:validate --corpus /tmp/corpus",
          "hp:validate --corpus /tmp/corpus --protocols /tmp/draft.json --protocol ct-chest --json",
          "hp:validate --corpus /tmp/corpus --expected /tmp/corpus/hp-expected.json",
          "hp:export --id weasis.ct --out /tmp/ct.json",
          "hp:export --id weasis.ct --out /tmp/ct.dcm --dicom --plain --json",
          "hp:import --file /tmp/ct.dcm",
          "hp:import --file /tmp/ct.json --id user.ct --json",
          "hp:import --file /tmp/draft.json --dry-run",
          "hp:import --file /tmp/draft.json --force",
          "hp:vocabulary",
          "hp:vocabulary --json",
          "hp:draft --name \"CT chest\" --modality CT --cells \"Soft tissue,Lung\"",
          "hp:edit",
          "hp:edit --id weasis.ct --json",
          "hp:draft --name PET --id user.pet --modality PT --modality CT --cells Fused"
              + " --cells \"CT,prior:CT\" --out /tmp/draft.json --json");

  @Test
  void documentedCommandLinesParse() {
    Object model = new HpCommands();
    assertAll(
        LINES.stream()
            .map(
                line ->
                    (Executable)
                        () -> assertDoesNotThrow(() -> CommandModel.parse(model, line), line))
            .toList());
  }

  @Test
  void importStoresInTheUserLayerAndExportWritesItBack(@TempDir Path dir) throws IOException {
    HangingProtocolDocuments.protocols()
        .configure(Optional.empty(), dir.resolve(HangingProtocolDocuments.PROTOCOLS));
    try {
      Path source = dir.resolve("ct.json"); // NON-NLS
      Files.writeString(source, BuiltInProtocols.entries().getFirst().toString());
      CommandResult imported =
          CommandModel.execute(
              new HpCommands(),
              "import", // NON-NLS
              new String[] {"--file", source.toString(), "--id", "user.ct"}); // NON-NLS
      JsonObject body = Json.createReader(new StringReader(imported.body())).readObject();
      assertAll(
          () -> assertEquals(CommandResult.OK, imported.status(), imported.error()),
          () ->
              assertEquals(
                  "user.ct", body.getJsonArray("imported").getJsonObject(0).getString("protocol")),
          () -> assertTrue(body.getJsonArray("warnings").isEmpty()),
          () ->
              assertEquals(
                  Origin.USER,
                  HangingProtocolDocuments.protocols().find("user.ct").orElseThrow().origin()));

      Path dicom = dir.resolve("ct.dcm"); // NON-NLS
      CommandResult exported =
          CommandModel.execute(
              new HpCommands(),
              "export", // NON-NLS
              new String[] {"--id", "user.ct", "--out", dicom.toString()}); // NON-NLS
      JsonObject report = Json.createReader(new StringReader(exported.body())).readObject();
      assertAll(
          () -> assertEquals(CommandResult.OK, exported.status(), exported.error()),
          () -> assertEquals("dicom", report.getString("format"), "by the extension"),
          () -> assertTrue(ProtocolExchange.isDicom(dicom)),
          () -> assertEquals("user.ct", ProtocolExchange.readDicom(dicom).document().id()));
      assertTrue(
          CommandModel.execute(
                      new HpCommands(),
                      "import", // NON-NLS
                      new String[] {"--file", dir.resolve("none.dcm").toString()}) // NON-NLS
                  .status()
              != CommandResult.OK);
    } finally {
      HangingProtocolDocuments.protocols().configure(Optional.empty(), dir.resolve("x.json"));
    }
  }

  @Test
  void theNamespaceFollowsTheVocabulary() {
    assertEquals(List.of(), CommandVocabulary.violations("hp", new HpCommands())); // NON-NLS
  }

  @Test
  void validateNeedsItsCorpusOrAFile() {
    CommandResult result =
        CommandModel.execute(new HpCommands(), "validate", new String[0]); // NON-NLS
    assertTrue(result.status() != CommandResult.OK, String.valueOf(result.status()));
  }

  @Test
  void theStudyComesFromTheOptionTheSelectionOrTheOnlyLoadedOne() {
    DicomModel model = mock(DicomModel.class);
    MediaSeriesGroup patient = mock(MediaSeriesGroup.class);
    MediaSeriesGroup study = mock(MediaSeriesGroup.class);
    MediaSeriesGroup other = mock(MediaSeriesGroup.class);
    DicomSeries selected = mock(DicomSeries.class);
    when(model.getStudyNode("1.2.3")).thenReturn(study); // NON-NLS
    when(model.getChildren(MediaSeriesGroupNode.rootNode)).thenReturn(List.of(patient));
    when(model.getParent(selected, DicomModel.study)).thenReturn(other);

    HpCommands none = new HpCommands().with(() -> model, List::of, List::of);
    HpCommands withSelection =
        new HpCommands().with(() -> model, List::of, () -> List.of(selected));

    when(model.getChildren(patient)).thenReturn(List.of(study));
    MediaSeriesGroup only = none.resolveStudy(model, null);
    when(model.getChildren(patient)).thenReturn(List.of(study, other));
    assertAll(
        () -> assertSame(study, none.resolveStudy(model, new StudyUid("1.2.3"))), // NON-NLS
        () -> assertSame(only, study),
        () -> assertSame(other, withSelection.resolveStudy(model, null)),
        () ->
            assertTrue(
                assertThrows(IllegalArgumentException.class, () -> none.resolveStudy(model, null))
                    .getMessage()
                    .contains("--study")), // NON-NLS
        () ->
            assertThrows(
                CommandFailure.class,
                () -> none.resolveStudy(model, new StudyUid("9.9")))); // NON-NLS
  }

  @Test
  void aProtocolFileHoldsAnArrayOrAProtocolsObject(@TempDir Path dir) throws IOException {
    HangingProtocol protocol = new HangingProtocol();
    protocol.setHangingProtocolName("Draft"); // NON-NLS
    String entry =
        ProtocolJson.toJson("draft", protocol, WeasisExtensions.NONE).toString(); // NON-NLS
    Path array = dir.resolve("array.json"); // NON-NLS
    Path object = dir.resolve("object.json"); // NON-NLS
    Files.writeString(array, "[" + entry + "]"); // NON-NLS
    Files.writeString(object, "{\"protocols\":[" + entry + "]}"); // NON-NLS
    List<Candidate> fromArray = HpCommands.Validate.readProtocols(array);
    List<Candidate> fromObject = HpCommands.Validate.readProtocols(object);
    assertAll(
        () -> assertEquals(1, fromArray.size()),
        () -> assertEquals("draft", fromArray.getFirst().document().id()), // NON-NLS
        () ->
            assertEquals(
                "Draft",
                fromObject.getFirst().document().protocol().getHangingProtocolName()), // NON-NLS
        () -> assertTrue(fromArray.getFirst().enabled()));
  }

  private static JsonObject json(CommandResult result) {
    assertEquals(CommandResult.OK, result.status(), result.error());
    return Json.createReader(new StringReader(result.body())).readObject();
  }

  @Test
  void aDraftIsWrittenCheckedAndImported(@TempDir Path dir) throws IOException {
    HangingProtocolDocuments.protocols()
        .configure(Optional.empty(), dir.resolve(HangingProtocolDocuments.PROTOCOLS));
    try {
      Path draft = dir.resolve("draft.json"); // NON-NLS
      HpCommands commands = new HpCommands().with(() -> null, List::of, List::of);
      JsonObject written =
          json(
              CommandModel.execute(
                  commands,
                  "draft", // NON-NLS
                  new String[] {
                    "--name", "CT chest", "--modality", "CT", // NON-NLS
                    "--cells", "Soft tissue,Lung", "--cells",
                        "Soft tissue,prior:Soft tissue", // NON-NLS
                    "--out", draft.toString() // NON-NLS
                  }));
      JsonObject check = ProtocolLint.check(draft);
      JsonObject tried =
          json(
              CommandModel.execute(
                  commands,
                  "import", // NON-NLS
                  new String[] {"--file", draft.toString(), "--dry-run"})); // NON-NLS
      boolean storedByTheDryRun =
          HangingProtocolDocuments.protocols().find("user.ct-chest").isPresent(); // NON-NLS
      JsonObject imported =
          json(
              CommandModel.execute(
                  commands, "import", new String[] {"--file", draft.toString()})); // NON-NLS
      assertAll(
          () -> assertEquals("user.ct-chest", written.getString("protocol")), // NON-NLS
          () -> assertEquals(2, written.getJsonArray("steps").size()), // NON-NLS
          () ->
              assertEquals("1x2", written.getJsonArray("steps").getJsonObject(0).getString("grid")),
          () -> assertEquals(0, check.getInt("errors"), ProtocolLint.text(check)), // NON-NLS
          () -> assertEquals(0, check.getInt("warnings"), ProtocolLint.text(check)), // NON-NLS
          () -> assertFalse(tried.getBoolean("saved")), // NON-NLS
          () -> assertFalse(storedByTheDryRun),
          () -> assertEquals(0, tried.getJsonObject("check").getInt("errors")), // NON-NLS
          () -> assertTrue(imported.getBoolean("saved")), // NON-NLS
          () ->
              assertEquals(
                  Origin.USER,
                  HangingProtocolDocuments.protocols()
                      .find("user.ct-chest") // NON-NLS
                      .orElseThrow()
                      .origin()));
    } finally {
      HangingProtocolDocuments.protocols().configure(Optional.empty(), dir.resolve("x.json"));
    }
  }

  @Test
  void aFileWithErrorsIsNotImportedUnlessForced(@TempDir Path dir) throws IOException {
    HangingProtocolDocuments.protocols()
        .configure(Optional.empty(), dir.resolve(HangingProtocolDocuments.PROTOCOLS));
    try {
      JsonObject entry =
          ProtocolScaffold.entry(
              "user.typo", "Typo", List.of("CT"), List.of(List.of("Axial"))); // NON-NLS
      Path file = dir.resolve("typo.json"); // NON-NLS
      Files.writeString(
          file, entry.toString().replace("\"feature\":\"role\"", "\"feature\":\"rolle\""));
      HpCommands commands = new HpCommands().with(() -> null, List::of, List::of);
      String[] plain = {"--file", file.toString()}; // NON-NLS
      CommandResult refused = CommandModel.execute(commands, "import", plain); // NON-NLS
      boolean storedAfterTheRefusal =
          HangingProtocolDocuments.protocols().find("user.typo").isPresent(); // NON-NLS
      JsonObject tried =
          json(
              CommandModel.execute(
                  commands,
                  "import", // NON-NLS
                  new String[] {"--file", file.toString(), "--dry-run"})); // NON-NLS
      JsonObject forced =
          json(
              CommandModel.execute(
                  commands,
                  "import", // NON-NLS
                  new String[] {"--file", file.toString(), "--force"})); // NON-NLS
      assertAll(
          () -> assertTrue(refused.status() != CommandResult.OK),
          () -> assertTrue(refused.error().contains("rolle"), refused.error()), // NON-NLS
          () -> assertFalse(storedAfterTheRefusal),
          () -> assertEquals(1, tried.getJsonObject("check").getInt("errors")), // NON-NLS
          () -> assertFalse(tried.getBoolean("saved")), // NON-NLS
          () -> assertTrue(forced.getBoolean("saved")), // NON-NLS
          () ->
              assertTrue(
                  HangingProtocolDocuments.protocols().find("user.typo").isPresent())); // NON-NLS
    } finally {
      HangingProtocolDocuments.protocols().configure(Optional.empty(), dir.resolve("x.json"));
    }
  }

  @Test
  void editAsksForTheEditorOfAKnownProtocolOrOfANewOne() {
    List<String> asked = new ArrayList<>();
    HangingProtocolDocuments.protocols().setBuiltIn(BuiltInProtocols.entries());
    HpCommands commands = new HpCommands().withEditorOpener(asked::add);
    JsonObject opened =
        json(
            CommandModel.execute(
                commands, "edit", new String[] {"--id", "weasis.ct", "--json"})); // NON-NLS
    CommandModel.execute(commands, "edit", new String[] {}); // NON-NLS
    assertAll(
        () -> assertEquals("opened", opened.getString("editor")), // NON-NLS
        () -> assertEquals("weasis.ct", opened.getString("protocol")), // NON-NLS
        () -> assertEquals(Arrays.asList("weasis.ct", null), asked), // NON-NLS
        () ->
            assertNotEquals(
                CommandResult.OK,
                CommandModel.execute(commands, "edit", new String[] {"--id", "no.such"}) // NON-NLS
                    .status()));
  }

  @Test
  void theVocabularyListsTheFeaturesAndTheMembers() {
    JsonObject vocabulary =
        json(
            CommandModel.execute(
                new HpCommands(), "vocabulary", new String[] {"--json"})); // NON-NLS
    assertAll(
        () -> assertFalse(vocabulary.getJsonArray("features").isEmpty()), // NON-NLS
        () -> assertFalse(vocabulary.getJsonArray("displaySet").isEmpty()), // NON-NLS
        () -> assertEquals("1x2", vocabulary.getJsonObject("grids").getString("2"))); // NON-NLS
  }

  @Test
  void aProtocolFileMayHoldOneEntry(@TempDir Path dir) throws IOException {
    Path one = dir.resolve("one.json"); // NON-NLS
    Files.writeString(
        one,
        ProtocolScaffold.entry("one", "One", List.of("MR"), List.of(List.of("T1")))
            .toString()); // NON-NLS
    assertEquals("one", HpCommands.Validate.readProtocols(one).getFirst().document().id());
  }
}
