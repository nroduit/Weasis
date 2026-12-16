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

import jakarta.json.JsonArray;
import jakarta.json.JsonArrayBuilder;
import jakarta.json.JsonObject;
import jakarta.json.JsonObjectBuilder;
import jakarta.json.JsonString;
import jakarta.json.JsonValue;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.core.api.util.ListDocument;
import org.weasis.core.ui.docking.ws.snapshot.WorkspaceSnapshot;
import org.weasis.core.ui.docking.ws.snapshot.WorkspaceSnapshotIO;

/**
 * <i>Keep this display</i>: a reading state saved as a session, the exact restore of a study. The
 * workspace snapshot (windows, split tree, views with their data and view parts, the shell), the
 * studies it shows with the archive each came from, the protocol that hung it when one did with the
 * bindings of its cells, a label and a pinned flag. It carries identifiers of patient data (study
 * and series UIDs), never a name, a token or a URL with credentials: it is stored in the private
 * user document and treated as patient data.
 *
 * <p>A session also says where the files of a local study were read from, as a hint for loading it
 * again, and holds in its {@link Detail} what makes it the whole display and not only its layout:
 * the drawings of the shown images, the selected view, the other studies that were loaded and a
 * short text per study for the lists.
 *
 * @param id the session id, the instant of the capture
 * @param label a label the user gave, may be null
 * @param pinned whether the session escapes the retention by number
 * @param created when it was kept
 * @param updated when it was last kept or restored
 * @param sources the archives and the studies of each, what a restore must get access to
 * @param protocol the id of the protocol that hung the display, may be null
 * @param step the reading step shown, from 1, 0 when no protocol
 * @param bindings the series shown per display set of the step, by display set number
 * @param workspace the workspace snapshot
 * @param derived the series a plugin derived, as the specs that build them again
 * @param detail the drawings, the selection, the other loaded studies and the study captions
 */
public record Session(
    String id,
    String label,
    boolean pinned,
    Instant created,
    Instant updated,
    List<Source> sources,
    String protocol,
    int step,
    Map<Integer, String> bindings,
    WorkspaceSnapshot workspace,
    List<Derived> derived,
    Detail detail) {

  /** The archive id a source is loaded from when none is known: files on this machine. */
  public static final String LOCAL = "local"; // NON-NLS

  /** The keys a session must never hold: demographics and secrets. */
  static final Set<String> FORBIDDEN =
      Set.of(
          "patientName", // NON-NLS
          "patientId", // NON-NLS
          "patientBirthDate", // NON-NLS
          "token", // NON-NLS
          "password", // NON-NLS
          "authorization", // NON-NLS
          "url"); // NON-NLS

  public Session {
    sources = sources == null ? List.of() : List.copyOf(sources);
    bindings = bindings == null ? Map.of() : Map.copyOf(bindings);
    derived = derived == null ? List.of() : List.copyOf(derived);
    detail = detail == null ? Detail.NONE : detail;
  }

  /** A session of the layout alone: no drawing, no selection, no other study. */
  public Session(
      String id,
      String label,
      boolean pinned,
      Instant created,
      Instant updated,
      List<Source> sources,
      String protocol,
      int step,
      Map<Integer, String> bindings,
      WorkspaceSnapshot workspace,
      List<Derived> derived) {
    this(
        id, label, pinned, created, updated, sources, protocol, step, bindings, workspace, derived,
        null);
  }

  /** A session showing acquired series only. */
  public Session(
      String id,
      String label,
      boolean pinned,
      Instant created,
      Instant updated,
      List<Source> sources,
      String protocol,
      int step,
      Map<Integer, String> bindings,
      WorkspaceSnapshot workspace) {
    this(id, label, pinned, created, updated, sources, protocol, step, bindings, workspace, null);
  }

  /**
   * A series Weasis derived from loaded ones, kept as the spec its provider builds it from again.
   *
   * @param kind the derivation, the provider's kind
   * @param spec what the provider needs to build the series again
   */
  public record Derived(String kind, JsonObject spec) {}

  /**
   * The studies of one archive.
   *
   * @param archive the archive id, {@link #LOCAL} for files
   * @param studies the Study Instance UIDs, what a restore checks
   * @param paths the files and folders the studies were read from, for {@link #LOCAL} only: a hint,
   *     the studies are looked for there first and asked for when they are not found
   */
  public record Source(String archive, List<String> studies, List<String> paths) {
    public Source {
      archive = archive == null ? LOCAL : archive;
      studies = studies == null ? List.of() : List.copyOf(studies);
      paths = paths == null ? List.of() : List.copyOf(paths);
    }

    public Source(String archive, List<String> studies) {
      this(archive, studies, null);
    }

    public boolean local() {
      return LOCAL.equals(archive);
    }

    JsonObjectBuilder toJson() {
      JsonArrayBuilder uids = JsonUtil.createArrayBuilder();
      studies.forEach(uids::add);
      JsonObjectBuilder json =
          JsonUtil.createObjectBuilder()
              .add("archive", archive) // NON-NLS
              .add("studies", uids); // NON-NLS
      if (!paths.isEmpty()) {
        JsonArrayBuilder files = JsonUtil.createArrayBuilder();
        paths.forEach(files::add);
        json.add("paths", files); // NON-NLS
      }
      return json;
    }

    static Source fromJson(JsonObject json) {
      return new Source(
          json.getString("archive", LOCAL), // NON-NLS
          strings(json.getJsonArray("studies")), // NON-NLS
          strings(json.getJsonArray("paths"))); // NON-NLS
    }
  }

  /**
   * What a session holds beyond the layout.
   *
   * @param graphics the drawings of the shown images, the serialized graphic model by image key
   * @param selectedView the id of the selected view, may be null
   * @param others the studies that were loaded without being shown, by archive: loaded again when
   *     they can be, never asked for
   * @param captions a short text per study (modalities, description, date), for the lists and for
   *     asking for a study that is not loaded
   * @param onClose whether the session was kept when Weasis closed, what a start resumes
   */
  public record Detail(
      Map<String, String> graphics,
      String selectedView,
      List<Source> others,
      Map<String, String> captions,
      boolean onClose) {

    static final Detail NONE = new Detail(null, null, null, null, false);

    public Detail {
      graphics = graphics == null ? Map.of() : Map.copyOf(graphics);
      others = others == null ? List.of() : List.copyOf(others);
      captions = captions == null ? Map.of() : Map.copyOf(captions);
    }

    boolean isEmpty() {
      return graphics.isEmpty()
          && selectedView == null
          && others.isEmpty()
          && captions.isEmpty()
          && !onClose;
    }

    Detail withOnClose(boolean closing) {
      return new Detail(graphics, selectedView, others, captions, closing);
    }

    void write(JsonObjectBuilder json) {
      if (!graphics.isEmpty()) {
        JsonObjectBuilder g = JsonUtil.createObjectBuilder();
        graphics.forEach(g::add);
        json.add("graphics", g); // NON-NLS
      }
      if (selectedView != null) {
        json.add("selectedView", selectedView); // NON-NLS
      }
      if (!others.isEmpty()) {
        JsonArrayBuilder array = JsonUtil.createArrayBuilder();
        others.forEach(s -> array.add(s.toJson()));
        json.add("others", array); // NON-NLS
      }
      if (!captions.isEmpty()) {
        JsonObjectBuilder c = JsonUtil.createObjectBuilder();
        captions.forEach(c::add);
        json.add("captions", c); // NON-NLS
      }
      if (onClose) {
        json.add("onClose", true); // NON-NLS
      }
    }

    static Detail read(JsonObject json) {
      List<Source> others = new ArrayList<>();
      JsonArray array = json.getJsonArray("others"); // NON-NLS
      if (array != null) {
        array.getValuesAs(JsonObject.class).forEach(s -> others.add(Source.fromJson(s)));
      }
      return new Detail(
          texts(json.getJsonObject("graphics")), // NON-NLS
          json.getString("selectedView", null), // NON-NLS
          others,
          texts(json.getJsonObject("captions")), // NON-NLS
          json.getBoolean("onClose", false)); // NON-NLS
    }
  }

  private static List<String> strings(JsonArray array) {
    List<String> values = new ArrayList<>();
    if (array != null) {
      array.getValuesAs(JsonString.class).forEach(v -> values.add(v.getString()));
    }
    return values;
  }

  private static Map<String, String> texts(JsonObject object) {
    Map<String, String> values = new LinkedHashMap<>();
    if (object != null) {
      object.forEach(
          (k, v) -> {
            if (v instanceof JsonString text) {
              values.put(k, text.getString());
            }
          });
    }
    return values;
  }

  /** Every study UID of the session. */
  public Set<String> studies() {
    Set<String> uids = new LinkedHashSet<>();
    sources.forEach(s -> uids.addAll(s.studies()));
    return uids;
  }

  /** Every study the session knows: the ones it shows, then the ones that were only loaded. */
  public Set<String> allStudies() {
    Set<String> uids = studies();
    detail.others().forEach(s -> uids.addAll(s.studies()));
    return uids;
  }

  /** The text of a study for a list: its caption, else its identifier. */
  public String caption(String studyUid) {
    return detail.captions().getOrDefault(studyUid, studyUid);
  }

  public Session withUpdated(Instant at) {
    return new Session(
        id, label, pinned, created, at, sources, protocol, step, bindings, workspace, derived,
        detail);
  }

  public Session withLabel(String text) {
    return new Session(
        id, text, pinned, created, updated, sources, protocol, step, bindings, workspace, derived,
        detail);
  }

  public Session withPinned(boolean pin) {
    return new Session(
        id, label, pin, created, updated, sources, protocol, step, bindings, workspace, derived,
        detail);
  }

  public Session withSources(List<Source> shown) {
    return new Session(
        id, label, pinned, created, updated, shown, protocol, step, bindings, workspace, derived,
        detail);
  }

  public Session withDetail(Detail more) {
    return new Session(
        id, label, pinned, created, updated, sources, protocol, step, bindings, workspace, derived,
        more);
  }

  /** The same session naming no file of this machine: what leaves it in a setup. */
  public Session withoutPaths() {
    List<Source> shown = sources.stream().map(s -> new Source(s.archive(), s.studies())).toList();
    List<Source> others =
        detail.others().stream().map(s -> new Source(s.archive(), s.studies())).toList();
    return withSources(shown)
        .withDetail(
            new Detail(
                detail.graphics(),
                detail.selectedView(),
                others,
                detail.captions(),
                detail.onClose()));
  }

  public JsonObject toJson() {
    JsonObjectBuilder json =
        JsonUtil.createObjectBuilder()
            .add(ListDocument.ID, id)
            .add("pinned", pinned) // NON-NLS
            .add("created", created.toString()) // NON-NLS
            .add("updated", updated.toString()); // NON-NLS
    if (label != null) {
      json.add("label", label); // NON-NLS
    }
    JsonArrayBuilder sourcesJson = JsonUtil.createArrayBuilder();
    for (Source source : sources) {
      sourcesJson.add(source.toJson());
    }
    json.add("sources", sourcesJson); // NON-NLS
    if (protocol != null) {
      json.add("protocol", protocol).add("step", step); // NON-NLS
      JsonObjectBuilder b = JsonUtil.createObjectBuilder();
      bindings.forEach((k, v) -> b.add(String.valueOf(k), v));
      json.add("bindings", b); // NON-NLS
    }
    if (!derived.isEmpty()) {
      JsonArrayBuilder derivedJson = JsonUtil.createArrayBuilder();
      for (Derived d : derived) {
        derivedJson.add(
            JsonUtil.createObjectBuilder().add("kind", d.kind()).add("spec", d.spec())); // NON-NLS
      }
      json.add("derived", derivedJson); // NON-NLS
    }
    detail.write(json);
    return json.add("workspace", WorkspaceSnapshotIO.toJson(workspace)).build(); // NON-NLS
  }

  public static Session fromJson(JsonObject json) {
    List<Source> sources = new ArrayList<>();
    JsonArray array = json.getJsonArray("sources"); // NON-NLS
    if (array != null) {
      array.getValuesAs(JsonObject.class).forEach(s -> sources.add(Source.fromJson(s)));
    }
    Map<Integer, String> bindings = new LinkedHashMap<>();
    JsonObject b = json.getJsonObject("bindings"); // NON-NLS
    if (b != null) {
      b.forEach((k, v) -> bindings.put(Integer.parseInt(k), ((JsonString) v).getString()));
    }
    List<Derived> derived = new ArrayList<>();
    JsonArray derivedJson = json.getJsonArray("derived"); // NON-NLS
    if (derivedJson != null) {
      for (JsonObject d : derivedJson.getValuesAs(JsonObject.class)) {
        derived.add(new Derived(d.getString("kind"), d.getJsonObject("spec"))); // NON-NLS
      }
    }
    return new Session(
        json.getString(ListDocument.ID),
        json.getString("label", null), // NON-NLS
        json.getBoolean("pinned", false), // NON-NLS
        Instant.parse(json.getString("created")), // NON-NLS
        Instant.parse(json.getString("updated")), // NON-NLS
        sources,
        json.getString("protocol", null), // NON-NLS
        json.getInt("step", 0), // NON-NLS
        bindings,
        WorkspaceSnapshotIO.fromJson(json.getJsonObject("workspace")), // NON-NLS
        derived,
        Detail.read(json));
  }

  /** The keys of a JSON tree that a session must not hold, empty when it is clean. */
  public static List<String> forbiddenKeys(JsonValue value) {
    List<String> found = new ArrayList<>();
    walk(value, "", found);
    return found;
  }

  private static void walk(JsonValue value, String path, List<String> found) {
    if (value instanceof JsonObject object) {
      object.forEach(
          (k, v) -> {
            if (FORBIDDEN.contains(k) || k.toLowerCase(Locale.ROOT).contains("password")) {
              found.add(path + k);
            }
            walk(v, path + k + ".", found);
          });
    } else if (value instanceof JsonArray array) {
      for (int i = 0; i < array.size(); i++) {
        walk(array.get(i), path + i + ".", found);
      }
    }
  }
}
