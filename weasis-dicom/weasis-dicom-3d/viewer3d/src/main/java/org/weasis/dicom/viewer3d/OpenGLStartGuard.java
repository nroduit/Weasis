/*
 * Copyright (c) 2022 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.viewer3d;

import org.weasis.core.api.service.WProperties;

/**
 * Remembers the starts of OpenGL that never finished, because a driver took the application down or
 * because it was killed meanwhile. One is tried again; after {@link #MAX_UNFINISHED} in a row the
 * driver is left alone until the application or the operating system changes, or until the user
 * asks for 3D again. A start that finishes with a refusal is not one of them: it is harmless and is
 * tried at each launch, so a new graphics card or driver is found.
 */
final class OpenGLStartGuard {
  static final int MAX_UNFINISHED = 2;
  static final String P_UNFINISHED = "opengl.unfinished.starts"; // NON-NLS
  static final String P_ENVIRONMENT = "opengl.start.environment"; // NON-NLS

  private OpenGLStartGuard() {}

  /**
   * Counts a start; the caller saves the properties before it touches the driver.
   *
   * @return false when OpenGL must not be started
   */
  static boolean begin(WProperties prefs, String environment) {
    int unfinished =
        environment.equals(prefs.getProperty(P_ENVIRONMENT))
            ? prefs.getIntProperty(P_UNFINISHED, 0)
            : 0;
    if (unfinished >= MAX_UNFINISHED) {
      return false;
    }
    prefs.setProperty(P_ENVIRONMENT, environment);
    prefs.putIntProperty(P_UNFINISHED, unfinished + 1);
    return true;
  }

  /** The start finished, whatever it found, or the user asks for a new one. */
  static void reset(WProperties prefs) {
    prefs.putIntProperty(P_UNFINISHED, 0);
  }

  /**
   * Repairs the settings written before this class: two threads starting OpenGL together left it
   * disabled although the start had succeeded. Disabled after a failed start, it cannot be told
   * from a choice of the user and stays disabled.
   */
  static void migrate(WProperties prefs) {
    Object finished = prefs.remove(View3DFactory.P_OPENGL_PREV_INIT);
    if ("true".equals(finished) && !prefs.getBooleanProperty(View3DFactory.P_OPENGL_ENABLE, true)) {
      prefs.putBooleanProperty(View3DFactory.P_OPENGL_ENABLE, true);
    }
  }
}
