/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.codec;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import org.weasis.core.api.gui.util.Filter;

/**
 * The filter of a view that shows one phase of a dynamic series: the view scrolls through the
 * slices of that phase, and changes phase by taking the filter of another one. It carries the other
 * filter of the view, the one of a Key Object selection, so both hold together.
 */
public final class PhaseFilter extends Filter<DicomImageElement> {

  private final TimeAxis axis;
  private final int phase;
  private final Filter<DicomImageElement> inner;
  private final Set<DicomImageElement> images;

  /**
   * @param axis the time axis of the series
   * @param phase the 1-based phase shown, clamped to the axis
   * @param inner another filter the images have to pass, null for none
   */
  public PhaseFilter(TimeAxis axis, int phase, Filter<DicomImageElement> inner) {
    this.axis = axis;
    this.phase = Math.clamp(phase, 1, axis.size());
    this.inner = inner instanceof PhaseFilter other ? other.inner : inner;
    Set<DicomImageElement> set = Collections.newSetFromMap(new IdentityHashMap<>());
    set.addAll(axis.phase(this.phase).images());
    this.images = set;
  }

  public TimeAxis axis() {
    return axis;
  }

  /** The 1-based phase shown. */
  public int phase() {
    return phase;
  }

  /** The other filter of the view, null for none. */
  public Filter<DicomImageElement> inner() {
    return inner;
  }

  /** The same phase with another inner filter. */
  public PhaseFilter with(Filter<DicomImageElement> other) {
    return new PhaseFilter(axis, phase, other);
  }

  @Override
  public boolean passes(DicomImageElement item) {
    return images.contains(item) && (inner == null || inner.passes(item));
  }

  /** The filter of a view without its phase: what a Key Object selection set, or null. */
  @SuppressWarnings("unchecked")
  public static Filter<DicomImageElement> innerOf(Object filter) {
    if (filter instanceof PhaseFilter phaseFilter) {
      return phaseFilter.inner;
    }
    return filter instanceof Filter<?> other ? (Filter<DicomImageElement>) other : null;
  }
}
