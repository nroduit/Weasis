/*
 * Copyright (c) 2012 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.viewer3d;

import jakarta.json.JsonObject;
import java.awt.Component;
import java.awt.image.BufferedImage;
import java.awt.print.PageFormat;
import java.awt.print.Pageable;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.prefs.Preferences;
import java.util.stream.Stream;
import javax.swing.Action;
import javax.swing.ButtonGroup;
import javax.swing.Icon;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JSeparator;
import net.miginfocom.swing.MigLayout;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.command.CommandContext;
import org.weasis.core.api.explorer.DataExplorerView;
import org.weasis.core.api.explorer.ObservableEvent;
import org.weasis.core.api.gui.Insertable.Type;
import org.weasis.core.api.gui.InsertableUtil;
import org.weasis.core.api.gui.layout.MigCell;
import org.weasis.core.api.gui.layout.MigLayoutModel;
import org.weasis.core.api.gui.util.ActionW;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.gui.util.SliderChangeListener;
import org.weasis.core.api.gui.util.WinUtil;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.service.BundlePreferences;
import org.weasis.core.api.service.WProperties;
import org.weasis.core.api.util.Bundles;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.core.api.util.ResourceUtil;
import org.weasis.core.api.util.ResourceUtil.ActionIcon;
import org.weasis.core.ui.docking.DockableTool;
import org.weasis.core.ui.docking.PluginTool;
import org.weasis.core.ui.editor.OpenTracker;
import org.weasis.core.ui.editor.PromptPolicy;
import org.weasis.core.ui.editor.SeriesResolver;
import org.weasis.core.ui.editor.SeriesViewerListener;
import org.weasis.core.ui.editor.SeriesViewerUI;
import org.weasis.core.ui.editor.image.DisplayProfile;
import org.weasis.core.ui.editor.image.LiveCaptureView;
import org.weasis.core.ui.editor.image.RotationToolBar;
import org.weasis.core.ui.editor.image.SynchData;
import org.weasis.core.ui.editor.image.SynchOptionsCheckBoxGroup.SyncOption;
import org.weasis.core.ui.editor.image.SynchView;
import org.weasis.core.ui.editor.image.ViewCanvas;
import org.weasis.core.ui.editor.image.ViewerToolBar;
import org.weasis.core.ui.editor.image.ZoomToolBar;
import org.weasis.core.ui.editor.image.dockable.MiniTool;
import org.weasis.core.ui.editor.image.export.CaptureScope;
import org.weasis.core.ui.editor.image.export.FrameGrabber;
import org.weasis.core.ui.event.ViewerEventBridge;
import org.weasis.core.ui.model.graphic.imp.seg.SegRegion;
import org.weasis.core.ui.print.PageHeader;
import org.weasis.core.ui.print.PageSpec;
import org.weasis.core.ui.util.DefaultAction;
import org.weasis.core.ui.util.DisplayProfileSelector;
import org.weasis.core.ui.util.DocumentPrintDialog;
import org.weasis.core.ui.util.Toolbar;
import org.weasis.core.ui.util.WtoolBar;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.DicomViewerPlugin;
import org.weasis.dicom.explorer.main.DicomExplorer;
import org.weasis.dicom.viewer2d.LutToolBar;
import org.weasis.dicom.viewer2d.View2dContainer;
import org.weasis.dicom.viewer2d.mpr.OriginalStack;
import org.weasis.dicom.viewer2d.mpr.Volume;
import org.weasis.dicom.viewer2d.mpr.VolumeProvider;
import org.weasis.dicom.viewer3d.dockable.DisplayTool;
import org.weasis.dicom.viewer3d.dockable.VolumeTool;
import org.weasis.dicom.viewer3d.gl.GlRuntime;
import org.weasis.dicom.viewer3d.vr.DicomVolTexture;
import org.weasis.dicom.viewer3d.vr.DicomVolTextureFactory;
import org.weasis.dicom.viewer3d.vr.View3d;
import org.weasis.dicom.viewer3d.vr.VolumeBuilder;

public class View3DContainer extends DicomViewerPlugin
    implements PropertyChangeListener, VolumeProvider {
  private static final Logger LOGGER = LoggerFactory.getLogger(View3DContainer.class);

  public static final MigLayoutModel VIEWS_vr =
      new MigLayoutModel(
          "vr", Messages.getString("volume.rendering"), 1, 1, View3d.class.getName()); // NON-NLS

  public static final MigLayoutModel VIEWS_vr_1x2 =
      new MigLayoutModel(
          "vr_1x2", VIEWS_vr.getUIName() + " (1x2)", 1, 2, View3d.class.getName()); // NON-NLS

  public static final MigLayoutModel VIEWS_vr_2x1 =
      new MigLayoutModel(
          "vr_2x1", VIEWS_vr.getUIName() + " (2x1)", 2, 1, View3d.class.getName()); // NON-NLS

  public static final MigLayoutModel VIEWS_vr_1x3 =
      new MigLayoutModel(
          "vr_1x3", VIEWS_vr.getUIName() + " (1x3)", 1, 3, View3d.class.getName()); // NON-NLS

  public static final MigLayoutModel VIEWS_vr_2x2 =
      new MigLayoutModel(
          "vr_2x2", VIEWS_vr.getUIName() + " (2x2)", 2, 2, View3d.class.getName()); // NON-NLS

  public static final List<MigLayoutModel> LAYOUT_LIST =
      Stream.of(VIEWS_vr, VIEWS_vr_1x2, VIEWS_vr_2x1, VIEWS_vr_1x3, VIEWS_vr_2x2).toList();

  /**
   * Single 3D synchronization profile. Stack/Tile (2D-only concepts) are intentionally not exposed.
   * The action map seeds the per-view sync popup: defaults to PAN, ZOOM, and both rotation forms
   * enabled (slider rotation via {@link ActionW#ROTATION} and axis selection via {@link
   * ActionVol#VOL_AXIS}). Every other 3D-relevant action is listed too but starts unchecked, so the
   * user can opt into syncing W/L, Preset, Opacity, Shading, Rendering Type, etc. via the popup.
   * Mode is {@code STACK} (TILE is a 2D series-tiling concept).
   */
  public static final SynchView SYNCH_VOLUME;

  static {
    Map<String, Boolean> actions = new HashMap<>();
    // Camera-level — on by default ("share the same volume framing").
    actions.put(ActionW.ZOOM.cmd(), true);
    actions.put(ActionW.PAN.cmd(), true);
    actions.put(ActionW.ROTATION.cmd(), true);
    actions.put(ActionVol.VOL_AXIS.cmd(), true);
    // Photometric — opt-in.
    actions.put(ActionW.WINDOW.cmd(), false);
    actions.put(ActionW.LEVEL.cmd(), false);
    actions.put(ActionW.PRESET.cmd(), false);
    actions.put(ActionW.LUT_SHAPE.cmd(), false);
    actions.put(ActionW.INVERT_LUT.cmd(), false);
    actions.put(ActionVol.VOL_PRESET.cmd(), false);
    // Volume rendering — opt-in.
    actions.put(ActionVol.RENDERING_TYPE.cmd(), false);
    actions.put(ActionVol.VOL_OPACITY.cmd(), false);
    actions.put(ActionVol.VOL_SHADING.cmd(), false);
    actions.put(ActionVol.VOL_CINEMATIC.cmd(), false);
    actions.put(ActionVol.VOL_PROJECTION.cmd(), false);
    actions.put(ActionVol.CROSSHAIR_CUT_MODE.cmd(), false);
    actions.put(ActionVol.SEG_TYPE.cmd(), false);
    SYNCH_VOLUME =
        new SynchView(
            "Volume Synchronization", // NON-NLS
            "volume", // NON-NLS
            SynchData.Mode.STACK,
            true,
            ActionIcon.SYNCH,
            actions);
  }

  /**
   * 3D popup entries. Pan / Zoom / Rotation are on by default (per {@link #SYNCH_VOLUME}); the rest
   * are listed so the user can opt into syncing them but start unchecked.
   */
  private static final List<SyncOption> SYNC_OPTIONS_3D =
      List.of(
          new SyncOption(ActionW.PAN),
          new SyncOption(ActionW.ZOOM),
          new SyncOption(
              ActionW.ROTATION, List.of(ActionW.ROTATION.cmd(), ActionVol.VOL_AXIS.cmd())),
          new SyncOption(ActionW.WINLEVEL, List.of(ActionW.WINDOW.cmd(), ActionW.LEVEL.cmd())),
          new SyncOption(ActionW.PRESET),
          new SyncOption(ActionW.LUT_SHAPE),
          new SyncOption(ActionW.INVERT_LUT),
          new SyncOption(ActionVol.VOL_PRESET),
          new SyncOption(ActionVol.RENDERING_TYPE, Messages.getString("sync.rendering.type")),
          new SyncOption(ActionVol.VOL_OPACITY),
          new SyncOption(ActionVol.VOL_SHADING),
          new SyncOption(ActionVol.VOL_CINEMATIC),
          new SyncOption(ActionVol.VOL_PROJECTION),
          new SyncOption(ActionVol.CROSSHAIR_CUT_MODE),
          new SyncOption(ActionVol.SEG_TYPE, Messages.getString("sync.segmentation.type")));

  public static final SeriesViewerUI UI = new SeriesViewerUI(View3DContainer.class);

  // protected ControlAxes controlAxes;
  protected final DicomVolTextureFactory factory;
  protected VolumeBuilder volumeBuilder;

  private final Object volumeBuilderLock = new Object();
  private final OpenTracker build = new OpenTracker();

  protected final Map<String, List<SegRegion<?>>> regionMap = new HashMap<>();

  public View3DContainer() {
    this(VIEWS_vr, null, View3DFactory.NAME, ResourceUtil.getIcon(ActionIcon.VOLUME), null);
  }

  public View3DContainer(
      MigLayoutModel layoutModel, String uid, String pluginName, Icon icon, String tooltips) {
    super(EventManager.getInstance(), layoutModel, uid, pluginName, icon, tooltips);
    this.factory = new DicomVolTextureFactory();
    initTools();
    factory.addPropertyChangeListener(this);
  }

  @Override
  public SeriesViewerUI getSeriesViewerUI() {
    return UI;
  }

  /** How the volume build settles its questions; {@link PromptPolicy#ASK} shows the dialogs. */
  public void setPromptPolicy(PromptPolicy policy) {
    build.setPromptPolicy(policy);
  }

  public PromptPolicy getPromptPolicy() {
    return build.promptPolicy();
  }

  @Override
  public CompletableFuture<Void> whenReady() {
    return build.whenReady();
  }

  @Override
  public Map<String, Object> openReport() {
    DicomVolTexture texture = getVolTexture();
    Volume<?, ?> volume = texture == null ? null : texture.getVolume();
    return build.report(volume == null ? null : !volume.isBasic());
  }

  private void initTools() {
    setSynchView(SYNCH_VOLUME);
    if (!UI.init.getAndSet(true)) {
      List<Toolbar> toolBars = UI.toolBars;

      // Add standard toolbars
      String plugInId = GuiUtils.getUICore().getPluginManager().getPluginId(this.getClass());
      if (plugInId == null) {
        LOGGER.error("Cannot get BundleContext");
        return;
      }

      String componentName = InsertableUtil.getCName(this.getClass());
      String key = "enable"; // NON-NLS
      WProperties preferences = GuiUtils.getUICore().getSystemPreferences();

      if (InsertableUtil.getBooleanProperty(
          preferences,
          plugInId,
          componentName,
          InsertableUtil.getCName(ViewerToolBar.class),
          key,
          true)) {
        toolBars.add(
            new ViewerToolBar<>(
                eventManager, eventManager.getMouseActions().getActiveButtons(), preferences, 10));
      }
      //      if (InsertableUtil.getBooleanProperty(
      //          GuiUtils.getUICore().getSystemPreferences(),
      //          bundleName,
      //          componentName,
      //          InsertableUtil.getCName(MeasureToolBar.class),
      //          key,
      //          true)) {
      //        TOOLBARS.add(new MeasureToolBar(eventManager, 11));
      //      }
      if (InsertableUtil.getBooleanProperty(
          preferences,
          plugInId,
          componentName,
          InsertableUtil.getCName(ZoomToolBar.class),
          key,
          true)) {
        toolBars.add(new ZoomToolBar(eventManager, 20, false));
      }
      if (InsertableUtil.getBooleanProperty(
          preferences,
          plugInId,
          componentName,
          InsertableUtil.getCName(RotationToolBar.class),
          key,
          true)) {
        toolBars.add(new RotationToolBar(eventManager, 30));
      }
      if (InsertableUtil.getBooleanProperty(
          preferences,
          plugInId,
          componentName,
          InsertableUtil.getCName(LutToolBar.class),
          key,
          true)) {
        toolBars.add(new VolLutToolBar(eventManager, 40));
      }
      if (InsertableUtil.getBooleanProperty(
          preferences,
          plugInId,
          componentName,
          InsertableUtil.getCName(View3DToolbar.class),
          key,
          true)) {
        toolBars.add(new View3DToolbar(50));
      }

      List<DockableTool> tools = UI.tools;
      PluginTool tool;

      if (InsertableUtil.getBooleanProperty(
          preferences,
          plugInId,
          componentName,
          InsertableUtil.getCName(MiniTool.class),
          key,
          true)) {
        tool = miniTool(eventManager);
        tools.add(tool);
      }

      if (InsertableUtil.getBooleanProperty(
          preferences,
          plugInId,
          componentName,
          InsertableUtil.getCName(VolumeTool.class),
          key,
          true)) {
        tools.add(new VolumeTool(VolumeTool.BUTTON_NAME));
      }

      if (InsertableUtil.getBooleanProperty(
          preferences,
          plugInId,
          componentName,
          InsertableUtil.getCName(DisplayTool.class),
          key,
          true)) {
        tool = new DisplayTool(DisplayTool.BUTTON_NAME);
        tools.add(tool);
        eventManager.addSeriesViewerListener((SeriesViewerListener) tool);
      }

      //      if (InsertableUtil.getBooleanProperty(
      //          preferences,
      //          plugInId,
      //          componentName,
      //          InsertableUtil.getCName(MeasureTool.class),
      //          key,
      //          true)) {
      //        tool = new MeasureTool(eventManager);
      //        tools.add(tool);
      //      }

      InsertableUtil.sortInsertable(tools);

      // Send event to synchronize the series selection.
      DataExplorerView dicomView = GuiUtils.getUICore().getExplorerPlugin(DicomExplorer.NAME);
      if (dicomView != null) {
        eventManager.addSeriesViewerListener((SeriesViewerListener) dicomView);
      }

      Preferences prefs = BundlePreferences.getDefaultPreferences(plugInId);
      if (prefs != null) {
        InsertableUtil.applyPreferences(toolBars, prefs, plugInId, componentName, Type.TOOLBAR);
        InsertableUtil.applyPreferences(tools, prefs, plugInId, componentName, Type.TOOL);
      }
    }
  }

  @Override
  public void addSeries(MediaSeries<DicomImageElement> whole) {
    if (whole == null) {
      return;
    }
    // a volume is one phase of a dynamic series: the one on screen, however the viewer was opened
    MediaSeries<DicomImageElement> series =
        org.weasis.dicom.viewer2d.EventManager.phaseSeries(whole);
    MediaSeries<DicomImageElement> oldSequence =
        volumeBuilder == null ? null : volumeBuilder.getVolTexture().getSeries();
    if (!series.equals(oldSequence)) {
      // the future exists before anything can fail, so a refusal or an error settles --wait
      build.begin();
      if (!View3DFactory.isOpenglEnable()) {
        build.fail(new IllegalStateException(View3DFactory.OPENGL_UNAVAILABLE));
        View3DFactory.showOpenglErrorMessage(this);
        return;
      }
      try {
        if (volumeBuilder != null) {
          DicomVolTexture retired = volumeBuilder.getVolTexture();
          GlRuntime.submit(retired::destroy);
          retired.dispose();
        }
        GuiUtils.getUICore().closeSeries(oldSequence);
        synchronized (volumeBuilderLock) {
          for (ViewCanvas<DicomImageElement> view : cellManager) {
            if (view instanceof View3d v) {
              if (volumeBuilder == null) {
                this.volumeBuilder =
                    new VolumeBuilder(
                        factory.createImageSeries(
                            series, v, build.promptPolicy(), build::addWarning));
              }
              v.setVolTexture(volumeBuilder.getVolTexture());
            }
          }
          volumeBuilder.getVolTexture().getSeries().setOpen(true);
          ViewerEventBridge.viewerSeriesChanged(this, series);
          startVolumeBuilder();
        }
      } catch (Exception ex) {
        build.fail(ex);
        close();
        handleFocusAfterClosing();
        if (CommandContext.isBound()) {
          // the failed build is the answer of the command
          return;
        }
        if (ex instanceof IllegalArgumentException) {
          WinUtil.showError(this, null, Messages.getString("View3DContainer.build_failed"), ex);
        } else {
          View3DFactory.showOpenglErrorMessage(this);
        }
        return;
      }
    }

    // Opened with a patient group, the viewer keeps the title derived from it (as the 2D viewer)
    if (getGroupID() == null) {
      setPluginName(() -> DicomModel.patient.tagView().getFormattedText(series));
    }
    setSelected(true);
  }

  /** The base state plus the volume part: preset, camera and rendering of the view. */
  @Override
  public JsonObject saveState() {
    return VolumeState.capture(this)
        .writeTo(JsonUtil.createObjectBuilder(super.saveState()))
        .build();
  }

  /** Loads the volume again from the series and, once it is ready, restores the volume part. */
  @Override
  @SuppressWarnings("unchecked")
  public boolean restoreState(JsonObject state, SeriesResolver resolver) {
    VolumeState volume = VolumeState.fromJson(state);
    if (volume.series() == null || !View3DFactory.isOpenglEnable()) {
      return false;
    }
    MediaSeries<DicomImageElement> series =
        resolver.resolve(volume.series()).filter(MediaSeries::isSuitableFor3d).stream()
            .map(s -> (MediaSeries<DicomImageElement>) s)
            .findFirst()
            .orElse(null);
    if (series == null) {
      return false;
    }
    findLayout(volume.grid()).ifPresent(this::setLayoutModel);
    addSeries(series);
    whenReady()
        .thenRun(
            () ->
                GuiExecutor.execute(
                    () -> {
                      try {
                        volume.applyTo(this);
                      } catch (RuntimeException e) {
                        LOGGER.warn("Cannot apply the volume state", e);
                      }
                    }));
    return true;
  }

  public void reload() {
    if (volumeBuilder != null) {
      DicomVolTexture retired = volumeBuilder.getVolTexture();
      MediaSeries<DicomImageElement> oldSequence = retired.getSeries();
      GlRuntime.submit(retired::destroy);
      // Force to rebuild
      this.volumeBuilder = null;
      addSeries(oldSequence);
    }
  }

  protected void startVolumeBuilder() {
    VolumeBuilder builder = volumeBuilder;
    if (!builder.isRunning() && !builder.isDone()) {
      builder.start();
    }
  }

  private DicomVolTexture getVolTexture() {
    VolumeBuilder builder = volumeBuilder;
    if (builder != null) {
      return builder.getVolTexture();
    }
    return null;
  }

  /**
   * Returns the {@link Volume} held by this container's {@link DicomVolTexture} when its {@link
   * OriginalStack} matches the given one, enabling volume sharing between Volume Rendering and MPR
   * views for the same DICOM series.
   *
   * @param originalStack the stack to match; must not be {@code null}
   * @return the matching volume, or {@code null} if this container has no matching volume
   */
  @Override
  public Volume<?, ?> getVolumeForStack(OriginalStack originalStack) {
    DicomVolTexture volTexture = getVolTexture();
    if (volTexture != null) {
      Volume<?, ?> volume = volTexture.getVolume();
      if (volume != null && volume.getStack().equals(originalStack)) {
        return volume;
      }
    }
    return null;
  }

  @Override
  protected synchronized void setLayoutModel(MigLayoutModel layoutModel) {
    super.setLayoutModel(layoutModel);

    DicomVolTexture curVolTexture = getVolTexture();
    final List<MigCell> cells = getLayoutModel().getCells();
    for (MigCell cell : cells) {
      // Get the component directly from cellManager using the cell's position
      Component component = cellManager.getComponent(cell.position());
      if (component instanceof View3d vt) {
        vt.setVolTexture(curVolTexture);
      }
    }

    // super.setLayoutModel disposes existing views (View3d.getImage() always returns null, so
    // none survive ImageViewerPlugin.preserveViewsWithImages) and creates fresh View3d instances
    // with a null volTexture. The updateComponentsListener call inside super therefore hit the
    // early-return in EventManager.updateAllListeners and never registered any SYNCH listener.
    // Now that textures are attached, re-run it so toolbar/slider/mouse actions can deliver
    // their SynchEvents to the views.
    var viewCanvas = getSelectedViewCanvas();
    if (curVolTexture != null && viewCanvas != null) {
      eventManager.updateComponentsListener(viewCanvas);
    }
  }

  protected void removeContent(final ObservableEvent event) {
    Object newVal = event.getNewValue();
    if (newVal instanceof MediaSeriesGroup group) {
      View2dContainer.removeViews(this, group, event);
    }
  }

  @Override
  public JMenu fillSelectedPluginMenu(JMenu menuRoot) {
    if (menuRoot != null) {
      menuRoot.removeAll();
      if (eventManager instanceof EventManager manager) {
        GuiUtils.addItemToMenu(menuRoot, manager.getLutMenu(null));
        GuiUtils.addItemToMenu(menuRoot, manager.getLutShapeMenu(null));
        menuRoot.add(new JSeparator());
        GuiUtils.addItemToMenu(menuRoot, manager.getViewTypeMenu(null));
        GuiUtils.addItemToMenu(menuRoot, manager.getShadingMenu(null));
        GuiUtils.addItemToMenu(menuRoot, manager.getCinematicMenu(null));
        GuiUtils.addItemToMenu(menuRoot, manager.getSProjectionMenu(null));
        menuRoot.add(new JSeparator());
        GuiUtils.addItemToMenu(menuRoot, manager.getMprCutMenu(null));
        menuRoot.add(new JSeparator());
        GuiUtils.addItemToMenu(menuRoot, manager.getZoomMenu(null));
        GuiUtils.addItemToMenu(menuRoot, manager.getOrientationMenu(null));
        menuRoot.add(new JSeparator());
        menuRoot.add(manager.getResetMenu(null));
      }
    }
    return menuRoot;
  }

  @Override
  public void close() {
    build.fail(new CancellationException("3D viewer closed"));
    View3DFactory.closeSeriesViewer(this);
    super.close();
    DicomVolTexture texture = getVolTexture();
    if (texture != null) {
      // The texture itself goes on the GL thread with the views; its volume goes back to the
      // service now
      texture.dispose();
    }

    GuiExecutor.execute(
        () -> {
          for (var v : cellManager) {
            resetMaximizedSelectedImagePane(v);
            v.disposeView();
          }
        });
  }

  @Override
  public void propertyChange(final PropertyChangeEvent event) {
    String command = event.getPropertyName();
    boolean fullyLoaded = DicomVolTextureFactory.FULLY_LOADED.equals(command);
    if (fullyLoaded || DicomVolTextureFactory.PARTIALLY_LOADED.equals(command)) {
      if (event.getNewValue() instanceof DicomVolTexture texture) {
        for (var view : cellManager) {
          if (view instanceof View3d v) {
            if (fullyLoaded) {
              v.getCamera().resetAll();
              v.setVolTexture(texture);
            } else {
              v.display();
            }
          }
        }
        if (fullyLoaded) {
          build.complete();
        }
      }
    } else if (DicomVolTextureFactory.LOAD_FAILED.equals(command)) {
      build.fail(new IllegalStateException("Cannot build the 3D volume texture"));
    }

    if (event instanceof ObservableEvent e) {
      ObservableEvent.BasicAction action = e.getActionCommand();
      if (ObservableEvent.BasicAction.REMOVE.equals(action)) {
        removeContent(e);
      }
    }
  }

  /**
   * Overridden because this Container can be closed before the first call to setSelected.
   *
   * <p>If that happens, all toolbars get visible and viewer not. Need a way out.
   *
   * @param selected true if selected
   */
  @Override
  public void setSelected(boolean selected) {
    if (!isShowing()) {
      return;
    }
    if (selected) {
      eventManager.setSelectedView2dContainer(this);
    }
    super.setSelected(selected);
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

  @Override
  public boolean isViewType(Class defaultClass, String type) {
    if (defaultClass != null) {
      try {
        Class clazz = Class.forName(type);
        return defaultClass.isAssignableFrom(clazz);
      } catch (Exception e) {
        LOGGER.error("Checking view type", e);
      }
    }
    return false;
  }

  @Override
  public int getViewTypeNumber(MigLayoutModel layout, Class defaultClass) {
    return View3DFactory.getViewTypeNumber(layout, defaultClass);
  }

  @Override
  public ViewCanvas<DicomImageElement> createDefaultView(String classType) {
    try {
      return new View3d(eventManager, null);
    } catch (Exception e) {
      LOGGER.error("Cannot create a 3D view: {}", e.getMessage());
    }
    return null;
  }

  @Override
  public Component createComponent(String clazz) {
    if (isViewType(View3d.class, clazz)) {
      return createDefaultView(clazz).getJComponent();
    }

    try {
      // FIXME use classloader.loadClass or injection
      Class cl = Class.forName(clazz);
      JComponent component = (JComponent) cl.newInstance();
      if (component instanceof SeriesViewerListener) {
        eventManager.addSeriesViewerListener((SeriesViewerListener) component);
      }
      return component;

    } catch (Exception e) {
      LOGGER.error("Cannot create {}", clazz, e);
    }
    return null;
  }

  @Override
  public Class<?> getSeriesViewerClass() {
    return View3d.class;
  }

  @Override
  public boolean supportsViewportPanes() {
    // 3D views own their volume rendering and must never be tiled
    return false;
  }

  @Override
  public MigLayoutModel getDefaultLayoutModel() {
    return VIEWS_vr;
  }

  @Override
  public WtoolBar getStatusBar() {
    return null;
  }

  @Override
  public List<Action> getExportActions() {
    var selected = getSelectedViewCanvas();
    return selected == null ? null : selected.getExportActions();
  }

  @Override
  public List<Action> getPrintActions() {
    String title = Messages.getString("View3DContainer.print_layout");
    return List.of(
        new DefaultAction(
            title,
            ResourceUtil.getIcon(ActionIcon.PRINT),
            _ -> DocumentPrintDialog.show(this, title, printDocument(title))));
  }

  /**
   * The layout, or its selected view, as a one-page document. Its settings: the content, what the
   * views show (the display choice of the screenshot dialog) and an optional header line.
   */
  private DocumentPrintDialog.Document printDocument(String title) {
    JRadioButton layoutRadio =
        new JRadioButton(org.weasis.core.Messages.getString("PrintDialog.current_layout"), true);
    JRadioButton viewRadio =
        new JRadioButton(org.weasis.core.Messages.getString("PrintDialog.selected_view"));
    ButtonGroup content = new ButtonGroup();
    content.add(layoutRadio);
    content.add(viewRadio);
    DisplayProfileSelector display = new DisplayProfileSelector(this::getSelectedViewCanvas);
    JCheckBox header = new JCheckBox(org.weasis.core.Messages.getString("PrintDialog.header"));
    DocumentPrintDialog.Document image =
        DocumentPrintDialog.ofImage(
            () -> captureForPrint(viewRadio.isSelected(), display.getSelection()),
            () -> header.isSelected() ? headerText() : null,
            title);
    boolean severalViews = getImagePanels().size() > 1;
    return new DocumentPrintDialog.Document() {
      @Override
      public Pageable paginate(PageFormat format) {
        return image.paginate(format);
      }

      @Override
      public PageSpec.Orientation defaultOrientation() {
        return getWidth() > getHeight()
            ? PageSpec.Orientation.LANDSCAPE
            : PageSpec.Orientation.PORTRAIT;
      }

      @Override
      public String jobName() {
        return title;
      }

      @Override
      public List<DocumentPrintDialog.Option> options(Runnable onChange) {
        layoutRadio.addActionListener(_ -> onChange.run());
        viewRadio.addActionListener(_ -> onChange.run());
        display.setOnChange(onChange);
        header.addActionListener(_ -> onChange.run());
        List<DocumentPrintDialog.Option> options = new ArrayList<>();
        if (severalViews) {
          JPanel contentRow = new JPanel(new MigLayout("insets 0, gapx 15lp")); // NON-NLS
          contentRow.add(layoutRadio);
          contentRow.add(viewRadio);
          options.add(
              new DocumentPrintDialog.Option(
                  new JLabel(
                      Bundles.field(org.weasis.core.Messages.getString("PrintDialog.content"))),
                  contentRow));
        }
        JPanel displayRow = new JPanel(new MigLayout("insets 0")); // NON-NLS
        displayRow.add(display);
        displayRow.add(display.getEditButton());
        options.add(new DocumentPrintDialog.Option(display.createLabel(), displayRow));
        options.add(new DocumentPrintDialog.Option(null, header));
        return options;
      }
    };
  }

  private String headerText() {
    ViewCanvas<DicomImageElement> view = getSelectedViewCanvas();
    return view == null ? "" : PageHeader.describe(view.getImage(), view.getSeries());
  }

  /**
   * The layout, or the selected view alone, as displayed: a rendered view has no print pipeline, so
   * the page holds the pixels of the screen. Each view shows what {@code display} gives for it, for
   * the time of the paint. Runs under the identity mask bound by the caller.
   */
  private BufferedImage captureForPrint(
      boolean selectedView, Function<ViewCanvas<?>, DisplayProfile> display) {
    ViewCanvas<DicomImageElement> selected = getSelectedViewCanvas();
    if (getWidth() <= 0 || getHeight() <= 0 || (selectedView && selected == null)) {
      return null;
    }
    List<Runnable> restores = new ArrayList<>();
    FrameGrabber grabber;
    if (selectedView) {
      // A single view applies the display choice itself
      grabber = new FrameGrabber(CaptureScope.VIEW, selected, this, null, 1.0);
      grabber.setDisplayProfile(display);
    } else {
      for (ViewCanvas<DicomImageElement> view : getImagePanels()) {
        if (view instanceof LiveCaptureView live) {
          restores.add(live.beginCapture(display.apply(view)));
        }
      }
      grabber = new FrameGrabber(CaptureScope.CONTAINER, selected, this, null, 1.0);
    }
    grabber.prepare();
    try {
      return grabber.grab();
    } finally {
      grabber.release();
      restores.forEach(Runnable::run);
    }
  }

  @Override
  public List<SyncOption> getSyncOptions() {
    return SYNC_OPTIONS_3D;
  }

  @Override
  public boolean isAutoSyncContainerScoped() {
    return true;
  }

  @Override
  public List<MigLayoutModel> getLayoutList() {
    return LAYOUT_LIST;
  }

  public Map<String, List<SegRegion<?>>> getRegionMap() {
    return regionMap;
  }

  /**
   * The tool lives in the list shared by every container of this type, for as long as the
   * application: built here, without an enclosing container, it does not keep the first container
   * opened (its views, its series) after it is closed.
   */
  private static MiniTool miniTool(
      org.weasis.core.ui.editor.image.ImageViewerEventManager<?> manager) {
    return new MiniTool(MiniTool.BUTTON_NAME) {

      @Override
      public SliderChangeListener[] getActions() {
        ArrayList<SliderChangeListener> listeners = new ArrayList<>(3);
        manager.getAction(ActionVol.SCROLLING).ifPresent(listeners::add);
        manager.getAction(ActionW.ZOOM).ifPresent(listeners::add);
        manager.getAction(ActionW.ROTATION).ifPresent(listeners::add);
        return listeners.toArray(new SliderChangeListener[0]);
      }
    };
  }
}
