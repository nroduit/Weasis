/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.main;

import java.awt.Window;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import org.weasis.core.api.event.Event;
import org.weasis.core.api.event.EventBus;
import org.weasis.core.api.event.EventFilter;
import org.weasis.core.api.event.Subscription;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.setting.Settings;
import org.weasis.core.ui.docking.ws.WorkspaceListener;
import org.weasis.core.ui.docking.ws.WorkspaceManager;
import org.weasis.core.ui.docking.ws.WorkspaceView;
import org.weasis.core.ui.editor.image.ViewerPlugin;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.TagD.Level;
import org.weasis.dicom.explorer.ExplorerSettings;
import org.weasis.dicom.explorer.ExplorerSettings.PatientOpening;

/**
 * Keeps the viewers on one patient while the setting asks for it. It watches the workspace rather
 * than the ways to open a series, so a double-click, a drop, a command, a hanging protocol and a
 * restored session all follow the same rule: the viewer that comes to the front stays, the viewers
 * of the other patients close. The patients stay loaded in the explorer.
 */
final class OnePatientGuard implements WorkspaceListener {

  private final WorkspaceManager manager;
  private final Subscription opened;
  private final Consumer<PatientOpening> settingListener =
      _ -> SwingUtilities.invokeLater(this::enforce);
  private final Timer afterRestore = new Timer(300, _ -> enforce());

  OnePatientGuard(WorkspaceManager manager) {
    this.manager = manager;
    afterRestore.setRepeats(false);
    manager.addListener(this);
    opened =
        EventBus.global()
            .subscribe(
                EventFilter.parse(WorkspaceManager.VIEW_OPENED),
                Subscription.Delivery.EDT,
                "explorer.one-patient", // NON-NLS
                this::viewOpened);
    Settings.addListener(ExplorerSettings.PATIENT_OPENING, settingListener);
  }

  static boolean isActive() {
    return Settings.get(ExplorerSettings.PATIENT_OPENING) == PatientOpening.ONE;
  }

  /** The patient a viewer shows, null for a viewer that is not bound to a DICOM patient. */
  static MediaSeriesGroup patientOf(Object view) {
    MediaSeriesGroup group = view instanceof ViewerPlugin<?> p ? p.getGroupID() : null;
    return group != null && TagD.getUID(Level.PATIENT).equals(group.getTagID()) ? group : null;
  }

  /** The viewers showing another patient than this one, none without a patient. */
  static List<ViewerPlugin<?>> othersThan(
      MediaSeriesGroup patient, List<? extends ViewerPlugin<?>> viewers) {
    List<ViewerPlugin<?>> others = new ArrayList<>();
    if (patient != null) {
      for (ViewerPlugin<?> viewer : viewers) {
        MediaSeriesGroup other = patientOf(viewer);
        if (other != null && !patient.equals(other)) {
          others.add(viewer);
        }
      }
    }
    return others;
  }

  @Override
  public void viewSelected(WorkspaceView view, Window window) {
    if (isActive()) {
      // Not from within the selection: the viewer being shown is not settled yet
      SwingUtilities.invokeLater(this::enforce);
    }
  }

  /** A viewer opened behind the selected one, on another patient, comes to the front. */
  private void viewOpened(Event event) {
    if (!isActive() || manager.isRestoring()) {
      return;
    }
    MediaSeriesGroup shown = patientOf(manager.selectedView().orElse(null));
    Object id = event.payload().get(EventBus.VIEW_KEY);
    othersThan(shown, viewers()).stream()
        .filter(v -> v.viewId().equals(id) && manager.isShowing(v))
        .findFirst()
        .ifPresent(manager::select);
  }

  private static List<ViewerPlugin<?>> viewers() {
    return new ArrayList<>(GuiUtils.getUICore().getViewerPlugins());
  }

  /** Closes the viewers of every patient but the one of the selected viewer. */
  void enforce() {
    if (!isActive()) {
      return;
    }
    if (manager.isRestoring()) {
      afterRestore.restart();
      return;
    }
    if (!(manager.selectedView().orElse(null) instanceof ViewerPlugin<?> selected)) {
      return;
    }
    List<ViewerPlugin<?>> others = othersThan(patientOf(selected), viewers());
    if (others.isEmpty()) {
      return;
    }
    // Out of the list first, so that closing one does not select another one that closes too
    GuiUtils.getUICore().getViewerPlugins().removeAll(others);
    others.forEach(ViewerPlugin::close);
    selected.setSelectedAndGetFocus();
  }

  void dispose() {
    afterRestore.stop();
    opened.close();
    manager.removeListener(this);
    Settings.removeListener(ExplorerSettings.PATIENT_OPENING, settingListener);
  }
}
