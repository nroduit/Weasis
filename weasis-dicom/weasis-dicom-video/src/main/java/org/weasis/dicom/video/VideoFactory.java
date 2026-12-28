/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.video;

import javax.swing.Icon;
import org.pf4j.Extension;
import org.weasis.core.api.explorer.DataExplorerView;
import org.weasis.core.api.explorer.model.DataExplorerModel;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.util.ResourceUtil;
import org.weasis.core.api.util.ResourceUtil.ActionIcon;
import org.weasis.core.ui.editor.SeriesViewer;
import org.weasis.core.ui.editor.SeriesViewerFactory;
import org.weasis.core.ui.editor.ViewerOpenOptions;
import org.weasis.core.ui.editor.image.ImageViewerPlugin;
import org.weasis.core.ui.editor.image.ImageViewerPlugin.LayoutModel;
import org.weasis.dicom.codec.DicomMediaIO;
import org.weasis.dicom.codec.DicomVideoElement;
import org.weasis.dicom.codec.DicomVideoSeries;
import org.weasis.dicom.explorer.main.DicomExplorer;
import org.weasis.plugin.SingletonExtension;

/**
 * Opens a DICOM video in a view of Weasis. Its level is lower than the one of the system program
 * factory, so it is chosen first; when no decoder is found the view says so and offers the system
 * program.
 */
@Extension
@SingletonExtension
public class VideoFactory implements SeriesViewerFactory {

  public static final String NAME = "DICOM Video"; // NON-NLS

  @Override
  public Icon getIcon() {
    return ResourceUtil.getIcon(ActionIcon.EXECUTE);
  }

  @Override
  public String getViewerTypeId() {
    return "video"; // NON-NLS
  }

  @Override
  public String getUIName() {
    return NAME;
  }

  @Override
  public String getDescription() {
    return Messages.getString("VideoFactory.dcm_video");
  }

  @Override
  public SeriesViewer createSeriesViewer(ViewerOpenOptions options, DataExplorerModel model) {
    LayoutModel layout =
        ImageViewerPlugin.getLayoutModel(options, VideoContainer.DEFAULT_VIEW, null);
    VideoContainer instance = new VideoContainer(layout.model(), layout.uid());
    ImageViewerPlugin.registerInDataExplorerModel(model, instance);
    return instance;
  }

  public static void closeSeriesViewer(VideoContainer container) {
    DataExplorerView dicomView = GuiUtils.getUICore().getExplorerPlugin(DicomExplorer.NAME);
    if (dicomView != null) {
      dicomView.getDataExplorerModel().removePropertyChangeListener(container);
    }
  }

  @Override
  public boolean canReadMimeType(String mimeType) {
    return DicomMediaIO.SERIES_VIDEO_MIMETYPE.equals(mimeType);
  }

  @Override
  public boolean isViewerCreatedByThisFactory(SeriesViewer viewer) {
    return viewer instanceof VideoContainer;
  }

  @Override
  public int getLevel() {
    return 40;
  }

  @Override
  public boolean canAddSeries() {
    return false;
  }

  @Override
  public boolean canExternalizeSeries() {
    return true;
  }

  @Override
  public boolean canReadSeries(MediaSeries<?> series) {
    // Where the viewer decodes video, a video is a series of the image viewer
    return series instanceof DicomVideoSeries && !DicomVideoElement.hasFrameSource();
  }
}
