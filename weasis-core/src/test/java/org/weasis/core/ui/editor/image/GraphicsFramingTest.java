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

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.awt.Shape;
import java.awt.geom.Line2D;
import java.awt.geom.Rectangle2D;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.weasis.core.ui.model.graphic.Graphic;

class GraphicsFramingTest {

  @Test
  void the_scale_changes_only_when_the_graphics_cannot_be_seen_at_it() {
    assertAll(
        () -> assertEquals(0.5, GraphicsFraming.scale(100, 60, 800, 600, 0.5), "seen as it is"),
        () -> assertEquals(3.0, GraphicsFraming.scale(5, 5, 800, 600, 3.0), "already enlarged"),
        () -> assertEquals(0.45, GraphicsFraming.scale(400, 600, 800, 600, 0.5), 1e-9, "too tall"),
        () -> assertEquals(1.0, GraphicsFraming.scale(0, 0, 800, 600, 0.01), "a point"),
        () -> assertEquals(1.0, GraphicsFraming.scale(20, 0, 800, 600, 0.5), "not above 1:1"),
        () ->
            assertEquals(
                0.1, GraphicsFraming.scale(20, 10, 600, 600, 0.01), 1e-9, "a third of the view"));
  }

  @Test
  void the_area_covers_every_shape_even_a_flat_one() {
    Graphic level = graphic(new Line2D.Double(10, 20, 30, 20));
    Graphic upright = graphic(new Line2D.Double(50, 5, 50, 15));
    assertAll(
        () ->
            assertEquals(
                new Rectangle2D.Double(10, 5, 40, 15),
                GraphicsFraming.boundsOf(List.of(level, upright, graphic(null)))),
        () -> assertNull(GraphicsFraming.boundsOf(List.of(graphic(null)))),
        () -> assertNull(GraphicsFraming.boundsOf(List.of())));
  }

  private static Graphic graphic(Shape shape) {
    Graphic graphic = mock(Graphic.class);
    when(graphic.getShape()).thenReturn(shape);
    return graphic;
  }
}
