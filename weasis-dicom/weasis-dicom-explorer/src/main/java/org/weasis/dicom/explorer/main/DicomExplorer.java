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
import com.formdev.flatlaf.util.UIScale;
import java.awt.*;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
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
import javax.swing.event.ListDataEvent;
import javax.swing.event.ListDataListener;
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
import org.weasis.core.ui.docking.ws.WorkspaceManager;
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
import org.weasis.dicom.explorer.HangingProtocols.OpeningViewer;
import org.weasis.dicom.explorer.Messages;
import org.weasis.dicom.explorer.PluginOpeningStrategy;
import org.weasis.dicom.explorer.TransferKind;
import org.weasis.dicom.explorer.TransferTool;
import org.weasis.dicom.explorer.exp.DicomExportFactory;
import org.weasis.dicom.explorer.exp.DiscExportTool;
import org.weasis.dicom.explorer.exp.ExplorerTask;
import org.weasis.dicom.explorer.exp.ExportHostTool;
import org.weasis.dicom.explorer.exp.ExportTool;
import org.weasis.dicom.explorer.exp.NewObjects;
import org.weasis.dicom.explorer.exp.NewObjectsSend;
import org.weasis.dicom.explorer.exp.SendTool;
import org.weasis.dicom.explorer.imp.DicomDirImport;
import org.weasis.dicom.explorer.imp.ImportTool;
import org.weasis.dicom.explorer.imp.RetrieveTool;
import org.weasis.dicom.explorer.items.DownloadState;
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

  /** Told which item the panes focus: an object of the study or a series. */
  private final List<Consumer<ExplorerItem>> itemFocusListeners = new CopyOnWriteArrayList<>();

  private final SeriesRegistry registry;
  private final StudyHints studyHints;
  private final SplitSeriesManager splitSeriesManager;
  private final DicomTaskManager taskManager;

  private final Runnable maskListener = () -> GuiExecutor.execute(this::onMaskingChanged);
  private final JScrollPane bodyView;
  private final LoadingPanel loadingPanel;
  private final RemoteChangeNotice remoteNotice;
  private final SeriesSelectionModel selectionList;
  private final JButton koOpen;
  // How the series are drawn: cards, compact list, preview…
  private static final int LIST_MIN_WIDTH = 340;
  static final ExplorerMode DEFAULT_MODE = ExplorerMode.CARDS;
  private ExplorerMode mode = readModePreference();
  private boolean modeChosenByUser;
  private final Map<ExplorerMode, ExplorerBody> bodies = new EnumMap<>(ExplorerMode.class);
  private StudyStripPane stripPane;
  // The list of all the patients, shown in place of the body of the mode
  private final PatientListPane patientList = new PatientListPane(this);
  private final JToggleButton patientListButton = new JToggleButton();
  private boolean patientListShown;
  // Asked before the second patient reached the selector: shown as soon as it does
  private boolean patientListWanted;
  // The patient changes because of the viewers or the model, not because the user picked one
  private boolean followingPatient;
  private OnePatientGuard onePatientGuard;
  private final JButton displayModeButton = new JButton();
  private final javax.swing.Timer listRefresh = new javax.swing.Timer(150, _ -> refreshList());
  // Reverse highlighting: the series the focused object references, the objects referencing the
  // selected series (Series Instance UIDs and SOP Instance UIDs)
  private volatile Set<String> relatedSeries = Set.of(); // NOSONAR immutable, replaced whole
  private volatile Set<String> relatedObjects = Set.of(); // NOSONAR immutable, replaced whole
  private JPanel panelMain;

  private final ArrayListComboBoxModel<Object> modelPatient;
  private final SearchableComboBox<Object> patientCombobox;

  private final ItemListener patientItemListener;

  // Series filter, memorized per patient for the whole session
  private final Map<MediaSeriesGroup, SeriesFilter> filtersByPatient = new HashMap<>();
  private SeriesFilter seriesFilter = new SeriesFilter();
  private final SearchableComboBox<String> seriesFilterField = new SearchableComboBox<>();
  private final FacetChipBar chipBar = new FacetChipBar(this);
  private final NoMatchPane noMatchPane = new NoMatchPane(this::clearFilter);
  private final JButton facetButton = new JButton();
  private final javax.swing.Timer filterDebounce = new javax.swing.Timer(250, _ -> runFilter());
  private List<String> suggestions = List.of();
  private JPanel filterBar;
  private JTextField seriesFilterEditor;
  private boolean adjustingFilterUi;

  private final PatientSelectionManager patientSelectionManager;

  // ========== Constructors ==========

  public DicomExplorer() {
    this(null);
  }

  public DicomExplorer(DicomModel model) {
    super(TOOL_ID, NAME, Insertable.Type.EXPLORER, 10);
    setIcon(ResourceUtil.getIcon(ResourceUtil.OtherIcon.PATIENT));

    // Initialize core model and managers
    this.model = model != null ? model : DicomModel.getApplicationModel();
    this.registry = new SeriesRegistry(this.model, this::updateRemovedPatient);
    this.studyHints = new StudyHints(this.model, registry::containsStudy, this::onStudyHintChanged);
    this.splitSeriesManager = new SplitSeriesManager(this);
    this.taskManager = new DicomTaskManager(this);

    // Initialize UI components
    this.bodyView = new JScrollPane();
    this.loadingPanel = new LoadingPanel(this);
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
    this.patientSelectionManager = new PatientSelectionManager();
    IdentityMask.addChangeListener(maskListener);

    setupInitialSize();

    // Setup UI
    setupComboBoxes();
    setupFilterBar();
    setupBodyView();
    WorkspaceManager workspace = GuiUtils.getUICore().getWorkspaceManager();
    if (workspace != null) {
      this.onePatientGuard = new OnePatientGuard(workspace);
    }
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
    // the mark of the objects not stored yet follows a send
    NewObjects.addListener(this::scheduleListRefresh);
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

  private void buildLayout() {
    setLayout(new MigLayout("fillx, ins 0", "[grow,fill]", "[]rel[grow,fill]unrel[]"));
    add(getMainPanel(), "");
    add(bodyView, "newline, top");
    add(loadingPanel, "newline, growx, wmin 0"); // NON-NLS
    add(remoteNotice, "newline, growx, wmin 0, hidemode 3"); // NON-NLS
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

  protected JPanel getMainPanel() {
    if (panelMain == null) {
      MigLayout layout =
          new MigLayout("fillx, ins 5 0 5 0", "[trailing]rel[grow,fill]", "[]10lp[]"); // NON-NLS
      panelMain = new JPanel(layout);

      // Small preferred width so the combos grow to fill the panel but never drive its width
      JPanel patientBar =
          new JPanel(new MigLayout("ins 1, fillx, hidemode 3", "[grow,fill]2lp[]2lp[]")); // NON-NLS
      patientBar.add(patientCombobox, "growx, width 30lp:30lp:250lp"); // NON-NLS
      setupPatientListButton();
      patientBar.add(patientListButton, "aligny center"); // NON-NLS
      setupModeButton();
      patientBar.add(displayModeButton, "aligny center"); // NON-NLS
      panelMain.add(patientBar, "newline, spanx, growx"); // NON-NLS

      filterBar = new JPanel(new MigLayout("ins 1, fillx", "[grow,fill]2lp[]", "")); // NON-NLS
      filterBar.add(seriesFilterField, "growx, width 30lp:30lp:250lp"); // NON-NLS
      filterBar.add(facetButton, "aligny center"); // NON-NLS
      panelMain.add(filterBar, "newline, spanx, growx, hidemode 3"); // NON-NLS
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

  /** How the series of the selected patient are drawn. */
  public ExplorerMode getMode() {
    return mode;
  }

  /** True when the shown mode was chosen in this session, not read from the settings. */
  public boolean isModeChosenByUser() {
    return modeChosenByUser;
  }

  /** Switches the display mode as the user asks: it becomes the stored default. */
  public void setMode(ExplorerMode newMode) {
    Objects.requireNonNull(newMode);
    showPatientList(false);
    modeChosenByUser = true;
    GuiUtils.getUICore()
        .getSystemPreferences()
        .setProperty(DicomExplorerPrefView.EXPLORER_MODE, newMode.getId());
    showMode(newMode);
  }

  /** Forgets the user's choice: back to the mode of the site settings, else the series cards. */
  public void resetMode() {
    showPatientList(false);
    modeChosenByUser = false;
    GuiUtils.getUICore()
        .getSystemPreferences()
        .resetProperty(DicomExplorerPrefView.EXPLORER_MODE, DEFAULT_MODE.getId());
    showMode(readModePreference());
  }

  /** Shows a mode without touching the stored default. */
  private void showMode(ExplorerMode newMode) {
    boolean same = newMode == mode && bodyView.getViewport().getView() != null;
    mode = newMode;
    if (same) {
      return;
    }
    body(newMode); // created on first use, refreshList shows it
    displayModeButton.setToolTipText(
        Bundles.labeled(Messages.getString("DicomExplorer.mode"), newMode.getTitle()));
    refreshList();
    bodyView.revalidate();
    bodyView.repaint();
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
            });
  }

  private void setupPatientListButton() {
    patientListButton.setIcon(ResourceUtil.getIcon(ResourceUtil.OtherIcon.PATIENT, 16, 16));
    patientListButton.setFont(FontItem.SMALL.getFont());
    patientListButton.setFocusable(false);
    patientListButton.setVisible(false);
    patientListButton.putClientProperty(
        FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
    patientListButton.setToolTipText(Messages.getString("DicomExplorer.sel_all_pat"));
    patientListButton.addActionListener(_ -> showPatientList(patientListButton.isSelected()));
    modelPatient.addListDataListener(
        new ListDataListener() {
          @Override
          public void intervalAdded(ListDataEvent e) {
            updatePatientListButton();
          }

          @Override
          public void intervalRemoved(ListDataEvent e) {
            updatePatientListButton();
          }

          @Override
          public void contentsChanged(ListDataEvent e) {
            updatePatientListButton();
          }
        });
  }

  /** The button counts the patients; it is of no use with one. */
  private void updatePatientListButton() {
    int count = modelPatient.getSize();
    patientListButton.setText(String.valueOf(count));
    patientListButton.setVisible(count > 1);
    if (count < 2 && patientListShown) {
      showPatientList(false);
    } else if (count > 1 && patientListWanted) {
      showPatientList(true);
    }
  }

  /** The number of patients the explorer lists. */
  public int getPatientCount() {
    return modelPatient.getSize();
  }

  /** Whether the list of all the patients is shown in place of the selected patient. */
  public boolean isPatientListShown() {
    return patientListShown;
  }

  /**
   * Shows the list of all the patients, or the selected patient again. The list stays until a
   * patient is picked: a viewer that is selected or opened only moves the mark of its patient. With
   * less than two patients, the list waits for the second one. Must run on the EDT.
   */
  public void showPatientList(boolean shown) {
    boolean list = shown && modelPatient.getSize() > 1;
    patientListWanted = shown && !list;
    patientListButton.setSelected(list);
    if (list == patientListShown) {
      return;
    }
    patientListShown = list;
    // The filter, the timeline and the key images belong to one patient
    filterBar.setVisible(!list);
    updateFilterIndicator();
    updateKeyImageButton();
    refreshList();
    if (list) {
      SwingUtilities.invokeLater(patientList::scrollToSelected);
    }
    bodyView.revalidate();
    bodyView.repaint();
  }

  /** Opens a patient as a load does: hung by its protocol or on its first series. */
  void openPatient(MediaSeriesGroup patient) {
    selectPatient(patient); // selects its viewer when it has one
    boolean open =
        GuiUtils.getUICore().getViewerPlugins().stream()
            .anyMatch(p -> patient.equals(p.getGroupID()));
    if (open) {
      return;
    }
    PluginOpeningStrategy strategy = new PluginOpeningStrategy(OpeningViewer.ALL_PATIENTS);
    for (MediaSeriesGroup study : registry.studiesOf(patient)) {
      for (DicomSeries series : registry.seriesOf(study)) {
        if (series.size(null) > 0) {
          strategy.openViewerPlugin(patient, model, series);
        }
      }
    }
    strategy.reset();
  }

  /** Rebuilds the body of the shown mode now. */
  private void refreshList() {
    if (forgetRemovedStudies()) {
      updateFilterIndicator();
    }
    ExplorerBody body = patientListShown ? patientList : bodies.get(mode);
    if (body != null) {
      body.refresh();
      JComponent view = isNothingMatching() ? noMatchPane : body.component();
      if (bodyView.getViewport().getView() != view) {
        bodyView.setViewportView(view);
      }
    }
    refreshStrip();
  }

  /** True when the filter hides every series of the patient: the body would be blank. */
  private boolean isNothingMatching() {
    if (patientListShown || !seriesFilter.hasSeriesCriteria()) {
      return false;
    }
    int[] counts = countSeries();
    return counts[0] == 0 && counts[1] > 0;
  }

  /** Removes every criterion of the filter of the selected patient. */
  private void clearFilter() {
    seriesFilter.clear();
    refreshFilter();
  }

  /** A study removed from the patient must not keep a filter that hides everything else. */
  private boolean forgetRemovedStudies() {
    MediaSeriesGroup patient = getSelectedPatient();
    return patient != null
        && !seriesFilter.getStudies().isEmpty()
        && seriesFilter.retainStudies(StudyContents.studiesOf(model, patient));
  }

  /** Rebuilds the timeline strip, or hides it when it is switched off. */
  private void refreshStrip() {
    if (stripPane == null) {
      return;
    }
    if (isStripShown() && !patientListShown) {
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
    // The studies selected stay: the chips show them and the filter menu changes them
    refreshStrip();
  }

  /** Rebuilds the body of the shown mode once the burst of model events settles. */
  private void scheduleListRefresh() {
    listRefresh.restart();
  }

  /** The protocol that would hang the study and its kept session, null when there is neither. */
  String studyHint(MediaSeriesGroup study) {
    return studyHints.get(study);
  }

  /** The hint of a study was computed: the cards that show it are drawn again. */
  void onStudyHintChanged() {
    ExplorerBody body = bodies.get(mode);
    if (body != null) {
      body.component().repaint();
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

  /** Shows only the series that are not downloaded, or all of them again. */
  void toggleUnfinishedFilter() {
    Set<DownloadState> unfinished =
        EnumSet.of(DownloadState.PENDING, DownloadState.INCOMPLETE, DownloadState.DOWNLOADING);
    SeriesFilter filter = getSeriesFilter();
    filter.setDownloadStates(filter.getDownloadStates().equals(unfinished) ? Set.of() : unfinished);
    refreshFilter();
  }

  // ========== Reverse highlighting ==========

  /**
   * The series the focused object references: framed in the cards, tinted in the list. Set by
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
    bodies.values().forEach(b -> b.component().repaint());
  }

  private static ExplorerMode readModePreference() {
    String value =
        GuiUtils.getUICore()
            .getSystemPreferences()
            .getProperty(DicomExplorerPrefView.EXPLORER_MODE, DEFAULT_MODE.getId());
    ExplorerMode stored = ExplorerMode.fromId(value);
    return stored == null ? DEFAULT_MODE : stored;
  }

  private void setupModeButton() {
    listRefresh.setRepeats(false);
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
            for (ExplorerMode m : ExplorerMode.values()) {
              ((JRadioButtonMenuItem) popup.getComponent(i++)).setSelected(m == mode);
            }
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
    setDockableWidth(mode == ExplorerMode.LIST ? LIST_MIN_WIDTH : computeCardPanelWidth());
  }

  /** Logical width that shows the series cards in two columns beside the vertical scrollbar. */
  private int computeCardPanelWidth() {
    int scrollBar = bodyView.getVerticalScrollBar().getPreferredSize().width;
    return SeriesCardsPane.widthFor(2, getListDensity())
        + (int) Math.ceil(scrollBar / UIScale.getUserScaleFactor());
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
    seriesFilterField.hideArrow();
    seriesFilterField.setFont(FontItem.SMALL_SEMIBOLD.getFont());
    seriesFilterField.putClientProperty(FlatClientProperties.STYLE, "padding: 3,2,3,0"); // NON-NLS
    seriesFilterEditor = (JTextField) seriesFilterField.getEditor().getEditorComponent();
    seriesFilterField.setSearchCallback(_ -> onFilterInput());
    seriesFilterField.addActionListener(_ -> onFilterSelection());
    seriesFilterField.putClientProperty(
        FlatClientProperties.PLACEHOLDER_TEXT, Messages.getString("DicomExplorer.search_series"));
    seriesFilterEditor.addFocusListener(
        new FocusAdapter() {
          @Override
          public void focusGained(FocusEvent e) {
            refreshSuggestions();
          }
        });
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

    setupFacetButton();
  }

  /** The funnel button next to the field: a menu of the facet values with their counts. */
  private void setupFacetButton() {
    facetButton.setIcon(ResourceUtil.getIcon(ResourceUtil.ActionIcon.FILTER));
    facetButton.setFocusable(false);
    facetButton.putClientProperty(
        FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
    facetButton.setToolTipText(Messages.getString("DicomExplorer.filter_button"));
    facetButton.addActionListener(_ -> showFacetMenu());
  }

  /** The values of the filter for the selected patient, counted with the current criteria. */
  FacetCounts getFacetCounts() {
    return FacetCounts.of(model, getSelectedPatient(), seriesFilter::failedFacets);
  }

  private void showFacetMenu() {
    if (getFacetCounts().isEmpty() && !seriesFilter.isActive()) {
      return;
    }
    FacetChipBar.menu(this::getFacetCounts, seriesFilter, this::refreshFilter)
        .show(facetButton, 0, facetButton.getHeight());
  }

  /** Activates the given patient's memorized filter (creating a default one on first visit). */
  private void loadFilterForPatient(MediaSeriesGroup patient) {
    seriesFilter =
        patient == null
            ? new SeriesFilter()
            : filtersByPatient.computeIfAbsent(patient, _ -> new SeriesFilter());
    syncFilterToState(patient);
  }

  /**
   * Shows the text of the active filter in the search field, with the suggestions of the patient.
   */
  private void syncFilterToState(MediaSeriesGroup patient) {
    adjustingFilterUi = true;
    try {
      suggestions = collectSuggestions(patient);
      setFieldItems(suggestions);
      seriesFilterEditor.setText(seriesFilter.getText());
    } finally {
      adjustingFilterUi = false;
    }
    showFilterValueFromStart();
    updateFilterIndicator();
  }

  /**
   * Rebuilds the suggestions when series came after the patient was selected, keeping what the user
   * typed. Called when the field gets the focus and when the suggestions open.
   */
  private void refreshSuggestions() {
    if (adjustingFilterUi || seriesFilterField.isFiltering()) {
      return;
    }
    List<String> current = collectSuggestions(getSelectedPatient());
    if (current.equals(suggestions)) {
      return;
    }
    suggestions = current;
    adjustingFilterUi = true;
    try {
      String text = seriesFilterEditor.getText();
      int caret = seriesFilterEditor.getCaretPosition();
      setFieldItems(suggestions);
      seriesFilterEditor.setText(text);
      seriesFilterEditor.setCaretPosition(Math.min(caret, text.length()));
    } finally {
      adjustingFilterUi = false;
    }
  }

  private void onFilterInput() {
    if (adjustingFilterUi) {
      return;
    }
    seriesFilter.setText(seriesFilterEditor.getText());
    filterDebounce.restart();
  }

  private void onFilterSelection() {
    if (adjustingFilterUi) {
      return;
    }
    onFilterInput();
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

  /** Shows the selected patient with the current filter, then refreshes the indicator. */
  private void applyFilterLayout() {
    selectionList.clear();
    refreshList();
    updateFilterIndicator();
  }

  private void setFieldItems(List<String> items) {
    seriesFilterField.setModel(new DefaultComboBoxModel<>(items.toArray(String[]::new)));
    // Avoid auto-selecting the first suggestion so an empty field shows its placeholder
    seriesFilterField.setSelectedItem(null);
  }

  /** The descriptions of the series and studies of the patient. */
  private List<String> collectSuggestions(MediaSeriesGroup patient) {
    Set<String> values = collectSeriesValues(patient, Tag.SeriesDescription);
    values.addAll(collectStudyValues(patient, Tag.StudyDescription));
    return List.copyOf(values);
  }

  private Set<String> collectSeriesValues(MediaSeriesGroup patient, int tagId) {
    Set<String> values = new TreeSet<>();
    if (patient != null) {
      for (MediaSeriesGroup study : registry.studiesOf(patient)) {
        for (DicomSeries series : registry.seriesOf(study)) {
          String value = TagD.getTagValue(series, tagId, String.class);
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
      for (MediaSeriesGroup study : registry.studiesOf(patient)) {
        String value = TagD.getTagValue(study, tagId, String.class);
        if (StringUtil.hasText(value)) {
          values.add(value);
        }
      }
    }
    return values;
  }

  /** The chips under the field, and on the filter button how many values its menu has checked. */
  private void updateFilterIndicator() {
    if (filterBar == null) {
      return;
    }
    int values = seriesFilter.countMenuValues();
    facetButton.setText(values == 0 ? null : String.valueOf(values));
    facetButton.setSelected(values > 0);
    chipBar.update(seriesFilter, seriesFilter.isActive() ? countSeries() : null);
    if (patientListShown) {
      chipBar.setVisible(false);
    }
    filterBar.revalidate();
    filterBar.repaint();
  }

  /**
   * Re-applies the filter after its facets were changed outside the search field (menu, chips,
   * timeline, command): the field, the body and the indicator are updated. Must run on the EDT.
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
      for (MediaSeriesGroup study : registry.studiesOf(patient)) {
        for (DicomSeries series : registry.seriesOf(study)) {
          total++;
          if (seriesFilter.test(series, study)) {
            matching++;
          }
        }
      }
    }
    return new int[] {matching, total};
  }

  private void setupBodyView() {
    bodyView.setBorder(BorderFactory.createEmptyBorder());
    bodyView.getVerticalScrollBar().setUnitIncrement(16);
    bodyView.setViewportView(body(mode).component());
    bodyView.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED);
    bodyView.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
    buildLayout();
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
        if (followingPatient) {
          changePatient(patient);
        } else {
          selectPatient(patient);
        }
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
      case LOADING_GLOBAL_MSG -> downloadsChanged();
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

      MediaSeriesGroup followed = patient;
      followPatient(() -> modelPatient.setSelectedItem(followed));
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
        registry.removePatient(group);
      } else if (group.getTagID().equals(DicomModel.study.tagElement())) {
        registry.removeStudy(group);
      } else if (group.getTagID().equals(DicomModel.series.tagElement())) {
        registry.removeSeries(group);
      }
      // a series that left the model is no longer selected: a menu or a key would act on it
      selectionList.removeIf(s -> leavesWith(group, s));
      // nor kept as a part of a split series, which would hold its images for good
      splitSeriesManager.forget(s -> leavesWith(group, s));
      studyHints.prune();
    }
  }

  /**
   * Whether a series is gone with the removed node. The removal of a patient or a study is
   * announced before the node leaves the model, so the series under it are still found there.
   */
  private boolean leavesWith(MediaSeriesGroup removed, MediaSeriesGroup series) {
    MediaSeriesGroup study = model.getParent(series, DicomModel.study);
    return series == removed
        || study == null
        || study == removed
        || model.getParent(series, DicomModel.patient) == removed;
  }

  private void handleUpdateEvent(ObservableEvent event) {
    scheduleListRefresh();
    Object newVal = event.getNewValue();
    if (newVal instanceof DicomSeries series) {
      updateSplitSeries(series);
    }
  }

  /**
   * Refreshes the captions and the hint of the study once the metadata of the first downloaded
   * image has been applied (e.g. DICOMDIR or manifest without Series Description).
   */
  private void handleUpdateParentEvent(Object newVal) {
    scheduleListRefresh();
    if (newVal instanceof DicomSeries series) {
      MediaSeriesGroup study = registry.studyOf(series);
      if (registry.containsStudy(study)) {
        // The metadata of the first image changes the features the protocols match on
        studyHints.refresh(study);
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

  /** Runs a change of the patient selector that must not leave the list of the patients. */
  private void followPatient(Runnable change) {
    followingPatient = true;
    try {
      change.run();
    } finally {
      followingPatient = false;
    }
  }

  /** Shows a patient, in place of the list of the patients when it is shown. */
  public void selectPatient(MediaSeriesGroup patient) {
    showPatientList(false);
    changePatient(patient);
  }

  /** Updates the selected patient through the manager. */
  private void changePatient(MediaSeriesGroup patient) {
    if (!patientSelectionManager.isCurrentPatient(patient)) {
      patientSelectionManager.setCurrentPatient(patient);
      updatePatientComboBoxSelection(patient);
      onPatientChanged(patient);
    }
  }

  private void onPatientChanged(MediaSeriesGroup patient) {
    loadFilterForPatient(patient);
    applyFilterLayout();
    updateKeyImageButton();
    // Send message for selecting related plug-ins window
    model.firePropertyChange(
        new ObservableEvent(ObservableEvent.BasicAction.SELECT, model, null, patient));
  }

  private void updateKeyImageButton() {
    MediaSeriesGroup patient = getSelectedPatient();
    koOpen.setVisible(
        !patientListShown
            && patient != null
            && HiddenSeriesManager.hasHiddenSpecialElements(KOSpecialElement.class, patient));
  }

  /** Gets the currently selected patient. */
  public MediaSeriesGroupNode getSelectedPatient() {
    return (MediaSeriesGroupNode) patientSelectionManager.getCurrentPatient().orElse(null);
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
    MediaSeriesGroup patient = registry.patientOf(registry.studyOf(series));
    if (patient == null) {
      LOGGER.warn("No patient found for series: {}", series);
      return;
    }

    if (modelPatient.getIndexOf(patient) < 0) {
      modelPatient.addElement(patient);
      if (modelPatient.getSize() == 1) {
        followPatient(() -> modelPatient.setSelectedItem(patient));
      }
    }

    SeriesThumbnails.ensure(series, model);
    if (registry.add(series) && isSelectedPatient(patient)) {
      // a study that arrives is shown; what the reader selected in the other studies stays so
      refreshList();
      updateFilterIndicator();
    }
  }

  /** The series of the selected patient the filter lets through, in the order they are shown. */
  List<DicomSeries> visibleSeries() {
    ExplorerBody body = patientListShown ? patientList : bodies.get(mode);
    if (body != null) {
      // not the registry: a folded study, or a study beside the opened one, shows no series
      return body.shownSeries();
    }
    List<DicomSeries> visible = new ArrayList<>();
    for (MediaSeriesGroup study : registry.studiesOf(getSelectedPatient())) {
      for (DicomSeries series : registry.seriesOf(study)) {
        if (seriesFilter.test(series, study)) {
          visible.add(series);
        }
      }
    }
    return visible;
  }

  private void updateRemovedPatient(MediaSeriesGroup patient) {
    SwingUtilities.invokeLater(
        () -> {
          followPatient(() -> modelPatient.removeElement(patient));
          filtersByPatient.remove(patient);
          if (modelPatient.getSize() == 0) {
            koOpen.setVisible(false);
            resetFilter();
            selectionList.clear();
            // No patient left to select: the body must not keep its series
            patientSelectionManager.clearCurrentPatient();
          }
          refreshList();
        });
  }

  private void resetFilter() {
    filtersByPatient.clear();
    seriesFilter = new SeriesFilter();
    syncFilterToState(null);
  }

  private void handleSeriesReplacement(DicomSeries oldSeries, DicomSeries newSeries) {
    // Mark old series for replacement. A merge tells the series that received the others as
    // both: it replaces nothing, and marked it would be shown as part -1
    if (oldSeries != newSeries) {
      splitSeriesManager.markSeriesAsReplacement(oldSeries);
    }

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

  // ========== Identity Masking ==========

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

  /** Re-resolves every cached identity label after {@link IdentityMask} session masking changed. */
  public void refreshIdentityLabels() {
    refreshList();
    refreshComboEditor(patientCombobox);
    showSelectedPatientFromStart();
    // The chips of the studies are cached labels
    updateFilterIndicator();
  }

  /**
   * The drop-down list renders items on demand, but an editable combo keeps the label of the
   * selected item as text in its editor: re-setting the item is what rebuilds it.
   */
  private static void refreshComboEditor(JComboBox<?> combo) {
    combo.getEditor().setItem(combo.getSelectedItem());
    combo.repaint();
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
      for (MediaSeriesGroup study : registry.studiesOf(registry.patientOf(studyGroup))) {
        List<DicomSeries> seriesList = registry.seriesOf(study);
        if (!seriesList.isEmpty()) {
          return position == ListPosition.LAST ? seriesList.getLast() : seriesList.getFirst();
        }
      }
    } else {
      return getSeriesFromList(studyGroup, series, position);
    }
    return null;
  }

  private MediaSeriesGroup getSeriesFromList(
      MediaSeriesGroup studyGroup, MediaSeriesGroup series, ListPosition position) {
    List<DicomSeries> seriesList = registry.seriesOf(studyGroup);
    if (!seriesList.isEmpty()) {
      if (series == null) {
        if (position == ListPosition.LAST) {
          return seriesList.getLast();
        } else {
          return seriesList.getFirst();
        }
      }

      int index = 0;
      if (position == ListPosition.LAST) {
        index = seriesList.size() - 1;
      } else if (position == ListPosition.PREVIOUS) {
        index = indexIn(seriesList, series) - 1;
      } else if (position == ListPosition.NEXT) {
        index = indexIn(seriesList, series) + 1;
      }

      if (index >= 0 && index < seriesList.size()) {
        return seriesList.get(index);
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
    MediaSeriesGroup patientGroup = registry.patientOf(studyGroup);
    if (patientGroup == null || studyGroup == null) {
      return getFirstStudy(patientGroup);
    }

    List<MediaSeriesGroup> studies = registry.studiesOf(patientGroup);
    if (!studies.isEmpty()) {
      int index = 0;
      if (position == ListPosition.LAST) {
        index = studies.size() - 1;
      } else if (position == ListPosition.PREVIOUS) {
        index = indexIn(studies, studyGroup) - 1;
      } else if (position == ListPosition.NEXT) {
        index = indexIn(studies, studyGroup) + 1;
      }

      if (index >= 0 && index < studies.size()) {
        return studies.get(index);
      }
    }
    return null;
  }

  private MediaSeriesGroup getFirstStudy(MediaSeriesGroup patient) {
    List<MediaSeriesGroup> studies = registry.studiesOf(patient);
    return studies.isEmpty() ? null : studies.getFirst();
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

  private static int indexIn(List<? extends MediaSeriesGroup> groups, MediaSeriesGroup group) {
    return Math.max(0, groups.indexOf(group));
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

  /**
   * Shows what a load could not do at the bottom of the explorer.
   *
   * @return false when the explorer is not on the screen: the user would not see it
   */
  public boolean showProblem(LoadProblem problem) {
    if (!loadingPanel.isShowing()) {
      return false;
    }
    loadingPanel.addProblem(problem);
    revalidate();
    return true;
  }

  private void downloadsChanged() {
    loadingPanel.refreshDownloads();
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
      updateKeyImageButton();
      // Every study of the patient is complete now: the hint names the protocol that would hang it
      registry.studiesOf(patient).forEach(studyHints::refresh);
    }
    scheduleListRefresh();
  }

  // ========== Public API ==========

  /** Stops the listener following the DICOM model, when the DICOM explorer is there. */
  public static void removeModelListener(PropertyChangeListener listener) {
    DataExplorerView dicomView = GuiUtils.getUICore().getExplorerPlugin(NAME);
    if (dicomView != null) {
      dicomView.getDataExplorerModel().removePropertyChangeListener(listener);
    }
  }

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
        actions.add(NewObjectsSend.buildAction(model));
      }
    }
    if (GuiUtils.getUICore()
        .getSystemPreferences()
        .getBooleanProperty(DicomExportFactory.ANNOTATIONS_FEATURE, false)) {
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
   * Scrolls the explorer to the series and selects it, in the mode shown (its study group
   * unfolded). Selects the patient first. Returns false when the filter hides the series, which is
   * left as it is.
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
    selectPatient(patient);
    if (!seriesFilter.test(series, study)) {
      return false;
    }
    selectionList.clear();
    selectionList.add(series);
    body(mode).reveal(series);
    return true;
  }

  public SeriesSelectionModel getSelectionList() {
    return selectionList;
  }

  public DicomTaskManager getTaskManager() {
    return taskManager;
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
        followView(pane.getSeries());
      }
    }
  }

  /** Scrolls the shown mode to the series of the view just selected; the selection stays. */
  void followView(MediaSeries<?> viewed) {
    if (viewed instanceof DicomSeries series
        && !selectionList.isOpeningSeries()
        && !patientListShown
        && registry.containsSeries(getSelectedPatient(), series)) {
      body(mode).scrollTo(series);
    }
  }

  // ========== Cleanup ==========

  @Override
  public void dispose() {
    IdentityMask.removeChangeListener(maskListener);
    listRefresh.stop();
    bodies.values().forEach(ExplorerBody::dispose);
    patientList.dispose();
    if (onePatientGuard != null) {
      onePatientGuard.dispose();
    }
    if (model != null) {
      model.removePropertyChangeListener(this);
    }

    if (taskManager != null) {
      taskManager.shutdown();
    }
    if (registry != null) {
      registry.clear();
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
