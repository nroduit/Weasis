/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.video.player;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.weasis.dicom.video.player.TransportStream.Coding;

class TransportStreamTest {

  private static final int PACKET = 188;
  private static final int VIDEO_PID = 0x100;

  private static byte[] bytes(int... values) {
    byte[] bytes = new byte[values.length];
    for (int i = 0; i < values.length; i++) {
      bytes[i] = (byte) values[i];
    }
    return bytes;
  }

  /** A unit of a stream: a start code of four bytes, a first byte, then a filling. */
  private static void unit(ByteArrayOutputStream out, int first, int second, int length) {
    out.writeBytes(bytes(0, 0, 0, 1, first, second));
    for (int i = 0; i < length; i++) {
      out.write(0x55 + i % 7);
    }
  }

  /** What was put in a transport stream. */
  private record Read(List<byte[]> pictures, int tables) {}

  /** Reads a transport stream back: the payload of each PES packet of the video. */
  private static Read read(byte[] stream) {
    assertEquals(0, stream.length % PACKET, "whole packets");
    List<byte[]> pictures = new ArrayList<>();
    ByteArrayOutputStream picture = null;
    int tables = 0;
    int expected = -1;
    for (int at = 0; at < stream.length; at += PACKET) {
      assertEquals(0x47, stream[at], "sync byte of the packet at " + at);
      int pid = (stream[at + 1] & 0x1F) << 8 | stream[at + 2] & 0xFF;
      boolean start = (stream[at + 1] & 0x40) != 0;
      int payload = at + 4;
      if ((stream[at + 3] & 0x20) != 0) {
        payload += 1 + (stream[at + 4] & 0xFF);
      }
      if (pid != VIDEO_PID) {
        // A table: a pointer, then a section that ends with its check sum
        int section = payload + 1;
        int length = 3 + ((stream[section + 1] & 0x0F) << 8 | stream[section + 2] & 0xFF);
        assertEquals(0, TransportStream.crc(stream, section, section + length), "check sum");
        tables++;
        continue;
      }
      int counter = stream[at + 3] & 0x0F;
      if (expected >= 0) {
        assertEquals(expected, counter, "continuity of the packet at " + at);
      }
      expected = counter + 1 & 0x0F;
      if (start) {
        if (picture != null) {
          pictures.add(picture.toByteArray());
        }
        picture = new ByteArrayOutputStream();
        assertArrayEquals(
            bytes(0, 0, 1, 0xE0), java.util.Arrays.copyOfRange(stream, payload, payload + 4));
        payload += 9 + (stream[payload + 8] & 0xFF);
      }
      picture.write(stream, payload, at + PACKET - payload);
    }
    if (picture != null) {
      pictures.add(picture.toByteArray());
    }
    return new Read(pictures, tables);
  }

  private static Read wrap(byte[] bare, Coding coding) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    int count = TransportStream.wrap(new ByteArrayInputStream(bare), out, coding);
    Read read = read(out.toByteArray());
    assertEquals(count, read.pictures().size());
    ByteArrayOutputStream all = new ByteArrayOutputStream();
    read.pictures().forEach(all::writeBytes);
    assertArrayEquals(bare, all.toByteArray(), "every byte of the stream, in its order");
    return read;
  }

  @Test
  void the_coding_of_a_bare_stream_is_told_by_its_first_bytes() {
    assertEquals(Coding.MPEG2, TransportStream.coding(bytes(0, 0, 1, 0xB3, 0x16, 0x01)));
    assertEquals(Coding.H264, TransportStream.coding(bytes(0, 0, 0, 1, 0x67, 0x64, 0, 0x28)));
    assertEquals(Coding.H264, TransportStream.coding(bytes(0, 0, 0, 1, 0x09, 0xF0)));
    assertEquals(Coding.HEVC, TransportStream.coding(bytes(0, 0, 0, 1, 0x40, 0x01, 0x0C)));
    // A program stream, an MP4 file and a transport stream have their container
    assertNull(TransportStream.coding(bytes(0, 0, 1, 0xBA, 0x44, 0)));
    assertNull(TransportStream.coding(bytes(0, 0, 0, 0x18, 'f', 't', 'y', 'p')));
    assertNull(TransportStream.coding(bytes(0x47, 0x40, 0, 0x10)));
    assertNull(TransportStream.coding(new byte[0]));
  }

  @Test
  void an_h264_stream_is_cut_before_what_begins_a_picture() throws IOException {
    ByteArrayOutputStream bare = new ByteArrayOutputStream();
    // Parameter sets and a key picture of two slices
    unit(bare, 0x67, 0x64, 20);
    unit(bare, 0x68, 0xEE, 4);
    unit(bare, 0x65, 0x88, 700);
    unit(bare, 0x65, 0x04, 300);
    // A picture of one slice, then one that a delimiter begins
    unit(bare, 0x41, 0x9A, 150);
    unit(bare, 0x09, 0xF0, 0);
    unit(bare, 0x41, 0x9E, 183);
    Read read = wrap(bare.toByteArray(), Coding.H264);
    assertEquals(3, read.pictures().size());
    assertEquals(6 + 20 + 6 + 4 + 6 + 700 + 6 + 300, read.pictures().get(0).length);
    assertEquals(6 + 150, read.pictures().get(1).length);
    assertEquals(2, read.tables());
  }

  @Test
  void a_delimiter_is_added_to_the_pictures_that_have_none() throws IOException {
    ByteArrayOutputStream bare = new ByteArrayOutputStream();
    unit(bare, 0x67, 0x64, 20);
    unit(bare, 0x65, 0x88, 700);
    unit(bare, 0x09, 0xF0, 0);
    unit(bare, 0x41, 0x9E, 183);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    assertEquals(
        2,
        TransportStream.wrap(new ByteArrayInputStream(bare.toByteArray()), out, Coding.H264, true));
    Read read = read(out.toByteArray());
    byte[] delimiter = bytes(0, 0, 0, 1, 0x09, 0xF0);
    byte[] first = read.pictures().get(0);
    assertEquals(6 + 6 + 20 + 6 + 700, first.length);
    assertArrayEquals(delimiter, java.util.Arrays.copyOf(first, 6));
    assertEquals(0x67, first[10] & 0xFF, "the stream follows the delimiter");
    // The delimiter of the stream is kept as the only one
    byte[] second = read.pictures().get(1);
    assertEquals(6 + 6 + 183, second.length);
    assertArrayEquals(delimiter, java.util.Arrays.copyOf(second, 6));
    assertEquals(0x41, second[10] & 0xFF);
  }

  @Test
  void an_mpeg2_stream_is_cut_after_the_slices_of_a_picture() throws IOException {
    ByteArrayOutputStream bare = new ByteArrayOutputStream();
    // A sequence header, a group, a picture of two slices
    unit(bare, 0xB3, 0x16, 60);
    unit(bare, 0xB8, 0x00, 4);
    unit(bare, 0x00, 0x00, 4);
    unit(bare, 0x01, 0x12, 500);
    unit(bare, 0x02, 0x12, 500);
    // A picture with its extension
    unit(bare, 0x00, 0x00, 4);
    unit(bare, 0xB5, 0x8F, 5);
    unit(bare, 0x01, 0x12, 90);
    Read read = wrap(bare.toByteArray(), Coding.MPEG2);
    assertEquals(2, read.pictures().size());
    assertEquals(6 + 4 + 6 + 5 + 6 + 90, read.pictures().get(1).length);
  }

  @Test
  void an_hevc_stream_is_cut_on_the_first_slice_segment_of_a_picture() throws IOException {
    ByteArrayOutputStream bare = new ByteArrayOutputStream();
    // The three parameter sets and a key picture of two slice segments
    unit(bare, 0x40, 0x01, 20);
    unit(bare, 0x42, 0x01, 30);
    unit(bare, 0x44, 0x01, 6);
    bare.writeBytes(bytes(0, 0, 0, 1, 0x26, 0x01, 0xAF, 1, 2, 3));
    bare.writeBytes(bytes(0, 0, 0, 1, 0x26, 0x01, 0x2F, 1, 2, 3));
    // A picture of one segment
    bare.writeBytes(bytes(0, 0, 0, 1, 0x02, 0x01, 0xD0, 1, 2, 3));
    Read read = wrap(bare.toByteArray(), Coding.HEVC);
    assertEquals(2, read.pictures().size());
    assertEquals(10, read.pictures().get(1).length);
  }

  @Test
  void the_tables_are_told_again_in_a_long_stream() throws IOException {
    ByteArrayOutputStream bare = new ByteArrayOutputStream();
    unit(bare, 0x67, 0x64, 20);
    for (int i = 0; i < 40; i++) {
      unit(bare, 0x65, 0x88, 20_000);
    }
    Read read = wrap(bare.toByteArray(), Coding.H264);
    assertEquals(40, read.pictures().size());
    assertTrue(read.tables() > 2, "tables: " + read.tables());
  }
}
