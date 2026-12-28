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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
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
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.Messages;
import org.weasis.dicom.explorer.items.DownloadSummary;
import org.weasis.dicom.explorer.items.ItemActions;
import org.weasis.dicom.explorer.items.SeriesItem;
import org.weasis.dicom.explorer.items.StudyContents;
import org.weasis.launcher.UiOrientation;

/**
 * A card of the study cards mode: date and time before the latest study, modalities and
 * description, a row of up to four series pictures, the series, image and object counts, the
 * download state, the hanging protocol; marked when a series of it is open or selected. The compact
 * form (the study column beside the series) leaves out the pictures. A click opens the study.
 */
final class StudyCard extends JComponent implements CardGridPanel.Cell {

  private static final int PAD = 8;
  private static final int MOSAIC = 4;

  private final DicomExplorer explorer;
  private final CardThumbnails images;
  private final MediaSeriesGroup study;
  private final StudyContents contents;
  private final List<SeriesItem> visible;
  private final String when;
  private final boolean compact;
  private final boolean opened;
  private boolean hover;

  StudyCard(
      DicomExplorer explorer,
      CardThumbnails images,
      StudyContents contents,
      List<SeriesItem> visible,
      String when,
      boolean compact,
      boolean opened,
      Runnable open) {
    this.explorer = Objects.requireNonNull(explorer);
    this.images = Objects.requireNonNull(images);
    this.contents = Objects.requireNonNull(contents);
    this.study = contents.study();
    this.visible = List.copyOf(visible);
    this.when = StringUtil.getEmptyStringIfNull(when);
    this.compact = compact;
    this.opened = opened;
    setOpaque(false);
    setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    ToolTipManager.sharedInstance().registerComponent(this);
    addMouseListener(
        new MouseAdapter() {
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
              open.run();
            }
          }
        });
  }

  private void showMenu(MouseEvent e) {
    if (e.isPopupTrigger()) {
      JPopupMenu menu = menu();
      if (menu.getComponentCount() > 0) {
        menu.show(this, e.getX(), e.getY());
      }
    }
  }

  /** Download all while series are missing, then the actions of the plugins on the study. */
  JPopupMenu menu() {
    JPopupMenu menu = new JPopupMenu();
    DicomModel model = explorer.getDataExplorerModel();
    if (DownloadSummary.of(contents).hasPending()) {
      JMenuItem download = new JMenuItem(Messages.getString("StudyContentTool.download_all"));
      download.addActionListener(_ -> ItemActions.downloadAll(StudyContents.of(model, study)));
      menu.add(download);
    }
    ExplorerActionMenus.addTo(menu, model, study, List.copyOf(explorer.getSelectionList()));
    ComparisonMenus.addForStudy(menu, model, study);
    return menu;
  }

  @Override
  public String getToolTipText(MouseEvent event) {
    // Read when shown, under the mask of the display
    String text =
        ItemTexts.studyText(explorer, study, contents) + "  •  " + ItemTexts.counts(visible);
    String hint = hint();
    return hint.isEmpty() ? text : text + "  •  " + hint;
  }

  private String hint() {
    return ItemTexts.opensWith(explorer, study);
  }

  /** The mark of the study: active when one of its series is, else open when one is open. */
  private SeriesState state() {
    boolean open = false;
    for (SeriesItem item : visible) {
      SeriesState state = SeriesState.of(item.series());
      if (state.active()) {
        return state;
      }
      open |= state.open();
    }
    return new SeriesState(open, false, null, 0, 0);
  }

  private boolean holdsSelection() {
    return visible.stream().anyMatch(i -> explorer.getSelectionList().contains(i.series()));
  }

  private String date() {
    String date = ItemTexts.formatted(study, Tag.StudyDate);
    return date.isEmpty() ? ItemTexts.studyTitle(study) : date;
  }

  private String description() {
    return ItemTexts.formatted(study, Tag.StudyDescription);
  }

  private String modalities() {
    Set<String> set = new LinkedHashSet<>();
    for (SeriesItem item : visible) {
      if (StringUtil.hasText(item.modality())) {
        set.add(item.modality());
      }
    }
    return String.join(" ", set);
  }

  private String footer() {
    List<String> parts = new ArrayList<>();
    parts.add(ItemTexts.counts(visible));
    String objects = ItemTexts.objectCounts(explorer, contents);
    if (!objects.isEmpty()) {
      parts.add(objects);
    }
    String download = ItemTexts.downloadLine(contents);
    if (!download.isEmpty()) {
      parts.add(download);
    }
    return UiOrientation.join(" · ", parts);
  }

  private int lineHeights() {
    FontMetrics title = getFontMetrics(FontItem.SMALL_SEMIBOLD.getFont());
    FontMetrics mini = getFontMetrics(FontItem.MINI.getFont());
    return title.getHeight() + GuiUtils.getScaleLength(2) + mini.getHeight();
  }

  private static int pictureSize(int width) {
    int pad = GuiUtils.getScaleLength(PAD);
    int gap = GuiUtils.getScaleLength(4);
    int size = (width - 2 * pad - gap * (MOSAIC - 1)) / MOSAIC;
    return Math.clamp(size, GuiUtils.getScaleLength(24), GuiUtils.getScaleLength(110));
  }

  @Override
  public int cellHeight(int width, int columns) {
    int pad = GuiUtils.getScaleLength(PAD);
    int h = pad + lineHeights() + pad;
    if (!compact) {
      FontMetrics mini = getFontMetrics(FontItem.MINI.getFont());
      h += pictureSize(width) + GuiUtils.getScaleLength(6) + 2 * mini.getHeight() + pad / 2;
    }
    return h;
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
    int arc = GuiUtils.getScaleLength(8);
    Color base = CardThumbnails.color("List.background", Color.DARK_GRAY);
    Color fg = CardThumbnails.color("List.foreground", Color.LIGHT_GRAY);
    Color back = CardThumbnails.blend(base, fg, hover ? 0.12 : 0.06);
    Color muted = CardThumbnails.blend(fg, back, 0.38);
    Color accent = CardThumbnails.relatedColor();
    boolean selected = holdsSelection();
    if (selected) {
      back = CardThumbnails.blend(back, accent, 0.18);
    }
    g.setColor(back);
    g.fillRoundRect(0, 0, w, h, arc, arc);
    if (opened) {
      g.setColor(accent);
      g.setStroke(new BasicStroke(GuiUtils.getScaleLength(2)));
      g.drawRoundRect(1, 1, w - 3, h - 3, arc, arc);
    }
    FontMetrics tfm = g.getFontMetrics(FontItem.SMALL_SEMIBOLD.getFont());
    FontMetrics mfm = g.getFontMetrics(FontItem.MINI.getFont());
    int inner = w - 2 * pad;

    // Open mark and date on the left, time before the latest study on the right
    int y = pad;
    int whenWidth = mfm.stringWidth(when);
    g.setFont(FontItem.MINI.getFont());
    g.setColor(muted);
    g.drawString(
        when, w - pad - whenWidth, y + (tfm.getHeight() - mfm.getHeight()) / 2 + mfm.getAscent());
    int left = pad;
    SeriesState state = state();
    if (state.open()) {
      int size = GuiUtils.getScaleLength(10);
      state.paintOpenMark(g, left, y + (tfm.getHeight() - size) / 2, size);
      left += size + GuiUtils.getScaleLength(5);
    }
    g.setFont(FontItem.SMALL_SEMIBOLD.getFont());
    g.setColor(fg);
    g.drawString(
        SeriesCard.fit(date(), tfm, w - pad - left - whenWidth - GuiUtils.getScaleLength(6)),
        left,
        y + tfm.getAscent());
    y += tfm.getHeight() + GuiUtils.getScaleLength(2);

    // Modalities in the accent, then the description
    int x = pad;
    String modalities = modalities();
    g.setFont(FontItem.MINI_SEMIBOLD.getFont());
    if (!modalities.isEmpty()) {
      g.setColor(accent);
      g.drawString(modalities, x, y + mfm.getAscent());
      x += g.getFontMetrics().stringWidth(modalities) + GuiUtils.getScaleLength(6);
    }
    g.setFont(FontItem.MINI.getFont());
    g.setColor(fg);
    g.drawString(SeriesCard.fit(description(), mfm, w - pad - x), x, y + mfm.getAscent());
    y += mfm.getHeight();

    if (compact) {
      return;
    }
    y += GuiUtils.getScaleLength(6);
    int size = pictureSize(w);
    int gap = GuiUtils.getScaleLength(4);
    for (int i = 0; i < Math.min(MOSAIC, visible.size()); i++) {
      int px = pad + i * (size + gap);
      DicomSeries series = visible.get(i).series();
      CardThumbnails.draw(g, images.get(series, size), px, y, size, size);
      int mark = GuiUtils.getScaleLength(8);
      SeriesState.of(series).paintOpenMark(g, px + gap / 2, y + gap / 2, mark);
      if (explorer.getSelectionList().contains(series)) {
        g.setColor(accent);
        g.setStroke(new BasicStroke(GuiUtils.getScaleLength(2)));
        g.drawRoundRect(px, y, size - 1, size - 1, arc, arc);
      }
    }
    y += size + pad / 2;
    g.setColor(muted);
    g.drawString(SeriesCard.fit(footer(), mfm, inner), pad, y + mfm.getAscent());
    y += mfm.getHeight();
    g.drawString(SeriesCard.fit(hint(), mfm, inner), pad, y + mfm.getAscent());
  }
}
