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

import java.net.URI;
import java.nio.file.Path;

/**
 * Where the stream of a video is read: a file, or an address when the video is left on its server
 * and read by pieces.
 *
 * @param file the file of the stream, null for an address
 * @param address the address of the stream, null for a file
 * @param isoMedia whether the stream is an ISO base media file (MP4, MOV), which has an index
 */
public record VideoLocation(Path file, URI address, boolean isoMedia) {

  public static VideoLocation of(Path file) {
    return new VideoLocation(file, null, VideoFiles.isIsoMedia(file));
  }

  /** The location as the video frameworks take it. */
  public String uri() {
    return file != null ? file.toAbsolutePath().toUri().toASCIIString() : address.toASCIIString();
  }

  @Override
  public String toString() {
    return file != null ? file.toString() : "a video on its server"; // NON-NLS
  }
}
