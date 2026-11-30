/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.wave;

/**
 * A formula correcting the QT interval for the heart rate. All four are listed with the intervals;
 * the reference one comes first and is the one a report carries.
 */
public enum QtcFormula {
  BAZETT("Bazett"), // NON-NLS
  FRIDERICIA("Fridericia"), // NON-NLS
  FRAMINGHAM("Framingham"), // NON-NLS
  HODGES("Hodges"); // NON-NLS

  private final String label;

  QtcFormula(String label) {
    this.label = label;
  }

  /** The name of the formula, a proper noun. */
  public String getLabel() {
    return label;
  }

  @Override
  public String toString() {
    return label;
  }

  /** The formula of a name, whatever its case; Bazett when the name is unknown. */
  public static QtcFormula of(String name) {
    if (name != null) {
      for (QtcFormula f : values()) {
        if (f.name().equalsIgnoreCase(name.trim())) {
          return f;
        }
      }
    }
    return BAZETT;
  }
}
