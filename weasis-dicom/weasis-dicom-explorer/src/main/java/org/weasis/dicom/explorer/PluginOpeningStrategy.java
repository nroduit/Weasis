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

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.AutomaticOpening;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.Series;
import org.weasis.core.api.setting.Settings;
import org.weasis.core.ui.editor.SeriesViewerFactory;
import org.weasis.core.ui.editor.TabFocusPolicy;
import org.weasis.core.ui.editor.ViewerOpenOptions;
import org.weasis.core.ui.editor.ViewerPluginBuilder;
import org.weasis.dicom.explorer.ExplorerSettings.PatientOpening;
import org.weasis.dicom.explorer.HangingProtocols.OpeningViewer;
import org.weasis.dicom.explorer.hp.HangingOpener;
import org.weasis.dicom.explorer.hp.HpSettings;
import org.weasis.dicom.explorer.main.DicomExplorer;
import org.weasis.dicom.explorer.wado.SelectiveDownload;

public class PluginOpeningStrategy {

  private final OpeningViewer openingMode;
  private final boolean closePreviousViewers;
  private boolean fullImportSession;
  private final Instant loadStartedAt;

  /** What a load decided about its patients, shared with the archives and indexes it holds. */
  private static final class Admission {
    final Set<MediaSeriesGroup> patients = new HashSet<>();
    boolean leftListed;
  }

  private final Admission admission;

  /** A load that opens nothing but whose downloads are still decided by a hanging. */
  private boolean plannedElsewhere;

  // The node of each patient opened: a patient closed and loaded again is an equal node that is not
  // the same one, and it opens again
  private final Map<MediaSeriesGroup, MediaSeriesGroup> openPatients =
      Collections.synchronizedMap(new HashMap<>());
  private final HangingOpener hanging;

  public PluginOpeningStrategy(OpeningViewer openingMode) {
    this(openingMode, HangingProtocols.isClosePreviousFromPreferences());
  }

  public PluginOpeningStrategy(OpeningViewer openingMode, boolean closePreviousViewers) {
    this(
        openingMode,
        closePreviousViewers,
        Settings.get(HpSettings.OPENING) == HpSettings.Opening.PROTOCOL);
  }

  /**
   * @param throughProtocols whether a study is hung by its best hanging protocol once its series
   *     are known, instead of opening on its first series
   */
  public PluginOpeningStrategy(
      OpeningViewer openingMode, boolean closePreviousViewers, boolean throughProtocols) {
    this(openingMode, closePreviousViewers, throughProtocols, new Admission(), Instant.now());
  }

  private PluginOpeningStrategy(
      OpeningViewer openingMode,
      boolean closePreviousViewers,
      boolean throughProtocols,
      Admission admission,
      Instant loadStartedAt) {
    this.openingMode = Objects.requireNonNullElse(openingMode, OpeningViewer.ALL_PATIENTS);
    this.closePreviousViewers = closePreviousViewers;
    this.fullImportSession = true;
    this.admission = admission;
    this.loadStartedAt = loadStartedAt;
    this.hanging =
        throughProtocols && this.openingMode != OpeningViewer.NONE
            ? new HangingOpener(
                this::containsPatient,
                this::addPatient,
                (patient, model, series) -> {
                  removePatient(patient); // the opener marked it, the old path marks it again
                  openFirstSeries(patient, model, series);
                })
            : null;
  }

  /**
   * The strategy of a load that is a part of this one, such as an archive found in the folder being
   * scanned: the limit on the patients counts for all of them together.
   */
  public PluginOpeningStrategy forPart() {
    return new PluginOpeningStrategy(openingMode, false, hanging != null, admission, loadStartedAt);
  }

  /**
   * Whether this load hangs its studies with the hanging protocols: the download strategies that
   * follow the protocol need it, as nothing else says which series a study shows.
   */
  public boolean hangsThroughProtocols() {
    return hanging != null || plannedElsewhere;
  }

  /**
   * The strategy of a load that brings the priors of a study being read: no viewer opens and the
   * display is left alone. The hanging of that study says which of their series are downloaded,
   * once it is planned again with them.
   */
  public static PluginOpeningStrategy forPriors() {
    PluginOpeningStrategy strategy = new PluginOpeningStrategy(OpeningViewer.NONE, false, false);
    strategy.plannedElsewhere = true;
    return strategy;
  }

  public boolean containsPatient(MediaSeriesGroup patient) {
    MediaSeriesGroup known = openPatients.get(Objects.requireNonNull(patient));
    if (known != null && known != patient) {
      openPatients.remove(patient, known);
      return false;
    }
    return known != null;
  }

  public boolean isFullImportSession() {
    return fullImportSession;
  }

  public void setFullImportSession(boolean fullImportSession) {
    this.fullImportSession = fullImportSession;
  }

  /**
   * The load is over: the studies still waiting for their series are hung now. A strategy shared by
   * many loads, one for each object an archive sends, ignores it, as the end of one load says
   * nothing about the next object.
   */
  public void reset() {
    if (!fullImportSession) {
      return;
    }
    if (hanging != null) {
      hanging.finish();
    }
    openPatients.clear();
  }

  public void addPatient(MediaSeriesGroup patient) {
    openPatients.put(Objects.requireNonNull(patient), patient);
  }

  public void removePatient(MediaSeriesGroup patient) {
    openPatients.remove(patient);
    synchronized (admission) {
      admission.patients.remove(patient);
    }
  }

  /**
   * Whether this load opens the patient: the setting limits how many patients a load opens. With
   * one patient at a time, a slow load does not take the place of the patient being read either; it
   * only adds its patients to the list.
   */
  boolean admits(MediaSeriesGroup patient) {
    PatientOpening opening = Settings.get(ExplorerSettings.PATIENT_OPENING);
    synchronized (admission) {
      if (admission.patients.contains(patient)) {
        return true;
      }
      if (admission.patients.size() >= opening.maxPerLoad()
          || (opening == PatientOpening.ONE
              && isAnotherPatientShown(patient)
              && !focusPolicy().shouldBringToFront())) {
        return false;
      }
      admission.patients.add(patient);
      return true;
    }
  }

  private static boolean isAnotherPatientShown(MediaSeriesGroup patient) {
    return new ArrayList<>(GuiUtils.getUICore().getViewerPlugins())
        .stream().anyMatch(p -> p.getGroupID() != null && !patient.equals(p.getGroupID()));
  }

  private TabFocusPolicy focusPolicy() {
    return TabFocusPolicy.autoByDuration(TabFocusPolicy.DEFAULT_AUTO_THRESHOLD, loadStartedAt);
  }

  /** The first patient this load does not open brings the list of the patients to the explorer. */
  private void showPatientList() {
    synchronized (admission) {
      if (admission.leftListed) {
        return;
      }
      admission.leftListed = true;
    }
    GuiExecutor.execute(
        () -> {
          if (GuiUtils.getUICore().getExplorerPlugin(DicomExplorer.NAME)
              instanceof DicomExplorer explorer) {
            explorer.showPatientList(true);
          }
        });
  }

  public void prepareImport() {
    if (closePreviousViewers && (fullImportSession || openPatients.isEmpty())) {
      GuiUtils.getUICore()
          .closeSeriesViewer(new ArrayList<>(GuiUtils.getUICore().getViewerPlugins()));
    }
  }

  public void openViewerPlugin(
      MediaSeriesGroup patient, DicomModel dicomModel, Series<?> dicomSeries) {
    Objects.requireNonNull(dicomModel);
    Objects.requireNonNull(dicomSeries);

    if (DicomModel.isHiddenModality(dicomSeries)) {
      return;
    }

    if (OpeningViewer.NONE.equals(openingMode)) {
      return;
    }
    if (!admits(patient)) {
      showPatientList();
      return;
    }
    if (hanging != null && hanging.offer(patient, dicomModel, dicomSeries)) {
      return; // hung by the engine once the series of the study are known
    }
    openFirstSeries(patient, dicomModel, dicomSeries);
  }

  /** The way before the hanging protocols: the first series of a patient opens its viewer. */
  void openFirstSeries(MediaSeriesGroup patient, DicomModel dicomModel, Series<?> dicomSeries) {
    boolean isPatientOpen = containsPatient(patient);
    if (!isPatientOpen) {
      String mime = dicomSeries.getMimeType();
      SeriesViewerFactory plugin = GuiUtils.getUICore().getViewerFactory(mime);
      if (plugin != null
          && !("sr/dicom".equals(mime)) // NON-NLS
          && !(plugin instanceof MimeSystemAppFactory)) {
        // When viewers are already open, use an auto-by-duration policy so the new tab
        // opens in the background if loading takes longer than the threshold (better UX:
        // the user's current work is not interrupted by slow loads).
        // The loadStartedAt instant is captured when this PluginOpeningStrategy is constructed,
        // i.e. when local file loading begins or when manifest download starts.
        boolean hasExistingViewers = !GuiUtils.getUICore().getViewerPlugins().isEmpty();
        TabFocusPolicy focusPolicy =
            hasExistingViewers ? focusPolicy() : TabFocusPolicy.foreground();
        ViewerOpenOptions opts = ViewerOpenOptions.defaults().withTabFocusPolicy(focusPolicy);
        addPatient(patient);
        // No protocol hangs this patient: nothing says which series matter, all are downloaded
        SelectiveDownload.requestAll(dicomModel, patient);
        ViewerPluginBuilder builder =
            new ViewerPluginBuilder(plugin, List.of(dicomSeries), dicomModel, opts);
        GuiExecutor.execute(() -> AutomaticOpening.run(builder::open));
      }
    }
  }
}
