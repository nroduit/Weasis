/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.model;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.awt.geom.Point2D;
import java.util.List;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.media.data.ImageElement;
import org.weasis.core.api.media.data.MediaReader;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.ui.model.graphic.imp.line.PolylineGraphic;
import org.weasis.core.ui.model.imp.XmlGraphicModel;

@DisplayNameGeneration(ReplaceUnderscores.class)
class FrameGraphicsTest {

  private static ImageElement video() {
    ImageElement video = mock(ImageElement.class);
    MediaReader reader = mock(MediaReader.class);
    when(reader.getMediaElementNumber()).thenReturn(1);
    when(video.getMediaReader()).thenReturn(reader);
    when(video.getTagValue(any(TagW.class))).thenReturn("1.2.3");
    return video;
  }

  private static void draw(GraphicModel model) throws Exception {
    PolylineGraphic line = new PolylineGraphic();
    line.buildGraphic(List.of(new Point2D.Double(0, 0), new Point2D.Double(10, 10)));
    model.addGraphic(line);
  }

  @Test
  void a_drawing_stays_on_its_frame_and_comes_back_with_it() throws Exception {
    ImageElement video = video();
    FrameGraphics frames = new FrameGraphics();
    GraphicModel first = frames.show(5, video, new XmlGraphicModel(video));
    assertEquals(5, FrameGraphics.frameOf(first));
    draw(first);
    assertTrue(frames.changedSinceShown(first));

    // The frame told again: the drawing is not new any more
    assertSame(first, frames.show(5, video, first));
    assertFalse(frames.changedSinceShown(first));

    GraphicModel next = frames.show(6, video, first);
    assertNotSame(first, next);
    assertEquals(6, FrameGraphics.frameOf(next));
    assertFalse(next.hasSerializableGraphics());
    assertFalse(frames.changedSinceShown(next));

    GraphicModel back = frames.show(5, video, next);
    assertSame(first, back);
    assertArrayEquals(new int[] {5}, frames.frames(back));
  }

  @Test
  void a_frame_without_drawing_keeps_no_model() {
    ImageElement video = video();
    FrameGraphics frames = new FrameGraphics();
    GraphicModel first = frames.show(1, video, new XmlGraphicModel(video));
    GraphicModel second = frames.show(2, video, first);
    // The empty model goes on with the video, and tells the frame it is on
    assertSame(first, second);
    assertEquals(2, FrameGraphics.frameOf(second));
    assertEquals(0, frames.frames(second).length);
  }

  @Test
  void a_frame_whose_number_is_not_known_changes_nothing() {
    ImageElement video = video();
    FrameGraphics frames = new FrameGraphics();
    GraphicModel shown = new XmlGraphicModel(video);
    assertSame(shown, frames.show(0, video, shown));
    assertEquals(0, FrameGraphics.frameOf(shown));
  }
}
