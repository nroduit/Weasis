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
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeSet;
import java.util.function.Function;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Sequence;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.VR;
import org.weasis.dicom.codec.compare.AttributePath.Step;
import org.weasis.dicom.codec.compare.ElementMap.Located;

/**
 * Compares the headers of two objects element by element. The items of the sequences are matched by
 * their code or by the object they refer to before their rank, so that an item added first does not
 * make all the others different.
 */
public final class AttributeComparator {

  private record ItemPair(String name, Attributes reference, Attributes compared) {}

  private final ComparisonRules rules = ComparisonRules.getInstance();
  private final List<AttributeDifference> result = new ArrayList<>();
  private final boolean sameStudy;

  private AttributeComparator(boolean sameStudy) {
    this.sameStudy = sameStudy;
  }

  /** Every attribute of the two objects, the equal ones included, in the order of the tags. */
  public static List<AttributeDifference> compare(ObjectHeader reference, ObjectHeader compared) {
    AttributeComparator comparator = new AttributeComparator(reference.isSameStudy(compared));
    comparator.compare(List.of(), ElementMap.of(reference), ElementMap.of(compared));
    return List.copyOf(comparator.result);
  }

  private void compare(
      List<Step> parents, SortedMap<Step, Located> reference, SortedMap<Step, Located> compared) {
    Set<Step> steps = new TreeSet<>(reference.keySet());
    steps.addAll(compared.keySet());
    for (Step step : steps) {
      Located a = reference.get(step);
      Located b = compared.get(step);
      Sequence itemsA = a == null ? null : a.sequence();
      Sequence itemsB = b == null ? null : b.sequence();
      if (hasItems(itemsA) || hasItems(itemsB)) {
        for (ItemPair pair : pairs(itemsA, itemsB)) {
          List<Step> path = new ArrayList<>(parents);
          path.add(step.inItem(pair.name()));
          compare(path, elements(pair.reference()), elements(pair.compared()));
        }
      } else {
        result.add(
            difference(
                AttributePath.child(parents, step),
                a == null ? null : a.value(),
                b == null ? null : b.value()));
      }
    }
  }

  private static boolean hasItems(Sequence sequence) {
    return sequence != null && !sequence.isEmpty();
  }

  private static SortedMap<Step, Located> elements(Attributes item) {
    return ElementMap.of(item == null ? new Attributes(0) : item);
  }

  private AttributeDifference difference(AttributePath path, ElementValue a, ElementValue b) {
    return difference(rules, path, a, b, sameStudy);
  }

  static AttributeDifference difference(
      ComparisonRules rules, AttributePath path, ElementValue a, ElementValue b, boolean same) {
    VR vr = a == null ? b.vr() : a.vr();
    DifferenceState state = stateOf(a, b);
    DifferenceClass type = rules.classOf(path, vr, same);
    if (state == DifferenceState.DIFFERENT && a.isRoundingOf(b)) {
      type = type == DifferenceClass.SETTING ? DifferenceClass.ROUNDING : type;
    }
    return new AttributeDifference(path, vr, state, a, b, type, rules.topicOf(path));
  }

  private static DifferenceState stateOf(ElementValue a, ElementValue b) {
    if (a == null) {
      return DifferenceState.ONLY_COMPARED;
    }
    if (b == null) {
      return DifferenceState.ONLY_REFERENCE;
    }
    if (a.sameAs(b)) {
      return DifferenceState.EQUAL;
    }
    return a.isEmpty() || b.isEmpty() ? DifferenceState.EMPTY : DifferenceState.DIFFERENT;
  }

  private static List<ItemPair> pairs(Sequence reference, Sequence compared) {
    List<Attributes> a = reference == null ? List.of() : reference;
    List<Attributes> b = compared == null ? List.of() : compared;
    // one item on each side is the same thing with another value, whatever names it
    if (a.size() > 1 || b.size() > 1) {
      List<ItemPair> byCode = pairs(a, b, ElementMap::codeOf);
      if (byCode != null) {
        return byCode;
      }
      List<ItemPair> byReference =
          pairs(a, b, item -> item.getString(Tag.ReferencedSOPInstanceUID));
      if (byReference != null) {
        return byReference;
      }
    }
    List<ItemPair> pairs = new ArrayList<>();
    for (int i = 0; i < Math.max(a.size(), b.size()); i++) {
      pairs.add(
          new ItemPair(
              String.valueOf(i + 1),
              i < a.size() ? a.get(i) : null,
              i < b.size() ? b.get(i) : null));
    }
    return pairs;
  }

  /** The items matched by a name, null when an item has none or shares it with another one. */
  private static List<ItemPair> pairs(
      List<Attributes> a, List<Attributes> b, Function<Attributes, String> naming) {
    List<String> namesA = names(a, naming);
    List<String> namesB = names(b, naming);
    if (namesA == null || namesB == null) {
      return null; // NOSONAR no matching, not an empty one
    }
    List<ItemPair> pairs = new ArrayList<>();
    for (int i = 0; i < a.size(); i++) {
      int j = namesB.indexOf(namesA.get(i));
      pairs.add(new ItemPair(namesA.get(i), a.get(i), j < 0 ? null : b.get(j)));
    }
    for (int j = 0; j < b.size(); j++) {
      if (!namesA.contains(namesB.get(j))) {
        pairs.add(new ItemPair(namesB.get(j), null, b.get(j)));
      }
    }
    return pairs;
  }

  private static List<String> names(List<Attributes> items, Function<Attributes, String> naming) {
    List<String> names = items.stream().map(naming).toList();
    return names.contains(null) || new HashSet<>(names).size() != names.size()
        ? null // NOSONAR no names, not an empty list
        : names;
  }
}
