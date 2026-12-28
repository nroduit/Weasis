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
}
