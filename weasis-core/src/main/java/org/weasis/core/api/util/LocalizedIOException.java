/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.api.util;

import java.io.IOException;

/**
 * A failure that a dialog shows and that a command may answer: {@link #getMessage()} is in English,
 * for the commands and the logs, and {@link #getLocalizedMessage()} in the language of the
 * interface.
 */
public class LocalizedIOException extends IOException {

  private final String shown;

  /**
   * @param english the text in English, see {@link Bundles#english}
   * @param shown the same text in the language of the interface
   */
  public LocalizedIOException(String english, String shown) {
    this(english, shown, null);
  }

  public LocalizedIOException(String english, String shown, Throwable cause) {
    super(english, cause);
    this.shown = shown;
  }

  @Override
  public String getLocalizedMessage() {
    return shown;
  }

  /** In English, as it goes to the logs. */
  @Override
  public String toString() {
    return getClass().getName() + ": " + getMessage();
  }
}
