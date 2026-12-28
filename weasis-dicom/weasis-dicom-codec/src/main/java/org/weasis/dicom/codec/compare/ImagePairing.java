/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.codec.compare;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.dcm4che3.data.Attributes;
import org.joml.Vector3d;
import org.weasis.core.api.media.data.MediaElement;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.dicom.codec.DcmMediaReader;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.geometry.GeometryOfSlice;
import org.weasis.dicom.codec.hp.SeriesFeatureExtractor;

/**
 * The image of another series that faces an image: the one at the same position, else the same
 * view, else the same rank.
 *
 * @param index the rank of the facing image in its series, from 0
 * @param image the facing image
 * @param rule what makes them face each other
 */
public record ImagePairing(int index, MediaElement image, Rule rule) {

  /** What two facing images share, the strongest first. */
  public enum Rule {
    POSITION,
    VIEW,
    RANK
  }

  /** The cosine above which two planes are parallel, about one degree. */
  private static final double PARALLEL = 0.9998;

  /** Finds what faces an image, empty when the other series has nothing to face it. */
  public static Optional<ImagePairing> find(
      MediaElement shown, MediaSeries<?> series, MediaSeries<?> other) {
    List<MediaElement> candidates = SeriesProfiles.objectsOf(other);
    if (candidates.isEmpty()) {
      return Optional.empty();
    }
    return byPosition(shown, candidates)
        .or(() -> byView(shown, series, other, candidates))
        .or(() -> byRank(shown, series, candidates));
  }

  private static Optional<ImagePairing> byPosition(
      MediaElement shown, List<MediaElement> candidates) {
    if (!(shown instanceof DicomImageElement image) || image.getSliceGeometry() == null) {
      return Optional.empty();
    }
    GeometryOfSlice plane = image.getSliceGeometry();
    String frame = image.getFrameOfReferenceUID();
    if (frame == null) {
      return Optional.empty();
    }
    Vector3d normal = plane.getNormal();
    double origin = normal.dot(plane.getTLHC());
    double[] distances = new double[candidates.size()];
    Arrays.fill(distances, Double.NaN);
    int nearest = -1;
    double thickness = 0;
    for (int i = 0; i < distances.length; i++) {
      if (candidates.get(i) instanceof DicomImageElement candidate
          && frame.equals(candidate.getFrameOfReferenceUID())) {
        GeometryOfSlice geometry = candidate.getSliceGeometry();
        if (geometry != null && Math.abs(normal.dot(geometry.getNormal())) > PARALLEL) {
          distances[i] = normal.dot(geometry.getTLHC()) - origin;
          if (nearest < 0 || Math.abs(distances[i]) < Math.abs(distances[nearest])) {
            nearest = i;
            thickness = geometry.getSliceThickness();
          }
        }
      }
    }
    if (nearest < 0) {
      return Optional.empty();
    }
    double spacing = spacing(distances, thickness);
    return Math.abs(distances[nearest]) <= spacing / 2 + 1e-3
        ? Optional.of(new ImagePairing(nearest, candidates.get(nearest), Rule.POSITION))
        : Optional.empty();
  }

  /** The median distance between the slices; the thickness when there is only one. */
  private static double spacing(double[] positions, double thickness) {
    double[] sorted = Arrays.stream(positions).filter(d -> !Double.isNaN(d)).sorted().toArray();
    double[] gaps = new double[sorted.length];
    int count = 0;
    for (int i = 1; i < sorted.length; i++) {
      double gap = sorted[i] - sorted[i - 1];
      if (gap > 1e-3) { // the phases of a dynamic series share their positions
        gaps[count++] = gap;
      }
    }
    Arrays.sort(gaps, 0, count);
    return count == 0 ? thickness : gaps[count / 2];
  }

  private static Optional<ImagePairing> byView(
      MediaElement shown,
      MediaSeries<?> series,
      MediaSeries<?> other,
      List<MediaElement> candidates) {
    String view = viewOf(shown, series);
    if (view == null) {
      return Optional.empty();
    }
    for (int i = 0; i < candidates.size(); i++) {
      if (view.equals(viewOf(candidates.get(i), other))) {
        return Optional.of(new ImagePairing(i, candidates.get(i), Rule.VIEW));
      }
    }
    return Optional.empty();
  }

  /** The view and the side of a projection image, null for any other image. */
  @SuppressWarnings("unchecked")
  private static String viewOf(MediaElement media, MediaSeries<?> series) {
    if (media instanceof DicomImageElement image
        && image.getSliceGeometry() == null
        && image.getMediaReader() instanceof DcmMediaReader reader) {
      Attributes dataset = reader.getDicomObject();
      String view = SeriesFeatureExtractor.view(dataset);
      if (view != null) {
        String side =
            SeriesFeatureExtractor.laterality((MediaSeries<DicomImageElement>) series, dataset);
        return Objects.toString(side, "") + ' ' + view;
      }
    }
    return null;
  }

  private static Optional<ImagePairing> byRank(
      MediaElement shown, MediaSeries<?> series, List<MediaElement> candidates) {
    int rank = SeriesProfiles.objectsOf(series).indexOf(shown);
    return rank >= 0 && rank < candidates.size()
        ? Optional.of(new ImagePairing(rank, candidates.get(rank), Rule.RANK))
        : Optional.empty();
  }
}
