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

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.function.Predicate;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.img.data.PrDicomObject;
import org.dcm4che3.img.util.DicomObjectUtil;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.media.data.Taggable;
import org.weasis.core.ui.editor.image.Calibration;
import org.weasis.dicom.codec.utils.DicomMediaUtils;

public class PresentationStateReader implements Taggable {

  public static final int PRIVATE_CREATOR_TAG = 0x71070070;
  public static final int PR_MODEL_PRIVATE_TAG = 0x71077001;
  public static final String PR_MODEL_ID = "weasis/model/xml/2.5"; // NON-NLS

  /**
   * Private creator of a presentation state written for several images: the same element holds one
   * model for each image or frame. A version that does not know this id reads the standard
   * sequences, where each annotation names its image.
   */
  public static final String PR_GROUP_MODEL_ID = "weasis/model/group/1.0"; // NON-NLS

  public static final String TAG_PR_ROTATION = "pr.rotation";
  public static final String TAG_PR_FLIP = "pr.flip";

  /** Calibration description of an image whose pixel spacing comes from a presentation state. */
  public static final String CALIBRATION_FROM_STATE = Calibration.FROM_STATE;

  /**
   * Parameter of a view: only the graphics, the shutter and the spatial transformation of the state
   * are applied, the gray levels stay the ones of the view.
   */
  public static final String TAG_PR_GRAPHICS_ONLY = "pr.graphics.only";

  private final PRSpecialElement prSpecialElement;
  private final Attributes dicomObject;
  private final HashMap<TagW, Object> tags = new HashMap<>();
  private final PrDicomObject prDicomObject;

  public PresentationStateReader(PRSpecialElement dicom) {
    Objects.requireNonNull(dicom, "Dicom parameter cannot be null");
    this.prSpecialElement = dicom;
    this.prDicomObject =
        Objects.requireNonNull(dicom.getPrDicomObject(), "PR DICOM object cannot be null");
    this.dicomObject = prDicomObject.getDicomObject();
  }

  public PRSpecialElement getPrSpecialElement() {
    return prSpecialElement;
  }

  @Override
  public String toString() {
    return prSpecialElement.toString();
  }

  public Attributes getDicomObject() {
    return dicomObject;
  }

  /**
   * Tells whether a presentation state says how the gray levels of an image are shown: a Softcopy
   * VOI LUT item that applies to the image, a Presentation LUT or an inverse shape, a Modality LUT,
   * a palette or a blending. A state without any of them, as the ones written for graphics only,
   * leaves the window, the level and the presets of the image as they are.
   */
  public static boolean definesWindowLevel(PrDicomObject pr, DicomImageElement img) {
    if (pr == null || img == null) {
      return false;
    }
    String sopInstanceUID = TagD.getTagValue(img, Tag.SOPInstanceUID, String.class);
    int frame = img.getKey() instanceof Integer index ? index + 1 : 1;
    return definesWindowLevel(pr, sopInstanceUID, frame);
  }

  /** Tells whether the parameters of a view ask for the graphics of a state only. */
  public static boolean isGraphicsOnly(Map<String, Object> params) {
    return params != null && Boolean.TRUE.equals(params.get(TAG_PR_GRAPHICS_ONLY));
  }

  static boolean definesWindowLevel(PrDicomObject pr, String sopInstanceUID, int frame) {
    Attributes dcm = pr.getDicomObject();
    return pr.getVoiLUT(sopInstanceUID, frame).isPresent()
        || pr.getPrLut().isPresent()
        || pr.getPrLutShapeMode().filter("INVERSE"::equalsIgnoreCase).isPresent() // NON-NLS
        || pr.getPaletteColorLut().isPresent()
        || !pr.getBlendingLayers().isEmpty()
        || dcm.contains(Tag.ModalityLUTSequence)
        || dcm.contains(Tag.RescaleSlope);
  }

  public PrDicomObject getPrDicomObject() {
    return prDicomObject;
  }

  @Override
  public Object getTagValue(TagW tag) {
    return tag == null ? null : tags.get(tag);
  }

  @Override
  public void setTag(TagW tag, Object value) {
    DicomMediaUtils.setTag(tags, tag, value);
  }

  @Override
  public void setTagNoNull(TagW tag, Object value) {
    if (value != null) {
      setTag(tag, value);
    }
  }

  @Override
  public boolean containTagKey(TagW tag) {
    return tags.containsKey(tag);
  }

  @Override
  public Iterator<Entry<TagW, Object>> getTagEntrySetIterator() {
    return tags.entrySet().iterator();
  }

  private static Predicate<Attributes> isSequenceApplicable(DicomImageElement img) {
    return attributes -> isModuleApplicable(attributes, img, false);
  }

  public static boolean isImageApplicable(
      PRSpecialElement prSpecialElement, DicomImageElement img) {
    if (prSpecialElement != null && img != null) {
      PrDicomObject prDcm = prSpecialElement.getPrDicomObject();
      if (prDcm != null) {
        String seriesUID = TagD.getTagValue(img, Tag.SeriesInstanceUID, String.class);
        String imgSop = TagD.getTagValue(img, Tag.SOPInstanceUID, String.class);
        int dicomFrame = 1;
        if (img.getKey() instanceof Integer intVal) {
          dicomFrame = intVal + 1;
        }
        return prDcm.isImageFrameApplicable(seriesUID, imgSop, dicomFrame);
      }
    }
    return false;
  }

  public static boolean isModuleApplicable(
      Attributes refImgSeqParent, DicomImageElement img, boolean sequenceRequired) {
    Objects.requireNonNull(refImgSeqParent);
    Objects.requireNonNull(img);

    String imgSop = TagD.getTagValue(img, Tag.SOPInstanceUID, String.class);
    int dicomFrame = 1;
    if (img.getKey() instanceof Integer intVal) {
      dicomFrame = intVal + 1;
    }
    return DicomObjectUtil.isImageFrameApplicableToReferencedImageSequence(
        DicomObjectUtil.getSequence(refImgSeqParent, Tag.ReferencedImageSequence),
        Tag.ReferencedFrameNumber,
        imgSop,
        dicomFrame,
        sequenceRequired);
  }

  public static boolean getBooleanValue(Attributes attributes, int tag) {
    return "Y".equalsIgnoreCase(attributes.getString(tag)); // NON-NLS
  }

  public void applySpatialTransformationModule(Map<String, Object> actionsInView) {
    if (dicomObject != null) {
      // Rotation and then Flip
      actionsInView.put(TAG_PR_ROTATION, dicomObject.getInt(Tag.ImageRotation, 0));
      actionsInView.put(TAG_PR_FLIP, getBooleanValue(dicomObject, Tag.ImageHorizontalFlip));
    }
  }

  public void readDisplayArea(DicomImageElement img) {
    if (dicomObject != null) {
      TagW[] tagList =
          TagD.getTagFromIDs(
              Tag.PresentationPixelSpacing,
              Tag.PresentationPixelAspectRatio,
              Tag.PixelOriginInterpretation,
              Tag.PresentationSizeMode,
              Tag.DisplayedAreaTopLeftHandCorner,
              Tag.DisplayedAreaBottomRightHandCorner,
              Tag.PresentationPixelMagnificationRatio);
      TagSeq.MacroSeqData data =
          new TagSeq.MacroSeqData(dicomObject, tagList, isSequenceApplicable(img));
      TagD.get(Tag.DisplayedAreaSelectionSequence).readValue(data, this);
    }
  }
}
