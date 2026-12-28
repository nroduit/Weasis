/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.main;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;
import org.dcm4che3.data.Tag;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.MediaSeriesGroupNode;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.TagD.Level;
import org.weasis.dicom.explorer.main.StudyCardsPane.Latest;

@DisplayNameGeneration(ReplaceUnderscores.class)
class StudyCardsPaneTest {

  private static final LocalDate DAY = LocalDate.of(2026, 3, 10);

  private static MediaSeriesGroup study(String uid, LocalDate date, LocalTime time) {
    MediaSeriesGroup study = new MediaSeriesGroupNode(TagD.getUID(Level.STUDY), uid, null);
    study.setTag(TagD.get(Tag.StudyDate), date);
    study.setTag(TagD.get(Tag.StudyTime), time);
    return study;
  }

  @Test
  void the_time_tells_the_latest_study_of_the_last_day() {
    MediaSeriesGroup morning = study("1", DAY, LocalTime.of(8, 0));
    MediaSeriesGroup evening = study("2", DAY, LocalTime.of(18, 0));
    MediaSeriesGroup before = study("3", DAY.minusDays(1), LocalTime.of(23, 0));
    MediaSeriesGroup undated = study("4", null, null);
    Latest latest = Latest.of(List.of(evening, morning, before, undated));
    assertAll(
        () -> assertEquals(Set.of(evening), latest.studies()),
        () -> assertFalse(latest.when(morning).isEmpty()),
        () -> assertNotEquals(latest.when(evening), latest.when(morning)),
        () -> assertNotEquals(latest.when(morning), latest.when(before)),
        () -> assertEquals("", latest.when(undated)));
  }

  @Test
  void studies_the_time_does_not_tell_apart_are_all_the_latest() {
    MediaSeriesGroup timed = study("1", DAY, LocalTime.of(8, 0));
    MediaSeriesGroup untimed = study("2", DAY, null);
    MediaSeriesGroup same = study("3", DAY, LocalTime.of(8, 0));
    assertAll(
        () -> assertEquals(2, Latest.of(List.of(timed, untimed)).studies().size()),
        () -> assertEquals(2, Latest.of(List.of(timed, same)).studies().size()),
        () -> assertEquals("", Latest.of(List.of()).when(timed)));
  }
}
