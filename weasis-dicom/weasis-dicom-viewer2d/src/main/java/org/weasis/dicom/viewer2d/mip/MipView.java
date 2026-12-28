/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.viewer2d.mip;

import java.awt.Cursor;
import java.awt.event.InputEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.event.MouseWheelListener;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import javax.swing.Timer;
import org.dcm4che3.data.Tag;
import org.joml.Vector3d;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.explorer.ObservableEvent;
import org.weasis.core.api.explorer.model.DataExplorerModel;
import org.weasis.core.api.gui.task.TaskInterruptionException;
import org.weasis.core.api.gui.util.ActionW;
import org.weasis.core.api.gui.util.Feature;
import org.weasis.core.api.gui.util.Feature.SliderChangeListenerValue;
import org.weasis.core.api.gui.util.Filter;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.image.OpManager;
import org.weasis.core.api.image.WindowOp;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.provenance.Provenance;
import org.weasis.core.api.service.AuditLog;
import org.weasis.core.ui.editor.SeriesViewerFactory;
import org.weasis.core.ui.editor.ViewerOpenOptions;
import org.weasis.core.ui.editor.ViewerPlacement;
import org.weasis.core.ui.editor.ViewerPluginBuilder;
import org.weasis.core.ui.editor.image.ImageViewerEventManager;
import org.weasis.core.ui.editor.image.ImageViewerPlugin;
import org.weasis.core.ui.editor.image.SynchCineEvent;
import org.weasis.core.ui.editor.image.ViewCanvas;
import org.weasis.core.ui.editor.image.ViewSynchData;
import org.weasis.core.ui.model.utils.bean.PanPoint;
import org.weasis.core.ui.model.utils.bean.PanPoint.State;
import org.weasis.core.util.FileUtil;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.utils.DicomMediaUtils;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.viewer2d.Messages;
import org.weasis.dicom.viewer2d.View2d;

/**
 * MIP (Maximum/Mean/Minimum Intensity Projection) view with responsive UI. Heavy work runs in
 * background threads; EDT is used only for UI updates.
 */
public class MipView extends View2d {
  private static final Logger LOGGER = LoggerFactory.getLogger(MipView.class);

  public static final class MipViewType extends Feature<MipView.Type> {
    public MipViewType(String title, String command, int keyEvent, int modifier, Cursor cursor) {
      super(title, command, keyEvent, modifier, cursor);
    }
  }

  public static final MipViewType MIP =
      new MipViewType(Messages.getString("MipView.mip"), "mip", 0, 0, null); // NON-NLS
  public static final SliderChangeListenerValue MIP_THICKNESS =
      new SliderChangeListenerValue(
          Messages.getString("MipView.img_extend"), "mip_thick", 0, 0, null); // NON-NLS

  public enum Type {
    NONE(Messages.common("none"), 0),
    MIN(Messages.getString("MipPopup.min"), 1),
    MEAN(Messages.getString("MipPopup.mean"), 2),
    MAX(Messages.getString("MipPopup.max"), 3);

    final String title;
    final int id;

    Type(String title, int id) {
      this.title = title;
      this.id = id;
    }

    public int getId() {
      return id;
    }

    public String getTitle() {
      return title;
    }

    @Override
    public String toString() {
      return title;
    }
  }

  private final Path viewCacheDir = createViewCacheDir();

  private volatile Thread process; // NOSONAR replaced as a whole

  private volatile DicomImageElement centerImage; // NOSONAR volatile only guarantees visibility
  private volatile int currentIndex = 0;
  private volatile Type lastBuiltType;
  private volatile Integer lastBuiltExtend;
  private volatile boolean pendingCrosslineUpdate = false;
  private volatile boolean pendingSeriesChange = false;
  private volatile boolean crosshairRebuildPending = false;

  public MipView(ImageViewerEventManager<DicomImageElement> eventManager) {
    super(eventManager);
    // Remove PR and KO buttons: the slab is edited from the corner text and the context menu
    getViewButtons().clear();
  }

  /** Rebuilds the projection once the wheel stops, not at each notch. */
  private Timer slabWheelTimer;

  private MouseWheelListener slabWheel;

  @Override
  public synchronized void iniDefaultMouseListener() {
    super.iniDefaultMouseListener();
    if (slabWheel == null) {
      slabWheel = this::slabWheelMoved;
    }
    addMouseWheelListener(slabWheel);
  }

  /** Alt+wheel changes the thickness of the slab, as in the MPR views. */
  private void slabWheelMoved(MouseWheelEvent e) {
    if (e.isConsumed() || (e.getModifiersEx() & InputEvent.ALT_DOWN_MASK) == 0) {
      return;
    }
    e.consume();
    Integer extend = (Integer) getActionValue(MIP_THICKNESS.cmd());
    int max = series == null ? 1 : Math.max(series.size(null) / 2, 1);
    int next = Math.clamp((long) (extend == null ? 1 : extend) + e.getWheelRotation(), 1, max);
    if (extend != null && extend == next) {
      return;
    }
    setActionsInView(MIP_THICKNESS.cmd(), next);
    repaint();
    if (slabWheelTimer == null) {
      slabWheelTimer =
          new Timer(
              300,
              _ -> {
                activateCrosslinesUpdate();
                buildMip(this);
              });
      slabWheelTimer.setRepeats(false);
    }
    slabWheelTimer.restart();
  }

  @Override
  protected void initActionWState() {
    super.initActionWState();
    // Propagate the preset
    OpManager disOp = getDisplayOpManager();
    disOp.setParamValue(WindowOp.OP_NAME, ActionW.DEFAULT_PRESET.cmd(), false);
  }

  @Override
  public void setSeries(MediaSeries<DicomImageElement> newSeries, DicomImageElement selectedMedia) {
    pendingSeriesChange = true;
    // A new series invalidates any crosshair captured from the previous one.
    lastCrosshairPosition = null;
    super.setSeries(newSeries, selectedMedia);
  }

  public void initMIPSeries(ViewCanvas<DicomImageElement> selView) {
    if (selView != null) {
      setSeries(selView.getSeries(), selView.getImage());

      actionsInView.put(MIP_THICKNESS.cmd(), 2);
      actionsInView.put(MipView.MIP.cmd(), MipView.Type.MAX);
      actionsInView.put("no.ko", true);
      actionsInView.put(ActionW.SORT_STACK.cmd(), selView.getActionValue(ActionW.SORT_STACK.cmd()));
      actionsInView.put(
          ActionW.INVERSE_STACK.cmd(), selView.getActionValue(ActionW.INVERSE_STACK.cmd()));
      actionsInView.put(
          ActionW.FILTERED_SERIES.cmd(), selView.getActionValue(ActionW.FILTERED_SERIES.cmd()));
    }
  }

  @Override
  protected boolean followsDefaultPreset() {
    return false;
  }

  @Override
  public void setImage(DicomImageElement img) {
    if (img == getImage()) {
      return; // No change, skip everything
    }
    // Resolve and cache the index of the incoming image inside the filtered/sorted original series
    // so that SeriesBuilder uses the exact same position as the center of the slab, independently
    // of when the scroll-slider EDT update arrives.
    if (series instanceof DicomSeries s) {
      @SuppressWarnings("unchecked")
      int idx =
          s.getImageIndex(
              img,
              (Filter<DicomImageElement>) actionsInView.get(ActionW.FILTERED_SERIES.cmd()),
              getCurrentSortComparator());
      if (idx >= 0) {
        currentIndex = idx;
      }
    }

    Type mipType = (Type) getActionValue(MipView.MIP.cmd());
    if (mipType == null || mipType == Type.NONE || series == null || img == null) {
      setMip(img);
      return;
    }

    Integer extend = (Integer) getActionValue(MIP_THICKNESS.cmd());
    if (img == centerImage && mipType == lastBuiltType && Objects.equals(extend, lastBuiltExtend)) {
      return;
    }
    pendingCrosslineUpdate = !Objects.equals(extend, lastBuiltExtend);
    buildMip(this);
  }

  /**
   * Records the original-series image at the center of the MIP slab together with the parameters
   * used to produce it. Called from the background build thread. The three values are read together
   * by {@link #setImage} to detect a no-op rebuild.
   */
  public void setCenterImage(DicomImageElement img, Type mipType, Integer extend) {
    centerImage = img;
    lastBuiltType = mipType;
    lastBuiltExtend = extend;
  }

  /**
   * Returns the 0-based index of the <em>centre image</em> of the current MIP slab inside the
   * original series.
   *
   * <p>{@link #currentIndex} is updated every time {@link #setImage(DicomImageElement)} resolves
   * the received image's position in the filtered/sorted series, so it always reflects the correct
   * slab-centre position without requiring another series lookup here.
   */
  @Override
  public int getFrameIndex() {
    return currentIndex;
  }

  public boolean isProcessRunning() {
    return process != null;
  }

  /** The build is over once its result is displayed, unless a newer build replaced it. */
  private synchronized void buildFinished(Thread build) {
    if (process == build) {
      process = null;
    }
  }

  protected synchronized void stopCurrentProcess() {
    Thread t = process;
    if (t != null) {
      process = null;
      t.interrupt();
    }
  }

  public void exitMipMode(MediaSeries<DicomImageElement> series, DicomImageElement selectedDicom) {
    // Reset current process
    setActionsInView(MipView.MIP.cmd(), null);
    setActionsInView(MipView.MIP_THICKNESS.cmd(), null);

    setMip(null);
    FileUtil.delete(viewCacheDir);

    // Capture manual sync targets BEFORE the view is disposed so the wiring can be transferred
    // to the replacement View2d (disposeView → resetSynchState clears the per-view link).
    List<ViewCanvas<DicomImageElement>> manualSyncTargets = collectManualSyncTargets();

    // When no explicit target image is given, restore the slab-centre position so the replacement
    // view opens at the same frame the user was looking at rather than jumping to the first image.
    DicomImageElement targetImage = selectedDicom != null ? selectedDicom : centerImage;

    ImageViewerPlugin<DicomImageElement> container = getEventManager().getSelectedView2dContainer();
    container.setSelectedAndGetFocus();
    View2d newView2d = new View2d(getEventManager());
    newView2d.registerDefaultListeners();
    newView2d.setSeries(series, targetImage);
    container.replaceView(this, newView2d);

    // Re-establish manual sync on the successor view using the same slice-position offsets.
    if (!manualSyncTargets.isEmpty()) {
      for (ViewCanvas<DicomImageElement> target : manualSyncTargets) {
        newView2d.syncManuallyWith(target);
      }
      getEventManager().updateAllListeners(container, container.getSynchView());
    }

    pendingCrosslineUpdate = true;
    updateCrosslines();
  }

  /**
   * Returns the list of views that this MIP view is currently manually synchronized with, so that
   * the wiring can be transferred to a replacement view before this view is disposed.
   */
  @SuppressWarnings("unchecked")
  private List<ViewCanvas<DicomImageElement>> collectManualSyncTargets() {
    ViewSynchData sd = (ViewSynchData) getActionValue(ActionW.SYNCH_LINK.cmd());
    if (sd == null || !sd.isManualSynchActivated()) {
      return Collections.emptyList();
    }
    List<ViewCanvas<DicomImageElement>> targets = new ArrayList<>();
    for (ViewSynchData.ManualSyncData msd : sd.getManualSyncDataSet()) {
      targets.add((ViewCanvas<DicomImageElement>) msd.getTargetPane());
    }
    return targets;
  }

  /**
   * Puts a MIP view in the place of that view in its container, on the same series, image and stack
   * order; the projection parameters are the caller's to set before building.
   *
   * @return the MIP view, or {@code null} when the view cannot be replaced (a tile of a TILED pane)
   */
  public static MipView swapIn(
      ImageViewerEventManager<DicomImageElement> eventManager,
      ImageViewerPlugin<DicomImageElement> container,
      ViewCanvas<DicomImageElement> view) {
    MipView mip = new MipView(eventManager);
    mip.registerDefaultListeners();
    mip.initMIPSeries(view);
    if (!container.replaceView(view, mip)) {
      mip.disposeView();
      return null;
    }
    return mip;
  }

  /** The distance between the positions of two consecutive images in mm, 0 when unknown. */
  private static double sliceSpacing(MediaSeries<DicomImageElement> series) {
    if (series == null || series.size(null) < 2) {
      return 0;
    }
    DicomImageElement first = series.getMedia(0, null, null);
    DicomImageElement second = series.getMedia(1, null, null);
    if (first == null || second == null) {
      return 0;
    }
    return Math.abs(
        DicomMediaUtils.getSlicePositionValue(second)
            - DicomMediaUtils.getSlicePositionValue(first));
  }

  private static double sliceThickness(MediaSeries<DicomImageElement> series) {
    DicomImageElement first = series == null ? null : series.getMedia(0, null, null);
    Double thickness =
        first == null ? null : TagD.getTagValue(first, Tag.SliceThickness, Double.class);
    return thickness == null ? 0 : thickness;
  }

  /**
   * The thickness in mm of a slab of that many images on each side of the center, the distance
   * between its outer images plus one slice; 0 when the positions are unknown.
   */
  public static double slabThickness(MediaSeries<DicomImageElement> series, int extent) {
    double spacing = sliceSpacing(series);
    return spacing > 0 ? 2 * extent * spacing + sliceThickness(series) : 0;
  }

  /** The number of images on each side of the center for a slab of that thickness in mm. */
  public static int slabExtent(MediaSeries<DicomImageElement> series, double thickness) {
    double spacing = sliceSpacing(series);
    if (spacing <= 0 || thickness <= 0) {
      return 2;
    }
    return Math.max(1, (int) Math.round((thickness - sliceThickness(series)) / (2 * spacing)));
  }

  public static void buildMip(final MipView view) {
    Runnable runnable = buildMipRunnable(view, false);
    if (runnable != null) {
      view.process = Thread.ofVirtual().name(Messages.getString("MipView.build")).start(runnable);
    }
  }

  public static Runnable buildMipRunnable(final MipView view, final boolean fullSeries) {
    if (view == null) {
      return null;
    }
    view.stopCurrentProcess();

    Type mipType = (Type) view.getActionValue(MipView.MIP.cmd());
    Integer extend = (Integer) view.getActionValue(MIP_THICKNESS.cmd());
    MediaSeries<DicomImageElement> ser = view.series;
    if (ser == null || extend == null || extend <= 0 || mipType == null || mipType == Type.NONE) {
      return null; // Nothing to compute for NONE mode or missing data
    }

    return () -> {
      final List<DicomImageElement> dicoms = new ArrayList<>();
      try {
        SeriesBuilder.applyMipParameters(view, ser, dicoms, mipType, extend, fullSeries);
      } catch (TaskInterruptionException e) {
        dicoms.clear();
        LOGGER.info(e.getMessage());
      } catch (Throwable t) {
        dicoms.clear();
        AuditLog.logError(LOGGER, t, "Mip rendering error"); // NON-NLS
      } finally {
        Thread build = Thread.currentThread();
        GuiExecutor.execute(
            () -> {
              view.handleMipResult(dicoms, ser);
              view.buildFinished(build);
            });
      }
    };
  }

  private void handleMipResult(
      List<DicomImageElement> dicomImages, MediaSeries<DicomImageElement> ser) {
    if (dicomImages.isEmpty()) {
      return;
    }
    if (dicomImages.size() == 1) {
      setMip(dicomImages.getFirst());
      return;
    }

    DicomImageElement first = dicomImages.getFirst();
    DicomSeries s = new DicomSeries(TagD.getTagValue(first, Tag.SeriesInstanceUID, String.class));
    s.addAll(dicomImages);
    first.getMediaReader().writeMetaData(s);
    s.setTag(TagW.Derivation, "MIP"); // NON-NLS
    s.setTag(
        TagW.Provenance,
        Provenance.computed(
            "mip:build", // NON-NLS
            "Maximum intensity projection", // NON-NLS
            List.of(
                Provenance.header(
                    "(0020,000E)", // NON-NLS
                    TagD.getTagValue(ser, Tag.SeriesInstanceUID, String.class)))));

    DataExplorerModel model = (DataExplorerModel) ser.getTagValue(TagW.ExplorerModel);
    if (model instanceof DicomModel dicomModel) {
      MediaSeriesGroup study = dicomModel.getParent(ser, DicomModel.study);
      openSeries(s, model, dicomModel, study, false);
    }
  }

  public static void openSeries(
      DicomSeries s,
      DataExplorerModel model,
      DicomModel dicomModel,
      MediaSeriesGroup study,
      boolean openTab) {
    if (study != null) {
      s.setTag(TagW.ExplorerModel, dicomModel);
      dicomModel.addHierarchyNode(study, s);
      dicomModel.firePropertyChange(
          new ObservableEvent(ObservableEvent.BasicAction.ADD, dicomModel, null, s));
    }
    if (openTab) {
      SeriesViewerFactory factory = GuiUtils.getUICore().getViewerFactory(s.getMimeType());
      new ViewerPluginBuilder(
              factory,
              List.of(s),
              model,
              ViewerOpenOptions.builder().placement(ViewerPlacement.newTab()).build())
          .open();
    }
  }

  protected void setMip(DicomImageElement dicom) {
    DicomImageElement oldImage = getImage();
    if (dicom != null) {
      if (oldImage != null && !pendingSeriesChange) {
        // Preserve the current zoom level when updating the MIP slab (e.g. while scrolling).
        // Without this guard, DefaultView2d.resetZoom() would reset to BEST_FIT on every update
        // because the scroll handler restores ZOOM_TYPE_CMD before the async build finishes.
        Object oldZoomType = actionsInView.get(ViewCanvas.ZOOM_TYPE_CMD);
        actionsInView.put(ViewCanvas.ZOOM_TYPE_CMD, ZoomType.CURRENT);
        super.setImage(dicom);
        actionsInView.put(ViewCanvas.ZOOM_TYPE_CMD, oldZoomType);
      } else {
        // Either no previous image (first load) or a new series was dropped – use best-fit so
        // the image is not shown with a stale zoom level from the previous series.
        pendingSeriesChange = false;
        super.setImage(dicom);
      }
    } else {
      // Clear the displayed image
      pendingSeriesChange = false;
      super.setImage(null);
    }

    if (oldImage == null) {
      eventManager.updateComponentsListener(this);
    } else {
      cleanupOldImageAsync(oldImage);
    }
    restoreCrosshair();
    updateCrosslines();
  }

  private void restoreCrosshair() {
    if (!crosshairRebuildPending) {
      return;
    }
    crosshairRebuildPending = false;
    Vector3d p3 = lastCrosshairPosition;
    if (p3 == null || getImage() == null) {
      return;
    }
    ViewSynchData synchData = (ViewSynchData) getActionValue(ActionW.SYNCH_LINK.cmd());
    if (synchData != null && synchData.isAutoSynchActivated()) {
      // super: redrawing here is the restore itself, not a new cursor move, so it must not
      // re-arm crosshairRebuildPending.
      super.computeCrosshair(p3, new PanPoint(State.MOVE));
      repaint();
    }
  }

  @Override
  public void computeCrosshair(Vector3d p3, PanPoint panPoint) {
    super.computeCrosshair(p3, panPoint);
    // A 3D-cursor move on a MIP view schedules an async slab rebuild that will discard these
    // graphics; flag it so the rebuild's setMip() redraws the crosshair.
    if (p3 != null && panPoint != null && panPoint.getState() != State.DRAGEND) {
      crosshairRebuildPending = true;
    }
  }

  @Override
  public void propertyChange(SynchCineEvent synch) {
    // A scroll/cine sync is not a 3D-cursor move: drop any pending crosshair restore so the
    // rebuild it triggers leaves the crosshair off.
    crosshairRebuildPending = false;
    super.propertyChange(synch);
  }

  void activateCrosslinesUpdate() {
    pendingCrosslineUpdate = true;
  }

  void updateCrosslines() {
    // Force drawing crosslines only when the MIP thickness changed
    if (pendingCrosslineUpdate) {
      pendingCrosslineUpdate = false;
      eventManager
          .getAction(ActionW.SCROLL_SERIES)
          .ifPresent(a -> a.stateChanged(a.getSliderModel()));
    }
  }

  private void cleanupOldImageAsync(DicomImageElement oldImage) {
    Path filePath = oldImage.getFilePath();
    if (filePath == null || !filePath.startsWith(viewCacheDir)) {
      return;
    }
    Thread.ofVirtual()
        .name("MIP-Cleanup")
        .start(
            () -> {
              try {
                oldImage.dispose();
                oldImage.removeImageFromCache();
              } catch (Throwable t) {
                LOGGER.warn("Error during MIP cleanup", t);
              }
            });
  }

  /** Returns the per-view cache directory where this view writes its MIP temp files. */
  public Path getCacheDir() {
    return viewCacheDir;
  }

  /**
   * Creates a unique subdirectory under {@link SeriesBuilder#MIP_CACHE_DIR} for this view instance.
   * Falls back to the shared root directory if creation fails (safe: the old shared-directory
   * behavior is preserved in that unlikely case).
   */
  private static Path createViewCacheDir() {
    try {
      return Files.createTempDirectory(SeriesBuilder.MIP_CACHE_DIR, "view_"); // NON-NLS
    } catch (IOException e) {
      LOGGER.warn("Cannot create per-view MIP cache directory, falling back to shared dir", e);
      return SeriesBuilder.MIP_CACHE_DIR;
    }
  }
}
