/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.viewer2d.subtraction;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import org.dcm4che3.data.Tag;
import org.joml.Vector3d;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.util.Bundles;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.geometry.GeometryOfSlice;
import org.weasis.dicom.codec.utils.DicomMediaUtils;
import org.weasis.dicom.viewer2d.Messages;
import org.weasis.dicom.viewer2d.subtraction.SubtractionSpec.Dsa;

/**
 * Decides whether a mask series can be subtracted from a series without resampling, and pairs their
 * slices. The direct path needs the same modality, the same study, one frame of reference, one
 * matrix, one pixel spacing, one orientation, and a mask slice at the position of every slice of
 * the series: the subtraction is then one difference per pixel. Anything else is refused with the
 * reason, so the reader learns why the pair does not qualify.
 */
public final class SubtractionCompatibility {

  /** Tolerance on direction cosines and pixel spacing, in their own units. */
  static final double TOLERANCE = 1e-3;

  /** The verdict: the slice pairs of the direct path, or why the pair is refused. */
  public sealed interface Result permits Pairing, Refusal {}

  /**
   * The slices of the series, each with the mask slice at its position.
   *
   * @param sameFrameOfReference false when both operands lack a Frame of Reference UID, which the
   *     direct path accepts with a warning
   */
  /**
   * The slices of the series with their mask slices. On the direct path the mask slice shares the
   * grid of its slice; on the resampled path the grids differ in one frame of reference, the mask
   * slice is the nearest one by position (a reference) and the mask values are resliced from the
   * volume of the mask series onto every slice.
   */
  public record Pairing(List<SlicePair> slices, boolean sameFrameOfReference, boolean resampled)
      implements Result {

    public Pairing(List<SlicePair> slices, boolean sameFrameOfReference) {
      this(slices, sameFrameOfReference, false);
    }
  }

  /** Why two operands cannot be subtracted: a key of the bundle and its arguments. */
  public record Refusal(String key, Object... args) // NOSONAR a carrier, never compared
      implements Result {

    /** The reason in English, for the commands and the log. */
    public String reason() {
      return Bundles.english(Messages.class, key, args);
    }

    /** The exception a caller throws: in English, with the translated text as its localized one. */
    public IllegalStateException toException() {
      String text = Messages.format("SubtractionRefusal.message", Messages.format(key, args));
      return new IllegalStateException(
          Bundles.english(Messages.class, "SubtractionRefusal.message", reason())) {
        @Override
        public String getLocalizedMessage() {
          return text;
        }
      };
    }
  }

  /**
   * A slice and its mask; the mask of a DSA frame may be several frames averaged, listed in {@code
   * masks}, with {@code mask} the first of them.
   */
  public record SlicePair(
      DicomImageElement image, DicomImageElement mask, List<DicomImageElement> masks) {

    public SlicePair {
      masks = masks == null || masks.isEmpty() ? List.of(mask) : List.copyOf(masks);
    }

    public SlicePair(DicomImageElement image, DicomImageElement mask) {
      this(image, mask, null);
    }
  }

  private SubtractionCompatibility() {}

  public static boolean isCompatible(
      MediaSeries<DicomImageElement> series, MediaSeries<DicomImageElement> mask) {
    return pair(series, mask) instanceof Pairing;
  }

  /** Pairs the slices of the series with those of the mask, or says why it cannot. */
  public static Result pair(
      MediaSeries<DicomImageElement> series, MediaSeries<DicomImageElement> mask) {
    if (series == null || mask == null) {
      return new Refusal("SubtractionRefusal.operands");
    }
    if (series == mask) {
      return new Refusal("SubtractionRefusal.same_series");
    }
    List<DicomImageElement> images = sortedSlices(series);
    List<DicomImageElement> masks = sortedSlices(mask);
    if (images.isEmpty() || masks.isEmpty()) {
      return new Refusal("SubtractionRefusal.no_image");
    }
    String modality = modality(series, images.getFirst());
    String maskModality = modality(mask, masks.getFirst());
    if (modality == null || !modality.equals(maskModality)) {
      return new Refusal("SubtractionRefusal.modalities", modality, maskModality);
    }
    String study = text(images.getFirst(), Tag.StudyInstanceUID);
    if (study == null || !study.equals(text(masks.getFirst(), Tag.StudyInstanceUID))) {
      // A dual-tracer pair of nuclear medicine is often two studies of the patient (sestamibi
      // and pertechnetate): the same patient is enough there, elsewhere the study rule holds
      String patient = text(images.getFirst(), Tag.PatientID);
      if (!isNuclear(modality)
          || patient == null
          || !patient.equals(text(masks.getFirst(), Tag.PatientID))) {
        return new Refusal("SubtractionRefusal.studies");
      }
    }
    String frame = frameOfReference(series, images.getFirst());
    String maskFrame = frameOfReference(mask, masks.getFirst());
    boolean sameFrame = frame != null && frame.equals(maskFrame);
    if (!sameFrame && frame != null && maskFrame != null) {
      return new Refusal("SubtractionRefusal.frames_of_reference");
    }
    GeometryOfSlice geometry = images.getFirst().getSliceGeometry();
    GeometryOfSlice maskGeometry = masks.getFirst().getSliceGeometry();
    if (geometry == null || maskGeometry == null) {
      if (!sameMatrix(images.getFirst(), masks.getFirst())) {
        return new Refusal("SubtractionRefusal.matrices");
      }
      return pairByIndex(images, masks, geometry == null && maskGeometry == null, sameFrame);
    }
    Refusal grid = null;
    if (!sameMatrix(images.getFirst(), masks.getFirst())) {
      grid = new Refusal("SubtractionRefusal.matrices");
    } else if (!within(geometry.getVoxelSpacing(), maskGeometry.getVoxelSpacing())) {
      grid = new Refusal("SubtractionRefusal.spacings");
    } else if (!within(geometry.getRow(), maskGeometry.getRow())
        || !within(geometry.getColumn(), maskGeometry.getColumn())) {
      grid = new Refusal("SubtractionRefusal.orientations");
    }
    Result direct = grid == null ? pairByPosition(images, masks, sameFrame) : grid;
    if (direct instanceof Pairing || !sameFrame) {
      // Grids that differ pair only through the geometry: one frame of reference is needed
      return direct;
    }
    return resampled(images, masks);
  }

  /**
   * The resampled path: every slice of the series takes the nearest mask slice as its reference,
   * the mask values coming from the volume of the mask series.
   */
  private static Result resampled(List<DicomImageElement> images, List<DicomImageElement> masks) {
    double[] maskPositions =
        masks.stream().mapToDouble(SubtractionCompatibility::position).toArray();
    List<SlicePair> pairs = new ArrayList<>(images.size());
    for (DicomImageElement image : images) {
      pairs.add(new SlicePair(image, masks.get(nearest(maskPositions, position(image)))));
    }
    return new Pairing(acquisitionOrder(pairs), true, true);
  }

  /**
   * Pairs the frames of a run with a mask taken from its own frames: every frame of the applicable
   * range with the averaged mask frames, or with the frame the TID offset points to; frames without
   * a mask are left out.
   */
  public static Result pairFrames(MediaSeries<DicomImageElement> series, Dsa dsa) {
    if (series == null || dsa == null) {
      return new Refusal("SubtractionRefusal.run_operands");
    }
    if (!DsaMask.isRun(series)) {
      return new Refusal("SubtractionRefusal.not_a_run");
    }
    List<DicomImageElement> frames = DsaMask.frames(series);
    List<DicomImageElement> maskFrames = new ArrayList<>();
    for (int number : dsa.maskFrames()) {
      if (number > frames.size()) {
        return new Refusal("SubtractionRefusal.no_frame", number);
      }
      maskFrames.add(frames.get(number - 1));
    }
    List<SlicePair> pairs = new ArrayList<>(frames.size());
    for (int i = 0; i < frames.size(); i++) {
      if (!dsa.applies(i + 1)) {
        continue;
      }
      DicomImageElement frame = frames.get(i);
      if (dsa.tidOffset() == null) {
        if (!sameMatrix(frame, maskFrames.getFirst())) {
          return new Refusal("SubtractionRefusal.run_matrices");
        }
        pairs.add(new SlicePair(frame, maskFrames.getFirst(), maskFrames));
      } else {
        int reference = i - dsa.tidOffset();
        if (reference >= 0 && reference < frames.size()) {
          pairs.add(new SlicePair(frame, frames.get(reference)));
        }
      }
    }
    if (pairs.isEmpty()) {
      return new Refusal("SubtractionRefusal.run_no_mask");
    }
    return new Pairing(pairs, true);
  }

  /** Two-dimensional images without geometry pair by order when the counts match. */
  private static Result pairByIndex(
      List<DicomImageElement> images,
      List<DicomImageElement> masks,
      boolean bothPlanar,
      boolean sameFrame) {
    if (!bothPlanar) {
      return new Refusal("SubtractionRefusal.one_geometry");
    }
    if (images.size() != masks.size()) {
      return new Refusal("SubtractionRefusal.image_count", images.size(), masks.size());
    }
    List<SlicePair> pairs = new ArrayList<>(images.size());
    for (int i = 0; i < images.size(); i++) {
      pairs.add(new SlicePair(images.get(i), masks.get(i)));
    }
    return new Pairing(acquisitionOrder(pairs), sameFrame);
  }

  /** Every slice of the series takes the mask slice within half a slice spacing of it. */
  private static Result pairByPosition(
      List<DicomImageElement> images, List<DicomImageElement> masks, boolean sameFrame) {
    double[] maskPositions =
        masks.stream().mapToDouble(SubtractionCompatibility::position).toArray();
    double tolerance = halfSpacing(images);
    List<SlicePair> pairs = new ArrayList<>(images.size());
    for (DicomImageElement image : images) {
      double position = position(image);
      int index = nearest(maskPositions, position);
      if (Math.abs(maskPositions[index] - position) > tolerance) {
        return new Refusal("SubtractionRefusal.no_mask_slice", tolerance, position);
      }
      pairs.add(new SlicePair(image, masks.get(index)));
    }
    return new Pairing(acquisitionOrder(pairs), sameFrame);
  }

  /**
   * The pairs in the order the series was acquired (its instance numbers), so the derived series
   * stacks and scrolls like its source; the position order stays when a number is missing.
   */
  private static List<SlicePair> acquisitionOrder(List<SlicePair> pairs) {
    if (pairs.stream()
        .anyMatch(p -> TagD.getTagValue(p.image(), Tag.InstanceNumber, Integer.class) == null)) {
      return pairs;
    }
    List<SlicePair> ordered = new ArrayList<>(pairs);
    ordered.sort(
        Comparator.comparingInt(
            p -> TagD.getTagValue(p.image(), Tag.InstanceNumber, Integer.class)));
    return ordered;
  }

  /** Half the smallest distance between two slices, or half the thickness of a single slice. */
  private static double halfSpacing(List<DicomImageElement> images) {
    double smallest = Double.MAX_VALUE;
    for (int i = 1; i < images.size(); i++) {
      double gap = Math.abs(position(images.get(i)) - position(images.get(i - 1)));
      if (gap > TOLERANCE) {
        smallest = Math.min(smallest, gap);
      }
    }
    if (smallest == Double.MAX_VALUE) {
      GeometryOfSlice geometry = images.getFirst().getSliceGeometry();
      double thickness = geometry == null ? 0 : geometry.getSliceThickness();
      smallest = thickness > 0 ? thickness : 1.0;
    }
    return smallest / 2;
  }

  private static int nearest(double[] sorted, double value) {
    int index = Arrays.binarySearch(sorted, value);
    if (index >= 0) {
      return index;
    }
    int insertion = -index - 1;
    if (insertion == 0) {
      return 0;
    }
    if (insertion >= sorted.length) {
      return sorted.length - 1;
    }
    return value - sorted[insertion - 1] <= sorted[insertion] - value ? insertion - 1 : insertion;
  }

  /** The images ordered along the slice normal, their position computed when it is not yet. */
  static List<DicomImageElement> sortedSlices(MediaSeries<DicomImageElement> series) {
    List<DicomImageElement> images = new ArrayList<>(series.copyOfMedias(null, null));
    images.forEach(DicomMediaUtils::computeSlicePosition);
    images.sort(Comparator.comparingDouble(SubtractionCompatibility::position));
    return images;
  }

  static double position(DicomImageElement image) {
    Double position = (Double) image.getTagValue(TagW.SlicePosition);
    return position == null ? 0.0 : position;
  }

  private static boolean sameMatrix(DicomImageElement image, DicomImageElement mask) {
    Integer rows = TagD.getTagValue(image, Tag.Rows, Integer.class);
    Integer columns = TagD.getTagValue(image, Tag.Columns, Integer.class);
    return rows != null
        && columns != null
        && rows.equals(TagD.getTagValue(mask, Tag.Rows, Integer.class))
        && columns.equals(TagD.getTagValue(mask, Tag.Columns, Integer.class));
  }

  private static boolean within(Vector3d a, Vector3d b) {
    return a != null
        && b != null
        && Math.abs(a.x - b.x) <= TOLERANCE
        && Math.abs(a.y - b.y) <= TOLERANCE
        && Math.abs(a.z - b.z) <= TOLERANCE;
  }

  /** The codec keeps the Frame of Reference UID on the series; a derived image may carry it. */
  private static String frameOfReference(
      MediaSeries<DicomImageElement> series, DicomImageElement first) {
    String frame = TagD.getTagValue(series, Tag.FrameOfReferenceUID, String.class);
    return frame != null ? frame : text(first, Tag.FrameOfReferenceUID);
  }

  /** Nuclear medicine, whose pairs may span two studies of the patient. */
  public static boolean isNuclear(String modality) {
    return "NM".equals(modality) || "PT".equals(modality); // NON-NLS
  }

  private static String modality(MediaSeries<DicomImageElement> series, DicomImageElement first) {
    String modality = TagD.getTagValue(series, Tag.Modality, String.class);
    return modality != null ? modality : text(first, Tag.Modality);
  }

  private static String text(DicomImageElement image, int tag) {
    return TagD.getTagValue(image, tag, String.class);
  }
}
