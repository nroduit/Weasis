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

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * Puts a video stream without container (a bare MPEG-2, H.264 or HEVC sequence, as an encoder
 * writes it) into an MPEG-2 transport stream. Media Foundation reads a video only from a container,
 * and so does AVFoundation for H.264 and HEVC: this is the lightest one, written here without
 * decoding anything.
 *
 * <p>The stream is cut into its pictures, each one the payload of a PES packet. The times written
 * are nominal: a bare stream has none, and the player paces its frames by the rate it declares.
 */
public final class TransportStream {

  /** The coding of a bare stream, with its stream type in a transport stream. */
  public enum Coding {
    MPEG2(0x02),
    H264(0x1B),
    HEVC(0x24);

    final int streamType;

    Coding(int streamType) {
      this.streamType = streamType;
    }
  }

  private static final int PACKET = 188;
  private static final int PAT_PID = 0;
  private static final int PMT_PID = 0x1000;
  private static final int VIDEO_PID = 0x100;

  /** The tables are told again after this many packets, for a reader that begins further on. */
  private static final int TABLES_EVERY = 2000;

  /**
   * The clock of a transport stream counts 90000 in a second. A bare stream tells no time: its
   * pictures are given the times of a nominal rate, in the order they are coded, only for the
   * reader to take them one after the other. The player does not use these times.
   */
  private static final long PICTURE_TICKS = 3600;

  private static final long FIRST_TIME = 90_000;
  private static final long CLOCK_LEAD = 45_000;

  private final OutputStream out;
  private final Coding coding;
  private final byte[] packet = new byte[PACKET];
  private final int[] counters = new int[3];
  private int sinceTables;

  /** The picture being read: its bytes and how many of them there are. */
  private byte[] unit = new byte[1 << 16];

  private int length;

  /** Whether the picture being read already holds coded slices. */
  private boolean hasSlices;

  private int pictures;

  /** Whether each picture is told by a delimiter, added to the ones that have none. */
  private final boolean delimited;

  private TransportStream(OutputStream out, Coding coding, boolean delimited) {
    this.out = out;
    this.coding = coding;
    this.delimited = delimited && coding != Coding.MPEG2;
  }

  /**
   * The coding of a bare stream, from its first bytes.
   *
   * @return null when the bytes are not the beginning of a bare stream: a container, or unknown
   */
  static Coding coding(byte[] head) {
    int at = startCode(head);
    if (at < 0 || at + 1 >= head.length) {
      return null;
    }
    int code = head[at] & 0xFF;
    if (code == 0xB3) {
      return Coding.MPEG2;
    }
    if (code >= 0xB9) {
      // A pack or a PES packet: a program stream
      return null;
    }
    // The first unit of an HEVC stream is a parameter set or a delimiter, of the layer 0
    boolean hevc = (code == 0x40 || code == 0x42 || code == 0x46) && head[at + 1] == 1;
    if (hevc) {
      return Coding.HEVC;
    }
    int type = code & 0x1F;
    return (code & 0x80) == 0 && type >= 1 && type <= 9 ? Coding.H264 : null;
  }

  /** Index of the byte after the start code a stream begins with, or -1. */
  private static int startCode(byte[] head) {
    int at = 0;
    while (at < head.length && at < 8 && head[at] == 0) {
      at++;
    }
    return at >= 2 && at < head.length && head[at] == 1 ? at + 1 : -1;
  }

  /** The coding of a file that holds a bare stream, or null for any other file. */
  public static Coding coding(Path file) {
    byte[] head = new byte[16];
    try (InputStream in = Files.newInputStream(file)) {
      int count = in.readNBytes(head, 0, head.length);
      return coding(count == head.length ? head : Arrays.copyOf(head, count));
    } catch (IOException e) {
      return null;
    }
  }

  /**
   * Writes a bare stream as a transport stream.
   *
   * @return the number of pictures written
   */
  public static int wrap(Path source, Path target, Coding coding) throws IOException {
    return wrap(source, target, coding, false);
  }

  /**
   * Writes a bare stream as a transport stream.
   *
   * @param delimited true to begin every H.264 or HEVC picture with an access unit delimiter, as
   *     the standard of the transport streams asks: AVFoundation finds no video without them
   * @return the number of pictures written
   */
  public static int wrap(Path source, Path target, Coding coding, boolean delimited)
      throws IOException {
    try (InputStream in = Files.newInputStream(source);
        OutputStream out = new BufferedOutputStream(Files.newOutputStream(target), 1 << 16)) {
      return wrap(in, out, coding, delimited);
    }
  }

  static int wrap(InputStream in, OutputStream out, Coding coding) throws IOException {
    return wrap(in, out, coding, false);
  }

  static int wrap(InputStream in, OutputStream out, Coding coding, boolean delimited)
      throws IOException {
    TransportStream stream = new TransportStream(out, coding, delimited);
    stream.tables();
    // Bytes since the last start code: -1 before the first one
    int sinceCode = -1;
    int zeros = 0;
    byte[] buffer = new byte[1 << 16];
    int count;
    while ((count = in.read(buffer)) >= 0) {
      for (int i = 0; i < count; i++) {
        byte value = buffer[i];
        stream.add(value);
        if (sinceCode >= 0 && ++sinceCode == 3) {
          stream.unitBegins();
          sinceCode = -1;
        }
        if (value == 0) {
          zeros++;
        } else {
          if (value == 1 && zeros >= 2) {
            sinceCode = 0;
          }
          zeros = 0;
        }
      }
    }
    stream.flush(stream.length);
    return stream.pictures;
  }

  private void add(byte value) {
    if (length == unit.length) {
      unit = Arrays.copyOf(unit, 2 * length);
    }
    unit[length++] = value;
  }

  /** Looks at the unit whose first three bytes were just read, and ends the picture before it. */
  private void unitBegins() throws IOException {
    int first = unit[length - 3] & 0xFF;
    boolean slice;
    boolean begins;
    switch (coding) {
      case MPEG2 -> {
        slice = first >= 0x01 && first <= 0xAF;
        // Whatever follows the slices of a picture belongs to the next one
        begins = !slice;
      }
      case H264 -> {
        int type = first & 0x1F;
        slice = type >= 1 && type <= 5;
        // A slice that begins on the first block, or what comes before the slices of a picture
        begins =
            slice
                ? (unit[length - 2] & 0x80) != 0
                : type >= 6 && type <= 9 || type >= 14 && type <= 18;
      }
      default -> {
        int type = (first >> 1) & 0x3F;
        slice = type < 32;
        begins =
            slice
                ? (unit[length - 1] & 0x80) != 0
                : type >= 32 && type <= 37 || type == 39 || type >= 41 && type <= 44;
      }
    }
    if (begins && hasSlices) {
      // The start code is three bytes, after a zero byte when it is written on four
      int codeStart = length - 6;
      if (codeStart > 0 && unit[codeStart - 1] == 0) {
        codeStart--;
      }
      flush(codeStart);
      hasSlices = false;
    }
    hasSlices |= slice;
  }

  /** Writes the first bytes of the unit buffer as a PES packet and keeps the rest. */
  private void flush(int count) throws IOException {
    if (count <= 0) {
      return;
    }
    if (sinceTables >= TABLES_EVERY) {
      tables();
    }
    long time = FIRST_TIME + pictures * PICTURE_TICKS;
    // A PES packet of a video stream, of any length, with its time
    byte[] delimiter = delimited && !beginsWithDelimiter(count) ? delimiter() : new byte[0];
    byte[] header = {
      0,
      0,
      1,
      (byte) 0xE0,
      0,
      0,
      (byte) 0x80,
      (byte) 0x80,
      5,
      (byte) (0x21 | time >> 29 & 0x0E),
      (byte) (time >> 22),
      (byte) (0x01 | time >> 14 & 0xFE),
      (byte) (time >> 7),
      (byte) (0x01 | time << 1 & 0xFE)
    };
    if (delimiter.length > 0) {
      header = Arrays.copyOf(header, header.length + delimiter.length);
      System.arraycopy(delimiter, 0, header, header.length - delimiter.length, delimiter.length);
    }
    int headerAt = 0;
    int at = 0;
    boolean start = true;
    while (at < count) {
      int payload = header.length - headerAt + count - at;
      // The first packet of a picture tells the clock, in an adaptation field of eight bytes
      int room = PACKET - 4 - (start ? 8 : 0);
      int stuffing = Math.max(0, room - payload);
      boolean adaptation = start || stuffing > 0;
      begin(VIDEO_PID, start, adaptation);
      int fill = 4;
      if (adaptation) {
        int fieldLength = start ? 7 + stuffing : stuffing - 1;
        packet[fill++] = (byte) fieldLength;
        if (fieldLength > 0) {
          packet[fill++] = (byte) (start ? 0x10 : 0);
          if (start) {
            long clock = time - CLOCK_LEAD;
            packet[fill++] = (byte) (clock >> 25);
            packet[fill++] = (byte) (clock >> 17);
            packet[fill++] = (byte) (clock >> 9);
            packet[fill++] = (byte) (clock >> 1);
            packet[fill++] = (byte) (clock << 7 | 0x7E);
            packet[fill++] = 0;
          }
          int end = 5 + fieldLength;
          Arrays.fill(packet, fill, end, (byte) 0xFF);
          fill = end;
        }
      }
      while (headerAt < header.length && fill < PACKET) {
        packet[fill++] = header[headerAt++];
      }
      int copied = Math.min(PACKET - fill, count - at);
      System.arraycopy(unit, at, packet, fill, copied);
      at += copied;
      out.write(packet);
      sinceTables++;
      start = false;
    }
    System.arraycopy(unit, count, unit, 0, length - count);
    length -= count;
    pictures++;
  }

  /** The unit that tells a picture begins, which may hold slices of any kind. */
  private byte[] delimiter() {
    return coding == Coding.H264
        ? new byte[] {0, 0, 0, 1, 0x09, (byte) 0xF0}
        : new byte[] {0, 0, 0, 1, 0x46, 0x01, 0x50};
  }

  /** Whether the first unit of the picture in the buffer is a delimiter. */
  private boolean beginsWithDelimiter(int count) {
    int at = 0;
    while (at < count && unit[at] == 0) {
      at++;
    }
    if (at < 2 || at + 1 >= count || unit[at] != 1) {
      return false;
    }
    int first = unit[at + 1] & 0xFF;
    return coding == Coding.H264 ? (first & 0x1F) == 9 : (first >> 1 & 0x3F) == 35;
  }

  /** Writes the four bytes a packet begins with. */
  private void begin(int pid, boolean start, boolean adaptation) {
    int index = pid == PAT_PID ? 0 : pid == PMT_PID ? 1 : 2;
    packet[0] = 0x47;
    packet[1] = (byte) ((start ? 0x40 : 0) | pid >> 8);
    packet[2] = (byte) pid;
    packet[3] = (byte) ((adaptation ? 0x30 : 0x10) | counters[index]);
    counters[index] = (counters[index] + 1) & 0xF;
  }

  /** Writes the two tables that tell what the stream holds: one program of one video stream. */
  private void tables() throws IOException {
    sinceTables = 0;
    // Program association: the program 1 is described in the packets of PMT_PID
    section(
        PAT_PID,
        new byte[] {
          0,
          (byte) 0xB0,
          13,
          0,
          1,
          (byte) 0xC1,
          0,
          0,
          0,
          1,
          (byte) (0xE0 | PMT_PID >> 8),
          (byte) PMT_PID
        });
    // Program map: its clock and its only stream are in the packets of VIDEO_PID
    section(
        PMT_PID,
        new byte[] {
          2,
          (byte) 0xB0,
          18,
          0,
          1,
          (byte) 0xC1,
          0,
          0,
          (byte) (0xE0 | VIDEO_PID >> 8),
          (byte) VIDEO_PID,
          (byte) 0xF0,
          0,
          (byte) coding.streamType,
          (byte) (0xE0 | VIDEO_PID >> 8),
          (byte) VIDEO_PID,
          (byte) 0xF0,
          0
        });
  }

  private void section(int pid, byte[] section) throws IOException {
    begin(pid, true, false);
    packet[4] = 0;
    System.arraycopy(section, 0, packet, 5, section.length);
    int end = 5 + section.length;
    int crc = crc(packet, 5, end);
    packet[end++] = (byte) (crc >> 24);
    packet[end++] = (byte) (crc >> 16);
    packet[end++] = (byte) (crc >> 8);
    packet[end++] = (byte) crc;
    Arrays.fill(packet, end, PACKET, (byte) 0xFF);
    out.write(packet);
  }

  /** The check sum of a table of MPEG-2 (ISO/IEC 13818-1, annex A). */
  static int crc(byte[] bytes, int from, int to) {
    int crc = 0xFFFFFFFF;
    for (int i = from; i < to; i++) {
      crc ^= bytes[i] << 24;
      for (int bit = 0; bit < 8; bit++) {
        crc = crc < 0 ? crc << 1 ^ 0x04C11DB7 : crc << 1;
      }
    }
    return crc;
  }
}
