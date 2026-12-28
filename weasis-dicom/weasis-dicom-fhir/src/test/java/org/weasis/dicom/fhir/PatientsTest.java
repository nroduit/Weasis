/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.fhir;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.json.JsonObject;
import java.io.StringReader;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.dicom.fhir.Patients.Patient;

class PatientsTest {

  static final String BUNDLE =
      """
      {"resourceType": "Bundle", "entry": [
        {"resource": {"resourceType": "Patient", "id": "p1", "birthDate": "1970-03-12",
          "gender": "female",
          "identifier": [{"system": "urn:site:mrn", "value": "MRN-1"}, {"system": "urn:x"}],
          "name": [{"use": "nickname", "given": ["Annie"]},
                   {"use": "official", "family": "Dupont", "given": ["Anne", "Marie"]}]}},
        {"resource": {"resourceType": "Patient", "id": "p2",
          "name": [{"text": "Mr John Smith", "family": "Smith"}]}},
        {"resource": {"resourceType": "Patient", "id": "p3"}},
        {"resource": {"resourceType": "Patient"}},
        {"resource": {"resourceType": "OperationOutcome"}}
      ]}
      """;

  private static JsonObject json(String text) {
    try (var reader = JsonUtil.createReader(new StringReader(text))) {
      return reader.readObject();
    }
  }

  @Test
  void the_patients_of_a_bundle_carry_what_a_list_shows() {
    List<Patient> patients = Patients.patients(json(BUNDLE));

    assertAll(
        () -> assertEquals(3, patients.size(), "a resource without id is left out"),
        () -> assertEquals("Dupont, Anne Marie", patients.get(0).name(), "the official name"),
        () -> assertEquals("1970-03-12", patients.get(0).birthDate()),
        () -> assertEquals("female", patients.get(0).gender()),
        () -> assertEquals(List.of("MRN-1"), patients.get(0).identifiers()),
        () -> assertEquals("Mr John Smith", patients.get(1).name(), "the text comes first"),
        () -> assertNull(patients.get(2).name()));
  }

  @Test
  void a_query_names_only_the_fields_given_and_encodes_them() {
    Patients.Query query = new Patients.Query(" Dupont & co ", "urn:site:mrn|MRN 1", " ");

    assertAll(
        () ->
            assertEquals(
                "Patient?name=Dupont+%26+co&identifier=urn%3Asite%3Amrn%7CMRN+1&_count=50",
                query.path()),
        () -> assertFalse(query.isEmpty()),
        () -> assertTrue(new Patients.Query(null, "", " ").isEmpty()));
  }

  @Test
  void a_birth_date_is_a_year_a_month_or_a_day() {
    assertAll(
        () -> assertTrue(Patients.isDate("1970")),
        () -> assertTrue(Patients.isDate("1970-03")),
        () -> assertTrue(Patients.isDate("1970-03-12")),
        () -> assertFalse(Patients.isDate("12/03/1970")),
        () -> assertFalse(Patients.isDate("1970-03-12&_id=x")),
        () -> assertFalse(Patients.isDate(null)));
  }
}
