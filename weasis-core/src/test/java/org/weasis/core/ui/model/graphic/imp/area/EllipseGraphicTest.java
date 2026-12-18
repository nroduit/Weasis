/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.model.graphic.imp.area;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.Shape;
import java.awt.geom.PathIterator;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.service.WProperties;
import org.weasis.core.ui.model.graphic.Graphic;
import org.weasis.core.ui.test.testers.GraphicTester;

public class EllipseGraphicTest extends GraphicTester<EllipseGraphic> {
  private static final String XML_0 = "/graphic/ellipse/ellipse.graphic.0.xml"; // NON-NLS
  private static final String XML_1 = "/graphic/ellipse/ellipse.graphic.1.xml"; // NON-NLS

  public static final String BASIC_TPL =
      "<ellipse fillOpacity=\"%s\" fill=\"%s\" showLabel=\"%s\" thickness=\"%s\" uuid=\"%s\">" // NON-NLS
          + "<paint rgb=\"%s\"/>" // NON-NLS
          + "<pts/>" // NON-NLS
          + "</ellipse>"; // NON-NLS

  public static final EllipseGraphic COMPLETE_OBJECT = new EllipseGraphic();

  static {
    COMPLETE_OBJECT.setUuid(GRAPHIC_UUID_1);

    List<Point2D> pts =
        Arrays.asList(
            new Point2D.Double(252.13800313643495, 91.52639832723474),
            new Point2D.Double(311.46889702038686, 71.13957135389444),
            new Point2D.Double(281.8034500784109, 81.33298484056459),
            new Point2D.Double(294.2900410111563, 117.67216614483638));
    COMPLETE_OBJECT.setPts(pts);
  }

  @Override
  public String getTemplate() {
    return BASIC_TPL;
  }

  @Override
  public Object[] getParameters() {
    return new Object[] {
      Graphic.DEFAULT_FILL_OPACITY,
      Graphic.DEFAULT_FILLED,
      Graphic.DEFAULT_LABEL_VISIBLE,
      Graphic.DEFAULT_LINE_THICKNESS,
      getGraphicUuid(),
      WProperties.color2Hexadecimal(Graphic.DEFAULT_COLOR, true)
    };
  }

  @Override
  public String getXmlFilePathCase0() {
    return XML_0;
  }

  @Override
  public String getXmlFilePathCase1() {
    return XML_1;
  }

  @Override
  public EllipseGraphic getExpectedDeserializeCompleteGraphic() {
    return COMPLETE_OBJECT;
  }

  @Test
  void outlineCoversTheAreaOfTheEllipse() throws Exception {
    EllipseGraphic upright = new EllipseGraphic();
    upright.buildGraphic(new Rectangle2D.Double(100.0, 100.0, 100.0, 60.0));
    assertEquals(Math.PI * 50.0 * 30.0, area(upright.getShape()), Math.PI * 50.0 * 30.0 * 0.001);

    // Rotated: the same axes as COMPLETE_OBJECT
    EllipseGraphic rotated = new EllipseGraphic();
    rotated.setPts(COMPLETE_OBJECT.getPts());
    rotated.buildShape(null);
    List<Point2D> pts = rotated.getPts();
    double expected =
        Math.PI * pts.get(0).distance(pts.get(1)) * pts.get(2).distance(pts.get(3)) / 4;
    assertEquals(expected, area(rotated.getShape()), expected * 0.001);
  }

  /** Area inside the closed outlines of a shape (shoelace over its flattened path). */
  private static double area(Shape shape) {
    double sum = 0.0;
    double[] c = new double[6];
    double startX = 0.0;
    double startY = 0.0;
    double x = 0.0;
    double y = 0.0;
    for (PathIterator it = shape.getPathIterator(null, 0.001); !it.isDone(); it.next()) {
      int type = it.currentSegment(c);
      if (type == PathIterator.SEG_MOVETO) {
        sum += x * startY - startX * y;
        startX = c[0];
        startY = c[1];
      } else if (type == PathIterator.SEG_LINETO) {
        sum += x * c[1] - c[0] * y;
      }
      if (type == PathIterator.SEG_CLOSE) {
        sum += x * startY - startX * y;
        x = startX;
        y = startY;
      } else {
        x = c[0];
        y = c[1];
      }
    }
    sum += x * startY - startX * y;
    return Math.abs(sum) / 2.0;
  }
}
