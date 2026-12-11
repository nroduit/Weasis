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

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class SeriesFramesTest {

  @Test
  void indexFollowsThePointerAcrossThePicture() {
    assertEquals(0, SeriesFrames.indexAt(0.0, 412));
    assertEquals(206, SeriesFrames.indexAt(0.5, 412));
    assertEquals(411, SeriesFrames.indexAt(0.9999, 412));
  }

  @Test
  void indexStaysInTheSeries() {
    assertEquals(411, SeriesFrames.indexAt(1.0, 412));
    assertEquals(0, SeriesFrames.indexAt(-0.2, 412));
    assertEquals(0, SeriesFrames.indexAt(0.7, 1));
    assertEquals(0, SeriesFrames.indexAt(0.7, 0));
  }
}
