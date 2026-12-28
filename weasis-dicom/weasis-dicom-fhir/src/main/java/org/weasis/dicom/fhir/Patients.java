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

import jakarta.json.JsonObject;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.StringJoiner;
import org.weasis.core.util.StringUtil;

/**
 * The patients of a FHIR server: the search by name, identifier and birth date, and the few fields
 * of a {@code Patient} resource a list shows.
 */
final class Patients {

  static final int MAX_PATIENTS = 50;

  private Patients() {}

  /**
   * A patient of the server.
   *
   * @param id the logical id of the resource
   * @param name the name to show: the text of the first name, else family and given names
   * @param birthDate the birth date as the server gives it
   * @param gender the administrative gender code
   * @param identifiers the values of the identifiers
   */
  record Patient(
      String id, String name, String birthDate, String gender, List<String> identifiers) {}

  /**
   * What the search asks for; at least one field is set.
   *
   * @param name a part of the name
   * @param identifier a patient identifier, {@code system|value} or a value alone
   * @param birthDate a birth date, {@code yyyy-MM-dd}
   */
  record Query(String name, String identifier, String birthDate) {

    Query {
      name = StringUtil.hasText(name) ? name.trim() : null;
      identifier = StringUtil.hasText(identifier) ? identifier.trim() : null;
      birthDate = StringUtil.hasText(birthDate) ? birthDate.trim() : null;
    }

    boolean isEmpty() {
      return name == null && identifier == null && birthDate == null;
    }

    /** The search below the base URL. */
    String path() {
      StringJoiner filter = new StringJoiner("&"); // NON-NLS
      if (name != null) {
        filter.add("name=" + encode(name)); // NON-NLS
      }
      if (identifier != null) {
        filter.add("identifier=" + encode(identifier)); // NON-NLS
      }
      if (birthDate != null) {
        filter.add("birthdate=" + encode(birthDate)); // NON-NLS
      }
      filter.add("_count=" + MAX_PATIENTS); // NON-NLS
      return "Patient?" + filter; // NON-NLS
    }

    private static String encode(String value) {
      return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
  }

  /** Whether a text is a date a FHIR search takes: a year, a month or a day. */
  static boolean isDate(String text) {
    return text != null && text.matches("\\d{4}(-\\d{2}(-\\d{2})?)?"); // NON-NLS
  }

  /** The patients matching the query. */
  static List<Patient> find(FhirClient client, Query query)
      throws IOException, InterruptedException {
    return patients(client.get(query.path()));
  }

  /** The patients of a search bundle, or the one of a single resource. */
  static List<Patient> patients(JsonObject json) {
    List<Patient> patients = new ArrayList<>();
    for (JsonObject resource : ImagingStudies.resources(json)) {
      if (patients.size() == MAX_PATIENTS) {
        break;
      }
      patient(resource).ifPresent(patients::add);
    }
    return patients;
  }

  static Optional<Patient> patient(JsonObject resource) {
    if (resource == null
        || !"Patient".equals(resource.getString("resourceType", null))) { // NON-NLS
      return Optional.empty();
    }
    String id = resource.getString("id", null); // NON-NLS
    if (!StringUtil.hasText(id)) {
      return Optional.empty();
    }
    List<String> identifiers = new ArrayList<>();
    for (JsonObject identifier : ImagingStudies.objects(resource.get("identifier"))) { // NON-NLS
      String value = ImagingStudies.string(identifier.get("value")); // NON-NLS
      if (StringUtil.hasText(value)) {
        identifiers.add(value);
      }
    }
    return Optional.of(
        new Patient(
            id,
            name(resource),
            ImagingStudies.string(resource.get("birthDate")), // NON-NLS
            ImagingStudies.string(resource.get("gender")), // NON-NLS
            List.copyOf(identifiers)));
  }

  /** The official or first name: its text, else "Family, Given Given". */
  private static String name(JsonObject resource) {
    List<JsonObject> names = ImagingStudies.objects(resource.get("name")); // NON-NLS
    if (names.isEmpty()) {
      return null;
    }
    JsonObject chosen =
        names.stream()
            .filter(n -> "official".equals(ImagingStudies.string(n.get("use")))) // NON-NLS
            .findFirst()
            .orElse(names.getFirst());
    String text = ImagingStudies.string(chosen.get("text")); // NON-NLS
    if (StringUtil.hasText(text)) {
      return text;
    }
    String family = ImagingStudies.string(chosen.get("family")); // NON-NLS
    StringJoiner given = new StringJoiner(" ");
    if (chosen.get("given") instanceof jakarta.json.JsonArray array) { // NON-NLS
      array.forEach(
          v -> {
            String part = ImagingStudies.string(v);
            if (StringUtil.hasText(part)) {
              given.add(part);
            }
          });
    }
    if (!StringUtil.hasText(family)) {
      return given.length() == 0 ? null : given.toString();
    }
    return given.length() == 0 ? family : family + ", " + given;
  }
}
