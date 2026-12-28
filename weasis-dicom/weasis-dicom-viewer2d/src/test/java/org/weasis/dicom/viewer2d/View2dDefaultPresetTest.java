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
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_DEFAULTS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.beans.PropertyChangeEvent;
import java.util.Optional;
import org.dcm4che3.img.lut.PresetWindowLevel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.gui.util.ActionW;
import org.weasis.core.api.image.ImageOpEvent;
import org.weasis.core.api.image.ImageOpEvent.OpEvent;
import org.weasis.core.api.image.WindowOp;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.service.WProperties;
import org.weasis.core.ui.editor.image.ImageViewerEventManager;
import org.weasis.core.ui.editor.image.MouseActions;
import org.weasis.core.ui.editor.image.SynchCineEvent;
import org.weasis.core.ui.pref.ZoomSetting;
import org.weasis.dicom.codec.DcmMediaReader;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.viewer2d.mip.MipView;
import org.weasis.opencv.op.lut.LutShape;

/** A view moved to another image without the scroll slider, as a hanging protocol does. */
@DisplayNameGeneration(ReplaceUnderscores.class)
class View2dDefaultPresetTest {

  private final PresetWindowLevel firstPreset =
      new PresetWindowLevel("Algo1", 95.0, 35.0, LutShape.LINEAR);
  private final PresetWindowLevel middlePreset =
      new PresetWindowLevel("Algo1", 660.0, 298.0, LutShape.LINEAR);
  private final DicomImageElement middle = image(middlePreset);
  private ImageViewerEventManager<DicomImageElement> manager;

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
  }

  @Test
  void the_start_image_of_a_protocol_opens_on_its_own_window() {
    View2d view = openOnFirstImage(new SeriesView(manager));

    view.propertyChange(
        new PropertyChangeEvent(
            this, ActionW.SYNCH.cmd(), null, new SynchCineEvent(view, middle, 64)));

    assertSame(middle, view.getImage());
    assertEquals(660.0, param(view, ActionW.WINDOW.cmd()));
    assertEquals(298.0, param(view, ActionW.LEVEL.cmd()));
    assertSame(middlePreset, param(view, ActionW.PRESET.cmd()));
  }

  @Test
  void a_projection_keeps_its_window() {
    View2d view = openOnFirstImage(new ProjectionView(manager));

    view.setImage(middle);

    assertSame(middle, view.getImage());
    assertEquals(95.0, param(view, ActionW.WINDOW.cmd()));
  }

  private View2d openOnFirstImage(View2d view) {
    view.getDisplayOpManager()
        .handleImageOpEvent(
            new ImageOpEvent(OpEvent.SERIES_CHANGE, null, image(firstPreset), null));
    assertEquals(95.0, param(view, ActionW.WINDOW.cmd()));
    return view;
  }

  private static Object param(View2d view, String name) {
    return view.getDisplayOpManager().getParamValue(WindowOp.OP_NAME, name).orElse(null);
  }

  private static DicomImageElement image(PresetWindowLevel preset) {
    DicomImageElement image = mock(DicomImageElement.class);
    when(image.getMediaReader()).thenReturn(mock(DcmMediaReader.class));
    when(image.isImageAvailable()).thenReturn(true);
    when(image.getDefaultPreset(any())).thenReturn(preset);
    when(image.containsPreset(preset)).thenReturn(true);
    return image;
  }

  private static class SeriesView extends View2d {

    @SuppressWarnings("unchecked")
    SeriesView(ImageViewerEventManager<DicomImageElement> manager) {
      super(manager);
      this.series = mock(MediaSeries.class);
    }

    @Override
    public void updateGraphicManager(DicomImageElement img, boolean updateGraphics) {
      // The graphics and their undo history are not under test
    }
  }

  private static class ProjectionView extends MipView {

    ProjectionView(ImageViewerEventManager<DicomImageElement> manager) {
      super(manager);
    }

    @Override
    public void updateGraphicManager(DicomImageElement img, boolean updateGraphics) {
      // The graphics and their undo history are not under test
    }
  }
}
