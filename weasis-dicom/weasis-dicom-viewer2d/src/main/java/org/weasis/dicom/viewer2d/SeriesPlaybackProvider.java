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

import java.awt.event.KeyEvent;
import java.awt.event.MouseWheelEvent;
import java.util.List;
import org.pf4j.ExtensionPoint;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.dicom.codec.DicomImageElement;

/**
 * A plugin that plays in a view a series whose images come from a stream, a video. The view shows
 * the series as any other, so that the layout, the display tools, the drawings and the key images
 * apply; the provider gives the pictures and adds its controls to the view.
 */
public interface SeriesPlaybackProvider extends ExtensionPoint {

  /** Whether the provider plays this series. */
  boolean accepts(MediaSeries<?> series);

  /**
   * Called on the event dispatch thread when the view has just been given a series the provider
   * accepts.
   */
  Playback attach(View2d view, MediaSeries<DicomImageElement> series);

  /** The controls and the player of one view. */
  interface Playback {
    /** The view shows another series or is closed. */
    void detach();

    /**
     * A key was pressed in the view.
     *
     * @return true when the playback took it: the viewer then does nothing with it
     */
    default boolean keyPressed(KeyEvent e) {
      return false;
    }

    /** The number of the frame shown, from 1 as DICOM counts frames; 0 when it cannot be told. */
    default int frameNumber() {
      return 0;
    }

    /** The time of the frame shown from the start, in seconds; negative when it is not known. */
    default double positionSeconds() {
      return -1;
    }

    /** Whether the frames follow one another by themselves at the moment. */
    /** The entries the context menu of the view gets for this object. */
    default List<javax.swing.JMenuItem> contextItems() {
      return List.of();
    }

    /** What the menu of the capture button offers for this object, beside the capture. */
    default List<javax.swing.Action> exportActions() {
      return List.of();
    }

    default boolean isPlaying() {
      return false;
    }

    /** Shows this frame, counted from 1, and stays on it. */
    default void showFrame(int number) {}

    /** Starts or stops playing; a stream still being opened starts once it is open. */
    default void setPlaying(boolean playing) {}

    /**
     * The lines of the corner text of the view about what is played: the first tells the position
     * and replaces the line of the image number, the others tell the stream.
     */
    default List<String> infoLines() {
      return List.of();
    }

    /**
     * The height the controls take at the bottom of the view, in pixels: the corner text and the
     * scale stay above it, whether the controls are shown at the moment or not, so that they do not
     * move when the controls come and go.
     */
    default int bottomInset() {
      return 0;
    }

    /** The wheel was turned over the view; the action of the viewer for the wheel runs as well. */
    default void mouseWheelMoved(MouseWheelEvent e) {}
  }
}
