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
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.DicomWebOrigin;
import org.weasis.dicom.explorer.rs.RsQueryParams;
import org.weasis.dicom.fhir.FhirNodes.Node;
import org.weasis.dicom.fhir.ImagingStudies.Endpoint;
import org.weasis.dicom.fhir.ImagingStudies.Study;
import org.weasis.dicom.web.InvokeImageDisplay;

/**
 * Finds the studies of a FHIR server and loads them from the DICOMweb archive of the configuration:
 * what {@code fhir:search} and {@code fhir:open} do, without a command line.
 */
final class FhirOpen {

  /** Studies a search returns at most. */
  static final int MAX_STUDIES = 50;

  /** Endpoints read one by one when the server did not include them. */
  private static final int MAX_ENDPOINT_READS = 10;

  /** What is remembered of the studies opened from FHIR, for the FHIRcast context. */
  private static final Map<String, Study> KNOWN = new ConcurrentHashMap<>();

  private static final int MAX_KNOWN = 2000;

  private FhirOpen() {}

  /**
   * What the search asks for; one of the fields is set.
   *
   * @param resourceId the logical id of an {@code ImagingStudy}
   * @param studyUid a Study Instance UID
   * @param patient the logical id of a {@code Patient}
   * @param identifier a patient identifier, {@code system|value} or a value alone
   * @param accession an accession number
   */
  record Query(
      String resourceId, String studyUid, String patient, String identifier, String accession) {

    /** The search below the base URL, the endpoints included. */
    String path() {
      String filter;
      if (resourceId != null) {
        filter = "_id=" + encode(resourceId); // NON-NLS
      } else if (studyUid != null) {
        filter =
            "identifier=" // NON-NLS
                + encode(
                    ImagingStudies.DICOM_UID_SYSTEM + "|" + ImagingStudies.OID_PREFIX + studyUid);
      } else if (patient != null) {
        filter = "patient=" + encode(patient); // NON-NLS
      } else if (identifier != null) {
        filter = "patient.identifier=" + encode(identifier); // NON-NLS
      } else {
        filter = "identifier=" + encode(accession); // NON-NLS
      }
      return "ImagingStudy?" // NON-NLS
          + filter
          + "&_include=ImagingStudy:endpoint&_sort=-started&_count=" // NON-NLS
          + MAX_STUDIES;
    }

    private static String encode(String value) {
      return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
  }

  /**
   * A study and where its images are read.
   *
   * @param study the study
   * @param origin the DICOMweb origin of the configuration, null when none was found
   * @param reason how the origin was found, or why not: {@code endpoint}, {@code archive}, {@code
   *     no-endpoint}, {@code not-configured}
   */
  record Found(Study study, DicomWebOrigin origin, String reason) {}

  /** Loads a study from an origin. */
  @FunctionalInterface
  interface Loader {
    void load(DicomWebOrigin origin, String studyUid);
  }

  /** The studies matching the query, each with the configured archive holding its images. */
  static List<Found> find(Node node, FhirClient client, Archives archives, Query query)
      throws IOException, InterruptedException {
    JsonObject bundle = client.get(query.path());
    Map<String, Endpoint> endpoints = new HashMap<>(ImagingStudies.endpoints(bundle));
    int[] reads = {0};
    List<Found> found = new ArrayList<>();
    for (Study study : ImagingStudies.studies(bundle)) {
      if (found.size() == MAX_STUDIES) {
        break;
      }
      found.add(locate(node, client, archives, study, endpoints, reads));
    }
    return found;
  }

  private static Found locate(
      Node node,
      FhirClient client,
      Archives archives,
      Study study,
      Map<String, Endpoint> endpoints,
      int[] reads)
      throws IOException, InterruptedException {
    boolean named = false;
    for (String reference : study.endpoints()) {
      Endpoint endpoint = endpoints.get(reference);
      if (endpoint == null && reads[0] < MAX_ENDPOINT_READS) {
        endpoint = read(client, reference, reads).orElse(null);
        if (endpoint != null) {
          endpoints.put(reference, endpoint);
        }
      }
      if (endpoint != null && endpoint.isWadoRs()) {
        named = true;
        Optional<DicomWebOrigin> origin = archives.ofAddress(endpoint.address());
        if (origin.isPresent()) {
          return new Found(study, origin.get(), "endpoint"); // NON-NLS
        }
      }
    }
    // An endpoint under no configured node is never called: the archive of the entry, if any
    Optional<DicomWebOrigin> fallback = archives.ofNode(node.archive());
    if (fallback.isPresent()) {
      return new Found(study, fallback.get(), "archive"); // NON-NLS
    }
    return new Found(study, null, named ? "not-configured" : "no-endpoint"); // NON-NLS
  }

  private static Optional<Endpoint> read(FhirClient client, String reference, int[] reads)
      throws IOException, InterruptedException {
    Optional<String> path = client.localPath(reference);
    if (path.isEmpty()) {
      return Optional.empty();
    }
    reads[0]++;
    return ImagingStudies.endpoint(client.get(path.get()), "Endpoint/") // NON-NLS
        .map(e -> new Endpoint(reference, e.connectionType(), e.address()));
  }

  /** Loads the located studies, most recent first, and remembers them for the FHIRcast context. */
  static List<Found> load(List<Found> found, Loader loader) {
    Map<String, Found> byUid = new LinkedHashMap<>();
    found.stream()
        .filter(f -> f.origin() != null)
        .forEach(f -> byUid.putIfAbsent(f.study().studyUid(), f));
    for (Found f : byUid.values()) {
      remember(f.study());
      loader.load(f.origin(), f.study().studyUid());
    }
    return List.copyOf(byUid.values());
  }

  static void remember(Study study) {
    if (KNOWN.size() >= MAX_KNOWN) {
      KNOWN.clear();
    }
    KNOWN.put(study.studyUid(), study);
  }

  /** The FHIR resource a study was opened from, when it was. */
  static Optional<Study> known(String studyUid) {
    return Optional.ofNullable(studyUid == null ? null : KNOWN.get(studyUid));
  }

  /** The loader of the application: the whole study through the DICOMweb loading of Weasis. */
  static Loader loader(DicomModel model) {
    return (origin, studyUid) -> {
      Properties properties = new Properties();
      properties.setProperty(RsQueryParams.P_DICOMWEB_URL, origin.baseUrl());
      if (origin.authMethodUid() != null) {
        properties.setProperty(RsQueryParams.P_AUTH_UID, origin.authMethodUid());
      }
      Map<String, List<String>> request = new HashMap<>();
      request.put(InvokeImageDisplay.REQUEST_TYPE, List.of(InvokeImageDisplay.STUDY_LEVEL));
      request.put(InvokeImageDisplay.STUDY_UID, List.of(studyUid));
      DicomModel.LOADING_EXECUTOR.execute(
          new RsQueryParams(model, properties, request, null, null));
    };
  }
}
