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
import java.awt.Point;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextPane;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableModel;
import javax.swing.table.TableRowSorter;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultCaret;
import javax.swing.text.DefaultHighlighter;
import javax.swing.text.Style;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyleContext;
import javax.swing.text.StyledDocument;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.ElementDictionary;
import org.dcm4che3.data.Sequence;
import org.dcm4che3.data.VR;
import org.dcm4che3.img.DicomMetaData;
import org.dcm4che3.util.TagUtils;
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
import org.weasis.core.api.media.data.Series;
import org.weasis.core.api.media.data.TagReadable;
import org.weasis.core.api.media.data.TagUtil;
import org.weasis.core.api.media.data.TagView;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.util.Bundles;
import org.weasis.core.api.util.FontItem;
import org.weasis.core.api.util.ResourceUtil;
import org.weasis.core.api.util.ResourceUtil.ActionIcon;
import org.weasis.core.ui.editor.SeriesViewer;
import org.weasis.core.ui.editor.SeriesViewerEvent;
import org.weasis.core.ui.editor.SeriesViewerEvent.EVENT;
import org.weasis.core.ui.editor.image.ImageViewerPlugin;
import org.weasis.core.ui.editor.image.LayoutComponent;
import org.weasis.core.ui.editor.image.LayoutComponents;
import org.weasis.core.ui.editor.image.ViewCanvas;
import org.weasis.core.ui.editor.image.ViewerPlugin;
import org.weasis.core.ui.util.TableColumnAdjuster;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.codec.DcmMediaReader;
import org.weasis.dicom.codec.DicomMediaIO;
import org.weasis.dicom.codec.DicomSpecialElement;
import org.weasis.dicom.codec.TagD.Level;
import org.weasis.dicom.codec.utils.DicomMediaUtils;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.DicomViewerPlugin;
import org.weasis.dicom.explorer.Messages;
import org.weasis.dicom.explorer.wado.DicomManager;

public class DicomFieldsView extends JTabbedPane implements LayoutComponent {

  private static final Logger LOGGER = LoggerFactory.getLogger(DicomFieldsView.class);

  public static final String[] columns = {
    Messages.getString("tag.id"), "VR", Messages.getString("tag.name"), Messages.common("value")
  };

  private final JScrollPane allPane = new JScrollPane();
  private final JScrollPane limitedPane = new JScrollPane();
  private final JTextPane jTextPaneLimited = new JTextPane();
  private final SeriesViewer<?> viewer;
  private MediaElement currentMedia;
  private MediaSeries<?> currentSeries;
  private MediaSeries<?> series;

  /** Both tabs render into a cached document, so a masking change has to rebuild them. */
  private final Runnable maskListener =
      () -> GuiExecutor.execute(() -> changeDicomInfo(currentSeries, currentMedia));

  private final JPanel tableContainer;
  private final DefaultTableModel tableModel =
      new DefaultTableModel(columns, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
          return false;
        }
      };

  private final JTable jtable =
      new JTable(tableModel) {
        @Override
        public Component prepareRenderer(TableCellRenderer renderer, int row, int column) {
          Component comp = super.prepareRenderer(renderer, row, column);

          // Get tooltip for the row
          Object value = getValueAt(row, column);
          if (value != null && comp instanceof JComponent jComponent) {
            jComponent.setToolTipText(Bundles.labeled(getColumnName(column), value));
          }
          return comp;
        }
      };
  private final TagSearchTablePanel tagSearchTablePanel;
  private final TagSearchDocumentPanel tagSearchDocumentPanel;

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

  public DicomFieldsView(SeriesViewer<?> viewer) {
    this.viewer = viewer;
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
    this.tagSearchTablePanel = new TagSearchTablePanel(jtable, tableContainer);
    dump.add(tagSearchTablePanel, BorderLayout.NORTH);
    jtable.getTableHeader().setReorderingAllowed(false);
    jtable.setShowVerticalLines(true);
    jtable.setFont(FontItem.SMALL.getFont());
    tableContainer.add(jtable.getTableHeader(), BorderLayout.PAGE_START);
    tableContainer.add(jtable, BorderLayout.CENTER);
    allPane.setViewportView(tableContainer);
    dump.add(allPane, BorderLayout.CENTER);
    setPreferredSize(GuiUtils.getDimension(400, 300));
    setMinimumSize(GuiUtils.getDimension(150, 50));

    this.addChangeListener(_ -> changeDicomInfo(currentSeries, currentMedia));
    this.addComponentListener(
        new java.awt.event.ComponentAdapter() {
          @Override
          public void componentResized(java.awt.event.ComponentEvent evt) {
            TableColumnAdjuster.adjustPreferredSizeForViewPort(jtable, tableContainer);
          }
        });
  }

  /** Listens only while displayed, so a closed header window is not retained by the mask. */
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

  @Override
  public void changingViewContentEvent(SeriesViewerEvent event) {
    EVENT type = event.getEventType();
    if (event.getSeriesViewer() == viewer
        && (EVENT.SELECT.equals(type) || EVENT.LAYOUT.equals(type))) {
      currentMedia = event.getMediaElement();
      currentSeries = event.getSeries();
      changeDicomInfo(currentSeries, currentMedia);
    }
  }

  private void changeDicomInfo(MediaSeries<?> series, MediaElement media) {
    int index = getSelectedIndex();
    if (index == 0) {
      displayLimitedDicomInfo(series, media);
    } else {
      displayAllDicomInfo(series, media);
    }
    this.series = series;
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

  private void displayAllDicomInfo(MediaSeries<?> series, MediaElement media) {
    tableContainer.removeAll();
    Point oldPosition = null;
    boolean init = jtable.getRowCount() == 0;
    if (!init) {
      if (Objects.equals(series, this.series)) {
        oldPosition = allPane.getViewport().getViewPosition();
      }
      tableModel.setRowCount(0);
    }

    if (media != null) {
      MediaReader loader = media.getMediaReader();
      if (loader instanceof DicomMediaIO dicomMediaIO) {
        DicomMetaData metaData = dicomMediaIO.getDicomMetaData();
        if (metaData != null) {
          printAttribute(tableModel, metaData.getFileMetaInformation());
          printAttribute(tableModel, metaData.getDicomObject());
        }
      } else if (loader instanceof DcmMediaReader reader) {
        printAttribute(tableModel, reader.getDicomObject());
      }
    }
    jtable.getColumnModel().setColumnMargin(GuiUtils.getScaleLength(7));
    tagSearchTablePanel.filter();
    if (oldPosition != null) {
      allPane.getViewport().setViewPosition(oldPosition);
    }
  }

  private static void printAttribute(DefaultTableModel model, Attributes dcmObj) {
    if (dcmObj != null) {
      int[] tags = dcmObj.tags();
      for (int tag : tags) {
        try {
          printElement(model, dcmObj, tag);
        } catch (Exception e) {
          LOGGER.error("Cannot print tag {}", TagUtils.toString(tag), e);
          Object[] values = new Object[4];
          values[0] = TagUtils.toString(tag);
          values[3] = "CANNOT READ TAG"; // NON-NLS
          model.addRow(values);
        }
      }
    }
  }

  private static void printElement(DefaultTableModel model, Attributes dcmObj, int tag) {
    String privateCreator = dcmObj.privateCreatorOf(tag);
    int level = dcmObj.getLevel();
    VR.Holder holder = new VR.Holder();
    Object val = dcmObj.getValue(tag, holder);

    Object[] values = new Object[4];
    values[0] = getPrefixTag(level) + TagUtils.toString(tag);
    values[1] = holder.vr;

    String word = ElementDictionary.keywordOf(tag, privateCreator);
    if (!StringUtil.hasText(word)) {
      word = "PrivateTag";
    }
    values[2] = word;

    Sequence seq = dcmObj.getSequence(tag);
    if (seq != null) {
      if (!seq.isEmpty()) {
        printSequence(seq, model, values);
      } else {
        values[3] = "";
        model.addRow(values);
      }
    } else {
      if (holder.vr.isInlineBinary()) {
        values[3] = "binary data"; // NON-NLS
      } else {
        values[3] =
            maskValue(tag, privateCreator, printItem(dcmObj.getStrings(privateCreator, tag)));
      }
      model.addRow(values);
    }
  }

  private static String getPrefixTag(int level) {
    StringBuilder buf = new StringBuilder();
    if (level > 0) {
      buf.insert(0, "-->");
    }
    for (int i = 1; i < level; i++) {
      buf.insert(0, "--");
    }
    return buf.toString();
  }

  private static String printItem(String[] values) {
    StringBuilder buf = new StringBuilder();
    if (values != null && values.length > 0) {
      buf.append(values[0]);
      for (int i = 1; i < values.length; i++) {
        buf.append("\\");
        buf.append(values[i]);
      }
      if (buf.length() > 256) {
        buf.setLength(253);
        buf.append("...");
      }
    }
    return buf.toString();
  }

  /**
   * The dump shows the header as it is stored, so it is the one place where an active mask has to
   * be applied to raw attributes rather than to a display model.
   */
  private static String maskValue(int tagId, String privateCreator, String value) {
    TagW tag = DicomMediaUtils.maskingTag(tagId, privateCreator);
    return tag == null ? value : IdentityMask.maskText(tag, value);
  }

  private static void printSequence(Sequence seq, DefaultTableModel model, Object[] values) {
    String items = seq.size() <= 1 ? " item" : " items"; // NON-NLS
    values[3] = printItem(new String[] {seq.size() + items});
    model.addRow(values);

    for (int i = 0; i < seq.size(); i++) {
      Attributes attributes = seq.get(i);
      int level = attributes.getLevel();
      Object[] v = new Object[4];
      v[0] = getPrefixTag(level) + " ITEM #" + (i + 1); // NON-NLS
      v[1] = "";
      v[2] = "";
      v[3] = "";
      model.addRow(v);

      int[] tags = attributes.tags();
      for (int tag : tags) {
        printElement(model, attributes, tag);
      }
    }
  }

  private void displayLimitedDicomInfo(MediaSeries<?> series, MediaElement media) {
    StyledDocument doc = jTextPaneLimited.getStyledDocument();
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
    limitedPane.setViewportView(jTextPaneLimited);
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
                    mask == null ? val : mask.apply(tag, val), tag.addGMTOffset(null, series));
        try {
          doc.insertString(
              doc.getLength(), tag.getDisplayedName(), doc.getStyle("normal")); // NON-NLS
          doc.insertString(
              doc.getLength(),
              StringUtil.COLON_AND_SPACE + text + "\n",
              doc.getStyle("bold")); // NON-NLS
        } catch (BadLocationException e) {
          LOGGER.error("Writing text issue", e);
        }
        break;
      }
    }
    return exist;
  }

  public static void displayHeader(ImageViewerPlugin<?> container) {
    if (container != null) {
      ViewCanvas<?> selView = container.getSelectedViewCanvas();
      if (selView != null) {
        showHeaderDialog(container, selView.getSeries(), selView.getImage());
      }
    }
  }

  public static void displayHeaderForSpecialElement(ViewerPlugin<?> container, Series<?> series) {
    if (container != null && series != null) {
      DicomSpecialElement dcm =
          DicomModel.getFirstSpecialElement(series, DicomSpecialElement.class);
      showHeaderDialog(container, series, dcm);
    }
  }

  public static void showHeaderDialog(
      SeriesViewer<?> container, MediaSeries<? extends MediaElement> series, MediaElement dcm) {
    if (container != null && series != null && dcm != null) {
      JFrame frame = new JFrame(Messages.getString("DicomExplorer.dcmInfo"));
      frame.setSize(GuiUtils.getDimension(650, 600));
      DicomFieldsView view = new DicomFieldsView(container);
      view.changingViewContentEvent(new SeriesViewerEvent(container, series, dcm, EVENT.SELECT));
      JPanel panel = new JPanel();
      panel.setLayout(new BorderLayout());
      panel.add(view);
      frame.getContentPane().add(panel);
      frame.setIconImage(ResourceUtil.getIcon(ActionIcon.METADATA).derive(64, 64).getImage());
      Component c =
          container instanceof Component component
              ? component
              : GuiUtils.getUICore().getCenterWorkspace();
      GuiUtils.showCenterScreen(frame, c);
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
