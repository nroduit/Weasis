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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_DEFAULTS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.beans.PropertyChangeEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.dcm4che3.img.lut.PresetWindowLevel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.gui.util.ActionW;
import org.weasis.core.api.image.WindowOp;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.service.WProperties;
import org.weasis.core.ui.editor.image.ImageViewerEventManager;
import org.weasis.core.ui.editor.image.MouseActions;
import org.weasis.core.ui.editor.image.SynchEvent;
import org.weasis.core.ui.editor.image.ViewSynchData;
import org.weasis.core.ui.editor.image.ViewportPane;
import org.weasis.core.ui.pref.ZoomSetting;
import org.weasis.dicom.codec.DicomImageElement;

/** The window/level state the tiles of a viewport share, which decides what a selection shows. */
@DisplayNameGeneration(ReplaceUnderscores.class)
class View2dWindowLevelSynchTest {

  private final PresetWindowLevel preset = mock(PresetWindowLevel.class);
  private ImageViewerEventManager<DicomImageElement> manager;
  private List<View2d> tiles;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() {
    manager = mock(ImageViewerEventManager.class);
    when(manager.getAction(any())).thenReturn(Optional.empty());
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
    tiles = tiledViewport();
  }

  @Test
  void values_set_by_hand_replace_the_preset_of_every_tile() {
    fire(tiles.getFirst(), handMade(tiles.getFirst()));

    for (View2d tile : tiles) {
      assertEquals(1234.0, param(tile, ActionW.WINDOW.cmd()));
      assertEquals(false, param(tile, ActionW.DEFAULT_PRESET.cmd()));
      assertNull(param(tile, ActionW.PRESET.cmd()));
    }
  }

  @Test
  void a_tile_without_window_synchronization_keeps_its_preset() {
    View2d other = tiles.get(1);
    ((ViewSynchData) other.getActionValue(ActionW.SYNCH_LINK.cmd()))
        .setUserActionOverride(ActionW.WINDOW.cmd(), false);

    fire(tiles.getFirst(), handMade(tiles.getFirst()));

    assertKeepsPreset(other);
  }

  @Test
  void another_tiled_viewport_keeps_its_preset() {
    View2d other = tiledViewport().getFirst();

    fire(other, handMade(tiles.getFirst()));
    assertKeepsPreset(other);

    SynchEvent event = new SynchEvent(tiles.getFirst(), ActionW.DEFAULT_PRESET.cmd(), false);
    event.put(ActionW.PRESET.cmd(), mock(PresetWindowLevel.class));
    other.propertyChange(new PropertyChangeEvent(this, ActionW.SYNCH.cmd(), null, event));
    assertKeepsPreset(other);
  }

  private void assertKeepsPreset(View2d view) {
    assertEquals(400.0, param(view, ActionW.WINDOW.cmd()));
    assertEquals(true, param(view, ActionW.DEFAULT_PRESET.cmd()));
    assertSame(preset, param(view, ActionW.PRESET.cmd()));
  }

  private static SynchEvent handMade(View2d issuer) {
    SynchEvent event = new SynchEvent(issuer, ActionW.DEFAULT_PRESET.cmd(), false);
    event.put(ActionW.WINDOW.cmd(), 1234.0);
    return event;
  }

  /** Sends the event to the tiles and to another view, as the event manager does. */
  private void fire(View2d other, SynchEvent event) {
    List<View2d> views = new ArrayList<>(tiles);
    if (!views.contains(other)) {
      views.add(other);
    }
    views.forEach(
        v -> v.propertyChange(new PropertyChangeEvent(this, ActionW.SYNCH.cmd(), null, event)));
  }

  private static Object param(View2d view, String name) {
    return view.getDisplayOpManager().getParamValue(WindowOp.OP_NAME, name).orElse(null);
  }

  private List<View2d> tiledViewport() {
    List<View2d> views = new ArrayList<>();
    ViewportPane<DicomImageElement> pane = new ViewportPane<>(view());
    pane.setEventManager(manager);
    pane.switchToTiled(
        2,
        1,
        () -> {
          View2d v = view();
          views.add(v);
          return v;
        });
    for (View2d v : views) {
      v.getDisplayOpManager().setParamValue(WindowOp.OP_NAME, ActionW.WINDOW.cmd(), 400.0);
      v.getDisplayOpManager().setParamValue(WindowOp.OP_NAME, ActionW.DEFAULT_PRESET.cmd(), true);
      v.getDisplayOpManager().setParamValue(WindowOp.OP_NAME, ActionW.PRESET.cmd(), preset);
    }
    return views;
  }

  private View2d view() {
    return new SeriesView(manager);
  }

  /** A view holding a series without displaying it, which requires the application core. */
  private static class SeriesView extends View2d {

    @SuppressWarnings("unchecked")
    SeriesView(ImageViewerEventManager<DicomImageElement> manager) {
      super(manager);
      this.series = mock(MediaSeries.class);
    }

    @Override
    public void setSeries(MediaSeries<DicomImageElement> newSeries, DicomImageElement selected) {
      // Keeps the series of the constructor
    }
  }
}
