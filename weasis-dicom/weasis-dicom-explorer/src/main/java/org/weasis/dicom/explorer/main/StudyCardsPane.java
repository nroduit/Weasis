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

import com.formdev.flatlaf.FlatClientProperties;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Rectangle;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import net.miginfocom.swing.MigLayout;
import org.dcm4che3.data.Tag;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.util.FontItem;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.Messages;
import org.weasis.dicom.explorer.items.SeriesItem;
import org.weasis.dicom.explorer.items.StudyContents;

/**
 * The study cards mode: a grid of one card per study of the selected patient; a click opens the
 * study. Opened in a wide panel, the studies become a column beside the series cards of the opened
 * study (master and detail); in a narrow one, the series cards replace the grid under a back bar. A
 * patient with one study opens it directly.
 */
final class StudyCardsPane extends JPanel implements ExplorerBody, Scrollable {

  /** Width (logical pixels) from which an opened study shows the study column beside it. */
  static final int WIDE = 520;

  private static final int MASTER_WIDTH = 210;

  private final DicomExplorer explorer;
  private final CardThumbnails images = new CardThumbnails(this::repaint);
  private final SeriesFollower follower = new SeriesFollower(_ -> repaintCards());
  private final SeriesSelectionModel.SelectionChangeListener selectionListener =
      _ -> repaintCards();
  private final SeriesCardsPane seriesPane;
  private final CardGridPanel overview;
  private final CardGridPanel master = new CardGridPanel(10_000);
  private final JScrollPane masterScroll = new JScrollPane(master);
  private final JScrollPane detailScroll = new JScrollPane();
  private final JPanel backBar = new JPanel(new MigLayout("ins 2 4 2 4, fillx", "[]")); // NON-NLS
  private String openStudyUID;
  private boolean wideLayout;
  private int shownStudies;

  StudyCardsPane(DicomExplorer explorer) {
    super(new BorderLayout());
    this.explorer = Objects.requireNonNull(explorer);
    this.seriesPane = new SeriesCardsPane(explorer);
    this.overview = new CardGridPanel(studyWidth(explorer.getListDensity()));
    explorer.getSelectionList().addSelectionChangeListener(selectionListener);
    setOpaque(false);
    int inset = GuiUtils.getScaleLength(4);
    overview.setBorder(BorderFactory.createEmptyBorder(inset, inset, inset, inset));
    master.setBorder(BorderFactory.createEmptyBorder(inset, inset, inset, inset));
    for (JScrollPane scroll : List.of(masterScroll, detailScroll)) {
      scroll.setBorder(BorderFactory.createEmptyBorder());
      scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
      scroll.getVerticalScrollBar().setUnitIncrement(16);
    }
    masterScroll.setBorder(
        BorderFactory.createMatteBorder(
            0, 0, 0, 1, CardThumbnails.color("Separator.foreground", java.awt.Color.GRAY)));
    JButton back = new JButton("‹ " + Messages.getString("DicomExplorer.all_studies"));
    back.setFont(FontItem.SMALL.getFont());
    back.putClientProperty(
        FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
    back.addActionListener(_ -> openStudy(null));
    backBar.add(back);
    backBar.setOpaque(false);
    addComponentListener(
        new ComponentAdapter() {
          @Override
          public void componentResized(ComponentEvent e) {
            // one study is never shown beside a list of studies: its width changes nothing
            if (openStudyUID != null && wantsWide() != wideLayout) {
              rebuild();
            }
          }
        });
  }

  /** Study card width by density, in logical pixels. */
  static int studyWidth(ListDensity density) {
    return switch (density) {
      case SMALL -> 190;
      case MEDIUM -> 230;
      case LARGE -> 300;
    };
  }

  private void repaintCards() {
    overview.repaint();
    master.repaint();
  }

  private boolean isWide() {
    return getWidth() >= GuiUtils.getScaleLength(WIDE);
  }

  /** The studies beside the opened one: when the pane is wide enough and there are several. */
  private boolean wantsWide() {
    return isWide() && shownStudies > 1;
  }

  /** The opened study, null for the grid of all the studies. */
  String getOpenStudyUID() {
    return openStudyUID;
  }

  /** Opens a study (null shows all the studies). */
  void openStudy(String studyUID) {
    openStudyUID = studyUID;
    rebuild();
  }

  @Override
  public JComponent component() {
    return this;
  }

  @Override
  public void refresh() {
    rebuild();
  }

  /** A study with its contents and the series the filter keeps. */
  private record Shown(StudyContents contents, List<SeriesItem> visible) {}

  private List<Shown> shownStudies() {
    DicomModel model = explorer.getDataExplorerModel();
    MediaSeriesGroup patient = explorer.getSelectedPatient();
    SeriesFilter filter = explorer.getSeriesFilter();
    List<Shown> list = new ArrayList<>();
    if (patient != null) {
      for (Map.Entry<MediaSeriesGroup, StudyContents> ofStudy :
          StudyContents.ofPatient(model, patient).entrySet()) {
        MediaSeriesGroup study = ofStudy.getKey();
        StudyContents contents = ofStudy.getValue();
        List<SeriesItem> visible =
            contents.series().stream().filter(s -> filter.test(s.series(), study)).toList();
        if (filter.keepsStudy(study, !visible.isEmpty(), contents.hasObjects())) {
          list.add(new Shown(contents, visible));
        }
      }
    }
    return list;
  }

  private void rebuild() {
    List<Shown> studies = shownStudies();
    if (studies.size() == 1) {
      openStudyUID = studies.getFirst().contents().studyUID();
    } else if (openStudyUID != null
        && studies.stream().noneMatch(s -> openStudyUID.equals(s.contents().studyUID()))) {
      openStudyUID = null;
    }
    Latest latest = Latest.of(studies.stream().map(s -> s.contents().study()).toList());
    removeAll();
    List<DicomSeries> pictured = new ArrayList<>();
    if (openStudyUID == null) {
      wideLayout = false;
      overview.removeAll();
      for (Shown s : studies) {
        overview.add(card(s, latest, false));
        s.visible().stream().limit(4).forEach(i -> pictured.add(i.series()));
      }
      add(overview, BorderLayout.CENTER);
    } else {
      String uid = openStudyUID;
      seriesPane.setStudyScope(
          st -> uid.equals(TagD.getTagValue(st, Tag.StudyInstanceUID, String.class)), false);
      seriesPane.refresh();
      shownStudies = studies.size();
      wideLayout = wantsWide();
      if (wideLayout) {
        master.removeAll();
        for (Shown s : studies) {
          master.add(card(s, latest, true));
        }
        masterScroll.setPreferredSize(new Dimension(GuiUtils.getScaleLength(MASTER_WIDTH), 10));
        detailScroll.setViewportView(seriesPane);
        add(masterScroll, BorderLayout.LINE_START);
        add(detailScroll, BorderLayout.CENTER);
      } else {
        if (studies.size() > 1) {
          add(backBar, BorderLayout.NORTH);
        }
        add(seriesPane, BorderLayout.CENTER);
      }
    }
    images.retain(pictured);
    follower.follow(
        studies.stream().flatMap(s -> s.visible().stream()).map(SeriesItem::series).toList());
    revalidate();
    repaint();
    if (getParent() != null) {
      getParent().revalidate();
    }
  }

  private StudyCard card(Shown s, Latest latest, boolean compact) {
    String uid = s.contents().studyUID();
    return new StudyCard(
        explorer,
        images,
        s.contents(),
        s.visible(),
        latest.when(s.contents().study()),
        compact,
        uid != null && uid.equals(openStudyUID),
        () -> openStudy(uid));
  }

  /**
   * The last day the patient was examined and the studies that are the most recent of it.
   *
   * @param studies one study, or all those of the day when their times do not tell them apart
   */
  record Latest(LocalDate date, Set<MediaSeriesGroup> studies) {

    static Latest of(List<MediaSeriesGroup> all) {
      LocalDate date =
          all.stream()
              .map(StudyStripPane::maskedDate)
              .filter(Objects::nonNull)
              .max(LocalDate::compareTo)
              .orElse(null);
      if (date == null) {
        return new Latest(null, Set.of());
      }
      List<MediaSeriesGroup> day =
          all.stream().filter(s -> date.equals(StudyStripPane.maskedDate(s))).toList();
      List<LocalTime> times = day.stream().map(Latest::timeOf).toList();
      if (times.contains(null)) {
        return new Latest(date, Set.copyOf(day)); // unknown: none is put after the others
      }
      LocalTime last = times.stream().max(LocalTime::compareTo).orElseThrow();
      return new Latest(
          date,
          day.stream().filter(s -> last.equals(timeOf(s))).collect(Collectors.toUnmodifiableSet()));
    }

    private static LocalTime timeOf(MediaSeriesGroup study) {
      return TagD.getTagValue(study, Tag.StudyTime, LocalTime.class);
    }

    /** "Latest", "Same day" or the time before the latest study, empty without a date. */
    String when(MediaSeriesGroup study) {
      LocalDate day = StudyStripPane.maskedDate(study);
      if (day == null || date == null) {
        return "";
      }
      if (day.equals(date)) {
        return Messages.getString(
            studies.contains(study)
                ? "DicomExplorer.study_latest"
                : "DicomExplorer.study_same_day");
      }
      return Messages.format(
          "DicomExplorer.study_before", StudyStripPane.Interval.between(day, date).text());
    }
  }

  @Override
  public void reveal(DicomSeries series) {
    MediaSeriesGroup study = explorer.getDataExplorerModel().getParent(series, DicomModel.study);
    String uid = study == null ? null : TagD.getTagValue(study, Tag.StudyInstanceUID, String.class);
    if (uid != null && !uid.equals(openStudyUID)) {
      openStudy(uid);
    }
    SwingUtilities.invokeLater(() -> seriesPane.reveal(series));
  }

  @Override
  public List<DicomSeries> shownSeries() {
    return openStudyUID == null ? List.of() : seriesPane.shownSeries();
  }

  @Override
  public void scrollTo(DicomSeries series) {
    if (openStudyUID != null) {
      seriesPane.scrollTo(series); // a series of another study has no card there
    }
  }

  @Override
  public void applyDensity(ListDensity density) {
    overview.setMinCellWidth(studyWidth(density));
    seriesPane.applyDensity(density);
  }

  @Override
  public void dispose() {
    explorer.getSelectionList().removeSelectionChangeListener(selectionListener);
    follower.dispose();
    images.dispose();
    seriesPane.dispose();
  }

  // --- Scrollable: the grid scrolls in the explorer's scroll pane; the master and detail layout
  // fills the viewport and scrolls its two columns on their own.

  @Override
  public Dimension getPreferredSize() {
    Dimension size = super.getPreferredSize();
    if (wideLayout) {
      return size;
    }
    return CardGridPanel.steadySize(this, size, openStudyUID == null ? overview : seriesPane);
  }

  @Override
  public Dimension getPreferredScrollableViewportSize() {
    return getPreferredSize();
  }

  @Override
  public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
    return GuiUtils.getScaleLength(24);
  }

  @Override
  public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
    return orientation == SwingConstants.VERTICAL ? visibleRect.height : visibleRect.width;
  }

  @Override
  public boolean getScrollableTracksViewportWidth() {
    return true;
  }

  @Override
  public boolean getScrollableTracksViewportHeight() {
    return wideLayout;
  }
}
