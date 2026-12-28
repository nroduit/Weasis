/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.editor.image;

import java.awt.Shape;
import java.awt.geom.Rectangle2D;
import java.util.Collection;
import org.weasis.core.ui.model.graphic.Graphic;

/**
 * How a view goes to some graphics: it keeps its scale when they can be seen at it, else it takes
 * the one that shows them with what is around them.
 */
final class GraphicsFraming {

  /** Under this size on the screen, in view pixels, a graphic is a dot nobody finds. */
  static final double MIN_SIZE = 24;

  /** Part of the view the graphics take once the view has zoomed in on them. */
  static final double ZOOM_IN_PART = 1.0 / 3.0;

  /** Part of the view the graphics may take at most. */
  static final double MAX_PART = 0.9;

  private GraphicsFraming() {}

  /** The area the shapes of the graphics cover, in image coordinates; null when none has one. */
  static Rectangle2D boundsOf(Collection<? extends Graphic> graphics) {
    Rectangle2D bounds = null;
    for (Graphic graphic : graphics) {
      Shape shape = graphic.getShape();
      if (shape == null) {
        continue;
      }
      Rectangle2D b = shape.getBounds2D();
      if (bounds == null) {
        bounds = (Rectangle2D) b.clone();
      } else {
        // Not 'add' on an empty union: a point or a straight line has an empty rectangle
        Rectangle2D.union(bounds, b, bounds);
      }
    }
    return bounds;
  }

  /**
   * The scale to show the graphics at.
   *
   * @param width the width of the graphics in the view at the current scale, in view pixels
   * @param height their height, idem
   * @param scale the current scale of the view
   * @return the current scale when it suits; zooming in stops at one image pixel per view pixel
   */
  static double scale(
      double width, double height, double viewWidth, double viewHeight, double scale) {
    double part = Math.max(width / viewWidth, height / viewHeight);
    if (part > MAX_PART) {
      return scale * MAX_PART / part;
    }
    if (Math.max(width, height) >= MIN_SIZE || scale >= 1.0) {
      return scale;
    }
    return part <= 0 ? 1.0 : Math.min(1.0, scale * ZOOM_IN_PART / part);
  }
}
