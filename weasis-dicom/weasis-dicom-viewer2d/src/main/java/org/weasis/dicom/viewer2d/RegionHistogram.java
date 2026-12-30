/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.viewer2d;

/**
 * The histogram of a region in a few bins: the counts the viewer keeps per stored value, grouped
 * between the smallest and the largest value the region holds.
 *
 * @param first stored value at the lower edge of the first bin
 * @param width stored values one bin spans
 * @param counts pixels per bin, from the smallest values to the largest
 */
record RegionHistogram( // NOSONAR a carrier, never compared
    double first, double width, long[] counts) {

  static final int MAX_BINS = 256;

  /**
   * Groups {@code histogram}, which counts the stored values from {@code minimum} to {@code
   * maximum} in entries of equal width, into {@code bins} bins at most; null when it counts
   * nothing.
   */
  static RegionHistogram of(float[] histogram, double minimum, double maximum, int bins) {
    int low = -1;
    int high = -1;
    for (int i = 0; i < histogram.length; i++) {
      if (histogram[i] > 0) {
        if (low < 0) {
          low = i;
        }
        high = i;
      }
    }
    if (low < 0) {
      return null;
    }
    // one entry per stored value for integer images, a share of the range otherwise
    boolean perValue = histogram.length == (int) maximum - (int) minimum + 1;
    double unit = perValue ? 1 : (maximum - minimum) / histogram.length;
    int span = high - low + 1;
    int group = (span + bins - 1) / bins;
    long[] counts = new long[(span + group - 1) / group];
    for (int i = low; i <= high; i++) {
      counts[(i - low) / group] += Math.round(histogram[i]);
    }
    return new RegionHistogram(minimum + low * unit, group * unit, counts);
  }
}
