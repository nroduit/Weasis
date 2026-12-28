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

import java.util.BitSet;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;
import org.dcm4che3.data.VR;

/**
 * The values of an attribute over the objects of a series.
 *
 * @param path where the attribute is
 * @param vr its value representation
 * @param objects the number of objects of the series
 * @param values the distinct values with the objects that hold each one, the first ones only when
 *     {@code more}
 * @param missing the objects without the attribute
 * @param more true when there are more distinct values than {@code values} holds
 * @param range what the numbers span, null when the attribute is not a single number everywhere
 */
public record AttributeVariation(
    AttributePath path,
    VR vr,
    int objects,
    List<ValueCount> values,
    BitSet missing,
    boolean more,
    Range range)
    implements Content {

  /** The share of the objects that must agree for the others to be called odd. */
  static final double MAIN_SHARE = 0.9;

  /** Below this number of objects no one is odd, the attribute only varies. */
  static final int MIN_OBJECTS = 5;

  /** A distinct value and the ranks, from 0, of the objects that hold it. */
  public record ValueCount(ElementValue value, BitSet objects) {
    public int count() {
      return objects.cardinality();
    }
  }

  /**
   * What the numbers of a series span.
   *
   * @param step the distance between the sorted values, 0 when it is not regular
   */
  public record Range(double min, double max, double step) {}

  /** One value in every object. */
  public boolean isConstant() {
    return values.size() == 1 && !more && missing.isEmpty();
  }

  /** The value most objects hold. */
  public ValueCount mainValue() {
    return values.stream().max(Comparator.comparingInt(ValueCount::count)).orElseThrow();
  }

  /**
   * The objects that depart from nearly all the others, empty when there is no such majority. An
   * object without the attribute counts as one with another value.
   */
  public BitSet oddObjects() {
    BitSet odd = new BitSet();
    if (isConstant() || objects < MIN_OBJECTS) {
      return odd;
    }
    BitSet main = mainValue().objects();
    if (missing.cardinality() > main.cardinality()) {
      main = missing;
    }
    BitSet read = readObjects();
    int others = read.cardinality() - main.cardinality();
    // a single departure is odd in a small series, where 90 % would leave no room for it
    if (others <= Math.max(1, (int) Math.floor(objects * (1 - MAIN_SHARE) + 1e-9))) {
      odd.or(read);
      odd.andNot(main);
    }
    return odd;
  }

  /** The objects whose header was read; their value may be out of {@code values}. */
  private BitSet readObjects() {
    BitSet read = (BitSet) missing.clone();
    values.forEach(v -> read.or(v.objects()));
    if (more) {
      read.set(0, objects);
    }
    return read;
  }

  /** The number of distinct values known, the absence of the attribute not included. */
  public int distinct() {
    return values.size();
  }

  /** Whether the summary of another series says the same. */
  boolean sameSummary(AttributeVariation other) {
    if (missing.isEmpty() != other.missing.isEmpty()) {
      return false;
    }
    if (range != null && other.range != null) {
      return close(range.min(), other.range.min())
          && close(range.max(), other.range.max())
          && close(range.step(), other.range.step());
    }
    return more == other.more
        && (more
            || values.stream()
                .map(v -> v.value().key())
                .collect(Collectors.toSet())
                .equals(
                    other.values.stream().map(v -> v.value().key()).collect(Collectors.toSet())));
  }

  private static boolean close(double a, double b) {
    return Math.abs(a - b)
        <= ElementValue.ROUNDING * Math.max(1, Math.max(Math.abs(a), Math.abs(b)));
  }

  /** Whether the values, all known, are numbers that differ only by their rounding. */
  boolean isRounding() {
    ElementValue first = mainValue().value();
    return !more
        && missing.isEmpty()
        && values.size() > 1
        && values.stream().allMatch(v -> v.value().isRoundingOf(first));
  }
}
