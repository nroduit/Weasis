/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.viewer2d.mpr;

import jakarta.json.JsonObject;
import java.awt.Dimension;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.prefs.Preferences;
import javax.swing.Action;
import javax.swing.JComponent;
import javax.swing.JMenu;
import javax.swing.JProgressBar;
import javax.swing.JSeparator;
import javax.swing.SwingUtilities;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.explorer.ObservableEvent;
import org.weasis.core.api.gui.Insertable.Type;
import org.weasis.core.api.gui.InsertableUtil;
import org.weasis.core.api.gui.layout.MergedCellsBuilder;
import org.weasis.core.api.gui.layout.MigCell;
import org.weasis.core.api.gui.layout.MigLayoutModel;
import org.weasis.core.api.gui.util.ActionW;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.gui.util.WinUtil;
import org.weasis.core.api.image.cv.CvUtil;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.MediaSeriesGroupNode;
import org.weasis.core.api.media.data.Series;
import org.weasis.core.api.service.BundlePreferences;
import org.weasis.core.api.setting.CoreSettings;
import org.weasis.core.api.setting.Settings;
import org.weasis.core.api.util.Bundles;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.core.api.util.ResourceMonitor;
import org.weasis.core.api.util.ResourceUtil;
import org.weasis.core.api.util.ResourceUtil.ActionIcon;
import org.weasis.core.api.util.ResourceUtil.OtherIcon;
import org.weasis.core.ui.editor.OpenTracker;
import org.weasis.core.ui.editor.PromptPolicy;
import org.weasis.core.ui.editor.SeriesResolver;
import org.weasis.core.ui.editor.SeriesViewerUI;
import org.weasis.core.ui.editor.image.DefaultView2d;
import org.weasis.core.ui.editor.image.MeasureToolBar;
import org.weasis.core.ui.editor.image.RotationToolBar;
import org.weasis.core.ui.editor.image.SynchData;
import org.weasis.core.ui.editor.image.SynchView;
import org.weasis.core.ui.editor.image.ViewButton;
import org.weasis.core.ui.editor.image.ViewCanvas;
import org.weasis.core.ui.editor.image.ViewerToolBar;
import org.weasis.core.ui.editor.image.ZoomToolBar;
import org.weasis.core.ui.model.graphic.Graphic;
import org.weasis.core.ui.model.graphic.imp.line.PolylineGraphic;
import org.weasis.core.ui.util.ColorLayerUI;
import org.weasis.core.ui.util.DefaultAction;
import org.weasis.core.ui.util.PrintDialog;
import org.weasis.core.ui.util.Toolbar;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.ObjectDescriptor;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.TagD.Level;
import org.weasis.dicom.codec.TimeAxis;
import org.weasis.dicom.codec.VolumetricPrSpecialElement;
import org.weasis.dicom.codec.geometry.ImageOrientation;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.DicomViewerPlugin;
import org.weasis.dicom.explorer.VolumeDrawings;
import org.weasis.dicom.explorer.VolumetricPrTarget;
import org.weasis.dicom.explorer.print.DicomPrintDestination;
import org.weasis.dicom.viewer2d.Basic3DToolBar;
import org.weasis.dicom.viewer2d.EventManager;
import org.weasis.dicom.viewer2d.LutToolBar;
import org.weasis.dicom.viewer2d.Messages;
import org.weasis.dicom.viewer2d.ResetTools;
import org.weasis.dicom.viewer2d.View2dContainer;
import org.weasis.dicom.viewer2d.View2dFactory;
import org.weasis.dicom.viewer2d.fusion.FusionController;
import org.weasis.dicom.viewer2d.fusion.FusionState;
import org.weasis.dicom.viewer2d.mip.SlabEditor;
import org.weasis.dicom.viewer2d.mpr.MprView.Plane;
import org.weasis.dicom.viewer2d.mpr.cmpr.CrossSectionParams;
import org.weasis.dicom.viewer2d.mpr.cmpr.CurvedMprBuilder;
import org.weasis.dicom.viewer2d.mpr.cmpr.CurvedMprView;

public class MprContainer extends DicomViewerPlugin
    implements PropertyChangeListener,
        VolumeProvider,
        VolumeDrawings,
        VolumetricPrTarget,
        org.weasis.dicom.codec.PatientPositionTarget {
  private static final Logger LOGGER = LoggerFactory.getLogger(MprContainer.class);

  static SynchView defaultMpr;

  static {
    HashMap<String, Boolean> actions = new HashMap<>();
    actions.put(ActionW.SCROLL_SERIES.cmd(), true);
    actions.put(ActionW.RESET.cmd(), true);
    actions.put(ActionW.ZOOM.cmd(), true);
    actions.put(ActionW.WINDOW.cmd(), true);
    actions.put(ActionW.LEVEL.cmd(), true);
    actions.put(ActionW.PRESET.cmd(), true);
    actions.put(ActionW.LUT_SHAPE.cmd(), true);
    actions.put(ActionW.LUT.cmd(), true);
    actions.put(ActionW.INVERT_LUT.cmd(), true);
    actions.put(ActionW.FILTER.cmd(), true);
    defaultMpr =
        new SynchView(
            Messages.getString("mpr.synchronisation"),
            "mpr", // NON-NLS
            SynchData.Mode.STACK,
            true,
            ActionIcon.TILE,
            actions);
  }

  public static final MigLayoutModel view1 =
      new MergedCellsBuilder(
              2,
              2,
              "mpr1", // NON-NLS
              Messages.getString("MprContainer.left_merged"),
              MprView.class.getName())
          .addMergedCell(0, 0, 1, 2)
          .addCell(0, 1)
          .addCell(1, 1)
          .build();
  protected static final MigLayoutModel view2 =
      new MergedCellsBuilder(
              2,
              2,
              "mpr2", // NON-NLS
              Messages.getString("MprContainer.right_merged"),
              MprView.class.getName())
          .addCell(0, 0)
          .addMergedCell(0, 1, 1, 2)
          .addCell(1, 0)
          .build();
  protected static final MigLayoutModel view3 =
      new MergedCellsBuilder(
              2,
              2,
              "mpr3", // NON-NLS
              Messages.getString("MprContainer.top_merged"),
              MprView.class.getName())
          .addMergedCell(0, 0, 2, 1)
          .addCell(1, 0)
          .addCell(1, 1)
          .build();
  public static final MigLayoutModel view4 =
      new MergedCellsBuilder(
              2,
              2,
              "mpr4", // NON-NLS
              Messages.getString("MprContainer.bottom_merged"),
              MprView.class.getName())
          .addCell(0, 0)
          .addCell(0, 1)
          .addMergedCell(1, 0, 2, 1)
          .build();
  protected static final MigLayoutModel view5 =
      new MigLayoutModel(
          "mpr5", Messages.getString("MprContainer.horizontal"), 1, 3, MprView.class.getName());
  public static final MigLayoutModel VIEWS_2x2_mpr =
      new MigLayoutModel(
          "mpr2x2_vr", // NON-NLS
          Bundles.format(F_VIEWS, "2x2"), // NON-NLS
          2,
          2,
          MprView.class.getName());

  public static final List<MigLayoutModel> LAYOUT_LIST = List.of(view1, view2, view3, view4, view5);

  /**
   * Layout used to display the three MPR views together with a curved-MPR panoramic view. The
   * curved cell is empty until a polyline is drawn on one of the MPR views and "Generate Curved
   * MPR" is triggered; {@link #openCurvedMpr} also switches to this layout automatically.
   */
  public static final MigLayoutModel mprWithCurved = buildMprWithCurvedLayout();

  private static MigLayoutModel buildMprWithCurvedLayout() {
    String mprClass = MprView.class.getName();
    String curvedClass = CurvedMprView.class.getName();
    List<MigCell> cells =
        List.of(
            new MigCell(0, mprClass, "grow", 0, 0, 1, 1), // AXIAL
            new MigCell(1, mprClass, "grow", 1, 0, 1, 1), // CORONAL
            new MigCell(2, mprClass, "newline, grow", 0, 1, 1, 1), // SAGITTAL
            new MigCell(3, curvedClass, "grow", 1, 1, 1, 1)); // CURVED
    return new MigLayoutModel(
        "mpr-curved",
        Messages.getString("MprContainer.curved"),
        "wrap 2, ins 0, gap " + MigLayoutModel.DEFAULT_INTERCELL_GAP,
        "[grow,fill][grow,fill]",
        "[grow,fill][grow,fill]",
        cells);
  }

  public static final SeriesViewerUI UI =
      new SeriesViewerUI(MprContainer.class, null, View2dContainer.UI.tools, null);
  private MprController mprController;

  private Thread process;
  private FusionState inheritedFusion;
  private final OpenTracker build = new OpenTracker();

  private MediaSeries<DicomImageElement> source;

  /** The time axis of the dynamic series the source is a phase of, null for a plain series. */
  private TimeAxis timeAxis;

  private int phase;

  private javax.swing.Timer phasePlayer;

  /** The phase whose volume is being fetched, 0 when none is; event thread only. */
  private int wantedPhase;

  /** Set once the viewer is closed, so that a volume arriving afterwards is given back. */
  private volatile boolean closed;

  private VolumetricPrSpecialElement shownPresentation;
  private MprPresentations.Applied applied;
  private MprState beforePresentation;
  private final Set<String> presentationDrawings = new LinkedHashSet<>();

  public MprContainer() {
    this(VIEWS_1x1, null);
  }

  public MprContainer(MigLayoutModel layoutModel, String uid) {
    super(
        EventManager.getInstance(),
        layoutModel,
        uid,
        MprFactory.NAME,
        ResourceUtil.getIcon(OtherIcon.VIEW_3D),
        null);
    if (!UI.init.getAndSet(true)) {
      List<Toolbar> toolBars = UI.toolBars;

      // Add standard toolbars
      // WProperties props = (WProperties) GuiUtils.getUICore().getSystemPreferences().clone();
      // props.putBooleanProperty("weasis.toolbar.synch.button", false);

      EventManager evtMg = EventManager.getInstance();
      Optional<Toolbar> viewBar =
          View2dContainer.UI.toolBars.stream().filter(ViewerToolBar.class::isInstance).findFirst();
      viewBar.ifPresent(toolBars::add);
      toolBars.add(new MeasureToolBar(evtMg, 11));
      toolBars.add(new ZoomToolBar(evtMg, 20, true));
      toolBars.add(new RotationToolBar(evtMg, 30));
      toolBars.add(new LutToolBar(evtMg, 40));
      toolBars.add(new Basic3DToolBar(50));

      String plugInId = GuiUtils.getUICore().getPluginManager().getPluginId(this.getClass());
      Preferences prefs = BundlePreferences.getDefaultPreferences(plugInId);
      if (prefs != null) {
        String className = this.getClass().getSimpleName().toLowerCase();
        InsertableUtil.applyPreferences(toolBars, prefs, plugInId, className, Type.TOOLBAR);
      }
    }
  }

  @Override
  public void setSelectedImagePaneFromFocus(ViewCanvas<DicomImageElement> defaultView2d) {
    setSelectedImagePane(defaultView2d);
  }

  @Override
  public JMenu fillSelectedPluginMenu(JMenu menuRoot) {
    if (menuRoot != null) {
      menuRoot.removeAll();

      if (eventManager instanceof EventManager manager) {

        int count = menuRoot.getItemCount();

        GuiUtils.addItemToMenu(menuRoot, manager.getPresetMenu("weasis.pluginMenu.presets"));
        GuiUtils.addItemToMenu(menuRoot, manager.getLutShapeMenu("weasis.pluginMenu.lutShape"));
        GuiUtils.addItemToMenu(menuRoot, manager.getLutMenu("weasis.pluginMenu.lut"));
        GuiUtils.addItemToMenu(menuRoot, manager.getLutInverseMenu("weasis.pluginMenu.invertLut"));
        GuiUtils.addItemToMenu(menuRoot, manager.getFilterMenu("weasis.pluginMenu.filter"));

        if (count < menuRoot.getItemCount()) {
          menuRoot.add(new JSeparator());
          count = menuRoot.getItemCount();
        }

        GuiUtils.addItemToMenu(menuRoot, manager.getZoomMenu("weasis.pluginMenu.zoom"));
        GuiUtils.addItemToMenu(
            menuRoot, manager.getOrientationMenu("weasis.pluginMenu.orientation"));
        // As in the context menu of an MPR view: the slab of the selected view and the settings
        // of the MPR; the editor of the slab opens in the middle of that view
        MprView mprView = getSelectedViewCanvas() instanceof MprView v ? v : null;
        if (mprView != null) {
          GuiUtils.addItemToMenu(
              menuRoot,
              SlabEditor.menu(mprView, mprView, mprView.getWidth() / 2, mprView.getHeight() / 2));
          menuRoot.add(mprView.buildMprMenu());
        }

        if (count < menuRoot.getItemCount()) {
          menuRoot.add(new JSeparator());
          count = menuRoot.getItemCount();
        }

        menuRoot.add(manager.getResetMenu("weasis.pluginMenu.reset"));
      }
    }
    return menuRoot;
  }

  @Override
  public SeriesViewerUI getSeriesViewerUI() {
    return View2dContainer.UI;
  }

  @Override
  protected synchronized void setLayoutModel(MigLayoutModel layoutModel) {
    super.setLayoutModel(layoutModel);
    if (eventManager instanceof EventManager manager) {
      // Force to refresh view with ZoomType.CURRENT
      manager.reset(ResetTools.ZOOM);
    }
  }

  private synchronized void stopCurrentProcess() {
    if (process != null) {
      final Thread t = process;
      process = null;
      t.interrupt();
      build.fail(new CancellationException("MPR build stopped"));
    }
  }

  /** How the build settles its questions; {@link PromptPolicy#ASK} shows the dialogs. */
  public void setPromptPolicy(PromptPolicy policy) {
    build.setPromptPolicy(policy);
  }

  public PromptPolicy getPromptPolicy() {
    return build.promptPolicy();
  }

  /** Records a question raised by the build, whether it was asked or settled by the policy. */
  public void addBuildWarning(String message) {
    build.addWarning(message);
  }

  @Override
  public CompletableFuture<Void> whenReady() {
    return build.whenReady();
  }

  @Override
  public Map<String, Object> openReport() {
    Volume<?, ?> volume = mprController == null ? null : mprController.getVolume();
    return build.report(volume == null ? null : !volume.isBasic());
  }

  /** The base state with the source series instead of the generated planes, plus the MPR part. */
  @Override
  public JsonObject saveState() {
    JsonObject state =
        MprState.capture(this).writeTo(JsonUtil.createObjectBuilder(super.saveState())).build();
    TimeAxis axis = timeAxis;
    if (axis == null || phase < 1) {
      return state;
    }
    // a phase is a transient series: the dynamic series is kept, with the phase beside it
    return JsonUtil.createObjectBuilder(state)
        .add("series", JsonUtil.createArrayBuilder().add(TimeAxis.uidOf(axis.series()))) // NON-NLS
        .add("phase", phase) // NON-NLS
        .build();
  }

  /**
   * Builds the volume again from the source series and, once it is ready, drives the crosshair, the
   * rotation, the MIP mode and the planes to the saved state.
   */
  @Override
  public boolean restoreState(JsonObject state, SeriesResolver resolver) {
    MprState mpr = MprState.fromJson(state);
    if (mpr.series() == null) {
      return false;
    }
    MediaSeries<DicomImageElement> source =
        resolver.resolve(mpr.series()).filter(MediaSeries::isSuitableFor3d).stream()
            .map(s -> (MediaSeries<DicomImageElement>) s)
            .findFirst()
            .orElse(null);
    if (source == null) {
      return false;
    }
    findLayout(mpr.grid()).ifPresent(this::setLayoutModel);
    int kept = state.getInt("phase", 0); // NON-NLS
    TimeAxis axis = kept > 0 && TimeAxis.phaseOf(source).isEmpty() ? TimeAxis.of(source) : null;
    addSeries(
        axis != null && axis.isNavigable()
            ? axis.phase(Math.clamp(kept, 1, axis.size())).series()
            : source);
    whenReady()
        .thenRun(
            () ->
                GuiExecutor.execute(
                    () -> {
                      try {
                        mpr.applyTo(this);
                      } catch (RuntimeException e) {
                        LOGGER.warn("Cannot apply the MPR state", e);
                      }
                    }));
    return true;
  }

  // ---- drawings of the volume ----------------------------------------------------------------

  /** Named by the series: the images of the planes have a new identifier each time. */
  @Override
  public Optional<String> getDrawingsKey() {
    Volume<?, ?> volume = mprController == null ? null : mprController.getVolume();
    if (source == null || (volume != null && volume.isBasic())) {
      return Optional.empty();
    }
    Object id = source.getTagValue(source.getTagID());
    return Optional.ofNullable(id).map(v -> "mpr:" + v); // NON-NLS
  }

  @Override
  public Optional<String> getDrawings() {
    List<Graphic> drawings = collectDrawings();
    return drawings.isEmpty()
        ? Optional.empty()
        : Optional.ofNullable(MprGraphicStore.toXml(drawings));
  }

  /** The drawings of the volume, with the ones the views show now. */
  List<Graphic> collectDrawings() {
    MprGraphicStore store = getMprController().getGraphicStore();
    if (mprController.getVolume() != null) {
      for (MprView view : mprController.getMprViews()) {
        if (view != null) {
          store.adopt(view.getGraphicManager());
        }
      }
    }
    return store.graphics();
  }

  @Override
  public void restoreDrawings(String xml) {
    whenReady()
        .thenRun(
            () ->
                GuiExecutor.execute(
                    () -> {
                      MprGraphicStore store = getMprController().getGraphicStore();
                      collectDrawings();
                      store.clear();
                      MprGraphicStore.fromXml(xml).forEach(store::adopt);
                      rebuildDrawings();
                    }));
  }

  /** Shows in every plane what the volume holds. */
  void rebuildDrawings() {
    for (Plane plane : Plane.values()) {
      MprAxis axis = getMprController().getMprAxis(plane);
      if (axis != null) {
        axis.rebuildGraphics();
      }
    }
    repaint();
  }

  // ---- presentation states -------------------------------------------------------------------

  @Override
  public boolean showsVolumeOf(DicomSeries series) {
    return series != null && source == series;
  }

  @Override
  public void showVolumetricPr(VolumetricPrSpecialElement state) {
    whenReady()
        .thenRun(
            () ->
                GuiExecutor.execute(
                    () -> {
                      try {
                        applyPresentation(state);
                      } catch (RuntimeException e) {
                        MprPresentationMenu.showError(this, e);
                      }
                    }));
  }

  /** Goes to the views of a state; on the event dispatch thread, once the volume is built. */
  MprPresentations.Applied applyPresentation(VolumetricPrSpecialElement state) {
    MprState before = beforePresentation == null ? MprState.capture(this) : beforePresentation;
    applied = MprPresentations.apply(this, state);
    shownPresentation = state;
    beforePresentation = before;
    presentationDrawings.addAll(applied.drawings());
    refreshPresentationButtons();
    return applied;
  }

  /** Goes back to what was shown before a state, without the drawings it brought. */
  void leavePresentation() {
    if (beforePresentation == null) {
      return;
    }
    MprGraphicStore store = getMprController().getGraphicStore();
    collectDrawings().stream()
        .filter(g -> presentationDrawings.contains(g.getUuid()))
        .forEach(store::remove);
    rebuildDrawings();
    beforePresentation.applyTo(this);
    forgetPresentation();
  }

  private void forgetPresentation() {
    shownPresentation = null;
    applied = null;
    beforePresentation = null;
    presentationDrawings.clear();
  }

  List<VolumetricPrSpecialElement> savePresentation(String name, Collection<Plane> planes) {
    List<VolumetricPrSpecialElement> saved = MprPresentations.save(this, name, planes);
    refreshPresentationButtons();
    return saved;
  }

  /** The state the user went to last, null for none; the views may have moved since. */
  VolumetricPrSpecialElement getShownPresentation() {
    return shownPresentation;
  }

  MprPresentations.Applied getAppliedPresentation() {
    return applied;
  }

  /** The state asked for when the viewer was opened from the explorer, once. */
  private void showRequestedPresentation() {
    if (source instanceof MediaSeriesGroupNode node
        && node.getTagValue(ObjectDescriptor.REQUESTED_OBJECT)
            instanceof VolumetricPrSpecialElement state) {
      node.removeTag(ObjectDescriptor.REQUESTED_OBJECT);
      showVolumetricPr(state);
    }
  }

  private void refreshPresentationButtons() {
    for (Plane plane : Plane.values()) {
      MprView view = getMprView(plane);
      if (view != null) {
        view.getViewButtons()
            .removeIf(b -> b != null && MprPresentationMenu.BUTTON.equals(b.getName()));
        ViewButton button = MprPresentationMenu.button(this);
        if (button != null) {
          view.getViewButtons().add(button);
        }
        view.repaint();
      }
    }
  }

  @Override
  public void close() {
    closed = true;
    playPhases(false);
    stopCurrentProcess();
    if (mprController != null) {
      mprController.dispose();
    }
    MprFactory.closeSeriesViewer(this);
    super.close();
  }

  @Override
  public void propertyChange(PropertyChangeEvent evt) {
    if (evt instanceof ObservableEvent event) {
      ObservableEvent.BasicAction action = event.getActionCommand();
      Object newVal = event.getNewValue();
      if (ObservableEvent.BasicAction.REMOVE.equals(action)) {
        if (newVal instanceof MediaSeriesGroup group) {
          // Patient Group
          if (TagD.getUID(Level.PATIENT).equals(group.getTagID())) {
            if (group.equals(getGroupID())) {
              // Close the content of the plug-in
              close();
              handleFocusAfterClosing();
            }
          }
          // Study Group
          else if (TagD.getUID(Level.STUDY).equals(group.getTagID())) {
            if (event.getSource() instanceof DicomModel model) {
              for (ViewCanvas<DicomImageElement> v : cellManager) {
                if (group.equals(model.getParent(v.getSeries(), DicomModel.study))) {
                  v.setSeries(null);
                  if (closeIfNoContent()) {
                    return;
                  }
                }
              }
            }
          }
          // Series Group
          else if (TagD.getUID(Level.SERIES).equals(group.getTagID())) {
            for (ViewCanvas<DicomImageElement> v : cellManager) {
              if (newVal.equals(v.getSeries())) {
                v.setSeries(null);
                if (closeIfNoContent()) {
                  return;
                }
              }
            }
          }
        }
      } else if (ObservableEvent.BasicAction.UPDATE.equals(action)) {
        // sent once a presentation state has joined its series
        if (newVal instanceof VolumetricPrSpecialElement
            || (newVal instanceof DicomSeries series
                && DicomModel.getFirstSpecialElement(series, VolumetricPrSpecialElement.class)
                    != null)) {
          GuiExecutor.execute(this::refreshPresentationButtons);
        }
      } else if (ObservableEvent.BasicAction.REPLACE.equals(action)) {
        if (newVal instanceof Series series) {
          for (ViewCanvas<DicomImageElement> v : cellManager) {
            MediaSeries<DicomImageElement> s = v.getSeries();
            if (series.equals(s)) {
              // It will reset MIP view
              v.setSeries(series, null);
            }
          }
        }
      }
    }
  }

  @Override
  public int getViewTypeNumber(MigLayoutModel layout, Class<?> defaultClass) {
    return View2dFactory.getViewTypeNumber(layout, defaultClass);
  }

  @Override
  public boolean isViewType(Class<?> defaultClass, String type) {
    if (defaultClass != null) {
      try {
        Class<?> clazz = Class.forName(type);
        return defaultClass.isAssignableFrom(clazz);
      } catch (Exception e) {
        LOGGER.error("Checking view type", e);
      }
    }
    return false;
  }

  /**
   * Moves the crosshair to a position of the patient (LPS, mm) when it lies inside the volume of
   * this patient; the three planes follow.
   */
  @Override
  public boolean showPatientPosition(String patientPseudoUID, double x, double y, double z) {
    Volume<?, ?> volume = mprController == null ? null : mprController.getVolume();
    if (volume == null || volume.getStack() == null) {
      return false;
    }
    String own = DicomModel.getPatientPseudoUID(volume.getStack().getSeries());
    if (patientPseudoUID != null && own != null && !patientPseudoUID.equals(own)) {
      return false;
    }
    org.joml.Vector3d voxel;
    try {
      voxel = volume.lpsToVoxel(new org.joml.Vector3d(x, y, z), new org.joml.Vector3d());
    } catch (UnsupportedOperationException e) {
      return false; // a volume kept in its acquisition grid has no closed mapping
    }
    org.joml.Vector3i size = volume.getSize();
    org.joml.Vector3i target =
        new org.joml.Vector3i(
            (int) Math.round(voxel.x), (int) Math.round(voxel.y), (int) Math.round(voxel.z));
    if (target.x < 0
        || target.y < 0
        || target.z < 0
        || target.x >= size.x
        || target.y >= size.y
        || target.z >= size.z) {
      return false;
    }
    mprController.setCrossHairAtVoxel(target);
    return true;
  }

  public MprController getMprController() {
    if (mprController == null) {
      mprController = new MprController();
    }
    return mprController;
  }

  /**
   * Delegates to the {@link MprController} to find a volume whose {@link OriginalStack} matches the
   * given one.
   *
   * @param originalStack the stack to match; must not be {@code null}
   * @return the matching volume, or {@code null}
   */
  @Override
  public Volume<?, ?> getVolumeForStack(OriginalStack originalStack) {
    return getMprController().getVolumeForStack(originalStack);
  }

  @Override
  public DefaultView2d<DicomImageElement> createDefaultView(String classType) {
    if (CurvedMprView.class.getName().equals(classType)) {
      return new CurvedMprView(eventManager);
    }
    return new MprView(eventManager, getMprController());
  }

  @Override
  public JComponent createComponent(String clazz) {
    if (isViewType(DefaultView2d.class, clazz)) {
      return createDefaultView(clazz);
    }

    try {
      // FIXME use classloader.loadClass or injection
      return buildInstance(Class.forName(clazz));

    } catch (Exception e) {
      LOGGER.error("Cannot create {}", clazz, e);
    }
    return null;
  }

  @Override
  public Class<?> getSeriesViewerClass() {
    return MprView.class;
  }

  @Override
  public boolean supportsViewportPanes() {
    // MPR views are fixed orthogonal planes and must never be tiled
    return false;
  }

  @Override
  public MigLayoutModel getDefaultLayoutModel() {
    return view1;
  }

  @Override
  public List<Action> getExportActions() {
    ViewCanvas<DicomImageElement> selected = getSelectedViewCanvas();
    return selected == null ? super.getExportActions() : selected.getExportActions();
  }

  @Override
  public List<Action> getPrintActions() {
    ArrayList<Action> actions = new ArrayList<>(1);
    final String title = Messages.getString("View2dContainer.print_layout");
    DefaultAction printStd =
        new DefaultAction(
            title,
            ResourceUtil.getIcon(ActionIcon.PRINT),
            event -> {
              ColorLayerUI layer = ColorLayerUI.createTransparentLayerUI(MprContainer.this);
              PrintDialog<DicomImageElement> dialog =
                  new PrintDialog<>(
                      SwingUtilities.getWindowAncestor(MprContainer.this), title, eventManager);
              ColorLayerUI.showCenterScreen(dialog, layer);
            });
    actions.add(printStd);

    final String title2 = Messages.getString("View2dContainer.dcm_print");
    DefaultAction printStd2 =
        new DefaultAction(
            title2,
            null,
            event -> {
              ColorLayerUI layer = ColorLayerUI.createTransparentLayerUI(MprContainer.this);
              PrintDialog<DicomImageElement> dialog =
                  new PrintDialog<>(
                      SwingUtilities.getWindowAncestor(MprContainer.this),
                      title2,
                      eventManager,
                      DicomPrintDestination.ID_PREFIX);
              ColorLayerUI.showCenterScreen(dialog, layer);
            });
    actions.add(printStd2);
    return actions;
  }

  public MprView getMprView(Plane plane) {
    for (ViewCanvas<?> v : cellManager) {
      if (v instanceof MprView mprView && plane != null && plane.equals(mprView.getPlane())) {
        return mprView;
      }
    }
    return null;
  }

  /** Returns the curved-MPR view in the current layout, or {@code null} if absent. */
  public CurvedMprView getCurvedMprView() {
    for (ViewCanvas<?> v : cellManager) {
      if (v instanceof CurvedMprView curvedView) {
        return curvedView;
      }
    }
    return null;
  }

  /** Build the curved-MPR axis from a user-drawn polyline */
  public void openCurvedMpr(MprView sourceView, PolylineGraphic polyline) {
    CurvedMprBuilder.buildAxis(sourceView, polyline)
        .ifPresent(
            axis -> {
              axis.bindPolyline(sourceView, polyline);
              GuiExecutor.execute(
                  () -> {
                    if (!mprWithCurved.equals(cellManager.getLayoutModel())) {
                      setLayoutModel(mprWithCurved);
                    }
                    CurvedMprView curvedView = getCurvedMprView();
                    if (curvedView != null) {
                      curvedView.setCurvedMprAxis(axis);
                    } else {
                      LOGGER.warn("Curved MPR layout does not expose a CurvedMprView cell");
                    }
                  });
            });
  }

  /** Build a DICOM series of perpendicular cross-section slices along the polyline */
  public void openCrossSections(
      MprView sourceView, PolylineGraphic polyline, CrossSectionParams params) {
    CurvedMprBuilder.openCrossSectionSeries(sourceView, polyline, params);
  }

  @Override
  public void addSeries(MediaSeries<DicomImageElement> series) {
    stopCurrentProcess();
    // a volume is one phase of a dynamic series: the one on screen
    MediaSeries<DicomImageElement> sequence = EventManager.phaseSeries(series);
    source = sequence;
    TimeAxis.Phase shown = sequence == null ? null : TimeAxis.phaseOf(sequence).orElse(null);
    timeAxis = shown == null ? null : axisOf(shown);
    phase = timeAxis == null ? 0 : shown.index();
    wantedPhase = 0;
    if (timeAxis == null) {
      playPhases(false);
    }
    forgetPresentation();
    CompletableFuture<Void> done = build.begin();
    AxesControl control = mprController.getAxesControl();
    control.resetListeners();
    control.reset();

    // TODO Should be init elsewhere
    for (var cell : cellManager.getAllEntries()) {
      if (cell.getViewCanvas().orElse(null) instanceof MprView mprView) {
        Plane plane =
            switch (cell.getPosition()) {
              case 1 -> Plane.CORONAL;
              case 2 -> Plane.SAGITTAL;
              default -> Plane.AXIAL;
            };
        mprView.setType(plane);
        control.addPropertyChangeListener(mprView);
      }
    }

    final MprView view = selectLayoutPositionForAddingSeries(sequence);
    if (view != null) {
      view.setSeries(sequence);

      // Opened with a patient group, the viewer keeps the title derived from it (as the 2D viewer)
      if (getGroupID() == null) {
        setPluginName(() -> DicomModel.patient.tagView().getFormattedText(sequence));
      }
      view.repaint();
      process =
          new Thread(Messages.getString("MPRContainer.build")) {
            @Override
            public void run() {
              try {
                MPRGenerator.createMissingSeries(MprContainer.this, view);

                // Following actions need to be executed in EDT thread
                GuiExecutor.execute(() -> finishBuild(done));
              } catch (final OutOfMemoryError e) {
                // OutOfMemoryError is an Error, not an Exception: caught explicitly so an
                // out-of-memory MPR build fails gracefully instead of killing the build thread
                // and leaving the views stuck. Releasing the half-built volume lets the heap
                // recover before the message dialog is shown.
                ResourceMonitor.getInstance().recordOutOfMemory();
                LOGGER.error("Out of memory while building MPR views", e);
                done.completeExceptionally(e);
                GuiExecutor.execute(
                    () ->
                        showErrorMessage(
                            cellManager.getAllViewCanvases(),
                            view,
                            Messages.getString("MPRContainer.out_of_memory")));
                CvUtil.runGarbageCollectorAndWait(50);
              } catch (final Throwable e) { // NOSONAR any failure must settle whenReady()
                LOGGER.error("Build MPR", e);
                done.completeExceptionally(e);
                // Following actions need to be executed in EDT thread
                GuiExecutor.execute(
                    () ->
                        showErrorMessage(
                            cellManager.getAllViewCanvases(),
                            view,
                            WinUtil.errorLine(Messages.getString("MPRContainer.failed"), e)));
              }
            }
          };
      process.start();
    } else {
      String message = Messages.getString("MPRContainer.mesg_missing_3d");
      done.completeExceptionally(
          new IllegalStateException(
              Bundles.english(Messages.class, "MPRContainer.mesg_missing_3d")));
      showErrorMessage(cellManager.getAllViewCanvases(), null, message);
    }
  }

  // ---- phases of a dynamic series ---------------------------------------------------------------

  private static TimeAxis axisOf(TimeAxis.Phase phase) {
    try {
      TimeAxis axis = TimeAxis.of(phase.parent());
      return axis.size() > 1 && axis.isNavigable() ? axis : null;
    } catch (RuntimeException e) {
      return null;
    }
  }

  /** The time axis of the dynamic series whose phase this viewer shows as a volume, else null. */
  public TimeAxis getTimeAxis() {
    return timeAxis;
  }

  /**
   * The 1-based phase of the viewer, {@code 0} without a time axis: the phase asked while its
   * volume is fetched, so the steps of a wheel add up, else the phase the volume is built from.
   */
  public int getPhase() {
    return wantedPhase > 0 ? wantedPhase : phase;
  }

  /**
   * Shows another phase: the volume of that phase replaces the one shown, and the crosshair, the
   * rotation, the slabs and the presentation of the planes are kept. Nothing while a volume is
   * being built: a caller that plays through the phases skips the ones that come too early.
   *
   * @param target the 1-based phase, clamped to the axis
   * @return true when the viewer started to change phase
   */
  public boolean showPhase(int target) {
    TimeAxis axis = timeAxis;
    if (axis == null || !whenReady().isDone() || whenReady().isCompletedExceptionally()) {
      return false;
    }
    int wanted = Math.clamp(target, 1, axis.size());
    if (wantedPhase > 0) {
      // a volume is on its way: the last phase asked is the one shown next
      wantedPhase = wanted;
      return true;
    }
    if (wanted == phase) {
      return false;
    }
    wantedPhase = wanted;
    swapPhase(axis, wanted, wanted > phase ? 1 : -1);
    return true;
  }

  /**
   * Gets the volume of the phase away from the event thread, then gives it to the three planes in
   * place of the one shown: nothing of the display is reset, so the planes change as a slice does.
   * A volume of another grid or pixel type goes through a whole build instead.
   */
  private void swapPhase(TimeAxis axis, int wanted, int step) {
    Volume<?, ?> current = mprController.getVolume();
    MediaSeries<DicomImageElement> next = axis.phase(wanted).series();
    if (current == null) {
      rebuildPhase(axis, wanted, step);
      return;
    }
    boolean rectified = !current.isBasic();
    Thread.ofVirtual()
        .name("mpr-phase") // NON-NLS
        .start(
            () -> {
              VolumeService.Lease lease = null;
              Volume<?, ?> volume = null;
              try {
                lease = VolumeService.getInstance().acquire(next, rectified, null);
                volume = lease.volume();
              } catch (RuntimeException | OutOfMemoryError e) {
                LOGGER.warn("Cannot get the volume of phase {}", wanted, e);
              }
              VolumeService.Lease held = lease;
              Volume<?, ?> ready = volume;
              GuiExecutor.execute(() -> showSwapped(axis, wanted, step, next, held, ready));
            });
  }

  private void showSwapped(
      TimeAxis axis,
      int wanted,
      int step,
      MediaSeries<DicomImageElement> next,
      VolumeService.Lease lease,
      Volume<?, ?> volume) {
    Volume<?, ?> current = mprController.getVolume();
    if (closed || timeAxis != axis || current == null) {
      // the viewer was closed or shows something else by now: the volume must not stay leased
      close(lease);
      wantedPhase = 0;
      return;
    }
    if (volume == null) {
      close(lease);
      wantedPhase = 0;
      return;
    }
    if (!volume.getSize().equals(current.getSize())
        || volume.getCvType() != current.getCvType()
        || volume.isBasic() != current.isBasic()) {
      close(lease);
      wantedPhase = 0;
      rebuildPhase(axis, wanted, step);
      return;
    }
    volume.setSkipRectification(current.isSkipRectification());
    volume.getTranslation().set(current.getTranslation());
    mprController.setVolume(volume, lease);
    for (Plane plane : Plane.values()) {
      MprAxis mprAxis = mprController.getMprAxis(plane);
      if (mprAxis != null && mprAxis.getRawIO() != null) {
        mprAxis.getRawIO().setVolume(volume);
      }
    }
    source = next;
    phase = wanted;
    mprController.updateAllViews();
    if (eventManager instanceof EventManager manager) {
      manager.refreshTimeControls();
    }
    int asked = wantedPhase;
    wantedPhase = 0;
    if (asked > 0 && asked != wanted) {
      // phases asked while this one was fetched: go to the last of them
      showPhase(asked);
      return;
    }
    // the neighbor in the direction of travel is built ahead, after the requests
    int ahead = wanted + step;
    if (axis.kind() == TimeAxis.Kind.CARDIAC) {
      ahead = Math.floorMod(ahead - 1, axis.size()) + 1;
    }
    if (ahead >= 1 && ahead <= axis.size() && ahead != wanted) {
      VolumeService.getInstance().prefetch(axis.phase(ahead).series());
    }
  }

  private static void close(VolumeService.Lease lease) {
    if (lease != null) {
      lease.close();
    }
  }

  /** The whole build of another phase, with the state of the viewer applied again after it. */
  private void rebuildPhase(TimeAxis axis, int wanted, int step) {
    wantedPhase = 0;
    MprState state = MprState.capture(this);
    addSeries(axis.phase(wanted).series());
    whenReady()
        .thenRun(
            () ->
                GuiExecutor.execute(
                    () -> {
                      try {
                        state.applyTo(this);
                      } catch (RuntimeException e) {
                        LOGGER.warn("Cannot keep the MPR state over the change of phase", e);
                      }
                      if (eventManager instanceof EventManager manager) {
                        manager.refreshTimeControls();
                      }
                    }));
  }

  /** Whether the viewer plays through the phases of its dynamic series. */
  public boolean isPlayingPhases() {
    return phasePlayer != null && phasePlayer.isRunning();
  }

  /**
   * Plays through the phases, or stops: the next phase is shown at the rate of the loops over time
   * when its volume can be shown, and a phase that comes while a volume is being built is skipped
   * in time, not queued. The volumes stay in the volume service within its budget, so a second
   * round is faster than the first.
   */
  public void playPhases(boolean play) {
    if (!play || timeAxis == null) {
      if (phasePlayer != null) {
        phasePlayer.stop();
      }
      return;
    }
    if (phasePlayer == null) {
      phasePlayer =
          new javax.swing.Timer(
              125,
              _ -> {
                TimeAxis axis = timeAxis;
                if (axis == null) {
                  phasePlayer.stop();
                } else if (whenReady().isDone() && wantedPhase == 0) {
                  showPhase(phase >= axis.size() ? 1 : phase + 1);
                }
              });
    }
    double rate = Settings.get(CoreSettings.TIME_CINE_RATE);
    phasePlayer.setDelay((int) Math.clamp(Math.round(1000.0 / Math.max(rate, 0.1)), 40, 10_000));
    phasePlayer.start();
  }

  /** On the EDT once the volume exists: default synch and preset, inherited fusion, then ready. */
  private void finishBuild(CompletableFuture<Void> done) {
    try {
      eventManager
          .getAction(ActionW.SYNCH)
          .ifPresent(c -> c.setSelectedItem(MprContainer.defaultMpr));

      // Force to propagate the default preset
      eventManager
          .getAction(ActionW.PRESET)
          .ifPresent(
              c -> {
                c.setSelectedItemWithoutTriggerAction(null);
                c.setSelectedItem(c.getFirstItem());
              });

      applyInheritedFusion();
      done.complete(null);
      refreshPresentationButtons();
      showRequestedPresentation();
    } catch (RuntimeException e) {
      LOGGER.error("Finish MPR build", e);
      done.completeExceptionally(e);
    }
  }

  /** Fusion captured from the launching 2D view; applied once the MPR build completes. */
  public void setInheritedFusion(FusionState fusion) {
    this.inheritedFusion = fusion;
  }

  /**
   * Applies the inherited 2D fusion to the MPR panes once they are built, but only if the overlay
   * series is still a compatible overlay for the MPR base. Each pane keeps its own FusionOp, so the
   * planes can be tuned independently afterwards.
   */
  private void applyInheritedFusion() {
    FusionState fusion = inheritedFusion;
    inheritedFusion = null;
    if (fusion == null) {
      return;
    }
    List<ViewCanvas<DicomImageElement>> views = getView2ds();
    if (!views.isEmpty()
        && FusionController.compatibleSeries(views.getFirst()).contains(fusion.series())) {
      FusionController.applyState(views, fusion);
      if (eventManager instanceof EventManager manager) {
        manager.refreshFusionControls();
      }
    }
  }

  public static void showErrorMessage(
      List<ViewCanvas<DicomImageElement>> view2ds,
      DefaultView2d<DicomImageElement> view,
      String message) {
    for (ViewCanvas<DicomImageElement> v : view2ds) {
      if (v != view && v instanceof MprView mprView) {
        JProgressBar bar = mprView.getProgressBar();
        if (bar == null) {
          bar = new JProgressBar();
          Dimension dim =
              new Dimension(v.getJComponent().getWidth() / 2, GuiUtils.getScaleLength(30));
          bar.setSize(dim);
          bar.setPreferredSize(dim);
          bar.setMaximumSize(dim);
          bar.setValue(0);
          bar.setStringPainted(true);
          mprView.setProgressBar(bar);
        }
        bar.setString(message);
        v.getJComponent().repaint();
      }
    }
  }

  @Override
  public void addSeriesList(
      List<MediaSeries<DicomImageElement>> seriesList, boolean removeOldSeries) {
    if (seriesList != null && !seriesList.isEmpty()) {
      addSeries(seriesList.getFirst());
    }
  }

  @Override
  public void selectLayoutPositionForAddingSeries(List<MediaSeries<DicomImageElement>> seriesList) {
    // Do it in addSeries()
  }

  public MprView selectLayoutPositionForAddingSeries(MediaSeries<DicomImageElement> s) {
    if (s != null) {
      Object img = s.getMedia(MediaSeries.MEDIA_POSITION.MIDDLE, null, null);
      // A null plan means no orientation tags, hence no geometry to build the volume from
      if (img instanceof DicomImageElement imageElement
          && ImageOrientation.getPlan(imageElement) != null) {
        MprView view = getMprView(Plane.getAcquisitionPlane(imageElement));
        if (view != null) {
          setSelectedImagePane(view);
          return view;
        }
      }
    }
    return null;
  }

  @Override
  public List<MigLayoutModel> getLayoutList() {
    return LAYOUT_LIST;
  }
}
