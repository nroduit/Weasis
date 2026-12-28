/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.video.stream;

import java.io.IOException;
import java.io.InputStream;

/**
 * Asks a server for a part of a video stream, with the credentials and the network settings of the
 * node the video comes from. {@link RangeSource} only knows this interface.
 */
@FunctionalInterface
public interface RangeRequester {

  /**
   * The answer to a request.
   *
   * @param status the HTTP status
   * @param contentRange the Content-Range header, or null
   * @param eTag the ETag header, or null
   * @param contentLength the Content-Length header, or -1
   * @param body the bytes of the answer, to close
   */
  record Answer(int status, String contentRange, String eTag, long contentLength, InputStream body)
      implements AutoCloseable {
    @Override
    public void close() throws IOException {
      body.close();
    }
  }

  /**
   * Asks for the bytes from {@code first} to {@code last}, both included.
   *
   * @param eTag the validator of the answers received before, for an If-Range header, or null
   * @throws IOException when the server cannot be reached or answers with an error status
   */
  Answer get(long first, long last, String eTag) throws IOException;
}
