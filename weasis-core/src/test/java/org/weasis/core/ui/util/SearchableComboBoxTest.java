/*
 * Copyright (c) 2022 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.util;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.awt.Component;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.plaf.basic.BasicComboBoxUI;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(ReplaceUnderscores.class)
class SearchableComboBoxTest {

  @Test
  void typing_further_before_the_list_is_updated_keeps_the_last_character() throws Exception {
    SearchableComboBox<String> combo = new SearchableComboBox<>(new String[] {"Brain"});
    JTextField field = (JTextField) combo.getEditor().getEditorComponent();
    SwingUtilities.invokeAndWait(
        () -> {
          field.setText("l");
          release(field, KeyEvent.VK_L);
          field.setText("lu");
        });
    SwingUtilities.invokeAndWait(() -> {});
    assertAll(() -> assertEquals("lu", field.getText()), () -> assertFalse(combo.isFiltering()));
  }

  @Test
  void fast_typing_ends_with_the_matching_items_only() throws Exception {
    SearchableComboBox<String> combo =
        new SearchableComboBox<>(new String[] {"Brain", "Lung", "Lung low dose"}) {
          @Override
          public void updateUI() {
            // The popup needs a screen: only the model matters here
            setUI(
                new BasicComboBoxUI() {
                  @Override
                  public void setPopupVisible(JComboBox<?> c, boolean v) {
                    // Not shown
                  }
                });
          }
        };
    JTextField field = (JTextField) combo.getEditor().getEditorComponent();
    SwingUtilities.invokeAndWait(
        () -> {
          field.setText("lun");
          release(field, KeyEvent.VK_N);
          field.setText("lung");
          release(field, KeyEvent.VK_G);
        });
    SwingUtilities.invokeAndWait(() -> {});
    assertAll(
        () -> assertEquals("lung", field.getText()), () -> assertEquals(2, combo.getItemCount()));
  }

  @Test
  void the_keys_that_move_in_the_list_do_not_search_again() throws Exception {
    SearchableComboBox<String> combo = new SearchableComboBox<>(new String[] {"Brain"});
    JTextField field = (JTextField) combo.getEditor().getEditorComponent();
    List<String> searched = new ArrayList<>();
    combo.setSearchCallback(searched::add);
    SwingUtilities.invokeAndWait(
        () -> {
          field.setText("x");
          release(field, KeyEvent.VK_ESCAPE);
          release(field, KeyEvent.VK_DOWN);
          release(field, KeyEvent.VK_X);
        });
    assertEquals(List.of("x"), searched);
  }

  @Test
  void a_hidden_arrow_leaves_the_whole_width_to_the_editor() throws Exception {
    SearchableComboBox<String> combo = new SearchableComboBox<>();
    combo.hideArrow();
    SwingUtilities.invokeAndWait(
        () -> {
          combo.updateUI();
          combo.setSize(200, 30);
          combo.doLayout();
        });
    int insets = combo.getInsets().left + combo.getInsets().right;
    assertEquals(200 - insets, combo.getEditor().getEditorComponent().getWidth());
    for (Component c : combo.getComponents()) {
      if (c instanceof JButton) {
        assertEquals(0, c.getWidth());
      }
    }
  }

  private static void release(JTextField field, int key) {
    KeyEvent event = new KeyEvent(field, KeyEvent.KEY_RELEASED, 0, 0, key, KeyEvent.CHAR_UNDEFINED);
    for (var listener : field.getKeyListeners()) {
      listener.keyReleased(event);
    }
  }
}
