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
import java.awt.Component;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.geom.AffineTransform;
import java.awt.geom.NoninvertibleTransformException;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.text.DateFormat;
import java.util.*;
import java.util.List;
import java.util.Optional;
import javax.swing.ButtonGroup;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Sequence;
import org.dcm4che3.data.Tag;
import org.dcm4che3.img.data.CIELab;
import org.dcm4che3.img.data.PrDicomObject;
import org.dcm4che3.img.data.PrDicomObject.BlendingLayer;
import org.dcm4che3.img.data.PrDicomObject.PresentationStateType;
import org.dcm4che3.img.lut.PresetWindowLevel;
import org.dcm4che3.img.lut.VoiLutModule;
import org.dcm4che3.img.util.DicomObjectUtil;
import org.dcm4che3.img.util.DicomUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.gui.util.ActionState;
import org.weasis.core.api.gui.util.ActionW;
import org.weasis.core.api.gui.util.Filter;
import org.weasis.core.api.gui.util.RadioMenuItem;
import org.weasis.core.api.image.CropOp;
import org.weasis.core.api.image.ImageOpNode;
import org.weasis.core.api.image.OpManager;
import org.weasis.core.api.image.SimpleOpManager;
import org.weasis.core.api.image.WindowOp;
import org.weasis.core.api.image.ZoomOp;
import org.weasis.core.api.image.lut.ColorMapRegistry;
import org.weasis.core.api.image.util.Unit;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.MediaSeriesGroupNode;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.setting.Settings;
import org.weasis.core.api.util.ResourceUtil;
import org.weasis.core.api.util.ResourceUtil.OtherIcon;
import org.weasis.core.ui.editor.image.Calibration;
import org.weasis.core.ui.editor.image.ViewButton;
import org.weasis.core.ui.editor.image.ViewCanvas;
import org.weasis.core.ui.editor.image.dockable.MeasureTool;
import org.weasis.core.ui.model.AbstractGraphicModel;
import org.weasis.core.ui.model.GraphicModel;
import org.weasis.core.ui.model.graphic.Graphic;
import org.weasis.core.ui.model.graphic.imp.AnnotationGraphic;
import org.weasis.core.ui.model.layer.GraphicLayer;
import org.weasis.core.ui.model.layer.LayerType;
import org.weasis.core.ui.model.layer.imp.DefaultLayer;
import org.weasis.core.ui.model.utils.bean.GraphicClipboard;
import org.weasis.core.ui.model.utils.exceptions.InvalidShapeException;
import org.weasis.core.ui.util.TitleMenuItem;
import org.weasis.core.util.EscapeChars;
import org.weasis.core.util.LangUtil;
import org.weasis.core.util.MathUtil;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.PRSpecialElement;
import org.weasis.dicom.codec.PresentationStateReader;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.utils.DicomColorPalette;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.items.ItemActions;
import org.weasis.dicom.explorer.pr.DicomPrSerializer;
import org.weasis.dicom.explorer.pr.PrGraphicUtil;
import org.weasis.dicom.viewer2d.fusion.FusionController;
import org.weasis.dicom.viewer2d.fusion.FusionOp;
import org.weasis.dicom.viewer2d.fusion.FusionState;
import org.weasis.dicom.viewer2d.fusion.FusionWindow;
import org.weasis.opencv.data.PlanarImage;
import org.weasis.opencv.op.ImageConversion;
import org.weasis.opencv.op.lut.ByteLut;
import org.weasis.opencv.op.lut.ColorLut;
import org.weasis.opencv.op.lut.DefaultWlPresentation;
import org.weasis.opencv.op.lut.colormap.ColorMap;
import org.weasis.opencv.op.lut.colormap.ColorMapType;
import org.weasis.opencv.op.lut.colormap.ColorStop;

/**
 * Manager for DICOM Presentation State (PR) operations.
 *
 * <p>This class handles the application of DICOM Presentation States to image views, including
 * spatial transformations, graphics overlay, and UI components.
 */
public class PRManager {
  private static final Logger LOGGER = LoggerFactory.getLogger(PRManager.class);

  // Configuration constants
  public static final String PR_APPLY = "weasis.apply.latest.pr";
  public static final String PR_PRESETS = "pr.presets";
  public static final String TAG_CHANGE_PIX_CONFIG = "change.pixel";
  public static final String TAG_PR_ZOOM = "original.zoom";
  public static final String TAG_DICOM_LAYERS = "pr.layers";

  /** The state the display of the view comes from, null when the view shows the image as it is. */
  public static final String TAG_PR_APPLIED = "pr.applied";

  // Internal constants
  private static final String TRUE_SIZE_MODE = "TRUE SIZE"; // NON-NLS
  private static final String SCALE_TO_FIT_MODE = "SCALE TO FIT"; // NON-NLS
  private static final String MAGNIFY_MODE = "MAGNIFY"; // NON-NLS
  private static final String DICOM_SUFFIX = " [DICOM]"; // NON-NLS
  private static final int DEFAULT_DICOM_FRAME = 1;
  private static final int XML_LAYER_BASE_LEVEL = 270;
  private static final int GRAPHIC_LAYER_BASE_LEVEL = 310;

  private PRManager() {}

  /**
   * Applies a presentation state to the given view.
   *
   * @param view The view canvas to apply the presentation state to
   * @param reader The presentation state reader
   * @param img The DICOM image element
   */
  public static void applyPresentationState(
      ViewCanvas<DicomImageElement> view, PresentationStateReader reader, DicomImageElement img) {
    if (!isValidInput(view, reader, img)) {
      return;
    }

    try {
      PresentationContext context = new PresentationContext(view, reader, img);
      applyWindowLevelSettings(context);
      applySpatialTransformations(context);
      applyGraphics(context);
      applyBlending(context);
    } catch (Exception e) {
      LOGGER.error("Error applying presentation state: {}", e.getMessage(), e);
    }
  }

  /** Applies only the pixel spacing and the pixel aspect ratio of a presentation state. */
  public static void applyPixelSpacing(
      ViewCanvas<DicomImageElement> view, PresentationStateReader reader, DicomImageElement img) {
    if (isValidInput(view, reader, img)) {
      reader.readDisplayArea(img);
      new PixelSpacingProcessor(new PresentationContext(view, reader, img), true).process();
    }
  }

  /** Whether a state gives a pixel spacing, or through it a pixel aspect, for an image. */
  public static boolean hasPixelSpacing(PRSpecialElement pr, DicomImageElement img) {
    if (pr == null || img == null || !PresentationStateReader.isImageApplicable(pr, img)) {
      return false;
    }
    PresentationStateReader reader = new PresentationStateReader(pr);
    reader.readDisplayArea(img);
    double[] spacing = TagD.getTagValue(reader, Tag.PresentationPixelSpacing, double[].class);
    // pixels that are not square only give their aspect, which is a calibration of the state too
    return spacing != null && spacing.length == 2 && spacing[0] > 0.0 && spacing[1] > 0.0;
  }

  /**
   * Deletes DICOM layers from the graphic manager.
   *
   * @param layers The layers to delete
   * @param graphicManager The graphic manager
   */
  public static void deleteDicomLayers(List<GraphicLayer> layers, GraphicModel graphicManager) {
    if (layers != null) {
      layers.forEach(graphicManager::deleteByLayer);
    }
  }

  /**
   * Builds a presentation state selection button for the view.
   *
   * @param view The 2D view
   * @param series The media series
   * @param img The DICOM image element
   * @return The view button or null if no PR elements available
   */
  public static ViewButton buildPrSelection(
      final View2d view, MediaSeries<DicomImageElement> series, DicomImageElement img) {
    if (!isValidInput(view, series, img)) {
      return null;
    }

    // Every state of the series is listed: one that does not apply to this image leads to the
    // first image it applies to
    List<PRSpecialElement> seriesStates = statesOf(series, img);
    if (seriesStates.isEmpty()) {
      return null;
    }
    List<PRSpecialElement> prList = PRSpecialElement.getPRSpecialElements(seriesStates, img);
    return new PrSelectionHandler(view, series, prList, seriesStates).createButton();
  }

  private static List<PRSpecialElement> statesOf(
      MediaSeries<DicomImageElement> series, DicomImageElement img) {
    String seriesUID = TagD.getTagValue(series, Tag.SeriesInstanceUID, String.class);
    if (!Objects.equals(seriesUID, TagD.getTagValue(img, Tag.SeriesInstanceUID, String.class))) {
      return Collections.emptyList();
    }
    return DicomModel.getPrSpecialElements(series);
  }

  /**
   * Whether the most recent state of an image is applied when the image is shown: the preference of
   * the viewer, or the modality of the series when it is one of {@link
   * ViewerSettings#PR_APPLY_MODALITIES}.
   */
  static boolean appliesLatest(View2d view, MediaSeries<DicomImageElement> series) {
    return view.getEventManager().getOptions().getBooleanProperty(PR_APPLY, false)
        || appliesByModality(
            Settings.get(ViewerSettings.PR_APPLY_MODALITIES),
            TagD.getTagValue(series, Tag.Modality, String.class));
  }

  /** Whether a modality is in a list of modalities separated by commas or spaces. */
  static boolean appliesByModality(String modalities, String modality) {
    if (!StringUtil.hasText(modalities) || !StringUtil.hasText(modality)) {
      return false;
    }
    for (String item : modalities.split("[,;\\\\\\s]+")) {
      if (item.equalsIgnoreCase(modality.trim())) {
        return true;
      }
    }
    return false;
  }

  /**
   * Extracts PrDicomObject from a presentation state element.
   *
   * @param prElement The PR element
   * @return The PrDicomObject or null
   */
  public static PrDicomObject getPrDicomObject(Object prElement) {
    return prElement instanceof PRSpecialElement pr ? pr.getPrDicomObject() : null;
  }

  /**
   * The presentation state to compute the window, the level and the presets of an image with: null
   * when the state says nothing about the gray levels, the values are then the ones of the image.
   *
   * @see PresentationStateReader#definesWindowLevel(PrDicomObject, DicomImageElement)
   */
  public static PrDicomObject getWindowState(ViewCanvas<?> view, DicomImageElement img) {
    return getWindowState(view, view.getActionValue(ActionW.PR_STATE.cmd()), img);
  }

  /**
   * The state to compute the window of an image with, for a state that may not be the selected one
   * of the view; null as well when the view asks for the graphics of its state only.
   */
  public static PrDicomObject getWindowState(
      ViewCanvas<?> view, Object prElement, DicomImageElement img) {
    if (view != null && PresentationStateReader.isGraphicsOnly(view.getActionsInView())) {
      return null;
    }
    PrDicomObject pr = getPrDicomObject(prElement);
    return PresentationStateReader.definesWindowLevel(pr, img) ? pr : null;
  }

  /** Tag of an image series: the SOP Instance UIDs of the states already copied to its drawings. */
  static final TagW EDITED_STATES = new TagW("PresentationStatesEdited", TagW.TagType.OBJECT);

  /** The state whose graphics the view shows now and {@link #editCopy} would copy, or null. */
  static PRSpecialElement editableState(View2d view) {
    return view.getActionValue(TAG_PR_APPLIED) instanceof PRSpecialElement pr
            && view.getActionValue(TAG_DICOM_LAYERS) instanceof List<?> layers
            && !layers.isEmpty()
        ? pr
        : null;
  }

  @SuppressWarnings("unchecked")
  private static Set<String> editedStates(MediaSeries<DicomImageElement> series, boolean create) {
    Object value = series.getTagValue(EDITED_STATES);
    if (value == null && create) {
      value = new HashSet<String>();
      series.setTag(EDITED_STATES, value);
    }
    return value == null ? Set.of() : (Set<String>) value;
  }

  private static String sopUid(PRSpecialElement pr) {
    return TagD.getTagValue(pr, Tag.SOPInstanceUID, String.class);
  }

  /** Whether {@link #editCopy} has already copied the graphics of the state on this series. */
  static boolean isEdited(MediaSeries<DicomImageElement> series, PRSpecialElement pr) {
    return series != null && pr != null && editedStates(series, false).contains(sopUid(pr));
  }

  /** Whether a state has graphic or text annotations for an image, or for one of its frames. */
  static boolean isAnnotated(PRSpecialElement pr, DicomImageElement image) {
    PrDicomObject state = pr.getPrDicomObject();
    if (state == null) {
      return false;
    }
    int frame = image.getKey() instanceof Integer index ? index + 1 : DEFAULT_DICOM_FRAME;
    String sopUid = TagD.getTagValue(image, Tag.SOPInstanceUID, String.class);
    for (Attributes annotation : state.getGraphicAnnotationSequence()) {
      // an annotation without a reference is for every image of the state
      if (DicomObjectUtil.isImageFrameApplicableToReferencedImageSequence(
          DicomObjectUtil.getSequence(annotation, Tag.ReferencedImageSequence),
          Tag.ReferencedFrameNumber,
          sopUid,
          frame,
          false)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Makes the graphics of the state shown by the view editable: on each image of the series the
   * state applies to, they are copied to the drawings of the image, where they are moved, reshaped
   * and deleted as any other, and others are added. The state itself is never changed: it is no
   * longer applied to the view, and what the user saves or sends is a new state of the series,
   * under the same name.
   *
   * @return the number of graphics copied
   */
  static int editCopy(View2d view) {
    PRSpecialElement pr = editableState(view);
    MediaSeries<DicomImageElement> series = view.getSeries();
    if (pr == null || series == null || isEdited(series, pr)) {
      return 0;
    }
    DicomImageElement shown = view.getImage();
    int count = 0;
    for (DicomImageElement image : series.copyOfMedias(null, view.getCurrentSortComparator())) {
      if (!PresentationStateReader.isImageApplicable(pr, image) || !isAnnotated(pr, image)) {
        continue;
      }
      if (image != view.getImage()) {
        // The graphics of a state are built by the view that shows the image
        if (!image.isImageAvailable()) {
          image.getImage();
        }
        view.setImage(image);
      }
      if (view.getActionValue(TAG_PR_APPLIED) == pr
          && view.getActionValue(TAG_DICOM_LAYERS) instanceof List<?> layers) {
        List<Graphic> graphics =
            view.getGraphicManager().getAllGraphics().stream()
                .filter(g -> layers.contains(g.getLayer()))
                .toList();
        count += GraphicClipboard.editableCopies(view, graphics).size();
      }
    }
    if (shown != null && shown != view.getImage()) {
      view.setImage(shown);
    }
    // The state would draw its graphics over their copies
    view.setPresentationState(ActionState.NoneLabel.NONE_SERIES, false);
    editedStates(series, true).add(sopUid(pr));
    if (count > 0
        && series.getTagValue(DicomPrSerializer.STATE_NAME) == null
        && !PRSpecialElement.DEFAULT_CONTENT_LABEL.equals(pr.getStateName())) {
      series.setTag(DicomPrSerializer.STATE_NAME, pr.getStateName());
    }
    view.getJComponent().repaint();
    return count;
  }

  // ========== Private Helper Methods ==========

  private static boolean isValidInput(Object... objects) {
    return Arrays.stream(objects).allMatch(Objects::nonNull);
  }

  private static void applyWindowLevelSettings(PresentationContext context) {
    Map<String, Object> actionsInView = context.view().getActionsInView();
    context.reader().applySpatialTransformationModule(actionsInView);

    boolean pixelPadding = getPixelPaddingValue(context.view());
    // Without anything on the gray levels in the state, or with its graphics only, the presets
    // are the ones of the image
    boolean graphicsOnly = PresentationStateReader.isGraphicsOnly(actionsInView);
    PrDicomObject prObject = context.reader().getPrDicomObject();
    DefaultWlPresentation wlp =
        new DefaultWlPresentation(
            !graphicsOnly && PresentationStateReader.definesWindowLevel(prObject, context.img())
                ? prObject
                : null,
            pixelPadding);

    List<PresetWindowLevel> presetList = context.img().getPresetList(wlp, true);
    if (!presetList.isEmpty()) {
      PresetWindowLevel preset = presetList.getFirst();

      actionsInView.put(ActionW.WINDOW.cmd(), preset.getWindow());
      actionsInView.put(ActionW.LEVEL.cmd(), preset.getLevel());
      actionsInView.put(PR_PRESETS, presetList);
      actionsInView.put(ActionW.PRESET.cmd(), preset);
      actionsInView.put(ActionW.LUT_SHAPE.cmd(), preset.getLutShape());
      actionsInView.put(ActionW.DEFAULT_PRESET.cmd(), true);
    }
    if (!graphicsOnly) {
      applyPseudoColorPalette(context, actionsInView);
    }
  }

  /**
   * A Blending Softcopy presentation state superimposes a second series on the displayed one: it
   * becomes the fusion overlay, windowed by its own layer, colored by the state's palette and
   * blended with the relative opacity. Applied only when the view shows the underlying set.
   */
  private static void applyBlending(PresentationContext context) {
    PrDicomObject pr = context.reader().getPrDicomObject();
    if (pr == null
        || pr.getPresentationStateType() != PresentationStateType.BLENDING_SOFTCOPY
        || pr.getSuperimposedLayer().isEmpty()
        || PresentationStateReader.isGraphicsOnly(context.view().getActionsInView())) {
      return;
    }
    ViewCanvas<DicomImageElement> view = context.view();
    MediaSeries<DicomImageElement> series = view.getSeries();
    String seriesUid = TagD.getTagValue(series, Tag.SeriesInstanceUID, String.class);
    if (pr.getUnderlyingLayer().map(layer -> !layer.references(seriesUid)).orElse(true)) {
      LOGGER.info(
          "Blending state {} is applied from its superimposed set: no blending",
          pr.getPrContentLabel());
      return;
    }
    if (!(series.getTagValue(TagW.ExplorerModel) instanceof DicomModel model)) {
      return;
    }
    BlendingLayer superimposed = pr.getSuperimposedLayer().get();
    MediaSeries<DicomImageElement> overlay = findSeries(model, superimposed.seriesInstanceUids());
    if (overlay == null) {
      LOGGER.warn(
          "Blending state {}: the superimposed series is not loaded", pr.getPrContentLabel());
      return;
    }
    FusionWindow window = blendingWindow(superimposed, overlay);
    double opacity = pr.getRelativeOpacity().orElse(FusionOp.DEFAULT_OVERLAY_OPACITY);
    FusionController.applyState(
        List.of(view),
        new FusionState(
            overlay, blendingPalette(pr), window, FusionOp.DEFAULT_BASE_OPACITY, opacity, null));
  }

  @SuppressWarnings("unchecked")
  private static MediaSeries<DicomImageElement> findSeries(DicomModel model, List<String> uids) {
    for (String uid : uids) {
      if (model.getSeriesNode(uid) instanceof MediaSeries<?> found) {
        return (MediaSeries<DicomImageElement>) found;
      }
    }
    return null;
  }

  // The superimposed layer's window, else the overlay's own default window.
  private static FusionWindow blendingWindow(
      BlendingLayer layer, MediaSeries<DicomImageElement> overlay) {
    VoiLutModule voi = layer.voiLut();
    if (voi != null && !voi.getWindowCenter().isEmpty() && !voi.getWindowWidth().isEmpty()) {
      double center = voi.getWindowCenter().getFirst();
      double width = voi.getWindowWidth().getFirst();
      DicomImageElement ref = overlay.getMedia(MediaSeries.MEDIA_POSITION.MIDDLE, null, null);
      return new FusionWindow(
          center - width / 2.0,
          center + width / 2.0,
          1.0,
          ref == null ? null : ref.getPixelValueUnit());
    }
    return FusionController.provisionalWindow(overlay);
  }

  /**
   * The palette of a blending state as a uniformly opaque map (DICOM blends with one relative
   * opacity, not per value): its own data, else the palette its UID refers to, else gray.
   */
  private static ByteLut blendingPalette(PrDicomObject pr) {
    ColorMapRegistry registry = ColorMapRegistry.getInstance();
    String uid =
        pr.getPaletteColorLutUid().orElse(pr.getDicomObject().getString(Tag.SOPInstanceUID));
    Optional<ColorMap> known = registry.findByDicomUid(uid);
    if (known.isEmpty() && pr.getPaletteColorLut().isPresent()) {
      String label = pr.getPrContentLabel();
      ColorMap palette =
          DicomColorPalette.fromLookupTable(
                  StringUtil.hasText(label) ? label : Messages.getString("PRManager.pseudo.color"),
                  pr.getPaletteColorLut().get())
              .toBuilder()
              .metadata(ColorMap.META_DICOM_UID, uid)
              .build();
      registry.addImported(palette);
      known = Optional.of(palette);
    }
    return known.map(PRManager::opaque).map(registry::byteLut).orElse(ColorLut.GRAY.getByteLut());
  }

  // Same colors, fully opaque everywhere: the blend's relative opacity is applied by the fusion.
  private static ColorMap opaque(ColorMap map) {
    List<ColorStop> colors =
        map.stops().stream().filter(ColorStop::hasColor).map(s -> s.withAlpha(null)).toList();
    return map.toBuilder()
        .type(ColorMapType.TRANSFER)
        .stops(colors)
        .alphaStop(map.domain().min(), 1f)
        .alphaStop(map.domain().max(), 1f)
        .build();
  }

  // A Pseudo-Color presentation state colors the P-Values through its palette.
  private static void applyPseudoColorPalette(
      PresentationContext context, Map<String, Object> actionsInView) {
    PrDicomObject pr = context.reader().getPrDicomObject();
    if (pr == null || pr.getPaletteColorLut().isEmpty()) {
      return;
    }
    String label = pr.getPrContentLabel();
    String uid = pr.getDicomObject().getString(Tag.SOPInstanceUID);
    ColorMap palette =
        DicomColorPalette.fromLookupTable(
                StringUtil.hasText(label) ? label : Messages.getString("PRManager.pseudo.color"),
                pr.getPaletteColorLut().get())
            .toBuilder()
            .metadata(ColorMap.META_DICOM_UID, uid)
            .metadata(ColorMap.META_DICOM_LABEL, label)
            .build();
    ColorMapRegistry registry = ColorMapRegistry.getInstance();
    registry.addImported(palette);
    ColorMap registered = registry.findByDicomUid(uid).orElse(palette);
    actionsInView.put(ActionW.LUT.cmd(), registry.byteLut(registered));
  }

  private static boolean getPixelPaddingValue(ViewCanvas<DicomImageElement> view) {
    Optional<ImageOpNode> node = view.getDisplayOpManager().getNode(WindowOp.OP_NAME);
    return node.map(
            imageOpNode ->
                LangUtil.nullToTrue(
                    (Boolean) imageOpNode.getParam(ActionW.IMAGE_PIX_PADDING.cmd())))
        .orElse(true);
  }

  private static void applySpatialTransformations(PresentationContext context) {
    context.reader().readDisplayArea(context.img());

    new PixelSpacingProcessor(context).process();
    new DisplayAreaProcessor(context).process();
    new ZoomProcessor(context).process();
  }

  private static void applyGraphics(PresentationContext context) {
    GraphicModel graphicModel =
        PrGraphicUtil.getPresentationModel(context.reader().getDicomObject(), context.img());

    List<GraphicLayer> layers =
        (graphicModel != null)
            ? readXmlModel(context.view(), graphicModel)
            : readGraphicAnnotation(context);

    if (layers != null) {
      context.view().setActionsInView(TAG_DICOM_LAYERS, layers);
      context.view().getGraphicManager().updateLabels(Boolean.TRUE, context.view());
    }
  }

  private static List<GraphicLayer> readXmlModel(
      ViewCanvas<DicomImageElement> view, GraphicModel graphicModel) {
    List<GraphicLayer> layers = new ArrayList<>();

    int layerIndex = 0;
    for (GraphicLayer layer : graphicModel.getLayers()) {
      GraphicLayer processedLayer = processXmlLayer(layer, layerIndex++);
      layers.add(processedLayer);
    }
    // Add graphics to the view
    for (Graphic graphic : graphicModel.getModels()) {
      AbstractGraphicModel.addGraphicToModel(view, graphic.getLayer(), graphic);
    }

    return layers;
  }

  private static GraphicLayer processXmlLayer(GraphicLayer layer, int index) {
    String layerName =
        Optional.ofNullable(layer.getName()).orElseGet(() -> layer.getType().getDefaultName());

    layer.setName(layerName + DICOM_SUFFIX);
    layer.setLocked(true);
    layer.setSerializable(false);
    layer.setLevel(XML_LAYER_BASE_LEVEL + index);

    return layer;
  }

  private static List<GraphicLayer> readGraphicAnnotation(PresentationContext context) {
    Attributes attributes = context.reader().getDicomObject();
    if (attributes == null) {
      return null;
    }

    GraphicAnnotationReader reader = new GraphicAnnotationReader(context, attributes);
    return reader.readAnnotations();
  }

  // ========== Helper Classes ==========

  /** Context object holding all necessary data for presentation state processing. */
  private record PresentationContext(
      ViewCanvas<DicomImageElement> view, PresentationStateReader reader, DicomImageElement img) {}

  /** Processes pixel spacing settings from presentation state. */
  private static class PixelSpacingProcessor {
    private final PresentationContext context;
    private final Map<String, Object> actionsInView;
    private final boolean force;

    public PixelSpacingProcessor(PresentationContext context) {
      this(context, false);
    }

    /**
     * @param force applies the spacing of the state whatever the user chose before: the user asks
     *     for it
     */
    public PixelSpacingProcessor(PresentationContext context, boolean force) {
      this.context = context;
      this.actionsInView = context.view().getActionsInView();
      this.force = force;
    }

    public void process() {
      if (!force && !Calibration.acceptsStateCalibration(context.img())) {
        // The user calibrated the image or chose another calibration for it
        return;
      }
      // Presentation Pixel Spacing is applied independently of the Presentation Size Mode.
      // If the pixels are not squared, their aspect is only normalized, but the spatial unit
      // remains in pixels.
      // In case the aspect ratio is only defined, the pixel size is normalized as well.
      processPixelSpacing();
      processAspectRatio();
    }

    /**
     * Applies the Presentation Pixel Spacing. See <a
     * href="https://dicom.nema.org/medical/dicom/current/output/html/part03.html#sect_10.7.1.3">10.7.1.3
     * Pixel Spacing Value Order and Valid Values</a>
     */
    private void processPixelSpacing() {
      double[] prPixSize =
          TagD.getTagValue(context.reader(), Tag.PresentationPixelSpacing, double[].class);
      if (prPixSize != null && prPixSize.length == 2 && prPixSize[0] > 0.0 && prPixSize[1] > 0.0) {
        // If pixels are squared, apply pixel size and set the unit as millimeters
        if (MathUtil.isEqual(prPixSize[0], prPixSize[1])) {
          changePixelSize(context.img(), actionsInView, prPixSize);
          context.img().setPixelSpacingUnit(Unit.MILLIMETER);
          // The view first: the action below only reaches the selected view, and not at all when
          // it already holds this unit, as it does for a state applied while the series opens
          actionsInView.put(ActionW.SPATIAL_UNIT.cmd(), Unit.MILLIMETER);
          EventManager.getInstance()
              .getAction(ActionW.SPATIAL_UNIT)
              .ifPresent(c -> c.setSelectedItem(Unit.MILLIMETER));
        } else {
          // If pixels are not squared, the ratio is handled below
          applyAspectRatio(context.img(), actionsInView, prPixSize);
        }
        context.img().setPixelSizeCalibrationDescription(Calibration.FROM_STATE);
      }
    }

    /**
     * Applies the Presentation Pixel Aspect Ratio. See <a
     * href="https://dicom.nema.org/medical/dicom/current/output/html/part03.html#sect_C.7.6.3.1.7">C.7.6.3.1.7
     * Pixel Aspect Ratio</a>
     */
    private void processAspectRatio() {
      double[] prPixSize =
          TagD.getTagValue(context.reader(), Tag.PresentationPixelSpacing, double[].class);
      if (prPixSize == null) {
        int[] aspects =
            TagD.getTagValue(context.reader(), Tag.PresentationPixelAspectRatio, int[].class);
        if (aspects != null && aspects.length == 2) {
          applyAspectRatio(context.img(), actionsInView, new double[] {aspects[0], aspects[1]});
        }
      }
    }

    private static void applyAspectRatio(
        DicomImageElement img, Map<String, Object> actionsInView, double[] aspects) {
      if (MathUtil.isDifferent(aspects[0], aspects[1])) {
        double[] pixelSize =
            aspects[1] < aspects[0]
                ? new double[] {aspects[0] / aspects[1], 1.0}
                : new double[] {1.0, aspects[1] / aspects[0]};

        changePixelSize(img, actionsInView, pixelSize);
        img.setPixelSpacingUnit(Unit.PIXEL);
      }
    }
  }

  /** Processes display area settings from presentation state. */
  private static class DisplayAreaProcessor {
    private final PresentationContext context;
    private final Map<String, Object> actionsInView;

    public DisplayAreaProcessor(PresentationContext context) {
      this.context = context;
      this.actionsInView = context.view().getActionsInView();
    }

    public void process() {
      Rectangle2D displayedArea = getSpecifiedDisplayedArea(context);
      if (displayedArea != null) {
        AffineTransform pixelToImage = PrGraphicUtil.pixelToImage(context.img());
        if (pixelToImage != null) {
          displayedArea = pixelToImage.createTransformedShape(displayedArea).getBounds2D();
        }
        Rectangle cropArea = new Rectangle();
        cropArea.setFrameFromDiagonal(
            getDisplayLength(displayedArea.getMinX()),
            getDisplayLength(displayedArea.getMinY()),
            getDisplayLength(displayedArea.getMaxX()),
            getDisplayLength(displayedArea.getMaxY()));
        applyCropArea(cropArea);
      }
    }

    private static int getDisplayLength(double length) {
      return (int) Math.ceil(length - 0.5);
    }

    private void applyCropArea(Rectangle area) {
      PlanarImage source = context.view().getSourceImage();
      if (source == null) {
        return;
      }
      Rectangle imgBounds = ImageConversion.getBounds(source);
      area = area.intersection(imgBounds);
      if (area.width > 1 && area.height > 1 && !area.equals(imgBounds)) {
        SimpleOpManager opManager =
            Optional.ofNullable((SimpleOpManager) actionsInView.get(ActionW.PREPROCESSING.cmd()))
                .orElseGet(SimpleOpManager::new);
        CropOp crop = new CropOp();
        crop.setParam(CropOp.P_AREA, area);
        opManager.addImageOperationAction(crop);
        actionsInView.put(ActionW.PREPROCESSING.cmd(), opManager);
      }
      actionsInView.put(ActionW.CROP.cmd(), area);
    }
  }

  /** Processes zoom settings from the Presentation State. */
  private static class ZoomProcessor {
    private final PresentationContext context;
    private final Map<String, Object> actionsInView;

    public ZoomProcessor(PresentationContext context) {
      this.context = context;
      this.actionsInView = context.view().getActionsInView();
    }

    public void process() {
      String presentationMode =
          TagD.getTagValue(context.reader(), Tag.PresentationSizeMode, String.class);

      switch (presentationMode != null ? presentationMode.toUpperCase() : "") {
        case SCALE_TO_FIT_MODE -> actionsInView.put(TAG_PR_ZOOM, -200.0);
        case MAGNIFY_MODE -> {
          Float magnification =
              TagD.getTagValue(
                  context.reader(), Tag.PresentationPixelMagnificationRatio, Float.class);
          actionsInView.put(TAG_PR_ZOOM, magnification != null ? magnification : 1.0);
        }
        // Required to calibrate the screen in Weasis preferences
        case TRUE_SIZE_MODE -> actionsInView.put(TAG_PR_ZOOM, -100.0);
      }
    }
  }

  /** Reads graphic annotations from DICOM presentation state. */
  private static class GraphicAnnotationReader {
    private final PresentationContext context;
    private final Attributes attributes;
    private final Map<String, Object> actionsInView;
    private final String imgSop;
    private final int dicomFrame;

    public GraphicAnnotationReader(PresentationContext context, Attributes attributes) {
      this.context = context;
      this.attributes = attributes;
      this.actionsInView = context.view().getActionsInView();
      this.imgSop = TagD.getTagValue(context.img(), Tag.SOPInstanceUID, String.class);
      this.dicomFrame =
          context.img().getKey() instanceof Integer intVal ? intVal + 1 : DEFAULT_DICOM_FRAME;
    }

    public List<GraphicLayer> readAnnotations() {
      Sequence graphicSequence = attributes.getSequence(Tag.GraphicAnnotationSequence);
      Sequence layerSequence = attributes.getSequence(Tag.GraphicLayerSequence);

      if (graphicSequence == null || layerSequence == null) {
        return null;
      }

      Map<String, Attributes> layerMap = createLayerMap(layerSequence);
      TransformationContext transformContext = createTransformationContext();

      List<GraphicLayer> layers = new ArrayList<>();

      for (Attributes annotation : graphicSequence) {
        processGraphicAnnotation(annotation, layerMap, transformContext, layers);
      }
      return layers;
    }

    private Map<String, Attributes> createLayerMap(Sequence layerSequence) {
      Map<String, Attributes> layerMap = HashMap.newHashMap(layerSequence.size());
      for (Attributes layer : layerSequence) {
        layerMap.put(layer.getString(Tag.GraphicLayer), layer);
      }
      return layerMap;
    }

    private TransformationContext createTransformationContext() {
      int rotation =
          (Integer) actionsInView.getOrDefault(PresentationStateReader.TAG_PR_ROTATION, 0);
      boolean flip =
          (Boolean) actionsInView.getOrDefault(PresentationStateReader.TAG_PR_FLIP, false);
      // DISPLAY units refer to the Specified Displayed Area, not to the part inside the image
      Rectangle2D area = getSpecifiedDisplayedArea(context);
      if (area == null) {
        Integer columns = TagD.getTagValue(context.img(), Tag.Columns, Integer.class);
        Integer rows = TagD.getTagValue(context.img(), Tag.Rows, Integer.class);
        area =
            columns == null || rows == null
                ? context.view().getViewModel().getModelArea()
                : new Rectangle2D.Double(0, 0, columns, rows);
      }
      return new TransformationContext(
          area.getWidth(),
          area.getHeight(),
          PrGraphicUtil.displayToPixel(area, rotation, flip),
          PrGraphicUtil.pixelToImage(context.img()),
          PrGraphicUtil.getTileOrigin(context.img()),
          rotation,
          flip);
    }

    private void processGraphicAnnotation(
        Attributes annotation,
        Map<String, Attributes> layerMap,
        TransformationContext transformContext,
        List<GraphicLayer> layers) {

      String layerName = annotation.getString(Tag.GraphicLayer);
      Attributes layerAttributes = layerMap.get(layerName);

      if (!isAnnotationApplicable(annotation, layerAttributes)) {
        return;
      }

      GraphicLayer layer = createGraphicLayer(layerName, layerAttributes);
      layers.add(layer);

      Color layerColor = extractLayerColor(layerAttributes);

      processGraphicObjects(annotation, layer, layerColor, transformContext);
      processTextObjects(annotation, layer, layerColor, transformContext);
    }

    private boolean isAnnotationApplicable(Attributes annotation, Attributes layerAttributes) {
      return layerAttributes != null
          && DicomObjectUtil.isImageFrameApplicableToReferencedImageSequence(
              DicomObjectUtil.getSequence(annotation, Tag.ReferencedImageSequence),
              Tag.ReferencedFrameNumber,
              imgSop,
              dicomFrame,
              false);
    }

    private GraphicLayer createGraphicLayer(String layerName, Attributes layerAttributes) {
      GraphicLayer layer = new DefaultLayer(LayerType.DICOM_PR);
      layer.setName(layerName + DICOM_SUFFIX);
      layer.setSerializable(false);
      layer.setLocked(true);
      layer.setSelectable(false);
      layer.setLevel(GRAPHIC_LAYER_BASE_LEVEL + layerAttributes.getInt(Tag.GraphicLayerOrder, 0));
      return layer;
    }

    private Color extractLayerColor(Attributes layerAttributes) {
      Integer grayValue =
          DicomUtils.getIntegerFromDicomElement(
              layerAttributes, Tag.GraphicLayerRecommendedDisplayGrayscaleValue, null);

      int[] colorRgb =
          CIELab.dicomLab2rgb(
              DicomUtils.getIntArrayFromDicomElement(
                  layerAttributes, Tag.GraphicLayerRecommendedDisplayCIELabValue, null));
      if (colorRgb.length == 0) {
        colorRgb =
            DicomUtils.getIntArrayFromDicomElement(
                layerAttributes, Tag.GraphicLayerRecommendedDisplayRGBValue, null);

        if (colorRgb == null && grayValue == null) {
          Color defaultColor =
              Optional.ofNullable(MeasureTool.viewSetting.getLineColor()).orElse(Color.YELLOW);
          colorRgb =
              new int[] {defaultColor.getRed(), defaultColor.getGreen(), defaultColor.getBlue()};
        }
      }
      return DicomObjectUtil.getRGBColor(grayValue != null ? grayValue : 255, colorRgb);
    }

    private void processGraphicObjects(
        Attributes annotation,
        GraphicLayer layer,
        Color layerColor,
        TransformationContext transformContext) {

      Sequence graphicSequence = annotation.getSequence(Tag.GraphicObjectSequence);
      if (graphicSequence == null) {
        return;
      }

      for (Attributes graphicObject : graphicSequence) {
        try {
          Attributes item = graphicObject;
          if (transformContext.tileOrigin() != null
              && PrGraphicUtil.MATRIX_UNITS.equalsIgnoreCase(
                  graphicObject.getString(Tag.GraphicAnnotationUnits))) {
            item =
                PrGraphicUtil.matrixToFrame(
                    graphicObject, transformContext.tileOrigin(), Tag.GraphicAnnotationUnits);
          }
          Graphic graphic =
              PrGraphicUtil.buildGraphic(
                  item,
                  layerColor,
                  false,
                  transformContext.width(),
                  transformContext.height(),
                  true,
                  transformContext.displayToPixel(),
                  transformContext.pixelToImage(),
                  false);
          if (graphic != null) {
            AbstractGraphicModel.addGraphicToModel(context.view(), layer, graphic);
          }
        } catch (InvalidShapeException e) {
          LOGGER.error("Cannot create graphic: {}", e.getMessage(), e);
        }
      }
    }

    private void processTextObjects(
        Attributes annotation,
        GraphicLayer layer,
        Color layerColor,
        TransformationContext transformContext) {

      Sequence textSequence = annotation.getSequence(Tag.TextObjectSequence);
      if (textSequence == null) {
        return;
      }

      for (Attributes textObject : textSequence) {
        TextObjectProcessor processor =
            new TextObjectProcessor(textObject, layer, layerColor, transformContext);
        processor.process();
      }
    }

    /** Processes individual text objects from presentation state. */
    private class TextObjectProcessor {
      private final Attributes textObject;
      private final GraphicLayer layer;
      private final Color layerColor;
      private final TransformationContext context;

      public TextObjectProcessor(
          Attributes textObject,
          GraphicLayer layer,
          Color layerColor,
          TransformationContext transformContext) {
        this.textObject = textObject;
        this.layer = layer;
        this.layerColor = layerColor;
        this.context = transformContext;
      }

      public void process() {
        Point2D anchor =
            context.toModel(
                textObject.getFloats(Tag.AnchorPoint),
                textObject.getString(Tag.AnchorPointAnnotationUnits));
        Rectangle2D box = extractBoundingBox();
        if (anchor == null && box == null) {
          return;
        }

        Point2D boxPoint;
        double[] alignment;
        int quarterTurns = 0;
        if (box != null) {
          alignment = getTextAlignment();
          quarterTurns = getTextQuarterTurns();
          boxPoint = context.alignedPoint(box, alignment[0], alignment[1], quarterTurns);
        } else {
          // No box: the text stands next to the anchor point
          alignment = new double[] {0.5, 0.5};
          boxPoint = anchor;
        }
        boolean anchorVisible =
            anchor != null
                && PresentationStateReader.getBooleanValue(textObject, Tag.AnchorPointVisibility);
        if (anchorVisible && anchor.equals(boxPoint)) {
          boxPoint = new Point2D.Double(anchor.getX() + 20, anchor.getY() + 50);
        }
        createAnnotationGraphic(
            anchorVisible ? anchor : null,
            boxPoint,
            alignment,
            quarterTurns,
            extractTextColor(),
            extractThickness(),
            extractTextLines());
      }

      private Color extractTextColor() {
        Attributes style = textObject.getNestedDataset(Tag.LineStyleSequence);
        if (style != null) {
          int[] rgb = CIELab.dicomLab2rgb(style.getInts(Tag.PatternOnColorCIELabValue));
          return DicomObjectUtil.getRGBColor(0xFFFF, rgb);
        }
        return layerColor;
      }

      private Float extractThickness() {
        Attributes style = textObject.getNestedDataset(Tag.LineStyleSequence);
        return DicomUtils.getFloatFromDicomElement(style, Tag.LineThickness, 1.0f);
      }

      private String[] extractTextLines() {
        return EscapeChars.convertToLines(textObject.getString(Tag.UnformattedTextValue));
      }

      /**
       * Where the text stands in its bounding box, as fractions of the box from its top left corner
       * on screen. The Horizontal and Vertical Alignment of the Text Style override the Bounding
       * Box Text Horizontal Justification; the text runs from the top by default (PS3.3
       * C.10.5.1.1).
       */
      private double[] getTextAlignment() {
        Attributes style = textObject.getNestedDataset(Tag.TextStyleSequence);
        String horizontal = style == null ? null : style.getString(Tag.HorizontalAlignment);
        if (horizontal == null) {
          horizontal = textObject.getString(Tag.BoundingBoxTextHorizontalJustification);
        }
        String vertical = style == null ? null : style.getString(Tag.VerticalAlignment);
        return new double[] {getAlignment(horizontal, "RIGHT"), getAlignment(vertical, "BOTTOM")};
      }

      private static double getAlignment(String value, String end) {
        if ("CENTER".equalsIgnoreCase(value)) { // NON-NLS
          return 0.5;
        }
        return end.equalsIgnoreCase(value) ? 1.0 : 0.0;
      }

      /**
       * The clockwise quarter turns of the text, which runs from the top left to the bottom right
       * corner of its bounding box (PS3.3 C.10.5.1.1): 2 when the top left corner is given at the
       * bottom right. The corners are compared in their own units, so the rotation and the flip of
       * the image do not turn the text: the rotation of the characters is unspecified.
       */
      private int getTextQuarterTurns() {
        float[] tl = textObject.getFloats(Tag.BoundingBoxTopLeftHandCorner);
        float[] br = textObject.getFloats(Tag.BoundingBoxBottomRightHandCorner);
        if (tl == null || br == null || tl.length != 2 || br.length != 2) {
          return 0;
        }
        boolean down = br[1] >= tl[1];
        if (br[0] >= tl[0]) {
          return down ? 0 : 3;
        }
        return down ? 1 : 2;
      }

      private Rectangle2D extractBoundingBox() {
        String units = textObject.getString(Tag.BoundingBoxAnnotationUnits);
        Point2D p1 = context.toModel(textObject.getFloats(Tag.BoundingBoxTopLeftHandCorner), units);
        Point2D p2 =
            context.toModel(textObject.getFloats(Tag.BoundingBoxBottomRightHandCorner), units);
        if (p1 == null || p2 == null) {
          return null;
        }
        // Rotation and flip may swap the corners: the diagonal orders them
        Rectangle2D rect = new Rectangle2D.Double();
        rect.setFrameFromDiagonal(p1, p2);
        return rect;
      }

      private void createAnnotationGraphic(
          Point2D anchorPoint,
          Point2D boxPoint,
          double[] alignment,
          int quarterTurns,
          Color textColor,
          Float thickness,
          String[] textLines) {
        try {
          List<Point2D> points = new ArrayList<>(2);
          points.add(anchorPoint);
          points.add(boxPoint);

          AnnotationGraphic graphic = new AnnotationGraphic();
          graphic.setLabelAlignment(alignment[0], alignment[1]);
          if (quarterTurns != 0) {
            graphic.setLabelRotation(quarterTurns);
          }
          graphic.buildGraphic(points);
          graphic.setPaint(textColor);
          graphic.setLineThickness(thickness);
          graphic.setLabelVisible(Boolean.TRUE);
          graphic.setLabel(textLines, GraphicAnnotationReader.this.context.view());

          AbstractGraphicModel.addGraphicToModel(
              GraphicAnnotationReader.this.context.view(), layer, graphic);
        } catch (InvalidShapeException e) {
          LOGGER.error("Cannot create annotation: {}", e.getMessage(), e);
        }
      }
    }
  }

  /** Handles presentation state selection UI operations. */
  private record PrSelectionHandler(
      View2d view,
      MediaSeries<DicomImageElement> series,
      List<PRSpecialElement> prList,
      List<PRSpecialElement> seriesStates) {

    public ViewButton createButton() {
      setupInitialPrState();
      return new ViewButton(
          this::showPrSelectionMenu,
          ResourceUtil.getIcon(OtherIcon.IMAGE_PRESENTATION).derive(24, 24),
          ActionW.PR_STATE.getTitle());
    }

    private void setupInitialPrState() {
      Object requested = series.getTagValue(ItemActions.REQUESTED_PR);
      if (requested != null && series instanceof MediaSeriesGroupNode node) {
        // the explorer asked for this one when it opened the series: once, then the usual choice
        node.removeTag(ItemActions.REQUESTED_PR);
        if (requested instanceof PRSpecialElement pr && prList.contains(pr)) {
          view.setPresentationState(pr, true);
          return;
        }
      }
      Object currentPr = view.getActionValue(ActionW.PR_STATE.cmd());
      boolean applyLatest = appliesLatest(view, series);

      if (!applyLatest && !(currentPr instanceof PRSpecialElement)) {
        // Nothing is applied by default, but a state the user selected stays selected
        currentPr = ActionState.NoneLabel.NONE_SERIES;
        view.setActionsInView(ActionW.PR_STATE.cmd(), currentPr);
      }

      if (currentPr == null
          || currentPr.equals(ActionState.NoneLabel.NONE)
          || currentPr instanceof PRSpecialElement) {
        if (prList.contains(currentPr)) {
          view.setPresentationState(currentPr, true);
        } else if (applyLatest && !prList.isEmpty()) {
          // Otherwise set the most recent PR by default
          view.setPresentationState(prList.getFirst(), true);
        } else {
          // The selected state does not apply to this image: show the image without it and keep
          // the selection for the images it applies to
          view.setPresentationState(null, true);
          view.setActionsInView(ActionW.PR_STATE.cmd(), currentPr);
        }
      }
    }

    private Object[] createMenuItems() {
      int offset = series.size(null) > 1 ? 2 : 1;
      Object[] items = new Object[seriesStates.size() + offset];
      items[0] = ActionState.NoneLabel.NONE;
      if (offset == 2) {
        items[1] = ActionState.NoneLabel.NONE_SERIES;
      }
      for (int i = 0; i < seriesStates.size(); i++) {
        items[i + offset] = seriesStates.get(i);
      }

      return items;
    }

    /**
     * The images of the series a state applies to, in the order and with the filter of the view.
     */
    private List<DicomImageElement> imagesOf(PRSpecialElement pr, boolean filtered) {
      @SuppressWarnings("unchecked")
      Filter<DicomImageElement> filter =
          filtered
              ? (Filter<DicomImageElement>) view.getActionValue(ActionW.FILTERED_SERIES.cmd())
              : null;
      List<DicomImageElement> images = new ArrayList<>();
      for (DicomImageElement image : series.copyOfMedias(filter, view.getCurrentSortComparator())) {
        if (PresentationStateReader.isImageApplicable(pr, image)) {
          images.add(image);
        }
      }
      return images;
    }

    private void select(Object item) {
      if (item instanceof PRSpecialElement pr && !prList.contains(pr)) {
        // The state says nothing about this image: go to the first image it applies to
        List<DicomImageElement> images = imagesOf(pr, true);
        if (!images.isEmpty()) {
          view.setActionsInView(ActionW.PR_STATE.cmd(), pr);
          view.showImage(images.getFirst());
          return;
        }
      }
      view.setPresentationState(item, false);
    }

    private void showPrSelectionMenu(Component invoker, int x, int y) {
      Object currentPr = view.getActionValue(ActionW.PR_STATE.cmd());
      JPopupMenu popupMenu = createPopupMenu(currentPr);
      popupMenu.show(invoker, x, y);
    }

    private JPopupMenu createPopupMenu(Object currentPr) {
      JPopupMenu popupMenu = new JPopupMenu();
      popupMenu.add(new TitleMenuItem(ActionW.PR_STATE.getTitle()));
      popupMenu.addSeparator();
      ButtonGroup buttonGroup = new ButtonGroup();
      Object[] items = createMenuItems();

      for (Object item : items) {
        String title;
        if (item instanceof PRSpecialElement pr) {
          title = buildPrTitle(pr);
          if (series.size(null) > 1) {
            title = Messages.format("PRManager.state_images", title, imagesOf(pr, false).size());
          }
        } else {
          title = item.toString();
        }
        RadioMenuItem menuItem = new RadioMenuItem(title, null, item, item == currentPr);

        menuItem.addActionListener(
            e -> {
              if (e.getSource() instanceof RadioMenuItem radioItem) {
                select(radioItem.getUserObject());
              }
            });
        buttonGroup.add(menuItem);
        popupMenu.add(menuItem);
      }

      popupMenu.addSeparator();
      PRSpecialElement editable = editableState(view);
      boolean edited = isEdited(series, editable);
      JMenuItem editCopy = new JMenuItem(Messages.getString("PRManager.edit_copy"));
      editCopy.setEnabled(editable != null && !edited);
      editCopy.setToolTipText(
          Messages.getString(edited ? "PRManager.edit_copy_done" : "PRManager.edit_copy_tip"));
      editCopy.addActionListener(_ -> editCopy(view));
      popupMenu.add(editCopy);
      JCheckBoxMenuItem graphicsOnly =
          new JCheckBoxMenuItem(
              Messages.getString("PRManager.graphics_only"), view.isPresentationGraphicsOnly());
      graphicsOnly.setToolTipText(Messages.getString("PRManager.graphics_only_tip"));
      graphicsOnly.addActionListener(
          _ -> view.setPresentationGraphicsOnly(graphicsOnly.isSelected()));
      popupMenu.add(graphicsOnly);

      return popupMenu;
    }
  }

  // ========== Utility Methods ==========

  private static String buildPrTitle(PRSpecialElement pr) {
    StringBuilder title = new StringBuilder(pr.toString());
    PrDicomObject prDicomObject = pr.getPrDicomObject();
    if (prDicomObject != null) {
      Attributes dicomObject = prDicomObject.getDicomObject();
      if (dicomObject != null) {
        Date creationDate = dicomObject.getDate(Tag.PresentationCreationDateAndTime);
        if (creationDate != null) {
          title
              .append(" (")
              .append(
                  DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                      .format(creationDate))
              .append(')');
        }
      }
    }
    return title.toString();
  }

  private static void changePixelSize(
      DicomImageElement img, Map<String, Object> actionsInView, double[] prPixSize) {
    img.setPixelSize(prPixSize[1], prPixSize[0]);
    actionsInView.put(TAG_CHANGE_PIX_CONFIG, true);

    ZoomOp zoomOp = img.getRectifyAspectRatioZoomOp();
    if (zoomOp != null) {
      SimpleOpManager process = new SimpleOpManager();
      process.addImageOperationAction(zoomOp);

      OpManager preprocessing = (OpManager) actionsInView.get(ActionW.PREPROCESSING.cmd());
      if (preprocessing != null) {
        preprocessing.getOperations().stream()
            .filter(op -> !zoomOp.getName().equals(op.getName()))
            .forEach(process::addImageOperationAction);
      }

      actionsInView.put(ActionW.PREPROCESSING.cmd(), process);
    }
  }

  // ========== Records ==========

  /**
   * Converts the units of a presentation state to the model of the view.
   *
   * @param width the width multiplying DISPLAY units when there is no transform
   * @param height the height multiplying DISPLAY units when there is no transform
   * @param displayToPixel DISPLAY to PIXEL units, see {@link PrGraphicUtil#displayToPixel}
   * @param pixelToImage PIXEL units to the displayed image, null for square pixels
   * @param tileOrigin the position of the frame in the Total Pixel Matrix, null if not tiled
   * @param rotation the Image Rotation, clockwise in degrees
   * @param flip the Image Horizontal Flip
   */
  record TransformationContext(
      double width,
      double height,
      AffineTransform displayToPixel,
      AffineTransform pixelToImage,
      Point tileOrigin,
      int rotation,
      boolean flip) {

    /**
     * Converts a point of a text object to the model.
     *
     * @param point the column and row, or null
     * @param units PIXEL, DISPLAY or MATRIX
     * @return the point in the model, or null when it is missing
     */
    Point2D toModel(float[] point, String units) {
      if (point == null || point.length != 2) {
        return null;
      }
      Point2D p = new Point2D.Double(point[0], point[1]);
      if (PrGraphicUtil.DISPLAY_UNITS.equalsIgnoreCase(units)) {
        displayToPixel.transform(p, p);
      } else if (tileOrigin != null && PrGraphicUtil.MATRIX_UNITS.equalsIgnoreCase(units)) {
        p.setLocation(p.getX() - tileOrigin.x, p.getY() - tileOrigin.y);
      }
      return PrGraphicUtil.pixelToModel(p, pixelToImage);
    }

    /**
     * The point of a box, in the model, at the given fractions of the width and height of its text
     * from the top left corner of the text, as shown after the rotation (clockwise) and then the
     * flip of the image. The text is turned clockwise on screen by the given quarter turns: 2
     * starts it from the bottom right corner shown and runs it to the left.
     */
    Point2D alignedPoint(Rectangle2D box, double alignX, double alignY, int quarterTurns) {
      AffineTransform orientation = new AffineTransform();
      if (flip) {
        orientation.scale(-1.0, 1.0);
      }
      orientation.rotate(Math.toRadians(rotation));
      Rectangle2D shown = orientation.createTransformedShape(box).getBounds2D();
      // The box as the text sees it, turned back around its center
      AffineTransform turn =
          AffineTransform.getQuadrantRotateInstance(
              -quarterTurns, shown.getCenterX(), shown.getCenterY());
      Rectangle2D text = turn.createTransformedShape(shown).getBounds2D();
      Point2D p =
          new Point2D.Double(
              text.getMinX() + alignX * text.getWidth(),
              text.getMinY() + alignY * text.getHeight());
      try {
        turn.inverseTransform(p, p);
        orientation.inverseTransform(p, p);
      } catch (NoninvertibleTransformException e) {
        return new Point2D.Double(box.getCenterX(), box.getCenterY());
      }
      return p;
    }
  }

  /**
   * The Specified Displayed Area in PIXEL units of the frame (0\0 at the corner of its first
   * pixel). Its corners are the first and last displayed pixels from 1\1, swapped by the rotation,
   * and may lie outside the image (PS3.3 C.10.4).
   */
  private static Rectangle2D getSpecifiedDisplayedArea(PresentationContext context) {
    int[] tlhc =
        TagD.getTagValue(context.reader(), Tag.DisplayedAreaTopLeftHandCorner, int[].class);
    int[] brhc =
        TagD.getTagValue(context.reader(), Tag.DisplayedAreaBottomRightHandCorner, int[].class);
    String origin = TagD.getTagValue(context.reader(), Tag.PixelOriginInterpretation, String.class);
    // VOLUME: the corners are relative to the Total Pixel Matrix of a tiled image
    Point tileOrigin =
        "VOLUME".equalsIgnoreCase(origin) ? PrGraphicUtil.getTileOrigin(context.img()) : null;
    return getSpecifiedDisplayedArea(tlhc, brhc, tileOrigin);
  }

  static Rectangle2D getSpecifiedDisplayedArea(int[] tlhc, int[] brhc, Point tileOrigin) {
    if (tlhc == null || tlhc.length != 2 || brhc == null || brhc.length != 2) {
      return null;
    }
    double dx = tileOrigin == null ? 0 : tileOrigin.x;
    double dy = tileOrigin == null ? 0 : tileOrigin.y;
    Rectangle2D area = new Rectangle2D.Double();
    area.setFrameFromDiagonal(
        Math.min(tlhc[0], brhc[0]) - 1 - dx,
        Math.min(tlhc[1], brhc[1]) - 1 - dy,
        Math.max(tlhc[0], brhc[0]) - dx,
        Math.max(tlhc[1], brhc[1]) - dy);
    return area;
  }
}
