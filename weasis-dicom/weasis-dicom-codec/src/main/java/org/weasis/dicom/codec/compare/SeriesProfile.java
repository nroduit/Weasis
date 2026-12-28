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
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SequencedMap;
import java.util.SortedMap;
import java.util.TreeMap;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Sequence;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.VR;
import org.weasis.dicom.codec.compare.AttributePath.Step;
import org.weasis.dicom.codec.compare.AttributeVariation.Range;
import org.weasis.dicom.codec.compare.AttributeVariation.ValueCount;
import org.weasis.dicom.codec.compare.ElementMap.Located;

/**
 * What the objects of a series have in common and what changes from one to the next, attribute by
 * attribute.
 */
public final class SeriesProfile {

  /** The distinct values kept for an attribute; beyond, only the span of the numbers is known. */
  static final int MAX_VALUES = 64;

  private final int objects;
  private final int unread;
  private final String studyUid;
  private final SequencedMap<AttributePath, AttributeVariation> attributes;

  private SeriesProfile(
      int objects,
      int unread,
      String studyUid,
      SequencedMap<AttributePath, AttributeVariation> attributes) {
    this.objects = objects;
    this.unread = unread;
    this.studyUid = studyUid;
    this.attributes = attributes;
  }

  /** The number of objects of the series, each frame of a multi-frame object being one. */
  public int objects() {
    return objects;
  }

  /** The objects whose header could not be read: they take no part in the profile. */
  public int unread() {
    return unread;
  }

  /** Every attribute found in at least one object, in the order of the tags. */
  public Collection<AttributeVariation> attributes() {
    return attributes.sequencedValues();
  }

  AttributeVariation get(AttributePath path) {
    return attributes.get(path);
  }

  boolean isSameStudy(SeriesProfile other) {
    return studyUid != null && studyUid.equals(other.studyUid);
  }

  public List<AttributeVariation> constant() {
    return attributes().stream().filter(AttributeVariation::isConstant).toList();
  }

  /** The attributes with several values, those with odd objects left out. */
  public List<AttributeVariation> varying() {
    return attributes().stream().filter(a -> !a.isConstant() && a.oddObjects().isEmpty()).toList();
  }

  /** The attributes nearly all the objects agree on. */
  public List<AttributeVariation> odd() {
    return attributes().stream().filter(a -> !a.oddObjects().isEmpty()).toList();
  }

  /** Accumulates the objects of a series one at a time: no header is kept. */
  public static final class Builder {
    private final Map<AttributePath, Values> values = new LinkedHashMap<>();
    private final BitSet unread = new BitSet();
    private int objects;
    private String studyUid;

    public Builder add(ObjectHeader header) {
      if (studyUid == null) {
        studyUid = header.dataset().getString(Tag.StudyInstanceUID);
      }
      add(List.of(), ElementMap.of(header));
      objects++;
      return this;
    }

    /** Counts an object that cannot be read, so that the others keep their rank. */
    void skip() {
      unread.set(objects);
      objects++;
    }

    private void add(List<Step> parents, SortedMap<Step, Located> elements) {
      for (var element : elements.entrySet()) {
        Sequence items = element.getValue().sequence();
        if (items == null || items.isEmpty()) {
          values
              .computeIfAbsent(AttributePath.child(parents, element.getKey()), _ -> new Values())
              .add(element.getValue().value(), objects);
          continue;
        }
        List<String> names = ElementMap.itemNames(items);
        for (int i = 0; i < items.size(); i++) {
          List<Step> path = new ArrayList<>(parents);
          path.add(element.getKey().inItem(names.get(i)));
          Attributes item = items.get(i);
          add(path, ElementMap.of(item));
        }
      }
    }

    public SeriesProfile build() {
      // an attribute the first object does not have was met later: back to the order of the tags
      SequencedMap<AttributePath, AttributeVariation> sorted = new TreeMap<>(Builder::order);
      values.forEach((path, v) -> sorted.put(path, v.toVariation(path, objects, unread)));
      return new SeriesProfile(
          objects, unread.cardinality(), studyUid, new LinkedHashMap<>(sorted));
    }

    private static int order(AttributePath a, AttributePath b) {
      int common = Math.min(a.steps().size(), b.steps().size());
      for (int i = 0; i < common; i++) {
        int order = a.steps().get(i).compareTo(b.steps().get(i));
        if (order != 0) {
          return order;
        }
      }
      return Integer.compare(a.steps().size(), b.steps().size());
    }
  }

  /** The values of one attribute while the objects are read. */
  private static final class Values {
    private final Map<String, ValueCount> byKey = new LinkedHashMap<>();
    private final BitSet present = new BitSet();
    private double[] numbers = new double[16];
    private int count;
    private boolean numeric = true;
    private boolean more;
    private VR vr;

    void add(ElementValue value, int object) {
      vr = vr == null ? value.vr() : vr;
      present.set(object);
      ValueCount known = byKey.get(value.key());
      if (known != null) {
        known.objects().set(object);
      } else if (byKey.size() < MAX_VALUES) {
        BitSet objects = new BitSet();
        objects.set(object);
        byKey.put(value.key(), new ValueCount(value, objects));
      } else {
        more = true;
      }
      double number = numeric ? value.number() : Double.NaN;
      if (Double.isNaN(number)) {
        numeric = false;
        numbers = null;
      } else {
        if (count == numbers.length) {
          numbers = Arrays.copyOf(numbers, count * 2);
        }
        numbers[count++] = number;
      }
    }

    AttributeVariation toVariation(AttributePath path, int objects, BitSet unread) {
      BitSet missing = new BitSet();
      missing.set(0, objects);
      missing.andNot(present);
      missing.andNot(unread);
      return new AttributeVariation(
          path,
          vr,
          objects,
          List.copyOf(byKey.values()),
          missing,
          more,
          numeric && byKey.size() > 1 ? range() : null);
    }

    private Range range() {
      double[] sorted = Arrays.stream(numbers, 0, count).distinct().sorted().toArray();
      double min = sorted[0];
      double max = sorted[sorted.length - 1];
      double step = 0;
      if (sorted.length > 2) {
        step = (max - min) / (sorted.length - 1);
        for (int i = 1; i < sorted.length; i++) {
          if (Math.abs(sorted[i] - sorted[i - 1] - step) > 1e-3 * step) {
            step = 0;
            break;
          }
        }
      }
      return new Range(min, max, step);
    }
  }
}
