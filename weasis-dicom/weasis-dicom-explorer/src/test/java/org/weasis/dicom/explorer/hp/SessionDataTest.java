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
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import jakarta.json.JsonObject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.util.LayeredDocument;
import org.weasis.dicom.explorer.DicomModel;

/** What a session holds beyond its layout, and where its local studies are looked for. */
class SessionDataTest {

  private static final Instant AT = Instant.parse("2026-12-16T10:00:00Z"); // NON-NLS
  private static final String STUDY = "1.2.3.s1"; // NON-NLS

  @AfterEach
  void forget() {
    LocalSources.clear();
  }

  /** The session of {@link SessionStoreTest} read from files, with a drawing and another study. */
  private static Session local(List<String> paths, boolean onClose) {
    Session base = SessionStoreTest.session("s1", AT, false); // NON-NLS
    return base.withSources(List.of(new Session.Source(Session.LOCAL, List.of(STUDY), paths)))
        .withDetail(
            new Session.Detail(
                Map.of("1.2.3.s1.1.9#0", "<presentation/>"), // NON-NLS
                "v1", // NON-NLS
                List.of(new Session.Source("dcm4chee", List.of("1.2.3.other"))), // NON-NLS
                Map.of(STUDY, "CT · Thorax"), // NON-NLS
                onClose));
  }

  @Test
  void thePathsAndTheDetailSurviveTheJsonRoundTrip() {
    Session session = local(List.of("/media/disc"), true); // NON-NLS
    JsonObject json = session.toJson();
    Session back = Session.fromJson(json);
    assertAll(
        () -> assertEquals(session.sources(), back.sources()),
        () -> assertEquals(List.of("/media/disc"), back.sources().getFirst().paths()), // NON-NLS
        () -> assertEquals(session.detail(), back.detail()),
        () -> assertTrue(back.detail().onClose()),
        () -> assertEquals("CT · Thorax", back.caption(STUDY)), // NON-NLS
        () -> assertEquals("1.2.3.unknown", back.caption("1.2.3.unknown")), // NON-NLS
        () -> assertEquals(2, back.allStudies().size()),
        () -> assertEquals(List.of(), Session.forbiddenKeys(json)));
  }

  @Test
  void aSessionKeptBeforeTheDetailExistedReadsAsALayoutAlone() {
    Session old = Session.fromJson(SessionStoreTest.session("s1", AT, false).toJson()); // NON-NLS
    assertAll(
        () -> assertTrue(old.detail().isEmpty()),
        () -> assertTrue(old.sources().getFirst().paths().isEmpty()),
        () -> assertFalse(old.toJson().containsKey("graphics"))); // NON-NLS
  }

  @Test
  void whatLeavesTheMachineNamesNoFile() {
    Session travelling = local(List.of("/media/disc"), false).withoutPaths(); // NON-NLS
    assertAll(
        () -> assertTrue(travelling.sources().getFirst().paths().isEmpty()),
        () -> assertFalse(travelling.toJson().toString().contains("/media/disc")), // NON-NLS
        () -> assertEquals(1, travelling.detail().graphics().size()));
  }

  @Test
  void aFolderStandsForTheFilesItHolds(@TempDir Path dir) throws IOException {
    Path folder = Files.createDirectory(dir.resolve("study")); // NON-NLS
    Path file = Files.createFile(folder.resolve("img1.dcm")); // NON-NLS
    LocalSources.loadedFrom(STUDY, file);
    LocalSources.loadedFrom(STUDY, folder);
    LocalSources.loadedFrom(null, folder);
    assertAll(
        () -> assertEquals(2, LocalSources.of(STUDY).size()),
        () -> assertEquals(List.of(folder.toString()), LocalSources.of(List.of(STUDY))),
        () -> assertTrue(LocalSources.of("1.2.3.other").isEmpty())); // NON-NLS
  }

  @Test
  void manyFilesGivenOneByOneBecomeTheirFolders(@TempDir Path dir) {
    for (int i = 0; i <= LocalSources.MAX_FILES; i++) {
      LocalSources.loadedFrom(STUDY, dir.resolve("img" + i + ".dcm")); // NON-NLS
    }
    assertEquals(List.of(dir.toAbsolutePath().normalize().toString()), LocalSources.of(STUDY));
  }

  @Test
  void onlyThePathsOfMissingStudiesThatCanBeReadAreLoaded(@TempDir Path dir) {
    Session session = local(List.of(dir.toString(), dir.resolve("gone").toString()), false);
    DicomModel empty = mock(DicomModel.class);
    DicomModel loaded = mock(DicomModel.class);
    when(loaded.getStudyNode(STUDY)).thenReturn(mock(MediaSeriesGroup.class));
    assertAll(
        () -> assertEquals(List.of(dir), SessionLoader.readablePaths(session, empty)),
        () -> assertEquals(List.of(STUDY), SessionLoader.missing(session, empty)),
        () -> assertTrue(SessionLoader.readablePaths(session, loaded).isEmpty()),
        () -> assertTrue(SessionLoader.missing(session, loaded).isEmpty()));
  }

  @Test
  void theFolderGivenAfterAMoveIsWhereTheNextRestoreLooks(@TempDir Path dir) {
    Session session = local(List.of("/media/disc"), false); // NON-NLS
    assertSame(session, SessionLoader.relocated(session), "nothing read in this run");
    LocalSources.loadedFrom(STUDY, dir);
    Session moved = SessionLoader.relocated(session);
    assertEquals(
        List.of(dir.toAbsolutePath().normalize().toString()), moved.sources().getFirst().paths());
  }

  @Test
  void theStoreKnowsTheSessionOfTheLastCloseAndWritesALabelWithoutUsingIt(@TempDir Path dir)
      throws IOException {
    LayeredDocument document = new LayeredDocument("hp.sessions.json", "sessions"); // NON-NLS
    document.configure(Optional.empty(), dir.resolve("hp.sessions.json")); // NON-NLS
    SessionStore store = new SessionStore(document, () -> 100, () -> 0);
    assertTrue(store.lastClosed().isEmpty());
    store.keep(SessionStoreTest.session("s0", AT.minusSeconds(60), false)); // NON-NLS
    store.keep(local(List.of("/media/disc"), true)); // NON-NLS
    Session last = store.lastClosed().orElseThrow();
    store.update(last.withLabel("my reading").withPinned(true)); // NON-NLS
    Session back = store.find("s1").orElseThrow(); // NON-NLS
    assertAll(
        () -> assertEquals("s1", last.id()), // NON-NLS
        () -> assertEquals("my reading", back.label()), // NON-NLS
        () -> assertTrue(back.pinned()),
        () -> assertEquals(AT, back.updated(), "a rename is not a use"));
  }
}
