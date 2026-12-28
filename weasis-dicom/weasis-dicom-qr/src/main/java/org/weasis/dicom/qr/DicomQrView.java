/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.qr;

import com.formdev.flatlaf.FlatClientProperties;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.event.ActionListener;
import java.awt.event.ItemEvent;
import java.io.File;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.time.temporal.WeekFields;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Locale.Category;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.swing.BoxLayout;
import javax.swing.ComboBoxModel;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFormattedTextField;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JProgressBar;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.JToolBar;
import javax.swing.SwingUtilities;
import javax.swing.event.ChangeListener;
import javax.swing.event.ListDataEvent;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.img.util.DicomObjectUtil;
import org.dcm4che3.net.QueryOption;
import org.dcm4che3.net.Status;
import org.dcm4che3.net.service.QueryRetrieveLevel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.explorer.DataExplorerView;
import org.weasis.core.api.gui.util.AbstractItemDialogPage;
import org.weasis.core.api.gui.util.AppProperties;
import org.weasis.core.api.gui.util.CheckBoxModel;
import org.weasis.core.api.gui.util.CollapsiblePanel;
import org.weasis.core.api.gui.util.DropDownButton;
import org.weasis.core.api.gui.util.GroupCheckBoxMenu;
import org.weasis.core.api.gui.util.GroupRadioMenu;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.gui.util.WinUtil;
import org.weasis.core.api.gui.util.WrapFlowLayout;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.Series;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.media.data.TagW.TagType;
import org.weasis.core.api.net.auth.AuthMethod;
import org.weasis.core.api.net.auth.OAuth2ServiceFactory;
import org.weasis.core.api.service.WProperties;
import org.weasis.core.api.util.Bundles;
import org.weasis.core.api.util.ResourceUtil;
import org.weasis.core.api.util.ResourceUtil.ActionIcon;
import org.weasis.core.api.util.ThreadUtil;
import org.weasis.core.ui.pref.PreferenceDialog;
import org.weasis.core.ui.tp.raven.datetime.DatePicker;
import org.weasis.core.ui.tp.raven.datetime.event.DateSelectionListener;
import org.weasis.core.ui.tp.raven.spinner.SpinnerProgress;
import org.weasis.core.util.FileUtil;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.display.CharsetEncoding;
import org.weasis.dicom.codec.display.Modality;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.LoadLocalDicom;
import org.weasis.dicom.explorer.PluginOpeningStrategy;
import org.weasis.dicom.explorer.imp.ImportDicom;
import org.weasis.dicom.explorer.main.DicomExplorer;
import org.weasis.dicom.explorer.pref.node.AbstractDicomNode;
import org.weasis.dicom.explorer.pref.node.AbstractDicomNode.RetrieveType;
import org.weasis.dicom.explorer.pref.node.AbstractDicomNode.UsageType;
import org.weasis.dicom.explorer.pref.node.AuthenticationPersistence;
import org.weasis.dicom.explorer.pref.node.DefaultDicomNode;
import org.weasis.dicom.explorer.pref.node.DicomWebNode;
import org.weasis.dicom.explorer.pref.node.DicomWebNode.WebType;
import org.weasis.dicom.explorer.rs.RsQueryParams;
import org.weasis.dicom.explorer.rs.RsQueryResult;
import org.weasis.dicom.explorer.wado.DownloadManager;
import org.weasis.dicom.op.CFind;
import org.weasis.dicom.param.AdvancedParams;
import org.weasis.dicom.param.ConnectOptions;
import org.weasis.dicom.param.DicomParam;
import org.weasis.dicom.param.DicomProgress;
import org.weasis.dicom.param.DicomState;
import org.weasis.dicom.tool.DicomListener;
import org.weasis.dicom.web.HttpWarning;

public class DicomQrView extends AbstractItemDialogPage implements ImportDicom {

  private static final Logger LOGGER = LoggerFactory.getLogger(DicomQrView.class);

  /** Depth of a study path in the result tree: root, patient, study. */
  private static final int STUDY_LEVEL = 3;

  private static final int SERIES_LEVEL = 4;

  private DicomWebNode retrieveNode;

  public enum Period {
    ALL(Messages.getString("DicomQrView.all_dates"), () -> null),

    TODAY(Messages.getString("DicomQrView.today"), Period::today),

    YESTERDAY(Messages.getString("DicomQrView.yesterday"), () -> today().minusDays(1)),

    BEFORE_YESTERDAY(Messages.getString("DicomQrView.day_before_yest"), () -> today().minusDays(2)),

    CUR_WEEK(
        Messages.getString("DicomQrView.this_week"),
        () -> today().with(WeekFields.of(Locale.getDefault(Category.FORMAT)).dayOfWeek(), 1),
        Period::today),

    CUR_MONTH(
        Messages.getString("DicomQrView.this_month"),
        () -> today().with(TemporalAdjusters.firstDayOfMonth()),
        Period::today),

    CUR_YEAR(
        Messages.getString("DicomQrView.this_year"),
        () -> today().with(TemporalAdjusters.firstDayOfYear()),
        Period::today),

    LAST_DAY(Messages.getString("DicomQrView.last_24h"), () -> today().minusDays(1), Period::today),

    LAST_2_DAYS(
        Messages.getString("DicomQrView.last_2_d"), () -> today().minusDays(2), Period::today),

    LAST_3_DAYS(
        Messages.getString("DicomQrView.last_3_d"), () -> today().minusDays(3), Period::today),

    LAST_WEEK(Messages.getString("DicomQrView.last_w"), () -> today().minusWeeks(1), Period::today),

    LAST_2_WEEKS(
        Messages.getString("DicomQrView.last_2_w"), () -> today().minusWeeks(2), Period::today),

    LAST_MONTH(
        Messages.getString("DicomQrView.last_m"), () -> today().minusMonths(1), Period::today),

    LAST_3_MONTHS(
        Messages.getString("DicomQrView.last_3_m"), () -> today().minusMonths(3), Period::today),

    LAST_6_MONTHS(
        Messages.getString("DicomQrView.last_6_m"), () -> today().minusMonths(6), Period::today),

    LAST_YEAR(
        Messages.getString("DicomQrView.last_year"), () -> today().minusYears(1), Period::today);

    private final String displayName;
    private final Supplier<LocalDate> startSupplier;
    private final Supplier<LocalDate> endSupplier;

    Period(String name, Supplier<LocalDate> dateSupplier) {
      this.displayName = name;
      this.startSupplier = dateSupplier;
      this.endSupplier = dateSupplier;
    }

    Period(String name, Supplier<LocalDate> startSupplier, Supplier<LocalDate> endSupplier) {
      this.displayName = name;
      this.startSupplier = startSupplier;
      this.endSupplier = endSupplier;
    }

    public LocalDate getStart() {
      return startSupplier.get();
    }

    public LocalDate getEnd() {
      return endSupplier.get();
    }

    private static LocalDate today() {
      return LocalDate.now(ZoneId.systemDefault());
    }

    @Override
    public String toString() {
      return displayName;
    }

    public static Period getPeriod(String name) {
      if (StringUtil.hasText(name)) {
        try {
          return Period.valueOf(name);
        } catch (Exception e) {
          LOGGER.error("Cannot get Period from {}", name, e);
        }
      }
      return null;
    }
  }

  private static final String LAST_SEL_NODE = "lastSelNode";
  private static final String LAST_CALLING_NODE = "lastCallingNode";
  private static final String SOURCE_EXPANDED = "dicom.qr.source.expanded"; // NON-NLS
  private static final String CRITERIA_EXPANDED = "dicom.qr.criteria.expanded"; // NON-NLS

  /** The height the result tree keeps (unscaled) before the whole page scrolls. */
  private static final int TREE_MIN_HEIGHT = 100;

  private static final String LAST_DICOM_CHARSET = "lastRDicomCharset";
  private static final String LAST_RETRIEVE_TYPE = "lastRetrieveType";
  private static final String LAST_RETRIEVE_LIMIT = "lastRetrieveLimit";
  private static final String LAST_SEL_TEMPLATE = "lastSelTemplate";
  private final JComboBox<AbstractDicomNode> comboDestinationNode = new JComboBox<>();
  private final JComboBox<SearchParameters> templateComboBox = new JComboBox<>();
  private final JTextField tfSearch = new JTextField(25);
  private final JToggleButton fuzzyButton =
      new JToggleButton(ResourceUtil.getIcon(ActionIcon.FUZZY));
  private final JLabel searchWarning = new JLabel();
  private final RetrieveTree tree = new RetrieveTree();

  private final JComboBox<TagW> comboTags =
      new JComboBox<>(
          TagD.getTagFromIDs(
              Tag.PatientName,
              Tag.PatientID,
              Tag.AccessionNumber,
              Tag.StudyID,
              Tag.StudyDescription,
              Tag.StudyInstanceUID,
              Tag.ReferringPhysicianName,
              Tag.PerformingPhysicianName,
              Tag.NameOfPhysiciansReadingStudy));
  private final GroupCheckBoxMenu groupMod = new GroupCheckBoxMenu();
  private final DropDownButton modButton =
      new DropDownButton(
          "search_mod", // NON-NLS
          Messages.common("modalities"),
          GuiUtils.getDownArrowIcon(),
          groupMod) {
        @Override
        protected JPopupMenu getPopupMenu() {
          JPopupMenu menu =
              (getMenuModel() == null) ? new JPopupMenu() : getMenuModel().createJPopupMenu();
          menu.setInvoker(this);
          return menu;
        }
      };
  private Period currentPeriod;
  private final GroupRadioMenu<Period> groupDate =
      new GroupRadioMenu<>() {
        @Override
        public void contentsChanged(ListDataEvent e) {
          super.contentsChanged(e);
          currentPeriod = getSelectedItem();
          if (currentPeriod != null) {
            startDatePicker.removeDateSelectionListener(dateChangeListener);
            endDatePicker.removeDateSelectionListener(dateChangeListener);
            startDatePicker.setSelectedDate(currentPeriod.getStart());
            endDatePicker.setSelectedDate(currentPeriod.getEnd());
            startDatePicker.addDateSelectionListener(dateChangeListener);
            endDatePicker.addDateSelectionListener(dateChangeListener);
          }
        }
      };
  private final DropDownButton dateButton =
      new DropDownButton(
          "search_date", // NON-NLS
          Messages.getString("DicomQrView.dates"),
          GuiUtils.getDownArrowIcon(),
          groupDate) {
        @Override
        protected JPopupMenu getPopupMenu() {
          JPopupMenu menu =
              (getMenuModel() == null) ? new JPopupMenu() : getMenuModel().createJPopupMenu();
          menu.setInvoker(this);
          return menu;
        }
      };
  private final DateSelectionListener dateChangeListener = a -> groupDate.setSelected(null);
  private final ActionListener destNodeListener = evt -> applySelectedArchive();
  // A node list edited anywhere (the preferences, the node-list dialog) reaches the docked panel
  private final Consumer<AbstractDicomNode.Type> nodesChangeListener =
      type -> {
        if (type == AbstractDicomNode.Type.DICOM
            || type == AbstractDicomNode.Type.WEB
            || type == AbstractDicomNode.Type.DICOM_CALLING) {
          GuiExecutor.execute(this::refreshNodeList);
        }
      };
  private final ChangeListener queryListener = e -> dicomQuery();
  private final DatePicker startDatePicker = buildStudyDatePicker();
  private final DatePicker endDatePicker = buildStudyDatePicker();
  private final DatePicker birthDatePicker = buildDatePicker();
  // Patient filters, on a line of their own: "Any" first, then the TagD.Sex values
  private final JComboBox<Object> comboSex =
      new JComboBox<>(
          Stream.concat(
                  Stream.of(Messages.getString("DicomQrView.sex_any")),
                  Stream.of(TagD.Sex.values()))
              .toArray());
  private final JComboBox<RetrieveType> comboDicomRetrieveType =
      new JComboBox<>(RetrieveType.values());
  private final JComboBox<AbstractDicomNode> comboCallingNode = new JComboBox<>();
  private final JComboBox<CharsetEncoding> comboCharset = new JComboBox<>(CharsetEncoding.values());
  private final DicomListener dicomListener;

  /** How the objects sent to the listener open: the strategy of the C-MOVE that asked for them. */
  private volatile PluginOpeningStrategy listenerStrategy = newListenerStrategy(); // NOSONAR

  private final ExecutorService executor = ThreadUtil.newFixedThreadPool(3, "DicomQueryRetrieve");
  private final JSpinner limitSpinner = new JSpinner();
  private final JSpinner pageSpinner = new JSpinner();
  private QueryProcess process;
  private AuthMethod authMethod;
  private CollapsiblePanel criteriaFold;
  private final JPanel textSearchPanel = wrapRow();
  private final JPanel datePanel = wrapRow();
  private final JButton addArchive = new JButton(Messages.getString("DicomQrView.add_archive"));
  private final SpinnerProgress progressBar = new SpinnerProgress();
  final JLabel lblCalling = new JLabel(Bundles.field(Messages.common("calling_node")));
  private final JLabel lblCharset = new JLabel(Bundles.field(Messages.getString("charset")));
  private final JLabel lblRetrieve = new JLabel(Bundles.field(Messages.common("retrieve")));

  public DicomQrView() {
    super(Messages.getString("DicomQrView.title"));
    int limit = StringUtil.getInt(getPersistence().getProperty(LAST_RETRIEVE_LIMIT), 10);
    GuiUtils.setNumberModel(limitSpinner, limit, 0, 999, 5);
    GuiUtils.setNumberModel(pageSpinner, 1, 1, 99999, 1);
    SearchParameters.loadSearchParameters(templateComboBox);
    initGUI();
    initialize(true);
    AbstractDicomNode.addNodesChangeListener(nodesChangeListener);

    DicomListener dcmListener = null;
    try {
      DataExplorerView dicomView = GuiUtils.getUICore().getExplorerPlugin(DicomExplorer.NAME);
      if (dicomView != null && dicomView.getDataExplorerModel() instanceof DicomModel model) {
        DicomProgress progress = new DicomProgress();
        progress.addProgressListener(
            p -> {
              Path current = p.getProcessedFile();
              if (current != null && p.getAttributes() == null) {
                // The series this object belongs to is resolved from the object itself: a C-MOVE
                // sends it here instead of through the retrieve association
                LoadQrSeries.applyIdentityOverrides(current, model, null);
                LoadLocalDicom task =
                    new LoadLocalDicom(
                        new File[] {current.toFile()}, false, model, listenerStrategy);
                DicomModel.LOADING_EXECUTOR.execute(task);
              }
            });
        dcmListener = new DicomListener(getSessionTempFolder(), progress);
      } else {
        dcmListener = new DicomListener(getSessionTempFolder());
      }

    } catch (RuntimeException e) {
      LOGGER.error("Cannot start DICOM listener", e);
    }
    dicomListener = dcmListener;
  }

  public static WProperties getPersistence() {
    return GuiUtils.getUICore().getPluginPersistence(DicomQrView.class.getPackageName());
  }

  public static Path getSessionTempFolder() {
    return FileUtil.createTempDir(
        AppProperties.buildAccessibleTempDirectory("tmp", "qr")); // NON-NLS;
  }

  /**
   * The archive, one search field and the dates, then the search row, above the result tree, which
   * scrolls on its own. What is set once in a while is folded: the other criteria (their number in
   * the title when some are set, so that a folded criterion is not forgotten) and the settings of
   * the archive. The rows wrap when the side is narrow, and the folds keep their state across
   * sessions.
   */
  public void initGUI() {
    tree.setSeriesLoader(this::loadSeriesInTree);
    JPanel criteria = getSearchPanel();
    criteriaFold =
        new CollapsiblePanel(
            Messages.getString("DicomQrView.more_criteria"), criteria, false, CRITERIA_EXPANDED);
    JPanel sourceOptions =
        GuiUtils.getVerticalBoxLayoutPanel(getCallingNodePanel(), getCharsetPanel());
    CollapsiblePanel sourceFold =
        new CollapsiblePanel(
            Messages.getString("dicom.source"), sourceOptions, false, SOURCE_EXPANDED);

    JPanel header = new JPanel();
    header.setLayout(new BoxLayout(header, BoxLayout.PAGE_AXIS));
    header.add(getArchivePanel());
    header.add(textSearchPanel);
    header.add(datePanel);
    header.add(getCtrlSearchPanel());
    header.add(criteriaFold);
    header.add(sourceFold);
    setHeaderAndList(header, tree, TREE_MIN_HEIGHT);
    comboSex.addItemListener(_ -> updateCriteriaTitle());
    birthDatePicker.addDateSelectionListener(_ -> updateCriteriaTitle());
  }

  /** Tells in the title of the folded criteria how many of them restrict the search. */
  private void updateCriteriaTitle() {
    int count = 0;
    if (getPatientSex() != null) {
      count++;
    }
    if (birthDatePicker.getSelectedDate() != null) {
      count++;
    }
    if (groupMod.getModelList().stream().anyMatch(box -> !box.isSelected())) {
      count++;
    }
    criteriaFold.setTitle(
        count == 0
            ? Messages.getString("DicomQrView.more_criteria")
            : Messages.format("DicomQrView.more_criteria_set", count));
  }

  private void openNodeList() {
    applyChange();
    PreferenceDialog dialog = new PreferenceDialog(SwingUtilities.getWindowAncestor(this));
    dialog.showPage(org.weasis.dicom.explorer.Messages.getString("DicomNodeListView.node_list"));
    // a saved change reloads the lists through nodesChangeListener
    GuiUtils.showCenterScreen(dialog);
  }

  /**
   * A row that wraps to the width of the side ({@link WrapFlowLayout}), aligned on the leading edge
   * of the vertical header.
   */
  private static JPanel wrapRow() {
    JPanel row =
        new JPanel(
            new WrapFlowLayout(
                GuiUtils.getScaleLength(ITEM_SEPARATOR),
                GuiUtils.getScaleLength(ITEM_SEPARATOR_SMALL)));
    row.setBorder(GuiUtils.getEmptyBorder(ITEM_SEPARATOR_SMALL, ITEM_SEPARATOR_SMALL));
    row.setAlignmentX(LEFT_ALIGNMENT);
    return row;
  }

  /**
   * Gives a field its preferred, minimum and maximum widths (unscaled): it shrinks in a narrow side
   * and does not stretch across a wide workspace tab when it fills its line.
   */
  private static <C extends JComponent> C sized(C field, int preferred, int min, int max) {
    GuiUtils.setPreferredWidth(field, preferred, min);
    field.setMaximumSize(
        new Dimension(GuiUtils.getScaleLength(max), field.getPreferredSize().height));
    return field;
  }

  /** Adds a label and its field, kept on the same line. */
  private static void addLabeled(JPanel row, JComponent label, JComponent field, boolean fill) {
    row.add(label, WrapFlowLayout.KEEP_WITH_NEXT);
    if (fill) {
      row.add(field, WrapFlowLayout.FILL);
    } else {
      row.add(field);
    }
  }

  public JPanel getArchivePanel() {
    JLabel lblDest = new JLabel(Bundles.field(Messages.getString("DicomQrView.arc")));
    AbstractDicomNode.addTooltipToComboList(comboDestinationNode);
    sized(comboDestinationNode, 250, 120, 420);
    JPanel row = wrapRow();
    addLabeled(row, lblDest, comboDestinationNode, true);
    // Without any archive, the only useful step is to add one
    addArchive.addActionListener(_ -> openNodeList());
    row.add(addArchive);
    return row;
  }

  public JPanel getCallingNodePanel() {
    sized(comboCallingNode, 200, 120, 300);
    AbstractDicomNode.addTooltipToComboList(comboCallingNode);

    final JButton btnGeneralOptions = new JButton(Messages.getString("DicomQrView.more_opt"));
    btnGeneralOptions.addActionListener(_ -> openNodeList());
    comboDicomRetrieveType.setToolTipText(Messages.getString("DicomQrView.msg_sel_type"));
    JPanel row = wrapRow();
    addLabeled(row, lblCalling, comboCallingNode, false);
    row.add(btnGeneralOptions);
    addLabeled(row, lblRetrieve, comboDicomRetrieveType, false);
    return row;
  }

  public JPanel getCharsetPanel() {
    sized(comboCharset, 250, 120, 380);
    JPanel row = wrapRow();
    addLabeled(row, lblCharset, comboCharset, true);
    return row;
  }

  public JPanel getCtrlSearchPanel() {
    JLabel labelLimit = new JLabel(Bundles.field(Messages.getString("limit")));
    limitSpinner.setToolTipText(Messages.getString("no.limit"));

    JLabel labelPage = new JLabel(Bundles.field(Messages.getString("page")));
    pageSpinner.addChangeListener(queryListener);
    progressBar.setEnabled(false);

    JButton searchBtn = new JButton(Messages.common("search"));
    searchBtn.setToolTipText(Messages.getString("DicomQrView.tips_dcm_query"));
    searchBtn.addActionListener(e -> dicomQuery());

    JPanel row = wrapRow();
    row.add(searchBtn);
    row.add(progressBar);
    addLabeled(row, labelLimit, limitSpinner, false);
    addLabeled(row, labelPage, pageSpinner, false);
    searchWarning.setMinimumSize(new Dimension(0, searchWarning.getMinimumSize().height));
    row.add(searchWarning, WrapFlowLayout.FILL);
    return row;
  }

  public JPanel getSearchPanel() {
    List<Object> list = Stream.of(Modality.values()).collect(Collectors.toList());
    list.set(0, Messages.getString("DicomQrView.all_mod"));
    groupMod.setModel(list, true, true);
    modButton.setToolTipText(Messages.getString("DicomQrView.select_mod"));

    Period[] listDate = {
      Period.ALL,
      Period.TODAY,
      Period.YESTERDAY,
      Period.BEFORE_YESTERDAY,
      Period.CUR_WEEK,
      Period.CUR_MONTH,
      Period.CUR_YEAR,
      Period.LAST_DAY,
      Period.LAST_2_DAYS,
      Period.LAST_3_DAYS,
      Period.LAST_WEEK,
      Period.LAST_2_WEEKS,
      Period.LAST_MONTH,
      Period.LAST_3_MONTHS,
      Period.LAST_6_MONTHS,
      Period.LAST_YEAR
    };
    ComboBoxModel<Period> dataModel = new DefaultComboBoxModel<>(listDate);
    groupDate.setModel(dataModel);

    JLabel labelFrom = new JLabel(Messages.getString("DicomQrView.from"));
    JLabel labelTo = new JLabel(Messages.getString("DicomQrView.to"));

    // The two fields start at the same place, one under the other in a narrow panel
    Dimension from = labelFrom.getPreferredSize();
    Dimension to = labelTo.getPreferredSize();
    Dimension widest = new Dimension(Math.max(from.width, to.width), from.height);
    labelFrom.setPreferredSize(widest);
    labelTo.setPreferredSize(widest);

    datePanel.add(dateButton);
    addLabeled(datePanel, labelFrom, startDatePicker.getEditor(), false);
    addLabeled(datePanel, labelTo, endDatePicker.getEditor(), false);

    comboTags.setMaximumRowCount(15);
    sized(comboTags, 180, 110, 250);
    sized(tfSearch, 200, 100, 420);
    sized(templateComboBox, 180, 110, 320);

    String buf =
        """
      <html>
        %s<br>
        &nbsp&nbsp&nbsp%s<br>
        &nbsp&nbsp&nbsp%s
      </html>
      """
            .formatted(
                Messages.getString("DicomQrView.tips_wildcard"),
                Messages.getString("DicomQrView.tips_star"),
                Messages.getString("DicomQrView.tips_question"));
    tfSearch.setToolTipText(buf);
    GuiUtils.addClearButton(tfSearch);
    fuzzyButton.setToolTipText(Messages.getString("DicomQrView.fuzzy_tip"));
    fuzzyButton.setFocusable(false);
    fuzzyButton.putClientProperty(
        FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
    // Fuzzy matching sits inside the field, as a toggle of how the value is matched
    tfSearch.putClientProperty(FlatClientProperties.TEXT_FIELD_TRAILING_COMPONENT, fuzzyButton);
    comboTags.addItemListener(_ -> updateFuzzyOption());
    updateFuzzyOption();
    // the value takes the rest of the line beside its tag, or a line of its own when narrow
    textSearchPanel.add(comboTags);
    textSearchPanel.add(tfSearch, WrapFlowLayout.FILL);

    JButton clearBtn = new JButton(Messages.common("clear"));
    clearBtn.setToolTipText(Messages.getString("DicomQrView.clear_search"));
    clearBtn.addActionListener(
        e -> {
          if (templateComboBox.getSelectedIndex() == 0) {
            // the empty template is already selected: no item event would clear the criteria
            clearItems();
          } else {
            templateComboBox.setSelectedIndex(0);
          }
        });

    JButton addButton = new JButton(Messages.common("save"));
    JButton deleteButton = new JButton(Messages.common("delete"));
    deleteButton.setToolTipText(Messages.getString("delete.the.selected.item"));
    deleteButton.addActionListener(
        evt -> {
          int response =
              JOptionPane.showConfirmDialog(
                  deleteButton,
                  org.weasis.dicom.explorer.Messages.format(
                      "AbstractDicomNode.delete_msg", templateComboBox.getSelectedItem()),
                  null,
                  JOptionPane.YES_NO_OPTION,
                  JOptionPane.WARNING_MESSAGE);

          if (response == 0) {
            int index = templateComboBox.getSelectedIndex();
            if (index > 1) {
              templateComboBox.removeItemAt(index);
            }
          }
        });
    addButton.addActionListener(
        evt -> {
          String message = Messages.getString("enter.a.name");
          String title = Messages.getString("search.template");

          String description =
              (String)
                  JOptionPane.showInputDialog(
                      addButton, message, title, JOptionPane.INFORMATION_MESSAGE, null, null, null);

          // description==null means the user canceled the input
          if (StringUtil.hasText(description)) {
            SearchParameters item = buildCurrentSearchParameters(description);
            templateComboBox.addItem(item);
            templateComboBox.setSelectedItem(item);
          }
        });

    templateComboBox.addItemListener(
        e -> {
          if (e.getStateChange() == ItemEvent.SELECTED) {
            applyParametersFromSelected();
          }
        });

    JPanel templatePanel = wrapRow();
    templatePanel.add(templateComboBox, WrapFlowLayout.FILL);
    templatePanel.add(clearBtn, WrapFlowLayout.KEEP_WITH_NEXT);
    templatePanel.add(addButton, WrapFlowLayout.KEEP_WITH_NEXT);
    templatePanel.add(deleteButton);
    return GuiUtils.getVerticalBoxLayoutPanel(buildPatientPanel(), templatePanel);
  }

  /**
   * The modalities and the patient filters: the sex choices and the birth date editor, which
   * accepts a typed date like the study dates.
   */
  private JPanel buildPatientPanel() {
    JTextField birthDateEditor = birthDatePicker.getEditor();
    birthDatePicker.setCloseAfterSelected(true);
    JLabel sexLabel = new JLabel(Bundles.field(Messages.getString("DicomQrView.patient_sex")));
    sexLabel.setLabelFor(comboSex);
    JLabel birthDateLabel =
        new JLabel(Bundles.field(org.weasis.core.Messages.getString("TagCategory.BIRTH_DATE")));
    birthDateLabel.setLabelFor(birthDateEditor);
    String tip = Messages.getString("DicomQrView.patient_filter_tip");
    comboSex.setToolTipText(tip);
    birthDateEditor.setToolTipText(tip);
    JPanel panel = wrapRow();
    panel.add(modButton);
    addLabeled(panel, sexLabel, comboSex, false);
    addLabeled(panel, birthDateLabel, birthDateEditor, false);
    return panel;
  }

  /** The selected sex, or null for "Any" (no Patient's Sex matching key). */
  private TagD.Sex getPatientSex() {
    return comboSex.getSelectedItem() instanceof TagD.Sex sex ? sex : null;
  }

  /**
   * Fuzzy matching only applies to Person Name values (PS3.4 C.2.2.2.1.1). The tooltip gives the
   * full name of the selected attribute, which can be cut in the combo box.
   */
  private void updateFuzzyOption() {
    TagW tag = (TagW) comboTags.getSelectedItem();
    fuzzyButton.setEnabled(tag != null && tag.getType() == TagType.DICOM_PERSON_NAME);
    comboTags.setToolTipText(tag == null ? null : tag.toString());
  }

  private boolean isFuzzyMatching() {
    return fuzzyButton.isEnabled() && fuzzyButton.isSelected();
  }

  /** Shows a short warning next to the search button, with the full messages in the tooltip. */
  private void showSearchWarning(boolean fuzzyRejected, List<HttpWarning> warnings) {
    List<String> lines = new ArrayList<>();
    String text = null;
    if (fuzzyRejected) {
      text = Messages.getString("DicomQrView.fuzzy_literal");
      lines.add(Messages.getString("DicomQrView.fuzzy_unsupported"));
    } else if (!warnings.isEmpty()) {
      text = Messages.getString("DicomQrView.server_warning");
    }
    warnings.forEach(w -> lines.add(w.text()));
    searchWarning.setText(text);
    searchWarning.setToolTipText(
        lines.isEmpty()
            ? null
            : lines.stream()
                .map(DicomQrView::escapeHtml)
                .collect(Collectors.joining("<br>", "<html>", "</html>"))); // NON-NLS
  }

  private static String escapeHtml(String s) {
    return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"); // NON-NLS
  }

  /** Shows why a query failed or stopped, in a line beside the search button. */
  private void showSearchFailure(String message) {
    progressBar.setEnabled(false);
    progressBar.setIndeterminate(false);
    String text =
        StringUtil.hasText(message) ? message : Messages.getString("DicomQrView.query_failed");
    searchWarning.setText(text.lines().findFirst().orElse(text));
    searchWarning.setToolTipText("<html>" + escapeHtml(text).replace("\n", "<br>") + "</html>");
  }

  /** Whether a warning of the origin server reports that fuzzy matching was not performed. */
  private static boolean isFuzzyRejected(List<HttpWarning> warnings) {
    return warnings.stream()
        .anyMatch(w -> w.text().toLowerCase(Locale.ROOT).contains("fuzzy")); // NON-NLS
  }

  private void applyParametersFromSelected() {
    Object selectedItem = templateComboBox.getSelectedItem();
    clearItems();
    if (selectedItem instanceof SearchParameters parameters) {
      for (DicomParam dicomParam : parameters.getParameters()) {
        if (dicomParam.getTag() == Tag.ModalitiesInStudy) {
          List<String> values =
              dicomParam.getValues() == null
                  ? Collections.emptyList()
                  : List.of(dicomParam.getValues());
          if (values.isEmpty()) {
            groupMod.getModelList().forEach(b -> b.setSelected(true));
          } else {
            for (CheckBoxModel box : groupMod.getModelList()) {
              if (box.getObject() instanceof Modality modality) {
                box.setSelected(values.contains(modality.name()));
              } else {
                box.setSelected(false);
              }
            }
          }
        } else if (dicomParam.getTag() == Tag.StudyDate) {
          String[] range = dicomParam.getValues()[0].split("-");
          LocalDate start = null;
          LocalDate end = null;
          if (range.length == 1) {
            if (dicomParam.getValues()[0].startsWith("-")) {
              end = DicomObjectUtil.getDicomDate(range[0]);
            } else {
              start = DicomObjectUtil.getDicomDate(range[0]);
            }
          } else if (range.length == 2) {
            start = DicomObjectUtil.getDicomDate(range[0]);
            end = DicomObjectUtil.getDicomDate(range[1]);
          }

          startDatePicker.setSelectedDate(start);
          endDatePicker.setSelectedDate(end);
        } else if (dicomParam.getTag() == Tag.PatientSex) {
          String[] values = dicomParam.getValues();
          if (values != null && values.length == 1) {
            Stream.of(TagD.Sex.values())
                .filter(s -> s.getValue().equals(values[0]))
                .findFirst()
                .ifPresent(comboSex::setSelectedItem);
          }
        } else if (dicomParam.getTag() == Tag.PatientBirthDate) {
          String[] values = dicomParam.getValues();
          if (values != null && values.length == 1 && StringUtil.hasText(values[0])) {
            birthDatePicker.setSelectedDate(DicomObjectUtil.getDicomDate(values[0]));
          }
        } else {
          comboTags.setSelectedItem(TagD.get(dicomParam.getTag()));
          tfSearch.setText(dicomParam.getValues()[0]);
        }
      }
      Period p = parameters.getPeriod();
      if (p != null) {
        groupDate.getModel().setSelectedItem(p);
      }
    }
  }

  /** A study date picker: a date chosen by hand clears the selected period. */
  private DatePicker buildStudyDatePicker() {
    DatePicker picker = buildDatePicker();
    picker.addDateSelectionListener(dateChangeListener);
    return picker;
  }

  private DatePicker buildDatePicker() {

    DatePicker picker = new DatePicker();
    picker.setStartWeekOnMonday(true);
    JFormattedTextField editor = new JFormattedTextField();
    picker.setEditor(editor);

    JTextField textField = picker.getEditor();
    GuiUtils.setPreferredWidth(textField, 145);
    GuiUtils.addClearButton(textField);
    for (Component child : textField.getComponents()) {
      if (child instanceof JToolBar bar && bar.getComponent(0) instanceof JButton calendar) {
        calendar.setToolTipText(Messages.getString("DicomQrView.calendar"));
      }
    }
    return picker;
  }

  private void clearItems() {
    tfSearch.setText(null);
    groupMod.selectAll();
    startDatePicker.setSelectedDate(null);
    endDatePicker.setSelectedDate(null);
    comboSex.setSelectedIndex(0);
    birthDatePicker.setSelectedDate(null);
    currentPeriod = null;
    pageSpinner.removeChangeListener(queryListener);
    pageSpinner.setValue(1);
    pageSpinner.addChangeListener(queryListener);
  }

  private boolean isEmptyQuery(List<DicomParam> p) {
    if (p == null || p.isEmpty()) {
      return true;
    }

    for (DicomParam param : p) {
      String[] values = param.getValues();
      if (values != null) {
        for (String value : values) {
          if (StringUtil.hasText(value)) {
            return false;
          }
        }
      }
    }
    return true;
  }

  private void dicomQuery() {
    stopCurrentProcess();
    showSearchWarning(false, List.of());
    updateCriteriaTitle();
    boolean fuzzy = isFuzzyMatching();
    SearchParameters searchParams = buildCurrentSearchParameters("custom"); // NON-NLS
    List<DicomParam> p = searchParams.getParameters();

    if ((Integer) limitSpinner.getValue() < 1 && isEmptyQuery(p)) {
      String message = Messages.getString("DicomQrView.msg_empty_query");
      int response =
          JOptionPane.showOptionDialog(
              WinUtil.getValidComponent(WinUtil.getParentWindow(this)),
              message,
              getTitle(),
              JOptionPane.YES_NO_OPTION,
              JOptionPane.WARNING_MESSAGE,
              null,
              null,
              null);
      if (response != 0) {
        return;
      }
    }

    AtomicBoolean running = new AtomicBoolean(true);

    AbstractDicomNode selectedItem = (AbstractDicomNode) comboDestinationNode.getSelectedItem();
    if (selectedItem instanceof final DefaultDicomNode node) {
      CharsetEncoding encoding = (CharsetEncoding) comboCharset.getSelectedItem();
      if (encoding == null) {
        encoding = CharsetEncoding.ISO_IR_192;
      }
      p.add(new DicomParam(Tag.SpecificCharacterSet, encoding.getLabel()));

      DefaultDicomNode callingNode = (DefaultDicomNode) comboCallingNode.getSelectedItem();

      // see http://dicom.nema.org/medical/dicom/current/output/html/part04.html#sect_C.6
      addReturnTags(p, CFind.PatientName);
      addReturnTags(p, CFind.PatientID);
      addReturnTags(p, CFind.PatientSex);
      addReturnTags(p, CFind.PatientBirthDate);
      addReturnTags(p, CFind.IssuerOfPatientID);

      addReturnTags(p, CFind.StudyInstanceUID);
      addReturnTags(p, CFind.StudyDescription);
      addReturnTags(p, CFind.StudyDate);
      addReturnTags(p, CFind.StudyTime);
      addReturnTags(p, CFind.AccessionNumber);
      addReturnTags(p, CFind.ReferringPhysicianName);
      addReturnTags(p, CFind.StudyID);
      addReturnTags(p, new DicomParam(Tag.ModalitiesInStudy));
      addReturnTags(p, new DicomParam(Tag.NumberOfStudyRelatedSeries));
      addReturnTags(p, new DicomParam(Tag.NumberOfStudyRelatedInstances));

      AdvancedParams params = new AdvancedParams();
      ConnectOptions connectOptions = new ConnectOptions();
      connectOptions.setConnectTimeout(3000);
      connectOptions.setAcceptTimeout(5000);
      params.setConnectOptions(connectOptions);
      try {
        node.applyTls(params);
      } catch (java.io.IOException e) {
        showTlsError(e);
        return;
      }
      if (fuzzy) {
        params.setQueryOptions(EnumSet.of(QueryOption.FUZZY));
      }
      Attributes clientKeys = RsQuery.clientSideMatchingKeys(p);

      Runnable runnable =
          () -> {
            GuiExecutor.execute(
                () -> {
                  progressBar.setEnabled(true);
                  progressBar.setIndeterminate(true);
                });
            final DicomState state =
                CFind.process(
                    params,
                    callingNode.getDicomNodeWithOnlyAET(),
                    node.getDicomNode(),
                    (Integer) limitSpinner.getValue(),
                    QueryRetrieveLevel.STUDY,
                    p.toArray(new DicomParam[0]));

            if (running.get()) {
              GuiExecutor.execute(
                  () -> {
                    progressBar.setEnabled(false);
                    progressBar.setIndeterminate(false);
                    displayResult(state, clientKeys);
                    showSearchWarning(
                        state.getRejectedQueryOptions().contains(QueryOption.FUZZY), List.of());
                    if (state.getStatus() != Status.Success) {
                      int limit = (Integer) limitSpinner.getValue();
                      String message =
                          state.getStatus() == Status.Cancel && limit > 0
                              ? Messages.format("query.canceled.limit", limit)
                              : state.getMessage();
                      LOGGER.error("Dicom C-FIND error: {}", message);
                      showSearchFailure(message);
                    }
                  });
            }
          };
      process = new QueryProcess(runnable, "DICOM C-FIND", running); // NON-NLS
      process.start();
    } else if (selectedItem instanceof final DicomWebNode node) {
      AuthMethod auth = AuthenticationPersistence.getAuthMethod(node.getAuthMethodUid());
      if (!OAuth2ServiceFactory.NO_AUTH.equals(auth)) {
        String oldCode = auth.getCode();
        authMethod = auth;
        if (authMethod.getToken() == null) {
          return;
        }
        if (!Objects.equals(oldCode, authMethod.getCode())) {
          AuthenticationPersistence.saveMethod();
        }
      }

      Properties props = new Properties();
      props.setProperty(RsQueryParams.P_DICOMWEB_URL, node.getUrl().toString());
      Integer limit = (Integer) limitSpinner.getValue();
      Integer page = (Integer) pageSpinner.getValue();
      if (limit > 0) {
        props.setProperty(
            RsQueryParams.P_PAGE_EXT,
            String.format("&limit=%d&offset=%d", limit, (page - 1) * limit)); // NON-NLS
      }
      // props.setProperty(RsQueryParams.P_QUERY_EXT, "&includedefaults=false");
      this.retrieveNode = node;
      // Detached model: the query results feed this dialog's own tree, not the DICOM Explorer
      RsQuery rsquery = new RsQuery(new DicomModel(), props, p, authMethod, node.getHeaders());
      rsquery.setFuzzyMatching(fuzzy);
      Runnable runnable =
          () -> {
            try {
              GuiExecutor.execute(
                  () -> {
                    progressBar.setEnabled(true);
                    progressBar.setIndeterminate(true);
                  });
              rsquery.call();
              if (running.get()) {
                GuiExecutor.execute(
                    () -> {
                      progressBar.setEnabled(false);
                      progressBar.setIndeterminate(false);
                      tree.setRetrieveTreeModel(new RetrieveTreeModel(rsquery.getDicomModel()));
                      tree.revalidate();
                      tree.repaint();
                      List<HttpWarning> warnings = rsquery.getWarnings();
                      showSearchWarning(fuzzy && isFuzzyRejected(warnings), warnings);
                    });
              }
            } catch (Exception e) {
              LOGGER.error("QIDO-RS query failed", e);
              if (running.get()) {
                GuiExecutor.execute(() -> showSearchFailure(e.getMessage()));
              }
            }
          };
      process = new QueryProcess(runnable, "QIDO-RS", running); // NON-NLS
      process.start();
    }
  }

  private static void addReturnTags(List<DicomParam> list, DicomParam p) {
    if (list.stream().noneMatch(d -> d.getTag() == p.getTag())) {
      list.add(p);
    }
  }

  private void displayResult(DicomState state, Attributes clientKeys) {
    List<Attributes> items = state.getDicomRSP();
    // Detached model: the C-FIND results feed this dialog's own tree, not the DICOM Explorer
    DicomModel dicomModel = new DicomModel();
    if (items != null) {
      for (int i = 0; i < items.size(); i++) {
        Attributes item = items.get(i);
        if (item == null) {
          continue;
        }
        if (LOGGER.isTraceEnabled()) {
          LOGGER.trace("===========================================");
          LOGGER.trace("CFind Item {}", (i + 1));
          LOGGER.trace("===========================================");
          LOGGER.trace("{}", item.toString(100, 150));
        }

        if (RsQuery.matchesClientSide(item, clientKeys)) {
          RsQuery.populateDicomModel(dicomModel, item);
        }
      }
    }
    tree.setRetrieveTreeModel(new RetrieveTreeModel(dicomModel));
    tree.revalidate();
    tree.repaint();
  }

  protected void initialize(boolean firstTime) {
    if (firstTime) {
      initNodeList();
    }
    int lastTemplate = StringUtil.getInt(getPersistence().getProperty(LAST_SEL_TEMPLATE), 0);
    if (lastTemplate >= templateComboBox.getItemCount()) {
      lastTemplate = 0;
    }
    templateComboBox.setSelectedIndex(lastTemplate);
  }

  private void loadCallingNodes() {
    comboCallingNode.removeAllItems();
    AbstractDicomNode.loadDicomNodes(
        comboCallingNode,
        AbstractDicomNode.Type.DICOM_CALLING,
        AbstractDicomNode.UsageType.RETRIEVE);
  }

  /** Reloads the archives; the caller detaches {@link #destNodeListener} around it. */
  private void loadArchiveNodes() {
    comboDestinationNode.removeAllItems();
    AbstractDicomNode.loadDicomNodes(
        comboDestinationNode, AbstractDicomNode.Type.DICOM, UsageType.RETRIEVE);
    AbstractDicomNode.loadDicomNodes(
        comboDestinationNode, AbstractDicomNode.Type.WEB, UsageType.RETRIEVE, WebType.QIDORS);
  }

  /**
   * Reloads the node lists after they were saved elsewhere, keeping the current selections (by id,
   * as they are persisted). The query results are cleared only when the selected archive is gone.
   */
  private void refreshNodeList() {
    String calling = selectionKey(comboCallingNode);
    String archive = selectionKey(comboDestinationNode);

    loadCallingNodes();
    AbstractDicomNode.selectDicomNode(comboCallingNode.getModel(), calling);

    comboDestinationNode.removeActionListener(destNodeListener);
    loadArchiveNodes();
    AbstractDicomNode.selectDicomNode(comboDestinationNode.getModel(), archive);
    if (!Objects.equals(archive, selectionKey(comboDestinationNode))) {
      applySelectedArchive();
    }
    addArchive.setVisible(comboDestinationNode.getItemCount() == 0);
    comboDestinationNode.addActionListener(destNodeListener);
  }

  private static String selectionKey(JComboBox<AbstractDicomNode> combo) {
    if (combo.getSelectedItem() instanceof AbstractDicomNode node) {
      return StringUtil.hasText(node.getId()) ? node.getId() : node.getDescription();
    }
    return null;
  }

  private void initNodeList() {
    loadCallingNodes();
    AbstractDicomNode.restoreNodeSelection(
        getPersistence(), comboCallingNode.getModel(), LAST_CALLING_NODE);

    comboDestinationNode.removeActionListener(destNodeListener);
    loadArchiveNodes();
    AbstractDicomNode.restoreNodeSelection(
        getPersistence(), comboDestinationNode.getModel(), LAST_SEL_NODE);
    String lastType = getPersistence().getProperty(LAST_RETRIEVE_TYPE);
    if (lastType != null) {
      try {
        comboDicomRetrieveType.setSelectedItem(RetrieveType.valueOf(lastType));
      } catch (Exception e) {
        // Do nothing
      }
    }
    String lastCharset = getPersistence().getProperty(LAST_DICOM_CHARSET);
    if (lastCharset != null) {
      try {
        comboCharset.setSelectedItem(CharsetEncoding.fromCode(lastCharset));
      } catch (Exception e) {
        // Do nothing
      }
    }

    applySelectedArchive();
    comboDestinationNode.addActionListener(destNodeListener);
  }

  private void applySelectedArchive() {
    Object selectedItem = comboDestinationNode.getSelectedItem();
    addArchive.setVisible(comboDestinationNode.getItemCount() == 0);
    boolean dcmOption = selectedItem instanceof DefaultDicomNode;
    lblCalling.setEnabled(dcmOption);
    lblRetrieve.setEnabled(dcmOption);
    comboDicomRetrieveType.setEnabled(dcmOption);
    comboCallingNode.setEnabled(dcmOption);
    lblCharset.setEnabled(dcmOption);
    comboCharset.setEnabled(dcmOption);
    pageSpinner.setEnabled(!dcmOption);
    pageSpinner.removeChangeListener(queryListener);
    pageSpinner.setValue(1);
    pageSpinner.addChangeListener(queryListener);
    stopCurrentProcess();
  }

  public void resetSettingsToDefault() {
    initialize(false);
  }

  private SearchParameters buildCurrentSearchParameters(String title) {
    SearchParameters p = new SearchParameters(title);
    // Get value in text field
    String sTagValue = tfSearch.getText();
    TagW item = (TagW) comboTags.getSelectedItem();
    if (item != null) {
      p.getParameters().add(new DicomParam(item.getId(), sTagValue));
    }

    // Get modalities selection
    String[] list = null;
    if (groupMod.getModelList().stream().anyMatch(c -> !c.isSelected())) {
      list =
          groupMod.getModelList().stream()
              .filter(c -> c.isSelected() && c.getObject() instanceof Modality)
              .map(c -> ((Modality) c.getObject()).name())
              .toArray(String[]::new);
    }
    p.getParameters().add(new DicomParam(Tag.ModalitiesInStudy, list));

    LocalDate sDate = startDatePicker.getSelectedDate();
    LocalDate eDate = endDatePicker.getSelectedDate();
    String range = "";
    if (sDate != null || eDate != null) {
      range = TagD.formatDicomDate(sDate) + "-" + TagD.formatDicomDate(eDate);
    }
    p.getParameters().add(new DicomParam(Tag.StudyDate, range));
    TagD.Sex sex = getPatientSex();
    if (sex != null) {
      p.getParameters().add(new DicomParam(Tag.PatientSex, sex.getValue()));
    }
    LocalDate birthDate = birthDatePicker.getSelectedDate();
    if (birthDate != null) {
      p.getParameters().add(new DicomParam(Tag.PatientBirthDate, TagD.formatDicomDate(birthDate)));
    }
    p.setPeriod(currentPeriod);
    return p;
  }

  public void applyChange() {
    AbstractDicomNode.nodeSelectionPersistence(
        getPersistence(),
        (AbstractDicomNode) comboDestinationNode.getSelectedItem(),
        LAST_SEL_NODE);
    AbstractDicomNode.nodeSelectionPersistence(
        getPersistence(),
        (AbstractDicomNode) comboCallingNode.getSelectedItem(),
        LAST_CALLING_NODE);
    RetrieveType type = (RetrieveType) comboDicomRetrieveType.getSelectedItem();
    WProperties persistence = getPersistence();
    if (type != null) {
      persistence.setProperty(LAST_RETRIEVE_TYPE, type.name());
    }
    CharsetEncoding charset = (CharsetEncoding) comboCharset.getSelectedItem();
    if (charset != null) {
      persistence.setProperty(LAST_DICOM_CHARSET, charset.getCode());
    }

    persistence.setProperty(LAST_RETRIEVE_LIMIT, String.valueOf(limitSpinner.getValue()));

    persistence.setProperty(LAST_SEL_TEMPLATE, String.valueOf(templateComboBox.getSelectedIndex()));

    saveTemplates(templateComboBox);
  }

  /** Saves the templates of the combo box, the two built-in ones left out. */
  public void saveTemplates(JComboBox<? extends SearchParameters> comboBox) {
    List<SearchParameters> templates = new ArrayList<>();
    for (int i = 2; i < comboBox.getItemCount(); i++) {
      templates.add(comboBox.getItemAt(i));
    }
    SearchParameters.saveSearchParameters(templates);
  }

  protected void updateChanges() {}

  protected void stopCurrentProcess() {
    final QueryProcess t = process;
    if (t != null) {
      process = null;
      t.running.set(false);
      t.interrupt();
    }
    GuiExecutor.execute(
        () -> {
          progressBar.setEnabled(false);
          progressBar.setIndeterminate(false);
          tree.setRetrieveTreeModel(new RetrieveTreeModel());
          tree.revalidate();
          tree.repaint();
        });
  }

  @Override
  public void closeAdditionalWindow() {
    AbstractDicomNode.removeNodesChangeListener(nodesChangeListener);
    applyChange();
    executor.shutdown();
  }

  @Override
  public void resetToDefaultValues() {}

  /**
   * Collects the checked studies and series. The checkbox tree propagates the state, so a fully
   * checked study is reported as a study path and a partial one only through its series paths.
   */
  private RetrieveSelection getSelection(TreePath[] paths) {
    RetrieveSelection selection = new RetrieveSelection();
    for (TreePath treePath : paths) {
      if (!(treePath.getLastPathComponent() instanceof DefaultMutableTreeNode node)
          || !(node.getUserObject() instanceof MediaSeriesGroup group)) {
        continue;
      }
      if (treePath.getPathCount() == STUDY_LEVEL) {
        String uid = TagD.getTagValue(group, Tag.StudyInstanceUID, String.class);
        if (StringUtil.hasText(uid)) {
          selection.addStudy(uid);
        }
      } else if (treePath.getPathCount() == SERIES_LEVEL) {
        addSeriesSelection(selection, treePath, group);
      }
    }
    return selection;
  }

  private static void addSeriesSelection(
      RetrieveSelection selection, TreePath seriesPath, MediaSeriesGroup series) {
    String seriesUid = TagD.getTagValue(series, Tag.SeriesInstanceUID, String.class);
    if (!StringUtil.hasText(seriesUid)
        || !(seriesPath.getParentPath().getLastPathComponent()
            instanceof DefaultMutableTreeNode studyNode)
        || !(studyNode.getUserObject() instanceof MediaSeriesGroup study)) {
      return;
    }
    String studyUid = TagD.getTagValue(study, Tag.StudyInstanceUID, String.class);
    if (StringUtil.hasText(studyUid)) {
      selection.addSeries(studyUid, seriesUid);
    }
  }

  /** Queries the series of an expanded study and adds them to the tree. */
  private void loadSeriesInTree(RetrieveTreeModel treeModel, DefaultMutableTreeNode studyNode) {
    MediaSeriesGroup study = (MediaSeriesGroup) studyNode.getUserObject();
    String studyUid = TagD.getTagValue(study, Tag.StudyInstanceUID, String.class);
    Object selectedItem = comboDestinationNode.getSelectedItem();
    if (!StringUtil.hasText(studyUid)) {
      treeModel.removePlaceholder(studyNode);
      return;
    }
    treeModel.setPlaceholderLoading(studyNode, true);
    executor.execute(
        () -> {
          List<Attributes> datasets = querySeries(selectedItem, studyUid);
          GuiExecutor.execute(
              () -> {
                if (tree.getRetrieveTreeModel() != treeModel) {
                  return; // A new query has replaced the result
                }
                if (datasets == null) {
                  // The query failed: leave the placeholder so it can be tried again
                  treeModel.setPlaceholderLoading(studyNode, false);
                } else if (datasets.isEmpty()) {
                  treeModel.removePlaceholder(studyNode);
                } else {
                  treeModel.setSeriesNodes(
                      studyNode, buildQuerySeries(treeModel.getDicomModel(), study, datasets));
                }
              });
        });
  }

  /** Runs the series level query matching the archive type, null when it failed. */
  private List<Attributes> querySeries(Object selectedItem, String studyUid) {
    try {
      if (selectedItem instanceof DefaultDicomNode node) {
        return findSeries(node, studyUid);
      }
      if (selectedItem instanceof DicomWebNode node) {
        String url = RsQueryResult.seriesQueryUrl(node.getUrl().toString(), studyUid, null);
        LOGGER.debug(RsQueryResult.QIDO_REQUEST, url);
        return RsQueryResult.parseJSON(
            url, authMethod, RsQueryResult.jsonQueryParameters(node.getHeaders()));
      }
    } catch (Exception e) {
      LOGGER.error("Query the series of study {}", studyUid, e);
    }
    return null;
  }

  /** The trust store of a node cannot be read: said before any association is tried. */
  private void showTlsError(java.io.IOException e) {
    LOGGER.warn("TLS configuration of the node", e);
    WinUtil.showError(
        WinUtil.getValidComponent(WinUtil.getParentWindow(this)),
        getTitle(),
        Messages.getString("DicomQrView.tls_failed"),
        e);
  }

  private List<Attributes> findSeries(DefaultDicomNode node, String studyUid) {
    DefaultDicomNode callingNode = (DefaultDicomNode) comboCallingNode.getSelectedItem();
    if (callingNode == null) {
      return null;
    }
    AdvancedParams params = new AdvancedParams();
    ConnectOptions connectOptions = new ConnectOptions();
    connectOptions.setConnectTimeout(3000);
    connectOptions.setAcceptTimeout(5000);
    params.setConnectOptions(connectOptions);
    try {
      node.applyTls(params);
    } catch (java.io.IOException e) {
      showTlsError(e);
      return null;
    }

    DicomParam[] keys = {
      new DicomParam(Tag.StudyInstanceUID, studyUid),
      CFind.SeriesInstanceUID,
      CFind.Modality,
      CFind.SeriesNumber,
      CFind.SeriesDescription,
      new DicomParam(Tag.NumberOfSeriesRelatedInstances)
    };
    DicomState state =
        CFind.process(
            params,
            callingNode.getDicomNodeWithOnlyAET(),
            node.getDicomNode(),
            0,
            QueryRetrieveLevel.SERIES,
            keys);
    if (state.getStatus() != Status.Success && state.getDicomRSP() == null) {
      LOGGER.error("Dicom C-FIND series error: {}", state.getMessage());
    }
    return state.getDicomRSP();
  }

  /** Adds the queried series to the result model and returns them in query order. */
  private static List<Series<?>> buildQuerySeries(
      DicomModel queryModel, MediaSeriesGroup study, List<Attributes> datasets) {
    List<Series<?>> list = new ArrayList<>(datasets.size());
    for (Attributes dataset : datasets) {
      String seriesUid = dataset.getString(Tag.SeriesInstanceUID);
      if (!StringUtil.hasText(seriesUid)) {
        continue;
      }
      if (queryModel.getHierarchyNode(study, seriesUid) instanceof Series<?> existing) {
        list.add(existing);
        continue;
      }
      DicomSeries series = new DicomSeries(seriesUid);
      series.setTag(TagD.get(Tag.SeriesInstanceUID), seriesUid);
      for (TagW tag :
          TagD.getTagFromIDs(
              Tag.Modality,
              Tag.SeriesNumber,
              Tag.SeriesDescription,
              Tag.NumberOfSeriesRelatedInstances)) {
        tag.readValue(dataset, series);
      }
      queryModel.addHierarchyNode(study, series);
      list.add(series);
    }
    return list;
  }

  @Override
  public void importDICOM(DicomModel explorerDcmModel, JProgressBar info) {
    RetrieveSelection selection = getSelection(tree.getCheckboxTree().getCheckingPaths());
    if (!selection.isEmpty()) {
      Object selectedItem = getComboDestinationNode().getSelectedItem();
      if (selectedItem instanceof DicomWebNode webNode && webNode.getWebType() == WebType.QIDORS) {
        List<AbstractDicomNode> webNodes =
            AbstractDicomNode.loadDicomNodes(
                AbstractDicomNode.Type.WEB, AbstractDicomNode.UsageType.RETRIEVE, WebType.WADORS);
        String host = RetrieveTask.getHostname(((DicomWebNode) selectedItem).getUrl().getHost());
        String m1 = Messages.getString("DicomQrView.no.url.matches.with.the.qido");
        DicomWebNode wnode = RetrieveTask.getWadoUrl(this, host, webNodes, m1);
        if (wnode != null) {
          this.retrieveNode = wnode;
        }
      }
      executor.execute(new RetrieveTask(selection, explorerDcmModel, this));
    }
  }

  public JComboBox<AbstractDicomNode> getComboDestinationNode() {
    return comboDestinationNode;
  }

  public JComboBox<RetrieveType> getComboDicomRetrieveType() {
    return comboDicomRetrieveType;
  }

  public JComboBox<AbstractDicomNode> getComboCallingNode() {
    return comboCallingNode;
  }

  private static PluginOpeningStrategy newListenerStrategy() {
    PluginOpeningStrategy strategy = new PluginOpeningStrategy(DownloadManager.getOpeningViewer());
    strategy.setFullImportSession(false);
    return strategy;
  }

  /** Each C-MOVE brings its own strategy: the limit on the opened patients counts per retrieve. */
  void setListenerStrategy(PluginOpeningStrategy strategy) {
    this.listenerStrategy = Objects.requireNonNull(strategy);
  }

  public DicomListener getDicomListener() {
    return dicomListener;
  }

  public DicomModel getDicomModel() {
    return tree.getRetrieveTreeModel().getDicomModel();
  }

  public DicomWebNode getRetrieveNode() {
    return retrieveNode;
  }

  public AuthMethod getAuthMethod() {
    return authMethod;
  }

  static class QueryProcess extends Thread {
    AtomicBoolean running;

    public QueryProcess(Runnable runnable, String name, AtomicBoolean running) {
      super(runnable, name);
      this.running = running;
    }
  }
}
