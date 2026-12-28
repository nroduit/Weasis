/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.editor.image.export;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.media.data.MaskingProfile;

class FrameSinksTest {

  private record Format(String extension) implements FrameSinkFactory {
    @Override
    public String title() {
      return extension;
    }

    @Override
    public String advice() {
      return "";
    }

    @Override
    public boolean buffersRawFrames() {
      return false;
    }

    @Override
    public FrameSink create(Path file, MaskingProfile profile) {
      return null;
    }
  }

  @AfterEach
  void clear() {
    FrameSinks.unregister("mp4");
  }

  @Test
  void a_format_that_is_not_registered_is_not_offered() {
    assertNull(FrameSinks.forExtension("mp4"));
    assertEquals(".apng, .png or .gif", FrameSinks.extensions(List.of(".apng", ".png", ".gif")));
    List<FrameSinkFactory> base = List.of(new Format("apng"));
    assertEquals(base, FrameSinks.with(base));
  }

  @Test
  void a_registered_format_follows_the_ones_always_there() {
    Format mp4 = new Format("mp4");
    FrameSinks.register(mp4);
    FrameSinks.register(mp4);
    Format apng = new Format("apng");
    assertEquals(List.of(apng, mp4), FrameSinks.with(List.of(apng)));
    assertSame(mp4, FrameSinks.forExtension("MP4"));
    assertEquals(
        ".apng, .png, .gif or .mp4", FrameSinks.extensions(List.of(".apng", ".png", ".gif")));
    FrameSinks.unregister("mp4");
    assertNull(FrameSinks.forExtension("mp4"));
  }
}
