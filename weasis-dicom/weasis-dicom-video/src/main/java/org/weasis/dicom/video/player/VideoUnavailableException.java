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

/**
 * The video cannot be played in the view. {@link #getMessage()} is in English, for the logs and the
 * commands; {@link #getLocalizedMessage()} is what the view shows to the reader.
 */
public class VideoUnavailableException extends Exception {

  private final transient String shown;

  public VideoUnavailableException(String message) {
    super(message);
    this.shown = null;
  }

  /**
   * @param english the text in English, see {@code Bundles.english}
   * @param shown the same text in the language of the interface
   */
  public VideoUnavailableException(String english, String shown) {
    super(english);
    this.shown = shown;
  }

  public VideoUnavailableException(String message, Throwable cause) {
    super(message, cause);
    this.shown = null;
  }

  @Override
  public String getLocalizedMessage() {
    return shown == null ? getMessage() : shown;
  }
}
