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
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.Rectangle;
import java.awt.font.TextAttribute;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.dcm4che3.data.Tag;
import org.dcm4che3.img.data.PrDicomObject;
import org.joml.Vector3d;
import org.weasis.core.api.explorer.model.TreeModelNode;
import org.weasis.core.api.gui.util.ActionW;
import org.weasis.core.api.gui.util.CineClock;
import org.weasis.core.api.gui.util.CinePlayer;
import org.weasis.core.api.gui.util.DecFormatter;
import org.weasis.core.api.gui.util.Filter;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.gui.util.GuiUtils.IconColor;
import org.weasis.core.api.image.OpManager;
import org.weasis.core.api.image.WindowOp;
import org.weasis.core.api.media.data.ImageElement;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.Series;
import org.weasis.core.api.media.data.TagReadable;
import org.weasis.core.api.media.data.TagUtil;
import org.weasis.core.api.media.data.TagView;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.util.Bundles;
import org.weasis.core.api.util.FontItem;
import org.weasis.core.api.util.FontTools;
import org.weasis.core.ui.editor.image.ImageViewerEventManager;
import org.weasis.core.ui.editor.image.ImageViewerPlugin;
import org.weasis.core.ui.editor.image.ShowPopup;
import org.weasis.core.ui.editor.image.ViewButton;
import org.weasis.core.ui.editor.image.ViewCanvas;
import org.weasis.core.ui.model.layer.AbstractInfoLayer;
import org.weasis.core.ui.model.layer.LayerAnnotation;
import org.weasis.core.ui.model.layer.LayerItem;
import org.weasis.core.util.LangUtil;
import org.weasis.core.util.StringUtil;
import org.weasis.core.util.StringUtil.Suffix;
import org.weasis.dicom.codec.DcmMediaReader;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.RejectedKOSpecialElement;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.TimeAxis;
import org.weasis.dicom.codec.display.CornerDisplay;
import org.weasis.dicom.codec.display.Modality;
import org.weasis.dicom.codec.display.ModalityInfoData;
import org.weasis.dicom.codec.display.ModalityView;
import org.weasis.dicom.codec.geometry.ImageOrientation;
import org.weasis.dicom.codec.geometry.ImageOrientation.Plan;
import org.weasis.dicom.codec.geometry.PatientOrientation.Biped;
import org.weasis.dicom.codec.geometry.VectorUtils;
import org.weasis.dicom.codec.hp.HangingPlan.CellPlan;
import org.weasis.dicom.codec.hp.HangingPlan.Match;
import org.weasis.dicom.codec.hp.SeriesFeatureExtractor;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.hp.ActiveHanging;
import org.weasis.dicom.explorer.hp.HangingPlanApplier;
import org.weasis.dicom.explorer.hp.HangingWords;
import org.weasis.dicom.explorer.hp.PriorMarker;
import org.weasis.dicom.viewer2d.fusion.FusionColorBar;
import org.weasis.dicom.viewer2d.mip.Slab;
import org.weasis.dicom.viewer2d.mip.SlabEditor;
import org.weasis.dicom.viewer2d.mpr.MprController;
import org.weasis.dicom.viewer2d.mpr.MprView;
import org.weasis.dicom.viewer2d.mpr.ReformatMenu;
import org.weasis.dicom.viewer2d.mpr.ReformatService;
import org.weasis.opencv.data.PlanarImage;
import org.weasis.opencv.op.lut.DefaultWlPresentation;

/**
 * Displays image information overlay on a 2D DICOM image viewer canvas.
 *
 * @author Nicolas Roduit
 */
public class InfoLayer extends AbstractInfoLayer<DicomImageElement> {

  /** The id of the slab in the corner text. */
  private static final String SLAB = "slab"; // NON-NLS

  /** A pixel line of the usual length, whose width is kept free. */
  private static final String PIXEL_SAMPLE = "Pixel: 0000.0 HU - (0000,0000)"; // NON-NLS

  private static final TagView SIDE =
      new TagView(TagD.getTagFromIDs(Tag.FrameLaterality, Tag.ImageLaterality, Tag.Laterality));
  private static final TagView DATE =
      new TagView(
          TagD.getTagFromIDs(Tag.AcquisitionDate, Tag.ContentDate, Tag.SeriesDate, Tag.StudyDate));

  /** Where the last paint drew the essentials: their tooltip tells the text left out. */
  private final List<Rectangle> essentialAreas = new ArrayList<>();

  /** Where the last paint drew text, for what is drawn after it: nothing goes over another text. */
  private final List<Rectangle> textAreas = new ArrayList<>();

  /** The lines the last paint had to cut: their tooltip tells the whole line. */
  private final List<CutText> cutTexts = new ArrayList<>();

  /** How much of the text the last paint showed. */
  private InfoDetail detail = InfoDetail.FULL;

  /** The width of the widest line of the bottom trailing corner. */
  private int bottomTrailingWidth;

  private record CutText(Rectangle area, String text) {}

  /** A line of a corner, with shorter forms to use when it does not fit. */
  private record TextLine(Color color, String... forms) {} // NOSONAR a carrier, never compared

  private static final String HANGING = "hanging"; // NON-NLS

  /** The view of the last image painted: the header is not read again at each paint. */
  private ProjectionView projectionView;

  public InfoLayer(ViewCanvas<DicomImageElement> view2DPane) {
    this(view2DPane, true);
  }

  public InfoLayer(ViewCanvas<DicomImageElement> view2DPane, boolean useGlobalPreferences) {
    super(view2DPane, useGlobalPreferences);
    initializeDisplayPreferences();
  }

  private void initializeDisplayPreferences() {
    displayPreferences.put(LayerItem.ANNOTATIONS, true);
    displayPreferences.put(LayerItem.MIN_ANNOTATIONS, false);
    displayPreferences.put(LayerItem.SCALE, true);
    displayPreferences.put(LayerItem.LUT, false);
    displayPreferences.put(LayerItem.FUSION_LUT, true);
    displayPreferences.put(LayerItem.IMAGE_ORIENTATION, true);
    displayPreferences.put(LayerItem.WINDOW_LEVEL, true);
    displayPreferences.put(LayerItem.ZOOM, true);
    displayPreferences.put(LayerItem.ROTATION, false);
    displayPreferences.put(LayerItem.FRAME, true);
    displayPreferences.put(LayerItem.PIXEL, true);
    displayPreferences.put(LayerItem.PRELOADING_BAR, true);
  }

  @Override
  public LayerAnnotation<DicomImageElement> getLayerCopy(
      ViewCanvas<DicomImageElement> view2DPane, boolean useGlobalPreferences) {
    InfoLayer layer = new InfoLayer(view2DPane, useGlobalPreferences);
    copyLayerValues(layer.displayPreferences);
    return layer;
  }

  protected void copyLayerValues(Map<LayerItem, Boolean> prefMap) {
    setLayerValue(prefMap, LayerItem.ANNOTATIONS);
    setLayerValue(prefMap, LayerItem.IMAGE_ORIENTATION);
    setLayerValue(prefMap, LayerItem.SCALE);
    setLayerValue(prefMap, LayerItem.LUT);
    setLayerValue(prefMap, LayerItem.FUSION_LUT);
    setLayerValue(prefMap, LayerItem.PIXEL);
    setLayerValue(prefMap, LayerItem.WINDOW_LEVEL);
    setLayerValue(prefMap, LayerItem.ZOOM);
    setLayerValue(prefMap, LayerItem.ROTATION);
    setLayerValue(prefMap, LayerItem.FRAME);
    setLayerValue(prefMap, LayerItem.PRELOADING_BAR);
    setLayerValue(prefMap, LayerItem.MIN_ANNOTATIONS);
  }

  @Override
  public void paint(Graphics2D g2) {
    clearInfoValues();
    essentialAreas.clear();
    textAreas.clear();
    cutTexts.clear();
    bottomTrailingWidth = 0;
    DicomImageElement image = view2DPane.getImage();
    // Get the smallest font for better size calculations
    FontMetrics fontMetrics =
        view2DPane.getJComponent().getFontMetrics(FontItem.MICRO_SEMIBOLD.getFont());
    Rectangle bound = view2DPane.getJComponent().getBounds();
    if (view2DPane instanceof View2d live) {
      // The controls of a video lie over the bottom of the view: the text stays above them
      bound.height = Math.max(bound.height / 2, bound.height - live.playbackInset());
    }
    FusionColorBar.clearHitArea(view2DPane);

    if (image == null || (!visible && !editable())) {
      return; // nothing in a capture whose text is hidden
    }

    Object[] oldRenderingHints =
        GuiUtils.setRenderingHints(g2, true, false, view2DPane.requiredTextAntialiasing());

    try {
      if (!visible) {
        paintEssentials(g2, image, bound);
        paintTags(g2, derivedTags(true, true, true), bound.height - border - 1.5f);
        return;
      }
      detail = detailOf(g2, fontMetrics, image, bound);
      if (detail == InfoDetail.FULL) {
        paintContent(g2, image, bound);
      } else {
        paintCompactContent(g2, image, bound);
      }
    } finally {
      GuiUtils.resetRenderingHints(g2, oldRenderingHints);
    }
  }

  private InfoDetail detailOf(
      Graphics2D g2, FontMetrics micro, DicomImageElement image, Rectangle bound) {
    if (!isMinimumSizeChecked()) {
      return InfoDetail.FULL;
    }
    int fullWidth = micro.stringWidth(Messages.getString("InfoLayer.msg_outside_levels")) * 2;
    int fontHeight = g2.getFontMetrics().getHeight();
    boolean all = !getDisplayPreferences(LayerItem.MIN_ANNOTATIONS);
    int warnings = warningRows(image);
    int values = all ? valueRows() : 0;
    // One line stays free for the orientation letter and between the corners
    int reduced = 4 + warnings + Math.min(values, 2);
    int leading = 2 + warnings + values;
    int trailing = 0;
    if (getDisplayPreferences(LayerItem.ANNOTATIONS)) {
      Corners corners = cornersOf(image);
      leading += 1 + corners.lines(CornerDisplay.TOP_LEFT, all).size();
      trailing +=
          corners.lines(CornerDisplay.TOP_RIGHT, all).size()
              + corners.lines(CornerDisplay.BOTTOM_RIGHT, all).size()
              + hangingRows()
              + 1;
    }
    int start = Math.round(topTrailingStart(g2, bound, fontHeight)) - fontHeight;
    return InfoDetail.of(
        bound.width,
        bound.height,
        fullWidth,
        Math.max(leading * fontHeight, start + trailing * fontHeight + cornerButtonsHeight()),
        reduced * fontHeight);
  }

  /** The lines that say the image differs from the acquired one. */
  private int warningRows(DicomImageElement image) {
    int rows = "01".equals(TagD.getTagValue(image, Tag.LossyImageCompression)) ? 1 : 0;
    if (Slab.summaryOf(view2DPane) != null) {
      rows++;
    }
    if (view2DPane instanceof MprView mprView) {
      MprController controller = mprView.getMprController();
      if (controller != null
          && controller.getVolume() != null
          && (controller.getVolume().isTransformed()
              || controller.getVolume().isSkipRectification())) {
        rows++;
      }
    } else if (!derivedTags(false, true, false).isEmpty()) {
      rows++;
    }
    return rows;
  }

  private int valueRows() {
    return (int)
            Stream.of(
                    LayerItem.PIXEL,
                    LayerItem.WINDOW_LEVEL,
                    LayerItem.ZOOM,
                    LayerItem.ROTATION,
                    LayerItem.FRAME)
                .filter(this::getDisplayPreferences)
                .count()
        + (getDisplayPreferences(LayerItem.FRAME) ? Math.max(0, playbackLines().size() - 1) : 0);
  }

  /** The height of the buttons drawn between the trailing corners. */
  private int cornerButtonsHeight() {
    int top = 0;
    int middle = 0;
    int bottom = 0;
    for (ViewButton button : view2DPane.getViewButtons()) {
      if (button.isVisible() && button.getIcon() != null) {
        int height = button.getIcon().getIconHeight();
        if (button.getPosition()
            == GridBagConstraints.NORTHEAST) { // absolute side: corner of the image
          top = Math.max(top, height);
        } else if (button.getPosition()
            == GridBagConstraints.SOUTHEAST) { // absolute side: corner of the image
          bottom = Math.max(bottom, height);
        } else if (button.getPosition()
            == GridBagConstraints.EAST) { // absolute side: edge of the image
          middle += height + GuiUtils.getScaleLength(10);
        }
      }
    }
    return top + middle + bottom;
  }

  /** The text of the corners for one image. */
  private record Corners(ModalityInfoData modality, Function<TagView, String> text) {
    List<String> lines(CornerDisplay corner, boolean all) {
      return Arrays.stream(modality.getCornerInfo(corner).getInfos())
          .filter(Objects::nonNull)
          .filter(view -> all || isMinimal(corner, view))
          .map(text)
          .filter(Objects::nonNull)
          .toList();
    }

    private static boolean isMinimal(CornerDisplay corner, TagView view) {
      return switch (corner) {
        case TOP_LEFT -> view.containsTag(TagD.get(Tag.PatientName));
        case TOP_RIGHT -> view.containsTag(TagD.get(Tag.SeriesDate));
        default -> false;
      };
    }
  }

  private Corners cornersOf(DicomImageElement image) {
    Series series = (Series) view2DPane.getSeries();
    MediaSeriesGroup study = getParent(series, DicomModel.study);
    MediaSeriesGroup patient = getParent(series, DicomModel.patient);
    ModalityInfoData modality =
        ModalityView.getModlatityInfos(
            Modality.getModality(TagD.getTagValue(series, Tag.Modality, String.class)));
    return new Corners(modality, view -> getFormattedTag(view, patient, study, series, image));
  }

  /** Paints a line of text and keeps its place. */
  protected void paintText(Graphics2D g2, String text, float x, float y, Color textColor) {
    FontTools.paintColorFontOutline(g2, text, x, y, textColor);
    addTextArea(g2, text, x, y);
  }

  private Rectangle addTextArea(Graphics2D g2, String text, float x, float y) {
    FontMetrics metrics = g2.getFontMetrics();
    Rectangle area =
        new Rectangle(
            Math.round(x),
            Math.round(y) - metrics.getAscent(),
            metrics.stringWidth(text),
            metrics.getHeight());
    if (!text.isEmpty()) {
      textAreas.add(area);
    }
    return area;
  }

  /** Paints the first form of a line that fits in a width, the last one cut when none does. */
  private void paintFitted(
      Graphics2D g2, int width, boolean leading, Rectangle bound, float y, TextLine line) {
    FontMetrics metrics = g2.getFontMetrics();
    String[] forms = line.forms();
    String text =
        Arrays.stream(forms)
            .filter(f -> metrics.stringWidth(f) <= width)
            .findFirst()
            .orElseGet(() -> InfoDetail.shorten(metrics, forms[forms.length - 1], width));
    float x = leading ? border : bound.width - (float) metrics.stringWidth(text) - border;
    paintText(g2, text, x, y, line.color());
    if (!text.equals(forms[0])) {
      cutTexts.add(new CutText(addTextArea(g2, text, x, y), forms[0]));
    }
  }

  @Override
  protected Rectangle paintInfoValue(
      Graphics2D g2,
      String id,
      String text,
      int valueStart,
      int valueEnd,
      float x,
      float y,
      Color textColor,
      ShowPopup editor,
      String tooltip) {
    addTextArea(g2, text, x, y);
    return super.paintInfoValue(
        g2, id, text, valueStart, valueEnd, x, y, textColor, editor, tooltip);
  }

  private static int gap(Graphics2D g2) {
    return g2.getFontMetrics().getHeight() / 2;
  }

  /** The end of the leading text between two heights. */
  private int leadingEnd(int top, int bottom) {
    return textAreas.stream()
        .filter(a -> a.x <= border && a.y < bottom && a.getMaxY() > top)
        .mapToInt(a -> a.x + a.width)
        .max()
        .orElse(0);
  }

  /** The width left on a line for the trailing text, beside the leading one. */
  private int trailingWidth(Graphics2D g2, Rectangle bound, float y) {
    int top = Math.round(y) - g2.getFontMetrics().getAscent();
    int end = leadingEnd(top, top + g2.getFontMetrics().getHeight());
    return bound.width - border - (end == 0 ? border : end + gap(g2));
  }

  /**
   * The width a line has on one side of the top orientation letter, or the view when it is below.
   */
  private int besideTopLetter(Graphics2D g2, Rectangle bound, float y) {
    int fontHeight = g2.getFontMetrics().getHeight();
    boolean beside = getDisplayPreferences(LayerItem.IMAGE_ORIENTATION) && y < 2.5f * fontHeight;
    return beside ? bound.width / 2 - 3 * fontHeight / 2 - border : bound.width - 2 * border;
  }

  /**
   * The room the text leaves for the scales: between the two bottom corners for the horizontal one,
   * between the two leading corners for the vertical one.
   *
   * @param leading the height to keep clear of the leading text, from the bottom of the view
   * @param trailing the same for the trailing text, beside the label of the scale
   */
  protected Rectangle scaleRoom(Graphics2D g2, Rectangle bound, double leading, double trailing) {
    int gap = gap(g2);
    int bottom = bound.height - border;
    int start = Math.max(border, leadingEnd((int) (bottom - leading), bound.height) + gap);
    int top = (int) (bottom - trailing);
    int end =
        textAreas.stream()
                .filter(a -> a.x > border && a.getMaxY() > top)
                .mapToInt(a -> a.x)
                .min()
                .orElse(bound.width - border + gap)
            - gap;
    int midY = bound.height / 2;
    int above =
        textAreas.stream()
            .filter(a -> a.x <= border && a.getCenterY() < midY)
            .mapToInt(a -> a.y + a.height)
            .max()
            .orElse(border);
    int below =
        textAreas.stream()
            .filter(a -> a.x <= border && a.getCenterY() >= midY)
            .mapToInt(a -> a.y)
            .min()
            .orElse(bound.height - border);
    return new Rectangle(start, above + gap, end - start, below - above - 2 * gap);
  }

  /** The text of a view too small for its corners: what must not be missed, then what fits. */
  private void paintCompactContent(Graphics2D g2, DicomImageElement image, Rectangle bound) {
    OpManager disOp = view2DPane.getDisplayOpManager();
    int fontHeight = g2.getFontMetrics().getHeight();
    float midX = bound.width / 2f;
    float midY = bound.height / 2f;
    thickLength = Math.max(fontHeight, GuiUtils.getScaleLength(5.0));

    if (!image.isReadable()) {
      paintNotReadable(g2, image, midX, midY, fontHeight);
    }
    setDefaultCornerPositions(bound);
    // As with the whole text, a capture without annotations tells neither the side nor the date
    if (getDisplayPreferences(LayerItem.ANNOTATIONS) || editable()) {
      float top = paintEssentials(g2, image, bound) - fontHeight + GuiUtils.getScaleLength(5);
      setPosition(Position.TopLeft, border, top);
      setPosition(Position.TopRight, (double) bound.width - border, top);
    }

    // The last line is free: the size of the image is not shown
    float drawY = bound.height - border - GuiUtils.getScaleLength(1.5f) + fontHeight;
    drawY = paintBottomLeftInfo(g2, image, disOp, drawY, fontHeight, false);
    if (detail == InfoDetail.REDUCED) {
      if (!getDisplayPreferences(LayerItem.MIN_ANNOTATIONS)) {
        drawY = paintReducedInfo(g2, image, disOp, drawY, fontHeight);
      }
      if (getDisplayPreferences(LayerItem.ANNOTATIONS)) {
        OrientationInfo orientation = getOrientationInfo(image, (Series) view2DPane.getSeries());
        if (orientation != null) {
          paintOrientationLabels(
              g2, orientation, midX, midY, topLetterLine(midX, fontHeight), fontHeight);
        }
      }
    }
    paintRejectedImage(g2, image, midX, midY);
    setPosition(Position.BottomLeft, border, drawY - GuiUtils.getScaleLength(5));
    drawExtendedActions(g2);
  }

  /** The line of the top orientation letter: below the text it would run into. */
  private float topLetterLine(float midX, int fontHeight) {
    Rectangle letter =
        new Rectangle(Math.round(midX) - 2 * fontHeight, 0, 4 * fontHeight, 2 * fontHeight);
    return essentialAreas.stream()
        .filter(letter::intersects)
        .map(a -> (float) a.getMaxY() + fontHeight)
        .max(Float::compare)
        .orElse((float) fontHeight);
  }

  /** The values kept in a reduced text, from {@code drawY} upwards. */
  protected float paintReducedInfo(
      Graphics2D g2, DicomImageElement image, OpManager disOp, float drawY, int fontHeight) {
    if (getDisplayPreferences(LayerItem.WINDOW_LEVEL)) {
      drawY = paintWindowLevel(g2, image, disOp, drawY, fontHeight);
    }
    if (getDisplayPreferences(LayerItem.FRAME)) {
      drawY = paintFrame(g2, image, drawY, fontHeight);
    }
    return drawY;
  }

  /**
   * The side and the view of the image, its date and the mark of a prior, at the top. They stay in
   * a view of any size, and when the user hides the rest of the text; the area tells the rest in
   * its tooltip.
   *
   * @return the baseline below the last line painted
   */
  private float paintEssentials(Graphics2D g2, DicomImageElement image, Rectangle bound) {
    FontMetrics metrics = g2.getFontMetrics();
    int fontHeight = metrics.getHeight();
    int width = bound.width - 2 * border;
    Series series = (Series) view2DPane.getSeries();
    MediaSeriesGroup study = getParent(series, DicomModel.study);
    MediaSeriesGroup patient = getParent(series, DicomModel.patient);

    String side = InfoDetail.shorten(metrics, sideText(patient, study, series, image), width);
    float leftY = fontHeight;
    if (!side.isEmpty()) {
      addEssential(g2, side, border, leftY, Color.WHITE);
      leftY += fontHeight;
    }

    float rightY = topTrailingStart(g2, bound, fontHeight);
    String date = getFormattedTag(DATE, patient, study, series, image);
    // A date is never cut: it would read as another one
    if (date != null && metrics.stringWidth(date) <= width) {
      boolean sameLine = !side.isEmpty() && rightY < leftY;
      if (sameLine && metrics.stringWidth(side + "  " + date) > width) {
        rightY = leftY;
      }
      int dateX = bound.width - metrics.stringWidth(date) - border;
      addEssential(g2, date, dateX, rightY, Color.WHITE);
      rightY += fontHeight;
    }

    Optional<PriorMarker> prior =
        hangingCell().flatMap(c -> PriorMarker.ofCell(c.applied(), study, c.plan()));
    if (prior.isPresent()) {
      paintPriorStrip(g2, bound);
      rightY = Math.max(rightY, leftY);
      String text = priorRank(prior.get()) + " \u00B7 " + priorInterval(prior.get()); // NON-NLS
      if (metrics.stringWidth(text) > width) {
        text = InfoDetail.shorten(metrics, priorRank(prior.get()), width);
      }
      int textX = bound.width - metrics.stringWidth(text) - border;
      addEssential(g2, text, textX, rightY, PRIOR_COLOR);
      rightY += fontHeight;
    }
    return Math.max(leftY, rightY);
  }

  private void addEssential(Graphics2D g2, String text, float x, float y, Color textColor) {
    essentialAreas.add(addTextArea(g2, text, x, y));
    FontTools.paintColorFontOutline(g2, text, x, y, textColor);
  }

  /** The side and the view, "R CC"; empty when the image does not tell them. */
  private String sideText(
      MediaSeriesGroup patient, MediaSeriesGroup study, Series series, DicomImageElement image) {
    return Stream.of(getFormattedTag(SIDE, patient, study, series, image), viewOf(image))
        .filter(StringUtil::hasText)
        .collect(Collectors.joining(StringUtil.SPACE));
  }

  /** The view of a projection image, "CC" or "PA"; the view is null when the header has none. */
  private record ProjectionView(DicomImageElement image, String view) {}

  private String viewOf(DicomImageElement image) {
    ProjectionView last = projectionView;
    if (last == null || last.image() != image) {
      DcmMediaReader reader = image.getMediaReader();
      String view = reader == null ? null : SeriesFeatureExtractor.view(reader.getDicomObject());
      last = new ProjectionView(image, view == null ? null : view.replace('_', ' '));
      projectionView = last;
    }
    return last.view();
  }

  @Override
  public String getTooltipText(int x, int y) {
    Optional<CutText> cutText =
        cutTexts.stream().filter(cut -> cut.area().contains(x, y)).findFirst();
    if (cutText.isPresent()) {
      return cutText.get().text();
    }
    DicomImageElement image = view2DPane.getImage();
    if (image == null || essentialAreas.stream().noneMatch(a -> a.contains(x, y))) {
      return null;
    }
    Corners corners = cornersOf(image);
    String lines =
        Stream.concat(
                Arrays.stream(CornerDisplay.values()).flatMap(c -> corners.lines(c, true).stream()),
                Stream.of(buildFrameText(image), buildPhaseText()).filter(Objects::nonNull))
            .map(GuiUtils::escapeHtml)
            .collect(Collectors.joining("<br>")); // NON-NLS
    return "<html>" + lines + "</html>"; // NON-NLS
  }

  private void paintContent(Graphics2D g2, DicomImageElement image, Rectangle bound) {
    OpManager disOp = view2DPane.getDisplayOpManager();
    Modality mod =
        Modality.getModality(TagD.getTagValue(view2DPane.getSeries(), Tag.Modality, String.class));
    FontMetrics fontMetrics = g2.getFontMetrics();
    float midX = bound.width / 2f;
    float midY = bound.height / 2f;
    int fontHeight = fontMetrics.getHeight();
    thickLength = Math.max(fontHeight, GuiUtils.getScaleLength(5.0));

    g2.setPaint(Color.BLACK);

    boolean hideMin = !getDisplayPreferences(LayerItem.MIN_ANNOTATIONS);
    int midFontHeight = fontHeight - fontMetrics.getDescent();
    float drawY = bound.height - border - GuiUtils.getScaleLength(1.5f);

    if (!image.isReadable()) {
      paintNotReadable(g2, image, midX, midY, fontHeight);
    }

    if (image.isReadable() && view2DPane.getSourceImage() != null) {
      drawImageInfo(g2, image, bound, fontHeight, midFontHeight, hideMin);
    }

    boolean annotations = getDisplayPreferences(LayerItem.ANNOTATIONS);
    Corners corners = cornersOf(image);
    if (annotations) {
      bottomTrailingWidth =
          corners.lines(CornerDisplay.BOTTOM_RIGHT, hideMin).stream()
              .mapToInt(fontMetrics::stringWidth)
              .max()
              .orElse(0);
    }
    drawY = paintBottomLeftInfo(g2, image, disOp, drawY, fontHeight, hideMin);

    paintRejectedImage(g2, image, midX, midY);

    setPosition(Position.BottomLeft, border, drawY - GuiUtils.getScaleLength(5));

    if (annotations) {
      paintAnnotations(
          g2,
          image,
          corners,
          bound,
          fontMetrics,
          fontHeight,
          midFontHeight,
          hideMin,
          midX,
          midY,
          mod);
    } else {
      setDefaultCornerPositions(bound);
      if (editable()) {
        float top = paintEssentials(g2, image, bound) - fontHeight + GuiUtils.getScaleLength(5);
        setPosition(Position.TopLeft, border, top);
        setPosition(Position.TopRight, (double) bound.width - border, top);
      }
    }
    // Last, in the room the text leaves
    if (image.isReadable()
        && view2DPane.getSourceImage() != null
        && getDisplayPreferences(LayerItem.SCALE)) {
      drawScales(g2, image, bound, fontHeight);
    }

    drawExtendedActions(g2);
  }

  /** The scales, in the room the text leaves. */
  protected void drawScales(
      Graphics2D g2, DicomImageElement image, Rectangle bound, int fontHeight) {
    PlanarImage source = image.getImage();
    if (view2DPane instanceof View2d live
        && live.isPlayable()
        && org.weasis.core.api.image.util.Unit.PIXEL.equals(image.getPixelSpacingUnit())) {
      // A video without calibration: a scale in pixels of a moving picture tells nothing
      return;
    }
    if (source != null) {
      ImageProperties props = createImageProperties(image, source);
      // One line high; the description of the calibration is above the label, at its end
      double line = fontHeight / 2.0;
      double trailing = StringUtil.hasText(props.pixelDescription()) ? line + fontHeight : line;
      drawScale(g2, bound, fontHeight, props, scaleRoom(g2, bound, line, trailing));
    }
  }

  /** The color bars along the edges of the view. */
  protected void drawImageInfo(
      Graphics2D g2,
      DicomImageElement image,
      Rectangle bound,
      int fontHeight,
      int midFontHeight,
      boolean hideMin) {
    boolean baseLut = getDisplayPreferences(LayerItem.LUT) && hideMin;
    if (baseLut) {
      drawLUT(g2, bound, midFontHeight);
    }
    if (getDisplayPreferences(LayerItem.FUSION_LUT) && hideMin) {
      FusionColorBar.paint(g2, view2DPane, bound, midFontHeight, baseLut);
    }
  }

  private ImageProperties createImageProperties(DicomImageElement image, PlanarImage source) {
    return new ImageProperties(
        source.width(),
        source.height(),
        image.getPixelSize(),
        image.getRescaleX(),
        image.getRescaleY(),
        image.getPixelSpacingUnit(),
        image.getPixelSizeCalibrationDescription());
  }

  /**
   * The lines of the bottom leading corner, from {@code drawY} upwards.
   *
   * @return the baseline above the last line painted
   */
  protected float paintBottomLeftInfo(
      Graphics2D g2,
      DicomImageElement image,
      OpManager disOp,
      float drawY,
      int fontHeight,
      boolean hideMin) {
    drawY -= fontHeight;
    drawY = paintLossyImage(g2, image, drawY, fontHeight);

    if (view2DPane instanceof MprView mprView) {
      drawY = paintMprTransformationMessage(g2, mprView, drawY, fontHeight);
    }
    // Not hidden with the minimal annotations: a thick slab changes what the image shows
    drawY = paintSlab(g2, drawY, fontHeight);
    // A reformat and a flip, when the annotations do not show the plane and the orientation
    // The plane is on the last line of the whole text, the letters are in a reduced one too
    boolean orientationShown =
        getDisplayPreferences(LayerItem.ANNOTATIONS)
            && getDisplayPreferences(LayerItem.IMAGE_ORIENTATION);
    boolean planeShown = orientationShown && detail == InfoDetail.FULL;
    boolean lettersShown = orientationShown && detail != InfoDetail.MINIMAL;
    List<DerivedTag> tags = derivedTags(false, !planeShown, !lettersShown);
    if (!tags.isEmpty()) {
      paintTags(g2, tags, drawY);
      drawY -= fontHeight;
    }

    if (getDisplayPreferences(LayerItem.PIXEL) && hideMin) {
      drawY = paintPixelInfo(g2, drawY, fontHeight);
    }
    if (getDisplayPreferences(LayerItem.WINDOW_LEVEL) && hideMin) {
      drawY = paintWindowLevel(g2, image, disOp, drawY, fontHeight);
    }
    if (getDisplayPreferences(LayerItem.ZOOM) && hideMin) {
      drawY = paintZoom(g2, drawY, fontHeight);
    }
    if (getDisplayPreferences(LayerItem.ROTATION) && hideMin) {
      drawY = paintRotation(g2, drawY, fontHeight);
    }
    if (getDisplayPreferences(LayerItem.FRAME) && hideMin) {
      drawY = paintFrame(g2, image, drawY, fontHeight);
    }

    return drawY;
  }

  /**
   * The line of the slab, shown whenever a projection is on and the corner text is visible, even
   * with the minimal annotations: a thick slab changes what the image shows, so it is not an item
   * that can be hidden on its own. When the corner text is hidden, the slab is part of the tag of
   * the derived image (see {@link #derivedTags}).
   */
  private float paintSlab(Graphics2D g2, float drawY, int fontHeight) {
    String summary = Slab.summaryOf(view2DPane);
    if (summary == null) {
      return drawY;
    }
    String text = Bundles.labeled(Messages.getString("Slab.title"), summary);
    int start = text.lastIndexOf(summary);
    paintInfoValue(
        g2,
        SLAB,
        text,
        start,
        start + summary.length(),
        border,
        drawY,
        Color.WHITE,
        editable() ? SlabEditor.editor(view2DPane) : null,
        Messages.getString("InfoValue.edit_slab"));
    return drawY - fontHeight;
  }

  /** A part of the tag of a derived image, with the editor that changes it. */
  private record DerivedTag(String id, String text, ShowPopup editor, String tooltip) {}

  /**
   * What makes the image differ from the acquired one, for the parts the corner text does not show:
   * the slab, a reformat (a plane other than the acquired one; not in an MPR view, whose planes are
   * all reformats) and a horizontal flip (left and right swapped).
   */
  private List<DerivedTag> derivedTags(boolean slab, boolean reformat, boolean flip) {
    List<DerivedTag> tags = new ArrayList<>(3);
    boolean edit = editable();
    if (slab) {
      String summary = Slab.summaryOf(view2DPane);
      if (summary != null) {
        tags.add(
            new DerivedTag(
                SLAB,
                summary,
                edit ? SlabEditor.editor(view2DPane) : null,
                Messages.getString("InfoValue.edit_slab")));
      }
    }
    MediaSeries<DicomImageElement> series = view2DPane.getSeries();
    if (reformat
        && series != null
        && !(view2DPane instanceof MprView)
        && ReformatService.sourceOf(series) != series) {
      tags.add(
          new DerivedTag(
              InfoValueEditors.PLANE,
              Messages.format(
                  "InfoLayer.reformat", ReformatMenu.label(ReformatService.planeOf(series))),
              edit ? InfoValueEditors.plane(liveView()) : null,
              Messages.getString("InfoValue.edit_plane")));
    }
    if (flip && LangUtil.nullToFalse((Boolean) view2DPane.getActionValue(ActionW.FLIP.cmd()))) {
      tags.add(
          new DerivedTag(
              InfoValueEditors.ROTATION,
              Messages.getString("InfoLayer.flipped"),
              edit ? InfoValueEditors.rotation(liveView()) : null,
              Messages.getString("InfoValue.edit_rotation")));
    }
    return tags;
  }

  /** Paints the parts of a tag on one line, "MIP 10 mm · Coronal reformat · Flipped". */
  private void paintTags(Graphics2D g2, List<DerivedTag> tags, float y) {
    if (tags.isEmpty()) {
      return;
    }
    StringBuilder text = new StringBuilder();
    int[] starts = new int[tags.size()];
    for (int i = 0; i < tags.size(); i++) {
      if (i > 0) {
        text.append(" · ");
      }
      starts[i] = text.length();
      text.append(tags.get(i).text());
    }
    String line = text.toString();
    for (int i = 0; i < tags.size(); i++) {
      DerivedTag tag = tags.get(i);
      addInfoValue(
          g2,
          tag.id(),
          line,
          starts[i],
          starts[i] + tag.text().length(),
          border,
          y,
          tag.editor(),
          tag.tooltip());
    }
    paintText(g2, line, border, y, Color.WHITE);
    for (int i = 0; i < tags.size(); i++) {
      if (tags.get(i).editor() != null) {
        markEditable(g2, line, starts[i], starts[i] + tags.get(i).text().length(), border, y);
      }
    }
  }

  /** Whether the values of the corner text can be edited: only on a live view, not on a copy. */
  private boolean editable() {
    return view2DPane instanceof View2d;
  }

  private View2d liveView() {
    return (View2d) view2DPane;
  }

  private float paintMprTransformationMessage(
      Graphics2D g2, MprView mprView, float drawY, int fontHeight) {
    MprController controller = mprView.getMprController();
    if (controller == null
        || controller.getVolume() == null
        || editable() && !isFirstShown(mprView, controller.getMprViews())) {
      return drawY;
    }
    String message;
    Color color = Color.WHITE;
    if (controller.getVolume().isTransformed()) {
      message = Messages.getString("geometric.transformation.msg");
    } else if (controller.getVolume().isSkipRectification()) {
      message = Messages.getString("skip.rectification.msg");
      color = IconColor.ACTIONS_YELLOW.getColor();
    } else {
      return drawY;
    }
    TextLine line = new TextLine(color, message);
    Rectangle bound = view2DPane.getJComponent().getBounds();
    paintFitted(g2, bottomLeadingWidth(g2), true, bound, drawY, line);
    return drawY - fontHeight;
  }

  /**
   * What concerns the volume is told once, by the first of its views on the screen; a copy of a
   * view (a print, a capture) tells it always.
   */
  static boolean isFirstShown(MprView view, List<MprView> views) {
    return views.stream()
        .filter(v -> v != null && v.isShowing())
        .findFirst()
        .map(v -> v == view)
        .orElse(true);
  }

  /** The width of a long line of the bottom leading corner: at least half of the view. */
  private int bottomLeadingWidth(Graphics2D g2) {
    int width = view2DPane.getJComponent().getWidth() - 2 * border;
    return bottomTrailingWidth == 0
        ? width
        : Math.max(width / 2, width - gap(g2) - bottomTrailingWidth);
  }

  private String fitToView(Graphics2D g2, String text) {
    return InfoDetail.shorten(g2.getFontMetrics(), text, bottomLeadingWidth(g2));
  }

  protected float paintPixelInfo(Graphics2D g2, float drawY, int fontHeight) {
    String pixelText = fitToView(g2, buildPixelInfoText());
    FontTools.paintFontOutline(g2, pixelText, border, drawY);
    // Only this line is painted again when the pointer moves: its place must not follow its text
    int most = bottomLeadingWidth(g2);
    int half = (view2DPane.getJComponent().getWidth() - 2 * border) / 2;
    int usual = g2.getFontMetrics().stringWidth(PIXEL_SAMPLE);
    addTextArea(g2, pixelText, border, drawY).width = most <= half ? half : Math.min(usual, most);
    FontMetrics fontMetrics = g2.getFontMetrics();
    drawY -= fontHeight;
    pixelInfoBound.setBounds(
        border,
        (int) drawY + fontMetrics.getDescent(),
        fontMetrics.stringWidth(pixelText) + GuiUtils.getScaleLength(2),
        fontHeight);
    return drawY;
  }

  private String buildPixelInfoText() {
    return pixelText(Messages.getString("InfoLayer.pixel"));
  }

  private float paintWindowLevel(
      Graphics2D g2, DicomImageElement image, OpManager disOp, float drawY, int fontHeight) {
    Number window =
        disOp.getParamValue(WindowOp.OP_NAME, ActionW.WINDOW.cmd(), Number.class).orElse(null);
    Number level =
        disOp.getParamValue(WindowOp.OP_NAME, ActionW.LEVEL.cmd(), Number.class).orElse(null);

    if (window != null && level != null) {
      boolean outside = isWindowLevelOutside(image, disOp, window, level);
      String value = DecFormatter.windowLevel(window) + "/" + DecFormatter.windowLevel(level);
      String labeled = Bundles.labeled(ActionW.WINLEVEL.getTitle(), value);
      String text =
          outside
              ? fitToView(g2, labeled + " - " + Messages.getString("InfoLayer.msg_outside_levels"))
              : labeled;
      int start = labeled.lastIndexOf(value);
      paintInfoValue(
          g2,
          InfoValueEditors.WINDOW_LEVEL,
          text,
          start,
          start + value.length(),
          border,
          drawY,
          outside ? IconColor.ACTIONS_RED.getColor() : Color.WHITE,
          editable() ? InfoValueEditors.windowLevel(liveView()) : null,
          Messages.getString("InfoValue.edit_wl"));
    }
    return drawY - fontHeight;
  }

  private boolean isWindowLevelOutside(
      DicomImageElement image, OpManager disOp, Number window, Number level) {
    PrDicomObject prDicomObject = PRManager.getWindowState(view2DPane, image);
    boolean pixelPadding =
        disOp
            .getParamValue(WindowOp.OP_NAME, ActionW.IMAGE_PIX_PADDING.cmd(), Boolean.class)
            .orElse(true);
    DefaultWlPresentation wlp = new DefaultWlPresentation(prDicomObject, pixelPadding);

    double minModLUT = image.getMinValue(wlp);
    double maxModLUT = image.getMaxValue(wlp);
    double minp = level.doubleValue() - window.doubleValue() / 2.0;
    double maxp = level.doubleValue() + window.doubleValue() / 2.0;

    return minp > maxModLUT || maxp < minModLUT;
  }

  protected float paintZoom(Graphics2D g2, float drawY, int fontHeight) {
    String zoom = DecFormatter.percentTwoDecimal(view2DPane.getViewModel().getViewScale());
    String zoomText = Bundles.labeled(Messages.common("zoom"), zoom);
    int start = zoomText.lastIndexOf(zoom);
    paintInfoValue(
        g2,
        InfoValueEditors.ZOOM,
        zoomText,
        start,
        start + zoom.length(),
        border,
        drawY,
        Color.WHITE,
        editable() ? InfoValueEditors.zoom(liveView()) : null,
        Messages.getString("InfoValue.edit_zoom"));
    return drawY - fontHeight;
  }

  protected float paintRotation(Graphics2D g2, float drawY, int fontHeight) {
    String angle = view2DPane.getActionValue(ActionW.ROTATION.cmd()) + " °";
    String rotationText = Bundles.labeled(Messages.getString("InfoLayer.angle"), angle);
    int start = rotationText.lastIndexOf(angle);
    paintInfoValue(
        g2,
        InfoValueEditors.ROTATION,
        rotationText,
        start,
        start + angle.length(),
        border,
        drawY,
        Color.WHITE,
        editable() ? InfoValueEditors.rotation(liveView()) : null,
        Messages.getString("InfoValue.edit_rotation"));
    return drawY - fontHeight;
  }

  /** The lines of a view that plays a video, empty for a view of images and for a copy. */
  private List<String> playbackLines() {
    return view2DPane instanceof View2d live ? live.playbackInfo() : List.of();
  }

  private float paintFrame(Graphics2D g2, DicomImageElement image, float drawY, int fontHeight) {
    List<String> playback = playbackLines();
    if (!playback.isEmpty()) {
      // A video is one image: its position in time takes the place of the image number
      for (String line : playback) {
        String text = fitToView(g2, line);
        FontTools.paintFontOutline(g2, text, border, drawY);
        addTextArea(g2, text, border, drawY);
        drawY -= fontHeight;
      }
      return drawY;
    }
    String position = buildFrameText(image);
    // A view that plays shows it on this line, selected or not, and the rate it reaches when the
    // display cannot keep the one asked for
    String[] cine = cineMarks();
    String frameText = cine[0] + position + cine[1];
    // The position "12 / 353" ends the text of the image, after the instance number
    int end = cine[0].length() + position.length();
    int slash = frameText.lastIndexOf(" / ", end);
    int start = slash < 0 ? end : frameText.lastIndexOf(' ', slash - 1) + 1;
    paintInfoValue(
        g2,
        InfoValueEditors.FRAME,
        frameText,
        start,
        end,
        border,
        drawY,
        Color.WHITE,
        editable() ? InfoValueEditors.frame(liveView()) : null,
        Messages.getString("InfoValue.edit_frame"));
    drawY -= fontHeight;
    drawY = paintPhase(g2, drawY, fontHeight);

    Double imgProgression = (Double) view2DPane.getActionValue(ActionW.PROGRESSION.cmd());
    if (imgProgression != null) {
      drawY = paintProgressionIndicator(g2, imgProgression, drawY);
    }
    return drawY;
  }

  /** The phase of a dynamic series and its time, under the position in the slices. */
  private float paintPhase(Graphics2D g2, float drawY, int fontHeight) {
    String text = buildPhaseText();
    if (text == null) {
      return drawY;
    }
    // The position "3 / 25" follows the label; the time of the phase ends the line
    int slash = text.indexOf(" / ");
    int start = text.lastIndexOf(' ', slash - 1) + 1;
    int end = text.indexOf(' ', slash + 3);
    paintInfoValue(
        g2,
        InfoValueEditors.PHASE,
        text,
        start,
        end < 0 ? text.length() : end,
        border,
        drawY,
        Color.WHITE,
        editable() ? InfoValueEditors.phase(liveView()) : null,
        Messages.getString("InfoValue.edit_phase"));
    return drawY - fontHeight;
  }

  private String buildPhaseText() {
    if (!(view2DPane instanceof View2d view) || view.getTimeAxis() == null) {
      return null;
    }
    TimeAxis axis = view.getTimeAxis();
    String label = axis.label(view.getPhase());
    return Bundles.labeled(
        Messages.getString("InfoLayer.phase"),
        view.getPhase() + " / " + axis.size() + (label.isEmpty() ? "" : "  " + label));
  }

  /** What is written before and after the position of a view that plays; empty texts else. */
  private String[] cineMarks() {
    ImageViewerEventManager<DicomImageElement> manager = view2DPane.getEventManager();
    CineClock<ViewCanvas<DicomImageElement>> clock =
        manager == null ? null : manager.getCineClock();
    ViewCanvas<DicomImageElement> playing = clock == null ? null : clock.playingView(view2DPane);
    CinePlayer player = clock == null ? null : clock.existingPlayer(playing);
    if (player == null) {
      return new String[] {"", ""};
    }
    String after = "";
    double reached = player.getReachedRate();
    double asked = player.getRate();
    if (reached > 0 && Math.abs(reached - asked) > asked / 20.0) {
      after =
          " \u00B7 " // NON-NLS
              + DecFormatter.oneDecimal(reached)
              + org.weasis.core.Messages.getString("SliderCineListener.fps");
    }
    return new String[] {"\u25B6 ", after}; // NON-NLS
  }

  private String buildFrameText(DicomImageElement image) {
    StringBuilder buf = new StringBuilder();
    Integer inst = TagD.getTagValue(image, Tag.InstanceNumber, Integer.class);
    if (inst != null) {
      buf.append("[").append(inst).append("] ");
    }

    buf.append(view2DPane.getFrameIndex() + 1);
    buf.append(" / ");
    buf.append(
        view2DPane
            .getSeries()
            .size(
                (Filter<DicomImageElement>)
                    view2DPane.getActionValue(ActionW.FILTERED_SERIES.cmd())));
    return Bundles.labeled(Messages.getString("InfoLayer.frame"), buf.toString());
  }

  private float paintProgressionIndicator(Graphics2D g2, double imgProgression, float drawY) {
    int inset = GuiUtils.getScaleLength(13);
    drawY -= inset;
    int pColor = (int) (510 * imgProgression);
    g2.setPaint(new Color(Math.min(510 - pColor, 255), Math.min(pColor, 255), 0));
    g2.fillOval(border, (int) drawY, inset, inset);
    return drawY;
  }

  private void paintRejectedImage(Graphics2D g2, DicomImageElement image, float midX, float midY) {
    RejectedKOSpecialElement koElement =
        DicomModel.getRejectionKoSpecialElement(
            view2DPane.getSeries(),
            TagD.getTagValue(image, Tag.SOPInstanceUID, String.class),
            TagD.getTagValue(image, Tag.InstanceNumber, Integer.class));
    if (koElement == null) {
      return;
    }
    String message = "Not a valid image: " + koElement.getDocumentTitle(); // NON-NLS
    FontTools.paintColorFontOutline(
        g2,
        message,
        midX - g2.getFontMetrics().stringWidth(message) / 2F,
        midY,
        IconColor.ACTIONS_RED.getColor());
  }

  private void paintAnnotations(
      Graphics2D g2,
      DicomImageElement image,
      Corners corners,
      Rectangle bound,
      FontMetrics fontMetrics,
      int fontHeight,
      int midFontHeight,
      boolean hideMin,
      float midX,
      float midY,
      Modality mod) {
    Series series = (Series) view2DPane.getSeries();
    paintTopCorners(g2, corners, bound, getParent(series, DicomModel.study), hideMin);
    paintBottomLeftAnnotations(
        g2, image, series, bound, fontMetrics, fontHeight, midFontHeight, midX, midY, mod);
    float drawY = paintBottomRightCorner(g2, corners, image, bound, fontHeight, hideMin);
    setPosition(
        Position.BottomRight, (double) bound.width - border, drawY - GuiUtils.getScaleLength(5));
  }

  /**
   * The two top corners. A line has at least half of the view, and what the other side leaves; the
   * first ones stop at the orientation letter.
   */
  private void paintTopCorners(
      Graphics2D g2, Corners corners, Rectangle bound, MediaSeriesGroup study, boolean all) {
    FontMetrics metrics = g2.getFontMetrics();
    int fontHeight = metrics.getHeight();
    List<TextLine> trailing = new ArrayList<>();
    corners
        .lines(CornerDisplay.TOP_RIGHT, all)
        .forEach(t -> trailing.add(new TextLine(Color.WHITE, t)));
    TextLine mark = addHangingIndicator(g2, bound, study, trailing);

    int width = bound.width - 2 * border;
    float start = topTrailingStart(g2, bound, fontHeight);
    float leftY = fontHeight;
    for (String text : corners.lines(CornerDisplay.TOP_LEFT, all)) {
      int beside = 0;
      for (int i = 0; i < trailing.size(); i++) {
        if (Math.abs(start + i * fontHeight - leftY) < fontHeight) {
          beside = Math.max(beside, metrics.stringWidth(trailing.get(i).forms()[0]) + gap(g2));
        }
      }
      int fit =
          Math.min(
              Math.max((width - gap(g2)) / 2, width - beside), besideTopLetter(g2, bound, leftY));
      paintFitted(g2, fit, true, bound, leftY, new TextLine(Color.WHITE, text));
      leftY += fontHeight;
    }
    setPosition(Position.TopLeft, border, leftY - fontHeight + GuiUtils.getScaleLength(5));

    float rightY = start;
    for (TextLine line : trailing) {
      int fit = Math.min(trailingWidth(g2, bound, rightY), besideTopLetter(g2, bound, rightY));
      if (line == mark) {
        paintHangingMark(g2, fit, bound, rightY, line);
      } else {
        paintFitted(g2, fit, false, bound, rightY, line);
      }
      rightY += fontHeight;
    }
    setPosition(
        Position.TopRight,
        (double) bound.width - border,
        rightY - fontHeight + GuiUtils.getScaleLength(5));
  }

  /**
   * The mark of a cell of a hanging protocol, under the top trailing corner, only when it does not
   * show what the protocol looks for (second choice, shown twice, no series, changed by the user);
   * for a cell showing a prior, a colored strip along the top edge and the rank, date and interval
   * of the prior below.
   *
   * @return the line of the mark, null when there is nothing to tell
   */
  private TextLine addHangingIndicator(
      Graphics2D g2, Rectangle bound, MediaSeriesGroup study, List<TextLine> lines) {
    Optional<HangingCell> cell = hangingCell();
    if (cell.isEmpty()) {
      return null;
    }
    TextLine mark = null;
    Match match = cell.get().plan().match();
    if (HangingWords.needsAttention(match)) {
      String text =
          "\u25CF " // NON-NLS
              + Messages.getString(
                  "InfoLayer.hp." + match.name().toLowerCase(Locale.ROOT)); // NON-NLS
      Color color =
          switch (match) {
            case EMPTY -> IconColor.ACTIONS_RED.color;
            case CORRECTED -> Color.WHITE;
            default -> IconColor.ACTIONS_YELLOW.color;
          };
      mark = new TextLine(color, text);
      lines.add(mark);
    }

    PriorMarker.ofCell(cell.get().applied(), study, cell.get().plan())
        .ifPresent(
            prior -> {
              paintPriorStrip(g2, bound);
              lines.add(priorLine(prior));
            });
    return mark;
  }

  /** The mark tells why in its tooltip and opens the <i>why</i> panel on a click. */
  private void paintHangingMark(Graphics2D g2, int width, Rectangle bound, float y, TextLine line) {
    FontMetrics metrics = g2.getFontMetrics();
    String text = InfoDetail.shorten(metrics, line.forms()[0], width);
    // painted often: the features of the series, long to read, say nothing more of such a cell
    String why = HangingWords.explain(hangingCell().orElseThrow().plan(), null);
    paintInfoValue(
        g2,
        HANGING,
        text,
        0,
        text.length(),
        bound.width - (float) metrics.stringWidth(text) - border,
        y,
        line.color(),
        editable() ? (invoker, px, py) -> HangingProtocolBar.showWhy() : null,
        "<html>" + GuiUtils.escapeHtml(why).replace("\n", "<br>") + "</html>"); // NON-NLS
  }

  /** The lines the hanging protocol adds: the mark and the prior. */
  private int hangingRows() {
    return hangingCell()
        .map(
            c ->
                (HangingWords.needsAttention(c.plan().match()) ? 1 : 0)
                    + (c.plan().isPrior() ? 1 : 0))
        .orElse(0);
  }

  /** The color that tells a prior from the current study, in the strip and the text. */
  private static final Color PRIOR_COLOR = IconColor.ACTIONS_YELLOW.color;

  private static TextLine priorLine(PriorMarker prior) {
    String separator = " \u00B7 "; // NON-NLS
    String rank = priorRank(prior);
    String interval = priorInterval(prior);
    return new TextLine(
        PRIOR_COLOR,
        rank + separator + TagUtil.formatDateTime(prior.date()) + separator + interval,
        rank + separator + interval,
        rank);
  }

  private static void paintPriorStrip(Graphics2D g2, Rectangle bound) {
    Color old = g2.getColor();
    g2.setColor(PRIOR_COLOR);
    g2.fillRect(0, 0, bound.width, GuiUtils.getScaleLength(4));
    g2.setColor(old);
  }

  private static String priorRank(PriorMarker prior) {
    return prior.rank() > 0
        ? Messages.format("InfoLayer.hp.prior.rank", prior.rank()) // NON-NLS
        : Messages.getString("InfoLayer.hp.prior"); // NON-NLS
  }

  private static String priorInterval(PriorMarker prior) {
    PriorMarker.Interval interval = prior.interval();
    return Messages.format("InfoLayer.hp.earlier." + interval.unit(), interval.count()); // NON-NLS
  }

  /** The cell of a hanging protocol this view shows. */
  private record HangingCell(HangingPlanApplier.Applied applied, CellPlan plan) {}

  private Optional<HangingCell> hangingCell() {
    @SuppressWarnings("unchecked")
    ImageViewerPlugin<DicomImageElement> container =
        (ImageViewerPlugin<DicomImageElement>)
            javax.swing.SwingUtilities.getAncestorOfClass(
                ImageViewerPlugin.class, view2DPane.getJComponent());
    if (container == null) {
      return Optional.empty();
    }
    return ActiveHanging.of(container)
        .flatMap(
            applied ->
                applied
                    .cellAt(container, container.cellPositionOf(view2DPane))
                    .map(plan -> new HangingCell(applied, plan)));
  }

  /** The baseline of the first line of the top trailing corner: below what a view draws there. */
  protected float topTrailingStart(Graphics2D g2, Rectangle bound, int fontHeight) {
    return fontHeight;
  }

  private float paintBottomRightCorner(
      Graphics2D g2,
      Corners corners,
      DicomImageElement image,
      Rectangle bound,
      int fontHeight,
      boolean all) {
    float drawY = bound.height - border - GuiUtils.getScaleLength(1.5f);
    List<String> lines = corners.lines(CornerDisplay.BOTTOM_RIGHT, all);
    if (!all) {
      Series series = (Series) view2DPane.getSeries();
      String side =
          sideText(
              getParent(series, DicomModel.patient),
              getParent(series, DicomModel.study),
              series,
              image);
      lines = side.isEmpty() ? List.of() : List.of(side);
    }
    for (String text : lines.reversed()) {
      paintFitted(
          g2,
          trailingWidth(g2, bound, drawY),
          false,
          bound,
          drawY,
          new TextLine(Color.WHITE, text));
      drawY -= fontHeight;
    }
    if (all) {
      drawY -= 5;
      drawSeriesInMemoryState(g2, view2DPane.getSeries(), bound.width - border, (int) drawY);
    }
    return drawY;
  }

  private String getFormattedTag(
      TagView tagView,
      MediaSeriesGroup patient,
      MediaSeriesGroup study,
      Series series,
      DicomImageElement image) {
    String text = tagView.resolveText(t -> getTagValue(t, patient, study, series, image), series);
    return StringUtil.hasText(text) ? text : null;
  }

  /** The last line of the bottom leading corner and the orientation labels. */
  protected void paintBottomLeftAnnotations(
      Graphics2D g2,
      DicomImageElement image,
      Series series,
      Rectangle bound,
      FontMetrics fontMetrics,
      int fontHeight,
      int midFontHeight,
      float midX,
      float midY,
      Modality mod) {
    Integer columns = TagD.getTagValue(image, Tag.Columns, Integer.class);
    Integer rows = TagD.getTagValue(image, Tag.Rows, Integer.class);
    StringBuilder orientation = new StringBuilder(mod.name());

    if (rows != null && columns != null) {
      orientation.append(" (").append(columns).append("x").append(rows).append(")");
    }

    OrientationInfo orientInfo = getOrientationInfo(image, series);
    int planStart = -1;
    int planEnd = -1;

    if (orientInfo != null) {
      paintOrientationLabels(g2, orientInfo, midX, midY, fontHeight, fontHeight);
      if (orientInfo.plan() != null) {
        orientation.append(" - ");
        planStart = orientation.length();
        orientation.append(orientInfo.plan());
        planEnd = orientation.length();
      }
      orientation.append(StringUtil.SPACE);
    }

    float offsetY = bound.height - border - GuiUtils.getScaleLength(1.5f);
    // The plane of an MPR view is fixed: only a stack and its reformats can switch it
    if (planStart >= 0 && editable() && !(view2DPane instanceof MprView)) {
      paintInfoValue(
          g2,
          InfoValueEditors.PLANE,
          orientation.toString(),
          planStart,
          planEnd,
          border,
          offsetY,
          Color.WHITE,
          InfoValueEditors.plane(liveView()),
          Messages.getString("InfoValue.edit_plane"));
    } else {
      paintText(g2, orientation.toString(), border, offsetY, Color.WHITE);
    }

    if (orientInfo != null && orientInfo.plan() != null && view2DPane instanceof MprView) {
      paintPlanIndicator(
          g2, orientInfo.plan(), orientation.toString(), bound, fontMetrics, midFontHeight);
    }
  }

  private OrientationInfo getOrientationInfo(DicomImageElement image, Series series) {
    boolean quadruped =
        "QUADRUPED"
            .equalsIgnoreCase(
                TagD.getTagValue(series, Tag.AnatomicalOrientationType, String.class));

    Vector3d vr = ImageOrientation.getRowImagePosition(image);
    Vector3d vc = ImageOrientation.getColumnImagePosition(image);

    if (getDisplayPreferences(LayerItem.IMAGE_ORIENTATION)) {
      if (vr != null && vc != null) {
        return buildOrientationFromVectors(vr, vc, quadruped);
      } else {
        return buildOrientationFromPatientOrientation(image, quadruped);
      }
    }
    return null;
  }

  private OrientationInfo buildOrientationFromVectors(Vector3d vr, Vector3d vc, boolean quadruped) {
    Plan plan = ImageOrientation.getPlan(vr, vc);
    Integer rotationAngle = (Integer) view2DPane.getActionValue(ActionW.ROTATION.cmd());

    if (rotationAngle != null && rotationAngle != 0) {
      applyRotation(vr, vc, rotationAngle);
    } else {
      vr.negate();
      vc.negate();
    }

    if (LangUtil.nullToFalse((Boolean) view2DPane.getActionValue(ActionW.FLIP.cmd()))) {
      vr.negate();
    }

    String colLeft = ImageOrientation.getOrientation(vr, quadruped);
    String rowTop = ImageOrientation.getOrientation(vc, quadruped);

    return new OrientationInfo(plan, colLeft, rowTop);
  }

  private void applyRotation(Vector3d vr, Vector3d vc, int angle) {
    double rad = Math.toRadians(angle);
    Vector3d normal = VectorUtils.computeNormalOfSurface(vr, vc);
    vr.negate();
    vr.rotateAxis(-rad, normal.x, normal.y, normal.z);
    vc.negate();
    vc.rotateAxis(-rad, normal.x, normal.y, normal.z);
  }

  private OrientationInfo buildOrientationFromPatientOrientation(
      DicomImageElement image, boolean quadruped) {
    String[] po = TagD.getTagValue(image, Tag.PatientOrientation, String[].class);
    Integer rotationAngle = (Integer) view2DPane.getActionValue(ActionW.ROTATION.cmd());

    if (po != null && po.length == 2 && (rotationAngle == null || rotationAngle == 0)) {
      String colLeft = getColumnLeftOrientation(po[0], quadruped);
      String rowTop = getRowTopOrientation(po[1], quadruped);
      return new OrientationInfo(null, colLeft, rowTop);
    }
    return null;
  }

  private String getColumnLeftOrientation(String orientation, boolean quadruped) {
    if (LangUtil.nullToFalse((Boolean) view2DPane.getActionValue(ActionW.FLIP.cmd()))) {
      return orientation;
    }
    StringBuilder buf = new StringBuilder();
    for (String s : orientation.split("(?=\\p{Upper})")) {
      buf.append(ImageOrientation.getImageOrientationOpposite(s, quadruped));
    }
    return buf.toString();
  }

  private String getRowTopOrientation(String orientation, boolean quadruped) {
    StringBuilder buf = new StringBuilder();
    for (String s : orientation.split("(?=\\p{Upper})")) {
      buf.append(ImageOrientation.getImageOrientationOpposite(s, quadruped));
    }
    return buf.toString();
  }

  private void paintOrientationLabels(
      Graphics2D g2, OrientationInfo info, float midX, float midY, float topLine, int fontHeight) {
    if (info.colLeft() == null || info.rowTop() == null) {
      return;
    }

    String[] left = info.colLeft().split(StringUtil.SPACE);
    String[] top = info.rowTop().split(StringUtil.SPACE);

    Font oldFont = g2.getFont();
    Font bigFont = oldFont.deriveFont(oldFont.getSize() + 5.0f);
    g2.setFont(bigFont);

    Map<TextAttribute, Object> subscriptAttr =
        Map.of(TextAttribute.SUPERSCRIPT, TextAttribute.SUPERSCRIPT_SUB);

    paintTopOrientation(g2, top, midX, topLine, bigFont, subscriptAttr);
    paintLeftOrientation(g2, left, midY, fontHeight, bigFont, subscriptAttr);

    g2.setFont(oldFont);
  }

  private void paintTopOrientation(
      Graphics2D g2,
      String[] top,
      float midX,
      float topLine,
      Font bigFont,
      Map<TextAttribute, Object> subscriptAttr) {
    String bigLetter = top.length > 0 && !top[0].isEmpty() ? top[0] : StringUtil.SPACE;
    int shiftX = g2.getFontMetrics().stringWidth(bigLetter);
    float shiftY = topLine + GuiUtils.getScaleLength(5);
    FontTools.paintColorFontOutline(g2, bigLetter, midX - shiftX, shiftY, highlight);

    if (top.length > 1) {
      g2.setFont(bigFont.deriveFont(subscriptAttr));
      FontTools.paintColorFontOutline(
          g2, String.join("-", Arrays.copyOfRange(top, 1, top.length)), midX, shiftY, highlight);
      g2.setFont(bigFont);
    }
  }

  private void paintLeftOrientation(
      Graphics2D g2,
      String[] left,
      float midY,
      int fontHeight,
      Font bigFont,
      Map<TextAttribute, Object> subscriptAttr) {
    String bigLetter = left.length > 0 && !left[0].isEmpty() ? left[0] : StringUtil.SPACE;
    FontTools.paintColorFontOutline(
        g2, bigLetter, (float) (border + thickLength), midY + fontHeight / 2.0f, highlight);

    if (left.length > 1) {
      int shiftX = g2.getFontMetrics().stringWidth(bigLetter);
      g2.setFont(bigFont.deriveFont(subscriptAttr));
      FontTools.paintColorFontOutline(
          g2,
          String.join("-", Arrays.copyOfRange(left, 1, left.length)),
          (float) (border + thickLength + shiftX),
          midY + fontHeight / 2.0f,
          highlight);
    }
  }

  private void paintPlanIndicator(
      Graphics2D g2,
      Plan plan,
      String orientationText,
      Rectangle bound,
      FontMetrics fontMetrics,
      int midFontHeight) {
    Color planColor =
        switch (plan) {
          case AXIAL -> Biped.F.getColor();
          case CORONAL -> Biped.A.getColor();
          case SAGITTAL -> Biped.L.getColor();
          default -> null;
        };

    if (planColor != null) {
      int shiftX = g2.getFontMetrics().stringWidth(orientationText);
      g2.setColor(planColor);
      int size = midFontHeight - fontMetrics.getDescent();
      int shiftY = bound.height - border - size;
      g2.fillRect(border + shiftX, shiftY, size - 1, size - 1);
      // the square ends the line
      textAreas.add(new Rectangle(border, shiftY, shiftX + size, size));
    }
  }

  public static MediaSeriesGroup getParent(
      MediaSeries<DicomImageElement> series, TreeModelNode node) {
    if (series != null) {
      Object tagValue = series.getTagValue(TagW.ExplorerModel);
      if (tagValue instanceof DicomModel model) {
        return model.getParent(series, node);
      }
    }
    return null;
  }

  public static void paintNotReadable(
      Graphics2D g2, DicomImageElement image, float midX, float midY, float fontHeight) {
    String message = Messages.getString("InfoLayer.msg_not_read");
    float y = midY;
    FontTools.paintColorFontOutline(
        g2,
        message,
        midX - g2.getFontMetrics().stringWidth(message) / 2.0F,
        y,
        IconColor.ACTIONS_RED.getColor());

    if (image != null) {
      y = paintTransferSyntax(g2, image, midX, y, fontHeight);
      paintReaderDescription(g2, image, midX, y, fontHeight);
    }
  }

  private static float paintTransferSyntax(
      Graphics2D g2, DicomImageElement image, float midX, float y, float fontHeight) {
    String tsuid = TagD.getTagValue(image, Tag.TransferSyntaxUID, String.class);
    if (StringUtil.hasText(tsuid)) {
      tsuid = Bundles.labeled(Messages.getString("InfoLayer.tsuid"), tsuid);
      y += fontHeight;
      FontTools.paintColorFontOutline(
          g2,
          tsuid,
          midX - g2.getFontMetrics().stringWidth(tsuid) / 2.0F,
          y,
          IconColor.ACTIONS_RED.getColor());
    }
    return y;
  }

  private static void paintReaderDescription(
      Graphics2D g2, DicomImageElement image, float midX, float y, float fontHeight) {
    String[] desc = image.getMediaReader().getReaderDescription();
    if (desc != null) {
      for (String str : desc) {
        if (StringUtil.hasText(str)) {
          y += fontHeight;
          FontTools.paintColorFontOutline(
              g2,
              str,
              midX - g2.getFontMetrics().stringWidth(str) / 2F,
              y,
              IconColor.ACTIONS_RED.getColor());
        }
      }
    }
  }

  /** The mark of a lossy image, whose place is kept. */
  protected float paintLossyImage(
      Graphics2D g2, DicomImageElement image, float drawY, int fontHeight) {
    float next = checkAndPaintLossyImage(g2, image, drawY, fontHeight, border);
    if (next != drawY) {
      addTextArea(g2, buildLossyCompressionInfo(image), border, drawY);
    }
    return next;
  }

  public static float checkAndPaintLossyImage(
      Graphics2D g2d, TagReadable taggable, float drawY, float fontHeight, int border) {
    if ("01".equals(TagD.getTagValue(taggable, Tag.LossyImageCompression))) {
      String lossyInfo = buildLossyCompressionInfo(taggable);
      FontTools.paintColorFontOutline(
          g2d, lossyInfo, border, drawY, IconColor.ACTIONS_RED.getColor());
      return drawY - fontHeight;
    }
    return drawY;
  }

  private static String buildLossyCompressionInfo(TagReadable taggable) {
    double[] rates = TagD.getTagValue(taggable, Tag.LossyImageCompressionRatio, double[].class);
    StringBuilder buf = new StringBuilder();

    if (rates != null && rates.length > 0) {
      for (int i = 0; i < rates.length; i++) {
        if (i > 0) {
          buf.append(",");
        }
        buf.append(" [").append(Math.round(rates[i])).append(":1]");
      }
    } else {
      String val = TagD.getTagValue(taggable, Tag.DerivationDescription, String.class);
      if (val != null) {
        buf.append(StringUtil.getTruncatedString(val, 25, Suffix.THREE_PTS));
      }
    }
    String label = Messages.getString("InfoLayer.lossy");
    return buf.isEmpty() ? label : Bundles.labeled(label, buf.toString());
  }

  private void drawSeriesInMemoryState(
      Graphics2D g2d, MediaSeries<DicomImageElement> series, int x, int y) {
    if (getDisplayPreferences(LayerItem.PRELOADING_BAR)
        && series instanceof DicomSeries dicomSeries) {
      boolean[] list = dicomSeries.getImageInMemoryList();
      int maxLength = GuiUtils.getScaleLength(120);
      int height = GuiUtils.getScaleLength(5);
      int length = Math.min(list.length, maxLength);
      x -= length;

      preloadingProgressBound.setBounds(x - 1, y - 1, length + 1, height + 1);
      g2d.fillRect(x, y, length, height);
      g2d.setPaint(Color.BLACK);
      g2d.draw(preloadingProgressBound);

      double factorResize = list.length > maxLength ? (double) maxLength / list.length : 1;
      for (int i = 0; i < list.length; i++) {
        if (!list[i]) {
          int val = x + (int) (i * factorResize);
          g2d.fillRect(x, y, val, height);
        }
      }
    }
  }

  private Object getTagValue(
      TagW tag,
      MediaSeriesGroup patient,
      MediaSeriesGroup study,
      MediaSeries<DicomImageElement> series,
      ImageElement image) {
    if (image.containTagKey(tag)) {
      return image.getTagValue(tag);
    }
    if (series.containTagKey(tag)) {
      return series.getTagValue(tag);
    }
    if (study != null && study.containTagKey(tag)) {
      return study.getTagValue(tag);
    }
    if (patient != null && patient.containTagKey(tag)) {
      return patient.getTagValue(tag);
    }
    return null;
  }

  private record OrientationInfo(Plan plan, String colLeft, String rowTop) {}
}
