/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.viewer2d.fusion;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.image.SimpleOpManager;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.ui.editor.image.ViewCanvas;
import org.weasis.dicom.codec.DicomImageElement;

@DisplayNameGeneration(ReplaceUnderscores.class)
class FusionReleaseTest {

  @Test
  @SuppressWarnings("unchecked")
  void a_closed_pane_keeps_neither_the_overlay_nor_its_volume() {
    SimpleOpManager manager = new SimpleOpManager();
    manager.addImageOperationAction(new FusionOp());
    manager.setParamValue(FusionOp.OP_NAME, FusionOp.P_FUSION_ENABLED, true);
    manager.setParamValue(FusionOp.OP_NAME, FusionOp.P_FUSION_SERIES, mock(MediaSeries.class));
    manager.setParamValue(FusionOp.OP_NAME, FusionOp.P_FUSION_VOLUME, new Object());
    ViewCanvas<DicomImageElement> view = mock(ViewCanvas.class);
    when(view.getDisplayOpManager()).thenReturn(manager);

    FusionController.release(view);

    assertAll(
        () ->
            assertTrue(manager.getParamValue(FusionOp.OP_NAME, FusionOp.P_FUSION_VOLUME).isEmpty()),
        () ->
            assertTrue(manager.getParamValue(FusionOp.OP_NAME, FusionOp.P_FUSION_SERIES).isEmpty()),
        () ->
            assertEquals(
                false,
                manager.getParamValue(FusionOp.OP_NAME, FusionOp.P_FUSION_ENABLED).orElseThrow()));
  }
}
