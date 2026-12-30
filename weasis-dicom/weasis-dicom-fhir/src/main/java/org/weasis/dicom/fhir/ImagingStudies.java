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

import jakarta.json.JsonArray;
import jakarta.json.JsonObject;
import jakarta.json.JsonString;
import jakarta.json.JsonValue;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * What Weasis reads of the FHIR {@code ImagingStudy} and {@code Endpoint} resources (R4 and R5,
 * with the {@code uid} element of STU3 as a fallback): the Study Instance UID and where the images
 * are said to be. Nothing else of a resource is kept.
 */
final class ImagingStudies {

  static final String DICOM_UID_SYSTEM = "urn:dicom:uid"; // NON-NLS
  static final String OID_PREFIX = "urn:oid:"; // NON-NLS
  static final String WADO_RS = "dicom-wado-rs"; // NON-NLS

  private static final String RESOURCE_TYPE = "resourceType"; // NON-NLS
  private static final String REFERENCE = "reference"; // NON-NLS
  private static final String IDENTIFIER = "identifier"; // NON-NLS
  private static final String VALUE = "value"; // NON-NLS
  private static final Pattern UID =
      Pattern.compile("[0-9]+(\\.[0-9]+)*"); // NOSONAR matched on 64 characters at most

  private ImagingStudies() {}

  /**
   * One study.
   *
   * @param id the logical id of the resource, null when it has none
   * @param studyUid the Study Instance UID
   * @param patient the reference of its subject, e.g. {@code Patient/123}, null when absent
   * @param started when the study started, as the resource writes it
   * @param description its description
   * @param endpoints the references of its endpoints, the ones of its series included
   */
  record Study(
      String id,
      String studyUid,
      String patient,
      String started,
      String description,
      List<String> endpoints) {}

  /**
   * An endpoint.
   *
   * @param reference how a study names it, e.g. {@code Endpoint/7} or {@code #pacs}
   * @param connectionType the code of its connection type, e.g. {@code dicom-wado-rs}
   * @param address its address
   */
  record Endpoint(String reference, String connectionType, String address) {

    boolean isWadoRs() {
      return WADO_RS.equals(connectionType) && Urls.isHttp(address);
    }
  }

  /** Whether the text is a DICOM UID (PS3.5 §9.1). */
  static boolean isUid(String text) {
    return text != null && text.length() <= 64 && UID.matcher(text).matches();
  }

  /** The UID of {@code urn:oid:1.2.3}, or the text itself. */
  static String stripOid(String value) {
    return value != null && value.startsWith(OID_PREFIX)
        ? value.substring(OID_PREFIX.length())
        : value;
  }

  /** The studies of a search bundle, or the one of a single resource; invalid ones are left out. */
  static List<Study> studies(JsonObject json) {
    List<Study> studies = new ArrayList<>();
    for (JsonObject resource : resources(json)) {
      study(resource).ifPresent(studies::add);
    }
    return studies;
  }

  static Optional<Study> study(JsonObject resource) {
    if (resource == null || !"ImagingStudy".equals(resource.getString(RESOURCE_TYPE, null))) {
      return Optional.empty();
    }
    String uid = studyUid(resource);
    if (!isUid(uid)) {
      return Optional.empty();
    }
    Set<String> endpoints = new LinkedHashSet<>(references(resource.get("endpoint"))); // NON-NLS
    for (JsonObject series : objects(resource.get("series"))) { // NON-NLS
      endpoints.addAll(references(series.get("endpoint"))); // NON-NLS
    }
    JsonObject subject = object(resource.get("subject")); // NON-NLS
    return Optional.of(
        new Study(
            resource.getString("id", null), // NON-NLS
            uid,
            subject == null ? null : subject.getString(REFERENCE, null),
            resource.getString("started", null), // NON-NLS
            resource.getString("description", null), // NON-NLS
            List.copyOf(endpoints)));
  }

  /** The Study Instance UID: the {@code urn:dicom:uid} identifier, else the STU3 {@code uid}. */
  static String studyUid(JsonObject resource) {
    for (JsonObject identifier : objects(resource.get(IDENTIFIER))) {
      if (DICOM_UID_SYSTEM.equals(identifier.getString("system", null))) { // NON-NLS
        return stripOid(identifier.getString(VALUE, null));
      }
    }
    return stripOid(string(resource.get("uid"))); // NON-NLS
  }

  /**
   * The endpoints a bundle or a resource carries, by the reference a study uses for them: the
   * included entries of a bundle ({@code Endpoint/id}) and the contained resources ({@code #id}).
   */
  static Map<String, Endpoint> endpoints(JsonObject json) {
    Map<String, Endpoint> endpoints = new LinkedHashMap<>();
    for (JsonObject resource : resources(json)) {
      endpoint(resource, "Endpoint/").ifPresent(e -> endpoints.put(e.reference(), e)); // NON-NLS
      for (JsonObject contained : objects(resource.get("contained"))) { // NON-NLS
        endpoint(contained, "#").ifPresent(e -> endpoints.putIfAbsent(e.reference(), e));
      }
    }
    return endpoints;
  }

  static Optional<Endpoint> endpoint(JsonObject resource, String prefix) {
    if (resource == null || !"Endpoint".equals(resource.getString(RESOURCE_TYPE, null))) {
      return Optional.empty();
    }
    String id = resource.getString("id", null); // NON-NLS
    String address = string(resource.get("address")); // NON-NLS
    if (id == null || address == null) {
      return Optional.empty();
    }
    return Optional.of(
        new Endpoint(prefix + id, connectionType(resource.get("connectionType")), address));
  }

  /** The code of a connection type: a Coding in R4, a list of CodeableConcept in R5. */
  private static String connectionType(JsonValue value) {
    JsonObject coding = object(value);
    if (coding != null) {
      return coding.getString("code", null); // NON-NLS
    }
    for (JsonObject concept : objects(value)) {
      for (JsonObject c : objects(concept.get("coding"))) { // NON-NLS
        String code = c.getString("code", null); // NON-NLS
        if (code != null) {
          return code;
        }
      }
    }
    return null;
  }

  /** The resources of a bundle, or the resource itself. */
  static List<JsonObject> resources(JsonObject json) {
    if (json == null) {
      return List.of();
    }
    if (!"Bundle".equals(json.getString(RESOURCE_TYPE, null))) {
      return List.of(json);
    }
    List<JsonObject> resources = new ArrayList<>();
    for (JsonObject entry : objects(json.get("entry"))) { // NON-NLS
      JsonObject resource = object(entry.get("resource")); // NON-NLS
      if (resource != null) {
        resources.add(resource);
      }
    }
    return resources;
  }

  private static List<String> references(JsonValue value) {
    List<String> references = new ArrayList<>();
    for (JsonObject reference : objects(value)) {
      String text = reference.getString(REFERENCE, null);
      if (text != null) {
        references.add(text);
      }
    }
    return references;
  }

  static List<JsonObject> objects(JsonValue value) {
    if (!(value instanceof JsonArray array)) {
      return List.of();
    }
    List<JsonObject> objects = new ArrayList<>();
    for (JsonValue item : array) {
      if (item instanceof JsonObject object) {
        objects.add(object);
      }
    }
    return objects;
  }

  static JsonObject object(JsonValue value) {
    return value instanceof JsonObject object ? object : null;
  }

  static String string(JsonValue value) {
    return value instanceof JsonString text ? text.getString() : null;
  }
}
