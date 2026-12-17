/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.codec.utils;

import jakarta.json.JsonArray;
import jakarta.json.JsonObject;
import jakarta.json.JsonString;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.VR;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.util.JsonUtil;

/**
 * The coded values of a Key Object Selection Document (PS3.16 TID 2010): the document titles of CID
 * 7010 with the context groups it includes, and the Document Title Modifier groups CID 7011 and CID
 * 7012. The values are read from the resource {@code keyObjectCodes.json}; the concept names the
 * template itself fixes are constants.
 */
public final class KeyObjectCodes {

  private static final Logger LOGGER = LoggerFactory.getLogger(KeyObjectCodes.class);

  static final String RESOURCE = "keyObjectCodes.json"; // NON-NLS

  /** Context group of the document titles. */
  public static final String TITLE_GROUP = "7010";

  /** Concept name of a Document Title Modifier content item (TID 2010). */
  public static final Code DOCUMENT_TITLE_MODIFIER =
      new Code("DCM", "113011", "Document Title Modifier", null, null); // NON-NLS

  /** Concept name of the Key Object Description content item (TID 2010). */
  public static final Code KEY_OBJECT_DESCRIPTION =
      new Code("DCM", "113012", "Key Object Description", null, null); // NON-NLS

  /** The default document title, written by the key object toolbar. */
  public static final Code OF_INTEREST =
      new Code("DCM", "113000", "Of Interest", TITLE_GROUP, null); // NON-NLS

  /**
   * The context group the Document Title Modifier of a title is taken from, and whether TID 2010
   * makes it mandatory for that title.
   */
  public record Modifier(String group, boolean required) {
    public Modifier {
      Objects.requireNonNull(group);
    }
  }

  /**
   * A coded value: coding scheme, code value and code meaning, with the context group it belongs to
   * and, for a document title, the modifier it takes.
   */
  public record Code(String scheme, String value, String meaning, String group, Modifier modifier) {
    public Code {
      Objects.requireNonNull(scheme);
      Objects.requireNonNull(value);
      Objects.requireNonNull(meaning);
    }

    /** The item of a Code Sequence (PS3.3 8.8). */
    public Attributes toCodeItem() {
      Attributes item = new Attributes(3);
      item.setString(Tag.CodeValue, VR.SH, value);
      item.setString(Tag.CodingSchemeDesignator, VR.SH, scheme);
      item.setString(Tag.CodeMeaning, VR.LO, meaning);
      return item;
    }
  }

  private static volatile KeyObjectCodes builtIn; // NOSONAR double-checked locking

  private final Map<String, List<Code>> groups;
  private final Map<String, List<String>> includes;
  private final List<Code> titles;

  private KeyObjectCodes(Map<String, List<Code>> groups, Map<String, List<String>> includes) {
    this.groups = groups;
    this.includes = includes;
    this.titles = List.copyOf(expand(TITLE_GROUP));
  }

  /** The codes of the resource shipped with Weasis; empty when the resource cannot be read. */
  public static KeyObjectCodes builtIn() {
    KeyObjectCodes codes = builtIn;
    if (codes == null) {
      synchronized (KeyObjectCodes.class) {
        codes = builtIn;
        if (codes == null) {
          codes = load();
          builtIn = codes;
        }
      }
    }
    return codes;
  }

  private static KeyObjectCodes load() {
    try (InputStream in = KeyObjectCodes.class.getResourceAsStream("/" + RESOURCE)) {
      if (in != null) {
        return read(JsonUtil.readObject(in.readAllBytes()));
      }
      LOGGER.error("Missing the built-in {}", RESOURCE);
    } catch (IOException | RuntimeException e) {
      LOGGER.error("Cannot read the built-in {}", RESOURCE, e);
    }
    return new KeyObjectCodes(Map.of(), Map.of());
  }

  /** Reads the codes from a document shaped as {@code keyObjectCodes.json}. */
  static KeyObjectCodes read(JsonObject doc) {
    String defaultScheme = doc.getString("scheme", "DCM"); // NON-NLS
    Map<String, List<Code>> groups = new LinkedHashMap<>();
    Map<String, List<String>> includes = new LinkedHashMap<>();
    for (JsonObject group : objects(doc, "groups")) { // NON-NLS
      String cid = group.getString("cid"); // NON-NLS
      List<Code> codes = new ArrayList<>();
      for (JsonObject code : objects(group, "codes")) { // NON-NLS
        codes.add(
            new Code(
                code.getString("scheme", defaultScheme), // NON-NLS
                code.getString("value"), // NON-NLS
                code.getString("meaning"), // NON-NLS
                cid,
                modifier(code.getJsonObject("modifier")))); // NON-NLS
      }
      groups.put(cid, List.copyOf(codes));
      JsonArray included = group.getJsonArray("includes"); // NON-NLS
      if (included != null) {
        includes.put(cid, included.getValuesAs(JsonString::getString));
      }
    }
    return new KeyObjectCodes(Map.copyOf(groups), Map.copyOf(includes));
  }

  private static Modifier modifier(JsonObject json) {
    if (json == null) {
      return null;
    }
    return new Modifier(json.getString("cid"), json.getBoolean("required", false)); // NON-NLS
  }

  private static List<JsonObject> objects(JsonObject parent, String name) {
    JsonArray array = parent.getJsonArray(name);
    return array == null ? List.of() : JsonUtil.objects(array);
  }

  /** The codes of a context group and of the groups it includes, in the order of the resource. */
  private List<Code> expand(String cid) {
    List<Code> list = new ArrayList<>(groups.getOrDefault(cid, List.of()));
    for (String included : includes.getOrDefault(cid, List.of())) {
      list.addAll(expand(included));
    }
    return list;
  }

  /** Every document title of CID 7010, the included context groups expanded. */
  public List<Code> titles() {
    return titles;
  }

  /**
   * The codes of a context group, the groups it includes expanded; an unknown group has no code.
   */
  public List<Code> group(String cid) {
    return TITLE_GROUP.equals(cid) ? titles : List.copyOf(expand(cid));
  }

  /** A document title, by its code value or by its code meaning (case ignored). */
  public Optional<Code> title(String valueOrMeaning) {
    return find(titles, valueOrMeaning);
  }

  /**
   * A Document Title Modifier of a title, by its code value or meaning, taken from the context
   * group the title names; empty when the title takes no coded modifier or the value is not in its
   * group.
   */
  public Optional<Code> modifier(Code title, String valueOrMeaning) {
    if (title == null || title.modifier() == null) {
      return Optional.empty();
    }
    return find(group(title.modifier().group()), valueOrMeaning);
  }

  private static Optional<Code> find(List<Code> codes, String valueOrMeaning) {
    if (valueOrMeaning == null || valueOrMeaning.isBlank()) {
      return Optional.empty();
    }
    String key = valueOrMeaning.trim();
    for (Code code : codes) {
      if (code.value().equals(key)) {
        return Optional.of(code);
      }
    }
    String meaning = key.toLowerCase(Locale.ROOT);
    for (Code code : codes) {
      if (code.meaning().toLowerCase(Locale.ROOT).equals(meaning)) {
        return Optional.of(code);
      }
    }
    return Optional.empty();
  }
}
