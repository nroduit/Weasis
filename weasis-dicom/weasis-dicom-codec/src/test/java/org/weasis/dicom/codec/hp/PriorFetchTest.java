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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.weasis.dicom.codec.hp.ProtocolJson.Document;

/** Which studies of an archive the prior image sets of a protocol ask for. */
class PriorFetchTest {

  private static final List<StudySeries> CURRENT = MammographyHangingTest.CURRENT;

  private static Document mammography() {
    return BuiltInProtocols.entries().stream()
        .map(ProtocolJson::fromJson)
        .filter(d -> "weasis.mg".equals(d.id())) // NON-NLS
        .findFirst()
        .orElseThrow();
  }

  /** What the archive lists: two older studies, a later one and the current study itself. */
  private static Map<String, LocalDateTime> archive() {
    Map<String, LocalDateTime> archive = new LinkedHashMap<>();
    archive.put("1.3", LocalDateTime.of(2004, 3, 1, 10, 15)); // NON-NLS
    archive.put("1.4", LocalDateTime.of(2008, 1, 20, 10, 15)); // NON-NLS
    archive.put("1.1", LocalDateTime.of(2007, 1, 19, 10, 15)); // NON-NLS
    archive.put("1.2", LocalDateTime.of(2006, 1, 18, 10, 15)); // NON-NLS
    archive.put("1.5", null); // NON-NLS
    return archive;
  }

  @Test
  void theStudiesOfTheArchiveAreRankedWithTheLoadedPriors() {
    LocalDateTime now = PriorStudy.dateOf(CURRENT);
    List<PriorStudy> loaded =
        PriorStudy.of(CURRENT, List.of(MammographyHangingTest.OLDEST, CURRENT));

    List<PriorStudy> known = PriorStudy.withKnown(loaded, archive(), now);

    assertAll(
        () ->
            assertEquals(
                List.of("1.2", "1.3"), // NON-NLS
                known.stream().map(PriorStudy::uid).toList(),
                "older and dated only, the loaded one once"),
        () -> assertEquals(List.of(1, 2), known.stream().map(PriorStudy::rank).toList()),
        () -> assertTrue(known.getFirst().series().isEmpty(), "nothing of it is here"),
        () -> assertFalse(known.get(1).series().isEmpty(), "the loaded prior keeps its series"),
        () -> assertEquals(loaded, PriorStudy.withKnown(loaded, Map.of(), now)),
        () -> assertEquals(loaded, PriorStudy.withKnown(loaded, archive(), null)));
  }

  @Test
  void aPriorImageSetWithoutLoadedStudyAsksForTheMostRecentPrior() {
    Document mg = mammography();
    List<PriorStudy> known = PriorStudy.withKnown(List.of(), archive(), PriorStudy.dateOf(CURRENT));

    assertAll(
        () -> assertTrue(HangingEngine.lacksPriors(mg, CURRENT, List.of())),
        () ->
            assertEquals(
                List.of("1.2"), // NON-NLS
                HangingEngine.priorsToFetch(mg, CURRENT, List.of(), known),
                "one study for all the prior sets: the most recent prior"),
        () ->
            assertEquals(
                List.of(),
                HangingEngine.priorsToFetch(mg, CURRENT, List.of(), List.of()),
                "the archive has nothing older"));
  }

  @Test
  void nothingIsAskedForWhenALoadedPriorFillsTheSets() {
    Document mg = mammography();
    List<PriorStudy> loaded =
        PriorStudy.of(CURRENT, List.of(MammographyHangingTest.PRIOR, CURRENT));
    List<PriorStudy> known = PriorStudy.withKnown(loaded, archive(), PriorStudy.dateOf(CURRENT));

    assertAll(
        () -> assertFalse(HangingEngine.lacksPriors(mg, CURRENT, loaded)),
        () -> assertEquals(List.of(), HangingEngine.priorsToFetch(mg, CURRENT, loaded, known)));
  }
}
