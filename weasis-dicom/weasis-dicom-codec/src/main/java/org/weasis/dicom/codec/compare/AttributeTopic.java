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

/** What an attribute is about, in the order the topics are shown. */
public enum AttributeTopic {
  ACQUISITION,
  CONTRAST,
  RECONSTRUCTION,
  GEOMETRY,
  PIXEL,
  DISPLAY,
  EQUIPMENT,
  STUDY_SERIES,
  PATIENT,
  OTHER;

  public String id() {
    return name().toLowerCase(Locale.ROOT).replace('_', '-');
  }

  static AttributeTopic fromId(String id) {
    return valueOf(id.toUpperCase(Locale.ROOT).replace('-', '_'));
  }
}
