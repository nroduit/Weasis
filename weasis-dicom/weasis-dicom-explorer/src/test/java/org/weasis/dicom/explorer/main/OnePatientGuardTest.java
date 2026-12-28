/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.main;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.MediaSeriesGroupNode;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.ui.editor.image.ViewerPlugin;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.TagD.Level;

@DisplayNameGeneration(ReplaceUnderscores.class)
class OnePatientGuardTest {

  private static MediaSeriesGroup patient(String uid) {
    return new MediaSeriesGroupNode(TagD.getUID(Level.PATIENT), uid, null);
  }

  private static ViewerPlugin<?> viewer(MediaSeriesGroup group) {
    ViewerPlugin<?> viewer = mock(ViewerPlugin.class);
    when(viewer.getGroupID()).thenReturn(group);
    return viewer;
  }

  @Test
  void only_the_viewers_of_another_patient_are_closed() {
    MediaSeriesGroup read = patient("1");
    ViewerPlugin<?> first = viewer(read);
    ViewerPlugin<?> second = viewer(patient("1"));
    ViewerPlugin<?> other = viewer(patient("2"));
    ViewerPlugin<?> photo = viewer(new MediaSeriesGroupNode(TagW.Group, "2", null));
    ViewerPlugin<?> unbound = viewer(null);
    List<ViewerPlugin<?>> all = List.of(first, other, second, photo, unbound);
    assertAll(
        () -> assertEquals(List.of(other), OnePatientGuard.othersThan(read, all)),
        () -> assertEquals(List.of(), OnePatientGuard.othersThan(null, all)),
        () -> assertSame(read, OnePatientGuard.patientOf(first)),
        () -> assertNull(OnePatientGuard.patientOf(photo)),
        () -> assertNull(OnePatientGuard.patientOf(unbound)));
  }
}
