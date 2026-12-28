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

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.awt.geom.Point2D;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.image.measure.PlaneGeometry;
import org.weasis.core.api.media.data.ImageElement;
import org.weasis.core.ui.editor.image.ViewCanvas;
import org.weasis.core.ui.model.GraphicModel;
import org.weasis.core.ui.model.graphic.imp.line.LineGraphic;
import org.weasis.core.ui.model.imp.XmlGraphicModel;
import org.weasis.core.ui.model.layer.GraphicLayer;
import org.weasis.core.ui.model.layer.LayerType;
import org.weasis.core.ui.model.layer.imp.DefaultLayer;
import org.weasis.core.ui.serialize.XmlSerializer;

@DisplayNameGeneration(ReplaceUnderscores.class)
class SpatialOverlaysTest {

  private final GraphicModel model = new XmlGraphicModel();
  private final ViewCanvas<ImageElement> view = mock();
  private final ImageElement image = mock();

  private record Provider(String layerName, boolean isEditable, List<Graphic> content)
      implements SpatialOverlayProvider {
    @Override
    public List<Graphic> graphicsOn(ViewCanvas<?> view, PlaneGeometry plane) {
      return content;
    }
  }

  @BeforeEach
  void show_an_image_with_a_position() {
    PlaneGeometry plane = mock();
    when(image.getPlaneGeometry()).thenReturn(plane);
    when(view.getImage()).thenReturn(image);
    when(view.getGraphicManager()).thenReturn(model);
  }

  private static LineGraphic line(double y) {
    LineGraphic line = new LineGraphic();
    line.setPts(new ArrayList<>(List.of(new Point2D.Double(0, y), new Point2D.Double(10, y))));
    return line;
  }

  private GraphicLayer layer(String name) {
    return model.getLayers().stream()
        .filter(l -> name.equals(l.getName()))
        .findFirst()
        .orElseThrow();
  }

  @Test
  void overlays_are_built_again_and_leave_the_drawings_of_the_user() {
    LineGraphic mine = line(5);
    mine.setLayer(new DefaultLayer(LayerType.MEASURE));
    model.addGraphic(mine);
    LineGraphic first = line(1);
    LineGraphic second = line(2);

    SpatialOverlays.apply(view, List.of(new Provider("a", false, List.of(first))));
    SpatialOverlays.apply(view, List.of(new Provider("a", false, List.of(second))));

    assertEquals(List.of(mine, second), model.getModels());
  }

  @Test
  void only_an_editable_overlay_can_be_selected() {
    SpatialOverlays.apply(
        view,
        List.of(
            new Provider("fixed", false, List.of(line(1))),
            new Provider("editable", true, List.of(line(2)))));
    assertAll(
        () -> assertTrue(layer("fixed").getLocked()),
        () -> assertFalse(layer("fixed").getSelectable()),
        () -> assertFalse(layer("editable").getLocked()),
        () -> assertTrue(layer("editable").getSelectable()));
  }

  @Test
  void a_failing_provider_costs_only_its_own_overlay() {
    SpatialOverlayProvider failing =
        new SpatialOverlayProvider() {
          @Override
          public String layerName() {
            return "failing";
          }

          @Override
          public List<Graphic> graphicsOn(ViewCanvas<?> view, PlaneGeometry plane) {
            throw new IllegalStateException("expected by the test");
          }
        };
    LineGraphic shown = line(1);
    SpatialOverlays.apply(view, List.of(failing, new Provider("ok", false, List.of(shown))));
    assertEquals(List.of(shown), model.getModels());
  }

  @Test
  void an_image_without_position_shows_no_overlay() {
    Provider provider = new Provider("a", false, List.of(line(1)));
    SpatialOverlays.apply(view, List.of(provider));
    when(image.getPlaneGeometry()).thenReturn(null);
    SpatialOverlays.apply(view, List.of(provider));
    assertTrue(model.getModels().isEmpty());
  }

  @Test
  void overlays_are_not_saved_with_the_image() throws Exception {
    SpatialOverlays.apply(view, List.of(new Provider("overlay", true, List.of(line(1)))));
    assertFalse(XmlSerializer.toXml(model).contains("<line "));
  }
}
