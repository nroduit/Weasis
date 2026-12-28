/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.tag;

import com.formdev.flatlaf.ui.FlatUIUtils;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.HierarchyEvent;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextPane;
import javax.swing.JViewport;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import javax.swing.border.EmptyBorder;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableColumn;
import javax.swing.table.TableModel;
import javax.swing.table.TableRowSorter;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultCaret;
import javax.swing.text.DefaultHighlighter;
import javax.swing.text.Style;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyleContext;
import javax.swing.text.StyledDocument;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.AnonymizationAction;
import org.weasis.core.api.media.data.IdentityMask;
import org.weasis.core.api.media.data.MediaElement;
import org.weasis.core.api.media.data.MediaReader;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.TagReadable;
import org.weasis.core.api.media.data.TagUtil;
import org.weasis.core.api.media.data.TagView;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.util.Bundles;
import org.weasis.core.api.util.FontItem;
import org.weasis.core.api.util.ResourceUtil;
import org.weasis.core.ui.editor.SeriesViewer;
import org.weasis.core.ui.editor.SeriesViewerEvent;
import org.weasis.core.ui.editor.SeriesViewerEvent.EVENT;
import org.weasis.core.ui.editor.image.LayoutComponent;
import org.weasis.core.ui.editor.image.LayoutComponents;
import org.weasis.core.ui.util.TableColumnAdjuster;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.codec.DcmMediaReader;
import org.weasis.dicom.codec.DicomMediaIO;
import org.weasis.dicom.codec.TagD.Level;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.DicomViewerPlugin;
import org.weasis.dicom.explorer.Messages;
import org.weasis.dicom.explorer.compare.ObjectComparisonPanel;
import org.weasis.dicom.explorer.wado.DicomManager;

/**
 * The attributes of a DICOM object in three tabs: the main ones, all of them, and the comparison
 * with another object. As a component of a layout it follows the selected image of its viewer; in
 * the {@link DicomInformationTool} it shows the object it is given. While images scroll past, only
 * the last one is rendered, and nothing is while the component is hidden.
 */
public class DicomFieldsView extends JTabbedPane implements LayoutComponent {

  private static final Logger LOGGER = LoggerFactory.getLogger(DicomFieldsView.class);

  public static final String[] columns = {
    Messages.getString("tag.id"), "VR", Messages.getString("tag.name"), Messages.common("value")
  };

  private final JScrollPane allPane = new JScrollPane();
  private final JScrollPane limitedPane = new JScrollPane();
  private final JTextPane jTextPaneLimited =
      new JTextPane() {
        /** A long identifier goes on the next line instead of scrolling the whole text sideways. */
        @Override
        public boolean getScrollableTracksViewportWidth() {
          return true;
        }
      };

  /** Long enough for the images that scroll past, short enough to be seen as immediate. */
  private static final int DELAY_MS = 100;

  /** The width below which the tag and the VR are left to the tooltip. */
  private static final int NARROW = 500;

  private final transient Supplier<SeriesViewer<?>> viewer;
  private transient MediaElement currentMedia;
  private transient MediaSeries<?> currentSeries;
  private final Timer delay = new Timer(DELAY_MS, _ -> render());
  private transient RowsLoader loader;
  private boolean outdated;
  private boolean narrow;

  /** Both tabs render into a cached document, so a masking change has to rebuild them. */
  private final Runnable maskListener = () -> GuiExecutor.execute(this::render);

  private final JPanel tableContainer;
  private final AttributeTableModel tableModel = new AttributeTableModel();

  private final JTable jtable =
      new JTable(tableModel) {
        @Override
        public Component prepareRenderer(TableCellRenderer renderer, int row, int column) {
          Component comp = super.prepareRenderer(renderer, row, column);

          if (comp instanceof JComponent jComponent) {
            jComponent.setToolTipText(tooltip(row, column));
          }
          return comp;
        }

        private String tooltip(int row, int column) {
          if (narrow) {
            String[] cells = tableModel.row(convertRowIndexToModel(row));
            return AttributeRows.describe(
                cells[AttributeRows.TAG],
                cells[AttributeRows.VALUE_REPRESENTATION],
                cells[AttributeRows.NAME],
                Objects.requireNonNullElse(cells[AttributeRows.VALUE], ""));
          }
          Object value = getValueAt(row, column);
          return value == null ? null : Bundles.labeled(getColumnName(column), value);
        }

        @Override
        public Object getValueAt(int row, int column) {
          if (narrow && convertColumnIndexToModel(column) == AttributeRows.NAME) {
            String[] cells = tableModel.row(convertRowIndexToModel(row));
            return AttributeRows.nameWithLevel(cells[AttributeRows.TAG], cells[AttributeRows.NAME]);
          }
          return super.getValueAt(row, column);
        }
      };
  private final TagSearchTablePanel tagSearchTablePanel;
  private final TagSearchDocumentPanel tagSearchDocumentPanel;
  private final ObjectComparisonPanel comparisonPanel;

  /** The id of this component among the {@link LayoutComponents}. */
  public static final String COMPONENT_ID = "dicom-information"; // NON-NLS

  /** Declares the attributes of the image as a component of the layouts of the DICOM viewers. */
  public static void registerAsLayoutComponent() {
    LayoutComponents.register(
        new LayoutComponents.Kind(
            COMPONENT_ID,
            DicomFieldsView.class.getName(),
            () -> Messages.getString("DicomFieldsView.component"),
            () -> ResourceUtil.getIcon("svg/action/metadata.svg"), // NON-NLS
            DicomFieldsView::new,
            DicomViewerPlugin.class::isInstance));
  }

  /** Follows the selected image of a viewer. */
  public DicomFieldsView(SeriesViewer<?> viewer) {
    this(() -> viewer);
  }

  /** Shows what is given to {@link #showObject}; the viewer tells the order of the images. */
  DicomFieldsView(Supplier<SeriesViewer<?>> viewer) {
    this.viewer = viewer;
    delay.setRepeats(false);
    JPanel panel = new JPanel();
    panel.setLayout(new BorderLayout());
    panel.setBorder(BorderFactory.createEmptyBorder(5, 5, 5, 5));
    addTab(Messages.getString("DicomFieldsView.limited"), null, panel, null);
    this.tagSearchDocumentPanel = new TagSearchDocumentPanel(jTextPaneLimited);
    panel.add(tagSearchDocumentPanel, BorderLayout.NORTH);
    panel.add(limitedPane, BorderLayout.CENTER);
    jTextPaneLimited.setBorder(new EmptyBorder(5, 5, 5, 5));
    jTextPaneLimited.setEditable(false);
    applyFormatting(jTextPaneLimited.getStyledDocument());
    DefaultCaret caret = (DefaultCaret) jTextPaneLimited.getCaret();
    caret.setUpdatePolicy(DefaultCaret.NEVER_UPDATE);

    JPanel dump = new JPanel();
    dump.setLayout(new BorderLayout());
    dump.setBorder(BorderFactory.createEmptyBorder(5, 5, 5, 5));
    addTab(Messages.getString("DicomFieldsView.all"), null, dump, null);

    this.tableContainer = new JPanel(new BorderLayout());
    tableContainer.setPreferredSize(GuiUtils.getDimension(50, 50));
    tableContainer.setBorder(GuiUtils.getEmptyBorder(3, 3, 0, 3));
    TableRowSorter<TableModel> sorter =
        new TableRowSorter<>(tableModel) {
          @Override
          public boolean isSortable(int column) {
            return false;
          }
        };
    jtable.setRowSorter(sorter);
    this.tagSearchTablePanel =
        new TagSearchTablePanel(jtable, tableContainer) {
          @Override
          protected void filter() {
            super.filter();
            fitNarrowColumns();
          }
        };
    dump.add(tagSearchTablePanel, BorderLayout.NORTH);
    jtable.getTableHeader().setReorderingAllowed(false);
    jtable.setShowVerticalLines(true);
    jtable.setFont(FontItem.SMALL.getFont());
    tableContainer.add(jtable.getTableHeader(), BorderLayout.PAGE_START);
    tableContainer.add(jtable, BorderLayout.CENTER);
    allPane.setViewportView(tableContainer);
    limitedPane.setViewportView(jTextPaneLimited);
    jtable.getColumnModel().setColumnMargin(GuiUtils.getScaleLength(7));
    dump.add(allPane, BorderLayout.CENTER);
    this.comparisonPanel = new ObjectComparisonPanel(viewer);
    addTab(Messages.getString("DicomFieldsView.compare"), null, comparisonPanel, null);
    setPreferredSize(GuiUtils.getDimension(400, 300));
    setMinimumSize(GuiUtils.getDimension(150, 50));

    followViewportWidth();
    this.addChangeListener(_ -> render());
    this.addHierarchyListener(
        e -> {
          if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0
              && isShowing()
              && outdated) {
            delay.restart();
          }
        });
    this.addComponentListener(
        new ComponentAdapter() {
          @Override
          public void componentResized(ComponentEvent evt) {
            adjustColumns();
          }
        });
  }

  /** Refits the columns when the vertical scroll bar comes or goes. */
  private void followViewportWidth() {
    allPane
        .getViewport()
        .addComponentListener(
            new ComponentAdapter() {
              private int width = -1;

              @Override
              public void componentResized(ComponentEvent evt) {
                int current = allPane.getViewport().getWidth();
                if (current != width) {
                  width = current;
                  fitNarrowColumns();
                }
              }
            });
  }

  /** Listens only while displayed, so a closed viewer is not retained by the mask. */
  @Override
  public void addNotify() {
    super.addNotify();
    IdentityMask.addChangeListener(maskListener);
  }

  @Override
  public void removeNotify() {
    IdentityMask.removeChangeListener(maskListener);
    delay.stop();
    cancelLoader();
    outdated = true;
    super.removeNotify();
  }

  @Override
  public void changingViewContentEvent(SeriesViewerEvent event) {
    EVENT type = event.getEventType();
    if (event.getSeriesViewer() == viewer.get()
        && (EVENT.SELECT.equals(type) || EVENT.LAYOUT.equals(type))) {
      showObject(event.getSeries(), event.getMediaElement());
    }
  }

  /** Shows an object of a series; null for nothing. */
  void showObject(MediaSeries<?> series, MediaElement media) {
    currentSeries = series;
    currentMedia = media;
    outdated = true;
    delay.restart();
  }

  /** Called with the object about to be rendered, for a header to change with the content. */
  protected void rendering(MediaSeries<?> series, MediaElement media) {
    // nothing by default
  }

  private void render() {
    delay.stop();
    if (!isShowing()) {
      outdated = true;
      return;
    }
    outdated = false;
    cancelLoader();
    rendering(currentSeries, currentMedia);
    Component tab = getSelectedComponent();
    comparisonPanel.update(currentSeries, currentMedia, tab == comparisonPanel);
    if (tab == comparisonPanel) {
      return;
    }
    if (getSelectedIndex() == 0) {
      displayLimitedDicomInfo(currentSeries, currentMedia);
    } else {
      loader = new RowsLoader(currentMedia);
      loader.execute();
    }
  }

  private void cancelLoader() {
    if (loader != null) {
      loader.cancel(false);
      loader = null;
    }
  }

  private static void applyFormatting(StyledDocument doc) {
    Color color = FlatUIUtils.getUIColor("TextArea.foreground", Color.DARK_GRAY);
    // Theme fonts are already scaled and follow the font size preference
    int fontSize = FontItem.DEFAULT.getFont().getSize();
    Style defaultStyle = doc.getStyle(StyleContext.DEFAULT_STYLE);
    Style bold = doc.addStyle("normal", defaultStyle); // NON-NLS
    StyleConstants.setFontSize(bold, fontSize);
    StyleConstants.setForeground(bold, color);

    bold = doc.addStyle("bold", bold); // NON-NLS
    StyleConstants.setBold(bold, true);

    bold = doc.addStyle("h3", bold); // NON-NLS
    StyleConstants.setFontSize(bold, FontItem.H3.getFont().getSize());
  }

  /** Shows other rows with the attribute at the top of the table kept in place. */
  private void showRows(List<String[]> rows) {
    JViewport viewport = allPane.getViewport();
    int top = viewport.getViewPosition().y;
    int topRow = top <= 0 ? -1 : jtable.rowAtPoint(new Point(0, top - jtable.getY()));
    String topTag = topRow < 0 ? null : tableModel.row(jtable.convertRowIndexToModel(topRow))[0];
    int offset = topRow < 0 ? 0 : top - jtable.getY() - jtable.getCellRect(topRow, 0, true).y;

    tableModel.setRows(rows);
    tagSearchTablePanel.filter();
    if (topTag == null) {
      if (tagSearchTablePanel.getSearchText().isBlank()) {
        viewport.setViewPosition(new Point(0, 0));
      }
      return;
    }
    allPane.validate();
    int row = closestRow(topTag, topRow);
    Rectangle cell = row < 0 ? new Rectangle() : jtable.getCellRect(row, 0, true);
    int max = Math.max(0, viewport.getViewSize().height - viewport.getExtentSize().height);
    int y = row < 0 ? 0 : jtable.getY() + cell.y + offset;
    viewport.setViewPosition(new Point(0, Math.clamp(y, 0, max)));
  }

  /** The shown row of that tag the nearest to a rank: a nested tag appears more than once. */
  private int closestRow(String tag, int rank) {
    int closest = -1;
    for (int row = 0; row < jtable.getRowCount(); row++) {
      if (tag.equals(tableModel.row(jtable.convertRowIndexToModel(row))[0])
          && (closest < 0 || Math.abs(row - rank) < Math.abs(closest - rank))) {
        closest = row;
      }
    }
    return closest;
  }

  private void adjustColumns() {
    boolean wasNarrow = narrow;
    int width = getWidth();
    narrow = width > 0 && width < GuiUtils.getScaleLength(NARROW);
    if (wasNarrow != narrow) {
      nameTabs();
      allPane.setHorizontalScrollBarPolicy(
          narrow
              ? ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER
              : ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
    }
    if (narrow) {
      fitNarrowColumns();
      return;
    }
    if (wasNarrow) {
      jtable.setAutoResizeMode(JTable.AUTO_RESIZE_SUBSEQUENT_COLUMNS);
    }
    TableColumnAdjuster.adjustPreferredSizeForViewPort(jtable, tableContainer);
    tableContainer.revalidate();
  }

  /** Short titles where the full ones would need two rows; the full one is then the tooltip. */
  private void nameTabs() {
    String[] titles = {
      Messages.getString("DicomFieldsView.limited"), Messages.getString("DicomFieldsView.all")
    };
    String[] shortTitles = {
      Messages.getString("DicomFieldsView.limited_short"),
      Messages.getString("DicomFieldsView.all_short")
    };
    for (int i = 0; i < titles.length; i++) {
      setTitleAt(i, narrow ? shortTitles[i] : titles[i]);
      setToolTipTextAt(i, narrow ? titles[i] : null);
    }
  }

  /** The name and the value only, cut to the width that is there instead of scrolling sideways. */
  private void fitNarrowColumns() {
    int available = allPane.getViewport().getWidth() - GuiUtils.insetWidth(tableContainer);
    if (!narrow || available <= 0) {
      return;
    }
    jtable.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
    FontMetrics metrics = jtable.getFontMetrics(jtable.getFont());
    int name = 0;
    for (int row = 0; row < tableModel.getRowCount(); row++) {
      String[] cells = tableModel.row(row);
      String text =
          AttributeRows.nameWithLevel(cells[AttributeRows.TAG], cells[AttributeRows.NAME]);
      name = Math.max(name, metrics.stringWidth(text));
    }
    name = Math.min(name + GuiUtils.getScaleLength(12), available / 2);
    int[] widths = {0, 0, name, available - name};
    for (int column = 0; column < widths.length; column++) {
      TableColumn tableColumn = jtable.getColumnModel().getColumn(column);
      tableColumn.setMinWidth(0);
      tableColumn.setPreferredWidth(widths[column]);
      tableColumn.setWidth(widths[column]);
    }
    int height =
        jtable.getRowHeight() * jtable.getRowCount()
            + jtable.getTableHeader().getPreferredSize().height
            + GuiUtils.insetHeight(tableContainer);
    tableContainer.setPreferredSize( // NOSONAR the height follows the rows
        new Dimension(available + GuiUtils.insetWidth(tableContainer), height));
    tableContainer.revalidate();
  }

  private void displayLimitedDicomInfo(MediaSeries<?> series, MediaElement media) {
    StyledDocument doc = jTextPaneLimited.getStyledDocument();
    JViewport viewport = limitedPane.getViewport();
    Point position = viewport.getViewPosition();
    try {
      // clear previous text
      doc.remove(0, doc.getLength());
    } catch (BadLocationException e) {
      LOGGER.error("Clear document", e);
    }
    if (series != null && media != null) {
      Object tagValue = series.getTagValue(TagW.ExplorerModel);
      if (tagValue instanceof DicomModel model) {
        MediaReader loader = media.getMediaReader();
        if (loader instanceof DcmMediaReader) {
          List<DicomData> list = DicomManager.getInstance().getLimitedDicomTags();
          for (DicomData dicomData : list) {
            writeItems(dicomData, getGroup(model, series, dicomData), doc);
          }
        }
      }
    }
    tagSearchDocumentPanel.filter();
    limitedPane.validate();
    int max = Math.max(0, viewport.getViewSize().height - viewport.getExtentSize().height);
    viewport.setViewPosition(new Point(0, Math.clamp(position.y, 0, max)));
  }

  private MediaSeriesGroup getGroup(DicomModel model, MediaSeries<?> series, DicomData dicomData) {
    Level level = dicomData.level;

    if (Level.PATIENT.equals(level)) {
      return model.getParent(series, DicomModel.patient);
    } else if (Level.STUDY.equals(level)) {
      return model.getParent(series, DicomModel.study);
    } else if (Level.SERIES.equals(level)) {
      return model.getParent(series, DicomModel.series);
    }
    return null;
  }

  private void writeItems(DicomData dicomData, TagReadable group, StyledDocument doc) {
    int insertTitle = doc.getLength();
    boolean exist = writeTags(dicomData, group, doc);
    if (exist) {
      try {
        String formatTitle =
            insertTitle < 3 ? dicomData.title + "\n" : "\n" + dicomData.title + "\n";
        doc.insertString(insertTitle, formatTitle, doc.getStyle("h3")); // NON-NLS
      } catch (BadLocationException e) {
        LOGGER.error("Writing text issue", e);
      }
    }
  }

  /**
   * Writes the first available tag of each view, honouring the active mask; true if any was
   * written.
   */
  private boolean writeTags(DicomData dicomData, TagReadable group, StyledDocument doc) {
    IdentityMask mask = IdentityMask.active().orElse(null);
    boolean exist = false;
    for (TagView t : dicomData.infos) {
      for (TagW tag : t.getTag()) {
        AnonymizationAction action = mask == null ? AnonymizationAction.KEEP : mask.actionFor(tag);
        if (action == AnonymizationAction.REMOVE) {
          continue;
        }
        Object val = TagUtil.getTagValue(tag, group, currentMedia);
        if (val == null) {
          continue;
        }
        exist = true;
        String text =
            action == AnonymizationAction.CLEAR
                ? StringUtil.EMPTY_STRING
                : tag.getFormattedTagValue(
                    mask == null ? val : mask.apply(tag, val),
                    tag.addGMTOffset(null, currentSeries));
        try {
          doc.insertString(
              doc.getLength(),
              tag.getDisplayedName() + Bundles.separator(),
              doc.getStyle("normal")); // NON-NLS
          doc.insertString(doc.getLength(), text + "\n", doc.getStyle("bold")); // NON-NLS
        } catch (BadLocationException e) {
          LOGGER.error("Writing text issue", e);
        }
        break;
      }
    }
    return exist;
  }

  private static final class AttributeTableModel extends AbstractTableModel {
    private transient List<String[]> rows = List.of();

    void setRows(List<String[]> newRows) {
      rows = newRows;
      fireTableDataChanged();
    }

    String[] row(int index) {
      return rows.get(index);
    }

    @Override
    public int getRowCount() {
      return rows.size();
    }

    @Override
    public int getColumnCount() {
      return columns.length;
    }

    @Override
    public String getColumnName(int column) {
      return columns[column];
    }

    @Override
    public Object getValueAt(int row, int column) {
      return rows.get(row)[column];
    }
  }

  /** Reads the header in the background: it may have to be read again from the file. */
  private final class RowsLoader extends SwingWorker<List<String[]>, Void> {
    private final MediaElement media;

    private RowsLoader(MediaElement media) {
      this.media = media;
    }

    @Override
    protected List<String[]> doInBackground() {
      return AttributeRows.of(media);
    }

    @Override
    protected void done() {
      if (loader != this) {
        return;
      }
      loader = null;
      try {
        showRows(get());
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      } catch (CancellationException e) {
        LOGGER.debug("Reading of the attributes canceled");
      } catch (ExecutionException e) {
        LOGGER.error("Cannot read the attributes", e.getCause());
        showRows(List.of());
      }
    }
  }

  static class SearchHighlightPainter extends DefaultHighlighter.DefaultHighlightPainter {
    public SearchHighlightPainter(Color color) {
      super(color);
    }
  }

  public record DicomData(String title, TagView[] infos, Level level) {
    public DicomData(String title, TagView[] infos, Level level) {
      this.title = title;
      this.infos = Objects.requireNonNull(infos);
      this.level = level;
      for (TagView tagView : infos) {
        for (TagW tag : tagView.getTag()) {
          DicomMediaIO.tagManager.addTag(tag, level);
        }
      }
    }

    @Override
    public boolean equals(Object o) {
      if (this == o) {
        return true;
      }
      if (o == null || getClass() != o.getClass()) {
        return false;
      }
      DicomData dicomData = (DicomData) o;
      return Objects.equals(title, dicomData.title)
          && Arrays.equals(infos, dicomData.infos)
          && level == dicomData.level;
    }

    @Override
    public int hashCode() {
      int result = Objects.hash(title, level);
      result = 31 * result + Arrays.hashCode(infos);
      return result;
    }

    @Override
    public String toString() {
      return title;
    }
  }
}
