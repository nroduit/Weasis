/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.exp;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.awt.Color;
import java.awt.geom.Point2D;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import javax.swing.tree.DefaultMutableTreeNode;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.VR;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.MediaSeriesGroupNode;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.ui.model.GraphicModel;
import org.weasis.core.ui.model.graphic.Graphic;
import org.weasis.core.ui.model.graphic.GraphicLabel;
import org.weasis.core.ui.model.graphic.imp.AnnotationGraphic;
import org.weasis.core.ui.model.layer.GraphicLayer;
import org.weasis.dicom.codec.DcmMediaReader;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.TagD.Level;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.exp.CheckTreeModel.GraphicsNode;
import org.weasis.dicom.explorer.exp.CheckTreeModel.Scope;

class NewObjectsTest {

  /** A graphic of a layer that is written, or not, with its points held in a list to change. */
  private static Graphic graphic(boolean serializable, List<Point2D> points) {
    return graphic(Graphic.class, serializable, points);
  }

  private static <G extends Graphic> G graphic(
      Class<G> type, boolean serializable, List<Point2D> points) {
    GraphicLayer layer = mock(GraphicLayer.class);
    when(layer.getSerializable()).thenReturn(serializable);
    G graphic = mock(type);
    when(graphic.getLayer()).thenReturn(layer);
    when(graphic.getPts()).thenReturn(points);
    when(graphic.getColorPaint()).thenReturn(Color.YELLOW);
    when(graphic.getLineThickness()).thenReturn(1f);
    return graphic;
  }

  private static List<Point2D> points(double... xy) {
    List<Point2D> list = new ArrayList<>();
    for (int i = 0; i < xy.length; i += 2) {
      list.add(new Point2D.Double(xy[i], xy[i + 1]));
    }
    return list;
  }

  private static GraphicModel model(Graphic... graphics) {
    GraphicModel model = mock(GraphicModel.class);
    when(model.getModels()).thenReturn(List.of(graphics));
    when(model.hasSerializableGraphics())
        .thenAnswer(_ -> List.of(graphics).stream().anyMatch(g -> g.getLayer().getSerializable()));
    return model;
  }

  private static DicomImageElement image(String uid, int number, GraphicModel model) {
    Attributes a = new Attributes();
    a.setString(Tag.SOPInstanceUID, VR.UI, uid);
    a.setInt(Tag.InstanceNumber, VR.IS, number);
    DcmMediaReader reader = mock(DcmMediaReader.class);
    when(reader.getMediaFragmentTags(any())).thenReturn(new HashMap<>());
    when(reader.getTagValue(any())).thenAnswer(inv -> ((TagW) inv.getArgument(0)).getValue(a));
    when(reader.getDicomObject()).thenReturn(a);
    DicomImageElement image = new DicomImageElement(reader, 0);
    image.setTag(TagD.get(Tag.SOPInstanceUID), uid);
    image.setTag(TagD.get(Tag.InstanceNumber), number);
    if (model != null) {
      image.setTag(TagW.PresentationModel, model);
    }
    return image;
  }

  private static DicomSeries series(String uid, int number, DicomImageElement... images) {
    DicomSeries series = new DicomSeries(uid);
    series.setTag(TagD.get(Tag.SeriesInstanceUID), uid);
    series.setTag(TagD.get(Tag.SeriesNumber), number);
    series.setTag(TagD.get(Tag.Modality), "CT");
    for (DicomImageElement image : images) {
      series.addMedia(image);
    }
    return series;
  }

  /** A model with one patient and one study that holds the series. */
  private static MediaSeriesGroup patient(DicomModel model, String id, DicomSeries... all) {
    MediaSeriesGroup patient =
        new MediaSeriesGroupNode(TagW.PatientPseudoUID, id, DicomModel.patient.tagView());
    MediaSeriesGroup study =
        new MediaSeriesGroupNode(
            TagD.getUID(Level.STUDY), "1.2." + id, DicomModel.study.tagView()); // NON-NLS
    model.addHierarchyNode(MediaSeriesGroupNode.rootNode, patient);
    model.addHierarchyNode(patient, study);
    for (DicomSeries series : all) {
      model.addHierarchyNode(study, series);
    }
    return patient;
  }

  private static List<DefaultMutableTreeNode> nodes(CheckTreeModel tree, int level) {
    List<DefaultMutableTreeNode> list = new ArrayList<>();
    Enumeration<?> all = tree.getRootNode().breadthFirstEnumeration();
    while (all.hasMoreElements()) {
      if (all.nextElement() instanceof DefaultMutableTreeNode node && node.getLevel() == level) {
        list.add(node);
      }
    }
    return list;
  }

  @Test
  void theSignatureFollowsWhatIsWrittenAndNothingElse() {
    List<Point2D> line = points(1, 1, 5, 5);
    Graphic drawn = graphic(true, line);
    GraphicModel model = model(drawn, graphic(false, points(9, 9)));
    long before = NewObjects.signature(model);

    assertEquals(before, NewObjects.signature(model(graphic(true, points(1, 1, 5, 5)))));

    when(drawn.getSelected()).thenReturn(true);
    assertEquals(before, NewObjects.signature(model), "a selection is not written");

    line.get(1).setLocation(6, 5);
    long moved = NewObjects.signature(model);
    assertNotEquals(before, moved, "a moved point");

    when(drawn.getColorPaint()).thenReturn(Color.RED);
    assertNotEquals(moved, NewObjects.signature(model), "another color");
  }

  @Test
  void theTextOfAnAnnotationCountsButNotAMeasuredValue() {
    GraphicLabel text = mock(GraphicLabel.class);
    when(text.getLabels()).thenReturn(new String[] {"lesion"}); // NON-NLS
    AnnotationGraphic note = graphic(AnnotationGraphic.class, true, points(1, 1, 2, 2));
    when(note.getGraphicLabel()).thenReturn(text);
    Graphic measure = graphic(true, points(1, 1, 2, 2));
    when(measure.getGraphicLabel()).thenReturn(text);
    long noteBefore = NewObjects.signature(model(note));
    long measureBefore = NewObjects.signature(model(measure));

    when(text.getLabels()).thenReturn(new String[] {"cyst"}); // NON-NLS

    assertNotEquals(noteBefore, NewObjects.signature(model(note)));
    assertEquals(measureBefore, NewObjects.signature(model(measure)), "it follows the unit shown");
  }

  @Test
  void graphicsAreNewUntilStoredAndAgainOnceChanged() {
    List<Point2D> line = points(1, 1, 5, 5);
    GraphicModel model = model(graphic(true, line));
    DicomImageElement image = image("1.1", 1, model);

    assertTrue(NewObjects.hasNewGraphics(image));

    NewObjects.markGraphicsStored(image, NewObjects.signature(model));
    assertFalse(NewObjects.hasNewGraphics(image));

    line.getFirst().setLocation(2, 1);
    assertTrue(NewObjects.hasNewGraphics(image), "changed after the send");
    assertAll(
        () -> assertFalse(NewObjects.hasNewGraphics(image("1.2", 2, null))),
        () ->
            assertFalse(
                NewObjects.hasNewGraphics(image("1.3", 3, model(graphic(false, points(1, 1))))),
                "graphics of a layer that is not written"));
  }

  @Test
  void anObjectBuiltInMemoryIsNewUntilStoredAndAgainOnceModified() {
    DicomImageElement capture = image("2.1", 1, null);
    capture.setTag(TagW.ObjectToSave, Boolean.TRUE);
    DicomSeries built = series("2", 2, capture);
    built.setTag(TagW.ObjectToSave, Boolean.TRUE);

    assertTrue(NewObjects.isNew(built));
    assertFalse(NewObjects.isNew(series("3", 3, image("3.1", 1, null))), "read from a file");

    NewObjects.markStored(built);
    assertAll(
        () -> assertFalse(NewObjects.isNew(built)),
        () -> assertEquals(Boolean.FALSE, capture.getTagValue(TagW.ObjectToSave)));

    NewObjects.modified(built);
    assertTrue(NewObjects.isNew(built));
  }

  @Test
  void theCountIsTheObjectsBuiltInMemoryAndOneStateForEachSeriesWithNewGraphics() {
    DicomModel model = new DicomModel();
    GraphicModel stored = model(graphic(true, points(1, 1, 5, 5)));
    DicomImageElement sent = image("1.2", 2, stored);
    NewObjects.markGraphicsStored(sent, NewObjects.signature(stored));
    DicomSeries ct =
        series("1", 1, image("1.1", 1, model(graphic(true, points(3, 3, 4, 4)))), sent);
    DicomSeries built = series("2", 2, image("2.1", 1, null), image("2.2", 2, null));
    built.setTag(TagW.ObjectToSave, Boolean.TRUE);
    MediaSeriesGroup patient = patient(model, "p1", ct, built);
    MediaSeriesGroup other =
        patient(model, "p2", series("9", 1, image("9.1", 1, model(graphic(true, points(1, 1))))));

    assertAll(
        () -> assertEquals(3, NewObjects.count(model, patient)),
        // the tree shows the two images of the series: its state is written again as a whole
        () -> assertEquals(4, NewObjects.parts(model, patient)),
        () -> assertEquals(1, NewObjects.count(model, other)),
        () -> assertEquals(0, NewObjects.count(model, null)));
  }

  @Test
  void theGraphicsOfASeriesAreOneObjectNewAsSoonAsOneImageChanged() {
    List<Point2D> line = points(1, 1, 5, 5);
    GraphicModel first = model(graphic(true, line));
    GraphicModel second = model(graphic(true, points(3, 3, 4, 4)));
    DicomImageElement a = image("1.1", 1, first);
    DicomImageElement b = image("1.2", 2, second);
    DicomSeries ct = series("1", 1, a, b, image("1.3", 3, null));
    DicomModel model = new DicomModel();
    MediaSeriesGroup patient = patient(model, "p1", ct);

    assertEquals(1, NewObjects.count(model, patient), "two images, one presentation state");

    NewObjects.markGraphicsStored(a, NewObjects.signature(first));
    NewObjects.markGraphicsStored(b, NewObjects.signature(second));
    assertFalse(NewObjects.hasNewGraphics(ct));

    line.getFirst().setLocation(2, 1);
    assertAll(
        () -> assertTrue(NewObjects.hasNewGraphics(ct)),
        () -> assertEquals(1, NewObjects.count(model, patient)),
        () ->
            assertEquals(2, NewObjects.parts(model, patient), "the unchanged image goes with it"));

    // the graphics of the first image are removed: the state stored still shows them
    NewObjects.markGraphicsStored(a, NewObjects.signature(first));
    a.setTag(TagW.PresentationModel, null);
    assertTrue(NewObjects.hasNewGraphics(ct), "an image left the state");
    NewObjects.forgetRemovedGraphics(ct);
    assertFalse(NewObjects.hasNewGraphics(ct));

    b.setTag(TagW.PresentationModel, null);
    assertFalse(NewObjects.hasNewGraphics(ct), "nothing is left to write");
  }

  @Test
  void theTreeOfTheNewObjectsHoldsOnlyThemAllChecked() {
    DicomModel model = new DicomModel();
    GraphicModel stored = model(graphic(true, points(1, 1, 5, 5)));
    DicomImageElement sent = image("1.2", 2, stored);
    NewObjects.markGraphicsStored(sent, NewObjects.signature(stored));
    DicomImageElement drawn = image("1.1", 1, model(graphic(true, points(3, 3, 4, 4))));
    DicomSeries ct = series("1", 1, drawn, sent, image("1.3", 3, null));
    DicomSeries built = series("2", 2, image("2.1", 1, null));
    built.setTag(TagW.ObjectToSave, Boolean.TRUE);
    MediaSeriesGroup patient = patient(model, "p1", ct, built);
    patient(model, "p2", series("9", 1, image("9.1", 1, model(graphic(true, points(1, 1))))));
    CheckTreeModel tree = new CheckTreeModel(model);

    assertAll(
        "every loaded study", // NON-NLS
        () -> assertEquals(Scope.ALL, tree.getScope()),
        () -> assertEquals(2, nodes(tree, 1).size()),
        // the two series of the first patient with the graphics of one, and the same for the other
        () -> assertEquals(5, nodes(tree, 3).size()),
        () -> assertEquals(0, tree.getCheckingPaths().length));

    tree.showNew(patient);

    List<DefaultMutableTreeNode> series = nodes(tree, 3);
    List<DefaultMutableTreeNode> objects = nodes(tree, 4);
    assertAll(
        "the new objects of one patient", // NON-NLS
        () -> assertEquals(Scope.NEW, tree.getScope()),
        () -> assertEquals(1, nodes(tree, 1).size()),
        () -> assertEquals(2, series.size(), "the graphics of the CT, and the series built"),
        () -> assertEquals(3, objects.size()),
        () ->
            assertEquals(
                2,
                objects.stream().filter(GraphicsNode.class::isInstance).count(),
                "the image whose graphics were stored goes with the changed one"),
        () -> assertEquals(2, CheckTreeModel.newCount(nodes(tree, 1).getFirst())),
        () ->
            assertTrue(
                objects.stream()
                    .allMatch(
                        n ->
                            tree.getCheckingModel()
                                .isPathChecked(new javax.swing.tree.TreePath(n.getPath())))));

    tree.keepOnly(ct);
    assertAll(
        "the new objects of one series", // NON-NLS
        () -> assertEquals(2, tree.getCheckingPaths().length),
        () ->
            assertTrue(tree.getCheckingPaths()[0].getLastPathComponent() instanceof GraphicsNode));
    tree.keepOnly(built);
    assertEquals(
        built,
        ((DefaultMutableTreeNode)
                ((DefaultMutableTreeNode) tree.getCheckingPaths()[0].getLastPathComponent())
                    .getParent())
            .getUserObject());

    tree.showAll();
    assertAll(
        () -> assertEquals(Scope.ALL, tree.getScope()),
        () -> assertEquals(2, nodes(tree, 1).size()),
        () -> assertEquals(0, tree.getCheckingPaths().length));
  }

  @Test
  void graphics_already_stored_are_not_exported_again() {
    List<Point2D> points = points(1, 1, 5, 5);
    GraphicModel model = model(graphic(true, points));
    DicomImageElement image = image("1.2.3.1", 1, model);
    DicomSeries source = series("1.2.3", 1, image);
    DicomSeries graphics = new DicomSeries("1.2.3.pr"); // NON-NLS
    graphics.setTag(TagW.ObjectToSave, Boolean.TRUE);
    graphics.setTag(CheckTreeModel.SourceSeriesForPR, source);

    assertTrue(NewObjects.isGraphicsToSend(graphics));

    NewObjects.markGraphicsStored(image, NewObjects.signature(model));
    assertFalse(NewObjects.isGraphicsToSend(graphics));

    points.set(1, new Point2D.Double(9, 9));
    assertTrue(NewObjects.isGraphicsToSend(graphics));
    assertFalse(NewObjects.isGraphicsToSend(source));
  }
}
