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
 * The enumerated positions of a Body Position Waveform whose single channel has no sensitivity: the
 * stored value is a code, 0 to 4, any other value (255) meaning an undefined position.
 */
final class BodyPosition {

  private BodyPosition() {}

  /** The labels of the stored values 0, 1, 2, 3 and 4. */
  static String[] labels() {
    return new String[] {
      Messages.getString("BodyPosition.supine"),
      Messages.getString("BodyPosition.left"),
      Messages.getString("BodyPosition.prone"),
      Messages.getString("BodyPosition.right"),
      Messages.getString("BodyPosition.upright")
    };
  }
}
