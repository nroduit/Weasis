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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.formdev.flatlaf.util.SystemInfo;
import java.net.URI;
import org.junit.jupiter.api.Test;
import org.weasis.dicom.video.player.windows.Mf;

class VideoBackendsTest {

  /** Nothing listens there: a stream that is opened would wait for its refusal. */
  private static final URI ADDRESS = URI.create("http://127.0.0.1:9/0/video.mpg"); // NON-NLS

  @Test
  void on_windows_only_an_mp4_file_is_read_by_pieces() {
    assumeTrue(SystemInfo.isWindows && Mf.isAvailable() && !VideoBackends.disabledBySetting());
    VideoLocation programStream = new VideoLocation(null, ADDRESS, false);
    assertFalse(VideoBackends.readsByPieces(programStream));
    assertTrue(VideoBackends.readsByPieces(new VideoLocation(null, ADDRESS, true)));
    long start = System.nanoTime();
    assertThrows(VideoUnavailableException.class, () -> VideoBackends.open(programStream));
    assertTrue(System.nanoTime() - start < 2_000_000_000L, "refused before it is opened");
  }

  @Test
  void on_windows_a_video_stays_on_its_server_when_its_coding_is_decoded_and_in_an_mp4_file() {
    assumeTrue(SystemInfo.isWindows && Mf.isAvailable() && !VideoBackends.disabledBySetting());
    assertFalse(VideoBackends.opensAddresses("MPEG-2")); // NON-NLS
    for (String coding : new String[] {"H.264", "HEVC"}) { // NON-NLS
      assertEquals(!Mf.decoders(coding).isEmpty(), VideoBackends.opensAddresses(coding), coding);
    }
    assertTrue(VideoBackends.opensAddresses(null), "a coding that is not known is tried");
  }
}
