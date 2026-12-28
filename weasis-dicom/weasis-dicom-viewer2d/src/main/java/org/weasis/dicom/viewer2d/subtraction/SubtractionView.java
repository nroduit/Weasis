/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.viewer2d.subtraction;

import java.awt.GridBagConstraints;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import org.dcm4che3.img.lut.PresetWindowLevel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.gui.util.ActionW;
import org.weasis.core.api.gui.util.Filter;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.util.ResourceUtil;
import org.weasis.core.api.util.ResourceUtil.ActionIcon;
import org.weasis.core.ui.editor.image.ImageViewerEventManager;
import org.weasis.core.ui.editor.image.ImageViewerPlugin;
import org.weasis.core.ui.editor.image.ViewButton;
import org.weasis.core.ui.editor.image.ViewCanvas;
import org.weasis.core.ui.editor.image.ViewSynchData;
import org.weasis.core.util.FileUtil;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.viewer2d.Messages;
import org.weasis.dicom.viewer2d.View2d;
import org.weasis.dicom.viewer2d.subtraction.SubtractionBuilder.MaskVolume;
import org.weasis.dicom.viewer2d.subtraction.SubtractionBuilder.Percentiles;
import org.weasis.dicom.viewer2d.subtraction.SubtractionCompatibility.Pairing;
import org.weasis.dicom.viewer2d.subtraction.SubtractionCompatibility.SlicePair;
import org.weasis.dicom.viewer2d.subtraction.SubtractionSpec.Dsa;
import org.weasis.opencv.op.lut.DefaultWlPresentation;

/**
 * A view that shows the series minus a mask live, slice by slice, before any series is built: the
 * counterpart of the MIP view for the subtraction. It scrolls the source series and, for every
 * slice it is asked to show, displays the difference computed off the EDT and cached in a directory
 * of its own. Changing the mask or the weight recomputes; building the series or leaving the
 * preview puts a plain view of the source back in the pane.
 */
public class SubtractionView extends View2d {

  private static final Logger LOGGER = LoggerFactory.getLogger(SubtractionView.class);

  private final Path viewCacheDir = createViewCacheDir();

  /** The preview shown for each source slice, for the current mask and weight. EDT only. */
  private final Map<DicomImageElement, DicomImageElement> previews = new HashMap<>();

  private MediaSeries<DicomImageElement> mask;
  private Dsa dsa;
  private boolean motionCorrection;
  private double factor = 1.0;
  private MaskVolume maskVolume;
  private boolean resampled;
  private Map<DicomImageElement, SlicePair> maskOf = Map.of();
  private List<SlicePair> pairList = List.of();
  private MediaSeries<DicomImageElement> pairedSeries;
  private Percentiles window;

  private volatile DicomImageElement sourceImage; // NOSONAR volatile only guarantees visibility
  private volatile boolean showingDifference;
  private volatile int currentIndex;
  private Thread process;
  private boolean pendingSeriesChange;

  public SubtractionView(ImageViewerEventManager<DicomImageElement> eventManager) {
    super(eventManager);
    getViewButtons().clear();
    getViewButtons().add(buildButton());
  }

  private ViewButton buildButton() {
    ViewButton button =
        new ViewButton(
            (invoker, x, y) -> {
              JPopupMenu popup = new JPopupMenu();
              JMenuItem build = new JMenuItem(Messages.getString("SubtractionTool.subtract"));
              build.addActionListener(e -> buildSeries());
              JMenuItem exit = new JMenuItem(Messages.getString("SubtractionTool.exit"));
              exit.addActionListener(e -> exitPreview());
              popup.add(build);
              popup.add(exit);
              popup.show(invoker, x, y);
            },
            ResourceUtil.getIcon(ActionIcon.MINUS, 24, 24),
            Messages.getString("SubtractionTool.title"));
    button.setVisible(true);
    button.setPosition(
        GridBagConstraints.NORTHEAST); // absolute side: a button drawn in the image corner
    return button;
  }

  /** Takes the series and the slice of the view this one replaces, then starts the preview. */
  public void initPreview(
      ViewCanvas<DicomImageElement> selView,
      MediaSeries<DicomImageElement> mask,
      double factor,
      Dsa dsa) {
    this.mask = mask;
    this.factor = factor;
    this.dsa = dsa;
    actionsInView.put("no.ko", true); // NON-NLS
    actionsInView.put(ActionW.SORT_STACK.cmd(), selView.getActionValue(ActionW.SORT_STACK.cmd()));
    actionsInView.put(
        ActionW.INVERSE_STACK.cmd(), selView.getActionValue(ActionW.INVERSE_STACK.cmd()));
    actionsInView.put(
        ActionW.FILTERED_SERIES.cmd(), selView.getActionValue(ActionW.FILTERED_SERIES.cmd()));
    setSeries(selView.getSeries(), selView.getImage());
  }

  public MediaSeries<DicomImageElement> getMask() {
    return mask;
  }

  public double getFactor() {
    return factor;
  }

  /** The mask taken from the frames of the run, null when the mask is another series. */
  public Dsa getDsa() {
    return dsa;
  }

  public boolean isMotionCorrection() {
    return motionCorrection;
  }

  /** Whether the mask is resliced onto the grid of the series, the grids differing. */
  public boolean isResampled() {
    pairs();
    return resampled;
  }

  /** The slice of the source series the view shows the difference of. */
  public DicomImageElement getSourceSlice() {
    return sourceImage;
  }

  /** The spec a build of what the view shows would use. */
  public SubtractionSpec spec() {
    if (dsa != null) {
      return SubtractionSpec.ofRun(SubtractionCommands.uidOf(series), dsa, factor)
          .withMotionCorrection(motionCorrection);
    }
    return new SubtractionSpec(
        SubtractionCommands.uidOf(series),
        SubtractionCommands.uidOf(mask),
        PhaseGrouper.phaseOf(series).map(PhaseGrouper.Phase::index).orElse(null),
        PhaseGrouper.phaseOf(mask).map(PhaseGrouper.Phase::index).orElse(null),
        factor,
        0,
        false,
        false,
        null,
        motionCorrection);
  }

  /** Changes the mask or its weight and recomputes the shown slice. EDT only. */
  public void setParameters(MediaSeries<DicomImageElement> mask, double factor) {
    setParameters(mask, factor, null);
  }

  /**
   * Changes the mask, its weight or the frames and shift of a run's mask, and recomputes the shown
   * slice. EDT only.
   */
  public void setParameters(MediaSeries<DicomImageElement> mask, double factor, Dsa dsa) {
    setParameters(mask, factor, dsa, motionCorrection);
  }

  /** As {@link #setParameters(MediaSeries, double, Dsa)}, with the motion correction. */
  public void setParameters(
      MediaSeries<DicomImageElement> mask, double factor, Dsa dsa, boolean motionCorrection) {
    if (mask == this.mask
        && factor == this.factor
        && Objects.equals(dsa, this.dsa)
        && motionCorrection == this.motionCorrection) {
      return;
    }
    this.mask = mask;
    this.factor = factor;
    this.dsa = dsa;
    this.motionCorrection = motionCorrection;
    showingDifference = false;
    discardPreviews();
    DicomImageElement source = sourceImage;
    if (source != null) {
      showDifference(source);
    }
  }

  @Override
  public void setSeries(MediaSeries<DicomImageElement> newSeries, DicomImageElement selectedMedia) {
    pendingSeriesChange = true;
    super.setSeries(newSeries, selectedMedia);
  }

  @Override
  protected boolean followsDefaultPreset() {
    return false;
  }

  @Override
  public void setImage(DicomImageElement img) {
    // A synchronization hands the source slice back while its difference is shown or computed
    if (img == getImage() || img == sourceImage || previews.containsValue(img)) {
      return;
    }
    if (series instanceof DicomSeries s && img != null) {
      @SuppressWarnings("unchecked")
      int index =
          s.getImageIndex(
              img,
              (Filter<DicomImageElement>) actionsInView.get(ActionW.FILTERED_SERIES.cmd()),
              getCurrentSortComparator());
      if (index >= 0) {
        currentIndex = index;
      }
    }
    sourceImage = img;
    showingDifference = false;
    if (img == null || mask == null) {
      show(img);
      return;
    }
    showDifference(img);
  }

  /** Shows the cached difference of the slice, or computes it off the EDT first. */
  private void showDifference(DicomImageElement source) {
    DicomImageElement cached = previews.get(source);
    if (cached != null) {
      show(cached);
      return;
    }
    SlicePair pair = pairs().get(source);
    if (pair == null) {
      show(source);
      return;
    }
    stopCurrentProcess();
    SubtractionSpec spec = spec();
    Percentiles known = window;
    // The window of a parameter set is the one of the middle slice, as the built series has it,
    // whatever slice is shown first and however fast the reader scrolls meanwhile
    SlicePair reference = pairList.get(pairList.size() / 2);
    process =
        Thread.ofVirtual()
            .name(Messages.getString("SubtractionTool.build"))
            .start(
                () -> {
                  Thread me = Thread.currentThread();
                  try {
                    MaskVolume volume = maskVolume();
                    Percentiles shared =
                        known != null
                            ? known
                            : SubtractionBuilder.percentiles(spec, reference, volume);
                    DicomImageElement preview =
                        SubtractionBuilder.preview(
                            spec,
                            series,
                            mask,
                            pair,
                            viewCacheDir,
                            shared,
                            currentIndex + 1,
                            volume);
                    GuiExecutor.execute(() -> accept(source, spec, preview, shared));
                  } catch (IOException | RuntimeException e) {
                    // A computation stopped by a newer one says nothing; a failed one shows the
                    // source slice as it is
                    if (process == me && !me.isInterrupted()) {
                      LOGGER.error("Subtraction preview", e);
                      GuiExecutor.execute(
                          () -> {
                            if (sourceImage == source) {
                              show(source);
                            }
                          });
                    }
                  }
                });
  }

  /** Keeps a computed preview when the view still shows that slice with the same parameters. */
  private void accept(
      DicomImageElement source,
      SubtractionSpec spec,
      DicomImageElement preview,
      Percentiles shared) {
    if (source != sourceImage || !spec.equals(spec())) {
      preview.dispose();
      return;
    }
    boolean first = window == null;
    if (first) {
      window = shared;
    }
    previews.put(source, preview);
    show(preview);
    if (first) {
      selectDefaultPreset(preview);
    } else {
      showingDifference = true;
    }
  }

  /**
   * The first difference of a parameter set opens on its own window, selected through the shared
   * preset action as a click would, once the listeners of the new image are in place.
   */
  private void selectDefaultPreset(DicomImageElement preview) {
    PresetWindowLevel preset = preview.getDefaultPreset(new DefaultWlPresentation(null, true));
    if (preset == null) {
      showingDifference = true;
      return;
    }
    GuiExecutor.execute(
        () -> {
          if (getImage() != preview) {
            return;
          }
          if (eventManager.getSelectedViewPane() == this) {
            eventManager.getAction(ActionW.PRESET).ifPresent(a -> a.setSelectedItem(preset));
          } else {
            setActionsInView(ActionW.PRESET.cmd(), preset, true);
          }
          showingDifference = true;
        });
  }

  /**
   * Waits, off the EDT, until the difference of the current slice is shown or the delay is over.
   */
  public boolean awaitDifference(long millis) {
    long deadline = System.currentTimeMillis() + millis;
    while (!showingDifference && System.currentTimeMillis() < deadline) {
      try {
        Thread.sleep(25);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return false;
      }
    }
    return showingDifference;
  }

  private void show(DicomImageElement image) {
    showingDifference = false;
    DicomImageElement old = getImage();
    if (image != null && old != null && !pendingSeriesChange) {
      Object zoomType = actionsInView.get(ViewCanvas.ZOOM_TYPE_CMD);
      actionsInView.put(ViewCanvas.ZOOM_TYPE_CMD, ZoomType.CURRENT);
      super.setImage(image);
      actionsInView.put(ViewCanvas.ZOOM_TYPE_CMD, zoomType);
    } else {
      pendingSeriesChange = false;
      super.setImage(image);
    }
    if (old == null) {
      eventManager.updateComponentsListener(this);
    }
  }

  /**
   * The volume of the mask when the grids differ, built once per mask off the EDT by the
   * computation that needs it first; null on the direct path or when it cannot be built.
   */
  private synchronized MaskVolume maskVolume() {
    if (!isResampled()) {
      return null;
    }
    if (maskVolume == null) {
      maskVolume = MaskVolume.of(mask);
      if (maskVolume == null) {
        throw new IllegalStateException("The volume of the mask cannot be built to resample it");
      }
    }
    return maskVolume;
  }

  private synchronized void releaseMaskVolume() {
    if (maskVolume != null) {
      maskVolume.close();
      maskVolume = null;
    }
  }

  /** The pair of every slice of the series, paired once per series and mask. */
  private Map<DicomImageElement, SlicePair> pairs() {
    if (pairedSeries != series || maskOf.isEmpty()) {
      pairedSeries = series;
      maskOf = new HashMap<>();
      resampled = false;
      SubtractionCompatibility.Result result =
          dsa == null
              ? SubtractionCompatibility.pair(series, mask)
              : SubtractionCompatibility.pairFrames(series, dsa);
      if (result instanceof Pairing pairing) {
        pairList = pairing.slices();
        resampled = pairing.resampled();
        for (SlicePair pair : pairing.slices()) {
          maskOf.put(pair.image(), pair);
        }
      } else {
        pairList = List.of();
        LOGGER.warn("The mask cannot be subtracted from the series shown");
      }
    }
    return maskOf;
  }

  private void discardPreviews() {
    stopCurrentProcess();
    List<DicomImageElement> old = new ArrayList<>(previews.values());
    previews.clear();
    maskOf = Map.of();
    pairList = List.of();
    window = null;
    releaseMaskVolume();
    Thread.ofVirtual()
        .name("subtraction-cleanup")
        .start(() -> old.forEach(DicomImageElement::dispose)); // NON-NLS
  }

  private synchronized void stopCurrentProcess() {
    Thread t = process;
    if (t != null) {
      process = null;
      t.interrupt();
    }
  }

  @Override
  public int getFrameIndex() {
    return currentIndex;
  }

  /** The differences of one parameter set share their presets: scrolling keeps the window. */
  @Override
  public DicomImageElement windowedImage(DicomImageElement slice) {
    return null;
  }

  /** Builds the series the view previews and shows it in this pane. */
  public void buildSeries() {
    MediaSeries<DicomImageElement> source = series;
    MediaSeries<DicomImageElement> maskSeries = mask;
    double weight = factor;
    Dsa frames = dsa;
    boolean motion = motionCorrection;
    exitPreview();
    if (source != null && maskSeries != null) {
      SubtractionController.subtract(source, maskSeries, weight, frames, motion);
    }
  }

  /** Puts a plain view of the source series back in the pane, on the slice shown. */
  public View2d exitPreview() {
    stopCurrentProcess();
    DicomImageElement target = sourceImage;
    List<ViewCanvas<DicomImageElement>> manualSyncTargets = collectManualSyncTargets(this);
    ImageViewerPlugin<DicomImageElement> container = getEventManager().getSelectedView2dContainer();
    container.setSelectedAndGetFocus();
    View2d newView2d = new View2d(getEventManager());
    newView2d.registerDefaultListeners();
    newView2d.setSeries(series, target);
    container.replaceView(this, newView2d);
    for (ViewCanvas<DicomImageElement> syncTarget : manualSyncTargets) {
      newView2d.syncManuallyWith(syncTarget);
    }
    if (!manualSyncTargets.isEmpty()) {
      getEventManager().updateAllListeners(container, container.getSynchView());
    }
    container.setSelectedImagePane(newView2d);
    previews.clear();
    releaseMaskVolume();
    FileUtil.delete(viewCacheDir);
    return newView2d;
  }

  /**
   * Replaces the view with a preview of its series minus the mask, keeping its slice and its manual
   * synchronizations.
   */
  public static SubtractionView enter(
      ImageViewerPlugin<DicomImageElement> container,
      ViewCanvas<DicomImageElement> selView,
      MediaSeries<DicomImageElement> mask,
      double factor,
      Dsa dsa) {
    List<ViewCanvas<DicomImageElement>> manualSyncTargets = collectManualSyncTargets(selView);
    container.setSelectedAndGetFocus();
    SubtractionView view = new SubtractionView(selView.getEventManager());
    view.registerDefaultListeners();
    view.initPreview(selView, mask, factor, dsa);
    if (!container.replaceView(selView, view)) {
      view.disposeView();
      throw new IllegalStateException("A tile of a tiled pane cannot show a preview");
    }
    for (ViewCanvas<DicomImageElement> target : manualSyncTargets) {
      view.syncManuallyWith(target);
    }
    if (!manualSyncTargets.isEmpty()) {
      view.getEventManager().updateAllListeners(container, container.getSynchView());
    }
    container.setSelectedImagePane(view);
    return view;
  }

  @SuppressWarnings("unchecked")
  private static List<ViewCanvas<DicomImageElement>> collectManualSyncTargets(
      ViewCanvas<DicomImageElement> view) {
    List<ViewCanvas<DicomImageElement>> targets = new ArrayList<>();
    if (view.getActionsInView().get(ActionW.SYNCH_LINK.cmd()) instanceof ViewSynchData data
        && data.isManualSynchActivated()) {
      for (ViewSynchData.ManualSyncData msd : data.getManualSyncDataSet()) {
        targets.add((ViewCanvas<DicomImageElement>) msd.getTargetPane());
      }
    }
    return targets;
  }

  private static Path createViewCacheDir() {
    try {
      return Files.createTempDirectory(SubtractionBuilder.CACHE_DIR, "preview_"); // NON-NLS
    } catch (IOException e) {
      LOGGER.warn("Cannot create the preview cache directory, using the shared one", e);
      return SubtractionBuilder.CACHE_DIR;
    }
  }
}
