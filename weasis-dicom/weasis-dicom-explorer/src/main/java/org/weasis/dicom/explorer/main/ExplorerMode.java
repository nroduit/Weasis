/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.main;

import org.weasis.dicom.explorer.Messages;

/** How the DICOM explorer draws the items of the selected patient. */
public enum ExplorerMode {
  /** One row per series and per non-image object, studies as group rows. */
  LIST("list", "DicomExplorer.mode_list"), // NON-NLS
  /** A card per series (picture and facts) in a grid whose columns follow the width. */
  CARDS("cards", "DicomExplorer.mode_cards"), // NON-NLS
  /** A card per study; an opened study shows its series cards, beside the studies when wide. */
  STUDIES("studies", "DicomExplorer.mode_studies"), // NON-NLS
  /** The selected series in a large picture browsed with the pointer, the series cards below. */
  PREVIEW("preview", "DicomExplorer.mode_preview"); // NON-NLS

  /** The thumbnail column of Weasis 4, which the series cards replace. */
  private static final String FORMER_THUMBNAILS = "thumbnails"; // NON-NLS

  /** The comparison board of the first previews, which showed the study cards in most cases. */
  private static final String FORMER_COMPARE = "compare"; // NON-NLS

  private final String id;
  private final String titleKey;

  ExplorerMode(String id, String titleKey) {
    this.id = id;
    this.titleKey = titleKey;
  }

  /** The stable identifier of the commands and the settings. */
  public String getId() {
    return id;
  }

  public String getTitle() {
    return Messages.getString(titleKey);
  }

  /**
   * The mode with this identifier (case-insensitive), or null. The former {@code thumbnails} is
   * read as {@link #CARDS} and the former {@code compare} as {@link #STUDIES}, so a stored setting
   * or a script that names them still works.
   */
  public static ExplorerMode fromId(String id) {
    if (id == null) {
      return null;
    }
    if (FORMER_THUMBNAILS.equalsIgnoreCase(id.trim())) {
      return CARDS;
    }
    if (FORMER_COMPARE.equalsIgnoreCase(id.trim())) {
      return STUDIES;
    }
    for (ExplorerMode mode : values()) {
      if (mode.id.equalsIgnoreCase(id.trim())) {
        return mode;
      }
    }
    return null;
  }
}
