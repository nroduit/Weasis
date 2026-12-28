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

import java.util.Objects;
import java.util.Optional;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.img.DicomMetaData;
import org.weasis.core.api.media.data.MediaElement;
import org.weasis.dicom.codec.DcmMediaReader;
import org.weasis.dicom.codec.DicomMediaIO;

/**
 * The header of an object, seen from one of its frames.
 *
 * @param meta the file meta information (group 0002), null when unknown
 * @param dataset the attributes of the object
 * @param frame the frame, from 0, whose functional groups are read in a multi-frame object
 */
public record ObjectHeader(Attributes meta, Attributes dataset, int frame) {

  public ObjectHeader {
    Objects.requireNonNull(dataset);
  }

  public ObjectHeader(Attributes dataset) {
    this(null, dataset, 0);
  }

  /** The header of an image or of another object, read from its file when it is not in memory. */
  public static Optional<ObjectHeader> of(MediaElement media) {
    if (media == null) {
      return Optional.empty();
    }
    int frame = frameOf(media);
    if (media.getMediaReader() instanceof DicomMediaIO reader) {
      DicomMetaData metaData = reader.getDicomMetaData();
      return metaData == null ? Optional.empty() : of(metaData, frame);
    }
    if (media.getMediaReader() instanceof DcmMediaReader reader) {
      return Optional.ofNullable(reader.getDicomObject())
          .map(dataset -> new ObjectHeader(null, dataset, frame));
    }
    return Optional.empty();
  }

  static Optional<ObjectHeader> of(DicomMetaData metaData, int frame) {
    return Optional.ofNullable(metaData.getDicomObject())
        .map(dataset -> new ObjectHeader(metaData.getFileMetaInformation(), dataset, frame));
  }

  static int frameOf(MediaElement media) {
    return media.getKey() instanceof Integer frame ? Math.max(0, frame) : 0;
  }

  /** Whether both objects name the same study. */
  public boolean isSameStudy(ObjectHeader other) {
    String uid = dataset.getString(Tag.StudyInstanceUID);
    return uid != null && uid.equals(other.dataset.getString(Tag.StudyInstanceUID));
  }
}
