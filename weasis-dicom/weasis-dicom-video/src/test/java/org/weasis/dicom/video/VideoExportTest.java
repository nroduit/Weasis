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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

@DisplayNameGeneration(ReplaceUnderscores.class)
class VideoExportTest {

  private static byte[] head(int... first) {
    byte[] head = new byte[189];
    for (int i = 0; i < first.length; i++) {
      head[i] = (byte) first[i];
    }
    return head;
  }

  @Test
  void the_extension_follows_what_the_stream_is() {
    assertEquals("mp4", VideoExport.extension(head(0, 0, 0, 0x20, 'f', 't', 'y', 'p'), "H.264"));
    assertEquals("mpg", VideoExport.extension(head(0, 0, 1, 0xBA), "MPEG-2"));
    assertEquals("m2v", VideoExport.extension(head(0, 0, 1, 0xB3), "MPEG-2"));
    byte[] transport = head(0x47);
    transport[188] = 0x47;
    assertEquals("ts", VideoExport.extension(transport, "H.264"));
  }

  @Test
  void a_bare_stream_is_named_after_its_coding() {
    assertEquals("h264", VideoExport.extension(head(0, 0, 0, 1, 0x67), "H.264"));
    assertEquals("h264", VideoExport.extension(head(0, 0, 1, 0x67), "H.264"));
    assertEquals("h265", VideoExport.extension(head(0, 0, 0, 1, 0x40), "HEVC"));
  }

  @Test
  void an_unknown_stream_keeps_the_extension_of_its_transfer_syntax() {
    assertEquals("mp4", VideoExport.extension(head(1, 2, 3, 4), "H.264"));
    assertEquals("mpg", VideoExport.extension(head(1, 2, 3, 4), "MPEG-2"));
    assertEquals("mp4", VideoExport.extension(new byte[0], null));
  }

  @Test
  void the_extension_is_added_only_when_it_is_missing() {
    assertEquals(Path.of("a", "clip.mp4"), VideoExport.withExtension(Path.of("a", "clip"), "mp4"));
    assertEquals(
        Path.of("a", "clip.MP4"), VideoExport.withExtension(Path.of("a", "clip.MP4"), "mp4"));
    assertEquals(
        Path.of("a", "clip.mov.mp4"), VideoExport.withExtension(Path.of("a", "clip.mov"), "mp4"));
  }

  @Test
  void the_stream_is_written_as_it_is_and_replaces_a_file(@TempDir Path dir) throws IOException {
    byte[] content = {0, 0, 0, 0x20, 'f', 't', 'y', 'p', 1, 2, 3, 4, 5};
    Path stream = Files.write(dir.resolve("stream"), content);
    Path target = Files.write(dir.resolve("out.mp4"), new byte[] {9});
    VideoExport.write(stream, target);
    assertArrayEquals(content, Files.readAllBytes(target));
    assertEquals("mp4", VideoExport.extension(target, null));
  }

  @Test
  void a_failed_writing_leaves_no_file(@TempDir Path dir) {
    Path target = dir.resolve("out.mp4");
    assertThrows(IOException.class, () -> VideoExport.write(dir.resolve("missing"), target));
    assertFalse(Files.exists(target));
  }
}
