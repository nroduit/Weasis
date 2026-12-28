/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.video;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.command.CommandVocabulary;

@DisplayNameGeneration(ReplaceUnderscores.class)
class VideoCommandsTest {

  @Test
  void the_video_namespace_follows_the_command_vocabulary() {
    assertEquals(List.of(), CommandVocabulary.allViolations("video", new VideoCommands()));
  }

  @Test
  void a_time_is_told_in_seconds_to_the_millisecond() {
    assertEquals(5.005, VideoCommands.seconds(5_005_000_000L));
    assertEquals(0.033, VideoCommands.seconds(33_366_666L));
  }

  @Test
  void a_speed_is_one_of_those_of_the_bar() {
    assertEquals(2, VideoControls.rateIndex(1.0));
    assertEquals(0, VideoControls.rateIndex(0.25));
    assertEquals(-1, VideoControls.rateIndex(3.0));
  }
}
