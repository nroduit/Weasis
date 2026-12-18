/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.model.layer;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.geom.Point2D;
import java.io.StringReader;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.weasis.core.ui.model.GraphicModel;
import org.weasis.core.ui.model.graphic.imp.line.LineGraphic;
import org.weasis.core.ui.model.imp.XmlGraphicModel;
import org.weasis.core.ui.serialize.XmlSerializer;

class GraphicLayerXmlTest {

  @Test
  void aModelReadBackFromItsXmlKeepsItsLayersSerializable() throws Exception {
    // JAXB builds a layer with the no-arg constructor (TEMP_DRAW, not serializable) and sets its
    // type afterwards: the flag must follow, or the view drops the graphics read from a file as
    // soon as it leaves the image (Canvas#removeGraphicManager deletes the non-serializable ones)
    LineGraphic line = new LineGraphic();
    line.buildGraphic(List.of(new Point2D.Double(0, 0), new Point2D.Double(30, 40)));
    XmlGraphicModel model = new XmlGraphicModel();
    model.addGraphic(line);

    GraphicModel back =
        XmlSerializer.readPresentationModel(new StringReader(XmlSerializer.toXml(model)));
    assertAll(
        () -> assertEquals(1, back.getAllGraphics().size()),
        () ->
            assertTrue(
                back.getLayers().stream().allMatch(l -> Boolean.TRUE.equals(l.getSerializable())),
                "the layers read back are serializable like the ones written"));
    back.deleteNonSerializableGraphics();
    assertEquals(1, back.getAllGraphics().size(), "nothing is dropped when the view moves on");
  }
}
