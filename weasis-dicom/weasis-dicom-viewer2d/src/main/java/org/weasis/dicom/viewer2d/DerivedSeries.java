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

import jakarta.json.JsonObject;
import java.nio.file.Path;
import org.weasis.core.api.explorer.ObservableEvent;
import org.weasis.core.api.explorer.model.DataExplorerModel;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.media.data.MediaElement;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.ui.editor.SeriesResolver;
import org.weasis.core.ui.editor.ViewerOpenOptions;
import org.weasis.core.ui.editor.ViewerPluginBuilder;
import org.weasis.core.ui.editor.image.ImageViewerPlugin;
import org.weasis.core.ui.editor.image.ViewCanvas;
import org.weasis.core.ui.editor.image.ViewDisplayState;
import org.weasis.core.util.FileUtil;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.explorer.DicomModel;

/** What the services of the series built in a session (reformat, subtraction) have in common. */
public final class DerivedSeries {

  private DerivedSeries() {}

  /** The loaded image series of that id. */
  @SuppressWarnings("unchecked")
  public static MediaSeries<DicomImageElement> resolve(String uid) {
    MediaSeries<? extends MediaElement> series =
        SeriesResolver.ofApplication()
            .resolve(uid)
            .orElseThrow(() -> new IllegalArgumentException("Unknown series: " + uid));
    if (series.getMedia(MediaSeries.MEDIA_POSITION.FIRST, null, null)
        instanceof DicomImageElement) {
      return (MediaSeries<DicomImageElement>) series;
    }
    throw new IllegalStateException("The series holds no image: " + uid);
  }

  public static DataExplorerModel modelOf(MediaSeries<?> series) {
    return series.getTagValue(TagW.ExplorerModel) instanceof DataExplorerModel model ? model : null;
  }

  /** Whether the series is still in the model it was added to. */
  public static boolean isRegistered(DicomSeries series, String seriesUid) {
    return modelOf(series) instanceof DicomModel model && model.getSeriesNode(seriesUid) != null;
  }

  /** Adds the derived series to the study of its source, where the explorer lists it. EDT only. */
  public static void register(MediaSeries<DicomImageElement> source, DicomSeries series) {
    if (!(modelOf(source) instanceof DicomModel model)) {
      throw new IllegalStateException("The series is not held by the DICOM explorer");
    }
    MediaSeriesGroup study = model.getParent(source, DicomModel.study);
    if (study == null) {
      throw new IllegalStateException("The series has no study");
    }
    series.setTag(TagW.ExplorerModel, model);
    model.addHierarchyNode(study, series);
    model.firePropertyChange(
        new ObservableEvent(ObservableEvent.BasicAction.ADD, model, null, series));
  }

  /** Removes the derived series from the explorer and its slices from the cache. */
  public static void delete(DicomSeries series, String seriesUid, Path cacheDir) {
    GuiExecutor.invokeAndRethrow(
        () -> {
          if (modelOf(series) instanceof DicomModel model) {
            MediaSeriesGroup node = model.getSeriesNode(seriesUid);
            if (node != null) {
              model.removeSeries(node);
            }
          }
        });
    FileUtil.delete(cacheDir);
  }

  /**
   * Shows the derived series in the selected pane when a 2D viewer of the same patient is selected,
   * else in a new viewer; returns the pane it went to when it went to one. EDT only.
   */
  public static JsonObject open(DicomSeries series) {
    DataExplorerModel model = modelOf(series);
    ImageViewerPlugin<DicomImageElement> container =
        EventManager.getInstance().getSelectedView2dContainer();
    if (container instanceof View2dContainer viewer
        && model instanceof DicomModel dicomModel
        && viewer.getSelectedViewCanvas() != null
        && viewer.getGroupID() != null
        && viewer
            .getGroupID()
            .equals(dicomModel.getParent(series, model.getTreeModelNodeForNewPlugin()))) {
      ViewCanvas<DicomImageElement> view = viewer.getSelectedViewCanvas();
      viewer.setSeriesToView(view, series);
      viewer.setSelectedImagePane(view);
      return ViewDisplayState.target(viewer, view).build();
    }
    ViewerPluginBuilder.openInDefaultViewer(series, model, ViewerOpenOptions.defaults());
    return null;
  }
}
