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

import javax.swing.JPopupMenu;
import org.pf4j.Extension;
import org.weasis.core.api.media.data.MediaElement;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.ui.editor.SeriesMenuContributor;
import org.weasis.dicom.codec.DicomVideoSeries;

/**
 * In the menu of a video series of the explorer: open it in the video player of the settings, the
 * chosen program or VLC. The program of the system has its entry in the same menu already.
 */
@Extension
public class VideoSeriesMenu implements SeriesMenuContributor {

  @Override
  public void contribute(MediaSeries<? extends MediaElement> series, JPopupMenu menu) {
    if (series instanceof DicomVideoSeries) {
      ExternalOpening.menuItems(series, false).forEach(menu::add);
    }
  }
}
