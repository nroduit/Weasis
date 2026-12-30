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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.VR;
import org.junit.jupiter.api.Test;
import org.weasis.dicom.explorer.hp.PriorLookup.Found;

/** What an archive lists for a patient, and which of it can be a prior. */
class PriorLookupTest {

  private static final LocalDateTime NOW = LocalDateTime.of(2026, 5, 4, 9, 30);

  private static Found found(String uid, LocalDateTime date, String... modalities) {
    return new Found(uid, date, List.of(modalities), null, 0, 0);
  }

  @Test
  void aStudyOfTheArchiveIsReadFromItsAnswer() {
    Attributes a = new Attributes();
    a.setString(Tag.StudyInstanceUID, VR.UI, "1.2.3"); // NON-NLS
    a.setString(Tag.StudyDate, VR.DA, "20240131"); // NON-NLS
    a.setString(Tag.StudyTime, VR.TM, "141500"); // NON-NLS
    a.setString(Tag.ModalitiesInStudy, VR.CS, "CT", "SR"); // NON-NLS
    a.setString(Tag.StudyDescription, VR.LO, "Chest"); // NON-NLS
    a.setInt(Tag.NumberOfStudyRelatedSeries, VR.IS, 4);
    a.setInt(Tag.NumberOfStudyRelatedInstances, VR.IS, 512);
    Attributes bare = new Attributes();
    bare.setString(Tag.StudyInstanceUID, VR.UI, "1.2.4"); // NON-NLS

    Found full = Found.of(a);
    Found empty = Found.of(bare);

    assertAll(
        () -> assertEquals("1.2.3", full.uid()), // NON-NLS
        () -> assertEquals(LocalDateTime.of(2024, 1, 31, 14, 15), full.date()),
        () -> assertEquals(List.of("CT", "SR"), full.modalities()), // NON-NLS
        () -> assertEquals("Chest", full.description()), // NON-NLS
        () -> assertEquals(4, full.series()),
        () -> assertEquals(512, full.instances()),
        () -> assertNull(empty.date(), "an archive may return no date"),
        () -> assertTrue(empty.modalities().isEmpty()),
        () -> assertEquals(0, empty.series()));
  }

  @Test
  void aPriorIsOlderDatedAndOfAModalityOfTheCurrentStudy() {
    List<Found> archive =
        List.of(
            found("old-ct", NOW.minusYears(2), "CT"), // NON-NLS
            found("current", NOW, "CT"), // NON-NLS
            found("later", NOW.plusDays(3), "CT"), // NON-NLS
            found("knee", NOW.minusMonths(1), "MR"), // NON-NLS
            found("recent-ct", NOW.minusMonths(6), "CT", "SR"), // NON-NLS
            found("undated", null, "CT"), // NON-NLS
            found("untold", NOW.minusYears(1)), // NON-NLS
            found("recent-ct", NOW.minusMonths(6), "CT")); // NON-NLS

    assertAll(
        () ->
            assertEquals(
                List.of("recent-ct", "untold", "old-ct"), // NON-NLS
                PriorLookup.relevant(archive, "current", NOW, Set.of("CT", "PR")).stream()
                    .map(Found::uid)
                    .toList(),
                "most recent first; a study that does not tell its modalities stays"),
        () ->
            assertEquals(
                List.of("knee", "recent-ct", "untold", "old-ct"), // NON-NLS
                PriorLookup.relevant(archive, "current", NOW, Set.of()).stream()
                    .map(Found::uid)
                    .toList(),
                "every modality when the current study tells none"),
        () ->
            assertEquals(
                List.of(),
                PriorLookup.relevant(archive, "current", null, Set.of("CT")), // NON-NLS
                "no prior without the date of the current study"));
  }

  @Test
  void thePriorsAreAskedOncePerProtocolAndAgainAfterAFailureOrAReload() {
    var study =
        new org.weasis.core.api.media.data.MediaSeriesGroupNode(
            org.weasis.core.api.media.data.TagW.RootElement, "1.2.3", null); // NON-NLS
    var reloaded =
        new org.weasis.core.api.media.data.MediaSeriesGroupNode(
            org.weasis.core.api.media.data.TagW.RootElement, "1.2.3", null); // NON-NLS
    long now = 1_000_000;
    boolean first = PriorLookup.ask(study, "weasis.ct", now); // NON-NLS
    boolean sameAgain = PriorLookup.ask(study, "weasis.ct", now + 5); // NON-NLS
    boolean comparison = PriorLookup.ask(study, "user.ct-compare", now + 5); // NON-NLS
    PriorLookup.failed(study, "user.ct-compare", now + 10); // NON-NLS
    boolean tooSoon = PriorLookup.ask(study, "user.ct-compare", now + 20); // NON-NLS
    boolean later =
        PriorLookup.ask(study, "user.ct-compare", now + 10 + PriorLookup.RETRY_MILLIS); // NON-NLS
    assertAll(
        () -> assertTrue(first),
        () -> assertFalse(sameAgain, "a step change does not ask again"),
        () -> assertTrue(comparison, "another protocol chosen in the bar gets its priors"),
        () -> assertFalse(tooSoon, "an archive that failed is not asked at each hanging"),
        () -> assertTrue(later, "and is asked again after a while"),
        () -> assertTrue(PriorLookup.ask(reloaded, "weasis.ct", now), "closed and loaded again"));
  }
}
