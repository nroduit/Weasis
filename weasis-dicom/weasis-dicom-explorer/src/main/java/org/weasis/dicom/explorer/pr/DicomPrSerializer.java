/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.pr;

import jakarta.xml.bind.JAXBContext;
import jakarta.xml.bind.Marshaller;
import java.awt.Color;
import java.awt.Shape;
import java.awt.color.ColorSpace;
import java.awt.color.ICC_ColorSpace;
import java.awt.geom.AffineTransform;
import java.awt.geom.FlatteningPathIterator;
import java.awt.geom.NoninvertibleTransformException;
import java.awt.geom.PathIterator;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.math.BigInteger;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Sequence;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;
import org.dcm4che3.data.VR;
import org.dcm4che3.image.ICCProfile;
import org.dcm4che3.img.data.CIELab;
import org.dcm4che3.img.util.DicomUtils;
import org.dcm4che3.io.DicomOutputStream;
import org.dcm4che3.util.UIDUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.gui.util.AppProperties;
import org.weasis.core.api.gui.util.GeomUtil;
import org.weasis.core.api.image.util.Unit;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.media.data.TagW.TagType;
import org.weasis.core.api.util.GzipManager;
import org.weasis.core.ui.editor.image.dockable.MeasureTool;
import org.weasis.core.ui.model.GraphicModel;
import org.weasis.core.ui.model.ReferencedImage;
import org.weasis.core.ui.model.ReferencedSeries;
import org.weasis.core.ui.model.graphic.Graphic;
import org.weasis.core.ui.model.graphic.GraphicLabel;
import org.weasis.core.ui.model.graphic.imp.AnnotationGraphic;
import org.weasis.core.ui.model.graphic.imp.PointGraphic;
import org.weasis.core.ui.model.graphic.imp.area.CircleGraphic;
import org.weasis.core.ui.model.graphic.imp.area.EllipseGraphic;
import org.weasis.core.ui.model.graphic.imp.area.ObliqueRectangleGraphic;
import org.weasis.core.ui.model.graphic.imp.area.PolygonGraphic;
import org.weasis.core.ui.model.graphic.imp.area.ThreePointsCircleGraphic;
import org.weasis.core.ui.model.graphic.imp.line.PolylineGraphic;
import org.weasis.core.ui.model.imp.XmlGraphicModel;
import org.weasis.core.ui.model.layer.GraphicLayer;
import org.weasis.core.ui.model.utils.GraphicOutline;
import org.weasis.core.ui.serialize.XmlSerializer;
import org.weasis.core.util.MathUtil;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.codec.DcmMediaReader;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.PRSpecialElement;
import org.weasis.dicom.codec.PresentationStateReader;
import org.weasis.dicom.codec.display.CharsetEncoding;

/**
 * DICOM Presentation State serializer for converting GraphicModel to DICOM PR objects.
 *
 * <p>This class handles the conversion of Weasis graphics and annotations to DICOM Presentation
 * State format, including proper handling of different graphic types, colors, and metadata.
 */
public class DicomPrSerializer {
  private static final Logger LOGGER = LoggerFactory.getLogger(DicomPrSerializer.class);

  private static final String PIXEL = "PIXEL";
  private static final double ASPECT_PRECISION = 1e6;
  private static final String GSPS = PRSpecialElement.DEFAULT_CONTENT_LABEL;

  /** Tag of an image series: the name the user gave to the presentation state of its graphics. */
  public static final TagW STATE_NAME = new TagW("PresentationStateName", TagType.STRING);

  private static final String DESCRIPTION = "Weasis Graphics and Annotations"; // NON-NLS
  private static final String YES = "Y"; // NON-NLS
  private static final String NO = "N"; // NON-NLS
  private static final String CARRIAGE_RETURN_LINE_FEED = "\r\n";
  private static final int DEFAULT_SERIES_NUMBER = 999;
  private static final Color DEFAULT_LINE_COLOR = Color.YELLOW;
  private static final double FLATTENING_TOLERANCE = 1.0;

  private DicomPrSerializer() {}

  /**
   * Writes a GraphicModel to a DICOM Presentation State file.
   *
   * @param model The GraphicModel to serialize
   * @param parentAttributes Parent DICOM attributes
   * @param outputFile Output file location
   * @param seriesInstanceUID Series Instance UID
   * @param sopInstanceUID SOP Instance UID
   * @return Created DICOM attributes or null if failed
   */
  public static Attributes writePresentation(
      GraphicModel model,
      Attributes parentAttributes,
      File outputFile,
      String seriesInstanceUID,
      String sopInstanceUID) {
    return writePresentation(
        model, parentAttributes, outputFile, seriesInstanceUID, sopInstanceUID, null);
  }

  /**
   * Writes a GraphicModel to a DICOM Presentation State file with offset support.
   *
   * @param model The GraphicModel to serialize
   * @param parentAttributes Parent DICOM attributes
   * @param outputFile Output file location
   * @param seriesInstanceUID Series Instance UID
   * @param sopInstanceUID SOP Instance UID
   * @param offset Optional offset to apply to graphics coordinates
   * @return Created DICOM attributes or null if failed
   */
  public static Attributes writePresentation(
      GraphicModel model,
      Attributes parentAttributes,
      File outputFile,
      String seriesInstanceUID,
      String sopInstanceUID,
      Point2D offset) {
    double[] spacing =
        DicomUtils.getDoubleArrayFromDicomElement(
            parentAttributes, Tag.PresentationPixelSpacing, null);
    return writePresentation(
        model,
        parentAttributes,
        outputFile,
        seriesInstanceUID,
        sopInstanceUID,
        offset,
        null,
        spacing);
  }

  private static Attributes writePresentation(
      GraphicModel model,
      Attributes parentAttributes,
      File outputFile,
      String seriesInstanceUID,
      String sopInstanceUID,
      Point2D offset,
      AffineTransform pixelToImage,
      double[] presentationPixelSpacing) {
    return writePresentation(
        model,
        parentAttributes,
        outputFile,
        seriesInstanceUID,
        sopInstanceUID,
        offset,
        pixelToImage,
        presentationPixelSpacing,
        null);
  }

  private static Attributes writePresentation(
      GraphicModel model,
      Attributes parentAttributes,
      File outputFile,
      String seriesInstanceUID,
      String sopInstanceUID,
      Point2D offset,
      AffineTransform pixelToImage,
      double[] presentationPixelSpacing,
      String name) {
    Objects.requireNonNull(model, "GraphicModel cannot be null");
    Objects.requireNonNull(outputFile, "Output file cannot be null");

    if (parentAttributes == null) {
      LOGGER.warn("Parent attributes are null, cannot create presentation state");
      return null;
    }
    try {
      return createPresentationState(
          model,
          parentAttributes,
          outputFile,
          seriesInstanceUID,
          sopInstanceUID,
          offset,
          pixelToImage,
          presentationPixelSpacing,
          name);
    } catch (Exception e) {
      LOGGER.error("Cannot write Presentation State to file: {}", outputFile.getAbsolutePath(), e);
      return null;
    }
  }

  /**
   * The Presentation Pixel Spacing of a calibration made by the user, according to <a
   * href="https://dicom.nema.org/medical/dicom/current/output/chtml/part03/sect_C.10.4.html#table_C.10-4">DICOM
   * standard</a>
   *
   * @param img DICOM image element containing pixel spacing information
   * @return the row and column spacing in mm, or null when the image is not calibrated by the user
   */
  private static double[] getCalibration(DicomImageElement img) {
    if (img != null && Unit.PIXEL != img.getPixelSpacingUnit() && img.isPixelSizeModifiedByUser()) {
      double unitRatio =
          img.getPixelSize()
              * Unit.MILLIMETER.getConversionRatio(img.getPixelSpacingUnit().getFactorToMeters());
      // The pixel size is the one of the image stretched to square pixels: row then column spacing
      return new double[] {unitRatio * img.getRescaleY(), unitRatio * img.getRescaleX()};
    }
    return null;
  }

  /**
   * Writes a GraphicModel to a DICOM Presentation State file using image element.
   *
   * @param model The GraphicModel to serialize
   * @param img DICOM image element containing attributes
   * @param outputFile Output file location
   * @param seriesInstanceUID Series Instance UID
   * @param sopInstanceUID SOP Instance UID
   * @return Created DICOM attributes or null if failed
   */
  public static Attributes writePresentation(
      GraphicModel model,
      DicomImageElement img,
      File outputFile,
      String seriesInstanceUID,
      String sopInstanceUID) {
    // The calibration goes to the presentation state only: the image keeps its own attributes
    return writePresentation(
        model,
        extractImageAttributes(img),
        outputFile,
        seriesInstanceUID,
        sopInstanceUID,
        null,
        PrGraphicUtil.pixelToImage(img),
        getCalibration(img));
  }

  private static Attributes createPresentationState(
      GraphicModel model,
      Attributes parentAttributes,
      File outputFile,
      String seriesInstanceUID,
      String sopInstanceUID,
      Point2D offset,
      AffineTransform pixelToImage,
      double[] presentationPixelSpacing,
      String name)
      throws Exception {

    GraphicModel serializedModel = getModelForSerialization(model, offset);
    Attributes attributes = createDicomPR(parentAttributes, seriesInstanceUID, sopInstanceUID);

    addDisplayedAreaSelectionSequence(attributes, parentAttributes, presentationPixelSpacing);
    addGraphicAnnotationSequence(attributes);

    writeCommonTags(attributes, name);
    writeReferences(attributes, serializedModel, parentAttributes.getString(Tag.SOPClassUID));
    writeGraphics(serializedModel, attributes);
    if (pixelToImage != null) {
      toSourcePixels(attributes, pixelToImage.createInverse());
    }
    writePrivateTags(serializedModel, attributes);

    if (saveToFile(outputFile, attributes)) {
      return attributes;
    } else {
      throw new IOException("Failed to save DICOM PR to file: " + outputFile.getAbsolutePath());
    }
  }

  // ========== One presentation state for several images ==========

  /**
   * One image, or one frame, of a presentation state written for several of them.
   *
   * @param model the graphics of the image; its references name the image and the frame
   * @param image the attributes of the image
   * @param pixelToImage from the pixels of the file to the image stretched to square pixels, null
   *     when they are the same
   * @param pixelSpacing the Presentation Pixel Spacing of a calibration made by the user, or null
   */
  public record Source( // NOSONAR a carrier, never compared
      GraphicModel model, Attributes image, AffineTransform pixelToImage, double[] pixelSpacing) {

    public static Source of(DicomImageElement img, GraphicModel model) {
      return new Source(
          model, extractImageAttributes(img), PrGraphicUtil.pixelToImage(img), getCalibration(img));
    }
  }

  /**
   * Splits images on what a presentation state holds once: the study, the SOP class (grayscale,
   * color or pseudo-color) and, for color images, the ICC profile. What it holds for each image
   * (graphics, frames, size, pixel spacing, calibration) never splits. The order is kept.
   */
  public static List<List<Source>> groups(List<Source> sources) {
    Map<String, List<Source>> groups = new LinkedHashMap<>();
    for (Source source : sources) {
      if (source.image() != null && source.model() != null) {
        groups.computeIfAbsent(groupKey(source.image()), _ -> new ArrayList<>()).add(source);
      }
    }
    return new ArrayList<>(groups.values());
  }

  private static String groupKey(Attributes image) {
    String study = image.getString(Tag.StudyInstanceUID, "");
    String sopClass = determinePresentationStateSopClass(image);
    String profile = "";
    if (!UID.GrayscaleSoftcopyPresentationStateStorage.equals(sopClass)) {
      profile = String.valueOf(Arrays.hashCode(image.getSafeBytes(Tag.ICCProfile)));
    }
    return String.join("|", study, sopClass, profile);
  }

  /**
   * Writes one presentation state for the images of a group of {@link #groups}: each image has its
   * own annotations, displayed area and model. A group of one image is written as {@link
   * #writePresentation(GraphicModel, DicomImageElement, File, String, String)} writes it.
   *
   * @return the attributes written, or null when it failed
   */
  public static Attributes writePresentation(
      List<Source> group, File outputFile, String seriesInstanceUID, String sopInstanceUID) {
    return writePresentation(group, outputFile, seriesInstanceUID, sopInstanceUID, null);
  }

  /**
   * @param name the name of the state: its Content Description, and its Content Label in the short
   *     form of {@link PRSpecialElement#contentLabel}; null or blank for the default ones
   */
  public static Attributes writePresentation(
      List<Source> group,
      File outputFile,
      String seriesInstanceUID,
      String sopInstanceUID,
      String name) {
    Objects.requireNonNull(outputFile, "Output file cannot be null");
    if (group == null || group.isEmpty()) {
      return null;
    }
    try {
      if (group.size() == 1) {
        Source source = group.getFirst();
        return writePresentation(
            source.model(),
            source.image(),
            outputFile,
            seriesInstanceUID,
            sopInstanceUID,
            null,
            source.pixelToImage(),
            source.pixelSpacing(),
            name);
      }
      Attributes attributes = createGroupedState(group, seriesInstanceUID, sopInstanceUID, name);
      if (saveToFile(outputFile, attributes)) {
        return attributes;
      }
      throw new IOException("Failed to save DICOM PR to file: " + outputFile.getAbsolutePath());
    } catch (Exception e) {
      LOGGER.error("Cannot write Presentation State to file: {}", outputFile.getAbsolutePath(), e);
      return null;
    }
  }

  static Attributes createGroupedState(
      List<Source> group, String seriesInstanceUID, String sopInstanceUID) throws Exception {
    return createGroupedState(group, seriesInstanceUID, sopInstanceUID, null);
  }

  static Attributes createGroupedState(
      List<Source> group, String seriesInstanceUID, String sopInstanceUID, String name)
      throws Exception {
    Attributes pr = createDicomPR(group.getFirst().image(), seriesInstanceUID, sopInstanceUID);
    writeCommonTags(pr, name);

    List<GraphicModel> models = new ArrayList<>(group.size());
    for (Source source : group) {
      models.add(getModelForSerialization(source.model(), null));
    }
    writeGroupReferences(pr, group, models);
    writeGroupDisplayedAreas(pr, group, models);
    writeGroupGraphics(pr, group, models);
    writeGroupPrivateTags(pr, models);
    return pr;
  }

  /** The references of the images of the group, the frames of an instance in one item. */
  private static void writeGroupReferences(
      Attributes pr, List<Source> group, List<GraphicModel> models) {
    // series -> instance -> {SOP class, frames}; an instance without frame is referenced whole
    Map<String, Map<String, Object[]>> series = new LinkedHashMap<>();
    for (int i = 0; i < group.size(); i++) {
      String sopClass = group.get(i).image().getString(Tag.SOPClassUID);
      for (ReferencedSeries seriesRef : models.get(i).getReferencedSeries()) {
        Map<String, Object[]> images =
            series.computeIfAbsent(seriesRef.getUuid(), _ -> new LinkedHashMap<>());
        for (ReferencedImage imageRef : seriesRef.getImages()) {
          Object[] entry =
              images.computeIfAbsent(
                  imageRef.getUuid(), _ -> new Object[] {sopClass, new TreeSet<Integer>()});
          @SuppressWarnings("unchecked")
          Set<Integer> frames = (Set<Integer>) entry[1];
          if (frames != null && imageRef.getFrames() != null && !imageRef.getFrames().isEmpty()) {
            frames.addAll(imageRef.getFrames());
          } else {
            entry[1] = null;
          }
        }
      }
    }
    Sequence seriesSeq = pr.newSequence(Tag.ReferencedSeriesSequence, series.size());
    series.forEach(
        (seriesUid, images) -> {
          Attributes seriesItem = new Attributes(2);
          seriesItem.setString(Tag.SeriesInstanceUID, VR.UI, seriesUid);
          Sequence imageSeq = seriesItem.newSequence(Tag.ReferencedImageSequence, images.size());
          images.forEach(
              (sopUid, entry) -> {
                @SuppressWarnings("unchecked")
                Set<Integer> frames = (Set<Integer>) entry[1];
                imageSeq.add(
                    createReferencedImageAttributes(
                        new ReferencedImage(sopUid, frames == null ? null : List.copyOf(frames)),
                        (String) entry[0]));
              });
          seriesSeq.add(seriesItem);
        });
  }

  /** The image and the frame a model belongs to, as items of a Referenced Image Sequence. */
  private static List<Attributes> imageReferences(GraphicModel model, String sopClassUID) {
    List<Attributes> items = new ArrayList<>();
    for (ReferencedSeries seriesRef : model.getReferencedSeries()) {
      for (ReferencedImage imageRef : seriesRef.getImages()) {
        items.add(createReferencedImageAttributes(imageRef, sopClassUID));
      }
    }
    return items;
  }

  /** One Displayed Area Selection item for each geometry, with the images that have it. */
  private static void writeGroupDisplayedAreas(
      Attributes pr, List<Source> group, List<GraphicModel> models) {
    Map<String, Attributes> areas = new LinkedHashMap<>();
    for (int i = 0; i < group.size(); i++) {
      Source source = group.get(i);
      Attributes item = displayedAreaItem(source.image(), source.pixelSpacing());
      String key =
          Arrays.toString(item.getInts(Tag.DisplayedAreaBottomRightHandCorner))
              + Arrays.toString(item.getInts(Tag.PresentationPixelAspectRatio))
              + Arrays.toString(item.getDoubles(Tag.PresentationPixelSpacing));
      Attributes area = areas.computeIfAbsent(key, _ -> item);
      Sequence images = area.ensureSequence(Tag.ReferencedImageSequence, 1);
      images.addAll(imageReferences(models.get(i), source.image().getString(Tag.SOPClassUID)));
    }
    if (areas.size() == 1) {
      // the item applies to every image of the object: it names none
      areas.values().forEach(area -> area.remove(Tag.ReferencedImageSequence));
    }
    Sequence sequence = pr.newSequence(Tag.DisplayedAreaSelectionSequence, areas.size());
    sequence.addAll(areas.values());
  }

  /**
   * One Graphic Annotation item for each image and layer that has graphics, naming its image, in
   * the pixels of that image; the layers are declared once.
   */
  private static void writeGroupGraphics(
      Attributes pr, List<Source> group, List<GraphicModel> models)
      throws NoninvertibleTransformException {
    Sequence annotationSeq = pr.newSequence(Tag.GraphicAnnotationSequence, group.size());
    Map<String, Attributes> layerItems = new LinkedHashMap<>();
    for (int i = 0; i < group.size(); i++) {
      Source source = group.get(i);
      GraphicModel model = models.get(i);
      for (GraphicLayer layer : getSerializableLayers(model.getLayers())) {
        List<Graphic> graphics = getGraphicsByLayer(model, layer.getUuid());
        if (graphics.isEmpty()) {
          continue;
        }
        String layerName = layer.getType().name();
        if (!layerItems.containsKey(layerName)) {
          layerItems.put(layerName, createLayerAttributes(layer, layerName, layerItems.size()));
        }
        Attributes annotation = createAnnotationAttributes(layerName, graphics);
        removeEmptySequence(annotation, Tag.GraphicObjectSequence);
        removeEmptySequence(annotation, Tag.TextObjectSequence);
        annotation
            .newSequence(Tag.ReferencedImageSequence, 1)
            .addAll(imageReferences(model, source.image().getString(Tag.SOPClassUID)));
        if (source.pixelToImage() != null) {
          annotationToSourcePixels(annotation, source.pixelToImage().createInverse());
        }
        annotationSeq.add(annotation);
      }
    }
    Sequence layerSeq = pr.newSequence(Tag.GraphicLayerSequence, layerItems.size());
    layerSeq.addAll(layerItems.values());
  }

  private static void removeEmptySequence(Attributes item, int tag) {
    Sequence sequence = item.getSequence(tag);
    if (sequence != null && sequence.isEmpty()) {
      item.remove(tag);
    }
  }

  /** The models of Weasis, one for each image and frame, in the private element. */
  private static void writeGroupPrivateTags(Attributes pr, List<GraphicModel> models) {
    try {
      Marshaller marshaller = XmlSerializer.presentationContext().createMarshaller();
      Map<String, byte[]> entries = new LinkedHashMap<>();
      for (GraphicModel model : models) {
        ByteArrayOutputStream xml = new ByteArrayOutputStream();
        marshaller.marshal(model, xml);
        byte[] data = GzipManager.gzipCompressToByte(xml.toByteArray());
        for (ReferencedSeries seriesRef : model.getReferencedSeries()) {
          for (ReferencedImage imageRef : seriesRef.getImages()) {
            List<Integer> frames = imageRef.getFrames();
            if (frames == null || frames.isEmpty()) {
              entries.put(PrGraphicUtil.modelKey(imageRef.getUuid(), 0), data);
            } else {
              frames.forEach(
                  f -> entries.put(PrGraphicUtil.modelKey(imageRef.getUuid(), f + 1), data));
            }
          }
        }
      }
      pr.setString(
          PresentationStateReader.PRIVATE_CREATOR_TAG,
          VR.LO,
          PresentationStateReader.PR_GROUP_MODEL_ID);
      pr.setBytes(
          PresentationStateReader.PR_MODEL_PRIVATE_TAG, VR.OB, PrGraphicUtil.packModels(entries));
    } catch (Exception | NoClassDefFoundError e) {
      LOGGER.error("Cannot save XML models to private tags", e);
    }
  }

  private static Attributes extractImageAttributes(DicomImageElement img) {
    if (img != null && img.getMediaReader() instanceof DcmMediaReader reader) {
      return reader.getDicomObject();
    }
    return null;
  }

  public static Attributes createDicomPR(
      Attributes dicomSourceAttribute, String seriesInstanceUID, String sopInstanceUID) {

    final int[] patientStudyAttributes = {
      Tag.SpecificCharacterSet,

      // Patient Level - Required
      Tag.PatientName,
      Tag.PatientID,
      Tag.PatientBirthDate,
      Tag.PatientSex,
      // Patient Level - Optional
      Tag.IssuerOfPatientID,
      Tag.PatientBirthTime,
      Tag.PatientAge,
      Tag.PatientWeight,
      Tag.PatientSize,
      Tag.PatientComments,
      Tag.AdditionalPatientHistory,

      // Study Level - Required
      Tag.StudyInstanceUID,
      Tag.StudyDate,
      Tag.StudyTime,
      Tag.AccessionNumber,
      Tag.ReferringPhysicianName,
      Tag.StudyDescription,
      Tag.StudyID,
      // Study Level - Optional
      Tag.IssuerOfAccessionNumberSequence,
      Tag.IssuerOfPatientIDQualifiersSequence,
      Tag.IssuerOfAccessionNumberSequence,
      Tag.PatientIdentityRemoved,
      Tag.DeidentificationMethod,
      Tag.DeidentificationMethodCodeSequence
    };

    Arrays.sort(patientStudyAttributes);
    Attributes pr = new Attributes(dicomSourceAttribute, patientStudyAttributes);

    String sopClassUID = determinePresentationStateSopClass(dicomSourceAttribute);
    pr.setString(Tag.SOPClassUID, VR.UI, sopClassUID);
    // Force UTF-8 character set for adding text in any language
    pr.setString(Tag.SpecificCharacterSet, VR.CS, CharsetEncoding.ISO_IR_192.getLabel());

    // Add mandatory ICC Profile for Color and Pseudo-Color Softcopy Presentation State
    if (!UID.GrayscaleSoftcopyPresentationStateStorage.equals(sopClassUID)) {
      addICCProfile(pr, dicomSourceAttribute);
    }

    pr.setString(
        Tag.SOPInstanceUID,
        VR.UI,
        StringUtil.hasText(sopInstanceUID) ? sopInstanceUID : UIDUtils.createUID());
    Date now = new Date();
    pr.setDate(Tag.PresentationCreationDateAndTime, now);
    pr.setDate(Tag.ContentDateAndTime, now);
    pr.setString(Tag.Modality, VR.CS, "PR");
    pr.setString(
        Tag.SeriesInstanceUID,
        VR.UI,
        StringUtil.hasText(seriesInstanceUID) ? seriesInstanceUID : UIDUtils.createUID());
    return pr;
  }

  public static String determinePresentationStateSopClass(Attributes parentAttributes) {
    if (parentAttributes == null) {
      return UID.GrayscaleSoftcopyPresentationStateStorage;
    }

    String photometricInterpretation = parentAttributes.getString(Tag.PhotometricInterpretation);
    if ("PALETTE COLOR".equals(photometricInterpretation)) { // NON-NLS
      return UID.PseudoColorSoftcopyPresentationStateStorage;
    }

    int samplesPerPixel = parentAttributes.getInt(Tag.SamplesPerPixel, 1);
    if (samplesPerPixel >= 3) {
      return UID.ColorSoftcopyPresentationStateStorage;
    }
    return UID.GrayscaleSoftcopyPresentationStateStorage;
  }

  private static void addICCProfile(Attributes pr, Attributes dicomSourceAttribute) {
    if (dicomSourceAttribute != null) {
      ColorSpace colorSpace = null;
      if (ICCProfile.isPresentIn(dicomSourceAttribute)) {
        var profile = ICCProfile.colorSpaceFactoryOf(dicomSourceAttribute).getColorSpace(0);
        colorSpace = profile.orElse(null);
      }
      try {
        if (colorSpace instanceof ICC_ColorSpace iccColorSpace) {
          var data = iccColorSpace.getProfile().getData();
          pr.setBytes(Tag.ICCProfile, VR.OB, data);
        } else {
          // Set sRGB ICC profile but do not embed it as it is generally the default profile.
          pr.setBytes(Tag.ICCProfile, VR.OB, null);
          pr.setString(Tag.ColorSpace, VR.CS, "sRGB");
        }
      } catch (Exception e) {
        LOGGER.warn("Cannot set default sRGB ICC profile", e);
      }
    }
  }

  /**
   * Adds Displayed Area Selection Sequence to the DICOM attributes. See <a
   * href="https://dicom.nema.org/medical/dicom/current/output/chtml/part03/sect_C.10.4.html#table_C.10-4">C.10-4.
   * Displayed Area Module Attributes</a>
   *
   * @param pixelSpacing the Presentation Pixel Spacing, or null to give the aspect ratio of the
   *     image pixels
   */
  static void addDisplayedAreaSelectionSequence(
      Attributes attributes, Attributes sourceAttributes, double[] pixelSpacing) {

    Sequence displayedAreaSeq = attributes.newSequence(Tag.DisplayedAreaSelectionSequence, 1);
    displayedAreaSeq.add(displayedAreaItem(sourceAttributes, pixelSpacing));
  }

  private static Attributes displayedAreaItem(Attributes sourceAttributes, double[] pixelSpacing) {
    Attributes displayedAreaItem = new Attributes();

    int imageWidth = sourceAttributes.getInt(Tag.Columns, 512);
    int imageHeight = sourceAttributes.getInt(Tag.Rows, 512);
    displayedAreaItem.setInt(
        Tag.DisplayedAreaBottomRightHandCorner, VR.SL, imageWidth, imageHeight);
    displayedAreaItem.setInt(Tag.DisplayedAreaTopLeftHandCorner, VR.SL, 1, 1);
    displayedAreaItem.setString(Tag.PresentationSizeMode, VR.CS, "SCALE TO FIT"); // NON-NLS

    if (pixelSpacing == null) {
      displayedAreaItem.setInt(
          Tag.PresentationPixelAspectRatio, VR.IS, getPixelAspectRatio(sourceAttributes));
    } else {
      displayedAreaItem.setDouble(Tag.PresentationPixelSpacing, VR.DS, pixelSpacing);
    }
    return displayedAreaItem;
  }

  /**
   * The aspect ratio of the image pixels, vertical then horizontal: from Pixel Aspect Ratio, else
   * from the row and column spacing, else 1\1.
   */
  static int[] getPixelAspectRatio(Attributes image) {
    int[] ratio = DicomUtils.getIntArrayFromDicomElement(image, Tag.PixelAspectRatio, null);
    if (ratio != null && ratio.length == 2 && ratio[0] > 0 && ratio[1] > 0) {
      return ratio;
    }
    double[] spacing = DicomUtils.getDoubleArrayFromDicomElement(image, Tag.PixelSpacing, null);
    if (spacing == null) {
      spacing = DicomUtils.getDoubleArrayFromDicomElement(image, Tag.ImagerPixelSpacing, null);
    }
    if (spacing == null
        || spacing.length != 2
        || spacing[0] <= 0
        || spacing[1] <= 0
        || MathUtil.isEqual(spacing[0], spacing[1])) {
      return new int[] {1, 1};
    }
    long vertical = Math.round(spacing[0] * ASPECT_PRECISION);
    long horizontal = Math.round(spacing[1] * ASPECT_PRECISION);
    long gcd = BigInteger.valueOf(vertical).gcd(BigInteger.valueOf(horizontal)).longValue();
    return new int[] {(int) (vertical / gcd), (int) (horizontal / gcd)};
  }

  /**
   * Converts the PIXEL coordinates written from the model, where the image is stretched to square
   * pixels, to the pixels of the source image.
   */
  static void toSourcePixels(Attributes pr, AffineTransform imageToPixel) {
    for (Attributes annotation : pr.getSequence(Tag.GraphicAnnotationSequence)) {
      annotationToSourcePixels(annotation, imageToPixel);
    }
  }

  private static void annotationToSourcePixels(
      Attributes annotation, AffineTransform imageToPixel) {
    Sequence graphics = annotation.getSequence(Tag.GraphicObjectSequence);
    if (graphics != null) {
      graphics.forEach(g -> transformPoints(g, Tag.GraphicData, imageToPixel));
    }
    Sequence texts = annotation.getSequence(Tag.TextObjectSequence);
    if (texts != null) {
      for (Attributes text : texts) {
        transformPoints(text, Tag.AnchorPoint, imageToPixel);
        transformPoints(text, Tag.BoundingBoxTopLeftHandCorner, imageToPixel);
        transformPoints(text, Tag.BoundingBoxBottomRightHandCorner, imageToPixel);
      }
    }
  }

  private static void transformPoints(Attributes item, int tag, AffineTransform t) {
    float[] points = item.getFloats(tag);
    if (points != null) {
      t.transform(points, 0, points, 0, points.length / 2);
      item.setFloat(tag, VR.FL, points);
    }
  }

  private static void addGraphicAnnotationSequence(Attributes attributes) {
    // Create empty Graphic Annotation Sequence (Type 1)
    attributes.newSequence(Tag.GraphicAnnotationSequence, 0);
  }

  /**
   * Creates a model suitable for serialization by filtering and transforming graphics.
   *
   * @param model Original GraphicModel
   * @param offset Optional offset to apply to coordinates
   * @return Filtered GraphicModel for serialization
   */
  public static GraphicModel getModelForSerialization(GraphicModel model, Point2D offset) {
    XmlGraphicModel xmlModel = new XmlGraphicModel();
    xmlModel.setReferencedSeries(model.getReferencedSeries());
    for (Graphic graphic : model.getModels()) {
      if (isGraphicSerializable(graphic)) {
        Graphic processedGraphic = processGraphicForSerialization(graphic, offset);
        xmlModel.addGraphic(processedGraphic);
      }
    }
    return xmlModel;
  }

  private static boolean isGraphicSerializable(Graphic graphic) {
    return graphic.getLayer().getSerializable() && !graphic.getPts().isEmpty();
  }

  private static Graphic processGraphicForSerialization(Graphic graphic, Point2D offset) {
    if (offset == null) {
      return graphic;
    }

    Graphic processedGraphic = graphic.copy();
    applyOffsetToGraphic(processedGraphic, offset);
    processedGraphic.buildShape();

    GraphicLabel label = graphic.getGraphicLabel();
    if (label != null) {
      processedGraphic.setLabel(label);
    }
    return processedGraphic;
  }

  private static void applyOffsetToGraphic(Graphic graphic, Point2D offset) {
    for (Point2D point : graphic.getPts()) {
      point.setLocation(point.getX() - offset.getX(), point.getY() - offset.getY());
    }
  }

  private static void writePrivateTags(GraphicModel model, Attributes attributes) {
    try {
      JAXBContext jaxbContext = XmlSerializer.presentationContext();
      Marshaller jaxbMarshaller = jaxbContext.createMarshaller();
      try (ByteArrayOutputStream outputStream = new ByteArrayOutputStream()) {
        jaxbMarshaller.marshal(model, outputStream);
        // jaxbMarshaller.marshal(model, System.out);
        attributes.setString(
            PresentationStateReader.PRIVATE_CREATOR_TAG,
            VR.LO,
            PresentationStateReader.PR_MODEL_ID);
        attributes.setBytes(
            PresentationStateReader.PR_MODEL_PRIVATE_TAG,
            VR.OB,
            GzipManager.gzipCompressToByte(outputStream.toByteArray()));
      }
    } catch (Exception | NoClassDefFoundError e) {
      LOGGER.error("Cannot save XML model to private tags", e);
    }
  }

  private static void writeCommonTags(Attributes attributes, String name) {
    attributes.setInt(Tag.InstanceNumber, VR.IS, 1);
    attributes.setString(Tag.ContentCreatorName, VR.PN, AppProperties.WEASIS_USER);
    boolean named = StringUtil.hasText(name);
    attributes.setString(
        Tag.ContentLabel, VR.CS, named ? PRSpecialElement.contentLabel(name) : GSPS);
    attributes.setString(
        Tag.ContentDescription,
        VR.LO,
        named ? PRSpecialElement.contentDescription(name) : DESCRIPTION);
    attributes.setInt(Tag.SeriesNumber, VR.IS, DEFAULT_SERIES_NUMBER);
    // General Equipment: type 2, the application that made the object
    attributes.setString(Tag.Manufacturer, VR.LO, AppProperties.WEASIS_NAME);
    attributes.setString(Tag.SoftwareVersions, VR.LO, AppProperties.WEASIS_VERSION);
    attributes.setString(
        Tag.SeriesDescription, VR.LO, String.join(" ", AppProperties.WEASIS_NAME, GSPS));
    attributes.setString(Tag.PresentationLUTShape, VR.CS, "IDENTITY"); // NON-NLS

    setStationName(attributes);
  }

  private static void setStationName(Attributes attributes) {
    try {
      String hostName = InetAddress.getLocalHost().getHostName();
      // Limit station name to 16 characters as per DICOM VR.SH specification
      String stationName = hostName.length() > 16 ? hostName.substring(0, 16) : hostName;
      attributes.setString(Tag.StationName, VR.SH, stationName);
    } catch (UnknownHostException e) {
      LOGGER.warn("Cannot get host name for station name", e);
    }
  }

  private static void writeReferences(
      Attributes attributes, GraphicModel model, String sopClassUID) {
    List<ReferencedSeries> referencedSeries = model.getReferencedSeries();
    Sequence seriesSeq =
        attributes.newSequence(Tag.ReferencedSeriesSequence, referencedSeries.size());

    for (ReferencedSeries seriesRef : referencedSeries) {
      Attributes seriesAttributes = createReferencedSeriesAttributes(seriesRef, sopClassUID);
      seriesSeq.add(seriesAttributes);
    }
  }

  private static Attributes createReferencedSeriesAttributes(
      ReferencedSeries seriesRef, String sopClassUID) {
    Attributes seriesAttributes = new Attributes(2);
    seriesAttributes.setString(Tag.SeriesInstanceUID, VR.UI, seriesRef.getUuid());

    List<ReferencedImage> images = seriesRef.getImages();
    Sequence imageSeq = seriesAttributes.newSequence(Tag.ReferencedImageSequence, images.size());

    for (ReferencedImage imageRef : images) {
      Attributes imageAttributes = createReferencedImageAttributes(imageRef, sopClassUID);
      imageSeq.add(imageAttributes);
    }
    return seriesAttributes;
  }

  private static Attributes createReferencedImageAttributes(
      ReferencedImage imageRef, String sopClassUID) {
    Attributes imageAttributes = new Attributes(2);
    imageAttributes.setString(Tag.ReferencedSOPClassUID, VR.UI, sopClassUID);
    imageAttributes.setString(Tag.ReferencedSOPInstanceUID, VR.UI, imageRef.getUuid());

    List<Integer> frames = imageRef.getFrames();
    if (frames != null && !frames.isEmpty()) {
      // Convert to DICOM frame numbers (1-based)
      int[] frameNumbers = frames.stream().mapToInt(i -> i + 1).toArray();
      imageAttributes.setInt(Tag.ReferencedFrameNumber, VR.IS, frameNumbers);
    }

    return imageAttributes;
  }

  private static void writeGraphics(GraphicModel model, Attributes attributes) {
    List<GraphicLayer> layers = getSerializableLayers(model.getLayers());

    Sequence annotationSeq = attributes.newSequence(Tag.GraphicAnnotationSequence, layers.size());
    Sequence layerSeq = attributes.newSequence(Tag.GraphicLayerSequence, layers.size());

    for (int i = 0; i < layers.size(); i++) {
      GraphicLayer layer = layers.get(i);
      processGraphicLayer(model, layer, i, annotationSeq, layerSeq);
    }
  }

  private static List<GraphicLayer> getSerializableLayers(List<GraphicLayer> layers) {
    return layers.stream().filter(GraphicLayer::getSerializable).collect(Collectors.toList());
  }

  private static void processGraphicLayer(
      GraphicModel model,
      GraphicLayer layer,
      int layerIndex,
      Sequence annotationSeq,
      Sequence layerSeq) {
    String layerName = layer.getType().name();
    List<Graphic> graphics = getGraphicsByLayer(model, layer.getUuid());

    // Create layer definition
    Attributes layerAttributes = createLayerAttributes(layer, layerName, layerIndex);
    layerSeq.add(layerAttributes);

    // Create annotation for this layer
    Attributes annotationAttributes = createAnnotationAttributes(layerName, graphics);
    annotationSeq.add(annotationAttributes);
  }

  private static Attributes createLayerAttributes(
      GraphicLayer layer, String layerName, int layerIndex) {
    Attributes attributes = new Attributes(4);
    attributes.setString(Tag.GraphicLayer, VR.CS, layerName);
    attributes.setInt(Tag.GraphicLayerOrder, VR.IS, layerIndex);
    attributes.setString(Tag.GraphicLayerDescription, VR.LO, layer.toString());

    setLayerDisplayColor(attributes);
    return attributes;
  }

  private static void setLayerDisplayColor(Attributes attributes) {
    Color lineColor =
        Optional.ofNullable(MeasureTool.viewSetting.getLineColor()).orElse(DEFAULT_LINE_COLOR);
    int[] lab = CIELab.rgbToDicomLab(lineColor);
    attributes.setInt(Tag.GraphicLayerRecommendedDisplayCIELabValue, VR.US, lab);
  }

  private static Attributes createAnnotationAttributes(String layerName, List<Graphic> graphics) {
    Attributes annotationAttributes = new Attributes(3);
    annotationAttributes.setString(Tag.GraphicLayer, VR.CS, layerName);

    Sequence graphicSeq =
        annotationAttributes.newSequence(Tag.GraphicObjectSequence, graphics.size());
    Sequence textSeq = annotationAttributes.newSequence(Tag.TextObjectSequence, graphics.size());

    for (Graphic graphic : graphics) {
      buildDicomGraphic(graphic, graphicSeq, textSeq);
    }
    return annotationAttributes;
  }

  private static List<Graphic> getGraphicsByLayer(GraphicModel model, String layerUid) {
    return model.getModels().stream()
        .filter(g -> layerUid.equals(g.getLayer().getUuid()))
        .collect(Collectors.toList());
  }

  private static void buildDicomGraphic(Graphic graphic, Sequence graphicSeq, Sequence textSeq) {
    if (graphic instanceof AnnotationGraphic annotationGraphic) {
      buildAnnotationGraphic(annotationGraphic, textSeq);
    } else {
      buildStandardGraphic(graphic, graphicSeq, textSeq);
    }
  }

  private static void buildAnnotationGraphic(AnnotationGraphic graphic, Sequence textSeq) {
    Attributes attributes = createAnnotationAttributes(graphic);
    textSeq.add(attributes);
  }

  private static void buildStandardGraphic(Graphic graphic, Sequence graphicSeq, Sequence textSeq) {
    GraphicTypeInfo typeInfo = getGraphicTypeInfo(graphic);

    if (typeInfo.requiresShapeTransformation()) {
      transformShapeToContour(graphic, graphicSeq);
    } else {
      Attributes dcm = createBasicGraphicAttributes(graphic, typeInfo);
      graphicSeq.add(dcm);
    }

    buildGraphicLabel(graphic, textSeq);
  }

  /** The GSPS graphic type and points of a graphic, or a shape to flatten when none fits. */
  public static GraphicTypeInfo getGraphicTypeInfo(Graphic graphic) {
    switch (graphic) {
      case ObliqueRectangleGraphic rectangleShape -> {
        boolean isEllipse = graphic instanceof EllipseGraphic;
        String graphicType = isEllipse ? PrGraphicUtil.ELLIPSE : PrGraphicUtil.POLYLINE;
        List<Point2D> points = rectangleShape.getRectanglePointList();
        if (!isEllipse) {
          points.add(points.getFirst()); // Close the rectangle
        }
        return new GraphicTypeInfo(graphicType, points, false);
      }
      case ThreePointsCircleGraphic _ -> {
        Point2D centerPt = GeomUtil.getCircleCenter(graphic.getPts());
        List<Point2D> points = Arrays.asList(centerPt, graphic.getPts().getFirst());
        return new GraphicTypeInfo(PrGraphicUtil.CIRCLE, points, false);
      }
      case CircleGraphic _ -> {
        // The two handles are the GSPS definition of a CIRCLE: centre, then a point on the circle
        return new GraphicTypeInfo(PrGraphicUtil.CIRCLE, List.copyOf(graphic.getPts()), false);
      }
      case PolygonGraphic _ -> {
        List<Point2D> points = new ArrayList<>(graphic.getPts());
        points.add(points.getFirst()); // Close the polygon

        return new GraphicTypeInfo(PrGraphicUtil.POLYLINE, points, false);
      }
      case PolylineGraphic _ -> {
        return new GraphicTypeInfo(PrGraphicUtil.POLYLINE, graphic.getPts(), false);
      }
      case PointGraphic _ -> {
        List<Point2D> points = Collections.singletonList(graphic.getPts().getFirst());
        return new GraphicTypeInfo(PrGraphicUtil.POINT, points, false);
      }
      case null, default -> {
        return new GraphicTypeInfo(null, null, true);
      }
    }
  }

  private static Attributes createBasicGraphicAttributes(
      Graphic graphic, GraphicTypeInfo typeInfo) {
    Attributes dcm = getBasicGraphicStructure(graphic);
    dcm.setString(Tag.GraphicType, VR.CS, typeInfo.graphicType());
    dcm.setDouble(Tag.GraphicData, VR.FL, getGraphicsPoints(typeInfo.points()));
    dcm.setInt(Tag.NumberOfGraphicPoints, VR.US, typeInfo.points().size());
    return dcm;
  }

  private static Attributes getBasicGraphicStructure(Graphic graphic) {
    Attributes dcm = new Attributes(6);
    dcm.setString(Tag.GraphicAnnotationUnits, VR.CS, PIXEL);
    dcm.setInt(Tag.GraphicDimensions, VR.US, 2);
    dcm.setString(Tag.GraphicFilled, VR.CS, graphic.getFilled() ? YES : NO);

    int[] labColor = getLabColor(graphic);
    addLineStyleSequence(dcm, graphic, labColor);

    if (graphic.getFilled()) {
      addFillStyleSequence(dcm, graphic.getFillOpacity(), labColor);
    }
    return dcm;
  }

  private static int[] getLabColor(Graphic graphic) {
    Color lineColor =
        graphic.getColorPaint() instanceof Color color
            ? color
            : MeasureTool.viewSetting.getLineColor();
    return CIELab.rgbToDicomLab(lineColor);
  }

  private static void addLineStyleSequence(Attributes dcm, Graphic graphic, int[] labColor) {
    Sequence styleSeq = dcm.newSequence(Tag.LineStyleSequence, 1);
    Attributes styleAttributes = new Attributes();

    styleAttributes.setFloat(Tag.LineThickness, VR.FL, graphic.getLineThickness());
    styleAttributes.setString(Tag.LineDashingStyle, VR.CS, "SOLID");
    // The dark halo of the display is the OUTLINED shadow style of PS3.3 C.10.7.1.1
    boolean outlined = graphic.isOutlined();
    styleAttributes.setString(Tag.ShadowStyle, VR.CS, outlined ? "OUTLINED" : "OFF");
    styleAttributes.setFloat(Tag.ShadowOffsetX, VR.FL, 0.0f);
    styleAttributes.setFloat(Tag.ShadowOffsetY, VR.FL, 0.0f);
    styleAttributes.setInt(
        Tag.ShadowColorCIELabValue, VR.US, outlined ? CIELab.rgbToDicomLab(Color.BLACK) : labColor);
    styleAttributes.setFloat(Tag.ShadowOpacity, VR.FL, outlined ? GraphicOutline.OPACITY : 0.0f);
    styleAttributes.setFloat(Tag.PatternOnOpacity, VR.FL, 1.0f);
    styleAttributes.setInt(Tag.PatternOnColorCIELabValue, VR.US, labColor);
    styleAttributes.setFloat(Tag.PatternOffOpacity, VR.FL, 0.0f);
    styleSeq.add(styleAttributes);
  }

  private static void addFillStyleSequence(Attributes dcm, float opacity, int[] labColor) {
    Sequence fillStyleSeq = dcm.newSequence(Tag.FillStyleSequence, 1);
    Attributes fillAttributes = new Attributes();

    fillAttributes.setString(Tag.FillMode, VR.CS, "SOLID");
    fillAttributes.setFloat(Tag.PatternOnOpacity, VR.FL, opacity);
    fillAttributes.setFloat(Tag.PatternOffOpacity, VR.FL, 0.0f);
    fillAttributes.setInt(Tag.PatternOnColorCIELabValue, VR.US, labColor);
    fillStyleSeq.add(fillAttributes);
  }

  /** Model points as DICOM PIXEL units, column then row. */
  public static double[] getGraphicsPoints(List<Point2D> pts) {
    double[] coordinates = new double[pts.size() * 2];
    for (int i = 0; i < pts.size(); i++) {
      Point2D point = pts.get(i);
      coordinates[i * 2] = PrGraphicUtil.modelToPixel(point.getX());
      coordinates[i * 2 + 1] = PrGraphicUtil.modelToPixel(point.getY());
    }
    return coordinates;
  }

  private static void buildGraphicLabel(Graphic graphic, Sequence textSeq) {
    if (!graphic.getLabelVisible()) {
      return;
    }
    GraphicLabel label = graphic.getGraphicLabel();
    if (label == null) {
      return;
    }

    Rectangle2D bounds = label.getTransformedBounds(null);
    String text = String.join(CARRIAGE_RETURN_LINE_FEED, label.getLabels());

    Attributes textAttributes = createLabelAttributes(bounds, text);
    textSeq.add(textAttributes);
  }

  private static Attributes createAnnotationAttributes(AnnotationGraphic graphic) {
    Rectangle2D bounds = graphic.getLabelBounds();
    Point2D anchor = graphic.getAnchorPoint();
    String text = String.join(CARRIAGE_RETURN_LINE_FEED, graphic.getLabels());

    Attributes attributes = new Attributes(7);
    attributes.setString(Tag.BoundingBoxAnnotationUnits, VR.CS, PIXEL);
    if (anchor != null) {
      attributes.setFloat(
          Tag.AnchorPoint,
          VR.FL,
          (float) PrGraphicUtil.modelToPixel(anchor.getX()),
          (float) PrGraphicUtil.modelToPixel(anchor.getY()));
      attributes.setString(Tag.AnchorPointVisibility, VR.CS, YES);
      attributes.setString(Tag.AnchorPointAnnotationUnits, VR.CS, PIXEL);
    }
    setBoundingBox(attributes, bounds);
    attributes.setString(Tag.UnformattedTextValue, VR.ST, text);
    attributes.setString(Tag.BoundingBoxTextHorizontalJustification, VR.CS, "LEFT");

    int[] labColor = getLabColor(graphic);
    addLineStyleSequence(attributes, graphic, labColor);

    if (graphic.getFilled()) {
      addFillStyleSequence(attributes, graphic.getFillOpacity(), labColor);
    }
    return attributes;
  }

  private static Attributes createLabelAttributes(Rectangle2D bounds, String text) {
    Attributes attributes = new Attributes(4);
    attributes.setString(Tag.BoundingBoxAnnotationUnits, VR.CS, PIXEL);
    setBoundingBox(attributes, bounds);
    attributes.setString(Tag.BoundingBoxTextHorizontalJustification, VR.CS, "LEFT");
    attributes.setString(Tag.UnformattedTextValue, VR.ST, text);
    return attributes;
  }

  private static void setBoundingBox(Attributes attributes, Rectangle2D bounds) {
    attributes.setDouble(
        Tag.BoundingBoxTopLeftHandCorner,
        VR.FL,
        PrGraphicUtil.modelToPixel(bounds.getMinX()),
        PrGraphicUtil.modelToPixel(bounds.getMinY()));
    attributes.setDouble(
        Tag.BoundingBoxBottomRightHandCorner,
        VR.FL,
        PrGraphicUtil.modelToPixel(bounds.getMaxX()),
        PrGraphicUtil.modelToPixel(bounds.getMaxY()));
  }

  public static void transformShapeToContour(Graphic graphic, Sequence graphicSeq) {
    Shape shape = graphic.getShape();
    PathIterator iterator =
        new FlatteningPathIterator(shape.getPathIterator(null), FLATTENING_TOLERANCE);

    Attributes currentGraphic = null;
    List<Point2D> currentPoints = new ArrayList<>();
    double[] coords = new double[6];

    while (!iterator.isDone()) {
      int segmentType = iterator.currentSegment(coords);

      switch (segmentType) {
        case PathIterator.SEG_MOVETO -> {
          finalizePreviousGraphic(currentGraphic, graphicSeq, currentPoints);
          currentGraphic = getBasicGraphicStructure(graphic);
          currentPoints.clear();
          currentPoints.add(new Point2D.Double(coords[0], coords[1]));
        }
        case PathIterator.SEG_LINETO, PathIterator.SEG_CLOSE ->
            currentPoints.add(new Point2D.Double(coords[0], coords[1]));
        case PathIterator.SEG_CUBICTO, PathIterator.SEG_QUADTO ->
            throw new IllegalStateException("Cubic and quadratic segments should be flattened");
        default -> LOGGER.warn("Unsupported path segment type: {}", segmentType);
      }
      iterator.next();
    }
    finalizePreviousGraphic(currentGraphic, graphicSeq, currentPoints);
  }

  private static void finalizePreviousGraphic(
      Attributes attributes, Sequence graphicSeq, List<Point2D> points) {
    if (attributes != null && !points.isEmpty()) {
      attributes.setString(Tag.GraphicType, VR.CS, PrGraphicUtil.POLYLINE);
      attributes.setDouble(Tag.GraphicData, VR.FL, getGraphicsPoints(points));
      attributes.setInt(Tag.NumberOfGraphicPoints, VR.US, points.size());
      graphicSeq.add(attributes);
    }
  }

  private static boolean saveToFile(File output, Attributes dataset) {
    if (dataset == null) {
      LOGGER.error("Cannot save null DICOM attributes");
      return false;
    }
    try (DicomOutputStream out = new DicomOutputStream(output)) {
      out.writeDataset(dataset.createFileMetaInformation(UID.ImplicitVRLittleEndian), dataset);
      LOGGER.debug("Successfully saved DICOM PR to: {}", output.getAbsolutePath());
      return true;
    } catch (IOException e) {
      LOGGER.error("Cannot write DICOM PR to file: {}", output.getAbsolutePath(), e);
      return false;
    }
  }

  /** Helper class to encapsulate graphic type information. */
  public record GraphicTypeInfo(
      String graphicType, List<Point2D> points, boolean requiresShapeTransformation) {}
}
