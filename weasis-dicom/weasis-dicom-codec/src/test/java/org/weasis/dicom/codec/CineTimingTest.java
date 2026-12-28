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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.VR;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.gui.util.CineTimeline;

class CineTimingTest {

  private static final double FALLBACK = 20.0;

  private static Attributes clip() {
    Attributes dcm = new Attributes();
    dcm.setInt(Tag.NumberOfFrames, VR.IS, 4);
    return dcm;
  }

  private static double rate(Attributes dcm) {
    CineTiming timing = CineTiming.read(dcm);
    assertNotNull(timing);
    return timing.timeline(4, FALLBACK).rate();
  }

  @Test
  void an_object_that_says_nothing_has_no_timing() {
    assertNull(CineTiming.read(clip()));
    assertNull(CineTiming.read(null));
    assertEquals(FALLBACK, CineTiming.fallback(4, FALLBACK).rate(), 1e-9);
  }

  @Test
  void the_cine_rate_alone_is_read() {
    // Before, the cine rate was taken only when the object also had a frame time vector
    Attributes dcm = clip();
    dcm.setInt(Tag.CineRate, VR.IS, 15);
    assertEquals(15, rate(dcm), 1e-9);
  }

  @Test
  void the_frame_time_comes_before_the_cine_rate() {
    Attributes dcm = clip();
    dcm.setInt(Tag.CineRate, VR.IS, 15);
    dcm.setDouble(Tag.FrameTime, VR.DS, 40);
    dcm.setInt(Tag.FrameIncrementPointer, VR.AT, Tag.FrameTime);
    assertEquals(25, rate(dcm), 1e-9);
  }

  @Test
  void the_recommended_display_rate_comes_before_the_frame_time() {
    Attributes dcm = clip();
    dcm.setDouble(Tag.FrameTime, VR.DS, 40);
    dcm.setInt(Tag.RecommendedDisplayFrameRate, VR.IS, 12);
    assertEquals(12, rate(dcm), 1e-9);
  }

  @Test
  void a_frame_time_vector_of_different_values_comes_first() {
    Attributes dcm = clip();
    dcm.setInt(Tag.RecommendedDisplayFrameRate, VR.IS, 12);
    dcm.setInt(Tag.FrameIncrementPointer, VR.AT, Tag.FrameTimeVector);
    dcm.setDouble(Tag.FrameTimeVector, VR.DS, 0, 10, 30, 50);
    CineTiming timing = CineTiming.read(dcm);
    assertNotNull(timing.frameDurationsMs());
    CineTimeline t = timing.timeline(4, FALLBACK);
    // durations 10, 30, 50 and the mean (30) for the last frame
    assertEquals(120, t.turnMs(), 1e-9);
    assertEquals(0, t.frameAt(9));
    assertEquals(1, t.frameAt(11));
    assertEquals(2, t.frameAt(41));
    assertEquals(3, t.frameAt(91));
  }

  @Test
  void a_vector_not_named_by_the_pointer_is_ignored() {
    Attributes dcm = clip();
    dcm.setDouble(Tag.FrameTimeVector, VR.DS, 0, 10, 30, 50);
    dcm.setInt(Tag.CineRate, VR.IS, 15);
    assertEquals(15, rate(dcm), 1e-9);
  }

  @Test
  void a_vector_of_equal_values_ranks_as_a_frame_time() {
    Attributes dcm = clip();
    dcm.setInt(Tag.FrameIncrementPointer, VR.AT, Tag.FrameTimeVector);
    dcm.setDouble(Tag.FrameTimeVector, VR.DS, 0, 50, 50, 50);
    dcm.setInt(Tag.CineRate, VR.IS, 15);
    assertNull(CineTiming.read(dcm).frameDurationsMs());
    assertEquals(20, rate(dcm), 1e-9);
    dcm.setInt(Tag.RecommendedDisplayFrameRate, VR.IS, 12);
    assertEquals(12, rate(dcm), 1e-9);
  }

  @Test
  void a_rate_out_of_bounds_is_treated_as_absent() {
    Attributes dcm = clip();
    dcm.setInt(Tag.RecommendedDisplayFrameRate, VR.IS, 500);
    dcm.setDouble(Tag.FrameTime, VR.DS, 5000); // 0.2 fps
    dcm.setInt(Tag.CineRate, VR.IS, 30);
    assertEquals(30, rate(dcm), 1e-9);
    dcm.setInt(Tag.CineRate, VR.IS, 0);
    dcm.setInt(Tag.PreferredPlaybackSequencing, VR.US, 1);
    assertEquals(FALLBACK, rate(dcm), 1e-9);
  }

  @Test
  void the_trim_bounds_the_loop_when_it_is_consistent() {
    Attributes dcm = clip();
    dcm.setInt(Tag.StartTrim, VR.IS, 2);
    dcm.setInt(Tag.StopTrim, VR.IS, 3);
    CineTimeline t = CineTiming.read(dcm).timeline(4, FALLBACK);
    assertEquals(1, t.first());
    assertEquals(2, t.last());

    dcm.setInt(Tag.StopTrim, VR.IS, 9);
    assertTrue(CineTiming.read(dcm).timeline(4, FALLBACK).isWholeRange(), "past the last frame");
    dcm.setInt(Tag.StartTrim, VR.IS, 3);
    dcm.setInt(Tag.StopTrim, VR.IS, 3);
    assertTrue(CineTiming.read(dcm).timeline(4, FALLBACK).isWholeRange(), "an empty range");

    Attributes start = clip();
    start.setInt(Tag.StartTrim, VR.IS, 3);
    CineTimeline fromThree = CineTiming.read(start).timeline(4, FALLBACK);
    assertEquals(2, fromThree.first());
    assertEquals(3, fromThree.last());
  }

  @Test
  void the_preferred_sequencing_gives_the_sweep() {
    Attributes dcm = clip();
    dcm.setInt(Tag.PreferredPlaybackSequencing, VR.US, 1);
    assertTrue(CineTiming.read(dcm).timeline(4, FALLBACK).isSweep());
    dcm.setInt(Tag.PreferredPlaybackSequencing, VR.US, 0);
    dcm.setInt(Tag.CineRate, VR.IS, 15);
    assertFalse(CineTiming.read(dcm).timeline(4, FALLBACK).isSweep());
  }

  @Test
  void a_vector_for_other_frames_gives_its_mean_rate() {
    Attributes dcm = clip();
    dcm.setInt(Tag.FrameIncrementPointer, VR.AT, Tag.FrameTimeVector);
    dcm.setDouble(Tag.FrameTimeVector, VR.DS, 0, 10, 30, 50);
    // a filter leaves two of the four frames
    CineTimeline t = CineTiming.read(dcm).timeline(2, FALLBACK);
    assertEquals(1000.0 / 30, t.rate(), 1e-6);
    assertEquals(2, t.count());
  }
}
