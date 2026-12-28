/*
 * Copyright (c) 2025 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.video.internal;

import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.ui.editor.image.export.FrameSinks;
import org.weasis.dicom.codec.DicomVideoElement;
import org.weasis.dicom.video.Mp4SinkFactory;
import org.weasis.dicom.video.VideoContainer;
import org.weasis.dicom.video.VideoSettings;
import org.weasis.plugin.WeasisPlugin;

public class Activator extends WeasisPlugin {

  public Activator(org.weasis.plugin.PluginContext context) {
    super(context);
  }

  @Override
  public void start() {
    // With a decoder on this computer a video has an image, the frame its player is on
    VideoSettings.apply();
    // With an encoder, a video file is one of the formats of the animation export
    Mp4SinkFactory.register();
  }

  @Override
  public void stop() {
    DicomVideoElement.setFrameSource(null);
    FrameSinks.unregister(Mp4SinkFactory.EXTENSION);
    GuiUtils.getUICore().closeSeriesViewerType(VideoContainer.class);
  }
}
