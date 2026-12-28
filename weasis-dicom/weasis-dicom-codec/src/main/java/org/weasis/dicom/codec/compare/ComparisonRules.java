/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.codec.compare;

import jakarta.json.JsonArray;
import jakarta.json.JsonObject;
import jakarta.json.JsonString;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.VR;
import org.dcm4che3.util.TagUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.dicom.codec.compare.AttributePath.Step;

/**
 * The class and the topic of the attributes, from the resource {@code attribute-comparison.json}:
 * what is expected to differ, and what an attribute is about.
 */
public final class ComparisonRules {

  private static final Logger LOGGER = LoggerFactory.getLogger(ComparisonRules.class);
  private static final String RESOURCE = "/attribute-comparison.json"; // NON-NLS

  private record TopicRule(
      AttributeTopic topic, Set<String> keywords, Set<String> prefixes, Set<String> groups) {

    boolean matches(String keyword, String group) {
      return keywords.contains(keyword)
          || groups.contains(group)
          || prefixes.stream().anyMatch(keyword::startsWith);
    }
  }

  private static final class Holder {
    private static final ComparisonRules INSTANCE = new ComparisonRules(read());
  }

  private final Set<String> identifiers;
  private final Set<String> comparedUids;
  private final Set<String> comparedDates;
  private final Set<String> perImage;
  private final List<TopicRule> topics = new ArrayList<>();
  private final Set<String> patient;
  private final Set<String> patientOverTime;
  private final Set<String> study;

  private ComparisonRules(JsonObject json) {
    identifiers = strings(json, "identifiers"); // NON-NLS
    comparedUids = strings(json, "comparedUIDs"); // NON-NLS
    comparedDates = strings(json, "comparedDates"); // NON-NLS
    perImage = strings(json, "perImage"); // NON-NLS
    patient = strings(json, "patient"); // NON-NLS
    patientOverTime = strings(json, "patientOverTime"); // NON-NLS
    study = strings(json, "study"); // NON-NLS
    if (json.get("topics") instanceof JsonArray list) { // NON-NLS
      for (JsonObject rule : JsonUtil.objects(list)) {
        topics.add(
            new TopicRule(
                AttributeTopic.fromId(rule.getString("topic")), // NON-NLS
                strings(rule, "keywords"), // NON-NLS
                strings(rule, "prefixes"), // NON-NLS
                strings(rule, "groups"))); // NON-NLS
      }
    }
  }

  public static ComparisonRules getInstance() {
    return Holder.INSTANCE;
  }

  private static JsonObject read() {
    try (InputStream in = ComparisonRules.class.getResourceAsStream(RESOURCE)) {
      if (in != null) {
        return JsonUtil.readObject(in.readAllBytes());
      }
    } catch (IOException | RuntimeException e) {
      LOGGER.error("Cannot read {}", RESOURCE, e);
    }
    return JsonUtil.createObjectBuilder().build();
  }

  private static Set<String> strings(JsonObject json, String key) {
    Set<String> set = new LinkedHashSet<>();
    if (json.get(key) instanceof JsonArray list) {
      list.getValuesAs(JsonString.class).forEach(s -> set.add(s.getString()));
    }
    return Collections.unmodifiableSet(set);
  }

  /**
   * Why an attribute may differ.
   *
   * @param sameStudy whether both sides belong to one study: they should then share their frame of
   *     reference, and a difference is worth showing
   */
  DifferenceClass classOf(AttributePath path, VR vr, boolean sameStudy) {
    Step leaf = path.leaf();
    if (path.isPrivate()) {
      return DifferenceClass.PRIVATE;
    }
    String keyword = leaf.keyword();
    if (TagUtils.isFileMetaInformation(leaf.tag())) {
      return leaf.tag() == Tag.TransferSyntaxUID ? DifferenceClass.SETTING : DifferenceClass.FILE;
    }
    if (perImage.contains(keyword)) {
      return DifferenceClass.PER_IMAGE;
    }
    if (identifiers.contains(keyword)) {
      return DifferenceClass.IDENTIFIER;
    }
    if (vr == VR.UI) {
      boolean compared = comparedUids.contains(keyword);
      return compared && (sameStudy || leaf.tag() != Tag.FrameOfReferenceUID)
          ? DifferenceClass.SETTING
          : DifferenceClass.IDENTIFIER;
    }
    if ((vr == VR.DA || vr == VR.TM || vr == VR.DT) && !comparedDates.contains(keyword)) {
      return DifferenceClass.DATE_TIME;
    }
    return DifferenceClass.SETTING;
  }

  /** Why an attribute varies inside a series. */
  public DifferenceClass classOf(AttributeVariation variation) {
    DifferenceClass type = classOf(variation.path(), variation.vr(), true);
    return type == DifferenceClass.SETTING && variation.isRounding()
        ? DifferenceClass.ROUNDING
        : type;
  }

  /** What an attribute is about: a nested one follows the sequence it stands in. */
  public AttributeTopic topicOf(AttributePath path) {
    Step root = path.root();
    if (path.isPrivate()) {
      return AttributeTopic.OTHER;
    }
    String keyword = root.keyword();
    String group = "%04X".formatted(TagUtils.groupNumber(root.tag())); // NON-NLS
    return topics.stream()
        .filter(rule -> rule.matches(keyword, group))
        .findFirst()
        .map(TopicRule::topic)
        .orElse(AttributeTopic.OTHER);
  }

  /** The attributes that identify a patient. */
  public Set<String> patientKeywords() {
    return patient;
  }

  /** The attributes of a patient that change with time. */
  public Set<String> patientOverTimeKeywords() {
    return patientOverTime;
  }

  /** The attributes that tell how and where a study was made. */
  public Set<String> studyKeywords() {
    return study;
  }
}
