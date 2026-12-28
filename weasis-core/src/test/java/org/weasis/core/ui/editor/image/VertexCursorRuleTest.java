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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.geom.Point2D;
import java.util.List;
import javax.swing.JPanel;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.weasis.core.ui.model.graphic.imp.line.LineGraphic;
import org.weasis.core.ui.model.graphic.imp.line.PolylineGraphic;

/** When the pointer over a vertex announces its removal. */
@DisplayNameGeneration(ReplaceUnderscores.class)
class VertexCursorRuleTest {

  private static MouseEvent moved(int modifiers) {
    return new MouseEvent(new JPanel(), MouseEvent.MOUSE_MOVED, 0, modifiers, 5, 5, 0, false);
  }

  private static PolylineGraphic polyline(int points) throws Exception {
    PolylineGraphic graphic = new PolylineGraphic();
    graphic.buildGraphic(
        java.util.stream.IntStream.range(0, points)
            .mapToObj(i -> (Point2D) new Point2D.Double(i * 10.0, i % 2 * 10.0))
            .toList());
    return graphic;
  }

  @Test
  void alt_over_a_vertex_of_a_path_that_can_lose_one_announces_the_removal() throws Exception {
    assertTrue(GraphicMouseHandler.removesVertex(polyline(4), 1, moved(InputEvent.ALT_DOWN_MASK)));
  }

  @Test
  void without_alt_a_vertex_is_only_moved() throws Exception {
    assertFalse(GraphicMouseHandler.removesVertex(polyline(4), 1, moved(0)));
  }

  @Test
  void a_path_at_its_minimum_does_not_announce_a_removal_it_would_refuse() throws Exception {
    PolylineGraphic atMinimum = polyline(2);
    assertFalse(atMinimum.canRemoveHandlePoint(0));
    assertFalse(GraphicMouseHandler.removesVertex(atMinimum, 0, moved(InputEvent.ALT_DOWN_MASK)));
  }

  @Test
  void a_tool_with_a_fixed_number_of_points_never_announces_a_removal() throws Exception {
    LineGraphic line = new LineGraphic();
    line.buildGraphic(List.of(new Point2D.Double(0, 0), new Point2D.Double(30, 40)));
    assertFalse(GraphicMouseHandler.removesVertex(line, 0, moved(InputEvent.ALT_DOWN_MASK)));
  }
}
