/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.viewer3d.internal;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.pf4j.PluginState;
import org.pf4j.PluginStateListener;
import org.pf4j.PluginWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.gui.InsertableFactory;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.image.lut.ColorMapRegistry;
import org.weasis.core.api.service.BundleTools;
import org.weasis.dicom.viewer3d.View3DContainer;
import org.weasis.dicom.viewer3d.gl.GlRuntime;
import org.weasis.dicom.viewer3d.vr.Preset;
import org.weasis.plugin.PluginContext;
import org.weasis.plugin.WeasisPlugin;

public class Activator extends WeasisPlugin {

  private static final Logger LOGGER = LoggerFactory.getLogger(Activator.class);

  private final Map<String, List<InsertableFactory>> extensionCache = new HashMap<>();
  private final PluginStateListener pluginStateListener =
      event -> {
        if (event.getPluginState() == PluginState.STARTED) {
          onExtensionsAdded(event.getPlugin());
        } else if (event.getPluginState() == PluginState.STOPPED) {
          onExtensionsRemoved(event.getPlugin());
        }
      };

  public Activator(PluginContext context) {
    super(context);
  }

  @Override
  public void start() {
    ColorMapRegistry.getInstance().addBuiltIn(Preset.builtInMaps());
    Preset.migrateLegacyCustomPresets();
    BundleTools.registerExistingComponents(View3DContainer.UI);
    // pf4j lists the extensions of a plugin once it has started: the tools of this plugin (the
    // volume segmentation) and of the plugins started later are registered from their event
    GuiUtils.getUICore().getPluginManager().addPluginStateListener(pluginStateListener);
  }

  private void onExtensionsAdded(PluginWrapper plugin) {
    List<InsertableFactory> extensions =
        plugin.getPluginManager().getExtensions(InsertableFactory.class, plugin.getPluginId());
    extensionCache.put(plugin.getPluginId(), extensions);
    for (InsertableFactory factory : extensions) {
      GuiExecutor.execute(() -> BundleTools.registerInsertableFactory(factory, View3DContainer.UI));
    }
  }

  private void onExtensionsRemoved(PluginWrapper plugin) {
    List<InsertableFactory> removed = extensionCache.remove(plugin.getPluginId());
    if (removed != null) {
      for (InsertableFactory factory : removed) {
        BundleTools.unregisterInsertableFactory(factory, View3DContainer.UI);
      }
    }
  }

  @Override
  public void stop() {
    GuiUtils.getUICore().getPluginManager().removePluginStateListener(pluginStateListener);
    extensionCache.clear();
    GuiUtils.getUICore().closeSeriesViewerType(View3DContainer.class);
    // Must happen here rather than from a JVM shutdown hook: tearing the context down still loads
    // classes, and the plugin class loaders are closed once plugins are unloaded.
    GlRuntime.shutdown();
  }

  //  @Override
  //  public synchronized void serviceChanged(final ServiceEvent event) {
  //    // Tools and Toolbars (with non-immediate instance) must be instantiated in the EDT
  //    GuiExecutor.execute(() -> BundleTools.dataExplorerChanged(event, View3DContainer.UI));
  //  }
}
