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

import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.weasis.core.api.gui.util.CineTimeline;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.media.data.TagW.TagType;

/**
 * How a multi-frame object asks to be played: the timing of its frames, the range of the loop and
 * its sequencing, as read in the Cine and Multi-frame modules (PS3.3 C.7.6.5, C.7.6.6).
 *
 * <p>The nominal timing is the first that is present and valid in this order:
 *
 * <ol>
 *   <li>Frame Time Vector (0018,1065), when the Frame Increment Pointer names it and its values are
 *       not all equal: each frame has its own duration;
 *   <li>Recommended Display Frame Rate (0008,2144): the rate the device asks for at display, which
 *       differs from the acquisition timing for a slowed or accelerated loop;
 *   <li>Frame Time (0018,1063), or a Frame Time Vector of equal values;
 *   <li>Cine Rate (0018,0040);
 *   <li>the fallback rate of the viewer.
 * </ol>
 *
 * A rate outside {@link CineTimeline#MIN_RATE} – {@link CineTimeline#MAX_RATE} is treated as
 * absent.
 *
 * @param frameDurationsMs the time each frame stays on screen in milliseconds, null when the object
 *     has a constant rate or none
 * @param rate the constant rate in frames per second, null when the object gives none
 * @param startTrim the first frame of the loop from 1, null when absent
 * @param stopTrim the last frame of the loop from 1, null when absent
 * @param sweep true when the object asks to be played forth and back (Preferred Playback Sequencing
 *     = 1)
 */
public record CineTiming( // NOSONAR a carrier, never compared
    double[] frameDurationsMs, Double rate, Integer startTrim, Integer stopTrim, boolean sweep) {

  /** The tag under which the timing of an object is kept with its images. */
  public static final TagW TAG = new TagW("CineTiming", TagType.OBJECT); // NON-NLS

  /**
   * Reads the timing of an object.
   *
   * @return the timing, or null when the object says nothing about its playback
   */
  public static CineTiming read(Attributes dcm) {
    if (dcm == null) {
      return null;
    }
    double[] durations = null;
    Double rate = null;

    double[] vector = pointsTo(dcm, Tag.FrameTimeVector) ? doubles(dcm, Tag.FrameTimeVector) : null;
    Double vectorRate = null;
    if (vector != null && vector.length > 1) {
      if (isConstant(vector)) {
        vectorRate = rateOfFrameTime(vector[1]);
      } else {
        durations = durations(vector);
      }
    }
    if (durations == null) {
      rate = validRate(number(dcm, Tag.RecommendedDisplayFrameRate));
      if (rate == null) {
        rate = rateOfFrameTime(number(dcm, Tag.FrameTime));
      }
      if (rate == null) {
        rate = vectorRate;
      }
      if (rate == null) {
        rate = validRate(number(dcm, Tag.CineRate));
      }
    }

    Integer start = dcm.containsValue(Tag.StartTrim) ? (int) number(dcm, Tag.StartTrim) : null;
    Integer stop = dcm.containsValue(Tag.StopTrim) ? (int) number(dcm, Tag.StopTrim) : null;
    boolean sweep = dcm.getInt(Tag.PreferredPlaybackSequencing, 0) == 1;

    if (durations == null && rate == null && start == null && stop == null && !sweep) {
      return null;
    }
    return new CineTiming(durations, rate, start, stop, sweep);
  }

  /**
   * The loop of a view showing the frames of this object.
   *
   * @param count the number of frames the view scrolls through
   * @param fallbackRate the rate used when the object gives none, in frames per second
   */
  public CineTimeline timeline(int count, double fallbackRate) {
    CineTimeline timeline;
    if (frameDurationsMs != null && frameDurationsMs.length == count) {
      timeline = CineTimeline.variable(frameDurationsMs);
    } else if (frameDurationsMs != null) {
      // Not the frames of the object (a filter): the mean rate of its vector
      timeline = CineTimeline.constant(count, CineTimeline.variable(frameDurationsMs).rate());
    } else {
      timeline = CineTimeline.constant(count, rate == null ? fallbackRate : rate);
    }
    // Trim values are kept when both are consistent with the frames; a single one bounds its side
    int first = startTrim == null ? 1 : startTrim;
    int last = stopTrim == null ? count : stopTrim;
    if ((startTrim != null || stopTrim != null) && first >= 1 && first < last && last <= count) {
      timeline = timeline.withRange(first - 1, last - 1);
    }
    return timeline.withSweep(sweep);
  }

  /** The loop of a view whose object says nothing about its playback. */
  public static CineTimeline fallback(int count, double fallbackRate) {
    return CineTimeline.constant(count, fallbackRate);
  }

  private static boolean pointsTo(Attributes dcm, int tag) {
    int[] pointers = dcm.getInts(Tag.FrameIncrementPointer);
    if (pointers != null) {
      for (int p : pointers) {
        if (p == tag) {
          return true;
        }
      }
    }
    return false;
  }

  /** A numeric value whatever its representation (IS, DS); 0 when absent or not a number. */
  private static double number(Attributes dcm, int tag) {
    String value = dcm.getString(tag);
    if (value != null) {
      try {
        return Double.parseDouble(value.trim());
      } catch (NumberFormatException e) {
        // not a number: absent
      }
    }
    return 0;
  }

  private static double[] doubles(Attributes dcm, int tag) {
    String[] values = dcm.getStrings(tag);
    if (values == null) {
      return null;
    }
    double[] result = new double[values.length];
    for (int i = 0; i < values.length; i++) {
      try {
        result[i] = Double.parseDouble(values[i].trim());
      } catch (NumberFormatException e) {
        return null;
      }
    }
    return result;
  }

  /** The first value of a vector is the time of the first frame, 0: it is not an increment. */
  private static boolean isConstant(double[] vector) {
    for (int i = 2; i < vector.length; i++) {
      if (Math.abs(vector[i] - vector[1]) > 1e-6) {
        return false;
      }
    }
    return true;
  }

  /**
   * The value i of the vector is the time between the frames i − 1 and i: the frame i − 1 stays on
   * screen that long. The last frame takes the mean of the others.
   */
  private static double[] durations(double[] vector) {
    int n = vector.length;
    double[] durations = new double[n];
    double sum = 0;
    int valid = 0;
    for (int i = 1; i < n; i++) {
      durations[i - 1] = vector[i];
      if (vector[i] > 0) {
        sum += vector[i];
        valid++;
      }
    }
    if (valid == 0) {
      return null;
    }
    double mean = sum / valid;
    if (!CineTimeline.isValidRate(1000.0 / mean)) {
      return null;
    }
    durations[n - 1] = mean;
    return durations;
  }

  private static Double rateOfFrameTime(double frameTimeMs) {
    return frameTimeMs > 0 ? validRate(1000.0 / frameTimeMs) : null;
  }

  private static Double validRate(double rate) {
    return CineTimeline.isValidRate(rate) ? rate : null;
  }
}
