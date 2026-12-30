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
import jakarta.json.JsonException;
import jakarta.json.JsonNumber;
import jakarta.json.JsonObject;
import jakarta.json.JsonObjectBuilder;
import jakarta.json.JsonReader;
import jakarta.json.JsonString;
import jakarta.json.JsonValue;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import org.dcm4che3.data.ElementDictionary;
import org.dcm4che3.data.Tag;
import org.weasis.core.api.hp.HangingProtocolDocuments;
import org.weasis.core.api.image.lut.ColorMapRegistry;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.core.ui.editor.UiProfiles;
import org.weasis.core.ui.editor.image.ComponentGrid;
import org.weasis.core.ui.editor.image.LayoutComponents;
import org.weasis.dicom.codec.display.WindowPresetRegistry;
import org.weasis.dicom.codec.hp.FeatureSelector;
import org.weasis.dicom.codec.hp.FeatureSelector.Key;
import org.weasis.dicom.codec.hp.HangingEngine;
import org.weasis.dicom.codec.hp.ImageBoxPositions;
import org.weasis.dicom.codec.hp.ProtocolJson;
import org.weasis.dicom.codec.hp.ProtocolJson.Document;
import org.weasis.dicom.codec.hp.ProtocolVocabulary;
import org.weasis.dicom.codec.hp.ProtocolVocabulary.Member;
import org.weasis.dicom.codec.hp.WeasisExtensions;
import org.weasis.dicom.hp.HPDisplaySet;
import org.weasis.dicom.hp.HPImageBox;
import org.weasis.dicom.hp.HPImageSet;

/**
 * Checks a protocol file for rule errors without any study: what an author or an agent gets back
 * before trying the protocol on a corpus.
 */
public final class ProtocolLint {

  private ProtocolLint() {}

  /**
   * The ids an instance knows, for the members of a protocol that name one: a protocol that names
   * another id is read and hangs, the member having no effect.
   *
   * @param preset whether a window preset has this id
   * @param colorMap whether a color map of a 2D view has this id
   * @param volumePreset whether a volume rendering preset has this id
   * @param uiProfile whether a UI profile has this id
   * @param component whether a kind of layout component has this id
   */
  public record Known(
      Predicate<String> preset,
      Predicate<String> colorMap,
      Predicate<String> volumePreset,
      Predicate<String> uiProfile,
      Predicate<String> component) {

    /** No registry at hand: every id passes. */
    public static final Known ANY =
        new Known(id -> true, id -> true, id -> true, id -> true, id -> true);

    /** The registries of the running instance. */
    public static Known ofInstance() {
      return new Known(
          id -> WindowPresetRegistry.getInstance().find(id).isPresent(),
          id -> colorMap(id, false),
          id -> colorMap(id, true),
          id -> UiProfiles.find(id).isPresent(),
          id -> LayoutComponents.find(id).isPresent());
    }

    private static boolean colorMap(String id, boolean volume) {
      return ColorMapRegistry.getInstance()
          .findById(id)
          .filter(map -> (map.lighting() != null) == volume)
          .isPresent();
    }
  }

  /** The report of a file: one entry per protocol with its errors and warnings, and the totals. */
  public static JsonObject check(Path file) {
    return check(file, Known.ANY);
  }

  /** The report of a file, its ids checked against the ones given. */
  public static JsonObject check(Path file, Known known) {
    return check(file.toString(), entries(file), known);
  }

  /**
   * The entries of a protocol file: an array, an object with a {@code protocols} array, or one
   * entry.
   *
   * @throws IllegalArgumentException when the file cannot be read or holds something else
   */
  public static List<JsonValue> entries(Path file) {
    try (JsonReader reader = JsonUtil.createReader(Files.newBufferedReader(file))) {
      JsonValue value = reader.readValue();
      if (value instanceof JsonArray array) {
        return List.copyOf(array);
      }
      if (value instanceof JsonObject object) {
        return object.get(HangingProtocolDocuments.PROTOCOL_ENTRIES) instanceof JsonArray array
            ? List.copyOf(array)
            : List.of(object);
      }
      throw new IllegalArgumentException("Expected protocol entries in " + file);
    } catch (IOException | JsonException e) {
      throw new IllegalArgumentException("Cannot read " + file + ": " + e.getMessage());
    }
  }

  /** The report of the entries of a source, every id accepted. */
  public static JsonObject check(String source, List<JsonValue> entries) {
    return check(source, entries, Known.ANY);
  }

  /** The report of the entries of a source. */
  public static JsonObject check(String source, List<JsonValue> entries, Known known) {
    JsonArrayBuilder protocols = JsonUtil.createArrayBuilder();
    int errors = 0;
    int warnings = 0;
    Set<String> ids = new HashSet<>();
    for (JsonValue value : entries) {
      List<String> problems = new ArrayList<>();
      List<String> notes = new ArrayList<>();
      String id = value instanceof JsonObject o ? text(o.get("id")) : null; // NON-NLS
      if (!(value instanceof JsonObject entry)) {
        problems.add("not an object"); // NON-NLS
      } else {
        if (id == null) {
          problems.add("no id"); // NON-NLS
        } else if (!ids.add(id)) {
          problems.add("duplicate id " + id); // NON-NLS
        }
        new RawCheck(problems, notes, known).entry(entry);
        try {
          Document document = ProtocolJson.fromJson(entry);
          problems.addAll(check(document));
          notes.addAll(positionNotes(document));
        } catch (RuntimeException e) {
          problems.add("cannot be read: " + e.getMessage()); // NON-NLS
        }
      }
      JsonObjectBuilder p = JsonUtil.createObjectBuilder();
      if (id != null) {
        p.add("protocol", id); // NON-NLS
      }
      protocols.add(
          p.add("errors", JsonUtil.createArrayBuilder(problems)) // NON-NLS
              .add("warnings", JsonUtil.createArrayBuilder(notes))); // NON-NLS
      errors += problems.size();
      warnings += notes.size();
    }
    return JsonUtil.createObjectBuilder()
        .add("file", source) // NON-NLS
        .add("protocols", protocols) // NON-NLS
        .add("errors", errors) // NON-NLS
        .add("warnings", warnings) // NON-NLS
        .build();
  }

  private static String text(JsonValue value) {
    return value instanceof JsonString s ? s.getString() : null;
  }

  /**
   * What the reader of an entry drops or defaults without a word, checked on the JSON as written: a
   * misspelled member, feature, usage or value would otherwise give a protocol that reads well and
   * hangs something else.
   */
  private record RawCheck(List<String> errors, List<String> warnings, Known known) {

    private static final Set<String> ENTRY =
        Set.of(
            "id", // NON-NLS
            ProtocolJson.SCHEMA_KEY,
            ProtocolJson.DICOM,
            ProtocolJson.WEASIS,
            HangingEngine.ENABLED,
            "references"); // NON-NLS

    void entry(JsonObject entry) {
      for (String key : entry.keySet()) {
        if (!ENTRY.contains(key)) {
          errors.add("'" + key + "' is not a member of an entry"); // NON-NLS
        }
      }
      int imageSets = 0;
      Set<Integer> displaySets = new HashSet<>();
      Set<Integer> groups = new HashSet<>();
      if (entry.get(ProtocolJson.DICOM) instanceof JsonObject dicom) {
        keywords(dicom);
        if (dicom.get("ImageSetsSequence") instanceof JsonArray sets) { // NON-NLS
          imageSets = sets.size();
        }
        if (dicom.get("DisplaySetsSequence") instanceof JsonArray sets) { // NON-NLS
          for (JsonValue value : sets) {
            if (value instanceof JsonObject ds) {
              number(ds.get("DisplaySetNumber")).ifPresent(displaySets::add); // NON-NLS
              number(ds.get("DisplaySetPresentationGroup")).ifPresent(groups::add); // NON-NLS
            }
          }
        }
      }
      JsonValue weasis = entry.get(ProtocolJson.WEASIS);
      if (weasis == null) {
        return;
      }
      if (!(weasis instanceof JsonObject block)) {
        errors.add("weasis is not an object"); // NON-NLS
        return;
      }
      members("weasis", block, ProtocolVocabulary.BLOCK); // NON-NLS
      id("weasis", "UI profile", block.get("uiProfile"), known.uiProfile(), "ui:profiles");
      int sets = imageSets;
      numbered(block, "imageSets") // NON-NLS
          .forEach(
              (number, json) -> {
                String where = "image set " + number; // NON-NLS
                members(where, json, ProtocolVocabulary.IMAGE_SET_MEMBERS);
                selectors(where, json.get("selectors")); // NON-NLS
              });
      numbered(block, "displaySets") // NON-NLS
          .forEach(
              (number, json) -> {
                String where = "display set " + number; // NON-NLS
                if (!displaySets.contains(number)) {
                  errors.add("options are given for the unknown " + where); // NON-NLS
                }
                displaySet(where, json, sets);
              });
      if (block.get("steps") instanceof JsonObject steps) { // NON-NLS
        for (String key : steps.keySet()) {
          Integer group = integer(key);
          if (group == null || !groups.contains(group)) {
            errors.add("steps names the unknown presentation group " + key); // NON-NLS
          }
          id("step " + key, "UI profile", steps.get(key), known.uiProfile(), "ui:profiles");
        }
      }
      if (block.get("loading") instanceof JsonObject loading) { // NON-NLS
        members("loading", loading, ProtocolVocabulary.LOADING); // NON-NLS
        if (loading.containsKey("skip")) { // NON-NLS
          warnings.add("loading: 'skip' has an effect on a display set only, not on the protocol");
        }
      }
    }

    /** The reader skips a keyword it does not know. */
    private void keywords(JsonObject dataset) {
      dataset.forEach(
          (key, value) -> {
            if (!key.matches("[0-9A-Fa-f]{8}")
                && ElementDictionary.tagForKeyword(key, null) == -1) {
              errors.add("'" + key + "' is not a DICOM keyword"); // NON-NLS
            } else if (value instanceof JsonArray items) {
              for (JsonValue item : items) {
                if (item instanceof JsonObject o) {
                  keywords(o);
                }
              }
            }
          });
    }

    /** The entries of a member keyed by a number, the others reported. */
    private Map<Integer, JsonObject> numbered(JsonObject block, String member) {
      Map<Integer, JsonObject> result = new LinkedHashMap<>();
      JsonValue value = block.get(member);
      if (value == null) {
        return result;
      }
      if (!(value instanceof JsonObject object)) {
        errors.add(member + " is not an object keyed by number"); // NON-NLS
        return result;
      }
      object.forEach(
          (key, json) -> {
            Integer number = integer(key);
            if (number == null || !(json instanceof JsonObject o)) {
              errors.add(member + ": '" + key + "' is not a number with an object"); // NON-NLS
            } else {
              result.put(number, o);
            }
          });
      return result;
    }

    private void displaySet(String where, JsonObject json, int imageSets) {
      members(where, json, ProtocolVocabulary.DISPLAY_SET);
      cells(where, json);
      if (json.get("loading") instanceof JsonObject loading) { // NON-NLS
        members(where + " loading", loading, ProtocolVocabulary.LOADING); // NON-NLS
        if (loading.containsKey("strategy")) { // NON-NLS
          warnings.add(
              where
                  + " loading: 'strategy' has an effect on the protocol only, not on a display set");
        }
      }
      if (json.get("derive") instanceof JsonObject derive) { // NON-NLS
        members(where + " derive", derive, ProtocolVocabulary.DERIVE); // NON-NLS
        String kind = text(derive.get("kind")); // NON-NLS
        if (kind == null) {
          errors.add(where + ": derive needs a kind"); // NON-NLS
        } else if ("mpr".equalsIgnoreCase(kind) && text(derive.get("plane")) == null) { // NON-NLS
          errors.add(where + ": an mpr derivation needs a plane"); // NON-NLS
        }
        for (String reference : List.of("imageSet", "maskImageSet")) { // NON-NLS
          number(derive.get(reference))
              .filter(n -> n < 1 || n > imageSets)
              .ifPresent(
                  n ->
                      errors.add(
                          where + ": derive " + reference + " names the unknown image set " + n));
        }
      }
      if (json.get("display") instanceof JsonObject display) { // NON-NLS
        members(where + " display", display, ProtocolVocabulary.DISPLAY); // NON-NLS
        id(where, "preset", display.get("preset"), known.preset(), "view2d:preset");
        id(where, "color map", display.get("colorMap"), known.colorMap(), "color:maps");
        id(
            where,
            "volume preset", // NON-NLS
            display.get("preset3d"), // NON-NLS
            known.volumePreset(),
            "color:maps --volume"); // NON-NLS
        if (display.get("fusion") instanceof JsonObject fusion) { // NON-NLS
          members(where + " fusion", fusion, ProtocolVocabulary.FUSION); // NON-NLS
          id(
              where + " fusion",
              "color map",
              fusion.get("colorMap"),
              known.colorMap(),
              "color:maps");
        }
        if (display.get("mpr") instanceof JsonObject mpr) { // NON-NLS
          members(where + " mpr", mpr, ProtocolVocabulary.MPR); // NON-NLS
          planes(where + " mpr", mpr.get("planes")); // NON-NLS
        }
        if (display.get("projection") instanceof JsonObject projection) { // NON-NLS
          members(where + " projection", projection, ProtocolVocabulary.PROJECTION); // NON-NLS
        }
      }
    }

    private void selectors(String where, JsonValue value) {
      if (value == null) {
        return;
      }
      if (!(value instanceof JsonArray array)) {
        errors.add(where + ": selectors is not an array"); // NON-NLS
        return;
      }
      for (JsonValue item : array) {
        if (item instanceof JsonObject selector) {
          selector(where, selector);
        } else {
          errors.add(where + ": a selector is not an object"); // NON-NLS
        }
      }
    }

    private void selector(String where, JsonObject json) {
      String name = text(json.get("feature")); // NON-NLS
      Key key = Key.of(name).orElse(null);
      if (key == null) {
        errors.add(
            where
                + ": '"
                + name
                + "' is not a feature (see 'hp:vocabulary'); the selector would be dropped");
        return;
      }
      String rule = where + " selector on " + key.id(); // NON-NLS
      members(rule, json, ProtocolVocabulary.SELECTOR);
      JsonValue values = json.get("values"); // NON-NLS
      if (values != null && !(values instanceof JsonArray)) {
        errors.add(rule + ": values is not an array"); // NON-NLS
        return;
      }
      boolean empty = values == null || ((JsonArray) values).isEmpty();
      String extreme = text(json.get("prefer")); // NON-NLS
      if (extreme != null && ProtocolVocabulary.typeOf(key) != ProtocolVocabulary.Type.NUMBER) {
        errors.add(rule + ": prefer " + extreme + " needs a number feature"); // NON-NLS
      }
      if (extreme != null && !empty) {
        errors.add(rule + ": give values or prefer, not both"); // NON-NLS
      }
      if (extreme == null
          && empty
          && "PREFER".equalsIgnoreCase(text(json.get("usage")))) { // NON-NLS
        errors.add(rule + ": a preference needs values, or prefer MIN or MAX"); // NON-NLS
      }
      if (json.get("weight") instanceof JsonNumber weight && weight.doubleValue() <= 0) { // NON-NLS
        errors.add(rule + ": the weight must be above 0"); // NON-NLS
      }
      if (!empty && ProtocolVocabulary.isClosed(key)) {
        List<String> allowed = ProtocolVocabulary.valuesOf(key);
        for (JsonValue value : (JsonArray) values) {
          String word =
              value instanceof JsonString s
                  ? s.getString().trim().toUpperCase(Locale.ROOT)
                  : value.toString().toUpperCase(Locale.ROOT);
          if (!allowed.contains(word)) {
            errors.add(rule + ": '" + word + "' is not one of " + allowed); // NON-NLS
          }
        }
      }
    }

    /** The planes of an MPR cell: known ones, the first deciding the large pane. */
    private void planes(String where, JsonValue value) {
      if (value == null) {
        return;
      }
      if (!(value instanceof JsonArray array) || array.isEmpty()) {
        errors.add(where + ": planes is an array of " + ProtocolVocabulary.PLANES); // NON-NLS
        return;
      }
      for (JsonValue plane : array) {
        if (!(plane instanceof JsonString s)
            || ProtocolVocabulary.PLANES.stream()
                .noneMatch(p -> p.equalsIgnoreCase(s.getString().trim()))) {
          errors.add(where + ": plane " + plane + " is not one of " + ProtocolVocabulary.PLANES);
        }
      }
    }

    /** The non-image cells of a display set: a type a component shows, after a 2D image cell. */
    private void cells(String where, JsonObject displaySet) {
      JsonValue value = displaySet.get("cells"); // NON-NLS
      if (value == null) {
        return;
      }
      if (!(value instanceof JsonArray array)) {
        errors.add(where + ": cells is an array of {\"type\": ...}"); // NON-NLS
        return;
      }
      if (displaySet.get("viewer") instanceof JsonString viewer // NON-NLS
          && !"VIEWER_2D".equals(viewer.getString())) { // NON-NLS
        warnings.add(
            where
                + ": cells go with the grid of the 2D viewer, they have no effect on a " // NON-NLS
                + viewer.getString()
                + " cell"); // NON-NLS
      }
      int index = 0;
      for (JsonValue item : array) {
        String cell = where + " cell " + ++index; // NON-NLS
        if (!(item instanceof JsonObject object)) {
          errors.add(cell + " is an object"); // NON-NLS
          continue;
        }
        object.forEach(
            (key, v) -> {
              if (!ProtocolVocabulary.CELL.containsKey(key)) {
                errors.add(
                    cell
                        + ": '" // NON-NLS
                        + key
                        + "' is not a member, one of " // NON-NLS
                        + ProtocolVocabulary.CELL.keySet());
              }
            });
        if (!(object.get("type") instanceof JsonString type)) { // NON-NLS
          errors.add(cell + ": type is missing"); // NON-NLS
        } else if (!known.component().test(HangingPlanApplier.componentKind(type.getString()))) {
          warnings.add(
              cell
                  + ": no component of this instance shows the type '" // NON-NLS
                  + type.getString()
                  + "', the cell is left out"); // NON-NLS
        }
        JsonValue follows = object.get("follows"); // NON-NLS
        if (follows != null && number(follows).filter(n -> n >= 1).isEmpty()) {
          errors.add(cell + ": follows is a whole number from 1"); // NON-NLS
        }
      }
    }

    /** An id this instance does not know leaves its member without effect. */
    private void id(
        String where, String kind, JsonValue value, Predicate<String> isKnown, String listedBy) {
      if (value instanceof JsonString s && !isKnown.test(s.getString())) {
        warnings.add(
            where
                + ": the "
                + kind
                + " '"
                + s.getString()
                + "' is not known to this instance (see '"
                + listedBy
                + "'), it has no effect");
      }
    }

    /** Unknown and reserved members, and the values a member takes. */
    private void members(String where, JsonObject json, Map<String, Member> known) {
      json.forEach(
          (key, value) -> {
            Member member = known.get(key);
            if (member == null) {
              errors.add(
                  where + ": '" + key + "' is not a member, one of " + known.keySet()); // NON-NLS
              return;
            }
            if (member.reserved()) {
              warnings.add(where + ": '" + key + "' is kept but this version does not act on it");
            }
            String type = member.type();
            if ("boolean".equals(type) // NON-NLS
                && value != JsonValue.TRUE
                && value != JsonValue.FALSE) {
              errors.add(where + ": " + key + " is true or false, without quotes"); // NON-NLS
            } else if ("number".equals(type) && !(value instanceof JsonNumber)) { // NON-NLS
              errors.add(where + ": " + key + " is a number, without quotes"); // NON-NLS
            } else if ("object".equals(type) && !(value instanceof JsonObject)) { // NON-NLS
              errors.add(where + ": " + key + " is an object"); // NON-NLS
            } else if (value instanceof JsonString s && !member.values().isEmpty()) {
              String word = s.getString().trim();
              boolean exact = "viewer".equals(key); // NON-NLS
              boolean listed =
                  member.values().stream()
                      .anyMatch(v -> exact ? v.equals(word) : v.equalsIgnoreCase(word));
              if (listed || ProtocolVocabulary.alsoRead(key, word)) {
                return;
              }
              String problem =
                  where + ": " + key + " '" + word + "' is not one of " + member.values();
              if (member.open()) {
                warnings.add(problem + ": a plugin must provide it"); // NON-NLS
              } else {
                errors.add(problem);
              }
            }
          });
    }

    private static Optional<Integer> number(JsonValue value) {
      return value instanceof JsonNumber n && n.isIntegral()
          ? Optional.of(n.intValue())
          : Optional.empty();
    }

    private static Integer integer(String text) {
      try {
        return Integer.valueOf(text);
      } catch (NumberFormatException e) {
        return null;
      }
    }
  }

  /** The rule errors of one protocol. */
  public static List<String> check(Document document) {
    List<String> problems = new ArrayList<>();
    Set<Integer> sets = new HashSet<>();
    for (HPImageSet set : document.protocol().getImageSets()) {
      int number = set.getImageSetNumber();
      if (number <= 0) {
        problems.add("an image set has no number"); // NON-NLS
      } else if (!sets.add(number)) {
        problems.add("image set " + number + " is declared twice"); // NON-NLS
      }
      if (HangingEngine.timeBasedItems(set).isEmpty()) {
        problems.add("image set " + number + " has no time-based item"); // NON-NLS
      }
      WeasisExtensions.ImageSet extension = document.weasis().imageSets().get(number);
      if (set.getImageSetSelectors().isEmpty()
          && (extension == null || extension.selectors().isEmpty())) {
        problems.add("image set " + number + " selects everything: no selector"); // NON-NLS
      }
    }
    Set<Integer> referenced = new HashSet<>();
    Set<Integer> displaySets = new HashSet<>();
    for (HPDisplaySet ds : document.protocol().getDisplaySets()) {
      Integer number = ds.getDisplaySetNumber();
      String name = "display set " + (number == null ? "?" : number); // NON-NLS
      if (number == null) {
        problems.add("a display set has no number"); // NON-NLS
      } else if (!displaySets.add(number)) {
        problems.add(name + " is declared twice"); // NON-NLS
      }
      if (ds.getImageSet() == null) {
        problems.add(name + " references no image set"); // NON-NLS
      } else if (!sets.contains(ds.getImageSet().getImageSetNumber())) {
        problems.add(
            name + " references the unknown image set " + ds.getImageSet().getImageSetNumber());
      } else {
        referenced.add(ds.getImageSet().getImageSetNumber());
      }
      if (ds.getImageBoxes().isEmpty()) {
        problems.add(name + " has no image box"); // NON-NLS
      }
      for (HPImageBox box : ds.getImageBoxes()) {
        Integer cols = box.getImageBoxTileHorizontalDimension();
        Integer rows = box.getImageBoxTileVerticalDimension();
        String type = box.getAttributes().getString(Tag.ImageBoxLayoutType);
        if ("TILED".equalsIgnoreCase(type) && (cols == null || rows == null)) { // NON-NLS
          problems.add(name + ": a tiled image box needs its tile dimensions"); // NON-NLS
        }
      }
      WeasisExtensions.DisplaySet extension =
          number == null ? null : document.weasis().displaySets().get(number);
      if (extension != null && extension.repeat() != null && extension.repeat() < 0) {
        problems.add(name + ": repeat is negative"); // NON-NLS
      }
      if (extension != null
          && extension.onlyWith() != null
          && !sets.contains(extension.onlyWith())) {
        problems.add(name + ": onlyWith names the unknown image set " + extension.onlyWith());
      }
      // the series a derivation is built from are used, even when no display set shows them
      WeasisExtensions.Derive derive = extension == null ? null : extension.derive();
      if (derive != null) {
        for (Integer source : new Integer[] {derive.imageSet(), derive.maskImageSet()}) {
          if (source != null && sets.contains(source)) {
            referenced.add(source);
          }
        }
      }
      if (extension != null && extension.remaining() && extension.repeat() == null) {
        problems.add(name + ": remaining needs repeat, the cells of a step"); // NON-NLS
      }
      WeasisExtensions.Fusion fusion =
          extension == null || extension.display() == null ? null : extension.display().fusion();
      if (fusion != null) {
        checkFusion(name, fusion, ds, sets, referenced, problems);
      }
    }
    for (int number : sets) {
      if (!referenced.contains(number)) {
        problems.add("image set " + number + " is shown by no display set"); // NON-NLS
      }
    }
    for (var entry : document.weasis().imageSets().entrySet()) {
      if (!sets.contains(entry.getKey())) {
        problems.add("selectors are given for the unknown image set " + entry.getKey()); // NON-NLS
      }
      for (FeatureSelector selector : entry.getValue().selectors()) {
        if (selector.usage() != FeatureSelector.Usage.PREFER
            && selector.values().isEmpty()
            && selector.prefer() == null) {
          problems.add(
              "image set "
                  + entry.getKey()
                  + ": a filter on "
                  + selector.feature().id()
                  + " has no value"); // NON-NLS
        }
      }
    }
    String partial = document.protocol().getPartialDataDisplayHandling();
    if (partial != null
        && !"MAINTAIN_LAYOUT".equalsIgnoreCase(partial) // NON-NLS
        && !"ADAPT_LAYOUT".equalsIgnoreCase(partial)) { // NON-NLS
      problems.add("partial data display handling " + partial + " is not a DICOM value");
    }
    document
        .weasis()
        .layouts()
        .forEach((group, grid) -> checkLayout(document, group, grid, problems));
    int cells = document.protocol().getDisplaySets().size();
    if (cells > 0 && HangingEngine.gridFor(cells) == null) {
      problems.add("no grid for " + cells + " cells"); // NON-NLS
    }
    return problems;
  }

  /**
   * What the positions of the image boxes say that is not followed: positions that describe no
   * grid, or another grid than the one the step names.
   */
  public static List<String> positionNotes(Document document) {
    List<String> notes = new ArrayList<>();
    Set<Integer> groups = new java.util.TreeSet<>();
    for (HPDisplaySet ds : document.protocol().getDisplaySets()) {
      groups.add(
          ds.getDisplaySetPresentationGroup() == null ? 1 : ds.getDisplaySetPresentationGroup());
    }
    for (int group : groups) {
      List<double[]> positions = ImageBoxPositions.positions(document.protocol(), group);
      if (positions.stream().allMatch(java.util.Objects::isNull)) {
        continue;
      }
      String where = "step " + group + ": the positions of the image boxes "; // NON-NLS
      Map<Integer, Integer> screens = ImageBoxPositions.screens(document.protocol(), group);
      if (!screens.isEmpty()) {
        // a step over several screens: each screen has its own grid, layouts names none of them
        new java.util.TreeSet<>(screens.values())
            .forEach(
                screen -> {
                  Set<Integer> on = new HashSet<>();
                  screens.forEach(
                      (number, rank) -> {
                        if (rank.equals(screen)) {
                          on.add(number);
                        }
                      });
                  if (ImageBoxPositions.grid(document.protocol(), on).isEmpty()) {
                    notes.add(
                        where
                            + "of the screen "
                            + screen
                            + " describe no grid in the order of the display sets, the grid of"
                            + " that screen does not follow them");
                  }
                });
        continue;
      }
      ComponentGrid described = ImageBoxPositions.grid(positions).orElse(null);
      ComponentGrid named = ImageBoxPositions.gridOf(document.weasis().layouts().get(group));
      if (described == null) {
        notes.add(
            where
                + "describe no grid in the order of the display sets, the grid of the step does"
                + " not follow them");
      } else if (named != null && !named.id().equals(described.id())) {
        notes.add(
            where
                + "describe the grid "
                + described.id()
                + ", layouts names "
                + named.id()
                + ", which is the one hung");
      }
    }
    return notes;
  }

  /** The grid of a step is one a viewer builds, for a step of the protocol, with enough cells. */
  private static void checkLayout(
      Document document, int group, String grid, List<String> problems) {
    long declared =
        document.protocol().getDisplaySets().stream()
            .filter(
                ds ->
                    ds.getDisplaySetPresentationGroup() != null
                        && ds.getDisplaySetPresentationGroup() == group)
            .count();
    String name = "layouts." + group; // NON-NLS
    if (declared == 0) {
      problems.add(name + ": no display set is in the presentation group " + group);
      return;
    }
    int cells;
    java.util.regex.Matcher plain = HangingPlanApplier.PLAIN_GRID.matcher(grid);
    if (plain.matches()) {
      int rows = Integer.parseInt(plain.group(1));
      int cols = Integer.parseInt(plain.group(2));
      if (rows < 1 || cols < 1 || rows > 8 || cols > 8) {
        problems.add(name + ": " + grid + " is not a grid of 1 to 8 rows and columns");
        return;
      }
      cells = rows * cols;
    } else {
      ComponentGrid parsed = ComponentGrid.parse(grid).orElse(null);
      if (parsed == null || !parsed.components().isEmpty()) {
        problems.add(
            name
                + ": "
                + grid
                + " is not a grid id (<rows>x<cols>, then _m<row>.<col>-<rows>x<cols> per merged"
                + " cell, _c<w>-<w>... and _r<w>-<w>...)");
        return;
      }
      cells = parsed.cellCount();
    }
    if (cells < declared) {
      problems.add(
          name + ": " + grid + " has " + cells + " cells for the " + declared + " of the step");
    }
  }

  /** A fused cell names a known overlay image set, which counts as shown, and its own base. */
  private static void checkFusion(
      String name,
      WeasisExtensions.Fusion fusion,
      HPDisplaySet displaySet,
      Set<Integer> sets,
      Set<Integer> referenced,
      List<String> problems) {
    if (fusion.overlay() == null) {
      problems.add(name + ": a fusion needs an overlay image set"); // NON-NLS
    } else if (!sets.contains(fusion.overlay())) {
      problems.add(name + ": fusion overlays the unknown image set " + fusion.overlay());
    } else {
      referenced.add(fusion.overlay());
    }
    HPImageSet own = displaySet.getImageSet();
    if (fusion.base() != null && own != null && fusion.base() != own.getImageSetNumber()) {
      problems.add(
          name + ": the fusion base is the image set of the display set, not " + fusion.base());
    }
  }

  public static String text(JsonObject report) {
    StringBuilder out = new StringBuilder();
    for (JsonObject p : report.getJsonArray("protocols").getValuesAs(JsonObject.class)) {
      List<String> errors = JsonUtil.getStringList(p, "errors"); // NON-NLS
      List<String> warnings = JsonUtil.getStringList(p, "warnings"); // NON-NLS
      out.append(p.getString("protocol", "?")) // NON-NLS
          .append(": ")
          .append(errors.isEmpty() ? "ok" : errors.size() + " error(s)") // NON-NLS
          .append('\n');
      errors.forEach(e -> out.append("  ").append(e).append('\n'));
      warnings.forEach(w -> out.append("  warning: ").append(w).append('\n')); // NON-NLS
    }
    return out.append(report.getInt("errors")).append(" error(s)").toString().stripTrailing();
  }
}
