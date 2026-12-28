/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.pr;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.awt.Color;
import java.awt.geom.AffineTransform;
import java.io.IOException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Sequence;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;
import org.dcm4che3.data.VR;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.weasis.core.ui.model.GraphicModel;
import org.weasis.core.ui.model.ReferencedImage;
import org.weasis.core.ui.model.ReferencedSeries;
import org.weasis.core.ui.model.graphic.Graphic;
import org.weasis.core.ui.model.imp.XmlGraphicModel;
import org.weasis.core.ui.model.layer.LayerType;
import org.weasis.core.ui.model.layer.imp.DefaultLayer;
import org.weasis.dicom.codec.DcmMediaReader;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.PresentationStateReader;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.explorer.pr.DicomPrSerializer.Source;

/** One presentation state for the images of a series (P6 of the presentation state spec). */
@DisplayNameGeneration(ReplaceUnderscores.class)
class GroupedPresentationStateTest {
  private static final String SERIES = "1.2.3";
  private static final String STUDY = "1.2";

  private static Attributes image(String sopUid, int columns, int rows) {
    Attributes a = new Attributes();
    a.setString(Tag.StudyInstanceUID, VR.UI, STUDY);
    a.setString(Tag.SeriesInstanceUID, VR.UI, SERIES);
    a.setString(Tag.SOPInstanceUID, VR.UI, sopUid);
    a.setString(Tag.SOPClassUID, VR.UI, UID.CTImageStorage);
    a.setString(Tag.PatientID, VR.LO, "P1");
    a.setInt(Tag.Columns, VR.US, columns);
    a.setInt(Tag.Rows, VR.US, rows);
    return a;
  }

  private static Attributes colorImage(String sopUid) {
    Attributes a = image(sopUid, 64, 64);
    a.setInt(Tag.SamplesPerPixel, VR.US, 3);
    a.setString(Tag.PhotometricInterpretation, VR.CS, "RGB");
    return a;
  }

  /** The model of one image, or of one frame from 0, with a line between two points. */
  private static GraphicModel model(String sopUid, Integer frame, float... line) throws Exception {
    XmlGraphicModel model = new XmlGraphicModel();
    model.setReferencedSeries(
        List.of(
            new ReferencedSeries(
                SERIES,
                List.of(new ReferencedImage(sopUid, frame == null ? null : List.of(frame))))));
    Attributes a = new Attributes();
    a.setString(Tag.GraphicAnnotationUnits, VR.CS, "PIXEL");
    a.setInt(Tag.GraphicDimensions, VR.US, 2);
    a.setInt(Tag.NumberOfGraphicPoints, VR.US, line.length / 2);
    a.setFloat(Tag.GraphicData, VR.FL, line);
    a.setString(Tag.GraphicType, VR.CS, PrGraphicUtil.POLYLINE);
    a.setString(Tag.GraphicFilled, VR.CS, "N");
    Graphic graphic =
        PrGraphicUtil.buildGraphic(a, Color.YELLOW, false, 512, 512, true, null, false);
    assertNotNull(graphic);
    DefaultLayer layer = new DefaultLayer(LayerType.MEASURE);
    graphic.setLayer(layer);
    model.addGraphic(graphic);
    return model;
  }

  private static Source source(Attributes image, GraphicModel model) {
    return new Source(model, image, null, null);
  }

  private static DicomImageElement element(String sopUid, int key) {
    DcmMediaReader reader = mock(DcmMediaReader.class);
    when(reader.getMediaFragmentTags(any())).thenReturn(new HashMap<>());
    when(reader.getTagValue(any())).thenReturn(null);
    DicomImageElement element = new DicomImageElement(reader, key);
    element.setTag(TagD.get(Tag.SOPInstanceUID), sopUid);
    return element;
  }

  private static List<Source> threeImages() throws Exception {
    Attributes multi = image("1.2.3.3", 512, 512);
    multi.setInt(Tag.NumberOfFrames, VR.IS, 5);
    return List.of(
        source(image("1.2.3.1", 512, 512), model("1.2.3.1", null, 10, 10, 20, 20)),
        source(image("1.2.3.2", 256, 256), model("1.2.3.2", null, 30, 30, 40, 40)),
        source(multi, model("1.2.3.3", 0, 50, 50, 60, 60)),
        source(multi, model("1.2.3.3", 2, 70, 70, 80, 80)));
  }

  @Test
  void images_split_on_what_a_state_holds_once_and_on_nothing_else() throws Exception {
    Attributes otherStudy = image("9.1", 512, 512);
    otherStudy.setString(Tag.StudyInstanceUID, VR.UI, "9");
    List<Source> sources =
        List.of(
            source(image("1.2.3.1", 512, 512), model("1.2.3.1", null, 1, 1, 2, 2)),
            source(colorImage("1.2.3.7"), model("1.2.3.7", null, 1, 1, 2, 2)),
            source(image("1.2.3.2", 256, 128), model("1.2.3.2", null, 1, 1, 2, 2)),
            source(otherStudy, model("9.1", null, 1, 1, 2, 2)),
            source(colorImage("1.2.3.8"), model("1.2.3.8", null, 1, 1, 2, 2)));

    List<List<Source>> groups = DicomPrSerializer.groups(sources);

    assertEquals(3, groups.size());
    assertAll(
        () -> assertEquals(2, groups.get(0).size(), "two sizes share a grayscale state"),
        () -> assertEquals(2, groups.get(1).size(), "the color images"),
        () -> assertEquals(1, groups.get(2).size(), "another study"));
  }

  @Test
  void the_name_of_the_state_is_its_description_and_its_label_in_short() throws Exception {
    Attributes named =
        DicomPrSerializer.createGroupedState(threeImages(), "5.5", "5.5.1", "Lésion du foie");
    Attributes unnamed = DicomPrSerializer.createGroupedState(threeImages(), "5.5", "5.5.2", " ");
    assertAll(
        () -> assertEquals("LESION DU FOIE", named.getString(Tag.ContentLabel)),
        () -> assertEquals("Lésion du foie", named.getString(Tag.ContentDescription)),
        () -> assertEquals("GSPS", unnamed.getString(Tag.ContentLabel)),
        () ->
            assertEquals(
                "Weasis Graphics and Annotations", unnamed.getString(Tag.ContentDescription)));
  }

  @Test
  void the_references_list_each_instance_once_with_its_frames() throws Exception {
    Attributes pr = DicomPrSerializer.createGroupedState(threeImages(), "5.5", "5.5.1");

    Sequence series = pr.getSequence(Tag.ReferencedSeriesSequence);
    assertEquals(1, series.size());
    Sequence images = series.getFirst().getSequence(Tag.ReferencedImageSequence);
    assertEquals(3, images.size());
    assertAll(
        () -> assertEquals(STUDY, pr.getString(Tag.StudyInstanceUID)),
        () -> assertEquals("5.5", pr.getString(Tag.SeriesInstanceUID)),
        () ->
            assertEquals(
                UID.GrayscaleSoftcopyPresentationStateStorage, pr.getString(Tag.SOPClassUID)),
        () -> assertNull(images.get(0).getInts(Tag.ReferencedFrameNumber)),
        () -> assertEquals(UID.CTImageStorage, images.get(1).getString(Tag.ReferencedSOPClassUID)),
        () ->
            assertArrayEquals(new int[] {1, 3}, images.get(2).getInts(Tag.ReferencedFrameNumber)));
  }

  @Test
  void each_image_has_its_own_annotation_and_a_layer_is_declared_once() throws Exception {
    Attributes pr = DicomPrSerializer.createGroupedState(threeImages(), "5.5", "5.5.1");

    Sequence annotations = pr.getSequence(Tag.GraphicAnnotationSequence);
    assertEquals(4, annotations.size());
    assertEquals(1, pr.getSequence(Tag.GraphicLayerSequence).size());
    for (Attributes annotation : annotations) {
      assertEquals(1, annotation.getSequence(Tag.ReferencedImageSequence).size());
      assertEquals(
          pr.getSequence(Tag.GraphicLayerSequence).getFirst().getString(Tag.GraphicLayer),
          annotation.getString(Tag.GraphicLayer));
      assertFalse(annotation.getSequence(Tag.GraphicObjectSequence).isEmpty());
    }
    Attributes lastRef = annotations.get(3).getSequence(Tag.ReferencedImageSequence).getFirst();
    assertAll(
        () -> assertEquals("1.2.3.3", lastRef.getString(Tag.ReferencedSOPInstanceUID)),
        () -> assertArrayEquals(new int[] {3}, lastRef.getInts(Tag.ReferencedFrameNumber)),
        () ->
            assertEquals(
                "1.2.3.2",
                annotations
                    .get(1)
                    .getSequence(Tag.ReferencedImageSequence)
                    .getFirst()
                    .getString(Tag.ReferencedSOPInstanceUID)));
  }

  @Test
  void a_displayed_area_is_written_for_each_geometry_with_its_images() throws Exception {
    Attributes pr = DicomPrSerializer.createGroupedState(threeImages(), "5.5", "5.5.1");

    Sequence areas = pr.getSequence(Tag.DisplayedAreaSelectionSequence);
    assertEquals(2, areas.size());
    assertAll(
        () ->
            assertArrayEquals(
                new int[] {512, 512}, areas.get(0).getInts(Tag.DisplayedAreaBottomRightHandCorner)),
        // the first image and the two frames
        () -> assertEquals(3, areas.get(0).getSequence(Tag.ReferencedImageSequence).size()),
        () ->
            assertArrayEquals(
                new int[] {256, 256}, areas.get(1).getInts(Tag.DisplayedAreaBottomRightHandCorner)),
        () -> assertEquals(1, areas.get(1).getSequence(Tag.ReferencedImageSequence).size()));

    List<Source> sameSize =
        List.of(
            source(image("1.2.3.1", 512, 512), model("1.2.3.1", null, 1, 1, 2, 2)),
            source(image("1.2.3.2", 512, 512), model("1.2.3.2", null, 1, 1, 2, 2)));
    Sequence one =
        DicomPrSerializer.createGroupedState(sameSize, "5.5", "5.5.2")
            .getSequence(Tag.DisplayedAreaSelectionSequence);
    assertEquals(1, one.size());
    assertNull(one.getFirst().getSequence(Tag.ReferencedImageSequence), "it applies to all");
  }

  @Test
  void a_calibration_and_a_pixel_stretch_stay_with_their_image() throws Exception {
    List<Source> sources =
        List.of(
            source(image("1.2.3.1", 512, 512), model("1.2.3.1", null, 10, 10, 20, 20)),
            new Source(
                model("1.2.3.2", null, 10, 10, 20, 20),
                image("1.2.3.2", 512, 512),
                AffineTransform.getScaleInstance(2, 1),
                new double[] {0.5, 0.25}));

    Attributes pr = DicomPrSerializer.createGroupedState(sources, "5.5", "5.5.1");

    Sequence areas = pr.getSequence(Tag.DisplayedAreaSelectionSequence);
    Sequence annotations = pr.getSequence(Tag.GraphicAnnotationSequence);
    float[] plain = points(annotations.get(0));
    float[] stretched = points(annotations.get(1));
    assertAll(
        () -> assertEquals(2, areas.size()),
        () ->
            assertArrayEquals(
                new double[] {0.5, 0.25}, areas.get(1).getDoubles(Tag.PresentationPixelSpacing)),
        () -> assertEquals(plain.length, stretched.length),
        () -> assertEquals(plain[0] / 2, stretched[0], 0.51, Arrays.toString(stretched)),
        () -> assertEquals(plain[1], stretched[1], 1e-3));
  }

  private static float[] points(Attributes annotation) {
    return annotation.getSequence(Tag.GraphicObjectSequence).getFirst().getFloats(Tag.GraphicData);
  }

  @Test
  void the_model_of_each_image_and_frame_is_read_back() throws Exception {
    Attributes pr = DicomPrSerializer.createGroupedState(threeImages(), "5.5", "5.5.1");

    assertEquals(
        PresentationStateReader.PR_GROUP_MODEL_ID,
        pr.getString(PresentationStateReader.PRIVATE_CREATOR_TAG));
    assertNull(PrGraphicUtil.getPresentationModel(pr), "an earlier version reads the sequences");

    GraphicModel first = PrGraphicUtil.getPresentationModel(pr, element("1.2.3.1", 0));
    GraphicModel frame3 = PrGraphicUtil.getPresentationModel(pr, element("1.2.3.3", 2));
    GraphicModel frame1 = PrGraphicUtil.getPresentationModel(pr, element("1.2.3.3", 0));
    assertNotNull(first);
    assertNotNull(frame3);
    assertNotNull(frame1);
    assertAll(
        () -> assertEquals(1, first.getModels().size()),
        () -> assertEquals(9.5, first.getModels().getFirst().getPts().getFirst().getX(), 1e-6),
        () -> assertEquals(69.5, frame3.getModels().getFirst().getPts().getFirst().getX(), 1e-6),
        () -> assertEquals(49.5, frame1.getModels().getFirst().getPts().getFirst().getX(), 1e-6),
        () ->
            assertNull(
                PrGraphicUtil.getPresentationModel(pr, element("1.2.3.3", 1)),
                "a frame without graphics"),
        () -> assertNull(PrGraphicUtil.getPresentationModel(pr, element("7.7", 0))));
  }

  @Test
  void a_cut_group_of_models_is_refused() throws Exception {
    byte[] packed = PrGraphicUtil.packModels(Map.of("1.2#0", new byte[] {1, 2, 3, 4}));

    assertEquals(
        4,
        PrGraphicUtil.unpackModels(Arrays.copyOf(packed, packed.length + 1)).get("1.2#0").length);
    assertThrows(
        IOException.class,
        () -> PrGraphicUtil.unpackModels(Arrays.copyOf(packed, packed.length - 2)));
    assertThrows(IOException.class, () -> PrGraphicUtil.unpackModels(new byte[] {0, 0, 0, 0, 1}));
    assertTrue(PrGraphicUtil.unpackModels(null).isEmpty());
  }
}
