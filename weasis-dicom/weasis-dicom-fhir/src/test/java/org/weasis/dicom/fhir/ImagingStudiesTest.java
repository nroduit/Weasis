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
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.json.JsonObject;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.dicom.fhir.ImagingStudies.Endpoint;
import org.weasis.dicom.fhir.ImagingStudies.Study;

@DisplayNameGeneration(ReplaceUnderscores.class)
class ImagingStudiesTest {

  static final String UID = "1.2.826.0.1.3680043.8.498.1";

  /** A search answer of an R4 server with the endpoint included. */
  static String bundle(String studyUid, String address) {
    return """
    {"resourceType": "Bundle", "type": "searchset", "entry": [
      {"resource": {"resourceType": "ImagingStudy", "id": "is1", "status": "available",
        "identifier": [{"system": "urn:dicom:uid", "value": "urn:oid:%s"}],
        "subject": {"reference": "Patient/p1"}, "started": "2026-05-04T10:00:00Z",
        "endpoint": [{"reference": "Endpoint/e1"}],
        "series": [{"uid": "1.2.3", "endpoint": [{"reference": "Endpoint/e1"}]}]},
       "search": {"mode": "match"}},
      {"resource": {"resourceType": "Endpoint", "id": "e1", "status": "active",
        "connectionType": {"system": "http://terminology.hl7.org/CodeSystem/endpoint-connection-type",
                           "code": "dicom-wado-rs"},
        "address": "%s"},
       "search": {"mode": "include"}}
    ]}
    """
        .formatted(studyUid, address);
  }

  @Test
  void a_bundle_gives_the_study_uid_the_subject_and_the_endpoints_once() {
    JsonObject json = JsonUtil.readObject(bundle(UID, "https://pacs.example.org/rs"));
    List<Study> studies = ImagingStudies.studies(json);
    Map<String, Endpoint> endpoints = ImagingStudies.endpoints(json);

    assertAll(
        () -> assertEquals(1, studies.size()),
        () -> assertEquals(UID, studies.getFirst().studyUid()),
        () -> assertEquals("is1", studies.getFirst().id()),
        () -> assertEquals("Patient/p1", studies.getFirst().patient()),
        () -> assertEquals(List.of("Endpoint/e1"), studies.getFirst().endpoints()),
        () -> assertEquals("https://pacs.example.org/rs", endpoints.get("Endpoint/e1").address()),
        () -> assertTrue(endpoints.get("Endpoint/e1").isWadoRs()));
  }

  @Test
  void a_contained_endpoint_and_the_connection_type_of_r5_are_read() {
    JsonObject json =
        JsonUtil.readObject(
            """
            {"resourceType": "ImagingStudy", "id": "is2",
             "identifier": [{"system": "urn:dicom:uid", "value": "urn:oid:1.2.3.4"}],
             "contained": [{"resourceType": "Endpoint", "id": "pacs",
               "connectionType": [{"coding": [{"code": "dicom-wado-rs"}]}],
               "address": "https://pacs.example.org/rs"}],
             "endpoint": [{"reference": "#pacs"}]}
            """);

    assertAll(
        () -> assertEquals(List.of("#pacs"), ImagingStudies.studies(json).getFirst().endpoints()),
        () -> assertTrue(ImagingStudies.endpoints(json).get("#pacs").isWadoRs()));
  }

  @Test
  void the_uid_element_of_stu3_is_the_fallback() {
    JsonObject json =
        JsonUtil.readObject(
            """
            {"resourceType": "ImagingStudy", "uid": "urn:oid:1.2.3.4",
             "identifier": [{"system": "7678", "value": "185444"}]}
            """);

    assertEquals("1.2.3.4", ImagingStudies.studies(json).getFirst().studyUid());
  }

  @Test
  void a_study_without_a_valid_uid_is_left_out() {
    JsonObject json =
        JsonUtil.readObject(
            """
            {"resourceType": "ImagingStudy",
             "identifier": [{"system": "urn:dicom:uid", "value": "urn:oid:1.2 --all"}]}
            """);

    assertAll(
        () -> assertTrue(ImagingStudies.studies(json).isEmpty()),
        () -> assertFalse(ImagingStudies.isUid("1.2;dicom:unload")),
        () -> assertFalse(ImagingStudies.isUid("1." + "2".repeat(64))),
        () -> assertTrue(ImagingStudies.isUid(UID)));
  }

  @Test
  void an_endpoint_of_another_type_or_scheme_is_not_an_archive() {
    assertAll(
        () -> assertFalse(new Endpoint("Endpoint/1", "hl7-fhir-rest", "https://a/b").isWadoRs()),
        () -> assertFalse(new Endpoint("Endpoint/1", "dicom-wado-rs", "file:///etc").isWadoRs()),
        () ->
            assertFalse(
                new Endpoint("Endpoint/1", "dicom-wado-rs", "https://u:p@pacs/rs").isWadoRs()));
  }
}
