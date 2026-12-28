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

import java.util.Arrays;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.opencv.core.Mat;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.ui.editor.image.ImageRegionStatistics;
import org.weasis.core.ui.model.graphic.GraphicArea;
import org.weasis.core.ui.model.graphic.imp.seg.SegMeasurableLayer;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.TimeAxis;
import org.weasis.dicom.codec.TimeCurve;
import org.weasis.opencv.op.ImageAnalyzer;

/**
 * Measures a region at the same slice of every phase of a dynamic series: the stored values of each
 * image through its own modality lookup, as the statistics of a region are measured. It reads the
 * pixels of every phase, so it runs off the event thread.
 */
public final class TimeCurveSampler {

  private static final Logger LOGGER = LoggerFactory.getLogger(TimeCurveSampler.class);

  private TimeCurveSampler() {}

  /** The axis a curve is read along: the one of the series when it has several phases. */
  public static TimeAxis axisOf(MediaSeries<DicomImageElement> series) {
    if (series == null) {
      return null;
    }
    TimeAxis axis = TimeAxis.of(series);
    return axis.size() > 1 ? axis : null;
  }

  /** The 0-based rank of an image among the slices of its phase, {@code -1} when it has none. */
  public static int sliceOf(TimeAxis axis, DicomImageElement image) {
    int phase = image == null ? 0 : axis.phaseOf(image);
    return phase < 1 ? -1 : axis.phase(phase).images().indexOf(image);
  }

  /**
   * The curve of a region.
   *
   * @param axis the time axis of the series
   * @param slice the 0-based rank of the slice in each phase
   * @param region the region, in the pixels of the image
   * @param label the name of the region
   * @param cancelled asked before each phase; the answer is null once it says true
   * @return the curve, with NaN at the phases that have no such slice or could not be read; null
   *     when cancelled
   */
  public static TimeCurve sample(
      TimeAxis axis, int slice, GraphicArea region, String label, BooleanSupplier cancelled) {
    int count = axis.size();
    double[] mean = nan(count);
    double[] min = nan(count);
    double[] max = nan(count);
    double[] sd = nan(count);
    String unit = null;
    for (int i = 0; i < count; i++) {
      if (cancelled != null && cancelled.getAsBoolean()) {
        return null;
      }
      List<DicomImageElement> images = axis.phase(i + 1).images();
      if (slice < 0 || slice >= images.size()) {
        continue;
      }
      DicomImageElement image = images.get(slice);
      SegMeasurableLayer<DicomImageElement> layer = new SegMeasurableLayer<>(image);
      List<Mat> prepared = List.of();
      try {
        prepared = ImageRegionStatistics.prepareInputImages(region, layer);
        if (prepared.size() != 2 || prepared.get(0).channels() != 1) {
          continue;
        }
        double[][] s = ImageAnalyzer.meanStdDev(prepared.get(0), prepared.get(1), null, null);
        if (s.length < 5 || s[0].length == 0 || s[4][0] <= 0.0) {
          continue;
        }
        double a = layer.pixelToRealValue(s[0][0]);
        double b = layer.pixelToRealValue(s[1][0]);
        min[i] = Math.min(a, b); // an inverse lookup swaps them
        max[i] = Math.max(a, b);
        mean[i] = ImageRegionStatistics.realValue(layer, s[2][0]);
        sd[i] = Math.abs(ImageRegionStatistics.realValue(layer, s[2][0] + s[3][0]) - mean[i]);
        if (unit == null) {
          unit = layer.getPixelValueUnit();
        }
      } catch (RuntimeException e) {
        LOGGER.warn("Cannot measure the region at phase {}", i + 1, e);
      } finally {
        if (prepared.size() == 2 && prepared.get(1) != null) {
          prepared.get(1).release();
        }
      }
    }
    return new TimeCurve(
        label,
        unit,
        TimeCurve.timeUnitOf(axis),
        axis.offsets(),
        mean,
        min,
        max,
        sd,
        TimeCurve.defaultBaseline(axis));
  }

  private static double[] nan(int count) {
    double[] values = new double[count];
    Arrays.fill(values, Double.NaN);
    return values;
  }
}
