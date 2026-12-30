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

import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JComponent;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.table.AbstractTableModel;
import net.miginfocom.swing.MigLayout;
import org.dcm4che3.data.Tag;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.KOSpecialElement;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.Messages;
import org.weasis.dicom.explorer.items.ObjectItem;
import org.weasis.dicom.explorer.items.SeriesItem;
import org.weasis.dicom.explorer.items.StudyContents;
import org.weasis.dicom.explorer.wado.LoadSeries;

/**
 * The compact list mode of the DICOM explorer: one row per series and per non-image object of the
 * selected patient, the studies as foldable group rows, painted by {@link SeriesListRenderer} and
 * read from {@link StudyContents} with the series filter applied. Selection is shared with the
 * other modes through the {@link SeriesSelectionModel}; a double click or Enter opens, a right
 * click shows the series context menu, and a series row is dragged onto a view like a thumbnail.
 */
public class SeriesListPane extends JPanel implements Scrollable, ExplorerBody {

  /** One row of the table. */
  sealed interface Row permits StudyRow, SeriesRow, ObjectRow {}

  /** A study with the series the filter lets through. */
  record StudyRow(MediaSeriesGroup study, StudyContents contents, List<SeriesItem> visible)
      implements Row {}

  record SeriesRow(SeriesItem item) implements Row {}

  record ObjectRow(ObjectItem item) implements Row {}

  private final DicomExplorer explorer;
  private final ListModel tableModel = new ListModel();
  private final JTable table =
      new JTable(tableModel) {
        @Override
        public String getToolTipText(MouseEvent e) {
          Transfer transfer = transferAt(e.getPoint());
          return transfer == null ? super.getToolTipText(e) : TransferButton.tooltip(transfer);
        }
      };
  private final SeriesSelectionModel.SelectionChangeListener selectionListener =
      _ -> syncFromSelection();
  private final Set<String> collapsed = new HashSet<>();
  private final CardThumbnails images = new CardThumbnails(table::repaint);
  private final SeriesFollower follower = new SeriesFollower(_ -> table.repaint());
  private final SeriesListRenderer renderer;
  private ListDensity density = ListDensity.MEDIUM;
  private List<Row> rows = List.of();
  private List<DicomSeries> shownSeries = List.of();
  private boolean syncing;
  private int pressedRow = -1;
  private int hoverRow = -1;
  private boolean twoLines = true;
  private boolean transfers;
  private int transferHoverRow = -1;

  public SeriesListPane(DicomExplorer explorer) {
    super(new MigLayout("fill, ins 0, gap 0", "[grow,fill]", "[grow,fill]")); // NON-NLS
    this.explorer = Objects.requireNonNull(explorer);
    this.renderer = new SeriesListRenderer(explorer, this);
    setupTable();
    add(table, "grow"); // NON-NLS
    explorer.getSelectionList().addSelectionChangeListener(selectionListener);
  }

  private void setupTable() {
    table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
    table.setFillsViewportHeight(true);
    table.setShowGrid(false);
    table.setIntercellSpacing(new Dimension(0, 0));
    table.setTableHeader(null);
    table.setDefaultRenderer(Object.class, renderer);
    applyDensity(explorer.getListDensity());
    table.setBorder(BorderFactory.createEmptyBorder());
    // A series row is dragged like a thumbnail; files dropped on the list are imported
    table.setDragEnabled(true);
    table.setTransferHandler(
        new SeriesDragHandler(this::draggedSeries, this::dragIcon, () -> pressedRow = -1));
    addComponentListener(
        new ComponentAdapter() {
          @Override
          public void componentResized(ComponentEvent e) {
            updateLines();
          }
        });

    table
        .getSelectionModel()
        .addListSelectionListener(
            e -> {
              if (!e.getValueIsAdjusting()) {
                syncToSelection();
                focusLeadObject();
              }
            });
    table.addMouseListener(
        new MouseAdapter() {
          @Override
          public void mousePressed(MouseEvent e) {
            int viewRow = table.rowAtPoint(e.getPoint());
            pressedRow = viewRow;
            if (viewRow < 0) {
              return;
            }
            Row row = rows.get(viewRow);
            if (SwingUtilities.isLeftMouseButton(e) && transferAt(e.getPoint()) != null) {
              pressedRow = -1; // the button is not a handle to drag the series
              Transfer.toggle(((SeriesRow) row).item().series());
              table.repaint();
              return;
            }
            if (SwingUtilities.isRightMouseButton(e) && row instanceof StudyRow) {
              showStudyMenu(e);
            } else if (SwingUtilities.isRightMouseButton(e) && row instanceof SeriesRow s) {
              if (!table.isRowSelected(viewRow)) {
                table.setRowSelectionInterval(viewRow, viewRow);
              }
              showContextMenu(e, s.item().series());
            } else if (SwingUtilities.isRightMouseButton(e) && row instanceof ObjectRow o) {
              ItemTexts.objectMenu(explorer, o.item()).show(table, e.getX(), e.getY());
            }
          }

          @Override
          public void mouseExited(MouseEvent e) {
            hover(-1);
            transferHoverRow = -1;
          }

          @Override
          public void mouseClicked(MouseEvent e) {
            int viewRow = table.rowAtPoint(e.getPoint());
            if (viewRow < 0 || !SwingUtilities.isLeftMouseButton(e)) {
              return;
            }
            Row row = rows.get(viewRow);
            if (row instanceof StudyRow st) {
              // A click on a group row folds or unfolds it
              toggleCollapsed(st.contents().studyUID());
            } else if (e.getClickCount() == 2 && transferAt(e.getPoint()) == null) {
              open(row);
            }
          }
        });
    table.addMouseMotionListener(
        new MouseAdapter() {
          @Override
          public void mouseMoved(MouseEvent e) {
            hover(table.rowAtPoint(e.getPoint()));
            hoverTransfer(e.getPoint());
          }
        });
    table.addKeyListener(
        new KeyAdapter() {
          @Override
          public void keyPressed(KeyEvent e) {
            if (e.getModifiersEx() == 0 && foldWithKey(e.getKeyCode())) {
              e.consume();
            } else if (e.getKeyCode() == KeyEvent.VK_ENTER) {
              explorer.getSelectionList().openSelectedSeries(explorer.getDataExplorerModel());
              e.consume();
            }
          }
        });
  }

  /** One line or two by row, as the width asks. */
  private void updateLines() {
    if (getWidth() > 0 && twoLines != SeriesListRenderer.isTwoLines(density, getWidth())) {
      twoLines = !twoLines;
      updateRowHeights();
    }
  }

  private void updateRowHeights() {
    int item = renderer.itemHeight(density, twoLines);
    int study = renderer.studyHeight(density);
    table.setRowHeight(item);
    for (int i = 0; i < rows.size(); i++) {
      if (rows.get(i) instanceof StudyRow) {
        table.setRowHeight(i, study);
      }
    }
    revalidate();
    table.repaint();
  }

  @Override
  public JComponent component() {
    return this;
  }

  /** Rebuilds the rows from the model for the selected patient, applying the series filter. */
  @Override
  public void refresh() {
    DicomModel model = explorer.getDataExplorerModel();
    MediaSeriesGroup patient = explorer.getSelectedPatient();
    SeriesFilter filter = explorer.getSeriesFilter();
    String leadStudy = leadStudy();
    List<Row> list = new ArrayList<>();
    if (patient != null) {
      for (Map.Entry<MediaSeriesGroup, StudyContents> ofStudy :
          StudyContents.ofPatient(model, patient).entrySet()) {
        MediaSeriesGroup study = ofStudy.getKey();
        StudyContents contents = ofStudy.getValue();
        List<SeriesItem> visible =
            contents.series().stream().filter(s -> filter.test(s.series(), study)).toList();
        if (!filter.keepsStudy(study, !visible.isEmpty(), contents.hasObjects())) {
          continue;
        }
        list.add(new StudyRow(study, contents, visible));
        if (collapsed.contains(contents.studyUID())) {
          continue;
        }
        visible.forEach(s -> list.add(new SeriesRow(s)));
        if (explorer.isObjectsShown()) {
          contents
              .visibleObjects(explorer.isRejectionListed())
              .forEach(o -> list.add(new ObjectRow(o)));
        }
      }
    }
    rows = List.copyOf(list);
    List<DicomSeries> shown =
        list.stream()
            .filter(SeriesRow.class::isInstance)
            .map(r -> ((SeriesRow) r).item().series())
            .toList();
    shownSeries = shown;
    transfers = shown.stream().anyMatch(s -> Transfer.of(s) != null);
    images.retain(shown);
    follower.follow(shown);
    syncing = true;
    try {
      tableModel.fireTableDataChanged();
    } finally {
      syncing = false;
    }
    updateRowHeights();
    syncFromSelection();
    selectStudyRow(leadStudy);
  }

  /** The study whose row has the keyboard, null when it is another row. */
  private String leadStudy() {
    int lead = table.getSelectionModel().getLeadSelectionIndex();
    return table.isRowSelected(lead) && rowAt(lead) instanceof StudyRow st
        ? st.contents().studyUID()
        : null;
  }

  private void selectStudyRow(String studyUID) {
    for (int i = 0; studyUID != null && i < rows.size(); i++) {
      if (rows.get(i) instanceof StudyRow st && studyUID.equals(st.contents().studyUID())) {
        syncing = true;
        try {
          table.addRowSelectionInterval(i, i);
        } finally {
          syncing = false;
        }
        return;
      }
    }
  }

  // --- Scrollable: the pane is as wide as the viewport (the columns share that width) and as
  // tall as its rows, so the scroll pane scrolls vertically only, like the thumbnail pane.

  @Override
  public Dimension getPreferredScrollableViewportSize() {
    return getPreferredSize();
  }

  @Override
  public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
    return table.getRowHeight();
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
    return false;
  }

  /** Applies the row height and the thumbnail size of a density. */
  public void applyDensity(ListDensity newDensity) {
    density = Objects.requireNonNull(newDensity);
    twoLines = SeriesListRenderer.isTwoLines(density, getWidth());
    updateRowHeights();
  }

  /** What follows the pointer while the thumbnail of the series is not built. */
  private Icon dragIcon(DicomSeries series) {
    BufferedImage image = images.get(series, GuiUtils.getScaleLength(64));
    return image == null ? null : new ImageIcon(image);
  }

  // ----- read by the renderer

  Row rowAt(int index) {
    return index >= 0 && index < rows.size() ? rows.get(index) : null;
  }

  /** Whether a row has a transfer: all of them keep the room of its button at their end. */
  boolean hasTransfers() {
    return transfers;
  }

  boolean isTransferHovered(int index) {
    return index == transferHoverRow;
  }

  /** The transfer whose button is under the point, null elsewhere. */
  private Transfer transferAt(Point p) {
    if (!transfers || !(rowAt(table.rowAtPoint(p)) instanceof SeriesRow s)) {
      return null;
    }
    int width = SeriesListRenderer.transferWidth();
    boolean ltr = table.getComponentOrientation().isLeftToRight();
    boolean over = ltr ? p.x >= table.getWidth() - width : p.x < width;
    return over ? Transfer.of(s.item().series()) : null;
  }

  private void hoverTransfer(Point p) {
    int row = transferAt(p) == null ? -1 : table.rowAtPoint(p);
    if (row != transferHoverRow) {
      transferHoverRow = row;
      table.repaint();
      table.setCursor(
          row >= 0 || rowAt(hoverRow) instanceof StudyRow
              ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
              : null);
    }
  }

  boolean isHovered(int index) {
    return index == hoverRow;
  }

  boolean isTwoLines() {
    return twoLines;
  }

  CardThumbnails images() {
    return images;
  }

  /** Side in pixels of the picture of a row: its height when it has two lines, 0 for none. */
  int pictureSize() {
    if (density.getThumbnailSize() <= 0) {
      return 0;
    }
    return twoLines
        ? table.getRowHeight() - GuiUtils.getScaleLength(4)
        : GuiUtils.getScaleLength(density.getThumbnailSize());
  }

  /** Unfolds the study of the series if needed, scrolls its row into view and selects it. */
  public void reveal(DicomSeries series) {
    MediaSeriesGroup study = explorer.getDataExplorerModel().getParent(series, DicomModel.study);
    String studyUID =
        study == null ? null : TagD.getTagValue(study, Tag.StudyInstanceUID, String.class);
    if (studyUID != null && collapsed.remove(studyUID)) {
      refresh();
    }
    for (int i = 0; i < rows.size(); i++) {
      if (rows.get(i) instanceof SeriesRow s && s.item().series() == series) {
        table.scrollRectToVisible(table.getCellRect(i, 0, true));
        syncing = true;
        try {
          table.setRowSelectionInterval(i, i);
        } finally {
          syncing = false;
        }
        return;
      }
    }
  }

  @Override
  public List<DicomSeries> shownSeries() {
    return shownSeries;
  }

  @Override
  public void scrollTo(DicomSeries series) {
    for (int i = 0; i < rows.size(); i++) {
      if (rows.get(i) instanceof SeriesRow s && s.item().series() == series) {
        table.scrollRectToVisible(table.getCellRect(i, 0, true));
        return;
      }
    }
    // Folded: show at least the study it is in
    MediaSeriesGroup study = explorer.getDataExplorerModel().getParent(series, DicomModel.study);
    for (int i = 0; i < rows.size(); i++) {
      if (rows.get(i) instanceof StudyRow st && st.study().equals(study)) {
        table.scrollRectToVisible(table.getCellRect(i, 0, true));
        return;
      }
    }
  }

  /** Folds or unfolds the rows of a study under its group row. */
  public void toggleCollapsed(String studyUID) {
    if (studyUID == null) {
      return;
    }
    if (!collapsed.remove(studyUID)) {
      collapsed.add(studyUID);
    }
    refresh();
  }

  /** Folds or unfolds every study of the patient. */
  void foldAll(boolean folded) {
    if (folded) {
      rows.stream()
          .filter(StudyRow.class::isInstance)
          .map(r -> ((StudyRow) r).contents().studyUID())
          .filter(Objects::nonNull)
          .forEach(collapsed::add);
    } else {
      collapsed.clear();
    }
    refresh();
  }

  private void showStudyMenu(MouseEvent e) {
    JPopupMenu menu = new JPopupMenu();
    JMenuItem fold = new JMenuItem(Messages.getString("DicomExplorer.fold_all"));
    fold.addActionListener(_ -> foldAll(true));
    menu.add(fold);
    JMenuItem unfold = new JMenuItem(Messages.getString("DicomExplorer.unfold_all"));
    unfold.addActionListener(_ -> foldAll(false));
    menu.add(unfold);
    menu.show(table, e.getX(), e.getY());
  }

  /**
   * The arrow toward the trailing side unfolds a study, the other one folds it, or goes from a
   * series to its study; returns whether the key was for that.
   */
  private boolean foldWithKey(int keyCode) {
    int lead = table.getSelectionModel().getLeadSelectionIndex();
    Row row = rowAt(lead);
    boolean ltr = table.getComponentOrientation().isLeftToRight();
    boolean open = keyCode == (ltr ? KeyEvent.VK_RIGHT : KeyEvent.VK_LEFT);
    boolean close = keyCode == (ltr ? KeyEvent.VK_LEFT : KeyEvent.VK_RIGHT);
    boolean toggle = keyCode == KeyEvent.VK_ENTER || keyCode == KeyEvent.VK_SPACE;
    if (row instanceof StudyRow st) {
      boolean folded = isCollapsed(st.contents().studyUID());
      if (toggle || (open && folded) || (close && !folded)) {
        toggleCollapsed(st.contents().studyUID());
      }
      return toggle || open || close;
    }
    if (close) {
      for (int i = lead - 1; i >= 0; i--) {
        if (rows.get(i) instanceof StudyRow) {
          table.setRowSelectionInterval(i, i);
          table.scrollRectToVisible(table.getCellRect(i, 0, true));
          return true;
        }
      }
    }
    return false;
  }

  private void hover(int row) {
    if (row != hoverRow) {
      int previous = hoverRow;
      hoverRow = row;
      for (int i : new int[] {previous, row}) {
        if (i >= 0 && i < rows.size()) {
          table.repaint(table.getCellRect(i, 0, true));
        }
      }
      table.setCursor(
          rowAt(row) instanceof StudyRow ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : null);
    }
  }

  boolean isCollapsed(String studyUID) {
    return collapsed.contains(studyUID);
  }

  /** The rows currently shown, for the commands and the tests. */
  List<Row> getRows() {
    return rows;
  }

  public void dispose() {
    images.dispose();
    follower.dispose();
    explorer.getSelectionList().removeSelectionChangeListener(selectionListener);
  }

  private void syncToSelection() {
    if (syncing) {
      return;
    }
    if (table.getSelectedRowCount() == 1 && leadStudy() != null) {
      table.repaint();
      return; // pointing at a study leaves the selection as it is
    }
    syncing = true;
    try {
      List<DicomSeries> selected = new ArrayList<>();
      for (int viewRow : table.getSelectedRows()) {
        if (viewRow < rows.size() && rows.get(viewRow) instanceof SeriesRow s) {
          selected.add(s.item().series());
        }
      }
      SeriesSelectionModel selection = explorer.getSelectionList();
      if (!selected.equals(new ArrayList<>(selection))) {
        selection.clear();
        selection.addAll(selected);
      }
    } finally {
      syncing = false;
    }
  }

  /** An object row has no series selection: the detail tools get it as the focused item. */
  private void focusLeadObject() {
    int lead = table.getSelectionModel().getLeadSelectionIndex();
    if (lead >= 0 && lead < rows.size() && rows.get(lead) instanceof ObjectRow o) {
      explorer.focusItem(o.item());
    }
  }

  private void syncFromSelection() {
    if (syncing) {
      return;
    }
    syncing = true;
    try {
      SeriesSelectionModel selection = explorer.getSelectionList();
      table.clearSelection();
      for (int i = 0; i < rows.size(); i++) {
        if (rows.get(i) instanceof SeriesRow s && selection.isSelected(s.item().series())) {
          table.addRowSelectionInterval(i, i);
        }
      }
    } finally {
      syncing = false;
    }
    table.repaint();
  }

  private void showContextMenu(MouseEvent e, DicomSeries series) {
    LoadSeries loader =
        series.getSeriesLoader() instanceof LoadSeries loadSeries ? loadSeries : null;
    // The thumbnail adapter owns the series context menu; it only needs the event and the series
    new ThumbnailMouseAndKeyAdapter(series, explorer.getDataExplorerModel(), loader)
        .mousePressed(e);
  }

  private void open(Row row) {
    DicomModel model = explorer.getDataExplorerModel();
    switch (row) {
      case SeriesRow s ->
          ThumbnailMouseAndKeyAdapter.openSeriesInDefaultPlugin(s.item().series(), model);
      case ObjectRow o -> openObject(o.item(), model);
      case StudyRow _ -> {
        // a group row opens nothing
      }
    }
  }

  /** Opens what an object refers to: the key images of a KO, else its first loaded series. */
  static void openObject(ObjectItem item, DicomModel model) {
    if (item.element() instanceof KOSpecialElement ko) {
      MediaSeriesGroup patient = model.getParent(item.study(), DicomModel.patient);
      if (patient != null) {
        model.openRelatedSeries(ko, patient);
        return;
      }
    }
    for (String uid : item.descriptor().referencedSeriesUIDs()) {
      if (model.getSeriesNode(uid) instanceof DicomSeries series) {
        ThumbnailMouseAndKeyAdapter.openSeriesInDefaultPlugin(series, model);
        return;
      }
    }
  }

  /** The series of the row where a drag started, null for a study or an object row. */
  private DicomSeries draggedSeries() {
    return pressedRow >= 0
            && pressedRow < rows.size()
            && rows.get(pressedRow) instanceof SeriesRow s
        ? s.item().series()
        : null;
  }

  // ---------------------------------------------------------------------------------------------

  private final class ListModel extends AbstractTableModel {
    @Override
    public int getRowCount() {
      return rows.size();
    }

    @Override
    public int getColumnCount() {
      return 1;
    }

    @Override
    public boolean isCellEditable(int rowIndex, int columnIndex) {
      return false;
    }

    /** The main text of the row, for assistive tools: the renderer reads the row itself. */
    @Override
    public Object getValueAt(int rowIndex, int columnIndex) {
      return switch (rows.get(rowIndex)) {
        case StudyRow st -> ItemTexts.studyText(explorer, st.study(), st.contents());
        case SeriesRow s -> SeriesListRenderer.title(s.item());
        case ObjectRow o -> StringUtil.getEmptyStringIfNull(o.item().label());
      };
    }
  }

  boolean isRelated(Row row) {
    return switch (row) {
      case SeriesRow s -> explorer.isRelatedSeries(s.item().seriesUID());
      case ObjectRow o -> explorer.isRelatedObject(o.item().descriptor().sopInstanceUID());
      case StudyRow _ -> false;
      case null -> false;
    };
  }
}
