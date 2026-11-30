/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.wave;

/**
 * An event of the displayed recording: a temporal annotation of the waveform object or of a
 * Structured Report, once located on the time axis.
 *
 * @param start seconds after the start of the displayed data
 * @param end seconds after the start; equal to {@code start} for a point
 * @param label the text of the annotation, may be null
 * @param external true when it comes from another object (an SR), false from the waveform itself
 */
public record WaveEvent(double start, double end, String label, boolean external)
    implements Comparable<WaveEvent> {

  @Override
  public int compareTo(WaveEvent other) {
    int byStart = Double.compare(start, other.start);
    return byStart != 0 ? byStart : Double.compare(end, other.end);
  }

  /** The time of the event as m:ss.s, with its duration when it is not a point. */
  public String time() {
    String text = clock(start);
    if (end > start) {
      text += " (" + WaveFormats.VALUE.format(end - start) + " s)"; // NON-NLS
    }
    return text;
  }

  static String clock(double seconds) {
    long tenths = Math.round(seconds * 10);
    long h = tenths / 36000;
    long m = (tenths % 36000) / 600;
    long s = (tenths % 600) / 10;
    String base =
        h > 0
            ? String.format("%d:%02d:%02d", h, m, s) // NON-NLS
            : String.format("%d:%02d", m, s); // NON-NLS
    return base + "." + tenths % 10;
  }
}
