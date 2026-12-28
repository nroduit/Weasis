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

import java.io.IOException;

/**
 * Writes pictures as a video file with the encoder of the system: H.264 High Profile in an MP4 file
 * whose index comes first. The pictures are encoded as they come, so the length of a video is
 * bounded by the disk and not by the memory.
 */
public interface VideoEncoder extends AutoCloseable {

  /** How much the video is compressed. */
  enum Quality {
    SMALLER,
    BALANCED,
    HIGHER
  }

  /**
   * Adds a picture.
   *
   * @param bgr the pixels, three bytes for each, blue first, rows of {@code width * 3} bytes
   * @param duration how long the picture is shown, in nanoseconds
   */
  void write(byte[] bgr, long duration) throws IOException;

  /** Finishes the file. */
  @Override
  void close() throws IOException;

  /** Stops and deletes what was written. */
  void abort();

  /**
   * Converts a picture to the layout the encoders of Windows and macOS take: a plane of luma, then
   * a plane of half the rows where the two chroma values of each square of four pixels follow each
   * other (NV12).
   *
   * @param bgr three bytes a pixel, blue first, rows of {@code width * 3} bytes
   * @param planes receives {@code width * height * 3 / 2} bytes
   */
  static void toPlanes(byte[] bgr, int width, int height, byte[] planes) {
    int chroma = width * height;
    for (int y = 0; y < height; y += 2) {
      for (int x = 0; x < width; x += 2) {
        int blue = 0;
        int green = 0;
        int red = 0;
        for (int row = y; row < y + 2; row++) {
          for (int column = x; column < x + 2; column++) {
            int at = (row * width + column) * 3;
            int b = bgr[at] & 0xFF;
            int g = bgr[at + 1] & 0xFF;
            int r = bgr[at + 2] & 0xFF;
            // BT.709, black at 16 and white at 235
            planes[row * width + column] = (byte) ((47 * r + 157 * g + 16 * b + 128 >> 8) + 16);
            blue += b;
            green += g;
            red += r;
          }
        }
        blue = blue + 2 >> 2;
        green = green + 2 >> 2;
        red = red + 2 >> 2;
        planes[chroma++] = (byte) ((-26 * red - 87 * green + 112 * blue + 128 >> 8) + 128);
        planes[chroma++] = (byte) ((112 * red - 102 * green - 10 * blue + 128 >> 8) + 128);
      }
    }
  }
}
