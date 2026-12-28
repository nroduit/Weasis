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

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.img.data.PrDicomObject;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.util.ResourceUtil.OtherIcon;
import org.weasis.core.api.util.ResourceUtil.ResourceIconPath;

public class PRSpecialElement extends HiddenSpecialElement {

  public PRSpecialElement(DicomMediaIO mediaIO) {
    super(mediaIO);
  }

  @Override
  protected void initLabel() {

    Attributes dicom = ((DicomMediaIO) mediaIO).getDicomObject();
    /*
     * DICOM PS 3.3 - 2011 - CONTENT IDENTIFICATION MACRO. Used in Presentation State Identification C.11.10
     *
     * ContentLabel (mandatory): a label that is used to identify this SOP Instance.
     *
     * ContentDescription: a description of the content of the SOP Instance.
     */

    String clabel = dicom.getString(Tag.ContentLabel);
    String description = dicom.getString(Tag.ContentDescription);
    if (clabel == null || isLabelOf(clabel, description)) {
      // The label is the short form of a name given in the description: show the name
      clabel = description;
    }

    if (clabel == null) {
      super.initLabel();
    } else {
      label = getLabelPrefix() + clabel;
    }
  }

  public PrDicomObject getPrDicomObject() {
    return (PrDicomObject) getTagValue(TagW.PrDicomObject);
  }

  /** The label written when a state has no name. */
  public static final String DEFAULT_CONTENT_LABEL = "GSPS"; // NON-NLS

  private static final int CONTENT_LABEL_LENGTH = 16;
  private static final int CONTENT_DESCRIPTION_LENGTH = 64;

  /**
   * The Content Label of a name: a code string of 16 characters at most, of capital letters without
   * accent, digits, spaces and underscores. A name without any letter or digit of that set gives
   * {@link #DEFAULT_CONTENT_LABEL}.
   */
  public static String contentLabel(String name) {
    if (name == null || name.isBlank()) {
      return DEFAULT_CONTENT_LABEL;
    }
    String label =
        Normalizer.normalize(name.strip(), Normalizer.Form.NFD)
            .replaceAll("\\p{M}", "")
            .toUpperCase(Locale.ROOT)
            .replaceAll("[^A-Z0-9_ ]", "_");
    if (label.length() > CONTENT_LABEL_LENGTH) {
      label = label.substring(0, CONTENT_LABEL_LENGTH).strip();
    }
    return label.chars().anyMatch(Character::isLetterOrDigit) ? label : DEFAULT_CONTENT_LABEL;
  }

  /** The Content Description of a name: the name itself, cut at 64 characters. */
  public static String contentDescription(String name) {
    String text = name == null ? "" : name.strip().replaceAll("[\\p{Cntrl}\\\\]", " ");
    return text.length() > CONTENT_DESCRIPTION_LENGTH
        ? text.substring(0, CONTENT_DESCRIPTION_LENGTH).strip()
        : text;
  }

  /** Whether a Content Label is the one {@link #contentLabel} gives for a description. */
  static boolean isLabelOf(String label, String description) {
    return label != null
        && description != null
        && !description.isBlank()
        && !DEFAULT_CONTENT_LABEL.equals(label)
        && label.equals(contentLabel(description));
  }

  /** The name of the state as its menus show it, without the prefix of the kind of object. */
  public String getStateName() {
    Attributes dicom = ((DicomMediaIO) mediaIO).getDicomObject();
    String label = dicom.getString(Tag.ContentLabel);
    String description = dicom.getString(Tag.ContentDescription);
    return label == null || isLabelOf(label, description) ? description : label;
  }

  public static List<PRSpecialElement> getPRSpecialElements(
      Collection<PRSpecialElement> specialElements, DicomImageElement img) {

    if (specialElements == null) {
      return Collections.emptyList();
    }
    List<PRSpecialElement> prList = null;

    for (PRSpecialElement prElement : specialElements) {
      if (PresentationStateReader.isImageApplicable(prElement, img)) {
        if (prList == null) {
          prList = new ArrayList<>();
        }
        prList.add(prElement);
      }
    }
    if (prList != null) {
      prList.sort(ORDER_BY_DATE);
    }
    return prList == null ? Collections.emptyList() : prList;
  }

  /** The states that reference a series, the most recent first. */
  public static List<PRSpecialElement> getPRSpecialElements(
      Collection<PRSpecialElement> specialElements, String seriesInstanceUID) {
    if (specialElements == null || seriesInstanceUID == null) {
      return Collections.emptyList();
    }
    List<PRSpecialElement> prList = new ArrayList<>();
    for (PRSpecialElement prElement : specialElements) {
      PrDicomObject pr = prElement.getPrDicomObject();
      if (pr != null
          && pr.getReferencedSeriesSequence().stream()
              .anyMatch(item -> seriesInstanceUID.equals(item.getString(Tag.SeriesInstanceUID)))) {
        prList.add(prElement);
      }
    }
    prList.sort(ORDER_BY_DATE);
    return prList;
  }

  @Override
  public ResourceIconPath getIconPath() {
    return OtherIcon.PRESENTATION;
  }
}
