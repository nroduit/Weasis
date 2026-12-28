/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.event;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.awt.Container;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import javax.swing.JPanel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.event.Event;
import org.weasis.core.api.event.EventBus;
import org.weasis.core.api.event.EventFilter;
import org.weasis.core.api.event.Subscription;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.ui.editor.image.ImageViewerPlugin;

/** The event every kind of view raises when it shows a series, whether it is an image pane. */
class ViewerEventBridgeTest {

  private final BlockingQueue<Event> events = new LinkedBlockingQueue<>();
  private final Subscription subscription =
      EventBus.global()
          .subscribe(
              EventFilter.parse(ViewerEventBridge.SERIES_CHANGED),
              Subscription.Delivery.ASYNC,
              events::add);
  private final ImageViewerPlugin<?> viewer = viewer();

  @AfterEach
  void unsubscribe() {
    subscription.close();
  }

  @Test
  void aViewThatIsNotAnImagePaneAnnouncesItsSeriesWithoutAPane() throws Exception {
    ViewerEventBridge.seriesChanged(viewIn(viewer), series("1.2.3"));

    Event event = events.poll(5, TimeUnit.SECONDS);
    assertAll(
        () -> assertEquals("v1", event.get("view")),
        () -> assertEquals("1.2.3", event.get("series")),
        () -> assertNull(event.get("pane")));
  }

  @Test
  void aViewerWithOneSeriesForAllItsPanesAnnouncesItItself() throws Exception {
    ViewerEventBridge.viewerSeriesChanged(viewer, series("1.2.4"));

    Event event = events.poll(5, TimeUnit.SECONDS);
    assertAll(
        () -> assertEquals("v1", event.get("view")),
        () -> assertEquals("1.2.4", event.get("series")));
  }

  @Test
  void aViewOutsideAViewerIsSilent() throws Exception {
    ViewerEventBridge.seriesChanged(new JPanel(), series("1.2.5"));
    ViewerEventBridge.seriesChanged(viewIn(viewer), null);

    Event event = events.poll(5, TimeUnit.SECONDS);
    assertAll(
        () -> assertEquals("v1", event.get("view"), "the view outside a viewer published nothing"),
        () -> assertNull(event.get("series")),
        () -> assertTrue(events.isEmpty()),
        () -> assertFalse(event.payload().containsKey("pane")));
  }

  private static ImageViewerPlugin<?> viewer() {
    ImageViewerPlugin<?> plugin = mock(ImageViewerPlugin.class);
    when(plugin.viewId()).thenReturn("v1");
    when(plugin.getImagePanels()).thenReturn(List.of());
    return plugin;
  }

  private static JPanel viewIn(Container parent) {
    return new JPanel() {
      @Override
      public Container getParent() {
        return parent;
      }
    };
  }

  private static MediaSeries<?> series(String id) {
    MediaSeries<?> series = mock(MediaSeries.class);
    when(series.getTagValue(TagW.SubseriesInstanceUID)).thenReturn(id);
    return series;
  }
}
