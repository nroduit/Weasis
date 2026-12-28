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

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.BulkData;
import org.dcm4che3.data.Implementation;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;
import org.dcm4che3.data.VR;
import org.dcm4che3.img.DicomImageReadParam;
import org.dcm4che3.img.DicomImageReader;
import org.dcm4che3.img.DicomMetaData;
import org.dcm4che3.img.ImageRendering;
import org.dcm4che3.img.Transcoder;
import org.dcm4che3.img.data.PrDicomObject;
import org.dcm4che3.img.stream.DicomFileInputStream;
import org.dcm4che3.img.stream.ImageDescriptor;
import org.dcm4che3.img.util.DicomUtils;
import org.dcm4che3.io.DicomOutputStream;
import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.explorer.model.DataExplorerModel;
import org.weasis.core.api.gui.util.AppProperties;
import org.weasis.core.api.image.color.IccProfile;
import org.weasis.core.api.image.lut.ColorMapRegistry;
import org.weasis.core.api.media.data.Codec;
import org.weasis.core.api.media.data.FileCache;
import org.weasis.core.api.media.data.MediaElement;
import org.weasis.core.api.media.data.SimpleTaggable;
import org.weasis.core.api.media.data.TagView;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.service.BundleTools;
import org.weasis.core.util.SoftHashMap;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.codec.TagD.Level;
import org.weasis.dicom.codec.display.CornerDisplay;
import org.weasis.dicom.codec.display.Modality;
import org.weasis.dicom.codec.display.ModalityInfoData;
import org.weasis.dicom.codec.display.ModalityView;
import org.weasis.dicom.codec.geometry.ImageOrientation;
import org.weasis.dicom.codec.seg.SegSpecialElement;
import org.weasis.dicom.codec.utils.DicomColorPalette;
import org.weasis.dicom.codec.utils.DicomMediaUtils;
import org.weasis.dicom.codec.utils.PatientComparator;
import org.weasis.dicom.codec.vps.MprPresentationIO;
import org.weasis.opencv.data.PlanarImage;

public class DicomMediaIO implements DcmMediaReader {

  private static final Logger LOGGER = LoggerFactory.getLogger(DicomMediaIO.class);

  public static final Path DICOM_EXPORT_DIR =
      AppProperties.buildAccessibleTempDirectory("dicom"); // NON-NLS
  public static final Path CACHE_UNCOMPRESSED_DIR =
      AppProperties.buildAccessibleTempDirectory(AppProperties.CACHE_NAME, "dcm-rawcv"); // NON-NLS

  public static final String DICOM_MIMETYPE = "application/dicom"; // NON-NLS
  public static final String IMAGE_MIMETYPE = "image/dicom"; // NON-NLS
  public static final String SERIES_VIDEO_MIMETYPE = "video/dicom"; // NON-NLS
  public static final String SERIES_MIMETYPE = "series/dicom"; // NON-NLS
  public static final String SERIES_PR_MIMETYPE = "pr/dicom"; // NON-NLS
  public static final String SERIES_KO_MIMETYPE = "ko/dicom"; // NON-NLS
  public static final String SERIES_SEG_MIMETYPE = "seg/dicom"; // NON-NLS

  public static final String SERIES_ENCAP_DOC_MIMETYPE = "encap/dicom"; // NON-NLS
  public static final String SERIES_WSI_MIMETYPE = "wsi/dicom"; // NON-NLS
  public static final String UNREADABLE = "unreadable/dicom"; // NON-NLS
  public static final String SERIES_XDSI = "xds-i/dicom"; // NON-NLS

  public enum Reading {
    /** Truly unreadable/corrupted/malformed DICOM file. */
    ERROR,
    /** Silently excluded (e.g. DICOMDIR, in-memory placeholder). */
    EXCLUDED,
    /** Valid DICOM file but the SOP Class is not handled by Weasis. */
    UNSUPPORTED,
    READABLE
  }

  private static final AtomicInteger instanceID = new AtomicInteger(1);
  public static final TagManager tagManager = new TagManager();

  static {
    // PatientPseudoUID is the unique identifying tag for this patient group
    // -------- Mandatory Tags --------
    tagManager.addTag(Tag.PatientID, Level.PATIENT);
    tagManager.addTag(Tag.PatientName, Level.PATIENT);
    // -------- End of Mandatory Tags --------
    tagManager.addTag(Tag.PatientBirthDate, Level.PATIENT);
    tagManager.addTag(Tag.PatientBirthTime, Level.PATIENT);
    tagManager.addTag(
        Tag.PatientAge, Level.SERIES); // needs to be updated for each series if computed
    tagManager.addTag(Tag.PatientSex, Level.PATIENT);
    tagManager.addTag(Tag.IssuerOfPatientID, Level.PATIENT);
    tagManager.addTag(Tag.PatientWeight, Level.PATIENT);
    tagManager.addTag(Tag.PatientComments, Level.PATIENT);

    // StudyInstanceUID is the unique identifying tag for this study group
    tagManager.addTag(Tag.StudyID, Level.STUDY);
    tagManager.addTag(Tag.StudyDate, Level.STUDY);
    tagManager.addTag(Tag.StudyTime, Level.STUDY);
    tagManager.addTag(Tag.StudyDescription, Level.STUDY);
    tagManager.addTag(Tag.StudyComments, Level.STUDY);
    tagManager.addTag(Tag.AccessionNumber, Level.STUDY);
    tagManager.addTag(Tag.ModalitiesInStudy, Level.STUDY); // not required
    tagManager.addTag(Tag.NumberOfStudyRelatedInstances, Level.STUDY); // not required
    tagManager.addTag(Tag.NumberOfStudyRelatedSeries, Level.STUDY); // not required

    // SubseriesInstanceUID is the unique identifying tag for this series group
    // -------- Mandatory Tags --------
    tagManager.addTag(Tag.SeriesInstanceUID, Level.SERIES);
    tagManager.addTag(Tag.Modality, Level.SERIES);
    // -------- End of Mandatory Tags --------
    tagManager.addTag(Tag.SeriesDescription, Level.SERIES);
    tagManager.addTag(Tag.SOPClassUID, Level.SERIES);
    tagManager.addTag(Tag.RetrieveAETitle, Level.SERIES); // not required
    tagManager.addTag(Tag.ReferringPhysicianName, Level.SERIES);
    tagManager.addTag(Tag.InstitutionName, Level.SERIES);
    tagManager.addTag(Tag.InstitutionalDepartmentName, Level.SERIES);
    tagManager.addTag(Tag.StationName, Level.SERIES);
    tagManager.addTag(Tag.Manufacturer, Level.SERIES);
    tagManager.addTag(Tag.AnatomicalOrientationType, Level.SERIES);
    tagManager.addTag(Tag.ManufacturerModelName, Level.SERIES);
    tagManager.addTag(Tag.SeriesNumber, Level.SERIES);
    tagManager.addTag(Tag.NumberOfFrames, Level.SERIES);
    tagManager.addTag(Tag.SeriesDate, Level.SERIES);
    tagManager.addTag(Tag.SeriesTime, Level.SERIES);
    tagManager.addTag(Tag.PerformedProcedureStepStartDate, Level.SERIES); // not required
    tagManager.addTag(Tag.PerformedProcedureStepStartTime, Level.SERIES); // not required
    // Should be in image C.7.6.5 Cine Module
    // http://dicom.nema.org/medical/dicom/current/output/chtml/part03/sect_C.7.6.5.html
    tagManager.addTag(Tag.PreferredPlaybackSequencing, Level.SERIES);
    tagManager.addTag(Tag.KVP, Level.SERIES);
    tagManager.addTag(Tag.BodyPartExamined, Level.SERIES);
    tagManager.addTag(Tag.ProtocolName, Level.SERIES);
    tagManager.addTag(Tag.FrameOfReferenceUID, Level.SERIES);
    tagManager.addTag(Tag.NumberOfSeriesRelatedInstances, Level.SERIES);
    tagManager.addTag(Tag.Laterality, Level.SERIES);

    // SOPInstanceUID is the unique identifying tag of a DICOM object
    // -------- Mandatory Tags --------
    // Tags for identifying group (Patient, Study, Series)
    tagManager.addTag(Tag.PatientID, Level.INSTANCE);
    tagManager.addTag(Tag.PatientName, Level.INSTANCE);
    tagManager.addTag(Tag.PatientBirthDate, Level.INSTANCE);
    tagManager.addTag(Tag.IssuerOfPatientID, Level.INSTANCE);
    tagManager.addTag(Tag.StudyInstanceUID, Level.INSTANCE);
    tagManager.addTag(Tag.SeriesInstanceUID, Level.INSTANCE);
    tagManager.addTag(Tag.Modality, Level.INSTANCE);
    // -------- End of Mandatory Tags --------

    tagManager.addTag(Tag.GantryDetectorTilt, Level.INSTANCE);
    tagManager.addTag(Tag.PatientOrientation, Level.INSTANCE);
    tagManager.addTag(Tag.SliceLocation, Level.INSTANCE);
    tagManager.addTag(Tag.SliceThickness, Level.INSTANCE);
    tagManager.addTag(Tag.AcquisitionDate, Level.INSTANCE);
    tagManager.addTag(Tag.AcquisitionTime, Level.INSTANCE);
    tagManager.addTag(Tag.ContentDate, Level.INSTANCE);
    tagManager.addTag(Tag.ContentTime, Level.INSTANCE);
    tagManager.addTag(Tag.TemporalPositionIdentifier, Level.INSTANCE);
    tagManager.addTag(Tag.TriggerTime, Level.INSTANCE);
    // The times and the origin of a time axis (TimeAxis)
    tagManager.addTag(Tag.FrameReferenceTime, Level.INSTANCE);
    tagManager.addTag(Tag.ContrastBolusStartTime, Level.INSTANCE);
    tagManager.addTag(Tag.CardiacNumberOfImages, Level.INSTANCE);
    tagManager.addTag(Tag.NominalInterval, Level.INSTANCE);
    tagManager.addTag(Tag.HeartRate, Level.INSTANCE);
    tagManager.addTag(Tag.DiffusionBValue, Level.INSTANCE);
    tagManager.addTag(Tag.MIMETypeOfEncapsulatedDocument, Level.INSTANCE);
    tagManager.addTag(Tag.PixelDataProviderURL, Level.INSTANCE);
    tagManager.addTag(Tag.AnatomicRegionSequence, Level.INSTANCE);

    for (Entry<Modality, ModalityInfoData> entry : ModalityView.getModalityViewEntries()) {
      readTagsInModalityView(entry.getValue().getCornerInfo(CornerDisplay.TOP_LEFT).getInfos());
      readTagsInModalityView(entry.getValue().getCornerInfo(CornerDisplay.TOP_RIGHT).getInfos());
      readTagsInModalityView(entry.getValue().getCornerInfo(CornerDisplay.BOTTOM_RIGHT).getInfos());
    }

    DicomMediaUtils.classifyTags();
  }

  public static final Map<String, DicomSpecialElementFactory> DCM_ELEMENT_FACTORIES =
      new ConcurrentHashMap<>();

  static {
    // The hidden type factories are not displayed with a special viewer but are transversally
    // managed objects.

    DCM_ELEMENT_FACTORIES.put(
        "PR",
        new DicomSpecialElementFactory() {

          @Override
          public String getSeriesMimeType() {
            return SERIES_PR_MIMETYPE;
          }

          @Override
          public String[] getModalities() {
            return new String[] {"PR"};
          }

          @Override
          public boolean isHidden() {
            return true;
          }

          @Override
          public DicomSpecialElement buildDicomSpecialElement(DicomMediaIO mediaIO) {
            if (VolumetricPrSpecialElement.isVolumetric(mediaIO)) {
              return new VolumetricPrSpecialElement(mediaIO);
            }
            return new PRSpecialElement(mediaIO);
          }
        });

    DCM_ELEMENT_FACTORIES.put(
        "KO",
        new DicomSpecialElementFactory() {

          @Override
          public String getSeriesMimeType() {
            return SERIES_KO_MIMETYPE;
          }

          @Override
          public String[] getModalities() {
            return new String[] {"KO"};
          }

          @Override
          public boolean isHidden() {
            return true;
          }

          @Override
          public DicomSpecialElement buildDicomSpecialElement(DicomMediaIO mediaIO) {
            if (RejectedKOSpecialElement.isRejectionKOS(mediaIO)) {
              return new RejectedKOSpecialElement(mediaIO);
            }
            return new KOSpecialElement(mediaIO);
          }
        });

    DCM_ELEMENT_FACTORIES.put(
        "SEG",
        new DicomSpecialElementFactory() {

          @Override
          public String getSeriesMimeType() {
            return SERIES_SEG_MIMETYPE;
          }

          @Override
          public String[] getModalities() {
            return new String[] {"SEG"};
          }

          @Override
          public boolean isHidden() {
            return true;
          }

          @Override
          public DicomSpecialElement buildDicomSpecialElement(DicomMediaIO mediaIO) {
            return new SegSpecialElement(mediaIO);
          }
        });
  }

  private static final SoftHashMap<DicomMediaIO, DicomMetaData> HEADER_CACHE = new SoftHashMap<>();

  // The above softReference HEADER_CACHE shall be used instead of the following dcmMetadata
  // variable to get access to
  // the current DicomObject unless it's virtual and then URI doesn't exit. This case appends when
  // the dcmMetadata is
  // created within the application and is given to the ImageReader constructor
  private DicomMetaData dcmMetadata = null;

  private URI uri;
  private int numberOfFrame;
  private final Map<TagW, Object> tags;
  private DicomImageElement[] image = null;
  private String mimeType;

  /** Why the object was refused, kept for each time it is asked. */
  private Reading refusal = Reading.EXCLUDED;

  private boolean hasPixel = false;
  private VR pixelDataVR = null;

  private final FileCache fileCache;

  /** The file holds the header only: the pixel data stays on the server the header came from. */
  private boolean headerOnly;

  public DicomMediaIO(URI uri) {
    this.uri = Objects.requireNonNull(uri);
    this.numberOfFrame = 0;
    this.tags = new HashMap<>();
    this.mimeType = DICOM_MIMETYPE;
    this.fileCache = new FileCache(this);
  }

  public DicomMediaIO(File source) {
    this(Objects.requireNonNull(source).toURI());
  }

  public DicomMediaIO(Path path) {
    this(Objects.requireNonNull(path).toUri());
  }

  public DicomMediaIO(Attributes dcmItems) throws URISyntaxException {
    this(
        new URI(
            "data:" + Objects.requireNonNull(dcmItems).getString(Tag.SOPInstanceUID))); // NON-NLS
    this.dcmMetadata = new DicomMetaData(dcmItems, UID.ExplicitVRLittleEndian);
  }

  /**
   * A whole slide instance known by its header, its frames being read from a server on demand. It
   * is an instance of its series like another one, but has no pixel data to show, copy or send.
   *
   * @param header a DICOM file without pixel data
   */
  public static DicomMediaIO ofSlideHeader(Path header) {
    DicomMediaIO reader = new DicomMediaIO(header);
    reader.headerOnly = true;
    return reader;
  }

  /**
   * A video known by its header, its stream being read from a server while it plays. The transfer
   * syntax of the file is the one of the video on the server: it tells the coding of the stream.
   *
   * @param header a DICOM file without pixel data
   */
  public static DicomMediaIO ofVideoHeader(Path header) {
    DicomMediaIO reader = new DicomMediaIO(header);
    reader.headerOnly = true;
    return reader;
  }

  /** Whether only the header of the instance is here, see {@link #ofSlideHeader(Path)}. */
  public boolean isHeaderOnly() {
    return headerOnly;
  }

  private static void readTagsInModalityView(TagView[] views) {
    for (TagView tagView : views) {
      if (tagView != null) {
        for (TagW tag : tagView.getTag()) {
          if (tag != null
              && !DicomMediaIO.tagManager.contains(tag, Level.PATIENT)
              && !DicomMediaIO.tagManager.contains(tag, Level.STUDY)
              && !DicomMediaIO.tagManager.contains(tag, Level.SERIES)) {
            DicomMediaIO.tagManager.addTag(tag, Level.INSTANCE);
          }
        }
      }
    }
  }

  @Override
  public synchronized void replaceURI(URI uri) {
    if (!Objects.equals(this.uri, Objects.requireNonNull(uri))) {
      this.uri = uri;
    }
  }

  /**
   * @return true when the DICOM Object has no source file (only in memory)
   */
  public boolean isEditableDicom() {
    return dcmMetadata != null && "data".equals(uri.getScheme()); // NON-NLS
  }

  public synchronized boolean isReadableDicom() {
    return getReadingStatus() == Reading.READABLE;
  }

  public synchronized Reading getReadingStatus() {
    if (UNREADABLE.equals(mimeType)) {
      return refusal;
    }
    if ("data".equals(uri.getScheme()) && dcmMetadata == null) { // NON-NLS
      // Not readable, in memory DICOM object
      return Reading.EXCLUDED;
    }

    if (tags.isEmpty()) {
      Reading status = setMimeType();
      if (status != Reading.READABLE) {
        refusal = status;
      }
      return status;
    }
    return Reading.READABLE;
  }

  private Reading setMimeType() {
    try {
      boolean fromFile = dcmMetadata == null;
      DicomMetaData md = readMetaData();
      Attributes header = md.getDicomObject();
      // Exclude DICOMDIR
      if (md.isMediaStorageDirectory()) {
        mimeType = UNREADABLE;
        close();
        return Reading.EXCLUDED;
      }
      if (fromFile
          && !headerOnly
          && !hasPixel
          && DicomMediaUtils.isPixelDataMissing(
              header, md.getMediaStorageSOPClassUID().orElse(null))) {
        LOGGER.error("Cannot read DICOM: an image without pixel data, the file may be cut");
        mimeType = UNREADABLE;
        close();
        return Reading.ERROR;
      }
      if (headerOnly) {
        if (UID.VLWholeSlideMicroscopyImageStorage.equals(header.getString(Tag.SOPClassUID))) {
          mimeType = SERIES_WSI_MIMETYPE;
        } else if (md.isVideoTransferSyntaxUID()) {
          mimeType = SERIES_VIDEO_MIMETYPE;
        } else {
          mimeType = UNREADABLE;
          close();
          return Reading.UNSUPPORTED;
        }
      } else if (hasPixel) {
        if (md.isVideoTransferSyntaxUID()) {
          mimeType = SERIES_VIDEO_MIMETYPE;
        } else {
          if (md.isSegmentationStorage()) {
            mimeType = SERIES_SEG_MIMETYPE; // Do not display SEG images
          } else if (UID.VLWholeSlideMicroscopyImageStorage.equals(
              header.getString(Tag.SOPClassUID))) {
            mimeType = SERIES_WSI_MIMETYPE; // A slide is read by its tiles, not as frames
          } else {
            mimeType = IMAGE_MIMETYPE;
          }
        }
      } else {
        boolean special = setDicomSpecialType(header);
        if (!special && DicomColorPalette.isColorPalette(header)) {
          // Not an image: the palette joins the color maps of this session and the file is done.
          DicomColorPalette.fromAttributes(header)
              .ifPresent(map -> ColorMapRegistry.getInstance().addImported(map));
          mimeType = UNREADABLE;
          close();
          return Reading.UNSUPPORTED;
        }
        if (!special) {
          // Valid DICOM file but the SOP Class is not supported by Weasis
          String sopClassUID = header.getString(Tag.SOPClassUID);
          LOGGER.info(
              "Unsupported DICOM SOP Class (no pixel data, no registered handler in Weasis): {}",
              sopClassUID);
          mimeType = UNREADABLE;
          close();
          return Reading.UNSUPPORTED;
        }
      }

      writeInstanceTags(md);
      return Reading.READABLE;
    } catch (Exception | OutOfMemoryError e) {
      mimeType = UNREADABLE;
      LOGGER.error("Cannot read DICOM:", e);
      close();
      return Reading.ERROR;
    }
  }

  private boolean setDicomSpecialType(Attributes header) {
    String modality = header.getString(Tag.Modality);
    if (modality != null) {
      String encap = header.getString(Tag.MIMETypeOfEncapsulatedDocument);
      DicomSpecialElementFactory factory = DCM_ELEMENT_FACTORIES.get(modality);
      if (factory != null) {
        mimeType = factory.getSeriesMimeType();
        // Can be not null for instance by ECG with encapsulated pdf
        if (encap == null) {
          return true;
        }
      }
      if (encap != null) {
        mimeType = SERIES_ENCAP_DOC_MIMETYPE;
        return true;
      }
    }
    return false;
  }

  public String getMimeType() {
    return mimeType;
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

  private void writeInstanceTags(DicomMetaData md) {
    if (!tags.isEmpty() || md == null || md.getDicomObject() == null) {
      return;
    }
    Attributes fmi = md.getFileMetaInformation();
    Attributes header = md.getDicomObject();

    tagManager.readTags(Level.INSTANCE, header, this);

    // -------- Mandatory Tags --------
    // Tags for identifying group (Patient, Study, Series)
    // Global Identifier for the patient.
    PatientComparator patientComparator = new PatientComparator(this);
    setTag(TagW.PatientPseudoUID, patientComparator.buildPatientPseudoUID());

    Integer instNb =
        DicomUtils.getIntegerFromDicomElement(
            header, Tag.InstanceNumber, instanceID.incrementAndGet());
    setTag(TagD.get(Tag.InstanceNumber), instNb);
    setTag(
        TagD.get(Tag.SOPInstanceUID), header.getString(Tag.SOPInstanceUID, String.valueOf(instNb)));
    // The syntax of the header file of a slide says nothing of the frames on the server; the one
    // of a video is the syntax of its stream
    if (fmi != null && (!headerOnly || SERIES_VIDEO_MIMETYPE.equals(mimeType))) {
      setTagNoNull(TagD.get(Tag.TransferSyntaxUID), fmi.getString(Tag.TransferSyntaxUID));
    }

    String concatenationUID = header.getString(Tag.ConcatenationUID);
    if (StringUtil.hasText(concatenationUID)) {
      setTag(TagD.get(Tag.ConcatenationUID), concatenationUID);
      setTag(
          TagD.get(Tag.ConcatenationFrameOffsetNumber),
          header.getInt(Tag.ConcatenationFrameOffsetNumber, 0));
    }

    if (SERIES_WSI_MIMETYPE.equals(mimeType)) {
      setTagNoNull(TagD.get(Tag.ImageType), header.getStrings(Tag.ImageType));
      setTagNoNull(
          TagD.get(Tag.TotalPixelMatrixColumns),
          DicomUtils.getIntegerFromDicomElement(header, Tag.TotalPixelMatrixColumns, null));
      setTagNoNull(
          TagD.get(Tag.TotalPixelMatrixRows),
          DicomUtils.getIntegerFromDicomElement(header, Tag.TotalPixelMatrixRows, null));
    }

    // -------- End of Mandatory Tags --------

    writeImageValues(md);
    writeSharedFunctionalGroupsSequence(header, md);
    DicomMediaUtils.writeFrameGeometry(this, md, 0);
    setTagNoNull(TagW.IccProfile, readIccProfile(header));

    boolean pr = SERIES_PR_MIMETYPE.equals(mimeType);
    boolean ko = SERIES_KO_MIMETYPE.equals(mimeType);
    if (pr && !MprPresentationIO.isVolumetric(header.getString(Tag.SOPClassUID))) {
      PrDicomObject prDcm = new PrDicomObject(header, md.getImageDescriptor());
      setTag(TagW.PrDicomObject, prDcm);
    }
    if (pr || ko) {
      // Set other required fields
      TagW[] tagIDs =
          TagD.getTagFromIDs(
              Tag.SeriesDescription, Tag.SeriesDate, Tag.SeriesTime, Tag.SeriesNumber);
      for (TagW tag : tagIDs) {
        tag.readValue(header, this);
      }
    }

    DicomMediaUtils.computeSlicePosition(this);
    DicomMediaUtils.setShutter(this, header);
    DicomMediaUtils.computeSUVFactor(header, this, 0);
  }

  /**
   * ICC Profile (0028,2000) of the ICC Profile module (PS3.3 C.11.15): at the top level for images
   * and presentation states, in the first item of the Optical Path Sequence for whole slide images.
   */
  private IccProfile readIccProfile(Attributes header) {
    byte[] bytes = iccBytes(header);
    if (bytes == null) {
      Attributes opticalPath = header.getNestedDataset(Tag.OpticalPathSequence);
      bytes = opticalPath == null ? null : iccBytes(opticalPath);
    }
    // Lenient: an empty value (Type 1 attribute left empty by some writers) is no profile, sRGB
    if (bytes == null || bytes.length == 0) {
      return null;
    }
    IccProfile profile = IccProfile.of(bytes).orElse(null);
    if (profile == null) {
      LOGGER.warn("Invalid ICC Profile (0028,2000) in {}, ignored", uri);
    }
    return profile;
  }

  // Bulk data of the file itself is read; a remote bulk data URI is not fetched with the header
  private static byte[] iccBytes(Attributes attrs) {
    if (attrs.getValue(Tag.ICCProfile) instanceof BulkData bulk
        && !bulk.getURI().startsWith("file:")) { // NON-NLS
      return null;
    }
    return attrs.getSafeBytes(Tag.ICCProfile);
  }

  private void writeSharedFunctionalGroupsSequence(Attributes header, DicomMetaData md) {
    if (header != null) {
      DicomMediaUtils.writeFunctionalGroupsSequence(
          this, md, header.getNestedDataset(Tag.SharedFunctionalGroupsSequence), -1);
    }
  }

  private void writeImageValues(DicomMetaData md) {
    if (md != null && md.getDicomObject() != null && (hasPixel || headerOnly)) {
      Attributes header = md.getDicomObject();
      ImageDescriptor desc = md.getImageDescriptor();
      TagD.get(Tag.ImagePositionPatient).readValue(header, this);
      TagD.get(Tag.ImageOrientationPatient).readValue(header, this);
      setTagNoNull(TagW.ImageOrientationPlane, ImageOrientation.getPlan(this));

      int bitsAllocated = desc.getBitsAllocated();
      int bitsStored = desc.getBitsStored();

      int pixelRepresentation = desc.getPixelRepresentation();
      setTagNoNull(TagD.get(Tag.BitsAllocated), bitsAllocated);
      // Write BitsStored and PixelRepresentation only for integer pixel data
      if (pixelDataVR == VR.OB || pixelDataVR == VR.OW) {
        setTagNoNull(TagD.get(Tag.BitsStored), bitsStored);
        setTagNoNull(TagD.get(Tag.PixelRepresentation), pixelRepresentation);
      }

      TagD.get(Tag.PixelSpacing).readValue(header, this);
      TagD.get(Tag.PixelAspectRatio).readValue(header, this);
      TagD.get(Tag.PixelSpacingCalibrationDescription).readValue(header, this);
      TagD.get(Tag.ImagerPixelSpacing).readValue(header, this);
      TagD.get(Tag.EstimatedRadiographicMagnificationFactor).readValue(header, this);
      TagD.get(Tag.DistanceSourceToDetector).readValue(header, this);
      TagD.get(Tag.DistanceSourceToPatient).readValue(header, this);
      TagD.get(Tag.NominalScannedPixelSpacing).readValue(header, this);

      setTag(TagW.AnatomicRegion, desc.getAnatomicRegion());

      TagD.get(Tag.PixelIntensityRelationship).readValue(header, this);

      // Identity that no tag masking can reach: see PixelPrivacy
      TagD.get(Tag.BurnedInAnnotation).readValue(header, this);
      TagD.get(Tag.RecognizableVisualFeatures).readValue(header, this);

      TagD.get(Tag.Units).readValue(header, this);
      TagD.get(Tag.NumberOfFrames).readValue(header, this);
      setTagNoNull(TagD.get(Tag.FrameTimeVector), DicomMediaUtils.getFrameTime(header));
      TagD.get(Tag.PreferredPlaybackSequencing).readValue(header, this);
      setTagNoNull(CineTiming.TAG, CineTiming.read(header));

      int samplesPerPixel = DicomUtils.getIntegerFromDicomElement(header, Tag.SamplesPerPixel, 1);
      setTag(TagD.get(Tag.SamplesPerPixel), samplesPerPixel);
      String photometricInterpretation =
          header.getString(Tag.PhotometricInterpretation, "MONOCHROME2");
      TagD.get(Tag.PresentationLUTShape).readValue(header, this);
      setTag(TagD.get(Tag.PhotometricInterpretation), photometricInterpretation);
      setTag(
          TagW.MonoChrome,
          samplesPerPixel == 1
              && !"PALETTE COLOR".equalsIgnoreCase(photometricInterpretation)); // NON-NLS

      setTag(TagD.get(Tag.Rows), desc.getRows());
      setTag(TagD.get(Tag.Columns), desc.getColumns());

      setTagNoNull(
          TagD.get(Tag.PixelPaddingValue),
          DicomMediaUtils.getIntPixelValue(
              header, Tag.PixelPaddingValue, pixelRepresentation != 0, bitsStored));
      setTagNoNull(
          TagD.get(Tag.PixelPaddingRangeLimit),
          DicomMediaUtils.getIntPixelValue(
              header, Tag.PixelPaddingRangeLimit, pixelRepresentation != 0, bitsStored));

      // C.7.6.1.1.5 Lossy Image Compression:
      // https://dicom.nema.org/medical/dicom/current/output/chtml/part03/sect_C.7.6.html#sect_C.7.6.1.1.5"
      setTagNoNull(
          TagD.get(Tag.LossyImageCompression),
          header.getString(
              Tag.LossyImageCompression, header.getString(Tag.LossyImageCompressionRetired)));
      TagD.get(Tag.LossyImageCompressionRatio).readValue(header, this);
      TagD.get(Tag.LossyImageCompressionMethod).readValue(header, this);
      TagD.get(Tag.DerivationDescription).readValue(header, this);

      setTagNoNull(TagW.ImageDescriptor, desc.getEmbeddedOverlay());
    }
  }

  public boolean containTag(int id) {
    for (TagW tagW : tags.keySet()) {
      if (tagW.getId() == id) {
        return true;
      }
    }
    return false;
  }

  @Override
  public URI getUri() {
    return uri;
  }

  @Override
  public FileCache getFileCache() {
    return fileCache;
  }

  @Override
  public boolean buildFile(File output) {
    // When object is in memory, write it
    if (isEditableDicom()) {
      Attributes dcm = getDicomObject();
      if (dcm != null) {
        try (DicomOutputStream out = new DicomOutputStream(output)) {
          out.writeDataset(dcm.createFileMetaInformation(UID.ImplicitVRLittleEndian), dcm);
          return true;
        } catch (IOException e) {
          LOGGER.error("Cannot write dicom file", e);
        }
      }
    }
    return false;
  }

  @Override
  public PlanarImage getImageFragment(MediaElement media) throws Exception {
    if (Objects.requireNonNull(media).getKey() instanceof Integer) {
      return getImageFragment(media, (Integer) media.getKey(), true);
    }
    return null;
  }

  public PlanarImage getImageFragment(MediaElement media, int frame, boolean noEmbeddedOverlay)
      throws Exception {
    if (isReadableDicom() && frame >= 0 && frame < numberOfFrame && hasPixel) {
      FileCache cache = media.getFileCache();
      Optional<Path> original = cache.getOriginalFile();
      if (original.isPresent()) {
        LOGGER.debug(
            "Start reading dicom image frame: {} sopUID: {}",
            frame,
            TagD.getTagValue(this, Tag.SOPInstanceUID));
        DicomImageReader reader = new DicomImageReader(Transcoder.dicomImageReaderSpi);
        DicomMetaData metaData = HEADER_CACHE.get(this);
        try (var inputStream = new DicomFileInputStream(original.get(), metaData)) {
          reader.setInput(inputStream);
          if (metaData == null) {
            metaData = reader.getStreamMetadata();
            HEADER_CACHE.put(this, metaData);
          }
          ImageDescriptor desc = metaData.getImageDescriptor();
          DicomImageReadParam param = new DicomImageReadParam();
          param.setAllowFloatImageConversion(true);
          PlanarImage img = reader.getPlanarImage(frame, param);
          if (img.width() != desc.getColumns() || img.height() != desc.getRows()) {
            LOGGER.error(
                "The native image size ({}x{}) does not match with the DICOM attributes({}x{})",
                img.width(),
                img.height(),
                desc.getColumns(),
                desc.getRows());
          }
          return noEmbeddedOverlay
              ? ImageRendering.getImageWithoutEmbeddedOverlay(img, desc, frame)
              : img;
        } finally {
          reader.dispose();
        }
      }
    }
    return null;
  }

  private static Mat getMatBuffer(ExtendSegmentedInputImageStream extParams) throws IOException {
    try (RandomAccessFile raf = new RandomAccessFile(extParams.getFile(), "r")) {

      long cols = Arrays.stream(extParams.getSegmentLengths()).sum();
      Mat buf = new Mat(1, (int) cols, CvType.CV_8UC1);
      long[] pos = extParams.getSegmentPositions();
      int offset = 0;
      for (int i = 0; i < pos.length; i++) {
        int len = (int) extParams.getSegmentLengths()[i];
        byte[] b = new byte[len];
        raf.seek(pos[i]);
        raf.read(b);
        buf.put(0, offset, b);
        offset += len;
      }
      return buf;
    }
  }

  private DicomImageElement getSingleImage() {
    return getSingleImage(0);
  }

  private DicomImageElement getSingleImage(int frame) {
    DicomImageElement[] elements = getMediaElement();
    if (elements != null && elements.length > frame) {
      return elements[frame];
    }
    return null;
  }

  @Override
  public MediaElement getPreview() {
    return getSingleImage();
  }

  @Override
  public boolean delegate(DataExplorerModel explorerModel) {
    return false;
  }

  @Override
  public synchronized DicomImageElement[] getMediaElement() {
    ResultContainer result = getMediaElement(null);
    return result.getImage();
  }

  public synchronized ResultContainer getMediaElement(
      Function<DicomSpecialElementFactory, DicomSpecialElement> buildSpecialElement) {
    DicomSpecialElement specialElement = null;
    if (image == null && isReadableDicom()) {
      if (SERIES_VIDEO_MIMETYPE.equals(mimeType)) {
        image = new DicomImageElement[] {new DicomVideoElement(this, null)};
      } else if (SERIES_ENCAP_DOC_MIMETYPE.equals(mimeType)) {
        image = new DicomImageElement[] {new DicomEncapDocElement(this, null)};
      } else if (SERIES_WSI_MIMETYPE.equals(mimeType)) {
        specialElement = buildWholeSlideElement();
      } else {
        specialElement = buildImageElement(buildSpecialElement);
      }
    }
    return new ResultContainer(image, specialElement);
  }

  private DicomSpecialElement buildImageElement(
      Function<DicomSpecialElementFactory, DicomSpecialElement> buildSpecialElement) {
    DicomSpecialElementFactory factory = getDicomSpecialElementFactory();
    if (numberOfFrame > 0) {
      image = new DicomImageElement[numberOfFrame];
      for (int i = 0; i < image.length; i++) {
        image[i] = new DicomImageElement(this, i);
      }
      if (numberOfFrame > 1) {
        buildMultiframe();
      }
    } else if (factory == null) {
      // Corrupted image => should have one frame
      image = new DicomImageElement[0];
    }
    return factory == null || buildSpecialElement == null
        ? null
        : buildSpecialElement.apply(factory);
  }

  /**
   * A whole slide instance holds up to tens of thousands of tiles as frames: only the thumbnail of
   * the slide is an image (the series thumbnail); the pyramid levels, the label and the overview
   * are kept as one element each, for the information and for the slide viewer that reads their
   * tiles. The label and the overview are never images of the series: they may show the identity of
   * the patient, whatever Burned In Annotation says. A thumbnail without its pixels is no image
   * either.
   */
  private DicomSpecialElement buildWholeSlideElement() {
    String[] imageType = TagD.getTagValue(this, Tag.ImageType, String[].class);
    if (!headerOnly
        && imageType != null
        && imageType.length > 2
        && "THUMBNAIL".equals(imageType[2])) {
      image = new DicomImageElement[] {new DicomImageElement(this, 0)};
      return null;
    }
    image = new DicomImageElement[0];
    return new DicomSpecialElement(this);
  }

  private void buildMultiframe() {
    Integer offset = (Integer) tags.get(TagD.get(Tag.ConcatenationFrameOffsetNumber));
    double[] frameTimes = (double[]) tags.get(TagD.get(Tag.FrameTimeVector));
    // IF enhanced DICOM, instance number can be overridden later
    // IF simple multi-frame instance number is necessary
    for (int i = 0; i < image.length; i++) {
      int nb = offset == null ? i + 1 : offset + i + 1;
      image[i].setTag(TagD.get(Tag.InstanceNumber), nb);
      if (frameTimes != null) {
        double frameTime;
        if (i < frameTimes.length) {
          frameTime = frameTimes[i] / 1000;
        } else {
          frameTime = frameTimes[frameTimes.length - 1] / 1000;
        }
        if (frameTime > 0) {
          image[i].setTag(TagD.get(Tag.CineRate), 1.0 / frameTime);
        }
      }
    }
  }

  private DicomSpecialElementFactory getDicomSpecialElementFactory() {
    String modality = TagD.getTagValue(this, Tag.Modality, String.class);
    if (modality != null) {
      return DCM_ELEMENT_FACTORIES.get(modality);
    }
    return null;
  }

  @Override
  public DicomSeries getMediaSeries() {
    DicomSeries series = null;
    if (isReadableDicom()) {
      String seriesUID = TagD.getTagValue(this, Tag.SeriesInstanceUID, String.class);
      series = buildSeries(seriesUID);
      writeMetaData(series);
      // No need to apply splitting rules. No model
      DicomImageElement[] elements = getMediaElement();
      if (elements != null) {
        for (DicomImageElement media : elements) {
          series.addMedia(media);
        }
      }
    }
    return series;
  }

  @Override
  public int getMediaElementNumber() {
    return numberOfFrame;
  }

  @Override
  public String getMediaFragmentMimeType() {
    return getMimeType();
  }

  @Override
  public Map<TagW, Object> getMediaFragmentTags(Object key) {
    if (key instanceof Integer val && val > 0) {
      // Clone the shared tag
      Map<TagW, Object> tagList = new HashMap<>(tags);
      SimpleTaggable taggable = new SimpleTaggable(tagList);
      if (DicomMediaUtils.writeFrameGeometry(taggable, getDicomMetaData(), val)) {
        DicomMediaUtils.computeSlicePosition(taggable);
      }
      return tagList;
    }
    return tags;
  }

  @Override
  public void close() {
    HEADER_CACHE.remove(this);
  }

  @Override
  public Codec getCodec() {
    return BundleTools.getCodec(DicomMediaIO.DICOM_MIMETYPE, DicomCodec.NAME);
  }

  @Override
  public String[] getReaderDescription() {
    return new String[] {
      "DICOM Codec: " + DicomCodec.NAME, // NON-NLS
      "Version: " + Implementation.getVersionName(), // NON-NLS
      "Image decompression: OpenCV imgcodecs", // NON-NLS
      "Version: " + Core.VERSION // NON-NLS
    };
  }

  public DicomSeries buildSeries(String seriesUID) {
    DicomSeries series;
    if (IMAGE_MIMETYPE.equals(mimeType)) {
      series = new DicomSeries(seriesUID);
    } else if (SERIES_VIDEO_MIMETYPE.equals(mimeType)) {
      series = new DicomVideoSeries(seriesUID);
    } else if (SERIES_ENCAP_DOC_MIMETYPE.equals(mimeType)) {
      series = new DicomEncapDocSeries(seriesUID);
    } else {
      series = new DicomSeries(seriesUID);
    }
    return series;
  }

  @Override
  public Attributes getDicomObject() {
    try {
      DicomMetaData md = readMetaData();
      return md.getDicomObject();
    } catch (Exception e) {
      if (LOGGER.isDebugEnabled()) {
        LOGGER.error("Cannot read DICOM:", e);
      } else {
        LOGGER.error(e.getMessage());
      }
    }
    return null;
  }

  @Override
  public DicomMetaData getDicomMetaData() {
    try {
      return readMetaData();
    } catch (Exception e) {
      if (LOGGER.isDebugEnabled()) {
        LOGGER.error("Cannot read DICOM:", e);
      } else {
        LOGGER.error(e.getMessage());
      }
    }
    return null;
  }

  /**
   * The header for a pass over many objects: taken from memory when it is there, else read from the
   * file without entering the cache, which a whole series would fill for nothing.
   *
   * @return the header, empty when the file cannot be read
   */
  public Optional<DicomMetaData> readTransientMetaData() {
    DicomMetaData header = HEADER_CACHE.get(this);
    if (header == null) {
      header = dcmMetadata;
    }
    if (header != null) {
      return Optional.of(header);
    }
    Optional<Path> file = fileCache.getOriginalFile();
    if (file.isEmpty()) {
      return Optional.empty();
    }
    DicomImageReader reader = new DicomImageReader(Transcoder.dicomImageReaderSpi);
    try (DicomFileInputStream inputStream = new DicomFileInputStream(file.get())) {
      reader.setInput(inputStream);
      return Optional.ofNullable(reader.getStreamMetadata());
    } catch (IOException | RuntimeException e) {
      LOGGER.warn("Cannot read the DICOM header of {}", file.get(), e);
      return Optional.empty();
    } finally {
      reader.dispose();
    }
  }

  /** Reads the DICOM header meta-data, up to, but not including pixel data. */
  private synchronized DicomMetaData readMetaData() throws IOException {
    DicomMetaData header = HEADER_CACHE.get(this);
    if (header != null) {
      return header;
    } else if (dcmMetadata != null) {
      return dcmMetadata;
    }

    Optional<Path> file = fileCache.getOriginalFile();
    if (file.isEmpty()) {
      throw new IllegalArgumentException("No file found!");
    }
    Path path = file.get();

    DicomImageReader reader = new DicomImageReader(Transcoder.dicomImageReaderSpi);
    try (DicomFileInputStream inputStream = new DicomFileInputStream(path)) {
      reader.setInput(inputStream);
      DicomMetaData dicomMetaData = reader.getStreamMetadata();
      Attributes dcm = dicomMetaData.getDicomObject();
      this.numberOfFrame = dcm.getInt(Tag.NumberOfFrames, 0);
      VR.Holder pixelatedVR = new VR.Holder();
      Object pixelData = dcm.getValue(Tag.PixelData, pixelatedVR);
      if (pixelData == null) {
        pixelData = dcm.getValue(Tag.FloatPixelData, pixelatedVR);
      }
      if (pixelData == null) {
        pixelData = dcm.getValue(Tag.DoubleFloatPixelData, pixelatedVR);
      }

      if (pixelData != null) {
        pixelDataVR = pixelatedVR.vr;
        hasPixel = true;
      }

      if (numberOfFrame <= 0 && hasPixel) {
        this.numberOfFrame = 1;
      }
      HEADER_CACHE.put(this, dicomMetaData);
      return dicomMetaData;
    } finally {
      reader.dispose();
    }
  }

  public static boolean isHiddenModality(String modality) {
    if (modality != null) {
      DicomSpecialElementFactory factory = DCM_ELEMENT_FACTORIES.get(modality);
      if (factory != null) {
        return factory.isHidden();
      }
    }
    return false;
  }

  public static class ResultContainer {

    private final DicomImageElement[] image;
    private final DicomSpecialElement specialElement;

    public ResultContainer(DicomImageElement[] image, DicomSpecialElement specialElement) {
      this.image = image;
      this.specialElement = specialElement;
    }

    public DicomImageElement[] getImage() {
      return image;
    }

    public DicomSpecialElement getSpecialElement() {
      return specialElement;
    }
  }
}
