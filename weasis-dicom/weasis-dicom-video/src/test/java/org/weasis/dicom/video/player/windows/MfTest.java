/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.video.player.windows;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import com.formdev.flatlaf.util.SystemInfo;
import java.lang.foreign.ValueLayout;
import org.junit.jupiter.api.Test;

class MfTest {

  @Test
  void a_guid_has_the_memory_layout_of_windows() {
    // IID_IMF2DBuffer: the first three groups are numbers in the byte order of the processor,
    // the last two are bytes in the order they are written
    byte[] bytes = Mf.guid("7dc9d5f9-9ed9-44ec-9bbf-0600bb589fbb").toArray(ValueLayout.JAVA_BYTE);
    assertArrayEquals(
        new byte[] {
          (byte) 0xf9,
          (byte) 0xd5,
          (byte) 0xc9,
          0x7d,
          (byte) 0xd9,
          (byte) 0x9e,
          (byte) 0xec,
          0x44,
          (byte) 0x9b,
          (byte) 0xbf,
          0x06,
          0x00,
          (byte) 0xbb,
          0x58,
          (byte) 0x9f,
          (byte) 0xbb
        },
        bytes);
  }

  @Test
  void a_result_is_told_as_windows_writes_it() {
    assertEquals("0xC00D36C4", Mf.hex(0xC00D36C4));
  }

  @Test
  void off_windows_the_framework_is_absent_and_tells_why() {
    assumeFalse(SystemInfo.isWindows);
    assertFalse(Mf.isAvailable());
    assertNotNull(Mf.unavailableReason());
    assertTrue(Mf.decoders("H.264").isEmpty());
  }
}
