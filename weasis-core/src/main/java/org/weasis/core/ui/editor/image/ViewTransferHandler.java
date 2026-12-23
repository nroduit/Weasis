/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.editor.image;

import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.image.BufferedImage;
import java.awt.image.RenderedImage;
import javax.swing.JComponent;
import javax.swing.TransferHandler;
import org.weasis.core.api.gui.model.ViewModel;
import org.weasis.core.api.gui.util.ActionW;
import org.weasis.core.api.media.data.ImageElement;
import org.weasis.core.ui.model.utils.imp.DefaultViewModel;
import org.weasis.opencv.op.ImageConversion;

/**
 * Copies a rendered view to the clipboard. Identity is masked by the {@link
 * org.weasis.core.api.media.data.IdentityMask} bound around the export, not by this handler.
 */
public class ViewTransferHandler extends TransferHandler implements Transferable {

  private static final DataFlavor[] flavors = {DataFlavor.imageFlavor};
  private final DisplayProfile profile;
  private Image image;

  public ViewTransferHandler() {
    this(null);
  }

  /** A clipboard content holding {@code image}, captured beforehand. */
  public static Transferable transferable(Image image) {
    ViewTransferHandler handler = new ViewTransferHandler();
    handler.image = image;
    return handler;
  }

  /** Copies views showing what {@code profile} selects, or as displayed when {@code null}. */
  public ViewTransferHandler(DisplayProfile profile) {
    this.profile = profile;
  }

  @Override
  public int getSourceActions(JComponent c) {
    return TransferHandler.COPY;
  }

  @Override
  public boolean canImport(JComponent comp, DataFlavor[] flavor) {
    return false;
  }

  @Override
  public Transferable createTransferable(JComponent comp) {
    // Clear
    image = null;

    if (comp instanceof DefaultView2d<?> view2DPane) {
      RenderedImage imgP = createComponentImage(view2DPane, profile);
      image = ImageConversion.convertRenderedImage(imgP);
      return this;
    }
    return null;
  }

  @Override
  public boolean importData(JComponent comp, Transferable t) {
    return false;
  }

  @Override
  public Object getTransferData(DataFlavor flavor) throws UnsupportedFlavorException {
    if (isDataFlavorSupported(flavor)) {
      return image;
    }
    throw new UnsupportedFlavorException(flavor);
  }

  @Override
  public DataFlavor[] getTransferDataFlavors() {
    return flavors;
  }

  @Override
  public boolean isDataFlavorSupported(DataFlavor flavor) {
    return flavor.equals(DataFlavor.imageFlavor);
  }

  /** Renders {@code canvas} off-screen; annotations follow the mask in force on this thread. */
  public static <E extends ImageElement> RenderedImage createComponentImage(
      DefaultView2d<E> canvas) {
    return createComponentImage(canvas, null);
  }

  /**
   * Renders {@code canvas} off-screen showing what {@code profile} selects, or what the view shows
   * when it is {@code null}; annotations follow the mask in force on this thread.
   */
  public static <E extends ImageElement> RenderedImage createComponentImage(
      DefaultView2d<E> canvas, DisplayProfile profile) {
    BufferedImage img =
        new BufferedImage(canvas.getWidth(), canvas.getHeight(), BufferedImage.TYPE_3BYTE_BGR);
    ExportImage<E> exportImage = new ExportImage<>(canvas, profile);
    try {
      exportImage.getInfoLayer().setBorder(3);
      Graphics2D g = img.createGraphics();
      if (g != null) {
        ViewModel originViewModel = canvas.getViewModel();
        ViewModel viewModel = exportImage.getViewModel();
        final Rectangle modelArea = exportImage.getImageBounds(exportImage.getImage());
        ((DefaultViewModel) viewModel)
            .adjustMinViewScaleFromImage(modelArea.width, modelArea.height);
        viewModel.setModelArea(originViewModel.getModelArea());
        viewModel.setModelOffset(
            originViewModel.getModelOffsetX(),
            originViewModel.getModelOffsetY(),
            originViewModel.getViewScale());
        exportImage.setBounds(canvas.getX(), canvas.getY(), canvas.getWidth(), canvas.getHeight());
        boolean wasBuffered = ExportImage.disableDoubleBuffering(exportImage);
        exportImage.zoom(originViewModel.getViewScale());
        exportImage.draw(g);
        ExportImage.restoreDoubleBuffering(exportImage, wasBuffered);
        g.dispose();
      }
    } finally {
      exportImage.disposeView();
    }
    return img;
  }

  /**
   * An image rendered at its own size: one output pixel per displayed image pixel, whatever the
   * size, zoom and pan of the view.
   *
   * @param corners the image corners (0,0), (w,0), (w,h), (0,h) in output pixels
   */
  public record ImageFrame( // NOSONAR carrier, never compared
      BufferedImage image, Point[] corners, Rectangle modelArea) {}

  /**
   * Renders the image of {@code canvas} at zoom 1 on a canvas of its own size, through the display
   * pipeline of the view (window/level, LUT, presentation state, redaction, rotation and flip) and
   * showing what {@code profile} selects. A rotation that is not a multiple of 90 degrees is
   * clipped to the frame. Annotations follow the mask in force on this thread.
   */
  public static <E extends ImageElement> ImageFrame createImageFrame(
      DefaultView2d<E> canvas, DisplayProfile profile) {
    ExportImage<E> exportImage = new ExportImage<>(canvas, profile);
    try {
      Rectangle modelArea = exportImage.getImageBounds(exportImage.getImage());
      Object angle = exportImage.getActionValue(ActionW.ROTATION.cmd());
      int rotation = angle instanceof Integer a ? Math.floorMod(a, 360) : 0;
      boolean swap = rotation == 90 || rotation == 270;
      int width = Math.max(1, swap ? modelArea.height : modelArea.width);
      int height = Math.max(1, swap ? modelArea.width : modelArea.height);
      BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_3BYTE_BGR);
      exportImage.getInfoLayer().setBorder(3);
      ViewModel viewModel = exportImage.getViewModel();
      ((DefaultViewModel) viewModel).adjustMinViewScaleFromImage(modelArea.width, modelArea.height);
      viewModel.setModelArea(modelArea);
      exportImage.setBounds(0, 0, width, height);
      viewModel.setModelOffset(0.0, 0.0, 1.0);
      Graphics2D g = img.createGraphics();
      Point[] corners;
      try {
        boolean wasBuffered = ExportImage.disableDoubleBuffering(exportImage);
        exportImage.zoom(1.0);
        exportImage.draw(g);
        ExportImage.restoreDoubleBuffering(exportImage, wasBuffered);
        corners =
            new Point[] {
              exportImage.getMouseCoordinatesFromImage(modelArea.getMinX(), modelArea.getMinY()),
              exportImage.getMouseCoordinatesFromImage(modelArea.getMaxX(), modelArea.getMinY()),
              exportImage.getMouseCoordinatesFromImage(modelArea.getMaxX(), modelArea.getMaxY()),
              exportImage.getMouseCoordinatesFromImage(modelArea.getMinX(), modelArea.getMaxY())
            };
      } finally {
        g.dispose();
      }
      return new ImageFrame(img, corners, modelArea);
    } finally {
      exportImage.disposeView();
    }
  }
}
