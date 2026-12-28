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

/** How an attribute stands on the two sides of a comparison. */
public enum DifferenceState {
  EQUAL("="),
  DIFFERENT("≠"),
  ONLY_REFERENCE("−"),
  ONLY_COMPARED("+"),
  /** Present on both sides, without a value on one of them. */
  EMPTY("∅");

  private final String marker;

  DifferenceState(String marker) {
    this.marker = marker;
  }

  /** The sign that tells the state without a color. */
  public String marker() {
    return marker;
  }
}
