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

/**
 * Whether a server gives the frames of an instance faster in lists or one by one, from the requests
 * already made. Neither is always right: a list spares the round trips and the seeks of dcm4chee,
 * when Orthanc reads the whole instance for it, which takes seconds at the base level of a slide.
 *
 * <p>The frames are asked for one by one until a first list, tried by one request only, shows what
 * it is worth. The best time of each way is compared, not the mean: the requests run together and
 * wait for each other. Safe for concurrent use.
 */
final class RequestTimes {

  /** The most frames of the list that is tried. */
  static final int TRIAL_FRAMES = 4;

  /** How much slower a frame of a list may be: the lists are kept in doubt. */
  private static final double MARGIN = 1.5;

  private boolean tried;
  private long bestSingle = Long.MAX_VALUE;
  private long bestOfList = Long.MAX_VALUE;

  /**
   * @param frames the frames received by the request
   * @param nanos how long it took
   */
  synchronized void add(int frames, long nanos) {
    if (frames == 1) {
      bestSingle = Math.min(bestSingle, nanos);
    } else if (frames > 1) {
      bestOfList = Math.min(bestOfList, nanos / frames);
    }
  }

  /**
   * Whether the caller should ask for its frames in a list, being told so once, when there is a
   * single frame to compare it with.
   */
  synchronized boolean tryList(int frames) {
    if (tried || frames < 2 || frames > TRIAL_FRAMES || bestSingle == Long.MAX_VALUE) {
      return false;
    }
    tried = true;
    return true;
  }

  /** Whether the lists are known to be worth it. */
  synchronized boolean areListsFaster() {
    return bestOfList != Long.MAX_VALUE && bestOfList <= MARGIN * bestSingle;
  }
}
