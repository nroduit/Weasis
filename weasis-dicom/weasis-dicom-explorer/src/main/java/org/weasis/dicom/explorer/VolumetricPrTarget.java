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

import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.VolumetricPrSpecialElement;

/** A viewer that shows the views of volumetric presentation states. */
public interface VolumetricPrTarget {

  /** Whether the viewer shows the volume of the series, built or being built. */
  boolean showsVolumeOf(DicomSeries series);

  /** Goes to the view of the state, with the ones saved with it, once the volume is built. */
  void showVolumetricPr(VolumetricPrSpecialElement state);
}
