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

import java.awt.BorderLayout;
import javax.swing.JPanel;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.MediaElement;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.Series;
import org.weasis.core.ui.editor.SeriesViewerEvent;
import org.weasis.core.ui.editor.SeriesViewerEvent.EVENT;
import org.weasis.core.ui.editor.SeriesViewerListener;
import org.weasis.core.ui.event.ViewerEventBridge;
import org.weasis.dicom.codec.TagD;

/**
 * What is shown for a DICOM video on a computer where the viewer cannot decode it: why, and the
 * program the system associates with video files. Where the viewer decodes video, a video is shown
 * in a view of the image viewer, see {@link VideoControls}.
 */
public class VideoView extends JPanel implements SeriesViewerListener {

  private Series<?> series;
  private final JPanel holder = new JPanel(new java.awt.GridBagLayout());

  public VideoView() {
    this(null);
  }

  public VideoView(Series<?> series) {
    setLayout(new BorderLayout());
    setPreferredSize(GuiUtils.getDimension(1024, 1024));
    holder.setBackground(java.awt.Color.BLACK);
    add(holder, BorderLayout.CENTER);
    setSeries(series);
  }

  public synchronized Series<?> getSeries() {
    return series;
  }

  public synchronized void setSeries(Series<?> newSeries) {
    Series<?> old = this.series;
    this.series = newSeries;
    if (old == newSeries) {
      return;
    }
    ViewerEventBridge.seriesChanged(this, newSeries);
    if (old != null) {
      old.setSelected(false, null);
      old.setFocused(false);
    }
    if (newSeries != null) {
      newSeries.setOpen(true);
      newSeries.setFocused(true);
      newSeries.setSelected(true, null);
    }
    holder.removeAll();
    String coding = null;
    if (newSeries instanceof MediaSeries<?> media
        && media.getMedia(MediaSeries.MEDIA_POSITION.FIRST, null, null) instanceof MediaElement m) {
      coding =
          VideoControls.codingOf(
              TagD.getTagValue(m, org.dcm4che3.data.Tag.TransferSyntaxUID, String.class));
    }
    holder.add(
        new VideoFallbackPanel(
            this::getSeries, VideoFallbackPanel.causeWithoutBackend(), coding, null));
    holder.revalidate();
    holder.repaint();
  }

  public void dispose() {
    if (series != null) {
      series.setOpen(false);
      series.setSelected(false, null);
      series.setFocused(false);
      series = null;
      ViewerEventBridge.seriesChanged(this, null);
    }
  }

  @Override
  public void changingViewContentEvent(SeriesViewerEvent event) {
    if (EVENT.LAYOUT.equals(event.getEventType()) && event.getSeries() instanceof Series<?> s) {
      setSeries(s);
    }
  }
}
