/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.main;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.weasis.dicom.explorer.LoadProblem;

@DisplayNameGeneration(ReplaceUnderscores.class)
class ProblemBarTest {

  /** The close button, the one that tries again and the one of the details. */
  private static List<JButton> buttons(Container bar) {
    List<JButton> buttons = new ArrayList<>();
    for (Component c : bar.getComponents()) {
      if (c instanceof JButton b) {
        buttons.add(b);
      } else if (c instanceof JPanel panel) {
        buttons.addAll(buttons(panel));
      }
    }
    return buttons;
  }

  @Test
  void a_problem_stays_until_it_is_closed_or_tried_again() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          ProblemBar bar = new ProblemBar();
          JButton close = buttons(bar).get(0);
          JButton retry = buttons(bar).get(1);
          assertFalse(bar.isVisible());

          bar.addProblem(LoadProblem.error("archive", "damaged", null));
          assertAll(
              () -> assertTrue(bar.isVisible()),
              () -> assertEquals("archive", bar.text()),
              () -> assertFalse(retry.isVisible(), "nothing to try again"));

          AtomicInteger tries = new AtomicInteger();
          bar.addProblem(LoadProblem.error("server", null, tries::incrementAndGet));
          assertAll(
              () -> assertEquals(2, bar.problems().size()), () -> assertTrue(retry.isVisible()));
          retry.doClick();
          assertAll(
              () -> assertEquals(1, tries.get()),
              () -> assertEquals("archive", bar.text(), "not read yet"));

          close.doClick();
          assertAll(() -> assertTrue(bar.problems().isEmpty()), () -> assertFalse(bar.isVisible()));
        });
  }

  @Test
  void the_text_of_a_server_is_not_read_as_html() {
    assertEquals(
        "&lt;img src=x&gt;<br>a &amp; b",
        LoadProblem.error("t", "<img src=x>\na & b", null).details());
  }
}
