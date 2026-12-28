/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.codec;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;
import org.dcm4che3.data.VR;
import org.dcm4che3.img.data.PrDicomObject;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;

/** Whether applying a presentation state replaces the window and the level of the view. */
@DisplayNameGeneration(ReplaceUnderscores.class)
class PRWindowLevelTest {

  private static final String IMAGE = "1.2.3.1";
  private static final String OTHER_IMAGE = "1.2.3.2";

  @Test
  void a_state_with_graphics_only_leaves_the_window() {
    assertFalse(PresentationStateReader.definesWindowLevel(new PrDicomObject(state()), IMAGE, 1));
  }

  @Test
  void a_window_for_all_the_images_is_applied() {
    Attributes state = state();
    state.newSequence(Tag.SoftcopyVOILUTSequence, 1).add(window());

    assertTrue(PresentationStateReader.definesWindowLevel(new PrDicomObject(state), IMAGE, 1));
  }

  @Test
  void a_window_for_another_image_leaves_the_window() {
    Attributes state = state();
    Attributes item = window();
    Attributes reference = new Attributes();
    reference.setString(Tag.ReferencedSOPClassUID, VR.UI, UID.CTImageStorage);
    reference.setString(Tag.ReferencedSOPInstanceUID, VR.UI, OTHER_IMAGE);
    item.newSequence(Tag.ReferencedImageSequence, 1).add(reference);
    state.newSequence(Tag.SoftcopyVOILUTSequence, 1).add(item);

    assertFalse(PresentationStateReader.definesWindowLevel(new PrDicomObject(state), IMAGE, 1));
    assertTrue(
        PresentationStateReader.definesWindowLevel(new PrDicomObject(state), OTHER_IMAGE, 1));
  }

  @Test
  void a_rescale_of_the_state_is_applied_with_its_window() {
    Attributes state = state();
    state.setDouble(Tag.RescaleSlope, VR.DS, 2.0);
    state.setDouble(Tag.RescaleIntercept, VR.DS, -1024.0);
    state.setString(Tag.RescaleType, VR.LO, "HU");

    assertTrue(PresentationStateReader.definesWindowLevel(new PrDicomObject(state), IMAGE, 1));
  }

  @Test
  void an_inverse_shape_is_applied() {
    Attributes state = state();
    state.setString(Tag.PresentationLUTShape, VR.CS, "INVERSE");

    assertTrue(PresentationStateReader.definesWindowLevel(new PrDicomObject(state), IMAGE, 1));
  }

  private static Attributes state() {
    Attributes state = new Attributes();
    state.setString(Tag.SOPClassUID, VR.UI, UID.GrayscaleSoftcopyPresentationStateStorage);
    state.setString(Tag.SOPInstanceUID, VR.UI, "1.2.3.9");
    state.setString(Tag.PresentationLUTShape, VR.CS, "IDENTITY");
    return state;
  }

  private static Attributes window() {
    Attributes item = new Attributes();
    item.setDouble(Tag.WindowCenter, VR.DS, 40.0);
    item.setDouble(Tag.WindowWidth, VR.DS, 400.0);
    return item;
  }
}
