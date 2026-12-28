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

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Puts the index of an MP4 file (its {@code moov} box) before the pictures (the {@code mdat} box).
 * The writer of Windows leaves it at the end, where a player that reads the file from a server must
 * fetch it before it shows anything.
 */
final class Mp4Index {
  private static final int HEADER = 8;

  /** The boxes of the index that hold other boxes, down to the tables of chunk offsets. */
  private static final Set<String> CONTAINERS = Set.of("trak", "mdia", "minf", "stbl"); // NON-NLS

  private record Box(String type, long start, long size) {}

  private Mp4Index() {}

  /**
   * Rewrites a file with its index first; nothing when it is there already.
   *
   * @throws IOException when the file cannot be read or written, or is not what the writer of
   *     Windows makes; the file is then left as it was
   */
  static void moveFirst(Path file) throws IOException {
    Path moved = file.resolveSibling(file.getFileName() + ".moov"); // NON-NLS
    try (FileChannel in = FileChannel.open(file, StandardOpenOption.READ)) {
      List<Box> boxes = boxes(in);
      Box index = find(boxes, "moov"); // NON-NLS
      Box data = find(boxes, "mdat"); // NON-NLS
      if (index == null || data == null) {
        throw new IOException("no index or no pictures"); // NON-NLS
      }
      if (index.start() < data.start()) {
        return;
      }
      if (index.size() > Integer.MAX_VALUE - HEADER) {
        throw new IOException("index too large"); // NON-NLS
      }
      ByteBuffer moov = ByteBuffer.allocate((int) index.size());
      read(in, moov, index.start());
      // The pictures move by the size of the index put before them
      shift(moov, HEADER, moov.capacity(), index.size());
      try (FileChannel out =
          FileChannel.open(
              moved,
              StandardOpenOption.CREATE,
              StandardOpenOption.TRUNCATE_EXISTING,
              StandardOpenOption.WRITE)) {
        copy(in, out, 0, data.start());
        moov.rewind();
        while (moov.hasRemaining()) {
          out.write(moov);
        }
        copy(in, out, data.start(), index.start() - data.start());
        long after = index.start() + index.size();
        copy(in, out, after, in.size() - after);
      }
    } catch (IOException | RuntimeException e) {
      Files.deleteIfExists(moved);
      throw e instanceof IOException known ? known : new IOException(e);
    }
    Files.move(moved, file, StandardCopyOption.REPLACE_EXISTING);
  }

  /** The boxes of a file, in their order. */
  static List<Box> boxes(FileChannel in) throws IOException {
    List<Box> boxes = new ArrayList<>();
    long length = in.size();
    long at = 0;
    ByteBuffer header = ByteBuffer.allocate(16);
    while (at + HEADER <= length) {
      header.clear();
      header.limit((int) Math.min(16, length - at));
      read(in, header, at);
      long size = header.getInt(0) & 0xFFFFFFFFL;
      if (size == 1 && header.limit() == 16) {
        size = header.getLong(8);
      } else if (size == 0) {
        size = length - at;
      }
      if (size < HEADER || at + size > length) {
        throw new IOException("box at " + at); // NON-NLS
      }
      boxes.add(new Box(type(header, 4), at, size));
      at += size;
    }
    return boxes;
  }

  /** The names of the boxes of a file, in their order. */
  static List<String> names(Path file) throws IOException {
    try (FileChannel in = FileChannel.open(file, StandardOpenOption.READ)) {
      return boxes(in).stream().map(Box::type).toList();
    }
  }

  private static Box find(List<Box> boxes, String type) {
    return boxes.stream().filter(box -> box.type().equals(type)).findFirst().orElse(null);
  }

  private static String type(ByteBuffer bytes, int at) {
    byte[] name = new byte[4];
    bytes.get(at, name);
    return new String(name, StandardCharsets.ISO_8859_1);
  }

  private static void read(FileChannel in, ByteBuffer bytes, long position) throws IOException {
    while (bytes.hasRemaining()) {
      int count = in.read(bytes, position + bytes.position());
      if (count < 0) {
        throw new IOException("end of file"); // NON-NLS
      }
    }
  }

  private static void copy(FileChannel in, FileChannel out, long position, long count)
      throws IOException {
    long done = 0;
    while (done < count) {
      long copied = in.transferTo(position + done, count - done, out);
      if (copied <= 0) {
        throw new IOException("end of file"); // NON-NLS
      }
      done += copied;
    }
  }

  /** Adds a number of bytes to the offsets of the chunks, in the boxes between two positions. */
  private static void shift(ByteBuffer moov, int from, int to, long by) throws IOException {
    int at = from;
    while (at + HEADER <= to) {
      long size = moov.getInt(at) & 0xFFFFFFFFL;
      if (size < HEADER || at + size > to) {
        throw new IOException("box of the index at " + at); // NON-NLS
      }
      String type = type(moov, at + 4);
      int end = (int) (at + size);
      if (CONTAINERS.contains(type)) {
        shift(moov, at + HEADER, end, by);
      } else if ("stco".equals(type) || "co64".equals(type)) { // NON-NLS
        // A version and flags, the number of offsets, then the offsets
        boolean wide = "co64".equals(type); // NON-NLS
        int count = moov.getInt(at + 12);
        int offset = at + 16;
        if (count < 0 || offset + (long) count * (wide ? 8 : 4) > end) {
          throw new IOException("chunk offsets at " + at); // NON-NLS
        }
        for (int i = 0; i < count; i++) {
          if (wide) {
            moov.putLong(offset, moov.getLong(offset) + by);
            offset += 8;
          } else {
            long moved = (moov.getInt(offset) & 0xFFFFFFFFL) + by;
            if (moved > 0xFFFFFFFFL) {
              throw new IOException("chunk offset too large"); // NON-NLS
            }
            moov.putInt(offset, (int) moved);
            offset += 4;
          }
        }
      }
      at = end;
    }
  }
}
