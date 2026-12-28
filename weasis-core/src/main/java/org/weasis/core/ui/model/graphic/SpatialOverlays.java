/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.model.graphic;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.image.measure.PlaneGeometry;
import org.weasis.core.api.media.data.ImageElement;
import org.weasis.core.api.service.UICore;
import org.weasis.core.ui.editor.image.ImageViewerPlugin;
import org.weasis.core.ui.editor.image.ViewCanvas;
import org.weasis.core.ui.editor.image.ViewerPlugin;
import org.weasis.core.ui.model.AbstractGraphicModel;
import org.weasis.core.ui.model.GraphicModel;
import org.weasis.core.ui.model.layer.GraphicLayer;
import org.weasis.core.ui.model.layer.LayerType;
import org.weasis.core.ui.model.layer.imp.DefaultLayer;

/** Puts the graphics of the {@link SpatialOverlayProvider}s on the views. */
public final class SpatialOverlays {
  private static final Logger LOGGER = LoggerFactory.getLogger(SpatialOverlays.class);

  /** Above the drawings of the image and the overlays of the DICOM objects. */
  static final int LAYER_LEVEL = 320;

  private SpatialOverlays() {}

  /** Rebuilds the overlays of a view for the image it shows. */
  public static void apply(ViewCanvas<?> view) {
    UICore core = GuiUtils.getUICore();
    if (core != null && core.getPluginManager() != null) {
      apply(view, core.getPluginManager().getExtensions(SpatialOverlayProvider.class));
    }
  }

  static void apply(ViewCanvas<?> view, List<SpatialOverlayProvider> providers) {
    if (providers.isEmpty()) {
      return;
    }
    GraphicModel model = view.getGraphicManager();
    ImageElement image = view.getImage();
    PlaneGeometry plane = image == null ? null : image.getPlaneGeometry();
    for (SpatialOverlayProvider provider : providers) {
      String name = provider.layerName();
      List<Graphic> graphics = plane == null ? List.of() : graphicsOf(provider, view, plane);
      for (GraphicLayer layer : List.copyOf(model.getLayers())) {
        if (isOverlay(layer, name)) {
          model.deleteByLayer(layer);
        }
      }
      if (!graphics.isEmpty()) {
        GraphicLayer layer = newLayer(name, provider.isEditable());
        graphics.forEach(g -> AbstractGraphicModel.addGraphicToModel(view, layer, g));
      }
    }
  }

  /** Rebuilds the overlays of every open view, after what a provider shows has changed. */
  public static void refresh() {
    GuiExecutor.execute(
        () -> {
          for (ViewCanvas<?> view : openViews()) {
            if (view.getImage() != null) {
              apply(view);
              view.getJComponent().repaint();
            }
          }
        });
  }

  private static List<ViewCanvas<?>> openViews() {
    List<ViewCanvas<?>> views = new ArrayList<>();
    List<ViewerPlugin<?>> plugins = GuiUtils.getUICore().getViewerPlugins();
    synchronized (plugins) {
      for (ViewerPlugin<?> plugin : plugins) {
        if (plugin instanceof ImageViewerPlugin<?> viewer) {
          viewer.getImagePanels().stream().filter(Objects::nonNull).forEach(views::add);
        }
      }
    }
    return views;
  }

  /** A failing plugin costs its own overlay, never the display of the image. */
  private static List<Graphic> graphicsOf(
      SpatialOverlayProvider provider, ViewCanvas<?> view, PlaneGeometry plane) {
    try {
      return provider.graphicsOn(view, plane);
    } catch (RuntimeException e) {
      LOGGER.error("Overlay {} cannot be built", provider.layerName(), e);
      return List.of();
    }
  }

  private static GraphicLayer newLayer(String name, boolean editable) {
    GraphicLayer layer = new DefaultLayer(LayerType.ANNOTATION);
    layer.setName(name);
    layer.setSerializable(false);
    layer.setLocked(!editable);
    layer.setSelectable(editable);
    layer.setLevel(LAYER_LEVEL);
    return layer;
  }

  private static boolean isOverlay(GraphicLayer layer, String name) {
    return !Boolean.TRUE.equals(layer.getSerializable()) && name.equals(layer.getName());
  }
}
