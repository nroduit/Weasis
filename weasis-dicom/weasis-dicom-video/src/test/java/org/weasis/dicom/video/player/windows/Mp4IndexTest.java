/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.video.player.windows;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class Mp4IndexTest {

  @TempDir Path folder;

  private static byte[] box(String type, byte[]... parts) {
    ByteArrayOutputStream body = new ByteArrayOutputStream();
    for (byte[] part : parts) {
      body.writeBytes(part);
    }
    return ByteBuffer.allocate(8 + body.size())
        .putInt(8 + body.size())
        .put(type.getBytes(StandardCharsets.ISO_8859_1))
        .put(body.toByteArray())
        .array();
  }

  /** A table of chunk offsets of four bytes. */
  private static byte[] offsets(int... values) {
    ByteBuffer table = ByteBuffer.allocate(8 + 4 * values.length).putInt(0).putInt(values.length);
    for (int value : values) {
      table.putInt(value);
    }
    return box("stco", table.array());
  }

  /** A table of chunk offsets of eight bytes. */
  private static byte[] wideOffsets(long... values) {
    ByteBuffer table = ByteBuffer.allocate(8 + 8 * values.length).putInt(0).putInt(values.length);
    for (long value : values) {
      table.putLong(value);
    }
    return box("co64", table.array());
  }

  private static byte[] track(byte[] table) {
    return box(
        "trak",
        box("tkhd", new byte[12]),
        box("mdia", box("minf", box("stbl", box("stsd", new byte[4]), table))));
  }

  private static byte[] join(byte[]... parts) {
    ByteArrayOutputStream all = new ByteArrayOutputStream();
    for (byte[] part : parts) {
      all.writeBytes(part);
    }
    return all.toByteArray();
  }

  private static int indexOf(byte[] bytes, String type) {
    byte[] name = type.getBytes(StandardCharsets.ISO_8859_1);
    for (int i = 0; i + 4 <= bytes.length; i++) {
      if (Arrays.equals(bytes, i, i + 4, name, 0, 4)) {
        return i;
      }
    }
    return -1;
  }

  @Test
  void the_index_goes_before_the_pictures_and_still_points_to_them() throws IOException {
    byte[] type = box("ftyp", new byte[8]);
    byte[] pictures = new byte[100];
    for (int i = 0; i < pictures.length; i++) {
      pictures[i] = (byte) i;
    }
    byte[] data = box("mdat", pictures);
    // Two chunks of pictures at the bytes 10 and 60 of the data, and one of sound at 90
    int first = type.length + 8;
    byte[] index =
        box(
            "moov",
            box("mvhd", new byte[20]),
            track(offsets(first + 10, first + 60)),
            track(wideOffsets(first + 90)));
    Path file = folder.resolve("last.mp4");
    Files.write(file, join(type, data, index));

    Mp4Index.moveFirst(file);

    assertEquals(List.of("ftyp", "moov", "mdat"), Mp4Index.names(file));
    byte[] moved = Files.readAllBytes(file);
    assertEquals(type.length + data.length + index.length, moved.length);
    ByteBuffer bytes = ByteBuffer.wrap(moved);
    int table = indexOf(moved, "stco");
    assertEquals(2, bytes.getInt(table + 8));
    assertEquals(10, moved[bytes.getInt(table + 12)], "the first chunk is where its offset tells");
    assertEquals(60, moved[bytes.getInt(table + 16)]);
    int wide = indexOf(moved, "co64");
    assertEquals(90, moved[(int) bytes.getLong(wide + 12)]);
    try (var list = Files.list(folder)) {
      assertEquals(1, list.count(), "nothing is left beside the file");
    }
  }

  @Test
  void a_file_with_its_index_first_is_left_as_it_is() throws IOException {
    byte[] type = box("ftyp", new byte[8]);
    byte[] index = box("moov", track(offsets(type.length + 100)));
    byte[] content = join(type, index, box("mdat", new byte[16]));
    Path file = folder.resolve("first.mp4");
    Files.write(file, content);

    Mp4Index.moveFirst(file);

    assertArrayEquals(content, Files.readAllBytes(file));
  }

  @Test
  void a_file_that_is_not_an_mp4_is_refused_and_kept() throws IOException {
    byte[] content = join(box("ftyp", new byte[8]), box("mdat", new byte[16]));
    Path file = folder.resolve("none.mp4");
    Files.write(file, content);

    assertThrows(IOException.class, () -> Mp4Index.moveFirst(file));

    assertArrayEquals(content, Files.readAllBytes(file));
    try (var list = Files.list(folder)) {
      assertEquals(1, list.count());
    }
  }
}
