/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.video.player;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.List;
import java.util.function.LongUnaryOperator;
import org.junit.jupiter.api.Test;

class PacedVideoStreamTest {

  private static final long FRAME = 40_000_000L;
  private static final int FRAMES = 100;

  /** A video of 100 frames of 40 ms whose source moves as a test tells. */
  private static final class Source extends PacedVideoStream {
    /** Gives the index of the frame a move comes out on, or -1 for a move that is refused. */
    private final LongUnaryOperator landing;

    /** Frames left out after a move: the indexes that follow the landing one. */
    private final int skipped;

    private final List<Long> requests = new ArrayList<>();
    private int next;
    private int toSkip;
    private int restarts;
    private int live;

    Source(LongUnaryOperator landing, int skipped) throws Throwable {
      this.landing = landing;
      this.skipped = skipped;
      begin(decodeNext());
    }

    @Override
    protected Frame decodeNext() {
      if (next >= FRAMES) {
        return null;
      }
      int index = next++;
      if (toSkip > 0) {
        next += toSkip;
        toSkip = 0;
      }
      live++;
      return new Frame(MemorySegment.ofAddress(index + 1L), index * FRAME, FRAME);
    }

    @Override
    protected void free(MemorySegment handle) {
      live--;
    }

    @Override
    protected void copy(MemorySegment handle, MemorySegment pixels) {
      // No picture
    }

    @Override
    protected boolean moveTo(long nanos) {
      requests.add(nanos);
      long index = landing.applyAsLong(nanos);
      if (index < 0) {
        return false;
      }
      next = (int) index;
      toSkip = skipped;
      return true;
    }

    @Override
    protected void restart() {
      restarts++;
      next = 0;
      toSkip = 0;
    }

    @Override
    protected void closeSource() {
      // Nothing to release
    }

    @Override
    public int width() {
      return 2;
    }

    @Override
    public int height() {
      return 2;
    }

    @Override
    public double pixelAspectRatio() {
      return 1;
    }

    @Override
    public double frameRate() {
      return 25;
    }

    @Override
    public long duration() {
      return FRAMES * FRAME;
    }

    @Override
    public boolean seekable() {
      return true;
    }

    @Override
    public boolean hasSound() {
      return false;
    }

    @Override
    public void setMuted(boolean muted) {
      // No sound
    }

    @Override
    public void setVolume(double volume) {
      // No sound
    }

    long shown() {
      return readFrame(null, true, 0);
    }
  }

  /** The key frame at or before a time, a key frame every second. */
  private static long keyBefore(long nanos) {
    return nanos / FRAME / 25 * 25;
  }

  @Test
  void a_seek_decodes_from_the_key_frame_to_the_frame_of_the_time() throws Throwable {
    Source source = new Source(PacedVideoStreamTest::keyBefore, 0);
    assertTrue(source.seek(37 * FRAME + 5));
    assertEquals(37 * FRAME, source.shown());
    assertEquals(List.of(37 * FRAME + 5), source.requests);
    assertEquals(0, source.restarts);
    source.close();
    assertEquals(0, source.live, "every frame is released");
  }

  @Test
  void a_source_that_comes_out_after_the_time_is_asked_for_an_earlier_one() throws Throwable {
    // A source without an index: it starts on the key frame after the time
    Source source = new Source(nanos -> keyBefore(nanos) + (nanos % (25 * FRAME) == 0 ? 0 : 25), 0);
    assertTrue(source.seek(37 * FRAME));
    assertEquals(37 * FRAME, source.shown());
    assertEquals(2, source.requests.size());
    assertEquals(0, source.restarts);
    source.close();
    assertEquals(0, source.live);
  }

  @Test
  void a_time_the_source_refuses_is_reached_from_an_earlier_one() throws Throwable {
    // The last second of the video is refused, as a source does whose duration is an estimate
    Source source = new Source(nanos -> nanos >= 75 * FRAME ? -1 : keyBefore(nanos), 0);
    assertTrue(source.seek(99 * FRAME));
    assertEquals(99 * FRAME, source.shown());
    assertFalse(source.ended());
    source.close();
    assertEquals(0, source.live);
  }

  @Test
  void frames_left_out_around_the_time_send_the_seek_back_to_the_first_frame() throws Throwable {
    // After a move the source gives the key frame, then leaves three frames out
    Source source = new Source(PacedVideoStreamTest::keyBefore, 3);
    assertTrue(source.seek(2 * FRAME));
    assertEquals(2 * FRAME, source.shown(), "the frame asked for, not the one after the hole");
    assertEquals(1, source.restarts);
    source.close();
    assertEquals(0, source.live);
  }

  @Test
  void frames_left_out_before_the_time_do_not_matter() throws Throwable {
    Source source = new Source(PacedVideoStreamTest::keyBefore, 3);
    assertTrue(source.seek(40 * FRAME));
    assertEquals(40 * FRAME, source.shown());
    assertEquals(0, source.restarts);
    source.close();
    assertEquals(0, source.live);
  }

  @Test
  void a_source_that_never_moves_is_read_again_from_its_first_frame() throws Throwable {
    Source source = new Source(nanos -> -1, 0);
    assertTrue(source.seek(10 * FRAME));
    assertEquals(10 * FRAME, source.shown());
    assertEquals(1, source.restarts);
    source.close();
    assertEquals(0, source.live);
  }
}
