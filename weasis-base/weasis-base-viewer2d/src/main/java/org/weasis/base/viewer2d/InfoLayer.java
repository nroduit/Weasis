/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.base.viewer2d;

import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.util.Map;
import java.util.Optional;
import org.weasis.core.api.gui.util.ActionW;
import org.weasis.core.api.gui.util.DecFormatter;
import org.weasis.core.api.gui.util.Filter;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.gui.util.GuiUtils.IconColor;
import org.weasis.core.api.image.OpManager;
import org.weasis.core.api.image.WindowOp;
import org.weasis.core.api.media.data.ImageElement;
import org.weasis.core.api.util.Bundles;
import org.weasis.core.api.util.FontTools;
import org.weasis.core.ui.editor.image.ViewCanvas;
import org.weasis.core.ui.model.layer.AbstractInfoLayer;
import org.weasis.core.ui.model.layer.LayerAnnotation;
import org.weasis.core.ui.model.layer.LayerItem;
import org.weasis.core.util.StringUtil;
import org.weasis.opencv.data.PlanarImage;

/**
 * The Class InfoLayer.
 *
 * @author Nicolas Roduit
 */
public class InfoLayer extends AbstractInfoLayer<ImageElement> {

  public InfoLayer(ViewCanvas<ImageElement> view2DPane) {
    this(view2DPane, true);
  }

  public InfoLayer(ViewCanvas<ImageElement> view2DPane, boolean useGlobalPreferences) {
    super(view2DPane, useGlobalPreferences);
    displayPreferences.put(LayerItem.ANNOTATIONS, true);
    displayPreferences.put(LayerItem.IMAGE_ORIENTATION, true);
    displayPreferences.put(LayerItem.SCALE, true);
    displayPreferences.put(LayerItem.LUT, false);
    displayPreferences.put(LayerItem.PIXEL, true);
    displayPreferences.put(LayerItem.WINDOW_LEVEL, true);
    displayPreferences.put(LayerItem.ZOOM, true);
    displayPreferences.put(LayerItem.ROTATION, false);
    displayPreferences.put(LayerItem.FRAME, true);
  }

  /** A pixel line of the usual length, whose width is kept free beside the scale. */
  private static final String PIXEL_SAMPLE = "Pixel: 000 000 000 - (00000,00000)"; // NON-NLS

  @Override
  public LayerAnnotation<ImageElement> getLayerCopy(
      ViewCanvas<ImageElement> view2dPane, boolean useGlobalPreferences) {
    InfoLayer layer = new InfoLayer(view2DPane, useGlobalPreferences);
    Map<LayerItem, Boolean> prefMap = layer.displayPreferences;
    setLayerValue(prefMap, LayerItem.ANNOTATIONS);
    setLayerValue(prefMap, LayerItem.SCALE);
    setLayerValue(prefMap, LayerItem.LUT);
    setLayerValue(prefMap, LayerItem.PIXEL);
    setLayerValue(prefMap, LayerItem.WINDOW_LEVEL);
    setLayerValue(prefMap, LayerItem.ZOOM);
    setLayerValue(prefMap, LayerItem.ROTATION);
    return layer;
  }

  @Override
  public void paint(Graphics2D g2) {
    ImageElement image = view2DPane.getImage();
    FontMetrics fontMetrics = g2.getFontMetrics();
    final Rectangle bound = view2DPane.getJComponent().getBounds();
    int minSize = fontMetrics.stringWidth(Messages.getString("InfoLayer.error_msg")) * 3;
    if (!visible || image == null || !fitsMinimumSize(bound, minSize, minSize)) {
      return;
    }

    Object[] oldRenderingHints =
        GuiUtils.setRenderingHints(g2, true, false, view2DPane.requiredTextAntialiasing());

    OpManager disOp = view2DPane.getDisplayOpManager();
    float midX = bound.width / 2f;
    float midY = bound.height / 2f;
    final int fontHeight = fontMetrics.getHeight();
    final int midFontHeight = fontHeight - fontMetrics.getDescent();

    g2.setPaint(color);

    float drawY = bound.height - border - GuiUtils.getScaleLength(1.5f); // -1.5 for outline

    if (!image.isReadable()) {
      String message = Messages.getString("InfoLayer.error_msg");
      float y = midY;
      FontTools.paintColorFontOutline(
          g2,
          message,
          midX - g2.getFontMetrics().stringWidth(message) / 2.0F,
          y,
          IconColor.ACTIONS_RED.getColor());
      String[] desc = image.getMediaReader().getReaderDescription();
      if (desc != null) {
        for (String str : desc) {
          if (StringUtil.hasText(str)) {
            y += fontHeight;
            FontTools.paintColorFontOutline(
                g2,
                str,
                midX - g2.getFontMetrics().stringWidth(str) / 2.0F,
                y,
                IconColor.ACTIONS_RED.getColor());
          }
        }
      }
    }

    if (image.isReadable() && getDisplayPreferences(LayerItem.LUT)) {
      drawLUT(g2, bound, midFontHeight);
    }

    if (getDisplayPreferences(LayerItem.PIXEL)) {
      String str = pixelText(Messages.getString("InfoLayer.pix"));
      FontTools.paintFontOutline(g2, str, border, drawY);
      drawY -= fontHeight;
      pixelInfoBound.setBounds(
          border,
          (int) drawY + fontMetrics.getDescent(),
          fontMetrics.stringWidth(str) + GuiUtils.getScaleLength(2),
          fontHeight);
    }
    if (getDisplayPreferences(LayerItem.WINDOW_LEVEL)) {
      StringBuilder sb = new StringBuilder();
      Optional<Number> window =
          disOp.getParamValue(WindowOp.OP_NAME, ActionW.WINDOW.cmd(), Number.class);
      Optional<Number> level =
          disOp.getParamValue(WindowOp.OP_NAME, ActionW.LEVEL.cmd(), Number.class);
      if (window.isPresent() && level.isPresent()) {
        sb.append(
            Bundles.labeled(
                ActionW.WINLEVEL.getTitle(),
                DecFormatter.windowLevel(window.get())
                    + "/"
                    + DecFormatter.windowLevel(level.get())));
      }
      FontTools.paintFontOutline(g2, sb.toString(), border, drawY);
      drawY -= fontHeight;
    }
    if (getDisplayPreferences(LayerItem.ZOOM)) {
      FontTools.paintFontOutline(
          g2,
          Bundles.labeled(
              Messages.common("zoom"),
              DecFormatter.percentTwoDecimal(view2DPane.getViewModel().getViewScale())),
          border,
          drawY);
      drawY -= fontHeight;
    }
    if (getDisplayPreferences(LayerItem.ROTATION)) {
      FontTools.paintFontOutline(
          g2,
          Bundles.labeled(
              Messages.getString("InfoLayer.angle"),
              view2DPane.getActionValue(ActionW.ROTATION.cmd()) + " °"),
          border,
          drawY);
      drawY -= fontHeight;
    }

    if (getDisplayPreferences(LayerItem.FRAME)) {
      FontTools.paintFontOutline(
          g2,
          Bundles.labeled(
              Messages.getString("InfoLayer.frame"),
              (view2DPane.getFrameIndex() + 1)
                  + " / "
                  + view2DPane
                      .getSeries()
                      .size(
                          (Filter<ImageElement>)
                              view2DPane.getActionValue(ActionW.FILTERED_SERIES.cmd()))),
          border,
          drawY);
      drawY -= fontHeight;
    }

    if (image.isReadable() && getDisplayPreferences(LayerItem.SCALE)) {
      PlanarImage source = image.getImage();
      if (source != null) {
        ImageProperties props =
            new ImageProperties(
                source.width(),
                source.height(),
                image.getPixelSize(),
                image.getRescaleX(),
                image.getRescaleY(),
                image.getPixelSpacingUnit(),
                image.getPixelSizeCalibrationDescription());
        int gap = fontHeight / 2;
        // A fixed width: the pixel line changes with the pointer, the scale must not follow it
        int start = border + fontMetrics.stringWidth(PIXEL_SAMPLE) + gap;
        int bottom = Math.round(drawY) + fontMetrics.getDescent();
        // Last, in the room the text leaves
        drawScale(
            g2,
            bound,
            fontHeight,
            props,
            new Rectangle(start, border, bound.width - border - start, bottom - gap - border));
      }
    }

    // if (getDisplayPreferences(ANNOTATIONS)) {
    // MediaSeries<ImageElement> series = view2DPane.getSeries();
    //
    // Boolean synchLink = (Boolean) view2DPane.getActionValue(ActionW.SYNCH_LINK.cmd());
    // String str = synchLink != null && synchLink ? "linked" : "unlinked";
    // paintFontOutline(g2, str, bound.width - g2.getFontMetrics().stringWidth(str) - border,
    // drawY);
    //
    // }

    GuiUtils.resetRenderingHints(g2, oldRenderingHints);
  }
}
