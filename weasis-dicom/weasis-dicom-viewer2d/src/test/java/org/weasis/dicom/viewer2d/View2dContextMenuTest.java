/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.viewer2d;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.RETURNS_DEFAULTS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.awt.Color;
import java.awt.Component;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JSeparator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.weasis.core.api.gui.util.ActionW;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.gui.util.ToggleButtonListener;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.service.UICore;
import org.weasis.core.api.service.WProperties;
import org.weasis.core.ui.editor.image.MouseActions;
import org.weasis.core.ui.model.graphic.imp.seg.SegRegion;
import org.weasis.core.ui.pref.ZoomSetting;
import org.weasis.dicom.codec.DicomImageElement;

/** The context menu goes from what is under the pointer to the image, then to the view. */
@DisplayNameGeneration(ReplaceUnderscores.class)
class View2dContextMenuTest {

  private final ToggleButtonListener keyImage = mock(ToggleButtonListener.class);
  private EventManager manager;
  private MockedStatic<GuiUtils> gui;

  @BeforeEach
  void setUp() {
    UICore core = mock(UICore.class);
    when(core.getSystemPreferences()).thenReturn(new WProperties());
    gui = mockStatic(GuiUtils.class, CALLS_REAL_METHODS);
    gui.when(GuiUtils::getUICore).thenReturn(core);
    manager = mock(EventManager.class);
    when(manager.getAction(any())).thenReturn(Optional.empty());
    when(manager.getAction(ActionW.KO_TOGGLE_STATE)).thenReturn(Optional.of(keyImage));
    when(manager.getOptions()).thenReturn(new WProperties());
    when(manager.getZoomSetting()).thenReturn(new ZoomSetting());
    MouseActions mouse =
        mock(
            MouseActions.class,
            inv ->
                inv.getMethod().getReturnType() == String.class
                    ? ActionW.NO_ACTION.cmd()
                    : RETURNS_DEFAULTS.answer(inv));
    when(manager.getMouseActions()).thenReturn(mouse);
    when(keyImage.isActionEnabled()).thenReturn(true);
  }

  @AfterEach
  void tearDown() {
    gui.close();
  }

  private static JPopupMenu menu(View2d view) {
    return view.buildContextMenu(new MouseEvent(view, 0, 0, 0, 5, 5, 1, true));
  }

  private static List<String> texts(JPopupMenu menu) {
    List<String> texts = new ArrayList<>();
    for (Component c : menu.getComponents()) {
      if (c instanceof JMenuItem item) {
        texts.add(item.getText());
      } else if (c instanceof JLabel label) {
        texts.add(label.getText());
      }
    }
    return texts;
  }

  private static boolean ordered(List<String> texts, String... expected) {
    List<Integer> places = java.util.Arrays.stream(expected).map(texts::indexOf).toList();
    return !places.contains(-1) && places.equals(places.stream().sorted().toList());
  }

  @Test
  void the_entries_go_from_the_pointer_to_the_view() {
    JPopupMenu menu = menu(new PointedView(manager, new SegRegion<>(1, "Aorta", Color.RED)));
    List<String> texts = texts(menu);
    assertTrue(
        ordered(
            texts,
            "Aorta",
            "pointer",
            Messages.getString("key.image"),
            ActionW.SHOW_HEADER.getTitle(),
            "view",
            org.weasis.core.Messages.common("close")),
        texts::toString);
    for (int i = 1; i < menu.getComponentCount(); i++) {
      assertFalse(
          menu.getComponent(i) instanceof JSeparator
              && menu.getComponent(i - 1) instanceof JSeparator,
          "two lines between two groups");
    }
    assertFalse(menu.getComponent(menu.getComponentCount() - 1) instanceof JSeparator);
  }

  @Test
  void the_key_image_entry_marks_the_image() {
    JPopupMenu menu = menu(new PointedView(manager, null));
    for (Component c : menu.getComponents()) {
      if (c instanceof JMenuItem i && Messages.getString("key.image").equals(i.getText())) {
        i.doClick(0);
      }
    }
    verify(keyImage).setSelected(true);
  }

  @Test
  void nothing_is_told_about_a_segment_or_a_key_image_that_does_not_apply() {
    when(keyImage.isActionEnabled()).thenReturn(false);
    List<String> texts = texts(menu(new PointedView(manager, null)));
    assertAll(
        () -> assertFalse(texts.contains(Messages.getString("key.image"))),
        () -> assertFalse(texts.contains(Messages.getString("hide.segment"))),
        () -> assertEquals("pointer", texts.getFirst()));
  }

  private static class PointedView extends View2d {
    private final SegRegion<?> region;

    @SuppressWarnings("unchecked")
    PointedView(EventManager manager, SegRegion<?> region) {
      super(manager);
      this.region = region;
      this.series = mock(MediaSeries.class);
    }

    @Override
    public DicomImageElement getImage() {
      return mock(DicomImageElement.class);
    }

    @Override
    protected SegRegion<?> findSegRegionAt(MouseEvent event) {
      return region;
    }

    @Override
    protected List<JMenuItem> pointerItems(MouseEvent evt) {
      return List.of(new JMenuItem("pointer"));
    }

    @Override
    protected List<JMenuItem> viewItems() {
      return List.of(new JMenuItem("view"));
    }
  }
}
