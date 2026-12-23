/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.launcher;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class UriRelaunchTest {

  /**
   * On Windows the URI relaunch runs the native launcher directly with the URI as one argument,
   * never through {@code cmd /c start} where {@code cmd.exe} could re-parse {@code &}, {@code "} or
   * {@code ^} in a crafted URI and run other commands. Without the launcher path the relaunch is
   * skipped (empty arguments), not handed to a shell.
   */
  @Test
  void windowsRelaunchRunsTheLauncherDirectlyNeverCmd() {
    String appPath = "C:\\Program Files\\Weasis\\Weasis.exe"; // NON-NLS
    String hostile = "weasis://?x\" & calc.exe"; // NON-NLS
    String previous = System.getProperty("jpackage.app-path");
    try {
      System.setProperty("jpackage.app-path", appPath);
      assertArrayEquals(
          new String[] {appPath, hostile}, WeasisLauncher.windowsRelaunchArgs(hostile));

      System.clearProperty("jpackage.app-path");
      assertEquals(0, WeasisLauncher.windowsRelaunchArgs(hostile).length);
    } finally {
      if (previous == null) {
        System.clearProperty("jpackage.app-path");
      } else {
        System.setProperty("jpackage.app-path", previous);
      }
    }
  }
}
