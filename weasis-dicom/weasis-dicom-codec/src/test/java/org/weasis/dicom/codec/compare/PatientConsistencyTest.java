/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.codec.compare;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.VR;
import org.junit.jupiter.api.Test;
import org.weasis.dicom.codec.compare.PatientConsistency.Agreement;
import org.weasis.dicom.codec.compare.PatientConsistency.Row;
import org.weasis.dicom.codec.compare.PatientConsistency.Source;

class PatientConsistencyTest {

  private static Source source(String study, String name, String birth, String age) {
    Attributes a = new Attributes();
    a.setString(Tag.PatientName, VR.PN, name);
    a.setString(Tag.PatientID, VR.LO, "P1");
    if (birth != null) {
      a.setString(Tag.PatientBirthDate, VR.DA, birth);
    }
    a.setString(Tag.PatientAge, VR.AS, age);
    return new Source(study, a);
  }

  private static Row row(PatientConsistency result, int tag) {
    return result.rows().stream()
        .filter(r -> r.path().leaf().tag() == tag)
        .findFirst()
        .orElseThrow();
  }

  @Test
  void aWritingIsNotAnotherIdentity() {
    PatientConsistency result =
        PatientConsistency.of(
            List.of(
                source("1", "DOE^JANE", "19800101", "040Y"),
                source("2", "Doe^Jane ^^", "19800101", "041Y"),
                source("3", "DOE^JANE", null, "041Y")));
    Row name = row(result, Tag.PatientName);
    assertAll(
        () -> assertFalse(result.isConsistent()),
        () -> assertEquals(Agreement.WRITING, name.agreement()),
        () -> assertEquals(Set.of("1", "3"), name.values().getFirst().studyUids()),
        () -> assertEquals(Agreement.SAME, row(result, Tag.PatientID).agreement()),
        () -> assertEquals(Agreement.MISSING, row(result, Tag.PatientBirthDate).agreement()),
        () -> assertEquals(Agreement.OVER_TIME, row(result, Tag.PatientAge).agreement()));
  }

  @Test
  void anotherValueIsDifferentAndAgeIsNotJudged() {
    PatientConsistency birth =
        PatientConsistency.of(
            List.of(
                source("1", "DOE^JANE", "19800101", "040Y"),
                source("2", "DOE^JANE", "19800110", "040Y")));
    PatientConsistency age =
        PatientConsistency.of(
            List.of(
                source("1", "DOE^JANE", "19800101", "040Y"),
                source("2", "DOE^JANE", "19800101", "050Y")));
    assertAll(
        () -> assertEquals(Agreement.DIFFERENT, row(birth, Tag.PatientBirthDate).agreement()),
        () -> assertTrue(age.isConsistent()));
  }
}
