/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.model.utils.bean;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.awt.Color;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.io.StringReader;
import java.util.List;
import javax.swing.JPanel;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.opencv.core.Point3;
import org.weasis.core.api.gui.model.ViewModel;
import org.weasis.core.api.image.measure.PlaneGeometry;
import org.weasis.core.api.image.util.MeasurableLayer;
import org.weasis.core.ui.editor.image.ViewCanvas;
import org.weasis.core.ui.model.AbstractGraphicModel;
import org.weasis.core.ui.model.GraphicModel;
import org.weasis.core.ui.model.graphic.Graphic;
import org.weasis.core.ui.model.graphic.imp.line.PolylineGraphic;
import org.weasis.core.ui.model.imp.XmlGraphicModel;
import org.weasis.core.ui.model.layer.LayerType;
import org.weasis.core.ui.model.layer.imp.DefaultLayer;
import org.weasis.core.ui.model.utils.bean.GraphicClipboard.PasteMode;
import org.weasis.core.ui.serialize.XmlSerializer;

/** What a paste does to the graphic and to the model of the view it lands on. */
@DisplayNameGeneration(ReplaceUnderscores.class)
class GraphicPasteTest {

  /** An axial plane at z = 10 mm with 0.5 mm pixels. */
  private static final PlaneGeometry AXIAL =
      new PlaneGeometry() {
        @Override
        public String getFrameOfReferenceUID() {
          return "1.2.3"; // NON-NLS
        }

        @Override
        public Point3 getNormal() {
          return new Point3(0, 0, 1);
        }

        @Override
        public Point3 toPatient(Point2D p) {
          return new Point3(p.getX() * 0.5, p.getY() * 0.5, 10);
        }

        @Override
        public Point2D toImage(Point3 p) {
          return new Point2D.Double(p.x / 0.5, p.y / 0.5);
        }
      };

  private static PolylineGraphic line() throws Exception {
    PolylineGraphic graphic = new PolylineGraphic();
    graphic.buildGraphic(
        List.of(new Point2D.Double(0, 0), new Point2D.Double(10, 0), new Point2D.Double(10, 10)));
    return graphic;
  }

  /** A view of 512 x 512 with its own model; {@code geometry} null for an image without one. */
  private static ViewCanvas<?> view(GraphicModel model, PlaneGeometry geometry) {
    // what the pane of a real view does when a graphic asks to be removed
    model.addGraphicChangeHandler(
        event -> {
          if (Graphic.ACTION_REMOVE.equals(event.getPropertyName())
              && event.getNewValue() instanceof Graphic graphic) {
            model.removeGraphic(graphic);
          }
        });
    MeasurableLayer layer = mock(MeasurableLayer.class);
    when(layer.getPlaneGeometry()).thenReturn(geometry);
    ViewModel viewModel = mock(ViewModel.class);
    when(viewModel.getModelArea()).thenReturn(new Rectangle2D.Double(0, 0, 512, 512));
    ViewCanvas<?> view = mock(ViewCanvas.class);
    when(view.getMeasurableLayer()).thenReturn(layer);
    when(view.getGraphicManager()).thenReturn(model);
    when(view.getViewModel()).thenReturn(viewModel);
    when(view.getJComponent()).thenReturn(new JPanel());
    return view;
  }

  @Test
  void a_paste_gives_a_new_graphic_with_the_style_of_the_copied_one() throws Exception {
    PolylineGraphic original = line();
    original.setPaint(Color.MAGENTA);
    original.setLineThickness(3f);
    GraphicClipboard clipboard = new GraphicClipboard();
    clipboard.copy(List.of(original));
    GraphicModel model = new XmlGraphicModel();

    List<Graphic> pasted = clipboard.paste(view(model, AXIAL), PasteMode.IN_PLACE, null);

    Graphic graphic = pasted.getFirst();
    assertAll(
        () -> assertEquals(1, pasted.size()),
        () -> assertNotEquals(original.getUuid(), graphic.getUuid()),
        () -> assertEquals(Color.MAGENTA, graphic.getColorPaint()),
        () -> assertEquals(3f, graphic.getLineThickness()),
        () -> assertEquals(original.getPts(), graphic.getPts()),
        () -> assertEquals(List.of(graphic), model.getAllGraphics()),
        () -> assertEquals(List.of(graphic), model.getSelectedGraphics()));
  }

  @Test
  void pasting_twice_gives_two_graphics_and_leaves_the_clipboard_as_it_was() throws Exception {
    GraphicClipboard clipboard = new GraphicClipboard();
    clipboard.copy(List.of(line()));
    GraphicModel model = new XmlGraphicModel();
    ViewCanvas<?> view = view(model, AXIAL);

    Graphic first = clipboard.paste(view, PasteMode.IN_PLACE, null).getFirst();
    first.getPts().getFirst().setLocation(300, 300);
    Graphic second = clipboard.paste(view, PasteMode.IN_PLACE, null).getFirst();

    assertAll(
        () -> assertEquals(2, model.getAllGraphics().size()),
        () -> assertNotEquals(first.getUuid(), second.getUuid()),
        () -> assertEquals(new Point2D.Double(0, 0), second.getPts().getFirst()));
  }

  @Test
  void at_the_cursor_the_bounds_of_the_content_are_centered_on_it() throws Exception {
    GraphicClipboard clipboard = new GraphicClipboard();
    clipboard.copy(List.of(line()));

    List<Graphic> pasted =
        clipboard.paste(
            view(new XmlGraphicModel(), AXIAL), PasteMode.CURSOR, new Point2D.Double(105, 205));

    // the content spans 0..10 on both axes: its center goes from (5, 5) to the cursor
    assertEquals(
        List.of(
            new Point2D.Double(100, 200),
            new Point2D.Double(110, 200),
            new Point2D.Double(110, 210)),
        pasted.getFirst().getPts());
  }

  @Test
  void the_anchor_is_computed_on_the_plane_of_the_target() throws Exception {
    PolylineGraphic original = line();
    original.anchor(
        new PlaneGeometry() {
          @Override
          public String getFrameOfReferenceUID() {
            return "9.9.9"; // NON-NLS
          }

          @Override
          public Point3 getNormal() {
            return new Point3(0, 0, 1);
          }

          @Override
          public Point3 toPatient(Point2D p) {
            return new Point3(p.getX(), p.getY(), -50);
          }

          @Override
          public Point2D toImage(Point3 p) {
            return new Point2D.Double(p.x, p.y);
          }
        });
    GraphicClipboard clipboard = new GraphicClipboard();
    clipboard.copy(List.of(original));

    Graphic graphic =
        clipboard.paste(view(new XmlGraphicModel(), AXIAL), PasteMode.IN_PLACE, null).getFirst();

    assertAll(
        () -> assertNotNull(graphic.getAnchor()),
        () -> assertEquals("1.2.3", graphic.getAnchor().getFrameOfReferenceUID()),
        () ->
            assertEquals(
                List.of(new Point3(0, 0, 10), new Point3(5, 0, 10), new Point3(5, 5, 10)),
                graphic.getAnchor().getPoints()));
  }

  @Test
  void a_target_without_geometry_gets_a_graphic_without_anchor() throws Exception {
    PolylineGraphic original = line();
    original.anchor(AXIAL);
    GraphicClipboard clipboard = new GraphicClipboard();
    clipboard.copy(List.of(original));

    Graphic graphic =
        clipboard.paste(view(new XmlGraphicModel(), null), PasteMode.IN_PLACE, null).getFirst();

    assertNull(graphic.getAnchor());
  }

  @Test
  void a_graphic_copied_from_a_locked_layer_lands_on_an_editable_one() throws Exception {
    PolylineGraphic imported = line();
    imported.setLayerType(LayerType.DICOM_PR);
    GraphicClipboard clipboard = new GraphicClipboard();
    clipboard.copy(List.of(imported));

    Graphic graphic =
        clipboard.paste(view(new XmlGraphicModel(), AXIAL), PasteMode.IN_PLACE, null).getFirst();

    assertAll(
        () -> assertFalse(GraphicClipboard.isEditable(imported)),
        () -> assertNotEquals(LayerType.DICOM_PR, graphic.getLayerType()),
        () -> assertFalse(Boolean.TRUE.equals(graphic.getLayer().getLocked())),
        () -> assertTrue(GraphicClipboard.isEditable(graphic)));
  }

  @Test
  void cutting_a_graphic_of_a_locked_layer_copies_it_and_leaves_it_in_place() throws Exception {
    GraphicModel model = new XmlGraphicModel();
    ViewCanvas<?> view = view(model, AXIAL);
    GraphicClipboard clipboard = new GraphicClipboard();
    clipboard.copy(List.of(line()));
    Graphic editable = clipboard.paste(view, PasteMode.IN_PLACE, null).getFirst();
    PolylineGraphic locked = line();
    AbstractGraphicModel.addGraphicToModel(view, new DefaultLayer(LayerType.DICOM_PR), locked);

    clipboard.cut(List.of(editable, locked), view);

    assertAll(
        () -> assertEquals(2, clipboard.getGraphics().size()),
        () -> assertEquals(List.of(locked), model.getAllGraphics()));
  }

  @Test
  void a_model_holding_a_pasted_graphic_is_written_and_read_back_in_the_same_form()
      throws Exception {
    GraphicClipboard clipboard = new GraphicClipboard();
    clipboard.copy(List.of(line()));
    XmlGraphicModel plain = new XmlGraphicModel();
    PolylineGraphic drawn = line();
    drawn.anchor(AXIAL);
    plain.addGraphic(drawn);
    XmlGraphicModel target = new XmlGraphicModel();
    Graphic pasted = clipboard.paste(view(target, AXIAL), PasteMode.IN_PLACE, null).getFirst();

    String xml = XmlSerializer.toXml(target);
    GraphicModel read = XmlSerializer.readPresentationModel(new StringReader(xml));

    assertAll(
        () -> assertEquals(elements(XmlSerializer.toXml(plain)), elements(xml)),
        () -> assertEquals(1, read.getAllGraphics().size()),
        () -> assertEquals(pasted.getPts(), read.getAllGraphics().getFirst().getPts()),
        () -> assertEquals(pasted.getUuid(), read.getAllGraphics().getFirst().getUuid()));
  }

  /** The names of the elements and attributes of a presentation XML, in order of first use. */
  private static List<String> elements(String xml) {
    java.util.regex.Matcher matcher =
        java.util.regex.Pattern.compile("<([A-Za-z][\\w:.-]*)|\\s([A-Za-z][\\w:.-]*)=") // NON-NLS
            .matcher(xml);
    java.util.Set<String> names = new java.util.TreeSet<>();
    while (matcher.find()) {
      names.add(matcher.group(1) != null ? matcher.group(1) : '@' + matcher.group(2));
    }
    return List.copyOf(names);
  }
}
