/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.editor.image;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.weasis.core.api.gui.util.ActionW;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.service.UICore;
import org.weasis.core.api.service.WProperties;

/** The last two actions of the left mouse button, which one key swaps. */
@DisplayNameGeneration(ReplaceUnderscores.class)
class SwapMouseActionTest {

  private MockedStatic<GuiUtils> gui;
  private MouseActions actions;

  @BeforeEach
  void setUp() {
    UICore core = mock(UICore.class);
    when(core.getSystemPreferences()).thenReturn(new WProperties());
    gui = mockStatic(GuiUtils.class, CALLS_REAL_METHODS);
    gui.when(GuiUtils::getUICore).thenReturn(core);
    actions = new MouseActions(null);
  }

  @AfterEach
  void tearDown() {
    gui.close();
  }

  @Test
  void nothing_to_swap_before_the_first_change() {
    assertNull(actions.getFormerLeft());
  }

  @Test
  void the_former_action_is_the_one_before_the_last_change() {
    actions.setAction(MouseActions.T_LEFT, ActionW.MEASURE.cmd());
    actions.setAction(MouseActions.T_LEFT, ActionW.MEASURE.cmd());
    assertEquals(ActionW.WINLEVEL.cmd(), actions.getFormerLeft());
    actions.setAction(MouseActions.T_LEFT, actions.getFormerLeft());
    assertEquals(ActionW.WINLEVEL.cmd(), actions.getLeft());
    assertEquals(ActionW.MEASURE.cmd(), actions.getFormerLeft());
  }

  @Test
  void the_other_buttons_do_not_count() {
    actions.setAction(MouseActions.T_MIDDLE, ActionW.ZOOM.cmd());
    assertNull(actions.getFormerLeft());
  }

  @Test
  void a_drawing_gives_back_the_last_action_that_does_not_draw() {
    assertTrue(actions.getLeftAfterDrawing().isEmpty(), "the button does not draw");
    actions.setAction(MouseActions.T_LEFT, ActionW.ZOOM.cmd());
    actions.setAction(MouseActions.T_LEFT, ActionW.MEASURE.cmd());
    actions.setAction(MouseActions.T_LEFT, ActionW.DRAW.cmd());
    assertEquals(ActionW.ZOOM.cmd(), actions.getLeftAfterDrawing().orElseThrow());
    actions.setAction(MouseActions.T_LEFT, ActionW.PAN.cmd());
    assertTrue(actions.getLeftAfterDrawing().isEmpty(), "chosen by the user");
  }
}
