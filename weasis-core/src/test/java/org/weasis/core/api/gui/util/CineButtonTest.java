/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.api.gui.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import javax.swing.BoundedRangeModel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class CineButtonTest {
  private static final String PLAY = ActionW.CINESTART.getTitle();
  private static final String PAUSE = ActionW.CINESTOP.getTitle();

  private SliderCineListener cine;

  private SliderCineListener cine(int images) {
    cine =
        new SliderCineListener(
            ActionW.SCROLL_SERIES, 1, images, 1, 20.0, SliderCineListener.TIME.SECOND) {
          @Override
          public void stateChanged(BoundedRangeModel model) {
            // nothing to show
          }
        };
    cine.enableAction(true);
    SliderCineListener listener = cine;
    cine.setCineControl(
        new SliderCineListener.CineControl() {
          private boolean playing;

          @Override
          public void start() {
            playing = true;
            listener.updateCineState();
          }

          @Override
          public void stop() {
            playing = false;
            listener.updateCineState();
          }

          @Override
          public boolean isPlaying() {
            return playing;
          }

          @Override
          public double reachedRate() {
            return 0;
          }

          @Override
          public void speedChanged(double speed) {}

          @Override
          public void sweepChanged(boolean sweep) {}

          @Override
          public void stepped() {
            stop();
          }
        });
    return cine;
  }

  @AfterEach
  void stop() {
    cine.stop();
  }

  private static String shown(CineButton button) {
    GuiExecutor.invokeAndWait(() -> {}); // the state is updated in the event thread
    return button.getToolTipText();
  }

  @Test
  void a_click_plays_and_the_next_one_pauses() {
    CineButton button = cine(10).createCineButton(true);
    assertEquals(PLAY, shown(button));

    GuiExecutor.invokeAndWait(button::doClick);
    assertTrue(cine.isCining());
    assertEquals(PAUSE, shown(button));

    GuiExecutor.invokeAndWait(button::doClick);
    assertFalse(cine.isCining());
    assertEquals(PLAY, shown(button));
  }

  @Test
  void every_button_follows_a_cine_started_or_stopped_elsewhere() {
    CineButton toolbar = cine(10).createCineButton(true);
    CineButton panel = cine.createCineButton(false);

    cine.start();
    assertEquals(PAUSE, shown(toolbar));
    assertEquals(PAUSE, shown(panel));

    cine.stop();
    assertEquals(PLAY, shown(toolbar));
    assertEquals(PLAY, shown(panel));
  }

  @Test
  void a_button_created_during_the_cine_offers_to_pause() {
    cine(10).start();
    assertEquals(PAUSE, shown(cine.createCineButton(false)));
  }

  @Test
  void a_single_image_does_not_play() {
    CineButton button = cine(1).createCineButton(true);
    GuiExecutor.invokeAndWait(button::doClick);
    assertFalse(cine.isCining());
    assertEquals(PLAY, shown(button));
  }

  @Test
  void the_command_is_the_same_in_both_states() {
    CineButton button = cine(10).createCineButton(true);
    cine.start();
    shown(button);
    assertEquals(ActionW.CINESTART.cmd(), button.getActionCommand());
  }
}
