/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.pref.download;

import java.awt.Component;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import org.weasis.core.api.gui.util.AbstractItemDialogPage;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.service.WProperties;
import org.weasis.core.api.setting.Settings;
import org.weasis.core.api.util.Bundles;
import org.weasis.core.ui.pref.PreferenceDialog;
import org.weasis.dicom.explorer.DicomSorter;
import org.weasis.dicom.explorer.DicomSorter.SortingTime;
import org.weasis.dicom.explorer.ExplorerSettings;
import org.weasis.dicom.explorer.ExplorerSettings.PatientOpening;
import org.weasis.dicom.explorer.LoadDicom;
import org.weasis.dicom.explorer.Messages;

public class DicomExplorerPrefView extends AbstractItemDialogPage {

  /** The title and the position of the page in the preference tree, known before it is built. */
  public static final String PAGE_TITLE = Messages.getString("DicomExplorer.title");

  public static final int PAGE_POSITION = 607;
  public static final String DOWNLOAD_IMMEDIATELY = "weasis.download.immediately";
  public static final String STUDY_DATE_SORTING = "weasis.sorting.study.date";
  public static final String EXPLORER_MODE = "weasis.dicom.explorer.mode"; // NON-NLS

  /** Whether the compact list shows the non-image objects as rows. */
  public static final String EXPLORER_OBJECTS = "weasis.dicom.explorer.objects"; // NON-NLS

  // What the explorer shows of rejected instances: hidden, count (default) or list (site setting)
  public static final String REJECTED_VISIBILITY = "weasis.dicom.explorer.rejected"; // NON-NLS

  /** Whether the timeline strip of the studies is shown above the body. */
  public static final String EXPLORER_STRIP = "weasis.dicom.explorer.strip"; // NON-NLS

  /** Row density of the compact list: small, medium or large. */
  public static final String LIST_DENSITY = "weasis.dicom.explorer.list.density"; // NON-NLS

  private final JCheckBox downloadImmediatelyCheckbox =
      new JCheckBox(Messages.getString("SeriesDownloadPrefView.downloadImmediatelyCheckbox"));

  private final JComboBox<SortingTime> studyDateSortingComboBox =
      new JComboBox<>(SortingTime.values());

  private final JComboBox<PatientOpening> patientOpeningComboBox =
      new JComboBox<>(PatientOpening.values());

  private final JComboBox<PatientOpening> patientOpeningComboBox =
      new JComboBox<>(PatientOpening.values());

  private final JCheckBox showUnsupportedSopInfoCheckbox =
      new JCheckBox(Messages.getString("dicom.unsupported.sop.notify"));

  public DicomExplorerPrefView() {
    super(PAGE_TITLE, PAGE_POSITION);
    WProperties preferences = GuiUtils.getUICore().getSystemPreferences();

    JPanel panel = GuiUtils.getVerticalBoxLayoutPanel();
    JLabel labelStudyDate = new JLabel(Bundles.field(Messages.getString("study.date.sorting")));
    studyDateSortingComboBox.setSelectedItem(DicomSorter.getStudyDateSorting());
    panel.add(GuiUtils.getFlowLayoutPanel(labelStudyDate, studyDateSortingComboBox));

    JLabel labelFilterMode =
        new JLabel(Bundles.field(Messages.getString("DicomExplorer.filter_default")));
    filterModeComboBox.setSelectedItem(getDefaultFilterMode());
    panel.add(GuiUtils.getFlowLayoutPanel(labelFilterMode, filterModeComboBox));

    patientOpeningComboBox.setRenderer(
        new DefaultListCellRenderer() {
          @Override
          public Component getListCellRendererComponent(
              JList<?> list, Object value, int index, boolean selected, boolean focus) {
            return super.getListCellRendererComponent(
                list, patientOpeningTitle((PatientOpening) value), index, selected, focus);
          }
        });
    JLabel labelPatients =
        new JLabel(Bundles.field(Messages.getString("DicomExplorerPrefView.patients")));
    String hint = Messages.getString("DicomExplorerPrefView.patients.hint");
    labelPatients.setToolTipText(hint);
    patientOpeningComboBox.setToolTipText(hint);
    patientOpeningComboBox.setSelectedItem(Settings.get(ExplorerSettings.PATIENT_OPENING));
    patientOpeningComboBox.setEnabled(!Settings.isLocked(ExplorerSettings.PATIENT_OPENING));
    panel.add(GuiUtils.getFlowLayoutPanel(labelPatients, patientOpeningComboBox));
    panel.setBorder(GuiUtils.getTitledBorder(Messages.getString("display")));
    add(panel);
    add(GuiUtils.boxVerticalStrut(BLOCK_SEPARATOR));

    JPanel panel2 = GuiUtils.getVerticalBoxLayoutPanel();
    downloadImmediatelyCheckbox.setSelected(
        preferences.getBooleanProperty(DOWNLOAD_IMMEDIATELY, true));
    panel2.add(
        GuiUtils.getFlowLayoutPanel(
            ITEM_SEPARATOR_SMALL, ITEM_SEPARATOR, downloadImmediatelyCheckbox));

    panel2.setBorder(
        GuiUtils.getTitledBorder(Messages.getString("DicomExplorerPrefView.download")));
    add(panel2);
    add(GuiUtils.boxVerticalStrut(BLOCK_SEPARATOR));

    JPanel panel3 = GuiUtils.getVerticalBoxLayoutPanel();
    showUnsupportedSopInfoCheckbox.setSelected(
        preferences.getBooleanProperty(LoadDicom.SHOW_UNSUPPORTED_SOP_CLASS_INFO, true));
    panel3.add(
        GuiUtils.getFlowLayoutPanel(
            ITEM_SEPARATOR_SMALL, ITEM_SEPARATOR, showUnsupportedSopInfoCheckbox));
    panel3.setBorder(GuiUtils.getTitledBorder(Messages.getString("notifications")));
    add(panel3);

    add(GuiUtils.boxYLastElement(LAST_FILLER_HEIGHT));

    getProperties().setProperty(PreferenceDialog.KEY_SHOW_APPLY, Boolean.TRUE.toString());
    getProperties().setProperty(PreferenceDialog.KEY_SHOW_RESTORE, Boolean.TRUE.toString());
    getProperties()
        .setProperty(
            PreferenceDialog.KEY_HELP,
            "read-studies/open-browse/dicom-explorer/#preferences"); // NON-NLS
  }

  @Override
  public void resetToDefaultValues() {
    WProperties preferences = GuiUtils.getUICore().getSystemPreferences();
    GuiUtils.getUICore()
        .getSystemPreferences()
        .resetProperty(DOWNLOAD_IMMEDIATELY, Boolean.TRUE.toString());
    downloadImmediatelyCheckbox.setSelected(
        preferences.getBooleanProperty(DOWNLOAD_IMMEDIATELY, true));

    preferences.resetProperty(
        STUDY_DATE_SORTING, String.valueOf(SortingTime.INVERSE_CHRONOLOGICAL.getId()));
    studyDateSortingComboBox.setSelectedItem(DicomSorter.getStudyDateSorting());

    Settings.reset(ExplorerSettings.PATIENT_OPENING);
    patientOpeningComboBox.setSelectedItem(Settings.get(ExplorerSettings.PATIENT_OPENING));

    Settings.reset(ExplorerSettings.PATIENT_OPENING);
    patientOpeningComboBox.setSelectedItem(Settings.get(ExplorerSettings.PATIENT_OPENING));

    preferences.resetProperty(LoadDicom.SHOW_UNSUPPORTED_SOP_CLASS_INFO, Boolean.TRUE.toString());
    showUnsupportedSopInfoCheckbox.setSelected(
        preferences.getBooleanProperty(LoadDicom.SHOW_UNSUPPORTED_SOP_CLASS_INFO, true));
  }

  @Override
  public void closeAdditionalWindow() {
    WProperties preferences = GuiUtils.getUICore().getSystemPreferences();
    preferences.putBooleanProperty(DOWNLOAD_IMMEDIATELY, downloadImmediatelyCheckbox.isSelected());

    SortingTime sortingTime = (SortingTime) studyDateSortingComboBox.getSelectedItem();
    if (sortingTime != null) {
      preferences.putIntProperty(STUDY_DATE_SORTING, sortingTime.getId());
    }

    if (patientOpeningComboBox.getSelectedItem() instanceof PatientOpening opening
        && opening != Settings.get(ExplorerSettings.PATIENT_OPENING)) {
      Settings.set(ExplorerSettings.PATIENT_OPENING, opening);
    }

    if (patientOpeningComboBox.getSelectedItem() instanceof PatientOpening opening
        && opening != Settings.get(ExplorerSettings.PATIENT_OPENING)) {
      Settings.set(ExplorerSettings.PATIENT_OPENING, opening);
    }

    preferences.putBooleanProperty(
        LoadDicom.SHOW_UNSUPPORTED_SOP_CLASS_INFO, showUnsupportedSopInfoCheckbox.isSelected());

    GuiUtils.getUICore().saveSystemPreferences();
  }

  private static String patientOpeningTitle(PatientOpening opening) {
    return switch (opening) {
      case AUTO -> Messages.format("DicomExplorerPrefView.patients.auto", opening.maxPerLoad());
      case ALL -> Messages.getString("DicomExplorerPrefView.patients.all");
      case ONE -> Messages.getString("DicomExplorerPrefView.patients.one");
    };
  }

  /** Returns the user-configured default series filter mode, falling back to {@code TEXT}. */
  public static SeriesFilter.Mode getDefaultFilterMode() {
    String value =
        GuiUtils.getUICore()
            .getSystemPreferences()
            .getProperty(FILTER_DEFAULT_MODE, SeriesFilter.Mode.TEXT.name());
    try {
      return SeriesFilter.Mode.valueOf(value);
    } catch (IllegalArgumentException e) {
      return SeriesFilter.Mode.TEXT;
    }
  }
}
