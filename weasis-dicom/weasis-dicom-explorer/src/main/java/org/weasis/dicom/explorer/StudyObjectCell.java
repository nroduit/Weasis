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

import java.awt.BorderLayout;
import java.awt.Component;
import java.util.Optional;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.Series;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.ui.editor.SeriesViewer;
import org.weasis.core.ui.editor.SeriesViewerEvent;
import org.weasis.core.ui.editor.SeriesViewerEvent.EVENT;
import org.weasis.core.ui.editor.image.ImageViewerPlugin;
import org.weasis.core.ui.editor.image.LayoutComponent;
import org.weasis.core.ui.editor.image.ViewCanvas;

/**
 * A cell of a layout that shows an object of the study of the selected view instead of an image:
 * its report, its ECG. It follows the selected view: when the view shows another study the cell
 * shows the object of that study, or a sentence when the study has none.
 */
public abstract class StudyObjectCell extends JPanel implements LayoutComponent {

  private final transient SeriesViewer<?> viewer;
  private final String mimeType;
  private final JLabel none;
  private transient MediaSeriesGroup study;
  private transient Series<?> shown;

  /**
   * @param viewer the viewer the cell belongs to
   * @param mimeType the type of the series the cell shows
   * @param noneText the sentence shown when the study has no such series
   */
  protected StudyObjectCell(SeriesViewer<?> viewer, String mimeType, String noneText) {
    super(new BorderLayout());
    this.viewer = viewer;
    this.mimeType = mimeType;
    this.none = new JLabel(noneText, SwingConstants.CENTER);
    none.setBorder(GuiUtils.getEmptyBorder(10));
    add(none, BorderLayout.CENTER);
    setPreferredSize(GuiUtils.getDimension(400, 300));
    setMinimumSize(GuiUtils.getDimension(150, 50));
  }

  /** The component that shows the series; created once, on the first series to show. */
  protected abstract JComponent content();

  /** Shows a series, or releases the one shown when {@code series} is null. */
  protected abstract void show(Series<?> series);

  @Override
  public void changingViewContentEvent(SeriesViewerEvent event) {
    EVENT type = event.getEventType();
    if (event.getSeriesViewer() != viewer
        || !(EVENT.SELECT.equals(type) || EVENT.LAYOUT.equals(type))) {
      return;
    }
    ViewCanvas<?> canvas =
        viewer instanceof ImageViewerPlugin<?> plugin ? plugin.getSelectedViewCanvas() : null;
    MediaSeries<?> series = canvas == null ? null : canvas.getSeries();
    DicomModel model =
        series != null && series.getTagValue(TagW.ExplorerModel) instanceof DicomModel dicom
            ? dicom
            : null;
    MediaSeriesGroup current = model == null ? null : model.getParent(series, DicomModel.study);
    if (current == null && series != null) {
      return; // a pane without a study of the model keeps what is shown
    }
    if (current != null && current.equals(study) && shown != null) {
      return;
    }
    study = current;
    setShown(current == null ? null : find(model, current, mimeType).orElse(null));
  }

  /** The first series of that type in a study. */
  static Optional<Series<?>> find(DicomModel model, MediaSeriesGroup study, String mimeType) {
    for (MediaSeriesGroup group : model.getChildren(study)) {
      if (group instanceof Series<?> series && mimeType.equals(series.getMimeType())) {
        return Optional.of(series);
      }
    }
    return Optional.empty();
  }

  private void setShown(Series<?> series) {
    if (series == shown) {
      return;
    }
    shown = series;
    // the content announces the series it shows through the viewer around it: it changes in its
    // place
    if (series == null) {
      show(null);
    }
    Component wanted = series == null ? none : content();
    if (wanted.getParent() != this) {
      removeAll();
      add(wanted, BorderLayout.CENTER);
    }
    if (series != null) {
      show(series);
    }
    revalidate();
    repaint();
  }

  @Override
  public void disposeComponent() {
    if (shown != null) {
      shown = null;
      show(null);
    }
  }
}
