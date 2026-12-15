/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.codec.utils;

import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.TemporalAccessor;
import java.util.Arrays;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.ElementDictionary;
import org.dcm4che3.data.Sequence;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;
import org.dcm4che3.data.VR;
import org.dcm4che3.img.DicomMetaData;
import org.dcm4che3.img.lut.ModalityLutModule;
import org.dcm4che3.img.lut.VoiLutModule;
import org.dcm4che3.img.stream.ImageDescriptor;
import org.dcm4che3.img.util.DateTimeUtils;
import org.dcm4che3.img.util.DicomObjectUtil;
import org.dcm4che3.img.util.DicomUtils;
import org.dcm4che3.util.ByteUtils;
import org.dcm4che3.util.TagUtils;
import org.dcm4che3.util.UIDUtils;
import org.joml.Vector3d;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.media.data.ImageElement;
import org.weasis.core.api.media.data.MaskingModel;
import org.weasis.core.api.media.data.MaskingModel.TagRule;
import org.weasis.core.api.media.data.MaskingModelRegistry;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.TagCategory;
import org.weasis.core.api.media.data.TagReadable;
import org.weasis.core.api.media.data.TagUtil;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.media.data.TagW.TagType;
import org.weasis.core.api.media.data.Taggable;
import org.weasis.core.util.MathUtil;
import org.weasis.core.util.StreamUtil;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.codec.DicomMediaIO;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.TagD.Level;
import org.weasis.dicom.codec.TagSeq;
import org.weasis.dicom.codec.geometry.ImageOrientation;
import org.weasis.dicom.codec.geometry.PatientOrientation;
import org.weasis.dicom.codec.geometry.VectorUtils;

/**
 * @author Nicolas Roduit
 * @author Benoit Jacquemoud
 */
public class DicomMediaUtils {

  private DicomMediaUtils() {}

  private static final Logger LOGGER = LoggerFactory.getLogger(DicomMediaUtils.class);

  private static final int[] modalityLutAttributes =
      new int[] {Tag.RescaleIntercept, Tag.RescaleSlope};
  private static final int[] VOILUTWindowLevelAttributes =
      new int[] {Tag.WindowCenter, Tag.WindowWidth};
  private static final int[] LUTAttributes = new int[] {Tag.LUTDescriptor, Tag.LUTData};

  /** Default classification of the DICOM tags, contributed to {@link MaskingModelRegistry}. */
  private static final String MASKING_RESOURCE = "/identityMasking-dicom.json"; // NON-NLS

  /** Private or unregistered tags named by a masking configuration, by normalized key. */
  private static final Map<String, TagW> MASKING_ONLY_TAGS = new ConcurrentHashMap<>();

  private static final Set<TagW> CLASSIFIED_TAGS = new HashSet<>();
  private static MaskingModelRegistry classificationSource;

  /**
   * Contributes the DICOM classification to the masking model once, then classifies the tags and
   * keeps them in sync with every reload of the model (site or user configuration).
   */
  public static synchronized void classifyTags() {
    MaskingModelRegistry registry = MaskingModelRegistry.getInstance();
    if (classificationSource != registry) {
      classificationSource = registry;
      registry.addListener(() -> applyClassification(registry.tags().entries()));
      registry.contribute(loadMaskingModel());
    }
    applyClassification(registry.tags().entries());
  }

  private static MaskingModel loadMaskingModel() {
    try (InputStream in = DicomMediaUtils.class.getResourceAsStream(MASKING_RESOURCE)) {
      return in == null ? MaskingModel.EMPTY : MaskingModel.read(in);
    } catch (IOException | RuntimeException e) {
      LOGGER.error("Cannot read the DICOM masking classification", e);
      return MaskingModel.EMPTY;
    }
  }

  /**
   * Sets the category of every DICOM tag named by {@code rules} and resets the tags classified
   * before but no longer named. Internal {@code weasis:} rules are left to the registry.
   */
  public static synchronized void applyClassification(Collection<TagRule> rules) {
    Set<TagW> applied = new HashSet<>();
    for (TagRule rule : rules) {
      if (rule.isInternal()) {
        continue;
      }
      TagW tag = resolveMaskingTag(rule);
      if (tag == null) {
        LOGGER.warn("Unknown DICOM tag in masking configuration: {}", rule.key());
        continue;
      }
      tag.setCategory(rule.category());
      applied.add(tag);
    }
    CLASSIFIED_TAGS.stream()
        .filter(t -> !applied.contains(t))
        .forEach(t -> t.setCategory(TagCategory.OTHER));
    CLASSIFIED_TAGS.clear();
    CLASSIFIED_TAGS.addAll(applied);
  }

  private static TagW resolveMaskingTag(TagRule rule) {
    OptionalInt id = rule.tagId();
    if (id.isEmpty()) {
      return TagD.get(rule.keyword());
    }
    String creator = rule.privateCreator();
    TagW tag = TagD.getNullable(id.getAsInt(), creator);
    if (tag != null) {
      return tag;
    }
    // Private tags are absent from the TagD registry: keep one instance to carry the category
    return MASKING_ONLY_TAGS.computeIfAbsent(rule.key(), _ -> new TagD(id.getAsInt(), creator));
  }

  /**
   * The tag to mask a raw attribute with, including private tags that only a masking configuration
   * names.
   *
   * @return the tag, or null when the attribute is unknown to both
   */
  public static TagW maskingTag(int tagId, String privateCreator) {
    TagW tag = TagD.getNullable(tagId, privateCreator);
    if (tag != null) {
      return tag;
    }
    String hex = "%08X".formatted(tagId); // NON-NLS
    return MASKING_ONLY_TAGS.get(privateCreator == null ? hex : hex + "@" + privateCreator);
  }

  /**
   * @return false if either an argument is null or if at least one tag value is empty in the given
   *     dicomObject
   */
  public static boolean containsRequiredAttributes(Attributes dcmItems, int... requiredTags) {
    if (dcmItems == null || requiredTags == null || requiredTags.length == 0) {
      return false;
    }

    int countValues = 0;
    for (int tag : requiredTags) {
      if (dcmItems.containsValue(tag)) {
        countValues++;
      }
    }
    return countValues == requiredTags.length;
  }

  /**
   * Either a Modality LUT Sequence containing a single Item or Rescale Slope and Intercept values
   * shall be present but not both.<br>
   * This requirement for only a single transformation makes it possible to unambiguously define the
   * input of succeeding stages of the grayscale pipeline such as the VOI LUT
   *
   * @return True if the specified object contains some type of Modality LUT attributes at the
   *     current level. <br>
   * @see - Dicom Standard 2011 - PS 3.3 § C.11.1 Modality LUT Module
   */
  public static boolean containsRequiredModalityLUTAttributes(Attributes dcmItems) {
    return containsRequiredAttributes(dcmItems, modalityLutAttributes);
  }

  public static boolean containsRequiredModalityLUTDataAttributes(Attributes dcmItems) {
    return containsRequiredAttributes(dcmItems, Tag.ModalityLUTType)
        && containsLUTAttributes(dcmItems);
  }

  /**
   * If any VOI LUT Table is included by an Image, a Window Width and Window Center or the VOI LUT
   * Table, but not both, may be applied to the Image for display. Inclusion of both indicates that
   * multiple alternative views may be presented. <br>
   * If multiple items are present in VOI LUT Sequence, only one may be applied to the Image for
   * display. Multiple items indicate that multiple alternative views may be presented.
   *
   * @return True if the specified object contains some type of VOI LUT attributes at the current
   *     level (ie:Window Level or VOI LUT Sequence).
   * @see - Dicom Standard 2011 - PS 3.3 § C.11.2 VOI LUT Module
   */
  public static boolean containsRequiredVOILUTWindowLevelAttributes(Attributes dcmItems) {
    return containsRequiredAttributes(dcmItems, VOILUTWindowLevelAttributes);
  }

  public static boolean containsLUTAttributes(Attributes dcmItems) {
    return containsRequiredAttributes(dcmItems, LUTAttributes);
  }

  public static boolean hasOverlay(Attributes attrs) {
    if (attrs != null) {
      for (int i = 0; i < 16; i++) {
        int gg0000 = i << 17;
        if ((0xffff & (1 << i)) != 0 && attrs.containsValue(Tag.OverlayRows | gg0000)) {
          return true;
        }
      }
    }
    return false;
  }

  public static Integer getIntPixelValue(Attributes ds, int tag, boolean signed, int stored) {
    VR vr = ds.getVR(tag);
    if (vr == null) {
      return null;
    }
    int result = 0;
    // Bug fix: http://www.dcm4che.org/jira/browse/DCM-460
    if (vr == VR.OB || vr == VR.OW) {
      try {
        result = ByteUtils.bytesToUShortLE(ds.getBytes(tag), 0);
      } catch (IOException e) {
        LOGGER.error("Cannot read {} ", TagUtils.toString(tag), e);
      }
      if (signed && (result & (1 << (stored - 1))) != 0) {
        int andmask = (1 << stored) - 1;
        int ormask = ~andmask;
        result |= ormask;
      }
    } else if ((!signed && vr != VR.US) || (signed && vr != VR.SS)) {
      vr = signed ? VR.SS : VR.US;
      result = ds.getInt(null, tag, vr, 0);
    } else {
      result = ds.getInt(tag, 0);
    }
    // Unsigned Short (0 to 65535) and Signed Short (-32768 to +32767)
    int minInValue = signed ? -(1 << (stored - 1)) : 0;
    int maxInValue = signed ? (1 << (stored - 1)) - 1 : (1 << stored) - 1;
    return result < minInValue ? minInValue : Math.min(result, maxInValue);
  }

  public static void setTag(Map<TagW, Object> tags, TagW tag, Object value) {
    if (tag != null) {
      if (value instanceof Sequence seq) {
        Attributes[] list = new Attributes[seq.size()];
        for (int i = 0; i < list.length; i++) {
          Attributes attributes = seq.get(i);
          list[i] = attributes.getParent() == null ? attributes : new Attributes(attributes);
        }
        tags.put(tag, list);
      } else {
        tags.put(tag, value);
      }
    }
  }

  public static void setTagNoNull(Map<TagW, Object> tags, TagW tag, Object value) {
    if (value != null) {
      setTag(tags, tag, value);
    }
  }

  public static void writeMetaData(MediaSeriesGroup group, Attributes header) {
    if (group == null || header == null) {
      return;
    }
    // Patient Group
    if (TagD.getUID(Level.PATIENT).equals(group.getTagID())) {
      Object pid = group.getTagValue(TagW.PatientPseudoUID);
      if (pid != null) {
        String pid2 = new PatientComparator(header).buildPatientPseudoUID();
        if (!Objects.equals(pid, pid2)) {
          LOGGER.warn(
              "Inconsistent Patient ID + Issuer of Patient ID between DICOM objets: {} and {}",
              pid,
              pid2);
        }
      }
      DicomMediaIO.tagManager.readTags(Level.PATIENT, header, group);
    }
    // Study Group
    else if (TagD.getUID(Level.STUDY).equals(group.getTagID())) {
      TagW tagID = TagD.getUID(Level.STUDY);
      Object studyUID = group.getTagValue(tagID);
      if (studyUID != null && !Objects.equals(studyUID, header.getString(tagID.getId()))) {
        LOGGER.warn(
            "Inconsistent Study Instance UID between DICOM objets: {} and {}",
            group.getTagValue(TagD.getUID(Level.STUDY)),
            header.getString(Tag.StudyInstanceUID));
      }
      DicomMediaIO.tagManager.readTags(Level.STUDY, header, group);
    }
    // Series Group
    else if (TagD.getUID(Level.SERIES).equals(group.getTagID())) {
      TagW tagID = TagD.get(Tag.SeriesInstanceUID); // cannot compare sub-series, only in group
      Object seriesUID = group.getTagValue(tagID);
      if (seriesUID != null && !Objects.equals(seriesUID, header.getString(tagID.getId()))) {
        LOGGER.warn(
            "Inconsistent Series Instance UID between DICOM objets: {} and {}",
            seriesUID,
            header.getString(tagID.getId()));
      }
      DicomMediaIO.tagManager.readTags(Level.SERIES, header, group);
      // Build patient age if not present
      group.setTagNoNull(
          TagD.get(Tag.PatientAge), DicomUtils.getPatientAgeInPeriod(header, Tag.PatientAge, true));
    }
  }

  /**
   * Computes the sign-normalized unit normal of the image plane described by the
   * ImageOrientationPatient tags in {@code taggable}. The dominant axis of the cross product (row ×
   * column) is forced to be positive (LPS+) so the result is directly comparable across images and
   * segmentations regardless of the cross-product sign convention.
   *
   * @param taggable source with ImageOrientationPatient tags
   * @return sign-normalized unit normal, or {@code null} when IOP is absent
   */
  public static Vector3d computeImageNormal(TagReadable taggable) {
    Vector3d vr = ImageOrientation.getRowImagePosition(taggable);
    Vector3d vc = ImageOrientation.getColumnImagePosition(taggable);
    if (vr == null || vc == null) {
      return null;
    }
    Vector3d normal = VectorUtils.computeNormalOfSurface(vr, vc);
    // Ensure the normal points in the positive direction of its dominant axis to sort
    // slices in the anatomical direction. The cross product (row × column) can point in
    // either direction for the same anatomical plane (e.g., +X or -X for sagittal), which
    // would reverse the sort order. This normalization must match the DICOM LPS+ coordinate
    // system (Left +X, Posterior +Y, Superior +Z) because the Slice Location tag is not
    // always correct.
    return VectorUtils.orientNormalToDominantPositiveAxis(normal);
  }

  /**
   * Computes the signed scalar slice position, caches it as {@link TagW#SlicePosition}, and returns
   * it.
   *
   * <p>The value equals {@code dot(normal, IPP)} and is used for sorting slices, finding the
   * nearest image, and synchronizing scroll positions as Slice Location is not always available and
   * sometimes not reliable.
   *
   * @return the signed scalar distance along the normal, or {@code null} if IPP/IOP are missing
   */
  public static Double computeSlicePosition(Taggable taggable) {
    if (taggable != null) {
      Vector3d pPos = PatientOrientation.getPatientPosition(taggable);
      if (pPos != null) {
        Vector3d normal = computeImageNormal(taggable);
        if (normal != null) {
          double dot = normal.dot(pPos);
          taggable.setTag(TagW.SlicePosition, dot);
          return dot;
        }
      }
      // Fallback to SliceLocation when ImageOrientationPatient is absent (e.g., NM images).
      // SliceLocation (0020,1041) provides a scalar position that is sufficient for
      // matching segmentation frames to source images when IOP is unavailable.
      Double sliceLoc = TagD.getTagValue(taggable, Tag.SliceLocation, Double.class);
      if (sliceLoc != null) {
        taggable.setTag(TagW.SlicePosition, sliceLoc);
        return sliceLoc;
      }
    }
    return null;
  }

  /**
   * Returns the signed scalar slice position cached by {@link #computeSlicePosition}, or {@code 0}
   * if not available.
   *
   * @param taggable source with a {@link TagW#SlicePosition} tag
   * @return the signed scalar distance along the normal, or 0 if the tag is missing
   */
  public static double getSlicePositionValue(TagReadable taggable) {
    if (taggable == null) {
      return 0;
    }
    Double loc = (Double) taggable.getTagValue(TagW.SlicePosition);
    return loc == null ? 0 : loc;
  }

  /**
   * Build the shape from DICOM Shutter
   *
   * @see <a
   *     href="http://dicom.nema.org/MEDICAL/DICOM/current/output/chtml/part03/sect_C.7.6.11.html">C.7.6.11
   *     Display Shutter Module</a>
   * @see <a
   *     href="http://dicom.nema.org/MEDICAL/DICOM/current/output/chtml/part03/sect_C.7.6.15.html">C.7.6.15
   *     Bitmap Display Shutter Module</a>
   */
  public static void setShutter(Taggable taggable, Attributes dcmObject) {
    taggable.setTagNoNull(TagW.ShutterFinalShape, DicomObjectUtil.getShutterShape(dcmObject));

    // Set color also for BITMAP shape (bitmap is extracted in overlay class)
    taggable.setTagNoNull(TagW.ShutterRGBColor, DicomObjectUtil.getShutterColor(dcmObject));
  }

  public static void writeFunctionalGroupsSequence(
      Taggable taggable, DicomMetaData md, Attributes dcm, int frameIndex) {
    if (dcm != null && taggable != null) {
      // C.7.6.16.2.1 Pixel Measures Macro:
      // https://dicom.nema.org/medical/dicom/2020b/output/chtml/part03/sect_C.7.6.16.2.html#table_C.7.6.16-2
      TagSeq.MacroSeqData data =
          new TagSeq.MacroSeqData(dcm, TagD.getTagFromIDs(Tag.PixelSpacing, Tag.SliceThickness));
      TagD.get(Tag.PixelMeasuresSequence).readValue(data, taggable);

      // C.7.6.16.2.2 Frame Content Macro:
      // https://dicom.nema.org/medical/dicom/2020b/output/chtml/part03/sect_C.7.6.16.2.html#table_C.7.6.16-3
      data =
          new TagSeq.MacroSeqData(
              dcm,
              TagD.getTagFromIDs(
                  Tag.FrameAcquisitionNumber,
                  Tag.StackID,
                  Tag.InStackPositionNumber,
                  Tag.TemporalPositionIndex));
      TagD.get(Tag.FrameContentSequence).readValue(data, taggable);
      // If not null override instance number for a better image sorting.
      Integer stackPosNb = (Integer) taggable.getTagValue(TagD.get(Tag.InStackPositionNumber));
      if (stackPosNb != null) {
        Integer offset =
            (Integer) taggable.getTagValue(TagD.get(Tag.ConcatenationFrameOffsetNumber));
        int nb = offset == null ? stackPosNb : offset + stackPosNb;
        taggable.setTag(TagD.get(Tag.InstanceNumber), nb);
      }

      // C.7.6.16.2.3 Plane Position (Patient) Macro:
      // https://dicom.nema.org/medical/dicom/current/output/chtml/part03/sect_C.7.6.16.2.html#table_C.7.6.16-4
      data = new TagSeq.MacroSeqData(dcm, TagD.getTagFromIDs(Tag.ImagePositionPatient));
      TagD.get(Tag.PlanePositionSequence).readValue(data, taggable);

      // C.7.6.16.2.4 Plane Orientation (Patient) Macro:
      // https://dicom.nema.org/medical/dicom/current/output/chtml/part03/sect_C.7.6.16.2.html#table_C.7.6.16-5
      data = new TagSeq.MacroSeqData(dcm, TagD.getTagFromIDs(Tag.ImageOrientationPatient));
      TagD.get(Tag.PlaneOrientationSequence).readValue(data, taggable);
      // If not null add ImageOrientationPlane for getting a orientation label.
      taggable.setTagNoNull(TagW.ImageOrientationPlane, ImageOrientation.getPlan(taggable));

      // C.7.6.16.2.8 Frame Anatomy Macro:
      // https://dicom.nema.org/medical/dicom/current/output/chtml/part03/sect_C.7.6.16.2.html#table_C.7.6.16-9
      data = new TagSeq.MacroSeqData(dcm, TagD.getTagFromIDs(Tag.FrameLaterality));
      TagD.get(Tag.FrameAnatomySequence).readValue(data, taggable);

      // C.7.6.16.2.9 Pixel Value Transformation Macro:
      // https://dicom.nema.org/medical/dicom/current/output/chtml/part03/sect_C.7.6.16.2.html#table_C.7.6.16-10
      // A negative frame index means the Shared Functional Groups, which apply to every frame. The
      // Per-frame Functional Groups are written afterwards and override the shared values.
      ImageDescriptor desc = md.getImageDescriptor();
      int firstFrame = Math.max(frameIndex, 0);
      int lastFrame = frameIndex < 0 ? desc.getFrames() - 1 : frameIndex;
      Attributes mLutItems = dcm.getNestedDataset(Tag.PixelValueTransformationSequence);
      if (mLutItems != null) {
        ModalityLutModule mlut = new ModalityLutModule(mLutItems);
        for (int i = firstFrame; i <= lastFrame; i++) {
          desc.setModalityLutForFrame(i, mlut);
        }
      }

      // C.7.6.16.2.10 Frame VOI LUT Macro:
      // https://dicom.nema.org/medical/dicom/current/output/chtml/part03/sect_C.7.6.16.2.html#table_C.7.6.16-11
      Attributes vLutItems = dcm.getNestedDataset(Tag.FrameVOILUTSequence);
      if (vLutItems != null) {
        VoiLutModule vlut = new VoiLutModule(vLutItems);
        for (int i = firstFrame; i <= lastFrame; i++) {
          desc.setVoiLutForFrame(i, vlut);
        }
      }

      // C.7.6.16.2.15 Patient Orientation in Frame Macro:
      // https://dicom.nema.org/medical/dicom/current/output/chtml/part03/sect_C.7.6.16.2.html#table_C.7.6.16-16
      data = new TagSeq.MacroSeqData(dcm, TagD.getTagFromIDs(Tag.PatientOrientation));
      TagD.get(Tag.PatientOrientationInFrameSequence).readValue(data, taggable);

      // C.7.6.16.2.16 Frame Display Shutter:
      // https://dicom.nema.org/medical/dicom/current/output/chtml/part03/sect_C.7.6.16.2.html#table_C.7.6.16-17
      Attributes macroFrameDisplayShutter = dcm.getNestedDataset(Tag.FrameDisplayShutterSequence);
      if (macroFrameDisplayShutter != null) {
        setShutter(taggable, macroFrameDisplayShutter);
      }

      // C.8.16.1 Image Type and Frame Type:
      // https://dicom.nema.org/medical/dicom/current/output/chtml/part03/sect_C.8.16.html#sect_C.8.16.1
      data = new TagSeq.MacroSeqData(dcm, TagD.getTagFromIDs(Tag.FrameType));
      TagD.get(Tag.MRImageFrameTypeSequence).readValue(data, taggable);
      TagD.get(Tag.CTImageFrameTypeSequence).readValue(data, taggable);
      TagD.get(Tag.MRSpectroscopyFrameTypeSequence).readValue(data, taggable);
      TagD.get(Tag.PETFrameTypeSequence).readValue(data, taggable);
      TagD.get(Tag.XRay3DFrameTypeSequence).readValue(data, taggable);
      TagD.get(Tag.IntravascularOCTFrameTypeSequence).readValue(data, taggable);
    }
  }

  /**
   * Writes per-frame geometry from the Per-frame Functional Groups Sequence, falling back to NM
   * tomographic detector geometry when the former is absent.
   *
   * @param index zero-based frame index
   * @return {@code true} when frame geometry was written
   */
  public static boolean writeFrameGeometry(Taggable taggable, DicomMetaData md, int index) {
    return writePerFrameFunctionalGroupsSequence(taggable, md, index)
        || writeNmTomoGeometry(taggable, md, index)
        || writeRtDoseGeometry(taggable, md, index);
  }

  /**
   * Derives the per-frame Image Position (Patient) of an RT Dose grid from the Grid Frame Offset
   * Vector (3004,000C): offsets along the plane normal when relative (first value 0), else absolute
   * positions along the patient's z axis.
   *
   * @param frameIndex zero-based frame index
   * @return {@code true} when dose grid geometry was found and written
   */
  public static boolean writeRtDoseGeometry(Taggable taggable, DicomMetaData md, int frameIndex) {
    Attributes header = md == null ? null : md.getDicomObject();
    if (header == null || taggable == null || !"RTDOSE".equals(header.getString(Tag.Modality))) {
      return false;
    }
    double[] iop = header.getDoubles(Tag.ImageOrientationPatient);
    double[] ipp = header.getDoubles(Tag.ImagePositionPatient);
    double[] offsets = header.getDoubles(Tag.GridFrameOffsetVector);
    if (iop == null
        || iop.length != 6
        || ipp == null
        || ipp.length != 3
        || offsets == null
        || frameIndex < 0
        || frameIndex >= offsets.length) {
      return false;
    }
    double[] framePos;
    if (offsets[0] == 0.0) {
      Vector3d normal = new Vector3d();
      new Vector3d(iop[0], iop[1], iop[2]).cross(new Vector3d(iop[3], iop[4], iop[5]), normal);
      if (normal.lengthSquared() == 0.0) {
        return false;
      }
      normal.normalize();
      double step = offsets[frameIndex];
      framePos =
          new double[] {
            ipp[0] + normal.x * step, ipp[1] + normal.y * step, ipp[2] + normal.z * step
          };
    } else {
      framePos = new double[] {ipp[0], ipp[1], offsets[frameIndex]};
    }
    taggable.setTag(TagD.get(Tag.ImageOrientationPatient), iop);
    taggable.setTag(TagD.get(Tag.ImagePositionPatient), framePos);
    return true;
  }

  public static boolean writePerFrameFunctionalGroupsSequence(
      Taggable taggable, DicomMetaData md, int index) {
    Attributes header = md.getDicomObject();
    if (header != null && taggable != null) {
      /*
       * C.7.6.16 The number of Items shall be the same as the number of frames in the Multi-frame image.
       */
      Attributes a = header.getNestedDataset(Tag.PerFrameFunctionalGroupsSequence, index);
      if (a != null) {
        DicomMediaUtils.writeFunctionalGroupsSequence(taggable, md, a, index);
        return true;
      }
    }
    return false;
  }

  /**
   * Derives the per-frame Image Position/Orientation (Patient) of an NM tomographic (SPECT)
   * multi-frame image. NM stores plane geometry in the Detector Information Sequence (0054,0022).
   *
   * @param frameIndex zero-based frame index
   * @return {@code true} when NM tomographic geometry was found and written
   */
  public static boolean writeNmTomoGeometry(Taggable taggable, DicomMetaData md, int frameIndex) {
    Attributes header = md == null ? null : md.getDicomObject();
    if (header == null || taggable == null || !"NM".equals(header.getString(Tag.Modality))) {
      return false;
    }
    Attributes detector = header.getNestedDataset(Tag.DetectorInformationSequence);
    if (detector == null) {
      return false;
    }
    double[] iop = detector.getDoubles(Tag.ImageOrientationPatient);
    double[] ipp = detector.getDoubles(Tag.ImagePositionPatient);
    double spacing = header.getDouble(Tag.SpacingBetweenSlices, 0.0);
    if (iop == null || iop.length != 6 || ipp == null || ipp.length != 3 || spacing == 0.0) {
      return false;
    }

    Vector3d normal = new Vector3d();
    new Vector3d(iop[0], iop[1], iop[2]).cross(new Vector3d(iop[3], iop[4], iop[5]), normal);
    if (normal.lengthSquared() == 0.0) {
      return false;
    }
    normal.normalize();

    int sliceOffset = frameIndex;
    int[] sliceVector = header.getInts(Tag.SliceVector);
    if (sliceVector != null && frameIndex >= 0 && frameIndex < sliceVector.length) {
      sliceOffset = sliceVector[frameIndex] - 1;
    }
    double step = spacing * sliceOffset;
    double[] framePos = {
      ipp[0] + normal.x * step, ipp[1] + normal.y * step, ipp[2] + normal.z * step
    };

    taggable.setTag(TagD.get(Tag.ImageOrientationPatient), iop);
    taggable.setTag(TagD.get(Tag.ImagePositionPatient), framePos);
    return true;
  }

  /**
   * Sets {@link TagW#SuvFactor} on a PET image when its values can be converted to SUVbw. Otherwise
   * the attribute that prevents it is logged, so a series displayed in raw units can be traced back
   * to the missing element instead of looking like a viewer limitation.
   */
  public static void computeSUVFactor(Attributes dicomObject, Taggable taggable, int index) {
    // From vendor neutral code at
    // http://qibawiki.rsna.org/index.php?title=Standardized_Uptake_Value_%28SUV%29
    String modality = TagD.getTagValue(taggable, Tag.Modality, String.class);
    if (!"PT".equals(modality)) {
      return;
    }
    double suvFactor = suvFactor(dicomObject, index);
    if (MathUtil.isDifferentFromZero(suvFactor)) {
      taggable.setTag(TagW.SuvFactor, suvFactor);
    }
  }

  /**
   * Logs the attribute that makes the SUVbw conversion impossible and returns no factor. Debug
   * level: it is one line per image, and a PET without SUV is a data property, not an error.
   */
  private static double noSuvFactor(int tag) {
    LOGGER.debug(
        "No SUV factor: {} is missing or not supported", ElementDictionary.keywordOf(tag, null));
    return 0.0;
  }

  private static double suvFactor(Attributes dicomObject, int index) {
    String correctedImage = DicomUtils.getStringFromDicomElement(dicomObject, Tag.CorrectedImage);
    if (correctedImage == null
        || !correctedImage.contains("ATTN")
        || !correctedImage.contains("DECY")) { // NON-NLS
      return noSuvFactor(Tag.CorrectedImage);
    }
    // DICOM $C.8.9.1.1.3 Units
    // The units of the pixel values obtained after conversion from the stored pixel values (SV)
    // (Pixel Data (7FE0,0010)) to pixel value units (U), as defined by Rescale Intercept
    // (0028,1052) and Rescale Slope (0028,1053). Defined Terms:
    // CNTS = counts
    // NONE = unitless
    // CM2 = centimeter**2
    // PCNT = percent
    // CPS = counts/second
    // BQML = Becquerels/milliliter
    // MGMINML = milligram/minute/milliliter
    // UMOLMINML = micromole/minute/milliliter
    // MLMING = milliliter/minute/gram
    // MLG = milliliter/gram
    // 1CM = 1/centimeter
    // UMOLML = micromole/milliliter
    // PROPCNTS = proportional to counts
    // PROPCPS = proportional to counts/sec
    // MLMINML = milliliter/minute/milliliter
    // MLML = milliliter/milliliter
    // GML = grams/milliliter
    // STDDEV = standard deviations
    String units = dicomObject.getString(Tag.Units);
    return switch (units == null ? StringUtil.EMPTY_STRING : units) {
      case "BQML" -> bqmlSuvFactor(dicomObject, index);
      case "CNTS" -> philipsSuvFactor(dicomObject);
      // Already grams/milliliter, which is SUVbw.
      case "GML" -> 1.0;
      default -> noSuvFactor(Tag.Units);
    };
  }

  /** SUVbw factor from the injected dose decayed to the series time. */
  private static double bqmlSuvFactor(Attributes dicomObject, int index) {
    Float weight =
        DicomUtils.getFloatFromDicomElement(dicomObject, Tag.PatientWeight, 0.0f); // in Kg
    if (!MathUtil.isDifferentFromZero(weight)) {
      return noSuvFactor(Tag.PatientWeight);
    }
    Attributes dcm =
        dicomObject.getNestedDataset(Tag.RadiopharmaceuticalInformationSequence, index);
    if (dcm == null) {
      return noSuvFactor(Tag.RadiopharmaceuticalInformationSequence);
    }
    Float totalDose = DicomUtils.getFloatFromDicomElement(dcm, Tag.RadionuclideTotalDose, null);
    if (totalDose == null) {
      return noSuvFactor(Tag.RadionuclideTotalDose);
    }
    Float halfLife = DicomUtils.getFloatFromDicomElement(dcm, Tag.RadionuclideHalfLife, null);
    if (halfLife == null || halfLife <= 0.0f) {
      return noSuvFactor(Tag.RadionuclideHalfLife);
    }
    if (!"START".equals(dicomObject.getString(Tag.DecayCorrection))) {
      return noSuvFactor(Tag.DecayCorrection);
    }
    double time = uptakeTime(dicomObject, dcm);
    if (time <= 0.0) {
      return noSuvFactor(Tag.RadiopharmaceuticalStartDateTime);
    }
    double correctedDose = totalDose * Math.pow(2, -time / (1000.0 * halfLife));
    if (correctedDose <= 0.0) {
      return noSuvFactor(Tag.RadionuclideTotalDose);
    }
    // Weight converts in kg to g
    return weight * 1000.0 / correctedDose;
  }

  /** Philips writes the factor directly when the values are counts. */
  private static double philipsSuvFactor(Attributes dicomObject) {
    String privateTagCreator = dicomObject.getString(0x70530010);
    double privateSUVFactor = dicomObject.getDouble(0x70531000, 0.0);
    if ("Philips PET Private Group".equals(privateTagCreator) // NON-NLS
        && MathUtil.isDifferentFromZero(privateSUVFactor)) {
      return privateSUVFactor; // units => "g/ml"
    }
    return noSuvFactor(Tag.Units);
  }

  /**
   * Milliseconds elapsed between the injection and the series time, {@code 0} when the two cannot
   * be related: times missing, or an injection recorded after the scan (case over midnight).
   */
  private static double uptakeTime(Attributes dicomObject, Attributes radiopharmaceutical) {
    Date acquisitionDateTime = dicomObject.getDate(Tag.AcquisitionDateAndTime);
    Date scanDate = dicomObject.getDate(Tag.SeriesDateAndTime);
    if (acquisitionDateTime == null || scanDate == null) {
      return 0.0;
    }
    long scanDateTime = scanDate.getTime();
    Date injectDateTime =
        DicomUtils.getDateFromDicomElement(
            radiopharmaceutical, Tag.RadiopharmaceuticalStartDateTime, null);
    if (injectDateTime == null) {
      Date injectTime =
          DicomUtils.getDateFromDicomElement(
              radiopharmaceutical, Tag.RadiopharmaceuticalStartTime, null);
      if (injectTime == null) {
        return 0.0;
      }
      if (scanDateTime > acquisitionDateTime.getTime()) {
        // per GE docs, may have been updated during post-processing into new series
        String privateCreator = dicomObject.getString(0x00090010);
        Date privateScanDateTime =
            DicomUtils.getDateFromDicomElement(radiopharmaceutical, 0x0009100d, null);
        if (!"GEMS_PETD_01".equals(privateCreator) || privateScanDateTime == null) { // NON-NLS
          return 0.0;
        }
        scanDate = privateScanDateTime;
      }
      // The injection time carries no date: it is dated with the (corrected) scan day, while the
      // uptake stays measured from the original series time.
      injectDateTime =
          DateTimeUtils.dateTime(dicomObject.getTimeZone(), scanDate, injectTime, false);
    }
    return (double) scanDateTime - injectDateTime.getTime();
  }

  public static double[] getFrameTime(Attributes attributes) {
    double[] frameTimes = null;
    String frameIncrementPointer = attributes.getString(Tag.FrameIncrementPointer, null);
    if (StringUtil.hasText(frameIncrementPointer)) {
      frameTimes =
          DicomUtils.getDoubleArrayFromDicomElement(
              attributes, TagUtils.intFromHexString(frameIncrementPointer), null);
    }

    if (frameTimes == null) {
      Integer frameRate =
          DicomUtils.getIntegerFromDicomElement(attributes, Tag.RecommendedDisplayFrameRate, null);
      if (frameRate != null) {
        frameTimes = new double[] {1000f / frameRate};
      }
    } else {
      frameTimes = validateFrameTime(frameTimes);
    }
    return frameTimes;
  }

  private static double[] validateFrameTime(double[] frameTimes) {
    if (frameTimes != null && frameTimes.length > 1) {
      boolean same = true;
      double first = frameTimes[0];
      for (int i = 1; i < frameTimes.length; i++) {
        if (Math.abs(first - frameTimes[i]) > MathUtil.DOUBLE_EPSILON
            && MathUtil.isDifferentFromZero(frameTimes[i])) {
          same = false;
          break;
        }
      }
      if (same) {
        return new double[] {first};
      }
    }
    return frameTimes;
  }

  // ///////////////////////////////////////////////////////////////////////////////////////////////////////////////////////

  /**
   * Creates a dicomKeyObjectSelection Attributes from another SOP Instance keeping its patient and
   * study information. For instance, it can be can an IMAGE or a previous build dicomKOS Document.
   *
   * @param dicomSourceAttribute : Must be valid
   * @param keyObjectDescription : Optional, can be null
   * @param seriesInstanceUID is supposed to be valid and won't be verified, it's the user
   *     responsibility to manage this value. If null a randomly new one will be generated instead
   * @return new dicomKeyObjectSelection Document Attributes
   */
  public static Attributes createDicomKeyObject(
      Attributes dicomSourceAttribute, String keyObjectDescription, String seriesInstanceUID) {
    return createDicomKeyObject(
        dicomSourceAttribute,
        keyObjectDescription,
        seriesInstanceUID,
        "113000",
        "Of Interest",
        null,
        null);
  }

  /**
   * Creates a dicomKeyObjectSelection Attributes from another SOP Instance keeping its patient and
   * study information, under the given CID 7010 title and optional Document Title Modifier. The
   * title and modifier policy lives with the caller: this method trusts the arguments and writes
   * them as given.
   *
   * @param dicomSourceAttribute : Must be valid
   * @param keyObjectDescription : Optional, can be null
   * @param seriesInstanceUID is supposed to be valid and won't be verified, it's the user
   *     responsibility to manage this value. If null a randomly new one will be generated instead
   * @param titleCodeValue the CID 7010 title code value, e.g. {@code 113004} (For Teaching)
   * @param titleCodeMeaning the Code Meaning of the title
   * @param modifierCodeValue the Document Title Modifier code value, or {@code null}
   * @param modifierCodeMeaning the Code Meaning of the modifier, or {@code null}
   * @return new dicomKeyObjectSelection Document Attributes
   */
  public static Attributes createDicomKeyObject(
      Attributes dicomSourceAttribute,
      String keyObjectDescription,
      String seriesInstanceUID,
      String titleCodeValue,
      String titleCodeMeaning,
      String modifierCodeValue,
      String modifierCodeMeaning) {

    /**
     * @see DICOM standard PS 3.3 - § C.17.6.1 Key Object Document Series Module
     * @note Series of Key Object Selection Documents are separate from Series of Images or other
     *     Composite SOP Instances. Key Object Documents do not reside in a Series of Images or
     *     other Composite SOP Instances.
     */

    /**
     * @note Loads properties that reference all "Key Object Codes" defined in the following
     *     resource : KeyObjectSelectionCodes.xml
     * @see These Codes are up-to-date regarding Dicom Conformance : <br>
     *     PS 3.16 - § Context ID 7010 Key Object Selection Document Title <br>
     *     PS 3.16 - § Context ID 7011 Rejected for Quality Reasons - <br>
     *     PS 3.16 - § Context ID 7012 Best In Set<br>
     *     Correction Proposal - § CP 1152 Parts 16 (Additional document titles for Key Object
     *     Selection Document)
     */
    Map<String, KeyObjectSelectionCode> codeByValue = getKeyObjectSelectionMappingResources();
    Map<String, Set<KeyObjectSelectionCode>> resourcesByContextID = new HashMap<>();

    for (KeyObjectSelectionCode code : codeByValue.values()) {
      Set<KeyObjectSelectionCode> resourceSet =
          resourcesByContextID.computeIfAbsent(code.contextGroupID, k -> new TreeSet<>());
      resourceSet.add(code);
    }

    // The title is the Concept Name of the root content item (PS3.3 C.17.3); the caller already
    // resolved the CID 7010 code and its meaning, so the document writes them as given.
    final Attributes documentTitle = codeItem(titleCodeValue, titleCodeMeaning);

    final String seriesNumber = "999"; // A number that identifies the Series. (default: 999)
    final String instanceNumber = "1"; // A number that identifies the Document. (default: 1)

    // TODO - add ability to override default instanceNumber and seriesNumber from given parameters
    // in case many
    // KEY OBJECT DOCUMENT SERIES and KEY OBJECT DOCUMENT are build for the same Study in the same
    // context

    final int[] patientStudyAttributes = {
      Tag.SpecificCharacterSet,
      Tag.StudyDate,
      Tag.StudyTime,
      Tag.AccessionNumber,
      Tag.IssuerOfAccessionNumberSequence,
      Tag.ReferringPhysicianName,
      Tag.PatientName,
      Tag.PatientID,
      Tag.IssuerOfPatientID,
      Tag.PatientBirthDate,
      Tag.PatientSex,
      Tag.StudyInstanceUID,
      Tag.StudyID
    };
    Arrays.sort(patientStudyAttributes);

    /**
     * @note Add selected attributes from another Attributes object to this. The specified array of
     *     tag values must be sorted (as by the {@link java.util.Arrays#sort(int[])} method) prior
     *     to making this call.
     */
    Attributes dKOS = new Attributes(dicomSourceAttribute, patientStudyAttributes);

    // The General Equipment module (PS3.3 C.7.5.1) makes Manufacturer Type 2, and the Patient
    // (PS3.3 C.7.1.1) and General Study (PS3.3 C.7.2.1) modules mark the Type 2 attributes below:
    // fill each gap the source left with an empty value so a strict receiver never rejects the
    // document for a missing Type 2 attribute.
    dKOS.setString(Tag.Manufacturer, VR.LO, "Weasis");
    ensureType2(dKOS, Tag.StudyDate, VR.DA);
    ensureType2(dKOS, Tag.StudyTime, VR.TM);
    ensureType2(dKOS, Tag.AccessionNumber, VR.SH);
    ensureType2(dKOS, Tag.ReferringPhysicianName, VR.PN);
    ensureType2(dKOS, Tag.PatientID, VR.LO);
    ensureType2(dKOS, Tag.PatientBirthDate, VR.DA);
    ensureType2(dKOS, Tag.PatientSex, VR.CS);
    ensureType2(dKOS, Tag.StudyID, VR.SH);

    dKOS.setString(Tag.SOPClassUID, VR.UI, UID.KeyObjectSelectionDocumentStorage);
    dKOS.setString(Tag.SOPInstanceUID, VR.UI, UIDUtils.createUID());
    dKOS.setDate(Tag.ContentDateAndTime, new Date());
    dKOS.setString(Tag.Modality, VR.CS, "KO");
    dKOS.setNull(Tag.ReferencedPerformedProcedureStepSequence, VR.SQ);
    dKOS.setString(
        Tag.SeriesInstanceUID,
        VR.UI,
        StringUtil.hasText(seriesInstanceUID) ? seriesInstanceUID : UIDUtils.createUID());
    dKOS.setString(Tag.SeriesNumber, VR.IS, seriesNumber);
    dKOS.setString(Tag.InstanceNumber, VR.IS, instanceNumber);
    dKOS.setString(Tag.ValueType, VR.CS, "CONTAINER");
    dKOS.setString(Tag.ContinuityOfContent, VR.CS, "SEPARATE");
    dKOS.newSequence(Tag.ConceptNameCodeSequence, 1).add(documentTitle);
    dKOS.newSequence(Tag.CurrentRequestedProcedureEvidenceSequence, 1);

    Attributes templateIdentifier = new Attributes(2);
    templateIdentifier.setString(Tag.MappingResource, VR.CS, "DCMR");
    templateIdentifier.setString(Tag.TemplateIdentifier, VR.CS, "2010");
    dKOS.newSequence(Tag.ContentTemplateSequence, 1).add(templateIdentifier);

    Sequence contentSeq = dKOS.newSequence(Tag.ContentSequence, 1);

    // TID 2010 (PS3.16): a title with a Document Title Modifier makes the root CONTAINER carry a
    // HAS CONCEPT MOD CODE child whose Concept Name is (113011, DCM, "Document Title Modifier")
    // and whose Concept Code is the caller's modifier (a CID 7012 scope or a CID 7011 reason). It
    // precedes the Key Object Description and the IMAGE items.
    if (modifierCodeValue != null) {
      Attributes modifier = new Attributes(4);
      modifier.setString(Tag.RelationshipType, VR.CS, "HAS CONCEPT MOD");
      modifier.setString(Tag.ValueType, VR.CS, "CODE");
      modifier
          .newSequence(Tag.ConceptNameCodeSequence, 1)
          .add(codeItem("113011", "Document Title Modifier"));
      modifier
          .newSequence(Tag.ConceptCodeSequence, 1)
          .add(codeItem(modifierCodeValue, modifierCodeMeaning));
      contentSeq.add(modifier);
    }

    if (StringUtil.hasText(keyObjectDescription)) {

      Attributes keyObjectDescriptionSequence = new Attributes(4);
      keyObjectDescriptionSequence.setString(Tag.RelationshipType, VR.CS, "CONTAINS");
      keyObjectDescriptionSequence.setString(Tag.ValueType, VR.CS, "TEXT");
      keyObjectDescriptionSequence
          .newSequence(Tag.ConceptNameCodeSequence, 1)
          .add(codeByValue.get("113012").toCodeItem());
      keyObjectDescriptionSequence.setString(Tag.TextValue, VR.UT, keyObjectDescription);

      contentSeq.add(keyObjectDescriptionSequence);
      dKOS.setString(Tag.SeriesDescription, VR.LO, keyObjectDescription);
    }

    // TODO - Handle Identical Documents Sequence (see below)
    /**
     * @see DICOM standard PS 3.3 - § C.17.6 Key Object Selection Modules && § C.17.6.2.1 Identical
     *     Documents
     * @note The Unique identifier for the Study (studyInstanceUID) is supposed to be the same as to
     *     one of the referenced image, but it's not necessary. Standard says that if the Current
     *     Requested Procedure Evidence Sequence (0040,A375) references SOP Instances both in the
     *     current study and in one or more other studies, this document shall be duplicated into
     *     each of those other studies, and the duplicates shall be referenced in the Identical
     *     Documents Sequence (0040,A525).
     */
    return dKOS;
  }

  /**
   * Writes an empty value for a Type 2 attribute only when the copied source left it absent (PS3.3
   * C.7.1.1, C.7.2.1); a value carried by the source is kept unchanged.
   */
  private static void ensureType2(Attributes ko, int tag, VR vr) {
    if (ko.getString(tag) == null) {
      ko.setString(tag, vr, "");
    }
  }

  /**
   * A DICOM code item for the Code Sequence and Concept Name Code Sequence macros (PS3.3 8.8): the
   * DCM coding scheme designator with the given code value and meaning.
   */
  private static Attributes codeItem(String codeValue, String codeMeaning) {
    Attributes item = new Attributes(3);
    item.setString(Tag.CodeValue, VR.SH, codeValue);
    item.setString(Tag.CodingSchemeDesignator, VR.SH, "DCM");
    item.setString(Tag.CodeMeaning, VR.LO, codeMeaning);
    return item;
  }

  static Map<String, KeyObjectSelectionCode> getKeyObjectSelectionMappingResources() {

    Map<String, KeyObjectSelectionCode> codeByValue = new HashMap<>();

    XMLStreamReader xmler = null;
    InputStream stream = null;
    try {
      XMLInputFactory factory = XMLInputFactory.newInstance();
      // disable external entities for security
      factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, Boolean.FALSE);
      factory.setProperty(XMLInputFactory.SUPPORT_DTD, Boolean.FALSE);
      stream =
          DicomMediaUtils.class.getResourceAsStream(
              "/config/KeyObjectSelectionCodes.xml"); // NON-NLS
      xmler = factory.createXMLStreamReader(stream);

      while (xmler.hasNext()) {
        if (xmler.next() == XMLStreamConstants.START_ELEMENT) {
          String key = xmler.getName().getLocalPart();
          if ("resources".equals(key)) { // NON-NLS
            while (xmler.hasNext()) {
              if (xmler.next() == XMLStreamConstants.START_ELEMENT) {
                readCodeResource(xmler, codeByValue);
              }
            }
          }
        }
      }
    } catch (XMLStreamException e) {
      LOGGER.error("Reading KO Codes", e);
      codeByValue = null;
    } finally {
      StreamUtil.safeClose(xmler);
      StreamUtil.safeClose(stream);
    }
    return codeByValue;
  }

  private static void readCodeResource(
      XMLStreamReader xmler, Map<String, KeyObjectSelectionCode> codeByValue)
      throws XMLStreamException {
    String key = xmler.getName().getLocalPart();
    if ("resource".equals(key)) { // NON-NLS
      String resourceName = xmler.getAttributeValue(null, "name"); // NON-NLS
      String contextGroupID = xmler.getAttributeValue(null, "contextId");

      while (xmler.hasNext()) {
        int eventType = xmler.next();
        if (eventType == XMLStreamConstants.START_ELEMENT) {
          key = xmler.getName().getLocalPart();
          if ("code".equals(key)) { // NON-NLS

            String codingSchemeDesignator = xmler.getAttributeValue(null, "scheme"); // NON-NLS
            String codeValue = xmler.getAttributeValue(null, "value"); // NON-NLS
            String codeMeaning = xmler.getAttributeValue(null, "meaning"); // NON-NLS

            String conceptNameCodeModifier = xmler.getAttributeValue(null, "conceptMod");
            String contextGroupIdModifier = xmler.getAttributeValue(null, "contexId");

            codeByValue.put(
                codeValue,
                new KeyObjectSelectionCode(
                    resourceName,
                    contextGroupID,
                    codingSchemeDesignator,
                    codeValue,
                    codeMeaning,
                    conceptNameCodeModifier,
                    contextGroupIdModifier));
          }
        }
      }
    }
  }

  public static class KeyObjectSelectionCode implements Comparable<KeyObjectSelectionCode> {

    final String resourceName;
    final String contextGroupID;

    final String codingSchemeDesignator;
    final String codeValue;
    final String codeMeaning;

    final String conceptNameCodeModifier;
    final String contextGroupIdModifier;

    public KeyObjectSelectionCode(
        String resourceName,
        String contextGroupID,
        String codingSchemeDesignator,
        String codeValue,
        String codeMeaning,
        String conceptNameCodeModifier,
        String contextGroupIdModifier) {

      this.resourceName = resourceName;
      this.contextGroupID = contextGroupID;

      this.codingSchemeDesignator = codingSchemeDesignator;
      this.codeValue = codeValue;
      this.codeMeaning = codeMeaning;

      this.conceptNameCodeModifier = conceptNameCodeModifier;
      this.contextGroupIdModifier = contextGroupIdModifier;
    }

    final Boolean hasConceptModifier() {
      return conceptNameCodeModifier != null;
    }

    @Override
    public int compareTo(KeyObjectSelectionCode o) {
      return this.codeValue.compareToIgnoreCase(o.codeValue);
    }

    public Attributes toCodeItem() {
      Attributes attrs = new Attributes(3);
      attrs.setString(Tag.CodeValue, VR.SH, codeValue);
      attrs.setString(Tag.CodingSchemeDesignator, VR.SH, codingSchemeDesignator);
      attrs.setString(Tag.CodeMeaning, VR.LO, codeMeaning);
      return attrs;
    }
  }

  public static TemporalAccessor getDateFromDicomElement(
      TagType type,
      Attributes dicom,
      int tag,
      String privateCreatorID,
      TemporalAccessor defaultValue) {
    if (dicom == null || !dicom.containsValue(tag)) {
      return defaultValue;
    }
    Date date = dicom.getDate(privateCreatorID, tag);
    if (date == null) {
      return defaultValue;
    }
    if (TagType.DICOM_DATE == type) {
      return TagUtil.toLocalDate(date);
    } else if (TagType.DICOM_TIME == type) {
      return TagUtil.toLocalTime(date);
    }
    return TagUtil.toLocalDateTime(date);
  }

  public static TemporalAccessor[] getDatesFromDicomElement(
      TagType type,
      Attributes dicom,
      int tag,
      String privateCreatorID,
      TemporalAccessor[] defaultValue) {
    if (dicom == null || !dicom.containsValue(tag)) {
      return defaultValue;
    }
    Date[] dates = dicom.getDates(privateCreatorID, tag);
    if (dates == null || dates.length == 0) {
      return defaultValue;
    }

    TemporalAccessor[] vals;
    if (TagType.DICOM_DATE == type) {
      vals = new LocalDate[dates.length];
      for (int i = 0; i < vals.length; i++) {
        vals[i] = TagUtil.toLocalDate(dates[i]);
      }
    } else if (TagType.DICOM_TIME == type) {
      vals = new LocalTime[dates.length];
      for (int i = 0; i < vals.length; i++) {
        vals[i] = TagUtil.toLocalTime(dates[i]);
      }
    }

    vals = new LocalDateTime[dates.length];
    for (int i = 0; i < vals.length; i++) {
      vals[i] = TagUtil.toLocalDateTime(dates[i]);
    }

    return vals;
  }

  public static TemporalAccessor getDateFromDicomElement(
      XMLStreamReader xmler, String attribute, TagType type, TemporalAccessor defaultValue) {
    if (attribute != null) {
      String val = xmler.getAttributeValue(null, attribute);
      if (val != null) {
        if (TagType.DICOM_TIME.equals(type)) {
          return TagD.getDicomTime(val);
        } else if (TagType.DICOM_DATETIME.equals(type)) {
          return TagD.getDicomDateTime(val);
        } else {
          return TagD.getDicomDate(val);
        }
      }
    }
    return defaultValue;
  }

  public static TemporalAccessor[] getDatesFromDicomElement(
      XMLStreamReader xmler, String attribute, TagType type, TemporalAccessor[] defaultValue) {
    return getDatesFromDicomElement(xmler, attribute, type, defaultValue, "\\");
  }

  public static TemporalAccessor[] getDatesFromDicomElement(
      XMLStreamReader xmler,
      String attribute,
      TagType type,
      TemporalAccessor[] defaultValue,
      String separator) {
    if (attribute != null) {
      String val = xmler.getAttributeValue(null, attribute);
      if (val != null) {
        String[] strs = val.split(Pattern.quote(separator));
        TemporalAccessor[] vals = new TemporalAccessor[strs.length];
        for (int i = 0; i < strs.length; i++) {
          if (TagType.DICOM_TIME.equals(type)) {
            vals[i] = TagD.getDicomTime(strs[i]);
          } else if (TagType.DICOM_DATETIME.equals(type)) {
            vals[i] = TagD.getDicomDateTime(strs[i]);
          } else {
            vals[i] = TagD.getDicomDate(strs[i]);
          }
        }
        return vals;
      }
    }
    return defaultValue;
  }

  public static void fillAttributes(Map<TagW, Object> tags, Attributes dataset) {
    if (tags != null && dataset != null) {
      ElementDictionary dic = ElementDictionary.getStandardElementDictionary();

      for (Entry<TagW, Object> entry : tags.entrySet()) {
        fillAttributes(dataset, entry.getKey(), entry.getValue(), dic);
      }
    }
  }

  public static void fillAttributes(Iterator<Entry<TagW, Object>> iter, Attributes dataset) {
    if (iter != null && dataset != null) {
      ElementDictionary dic = ElementDictionary.getStandardElementDictionary();

      while (iter.hasNext()) {
        Entry<TagW, Object> entry = iter.next();
        fillAttributes(dataset, entry.getKey(), entry.getValue(), dic);
      }
    }
  }

  public static void fillAttributes(
      Attributes dataset, final TagW tag, final Object val, ElementDictionary dic) {
    if (dataset != null && tag != null) {
      TagType type = tag.getType();
      int id = tag.getId();
      String key = dic.keywordOf(id);
      if (val == null || !StringUtil.hasLength(key)) {
        return;
      }

      if (tag.isStringFamilyType()) {
        if (val instanceof String[] stringArray) {
          dataset.setString(id, dic.vrOf(id), stringArray);
        } else {
          dataset.setString(id, dic.vrOf(id), val.toString());
        }
      } else if (TagType.DICOM_DATE.equals(type)
          || TagType.DICOM_TIME.equals(type)
          || TagType.DICOM_DATETIME.equals(type)) {
        if (val instanceof TemporalAccessor temporalAccessor) {
          dataset.setDate(id, dic.vrOf(id), TagUtil.toLocalDate(temporalAccessor));
        } else if (val.getClass().isArray()) {
          dataset.setDate(id, dic.vrOf(id), TagUtil.toLocalDates(val));
        }
      } else if (TagType.INTEGER.equals(type)) {
        if (val instanceof Integer integer) {
          dataset.setInt(id, dic.vrOf(id), integer);
        } else if (val instanceof int[] intArray) {
          dataset.setInt(id, dic.vrOf(id), intArray);
        }
      } else if (TagType.FLOAT.equals(type)) {
        if (val instanceof Float floatVal) {
          dataset.setFloat(id, dic.vrOf(id), floatVal);
        } else if (val instanceof float[] floatArray) {
          dataset.setFloat(id, dic.vrOf(id), floatArray);
        }
      } else if (TagType.DOUBLE.equals(type)) {
        if (val instanceof Double doubleVal) {
          dataset.setDouble(id, dic.vrOf(id), doubleVal);
        } else if (val instanceof double[] doubleArray) {
          dataset.setDouble(id, dic.vrOf(id), doubleArray);
        }
      } else if (TagType.DICOM_SEQUENCE.equals(type) && val instanceof Attributes[] sIn) {
        Sequence sOut = dataset.newSequence(id, sIn.length);
        for (Attributes attributes : sIn) {
          sOut.add(new Attributes(attributes));
        }
      }
    }
  }

  public static double getThickness(ImageElement firstDcm, ImageElement lastDcm) {
    double p1Val = getSlicePositionValue(firstDcm);
    double p2Val = getSlicePositionValue(lastDcm);
    if (p1Val != 0 || p2Val != 0) {
      double diff = Math.abs(p2Val - p1Val);

      Double t1 = TagD.getTagValue(firstDcm, Tag.SliceThickness, Double.class);
      if (t1 != null) {
        diff += t1 / 2;
      }

      t1 = TagD.getTagValue(lastDcm, Tag.SliceThickness, Double.class);
      if (t1 != null) {
        diff += t1 / 2;
      }

      return diff;
    }
    return 0.0;
  }
}
