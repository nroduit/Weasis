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

import javax.swing.JComponent;
import org.weasis.dicom.codec.DicomSeries;

/**
 * The body of an explorer mode built from the explorer model (list, cards), as opposed to the
 * thumbnail panes: the explorer rebuilds it when the model or the filter changes.
 */
interface ExplorerBody {

  /** The component shown in the scroll pane of the explorer. */
  JComponent component();

  /** Rebuilds the body for the selected patient with the series filter applied. */
  void refresh();

  /** Shows and selects the series, unfolding what hides it. */
  void reveal(DicomSeries series);

  /** Applies a density (row height, card size). */
  void applyDensity(ListDensity density);

  void dispose();
}
