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
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.beans.PropertyChangeEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.swing.JPanel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.gui.util.ActionW;
import org.weasis.core.api.gui.util.Filter;
import org.weasis.core.api.media.data.ImageElement;
import org.weasis.core.api.media.data.MediaSeries;

/** The scroll position of a tiled viewport, and what follows the series when the mode changes. */
@DisplayNameGeneration(ReplaceUnderscores.class)
class ViewportPaneTiledScrollTest {

  private static final String FILTER = ActionW.FILTERED_SERIES.cmd();

  private final List<ImageElement> images = new ArrayList<>();
  private final List<ViewCanvas<ImageElement>> tiles = new ArrayList<>();
  private MediaSeries<ImageElement> series;
  private ViewCanvas<ImageElement> stack;
  private ViewportPane<ImageElement> pane;
  private boolean reversed;
  private int loaded = 10;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() {
    for (int i = 0; i < 10; i++) {
      images.add(mock(ImageElement.class));
    }
    series = mock(MediaSeries.class);
    when(series.size(any())).thenAnswer(inv -> visible(inv.getArgument(0)).size());
    when(series.copyOfMedias(any(), any())).thenAnswer(inv -> visible(inv.getArgument(0)));
    // The slice location of an image is its index in the series
    when(series.getNearestImage(anyDouble(), anyInt(), any(), any()))
        .thenAnswer(
            inv -> {
              List<ImageElement> list = visible(inv.getArgument(2));
              ImageElement nearest = null;
              for (ImageElement img : list) {
                double d = Math.abs(images.indexOf(img) - (double) inv.getArgument(0));
                if (nearest == null
                    || d < Math.abs(images.indexOf(nearest) - (double) inv.getArgument(0))) {
                  nearest = img;
                }
              }
              return nearest;
            });
    stack = canvas();
    stack.setSeries(series, null);
    pane = new ViewportPane<>(stack);
  }

  @Test
  void the_tiles_take_the_position_of_the_stack() {
    stack.setSeries(series, images.get(5));

    tile(2, 2);

    assertEquals(5, pane.getTileScrollIndex());
    assertShown(5, 6, 7, 8);
  }

  @Test
  void the_position_stays_within_the_scroll_range() {
    tile(2, 2);

    assertEquals(7, pane.getTileScrollCount());
    assertEquals(6, pane.scrollTilesTo(9));
    assertShown(6, 7, 8, 9);
    assertEquals(0, pane.scrollTilesTo(-3));
    assertShown(0, 1, 2, 3);
  }

  @Test
  void a_tile_past_the_last_image_is_empty() {
    tile(2, 2);
    Filter<ImageElement> three = every(4, 1); // images 1, 5 and 9
    tiles.forEach(t -> t.setActionsInView(FILTER, three));

    assertEquals(1, pane.getTileScrollCount());
    assertEquals(0, pane.scrollTilesTo(2));
    assertShown(1, 5, 9, -1);
  }

  @Test
  void the_position_is_read_from_the_first_tile_showing_an_image() {
    tile(2, 2);
    pane.scrollTilesTo(4);
    // The first tile lost its image (unreadable): the next one still tells the position
    tiles.getFirst().setSeries(series, null);
    tiles.getFirst().propertyChange(cine(tiles.getFirst(), 99));

    assertNull(tiles.getFirst().getImage());
    assertEquals(4, pane.getTileScrollIndex());
  }

  @Test
  void the_filter_of_the_series_follows_a_change_of_mode() {
    Filter<ImageElement> even = every(2, 0); // images 0, 2, 4, 6, 8
    stack.setActionsInView(FILTER, even);
    stack.setSeries(series, images.get(4));
    stack.setActionsInView(FILTER, even);

    tile(1, 2);

    tiles.forEach(t -> assertSame(even, t.getActionValue(FILTER)));
    assertShown(4, 6);

    pane.setSelectedCanvas(tiles.get(1));
    pane.switchToStack();

    assertSame(even, stack.getActionValue(FILTER));
    assertSame(images.get(6), stack.getImage());
  }

  @Test
  void the_selected_tile_keeps_its_image_when_the_order_changes() {
    tile(2, 2);
    pane.scrollTilesTo(2);
    pane.setSelectedCanvas(tiles.get(2));
    assertShown(2, 3, 4, 5);

    reversed = true;
    pane.realignTiles();

    assertShown(6, 5, 4, 3);
    assertEquals(3, pane.getTileScrollIndex());
  }

  @Test
  void the_order_change_stays_within_the_scroll_range() {
    tile(2, 2);
    pane.scrollTilesTo(6);
    pane.setSelectedCanvas(tiles.get(3));
    assertShown(6, 7, 8, 9);

    reversed = true;
    pane.realignTiles();

    // Image 9 is now the first one: it cannot stay in the last tile
    assertShown(9, 8, 7, 6);
  }

  @Test
  void the_tiles_fill_up_and_keep_their_images_when_images_join_the_series() {
    loaded = 3;
    stack.setSeries(series, null);
    tile(2, 2);
    assertShown(0, 1, 2, -1);

    loaded = 6;
    pane.realignTiles();
    assertShown(0, 1, 2, 3);

    pane.scrollTilesTo(2);
    pane.setSelectedCanvas(tiles.get(2));
    loaded = 10;
    pane.realignTiles();

    assertShown(2, 3, 4, 5);
    assertEquals(7, pane.getTileScrollCount());
  }

  @Test
  void a_linked_view_moves_the_pane_as_a_whole_to_its_slice() {
    tile(2, 2);
    pane.setSelectedCanvas(tiles.get(2));
    Object request = new Object();

    pane.scrollTilesToLocation(request, 5.2);
    // The selected tile takes the nearest image, the other tiles follow
    assertShown(3, 4, 5, 6);

    // Every tile hands over the same request: it is served once
    pane.scrollTilesTo(0);
    pane.scrollTilesToLocation(request, 5.2);
    assertShown(0, 1, 2, 3);

    pane.scrollTilesToLocation(new Object(), 0);
    assertShown(0, 1, 2, 3); // the first image cannot go to the third tile
    pane.scrollTilesToLocation(new Object(), 9);
    assertShown(6, 7, 8, 9);
  }

  @Test
  void the_anchor_is_the_selected_tile_or_the_first_tile_showing_an_image() {
    assertSame(stack, pane.getAnchorCanvas());
    loaded = 3;
    stack.setSeries(series, null);
    tile(2, 2);
    pane.setSelectedCanvas(tiles.get(1));
    assertSame(tiles.get(1), pane.getAnchorCanvas());

    pane.setSelectedCanvas(tiles.get(3)); // empty: past the last image
    assertSame(tiles.getFirst(), pane.getAnchorCanvas());
  }

  @Test
  void a_tile_hands_a_series_to_its_whole_pane() {
    tile(2, 2);

    ViewportPane.assignSeries(tiles.get(2), null);
    tiles.forEach(t -> assertNull(t.getSeries()));

    ViewportPane.assignSeries(tiles.get(2), series);
    tiles.forEach(t -> assertSame(series, t.getSeries()));
    assertShown(0, 1, 2, 3);
    assertSame(pane, ViewportPane.getOwner(tiles.get(2)));
  }

  private void tile(int rows, int cols) {
    tiles.clear();
    pane.switchToTiled(
        cols,
        rows,
        () -> {
          ViewCanvas<ImageElement> tile = canvas();
          tiles.add(tile);
          return tile;
        });
  }

  private void assertShown(int... indexes) {
    for (int i = 0; i < indexes.length; i++) {
      ImageElement expected = indexes[i] < 0 ? null : images.get(indexes[i]);
      assertSame(expected, tiles.get(i).getImage(), "tile " + i);
    }
  }

  private Filter<ImageElement> every(int step, int first) {
    return new Filter<>() {
      @Override
      public boolean passes(ImageElement img) {
        return images.indexOf(img) % step == first;
      }
    };
  }

  private List<ImageElement> visible(Filter<ImageElement> filter) {
    List<ImageElement> list = new ArrayList<>(images.subList(0, loaded));
    if (filter != null) {
      list.removeIf(img -> !filter.passes(img));
    }
    if (reversed) {
      Collections.reverse(list);
    }
    return list;
  }

  private static PropertyChangeEvent cine(ViewCanvas<ImageElement> canvas, int position) {
    return new PropertyChangeEvent(
        canvas, ActionW.SYNCH.cmd(), null, new SynchCineEvent(canvas, null, position));
  }

  /**
   * A canvas that keeps what a view keeps for the pane: its actions, its series, and the image at
   * its tile offset from the scroll position it is told.
   */
  @SuppressWarnings("unchecked")
  private ViewCanvas<ImageElement> canvas() {
    ViewCanvas<ImageElement> canvas = mock(ViewCanvas.class);
    Map<String, Object> actions = new HashMap<>();
    Object[] state = new Object[3]; // series, image, tile offset
    state[2] = 0;
    JPanel component = new JPanel();
    when(canvas.getJComponent()).thenReturn(component);
    when(canvas.getActionValue(anyString())).thenAnswer(inv -> actions.get(inv.getArgument(0)));
    doAnswer(inv -> actions.put(inv.getArgument(0), inv.getArgument(1)))
        .when(canvas)
        .setActionsInView(anyString(), any());
    doAnswer(inv -> state[2] = inv.getArgument(0)).when(canvas).setTileOffset(any(Integer.class));
    when(canvas.getTileOffset()).thenAnswer(inv -> state[2]);
    when(canvas.getSeries()).thenAnswer(inv -> state[0]);
    when(canvas.getImage()).thenAnswer(inv -> state[1]);
    when(canvas.getFrameIndex())
        .thenAnswer(
            inv ->
                state[0] == null
                    ? -1
                    : visible((Filter<ImageElement>) actions.get(FILTER)).indexOf(state[1]));
    doAnswer(
            inv -> {
              // As a view does: a new series starts without filter, from its tile offset
              state[0] = inv.getArgument(0);
              actions.remove(FILTER);
              ImageElement media = inv.getArgument(1);
              int offset = (int) state[2];
              state[1] =
                  state[0] == null
                      ? null
                      : media != null ? media : offset < loaded ? images.get(offset) : null;
              return null;
            })
        .when(canvas)
        .setSeries(any(), any());
    doAnswer(
            inv -> {
              PropertyChangeEvent evt = inv.getArgument(0);
              if (state[0] != null && evt.getNewValue() instanceof SynchCineEvent cine) {
                List<ImageElement> list = visible((Filter<ImageElement>) actions.get(FILTER));
                int index = cine.getSeriesIndex() + (int) state[2];
                state[1] = index >= 0 && index < list.size() ? list.get(index) : null;
              }
              return null;
            })
        .when(canvas)
        .propertyChange(any());
    return canvas;
  }
}
