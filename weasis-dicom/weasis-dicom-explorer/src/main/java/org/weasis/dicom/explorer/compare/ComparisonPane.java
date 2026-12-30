/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.compare;

import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.ui.FlatUIUtils;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Point;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JToggleButton;
import javax.swing.UIManager;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableColumn;
import javax.swing.table.TableModel;
import javax.swing.table.TableRowSorter;
import net.miginfocom.swing.MigLayout;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.gui.util.WrapLayout;
import org.weasis.core.api.media.data.IdentityMask;
import org.weasis.core.api.service.WProperties;
import org.weasis.core.api.util.Bundles;
import org.weasis.core.api.util.FontItem;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.codec.compare.ComparisonScope;
import org.weasis.dicom.codec.compare.DifferenceClass;
import org.weasis.dicom.explorer.LocalPersistence;
import org.weasis.dicom.explorer.Messages;
import org.weasis.dicom.explorer.compare.ComparisonReport.Row;
import org.weasis.dicom.explorer.compare.ComparisonReport.Section;
import org.weasis.dicom.explorer.compare.ComparisonReport.Tint;
import org.weasis.dicom.explorer.tag.TagSearchTablePanel;

/**
 * The table of a comparison: the two sides, what differs by topic, and below it the classes of
 * differences that are folded, with their counts.
 */
final class ComparisonPane extends JPanel {

  static final int MARKER = 0;
  static final int TAG = 1;
  static final int NAME = 2;
  static final int REFERENCE = 3;
  static final int COMPARED = 4;

  /** The width below which the column of the tags is left out. */
  private static final int NARROW = 500;

  private static final int CELL_MARGIN = 5;

  private static final String PREFERENCE = "dicom.compare.shown."; // NON-NLS

  /**
   * A line of the table: a row of the report, or the title of a section or of a topic.
   *
   * @param count the rows of a section, shown or closed
   */
  record Line(Row row, String title, boolean section, int count) {}

  private final JLabel referenceLabel = GuiUtils.disableHtml(new JLabel());
  private final JLabel comparedLabel = GuiUtils.disableHtml(new JLabel());
  private final JButton swapButton = new JButton("⇄");
  private final JLabel noticeLabel = GuiUtils.disableHtml(new JLabel());
  private final JCheckBox onlyDifferences =
      new JCheckBox(Messages.getString("DicomCompare.only_differences"), true);
  private final JPanel classBar = new JPanel(new WrapLayout(FlowLayout.LEADING, 4, 2));
  private final JPanel headerPanel;
  private final JPanel tableContainer = new JPanel(new BorderLayout());
  private final JScrollPane scrollPane = new JScrollPane(tableContainer);
  private final DefaultTableModel tableModel =
      new DefaultTableModel(new Object[] {"", "", "", "", ""}, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
          return false;
        }
      };
  private final JTable table = new JTable(tableModel);
  private final TagSearchTablePanel searchPanel;
  private final transient List<Line> lines = new ArrayList<>();
  private final Map<String, Boolean> openSections = new HashMap<>();
  private final transient Runnable maskListener = () -> GuiExecutor.execute(this::refresh);

  private transient Supplier<ComparisonReport> source;
  private transient ComparisonReport report;
  private transient Runnable swapAction;

  ComparisonPane() {
    super(new BorderLayout());
    setBorder(GuiUtils.getEmptyBorder(5));
    tableContainer.setPreferredSize(GuiUtils.getDimension(50, 50));
    tableContainer.setBorder(GuiUtils.getEmptyBorder(3, 3, 0, 3));
    table.setRowSorter(
        new TableRowSorter<TableModel>(tableModel) {
          @Override
          public boolean isSortable(int column) {
            return false;
          }
        });
    searchPanel =
        new TagSearchTablePanel(table, tableContainer) {
          @Override
          protected void filter() {
            super.filter();
            adjustColumns();
          }
        };
    table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
    table.setDefaultRenderer(Object.class, new Renderer());
    table.getTableHeader().setReorderingAllowed(false);
    table.setShowVerticalLines(true);
    table.setFont(FontItem.SMALL.getFont());
    table.addMouseListener(
        new MouseAdapter() {
          @Override
          public void mouseClicked(MouseEvent e) {
            clicked(e);
          }
        });
    tableContainer.add(table.getTableHeader(), BorderLayout.PAGE_START);
    tableContainer.add(table, BorderLayout.CENTER);

    swapButton.setToolTipText(Messages.getString("DicomCompare.swap"));
    swapButton.setFocusable(false);
    swapButton.putClientProperty(
        FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
    swapButton.addActionListener(_ -> swap());
    swapButton.setVisible(false);
    noticeLabel.setFont(FontItem.SMALL.getFont());
    noticeLabel.putClientProperty(FlatClientProperties.STYLE_CLASS, "small"); // NON-NLS
    onlyDifferences.addActionListener(_ -> fill());

    headerPanel =
        new JPanel(
            new MigLayout(
                "ins 2, fillx, hidemode 3", "[grow 50,fill]4[]4[grow 50,fill]")); // NON-NLS
    headerPanel.add(referenceLabel, "wmin 30lp"); // NON-NLS
    headerPanel.add(swapButton);
    headerPanel.add(comparedLabel, "wmin 30lp, wrap"); // NON-NLS
    headerPanel.add(noticeLabel, "spanx, wmin 30lp, wrap"); // NON-NLS
    headerPanel.add(searchPanel, "spanx, growx"); // NON-NLS
    add(headerPanel, BorderLayout.NORTH);
    add(scrollPane, BorderLayout.CENTER);
    add(classBar, BorderLayout.SOUTH);
    addComponentListener(
        new ComponentAdapter() {
          @Override
          public void componentResized(ComponentEvent evt) {
            adjustColumns();
          }
        });
  }

  /** Both values stay in sight: they are cut to the width that is there. */
  private void adjustColumns() {
    int available = scrollPane.getViewport().getWidth() - GuiUtils.insetWidth(tableContainer);
    if (available <= 0) {
      return;
    }
    FontMetrics metrics = table.getFontMetrics(table.getFont());
    FontMetrics bold = table.getFontMetrics(table.getFont().deriveFont(Font.BOLD));
    int[] preferred = new int[tableModel.getColumnCount()];
    for (int row = 0; row < tableModel.getRowCount(); row++) {
      FontMetrics used = lines.get(row).row() == null ? bold : metrics;
      for (int column = TAG; column < preferred.length; column++) {
        String text = ValueDifference.of((String) tableModel.getValueAt(row, column), null).text();
        preferred[column] = Math.max(preferred[column], used.stringWidth(text) + CELL_MARGIN);
      }
    }
    preferred[MARKER] = metrics.stringWidth("∅") + 2 * CELL_MARGIN;
    int[] widths = columnWidths(preferred, available, GuiUtils.getScaleLength(NARROW));
    for (int column = 0; column < widths.length; column++) {
      TableColumn tableColumn = table.getColumnModel().getColumn(column);
      tableColumn.setMinWidth(0);
      tableColumn.setPreferredWidth(widths[column]);
      tableColumn.setWidth(widths[column]);
    }
    int height =
        table.getRowHeight() * table.getRowCount()
            + table.getTableHeader().getPreferredSize().height
            + GuiUtils.insetHeight(tableContainer);
    tableContainer.setPreferredSize( // NOSONAR the height follows the rows
        new Dimension(available + GuiUtils.insetWidth(tableContainer), height));
    tableContainer.revalidate();
  }

  /**
   * The widths of the columns, which fill what is available: below {@code narrow} the tag is left
   * to the tooltip, the name takes a third at most, and the two values share the rest.
   */
  static int[] columnWidths(int[] preferred, int available, int narrow) {
    int[] widths = preferred.clone();
    if (available < narrow) {
      widths[TAG] = 0;
    }
    widths[NAME] = Math.min(widths[NAME], available / 3);
    int rest = Math.max(0, available - widths[MARKER] - widths[TAG] - widths[NAME]);
    int half = rest / 2;
    if (preferred[REFERENCE] < half && preferred[COMPARED] > half) {
      widths[REFERENCE] = Math.max(preferred[REFERENCE], rest - preferred[COMPARED]);
    } else if (preferred[COMPARED] < half && preferred[REFERENCE] > half) {
      widths[REFERENCE] = Math.min(preferred[REFERENCE], rest - preferred[COMPARED]);
    } else {
      widths[REFERENCE] = half;
    }
    widths[COMPARED] = rest - widths[REFERENCE];
    return widths;
  }

  /** Listens only while displayed, so a closed window is not retained by the mask. */
  @Override
  public void addNotify() {
    super.addNotify();
    IdentityMask.addChangeListener(maskListener);
  }

  @Override
  public void removeNotify() {
    IdentityMask.removeChangeListener(maskListener);
    super.removeNotify();
  }

  /** Shows the equal attributes as well, where the values matter as much as their differences. */
  void showAll() {
    onlyDifferences.setSelected(false);
  }

  /** What the swap button does; null hides it. */
  void setSwapAction(Runnable action) {
    swapAction = action;
  }

  private void swap() {
    if (swapAction != null) {
      swapAction.run();
    }
  }

  /** Shows a report; the source is asked again when the identity mask changes. */
  void show(Supplier<ComparisonReport> newSource) {
    source = newSource;
    refresh();
  }

  /** Shows a sentence in place of a result. */
  void showMessage(String message) {
    source = null;
    report = null;
    referenceLabel.setText(null);
    comparedLabel.setText(null);
    noticeLabel.setText(message);
    noticeLabel.setToolTipText(message);
    noticeLabel.setVisible(true);
    lines.clear();
    tableModel.setRowCount(0);
    classBar.removeAll();
    refreshLayout();
  }

  private void refresh() {
    if (source != null) {
      report = source.get();
      fill();
    }
  }

  private void clicked(MouseEvent e) {
    int row = table.rowAtPoint(e.getPoint());
    if (row < 0) {
      return;
    }
    Line line = lines.get(table.convertRowIndexToModel(row));
    if (line.section()) {
      toggleSection(line.title());
    } else if (e.getClickCount() == 2 && line.row() != null && line.row().action() != null) {
      line.row().action().run();
    }
  }

  private void toggleSection(String title) {
    report.sections().stream()
        .filter(s -> title.equals(s.title()))
        .findFirst()
        .ifPresent(
            s -> {
              openSections.put(title, !isOpen(s));
              fill();
            });
  }

  private boolean isOpen(Section section) {
    return section.title() == null || openSections.getOrDefault(section.title(), section.open());
  }

  // ---- classes

  private String preference(DifferenceClass type) {
    return PREFERENCE + report.scope().name().toLowerCase(Locale.ROOT) + '.' + type.id();
  }

  private boolean isShown(DifferenceClass type) {
    return type == DifferenceClass.SETTING
        || LocalPersistence.getProperties()
            .getBooleanProperty(preference(type), !type.isFoldedByDefault(report.scope()));
  }

  private void setShown(DifferenceClass type, boolean shown) {
    WProperties properties = LocalPersistence.getProperties();
    properties.putBooleanProperty(preference(type), shown);
    fill();
  }

  private void fillClassBar(Map<DifferenceClass, Integer> counts) {
    classBar.removeAll();
    if (report.hasEqualRows()) {
      classBar.add(onlyDifferences);
    }
    counts.forEach(
        (type, count) -> {
          if (type != DifferenceClass.SETTING) {
            String label = Messages.getString("DicomCompare.class." + type.name());
            JToggleButton button = new JToggleButton(Bundles.labeled(label, count));
            button.setSelected(isShown(type));
            button.setFont(FontItem.MINI.getFont());
            button.setFocusable(false);
            button.putClientProperty(
                FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_ROUND_RECT);
            button.setToolTipText(Messages.getString("DicomCompare.class_tip"));
            button.addActionListener(_ -> setShown(type, button.isSelected()));
            classBar.add(button);
          }
        });
  }

  // ---- lines

  /** The lines a report shows, given the classes shown and the sections open. */
  private void fill() {
    if (report == null) {
      return;
    }
    Map<DifferenceClass, Integer> counts = report.counts();
    Set<DifferenceClass> shown = EnumSet.of(DifferenceClass.SETTING);
    counts.keySet().stream().filter(this::isShown).forEach(shown::add);
    int folded =
        counts.entrySet().stream()
            .filter(e -> !shown.contains(e.getKey()))
            .mapToInt(Map.Entry::getValue)
            .sum();
    Point position = scrollPane.getViewport().getViewPosition();
    lines.clear();
    lines.addAll(lines(report, shown, onlyDifferences.isSelected(), this::isOpen));
    tableModel.setRowCount(0);
    for (Line line : lines) {
      tableModel.addRow(cells(line));
    }
    var columns = table.getColumnModel();
    columns.getColumn(MARKER).setHeaderValue("");
    columns.getColumn(TAG).setHeaderValue(Messages.getString("tag.id"));
    columns.getColumn(NAME).setHeaderValue(Messages.getString("tag.name"));
    columns.getColumn(REFERENCE).setHeaderValue(columnTitle(true));
    columns.getColumn(COMPARED).setHeaderValue(columnTitle(false));
    referenceLabel.setText(swapAction == null ? null : report.reference());
    referenceLabel.setToolTipText(GuiUtils.plainText(referenceLabel.getText()));
    comparedLabel.setText(swapAction == null ? null : report.compared());
    comparedLabel.setToolTipText(GuiUtils.plainText(comparedLabel.getText()));
    noticeLabel.setText(String.join("  •  ", notices(report, folded, shown)));
    noticeLabel.setToolTipText(GuiUtils.plainText(noticeLabel.getText()));
    noticeLabel.setVisible(StringUtil.hasText(noticeLabel.getText()));
    fillClassBar(counts);
    refreshLayout();
    scrollPane.getViewport().setViewPosition(position);
  }

  private String columnTitle(boolean first) {
    if (swapAction != null) {
      return Messages.getString(first ? "DicomCompare.reference" : "DicomCompare.compared");
    }
    return first ? report.reference() : report.compared();
  }

  static List<String> notices(ComparisonReport report, int folded, Set<DifferenceClass> shown) {
    List<String> notices = new ArrayList<>(report.notices());
    boolean none =
        report.sections().stream()
            .flatMap(s -> s.rows().stream())
            .allMatch(r -> r.equal() || !shown.contains(r.type()));
    if (none) {
      // never says "identical" while something is out of sight
      notices.addFirst(
          folded == 0
              ? Messages.getString("DicomCompare.no_difference")
              : Messages.format("DicomCompare.no_difference_shown", folded));
    }
    if (report.hidden() > 0) {
      notices.add(Messages.format("DicomCompare.masked", report.hidden()));
    }
    return notices;
  }

  static List<Line> lines(
      ComparisonReport report,
      Set<DifferenceClass> shown,
      boolean onlyDifferences,
      Predicate<Section> isOpen) {
    List<Line> lines = new ArrayList<>();
    for (Section section : report.sections()) {
      List<Row> rows =
          section.rows().stream()
              .filter(r -> r.equal() ? !onlyDifferences : shown.contains(r.type()))
              .toList();
      if (section.title() != null) {
        lines.add(new Line(null, section.title(), true, rows.size()));
      }
      if (!isOpen.test(section)) {
        continue;
      }
      String topic = null;
      for (Row row : rows) {
        if (row.topic() != null && !Objects.equals(topic, row.topic())) {
          topic = row.topic();
          lines.add(new Line(null, topic, false, 0));
        }
        lines.add(new Line(row, null, false, 0));
      }
    }
    return lines;
  }

  private Object[] cells(Line line) {
    Row row = line.row();
    if (row != null) {
      return new Object[] {row.marker(), row.tag(), row.name(), row.reference(), row.compared()};
    }
    if (line.section()) {
      Section section =
          report.sections().stream()
              .filter(s -> line.title().equals(s.title()))
              .findFirst()
              .orElseThrow();
      String arrow = isOpen(section) ? "▾" : "▸";
      return new Object[] {
        line.count() == 0 ? "" : arrow, "", Bundles.labeled(line.title(), line.count()), "", ""
      };
    }
    return new Object[] {"", "", line.title(), "", ""};
  }

  private void refreshLayout() {
    boolean shown = report != null;
    searchPanel.setVisible(shown);
    scrollPane.setVisible(shown);
    swapButton.setVisible(shown && swapAction != null);
    searchPanel.refresh();
    headerPanel.revalidate();
    classBar.revalidate();
    classBar.repaint();
    table.getTableHeader().repaint();
  }

  // ---- drawing

  private static Color themeColor(String key, Color fallback) {
    return FlatUIUtils.getUIColor(key, fallback);
  }

  private static Color blend(Color a, Color b, double ratio) {
    return new Color(
        (int) Math.round(a.getRed() + (b.getRed() - a.getRed()) * ratio),
        (int) Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * ratio),
        (int) Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * ratio));
  }

  private static Color color(Tint tint) {
    return switch (tint) {
      case NONE -> null;
      case CHANGED -> themeColor("Actions.Yellow", Color.ORANGE); // NON-NLS
      case REMOVED -> themeColor("Actions.Red", Color.RED); // NON-NLS
      case ADDED -> themeColor("Actions.Green", Color.GREEN); // NON-NLS
    };
  }

  private final class Renderer implements TableCellRenderer {
    private final DifferenceLabel label = new DifferenceLabel();

    private Renderer() {
      label.setBorder(BorderFactory.createEmptyBorder(1, 2, 1, 2));
    }

    @Override
    public Component getTableCellRendererComponent(
        JTable t, Object value, boolean selected, boolean focus, int viewRow, int column) {
      Line line = lines.get(t.convertRowIndexToModel(viewRow));
      Color back = selected ? t.getSelectionBackground() : t.getBackground();
      label.setComponentOrientation(t.getComponentOrientation());
      label.setForeground(selected ? t.getSelectionForeground() : t.getForeground());
      label.setFont(line.row() == null ? t.getFont().deriveFont(Font.BOLD) : t.getFont());
      label.setToolTipText(GuiUtils.plainText(tooltip(line, value, column)));
      Row row = line.row();
      if (row == null) {
        label.setText(String.valueOf(value));
        label.setParts(List.of(), null);
        label.setBackground(
            line.section() && !selected
                ? themeColor("TableHeader.background", UIManager.getColor("Panel.background"))
                : back);
      } else {
        fillValue(row, String.valueOf(value), column, back, selected, length(t, column, value));
      }
      label.setSearch(searchPanel.getSearchText(), themeColor("Actions.Blue", Color.BLUE));
      return label;
    }

    private void fillValue(
        Row row, String value, int column, Color back, boolean selected, int length) {
      Color tint = color(row.tint());
      boolean isValue = column >= REFERENCE;
      ValueDifference shown =
          ValueDifference.of(
              value,
              isValue && row.tint() == Tint.CHANGED
                  ? column == REFERENCE ? row.compared() : row.reference()
                  : null,
              length);
      label.setText(shown.text());
      label.setParts(
          report.scope() == ComparisonScope.STUDIES ? List.of() : shown.parts(),
          tint == null ? null : blend(back, tint, 0.5));
      boolean colored = tint != null && !selected && (isValue || column == MARKER);
      label.setBackground(colored ? blend(back, tint, 0.18) : back);
    }

    /** The characters a column has room for, when the text does not fit in it. */
    private int length(JTable t, int column, Object value) {
      FontMetrics metrics = t.getFontMetrics(t.getFont());
      int width = t.getColumnModel().getColumn(column).getWidth() - CELL_MARGIN;
      if (metrics.stringWidth(String.valueOf(value)) <= width) {
        return ValueDifference.MAX_LENGTH;
      }
      return width / Math.max(1, metrics.charWidth('0')) + 1;
    }

    private String tooltip(Line line, Object value, int column) {
      if (line.row() == null) {
        return line.section() ? Messages.getString("DicomCompare.section_tip") : null;
      }
      String text = ValueDifference.of(String.valueOf(value), null).text();
      String vr = line.row().vr();
      return column == NAME && vr != null
          ? line.row().tag() + ' ' + Bundles.labeled(text, vr)
          : StringUtil.hasText(text) ? text : null;
    }
  }
}
