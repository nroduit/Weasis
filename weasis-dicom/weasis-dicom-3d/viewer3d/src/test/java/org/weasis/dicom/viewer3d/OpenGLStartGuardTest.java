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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.weasis.core.api.service.WProperties;

@DisplayNameGeneration(ReplaceUnderscores.class)
class OpenGLStartGuardTest {
  private final WProperties prefs = new WProperties();

  @Test
  void one_unfinished_start_is_tried_again_and_two_are_not() {
    assertTrue(OpenGLStartGuard.begin(prefs, "5.0"));
    assertTrue(OpenGLStartGuard.begin(prefs, "5.0"));
    assertFalse(OpenGLStartGuard.begin(prefs, "5.0"));
    assertFalse(OpenGLStartGuard.begin(prefs, "5.0"));
  }

  @Test
  void another_version_or_a_request_of_the_user_tries_again() {
    OpenGLStartGuard.begin(prefs, "5.0");
    OpenGLStartGuard.begin(prefs, "5.0");
    assertTrue(OpenGLStartGuard.begin(prefs, "5.1"));
    assertTrue(OpenGLStartGuard.begin(prefs, "5.1"));
    assertFalse(OpenGLStartGuard.begin(prefs, "5.1"));
    OpenGLStartGuard.reset(prefs);
    assertTrue(OpenGLStartGuard.begin(prefs, "5.1"));
  }

  @Test
  void a_finished_start_leaves_nothing_behind() {
    for (int i = 0; i < 5; i++) {
      assertTrue(OpenGLStartGuard.begin(prefs, "5.0"));
      OpenGLStartGuard.reset(prefs);
    }
  }

  @ParameterizedTest
  @CsvSource({"false,true,true", "false,false,false", "true,true,true", "true,false,true"})
  void only_the_disabling_nobody_chose_is_repaired(boolean enabled, boolean finished, boolean now) {
    prefs.putBooleanProperty(View3DFactory.P_OPENGL_ENABLE, enabled);
    prefs.putBooleanProperty(View3DFactory.P_OPENGL_PREV_INIT, finished);
    OpenGLStartGuard.migrate(prefs);
    assertEquals(now, prefs.getBooleanProperty(View3DFactory.P_OPENGL_ENABLE, true));
    assertNull(prefs.getProperty(View3DFactory.P_OPENGL_PREV_INIT));
    // a choice made since then is kept
    prefs.putBooleanProperty(View3DFactory.P_OPENGL_ENABLE, false);
    OpenGLStartGuard.migrate(prefs);
    assertFalse(prefs.getBooleanProperty(View3DFactory.P_OPENGL_ENABLE, true));
  }
}
