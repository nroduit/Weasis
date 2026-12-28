/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.wsi.source;

import java.io.IOException;
import java.util.List;
import org.dcm4che3.img.stream.BytesWithImageDescriptor;
import org.weasis.dicom.wsi.model.Slide;

/**
 * The encoded frames of the instances of a slide series, by SOP Instance UID. Reads block and are
 * safe from several threads.
 */
public interface FrameStore extends AutoCloseable {

  /** Receives the frames of a read one by one, as they arrive, on the thread of the read. */
  @FunctionalInterface
  interface FrameReceiver {
    /**
     * @param frameNumber the number asked for, from 1
     * @param frame what decodes it, at the index {@code frameNumber - 1}
     */
    void frameRead(int frameNumber, BytesWithImageDescriptor frame);
  }

  /** The slides of the series, the largest first. */
  List<Slide> slides();

  /**
   * One frame of an instance, to decode at the index {@code frameNumber - 1}.
   *
   * @param frameNumber the frame, from 1
   * @throws IOException when the instance or the frame cannot be read
   */
  BytesWithImageDescriptor frame(String sopInstanceUID, int frameNumber) throws IOException;

  /**
   * Reads several frames of an instance.
   *
   * @param ticket stops the read when it is cancelled: the frames left are not received
   * @throws IOException when a frame cannot be read; the ones before it were received
   */
  default void frames(
      String sopInstanceUID, List<Integer> frameNumbers, FrameReceiver receiver, ReadTicket ticket)
      throws IOException {
    for (int number : frameNumbers) {
      if (ticket.isCancelled()) {
        return;
      }
      receiver.frameRead(number, frame(sopInstanceUID, number));
    }
  }

  /** Whether the frames come from a server: reading several at once and giving up is worth it. */
  default boolean isRemote() {
    return false;
  }

  /** Whether a frame was read as a lossy rendering of the server, not as it is stored. */
  default boolean isRendered() {
    return false;
  }

  @Override
  void close();
}
