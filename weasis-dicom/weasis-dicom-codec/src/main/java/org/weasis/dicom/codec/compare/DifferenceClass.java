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

import java.util.Locale;

/** Why two objects differ on an attribute: a setting, or something that always differs. */
public enum DifferenceClass {
  /** What a reader looks for: everything the other classes do not take. */
  SETTING,
  IDENTIFIER,
  DATE_TIME,
  /** What changes from an image to the next one in any series. */
  PER_IMAGE,
  PRIVATE,
  /** The way the file is written. */
  FILE,
  /** Two numbers equal but for their rounding. */
  ROUNDING;

  /** Whether the differences of the class are only counted, unless they are asked for. */
  public boolean isFoldedByDefault(ComparisonScope scope) {
    return switch (this) {
      case SETTING -> false;
      case PER_IMAGE -> scope != ComparisonScope.OBJECTS;
      default -> true;
    };
  }

  /** The name in the commands and in the settings. */
  public String id() {
    return name().toLowerCase(Locale.ROOT).replace('_', '-');
  }
}
