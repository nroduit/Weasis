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
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

/** What a video file is, read from its first bytes. */
public final class VideoFiles {
  private static final Set<String> ISO_BOXES =
      Set.of("ftyp", "moov", "mdat", "free", "skip", "wide", "styp"); // NON-NLS

  private VideoFiles() {}

  /**
   * True for an ISO base media file (MP4, MOV): its index gives the place of every frame, so a seek
   * is exact. An MPEG-2 program stream and a bare H.264 sequence have no index.
   */
  public static boolean isIsoMedia(Path file) {
    byte[] head = new byte[8];
    try (InputStream in = Files.newInputStream(file)) {
      if (in.readNBytes(head, 0, 8) < 8) {
        return false;
      }
    } catch (IOException e) {
      return false;
    }
    return isIsoMedia(head);
  }

  public static boolean isIsoMedia(byte[] head) {
    return head.length >= 8
        && ISO_BOXES.contains(new String(head, 4, 4, StandardCharsets.ISO_8859_1));
  }
}
