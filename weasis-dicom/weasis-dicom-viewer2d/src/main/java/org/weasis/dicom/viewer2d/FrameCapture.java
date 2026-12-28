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
import java.util.Date;
import java.util.List;
import java.util.Locale;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Code;
import org.dcm4che3.data.Sequence;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;
import org.dcm4che3.data.VR;
import org.dcm4che3.util.UIDUtils;
import org.opencv.core.CvType;
import org.opencv.imgproc.Imgproc;
import org.weasis.core.api.explorer.ObservableEvent;
import org.weasis.core.api.media.data.MediaElement;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.provenance.Provenance;
import org.weasis.core.util.FileUtil;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.export.ContributingEquipment;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.viewer2d.mip.SeriesBuilder;
import org.weasis.dicom.viewer2d.mpr.DerivedStack;
import org.weasis.dicom.viewer2d.mpr.RawImageIO;
import org.weasis.dicom.viewer2d.mpr.ReformatBuilder;
import org.weasis.opencv.data.FileRawImage;
import org.weasis.opencv.data.ImageCV;
import org.weasis.opencv.data.PlanarImage;

/**
 * The frame a view plays, kept as an image of the study: a Secondary Capture at the size of the
 * video, which names the video instance and the frame it comes from. The captures of a video make
 * one series beside it, in the order of the frames, so they are browsed, marked as key images,
 * exported and sent like the images of an acquired series.
 */
public final class FrameCapture {

  /** Derivation label of the series of captures. */
  public static final String DERIVATION = "Frame capture"; // NON-NLS

  /** DCM 121322, Source image for image processing operation. */
  private static final String SOURCE_CODE = "121322"; // NON-NLS

  private static final String DCM = "DCM"; // NON-NLS

  /** When the video was taken, in tag order. */
  private static final int[] ACQUISITION_TAGS = {
    Tag.AcquisitionDate,
    Tag.ContentDate,
    Tag.AcquisitionDateTime,
    Tag.AcquisitionTime,
    Tag.ContentTime
  };

  private static final int MAX_RATIO_TERM = 255;

  /**
   * A capture and the series it went to.
   *
   * @param added false when this frame was captured before: the image is the one of that time
   */
  public record Captured(DicomSeries series, DicomImageElement image, int frame, boolean added) {}

  private FrameCapture() {}

  /** Series Instance UID of the captures of a video series, the same every time. */
  public static String seriesUid(String sourceSeriesUid) {
    return UIDUtils.createNameBasedUID(
        ("weasis.frame-capture|" + sourceSeriesUid).getBytes(StandardCharsets.UTF_8)); // NON-NLS
  }

  /** SOP Instance UID of the capture of a frame of an instance, the same every time. */
  public static String instanceUid(String sourceInstanceUid, int frame) {
    return UIDUtils.createNameBasedUID(
        ("weasis.frame-capture|" + sourceInstanceUid + "|" + frame) // NON-NLS
            .getBytes(StandardCharsets.UTF_8));
  }

  /**
   * Captures the frame the view shows. Event dispatch thread only: the frame is the one on screen.
   *
   * @throws IllegalStateException when the view plays nothing, or the number of its frame is not
   *     known, or its series is not held by the DICOM explorer
   * @throws IOException when the pixels cannot be written
   */
  public static Captured capture(View2d view) throws IOException {
    DicomImageElement video = view.getImage();
    int frame = view.playbackFrame();
    MediaSeries<DicomImageElement> source = view.getSeries();
    if (video == null || source == null || !view.isPlayable()) {
      throw new IllegalStateException("The view plays no video");
    }
    if (frame <= 0) {
      throw new IllegalStateException("The number of the frame shown is not known");
    }
    if (!(source.getTagValue(TagW.ExplorerModel) instanceof DicomModel model)) {
      throw new IllegalStateException("The series is not held by the DICOM explorer");
    }
    MediaSeriesGroup study = model.getParent(source, DicomModel.study);
    if (study == null) {
      throw new IllegalStateException("The series has no study");
    }
    String sourceSeriesUid = TagD.getTagValue(source, Tag.SeriesInstanceUID, String.class);
    String sourceSop = TagD.getTagValue(video, Tag.SOPInstanceUID, String.class);
    String seriesUid = seriesUid(sourceSeriesUid);
    String sopUid = instanceUid(sourceSop, frame);

    DicomSeries series = model.getSeriesNode(seriesUid) instanceof DicomSeries s ? s : null;
    if (series != null) {
      for (DicomImageElement known : series.getSortedMedias(null)) {
        if (sopUid.equals(TagD.getTagValue(known, Tag.SOPInstanceUID, String.class))) {
          return new Captured(series, known, frame, false);
        }
      }
    }

    PlanarImage shown = video.getImage(null);
    if (shown == null || shown.width() <= 0 || shown.channels() != 3) {
      throw new IllegalStateException("The view has no frame to capture");
    }
    Path dir = ReformatBuilder.CACHE_DIR.resolve(seriesUid);
    Files.createDirectories(dir);
    FileRawImage raw = new FileRawImage(dir.resolve("frame_" + frame + ".wcv")); // NON-NLS
    // The file holds the samples in the order DICOM names, red first: it is the pixel data of the
    // instance as it is exported. The player reuses its buffers, so this is also the copy.
    ImageCV rgb = new ImageCV();
    boolean written;
    try {
      Imgproc.cvtColor(shown.toMat(), rgb, Imgproc.COLOR_BGR2RGB);
      written = raw.write(rgb);
    } finally {
      rgb.release();
    }
    if (!written) {
      FileUtil.delete(raw.path());
      throw new IOException("Cannot write the frame");
    }

    Attributes header = video.getMediaReader().getDicomObject();
    double seconds = view.playbackSeconds();
    String tsuid = TagD.getTagValue(video, Tag.TransferSyntaxUID, String.class);
    Attributes attributes = baseAttributes(header, tsuid, seriesUid, sourceSop, frame, seconds);
    int width = shown.width();
    int height = shown.height();
    RawImageIO rawIO = new RgbRawImageIO(raw);
    rawIO.getFileCache().setOriginalTempFile(raw.path());
    rawIO.setBaseAttributes(attributes);
    DerivedStack.copyMandatoryTags(video, rawIO);
    SeriesBuilder.writePixelDataAttributes(3, CvType.CV_8UC3, rawIO);
    rawIO.setTag(TagD.get(Tag.SOPClassUID), UID.SecondaryCaptureImageStorage);
    rawIO.setTag(TagD.get(Tag.PhotometricInterpretation), "RGB"); // NON-NLS
    rawIO.setTag(TagW.MonoChrome, Boolean.FALSE);
    rawIO.setTag(TagD.get(Tag.LossyImageCompression), "01");
    rawIO.setTag(TagD.get(Tag.Rows), height);
    rawIO.setTag(TagD.get(Tag.Columns), width);
    int[] ratio = aspectRatio(video.getRescaleX(), video.getRescaleY());
    if (ratio != null) {
      rawIO.setTag(TagD.get(Tag.PixelAspectRatio), ratio);
    }
    rawIO.setTag(TagD.get(Tag.SeriesInstanceUID), seriesUid);
    rawIO.setTag(TagD.get(Tag.SeriesDescription), attributes.getString(Tag.SeriesDescription));
    rawIO.setTag(TagD.get(Tag.SOPInstanceUID), sopUid);
    // The captures of a video stay in the order of its frames
    rawIO.setTag(TagD.get(Tag.InstanceNumber), frame);
    DicomImageElement image = DerivedStack.buildDicomImageElement(rawIO);

    if (series == null) {
      series = new DicomSeries(seriesUid);
      series.addMedia(image);
      rawIO.writeMetaData(series);
      series.setTag(TagW.Derivation, DERIVATION);
      series.setTag(
          TagW.Provenance,
          Provenance.computed(
              "video:capture", // NON-NLS
              "Frames of a video kept as images", // NON-NLS
              List.of(Provenance.header("(0020,000E)", sourceSeriesUid)))); // NON-NLS
      series.setTag(TagW.ExplorerModel, model);
      model.addHierarchyNode(study, series);
      model.firePropertyChange(
          new ObservableEvent(ObservableEvent.BasicAction.ADD, model, null, series));
    } else {
      series.addMedia(image);
      // The explorer counts the images of a series when the series is updated
      model.firePropertyChange(
          new ObservableEvent(ObservableEvent.BasicAction.UPDATE, model, null, series));
    }
    return new Captured(series, image, frame, true);
  }

  static Attributes baseAttributes(
      Attributes source,
      String tsuid,
      String seriesUid,
      String sourceSop,
      int frame,
      double seconds) {
    Attributes base = SeriesBuilder.getBaseAttributes(source);
    // A video has no window, and a capture no acquisition geometry
    base.remove(Tag.WindowCenter);
    base.remove(Tag.WindowWidth);
    base.remove(Tag.VOILUTFunction);
    base.remove(Tag.WindowCenterWidthExplanation);
    base.remove(Tag.VOILUTSequence);
    base.remove(Tag.FrameOfReferenceUID);
    base.setString(Tag.SOPClassUID, VR.UI, UID.SecondaryCaptureImageStorage);
    base.setString(Tag.SeriesInstanceUID, VR.UI, seriesUid);
    base.setString(
        Tag.SeriesDescription,
        VR.LO,
        cut(source.getString(Tag.SeriesDescription, "") + " [" + DERIVATION + "]")); // NON-NLS
    base.setInt(Tag.SeriesNumber, VR.IS, source.getInt(Tag.SeriesNumber, 0) + 3000);
    base.setString(Tag.ImageType, VR.CS, "DERIVED", "SECONDARY"); // NON-NLS
    base.setString(Tag.ConversionType, VR.CS, "WSD"); // NON-NLS
    base.setInt(Tag.PlanarConfiguration, VR.US, 0);
    // The picture was taken with the video: its dates stay, and so the age of the patient on it.
    // The moment of the capture has its own attributes.
    base.addSelected(source, ACQUISITION_TAGS);
    Date now = new Date();
    base.setDate(Tag.DateOfSecondaryCapture, VR.DA, now);
    base.setDate(Tag.TimeOfSecondaryCapture, VR.TM, now);
    String burned = source.getString(Tag.BurnedInAnnotation);
    if (burned != null) {
      base.setString(Tag.BurnedInAnnotation, VR.CS, burned);
    }
    // Every coding of a DICOM video loses information, and an image made from it says so for good
    base.setString(Tag.LossyImageCompression, VR.CS, "01");
    String ratio = source.getString(Tag.LossyImageCompressionRatio);
    String method = lossyMethod(source, tsuid);
    if (ratio != null) {
      base.setString(Tag.LossyImageCompressionRatio, VR.DS, ratio);
    }
    if (method != null) {
      base.setString(Tag.LossyImageCompressionMethod, VR.CS, method);
    }
    base.setString(Tag.DerivationDescription, VR.ST, derivationText(frame, seconds));
    Sequence sources = base.newSequence(Tag.SourceImageSequence, 1);
    Attributes item = new Attributes(4);
    item.setString(Tag.ReferencedSOPClassUID, VR.UI, source.getString(Tag.SOPClassUID));
    item.setString(Tag.ReferencedSOPInstanceUID, VR.UI, sourceSop);
    item.setInt(Tag.ReferencedFrameNumber, VR.IS, frame);
    item.newSequence(Tag.PurposeOfReferenceCodeSequence, 1)
        .add(
            new Code(SOURCE_CODE, DCM, null, "Source image for image processing operation")
                .toItem());
    sources.add(item);
    ContributingEquipment.weasis(base, base.getString(Tag.DerivationDescription));
    return base;
  }

  /**
   * Lossy Image Compression Method (0028,2114) of a video: the one its header tells, else the one
   * of its transfer syntax; null when neither tells.
   */
  static String lossyMethod(Attributes source, String tsuid) {
    String method = source.getString(Tag.LossyImageCompressionMethod);
    if (method != null || tsuid == null) {
      return method;
    }
    return switch (tsuid) {
      case UID.MPEG2MPML, UID.MPEG2MPHL -> "ISO_13818_2"; // NON-NLS
      case UID.MPEG4HP41, UID.MPEG4HP41BD, UID.MPEG4HP422D, UID.MPEG4HP423D, UID.MPEG4HP42STEREO ->
          "ISO_14496_10"; // NON-NLS
      case UID.HEVCMP51, UID.HEVCM10P51 -> "ISO_23008_2"; // NON-NLS
      default -> null;
    };
  }

  /** What the image is, for the reader of the header: the frame and where it stands in time. */
  static String derivationText(int frame, double seconds) {
    String text = "Frame " + frame + " of a video"; // NON-NLS
    return seconds < 0
        ? text
        : text + String.format(Locale.ROOT, ", at %.3f s from its start", seconds); // NON-NLS
  }

  /**
   * Pixel Aspect Ratio (0028,0034) of a frame from the size its pixels are shown at: the vertical
   * size then the horizontal one, as the smallest integers that tell the ratio; null for square
   * pixels.
   */
  static int[] aspectRatio(double pixelWidth, double pixelHeight) {
    if (!(pixelWidth > 0) || !(pixelHeight > 0) || Math.abs(pixelWidth / pixelHeight - 1) < 1e-3) {
      return null;
    }
    double target = pixelHeight / pixelWidth;
    int bestNum = 1;
    int bestDen = 1;
    double bestError = Double.MAX_VALUE;
    for (int den = 1; den <= MAX_RATIO_TERM; den++) {
      int num = (int) Math.rint(target * den);
      if (num < 1 || num > MAX_RATIO_TERM) {
        continue;
      }
      double error = Math.abs(target - (double) num / den);
      if (error < bestError - 1e-9) {
        bestError = error;
        bestNum = num;
        bestDen = den;
      }
    }
    return new int[] {bestNum, bestDen};
  }

  private static String cut(String text) {
    String trimmed = text.strip();
    return trimmed.length() <= 64 ? trimmed : trimmed.substring(0, 64).strip();
  }

  /**
   * Reads pixels stored red first, as the exported instance holds them, into the order the display
   * works in.
   */
  private static final class RgbRawImageIO extends RawImageIO {
    RgbRawImageIO(FileRawImage raw) {
      super(raw, null);
    }

    @Override
    public PlanarImage getImageFragment(MediaElement media) throws Exception {
      PlanarImage stored = super.getImageFragment(media);
      if (stored == null) {
        return null;
      }
      ImageCV bgr = new ImageCV();
      Imgproc.cvtColor(stored.toMat(), bgr, Imgproc.COLOR_RGB2BGR);
      stored.release();
      return bgr;
    }
  }
}
