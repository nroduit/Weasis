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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.ElementDictionary;
import org.dcm4che3.data.Sequence;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.VR;
import org.weasis.dicom.codec.compare.AttributePath.Step;

/**
 * How the identity of one patient is written across the studies.
 *
 * @param rows one row per patient attribute found in at least one study
 */
public record PatientConsistency(List<Row> rows) {

  /** How the values of an attribute agree. */
  public enum Agreement {
    SAME,
    /** The same value written in another way: case, spaces, empty name components. */
    WRITING,
    /** The attribute has no value in some of the studies, and agrees in the others. */
    MISSING,
    DIFFERENT,
    /** An attribute that changes with time (age, weight): its values are told, not judged. */
    OVER_TIME
  }

  /**
   * The attributes of a patient as one object writes them.
   *
   * @param studyUid the study of the object
   * @param dataset the header of the object
   */
  public record Source(String studyUid, Attributes dataset) {}

  /** A distinct value, null when the attribute is absent or empty, and the studies that hold it. */
  public record ValueInStudies(ElementValue value, Set<String> studyUids) {}

  public record Row(AttributePath path, Agreement agreement, List<ValueInStudies> values) {}

  /** Compares the patient attributes of objects of several studies. */
  public static PatientConsistency of(List<Source> sources) {
    ComparisonRules rules = ComparisonRules.getInstance();
    List<Row> rows = new ArrayList<>();
    rules.patientKeywords().forEach(k -> addRow(rows, sources, k, false));
    rules.patientOverTimeKeywords().forEach(k -> addRow(rows, sources, k, true));
    return new PatientConsistency(List.copyOf(rows));
  }

  private static void addRow(
      List<Row> rows, List<Source> sources, String keyword, boolean overTime) {
    int tag = ElementDictionary.getStandardElementDictionary().tagForKeyword(keyword);
    Map<String, ValueInStudies> values = new LinkedHashMap<>();
    for (Source source : sources) {
      ElementValue value = read(source.dataset(), tag);
      values
          .computeIfAbsent(
              value == null ? "" : value.key(),
              _ -> new ValueInStudies(value, new LinkedHashSet<>()))
          .studyUids()
          .add(source.studyUid());
    }
    List<ValueInStudies> list = List.copyOf(values.values());
    if (list.stream().anyMatch(v -> v.value() != null)) {
      AttributePath path = new AttributePath(List.of(Step.of(tag, null)));
      rows.add(new Row(path, overTime ? overTime(list) : agreement(list), list));
    }
  }

  private static ElementValue read(Attributes dataset, int tag) {
    if (!dataset.contains(tag)) {
      return null;
    }
    Sequence items = dataset.getSequence(tag);
    ElementValue value =
        items == null
            ? ElementValue.read(dataset, tag, null)
            // the other identifiers are a set: their order says nothing
            : ElementValue.of(
                VR.LO,
                items.stream().map(PatientConsistency::identifier).sorted().toArray(String[]::new));
    return value.isEmpty() ? null : value;
  }

  private static String identifier(Attributes item) {
    String issuer = item.getString(Tag.IssuerOfPatientID, "");
    String id = item.getString(Tag.PatientID, "");
    return issuer.isEmpty() ? id : id + " (" + issuer + ")";
  }

  private static Agreement overTime(List<ValueInStudies> values) {
    return values.size() == 1 ? Agreement.SAME : Agreement.OVER_TIME;
  }

  private static Agreement agreement(List<ValueInStudies> values) {
    if (values.size() == 1) {
      return Agreement.SAME;
    }
    List<ElementValue> present =
        values.stream().map(ValueInStudies::value).filter(Objects::nonNull).toList();
    if (present.size() == 1) {
      return Agreement.MISSING;
    }
    return present.stream().map(v -> plainWriting(v.text())).distinct().count() == 1
        ? Agreement.WRITING
        : Agreement.DIFFERENT;
  }

  /** A name or an identifier without what is only a way of writing it. */
  public static String plainWriting(String text) {
    return text == null
        ? ""
        : ElementValue.of(VR.PN, text)
            .key()
            .toUpperCase(Locale.ROOT)
            .replaceAll("\\s+", " ")
            .replaceAll(" ?\\^ ?", "^")
            .replaceAll("[ ,]+", " ")
            .strip();
  }

  /** Whether every attribute is written the same way in all the studies. */
  public boolean isConsistent() {
    return rows.stream()
        .allMatch(r -> r.agreement() == Agreement.SAME || r.agreement() == Agreement.OVER_TIME);
  }
}
