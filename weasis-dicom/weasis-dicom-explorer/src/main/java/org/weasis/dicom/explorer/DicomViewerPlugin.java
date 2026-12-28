/*
 * Copyright (c) 2022 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer;

import java.util.ArrayList;
import java.util.List;
import javax.swing.Icon;
import org.dcm4che3.data.Tag;
import org.weasis.core.api.explorer.DataExplorerView;
import org.weasis.core.api.explorer.ObservableEvent;
import org.weasis.core.api.gui.layout.MigLayoutModel;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.ui.editor.ViewContexts;
import org.weasis.core.ui.editor.image.ImageViewerEventManager;
import org.weasis.core.ui.editor.image.ImageViewerPlugin;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.explorer.main.DicomExplorer;
import org.weasis.dicom.explorer.main.ItemTexts;

public abstract class DicomViewerPlugin extends ImageViewerPlugin<DicomImageElement> {

  protected DicomViewerPlugin(
      ImageViewerEventManager<DicomImageElement> eventManager, String pluginName) {
    super(eventManager, pluginName);
  }

  protected DicomViewerPlugin(
      ImageViewerEventManager<DicomImageElement> eventManager,
      MigLayoutModel layoutModel,
      String uid,
      String pluginName,
      Icon icon,
      String tooltips) {
    super(eventManager, layoutModel, uid, pluginName, icon, tooltips);
  }

  @Override
  public List<String> tabDetails() {
    List<String> details = new ArrayList<>(super.tabDetails());
    List<MediaSeries<DicomImageElement>> series = getOpenSeries();
    if (series != null
        && !series.isEmpty()
        && GuiUtils.getUICore().getExplorerPlugin(DicomExplorer.NAME) instanceof DataExplorerView v
        && v.getDataExplorerModel() instanceof DicomModel model) {
      MediaSeriesGroup study = model.getParent(series.getFirst(), DicomModel.study);
      if (study != null) {
        details.add(ItemTexts.formatted(study, Tag.StudyDate));
      }
    }
    return details;
  }

  @Override
  public void setSelected(boolean selected) {
    if (selected) {
      if (eventManager.getSelectedView2dContainer() != this) {
        eventManager.setSelectedView2dContainer(this);
      }
      // Send event to select the related patient in Dicom Explorer.
      DataExplorerView dicomView = GuiUtils.getUICore().getExplorerPlugin(DicomExplorer.NAME);
      if (dicomView != null && dicomView.getDataExplorerModel() instanceof DicomModel model) {
        model.firePropertyChange(
            new ObservableEvent(ObservableEvent.BasicAction.SELECT, this, null, getGroupID()));
      }
      updateTabInfo(); // the study is known once the series are in
    } else {
      eventManager.setSelectedView2dContainer(null);
    }
  }

  /** Tells the platform what this viewer shows now, when it is the selected one. */
  protected void publishContext() {
    if (GuiUtils.getUICore().getSelectedPlugin().orElse(null) == this) {
      ViewContexts.publish(this);
    }
  }
}
