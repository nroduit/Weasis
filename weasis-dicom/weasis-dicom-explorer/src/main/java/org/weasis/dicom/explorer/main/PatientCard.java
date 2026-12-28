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

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.TreeSet;
import java.util.stream.Collectors;
import javax.swing.JComponent;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import javax.swing.ToolTipManager;
import org.dcm4che3.data.Tag;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.SeriesState;
import org.weasis.core.api.util.FontItem;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.Messages;
import org.weasis.dicom.explorer.items.DownloadSummary;
import org.weasis.dicom.explorer.items.SeriesItem;
import org.weasis.dicom.explorer.items.StudyContents;
import org.weasis.launcher.UiOrientation;

/**
 * A card of the list of the patients: the name with the date of the latest study, the identifier,
 * birth date and sex that tell two patients apart, the modalities, the studies, series and images,
 * the download state. The card of the selected patient is tinted; the disc marks a patient shown in
 * a viewer.
 */
final class PatientCard extends JComponent implements CardGridPanel.Cell {

  private static final int PAD = 8;

  /** Fewer characters of a cut identifier tell nothing. */
  private static final int MIN_ID = 4;

  private final DicomExplorer explorer;
  private final MediaSeriesGroup patient;
  private final List<SeriesItem> series = new ArrayList<>();
  private final String name;
  private final String patientId;
  private final String birthAndSex;
  private final String latest;
  private final String modalities;
  private final String counts;
  private boolean hover;

  PatientCard(DicomExplorer explorer, MediaSeriesGroup patient) {
    this.explorer = Objects.requireNonNull(explorer);
    this.patient = Objects.requireNonNull(patient);
    DicomModel model = explorer.getDataExplorerModel();
    List<MediaSeriesGroup> studies = StudyContents.studiesOf(model, patient);
    MediaSeriesGroup recent = null;
    for (MediaSeriesGroup study : studies) {
      series.addAll(StudyContents.of(model, study).series());
      var date = StudyStripPane.maskedDate(study);
      if (date != null
          && (recent == null
              || date.isAfter(Objects.requireNonNull(StudyStripPane.maskedDate(recent))))) {
        recent = study;
      }
    }
    this.name = ItemTexts.formatted(patient, Tag.PatientName);
    this.patientId = ItemTexts.formatted(patient, Tag.PatientID);
    this.birthAndSex =
        UiOrientation.join(
            " · ",
            List.of(
                ItemTexts.formatted(patient, Tag.PatientBirthDate),
                ItemTexts.formatted(patient, Tag.PatientSex)));
    this.latest = recent == null ? "" : ItemTexts.formatted(recent, Tag.StudyDate);
    this.modalities =
        String.join(
            " ",
            series.stream()
                .map(SeriesItem::modality)
                .filter(StringUtil::hasText)
                .collect(Collectors.toCollection(TreeSet::new)));
    int images = series.stream().mapToInt(i -> i.series().size(null)).sum();
    this.counts =
        UiOrientation.join(
            " · ",
            List.of(
                Messages.format("DicomExplorer.card_studies", studies.size()),
                Messages.format("DicomExplorer.card_series", series.size()),
                images > 0 ? Messages.format("DicomExplorer.card_images", images) : ""));
    setOpaque(false);
    setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    ToolTipManager.sharedInstance().registerComponent(this);
    addMouseListener(new CardMouse());
  }

  MediaSeriesGroup patient() {
    return patient;
  }

  List<SeriesItem> series() {
    return series;
  }

  private final class CardMouse extends MouseAdapter {
    @Override
    public void mouseEntered(MouseEvent e) {
      hover = true;
      repaint();
    }

    @Override
    public void mouseExited(MouseEvent e) {
      hover = false;
      repaint();
    }

    @Override
    public void mousePressed(MouseEvent e) {
      showMenu(e);
    }

    @Override
    public void mouseReleased(MouseEvent e) {
      showMenu(e);
    }

    @Override
    public void mouseClicked(MouseEvent e) {
      if (SwingUtilities.isLeftMouseButton(e)) {
        explorer.selectPatient(patient);
      }
    }

    private void showMenu(MouseEvent e) {
      if (e.isPopupTrigger()) {
        menu().show(PatientCard.this, e.getX(), e.getY());
      }
    }
  }

  JPopupMenu menu() {
    JPopupMenu menu = new JPopupMenu();
    JMenuItem open = new JMenuItem(Messages.getString("DicomExplorer.open_patient"));
    open.addActionListener(_ -> explorer.openPatient(patient));
    menu.add(open);
    JMenuItem remove = new JMenuItem(Messages.getString("DicomExplorer.rem_pat"));
    remove.addActionListener(_ -> explorer.getDataExplorerModel().removePatient(patient));
    menu.add(remove);
    return menu;
  }

  private String download() {
    DownloadSummary summary = DownloadSummary.of(series);
    return summary.isComplete()
        ? ""
        : Messages.format("StudyContentTool.downloaded", summary.complete(), summary.total());
  }

  @Override
  public String getToolTipText(MouseEvent event) {
    return UiOrientation.join(
        "  •  ", List.of(name, patientId, birthAndSex, modalities, counts, download()));
  }

  /** The identifier, birth date and sex: a long identifier is cut before it hides the others. */
  static String identity(String id, String birthAndSex, FontMetrics fm, int width) {
    if (birthAndSex.isEmpty() || id.isEmpty()) {
      return SeriesCard.fit(id + birthAndSex, fm, width);
    }
    String rest = " · " + birthAndSex;
    String shown = SeriesCard.fit(id, fm, width - fm.stringWidth(rest));
    boolean tooShort = !shown.equals(id) && shown.length() < MIN_ID;
    return SeriesCard.fit(
        tooShort ? birthAndSex : UiOrientation.join(" · ", List.of(shown, birthAndSex)), fm, width);
  }

  /** The mark of the patient: active when one of its series is, else open when one is open. */
  private SeriesState state() {
    boolean open = false;
    for (SeriesItem item : series) {
      SeriesState state = SeriesState.of(item.series());
      if (state.active()) {
        return state;
      }
      open |= state.open();
    }
    return new SeriesState(open, false, null, 0, 0);
  }

  @Override
  public int cellHeight(int width, int columns) {
    int mini = getFontMetrics(FontItem.MINI.getFont()).getHeight();
    int title = getFontMetrics(FontItem.SMALL_SEMIBOLD.getFont()).getHeight();
    return 2 * GuiUtils.getScaleLength(PAD) + title + 2 * mini + 2 * GuiUtils.getScaleLength(2);
  }

  @Override
  protected void paintComponent(Graphics graphics) {
    Graphics2D g = (Graphics2D) graphics.create();
    try {
      g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g.setRenderingHint(
          RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
      paintCard(g);
    } finally {
      g.dispose();
    }
  }

  private void paintCard(Graphics2D g) {
    int w = getWidth();
    int h = getHeight();
    int pad = GuiUtils.getScaleLength(PAD);
    int gap = GuiUtils.getScaleLength(2);
    int arc = GuiUtils.getScaleLength(8);
    Color fg = CardThumbnails.color("List.foreground", Color.LIGHT_GRAY);
    Color base = CardThumbnails.color("List.background", Color.DARK_GRAY);
    Color back = CardThumbnails.blend(base, fg, hover ? 0.12 : 0.06);
    Color muted = CardThumbnails.blend(fg, back, 0.38);
    Color accent = CardThumbnails.relatedColor();
    boolean current = patient.equals(explorer.getSelectedPatient());
    if (current) {
      back = CardThumbnails.blend(back, accent, 0.18);
    }
    g.setColor(back);
    g.fillRoundRect(0, 0, w, h, arc, arc);
    if (current) {
      g.setColor(accent);
      g.setStroke(new BasicStroke(GuiUtils.getScaleLength(1)));
      g.drawRoundRect(0, 0, w - 1, h - 1, arc, arc);
    }
    FontMetrics tfm = g.getFontMetrics(FontItem.SMALL_SEMIBOLD.getFont());
    FontMetrics mfm = g.getFontMetrics(FontItem.MINI.getFont());

    // The identity comes first: the name is cut last, the date of the latest study gives way
    int y = pad;
    int left = pad;
    SeriesState state = state();
    if (state.open()) {
      int size = GuiUtils.getScaleLength(10);
      state.paintOpenMark(g, left, y + (tfm.getHeight() - size) / 2, size);
      left += size + GuiUtils.getScaleLength(5);
    }
    int dateWidth = mfm.stringWidth(latest) + GuiUtils.getScaleLength(10);
    boolean dated = !latest.isEmpty() && left + tfm.stringWidth(name) + dateWidth <= w - pad;
    if (dated) {
      g.setFont(FontItem.MINI.getFont());
      g.setColor(muted);
      g.drawString(
          latest,
          w - pad - mfm.stringWidth(latest),
          y + (tfm.getHeight() - mfm.getHeight()) / 2 + mfm.getAscent());
    }
    g.setFont(FontItem.SMALL_SEMIBOLD.getFont());
    g.setColor(fg);
    g.drawString(SeriesCard.fit(name, tfm, w - pad - left), left, y + tfm.getAscent());
    y += tfm.getHeight() + gap;

    g.setFont(FontItem.MINI.getFont());
    g.drawString(identity(patientId, birthAndSex, mfm, w - 2 * pad), pad, y + mfm.getAscent());
    y += mfm.getHeight() + gap;

    int x = pad;
    if (!modalities.isEmpty()) {
      g.setFont(FontItem.MINI_SEMIBOLD.getFont());
      g.setColor(accent);
      g.drawString(modalities, x, y + mfm.getAscent());
      x += g.getFontMetrics().stringWidth(modalities) + GuiUtils.getScaleLength(6);
      g.setFont(FontItem.MINI.getFont());
    }
    g.setColor(muted);
    String download = download();
    String details = UiOrientation.join(" · ", List.of(download, counts));
    g.drawString(SeriesCard.fit(details, mfm, w - pad - x), x, y + mfm.getAscent());
  }
}
