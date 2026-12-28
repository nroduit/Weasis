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
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.VR;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.util.GzipManager;
import org.weasis.core.ui.model.GraphicModel;
import org.weasis.core.ui.model.graphic.Graphic;
import org.weasis.core.ui.model.imp.XmlGraphicModel;
import org.weasis.core.ui.model.layer.LayerType;
import org.weasis.core.ui.model.layer.imp.DefaultLayer;
import org.weasis.core.ui.serialize.XmlSerializer;
import org.weasis.dicom.codec.DcmMediaReader;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.PresentationStateReader;
import org.weasis.dicom.codec.TagD;

/**
 * A presentation state written by Weasis 5 for several images holds one model for each image and
 * frame: this line reads them, it does not write them.
 */
@DisplayNameGeneration(ReplaceUnderscores.class)
class GroupedPresentationModelTest {

  /** The compressed model of an image, with a line that starts at the given pixel. */
  private static byte[] model(float start) throws Exception {
    Attributes a = new Attributes();
    a.setString(Tag.GraphicAnnotationUnits, VR.CS, "PIXEL");
    a.setInt(Tag.GraphicDimensions, VR.US, 2);
    a.setInt(Tag.NumberOfGraphicPoints, VR.US, 2);
    a.setFloat(Tag.GraphicData, VR.FL, start, start, start + 10, start + 10);
    a.setString(Tag.GraphicType, VR.CS, PrGraphicUtil.POLYLINE);
    a.setString(Tag.GraphicFilled, VR.CS, "N");
    Graphic graphic =
        PrGraphicUtil.buildGraphic(a, Color.YELLOW, false, 512, 512, true, null, false);
    assertNotNull(graphic);
    graphic.setLayer(new DefaultLayer(LayerType.MEASURE));
    XmlGraphicModel model = new XmlGraphicModel();
    model.addGraphic(graphic);
    ByteArrayOutputStream xml = new ByteArrayOutputStream();
    XmlSerializer.presentationContext().createMarshaller().marshal(model, xml);
    return GzipManager.gzipCompressToByte(xml.toByteArray());
  }

  private static DicomImageElement element(String sopUid, int key) {
    DcmMediaReader reader = mock(DcmMediaReader.class);
    when(reader.getMediaFragmentTags(any())).thenReturn(new HashMap<>());
    when(reader.getTagValue(any())).thenReturn(null);
    DicomImageElement element = new DicomImageElement(reader, key);
    element.setTag(TagD.get(Tag.SOPInstanceUID), sopUid);
    return element;
  }

  private static Attributes groupedState() throws Exception {
    Map<String, byte[]> models = new LinkedHashMap<>();
    models.put(PrGraphicUtil.modelKey("1.2.3.1", 0), model(10));
    models.put(PrGraphicUtil.modelKey("1.2.3.3", 1), model(50));
    models.put(PrGraphicUtil.modelKey("1.2.3.3", 3), model(70));
    Attributes pr = new Attributes();
    pr.setString(
        PresentationStateReader.PRIVATE_CREATOR_TAG,
        VR.LO,
        PresentationStateReader.PR_GROUP_MODEL_ID);
    pr.setBytes(
        PresentationStateReader.PR_MODEL_PRIVATE_TAG, VR.OB, PrGraphicUtil.packModels(models));
    return pr;
  }

  @Test
  void the_model_of_each_image_and_frame_is_read() throws Exception {
    Attributes pr = groupedState();

    assertNull(PrGraphicUtil.getPresentationModel(pr), "not the model of one image");
    GraphicModel first = PrGraphicUtil.getPresentationModel(pr, element("1.2.3.1", 0));
    GraphicModel frame3 = PrGraphicUtil.getPresentationModel(pr, element("1.2.3.3", 2));
    GraphicModel frame1 = PrGraphicUtil.getPresentationModel(pr, element("1.2.3.3", 0));
    assertNotNull(first);
    assertNotNull(frame3);
    assertNotNull(frame1);
    assertAll(
        () -> assertEquals(9.5, first.getModels().getFirst().getPts().getFirst().getX(), 1e-6),
        () -> assertEquals(69.5, frame3.getModels().getFirst().getPts().getFirst().getX(), 1e-6),
        () -> assertEquals(49.5, frame1.getModels().getFirst().getPts().getFirst().getX(), 1e-6),
        () ->
            assertNull(
                PrGraphicUtil.getPresentationModel(pr, element("1.2.3.3", 1)),
                "a frame without graphics: the standard sequences are read"),
        () -> assertNull(PrGraphicUtil.getPresentationModel(pr, element("7.7", 0))),
        () -> assertNull(PrGraphicUtil.getPresentationModel(pr, null)));
  }

  @Test
  void a_state_of_one_image_is_read_as_before() throws Exception {
    Attributes pr = new Attributes();
    pr.setString(
        PresentationStateReader.PRIVATE_CREATOR_TAG, VR.LO, PresentationStateReader.PR_MODEL_ID);
    pr.setBytes(PresentationStateReader.PR_MODEL_PRIVATE_TAG, VR.OB, model(10));

    GraphicModel model = PrGraphicUtil.getPresentationModel(pr, element("9.9", 0));

    assertNotNull(model);
    assertEquals(1, model.getModels().size());
    assertNull(PrGraphicUtil.getPresentationModel(new Attributes(), element("9.9", 0)));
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
    assertTrue(PrGraphicUtil.unpackModels(null).isEmpty());
  }
}
