/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.codec;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Sequence;
import org.dcm4che3.data.Tag;
import org.weasis.core.api.util.ResourceUtil.OtherIcon;
import org.weasis.core.api.util.ResourceUtil.ResourceIconPath;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.codec.vps.MprPresentationIO;

/**
 * A volumetric presentation state: a view of a volume, not the display of an image, so the 2D view
 * never meets it as a {@link PRSpecialElement}.
 */
public class VolumetricPrSpecialElement extends HiddenSpecialElement {

  public VolumetricPrSpecialElement(DicomMediaIO mediaIO) {
    super(mediaIO);
    // These objects have no content date: the lists sort and show the one of the presentation
    Attributes dicom = mediaIO.getDicomObject();
    if (dicom != null && !dicom.containsValue(Tag.ContentDate)) {
      setTagNoNull(
          TagD.get(Tag.ContentDate),
          TagD.getDicomDate(dicom.getString(Tag.PresentationCreationDate)));
      setTagNoNull(
          TagD.get(Tag.ContentTime),
          TagD.getDicomTime(dicom.getString(Tag.PresentationCreationTime)));
    }
  }

  public static boolean isVolumetric(DicomMediaIO mediaIO) {
    Attributes dicom = mediaIO.getDicomObject();
    return dicom != null && MprPresentationIO.isVolumetric(dicom.getString(Tag.SOPClassUID));
  }

  @Override
  protected void initLabel() {
    String name = getName();
    if (StringUtil.hasText(name)) {
      label = getLabelPrefix() + name;
    } else {
      super.initLabel();
    }
  }

  public Attributes getDicomObject() {
    return getMediaReader().getDicomObject();
  }

  /** The name given to the view, null for none. */
  public String getName() {
    return MprPresentationIO.nameOf(((DicomMediaIO) mediaIO).getDicomObject());
  }

  /** Whether the view is a plane, which the MPR viewer shows; the others are volume renderings. */
  public boolean isPlanarMpr() {
    return MprPresentationIO.isPlanarMpr(getDicomObject().getString(Tag.SOPClassUID));
  }

  public String getSopInstanceUID() {
    return getDicomObject().getString(Tag.SOPInstanceUID);
  }

  /** Shared by the views saved together, null for a view alone. */
  public String getCollectionUID() {
    return getDicomObject().getString(Tag.PresentationDisplayCollectionUID);
  }

  /** The instance UIDs of the images of its volumes. */
  public Set<String> getReferencedImages() {
    Set<String> uids = new HashSet<>();
    Sequence sets = getDicomObject().getSequence(Tag.VolumetricPresentationInputSetSequence);
    if (sets != null) {
      for (Attributes set : sets) {
        Sequence images = set.getSequence(Tag.ReferencedImageSequence);
        if (images != null) {
          images.forEach(image -> uids.add(image.getString(Tag.ReferencedSOPInstanceUID)));
        }
      }
    }
    return uids;
  }

  /** The views saved with this one, in the order they were saved, this one included. */
  public List<VolumetricPrSpecialElement> collection(List<VolumetricPrSpecialElement> candidates) {
    String uid = getCollectionUID();
    List<VolumetricPrSpecialElement> views = new ArrayList<>();
    if (StringUtil.hasText(uid)) {
      for (VolumetricPrSpecialElement candidate : candidates) {
        if (uid.equals(candidate.getCollectionUID())) {
          views.add(candidate);
        }
      }
    }
    if (!views.contains(this)) {
      views.add(this);
    }
    views.sort(Comparator.comparingInt(v -> v.getDicomObject().getInt(Tag.InstanceNumber, 0)));
    return views;
  }

  @Override
  public ResourceIconPath getIconPath() {
    return OtherIcon.PRESENTATION;
  }
}
