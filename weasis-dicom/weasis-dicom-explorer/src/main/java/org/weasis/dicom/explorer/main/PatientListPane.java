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

import java.awt.Component;
import java.util.ArrayList;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.explorer.items.SeriesItem;
import org.weasis.dicom.explorer.items.StudyContents;

/**
 * The list of all the patients loaded, one card each, shown in place of the series of the selected
 * patient. A click shows the studies of the patient.
 */
final class PatientListPane extends CardGridPanel implements ExplorerBody {

  /** Card width in logical pixels: one column in the side panel at its usual width. */
  private static final int CARD_WIDTH = 260;

  private final DicomExplorer explorer;
  private final SeriesFollower follower = new SeriesFollower(_ -> repaint());

  PatientListPane(DicomExplorer explorer) {
    super(CARD_WIDTH);
    this.explorer = explorer;
    int inset = GuiUtils.getScaleLength(4);
    setBorder(BorderFactory.createEmptyBorder(inset, inset, inset, inset));
  }

  @Override
  public JComponent component() {
    return this;
  }

  @Override
  public void refresh() {
    removeAll();
    List<DicomSeries> series = new ArrayList<>();
    for (MediaSeriesGroup patient : StudyContents.patientsOf(explorer.getDataExplorerModel())) {
      PatientCard card = new PatientCard(explorer, patient);
      if (!card.series().isEmpty()) {
        add(card);
        card.series().stream().map(SeriesItem::series).forEach(series::add);
      }
    }
    follower.follow(series);
    revalidate();
    repaint();
  }

  /** The list has no series to point at: the patient of the series is marked by its card. */
  @Override
  public void reveal(DicomSeries series) {
    scrollTo(series);
  }

  @Override
  public List<DicomSeries> shownSeries() {
    return List.of();
  }

  @Override
  public void scrollTo(DicomSeries series) {
    for (Component c : getComponents()) {
      if (c instanceof PatientCard card
          && card.series().stream().anyMatch(i -> i.series() == series)) {
        scrollRectToVisible(card.getBounds());
        return;
      }
    }
  }

  /** Brings the card of the selected patient into view. */
  void scrollToSelected() {
    MediaSeriesGroup selected = explorer.getSelectedPatient();
    for (Component c : getComponents()) {
      if (c instanceof PatientCard card && card.patient().equals(selected)) {
        scrollRectToVisible(card.getBounds());
        return;
      }
    }
  }

  @Override
  public void applyDensity(ListDensity density) {
    // the cards have one size
  }

  @Override
  public void dispose() {
    follower.dispose();
  }
}
