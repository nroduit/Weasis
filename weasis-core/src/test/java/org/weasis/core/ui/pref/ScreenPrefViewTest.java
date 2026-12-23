/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.pref;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.text.NumberFormat;
import java.util.Locale;
import javax.swing.JFormattedTextField;
import org.junit.jupiter.api.Test;

/** The length typed for the spatial calibration of a screen. */
class ScreenPrefViewTest {

  private static JFormattedTextField field(long value) {
    JFormattedTextField field = new JFormattedTextField(NumberFormat.getIntegerInstance(Locale.US));
    field.setValue(value);
    return field;
  }

  @Test
  void typedLengthIsReadBeforeTheFieldLosesTheFocus() {
    JFormattedTextField field = field(0L);
    // Apply clicked quickly: the field still has the focus and has not committed its text
    field.setText("300");
    assertEquals(0L, field.getValue());
    assertEquals(300L, ScreenPrefView.typedNumber(field));
  }

  @Test
  void textThatIsNotANumberShowsTheLastValueAgain() {
    JFormattedTextField field = field(25L);
    field.setText("abc");
    assertNull(ScreenPrefView.typedNumber(field));
    assertEquals("25", field.getText());
    assertEquals(25L, field.getValue());
  }
}
