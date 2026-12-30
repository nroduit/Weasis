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

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ComboItemListenerTest {

  private static final class Recorded extends ComboItemListener<Object> {
    final List<Object> chosen = new ArrayList<>();

    Recorded(Object[] objects) {
      super(ActionW.SORT_STACK, objects);
    }

    @Override
    public void itemStateChanged(Object object) {
      chosen.add(object);
    }
  }

  /** A viewer without presets, or the last viewer closed, gives no list at all. */
  @Test
  void noListIsAnEmptyList() {
    Recorded action = new Recorded(new Object[] {"a", "b"}); // NON-NLS

    assertDoesNotThrow(() -> action.setDataListWithoutTriggerAction(null));
    assertAll(
        () -> assertEquals(0, action.getModel().getSize()),
        () -> assertNull(action.getSelectedItem()));
    assertDoesNotThrow(() -> action.setDataList(null), "already empty");
  }

  /** The action was deaf after an empty list: its listener was removed and never put back. */
  @Test
  void anActionEmptiedStillTellsTheNextChoice() {
    Recorded action = new Recorded(new Object[] {"a", "b"}); // NON-NLS

    action.setDataListWithoutTriggerAction(new Object[0]);
    action.setDataListWithoutTriggerAction(new Object[] {"c", "d"}); // NON-NLS
    action.chosen.clear();
    action.setSelectedItem("d"); // NON-NLS

    assertEquals(List.of("d"), action.chosen); // NON-NLS
  }

  @Test
  void aListWithAnEmptyEntryIsTaken() {
    Recorded action = new Recorded(new Object[] {"a"}); // NON-NLS

    assertDoesNotThrow(() -> action.setDataListWithoutTriggerAction(new Object[] {null, "b"}));
    assertEquals(2, action.getModel().getSize());
  }
}
