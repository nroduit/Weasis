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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.IntStream;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Sequence;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.VR;
import org.dcm4che3.util.UIDUtils;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.provenance.Provenance;
import org.weasis.core.util.FileUtil;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.TimeAxis;
import org.weasis.dicom.codec.TimeCurve;
import org.weasis.dicom.codec.TimeMaps;
import org.weasis.dicom.codec.export.ContributingEquipment;
import org.weasis.dicom.viewer2d.mip.SeriesBuilder;
import org.weasis.dicom.viewer2d.mpr.DerivedStack;
import org.weasis.dicom.viewer2d.mpr.RawImageIO;
import org.weasis.dicom.viewer2d.subtraction.SubtractionBuilder;
import org.weasis.opencv.data.FileRawImage;
import org.weasis.opencv.data.ImageCV;
import org.weasis.opencv.data.PlanarImage;

/**
 * The maps over time of a dynamic series (peak enhancement, time to peak, wash-in, wash-out) as
 * derived series: one image per slice position, computed from every phase of that position, listed
 * in the study of the series like a subtraction, so it is hung, reformatted and exported like any
 * series. The values are 32-bit floats in the unit of the map.
 */
public final class TimeMapService {

  private static final Logger LOGGER = LoggerFactory.getLogger(TimeMapService.class);

  /** The pixels whose baseline is below this share of the largest baseline are 0, by default. */
  public static final double DEFAULT_THRESHOLD_PERCENT = 10.0;

  /**
   * A map known to this session.
   *
   * @param floor the baseline value under which a pixel is 0
   * @param low the 1st percentile of the middle slice, pixels under the floor left out
   * @param high its 99th percentile
   */
  public record TimeMap(
      TimeMaps.Kind kind,
      DicomSeries series,
      MediaSeries<DicomImageElement> source,
      Path cacheDir,
      int slices,
      int phases,
      int baselinePhases,
      double thresholdPercent,
      double floor,
      String unit,
      double low,
      double high) {

    public String seriesUid() {
      return TagD.getTagValue(series, Tag.SeriesInstanceUID, String.class);
    }
  }

  private static final Map<String, TimeMap> MAPS = new ConcurrentHashMap<>();

  private TimeMapService() {}

  /** Whether maps over time can be computed from the series: several phases of the same slices. */
  public static boolean accepts(MediaSeries<DicomImageElement> series) {
    if (series == null || series.getTagValue(TagW.Derivation) != null) {
      return false;
    }
    TimeAxis axis = TimeCurveSampler.axisOf(series);
    return axis != null && sameSlices(axis);
  }

  private static boolean sameSlices(TimeAxis axis) {
    int count = axis.phase(1).count();
    return count > 0 && axis.phases().stream().allMatch(phase -> phase.count() == count);
  }

  /**
   * Builds the map and lists it in the study of the series; the map already built with the same
   * choices is returned as is. Not on the event thread: every image of the series is read.
   *
   * @param baseline the number of leading phases averaged as baseline, null for the default of the
   *     curves
   * @param thresholdPercent the share of the largest baseline of the middle slice under which a
   *     pixel is 0
   */
  public static TimeMap create(
      MediaSeries<DicomImageElement> series,
      TimeMaps.Kind kind,
      Integer baseline,
      double thresholdPercent)
      throws IOException {
    if (series == null || series.getTagValue(TagW.Derivation) != null) {
      throw new IllegalStateException("A series Weasis derived cannot be the source of a map");
    }
    TimeAxis axis = TimeCurveSampler.axisOf(series);
    if (axis == null) {
      throw new IllegalStateException("The series has one phase: no map over time");
    }
    if (!sameSlices(axis)) {
      throw new IllegalStateException("The phases of the series have not the same slices");
    }
    if (thresholdPercent < 0 || thresholdPercent > 100) {
      throw new IllegalArgumentException("The threshold is a percentage, from 0 to 100");
    }
    int baselinePhases = baseline == null ? TimeCurve.defaultBaseline(axis) : baseline;
    if (baselinePhases < 1 || baselinePhases >= axis.size()) {
      throw new IllegalArgumentException(
          "The baseline is between 1 and the number of phases less one, " + (axis.size() - 1));
    }
    String sourceUid = TimeAxis.uidOf(series);
    String key =
        String.format(
            Locale.ROOT,
            "timemap|%s|%s|%d|%.4f", // NON-NLS
            sourceUid,
            kind.id(),
            baselinePhases,
            thresholdPercent);
    String seriesUid = UIDUtils.createNameBasedUID(key.getBytes(StandardCharsets.UTF_8));
    TimeMap known = MAPS.get(seriesUid);
    if (known != null && DerivedSeries.isRegistered(known.series(), seriesUid)) {
      return known;
    }

    int slices = axis.phase(1).count();
    int middle = slices / 2;
    double[] times = axis.offsets();
    double floor = thresholdPercent / 100.0 * largestBaseline(axis, middle, baselinePhases);
    Path dir = SubtractionBuilder.CACHE_DIR.resolve(seriesUid);
    FileUtil.delete(dir);
    Files.createDirectories(dir);
    FileRawImage[] files = new FileRawImage[slices];
    double[][] range = new double[1][];
    try {
      IntStream.range(0, slices)
          .parallel()
          .forEach(
              slice -> {
                float[][] phases = read(axis, slice);
                DicomImageElement first = axis.phase(1).images().get(slice);
                int rows = TagD.getTagValue(first, Tag.Rows, Integer.class);
                int columns = TagD.getTagValue(first, Tag.Columns, Integer.class);
                float[] values = TimeMaps.compute(kind, phases, times, baselinePhases, floor);
                if (slice == middle) {
                  range[0] = percentiles(values, TimeMaps.baseline(phases, baselinePhases), floor);
                }
                ImageCV stored = new ImageCV(rows, columns, CvType.CV_32FC1);
                try {
                  stored.put(0, 0, values);
                  FileRawImage raw =
                      new FileRawImage(dir.resolve("map_" + slice + ".wcv")); // NON-NLS
                  if (!raw.write(stored)) {
                    throw new IllegalStateException("Cannot write the slice " + raw.path());
                  }
                  files[slice] = raw;
                } finally {
                  stored.release();
                }
              });
    } catch (RuntimeException e) {
      FileUtil.delete(dir);
      throw e;
    }

    DicomImageElement reference = axis.phase(1).images().get(middle);
    Attributes source = reference.getMediaReader().getDicomObject();
    String timeUnit = TimeCurve.timeUnitOf(axis);
    String unit = kind.unit(reference.getPixelValueUnit(), timeUnit);
    String derivation =
        String.format(
            Locale.ROOT,
            "%s map over %d phases, baseline %d phase(s), 0 where the baseline is under %.4g", // NON-NLS
            kind.id(),
            axis.size(),
            baselinePhases,
            floor);
    Attributes base = SeriesBuilder.getBaseAttributes(source);
    base.remove(Tag.VOILUTSequence);
    String description = kind.code() + " " + describe(series, source); // NON-NLS
    base.setString(
        Tag.SeriesDescription,
        VR.LO,
        description.length() > 64 ? description.substring(0, 64).trim() : description);
    base.setString(Tag.ImageType, VR.CS, "DERIVED", "SECONDARY", "OTHER", kind.code()); // NON-NLS
    base.setInt(Tag.SeriesNumber, VR.IS, source.getInt(Tag.SeriesNumber, 0) + 2000);
    base.setString(Tag.DerivationDescription, VR.ST, derivation);
    ContributingEquipment.weasis(base, derivation);
    base.setString(Tag.PhotometricInterpretation, VR.CS, "MONOCHROME2"); // NON-NLS
    double low = range[0] == null ? 0 : range[0][0];
    double high = range[0] == null ? 1 : range[0][1];
    base.setDouble(Tag.WindowCenter, VR.DS, (low + high) / 2);
    base.setDouble(Tag.WindowWidth, VR.DS, Math.max(high - low, 1e-3));
    base.setString(Tag.WindowCenterWidthExplanation, VR.LO, kind.code());
    base.setString(Tag.VOILUTFunction, VR.CS, "LINEAR_EXACT"); // NON-NLS

    List<DicomImageElement> images =
        IntStream.range(0, slices)
            .mapToObj(i -> element(axis, i, files[i], base, seriesUid, key, unit))
            .toList();
    DicomSeries derived = new DicomSeries(seriesUid);
    derived.addAll(images);
    images.getFirst().getMediaReader().writeMetaData(derived);
    derived.setTag(TagW.Derivation, kind.code());
    derived.setTag(
        TagW.Provenance,
        Provenance.computed(
            "view2d:time-map", // NON-NLS
            derivation,
            List.of(Provenance.header("(0020,000E)", sourceUid)))); // NON-NLS
    TimeMap map =
        new TimeMap(
            kind,
            derived,
            series,
            dir,
            slices,
            axis.size(),
            baselinePhases,
            thresholdPercent,
            floor,
            unit,
            low,
            high);
    GuiExecutor.invokeAndRethrow(() -> DerivedSeries.register(series, derived));
    MAPS.put(seriesUid, map);
    LOGGER.info("Map over time {} built: {} slices from {} phases", seriesUid, slices, axis.size());
    return map;
  }

  /** The maps of this session the explorer still holds. */
  public static List<TimeMap> list() {
    MAPS.values().removeIf(map -> !DerivedSeries.isRegistered(map.series(), map.seriesUid()));
    return MAPS.values().stream()
        .sorted(java.util.Comparator.comparing(TimeMap::seriesUid))
        .toList();
  }

  /** Removes the map from the explorer and its slices from the cache. */
  public static boolean delete(String seriesUid) {
    TimeMap map = seriesUid == null ? null : MAPS.remove(seriesUid);
    if (map == null) {
      return false;
    }
    DerivedSeries.delete(map.series(), seriesUid, map.cacheDir());
    return true;
  }

  /**
   * Computes the map away from the event thread, then shows it in the selected pane; a failure is
   * told in a dialog. For the menu of a view.
   */
  public static void createAndOpen(MediaSeries<DicomImageElement> series, TimeMaps.Kind kind) {
    Thread.ofVirtual()
        .name("time-map") // NON-NLS
        .start(
            () -> {
              try {
                TimeMap map = create(series, kind, null, DEFAULT_THRESHOLD_PERCENT);
                GuiExecutor.execute(() -> DerivedSeries.open(map.series()));
              } catch (IOException | RuntimeException e) {
                LOGGER.error("Cannot compute the map over time", e);
                GuiExecutor.execute(
                    () ->
                        javax.swing.JOptionPane.showMessageDialog(
                            org.weasis.core.api.gui.util.GuiUtils.getUICore()
                                .getApplicationWindow(),
                            Messages.format("TimeMap.failed", e.getMessage()),
                            Messages.getString("TimeMap.menu"),
                            javax.swing.JOptionPane.ERROR_MESSAGE));
              }
            });
  }

  /** The values of every phase at one slice position, through the modality lookup. */
  private static float[][] read(TimeAxis axis, int slice) {
    float[][] phases = new float[axis.size()][];
    int length = -1;
    for (int i = 0; i < phases.length; i++) {
      DicomImageElement element = axis.phase(i + 1).images().get(slice);
      PlanarImage image = element.getUncachedModalityLutImage(null);
      if (image == null) {
        throw new IllegalStateException("An image of phase " + (i + 1) + " cannot be read");
      }
      Mat values = new Mat();
      try {
        if (image.channels() != 1) {
          throw new IllegalStateException("A map over time needs images of one channel");
        }
        image.toMat().convertTo(values, CvType.CV_32F);
        float[] data = new float[(int) values.total()];
        values.get(0, 0, data);
        if (length >= 0 && data.length != length) {
          throw new IllegalStateException("The phases of a slice have different sizes");
        }
        length = data.length;
        phases[i] = data;
      } finally {
        values.release();
        image.release();
      }
    }
    return phases;
  }

  private static double largestBaseline(TimeAxis axis, int slice, int baselinePhases) {
    float[] base = TimeMaps.baseline(read(axis, slice), baselinePhases);
    double max = 0;
    for (float value : base) {
      max = Math.max(max, value);
    }
    return max;
  }

  /** The 1st and 99th percentiles of the pixels that have a value. */
  private static double[] percentiles(float[] values, float[] base, double floor) {
    float[] kept = new float[values.length];
    int count = 0;
    for (int i = 0; i < values.length; i++) {
      if (base[i] >= floor) {
        kept[count++] = values[i];
      }
    }
    if (count == 0) {
      return new double[] {0, 1};
    }
    Arrays.sort(kept, 0, count);
    return new double[] {
      kept[(int) Math.round(0.01 * (count - 1))], kept[(int) Math.round(0.99 * (count - 1))]
    };
  }

  private static String describe(MediaSeries<DicomImageElement> series, Attributes source) {
    String text = source.getString(Tag.SeriesDescription);
    return StringUtil.hasText(text) ? text : "series " + source.getInt(Tag.SeriesNumber, 0);
  }

  /** The instance of one slice position, with the instances of every phase as its sources. */
  private static DicomImageElement element(
      TimeAxis axis,
      int slice,
      FileRawImage raw,
      Attributes base,
      String seriesUid,
      String key,
      String unit) {
    DicomImageElement image = axis.phase(1).images().get(slice);
    Attributes attributes = new Attributes(base);
    Sequence sources = attributes.newSequence(Tag.SourceImageSequence, axis.size());
    for (TimeAxis.Phase phase : axis.phases()) {
      DicomImageElement element = phase.images().get(slice);
      Attributes item = new Attributes(2);
      item.setString(
          Tag.ReferencedSOPClassUID,
          VR.UI,
          TagD.getTagValue(element, Tag.SOPClassUID, String.class));
      item.setString(
          Tag.ReferencedSOPInstanceUID,
          VR.UI,
          TagD.getTagValue(element, Tag.SOPInstanceUID, String.class));
      sources.add(item);
    }
    RawImageIO rawIO = new RawImageIO(raw, null);
    rawIO.getFileCache().setOriginalTempFile(raw.path());
    rawIO.setBaseAttributes(attributes);
    DerivedStack.copyMandatoryTags(image, rawIO);
    rawIO.copyTags(
        TagD.getTagFromIDs(
            Tag.ImageOrientationPatient,
            Tag.ImagePositionPatient,
            Tag.PixelSpacing,
            Tag.ImagerPixelSpacing,
            Tag.PixelSpacingCalibrationDescription,
            Tag.PixelAspectRatio,
            Tag.SliceThickness,
            Tag.SpacingBetweenSlices,
            Tag.SliceLocation,
            Tag.Columns,
            Tag.Rows),
        image,
        false);
    rawIO.setTagNoNull(TagW.SlicePosition, image.getTagValue(TagW.SlicePosition));
    SeriesBuilder.writePixelDataAttributes(1, CvType.CV_32F, rawIO);
    rawIO.setTag(TagD.get(Tag.PhotometricInterpretation), "MONOCHROME2"); // NON-NLS
    rawIO.setTag(TagD.get(Tag.RescaleIntercept), 0.0);
    rawIO.setTag(TagD.get(Tag.RescaleSlope), 1.0);
    if (unit != null) {
      rawIO.setTag(TagD.get(Tag.RescaleType), unit);
    }
    rawIO.setTag(TagD.get(Tag.SeriesInstanceUID), seriesUid);
    rawIO.setTag(TagD.get(Tag.SeriesDescription), base.getString(Tag.SeriesDescription));
    rawIO.setTag(
        TagD.get(Tag.SOPInstanceUID),
        UIDUtils.createNameBasedUID(
            (key + "|" + TagD.getTagValue(image, Tag.SOPInstanceUID, String.class))
                .getBytes(StandardCharsets.UTF_8)));
    rawIO.setTag(TagD.get(Tag.InstanceNumber), slice + 1);
    return DerivedStack.buildDicomImageElement(rawIO);
  }
}
