/*
 * Copyright (c) 2025 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.viewer2d.fusion;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.dcm4che3.data.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.image.OpManager;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.ui.editor.image.ImageViewerPlugin;
import org.weasis.core.ui.editor.image.ViewCanvas;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.HiddenSeriesManager;
import org.weasis.dicom.codec.HiddenSpecialElement;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.viewer2d.EventManager;
import org.weasis.dicom.viewer2d.mpr.MprView;
import org.weasis.dicom.viewer2d.mpr.Volume;
import org.weasis.dicom.viewer2d.mpr.VolumeService;
import org.weasis.opencv.op.lut.ByteLut;
import org.weasis.opencv.op.lut.colormap.ColorMap;

/**
 * Stateless helpers shared by the fusion EventManager actions: they apply a parameter to every pane
 * of the selected container (so MPR planes stay in sync), build the resampled PET volume off the
 * EDT, and list the study series compatible with the displayed base series.
 */
public final class FusionController {

  private static final Logger LOGGER = LoggerFactory.getLogger(FusionController.class);

  private static final Set<MediaSeries<DicomImageElement>> buildingVolumes =
      ConcurrentHashMap.newKeySet();

  private FusionController() {}

  /** {@code true} while the rectified volume of the given overlay series is being built. */
  public static boolean isVolumeBuilding(Object series) {
    return series instanceof MediaSeries<?> ms && buildingVolumes.contains(ms);
  }

  /** Every pane of the selected container, whatever it displays. */
  private static List<ViewCanvas<DicomImageElement>> containerViews() {
    ImageViewerPlugin<DicomImageElement> container =
        EventManager.getInstance().getSelectedView2dContainer();
    return container == null ? List.of() : container.getView2ds();
  }

  /**
   * The panes a fusion change applies to: the selected one. Fusion is per-view, so the other panes
   * of a layout keep whatever they show — the same series left unfused for comparison as much as an
   * unrelated one, or the functional series itself.
   *
   * <p>MPR is the exception: its panes are three planes of a single acquisition and only ever show
   * that one volume, so they take the change together and stay in sync.
   */
  private static List<ViewCanvas<DicomImageElement>> targetViews() {
    ViewCanvas<DicomImageElement> selected = EventManager.getInstance().getSelectedViewPane();
    if (selected == null) {
      return List.of();
    }
    return selected instanceof MprView ? containerViews() : List.of(selected);
  }

  /**
   * Captures the active fusion configuration of {@code view}, or {@code null} when fusion is off or
   * has no overlay series. Used to seed a newly opened MPR with the 2D view's fusion.
   */
  public static FusionState snapshot(ViewCanvas<DicomImageElement> view) {
    if (view == null) {
      return null;
    }
    OpManager disOp = view.getDisplayOpManager();
    boolean enabled =
        disOp
            .getParamValue(FusionOp.OP_NAME, FusionOp.P_FUSION_ENABLED, Boolean.class)
            .orElse(Boolean.FALSE);
    if (!enabled
        || !(disOp.getParamValue(FusionOp.OP_NAME, FusionOp.P_FUSION_SERIES).orElse(null)
            instanceof MediaSeries<?> series)) {
      return null;
    }
    ByteLut lut =
        disOp.getParamValue(FusionOp.OP_NAME, FusionOp.P_FUSION_LUT).orElse(null)
                instanceof ByteLut l
            ? l
            : null;
    FusionWindow window =
        disOp
            .getParamValue(FusionOp.OP_NAME, FusionOp.P_FUSION_WINDOW, FusionWindow.class)
            .orElse(null);
    double base =
        disOp
            .getParamValue(FusionOp.OP_NAME, FusionOp.P_OPACITY_BASE, Double.class)
            .orElse(FusionOp.DEFAULT_BASE_OPACITY);
    double overlay =
        disOp
            .getParamValue(FusionOp.OP_NAME, FusionOp.P_OPACITY_OVERLAY, Double.class)
            .orElse(FusionOp.DEFAULT_OVERLAY_OPACITY);
    Volume<?, ?> volume =
        disOp.getParamValue(FusionOp.OP_NAME, FusionOp.P_FUSION_VOLUME).orElse(null)
                instanceof Volume<?, ?> v
            ? v
            : null;
    @SuppressWarnings("unchecked")
    MediaSeries<DicomImageElement> overlaySeries = (MediaSeries<DicomImageElement>) series;
    return new FusionState(overlaySeries, lut, window, base, overlay, volume);
  }

  /**
   * Applies an inherited {@link FusionState} to the given panes (typically the MPR planes). Reuses
   * the snapshot's volume when present, otherwise rebuilds it for the target geometry.
   */
  public static void applyState(List<ViewCanvas<DicomImageElement>> views, FusionState state) {
    if (state == null || views == null || views.isEmpty()) {
      return;
    }
    for (ViewCanvas<DicomImageElement> view : views) {
      OpManager disOp = view.getDisplayOpManager();
      disOp.setParamValue(FusionOp.OP_NAME, FusionOp.P_FUSION_SERIES, state.series());
      disOp.setParamValue(FusionOp.OP_NAME, FusionOp.P_FUSION_LUT, state.lut());
      disOp.setParamValue(FusionOp.OP_NAME, FusionOp.P_FUSION_WINDOW, state.window());
      disOp.setParamValue(FusionOp.OP_NAME, FusionOp.P_OPACITY_BASE, state.baseOpacity());
      disOp.setParamValue(FusionOp.OP_NAME, FusionOp.P_OPACITY_OVERLAY, state.overlayOpacity());
      if (state.volume() != null) {
        disOp.setParamValue(FusionOp.OP_NAME, FusionOp.P_FUSION_VOLUME, state.volume());
      }
      disOp.setParamValue(FusionOp.OP_NAME, FusionOp.P_FUSION_ENABLED, Boolean.TRUE);
      clearCache(disOp);
      view.getImageLayer().updateDisplayOperations();
    }
    EventManager.getInstance().refreshFusionWindowControl();
    if (state.volume() == null) {
      buildVolume(state.series());
    }
  }

  /**
   * Selects the overlay color map. A map anchored to physical values also declares the display
   * window (an SUVbw preset sets an SUVbw window), so it replaces the current one.
   */
  public static void applyLut(Object lut) {
    applyParam(FusionOp.P_FUSION_LUT, lut);
    ColorMap map = lut instanceof ByteLut byteLut ? byteLut.source() : null;
    ViewCanvas<DicomImageElement> view = targetViews().isEmpty() ? null : targetViews().getFirst();
    if (map == null || view == null) {
      return;
    }
    OpManager disOp = view.getDisplayOpManager();
    @SuppressWarnings("unchecked")
    MediaSeries<DicomImageElement> series =
        disOp.getParamValue(FusionOp.OP_NAME, FusionOp.P_FUSION_SERIES).orElse(null)
                instanceof MediaSeries<?> ms
            ? (MediaSeries<DicomImageElement>) ms
            : null;
    Volume<?, ?> volume =
        disOp.getParamValue(FusionOp.OP_NAME, FusionOp.P_FUSION_VOLUME).orElse(null)
                instanceof Volume<?, ?> v
            ? v
            : null;
    FusionWindow declared = FusionWindow.declaredBy(map, series, volume);
    if (declared != null) {
      applyParam(FusionOp.P_FUSION_WINDOW, declared);
    }
  }

  /** The map behind the overlay LUT of the first target pane, or null. */
  private static ColorMap currentMap() {
    if (targetViews().isEmpty()) {
      return null;
    }
    return targetViews()
                .getFirst()
                .getDisplayOpManager()
                .getParamValue(FusionOp.OP_NAME, FusionOp.P_FUSION_LUT)
                .orElse(null)
            instanceof ByteLut lut
        ? lut.source()
        : null;
  }

  /** Applies a FusionOp parameter to every pane of the current container. */
  public static void applyParam(String propertyName, Object value) {
    setParam(propertyName, value);
    if (FusionOp.P_FUSION_WINDOW.equals(propertyName)) {
      EventManager.getInstance().refreshFusionWindowControl();
    }
  }

  /**
   * Moves the top of the display window to {@code displayMax} (in its display unit), the bottom
   * unchanged. Leaves the window control alone: it is the caller.
   */
  public static void applyWindowTop(double displayMax) {
    FusionWindow window = currentWindow();
    if (window != null && Double.isFinite(displayMax) && displayMax > window.displayMin()) {
      setParam(FusionOp.P_FUSION_WINDOW, window.withDisplayMax(displayMax));
    }
  }

  /** The display window of the selected pane, or {@code null} when it has none. */
  public static FusionWindow currentWindow() {
    List<ViewCanvas<DicomImageElement>> views = targetViews();
    return views.isEmpty() ? null : windowOf(views.getFirst());
  }

  /** The display window of {@code view}, or {@code null} when it has none. */
  public static FusionWindow windowOf(ViewCanvas<DicomImageElement> view) {
    if (view == null) {
      return null;
    }
    return view.getDisplayOpManager()
        .getParamValue(FusionOp.OP_NAME, FusionOp.P_FUSION_WINDOW, FusionWindow.class)
        .orElse(null);
  }

  /**
   * Highest top the window of {@code view} can be given, in its display unit (see {@link
   * FusionWindow#displayTopLimit}), or {@code NaN} when it has no window.
   */
  @SuppressWarnings("unchecked")
  public static double windowTopLimit(ViewCanvas<DicomImageElement> view) {
    FusionWindow window = windowOf(view);
    if (window == null) {
      return Double.NaN;
    }
    OpManager disOp = view.getDisplayOpManager();
    MediaSeries<DicomImageElement> series =
        disOp.getParamValue(FusionOp.OP_NAME, FusionOp.P_FUSION_SERIES).orElse(null)
                instanceof MediaSeries<?> ms
            ? (MediaSeries<DicomImageElement>) ms
            : null;
    Volume<?, ?> volume =
        disOp.getParamValue(FusionOp.OP_NAME, FusionOp.P_FUSION_VOLUME).orElse(null)
                instanceof Volume<?, ?> v
            ? v
            : null;
    return window.displayTopLimit(FusionWindow.dataMax(series, volume));
  }

  private static void setParam(String propertyName, Object value) {
    // The cached overlays bake in the color LUT, the selected series and the resampled volume, so
    // they must be invalidated when any of those changes. Opacity is applied at composite time and
    // does not need a cache clear.
    boolean seriesChange = FusionOp.P_FUSION_SERIES.equals(propertyName);
    boolean clearCache =
        seriesChange
            || FusionOp.P_FUSION_LUT.equals(propertyName)
            || FusionOp.P_FUSION_WINDOW.equals(propertyName)
            || FusionOp.P_FUSION_VOLUME.equals(propertyName);
    for (ViewCanvas<DicomImageElement> view : targetViews()) {
      OpManager disOp = view.getDisplayOpManager();
      disOp.setParamValue(FusionOp.OP_NAME, propertyName, value);
      // A new overlay series invalidates the volume built for the previous one; drop it so fusion
      // falls back to the single-slice path until buildVolume() supplies the matching volume,
      // instead of reslicing the previous series' voxels. Its window is just as stale: dropping it
      // makes the op fall back to the new series' default until applyDefaultWindow() pushes one.
      if (seriesChange) {
        disOp.setParamValue(FusionOp.OP_NAME, FusionOp.P_FUSION_VOLUME, null);
        disOp.setParamValue(FusionOp.OP_NAME, FusionOp.P_FUSION_WINDOW, null);
      }
      if (clearCache) {
        clearCache(disOp);
      }
      view.getImageLayer().updateDisplayOperations();
    }
  }

  /**
   * The provisional window of an overlay series, measured on a single slice, or {@code null} when
   * it holds no image. Refined by {@link #buildVolume} once the whole series can be measured.
   */
  @SuppressWarnings("unchecked")
  public static FusionWindow provisionalWindow(Object series) {
    return series instanceof MediaSeries<?> ms
        ? FusionWindow.fromSlice((MediaSeries<DicomImageElement>) ms, currentMap())
        : null;
  }

  private static void clearCache(OpManager disOp) {
    disOp
        .getNode(FusionOp.OP_NAME)
        .ifPresent(
            node -> {
              if (node instanceof FusionOp fusionOp) {
                fusionOp.clearCache();
              }
            });
  }

  /**
   * Builds the rectified PET volume off the EDT so fusion can be resliced on any plane, then
   * applies it to every pane. Until the build completes, fusion falls back to the single-slice
   * path.
   */
  public static void buildVolume(Object selectedSeries) {
    if (!(selectedSeries instanceof MediaSeries)) {
      return;
    }
    @SuppressWarnings("unchecked")
    MediaSeries<DicomImageElement> overlaySeries = (MediaSeries<DicomImageElement>) selectedSeries;
    buildingVolumes.add(overlaySeries);
    ColorMap map = currentMap();
    // The window shown while the build runs; one the reader changed meanwhile is kept.
    FusionWindow shown = currentWindow();
    GuiExecutor.execute(FusionController::repaintViews);
    Thread worker =
        new Thread(
            () -> {
              VolumeService.Lease lease = null;
              try {
                // The service builds the volume once for every consumer; the panes take their own
                // leases as the volume is applied, this one bridges the build and the apply
                lease = VolumeService.getInstance().acquire(overlaySeries, true, null);
                Volume<?, ?> volume = lease.volume();
                if (volume.isBasic()) {
                  throw new IllegalStateException("The overlay cannot be rectified");
                }
                // Measured here rather than in applyVolume: it scans the voxels.
                FusionWindow window = FusionWindow.fromVolume(overlaySeries, volume, map);
                VolumeService.Lease bridge = lease;
                lease = null;
                GuiExecutor.execute(
                    () -> {
                      try {
                        applyVolume(overlaySeries, volume, window, shown);
                      } finally {
                        bridge.close();
                      }
                    });
              } catch (RuntimeException e) {
                LOGGER.warn("Cannot build the fusion volume of the overlay", e);
              } finally {
                if (lease != null) {
                  lease.close();
                }
                buildingVolumes.remove(overlaySeries);
                // The loading message is evaluated at paint time: repaint whatever the outcome so
                // it also disappears when the volume could not be built.
                GuiExecutor.execute(FusionController::repaintViews);
              }
            },
            "fusion-volume-builder"); // NON-NLS
    worker.setDaemon(true);
    worker.start();
  }

  /** Switches the fusion off on the pane, when it has one. */
  public static void clear(ViewCanvas<DicomImageElement> view) {
    if (snapshot(view) == null) {
      return;
    }
    OpManager disOp = view.getDisplayOpManager();
    disOp.setParamValue(FusionOp.OP_NAME, FusionOp.P_FUSION_ENABLED, Boolean.FALSE);
    disOp.setParamValue(FusionOp.OP_NAME, FusionOp.P_FUSION_SERIES, null);
    clearCache(disOp);
    view.getImageLayer().updateDisplayOperations();
    EventManager.getInstance().refreshFusionWindowControl();
  }

  /**
   * Gives the overlay volume of a pane that closes back to the service, which otherwise keeps it
   * for a view nobody sees anymore, even after its study left the explorer.
   */
  public static void release(ViewCanvas<DicomImageElement> view) {
    OpManager disOp = view.getDisplayOpManager();
    disOp.setParamValue(FusionOp.OP_NAME, FusionOp.P_FUSION_ENABLED, Boolean.FALSE);
    disOp.setParamValue(FusionOp.OP_NAME, FusionOp.P_FUSION_SERIES, null);
    clearCache(disOp);
  }

  /** Switches the fusion off on the panes whose overlay is that series, gone from the explorer. */
  public static void dropOverlay(List<ViewCanvas<DicomImageElement>> views, Object series) {
    for (ViewCanvas<DicomImageElement> view : views) {
      OpManager disOp = view.getDisplayOpManager();
      if (disOp.getParamValue(FusionOp.OP_NAME, FusionOp.P_FUSION_SERIES).orElse(null) != series) {
        continue;
      }
      disOp.setParamValue(FusionOp.OP_NAME, FusionOp.P_FUSION_ENABLED, Boolean.FALSE);
      disOp.setParamValue(FusionOp.OP_NAME, FusionOp.P_FUSION_SERIES, null);
      clearCache(disOp);
      view.getImageLayer().updateDisplayOperations();
    }
    EventManager.getInstance().refreshFusionWindowControl();
  }

  /** Repaints every pane of the selected container. */
  private static void repaintViews() {
    for (ViewCanvas<DicomImageElement> view : containerViews()) {
      view.getJComponent().repaint();
    }
  }

  /**
   * Applies an asynchronously built volume, but only to panes still showing {@code series}. The
   * user may have switched the overlay series (or turned fusion off) while the build ran, and two
   * builds can finish out of order; applying unconditionally would overlay the previous series'
   * voxels.
   *
   * <p>Scans the whole container rather than the current fusion targets: the selection can have
   * moved while the build ran, and carrying {@code series} as the overlay is the condition that
   * matters here.
   *
   * <p>The refined window only replaces {@code shown}, the provisional one the build started with:
   * a window the reader set in the meantime (moved top, other color map) is theirs to keep.
   */
  private static void applyVolume(
      MediaSeries<DicomImageElement> series,
      Volume<?, ?> volume,
      FusionWindow refined,
      FusionWindow shown) {
    for (ViewCanvas<DicomImageElement> view : containerViews()) {
      OpManager disOp = view.getDisplayOpManager();
      if (disOp.getParamValue(FusionOp.OP_NAME, FusionOp.P_FUSION_SERIES).orElse(null) != series) {
        continue;
      }
      disOp.setParamValue(FusionOp.OP_NAME, FusionOp.P_FUSION_VOLUME, volume);
      if (refined != null && Objects.equals(windowOf(view), shown)) {
        disOp.setParamValue(FusionOp.OP_NAME, FusionOp.P_FUSION_WINDOW, refined);
      }
      clearCache(disOp);
      view.getImageLayer().updateDisplayOperations();
    }
    EventManager.getInstance().refreshFusionWindowControl();
  }

  /**
   * Lists the same-study series that can be fused onto the displayed base series (see {@link
   * FusionCompatibility}).
   */
  @SuppressWarnings("unchecked")
  public static List<MediaSeries<DicomImageElement>> compatibleSeries(
      ViewCanvas<DicomImageElement> view) {
    List<MediaSeries<DicomImageElement>> result = new ArrayList<>();
    if (view == null || view.getSeries() == null) {
      return result;
    }
    if (!(view.getSeries().getTagValue(TagW.ExplorerModel) instanceof DicomModel model)) {
      return result;
    }
    // In MPR the displayed series is a derived reslice with a generated FrameOfReferenceUID;
    // resolve
    // the original acquisition series so study lookup and compatibility use the real values.
    MediaSeries<DicomImageElement> refSeries = resolveSourceSeries(view);
    MediaSeriesGroup study = model.getParent(refSeries, DicomModel.study);
    if (study == null) {
      return result;
    }
    for (MediaSeriesGroup seriesGroup : model.getChildren(study)) {
      if (seriesGroup instanceof MediaSeries<?> ms
          && FusionCompatibility.isCompatible(refSeries, (MediaSeries<DicomImageElement>) ms)) {
        result.add((MediaSeries<DicomImageElement>) ms);
      }
    }
    for (MediaSeries<DicomImageElement> hidden : hiddenImageSeries(refSeries)) {
      if (!result.contains(hidden) && FusionCompatibility.isCompatible(refSeries, hidden)) {
        result.add(hidden);
      }
    }
    return result;
  }

  /**
   * Image series carried by hidden elements referencing {@code base}, such as the dose grids of an
   * RT case; they are not children of the study node but can be overlaid all the same.
   */
  private static List<MediaSeries<DicomImageElement>> hiddenImageSeries(
      MediaSeries<DicomImageElement> base) {
    String uid = TagD.getTagValue(base, Tag.SeriesInstanceUID, String.class);
    Set<String> linked = HiddenSeriesManager.getInstance().reference2Series.get(uid);
    if (linked == null || linked.isEmpty()) {
      return List.of();
    }
    return HiddenSeriesManager.getHiddenElementsFromSeries(
            HiddenSpecialElement.class, linked.toArray(String[]::new))
        .stream()
        .map(HiddenSpecialElement::getImageSeries)
        .filter(Objects::nonNull)
        .distinct()
        .toList();
  }

  /**
   * DICOM Modality of the displayed base series (resolving the MPR source series), or {@code null}.
   */
  public static String baseModality(ViewCanvas<DicomImageElement> view) {
    return view == null || view.getSeries() == null ? null : modalityOf(resolveSourceSeries(view));
  }

  /** DICOM Modality of a series (e.g. CT, MR, PT, NM), or {@code null}. */
  public static String modalityOf(Object series) {
    return series instanceof MediaSeries<?> ms
        ? TagD.getTagValue(ms, Tag.Modality, String.class)
        : null;
  }

  /** Original acquisition series backing the view (the MPR source series, or the view's own). */
  private static MediaSeries<DicomImageElement> resolveSourceSeries(
      ViewCanvas<DicomImageElement> view) {
    if (view instanceof MprView mprView && mprView.getMprController() != null) {
      Volume<?, ?> volume = mprView.getMprController().getVolume();
      if (volume != null && volume.getStack() != null && volume.getStack().getSeries() != null) {
        return volume.getStack().getSeries();
      }
    }
    return view.getSeries();
  }
}
