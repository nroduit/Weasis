/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.viewer2d;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Shape;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseEvent;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import javax.swing.Action;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComponent;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import org.dcm4che3.data.Tag;
import org.dcm4che3.img.data.PrDicomObject;
import org.dcm4che3.img.lut.PresetWindowLevel;
import org.joml.Vector3d;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.gui.util.ActionState;
import org.weasis.core.api.gui.util.ActionW;
import org.weasis.core.api.gui.util.Feature;
import org.weasis.core.api.gui.util.Filter;
import org.weasis.core.api.gui.util.GeomUtil;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.gui.util.KeyBinding;
import org.weasis.core.api.gui.util.MouseActionAdapter;
import org.weasis.core.api.image.AffineTransformOp;
import org.weasis.core.api.image.ColorProfileOp;
import org.weasis.core.api.image.FilterOp;
import org.weasis.core.api.image.ImageOpEvent;
import org.weasis.core.api.image.ImageOpNode;
import org.weasis.core.api.image.OpManager;
import org.weasis.core.api.image.PseudoColorOp;
import org.weasis.core.api.image.SimpleOpManager;
import org.weasis.core.api.image.WindowOp;
import org.weasis.core.api.image.util.ImageLayer;
import org.weasis.core.api.image.util.MeasurableLayer;
import org.weasis.core.api.image.util.Unit;
import org.weasis.core.api.media.data.ImageElement;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.Series;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.service.AuditLog;
import org.weasis.core.api.setting.CoreSettings;
import org.weasis.core.api.setting.Settings;
import org.weasis.core.api.util.FontTools;
import org.weasis.core.api.util.ResourceUtil;
import org.weasis.core.api.util.ResourceUtil.ActionIcon;
import org.weasis.core.ui.editor.Relevance;
import org.weasis.core.ui.editor.ViewContexts;
import org.weasis.core.ui.editor.image.Calibration;
import org.weasis.core.ui.editor.image.CaptureAction;
import org.weasis.core.ui.editor.image.ContextMenuHandler;
import org.weasis.core.ui.editor.image.DefaultView2d;
import org.weasis.core.ui.editor.image.GraphicEditActions;
import org.weasis.core.ui.editor.image.ImageViewerEventManager;
import org.weasis.core.ui.editor.image.ImageViewerPlugin;
import org.weasis.core.ui.editor.image.MouseActions;
import org.weasis.core.ui.editor.image.PixelInfo;
import org.weasis.core.ui.editor.image.SynchData;
import org.weasis.core.ui.editor.image.SynchData.SyncState;
import org.weasis.core.ui.editor.image.SynchEvent;
import org.weasis.core.ui.editor.image.ViewButton;
import org.weasis.core.ui.editor.image.ViewCanvas;
import org.weasis.core.ui.editor.image.ViewStateAdapter;
import org.weasis.core.ui.editor.image.ViewSynchData;
import org.weasis.core.ui.editor.image.ViewportPane;
import org.weasis.core.ui.editor.image.export.AnimationExportDialog;
import org.weasis.core.ui.editor.image.export.CineSourceBuilder;
import org.weasis.core.ui.editor.image.export.FrameSourceBuilder;
import org.weasis.core.ui.editor.image.export.RecorderSourceBuilder;
import org.weasis.core.ui.model.AbstractGraphicModel;
import org.weasis.core.ui.model.FrameGraphics;
import org.weasis.core.ui.model.GraphicModel;
import org.weasis.core.ui.model.graphic.Graphic;
import org.weasis.core.ui.model.graphic.imp.area.PolygonGraphic;
import org.weasis.core.ui.model.graphic.imp.area.RectangleGraphic;
import org.weasis.core.ui.model.graphic.imp.line.LineGraphic;
import org.weasis.core.ui.model.graphic.imp.line.LineWithGapGraphic;
import org.weasis.core.ui.model.graphic.imp.seg.SegContour;
import org.weasis.core.ui.model.layer.GraphicLayer;
import org.weasis.core.ui.model.layer.LayerType;
import org.weasis.core.ui.model.utils.bean.PanPoint;
import org.weasis.core.ui.model.utils.bean.PanPoint.State;
import org.weasis.core.ui.model.utils.exceptions.InvalidShapeException;
import org.weasis.core.ui.model.utils.imp.DefaultViewModel;
import org.weasis.core.util.LangUtil;
import org.weasis.core.util.MathUtil;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.HiddenSeriesManager;
import org.weasis.dicom.codec.KOSpecialElement;
import org.weasis.dicom.codec.PRSpecialElement;
import org.weasis.dicom.codec.PhaseFilter;
import org.weasis.dicom.codec.PresentationStateReader;
import org.weasis.dicom.codec.SortSeriesStack;
import org.weasis.dicom.codec.SpecialElementOverlay;
import org.weasis.dicom.codec.SpecialElementRegion;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.TimeAxis;
import org.weasis.dicom.codec.TimeMaps;
import org.weasis.dicom.codec.display.OverlayOp;
import org.weasis.dicom.codec.display.RedactionOp;
import org.weasis.dicom.codec.display.ShutterOp;
import org.weasis.dicom.codec.display.WindowAndPresetsOp;
import org.weasis.dicom.codec.export.DicomScSinkFactory;
import org.weasis.dicom.codec.geometry.*;
import org.weasis.dicom.codec.geometry.ImageOrientation.Plan;
import org.weasis.dicom.codec.geometry.PatientOrientation.Biped;
import org.weasis.dicom.codec.geometry.VectorUtils;
import org.weasis.dicom.codec.seg.LazyContourLoader;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.DicomSeriesHandler;
import org.weasis.dicom.explorer.pr.PrGraphicUtil;
import org.weasis.dicom.explorer.tag.DicomInformationTool;
import org.weasis.dicom.viewer2d.KOComponentFactory.KOViewButton;
import org.weasis.dicom.viewer2d.KOComponentFactory.KOViewButton.eState;
import org.weasis.dicom.viewer2d.fusion.FusionController;
import org.weasis.dicom.viewer2d.fusion.FusionOp;
import org.weasis.dicom.viewer2d.fusion.FusionScaleDragHandler;
import org.weasis.dicom.viewer2d.mip.Slab;
import org.weasis.dicom.viewer2d.mip.SlabEditor;
import org.weasis.dicom.viewer2d.mpr.MprView.Plane;
import org.weasis.dicom.viewer2d.mpr.ReformatMenu;
import org.weasis.opencv.data.PlanarImage;
import org.weasis.opencv.op.lut.ByteLut;
import org.weasis.opencv.op.lut.WlPresentation;

public class View2d extends DefaultView2d<DicomImageElement>
    implements org.weasis.core.ui.editor.image.PlayableView {

  private static final Logger LOGGER = LoggerFactory.getLogger(View2d.class);

  public static final String P_CROSSHAIR_CENTER_GAP = "mpr.crosshair.center.gap";
  public static final String P_CROSSHAIR_MODE = "mpr.crosshair.mode";
  public static final String P_MPR_SCROLL_NEURO = "mpr.scroll.neuro";
  private final Dimension oldSize;
  private final ContextMenuHandler contextMenuHandler;
  private final FusionScaleDragHandler fusionScaleHandler = new FusionScaleDragHandler(this);
  private volatile BufferedImage segOverlayImage; // NOSONAR visibility reference

  /** Segmentations whose canonical volume was still building at the last update pass. */
  private volatile List<SpecialElementRegion> loadingSegs = List.of(); // NOSONAR visibility ref

  /** Set between a {@link #requestSegmentationUpdate()} call and the refresh it posts. EDT only. */
  private boolean segUpdatePending;

  /** Overlay elements (SR...) of the patient of the displayed series; null when stale. */
  private volatile List<SpecialElementOverlay> overlayElements; // NOSONAR visibility ref

  protected Vector3d lastCrosshairPosition;

  protected final KOViewButton koStarButton;
  private SeriesPlaybackProvider.Playback playback;
  private MediaSeries<DicomImageElement> playbackSeries;

  /** How long the slab is shown on the image after a change, when the corner text hides it. */
  private static final int SLAB_FLASH_MS = 1500;

  private String lastSlabSummary;
  private boolean slabSummaryKnown;
  private long slabFlashUntil;
  private Timer slabFlashTimer;
  private int graphicHoldFrame;
  private boolean graphicsSeenPlaying;
  private String noticeText;
  private long noticeUntil;
  private Timer noticeTimer;

  public View2d(ImageViewerEventManager<DicomImageElement> eventManager) {
    super(eventManager);

    SimpleOpManager manager = imageLayer.getDisplayOpManager();
    manager.addImageOperationAction(new WindowAndPresetsOp());
    manager.addImageOperationAction(new FilterOp());
    manager.addImageOperationAction(new PseudoColorOp());
    manager.addImageOperationAction(new ShutterOp());
    manager.addImageOperationAction(new OverlayOp());
    // Redaction regions are in image coordinates: burn them before fusion, zoom and rotation
    manager.addImageOperationAction(new RedactionOp());
    // Fusion must be after W/L and LUT but before zoom/rotation
    manager.addImageOperationAction(new FusionOp());
    // Report PET SUV statistics for area measurements drawn on the fused CT image.
    imageLayer.setSecondaryLayersSupplier(this::getFusionStatsLayers);
    // Zoom and Rotation must be the last geometric operations for the lens
    manager.addImageOperationAction(new AffineTransformOp());
    // Color management works on the displayed pixels only
    manager.addImageOperationAction(new ColorProfileOp());

    this.contextMenuHandler = new ContextMenuHandler(this);
    this.infoLayer = new InfoLayer(this);
    this.oldSize = new Dimension(0, 0);

    // TODO should be a lazy instantiation
    getViewButtons().add(KOComponentFactory.buildKoSelectionButton());
    this.koStarButton = KOComponentFactory.buildKoStarButton(this);
    koStarButton.setPosition(
        GridBagConstraints.NORTHEAST); // absolute side: a button drawn in the image corner
    getViewButtons().add(koStarButton);
  }

  @Override
  public synchronized void iniDefaultMouseListener() {
    super.iniDefaultMouseListener();
    // After the focus handler (which selects the view), before the mouse actions it must preempt.
    addMouseListener(fusionScaleHandler);
    addMouseMotionListener(fusionScaleHandler);
    addMouseWheelListener(
        e -> {
          SeriesPlaybackProvider.Playback current = playback;
          if (current != null) {
            current.mouseWheelMoved(e);
          }
        });
    addMouseWheelListener(timeWheel);
  }

  /** Shift + wheel moves through time on the current slice, whatever the wheel action is. */
  private final transient java.awt.event.MouseWheelListener timeWheel =
      e -> {
        if (e.isShiftDown()
            && !e.isConsumed()
            && getTimeAxis() != null
            && eventManager instanceof EventManager manager) {
          manager.stepPhase(this, e.getWheelRotation());
          e.consume();
        }
      };

  private List<MeasurableLayer> getFusionStatsLayers() {
    Optional<ImageOpNode> node = imageLayer.getDisplayOpManager().getNode(FusionOp.OP_NAME);
    if (node.isPresent() && node.get() instanceof FusionOp fusionOp) {
      return fusionOp
          .getStatsLayer(getImage(), imageLayer.getSourceRenderedImage())
          .map(List::of)
          .orElseGet(List::of);
    }
    return List.of();
  }

  /**
   * The detector plane when the image has an Imager Pixel Spacing, so that a scale group compares
   * projection images (a current and a prior mammogram) at the same plane whatever magnification
   * correction each calibration applies; the pixel size otherwise.
   */
  @Override
  protected double metersPerPixel(ImageElement image) {
    double[] imager =
        image instanceof DicomImageElement dicom && dicom.getMediaReader() != null
            ? TagD.getTagValue(dicom.getMediaReader(), Tag.ImagerPixelSpacing, double[].class)
            : null;
    if (imager != null && imager.length == 2 && imager[0] > 0.0 && imager[1] > 0.0) {
      return imager[1] / 1000.0; // millimeters, along a row (the column spacing)
    }
    return super.metersPerPixel(image);
  }

  /**
   * The calibration of the file, then the Presentation Pixel Spacing of the presentation state
   * applied to this view when it covers the displayed image (PS3.3 C.10.4).
   */
  @Override
  public void restoreCalibration(ImageElement image) {
    image.initPixelConfiguration();
    if (image == getImage()
        && image instanceof DicomImageElement dicomImage
        && getActionValue(ActionW.PR_STATE.cmd()) instanceof PRSpecialElement pr
        && PresentationStateReader.isImageApplicable(pr, dicomImage)) {
      PRManager.applyPixelSpacing(this, new PresentationStateReader(pr), dicomImage);
    }
  }

  @Override
  public boolean hasStateCalibration(ImageElement image) {
    return image == getImage()
        && image instanceof DicomImageElement dicomImage
        && getActionValue(ActionW.PR_STATE.cmd()) instanceof PRSpecialElement pr
        && PRManager.hasPixelSpacing(pr, dicomImage);
  }

  @Override
  public void applyStateCalibration(ImageElement image) {
    if (hasStateCalibration(image)
        && getActionValue(ActionW.PR_STATE.cmd()) instanceof PRSpecialElement pr) {
      PRManager.applyPixelSpacing(this, new PresentationStateReader(pr), (DicomImageElement) image);
    }
  }

  /** The images of a DICOM series share their geometry. */
  @Override
  public boolean isSeriesCalibrationDefault() {
    return true;
  }

  @Override
  public void registerDefaultListeners() {
    super.registerDefaultListeners();
    setTransferHandler(new DicomSeriesHandler(this));
    addComponentListener(
        new ComponentAdapter() {

          @Override
          public void componentResized(ComponentEvent e) {
            View2d.this.componentResized();
          }
        });
  }

  private void componentResized() {
    Double currentZoom = (Double) actionsInView.get(ActionW.ZOOM.cmd());
    /*
     * Negative value means a default value according to the zoom type (pixel size, best fit...). Set again to
     * default value to compute again the position. For instance, the image cannot be center aligned until the view
     * has been repaint once (because the size is null).
     */
    if (currentZoom <= 0.0) {
      zoom(0.0);
    } else {
      zoom(currentZoom);
    }
    if (panner != null) {
      panner.updateImageSize();
    }
    if (lens != null) {
      int w = getWidth();
      int h = getHeight();
      if (w != 0 && h != 0) {
        Rectangle bound = lens.getBounds();
        if (oldSize.width != 0 && oldSize.height != 0) {
          int centerX = bound.width / 2;
          int centerY = bound.height / 2;
          bound.x = (bound.x + centerX) * w / oldSize.width - centerX;
          bound.y = (bound.y + centerY) * h / oldSize.height - centerY;
          lens.setLocation(bound.x, bound.y);
        }
        oldSize.width = w;
        oldSize.height = h;
      }
      lens.updateZoom();
    }
  }

  /**
   * For a view showing reconstructed planes (MPR, curved MPR): redaction regions belong to the
   * plane of the acquired images, which has the burned-in text. Stretched over another plane they
   * would hide anatomy instead.
   */
  protected void removeRedaction() {
    SimpleOpManager manager = imageLayer.getDisplayOpManager();
    manager.getNode(RedactionOp.OP_NAME).ifPresent(manager::removeImageOperationAction);
  }

  @Override
  protected void initActionWState() {
    super.initActionWState();
    actionsInView.put(ActionW.SORT_STACK.cmd(), SortSeriesStack.instanceNumber);
    // A series acquired several times is shown one phase at a time
    actionsInView.put(ActionW.FILTERED_SERIES.cmd(), initialPhaseFilter());

    // Preprocessing
    actionsInView.put(ActionW.CROP.cmd(), null);

    OpManager disOp = getDisplayOpManager();
    disOp.setParamValue(ShutterOp.OP_NAME, ShutterOp.P_SHOW, true);
    disOp.setParamValue(OverlayOp.OP_NAME, OverlayOp.P_SHOW, true);
    disOp.setParamValue(WindowOp.OP_NAME, ActionW.IMAGE_PIX_PADDING.cmd(), true);
    disOp.setParamValue(WindowOp.OP_NAME, ActionW.DEFAULT_PRESET.cmd(), true);
    disOp.setParamValue(WindowOp.OP_NAME, ActionW.PRESET.cmd(), null);

    initKOActionWState();
  }

  protected void initKOActionWState() {
    actionsInView.put(ActionW.KO_FILTER.cmd(), false);
    actionsInView.put(ActionW.KO_TOGGLE_STATE.cmd(), false);
    actionsInView.put(ActionW.KO_SELECTION.cmd(), ActionState.NoneLabel.NONE);
  }

  @Override
  protected boolean acceptsSynchronizedLut(Object lut) {
    if (lut instanceof ByteLut byteLut && byteLut.source() != null) {
      DicomImageElement image = getImage();
      String modality = image == null ? null : TagD.getTagValue(image, Tag.Modality, String.class);
      return byteLut.source().appliesTo(modality);
    }
    return true;
  }

  @Override
  public ViewStateAdapter<DicomImageElement> getViewStateAdapter() {
    return DicomViewStateAdapter.INSTANCE;
  }

  @Override
  public void propertyChange(PropertyChangeEvent evt) {
    super.propertyChange(evt);
    if (series == null) {
      return;
    }

    PlanarImage dispImage = imageLayer.getDisplayImage();
    OpManager disOp = imageLayer.getDisplayOpManager();
    final String name = evt.getPropertyName();
    if (name.equals(ActionW.SYNCH.cmd())) {
      SynchEvent synch = (SynchEvent) evt.getNewValue();
      SynchData synchData = (SynchData) actionsInView.get(ActionW.SYNCH_LINK.cmd());
      boolean tile = synchData != null && SynchData.Mode.TILE.equals(synchData.getMode());
      if (synchData != null && !synchData.isSynchActivated() && this != synch.getView()) {
        return;
      }
      for (Entry<String, Object> entry : synch.getEvents().entrySet()) {
        final String command = entry.getKey();
        final Object val = entry.getValue();
        if (isWindowLevelAction(command)) {
          if (!acceptsWindowLevelAction(synch, command)) {
            continue;
          }
        } else if (this != synch.getView()
            && synchData != null
            && !synchData.isActionEnable(command)
            && !(command.equals(ActionW.CROSSHAIR.cmd())
                && this == eventManager.getSelectedViewPane())) {
          continue;
        }
        // In MANUAL mode, only allow SCROLL_SERIES action
        if (synchData != null
            && synchData.getManualSyncState() == SyncState.ON
            && !ActionW.SCROLL_SERIES.cmd().equals(command)) {
          continue;
        }

        if (command.equals(ActionW.PRESET.cmd())) {
          actionsInView.put(ActionW.PRESET.cmd(), val);

          if (val instanceof PresetWindowLevel preset) {
            DicomImageElement img = getImage();
            Optional<ImageOpNode> node = disOp.getNode(WindowOp.OP_NAME);

            if (node.isPresent()) {
              ImageOpNode n = node.get();
              n.setParam(ActionW.WINDOW.cmd(), preset.getWindow());
              n.setParam(ActionW.LEVEL.cmd(), preset.getLevel());
              n.setParam(ActionW.LUT_SHAPE.cmd(), preset.getLutShape());
              // When series synchronization, do not synch preset from other series
              if (img == null || !img.containsPreset(preset)) {
                List<PresetWindowLevel> presets =
                    (List<PresetWindowLevel>) actionsInView.get(PRManager.PR_PRESETS);
                if (presets == null || !presets.contains(preset)) {
                  preset = null;
                }
              }
              n.setParam(ActionW.PRESET.cmd(), preset);
            }
            imageLayer.updateDisplayOperations();
          }
        } else if (command.equals(ActionW.DEFAULT_PRESET.cmd())) {
          disOp.setParamValue(WindowOp.OP_NAME, ActionW.DEFAULT_PRESET.cmd(), val);
          if (Boolean.FALSE.equals(val) && !synch.getEvents().containsKey(ActionW.PRESET.cmd())) {
            // The values are set by hand: a preset left here would come back at the next image
            disOp.setParamValue(WindowOp.OP_NAME, ActionW.PRESET.cmd(), null);
          }
        } else if (command.equals(ActionW.LUT_SHAPE.cmd())) {
          Optional<ImageOpNode> node = disOp.getNode(WindowOp.OP_NAME);
          node.ifPresent(imageOpNode -> imageOpNode.setParam(ActionW.LUT_SHAPE.cmd(), val));
          imageLayer.updateDisplayOperations();
        } else if (command.equals(ActionW.SORT_STACK.cmd())) {
          actionsInView.put(ActionW.SORT_STACK.cmd(), val);
          sortStack(getCurrentSortComparator());
        } else if (command.equals(ActionW.INVERSE_STACK.cmd())) {
          actionsInView.put(ActionW.INVERSE_STACK.cmd(), val);
          sortStack(getCurrentSortComparator());
        } else if (command.equals(ActionW.KO_SELECTION.cmd())) {
          // The tiles of a viewport are updated as a whole, see KOManager
          if (!tile) {
            KOManager.updateKOFilter(this, val, null);
          }
        } else if (command.equals(ActionW.KO_FILTER.cmd())) {
          if (!tile) {
            KOManager.updateKOFilter(this, null, (Boolean) val);
          }
        } else if (command.equals(ActionW.CROSSHAIR.cmd())
            && !tile
            && series != null
            && val instanceof PanPoint p) {
          GeometryOfSlice sliceGeometry = this.getImage().getSliceGeometry();
          String fruid = TagD.getTagValue(series, Tag.FrameOfReferenceUID, String.class);
          ImageViewerPlugin<DicomImageElement> container =
              eventManager.getSelectedView2dContainer();
          if (container != null) {
            // Tiled viewports are isolated from cross-view synchronization: exclude their
            // canvases from the crosshair fan-out
            crosshairAction(sliceGeometry, container.getSynchableImagePanels(), this, fruid, p);
          }
        }
      }
    } else if (name.equals(ActionW.IMAGE_SHUTTER.cmd())) {
      if (disOp.setParamValue(ShutterOp.OP_NAME, ShutterOp.P_SHOW, evt.getNewValue())) {
        imageLayer.updateDisplayOperations();
      }
    } else if (name.equals(ActionW.IMAGE_OVERLAY.cmd())
        && disOp.setParamValue(OverlayOp.OP_NAME, OverlayOp.P_SHOW, evt.getNewValue())) {
      imageLayer.updateDisplayOperations();
    }

    if (lens != null && dispImage != imageLayer.getDisplayImage()) {
      /*
       * Transmit to the lens the command in case the source image has been freeze (for updating rotation and
       * flip => will keep consistent display)
       */
      lens.setCommandFromParentView(name, evt.getNewValue());
      lens.updateZoom();
    }
  }

  private static boolean isWindowLevelAction(String command) {
    return command.equals(ActionW.DEFAULT_PRESET.cmd())
        || command.equals(ActionW.PRESET.cmd())
        || command.equals(ActionW.LUT_SHAPE.cmd());
  }

  /**
   * Whether this view applies a window/level action of the event. The default preset state is not
   * an action the user can synchronize: it goes with the values it describes, otherwise a linked
   * view takes the values and still returns to its default preset at the next image.
   */
  private boolean acceptsWindowLevelAction(SynchEvent synch, String command) {
    if (this != synch.getView() && command.equals(ActionW.DEFAULT_PRESET.cmd())) {
      return Stream.of(ActionW.WINDOW, ActionW.LEVEL, ActionW.PRESET, ActionW.LUT_SHAPE)
          .map(Feature::cmd)
          .anyMatch(c -> synch.getEvents().containsKey(c) && acceptsSynchAction(synch, c));
    }
    return acceptsSynchAction(synch, command);
  }

  public static void crosshairAction(
      GeometryOfSlice sliceGeometry,
      List<ViewCanvas<DicomImageElement>> view2ds,
      ViewCanvas<DicomImageElement> selectedView,
      String fruid,
      PanPoint p) {
    if (sliceGeometry != null && fruid != null) {
      Vector3d p3 = Double.isNaN(p.getX()) ? null : sliceGeometry.getPosition(p);
      if (view2ds != null && p3 != null) {
        Map<String, Object> actionsInView = selectedView.getActionsInView();
        for (ViewCanvas<DicomImageElement> v : view2ds) {
          MediaSeries<DicomImageElement> s = v.getSeries();
          ViewSynchData synchData = (ViewSynchData) v.getActionValue(ActionW.SYNCH_LINK.cmd());
          if (s == null) {
            continue;
          }
          if (v instanceof View2d view2d
              && fruid.equals(TagD.getTagValue(s, Tag.FrameOfReferenceUID))
              && v != selectedView
              && synchData != null
              && synchData.isAutoSynchActivated()) {
            DicomImageElement imgToUpdate = v.getImage();
            if (imgToUpdate != null) {
              GeometryOfSlice geometry = imgToUpdate.getSliceGeometry();
              if (geometry != null) {
                Vector3d vn = VectorUtils.orientNormalToDominantPositiveAxis(geometry.getNormal());
                double location = vn.dot(p3);
                DicomImageElement img =
                    s.getNearestImage(
                        location,
                        0,
                        (Filter<DicomImageElement>)
                            actionsInView.get(ActionW.FILTERED_SERIES.cmd()),
                        v.getCurrentSortComparator());
                if (img != null) {
                  Object oldZoomType = actionsInView.get(ViewCanvas.ZOOM_TYPE_CMD);
                  view2d.setActionsInView(ViewCanvas.ZOOM_TYPE_CMD, ZoomType.CURRENT);
                  view2d.setImage(img);
                  view2d.setActionsInView(ViewCanvas.ZOOM_TYPE_CMD, oldZoomType);
                }
              }
            }
          }
        }
        for (ViewCanvas<DicomImageElement> v : view2ds) {
          MediaSeries<DicomImageElement> s = v.getSeries();
          if (s == null) {
            continue;
          }
          ViewSynchData synchData = (ViewSynchData) v.getActionValue(ActionW.SYNCH_LINK.cmd());
          if (v instanceof View2d view2d
              && fruid.equals(TagD.getTagValue(s, Tag.FrameOfReferenceUID))
              && LangUtil.nullToTrue((Boolean) actionsInView.get(LayerType.CROSSLINES.name()))
              && synchData != null
              && synchData.isAutoSynchActivated()) {
            view2d.computeCrosshair(p3, p);
            view2d.repaint();
          }
        }
      }
    }
  }

  void setPresentationState(Object val, boolean newImage) {

    Object old = actionsInView.get(ActionW.PR_STATE.cmd());
    if (!newImage && Objects.equals(old, val)) {
      return;
    }
    if (newImage
        && !(val instanceof PRSpecialElement)
        && actionsInView.get(PRManager.TAG_PR_APPLIED) == null) {
      // No state is shown and none comes with the image: the display is already the one of the
      // view, and its zoom, its pan and its window are kept from one image to the next
      actionsInView.put(ActionW.PR_STATE.cmd(), val);
      return;
    }

    actionsInView.put(ActionW.PR_STATE.cmd(), val);
    actionsInView.put(PRManager.TAG_PR_APPLIED, val instanceof PRSpecialElement ? val : null);
    PresentationStateReader pr =
        val instanceof PRSpecialElement prSpecialElement
            ? new PresentationStateReader(prSpecialElement)
            : null;
    boolean spatialTransformation = actionsInView.get(ActionW.PREPROCESSING.cmd()) != null;
    actionsInView.put(ActionW.PREPROCESSING.cmd(), null);
    // The palette of a pseudo-color state must not outlive it
    actionsInView.remove(ActionW.LUT.cmd());

    DicomImageElement m = getImage();
    // Reset display parameter
    ((DefaultViewModel) getViewModel()).setEnableViewModelChangeListeners(false);
    imageLayer.setEnableDispOperations(false);
    // A state that says nothing about the gray levels keeps the window and the level of the view
    PrDicomObject windowState =
        pr != null
            ? pr.getPrDicomObject()
            : old instanceof PRSpecialElement previous ? previous.getPrDicomObject() : null;
    Map<String, Object> keptWindow =
        windowState != null
                && (PresentationStateReader.isGraphicsOnly(actionsInView)
                    || !PresentationStateReader.definesWindowLevel(windowState, m))
            ? currentWindow()
            : null;
    imageLayer.fireOpEvent(new ImageOpEvent(ImageOpEvent.OpEvent.RESET_DISPLAY, series, m, null));

    boolean changePixConfig =
        LangUtil.nullToFalse((Boolean) actionsInView.get(PRManager.TAG_CHANGE_PIX_CONFIG));
    if (m != null) {
      // Restore the original image pixel size
      if (changePixConfig) {
        Unit oldUnit = m.getPixelSpacingUnit();
        // the calibration of the file, or the one the user chose instead
        Calibration.resetToChoice(m);
        Unit newUnit = m.getPixelSpacingUnit();
        if (oldUnit != null && newUnit != null) {
          if (oldUnit.equals(newUnit)) {
            // When calibration changes but the unit remains the same, the labels and measures are
            // not updated
            // We set the unit to null so that the refresh is done automatically and a change is
            // detected
            eventManager
                .getAction(ActionW.SPATIAL_UNIT)
                .ifPresent(s -> s.setSelectedItemWithoutTriggerAction(null));
          }
          eventManager
              .getAction(ActionW.SPATIAL_UNIT)
              .ifPresent(s -> s.setSelectedItem(m.getPixelSpacingUnit()));
        }
      }
      deletePrLayers();

      // Restore presets
      actionsInView.remove(PRManager.PR_PRESETS);

      // Restore zoom
      actionsInView.remove(PRManager.TAG_PR_ZOOM);
      actionsInView.remove(PresentationStateReader.TAG_PR_ROTATION);
      actionsInView.remove(PresentationStateReader.TAG_PR_FLIP);

      // Reset crop
      updateCanvas(false);
      getImageLayer().setOffset(null);
    }
    // If no Presentation State use the current image
    if (pr == null) {
      // Keeps KO properties (series level)
      Object ko = actionsInView.get(ActionW.KO_SELECTION.cmd());
      Object koFilter = actionsInView.get(ActionW.KO_FILTER.cmd());
      Object filter = actionsInView.get(ActionW.FILTERED_SERIES.cmd());
      OpManager disOp = getDisplayOpManager();
      Object preset = disOp.getParamValue(WindowOp.OP_NAME, ActionW.PRESET.cmd()).orElse(null);
      initActionWState();
      setActionsInView(ActionW.KO_FILTER.cmd(), koFilter);
      setActionsInView(ActionW.FILTERED_SERIES.cmd(), filter);
      setActionsInView(ActionW.KO_SELECTION.cmd(), ko);
      // Set the image spatial unit
      if (m != null) {
        setActionsInView(ActionW.SPATIAL_UNIT.cmd(), m.getPixelSpacingUnit());
      }
      disOp.setParamValue(WindowOp.OP_NAME, ActionW.PRESET.cmd(), preset);
      resetZoom();
      resetPan();
      restoreWindow(keptWindow);
    } else {
      PRManager.applyPresentationState(this, pr, m);
    }

    Rectangle area = (Rectangle) actionsInView.get(ActionW.CROP.cmd());
    if (area != null && !area.equals(getViewModel().getModelArea())) {
      ((DefaultViewModel) getViewModel()).adjustMinViewScaleFromImage(area.width, area.height);
      getViewModel().setModelArea(new Rectangle(0, 0, area.width, area.height));
      getImageLayer().setOffset(new Point(area.x, area.y));
    }

    SimpleOpManager opManager = (SimpleOpManager) actionsInView.get(ActionW.PREPROCESSING.cmd());
    imageLayer.setPreprocessing(opManager);
    if (opManager != null || spatialTransformation) {
      // Reset preprocessing cache
      if (opManager == null && m != null) {
        m.resetImageAvailable();
      }
      imageLayer.getDisplayOpManager().setFirstNode(imageLayer.getSourceRenderedImage());
    }

    if (pr != null) {
      imageLayer.fireOpEvent(
          new ImageOpEvent(ImageOpEvent.OpEvent.APPLY_PR, series, m, actionsInView));
      restoreWindow(keptWindow);
      actionsInView.put(
          ActionW.ROTATION.cmd(), actionsInView.get(PresentationStateReader.TAG_PR_ROTATION));
      actionsInView.put(ActionW.FLIP.cmd(), actionsInView.get(PresentationStateReader.TAG_PR_FLIP));
    }

    Double zoom = (Double) actionsInView.get(PRManager.TAG_PR_ZOOM);
    // Special Cases: -200.0 => best fit, -100.0 => real world size
    if (zoom != null && MathUtil.isDifferent(zoom, -200.0) && MathUtil.isDifferent(zoom, -100.0)) {
      actionsInView.put(ViewCanvas.ZOOM_TYPE_CMD, ZoomType.CURRENT);
      zoom(zoom);
    } else if (zoom != null) {
      actionsInView.put(
          ViewCanvas.ZOOM_TYPE_CMD,
          MathUtil.isEqual(zoom, -100.0) ? ZoomType.REAL : ZoomType.BEST_FIT);
      zoom(0.0);
    } else if (changePixConfig || spatialTransformation) {
      zoom(0.0);
    }

    ((DefaultViewModel) getViewModel()).setEnableViewModelChangeListeners(true);
    imageLayer.setEnableDispOperations(true);
    eventManager.updateComponentsListener(this);
  }

  private static final List<String> WINDOW_PARAMS =
      List.of(
          ActionW.WINDOW.cmd(),
          ActionW.LEVEL.cmd(),
          ActionW.LUT_SHAPE.cmd(),
          ActionW.PRESET.cmd(),
          ActionW.DEFAULT_PRESET.cmd());

  /** The window, the level, the shape and the preset the view shows, null before any window. */
  private Map<String, Object> currentWindow() {
    ImageOpNode node = getDisplayOpManager().getNode(WindowOp.OP_NAME).orElse(null);
    if (node == null || node.getParam(ActionW.WINDOW.cmd()) == null) {
      return null;
    }
    Map<String, Object> values = new HashMap<>();
    WINDOW_PARAMS.forEach(key -> values.put(key, node.getParam(key)));
    return values;
  }

  private void restoreWindow(Map<String, Object> values) {
    if (values != null) {
      getDisplayOpManager()
          .getNode(WindowOp.OP_NAME)
          .ifPresent(node -> WINDOW_PARAMS.forEach(key -> node.setParam(key, values.get(key))));
      WINDOW_PARAMS.forEach(key -> actionsInView.put(key, values.get(key)));
    }
  }

  @Override
  public void setActionsInView(String action, Object value, Boolean repaint) {
    Object applied = value;
    if (ActionW.FILTERED_SERIES.cmd().equals(action)
        && !(value instanceof PhaseFilter)
        && actionsInView.get(action) instanceof PhaseFilter phase) {
      // The filter of a Key Object selection holds inside the phase the view shows
      applied = phase.with(PhaseFilter.innerOf(value));
    }
    super.setActionsInView(action, applied, repaint);
    if (ActionW.KO_SELECTION.cmd().equals(action) && series != null) {
      // The star of the view tells whether its image is in the selected KO
      updateKOButtonVisibleState();
    }
  }

  public void updateKOButtonVisibleState() {

    Collection<KOSpecialElement> koElements = DicomModel.getKoSpecialElements(getSeries());
    boolean koElementExist = !koElements.isEmpty();
    // TODO try a given parameter so it wouldn't have to be computed again
    boolean needToRepaint = false;

    for (ViewButton vb : getViewButtons()) {
      if (vb != null && ActionW.KO_SELECTION.getTitle().equals(vb.getName())) {
        if (vb.isVisible() != koElementExist) {
          vb.setVisible(koElementExist);
          // repaint(getExtendedActionsBound());
          needToRepaint = true;
        }
        break;
      }
    }

    if (koStarButton.isVisible() != koElementExist) {
      koStarButton.setVisible(koElementExist);
      needToRepaint = true;
    }

    // Also without any KO left, so that the state of a removed KO does not stay
    if (updateKOSelectedState(getImage())) {
      needToRepaint = true;
    }

    if (needToRepaint) {
      // Required to update KO bar (toggle button state), which shows the selected view
      if (eventManager.getSelectedViewPane() == this
          && eventManager instanceof EventManager manager) {
        manager.updateKeyObjectComponentsListener(this);
      }
      repaint();
    }
  }

  /**
   * @param img the DicomImageElement value
   * @return true if the state has changed and if the view or at least the KO button need to be
   *     repainted
   */
  protected boolean updateKOSelectedState(DicomImageElement img) {

    eState previousState = koStarButton.getState();

    // evaluate koSelection status for every Image change
    KOViewButton.eState newSelectionState = eState.UNSELECTED;

    Object selectedKO = getActionValue(ActionW.KO_SELECTION.cmd());

    if (img != null) {
      String sopInstanceUID = TagD.getTagValue(img, Tag.SOPInstanceUID, String.class);
      String seriesInstanceUID = TagD.getTagValue(img, Tag.SeriesInstanceUID, String.class);

      if (sopInstanceUID != null && seriesInstanceUID != null) {
        Integer frame = TagD.getTagValue(img, Tag.InstanceNumber, Integer.class);
        if (playback != null) {
          // A video is one object: the frame its player is on is the one a key object names
          int shown = playbackFrame();
          frame = shown > 0 ? shown : null;
        }
        if (selectedKO instanceof KOSpecialElement koElement) {
          if (koElement.containsSopInstanceUIDReference(seriesInstanceUID, sopInstanceUID, frame)) {
            newSelectionState = eState.SELECTED;
          }
        } else {
          Collection<KOSpecialElement> koElements = DicomModel.getKoSpecialElements(getSeries());
          for (KOSpecialElement koElement : koElements) {
            if (koElement.containsSopInstanceUIDReference(
                seriesInstanceUID, sopInstanceUID, frame)) {
              newSelectionState = eState.EXIST;
              break;
            }
          }
        }
      }
    }

    koStarButton.setState(newSelectionState);

    Boolean selected = koStarButton.getState().equals(eState.SELECTED);
    actionsInView.put(ActionW.KO_TOGGLE_STATE.cmd(), selected);

    return previousState != newSelectionState;
  }

  @Override
  public void disposeView() {
    detachPlayback();
    super.disposeView();
    FusionController.release(this);
  }

  @Override
  public void keyPressed(java.awt.event.KeyEvent e) {
    SeriesPlaybackProvider.Playback current = playback;
    if (current != null && current.keyPressed(e)) {
      e.consume();
      return;
    }
    super.keyPressed(e);
  }

  @Override
  public boolean isPlayable() {
    return playback != null;
  }

  /** What plays the object shown, null for a view of still images. */
  public SeriesPlaybackProvider.Playback getPlayback() {
    return playback;
  }

  @Override
  public void setPlaying(boolean playing) {
    SeriesPlaybackProvider.Playback current = playback;
    if (current != null) {
      current.setPlaying(playing);
    }
  }

  /** The frame of the video shown, from 1; 0 for a view of images or when it cannot be told. */
  public int playbackFrame() {
    SeriesPlaybackProvider.Playback current = playback;
    return current == null ? 0 : Math.max(0, current.frameNumber());
  }

  /** The time of the frame shown from the start of the video, in seconds; negative if unknown. */
  public double playbackSeconds() {
    SeriesPlaybackProvider.Playback current = playback;
    return current == null ? -1 : current.positionSeconds();
  }

  /**
   * Keeps the frame shown as an image of the study, see {@link FrameCapture}; the view tells it for
   * a moment, and tells why when it cannot be done.
   *
   * @return the capture, null when there is none
   */
  public FrameCapture.Captured captureFrame() {
    FrameCapture.Captured captured = null;
    String message;
    try {
      captured = FrameCapture.capture(this);
      message =
          Messages.format(
              captured.added() ? "FrameCapture.done" : "FrameCapture.known",
              String.valueOf(captured.frame()));
    } catch (java.io.IOException | RuntimeException e) {
      LOGGER.error("Capturing the frame of a video", e);
      message = Messages.getString("FrameCapture.failed");
    }
    showNotice(message);
    return captured;
  }

  /** Tells something for a moment in the middle of the view, as the result of an action on it. */
  public void showNotice(String message) {
    noticeText = message;
    noticeUntil = System.currentTimeMillis() + SLAB_FLASH_MS;
    if (noticeTimer == null) {
      noticeTimer = new Timer(SLAB_FLASH_MS + 50, _ -> repaint());
      noticeTimer.setRepeats(false);
    }
    noticeTimer.restart();
    repaint();
  }

  /** The message of {@link #captureFrame()}, for a moment in the middle of the view. */
  private void drawNotice(Graphics2D g2d) {
    if (noticeText == null || System.currentTimeMillis() >= noticeUntil) {
      return;
    }
    g2d.setFont(getLayerFont());
    FontMetrics fm = g2d.getFontMetrics();
    int pad = GuiUtils.getScaleLength(6);
    int w = fm.stringWidth(noticeText) + 2 * pad;
    int h = fm.getHeight() + pad;
    int x = (getWidth() - w) / 2;
    int y = (getHeight() - h) / 2;
    Color old = g2d.getColor();
    g2d.setColor(new Color(0, 0, 0, 160));
    int arc = GuiUtils.getScaleLength(10);
    g2d.fillRoundRect(x, y, w, h, arc, arc);
    g2d.setColor(old);
    FontTools.paintFontOutline(g2d, noticeText, (float) x + pad, y + pad / 2f + fm.getAscent());
  }

  /**
   * The drawings of a video belong to the frame they were made on: the view shows those of the
   * frame displayed. A drawing started on a video that plays stops the video on its frame.
   */
  private void showGraphicsOfFrame() {
    DicomImageElement img = getImage();
    SeriesPlaybackProvider.Playback current = playback;
    int frame = playbackFrame();
    if (img == null || current == null || frame <= 0) {
      return;
    }
    FrameGraphics frames = FrameGraphics.of(img);
    GraphicModel shown =
        img.getTagValue(TagW.PresentationModel) instanceof GraphicModel model ? model : null;
    int held = frames.shownFrame();
    if (graphicHoldFrame > 0) {
      if (frame != graphicHoldFrame) {
        return;
      }
      graphicHoldFrame = 0;
    } else if (held > 0
        && frame != held
        && graphicsSeenPlaying
        && current.isPlaying()
        && frames.changedSinceShown(shown)) {
      // Drawn while the video plays: the video comes back to the frame of the drawing
      graphicHoldFrame = held;
      graphicsSeenPlaying = false;
      current.showFrame(held);
      return;
    }
    // What was drawn on a frame the video stayed on is not drawn while it plays
    graphicsSeenPlaying = current.isPlaying();
    GraphicModel next = frames.show(frame, img, shown);
    if (next != shown) {
      img.setTag(TagW.PresentationModel, next);
    }
    if (next != null && getGraphicManager() != next) {
      updateGraphicManager(img, true);
    }
  }

  /** The video went to another frame: the star tells whether that frame is a key image. */
  public void playbackFrameChanged() {
    showGraphicsOfFrame();
    if (koStarButton.isVisible() && updateKOSelectedState(getImage())) {
      if (eventManager.getSelectedViewPane() == this
          && eventManager instanceof EventManager manager) {
        manager.updateKeyObjectComponentsListener(this);
      }
      repaint();
    }
  }

  /**
   * The frames of the video shown that are key images, in increasing order: those of the selected
   * key object, or of every key object of the series when none is selected.
   */
  public int[] playbackKeyFrames() {
    DicomImageElement img = getImage();
    if (playback == null || img == null) {
      return new int[0];
    }
    String sop = TagD.getTagValue(img, Tag.SOPInstanceUID, String.class);
    String seriesUid = TagD.getTagValue(img, Tag.SeriesInstanceUID, String.class);
    Collection<KOSpecialElement> documents =
        getActionValue(ActionW.KO_SELECTION.cmd()) instanceof KOSpecialElement selected
            ? List.of(selected)
            : DicomModel.getKoSpecialElements(getSeries());
    return documents.stream()
        .flatMapToInt(ko -> java.util.Arrays.stream(ko.getReferencedFrames(seriesUid, sop)))
        .distinct()
        .sorted()
        .toArray();
  }

  /** The height kept free at the bottom of the view for the controls of what it plays. */
  public int playbackInset() {
    SeriesPlaybackProvider.Playback current = playback;
    return current == null ? 0 : Math.max(0, current.bottomInset());
  }

  /** The corner lines of what the view plays, empty for a view of images. */
  public List<String> playbackInfo() {
    SeriesPlaybackProvider.Playback current = playback;
    return current == null ? List.of() : current.infoLines();
  }

  private void detachPlayback() {
    if (playback != null) {
      SeriesPlaybackProvider.Playback old = playback;
      playback = null;
      try {
        old.detach();
      } catch (RuntimeException e) {
        LOGGER.error("Detaching the playback of a view", e);
      }
    }
  }

  /** Gives the view to the plugin that plays its series, when the series is a video. */
  private void attachPlayback(MediaSeries<DicomImageElement> series) {
    if (series == null || playbackSeries == series && playback != null) {
      return;
    }
    detachPlayback();
    playbackSeries = series;
    SeriesPlaybackProvider provider = playbackProvider(series);
    if (provider != null) {
      try {
        playback = provider.attach(this, series);
      } catch (RuntimeException e) {
        LOGGER.error("Attaching the playback of a series", e);
      }
    }
  }

  /** The plugin that plays this series in a view, or null for a series of images. */
  public static SeriesPlaybackProvider playbackProvider(MediaSeries<?> series) {
    if (!(series instanceof org.weasis.dicom.codec.DicomVideoSeries)) {
      return null;
    }
    try {
      for (SeriesPlaybackProvider provider :
          GuiUtils.getUICore().getPluginManager().getExtensions(SeriesPlaybackProvider.class)) {
        if (provider.accepts(series)) {
          return provider;
        }
      }
    } catch (RuntimeException e) {
      LOGGER.error("Looking for a playback provider", e);
    }
    return null;
  }

  @Override
  public void setSeries(MediaSeries<DicomImageElement> series, DicomImageElement selectedDicom) {
    overlayElements = null;
    if (series != getSeries()) {
      detachPlayback();
      playbackSeries = null;
      // The choice of the graphics only is made for the states of a series
      actionsInView.remove(PresentationStateReader.TAG_PR_GRAPHICS_ONLY);
    }
    phaseAnchor = selectedDicom;
    try {
      super.setSeries(series, selectedDicom);
    } finally {
      phaseAnchor = null;
    }
    attachPlayback(series);
    updateTimeBar();

    // TODO
    // JFrame frame = new JFrame();
    // frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
    // JPanel pane = new JPanel();

    // layeredPane.setPreferredSize(new Dimension(200, 200));
    // pane.remove(layeredPane);
    // layeredPane.removeAll();
    // panner.setSize(200, 200);
    // layeredPane.add(panner, JLayeredPane.DEFAULT_LAYER);
    // pane.add(layeredPane);
    // panner.setBounds(0, 0, 200, 200);
    // pane.setBounds(0, 0, 200, 200);
    // frame.add(pane);
    // frame.pack();
    // frame.setVisible(true);

    if (series != null) {
      AuditLog.LOGGER.info(
          "open:series nb:{} modality:{}",
          series.getSeriesNumber(),
          TagD.getTagValue(series, Tag.Modality));
    }

    updateKOButtonVisibleState();
  }

  /**
   * The image whose window the shared controls follow when the stack lands on {@code slice}: the
   * slice itself, or null for a view that shows a derived image of it and keeps its window.
   */
  public DicomImageElement windowedImage(DicomImageElement slice) {
    return slice;
  }

  /** False for a view of derived images, which keeps its window from one image to the next. */
  protected boolean followsDefaultPreset() {
    // One window for all the phases: an automatic window per phase would hide the enhancement
    return !phaseChange;
  }

  // ---- time axis: the view shows one phase of a dynamic series ----

  /** The image the series is opened on: its phase is the one the view starts with. */
  private DicomImageElement phaseAnchor;

  /** True while a view changes phase (event thread only): the window is kept. */
  private static boolean phaseChange;

  /** False for a view that does not show the images of its series as they are (MPR). */
  protected boolean navigatesTime() {
    return true;
  }

  private PhaseFilter initialPhaseFilter() {
    if (series == null || !navigatesTime()) {
      return null;
    }
    try {
      TimeAxis axis = TimeAxis.of(series);
      if (!axis.isNavigable()) {
        return null;
      }
      int phase = axis.phaseOf(phaseAnchor != null ? phaseAnchor : getImage());
      return new PhaseFilter(axis, Math.max(phase, 1), null);
    } catch (RuntimeException e) {
      LOGGER.warn("Cannot read the time axis of the series", e);
      return null;
    }
  }

  @Override
  public void describeContent(jakarta.json.JsonObjectBuilder json) {
    TimeAxis axis = getTimeAxis();
    if (axis == null) {
      return;
    }
    json.add("phase", getPhase()).add("phaseCount", axis.size()); // NON-NLS
    Double offset = axis.phase(getPhase()).offset();
    if (offset != null && axis.hasTimes()) {
      json.add("time", Math.round(offset * 1000.0) / 1000.0) // NON-NLS
          .add("timeUnit", axis.kind() == TimeAxis.Kind.CARDIAC ? "ms" : "s"); // NON-NLS
    }
    json.add(
        "cineAxis", // NON-NLS
        eventManager instanceof EventManager manager && !manager.playsOverTime(this)
            ? EventManager.CINE_AXIS_SPACE
            : EventManager.CINE_AXIS_TIME);
  }

  /** The time axis the view is navigated along, null when its series is a plain stack. */
  public TimeAxis getTimeAxis() {
    return actionsInView.get(ActionW.FILTERED_SERIES.cmd()) instanceof PhaseFilter filter
        ? filter.axis()
        : null;
  }

  /** The 1-based phase the view shows, {@code 0} when its series has no time axis. */
  public int getPhase() {
    return actionsInView.get(ActionW.FILTERED_SERIES.cmd()) instanceof PhaseFilter filter
        ? filter.phase()
        : 0;
  }

  /**
   * Takes the time axis of the series again after its images changed (a download going on): the
   * view goes on with the phase of its image, or becomes a plain stack again.
   *
   * @return true when the axis of the view changed
   */
  public boolean refreshTimeAxis() {
    if (series == null || !navigatesTime()) {
      return false;
    }
    Object current = actionsInView.get(ActionW.FILTERED_SERIES.cmd());
    TimeAxis axis = TimeAxis.of(series);
    TimeAxis shown = current instanceof PhaseFilter filter ? filter.axis() : null;
    if (shown == axis || (shown == null && !axis.isNavigable())) {
      return false;
    }
    PhaseFilter next = null;
    if (axis.isNavigable()) {
      int phase = axis.phaseOf(getImage());
      next = new PhaseFilter(axis, Math.max(phase, 1), PhaseFilter.innerOf(current));
    }
    for (ViewCanvas<DicomImageElement> canvas : paneCanvases()) {
      canvas
          .getActionsInView()
          .put(ActionW.FILTERED_SERIES.cmd(), next != null ? next : PhaseFilter.innerOf(current));
    }
    return true;
  }

  /** Shows the time axis under the views of the pane when its series has one, removes it else. */
  @SuppressWarnings("unchecked")
  void updateTimeBar() {
    if (!(ViewportPane.getOwner(this) instanceof ViewportPane<?> owner)) {
      return;
    }
    ViewportPane<DicomImageElement> pane = (ViewportPane<DicomImageElement>) owner;
    boolean wanted = false;
    for (ViewCanvas<DicomImageElement> canvas : pane.getAllViewCanvases()) {
      wanted |= canvas instanceof View2d view && view.getTimeAxis() != null;
    }
    if (wanted && !(pane.getFooter() instanceof TimeAxisBar)) {
      pane.setFooter(new TimeAxisBar(pane));
    } else if (!wanted && pane.getFooter() instanceof TimeAxisBar) {
      pane.setFooter(null);
    } else if (pane.getFooter() != null) {
      pane.getFooter().repaint();
    }
  }

  /** The views that share the phase of this one: the tiles of its viewport, or itself. */
  @SuppressWarnings("unchecked")
  private List<ViewCanvas<DicomImageElement>> paneCanvases() {
    if (ViewportPane.isTile(this) && ViewportPane.getOwner(this) instanceof ViewportPane<?> pane) {
      return ((ViewportPane<DicomImageElement>) pane).getAllViewCanvases();
    }
    return List.of(this);
  }

  /**
   * Shows another phase at the slice the view is on. The window, the zoom and the graphics are
   * kept; the tiles of a tiled viewport change together.
   *
   * @param phase the 1-based phase, clamped to the axis
   * @return true when the view changed phase
   */
  @SuppressWarnings("unchecked")
  public boolean showPhase(int phase) {
    if (!(actionsInView.get(ActionW.FILTERED_SERIES.cmd()) instanceof PhaseFilter current)
        || !(series instanceof Series)) {
      return false;
    }
    TimeAxis axis = current.axis();
    int target = Math.clamp(phase, 1, axis.size());
    if (target == current.phase()) {
      return false;
    }
    PhaseFilter next = new PhaseFilter(axis, target, current.inner());
    if (series.size(next) == 0) {
      // Nothing of the Key Object selection in that phase
      return false;
    }
    ViewportPane<DicomImageElement> pane =
        ViewportPane.isTile(this) && ViewportPane.getOwner(this) instanceof ViewportPane<?> owner
            ? (ViewportPane<DicomImageElement>) owner
            : null;
    ViewCanvas<DicomImageElement> anchor = pane == null ? this : pane.getAnchorCanvas();
    DicomImageElement anchorImage = anchor.getImage();
    int index = pane == null ? getFrameIndex() : pane.getTileScrollIndex();
    for (ViewCanvas<DicomImageElement> canvas : paneCanvases()) {
      canvas.getActionsInView().put(ActionW.FILTERED_SERIES.cmd(), next);
    }
    // The same slice in the other phase: the phases hold their images in the same slice order
    int slice =
        anchorImage == null ? -1 : axis.phase(current.phase()).images().indexOf(anchorImage);
    List<DicomImageElement> images = axis.phase(target).images();
    if (slice >= 0 && slice < images.size()) {
      int found =
          ((Series<DicomImageElement>) series)
              .getImageIndex(images.get(slice), next, getCurrentSortComparator());
      if (found >= 0) {
        index = pane == null ? found : Math.max(found - Math.max(anchor.getTileOffset(), 0), 0);
      }
    }
    index = Math.clamp(index, 0, series.size(next) - 1);
    boolean old = phaseChange;
    phaseChange = true;
    try {
      if (pane == null) {
        showCineFrame(index);
      } else {
        pane.scrollTilesTo(index);
      }
    } finally {
      phaseChange = old;
    }
    return true;
  }

  /**
   * Shows a slice of the phase the view is on.
   *
   * @param slice the 0-based rank of the slice in the phase
   */
  @SuppressWarnings("unchecked")
  public void showSlice(int slice) {
    if (!(actionsInView.get(ActionW.FILTERED_SERIES.cmd()) instanceof PhaseFilter filter)
        || !(series instanceof Series)
        || ViewportPane.isTile(this)) {
      return;
    }
    List<DicomImageElement> images = filter.axis().phase(filter.phase()).images();
    if (slice < 0 || slice >= images.size()) {
      return;
    }
    int index =
        ((Series<DicomImageElement>) series)
            .getImageIndex(images.get(slice), filter, getCurrentSortComparator());
    if (index >= 0 && index != getFrameIndex()) {
      boolean old = phaseChange;
      phaseChange = true;
      try {
        showCineFrame(index);
      } finally {
        phaseChange = old;
      }
    }
  }

  @Override
  public void updateGraphicManager(DicomImageElement img, boolean updateGraphics) {
    boolean shared = updateGraphics && shareGraphicsOverTime(img);
    super.updateGraphicManager(img, updateGraphics);
    if (shared) {
      // The values of a region are the ones of the phase on screen
      graphicManager.updateLabels(Boolean.TRUE, this);
    }
  }

  /**
   * A region is compared over time: the graphics of a slice are the same at every phase. The image
   * takes the graphics of its slice at another phase when it has none of its own.
   *
   * @return true when the image shows graphics that other phases show too
   */
  private boolean shareGraphicsOverTime(DicomImageElement img) {
    if (img == null
        || !(actionsInView.get(ActionW.FILTERED_SERIES.cmd()) instanceof PhaseFilter filter)
        || !Settings.get(CoreSettings.TIME_GRAPHICS_SHARED)) {
      return false;
    }
    TimeAxis axis = filter.axis();
    int phase = axis.phaseOf(img);
    if (phase < 1) {
      return false;
    }
    int slice = axis.phase(phase).images().indexOf(img);
    Object own = img.getTagValue(TagW.PresentationModel);
    for (TimeAxis.Phase other : axis.phases()) {
      if (other.index() == phase || slice < 0 || slice >= other.count()) {
        continue;
      }
      Object model = other.images().get(slice).getTagValue(TagW.PresentationModel);
      if (model != null) {
        if (own == null) {
          img.setTag(TagW.PresentationModel, model);
          return true;
        }
        return own == model;
      }
    }
    return false;
  }

  private boolean followDefaultPreset(DicomImageElement img) {
    return getDisplayOpManager()
        .getNode(WindowOp.OP_NAME)
        .filter(WindowAndPresetsOp.class::isInstance)
        .map(WindowAndPresetsOp.class::cast)
        .map(op -> op.followDefaultPreset(img))
        .orElse(false);
  }

  @Override
  public void setImage(DicomImageElement img) {
    boolean newImg = img != null && !img.equals(imageLayer.getSourceImage());
    if (newImg) {
      deletePrLayers();
      PrGraphicUtil.applyPresentationModel(img);
    }
    boolean newWindow = newImg && followsDefaultPreset() && followDefaultPreset(img);
    super.setImage(img);
    if (newWindow
        && eventManager instanceof EventManager manager
        && manager.getSelectedViewPane() == this) {
      manager.updateWindowLevelComponentsListener(img, this);
    }
    if (newImg && eventManager instanceof EventManager manager) {
      // a drawing or a key image made since the last image is one more mark
      manager.updateInterestMarks(this);
    }

    if (img == null) {
      // An emptied view (a tile past the end of the series) has no image in a KO
      updateKOSelectedState(null);
    }
    if (newImg) {
      updateSegmentation(img);
      updateOverlays(img);
      updatePrButtonState(img);
      updateKOSelectedState(img);
    }
  }

  @Override
  public void reset() {
    super.reset();
    if (getActionValue(ActionW.PR_STATE.cmd()) instanceof PRSpecialElement pr) {
      setPresentationState(pr, true);
    }
  }

  /** Whether only the graphics of the presentation states are applied to this view. */
  boolean isPresentationGraphicsOnly() {
    return PresentationStateReader.isGraphicsOnly(actionsInView);
  }

  /**
   * Applies the whole presentation states, or their graphics, shutter and spatial transformation
   * only: the window, the level and the color map then stay the ones of the view.
   */
  void setPresentationGraphicsOnly(boolean graphicsOnly) {
    if (graphicsOnly == isPresentationGraphicsOnly()) {
      return;
    }
    Object current = actionsInView.get(ActionW.PR_STATE.cmd());
    boolean shown =
        current instanceof PRSpecialElement && actionsInView.get(PRManager.TAG_PR_APPLIED) != null;
    if (shown) {
      // Leaves the state with the old rule: its window goes with it, the one of the user stays
      setPresentationState(null, true);
    }
    actionsInView.put(PresentationStateReader.TAG_PR_GRAPHICS_ONLY, graphicsOnly);
    if (shown) {
      setPresentationState(current, true);
    }
  }

  /** Shows an image of the series, through the scroll action when the view is the selected one. */
  void showImage(DicomImageElement image) {
    if (image == null || !(series instanceof Series<DicomImageElement> stack)) {
      return;
    }
    @SuppressWarnings("unchecked")
    Filter<DicomImageElement> filter =
        (Filter<DicomImageElement>) actionsInView.get(ActionW.FILTERED_SERIES.cmd());
    int index = stack.getImageIndex(image, filter, getCurrentSortComparator());
    if (index < 0) {
      return;
    }
    if (this == eventManager.getSelectedViewPane()) {
      eventManager.getAction(ActionW.SCROLL_SERIES).ifPresent(s -> s.setSliderValue(index + 1));
    } else {
      setImage(image);
    }
  }

  private void deletePrLayers() {
    // Delete previous PR Layers
    List<GraphicLayer> dcmLayers =
        (List<GraphicLayer>) actionsInView.get(PRManager.TAG_DICOM_LAYERS);
    if (dcmLayers != null) {
      // Prefer to delete by type because layer uid can change
      for (GraphicLayer layer : dcmLayers) {
        graphicManager.deleteByLayer(layer);
      }
      actionsInView.remove(PRManager.TAG_DICOM_LAYERS);
    }
  }

  void updatePR() {
    DicomImageElement img = imageLayer.getSourceImage();
    if (img != null) {
      updatePrButtonState(img);
    }
  }

  private synchronized void updatePrButtonState(DicomImageElement img) {
    Object oldPR = getActionValue(ActionW.PR_STATE.cmd());
    ViewButton prButton = PRManager.buildPrSelection(this, series, img);
    getViewButtons().removeIf(b -> b == null || ActionW.PR_STATE.getTitle().equals(b.getName()));
    if (prButton != null) {
      prButton.setVisible(true);
      getViewButtons().add(prButton);
    } else if (oldPR instanceof PRSpecialElement) {
      setPresentationState(null, true);
      actionsInView.put(ActionW.PR_STATE.cmd(), oldPR);
    } else if (ActionState.NoneLabel.NONE.equals(oldPR)) {
      // No persistence for NONE
      actionsInView.put(ActionW.PR_STATE.cmd(), null);
    }
  }

  public void updateSegmentation() {
    updateSegmentation(imageLayer.getSourceImage());
  }

  /**
   * Requests a segmentation refresh and repaint, collapsing bursts into a single pass. Each SEG
   * file of a study notifies twice while it loads (contours parsed, then canonical volume built)
   * and every pass re-slices <em>all</em> the segmentations that apply to the displayed image, so
   * on a study holding dozens of SEG files the naive one-refresh-per-notification behaviour is
   * quadratic and floods the Java2D pipeline with overlay surfaces. Must be called on the EDT.
   */
  public void requestSegmentationUpdate() {
    if (segUpdatePending) {
      return;
    }
    segUpdatePending = true;
    // Deliberately not GuiExecutor.execute(): the notifications are already delivered on the EDT,
    // and running inline would refresh once per notification instead of once per burst.
    SwingUtilities.invokeLater(
        () -> {
          segUpdatePending = false;
          updateSegmentation();
          repaint();
        });
  }

  /**
   * Rebuilds the overlays of the special elements referencing the image (SR regions). Called on
   * every image change, so the element list of the patient is cached until {@link
   * #updateOverlays()} or a series change invalidates it.
   */
  private void updateOverlays(DicomImageElement img) {
    SpecialElementOverlay.apply(graphicManager, img, LayerType.DICOM_SR, getOverlayElements());
  }

  /** Refreshes the overlays after a special element was added to or removed from the patient. */
  public void updateOverlays() {
    overlayElements = null;
    updateOverlays(imageLayer.getSourceImage());
    repaint();
  }

  private List<SpecialElementOverlay> getOverlayElements() {
    List<SpecialElementOverlay> list = overlayElements;
    if (list == null) {
      list = List.of();
      if (series != null && series.getTagValue(TagW.ExplorerModel) instanceof DicomModel model) {
        MediaSeriesGroup patient = model.getParent(series, DicomModel.patient);
        list =
            List.copyOf(model.getSpecialElementsFromPatient(SpecialElementOverlay.class, patient));
      }
      overlayElements = list;
    }
    return list;
  }

  /** The contours the visible segmentations and structure sets hold for {@code img}. */
  private Set<SegContour> segContours(DicomImageElement img, List<SpecialElementRegion> building) {
    Set<SegContour> contours = new LinkedHashSet<>();
    String patientPseudoUID = DicomModel.getPatientPseudoUID(series);
    List<SpecialElementRegion> segList =
        HiddenSeriesManager.getHiddenElementsFromPatient(
            SpecialElementRegion.class, patientPseudoUID);
    for (SpecialElementRegion seg : segList) {
      if (seg.isVisible() && seg.containsSopInstanceUIDReference(img)) {
        // Checked after getContours(): that call may itself schedule the volume build
        Set<LazyContourLoader> loaders = seg.getContours(img);
        if (seg.isSegmentationVolumeBuilding()) {
          building.add(seg);
        }
        if (loaders != null && !loaders.isEmpty()) {
          for (LazyContourLoader lazyLoader : loaders) {
            try {
              Set<SegContour> c = lazyLoader.getLazyContours();
              if (c != null && !c.isEmpty()) {
                contours.addAll(c);
              }
            } catch (Exception e) {
              LOGGER.error("Error loading contours", e);
            }
          }
        }
      }
    }
    return contours;
  }

  /** The vector contours of the segmentations on {@code image}, as for the displayed one. */
  @Override
  public List<Graphic> getDerivedGraphics(DicomImageElement image) {
    List<Graphic> graphics = new ArrayList<>();
    if (series != null && image != null) {
      for (SegContour c : segContours(image, new ArrayList<>())) {
        Graphic graphic = c.isFractional() ? null : c.getSegGraphic();
        if (graphic != null) {
          graphics.add(graphic);
        }
      }
    }
    return graphics;
  }

  private void updateSegmentation(DicomImageElement img) {
    graphicManager.deleteByLayerType(LayerType.DICOM_SEG);
    segOverlayImage = null;
    List<SpecialElementRegion> building = new ArrayList<>();
    if (series != null && img != null) {
      Set<SegContour> contours = segContours(img, building);
      if (!contours.isEmpty()) {
        // Separate fractional (raster overlay) and binary (vector contour) segmentations
        List<SegContour> fractionalContours = new ArrayList<>();
        for (SegContour c : contours) {
          if (c.isFractional()) {
            fractionalContours.add(c);
          } else {
            // Binary contours: render as vector graphics (existing path)
            Graphic graphic = c.getSegGraphic();
            if (graphic != null) {
              for (PropertyChangeListener listener : graphicManager.getGraphicsListeners()) {
                graphic.addPropertyChangeListener(listener);
              }
              graphicManager.addGraphic(graphic);
            }
          }
        }

        // Fractional contours: composite into a single RGBA overlay image
        if (!fractionalContours.isEmpty()) {
          PlanarImage sourceImg = img.getImage();
          if (sourceImg != null) {
            segOverlayImage =
                org.weasis.core.ui.model.graphic.imp.seg.FractionalOverlay.compositeOverlays(
                    fractionalContours, sourceImg.width(), sourceImg.height());
          }
        }
      }
    }
    this.loadingSegs = List.copyOf(building);
  }

  /**
   * {@code true} while at least one tracked segmentation is still building its canonical volume.
   * Evaluated live at paint time so the message disappears on the next repaint even if the build
   * ended without notifying this view.
   */
  protected boolean isSegLoading() {
    return loadingSegs.stream().anyMatch(SpecialElementRegion::isSegmentationVolumeBuilding);
  }

  /** {@code true} when a segmentation build was pending at the last update pass. */
  boolean hasPendingSegLoading() {
    return !loadingSegs.isEmpty();
  }

  /**
   * {@code true} while the rectified volume of the fusion overlay displayed by this view is still
   * being built. Like {@link #isSegLoading()} it is evaluated at paint time, so the message
   * disappears on the repaint that follows the build.
   */
  protected boolean isFusionLoading() {
    OpManager disOp = getDisplayOpManager();
    if (!disOp
        .getParamValue(FusionOp.OP_NAME, FusionOp.P_FUSION_ENABLED, Boolean.class)
        .orElse(Boolean.FALSE)) {
      return false;
    }
    return FusionController.isVolumeBuilding(
        disOp.getParamValue(FusionOp.OP_NAME, FusionOp.P_FUSION_SERIES).orElse(null));
  }

  @Override
  protected void drawOnTop(Graphics2D g2d) {
    super.drawOnTop(g2d);
    BufferedImage overlay = segOverlayImage;
    if (overlay != null) {
      // Re-enter the image coordinate space (translate + affineTransform) to draw the overlay
      // aligned with the source image pixels. The image is rendered by OpenCV, whose pixel centres
      // have integer coordinates: overlay pixel (x, y) must cover [x - 0.5, x + 0.5].
      java.awt.geom.Point2D p = getClipViewCoordinatesOffset();
      AffineTransform overlayTransform = new AffineTransform(affineTransform);
      overlayTransform.translate(-0.5, -0.5);
      g2d.translate(p.getX(), p.getY());
      g2d.drawImage(overlay, overlayTransform, null);
      g2d.translate(-p.getX(), -p.getY());
    }
    drawLoadingMessages(g2d);
    drawSlabFlash(g2d);
    drawNotice(g2d);
  }

  /**
   * Shows the slab for a moment after it changed (Alt+wheel, a drag of the slab lines, a shortcut)
   * when the corner text is hidden: the tag of the derived image says it too, but a projection must
   * never change unnoticed.
   */
  private void drawSlabFlash(Graphics2D g2d) {
    String summary = Slab.summaryOf(this);
    if (!Objects.equals(summary, lastSlabSummary)) {
      if (slabSummaryKnown || summary != null) {
        slabFlashUntil = System.currentTimeMillis() + SLAB_FLASH_MS;
        if (slabFlashTimer == null) {
          slabFlashTimer = new Timer(SLAB_FLASH_MS + 50, _ -> repaint());
          slabFlashTimer.setRepeats(false);
        }
        slabFlashTimer.restart();
      }
      lastSlabSummary = summary;
      slabSummaryKnown = true;
    }
    boolean textShown = infoLayer != null && LangUtil.nullToTrue(infoLayer.getVisible());
    if (textShown || System.currentTimeMillis() >= slabFlashUntil) {
      return;
    }
    String text = summary == null ? Messages.getString("Slab.off") : summary;
    g2d.setFont(getLayerFont());
    FontMetrics fm = g2d.getFontMetrics();
    int pad = GuiUtils.getScaleLength(6);
    int w = fm.stringWidth(text) + 2 * pad;
    int h = fm.getHeight() + pad;
    int x = (getWidth() - w) / 2;
    int y = getHeight() - h - fm.getHeight() * 3;
    Color old = g2d.getColor();
    g2d.setColor(new Color(0, 0, 0, 160));
    int arc = GuiUtils.getScaleLength(10);
    g2d.fillRoundRect(x, y, w, h, arc, arc);
    g2d.setColor(old);
    FontTools.paintFontOutline(g2d, text, (float) x + pad, y + pad / 2f + fm.getAscent());
  }

  /** Paints the pending background builds, stacked at the bottom of the view. */
  private void drawLoadingMessages(Graphics2D g2d) {
    List<String> messages = new ArrayList<>(2);
    if (isSegLoading()) {
      messages.add(Messages.getString("seg.loading"));
    }
    if (isFusionLoading()) {
      messages.add(Messages.getString("fusion.loading"));
    }
    if (messages.isEmpty()) {
      return;
    }
    g2d.setFont(getLayerFont());
    FontMetrics fm = g2d.getFontMetrics();
    float y = getHeight() - fm.getHeight() * (messages.size() + 1f);
    for (String msg : messages) {
      float x = (getWidth() - fm.stringWidth(msg)) / 2f;
      FontTools.paintColorFontOutline(g2d, msg, x, y, Color.ORANGE);
      y += fm.getHeight();
    }
  }

  protected void sortStack(Comparator<DicomImageElement> sortComparator) {
    if (sortComparator != null) {
      // Only refresh UI components, Fix WEA-222
      eventManager.updateComponentsListener(this);
    }
  }

  @Override
  protected void computeCrosslines(double location) {
    DicomImageElement image = this.getImage();
    if (image != null) {
      GeometryOfSlice sliceGeometry = image.getSliceGeometry();
      if (sliceGeometry != null && sliceGeometry.isRowColumnOrthogonal()) {
        ViewCanvas<DicomImageElement> view2DPane = eventManager.getSelectedViewPane();
        MediaSeries<DicomImageElement> selSeries =
            view2DPane == null ? null : view2DPane.getSeries();
        if (selSeries != null) {
          // Get the current image of the selected Series
          DicomImageElement selImage = view2DPane.getImage();
          // Get the first and the last image of the selected Series according to Slice Location

          DicomImageElement firstImage = null;
          DicomImageElement lastImage = null;
          double min = Double.MAX_VALUE;
          double max = -Double.MAX_VALUE;
          final Iterable<DicomImageElement> list =
              selSeries.getMedias(
                  (Filter<DicomImageElement>)
                      view2DPane.getActionValue(ActionW.FILTERED_SERIES.cmd()),
                  getCurrentSortComparator());
          synchronized (selSeries) {
            for (DicomImageElement dcm : list) {
              Double loc = (Double) dcm.getTagValue(TagW.SlicePosition);
              if (loc != null) {
                if (min > loc) {
                  min = loc;
                  firstImage = dcm;
                }
                if (max < loc) {
                  max = loc;
                  lastImage = dcm;
                }
              }
            }
          }

          GraphicLayer layer = AbstractGraphicModel.getOrBuildLayer(this, LayerType.CROSSLINES);
          // IntersectSlice: display a line representing the center of the slice
          IntersectSlice slice = new IntersectSlice(sliceGeometry);
          if (firstImage != null && firstImage != lastImage) {
            addCrossline(firstImage, layer, slice, Color.cyan);
          }
          if (lastImage != null && firstImage != lastImage) {
            addCrossline(lastImage, layer, slice, Color.cyan);
          }
          if (selImage != null) {
            // IntersectVolume: display a rectangle to show the slice thickness
            if (!addCrossline(selImage, layer, new IntersectVolume(sliceGeometry), Color.blue)) {
              // When the volume limits are outside the image, get only the intersection
              addCrossline(selImage, layer, slice, Color.blue);
            }
          }
          repaint();
        }
      }
    }
  }

  public List<Point2D> getCrossLine(GeometryOfSlice sliceGeometry, LocalizerPoster localizer) {
    if (sliceGeometry != null && localizer != null && sliceGeometry.isRowColumnOrthogonal()) {
      List<Point2D> pts = localizer.getOutlineOnLocalizerForThisGeometry(sliceGeometry);
      if (pts != null && !pts.isEmpty()) {
        int lastPointIndex = pts.size() - 1;
        if (lastPointIndex > 0) {
          Point2D checkPoint = pts.get(lastPointIndex);
          if (Objects.equals(checkPoint, pts.get(--lastPointIndex))) {
            pts.remove(lastPointIndex);
          }
        }
        return pts;
      }
    }
    return null;
  }

  protected boolean addCrossline(
      DicomImageElement selImage, GraphicLayer layer, LocalizerPoster localizer, Color color) {
    GeometryOfSlice sliceGeometry = selImage.getSliceGeometry();
    List<Point2D> pts = getCrossLine(sliceGeometry, localizer);
    if (pts != null) {
      try {
        Graphic graphic;
        if (pts.size() == 2) {
          graphic = new LineGraphic().buildGraphic(pts);
        } else {
          graphic = new PolygonGraphic().buildGraphic(pts);
        }
        graphic.setPaint(color);
        graphic.setLabelVisible(Boolean.FALSE);
        graphic.setLayer(layer);

        graphicManager.addGraphic(graphic);
        return true;
      } catch (InvalidShapeException e) {
        LOGGER.error("Building crossline", e);
      }
    }
    return false;
  }

  @Override
  public synchronized void enableMouseAndKeyListener(MouseActions actions) {
    super.enableMouseAndKeyListener(actions);
    if (lens != null) {
      lens.enableMouseListener();
    }
  }

  public MouseActionAdapter getMouseAdapter(String command) {
    if (command.equals(ActionW.CONTEXTMENU.cmd())) {
      return contextMenuHandler;
    } else if (command.equals(ActionW.WINLEVEL.cmd())) {
      return getAction(ActionW.LEVEL);
    }

    Optional<Feature<? extends ActionState>> actionKey = eventManager.getActionKey(command);
    if (actionKey.isEmpty()) {
      return null;
    }

    if (actionKey.get().isDrawingAction()) {
      return graphicMouseHandler;
    }

    Optional<? extends ActionState> actionState = eventManager.getAction(actionKey.get());
    if (actionState.isPresent() && actionState.get() instanceof MouseActionAdapter listener) {
      return listener;
    }
    return null;
  }

  public boolean isAutoCenter(Point2D p) {
    Point2D pt = getClipViewCoordinatesOffset();
    Rectangle2D bounds = new Rectangle2D.Double(-pt.getX(), -pt.getY(), getWidth(), getHeight());
    GeomUtil.growRectangle(bounds, -10);
    Shape path = inverseTransform.createTransformedShape(bounds);
    if (path instanceof Path2D path2D) {
      return !path2D.contains(p);
    }
    return !bounds.contains(p); // NOSONAR false positive
  }

  public void computeCrosshair(Vector3d p3, PanPoint panPoint) {
    DicomImageElement image = this.getImage();
    if (image != null) {
      boolean released = panPoint.getState() == State.DRAGEND;
      if (!released) {
        graphicManager.deleteByLayerType(LayerType.CROSSLINES);
      }
      GeometryOfSlice sliceGeometry = image.getSliceGeometry();
      if (sliceGeometry != null) {
        Plane plane = this.getPlane();
        if (plane != null && p3 != null) {
          Point2D p = sliceGeometry.getImagePosition(p3);
          if (p != null) {
            Vector3d dim = sliceGeometry.getDimensions();
            boolean axial = Plane.AXIAL.equals(plane);
            Point2D centerPt = new Point2D.Double(p.getX(), p.getY());
            int centerGap =
                eventManager.getOptions().getIntProperty(View2d.P_CROSSHAIR_CENTER_GAP, 40);
            GraphicLayer layer = AbstractGraphicModel.getOrBuildLayer(this, LayerType.CROSSLINES);
            if (released) {
              int mode = eventManager.getOptions().getIntProperty(View2d.P_CROSSHAIR_MODE, 1);
              if (mode == 2 || mode == 1 && isAutoCenter(p)) {
                setCenter(p.getX() - dim.y * 0.5, p.getY() - dim.x * 0.5);
              }
            } else {
              List<Point2D> pts = new ArrayList<>();
              pts.add(new Point2D.Double(p.getX(), -50.0));
              pts.add(new Point2D.Double(p.getX(), dim.x + 50));

              boolean sagittal = Plane.SAGITTAL.equals(plane);
              Color color1 = axial ? Biped.A.getColor() : Biped.F.getColor();
              addCrosshairLine(layer, pts, color1, centerPt, centerGap);

              List<Point2D> pts2 = new ArrayList<>();
              Color color2 = sagittal ? Biped.A.getColor() : Biped.R.getColor();
              pts2.add(new Point2D.Double(-50.0, p.getY()));
              pts2.add(new Point2D.Double(dim.y + 50, p.getY()));
              addCrosshairLine(layer, pts2, color2, centerPt, centerGap);

              // Remember the position so the crosshair can be redrawn after an asynchronous
              // image change swaps the graphic model and discards these graphics.
              lastCrosshairPosition = p3;

              //            PlanarImage dispImg = image.getImage();
              //            if (dispImg != null) {
              //              Rectangle2D rect =
              //                  new Rectangle2D.Double(
              //                      0,
              //                      0,
              //                      dispImg.width() * image.getRescaleX(),
              //                      dispImg.height() * image.getRescaleY());
              //              addRectangle(layer, rect, axial ? Biped.F.getColor() : sagittal ?
              // Biped.R.getColor()  : Biped.A.getColor() );
              //            }
            }
          }
        }
      }
    }
  }

  protected void addCrosshairLine(
      GraphicLayer layer, List<Point2D> pts, Color color, Point2D center, int centerGap) {
    if (pts != null && !pts.isEmpty()) {
      try {
        Graphic graphic;
        if (pts.size() == 2) {
          LineWithGapGraphic line = new LineWithGapGraphic();
          line.setCenterGap(center);
          line.setGapSize(centerGap);
          graphic = line.buildGraphic(pts);
        } else {
          graphic = new PolygonGraphic().buildGraphic(pts);
        }
        graphic.setPaint(color);
        graphic.setLabelVisible(Boolean.FALSE);
        graphic.setLayer(layer);

        graphicManager.addGraphic(graphic);
      } catch (InvalidShapeException e) {
        LOGGER.error("Add crosshair line", e);
      }
    }
  }

  protected void addRectangle(GraphicLayer layer, Rectangle2D rect, Color color) {
    if (rect != null && layer != null) {
      try {
        Graphic graphic = new RectangleGraphic().buildGraphic(rect);
        graphic.setPaint(color);
        graphic.setLabelVisible(Boolean.FALSE);
        graphic.setFilled(Boolean.FALSE);
        graphic.setLayer(layer);

        graphicManager.addGraphic(graphic);

      } catch (InvalidShapeException e) {
        LOGGER.error("Add rectangle", e);
      }
    }
  }

  public Plane getPlane() {
    Plane plane = null;
    MediaSeries<DicomImageElement> s = getSeries();
    if (s != null) {
      Object img = s.getMedia(MediaSeries.MEDIA_POSITION.MIDDLE, null, null);
      if (img instanceof DicomImageElement imageElement) {
        Plan orientation = ImageOrientation.getPlan(imageElement);
        if (orientation != null) {
          if (Plan.AXIAL.equals(orientation)) {
            plane = Plane.AXIAL;
          } else if (Plan.CORONAL.equals(orientation)) {
            plane = Plane.CORONAL;
          } else if (Plan.SAGITTAL.equals(orientation)) {
            plane = Plane.SAGITTAL;
          }
        }
      }
    }
    return plane;
  }

  @Override
  public void resetMouseAdapter() {
    super.resetMouseAdapter();

    // reset context menu that is a field of this instance
    contextMenuHandler.setButtonMaskEx(0);
    graphicMouseHandler.setButtonMaskEx(0);
  }

  @Override
  protected void fillPixelInfo(
      final PixelInfo pixelInfo, final DicomImageElement imageElement, final double[] c) {
    if (c != null && c.length >= 1) {
      WlPresentation wlp = null;
      Optional<ImageOpNode> wlOp = getDisplayOpManager().getNode(WindowOp.OP_NAME);
      if (wlOp.isPresent() && wlOp.get() instanceof WindowOp windowOp) {
        wlp = windowOp.getWlPresentation();
      }
      for (int i = 0; i < c.length; i++) {
        c[i] = imageElement.pixelToRealValue(c[i], wlp).doubleValue();
      }
      pixelInfo.setValues(c);
    }
  }

  @Override
  public void handleLayerChanged(ImageLayer layer) {
    repaint();
  }

  public boolean hasValidContent() {
    return getSourceImage() != null;
  }

  public JPopupMenu buildGraphicContextMenu(final MouseEvent evt, final List<Graphic> selected) {
    return GraphicEditActions.buildGraphicContextMenu(this, evt, selected, graphicMouseHandler);
  }

  public JPopupMenu buildContextMenu(final MouseEvent evt) {
    JPopupMenu popupMenu = buildLeftMouseActionMenu();
    int count = popupMenu.getComponentCount();

    // What is under the pointer comes first, then the image, then the view
    GraphicEditActions.addSelectUnderCursorMenu(popupMenu, this, evt);
    count = addGroup(popupMenu, count, SegmentMenu.items(this, findSegRegionAt(evt)));
    count = addGroup(popupMenu, count, pointerItems(evt));
    SeriesPlaybackProvider.Playback played = playback;
    if (played != null) {
      count = addGroup(popupMenu, count, played.contextItems());
    }
    GraphicEditActions.addPasteItems(popupMenu, this, evt);
    count = addSeparatorToPopupMenu(popupMenu, count);

    if (eventManager instanceof EventManager manager) {
      count = addGroup(popupMenu, count, imageItems(manager));
      List<List<JMenuItem>> groups =
          displayMenus(
              manager, this, name -> "weasis.contextmenu." + name, true, evt.getX(), evt.getY());
      for (List<JMenuItem> group : groups) {
        count = addSeparatorToPopupMenu(popupMenu, count);
        group.forEach(popupMenu::add);
      }
    }

    String pClose = "weasis.contextmenu.close";
    if (LangUtil.nullToTrue((Boolean) actionsInView.get(pClose))
        && GuiUtils.getUICore().getSystemPreferences().getBooleanProperty(pClose, true)) {
      JMenuItem close = new JMenuItem(Messages.common("close"));
      close.addActionListener(e -> View2d.this.setSeries(null, null));
      popupMenu.add(close);
    }
    return popupMenu;
  }

  /** Adds the entries between two separators; nothing when there are none. */
  private int addGroup(JPopupMenu popupMenu, int count, List<? extends JComponent> items) {
    if (items.isEmpty()) {
      return count;
    }
    int start = addSeparatorToPopupMenu(popupMenu, count);
    items.forEach(popupMenu::add);
    return addSeparatorToPopupMenu(popupMenu, start);
  }

  /** The entries of the context menu about what a subclass shows under the pointer. */
  protected List<JMenuItem> pointerItems(MouseEvent evt) {
    return List.of();
  }

  /** The entries of the context menu about the settings a subclass adds to the view. */
  protected List<JMenuItem> viewItems() {
    return List.of();
  }

  /** The key image mark and the DICOM information of the image shown. */
  private List<JMenuItem> imageItems(EventManager manager) {
    List<JMenuItem> items = new ArrayList<>();
    if (getImage() == null) {
      return items;
    }
    String keyImage = "weasis.contextmenu.keyImage";
    boolean offered =
        LangUtil.nullToTrue((Boolean) actionsInView.get(keyImage))
            && EventManager.isMenuEnabled(keyImage);
    manager
        .getAction(ActionW.KO_TOGGLE_STATE)
        .filter(a -> offered && a.isActionEnabled())
        .ifPresent(
            action -> {
              boolean marked = eState.SELECTED.equals(koStarButton.getState());
              JCheckBoxMenuItem item =
                  new JCheckBoxMenuItem(Messages.getString("key.image"), marked);
              item.setAccelerator(
                  new KeyBinding(
                          ActionW.KO_TOGGLE_STATE.getKeyCode(),
                          ActionW.KO_TOGGLE_STATE.getModifier())
                      .toKeyStroke());
              item.addActionListener(e -> action.setSelected(!marked));
              items.add(item);
            });
    if (EventManager.isMenuEnabled("weasis.contextmenu.information")) {
      JMenuItem item =
          new JMenuItem(ActionW.SHOW_HEADER.getTitle(), ResourceUtil.getIcon(ActionIcon.METADATA));
      GuiUtils.applySelectedIconEffect(item);
      item.addActionListener(_ -> DicomInformationTool.open());
      items.add(item);
    }
    if (TimeCurveSampler.axisOf(getSeries()) != null) {
      JMenuItem item = new JMenuItem(Messages.getString("TimeCurveView.component"));
      item.addActionListener(_ -> TimeCurveView.open(manager.getSelectedView2dContainer()));
      items.add(item);
    }
    if (TimeMapService.accepts(getSeries())) {
      JMenu maps = new JMenu(Messages.getString("TimeMap.menu"));
      MediaSeries<DicomImageElement> source = getSeries();
      for (TimeMaps.Kind kind : TimeMaps.Kind.values()) {
        JMenuItem item = new JMenuItem(Messages.getString("TimeMap." + kind.id())); // NON-NLS
        item.addActionListener(_ -> TimeMapService.createAndOpen(source, kind));
        maps.add(item);
      }
      items.add(maps);
    }
    return items;
  }

  /**
   * The views that view is manually synchronized with, to give the wiring to the view that replaces
   * it before it is disposed.
   */
  @SuppressWarnings("unchecked")
  public static List<ViewCanvas<DicomImageElement>> manualSyncTargets(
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

  /**
   * The menus about how a view shows its series, in groups to separate: the rendering (preset, LUT,
   * filter), the geometry and the stack (zoom, orientation, reformat, slab, cine, sort), the
   * viewport layout and the reset. The context menu of a view and the menu of the viewer in the
   * menu bar are both built from this list, so an entry of one is in the other.
   *
   * @param prop the preference that shows or hides a menu, from its name ({@code presets}, {@code
   *     zoom}…); gives null for a menu that is always shown
   * @param contextual leaves out what does not apply to the series of the view (the cine of a
   *     series without a time dimension), as a context menu does; the menu of the viewer lists
   *     everything
   * @param x where the editor of the slab opens in the view
   * @param y where the editor of the slab opens in the view
   */
  static List<List<JMenuItem>> displayMenus(
      EventManager manager,
      View2d view,
      UnaryOperator<String> prop,
      boolean contextual,
      int x,
      int y) {
    List<JMenuItem> rendering = new ArrayList<>();
    rendering.add(manager.getPresetMenu(prop.apply("presets"))); // NON-NLS
    rendering.add(manager.getLutShapeMenu(prop.apply("lutShape"))); // NON-NLS
    rendering.add(manager.getLutMenu(prop.apply("lut"))); // NON-NLS
    rendering.add(manager.getLutInverseMenu(prop.apply("invertLut"))); // NON-NLS
    rendering.add(manager.getFilterMenu(prop.apply("filter"))); // NON-NLS

    List<JMenuItem> stack = new ArrayList<>();
    stack.add(manager.getZoomMenu(prop.apply("zoom"))); // NON-NLS
    stack.add(manager.getOrientationMenu(prop.apply("orientation"))); // NON-NLS
    if (view != null) {
      if (ReformatMenu.applies(view)) {
        stack.add(ReformatMenu.menu(manager.getSelectedView2dContainer(), view));
      }
      stack.add(SlabEditor.menu(view, view, x, y));
    }
    if (!contextual
        || view == null
        || Relevance.applies(
            Relevance.TEMPORAL,
            ViewContexts.of(manager.getSelectedView2dContainer(), view.getSeries()))) {
      stack.add(manager.getCineMenu(prop.apply("cine"))); // NON-NLS
    }
    stack.add(manager.getSortStackMenu(prop.apply("sortstack"))); // NON-NLS
    if (view != null) {
      stack.add(InterestNavigator.menu(view));
    }

    List<JMenuItem> viewport = new ArrayList<>();
    viewport.add(manager.getViewportLayoutMenu(prop.apply("viewport"))); // NON-NLS
    if (view != null && view.navigatesTime() && EventManager.timeAxisOf(view) != null) {
      JMenuItem tiles = new JMenuItem(Messages.getString("TimeAxis.tile_over_time"));
      tiles.addActionListener(_ -> manager.tileOverTime(view, 4, EventManager.phaseOf(view), 1));
      viewport.add(tiles);
    }
    if (contextual && view != null) {
      viewport.addAll(view.viewItems());
    }
    List<JMenuItem> reset = new ArrayList<>();
    reset.add(manager.getResetMenu(prop.apply("reset"))); // NON-NLS

    List<List<JMenuItem>> groups = new ArrayList<>();
    for (List<JMenuItem> group : List.of(rendering, stack, viewport, reset)) {
      List<JMenuItem> shown = group.stream().filter(Objects::nonNull).toList();
      if (!shown.isEmpty()) {
        groups.add(shown);
      }
    }
    return groups;
  }

  @Override
  public List<Action> getExportActions() {
    List<Action> actions = new ArrayList<>(super.getExportActions());
    if (playback != null) {
      actions.add(
          new org.weasis.core.ui.util.DefaultAction(
              Messages.getString("FrameCapture.action"),
              ResourceUtil.getIcon(ActionIcon.CAPTURE),
              _ -> captureFrame()));
      actions.addAll(playback.exportActions());
    }
    eventManager
        .getAction(ActionW.SCROLL_SERIES)
        .filter(cine -> cine.getSliderMax() > cine.getSliderMin())
        .ifPresent(
            cine ->
                actions.add(
                    animationAction(CaptureAction.ANIMATION, new CineSourceBuilder(this, cine))));
    actions.add(
        animationAction(
            CaptureAction.RECORD,
            new RecorderSourceBuilder(eventManager.getSelectedView2dContainer() != null)));
    return actions;
  }

  private Action animationAction(CaptureAction kind, FrameSourceBuilder builder) {
    return kind.action(
        builder.title(),
        _ ->
            AnimationExportDialog.showDialog(
                builder,
                this,
                eventManager.getSelectedView2dContainer(),
                DicomScSinkFactory.defaultSinks(getSeries(), builder.title())));
  }
}
