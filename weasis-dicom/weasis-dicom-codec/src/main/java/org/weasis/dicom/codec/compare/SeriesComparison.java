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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import org.dcm4che3.data.VR;

/**
 * Two series compared by what is constant in each of them, which is how they were acquired.
 *
 * @param settings the attributes with one value in each series, or in one series only, the equal
 *     ones included
 * @param mixed the attributes with one value in one series and several in the other
 * @param varying the attributes with several values in both series, when they do not span the same
 * @param sameStudy whether both series belong to one study
 */
public record SeriesComparison(
    List<AttributeDifference> settings,
    List<AttributeDifference> mixed,
    List<AttributeDifference> varying,
    boolean sameStudy) {

  public static SeriesComparison of(SeriesProfile reference, SeriesProfile compared) {
    return of(reference, compared, _ -> true);
  }

  /** The comparison of the attributes a filter keeps. */
  static SeriesComparison of(
      SeriesProfile reference, SeriesProfile compared, Predicate<AttributePath> filter) {
    ComparisonRules rules = ComparisonRules.getInstance();
    boolean same = reference.isSameStudy(compared);
    List<AttributeDifference> settings = new ArrayList<>();
    List<AttributeDifference> mixed = new ArrayList<>();
    List<AttributeDifference> varying = new ArrayList<>();
    for (AttributePath path : paths(reference, compared, filter)) {
      AttributeVariation a = reference.get(path);
      AttributeVariation b = compared.get(path);
      if (isSingle(a) && isSingle(b)) {
        settings.add(AttributeComparator.difference(rules, path, valueOf(a), valueOf(b), same));
        continue;
      }
      if (a != null && b != null && !a.isConstant() && !b.isConstant() && a.sameSummary(b)) {
        continue;
      }
      VR vr = a == null ? b.vr() : a.vr();
      AttributeDifference difference =
          new AttributeDifference(
              path,
              vr,
              stateOf(a, b),
              isSingle(a) ? valueOf(a) : a,
              isSingle(b) ? valueOf(b) : b,
              rules.classOf(path, vr, same),
              rules.topicOf(path));
      (isSingle(a) || isSingle(b) ? mixed : varying).add(difference);
    }
    return new SeriesComparison(
        List.copyOf(settings), List.copyOf(mixed), List.copyOf(varying), same);
  }

  /** The paths of both series, those of the compared one alone beside their neighbors. */
  private static Set<AttributePath> paths(
      SeriesProfile reference, SeriesProfile compared, Predicate<AttributePath> filter) {
    Set<AttributePath> paths = new LinkedHashSet<>();
    reference.attributes().stream()
        .map(AttributeVariation::path)
        .filter(filter)
        .forEach(paths::add);
    compared.attributes().stream().map(AttributeVariation::path).filter(filter).forEach(paths::add);
    return paths;
  }

  /** One value in the whole series, or none at all. */
  private static boolean isSingle(AttributeVariation variation) {
    return variation == null || variation.isConstant();
  }

  private static ElementValue valueOf(AttributeVariation variation) {
    return variation == null ? null : variation.mainValue().value();
  }

  private static DifferenceState stateOf(AttributeVariation a, AttributeVariation b) {
    if (a == null) {
      return DifferenceState.ONLY_COMPARED;
    }
    return b == null ? DifferenceState.ONLY_REFERENCE : DifferenceState.DIFFERENT;
  }
}
