/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.codec.hp;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.weasis.core.api.media.data.MediaElement;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.TagW;
import org.weasis.dicom.codec.DcmMediaReader;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.DicomMediaIO;
import org.weasis.dicom.codec.DicomVideoElement;
import org.weasis.dicom.codec.SortSeriesStack;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.hp.WeasisExtensions.ViewerType;

/**
 * One series of the study the engine matches: the series, the id a plan refers to, its normalized
 * features and the dataset of its first image, on which the DICOM selectors and the protocol
 * definitions are evaluated.
 *
 * <p>A series holding several projection views (e.g. the four mammography views of some vendors in
 * one series) gives one entry per view, laterality and view code: each entry starts on the first
 * image of its view, which a cell then shows.
 *
 * <p>A series that holds no image (a waveform, a structured report, an audio object, a video, an
 * encapsulated document) gives one entry with the features its header carries: {@link #viewer()}
 * names the viewer that shows it, and only a display set of that viewer type takes it.
 *
 * @param series the series
 * @param uid the Series Instance UID, the id a {@link HangingPlan} stores
 * @param features the normalized features
 * @param dataset the dataset of the first image or object, empty when the series has none readable
 * @param image the image the entry starts on, from 1 in instance number order; 0 for the series
 * @param instance the SOP Instance UID of that image, null for the series
 */
public record StudySeries(
    MediaSeries<DicomImageElement> series,
    String uid,
    SeriesFeatures features,
    Attributes dataset,
    int image,
    String instance) {

  public StudySeries {
    Objects.requireNonNull(series, "series");
    uid = uid == null ? String.valueOf(series.getTagValue(series.getTagID())) : uid;
    dataset = dataset == null ? new Attributes() : dataset;
  }

  /** An entry for the whole series. */
  public StudySeries(
      MediaSeries<DicomImageElement> series,
      String uid,
      SeriesFeatures features,
      Attributes dataset) {
    this(series, uid, features, dataset, 0, null);
  }

  /** The series MIME types of the objects that are not images, with the viewer of each. */
  private static final Map<String, ViewerType> NON_IMAGE =
      Map.of(
          "wf/dicom", // NON-NLS
          ViewerType.WAVEFORM,
          "sr/dicom", // NON-NLS
          ViewerType.SR,
          "au/dicom", // NON-NLS
          ViewerType.AUDIO,
          DicomMediaIO.SERIES_VIDEO_MIMETYPE,
          ViewerType.VIDEO,
          DicomMediaIO.SERIES_ENCAP_DOC_MIMETYPE,
          ViewerType.DOCUMENT);

  /**
   * The viewer of a series that is not shown as images, by its MIME type; null for an image series
   * and for the objects no viewer shows on their own (presentation states, key objects,
   * segmentations).
   */
  public static ViewerType viewerOf(MediaSeries<?> series) {
    String mime = series == null ? null : series.getMimeType();
    return mime == null ? null : NON_IMAGE.get(mime);
  }

  /**
   * The first object of a series: its first image, else the first of the objects it keeps beside
   * the images (a waveform, a report and an audio object are kept there, the series itself is
   * empty); null when it holds nothing.
   */
  static Object firstOf(MediaSeries<?> series) {
    if (series.size(null) > 0) {
      return series.getMedia(0, null, null);
    }
    return series.getTagValue(TagW.DicomSpecialElementList) instanceof List<?> objects
            && !objects.isEmpty()
        ? objects.getFirst()
        : null;
  }

  /** The number of objects of a series: its images, else the objects kept beside them. */
  static int countOf(MediaSeries<?> series) {
    int size = series.size(null);
    return size == 0 && series.getTagValue(TagW.DicomSpecialElementList) instanceof List<?> objects
        ? objects.size()
        : size;
  }

  /**
   * The number of objects a series will hold once its transfer is over: while a download is
   * attached, the count its source announced (a query, a manifest) when it is larger than what is
   * here. A series known by one instance only is then matched as the series it is.
   */
  static int announcedCount(MediaSeries<?> series, int present) {
    if (series.getSeriesLoader() != null
        && TagD.getTagValue(series, Tag.NumberOfSeriesRelatedInstances) instanceof Integer n) {
      return Math.max(present, n);
    }
    return present;
  }

  /**
   * Describes the study series of a collection: the image series, and the series a viewer of its
   * own shows; the others are skipped.
   */
  public static List<StudySeries> of(
      Collection<? extends MediaSeries<DicomImageElement>> series,
      SeriesFeatureExtractor extractor) {
    List<StudySeries> result = new ArrayList<>();
    for (MediaSeries<DicomImageElement> s : series) {
      Object object = s == null ? null : firstOf(s);
      if (object == null) {
        continue;
      }
      Object uid = s.getTagValue(s.getTagID());
      String id = uid == null ? null : uid.toString();
      if (viewerOf(s) != null) {
        result.add(new StudySeries(s, id, extractor.of(s), dataset(object)));
        continue;
      }
      if (!(object instanceof DicomImageElement first)) {
        continue;
      }
      Attributes dataset = dataset(first);
      SeriesFeatures features = extractor.of(s);
      List<StudySeries> views = views(s, id, features);
      if (views.size() > 1) {
        result.addAll(views);
      } else {
        result.add(new StudySeries(s, id, features, dataset));
      }
    }
    return result;
  }

  /** One entry per laterality and view of a projection series; one or none otherwise. */
  private static List<StudySeries> views(
      MediaSeries<DicomImageElement> series, String uid, SeriesFeatures features) {
    if (series.size(null) < 2) {
      return List.of();
    }
    List<DicomImageElement> images = series.copyOfMedias(null, SortSeriesStack.instanceNumber);
    record View(String laterality, String view) {}
    Map<View, Integer> starts = new LinkedHashMap<>();
    Map<View, Integer> counts = new LinkedHashMap<>();
    for (int i = 0; i < images.size(); i++) {
      Attributes dcm = dataset(images.get(i));
      String view = SeriesFeatureExtractor.view(dcm);
      if (view == null) {
        return List.of(); // not a series of projection views
      }
      View key = new View(SeriesFeatureExtractor.laterality(series, dcm), view);
      starts.putIfAbsent(key, i);
      counts.merge(key, 1, Integer::sum);
    }
    if (starts.size() < 2) {
      return List.of();
    }
    List<StudySeries> result = new ArrayList<>();
    starts.forEach(
        (key, index) -> {
          DicomImageElement image = images.get(index);
          Attributes dcm = dataset(image);
          Object sop = image.getTagValue(TagD.get(Tag.SOPInstanceUID));
          String instance =
              sop != null ? sop.toString() : dcm == null ? null : dcm.getString(Tag.SOPInstanceUID);
          result.add(
              new StudySeries(
                  series,
                  uid,
                  features == null
                      ? null
                      : features.withView(key.laterality(), key.view(), counts.get(key)),
                  dcm,
                  index + 1,
                  instance));
        });
    return result;
  }

  static Attributes dataset(Object object) {
    return object instanceof MediaElement element
            && element.getMediaReader() instanceof DcmMediaReader reader
        ? reader.getDicomObject()
        : null;
  }

  /**
   * The viewer that shows the series when it holds no image, null for an image series: a display
   * set takes the entry only when its viewer type is this one.
   */
  public ViewerType viewer() {
    return viewerOf(series);
  }

  /**
   * Whether the entry is a video that an image view plays: a display set for images takes it as it
   * takes an image series, beside a display set of the video type.
   */
  public boolean playsInImageView() {
    return playsInImageView(series);
  }

  /** Whether the series is a video and a decoder of this computer plays it in an image view. */
  public static boolean playsInImageView(MediaSeries<?> series) {
    return viewerOf(series) == ViewerType.VIDEO && DicomVideoElement.hasFrameSource();
  }

  /** Whether the entry is one view of a multi-view series. */
  public boolean isView() {
    return instance != null;
  }

  /** The number of images, for the tie-breaks. */
  public int imageCount() {
    return features == null ? countOf(series) : features.imageCount();
  }

  /** A short description for the reasons: modality, description tokens and object count. */
  public String describe() {
    StringBuilder text = new StringBuilder();
    if (features != null && features.modality() != null) {
      text.append(features.modality()).append(' ');
    }
    if (features != null && features.descriptionTokens() != null) {
      text.append(String.join(" ", features.descriptionTokens())).append(' ');
    }
    return text.append('(')
        .append(imageCount())
        .append(viewer() == null ? " images)" : " objects)") // NON-NLS
        .toString();
  }
}
