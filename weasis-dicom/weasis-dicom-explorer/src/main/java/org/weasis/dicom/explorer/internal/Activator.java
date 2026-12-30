/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.internal;

import org.weasis.core.api.command.CommandManager;
import org.weasis.core.api.event.EventBus;
import org.weasis.core.api.event.EventFilter;
import org.weasis.core.api.event.Subscription;
import org.weasis.core.api.event.WeasisEvents;
import org.weasis.core.api.explorer.DataExplorerView;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.setting.SettingCatalog;
import org.weasis.core.api.setting.SettingsFileStore;
import org.weasis.core.api.util.LegacyConverters;
import org.weasis.core.ui.editor.ViewContexts;
import org.weasis.dicom.codec.seg.SegSpecialElement;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.ExplorerSettings;
import org.weasis.dicom.explorer.LocalPersistence;
import org.weasis.dicom.explorer.UISegmentationVolumeBuildExecutor;
import org.weasis.dicom.explorer.hp.CheckpointService;
import org.weasis.dicom.explorer.hp.HangingPlanApplier;
import org.weasis.dicom.explorer.hp.HpSettings;
import org.weasis.dicom.explorer.hp.SessionActions;
import org.weasis.dicom.explorer.main.DicomExplorer;
import org.weasis.dicom.explorer.pref.node.AbstractDicomNode;
import org.weasis.dicom.explorer.pref.node.AuthenticationPersistence;
import org.weasis.dicom.explorer.wado.DicomManager;
import org.weasis.plugin.PluginContext;
import org.weasis.plugin.WeasisPlugin;

public class Activator extends WeasisPlugin {

  public Activator(PluginContext context) {
    super(context);
  }

  @Override
  public void start() {
    String cache =
        GuiUtils.getUICore().getConfigData().getSystemProps().get("weasis.portable.dicom.cache");
    DicomManager.getInstance()
        .setPortableDirCache(
            !((cache != null) && cache.equalsIgnoreCase(Boolean.FALSE.toString())));
    SettingsFileStore.machine()
        .load(getPluginId(), "import-export", LocalPersistence.getProperties()); // NON-NLS
    LegacyConverters.register(AuthenticationPersistence.CONVERSION);

    AbstractDicomNode.registerLegacyConversions();
    SettingCatalog.declare(ExplorerSettings.class);
    SettingCatalog.declare(HpSettings.class);
    // the attributes of the image as a cell of the layouts of the user
    org.weasis.dicom.explorer.tag.DicomFieldsView.registerAsLayoutComponent();
    GuiUtils.getUICore().addClosingHook(SessionActions::keepOnClose);
    // Continue where the last run stopped, once the plugins are started and the launch arguments
    // were run; on its own thread: it reads files and may wait for an answer of the user
    EventBus.global()
        .subscribe(
            EventFilter.parse(WeasisEvents.READY),
            Subscription.Delivery.ASYNC,
            "explorer.resume", // NON-NLS
            _ ->
                Thread.ofPlatform()
                    .daemon()
                    .name("session-resume") // NON-NLS
                    .start(
                        () ->
                            SessionActions.resumeOnStart(
                                GuiUtils.getUICore().getConfigData().getArguments())));
    // The transaction boundary of the display: checkpoints before a script or a remote batch
    CommandManager.setStateBoundary(CheckpointService.global());
    // a hanging lands after the viewer was selected: the view context learns the protocol then
    HangingPlanApplier.addListener(
        applied ->
            GuiExecutor.execute(
                () ->
                    GuiUtils.getUICore()
                        .getSelectedPlugin()
                        .filter(applied.viewers()::contains)
                        .ifPresent(ViewContexts::publish)));

    // a hanging keeps its viewers and its patient: it goes with the viewer that is closed
    EventBus.global()
        .subscribe(
            EventFilter.parse(EventBus.VIEW_CLOSED),
            Subscription.Delivery.EDT,
            "explorer.hanging.closed", // NON-NLS
            _ -> HangingPlanApplier.forgetClosed(GuiUtils.getUICore().getViewerPlugins()));

    // Surface canonical segmentation volume builds in the explorer's bottom loading panel,
    // so the user can monitor and cancel long-running SEG volume builds.
    SegSpecialElement.setVolumeBuildExecutor(new UISegmentationVolumeBuildExecutor());
  }

  @Override
  public void stop() {
    SegSpecialElement.setVolumeBuildExecutor(null);
    SettingsFileStore.machine()
        .store(getPluginId(), "import-export", LocalPersistence.getProperties()); // NON-NLS

    DicomModel.LOADING_EXECUTOR.shutdownNow();
    DataExplorerView explorer = GuiUtils.getUICore().getExplorerPlugin(DicomExplorer.NAME);
    if (explorer != null && explorer.getDataExplorerModel() instanceof DicomModel dicomModel) {
      // Remove image in viewers, in image cache and close the image stream
      dicomModel.dispose();
    }
  }
}
