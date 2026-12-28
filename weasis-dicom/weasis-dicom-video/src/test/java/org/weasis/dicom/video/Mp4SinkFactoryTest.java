/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.video;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.weasis.core.ui.editor.image.export.FrameSink;
import org.weasis.dicom.video.player.VideoBackends;
import org.weasis.dicom.video.player.linux.GstVideoStream;

/** The sink runs where an H.264 encoder is found; those tests are skipped elsewhere. */
class Mp4SinkFactoryTest {

  @TempDir Path folder;

  @Test
  void the_rate_is_told_as_a_short_fraction() {
    assertEquals(40, Mp4SinkFactory.gcd(1000, 40));
    assertEquals(1, Mp4SinkFactory.gcd(1000, 67));
    assertEquals(1, Mp4SinkFactory.gcd(0, 0));
  }

  @Test
  void the_format_is_a_stream_without_a_length_limit() {
    Mp4SinkFactory factory = new Mp4SinkFactory();
    assertEquals("mp4", factory.extension());
    assertFalse(factory.buffersRawFrames());
  }

  @Test
  void pictures_of_an_odd_size_are_padded_and_never_scaled() throws Exception {
    assumeTrue(VideoBackends.encoder() != null);
    Path file = folder.resolve("odd.mp4");
    BufferedImage frame = new BufferedImage(321, 241, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = frame.createGraphics();
    g.setColor(Color.WHITE);
    g.fillRect(0, 0, 321, 241);
    g.dispose();
    try (FrameSink sink = new Mp4SinkFactory().create(file, null)) {
      sink.open(321, 241);
      for (int i = 0; i < 20; i++) {
        sink.write(frame, 100);
      }
    }
    GstVideoStream stream = new GstVideoStream(file);
    try {
      assertEquals(322, stream.width());
      assertEquals(242, stream.height());
      assertEquals(10.0, stream.frameRate(), 0.01);
      assertEquals(2.0, stream.duration() / 1e9, 0.05);
    } finally {
      stream.close();
    }
  }

  @Test
  void a_sink_closed_without_a_picture_fails_and_writes_nothing() throws Exception {
    assumeTrue(VideoBackends.encoder() != null);
    Path file = folder.resolve("empty.mp4");
    FrameSink sink = new Mp4SinkFactory().create(file, null);
    sink.open(320, 240);
    assertThrows(IOException.class, sink::close);
    assertFalse(Files.exists(file));
  }
}
