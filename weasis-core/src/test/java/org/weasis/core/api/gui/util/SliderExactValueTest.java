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
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.util.ArrayList;
import java.util.List;
import javax.swing.BoundedRangeModel;
import org.junit.jupiter.api.Test;

class SliderExactValueTest {
  private final List<Double> sent = new ArrayList<>();

  private SliderChangeListener slider(boolean exact) {
    // steps of 1000 / 64, wider than the values set below
    SliderChangeListener slider =
        new SliderChangeListener(ActionW.WINDOW, 0.0, 1000.0, 500.0, true, 1.0, 64) {
          @Override
          public void stateChanged(BoundedRangeModel model) {
            sent.add(getRealValue());
          }
        };
    slider.setExactValueKept(exact);
    return slider;
  }

  @Test
  void a_slider_rounds_to_its_steps_by_default() {
    SliderChangeListener slider = slider(false);
    slider.setRealValue(70, false);
    assertNotEquals(70, slider.getRealValue());
  }

  @Test
  void the_exact_value_stays_until_the_slider_moves() {
    SliderChangeListener slider = slider(true);
    slider.setRealValue(70, false);
    assertEquals(70, slider.getRealValue());
    assertEquals(List.of(), sent);

    slider.setSliderValue(slider.getSliderValue() + 1);
    assertEquals(slider.toModelValue(slider.getSliderValue()), slider.getRealValue());
  }

  @Test
  void another_value_on_the_same_step_is_sent_once() {
    SliderChangeListener slider = slider(true);
    slider.setRealValue(70);
    slider.setRealValue(71);
    slider.setRealValue(71);
    assertEquals(List.of(70.0, 71.0), sent);
  }

  @Test
  void a_value_out_of_the_range_is_the_end_of_the_slider() {
    SliderChangeListener slider = slider(true);
    slider.setRealValue(5000, false);
    assertEquals(1000, slider.getRealValue());
  }

  @Test
  void a_new_range_keeps_the_value_given_with_it() {
    SliderChangeListener slider = slider(true);
    slider.setRealMinMaxValue(1, 4000, 350, false);
    assertEquals(350, slider.getRealValue());
    slider.setSliderMinMaxValue(0, 10, 3, false);
    assertEquals(3, slider.getRealValue());
  }
}
