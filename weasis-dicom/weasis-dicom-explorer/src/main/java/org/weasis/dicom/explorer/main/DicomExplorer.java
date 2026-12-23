/*
 * Copyright (c) 2025 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.main;

import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.icons.FlatSearchIcon;
import com.formdev.flatlaf.ui.FlatUIUtils;
import com.formdev.flatlaf.util.UIScale;
import java.awt.*;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.ItemEvent;
import java.awt.event.ItemListener;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.io.File;
import java.nio.file.Path;
import java.util.*;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import javax.swing.*;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;
import net.miginfocom.swing.MigLayout;
import org.dcm4che3.data.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.explorer.DataExplorerView;
import org.weasis.core.api.explorer.ObservableEvent;
import org.weasis.core.api.gui.Insertable;
import org.weasis.core.api.gui.util.ActionW;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.*;
import org.weasis.core.api.media.data.IdentityMask;
import org.weasis.core.api.util.Bundles;
import org.weasis.core.api.util.FontItem;
import org.weasis.core.api.util.ResourceUtil;
import org.weasis.core.ui.docking.PluginTool;
import org.weasis.core.ui.docking.SidePanel;
import org.weasis.core.ui.editor.SeriesViewerEvent;
import org.weasis.core.ui.editor.SeriesViewerListener;
import org.weasis.core.ui.editor.image.ImageViewerPlugin;
import org.weasis.core.ui.editor.image.SequenceHandler;
import org.weasis.core.ui.editor.image.ViewCanvas;
import org.weasis.core.ui.editor.image.ViewportPane;
import org.weasis.core.ui.util.ArrayListComboBoxModel;
import org.weasis.core.ui.util.DefaultAction;
import org.weasis.core.ui.util.SearchableComboBox;
import org.weasis.core.ui.util.TitleMenuItem;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.codec.*;
import org.weasis.dicom.codec.ObjectKind;
import org.weasis.dicom.explorer.*;
import org.weasis.dicom.explorer.Messages;
import org.weasis.dicom.explorer.TransferKind;
import org.weasis.dicom.explorer.TransferTool;
import org.weasis.dicom.explorer.exp.DiscExportTool;
import org.weasis.dicom.explorer.exp.ExplorerTask;
import org.weasis.dicom.explorer.exp.ExportHostTool;
import org.weasis.dicom.explorer.exp.ExportTool;
import org.weasis.dicom.explorer.exp.SendTool;
import org.weasis.dicom.explorer.imp.DicomDirImport;
import org.weasis.dicom.explorer.imp.ImportTool;
import org.weasis.dicom.explorer.imp.RetrieveTool;
import org.weasis.dicom.explorer.items.ExplorerItem;
import org.weasis.dicom.explorer.items.FacetCounts;
import org.weasis.dicom.explorer.items.ObjectItem;
import org.weasis.dicom.explorer.items.StudyContents;
import org.weasis.dicom.explorer.pr.DicomExportPR;
import org.weasis.dicom.explorer.pref.download.DicomExplorerPrefView;

public class DicomExplorer extends PluginTool
    implements DataExplorerView, SeriesViewerListener, PropertyChangeListener {

  private static final Logger LOGGER = LoggerFactory.getLogger(DicomExplorer.class);

  /** The tool id of the DICOM explorer, which its companions name as their family. */
  public static final String TOOL_ID = "dicom-explorer"; // NON-NLS

  public static final String NAME =
      org.weasis.dicom.explorer.Messages.getString("DicomExplorer.title");
  public static final String BUTTON_NAME =
      org.weasis.dicom.explorer.Messages.getString("DicomExplorer.btn_title");
  public static final String DESCRIPTION =
      org.weasis.dicom.explorer.Messages.getString("DicomExplorer.desc");
  public static final String ALL_PATIENTS =
      org.weasis.dicom.explorer.Messages.getString("DicomExplorer.sel_all_pat");
  public static final String ALL_STUDIES =
      org.weasis.dicom.explorer.Messages.getString("DicomExplorer.sel_all_st");

  // Position enumeration for navigation
  public enum ListPosition {
    FIRST,
    PREVIOUS,
    NEXT,
    LAST
  }

  private final DicomModel model;

  /** The import, retrieve, export and send tools of the bottom slot, in stripe order. */
  private final List<TransferTool> transferTools;

  /** The study content panel of the bottom slot. */
  private final StudyContentTool contentTool;

  /** Told which item the panes focus: an object row of the list, a series of the thumbnails. */
  private final List<Consumer<ExplorerItem>> itemFocusListeners = new CopyOnWriteArrayList<>();

  private final DicomPaneManager paneManager;
  private final SplitSeriesManager splitSeriesManager;
  private final DicomTaskManager taskManager;

  private final PatientPane selectedPatient;
  private final Runnable maskListener = () -> GuiExecutor.execute(this::onMaskingChanged);
  private final JScrollPane thumbnailView;
  private final LoadingPanel loadingPanel;
  private final RemoteChangeNotice remoteNotice;
  private final SeriesSelectionModel selectionList;
  private final JButton koOpen;
  // Display mode of the selected patient: thumbnails (the panes) or the compact list
  private static final int LIST_MIN_WIDTH = 340;
  private ExplorerMode defaultMode = readModePreference();
  private ExplorerMode mode = defaultMode;
  private final Map<MediaSeriesGroup, ExplorerMode> manualModes = new HashMap<>();
  private final javax.swing.Timer modeCheck = new javax.swing.Timer(300, _ -> applyAutomaticMode());
  private final Map<ExplorerMode, ExplorerBody> bodies = new EnumMap<>(ExplorerMode.class);
  private StudyStripPane stripPane;
  private final JButton displayModeButton = new JButton();
  private final javax.swing.Timer listRefresh = new javax.swing.Timer(150, _ -> refreshList());
  // The "n of N series downloaded" headers of the study panes, once a burst of transfer events
  // settles
  private final javax.swing.Timer downloadRefresh =
      new javax.swing.Timer(200, _ -> refreshDownloadHeaders());
  // Reverse highlighting: the series the focused object references, the objects referencing the
  // selected series (Series Instance UIDs and SOP Instance UIDs)
  private volatile Set<String> relatedSeries = Set.of(); // NOSONAR immutable, replaced whole
  private volatile Set<String> relatedObjects = Set.of(); // NOSONAR immutable, replaced whole
  private JPanel panelMain;

  private final ArrayListComboBoxModel<Object> modelPatient;
  private final SearchableComboBox<Object> patientCombobox;

  private final ItemListener patientItemListener;

  // Series filter, memorized per patient for the whole session; the active mode selects the
  // dimension
  private final Map<MediaSeriesGroup, SeriesFilter> filtersByPatient = new HashMap<>();
  private SeriesFilter seriesFilter = new SeriesFilter();
  private final SearchableComboBox<Object> seriesFilterField = new SearchableComboBox<>();
  private final JButton modeButton = new JButton();
  private final JPopupMenu modePopup = new JPopupMenu();
  private final Map<SeriesFilter.Mode, JRadioButtonMenuItem> modeItems =
      new EnumMap<>(SeriesFilter.Mode.class);
  private final FacetChipBar chipBar = new FacetChipBar(this);
  private final JButton facetButton = new JButton();
  private final javax.swing.Timer filterDebounce = new javax.swing.Timer(250, _ -> runFilter());
  private final Set<String> availableModalities = new TreeSet<>();
  private JPanel filterBar;
  private JTextField seriesFilterEditor;
  private boolean adjustingFilterUi;

  private final PatientSelectionManager patientSelectionManager;

  private final boolean verticalLayout = true;

  // ========== Constructors ==========

  public DicomExplorer() {
    this(null);
  }

  public DicomExplorer(DicomModel model) {
    super(TOOL_ID, NAME, Insertable.Type.EXPLORER, 10);
    setIcon(ResourceUtil.getIcon(ResourceUtil.OtherIcon.PATIENT));

    // Initialize core model and managers
    this.model = model != null ? model : DicomModel.getApplicationModel();
    this.paneManager = new DicomPaneManager(this);
    this.splitSeriesManager = new SplitSeriesManager(this);
    this.taskManager = new DicomTaskManager(this);

    // Initialize UI components
    this.selectedPatient = new PatientPane(this);
    this.thumbnailView = new JScrollPane();
    this.loadingPanel = new LoadingPanel();
    this.remoteNotice = new RemoteChangeNotice();
    this.selectionList = new SeriesSelectionModel(this);
    this.selectionList.addSelectionChangeListener(_ -> relateToSelection());

    // Initialize combo box models
    this.modelPatient = new ArrayListComboBoxModel<>(DicomSorter.PATIENT_COMPARATOR);
    this.patientCombobox = new SearchableComboBox<>(modelPatient);

    // Initialize KO button
    this.koOpen =
        new JButton(
            Messages.getString("DicomExplorer.open_ko"),
            ResourceUtil.getIcon(ResourceUtil.OtherIcon.KEY_IMAGE));

    // Create event listeners
    this.patientItemListener = createPatientItemListener();

    // Initialize patient selection manager
    this.patientSelectionManager = new PatientSelectionManager(this);
    this.patientSelectionManager.addPatientSelectionListener(selectedPatient);
    IdentityMask.addChangeListener(maskListener);

    setupInitialSize();

    // Setup UI
    setupComboBoxes();
    setupFilterBar();
    setupThumbnailView();
    this.model.addPropertyChangeListener(this);
    this.transferTools =
        List.of(
            new ImportTool(this.model),
            new RetrieveTool(this.model),
            new ExportTool(this.model),
            new DiscExportTool(this.model),
            new SendTool(this.model));
    this.contentTool = new StudyContentTool(this);
    // the transfer tools and the study content serve this explorer: the stripe shows them with it
    transferTools.forEach(tool -> tool.setFamily(TOOL_ID));
    contentTool.setFamily(TOOL_ID);
  }

  @Override
  public String getDescription() {
    return DESCRIPTION;
  }

  @Override
  public String getUIName() {
    return NAME;
  }

  @Override
  public String toString() {
    return NAME;
  }

  @Override
  protected void updateLayoutForSide(SidePanel.Side side) {
    selectedPatient.refreshLayout();
  }

  /** Performs a simple layout refresh without recreating components. */
  private void rebuildLayout() {
    removeAll();
    buildLayout();
    selectedPatient.refreshLayout();
  }

  /** Applies the appropriate layout based on current settings. */
  private void buildLayout() {
    if (verticalLayout) {
      setLayout(new MigLayout("fillx, ins 0", "[grow,fill]", "[]rel[grow,fill]unrel[]"));
      add(getMainPanel(), "");
      add(thumbnailView, "newline, top");
      add(loadingPanel, "newline,");
      add(remoteNotice, "newline, hidemode 3"); // NON-NLS
    } else {
      setLayout(new MigLayout("fillx, ins 0", "[trailing]rel[grow,fill]"));
      add(GuiUtils.getVerticalBoxLayoutPanel(getMainPanel(), loadingPanel, remoteNotice));
      add(thumbnailView);
    }
  }

  /** Gets the patient selection manager. */
  public PatientSelectionManager getPatientSelectionManager() {
    return patientSelectionManager;
  }

  /** Updates patient combo box to match the current selection. */
  private void updatePatientComboBoxSelection(MediaSeriesGroup patient) {
    if (patient == null
        || modelPatient.getSelectedItem() == patient
        || modelPatient.getIndexOf(patient) < 0) {
      return;
    }
    patientCombobox.removeItemListener(patientItemListener);
    try {
      patientCombobox.setSelectedItem(patient);
      showSelectedPatientFromStart();
    } finally {
      patientCombobox.addItemListener(patientItemListener);
    }
  }

  /**
   * Re-displays the current patient in the combo, e.g. after the user cleared the search field but
   * the patient's thumbnails are still shown and one gets selected or opened.
   */
  public void ensurePatientComboSelection() {
    updatePatientComboBoxSelection(getSelectedPatient());
  }

  public boolean isVerticalLayout() {
    return verticalLayout;
  }

  protected JPanel getMainPanel() {
    if (panelMain == null) {
      MigLayout layout =
          new MigLayout("fillx, ins 5 0 5 0", "[trailing]rel[grow,fill]", "[]10lp[]"); // NON-NLS
      panelMain = new JPanel(layout);

      // Small preferred width so the combos grow to fill the panel but never drive its width
      JPanel patientBar =
          new JPanel(new MigLayout("ins 1, fillx", "[grow,fill]2lp[]", "")); // NON-NLS
      patientBar.add(patientCombobox, "growx, width 30lp:30lp:250lp"); // NON-NLS
      setupModeButton();
      patientBar.add(displayModeButton, "aligny center"); // NON-NLS
      panelMain.add(patientBar, "newline, spanx, growx"); // NON-NLS

      filterBar = new JPanel(new MigLayout("ins 1, fillx", "[grow,fill]2lp[]", "")); // NON-NLS
      filterBar.add(seriesFilterField, "growx, width 30lp:30lp:250lp"); // NON-NLS
      filterBar.add(facetButton, "aligny center"); // NON-NLS
      panelMain.add(filterBar, "newline, spanx, growx"); // NON-NLS
      panelMain.add(chipBar, "newline, spanx, growx, hidemode 3"); // NON-NLS
      stripPane = new StudyStripPane(this);
      stripPane.setVisible(false);
      panelMain.add(stripPane, "newline, spanx, growx, hidemode 3"); // NON-NLS
      updateFilterIndicator();

      koOpen.setToolTipText(koOpen.getText());
      panelMain.add(
          koOpen, "newline, spanx, alignx leading, width 30lp:pref:pref, hidemode 2"); // NON-NLS
      koOpen.addActionListener(
          e -> {
            final MediaSeriesGroup patient = getSelectedPatient();
            if (patient != null && e.getSource() instanceof JButton button) {
              List<KOSpecialElement> list =
                  HiddenSeriesManager.getHiddenElementsFromPatient(KOSpecialElement.class, patient);
              if (!list.isEmpty()) {
                if (list.size() == 1) {
                  model.openRelatedSeries(list.getFirst(), patient);
                } else {
                  list.sort(DicomSpecialElement.ORDER_BY_DATE);
                  JPopupMenu popupMenu = new JPopupMenu();
                  popupMenu.add(new TitleMenuItem(ActionW.KO_SELECTION.getTitle()));
                  popupMenu.addSeparator();

                  ButtonGroup group = new ButtonGroup();
                  for (final KOSpecialElement koSpecialElement : list) {
                    final JMenuItem item = new JMenuItem(koSpecialElement.getShortLabel());
                    item.addActionListener(_ -> model.openRelatedSeries(koSpecialElement, patient));
                    popupMenu.add(item);
                    group.add(item);
                  }
                  popupMenu.show(button, 0, button.getHeight());
                }
              }
            }
          });
      koOpen.setVisible(false);
    }
    return panelMain;
  }

  // ========== Display mode ==========

  /** How the selected patient is drawn: thumbnails or the compact list. */
  public ExplorerMode getMode() {
    return mode;
  }

  /** True when the shown mode was chosen by the user for this patient, not by the rules. */
  public boolean isModeChosenByUser() {
    MediaSeriesGroup patient = getSelectedPatient();
    return patient != null && manualModes.containsKey(patient);
  }

  /**
   * Switches the display mode as the user asks: it becomes the stored default and wins over the
   * automatic rules for the selected patient until {@link #resetModeToAutomatic()}.
   */
  public void setMode(ExplorerMode newMode) {
    Objects.requireNonNull(newMode);
    MediaSeriesGroup patient = getSelectedPatient();
    if (patient != null) {
      manualModes.put(patient, newMode);
    }
    defaultMode = newMode;
    GuiUtils.getUICore()
        .getSystemPreferences()
        .setProperty(DicomExplorerPrefView.EXPLORER_MODE, newMode.getId());
    showMode(newMode);
  }

  /** Forgets the user's choice for the selected patient and lets the rules choose again. */
  public void resetModeToAutomatic() {
    MediaSeriesGroup patient = getSelectedPatient();
    if (patient != null) {
      manualModes.remove(patient);
    }
    applyAutomaticMode();
  }

  /**
   * The rules of the spec, when the user chose nothing for this patient: a narrow panel or a
   * thumbnail column longer than three panel heights (series count as the fallback before the panes
   * are laid out) call for the list; otherwise the stored default.
   */
  private void applyAutomaticMode() {
    if (isModeChosenByUser()) {
      return;
    }
    ExplorerMode wanted = computeAutomaticMode();
    if (wanted != mode || thumbnailView.getViewport().getView() == null) {
      showMode(wanted);
    }
  }

  ExplorerMode computeAutomaticMode() {
    MediaSeriesGroup patient = getSelectedPatient();
    if (patient == null
        || defaultMode == ExplorerMode.CARDS
        || defaultMode == ExplorerMode.STUDIES
        || defaultMode == ExplorerMode.PREVIEW
        || defaultMode == ExplorerMode.COMPARE) {
      // The card modes follow the width themselves
      return defaultMode;
    }
    int viewportWidth = stableViewportWidth();
    int narrow =
        GuiUtils.getScaleLength(intPreference(DicomExplorerPrefView.LIST_WIDTH_THRESHOLD, 220));
    if (viewportWidth > 0 && viewportWidth < narrow) {
      return ExplorerMode.LIST;
    }
    int seriesCount = 0;
    for (StudyPane studyPane : paneManager.getStudyList(patient)) {
      seriesCount += paneManager.getSeriesList(studyPane.getDicomStudy()).size();
    }
    int viewportHeight = thumbnailView.getViewport().getHeight();
    int column = measuredSingleColumnWidth();
    if (viewportWidth > 0 && viewportHeight > 0 && column > 0) {
      int perRow = Math.max(1, viewportWidth / column);
      int rowHeight =
          GuiUtils.getScaleLength(SeriesThumbnail.getThumbnailSizeFromPreferences())
              + GuiUtils.getScaleLength(40); // label lines under the thumbnail
      long height = (long) Math.ceil(seriesCount / (double) perRow) * rowHeight;
      // Hysteresis: leaving the list takes a column clearly shorter than the one that entered it,
      // so a size change near the limit does not flip the mode back and forth
      double limit = mode == ExplorerMode.LIST ? 2.5 : 3.0;
      return height > limit * viewportHeight ? ExplorerMode.LIST : defaultMode;
    }
    return seriesCount > intPreference(DicomExplorerPrefView.LIST_SERIES_THRESHOLD, 30)
        ? ExplorerMode.LIST
        : defaultMode;
  }

  /**
   * Width of the viewport with the vertical scrollbar always counted as shown. The thumbnail column
   * shows the scrollbar and the shorter list often does not, so the raw viewport width differs
   * between the two modes: deciding on it made the mode flip at each switch (a side widened by the
   * window fullscreen fitting two columns without the scrollbar and one with it).
   */
  private int stableViewportWidth() {
    int viewportWidth = thumbnailView.getViewport().getWidth();
    if (viewportWidth <= 0) {
      return viewportWidth;
    }
    JScrollBar bar = thumbnailView.getVerticalScrollBar();
    if (!bar.isVisible()) {
      viewportWidth -= bar.getPreferredSize().width;
    }
    return Math.max(1, viewportWidth);
  }

  private static int intPreference(String key, int fallback) {
    return GuiUtils.getUICore().getSystemPreferences().getIntProperty(key, fallback);
  }

  /** Shows a mode without touching the user's choice or the stored default. */
  private void showMode(ExplorerMode newMode) {
    boolean same = newMode == mode && thumbnailView.getViewport().getView() != null;
    mode = newMode;
    if (same) {
      return;
    }
    thumbnailView.setViewportView(viewOf(newMode));
    if (newMode == ExplorerMode.THUMBNAILS) {
      adjustDockableWidth();
    }
    displayModeButton.setToolTipText(
        Bundles.labeled(Messages.getString("DicomExplorer.mode"), newMode.getTitle()));
    refreshList();
    thumbnailView.revalidate();
    thumbnailView.repaint();
  }

  /** Row density of the compact list. */
  public ListDensity getListDensity() {
    ListDensity stored =
        ListDensity.fromId(
            GuiUtils.getUICore()
                .getSystemPreferences()
                .getProperty(DicomExplorerPrefView.LIST_DENSITY, ListDensity.MEDIUM.getId()));
    return stored == null ? ListDensity.MEDIUM : stored;
  }

  public void setListDensity(ListDensity density) {
    Objects.requireNonNull(density);
    GuiUtils.getUICore()
        .getSystemPreferences()
        .setProperty(DicomExplorerPrefView.LIST_DENSITY, density.getId());
    bodies.values().forEach(b -> b.applyDensity(density));
  }

  /** Whether the compact list shows the non-image objects as rows. */
  public boolean isObjectsShown() {
    return GuiUtils.getUICore()
        .getSystemPreferences()
        .getBooleanProperty(DicomExplorerPrefView.EXPLORER_OBJECTS, true);
  }

  public void setObjectsShown(boolean shown) {
    GuiUtils.getUICore()
        .getSystemPreferences()
        .putBooleanProperty(DicomExplorerPrefView.EXPLORER_OBJECTS, shown);
    refreshList();
  }

  /** The body of a mode built from the explorer model, created on first use. */
  private ExplorerBody body(ExplorerMode m) {
    return bodies.computeIfAbsent(
        m,
        k ->
            switch (k) {
              case LIST -> new SeriesListPane(this);
              case CARDS -> new SeriesCardsPane(this);
              case STUDIES -> new StudyCardsPane(this);
              case PREVIEW -> new PreviewPane(this);
              case COMPARE -> new ComparisonPane(this);
              case THUMBNAILS -> throw new IllegalArgumentException("thumbnails have no body");
            });
  }

  /** What the scroll pane shows for a mode: the thumbnail panes or the body of the mode. */
  private JComponent viewOf(ExplorerMode m) {
    return m == ExplorerMode.THUMBNAILS ? selectedPatient : body(m).component();
  }

  /** Rebuilds the compact list now, when it is the shown mode. */
  private void refreshList() {
    ExplorerBody body = bodies.get(mode);
    if (body != null) {
      body.refresh();
    }
    refreshStrip();
  }

  /** Rebuilds the timeline strip, or hides it when it is switched off. */
  private void refreshStrip() {
    if (stripPane == null) {
      return;
    }
    if (isStripShown()) {
      stripPane.refresh();
    } else {
      stripPane.setVisible(false);
    }
  }

  /** Whether the timeline strip of the studies is shown above the body. */
  public boolean isStripShown() {
    return GuiUtils.getUICore()
        .getSystemPreferences()
        .getBooleanProperty(DicomExplorerPrefView.EXPLORER_STRIP, true);
  }

  public void setStripShown(boolean shown) {
    GuiUtils.getUICore()
        .getSystemPreferences()
        .putBooleanProperty(DicomExplorerPrefView.EXPLORER_STRIP, shown);
    if (!shown) {
      seriesFilter.setStudies(List.of());
      refreshFilter();
    } else {
      refreshStrip();
    }
  }

  /** Rebuilds the compact list once the burst of model events settles. */
  private void scheduleListRefresh() {
    if (mode != ExplorerMode.THUMBNAILS) {
      listRefresh.restart();
    }
    modeCheck.restart();
    downloadRefresh.restart();
  }

  /** Updates the header (object chips, download line) of every study pane of the patient. */
  private void refreshDownloadHeaders() {
    MediaSeriesGroup patient = getSelectedPatient();
    if (patient == null) {
      return;
    }
    boolean listed = isRejectionListed();
    for (StudyPane studyPane : paneManager.getStudyList(patient)) {
      studyPane.refreshHeader(model, listed);
    }
  }

  /** What the explorer shows of the rejected instances (site setting, {@code count} by default). */
  public RejectedVisibility rejectedVisibility() {
    return RejectedVisibility.fromId(
        GuiUtils.getUICore()
            .getSystemPreferences()
            .getProperty(
                DicomExplorerPrefView.REJECTED_VISIBILITY, RejectedVisibility.COUNT.getId()));
  }

  /** Whether the rejection notes are listed as objects of their study. */
  public boolean isRejectionListed() {
    return rejectedVisibility() == RejectedVisibility.LIST;
  }

  /** Keeps only the series referenced by this kind of object (a click on a study header chip). */
  public void filterObjectKind(ObjectKind kind) {
    if (kind != null) {
      getSeriesFilter().setObjectKinds(List.of(kind));
      refreshFilter();
    }
  }

  // ========== Reverse highlighting ==========

  /**
   * The series the focused object references: framed in the thumbnails, tinted in the list. Set by
   * {@link #focusItem} for an object, cleared by the next series selection.
   */
  public boolean isRelatedSeries(String seriesInstanceUID) {
    return seriesInstanceUID != null && relatedSeries.contains(seriesInstanceUID);
  }

  /** The objects referencing a selected series: tinted in the list. */
  public boolean isRelatedObject(String sopInstanceUID) {
    return sopInstanceUID != null && relatedObjects.contains(sopInstanceUID);
  }

  private void relateToSelection() {
    Set<String> objects = new HashSet<>();
    Map<MediaSeriesGroup, StudyContents> contents = new HashMap<>();
    for (DicomSeries series : new ArrayList<>(selectionList)) {
      String uid = TagD.getTagValue(series, Tag.SeriesInstanceUID, String.class);
      MediaSeriesGroup study = model.getParent(series, DicomModel.study);
      if (uid == null || study == null) {
        continue;
      }
      StudyContents studyContents =
          contents.computeIfAbsent(study, s -> StudyContents.of(model, s));
      for (ObjectItem object : studyContents.objectsReferencing(uid)) {
        String sop = object.descriptor().sopInstanceUID();
        if (sop != null) {
          objects.add(sop);
        }
      }
    }
    relatedSeries = Set.of();
    relatedObjects = Set.copyOf(objects);
    applyRelated();
  }

  private void applyRelated() {
    if (paneManager != null) {
      MediaSeriesGroup patient = getSelectedPatient();
      if (patient != null) {
        for (StudyPane studyPane : paneManager.getStudyList(patient)) {
          for (SeriesPane seriesPane : studyPane.getSeriesPaneList()) {
            String uid =
                TagD.getTagValue(seriesPane.getDicomSeries(), Tag.SeriesInstanceUID, String.class);
            seriesPane.setRelated(isRelatedSeries(uid));
          }
        }
      }
    }
    bodies.values().forEach(b -> b.component().repaint());
  }

  private static ExplorerMode readModePreference() {
    String value =
        GuiUtils.getUICore()
            .getSystemPreferences()
            .getProperty(DicomExplorerPrefView.EXPLORER_MODE, ExplorerMode.THUMBNAILS.getId());
    ExplorerMode stored = ExplorerMode.fromId(value);
    return stored == null ? ExplorerMode.THUMBNAILS : stored;
  }

  private void setupModeButton() {
    listRefresh.setRepeats(false);
    modeCheck.setRepeats(false);
    downloadRefresh.setRepeats(false);
    displayModeButton.setIcon(ResourceUtil.getIcon(ResourceUtil.ActionIcon.LAYOUT));
    displayModeButton.setFocusable(false);
    displayModeButton.putClientProperty(
        FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
    displayModeButton.setToolTipText(
        Bundles.labeled(Messages.getString("DicomExplorer.mode"), mode.getTitle()));
    JPopupMenu popup = new JPopupMenu();
    ButtonGroup group = new ButtonGroup();
    for (ExplorerMode m : ExplorerMode.values()) {
      JRadioButtonMenuItem item = new JRadioButtonMenuItem(m.getTitle());
      item.setSelected(m == mode);
      item.addActionListener(_ -> setMode(m));
      group.add(item);
      popup.add(item);
    }
    JRadioButtonMenuItem automatic =
        new JRadioButtonMenuItem(Messages.getString("DicomExplorer.mode_auto"));
    automatic.addActionListener(_ -> resetModeToAutomatic());
    group.add(automatic);
    popup.add(automatic);
    popup.addSeparator();
    JCheckBoxMenuItem objects =
        new JCheckBoxMenuItem(Messages.getString("DicomExplorer.show_objects"));
    objects.addActionListener(_ -> setObjectsShown(objects.isSelected()));
    popup.add(objects);
    JCheckBoxMenuItem strip = new JCheckBoxMenuItem(Messages.getString("DicomExplorer.show_strip"));
    strip.addActionListener(_ -> setStripShown(strip.isSelected()));
    popup.add(strip);
    JMenu densityMenu = new JMenu(Messages.getString("DicomExplorer.density"));
    ButtonGroup densityGroup = new ButtonGroup();
    Map<ListDensity, JRadioButtonMenuItem> densityItems = new EnumMap<>(ListDensity.class);
    for (ListDensity d : ListDensity.values()) {
      JRadioButtonMenuItem item = new JRadioButtonMenuItem(d.getTitle());
      item.addActionListener(_ -> setListDensity(d));
      densityGroup.add(item);
      densityMenu.add(item);
      densityItems.put(d, item);
    }
    popup.add(densityMenu);
    popup.addPopupMenuListener(
        new PopupMenuListener() {
          @Override
          public void popupMenuWillBecomeVisible(PopupMenuEvent e) {
            int i = 0;
            boolean byUser = isModeChosenByUser();
            for (ExplorerMode m : ExplorerMode.values()) {
              ((JRadioButtonMenuItem) popup.getComponent(i++)).setSelected(byUser && m == mode);
            }
            automatic.setSelected(!byUser);
            objects.setSelected(isObjectsShown());
            strip.setSelected(isStripShown());
            JRadioButtonMenuItem current = densityItems.get(getListDensity());
            if (current != null) {
              current.setSelected(true);
            }
          }

          @Override
          public void popupMenuWillBecomeInvisible(PopupMenuEvent e) {
            // no-op
          }

          @Override
          public void popupMenuCanceled(PopupMenuEvent e) {
            // no-op
          }
        });
    displayModeButton.addActionListener(
        _ -> popup.show(displayModeButton, 0, displayModeButton.getHeight()));
  }

  // ========== Initialization Methods ==========

  private void setupInitialSize() {
    setDockableWidth(
        mode != ExplorerMode.THUMBNAILS
            ? LIST_MIN_WIDTH
            : computeThumbnailPanelWidth(SeriesThumbnail.getThumbnailSizeFromPreferences()));
  }

  /**
   * Logical width to pass to {@code setDockableWidth}, which fits exactly one thumbnail column and
   * its chrome (study-pane border + sub-panel insets). The vertical scrollbar width is always
   * reserved so the panel width stays stable whether or not the scrollbar is shown. The
   * device-pixel sum is converted back to logical units because {@code setDockableWidth} re-applies
   * UI scaling; otherwise the width would be scaled twice (too wide when zoomed).
   */
  private int computeThumbnailPanelWidth(int thumbnailSize) {
    int scrollBar = thumbnailView.getVerticalScrollBar().getPreferredSize().width;
    int margin = GuiUtils.getScaleLength(2);
    int column = measuredSingleColumnWidth();
    if (column <= 0) {
      // Fallback estimate before any study pane exists; corrected by adjustDockableWidth() on load
      column =
          GuiUtils.getScaleLength(Math.max(thumbnailSize, Thumbnail.DEFAULT_SIZE))
              + StudyPane.getHorizontalChrome(selectedPatient);
    }
    return Math.round((column + scrollBar + margin) / UIScale.getUserScaleFactor());
  }

  /** Widest exact one-column width among the selected patient's study panes, or 0 if none. */
  private int measuredSingleColumnWidth() {
    int max = 0;
    for (StudyPane studyPane : paneManager.getStudyList(getSelectedPatient())) {
      max = Math.max(max, studyPane.getSingleColumnWidth());
    }
    return max;
  }

  /** Re-applies the dock width from the actual laid-out study panes; a no-op if already correct. */
  private void adjustDockableWidth() {
    if (mode != ExplorerMode.THUMBNAILS) {
      return; // the thumbnail column does not drive the width of the list or of the cards
    }
    int width = computeThumbnailPanelWidth(SeriesThumbnail.getThumbnailSizeFromPreferences());
    if (width != getDockableWidth()) {
      updateDockableWidth(width);
    }
  }

  private void setupComboBoxes() {
    patientCombobox.setMaximumRowCount(15);
    patientCombobox.setFont(FontItem.SMALL_SEMIBOLD.getFont());
    patientCombobox.putClientProperty(FlatClientProperties.STYLE, "padding: 3,2,3,0"); // NON-NLS
    JTextField patientEditor = (JTextField) patientCombobox.getEditor().getEditorComponent();
    patientCombobox.putClientProperty(
        FlatClientProperties.PLACEHOLDER_TEXT, Messages.getString("DicomExplorer.search_patient"));
    JLabel patientIcon = new JLabel(ResourceUtil.getIcon(ResourceUtil.OtherIcon.PATIENT, 16, 16));
    patientEditor.putClientProperty(FlatClientProperties.TEXT_FIELD_LEADING_COMPONENT, patientIcon);
    patientCombobox.addItemListener(patientItemListener);
  }

  // ========== Series Filter ==========

  public SeriesFilter getSeriesFilter() {
    return seriesFilter;
  }

  private void setupFilterBar() {
    filterDebounce.setRepeats(false);

    seriesFilterField.setMaximumRowCount(15);
    seriesFilterField.setFont(FontItem.SMALL_SEMIBOLD.getFont());
    seriesFilterField.putClientProperty(FlatClientProperties.STYLE, "padding: 3,2,3,0"); // NON-NLS
    seriesFilterEditor = (JTextField) seriesFilterField.getEditor().getEditorComponent();
    seriesFilterField.setSearchCallback(_ -> onFilterInput());
    seriesFilterField.addActionListener(_ -> onFilterSelection());
    // Rebuild the suggestion list on open so it reflects series loaded after the patient selection
    seriesFilterField.addPopupMenuListener(
        new PopupMenuListener() {
          @Override
          public void popupMenuWillBecomeVisible(PopupMenuEvent e) {
            refreshSuggestions();
          }

          @Override
          public void popupMenuWillBecomeInvisible(PopupMenuEvent e) {
            // no-op
          }

          @Override
          public void popupMenuCanceled(PopupMenuEvent e) {
            // no-op
          }
        });

    modeButton.setFocusable(false);
    modeButton.putClientProperty(
        FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
    // Reuse the toolbar "selected" highlight for hover so the mode selector reads as a clickable
    // control while keeping the icon fully legible
    modeButton.putClientProperty(
        FlatClientProperties.STYLE,
        "arc: 6;"
            + " toolbar.hoverBackground: $Button.toolbar.selectedBackground;"
            + " toolbar.pressedBackground: $Button.toolbar.pressedBackground"); // NON-NLS
    modeButton.setMargin(new Insets(0, 0, 0, 0));
    modeButton.addActionListener(_ -> modePopup.show(modeButton, 0, modeButton.getHeight()));
    // Place the mode selector inside the field, in place of the default search icon
    seriesFilterEditor.putClientProperty(
        FlatClientProperties.TEXT_FIELD_LEADING_COMPONENT, modeButton);

    buildModePopup();

    setupFacetButton();

    applyMode(DicomExplorerPrefView.getDefaultFilterMode());
  }

  /** The funnel button next to the field: a menu of the facet values with their counts. */
  private void setupFacetButton() {
    facetButton.setIcon(ResourceUtil.getIcon(ResourceUtil.ActionIcon.FILTER));
    facetButton.setFocusable(false);
    facetButton.putClientProperty(
        FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
    facetButton.setToolTipText(Messages.getString("DicomExplorer.facets"));
    facetButton.addActionListener(_ -> showFacetMenu());
  }

  private void showFacetMenu() {
    FacetChipBar.menu(
            FacetCounts.of(model, getSelectedPatient()), seriesFilter, this::refreshFilter)
        .show(facetButton, 0, facetButton.getHeight());
  }

  /** Creates a filter initialized with the user-configured default mode. */
  private static SeriesFilter newSeriesFilter() {
    SeriesFilter filter = new SeriesFilter();
    filter.setMode(DicomExplorerPrefView.getDefaultFilterMode());
    return filter;
  }

  private void buildModePopup() {
    ButtonGroup group = new ButtonGroup();
    for (SeriesFilter.Mode mode : SeriesFilter.Mode.values()) {
      JRadioButtonMenuItem item = new JRadioButtonMenuItem(mode.getTitle(), modeIcon(mode));
      item.setSelected(mode == seriesFilter.getMode());
      item.addActionListener(_ -> applyMode(mode));
      group.add(item);
      modePopup.add(item);
      modeItems.put(mode, item);
    }
  }

  private void applyMode(SeriesFilter.Mode mode) {
    seriesFilter.setMode(mode);
    syncFilterToState(getSelectedPatient());
    runFilter();
  }

  /** Activates the given patient's memorized filter (creating a default one on first visit). */
  private void loadFilterForPatient(MediaSeriesGroup patient) {
    seriesFilter =
        patient == null
            ? newSeriesFilter()
            : filtersByPatient.computeIfAbsent(patient, _ -> newSeriesFilter());
    syncFilterToState(patient);
  }

  /** Reflects the active filter's mode and criteria in the mode button and search field. */
  private void syncFilterToState(MediaSeriesGroup patient) {
    SeriesFilter.Mode mode = seriesFilter.getMode();
    modeButton.setIcon(modeIcon(mode));
    modeButton.setToolTipText(Messages.format("DicomExplorer.filter_mode", mode.getTitle()));
    JRadioButtonMenuItem modeItem = modeItems.get(mode);
    if (modeItem != null) {
      modeItem.setSelected(true);
    }
    availableModalities.clear();
    availableModalities.addAll(collectSeriesValues(patient, Tag.Modality));
    adjustingFilterUi = true;
    try {
      seriesFilterField.putClientProperty(
          FlatClientProperties.PLACEHOLDER_TEXT, modePlaceholder(mode));
      switch (mode) {
        case TEXT -> {
          Set<String> suggestions = collectSeriesValues(patient, Tag.SeriesDescription);
          suggestions.addAll(collectStudyValues(patient, Tag.StudyDescription));
          setFieldItems(suggestions.toArray());
          seriesFilterEditor.setText(seriesFilter.getText());
        }
        case MODALITY -> {
          setFieldItems(buildModalitySuggestions(patient).toArray());
          seriesFilterEditor.setText(String.join(", ", seriesFilter.getModalities()));
        }
        case DATE -> {
          MediaSeriesGroup study = seriesFilter.getStudy();
          if (study != null && paneManager.getStudyPane(study) == null) {
            seriesFilter.setStudy(null); // stored study no longer exists
            study = null;
          }
          setFieldItems(buildStudyItems(patient));
          seriesFilterField.setSelectedItem(study != null ? study : ALL_STUDIES);
          seriesFilterEditor.setText(StringUtil.EMPTY_STRING);
        }
      }
    } finally {
      adjustingFilterUi = false;
    }
    showFilterValueFromStart();
    updateFilterIndicator();
  }

  /**
   * Rebuilds the suggestion list for the current mode from the up-to-date panes, keeping the user's
   * typed text or study selection. Called when the dropdown opens, as series can be registered
   * after the patient was first selected.
   */
  private void refreshSuggestions() {
    if (adjustingFilterUi || seriesFilterField.isFiltering()) {
      return;
    }
    MediaSeriesGroup patient = getSelectedPatient();
    availableModalities.clear();
    availableModalities.addAll(collectSeriesValues(patient, Tag.Modality));
    adjustingFilterUi = true;
    try {
      String current = seriesFilterEditor.getText();
      switch (seriesFilter.getMode()) {
        case TEXT -> {
          Set<String> suggestions = collectSeriesValues(patient, Tag.SeriesDescription);
          suggestions.addAll(collectStudyValues(patient, Tag.StudyDescription));
          setFieldItems(suggestions.toArray());
          seriesFilterEditor.setText(current);
        }
        case MODALITY -> {
          setFieldItems(buildModalitySuggestions(patient).toArray());
          seriesFilterEditor.setText(current);
        }
        case DATE -> {
          MediaSeriesGroup study = seriesFilter.getStudy();
          setFieldItems(buildStudyItems(patient));
          seriesFilterField.setSelectedItem(study != null ? study : ALL_STUDIES);
        }
      }
    } finally {
      adjustingFilterUi = false;
    }
  }

  private void onFilterInput() {
    if (adjustingFilterUi) {
      return;
    }
    String value = seriesFilterEditor.getText();
    switch (seriesFilter.getMode()) {
      case TEXT -> seriesFilter.setText(value);
      case MODALITY -> seriesFilter.setModalities(parseModalities(value));
      case DATE -> {
        // Study selection is applied on item selection (onFilterSelection)
      }
    }
    filterDebounce.restart();
  }

  private void onFilterSelection() {
    if (adjustingFilterUi) {
      return;
    }
    if (seriesFilter.getMode() == SeriesFilter.Mode.DATE) {
      Object selected = seriesFilterField.getSelectedItem();
      seriesFilter.setStudy(selected instanceof MediaSeriesGroup study ? study : null);
      filterDebounce.restart();
    } else {
      onFilterInput();
    }
    // On a real selection (not while filtering), show a long value from its start
    if (!seriesFilterField.isFiltering()) {
      showFilterValueFromStart();
    }
  }

  /** Scrolls the filter field back to the beginning so a long value is not shown from its end. */
  private void showFilterValueFromStart() {
    if (seriesFilterEditor != null) {
      SwingUtilities.invokeLater(() -> seriesFilterEditor.setCaretPosition(0));
    }
  }

  private void runFilter() {
    applyFilterLayout();
  }

  /** Re-lays out the selected patient applying the current filter, then refreshes the indicator. */
  private void applyFilterLayout() {
    selectionList.clear();
    if (getSelectedPatient() != null) {
      selectedPatient.showAllStudies();
    } else {
      selectedPatient.removeAll();
    }
    selectedPatient.repaint();
    refreshList();
    updateFilterIndicator();
    // Once study panes are laid out, size the dock to their exact one-column width
    SwingUtilities.invokeLater(this::adjustDockableWidth);
  }

  private void setFieldItems(Object[] items) {
    seriesFilterField.setModel(new DefaultComboBoxModel<>(items));
    // Avoid auto-selecting the first suggestion so an empty field shows its placeholder
    seriesFilterField.setSelectedItem(null);
  }

  private Object[] buildStudyItems(MediaSeriesGroup patient) {
    List<Object> items = new ArrayList<>();
    items.add(ALL_STUDIES);
    if (patient != null) {
      for (StudyPane studyPane : paneManager.getStudyList(patient)) {
        items.add(studyPane.getDicomStudy());
      }
    }
    return items.toArray();
  }

  private List<String> buildModalitySuggestions(MediaSeriesGroup patient) {
    List<String> suggestions = new ArrayList<>(availableModalities);
    if (patient != null) {
      Set<String> combinations = new TreeSet<>();
      for (StudyPane studyPane : paneManager.getStudyList(patient)) {
        Set<String> perStudy = new TreeSet<>();
        for (SeriesPane seriesPane : paneManager.getSeriesList(studyPane.getDicomStudy())) {
          String modality =
              TagD.getTagValue(seriesPane.getDicomSeries(), Tag.Modality, String.class);
          if (StringUtil.hasText(modality)) {
            perStudy.add(modality);
          }
        }
        if (perStudy.size() > 1) {
          combinations.add(String.join(", ", perStudy));
        }
      }
      suggestions.addAll(combinations);
    }
    return suggestions;
  }

  private Set<String> parseModalities(String value) {
    Set<String> result = new LinkedHashSet<>();
    if (StringUtil.hasText(value)) {
      for (String token : value.split("[,\\s]+")) { // NON-NLS
        if (StringUtil.hasText(token)) {
          result.add(token.trim().toUpperCase());
        }
      }
    }
    return result;
  }

  private Set<String> collectSeriesValues(MediaSeriesGroup patient, int tagId) {
    Set<String> values = new TreeSet<>();
    if (patient != null) {
      for (StudyPane studyPane : paneManager.getStudyList(patient)) {
        for (SeriesPane seriesPane : paneManager.getSeriesList(studyPane.getDicomStudy())) {
          String value = TagD.getTagValue(seriesPane.getDicomSeries(), tagId, String.class);
          if (StringUtil.hasText(value)) {
            values.add(value);
          }
        }
      }
    }
    return values;
  }

  private Set<String> collectStudyValues(MediaSeriesGroup patient, int tagId) {
    Set<String> values = new TreeSet<>();
    if (patient != null) {
      for (StudyPane studyPane : paneManager.getStudyList(patient)) {
        String value = TagD.getTagValue(studyPane.getDicomStudy(), tagId, String.class);
        if (StringUtil.hasText(value)) {
          values.add(value);
        }
      }
    }
    return values;
  }

  private void updateFilterIndicator() {
    boolean active = seriesFilter.isActive();
    if (filterBar == null) {
      return;
    }
    if (active) {
      Color accent = FlatUIUtils.getUIColor("Component.accentColor", Color.BLUE); // NON-NLS
      filterBar.setBorder(BorderFactory.createLineBorder(accent));
      chipBar.update(seriesFilter, countSeries());
    } else {
      filterBar.setBorder(BorderFactory.createEmptyBorder(1, 1, 1, 1));
      chipBar.update(seriesFilter, null);
    }
    filterBar.revalidate();
    filterBar.repaint();
  }

  /**
   * Re-applies the filter after its facets were changed outside the filter bar (by a command): the
   * field shows the facet of the current mode again, the panes are laid out and the indicator
   * updated. Must run on the EDT.
   */
  public void refreshFilter() {
    syncFilterToState(getSelectedPatient());
    runFilter();
  }

  /** Counts the series of the selected patient as {@code {matching, total}}. */
  public int[] getFilterCounts() {
    return countSeries();
  }

  /** Counts the series of the selected patient as {@code {matching, total}}. */
  private int[] countSeries() {
    MediaSeriesGroup patient = getSelectedPatient();
    int matching = 0;
    int total = 0;
    if (patient != null) {
      for (StudyPane studyPane : paneManager.getStudyList(patient)) {
        MediaSeriesGroup study = studyPane.getDicomStudy();
        for (SeriesPane seriesPane : paneManager.getSeriesList(study)) {
          total++;
          if (seriesFilter.test(seriesPane.getDicomSeries(), study)) {
            matching++;
          }
        }
      }
    }
    return new int[] {matching, total};
  }

  private static String modePlaceholder(SeriesFilter.Mode mode) {
    return switch (mode) {
      case TEXT -> Messages.getString("DicomExplorer.filter_ph_text");
      case DATE -> Messages.getString("DicomExplorer.filter_ph_date");
      case MODALITY -> Messages.getString("DicomExplorer.filter_ph_modality");
    };
  }

  private static Icon modeIcon(SeriesFilter.Mode mode) {
    return switch (mode) {
      case TEXT -> new FlatSearchIcon();
      case DATE -> ResourceUtil.getIcon(ResourceUtil.OtherIcon.CALENDAR, 16, 16);
      case MODALITY -> ResourceUtil.getIcon(ResourceUtil.OtherIcon.MODALITY, 16, 16);
    };
  }

  private void setupThumbnailView() {
    thumbnailView.setBorder(BorderFactory.createEmptyBorder());
    thumbnailView.getVerticalScrollBar().setUnitIncrement(16);
    thumbnailView.setViewportView(viewOf(mode));
    thumbnailView.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED);
    thumbnailView.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
    // Study panes keep their content width, so recompute their columns on viewport resize
    thumbnailView
        .getViewport()
        .addComponentListener(
            new ComponentAdapter() {
              @Override
              public void componentResized(ComponentEvent e) {
                paneManager
                    .getStudyList(getSelectedPatient())
                    .forEach(StudyPane::refreshLayoutAsync);
                modeCheck.restart();
              }
            });

    rebuildLayout();
    setTransferHandler(new SeriesHandler());
  }

  private static class SeriesHandler extends SequenceHandler {
    public SeriesHandler() {
      super(false, true);
    }

    protected boolean dropFiles(List<Path> files) {
      return DicomSeriesHandler.dropDicomFiles(files);
    }
  }

  // ========== Event Listener Creation ==========

  private ItemListener createPatientItemListener() {
    return e -> {
      // Ignore the transient String selections emitted while the search field is filtering
      if (e.getStateChange() == ItemEvent.SELECTED
          && !patientCombobox.isFiltering()
          && e.getItem() instanceof MediaSeriesGroup patient) {
        selectPatient(patient);
        showSelectedPatientFromStart();
      }
    };
  }

  /** Scrolls the patient field back to the beginning so a long name is not shown from its end. */
  private void showSelectedPatientFromStart() {
    if (patientCombobox.getEditor().getEditorComponent() instanceof JTextField field) {
      SwingUtilities.invokeLater(() -> field.setCaretPosition(0));
    }
  }

  // ========== Property Change Handling ==========

  @Override
  public void propertyChange(PropertyChangeEvent evt) {
    if (evt instanceof ObservableEvent event) {
      handleObservableEvent(event);
    }
  }

  private void handleObservableEvent(ObservableEvent event) {
    ObservableEvent.BasicAction action = event.getActionCommand();
    Object newVal = event.getNewValue();

    switch (action) {
      case SELECT -> handleSelectEvent(newVal);
      case ADD -> handleAddEvent(newVal);
      case REMOVE -> handleRemoveEvent(newVal);
      case UPDATE -> handleUpdateEvent(event);
      case UPDATE_PARENT -> handleUpdateParentEvent(newVal);
      case REPLACE -> handleReplaceEvent(event);
      case LOADING_START -> showLoadingPanel(event);
      case LOADING_STOP, LOADING_CANCEL -> hideLoadingPanel(event);
      case LOADING_GLOBAL_MSG -> loadingPanelMessage(event);
      default -> LOGGER.trace("Unhandled observable event: {}", action);
    }
  }

  private void handleSelectEvent(Object newVal) {
    MediaSeriesGroup patient = null;
    if (newVal instanceof DicomSeries dcm) {
      patient = model.getParent(dcm, DicomModel.patient);
    } else if (newVal instanceof MediaSeriesGroup group) {
      TagW tagID = group.getTagID();
      if (TagD.getUID(TagD.Level.PATIENT).equals(tagID)) {
        patient = group;
      }
    }
    if (patient != null && !isSelectedPatient(patient)) {
      if (modelPatient.getIndexOf(patient) < 0) {
        modelPatient.addElement(patient);
      }

      modelPatient.setSelectedItem(patient);
      // bring the explorer to the front of its side panel
      showDockable();
    }
  }

  private void handleAddEvent(Object newVal) {
    if (newVal instanceof DicomSeries series) {
      addDicomSeries(series);
    }
  }

  private void handleRemoveEvent(Object newVal) {
    scheduleListRefresh();
    if (newVal instanceof MediaSeriesGroup group) {
      if (group.getTagID().equals(DicomModel.patient.tagElement())) {
        paneManager.removePatientPane(group);
      } else if (group.getTagID().equals(DicomModel.study.tagElement())) {
        paneManager.removeStudyPane(group);
      } else if (group.getTagID().equals(DicomModel.series.tagElement())) {
        paneManager.removeSeriesPane(group);
      }
    }
  }

  private void handleUpdateEvent(ObservableEvent event) {
    scheduleListRefresh();
    Object newVal = event.getNewValue();
    if (newVal instanceof DicomSeries series) {
      updateSplitSeries(series);
    }
  }

  /**
   * Refreshes the series and study captions once the metadata of the first downloaded image has
   * been applied (e.g. DICOMDIR or manifest without Series Description).
   */
  private void handleUpdateParentEvent(Object newVal) {
    scheduleListRefresh();
    if (newVal instanceof DicomSeries series) {
      if (!DicomModel.isHiddenModality(series)) {
        paneManager.refreshSeriesPane(series);
      }
      StudyPane studyPane = paneManager.getStudyPane(paneManager.getStudyForSeries(series));
      if (studyPane != null) {
        GuiExecutor.execute(studyPane::updateText);
        // The metadata of the first image changes the features the protocols match on
        StudyHints.refresh(studyPane, getDataExplorerModel());
      }
    }
  }

  private void handleReplaceEvent(ObservableEvent event) {
    scheduleListRefresh();
    // Handle series replacement
    Object oldVal = event.getOldValue();
    Object newVal = event.getNewValue();

    if (oldVal instanceof DicomSeries oldSeries && newVal instanceof DicomSeries newSeries) {
      handleSeriesReplacement(oldSeries, newSeries);
    }
  }

  // ========== Model Management Methods ==========

  /** Updates the selected patient through the manager. */
  public void selectPatient(MediaSeriesGroup patient) {
    if (!patientSelectionManager.isCurrentPatient(patient)) {
      patientSelectionManager.setCurrentPatient(patient);
      updatePatientComboBoxSelection(patient);
      onPatientChanged(patient);
      selectedPatient.repaint();
    }
  }

  private void onPatientChanged(MediaSeriesGroup patient) {
    loadFilterForPatient(patient);
    applyAutomaticMode();
    applyFilterLayout();
    downloadRefresh.restart();
    koOpen.setVisible(
        HiddenSeriesManager.hasHiddenSpecialElements(KOSpecialElement.class, patient));
    // Send message for selecting related plug-ins window
    model.firePropertyChange(
        new ObservableEvent(ObservableEvent.BasicAction.SELECT, model, null, patient));
  }

  /** Gets the currently selected patient. */
  public MediaSeriesGroupNode getSelectedPatient() {
    return (MediaSeriesGroupNode) selectedPatient.getCurrentPatient().orElse(null);
  }

  /** Checks if the given patient is currently selected. */
  private boolean isSelectedPatient(MediaSeriesGroup patient) {
    return patientSelectionManager.isCurrentPatient(patient);
  }

  private void addDicomSeries(DicomSeries series) {
    scheduleListRefresh();
    if (DicomModel.isHiddenModality(series)) {
      // Up to now nothing has to be done in the explorer view about specialModality
      return;
    }
    LOGGER.info("Add series: {}", series);
    MediaSeriesGroup study = paneManager.getStudyForSeries(series);
    MediaSeriesGroup patient = paneManager.getPatientForStudy(study);
    if (patient == null) {
      LOGGER.warn("No patient found for series: {}", series);
      return;
    }

    if (modelPatient.getIndexOf(patient) < 0) {
      modelPatient.addElement(patient);
      if (modelPatient.getSize() == 1) {
        modelPatient.setSelectedItem(patient);
      }
    }

    int[] positionStudy = new int[1];
    StudyPane studyPane = paneManager.createStudyPaneInstance(study, positionStudy);

    int[] positionSeries = new int[1];
    paneManager.createSeriesPaneInstance(series, positionSeries);
    if (isSelectedPatient(patient) && positionSeries[0] != -1) {
      if (positionStudy[0] != -1) {
        // New study: re-lay out all studies in sorted order applying the filter
        applyFilterLayout();
      } else {
        addSeriesToStudyView(study, studyPane, series);
      }
    }
  }

  /**
   * Inserts a single newly added series into an already displayed study at its sorted position,
   * without tearing down and rebuilding the whole study pane. Rebuilding the entire study on every
   * new series (as happens during a Q/R retrieve, where series are discovered one downloaded image
   * at a time) makes all sibling thumbnails flicker.
   */
  private void addSeriesToStudyView(
      MediaSeriesGroup study, StudyPane studyPane, DicomSeries series) {
    if (!seriesFilter.test(series, study)) {
      return; // Series hidden by the current filter
    }
    SeriesPane seriesPane = paneManager.getSeriesPane(series);
    if (seriesPane == null) {
      return;
    }
    boolean wasVisible = selectedPatient.isStudyVisible(study);
    studyPane.addPane(
        seriesPane,
        visibleSeriesIndex(study, series),
        SeriesThumbnail.getThumbnailSizeFromPreferences());
    if (!wasVisible) {
      selectedPatient.addPane(studyPane);
    }
    studyPane.refreshLayout();
    selectedPatient.revalidate();
    selectedPatient.repaint();
  }

  /** Index of {@code series} among the currently visible (filtered) series of the study. */
  private int visibleSeriesIndex(MediaSeriesGroup study, DicomSeries series) {
    int index = 0;
    for (SeriesPane pane : paneManager.getSeriesList(study)) {
      DicomSeries current = pane.getDicomSeries();
      if (current.equals(series)) {
        break;
      }
      if (seriesFilter.test(current, study)) {
        index++;
      }
    }
    return index;
  }

  public void updateRemovedPatient(MediaSeriesGroup patient) {
    SwingUtilities.invokeLater(
        () -> {
          modelPatient.removeElement(patient);
          filtersByPatient.remove(patient);
          if (modelPatient.getSize() == 0) {
            koOpen.setVisible(false);
            resetFilter();
            selectionList.clear();
            // No patient left to select: clear the pane, otherwise its thumbnails stay displayed
            patientSelectionManager.clearCurrentPatient();
          }
          if (selectedPatient.isPatient(patient)) {
            selectedPatient.refreshLayout();
          }
          thumbnailView.revalidate();
          thumbnailView.repaint();
        });
  }

  private void resetFilter() {
    filtersByPatient.clear();
    seriesFilter = newSeriesFilter();
    syncFilterToState(null);
  }

  public void updateRemovedStudy(StudyPane studyPane, MediaSeriesGroup study) {
    SwingUtilities.invokeLater(
        () -> {
          if (selectedPatient.isStudyVisible(study)) {
            selectedPatient.remove(studyPane);
            selectedPatient.revalidate();
            selectedPatient.repaint();
          }
        });
  }

  private void handleSeriesReplacement(DicomSeries oldSeries, DicomSeries newSeries) {
    // Mark old series for replacement
    splitSeriesManager.markSeriesAsReplacement(oldSeries);

    // Process the new series
    if (newSeries instanceof DicomSeries dicomSeries) {
      updateSplitSeries(dicomSeries);
    }
  }

  // ========== Split Series Management ==========

  public void updateSplitSeries(DicomSeries dcmSeries) {
    if (dcmSeries != null) {
      splitSeriesManager.updateSplitSeries(dcmSeries);
    }
  }

  /**
   * Gets all split series for a given DICOM series. This method provides compatibility with the old
   * DicomExplorer API.
   */
  public List<DicomSeries> getSplitSeries(DicomSeries series) {
    return splitSeriesManager.getSplitSeries(series);
  }

  // ========== UI Selection Methods ==========

  public PatientPane getSelectedPatientPane() {
    return selectedPatient;
  }

  // ========== Thumbnail Size Management ==========

  /** Re-resolves every cached identity label after {@link IdentityMask} session masking changed. */
  /** The mask in force decides both the labels and the regions burned over the thumbnails. */
  private void onMaskingChanged() {
    refreshIdentityLabels();
    refreshRedactedThumbnails();
  }

  /**
   * A thumbnail is cached pixels: the ones whose regions follow the mask in force are rebuilt, so
   * the explorer and the export dialog hide what the views hide.
   */
  private void refreshRedactedThumbnails() {
    List<MediaSeries<?>> seriesList = new ArrayList<>();
    for (MediaSeriesGroup patient : model.getChildren(MediaSeriesGroupNode.rootNode)) {
      for (MediaSeriesGroup study : model.getChildren(patient)) {
        for (MediaSeriesGroup item : model.getChildren(study)) {
          if (item instanceof MediaSeries<?> series) {
            seriesList.add(series);
          }
        }
      }
    }
    Redaction.refreshThumbnails(seriesList);
  }

  public void refreshIdentityLabels() {
    selectedPatient.refreshIdentityLabels();
    refreshComboEditor(patientCombobox);
    // Only a selected study is a cached label: typed filter text must stay as the user wrote it
    if (seriesFilterField.getSelectedItem() instanceof MediaSeriesGroup) {
      refreshComboEditor(seriesFilterField);
    }
  }

  /**
   * The drop-down list renders items on demand, but an editable combo keeps the label of the
   * selected item as text in its editor: re-setting the item is what rebuilds it.
   */
  private static void refreshComboEditor(JComboBox<?> combo) {
    combo.getEditor().setItem(combo.getSelectedItem());
    combo.repaint();
  }

  public void updateThumbnailSize(int thumbnailSize) {
    updateDockableWidth(computeThumbnailPanelWidth(thumbnailSize));
    MediaSeriesGroup patient = getSelectedPatient();
    for (StudyPane studyPane : paneManager.getStudyList(patient)) {
      studyPane.updateThumbnailSize(thumbnailSize);
      studyPane.doLayout();
    }
    selectedPatient.revalidate();
    selectedPatient.repaint();
  }

  // ========== Navigation Methods ==========

  public MediaSeries<? extends MediaElement> movePatient(
      ViewCanvas<DicomImageElement> view, ListPosition position) {
    if (view == null) {
      return null;
    }

    MediaSeriesGroup patientGroup;
    MediaSeriesGroup seriesGroup;
    MediaSeriesGroup series = view.getSeries();

    if (series == null) {
      seriesGroup = getSeries(null, null, ListPosition.FIRST);
    } else {
      MediaSeriesGroup studyGroup = model.getParent(series, DicomModel.study);
      patientGroup = model.getParent(studyGroup, DicomModel.patient);
      seriesGroup = getSeriesGroupFromPatient(patientGroup, position);
    }

    if (seriesGroup instanceof DicomSeries dicomSeries) {
      ThumbnailMouseAndKeyAdapter.openSeriesInDefaultPlugin(dicomSeries, model);
    }

    return null;
  }

  public MediaSeries<? extends MediaElement> moveStudy(
      ViewCanvas<DicomImageElement> view, ListPosition position) {
    if (view == null) {
      return null;
    }

    MediaSeriesGroup seriesGroup;
    MediaSeriesGroup series = view.getSeries();

    if (series == null) {
      seriesGroup = getSeries(null, null, ListPosition.FIRST);
    } else {
      seriesGroup = getSeriesGroupFromStudy(model.getParent(series, DicomModel.study), position);
    }

    return displaySeries(view, seriesGroup);
  }

  public MediaSeries<? extends MediaElement> moveSeries(
      ViewCanvas<DicomImageElement> view, ListPosition position) {
    if (view == null) {
      return null;
    }

    MediaSeriesGroup seriesGroup = getSeriesGroup(view.getSeries(), position);
    return displaySeries(view, seriesGroup);
  }

  public Set<DicomSeries> getSelectedPatientOpenSeries() {
    MediaSeriesGroupNode patient = getSelectedPatient();
    if (patient != null) {
      Set<DicomSeries> openSeriesSet = new LinkedHashSet<>();
      synchronized (model) {
        for (MediaSeriesGroup study : model.getChildren(patient)) {
          for (MediaSeriesGroup seq : model.getChildren(study)) {
            if (seq instanceof DicomSeries series
                && Boolean.TRUE.equals(seq.getTagValue(TagW.SeriesOpen))) {
              openSeriesSet.add(series);
            }
          }
        }
      }
      return openSeriesSet;
    }
    return Set.of();
  }

  // ========== Navigation Helper Methods ==========

  public MediaSeriesGroup getSeriesGroupFromPatient(
      MediaSeriesGroup patientGroup, ListPosition position) {
    if (patientGroup == null) {
      return getSeries(null, null, ListPosition.FIRST);
    } else {
      MediaSeriesGroup patient = getPatientFromList(patientGroup, position);
      return getSeries(getFirstStudy(patient), null, ListPosition.FIRST);
    }
  }

  public MediaSeriesGroup getSeriesGroupFromStudy(
      MediaSeriesGroup studyGroup, ListPosition position) {
    if (studyGroup == null) {
      return getSeries(null, null, ListPosition.FIRST);
    } else {
      MediaSeriesGroup study = getStudyFromList(studyGroup, position);
      return getSeries(study, null, ListPosition.FIRST);
    }
  }

  public MediaSeriesGroup getSeriesGroup(MediaSeriesGroup series, ListPosition position) {
    if (series == null) {
      return getSeries(null, null, position);
    } else {
      MediaSeriesGroup studyGroup = model.getParent(series, DicomModel.study);
      return getSeries(studyGroup, series, position);
    }
  }

  private MediaSeriesGroup getSeries(
      MediaSeriesGroup studyGroup, MediaSeriesGroup series, ListPosition position) {
    if (studyGroup == null || series == null) {
      List<StudyPane> studyList =
          paneManager.getStudyList(paneManager.getPatientForStudy(studyGroup));
      for (StudyPane studyPane : studyList) {
        List<SeriesPane> seriesList = paneManager.getSeriesList(studyPane.getDicomStudy());
        if (!seriesList.isEmpty()) {
          if (position == ListPosition.LAST) {
            return seriesList.getLast().getDicomSeries();
          } else {
            return seriesList.getFirst().getDicomSeries();
          }
        }
      }
    } else {
      return getSeriesFromList(studyGroup, series, position);
    }
    return null;
  }

  private MediaSeriesGroup getSeriesFromList(
      MediaSeriesGroup studyGroup, MediaSeriesGroup series, ListPosition position) {
    List<SeriesPane> seriesList = paneManager.getSeriesList(studyGroup);
    if (!seriesList.isEmpty()) {
      if (series == null) {
        if (position == ListPosition.LAST) {
          return seriesList.getLast().getDicomSeries();
        } else {
          return seriesList.getFirst().getDicomSeries();
        }
      }

      int index = 0;
      if (position == ListPosition.LAST) {
        index = seriesList.size() - 1;
      } else if (position == ListPosition.PREVIOUS) {
        index = getSeriesIndex(seriesList, series) - 1;
      } else if (position == ListPosition.NEXT) {
        index = getSeriesIndex(seriesList, series) + 1;
      }

      if (index >= 0 && index < seriesList.size()) {
        return seriesList.get(index).getDicomSeries();
      }
    }
    return null;
  }

  // ========== Helper Methods for Navigation ==========

  private MediaSeriesGroup getPatientFromList(
      MediaSeriesGroup patientGroup, ListPosition position) {
    if (patientGroup == null) {
      return getSelectedPatient();
    }

    if (modelPatient.getSize() > 0) {
      int index = 0;
      if (position == ListPosition.LAST) {
        index = modelPatient.getSize() - 1;
      } else if (position == ListPosition.PREVIOUS) {
        index = getPatientIndex(patientGroup) - 1;
      } else if (position == ListPosition.NEXT) {
        index = getPatientIndex(patientGroup) + 1;
      }

      if (index >= 0 && index < modelPatient.getSize()) {
        Object object = modelPatient.getElementAt(index);
        if (object instanceof MediaSeriesGroupNode patient) {
          return patient;
        }
      }
    }
    return null;
  }

  private MediaSeriesGroup getStudyFromList(MediaSeriesGroup studyGroup, ListPosition position) {
    MediaSeriesGroup patientGroup = paneManager.getPatientForStudy(studyGroup);
    if (patientGroup == null || studyGroup == null) {
      return getFirstStudy(patientGroup);
    }

    List<StudyPane> studyPanes = paneManager.getStudyList(patientGroup);
    if (studyPanes != null && !studyPanes.isEmpty()) {
      int index = 0;
      if (position == ListPosition.LAST) {
        index = studyPanes.size() - 1;
      } else if (position == ListPosition.PREVIOUS) {
        index = getStudyIndex(studyPanes, studyGroup) - 1;
      } else if (position == ListPosition.NEXT) {
        index = getStudyIndex(studyPanes, studyGroup) + 1;
      }

      if (index >= 0 && index < studyPanes.size()) {
        return studyPanes.get(index).getDicomStudy();
      }
    }
    return null;
  }

  private MediaSeriesGroup getFirstStudy(MediaSeriesGroup patient) {
    List<StudyPane> studyList = paneManager.getStudyList(patient);
    if (!studyList.isEmpty()) {
      return studyList.getFirst().getDicomStudy();
    }
    return null;
  }

  // ========== Index Helper Methods ==========

  private int getPatientIndex(MediaSeriesGroup patientGroup) {
    if (patientGroup != null) {
      synchronized (modelPatient) {
        for (int i = 0; i < modelPatient.getSize(); i++) {
          if (patientGroup.equals(modelPatient.getElementAt(i))) {
            return i;
          }
        }
      }
    }
    return 0;
  }

  private int getStudyIndex(List<StudyPane> studyList, MediaSeriesGroup studyGroup) {
    if (studyList != null && !studyList.isEmpty()) {
      for (int i = 0; i < studyList.size(); i++) {
        StudyPane st = studyList.get(i);
        if (st.isStudy(studyGroup)) {
          return i;
        }
      }
    }
    return 0;
  }

  private int getSeriesIndex(List<SeriesPane> seriesList, MediaSeriesGroup seriesGroup) {
    if (seriesList != null && !seriesList.isEmpty()) {
      for (int i = 0; i < seriesList.size(); i++) {
        SeriesPane se = seriesList.get(i);
        if (se.isSeries(seriesGroup)) {
          return i;
        }
      }
    }
    return 0;
  }

  // ========== Display Helper Methods ==========

  private MediaSeries<DicomImageElement> displaySeries(
      ViewCanvas<DicomImageElement> view, MediaSeriesGroup seriesGroup) {
    if (view != null && seriesGroup instanceof DicomSeries dicomSeries) {
      // A tile hands the series to its whole viewport
      ViewportPane.assignSeries(view, null);
      ViewportPane.assignSeries(view, dicomSeries);
      return dicomSeries;
    }
    return null;
  }

  // ========== UI State Management ==========

  private void loadingPanelMessage(ObservableEvent event) {
    if (event.getNewValue() instanceof String message) {
      loadingPanel.setGlobalMessage(message);
    }
    // A stopped transfer announces itself here: the download lines follow
    scheduleListRefresh();
  }

  private void showLoadingPanel(ObservableEvent event) {
    if (event.getNewValue() instanceof ExplorerTask<?, ?> task) {
      GuiExecutor.invokeAndWait(
          () -> {
            loadingPanel.addTask(task);
            revalidate();
            repaint();
          });
    }
    scheduleListRefresh();
  }

  private void hideLoadingPanel(ObservableEvent event) {
    if (event.getNewValue() instanceof ExplorerTask<?, ?> task) {
      GuiExecutor.invokeAndWait(
          () -> {
            if (loadingPanel.removeTask(task)) {
              revalidate();
              repaint();
            }
          });
    }
    MediaSeriesGroupNode patient = getSelectedPatient();
    if (patient != null) {
      koOpen.setVisible(
          HiddenSeriesManager.hasHiddenSpecialElements(KOSpecialElement.class, patient));
      // Every study of the patient is complete now: the hint names the protocol that would hang it
      for (StudyPane studyPane : paneManager.getStudyList(patient)) {
        StudyHints.refresh(studyPane, getDataExplorerModel());
      }
    }
    scheduleListRefresh();
  }

  // ========== Utility Methods ==========

  private MediaSeriesGroupNode getPatient(Object item) {
    if (item instanceof MediaSeriesGroupNode patient) {
      return patient;
    }
    return null;
  }

  // ========== Public API ==========

  @Override
  public DicomModel getDataExplorerModel() {
    return model;
  }

  /**
   * The transfer tool of that id ({@code import}, {@code retrieve}, {@code export}, {@code send}).
   */
  public Optional<TransferTool> getTransferTool(String id) {
    return transferTools.stream().filter(tool -> tool.getToolId().equals(id)).findFirst();
  }

  /** The study content panel of the bottom slot. */
  public StudyContentTool getContentTool() {
    return contentTool;
  }

  public void addItemFocusListener(Consumer<ExplorerItem> listener) {
    itemFocusListeners.add(listener);
  }

  public void removeItemFocusListener(Consumer<ExplorerItem> listener) {
    itemFocusListeners.remove(listener);
  }

  /** Tells the detail tools which item the user focused, an object of the list in particular. */
  public void focusItem(ExplorerItem item) {
    if (item != null) {
      if (item instanceof ObjectItem object) {
        relatedSeries = Set.copyOf(object.descriptor().referencedSeriesUIDs());
        relatedObjects = Set.of();
        applyRelated();
      }
      itemFocusListeners.forEach(listener -> listener.accept(item));
    }
  }

  /** Shows the explorer and, beside it, the study content panel and the transfer tools offered. */
  @Override
  public void showDockable() {
    super.showDockable();
    contentTool.showDockable();
    for (TransferTool tool : transferTools) {
      if (tool.isOffered()) {
        tool.showDockable();
      }
    }
    if (ImportTool.isAllowed()) {
      GuiExecutor.execute(
          () -> {
            SidePanel side = GuiUtils.getUICore().getSidePanel(getRole());
            if (side != null) {
              side.addAction(ImportTool.discAction(this, model));
            }
          });
    }
  }

  private void removeDiscAction() {
    GuiExecutor.execute(
        () -> {
          SidePanel side = GuiUtils.getUICore().getSidePanel(getRole());
          if (side != null) {
            side.removeAction(ImportTool.DISC_ACTION_ID);
          }
        });
  }

  @Override
  public void closeDockable() {
    contentTool.closeDockable();
    transferTools.forEach(TransferTool::closeDockable);
    removeDiscAction();
    super.closeDockable();
  }

  /**
   * The entries of File › Import, one per import tool of the explorer side and named after where
   * the data comes from: files or a folder, a disc, an archive.
   */
  @Override
  public List<Action> getOpenImportDialogAction() {
    ArrayList<Action> actions = new ArrayList<>(3);
    actions.add(
        ImportTool.buildImportAction(
            org.weasis.dicom.explorer.Messages.getString("DicomExplorer.import_files")));
    actions.add(
        new DefaultAction(
            org.weasis.dicom.explorer.Messages.getString("DicomExplorer.import_disc"),
            ResourceUtil.getIcon(ResourceUtil.OtherIcon.CDROM),
            event -> ImportTool.importDisc(this, model)));
    if (ImportTool.isAllowed() && !ImportTool.factories(TransferKind.NETWORK).isEmpty()) {
      actions.add(
          new DefaultAction(
              org.weasis.dicom.explorer.Messages.getString("DicomExplorer.import_archive"),
              ResourceUtil.getIcon(ResourceUtil.ActionIcon.RETRIEVE),
              event -> RetrieveTool.open(null)));
    }
    return actions;
  }

  /**
   * The entries of File › Export, one per export tool of the explorer side: a folder, a CD/DVD
   * image, an archive.
   */
  @Override
  public List<Action> getOpenExportDialogAction() {
    List<Action> actions = new ArrayList<>(4);
    actions.add(
        ExportTool.buildExportAction(
            org.weasis.dicom.explorer.Messages.getString("DicomExplorer.export_folder")));
    if (ExportHostTool.isAllowed()) {
      if (!ExportHostTool.factories(TransferKind.DISC).isEmpty()) {
        actions.add(
            new DefaultAction(
                org.weasis.dicom.explorer.Messages.getString("DicomExplorer.export_disc"),
                ResourceUtil.getIcon(ResourceUtil.ActionIcon.EXPORT_CD),
                event -> DiscExportTool.open(null)));
      }
      if (!ExportHostTool.factories(TransferKind.NETWORK).isEmpty()) {
        actions.add(
            new DefaultAction(
                org.weasis.dicom.explorer.Messages.getString("DicomExplorer.export_archive"),
                ResourceUtil.getIcon(ResourceUtil.ActionIcon.SEND),
                event -> SendTool.open(null)));
      }
    }
    if (GuiUtils.getUICore()
        .getSystemPreferences()
        .getBooleanProperty("weasis.export.annotations", false)) {
      actions.add(DicomExportPR.buildAction(this, model));
    }
    return actions;
  }

  /**
   * Files and folders of any kind, mixed, as the import tool takes them: a DICOMDIR is read through
   * its records, everything else is scanned.
   */
  @Override
  public void importFiles(File[] files, boolean recursive) {
    if (files != null && files.length > 0) {
      DicomDirImport.importFiles(List.of(files), model, recursive);
    }
  }

  /** Whether the site allows importing local files, as for the import tool. */
  @Override
  public boolean canImportFiles() {
    return ImportTool.isAllowed();
  }

  /** DICOM files found by another explorer (the file explorer) are imported here. */
  @Override
  public boolean canImport(String mimeType) {
    return mimeType != null && mimeType.contains("dicom"); // NON-NLS
  }

  /**
   * Scrolls the explorer to the series and selects it, in the mode shown: the thumbnail pane or the
   * row of the list (its study group unfolded). Selects the patient first. Returns false when the
   * filter hides the series, which is left as it is.
   */
  public boolean reveal(DicomSeries series) {
    if (series == null) {
      return false;
    }
    MediaSeriesGroup study = model.getParent(series, DicomModel.study);
    MediaSeriesGroup patient = study == null ? null : model.getParent(study, DicomModel.patient);
    if (patient == null) {
      return false;
    }
    if (patient != getSelectedPatient()) {
      selectPatient(patient);
    }
    if (!seriesFilter.test(series, study)) {
      return false;
    }
    selectionList.clear();
    selectionList.add(series);
    if (mode != ExplorerMode.THUMBNAILS) {
      body(mode).reveal(series);
    } else {
      SeriesPane pane = paneManager.getSeriesPane(series);
      if (pane != null) {
        pane.scrollRectToVisible(new Rectangle(0, 0, pane.getWidth(), pane.getHeight()));
      }
    }
    return true;
  }

  public SeriesSelectionModel getSelectionList() {
    return selectionList;
  }

  public DicomTaskManager getTaskManager() {
    return taskManager;
  }

  public DicomPaneManager getPaneManager() {
    return paneManager;
  }

  public SplitSeriesManager getSplitSeriesManager() {
    return splitSeriesManager;
  }

  // ========== SeriesViewerListener Implementation ==========

  @Override
  public void changingViewContentEvent(SeriesViewerEvent event) {
    SeriesViewerEvent.EVENT type = event.getEventType();
    if (SeriesViewerEvent.EVENT.SELECT_VIEW.equals(type)
        && event.getSeriesViewer() instanceof ImageViewerPlugin) {
      ViewCanvas<?> pane = ((ImageViewerPlugin<?>) event.getSeriesViewer()).getSelectedViewCanvas();
      if (pane != null) {
        MediaSeries<?> s = pane.getSeries();
        if (s != null
            && !getSelectionList().isOpeningSeries()
            && paneManager.containsSeriesInPatient(selectedPatient, s)) {
          SeriesPane p = paneManager.getSeriesPane(s);
          if (p != null) {
            JViewport vp = thumbnailView.getViewport();
            Rectangle bound = vp.getViewRect();
            Point ptmin = SwingUtilities.convertPoint(p, new Point(0, 0), selectedPatient);
            Point ptmax =
                SwingUtilities.convertPoint(p, new Point(0, p.getHeight()), selectedPatient);
            if (!bound.contains(ptmin.x, ptmin.y) || !bound.contains(ptmax.x, ptmax.y)) {
              Point pt = vp.getViewPosition();
              pt.y = ptmin.y + (ptmax.y - ptmin.y) / 2;
              pt.y -= vp.getHeight() / 2;
              int maxHeight = (int) (vp.getViewSize().getHeight() - vp.getExtentSize().getHeight());
              if (pt.y < 0) {
                pt.y = 0;
              } else if (pt.y > maxHeight) {
                pt.y = maxHeight;
              }
              vp.setViewPosition(pt);
              // Clear the selection when another view is selected
              getSelectionList().clear();
            }
          }
        }
      }
    }
  }

  // ========== Cleanup ==========

  @Override
  public void dispose() {
    IdentityMask.removeChangeListener(maskListener);
    listRefresh.stop();
    modeCheck.stop();
    downloadRefresh.stop();
    bodies.values().forEach(ExplorerBody::dispose);
    if (model != null) {
      model.removePropertyChangeListener(this);
    }
    if (patientSelectionManager != null) {
      patientSelectionManager.removePatientSelectionListener(selectedPatient);
    }

    if (taskManager != null) {
      taskManager.shutdown();
    }
    if (paneManager != null) {
      paneManager.dispose();
    }
    if (splitSeriesManager != null) {
      splitSeriesManager.dispose();
    }

    contentTool.closeDockable();
    transferTools.forEach(TransferTool::closeDockable);
    removeDiscAction();
    super.closeDockable();
    LOGGER.info("DicomExplorer disposed");
  }
}
