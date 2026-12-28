/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer;

import java.util.Optional;

/**
 * A viewer whose panes show images computed from a volume. These images have a new identifier each
 * time they are computed, so its drawings are kept by the volume and not by the image, in a session
 * or a setup as in a rollback.
 */
public interface VolumeDrawings {

  /** What names the volume from one session to the other, empty when it has no coordinates. */
  Optional<String> getDrawingsKey();

  /** The drawings of the whole volume as the XML of a graphic model, empty for none. */
  Optional<String> getDrawings();

  /**
   * Replaces the drawings of the volume, once it is built; on the event dispatch thread.
   *
   * @param xml what {@link #getDrawings} gave, null for none
   */
  void restoreDrawings(String xml);
}
