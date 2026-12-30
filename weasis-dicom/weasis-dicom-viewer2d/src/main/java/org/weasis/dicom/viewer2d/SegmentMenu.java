/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.viewer2d;

import java.util.ArrayList;
import java.util.List;
import javax.swing.JComponent;
import javax.swing.JMenuItem;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.ui.editor.SeriesViewerEvent;
import org.weasis.core.ui.editor.SeriesViewerEvent.EVENT;
import org.weasis.core.ui.editor.ViewContexts;
import org.weasis.core.ui.editor.image.FrameOfReferenceColor;
import org.weasis.core.ui.editor.image.ImageViewerPlugin;
import org.weasis.core.ui.editor.image.ViewCanvas;
import org.weasis.core.ui.model.graphic.imp.seg.SegRegion;
import org.weasis.core.ui.util.SegRegionTool;
import org.weasis.core.ui.util.TitleMenuItem;
import org.weasis.dicom.codec.DicomImageElement;

/** The entries of the context menu about the segment under the pointer. */
final class SegmentMenu {

  private SegmentMenu() {}

  /** The name of the segment and what can be done with it; empty without a segment. */
  static List<JComponent> items(View2d view, SegRegion<?> region) {
    List<JComponent> items = new ArrayList<>();
    if (region == null) {
      return items;
    }
    TitleMenuItem title = new TitleMenuItem(region.getLabel());
    // several segments may have the same name
    title.setIcon(FrameOfReferenceColor.swatch(region.getColor(), GuiUtils.getScaleLength(12)));
    items.add(title);
    // the panel of the RT structures keeps its own choice of what is shown
    if (isSegmentation(view, region)) {
      JMenuItem hide = new JMenuItem(Messages.getString("hide.segment"));
      hide.addActionListener(e -> hide(view, region));
      items.add(hide);
    }
    ImageViewerPlugin<DicomImageElement> container =
        view.getEventManager().getSelectedView2dContainer(); // NOSONAR the view that opens the menu
    SegRegionTool tool =
        View2dContainer.findSegRegionTool(ViewContexts.of(container, view.getSeries()));
    if (tool != null) {
      JMenuItem statistics = new JMenuItem(org.weasis.core.Messages.getString("pixel.statistics"));
      statistics.addActionListener(e -> tool.computeStatistics(region));
      items.add(statistics);
    }
    return items;
  }

  private static boolean isSegmentation(View2d view, SegRegion<?> region) {
    return SegComponentFactory.getRelatedSegments(view).stream()
        .flatMap(seg -> seg.getSegAttributes().values().stream())
        .anyMatch(r -> r == region);
  }

  /** Hides the segment in every view; the segmentation panel shows it unchecked. */
  private static void hide(View2d view, SegRegion<?> region) {
    region.setSelected(false);
    region.setVisible(false);
    ImageViewerPlugin<DicomImageElement> container =
        view.getEventManager().getSelectedView2dContainer();
    if (container == null) {
      return;
    }
    for (ViewCanvas<DicomImageElement> v : container.getImagePanels()) {
      if (v instanceof View2d view2d) {
        view2d.updateSegmentation();
        view2d.repaint();
      }
    }
    EventManager.getInstance()
        .fireSeriesViewerListeners(
            new SeriesViewerEvent(container, view.getSeries(), view.getImage(), EVENT.SELECT_VIEW));
  }
}
