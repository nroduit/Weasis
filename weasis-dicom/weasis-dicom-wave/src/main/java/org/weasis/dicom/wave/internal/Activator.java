/*
 * Copyright (c) 2025 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.wave.internal;

import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.setting.SettingCatalog;
import org.weasis.core.ui.editor.image.LayoutComponents;
import org.weasis.dicom.wave.WaveContainer;
import org.weasis.dicom.wave.WaveSettings;
import org.weasis.dicom.wave.WaveformCell;
import org.weasis.plugin.WeasisPlugin;

public class Activator extends WeasisPlugin {

  public Activator(org.weasis.plugin.PluginContext context) {
    super(context);
  }

  @Override
  public void start() {
    SettingCatalog.declare(WaveSettings.class);
    WaveformCell.registerAsLayoutComponent();
  }

  @Override
  public void stop() {
    LayoutComponents.unregister(WaveformCell.COMPONENT_ID);
    GuiUtils.getUICore().closeSeriesViewerType(WaveContainer.class);
  }
}
