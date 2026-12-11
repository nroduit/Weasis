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
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.ToolTipManager;
import org.dcm4che3.data.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.util.FontItem;
import org.weasis.core.ui.editor.ViewerOpenOptions;
import org.weasis.core.ui.editor.ViewerPlacement;
import org.weasis.core.ui.editor.ViewerPluginBuilder;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.hp.SeriesFeatureExtractor;
import org.weasis.dicom.codec.hp.SeriesFeatures;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.Messages;
import org.weasis.dicom.explorer.hp.HpStudies;
import org.weasis.dicom.explorer.items.ObjectItem;
import org.weasis.dicom.explorer.items.SeriesItem;
import org.weasis.dicom.explorer.items.StudyContents;

/**
 * The comparison board: one column per study (the latest first), one row per kind of series matched
 * across the studies with the series features of the hanging protocol engine, so a row reads as the
 * same acquisition over time. The study headers and the row labels stay in place while the cards
 * scroll. A row opens side by side. Narrower than two columns, the board gives way to the study
 * cards.
 */
final class ComparisonPane extends JPanel implements ExplorerBody, Scrollable, SeriesCard.Context {
  private static final Logger LOGGER = LoggerFactory.getLogger(ComparisonPane.class);

  private static final int PAD = 6;
  private static final int GAP = 6;
  private static final int LABEL_WIDTH = 150;

  private final DicomExplorer explorer;
  private final CardThumbnails images = new CardThumbnails(this::repaint);
  private final SeriesFrames frames = new SeriesFrames(this::repaint);
  private final SeriesFeatureExtractor extractor = HpStudies.extractor();
  private final SeriesSelectionModel.SelectionChangeListener selectionListener = _ -> repaint();
  private final JPanel cells = fixedPanel();
  private final JPanel columnHeader = fixedPanel();
  private final JPanel rowHeader = fixedPanel();
  private final JScrollPane boardScroll = new JScrollPane(cells);
  private final JScrollPane cardsScroll = new JScrollPane();
  private StudyCardsPane studyCards;
  private int columnCount;
  private boolean narrowLayout;

  /** A study column: the study, its series kept by the filter. */
  private record Column(MediaSeriesGroup study, List<SeriesItem> series) {}

  ComparisonPane(DicomExplorer explorer) {
    super(new BorderLayout());
    this.explorer = Objects.requireNonNull(explorer);
    setOpaque(false);
    boardScroll.setBorder(BorderFactory.createEmptyBorder());
    boardScroll.setColumnHeaderView(columnHeader);
    boardScroll.setRowHeaderView(rowHeader);
    boardScroll.getVerticalScrollBar().setUnitIncrement(16);
    boardScroll.getHorizontalScrollBar().setUnitIncrement(16);
    cardsScroll.setBorder(BorderFactory.createEmptyBorder());
    cardsScroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
    cardsScroll.getVerticalScrollBar().setUnitIncrement(16);
    explorer.getSelectionList().addSelectionChangeListener(selectionListener);
    addComponentListener(
        new ComponentAdapter() {
          @Override
          public void componentResized(ComponentEvent e) {
            if (isNarrow() != narrowLayout) {
              refresh();
            }
          }
        });
  }

  private static JPanel fixedPanel() {
    JPanel panel = new JPanel(null);
    panel.setOpaque(true);
    return panel;
  }

  // ----- metrics, in device-independent pixels scaled once

  private int cardWidth() {
    return GuiUtils.getScaleLength(SeriesCardsPane.minWidth(explorer.getListDensity()));
  }

  private int labelWidth() {
    return GuiUtils.getScaleLength(LABEL_WIDTH);
  }

  private boolean isNarrow() {
    int pad = GuiUtils.getScaleLength(PAD);
    int gap = GuiUtils.getScaleLength(GAP);
    int needed = 2 * pad + labelWidth() + 2 * (cardWidth() + gap);
    return getWidth() > 0 && getWidth() < needed;
  }

  @Override
  public JComponent component() {
    return this;
  }

  @Override
  public DicomExplorer explorer() {
    return explorer;
  }

  @Override
  public CardThumbnails images() {
    return images;
  }

  @Override
  public SeriesFrames frames() {
    return frames;
  }

  @Override
  public boolean isFocusedObject(ObjectItem item) {
    return false;
  }

  @Override
  public void focusObject(ObjectItem item) {
    explorer.focusItem(item);
  }

  private List<Column> columns() {
    DicomModel model = explorer.getDataExplorerModel();
    MediaSeriesGroup patient = explorer.getSelectedPatient();
    SeriesFilter filter = explorer.getSeriesFilter();
    List<Column> list = new ArrayList<>();
    if (patient != null) {
      for (MediaSeriesGroup study : StudyContents.studiesOf(model, patient)) {
        StudyContents contents = StudyContents.of(model, study);
        List<SeriesItem> visible =
            contents.series().stream().filter(s -> filter.test(s.series(), study)).toList();
        if (!visible.isEmpty()) {
          list.add(new Column(study, visible));
        }
      }
    }
    // The latest first: the current study leads, the priors follow back in time
    list.sort(
        Comparator.comparing(
            (Column c) -> StudyStripPane.maskedDate(c.study()),
            Comparator.nullsLast(Comparator.reverseOrder())));
    return list;
  }

  private SeriesFeatures features(DicomSeries series) {
    try {
      return extractor.of(series);
    } catch (RuntimeException e) {
      LOGGER.debug("No features for {}", series, e);
      return null;
    }
  }

  private String kindOf(SeriesItem item) {
    SeriesFeatures f = features(item.series());
    if (f == null) {
      // Without features, a series only matches the same description
      return StringUtil.getEmptyStringIfNull(item.modality())
          + "|"
          + ItemTexts.formatted(item.series(), Tag.SeriesDescription);
    }
    return SeriesRows.kindOf(f);
  }

  @Override
  public void refresh() {
    removeAll();
    List<Column> columns = columns();
    narrowLayout = isNarrow() || columns.size() < 2;
    if (narrowLayout) {
      if (studyCards == null) {
        studyCards = new StudyCardsPane(explorer);
        cardsScroll.setViewportView(studyCards);
      }
      studyCards.refresh();
      add(cardsScroll, BorderLayout.CENTER);
    } else {
      buildBoard(columns);
      add(boardScroll, BorderLayout.CENTER);
    }
    revalidate();
    repaint();
  }

  private void buildBoard(List<Column> columns) {
    cells.removeAll();
    columnHeader.removeAll();
    rowHeader.removeAll();
    List<SeriesRows.Row<SeriesItem>> rows =
        SeriesRows.match(columns.stream().map(Column::series).toList(), this::kindOf);
    columnCount = columns.size();

    int pad = GuiUtils.getScaleLength(PAD);
    int gap = GuiUtils.getScaleLength(GAP);
    int cw = cardWidth();
    int lw = labelWidth();
    FontMetrics title = getFontMetrics(FontItem.SMALL_SEMIBOLD.getFont());
    FontMetrics mini = getFontMetrics(FontItem.MINI.getFont());
    int headerHeight = pad + title.getHeight() + 2 * mini.getHeight() + pad;

    LocalDate latest =
        columns.isEmpty() ? null : StudyStripPane.maskedDate(columns.getFirst().study());
    for (int c = 0; c < columns.size(); c++) {
      Column column = columns.get(c);
      StudyHeader header = new StudyHeader(column.study(), column.series(), latest, c == 0);
      header.setBounds(pad + c * (cw + gap), 0, cw, headerHeight);
      columnHeader.add(header);
    }
    int width = 2 * pad + columns.size() * (cw + gap) - gap;
    columnHeader.setPreferredSize(new Dimension(width, headerHeight));

    List<DicomSeries> shown = new ArrayList<>();
    int y = pad;
    for (SeriesRows.Row<SeriesItem> row : rows) {
      List<SeriesCard> rowCards = new ArrayList<>();
      int rowHeight = 0;
      for (int c = 0; c < row.cells().size(); c++) {
        SeriesItem item = row.cells().get(c);
        JComponent cell;
        if (item == null) {
          cell = new Missing();
        } else {
          SeriesCard card = SeriesCard.of(this, item);
          rowCards.add(card);
          rowHeight = Math.max(rowHeight, card.cellHeight(cw, columns.size()));
          shown.add(item.series());
          cell = card;
        }
        cell.setBounds(pad + c * (cw + gap), y, cw, 0);
        cells.add(cell);
      }
      for (java.awt.Component cell : cells.getComponents()) {
        Rectangle b = cell.getBounds();
        if (b.y == y) {
          cell.setBounds(b.x, b.y, b.width, rowHeight);
        }
      }
      RowHeader header = new RowHeader(row);
      header.setBounds(0, y, lw, rowHeight);
      rowHeader.add(header);
      y += rowHeight + gap;
    }
    int height = y - gap + pad;
    cells.setPreferredSize(new Dimension(width, height));
    rowHeader.setPreferredSize(new Dimension(lw, height));
    JComponent corner = new Corner(columns.size(), rows.size());
    boardScroll.setCorner(JScrollPane.UPPER_LEFT_CORNER, corner);
    images.retain(shown);
    frames.retain(shown);
    cells.revalidate();
    columnHeader.revalidate();
    rowHeader.revalidate();
    boardScroll.revalidate();
    boardScroll.repaint();
  }

  /** Opens the series of a row side by side, the latest first. */
  static void openSideBySide(List<DicomSeries> series, DicomModel model) {
    if (series.isEmpty()) {
      return;
    }
    SeriesSelectionModel selection = ThumbnailMouseAndKeyAdapter.getSeriesSelectionModel();
    selection.setOpeningSeries(true);
    try {
      ViewerPluginBuilder.openInDefaultViewer(
          series,
          model,
          ViewerOpenOptions.builder()
              .placement(ViewerPlacement.newTab())
              .seriesCount(series.size())
              .build());
    } finally {
      selection.setOpeningSeries(false);
    }
  }

  @Override
  public void reveal(DicomSeries series) {
    if (narrowLayout && studyCards != null) {
      studyCards.reveal(series);
      return;
    }
    SwingUtilities.invokeLater(
        () -> {
          for (java.awt.Component c : cells.getComponents()) {
            if (c instanceof SeriesCard card && card.getSeries() == series) {
              cells.scrollRectToVisible(card.getBounds());
              return;
            }
          }
        });
  }

  @Override
  public void applyDensity(ListDensity density) {
    if (studyCards != null) {
      studyCards.applyDensity(density);
    }
    refresh();
  }

  @Override
  public void dispose() {
    explorer.getSelectionList().removeSelectionChangeListener(selectionListener);
    images.dispose();
    frames.dispose();
    if (studyCards != null) {
      studyCards.dispose();
    }
  }

  // ----- Scrollable: the pane fills the viewport, the board scrolls on its own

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
    return true;
  }

  // ----- painted parts: their texts are read at each paint, never kept (command masks)

  private static Color foreground() {
    return CardThumbnails.color("Label.foreground", Color.LIGHT_GRAY);
  }

  private static Color muted() {
    return CardThumbnails.blend(
        foreground(), CardThumbnails.color("Panel.background", Color.DARK_GRAY), 0.38);
  }

  private abstract static class Painted extends JComponent {
    @Override
    protected void paintComponent(Graphics graphics) {
      Graphics2D g = (Graphics2D) graphics.create();
      try {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(
            RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        paint(g);
      } finally {
        g.dispose();
      }
    }

    abstract void paint(Graphics2D g);

    /** Draws lines from the top, each cut to the width. */
    void lines(Graphics2D g, int x, int y, int width, Object... fontsAndTexts) {
      for (int i = 0; i + 2 < fontsAndTexts.length; i += 3) {
        Font font = (Font) fontsAndTexts[i];
        Color color = (Color) fontsAndTexts[i + 1];
        String text = (String) fontsAndTexts[i + 2];
        FontMetrics fm = g.getFontMetrics(font);
        if (StringUtil.hasText(text)) {
          g.setFont(font);
          g.setColor(color);
          g.drawString(SeriesCard.fit(text, fm, width), x, y + fm.getAscent());
        }
        y += fm.getHeight();
      }
    }
  }

  /** The head of a study column: date, time before the latest, modalities and description. */
  private final class StudyHeader extends Painted {
    private final MediaSeriesGroup study;
    private final List<SeriesItem> series;
    private final LocalDate latest;
    private final boolean current;

    StudyHeader(
        MediaSeriesGroup study, List<SeriesItem> series, LocalDate latest, boolean current) {
      this.study = study;
      this.series = series;
      this.latest = latest;
      this.current = current;
      ToolTipManager.sharedInstance().registerComponent(this);
    }

    @Override
    public String getToolTipText(MouseEvent event) {
      return ItemTexts.studyTitle(study);
    }

    @Override
    void paint(Graphics2D g) {
      int pad = GuiUtils.getScaleLength(PAD);
      Set<String> modalities = new TreeSet<>();
      series.forEach(
          s -> {
            if (StringUtil.hasText(s.modality())) {
              modalities.add(s.modality());
            }
          });
      String description = ItemTexts.formatted(study, Tag.StudyDescription);
      String kind = String.join(", ", modalities);
      String detail = description.isEmpty() ? kind : kind + " · " + description;
      lines(
          g,
          0,
          pad,
          getWidth(),
          FontItem.SMALL_SEMIBOLD.getFont(),
          foreground(),
          ItemTexts.formatted(study, Tag.StudyDate),
          FontItem.MINI.getFont(),
          current ? SeriesPane.relatedColor() : muted(),
          StudyCardsPane.when(study, latest),
          FontItem.MINI.getFont(),
          muted(),
          detail);
      int line = Math.max(2, GuiUtils.getScaleLength(2));
      g.setColor(
          current
              ? CardThumbnails.color("Component.accentColor", new Color(0x3d8bfd))
              : CardThumbnails.color("Separator.foreground", Color.GRAY));
      g.fillRect(0, getHeight() - line, getWidth(), line);
    }
  }

  /** The label of a row: the description of its latest series, its kind, and the open button. */
  private final class RowHeader extends JPanel {
    private final SeriesRows.Row<SeriesItem> row;
    private final JButton open = new JButton(Messages.common("open"));

    RowHeader(SeriesRows.Row<SeriesItem> row) {
      super(null);
      this.row = row;
      setOpaque(false);
      List<DicomSeries> series = row.present().stream().map(SeriesItem::series).toList();
      open.setFont(FontItem.MINI.getFont());
      open.putClientProperty(
          FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_BORDERLESS);
      open.setToolTipText(Messages.getString("DicomExplorer.board_open"));
      open.setEnabled(series.size() > 0);
      open.addActionListener(_ -> openSideBySide(series, explorer.getDataExplorerModel()));
      add(open);
      ToolTipManager.sharedInstance().registerComponent(this);
      addMouseListener(
          new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
              if (SwingUtilities.isLeftMouseButton(e) && e.getClickCount() == 2) {
                openSideBySide(series, explorer.getDataExplorerModel());
              }
            }
          });
    }

    @Override
    public void doLayout() {
      int pad = GuiUtils.getScaleLength(PAD);
      Dimension b = open.getPreferredSize();
      open.setBounds(pad, getHeight() - b.height - pad, b.width, b.height);
    }

    private String label() {
      SeriesItem first = row.first();
      if (first == null) {
        return "";
      }
      String description = ItemTexts.formatted(first.series(), Tag.SeriesDescription);
      return description.isEmpty() ? "#" + ItemTexts.number(first) : description;
    }

    private String hint() {
      SeriesItem first = row.first();
      SeriesFeatures f = first == null ? null : features(first.series());
      return f == null
          ? StringUtil.getEmptyStringIfNull(first == null ? null : first.modality())
          : SeriesRows.hint(f);
    }

    @Override
    public String getToolTipText(MouseEvent event) {
      return hint();
    }

    @Override
    protected void paintComponent(Graphics graphics) {
      Graphics2D g = (Graphics2D) graphics.create();
      try {
        g.setRenderingHint(
            RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        int pad = GuiUtils.getScaleLength(PAD);
        int width = getWidth() - 2 * pad;
        Font titleFont = FontItem.SMALL_SEMIBOLD.getFont();
        Font mini = FontItem.MINI.getFont();
        FontMetrics tfm = g.getFontMetrics(titleFont);
        FontMetrics mfm = g.getFontMetrics(mini);
        int y = pad;
        g.setFont(titleFont);
        g.setColor(foreground());
        g.drawString(SeriesCard.fit(label(), tfm, width), pad, y + tfm.getAscent());
        y += tfm.getHeight();
        g.setFont(mini);
        g.setColor(muted());
        // The kind may need two lines in the narrow label column
        for (String line : wrap(hint(), mfm, width, 3)) {
          g.drawString(line, pad, y + mfm.getAscent());
          y += mfm.getHeight();
        }
        g.setColor(CardThumbnails.color("Separator.foreground", Color.GRAY));
        g.drawLine(getWidth() - 1, 0, getWidth() - 1, getHeight());
      } finally {
        g.dispose();
      }
    }
  }

  /** Words of a text on at most {@code max} lines of the width, the last one cut. */
  static List<String> wrap(String text, FontMetrics fm, int width, int max) {
    List<String> lines = new ArrayList<>();
    if (!StringUtil.hasText(text)) {
      return lines;
    }
    StringBuilder line = new StringBuilder();
    for (String word : text.split(" ")) {
      String next = line.isEmpty() ? word : line + " " + word;
      if (fm.stringWidth(next) <= width || line.isEmpty()) {
        line.setLength(0);
        line.append(next);
      } else {
        lines.add(line.toString());
        line.setLength(0);
        line.append(word);
      }
    }
    lines.add(line.toString());
    if (lines.size() > max) {
      List<String> cut = new ArrayList<>(lines.subList(0, max));
      cut.set(
          max - 1,
          SeriesCard.fit(String.join(" ", lines.subList(max - 1, lines.size())), fm, width));
      return cut;
    }
    return lines;
  }

  /** The place of a series a study does not have. */
  private static final class Missing extends Painted {
    Missing() {
      ToolTipManager.sharedInstance().registerComponent(this);
    }

    @Override
    public String getToolTipText(MouseEvent event) {
      return Messages.getString("DicomExplorer.board_missing");
    }

    @Override
    void paint(Graphics2D g) {
      int arc = GuiUtils.getScaleLength(8);
      Color line = CardThumbnails.color("Separator.foreground", Color.GRAY);
      g.setColor(line);
      g.setStroke(
          new java.awt.BasicStroke(
              1f,
              java.awt.BasicStroke.CAP_BUTT,
              java.awt.BasicStroke.JOIN_MITER,
              10f,
              new float[] {4f, 4f},
              0f));
      g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
      g.setFont(FontItem.MINI.getFont());
      FontMetrics fm = g.getFontMetrics();
      String s = "—";
      g.setColor(muted());
      g.drawString(s, (getWidth() - fm.stringWidth(s)) / 2, getHeight() / 2 + fm.getAscent() / 2);
    }
  }

  /** The corner above the row labels: how many studies and kinds the board holds. */
  private static final class Corner extends Painted {
    private final int studies;
    private final int rows;

    Corner(int studies, int rows) {
      this.studies = studies;
      this.rows = rows;
    }

    @Override
    void paint(Graphics2D g) {
      int pad = GuiUtils.getScaleLength(PAD);
      g.setColor(CardThumbnails.color("Panel.background", Color.DARK_GRAY));
      g.fillRect(0, 0, getWidth(), getHeight());
      lines(
          g,
          pad,
          pad,
          getWidth() - 2 * pad,
          FontItem.MINI.getFont(),
          muted(),
          Messages.format("DicomExplorer.board_studies", studies),
          FontItem.MINI.getFont(),
          muted(),
          Messages.format("DicomExplorer.board_rows", rows));
    }
  }
}
