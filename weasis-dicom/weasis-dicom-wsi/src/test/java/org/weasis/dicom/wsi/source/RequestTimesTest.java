/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.wsi.source;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(ReplaceUnderscores.class)
class RequestTimesTest {

  private static boolean areListsFaster(long single, long list) {
    RequestTimes times = new RequestTimes();
    times.add(1, single);
    assertTrue(times.tryList(4));
    assertFalse(times.areListsFaster(), "nothing is known yet");
    times.add(4, list);
    return times.areListsFaster();
  }

  @Test
  void the_lists_are_left_when_a_server_is_slow_to_make_them() {
    assertFalse(areListsFaster(2, 980));
  }

  @Test
  void the_lists_are_used_when_they_spare_time_or_in_doubt() {
    assertTrue(areListsFaster(60, 62));
    assertTrue(areListsFaster(10, 50));
  }

  @Test
  void one_short_list_is_tried_once_there_is_a_single_frame_to_compare_it_with() {
    RequestTimes times = new RequestTimes();
    assertFalse(times.tryList(4));
    times.add(1, 10);
    assertFalse(times.tryList(RequestTimes.TRIAL_FRAMES + 1));
    assertFalse(times.tryList(1));
    assertTrue(times.tryList(2));
    assertFalse(times.tryList(2));
  }
}
