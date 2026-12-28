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
import jakarta.json.JsonObjectBuilder;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.weasis.core.api.setting.Scope;
import org.weasis.core.api.util.DocumentStore;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.core.api.util.LayeredDocument;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.explorer.DicomWebOrigin;

/**
 * The FHIR servers of the user, in the document {@code fhirNodes.json}. A server is always named by
 * its id: no verb, link or event gives the address of a FHIR server or of a FHIRcast hub, so a
 * token of the user only goes where the configuration says.
 */
public final class FhirNodes {

  public static final String DOCUMENT = "fhirNodes.json"; // NON-NLS
  public static final String ENTRIES = "nodes"; // NON-NLS

  private static final LayeredDocument NODES = new LayeredDocument(DOCUMENT, ENTRIES);
  private static boolean configured;

  private FhirNodes() {}

  /**
   * The FHIRcast hub of a server.
   *
   * @param hubUrl the address of the hub, null when the server has none
   * @param topic the session to join; {@code {user}} stands for the system user name
   * @param publish whether the studies opened and closed here are told to the hub
   * @param follow whether a study opened elsewhere opens here
   * @param closeStudies whether a study closed elsewhere is unloaded here
   * @param auto whether the session starts with the application
   * @param patientSystem the system URI of the patient identifiers sent, null for none
   */
  public record Cast(
      String hubUrl,
      String topic,
      boolean publish,
      boolean follow,
      boolean closeStudies,
      boolean auto,
      String patientSystem) {

    public Cast {
      hubUrl = DicomWebOrigin.normalize(hubUrl);
      hubUrl = StringUtil.hasText(hubUrl) ? hubUrl : null;
      topic = StringUtil.hasText(topic) ? topic.trim() : null;
      patientSystem = StringUtil.hasText(patientSystem) ? patientSystem.trim() : null;
    }

    static final Cast NONE = new Cast(null, null, false, false, false, false, null);

    /** The same hub for a session that only follows: nothing is told to the hub. */
    Cast followOnly() {
      return new Cast(hubUrl, topic, false, follow, closeStudies, auto, patientSystem);
    }

    static Cast of(JsonObject json) {
      if (json == null) {
        return NONE;
      }
      return new Cast(
          json.getString("hubUrl", null), // NON-NLS
          json.getString("topic", null), // NON-NLS
          json.getBoolean("publish", false), // NON-NLS
          json.getBoolean("follow", false), // NON-NLS
          json.getBoolean("closeStudies", false), // NON-NLS
          json.getBoolean("auto", false), // NON-NLS
          json.getString("patientSystem", null)); // NON-NLS
    }

    /** Whether a session with the hub has something to do. */
    public boolean usable() {
      return hubUrl != null && topic != null && (publish || follow);
    }

    /** The topic with {@code {user}} replaced by the system user name. */
    public String resolvedTopic() {
      return topic == null
          ? null
          : topic.replace("{user}", System.getProperty("user.name", "")); // NON-NLS
    }

    /** The object of the document: what {@link #toJson} tells, and the identifier system. */
    JsonObject toDocument() {
      JsonObjectBuilder json = JsonUtil.createObjectBuilder(toJson());
      JsonUtil.addIfPresent(json, "patientSystem", patientSystem); // NON-NLS
      return json.build();
    }

    JsonObject toJson() {
      JsonObjectBuilder json = JsonUtil.createObjectBuilder();
      JsonUtil.addIfPresent(json, "hubUrl", hubUrl); // NON-NLS
      JsonUtil.addIfPresent(json, "topic", topic); // NON-NLS
      return json.add("publish", publish) // NON-NLS
          .add("follow", follow) // NON-NLS
          .add("closeStudies", closeStudies) // NON-NLS
          .add("auto", auto) // NON-NLS
          .build();
    }
  }

  /**
   * One FHIR server.
   *
   * @param id its name in the verbs
   * @param url its base URL without trailing slash
   * @param authUid the uid of the authentication method of the user, null for an open server
   * @param enabled false to ignore the entry
   * @param archive the id of the DICOMweb node that holds the images when an {@code ImagingStudy}
   *     names no endpoint, or when a FHIRcast event names a study
   * @param cast its FHIRcast hub
   */
  public record Node(
      String id, String url, String authUid, boolean enabled, String archive, Cast cast) {

    public Node {
      url = DicomWebOrigin.normalize(url);
      authUid = StringUtil.hasText(authUid) ? authUid : null;
      archive = StringUtil.hasText(archive) ? archive : null;
      cast = cast == null ? Cast.NONE : cast;
    }

    static Node of(JsonObject json) {
      return new Node(
          json.getString("id", null), // NON-NLS
          json.getString("url", null), // NON-NLS
          json.getString("auth", null), // NON-NLS
          json.getBoolean("enabled", false), // NON-NLS
          json.getString("archive", null), // NON-NLS
          Cast.of(json.getJsonObject("cast"))); // NON-NLS
    }

    /** The entry of the document. */
    JsonObject toJson() {
      JsonObjectBuilder json = JsonUtil.createObjectBuilder().add("id", id); // NON-NLS
      JsonUtil.addIfPresent(json, "url", url); // NON-NLS
      JsonUtil.addIfPresent(json, "auth", authUid); // NON-NLS
      json.add("enabled", enabled); // NON-NLS
      JsonUtil.addIfPresent(json, "archive", archive); // NON-NLS
      if (cast.hubUrl() != null || cast.topic() != null) {
        json.add("cast", cast.toDocument()); // NON-NLS
      }
      return json.build();
    }

    /** Whether the entry can be used: enabled, with an http or https address. */
    public boolean usable() {
      return enabled && StringUtil.hasText(id) && Urls.isHttp(url);
    }
  }

  private static synchronized LayeredDocument document() {
    if (!configured) {
      NODES.configure(Optional.empty(), DocumentStore.locate(Scope.USER, DOCUMENT));
      configured = true;
    }
    return NODES;
  }

  /** Uses another file, for tests; returns the file in force before, for {@link #restore}. */
  static synchronized Path install(Path file) {
    Path previous = NODES.userFile();
    NODES.configure(Optional.empty(), file);
    configured = true;
    return previous;
  }

  /** Puts the document back on the file it used before a test install. */
  static synchronized void restore(Path previous) {
    NODES.configure(Optional.empty(), previous);
    configured = previous != null;
  }

  /** Every server of the document, enabled or not. */
  public static List<Node> all() {
    return document().entries().stream().map(e -> Node.of(e.json())).toList();
  }

  /**
   * Writes the servers of the user: the entries given replace the document, an entry that is no
   * longer in the list is removed.
   */
  public static void save(List<Node> nodes) throws IOException {
    LayeredDocument document = document();
    Set<String> kept = new HashSet<>();
    for (Node node : nodes) {
      if (StringUtil.hasText(node.id()) && kept.add(node.id())) {
        document.put(node.toJson());
      }
    }
    for (JsonObject entry : document.userEntries()) {
      String id = entry.getString("id", null); // NON-NLS
      if (id != null && !kept.contains(id)) {
        document.remove(id);
      }
    }
  }

  /** The usable servers. */
  public static List<Node> usable() {
    return all().stream().filter(Node::usable).toList();
  }

  /** The usable server of that id. */
  public static Optional<Node> find(String id) {
    return all().stream().filter(n -> n.usable() && n.id().equals(id)).findFirst();
  }
}
