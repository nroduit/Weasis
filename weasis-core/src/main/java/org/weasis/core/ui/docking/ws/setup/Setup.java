/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.docking.ws.setup;

import jakarta.json.JsonArray;
import jakarta.json.JsonArrayBuilder;
import jakarta.json.JsonObject;
import jakarta.json.JsonObjectBuilder;
import jakarta.json.JsonString;
import jakarta.json.JsonValue;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.core.ui.docking.ShellState;

/**
 * A setup: how the interface is arranged, as one JSON document with parts, saved with the data it
 * shows or without. A part absent states nothing and leaves the interface as it is.
 *
 * <ul>
 *   <li>{@code around}: the shell, the toolbars, the menu entries, the mouse bindings and the
 *       measurement profile, as a UI profile writes them;
 *   <li>{@code layout}: the windows, the viewers with their grid and the split tree, as a workspace
 *       snapshot writes them, without what the two parts below hold;
 *   <li>{@code views}: the display of each pane, by its place in the layout;
 *   <li>{@code data}: what each pane shows (series, image, the name of the viewer), by its place in
 *       the layout, and what the caller adds (the studies and their archives);
 *   <li>{@code graphics}: the drawings of the shown images.
 * </ul>
 *
 * A setup without {@code data} and {@code graphics} names no patient, study or archive: it is a
 * mould that other images fill ({@link #slots} and {@link #fill}). The document only reuses the
 * JSON of the snapshot; it knows three things about the state of a viewer: the keys that carry
 * identifiers, the keys that carry a display, and that a state with {@code cells} shows one series
 * per pane where another one shows a single series.
 */
public final class Setup {

  public static final String KIND = "weasis-setup"; // NON-NLS
  public static final int VERSION = 1;
  public static final String EXTENSION = ".weasis-setup.json"; // NON-NLS

  public static final String KIND_KEY = "kind"; // NON-NLS
  public static final String VERSION_KEY = "version"; // NON-NLS
  public static final String ID = "id"; // NON-NLS
  public static final String LABEL = "label"; // NON-NLS
  public static final String CREATED = "created"; // NON-NLS
  public static final String WEASIS = "weasis"; // NON-NLS
  public static final String API = "api"; // NON-NLS
  public static final String WITH_DATA = "withData"; // NON-NLS
  public static final String SERIES = "series"; // NON-NLS
  private static final String WINDOWS = "windows"; // NON-NLS
  private static final String STATE = "state"; // NON-NLS
  private static final String CELLS = "cells"; // NON-NLS
  private static final String VIEWS = "views"; // NON-NLS
  private static final String DATA = "data"; // NON-NLS
  private static final String VIEW = "view"; // NON-NLS
  private static final String TYPE = "type"; // NON-NLS

  /** Keys of a viewer state whose value names or locates the data shown. */
  private static final Set<String> DATA_KEYS =
      Set.of("name", SERIES, DATA, "blend", "crosshair", "instance"); // NON-NLS

  /** Keys of a viewer state whose value is a display, valid on other data. */
  private static final Set<String> VIEW_KEYS =
      Set.of(VIEW, "camera", "rendering", "preset", "colorMap", "lighting", "cut"); // NON-NLS

  /** Keys no setup may hold: demographics and secrets. */
  private static final Set<String> FORBIDDEN =
      Set.of(
          "patientname", // NON-NLS
          "patientid", // NON-NLS
          "patientbirthdate", // NON-NLS
          "token", // NON-NLS
          "authorization", // NON-NLS
          "url"); // NON-NLS

  /** The parts of a setup; the last two carry identifiers. */
  public enum Part {
    AROUND,
    LAYOUT,
    VIEWS,
    DATA,
    GRAPHICS;

    public String key() {
      return name().toLowerCase(Locale.ROOT);
    }

    public boolean identifies() {
      return this == DATA || this == GRAPHICS;
    }

    /** The parts saved when none is asked: the arrangement, without identifiers. */
    public static Set<Part> arrangement() {
      return EnumSet.of(AROUND, LAYOUT, VIEWS);
    }

    public static Set<Part> all() {
      return EnumSet.allOf(Part.class);
    }

    /**
     * @throws IllegalArgumentException for an unknown name
     */
    public static Set<Part> parse(List<String> names) {
      Set<Part> parts = EnumSet.noneOf(Part.class);
      for (String name : names) {
        for (String token : name.split(",")) {
          String key = token.trim().toLowerCase(Locale.ROOT);
          if (key.isEmpty()) {
            continue;
          }
          Part found = null;
          for (Part part : values()) {
            if (part.key().equals(key)) {
              found = part;
            }
          }
          if (found == null) {
            throw new IllegalArgumentException(
                "Unknown part: " + token.trim() + " (around, layout, views, data, graphics)");
          }
          parts.add(found);
        }
      }
      return parts;
    }
  }

  /**
   * A place of the layout that shows a series.
   *
   * @param path the path of the viewer state in the snapshot
   * @param viewerType the type of the viewer
   * @param pane the number of the pane in the viewer, from 1; 0 for a viewer that shows a single
   *     series
   * @param modality the modality the display of the place was saved on, may be null
   * @param series the series the place names, null for a place of a mould
   */
  public record Slot(String path, String viewerType, int pane, String modality, String series) {}

  private Setup() {}

  // ------------------------------------------------------------------------------- writing

  /**
   * Builds the document.
   *
   * @param parts the parts to write
   * @param snapshot the workspace snapshot as JSON, with its shell
   * @param around the UI profile part (toolbars, menus, mouse, measurement profile), may be null
   * @param widths whether the shell keeps its widths and ratios
   * @param sources what the caller adds to the data part (studies and archives), may be null
   * @param graphics the drawings by image key, may be null
   */
  public static JsonObject compose(
      String label,
      String created,
      String weasis,
      String api,
      Set<Part> parts,
      JsonObject snapshot,
      JsonObject around,
      boolean widths,
      JsonObject sources,
      JsonObject graphics) {
    boolean withData = parts.contains(Part.DATA);
    JsonObjectBuilder json =
        JsonUtil.createObjectBuilder().add(KIND_KEY, KIND).add(VERSION_KEY, VERSION);
    if (label != null && !label.isBlank()) {
      json.add(LABEL, label);
    }
    json.add(CREATED, created).add(WEASIS, weasis).add(API, api).add(WITH_DATA, withData);
    if (parts.contains(Part.AROUND)) {
      JsonObjectBuilder part =
          around == null ? JsonUtil.createObjectBuilder() : JsonUtil.createObjectBuilder(around);
      if (snapshot.get(ShellState.SHELL) instanceof JsonObject shell) {
        part.add(ShellState.SHELL, widths ? shell : withoutSizes(shell));
      }
      json.add(Part.AROUND.key(), part);
    }
    Map<String, JsonValue> views = new LinkedHashMap<>();
    Map<String, JsonValue> data = new LinkedHashMap<>();
    JsonObject layout = split(snapshot, views, data);
    if (parts.contains(Part.LAYOUT)) {
      json.add(Part.LAYOUT.key(), layout);
      if (parts.contains(Part.VIEWS)) {
        json.add(Part.VIEWS.key(), object(views));
      }
      if (withData) {
        JsonObjectBuilder part =
            JsonUtil.createObjectBuilder().add("places", object(data)); // NON-NLS
        if (sources != null) {
          sources.forEach(part::add);
        }
        json.add(Part.DATA.key(), part);
        if (parts.contains(Part.GRAPHICS) && graphics != null && !graphics.isEmpty()) {
          json.add(Part.GRAPHICS.key(), graphics);
        }
      }
    }
    return json.build();
  }

  private static JsonObject object(Map<String, JsonValue> map) {
    JsonObjectBuilder json = JsonUtil.createObjectBuilder();
    map.forEach(json::add);
    return json.build();
  }

  private static JsonObject withoutSizes(JsonObject shell) {
    JsonObjectBuilder json = JsonUtil.createObjectBuilder();
    shell.forEach(
        (key, value) -> {
          if (value instanceof JsonObject side) {
            JsonObjectBuilder s = JsonUtil.createObjectBuilder();
            side.forEach(
                (k, v) -> {
                  if (!"width".equals(k) && !"ratio".equals(k)) { // NON-NLS
                    s.add(k, v);
                  }
                });
            json.add(key, s);
          } else {
            json.add(key, value);
          }
        });
    return json.build();
  }

  /** The windows of a snapshot without the view ids, the data keys and the view keys. */
  private static JsonObject split(
      JsonObject snapshot, Map<String, JsonValue> views, Map<String, JsonValue> data) {
    JsonArrayBuilder windows = JsonUtil.createArrayBuilder();
    JsonArray array = snapshot.getJsonArray(WINDOWS);
    for (int i = 0; array != null && i < array.size(); i++) {
      JsonObject window = array.getJsonObject(i);
      JsonObjectBuilder w = JsonUtil.createObjectBuilder();
      String path = "w" + i; // NON-NLS
      window.forEach(
          (key, value) -> {
            if ("root".equals(key)) { // NON-NLS
              w.add(key, splitNode(value.asJsonObject(), path, views, data));
            } else if (!"maximizedViewId".equals(key)) { // NON-NLS
              w.add(key, value);
            }
          });
      if (window.containsKey("maximizedViewId")) { // NON-NLS
        indexOfView(window.getJsonObject("root"), window.getString("maximizedViewId"), path)
            .ifPresent(p -> w.add("maximized", p)); // NON-NLS
      }
      windows.add(w);
    }
    return JsonUtil.createObjectBuilder().add(WINDOWS, windows).build();
  }

  private static java.util.Optional<String> indexOfView(JsonObject node, String id, String path) {
    if ("split".equals(node.getString(TYPE, null))) { // NON-NLS
      java.util.Optional<String> first = indexOfView(node.getJsonObject("first"), id, path + "/0");
      return first.isPresent()
          ? first
          : indexOfView(node.getJsonObject("second"), id, path + "/1"); // NON-NLS
    }
    JsonArray list = node.getJsonArray(VIEWS);
    for (int i = 0; list != null && i < list.size(); i++) {
      if (id.equals(list.getJsonObject(i).getString(ID, null))) {
        return java.util.Optional.of(path + "/v" + i); // NON-NLS
      }
    }
    return java.util.Optional.empty();
  }

  private static JsonObject splitNode(
      JsonObject node, String path, Map<String, JsonValue> views, Map<String, JsonValue> data) {
    JsonObjectBuilder json = JsonUtil.createObjectBuilder();
    if ("split".equals(node.getString(TYPE, null))) { // NON-NLS
      node.forEach(
          (key, value) -> {
            if ("first".equals(key)) { // NON-NLS
              json.add(key, splitNode(value.asJsonObject(), path + "/0", views, data));
            } else if ("second".equals(key)) { // NON-NLS
              json.add(key, splitNode(value.asJsonObject(), path + "/1", views, data));
            } else {
              json.add(key, value);
            }
          });
      return json.build();
    }
    node.forEach(
        (key, value) -> {
          if (VIEWS.equals(key)) {
            JsonArrayBuilder list = JsonUtil.createArrayBuilder();
            JsonArray array = value.asJsonArray();
            for (int i = 0; i < array.size(); i++) {
              JsonObject view = array.getJsonObject(i);
              JsonObjectBuilder v = JsonUtil.createObjectBuilder().add(TYPE, view.getString(TYPE));
              if (view.get(STATE) instanceof JsonObject state) {
                v.add(STATE, strip(state, path + "/v" + i, views, data)); // NON-NLS
              }
              list.add(v);
            }
            json.add(key, list);
          } else {
            json.add(key, value);
          }
        });
    return json.build();
  }

  private static JsonValue strip(
      JsonValue value, String path, Map<String, JsonValue> views, Map<String, JsonValue> data) {
    if (value instanceof JsonObject object) {
      JsonObjectBuilder json = JsonUtil.createObjectBuilder();
      object.forEach(
          (key, child) -> {
            String at = path + "/" + key;
            if (DATA_KEYS.contains(key)) {
              data.put(at, child);
            } else if (VIEW_KEYS.contains(key)) {
              views.put(at, child);
            } else {
              json.add(key, strip(child, at, views, data));
            }
          });
      return json.build();
    }
    if (value instanceof JsonArray array) {
      JsonArrayBuilder json = JsonUtil.createArrayBuilder();
      for (int i = 0; i < array.size(); i++) {
        json.add(strip(array.get(i), path + "/" + i, views, data));
      }
      return json.build();
    }
    return value;
  }

  // ------------------------------------------------------------------------------- reading

  /**
   * Checks a document read from a file or a layer.
   *
   * @throws IllegalArgumentException when it is not a setup, when it was written by a later
   *     version, when it claims no data and holds an identifier, or when it holds a forbidden key
   */
  public static JsonObject check(JsonObject setup) {
    if (!KIND.equals(setup.getString(KIND_KEY, null))) {
      throw new IllegalArgumentException("Not a setup: no \"kind\": \"" + KIND + "\"");
    }
    int version = setup.getInt(VERSION_KEY, 0);
    if (version < 1 || version > VERSION) {
      throw new IllegalArgumentException(
          "Setup of version " + version + ", this Weasis reads up to " + VERSION);
    }
    List<String> found = new ArrayList<>();
    walk(setup, "", found, FORBIDDEN);
    if (!found.isEmpty()) {
      throw new IllegalArgumentException("The setup holds " + found + ", refused");
    }
    if (!withData(setup)) {
      found.addAll(identifiers(setup));
      if (!found.isEmpty()) {
        throw new IllegalArgumentException(
            "The setup claims no data and holds " + found + ", refused");
      }
    }
    return setup;
  }

  public static boolean withData(JsonObject setup) {
    return setup.getBoolean(WITH_DATA, true);
  }

  /** What in a document names data: the two parts with identifiers and the data keys elsewhere. */
  public static List<String> identifiers(JsonObject setup) {
    List<String> found = new ArrayList<>();
    for (Part part : Part.values()) {
      if (part.identifies() && setup.containsKey(part.key())) {
        found.add(part.key());
      }
    }
    if (setup.get(Part.LAYOUT.key()) instanceof JsonObject layout) {
      Set<String> keys = new java.util.HashSet<>();
      DATA_KEYS.forEach(k -> keys.add(k.toLowerCase(Locale.ROOT)));
      keys.add(ID);
      keys.add("maximizedviewid"); // NON-NLS
      walk(layout, "layout.", found, keys); // NON-NLS
    }
    return found;
  }

  private static void walk(JsonValue value, String path, List<String> found, Set<String> keys) {
    if (value instanceof JsonObject object) {
      object.forEach(
          (k, v) -> {
            String lower = k.toLowerCase(Locale.ROOT);
            if (keys.contains(lower) || (keys == FORBIDDEN && lower.contains("password"))) {
              found.add(path + k);
            }
            walk(v, path + k + ".", found, keys);
          });
    } else if (value instanceof JsonArray array) {
      for (int i = 0; i < array.size(); i++) {
        walk(array.get(i), path + i + ".", found, keys);
      }
    }
  }

  /** The parts a document holds. */
  public static Set<Part> parts(JsonObject setup) {
    Set<Part> parts = EnumSet.noneOf(Part.class);
    for (Part part : Part.values()) {
      if (setup.containsKey(part.key())) {
        parts.add(part);
      }
    }
    return parts;
  }

  /**
   * The workspace snapshot of a setup, as JSON: its layout with the views and the data put back at
   * their places when the part is asked and present; every viewer gets a new id, so it is created
   * and not taken from the viewers that are open. Null when the setup has no layout or the part is
   * not asked. The shell is not in it, it belongs to the {@code around} part.
   */
  public static JsonObject snapshot(JsonObject setup, Set<Part> parts) {
    if (!parts.contains(Part.LAYOUT)
        || !(setup.get(Part.LAYOUT.key()) instanceof JsonObject layout)) {
      return null;
    }
    Map<String, JsonValue> put = new LinkedHashMap<>();
    if (parts.contains(Part.VIEWS) && setup.get(Part.VIEWS.key()) instanceof JsonObject views) {
      put.putAll(views);
    }
    if (parts.contains(Part.DATA)
        && setup.get(Part.DATA.key()) instanceof JsonObject data
        && data.get("places") instanceof JsonObject places) { // NON-NLS
      put.putAll(places);
    }
    JsonArrayBuilder windows = JsonUtil.createArrayBuilder();
    JsonArray array = layout.getJsonArray(WINDOWS);
    for (int i = 0; array != null && i < array.size(); i++) {
      JsonObject window = array.getJsonObject(i);
      String path = "w" + i; // NON-NLS
      Map<String, String> ids = new LinkedHashMap<>();
      JsonObjectBuilder w = JsonUtil.createObjectBuilder();
      window.forEach(
          (key, value) -> {
            if ("root".equals(key)) { // NON-NLS
              w.add(key, mergeNode(value.asJsonObject(), path, put, ids));
            } else if (!"maximized".equals(key)) { // NON-NLS
              w.add(key, value);
            }
          });
      String maximized = ids.get(window.getString("maximized", "")); // NON-NLS
      if (maximized != null) {
        w.add("maximizedViewId", maximized); // NON-NLS
      }
      windows.add(w);
    }
    return JsonUtil.createObjectBuilder()
        .add("version", "1")
        .add(WINDOWS, windows)
        .build(); // NON-NLS
  }

  private static JsonObject mergeNode(
      JsonObject node, String path, Map<String, JsonValue> put, Map<String, String> ids) {
    JsonObjectBuilder json = JsonUtil.createObjectBuilder();
    if ("split".equals(node.getString(TYPE, null))) { // NON-NLS
      node.forEach(
          (key, value) -> {
            if ("first".equals(key)) { // NON-NLS
              json.add(key, mergeNode(value.asJsonObject(), path + "/0", put, ids));
            } else if ("second".equals(key)) { // NON-NLS
              json.add(key, mergeNode(value.asJsonObject(), path + "/1", put, ids));
            } else {
              json.add(key, value);
            }
          });
      return json.build();
    }
    node.forEach(
        (key, value) -> {
          if (VIEWS.equals(key)) {
            JsonArrayBuilder list = JsonUtil.createArrayBuilder();
            JsonArray array = value.asJsonArray();
            for (int i = 0; i < array.size(); i++) {
              JsonObject view = array.getJsonObject(i);
              String at = path + "/v" + i; // NON-NLS
              String id = UUID.randomUUID().toString();
              ids.put(at, id);
              JsonValue state =
                  view.get(STATE) instanceof JsonObject s
                      ? merge(s, at, put)
                      : JsonValue.EMPTY_JSON_OBJECT;
              list.add(
                  JsonUtil.createObjectBuilder()
                      .add(ID, id)
                      .add(TYPE, view.getString(TYPE))
                      .add(STATE, state));
            }
            json.add(key, list);
          } else {
            json.add(key, value);
          }
        });
    return json.build();
  }

  private static JsonValue merge(JsonValue value, String path, Map<String, JsonValue> put) {
    if (value instanceof JsonObject object) {
      JsonObjectBuilder json = JsonUtil.createObjectBuilder();
      object.forEach((key, child) -> json.add(key, merge(child, path + "/" + key, put)));
      String prefix = path + "/";
      put.forEach(
          (at, child) -> {
            if (at.startsWith(prefix) && at.indexOf('/', prefix.length()) < 0) {
              json.add(at.substring(prefix.length()), child);
            }
          });
      return json.build();
    }
    if (value instanceof JsonArray array) {
      JsonArrayBuilder json = JsonUtil.createArrayBuilder();
      for (int i = 0; i < array.size(); i++) {
        json.add(merge(array.get(i), path + "/" + i, put));
      }
      return json.build();
    }
    return value;
  }

  // ------------------------------------------------------------------------------- the mould

  /** The places of a snapshot that show a series, in the order of the windows and of the panes. */
  public static List<Slot> slots(JsonObject snapshot) {
    List<Slot> slots = new ArrayList<>();
    visit(
        snapshot,
        (path, view) -> {
          slots.addAll(slotsOf(path, view));
          return view;
        });
    return slots;
  }

  private static List<Slot> slotsOf(String path, JsonObject view) {
    List<Slot> slots = new ArrayList<>();
    String type = view.getString(TYPE, null);
    JsonObject state = view.getJsonObject(STATE);
    if (state == null || isTool(type)) {
      return slots;
    }
    if (state.get(CELLS) instanceof JsonArray cells) {
      int pane = 0;
      for (JsonObject cell : cells.getValuesAs(JsonObject.class)) {
        JsonArray panes = cell.getJsonArray(VIEWS);
        for (int i = 0; panes != null && i < panes.size(); i++) {
          JsonObject p = panes.getJsonObject(i);
          slots.add(new Slot(path, type, ++pane, modalityOf(p), seriesOf(p)));
        }
      }
    } else {
      slots.add(new Slot(path, type, 0, null, firstSeries(state)));
    }
    return slots;
  }

  private static boolean isTool(String type) {
    return "tool".equals(type); // NON-NLS
  }

  private static String seriesOf(JsonObject pane) {
    return pane.get(DATA) instanceof JsonObject data ? data.getString(SERIES, null) : null;
  }

  private static String firstSeries(JsonObject state) {
    return state.get(SERIES) instanceof JsonArray array && !array.isEmpty()
        ? array.getString(0)
        : null;
  }

  private static String modalityOf(JsonObject pane) {
    return pane.get(VIEW) instanceof JsonObject view
            && view.get("context") instanceof JsonObject context // NON-NLS
        ? context.getString("modality", null) // NON-NLS
        : null;
  }

  /**
   * Gives every place of a snapshot the series the function picks for it: a pane takes it as its
   * data (the series it named already keeps the image it was on), a viewer that shows a single
   * series as its series; a place the function answers null for is left empty. The series of the
   * panes of a viewer become the series of the viewer.
   */
  public static JsonObject fill(JsonObject snapshot, Function<Slot, String> pick) {
    return visit(
        snapshot,
        (path, view) -> {
          String type = view.getString(TYPE, null);
          JsonObject state = view.getJsonObject(STATE);
          if (state == null || isTool(type)) {
            return view;
          }
          List<String> series = new ArrayList<>();
          JsonObjectBuilder filled = JsonUtil.createObjectBuilder(state);
          if (state.get(CELLS) instanceof JsonArray cells) {
            int pane = 0;
            JsonArrayBuilder outCells = JsonUtil.createArrayBuilder();
            for (JsonObject cell : cells.getValuesAs(JsonObject.class)) {
              JsonArrayBuilder outPanes = JsonUtil.createArrayBuilder();
              JsonArray panes = cell.getJsonArray(VIEWS);
              for (int i = 0; panes != null && i < panes.size(); i++) {
                JsonObject p = panes.getJsonObject(i);
                String named = seriesOf(p);
                String id = pick.apply(new Slot(path, type, ++pane, modalityOf(p), named));
                if (id != null && !series.contains(id)) {
                  series.add(id);
                }
                if (id != null && id.equals(named)) {
                  outPanes.add(p);
                } else {
                  JsonObjectBuilder pane2 = JsonUtil.createObjectBuilder(p);
                  pane2.remove(DATA);
                  pane2.remove("blend"); // NON-NLS
                  if (id != null) {
                    pane2.add(DATA, JsonUtil.createObjectBuilder().add(SERIES, id));
                  }
                  outPanes.add(pane2);
                }
              }
              outCells.add(JsonUtil.createObjectBuilder(cell).add(VIEWS, outPanes));
            }
            filled.add(CELLS, outCells);
          } else {
            String id = pick.apply(new Slot(path, type, 0, null, firstSeries(state)));
            if (id != null) {
              series.add(id);
            }
          }
          filled.remove(SERIES);
          if (!series.isEmpty()) {
            filled.add(SERIES, JsonUtil.createArrayBuilder(series));
          }
          return JsonUtil.createObjectBuilder(view).add(STATE, filled).build();
        });
  }

  /** The series ids a snapshot names, viewer by viewer. */
  public static List<String> series(JsonObject snapshot) {
    List<String> ids = new ArrayList<>();
    visit(
        snapshot,
        (path, view) -> {
          if (view.get(STATE) instanceof JsonObject state
              && state.get(SERIES) instanceof JsonArray array) {
            for (JsonString id : array.getValuesAs(JsonString.class)) {
              if (!ids.contains(id.getString())) {
                ids.add(id.getString());
              }
            }
          }
          return view;
        });
    return ids;
  }

  /** The snapshot without the viewers that name no series. */
  public static JsonObject withoutEmptyViewers(JsonObject snapshot, List<String> dropped) {
    JsonArrayBuilder windows = JsonUtil.createArrayBuilder();
    JsonArray array = snapshot.getJsonArray(WINDOWS);
    boolean any = false;
    for (int i = 0; array != null && i < array.size(); i++) {
      JsonObject window = array.getJsonObject(i);
      JsonObject root = prune(window.getJsonObject("root"), "w" + i, dropped); // NON-NLS
      if (root != null) {
        windows.add(JsonUtil.createObjectBuilder(window).add("root", root)); // NON-NLS
        any = true;
      }
    }
    return any ? JsonUtil.createObjectBuilder(snapshot).add(WINDOWS, windows).build() : null;
  }

  private static JsonObject prune(JsonObject node, String path, List<String> dropped) {
    if ("split".equals(node.getString(TYPE, null))) { // NON-NLS
      JsonObject first = prune(node.getJsonObject("first"), path + "/0", dropped); // NON-NLS
      JsonObject second = prune(node.getJsonObject("second"), path + "/1", dropped); // NON-NLS
      if (first == null) {
        return second;
      }
      if (second == null) {
        return first;
      }
      return JsonUtil.createObjectBuilder(node).add("first", first).add("second", second).build();
    }
    JsonArrayBuilder kept = JsonUtil.createArrayBuilder();
    int count = 0;
    JsonArray list = node.getJsonArray(VIEWS);
    for (int i = 0; list != null && i < list.size(); i++) {
      JsonObject view = list.getJsonObject(i);
      boolean shows =
          isTool(view.getString(TYPE, null))
              || (view.get(STATE) instanceof JsonObject state
                  && state.get(SERIES) instanceof JsonArray series
                  && !series.isEmpty());
      if (shows) {
        kept.add(view);
        count++;
      } else {
        dropped.add(path + "/v" + i); // NON-NLS
      }
    }
    if (count == 0) {
      return null;
    }
    int selected = Math.min(node.getInt("selected", 0), count - 1); // NON-NLS
    return JsonUtil.createObjectBuilder(node)
        .add(VIEWS, kept)
        .add("selected", Math.max(0, selected)) // NON-NLS
        .build();
  }

  private static JsonObject visit(
      JsonObject snapshot, java.util.function.BiFunction<String, JsonObject, JsonObject> onView) {
    JsonArrayBuilder windows = JsonUtil.createArrayBuilder();
    JsonArray array = snapshot.getJsonArray(WINDOWS);
    for (int i = 0; array != null && i < array.size(); i++) {
      JsonObject window = array.getJsonObject(i);
      windows.add(
          JsonUtil.createObjectBuilder(window)
              .add("root", visitNode(window.getJsonObject("root"), "w" + i, onView))); // NON-NLS
    }
    return JsonUtil.createObjectBuilder(snapshot).add(WINDOWS, windows).build();
  }

  private static JsonObject visitNode(
      JsonObject node,
      String path,
      java.util.function.BiFunction<String, JsonObject, JsonObject> onView) {
    if ("split".equals(node.getString(TYPE, null))) { // NON-NLS
      return JsonUtil.createObjectBuilder(node)
          .add("first", visitNode(node.getJsonObject("first"), path + "/0", onView)) // NON-NLS
          .add("second", visitNode(node.getJsonObject("second"), path + "/1", onView)) // NON-NLS
          .build();
    }
    JsonArrayBuilder views = JsonUtil.createArrayBuilder();
    JsonArray list = node.getJsonArray(VIEWS);
    for (int i = 0; list != null && i < list.size(); i++) {
      views.add(onView.apply(path + "/v" + i, list.getJsonObject(i))); // NON-NLS
    }
    return JsonUtil.createObjectBuilder(node).add(VIEWS, views).build();
  }
}
