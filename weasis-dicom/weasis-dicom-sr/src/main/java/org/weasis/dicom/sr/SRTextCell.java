/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.sr;

import javax.swing.JComponent;
import org.weasis.core.api.media.data.Series;
import org.weasis.core.ui.editor.SeriesViewer;
import org.weasis.core.ui.editor.image.LayoutComponents;
import org.weasis.dicom.explorer.DicomViewerPlugin;
import org.weasis.dicom.explorer.StudyObjectCell;

/** The structured report of the study of the selected view, as a cell of a layout. */
public class SRTextCell extends StudyObjectCell {

  /** The id of this component among the {@link LayoutComponents}. */
  public static final String COMPONENT_ID = "sr-text"; // NON-NLS

  private SRView view;

  public SRTextCell(SeriesViewer<?> viewer) {
    super(viewer, SRElementFactory.SERIES_SR_MIMETYPE, Messages.getString("SRTextCell.none"));
  }

  /** Declares the report of the study as a component of the layouts of the DICOM viewers. */
  public static void registerAsLayoutComponent() {
    LayoutComponents.register(
        new LayoutComponents.Kind(
            COMPONENT_ID,
            SRTextCell.class.getName(),
            () -> Messages.getString("SRTextCell.component"),
            null,
            SRTextCell::new,
            DicomViewerPlugin.class::isInstance));
  }

  @Override
  protected JComponent content() {
    if (view == null) {
      view = new SRView();
    }
    return view;
  }

  @Override
  protected void show(Series<?> series) {
    if (series == null) {
      if (view != null) {
        view.dispose();
      }
    } else {
      ((SRView) content()).setSeries(series);
    }
  }
}
