/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.codec.vps;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Sequence;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;
import org.dcm4che3.data.VR;
import org.dcm4che3.img.util.PaletteColorUtils;
import org.dcm4che3.util.UIDUtils;
import org.joml.Vector3d;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.image.color.ColorManagement;
import org.weasis.core.api.image.color.ColorTransform;
import org.weasis.core.api.image.color.IccProfile;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.codec.utils.DicomColorPalette;
import org.weasis.dicom.codec.utils.IccProfileModule;
import org.weasis.dicom.codec.vps.MprPresentation.Display;
import org.weasis.dicom.codec.vps.MprPresentation.Payload;
import org.weasis.dicom.codec.vps.MprPresentation.Projection;
import org.weasis.dicom.codec.vps.VolumeInput.Instance;
import org.weasis.dicom.codec.vps.VolumetricAnnotation.Type;
import org.weasis.opencv.data.LookupTableCV;
import org.weasis.opencv.op.lut.colormap.ColorMap;

/** Writes and reads the planar MPR volumetric presentation states (PS3.3 A.80.1). */
public final class MprPresentationIO {
  private static final Logger LOGGER = LoggerFactory.getLogger(MprPresentationIO.class);

  /** A second block of the private group the softcopy states written by Weasis use. */
  static final int PRIVATE_CREATOR_TAG = 0x71070071;

  static final int STATE_TAG = 0x71077101;
  static final int GRAPHICS_TAG = 0x71077102;
  static final String PRIVATE_CREATOR = "weasis/mpr/1"; // NON-NLS

  /** The graphic layer of every annotation. */
  static final String LAYER = "MEASUREMENTS"; // NON-NLS

  /** Longer decompressed payloads are ignored: the standard attributes are enough. */
  private static final int MAX_PAYLOAD = 32 * 1024 * 1024;

  /** The number of the only input of the objects written. */
  private static final int INPUT_NUMBER = 1;

  private static final String TRUE_COLOR = "TRUE_COLOR"; // NON-NLS
  private static final String ONE_TO_RGBA = "ONE_TO_RGBA"; // NON-NLS
  private static final String TABLE = "TABLE"; // NON-NLS
  private static final String SRGB = "SRGB"; // NON-NLS
  private static final String EQUAL_RGB = "EQUAL_RGB"; // NON-NLS

  private static final int CODE_STRING_LENGTH = 16;
  private static final int SERIES_NUMBER = 9950;
  private static final String YES = "YES"; // NON-NLS
  private static final String NO = "NO"; // NON-NLS

  private static final int[] COPIED = {
    Tag.StudyDate,
    Tag.StudyTime,
    Tag.AccessionNumber,
    Tag.IssuerOfAccessionNumberSequence,
    Tag.ReferringPhysicianName,
    Tag.StudyDescription,
    Tag.PatientName,
    Tag.PatientID,
    Tag.IssuerOfPatientID,
    Tag.IssuerOfPatientIDQualifiersSequence,
    Tag.PatientBirthDate,
    Tag.PatientBirthTime,
    Tag.PatientSex,
    Tag.PatientAge,
    Tag.PatientSize,
    Tag.PatientWeight,
    Tag.PatientIdentityRemoved,
    Tag.DeidentificationMethod,
    Tag.DeidentificationMethodCodeSequence,
    Tag.StudyInstanceUID,
    Tag.StudyID,
    Tag.PositionReferenceIndicator
  };

  static {
    Arrays.sort(COPIED);
  }

  /** Who and what wrote the object, and when: the same for the views saved together. */
  public record Author(
      String creator, String application, String version, String station, Date date) {}

  /**
   * What an object holds.
   *
   * @param presentation the view
   * @param unapplied what the object asks for and the view does not hold
   */
  public record Content(MprPresentation presentation, Set<Unapplied> unapplied) {}

  private MprPresentationIO() {}

  public static boolean isPlanarMpr(String sopClassUID) {
    return UID.GrayscalePlanarMPRVolumetricPresentationStateStorage.equals(sopClassUID)
        || UID.CompositingPlanarMPRVolumetricPresentationStateStorage.equals(sopClassUID);
  }

  public static boolean isVolumetric(String sopClassUID) {
    return isPlanarMpr(sopClassUID)
        || UID.VolumeRenderingVolumetricPresentationStateStorage.equals(sopClassUID)
        || UID.SegmentedVolumeRenderingVolumetricPresentationStateStorage.equals(sopClassUID)
        || UID.MultipleVolumeRenderingVolumetricPresentationStateStorage.equals(sopClassUID);
  }

  // ------------------------------------------------------------------------------- writing

  /**
   * Builds the object: of the Grayscale Planar MPR class, or of the Compositing one when the view
   * has a color map, since the first class has no colors.
   *
   * @param source an image of the volume, whose patient and study are those of the object
   * @param seriesInstanceUID the series of the object, the same for the views saved together
   * @param number the instance number
   */
  public static Attributes write(
      MprPresentation view,
      Attributes source,
      String seriesInstanceUID,
      int number,
      Author author) {
    Attributes pr = new Attributes(source, COPIED);
    pr.setString(Tag.SpecificCharacterSet, VR.CS, "ISO_IR 192"); // NON-NLS
    pr.setString(Tag.SOPInstanceUID, VR.UI, UIDUtils.createUID());
    pr.setString(Tag.Modality, VR.CS, "PR"); // NON-NLS
    pr.setString(Tag.SeriesInstanceUID, VR.UI, seriesInstanceUID);
    pr.setInt(Tag.SeriesNumber, VR.IS, SERIES_NUMBER);
    pr.setString(Tag.SeriesDescription, VR.LO, truncate(view.name(), 64));
    pr.setInt(Tag.InstanceNumber, VR.IS, number);
    pr.setString(Tag.FrameOfReferenceUID, VR.UI, view.frameOfReferenceUID());
    if (!pr.contains(Tag.PositionReferenceIndicator)) {
      pr.setNull(Tag.PositionReferenceIndicator, VR.LO);
    }
    equipment(pr, author);
    identification(pr, view, number, author);
    input(pr, view);
    description(pr, source);
    geometry(pr, view.geometry());
    display(pr, view.display());
    annotations(pr, view);
    payload(pr, view.payload());
    return pr;
  }

  private static void equipment(Attributes pr, Author author) {
    pr.setString(Tag.Manufacturer, VR.LO, author.application());
    pr.setString(Tag.ManufacturerModelName, VR.LO, author.application());
    // Type 1 in the Enhanced General Equipment module; a workstation program has no serial number
    pr.setString(Tag.DeviceSerialNumber, VR.LO, "0");
    pr.setString(Tag.SoftwareVersions, VR.LO, author.version());
    if (StringUtil.hasText(author.station())) {
      pr.setString(Tag.StationName, VR.SH, truncate(author.station(), 16));
    }
  }

  private static void identification(
      Attributes pr, MprPresentation view, int number, Author author) {
    Date now = author.date();
    pr.setDate(Tag.PresentationCreationDateAndTime, now);
    pr.setDate(Tag.SeriesDateAndTime, now);
    pr.setString(Tag.ContentLabel, VR.CS, codeString(view.name()));
    pr.setString(Tag.ContentDescription, VR.LO, truncate(view.name(), 64));
    pr.setString(Tag.ContentCreatorName, VR.PN, author.creator());
    if (view.collectionUID() != null) {
      pr.setString(Tag.PresentationDisplayCollectionUID, VR.UI, view.collectionUID());
    }
  }

  private static void input(Attributes pr, MprPresentation view) {
    String setUid = UIDUtils.createUID();
    Attributes set = new Attributes();
    set.setString(Tag.VolumetricPresentationInputSetUID, VR.UI, setUid);
    set.setString(Tag.PresentationInputType, VR.CS, "VOLUME"); // NON-NLS
    List<Instance> instances = view.input().instances();
    Sequence images = set.newSequence(Tag.ReferencedImageSequence, instances.size());
    // Common Instance Reference module: what names the series of the images
    Attributes series = new Attributes();
    series.setString(Tag.SeriesInstanceUID, VR.UI, view.input().seriesInstanceUID());
    Sequence all = series.newSequence(Tag.ReferencedInstanceSequence, instances.size());
    for (Instance instance : instances) {
      Attributes image = new Attributes();
      image.setString(Tag.ReferencedSOPClassUID, VR.UI, instance.sopClassUID());
      image.setString(Tag.ReferencedSOPInstanceUID, VR.UI, instance.sopInstanceUID());
      all.add(new Attributes(image));
      if (instance.frames() != null && instance.frames().length > 0) {
        image.setInt(Tag.ReferencedFrameNumber, VR.IS, instance.frames());
      }
      images.add(image);
    }
    pr.newSequence(Tag.VolumetricPresentationInputSetSequence, 1).add(set);
    pr.newSequence(Tag.ReferencedSeriesSequence, 1).add(series);

    Attributes input = new Attributes();
    input.setInt(Tag.VolumetricPresentationInputNumber, VR.US, INPUT_NUMBER);
    input.setString(Tag.VolumetricPresentationInputSetUID, VR.UI, setUid);
    Display display = view.display();
    if (display.window() != null && display.level() != null) {
      input.setDouble(Tag.WindowCenter, VR.DS, display.level());
      input.setDouble(Tag.WindowWidth, VR.DS, display.window());
      if (isStandardFunction(display.function())) {
        input.setString(Tag.VOILUTFunction, VR.CS, display.function());
      }
    }
    input.setString(Tag.Crop, VR.CS, NO);
    if (view.geometry().slab() > 0) {
      Projection projection = view.projection() == null ? Projection.MAXIMUM_IP : view.projection();
      input.setString(Tag.RenderingMethod, VR.CS, projection.name());
    }
    pr.newSequence(Tag.VolumetricPresentationStateInputSequence, 1).add(input);
    pr.setString(Tag.GlobalCrop, VR.CS, NO);
  }

  /** The defined terms of VOI LUT Function (0028,1056). */
  public static boolean isStandardFunction(String function) {
    return "LINEAR".equals(function) // NON-NLS
        || "LINEAR_EXACT".equals(function) // NON-NLS
        || "SIGMOID".equals(function); // NON-NLS
  }

  private static void description(Attributes pr, Attributes source) {
    Sequence region = source.getSequence(Tag.AnatomicRegionSequence);
    Attributes anatomy = new Attributes();
    if (region != null && !region.isEmpty()) {
      anatomy.addAll(region.getFirst());
    } else {
      // The sequence must have an item and the images do not name their region
      anatomy.setString(Tag.CodeValue, VR.SH, "38266002");
      anatomy.setString(Tag.CodingSchemeDesignator, VR.SH, "SCT"); // NON-NLS
      anatomy.setString(Tag.CodeMeaning, VR.LO, "Entire body"); // NON-NLS
    }
    pr.newSequence(Tag.AnatomicRegionSequence, 1).add(anatomy);
    pr.setNull(Tag.ViewCodeSequence, VR.SQ);
    pr.setNull(Tag.ImageLaterality, VR.CS);
  }

  private static void geometry(Attributes pr, MprViewGeometry g) {
    pr.setString(Tag.MultiPlanarReconstructionStyle, VR.CS, "PLANAR"); // NON-NLS
    pr.setString(Tag.MPRThicknessType, VR.CS, g.slab() > 0 ? "SLAB" : "THIN");
    if (g.slab() > 0) {
      pr.setDouble(Tag.MPRSlabThickness, VR.FD, g.slab());
    }
    vector(pr, Tag.MPRTopLeftHandCorner, g.corner());
    vector(pr, Tag.MPRViewWidthDirection, g.widthDirection());
    pr.setDouble(Tag.MPRViewWidth, VR.FD, g.width());
    vector(pr, Tag.MPRViewHeightDirection, g.heightDirection());
    pr.setDouble(Tag.MPRViewHeight, VR.FD, g.height());
  }

  /** The class of the object and its MPR Volumetric Presentation State Display module, C.11.27. */
  private static void display(Attributes pr, Display display) {
    byte[][] palette = display.palette();
    if (palette == null) {
      pr.setString(
          Tag.SOPClassUID, VR.UI, UID.GrayscalePlanarMPRVolumetricPresentationStateStorage);
      pr.setString(Tag.PixelPresentation, VR.CS, "MONOCHROME"); // NON-NLS
      pr.setString(Tag.PresentationLUTShape, VR.CS, display.inverse() ? "INVERSE" : "IDENTITY");
      return;
    }
    pr.setString(
        Tag.SOPClassUID, VR.UI, UID.CompositingPlanarMPRVolumetricPresentationStateStorage);
    pr.setString(Tag.PixelPresentation, VR.CS, TRUE_COLOR);
    Attributes component = new Attributes();
    component.setString(Tag.ComponentType, VR.CS, ONE_TO_RGBA);
    Attributes input = new Attributes();
    input.setInt(Tag.VolumetricPresentationInputIndex, VR.US, INPUT_NUMBER);
    component.newSequence(Tag.ComponentInputSequence, 1).add(input);
    component.setString(Tag.RGBLUTTransferFunction, VR.CS, TABLE);
    DicomColorPalette.writeTable(component, palette);
    pr.newSequence(Tag.PresentationStateClassificationComponentSequence, 1).add(component);
    // Required with colors, and empty when there is nothing to combine
    pr.setNull(Tag.PresentationStateCompositorComponentSequence, VR.SQ);
    IccProfileModule.write(pr, null);
  }

  private static void vector(Attributes pr, int tag, Vector3d v) {
    pr.setDouble(tag, VR.FD, v.x, v.y, v.z);
  }

  private static void annotations(Attributes pr, MprPresentation view) {
    if (view.annotations().isEmpty()) {
      return;
    }
    Sequence sequence = pr.newSequence(Tag.VolumetricAnnotationSequence, view.annotations().size());
    for (VolumetricAnnotation annotation : view.annotations()) {
      Attributes item = new Attributes();
      float[] data = new float[annotation.points().size() * 3];
      int i = 0;
      for (Vector3d p : annotation.points()) {
        data[i++] = (float) p.x;
        data[i++] = (float) p.y;
        data[i++] = (float) p.z;
      }
      item.setFloat(Tag.GraphicData, VR.FL, data);
      item.setString(Tag.GraphicType, VR.CS, annotation.type().name());
      item.setString(Tag.GraphicLayer, VR.CS, LAYER);
      item.setString(Tag.AnnotationClipping, VR.CS, annotation.clipped() ? YES : NO);
      if (StringUtil.hasText(annotation.text())) {
        item.newSequence(Tag.TextObjectSequence, 1).add(text(annotation, view.geometry()));
      }
      sequence.add(item);
    }
    Attributes layer = new Attributes();
    layer.setString(Tag.GraphicLayer, VR.CS, LAYER);
    layer.setInt(Tag.GraphicLayerOrder, VR.IS, 1);
    pr.newSequence(Tag.GraphicLayerSequence, 1).add(layer);
  }

  /** The text beside the first point, as fractions of the view. */
  private static Attributes text(VolumetricAnnotation annotation, MprViewGeometry geometry) {
    double[] at = geometry.toView(annotation.points().getFirst());
    float x = (float) Math.clamp(at[0], 0, 0.75);
    float y = (float) Math.clamp(at[1], 0, 0.9);
    Attributes text = new Attributes();
    text.setString(Tag.UnformattedTextValue, VR.ST, truncate(annotation.text(), 1024));
    text.setFloat(Tag.BoundingBoxTopLeftHandCorner, VR.FL, x, y);
    text.setFloat(Tag.BoundingBoxBottomRightHandCorner, VR.FL, x + 0.25f, y + 0.1f);
    text.setString(Tag.BoundingBoxTextHorizontalJustification, VR.CS, "LEFT"); // NON-NLS
    return text;
  }

  private static void payload(Attributes pr, Payload payload) {
    if (payload.state() == null && payload.graphics() == null) {
      return;
    }
    pr.setString(PRIVATE_CREATOR_TAG, VR.LO, PRIVATE_CREATOR);
    try {
      if (payload.state() != null) {
        pr.setBytes(STATE_TAG, VR.OB, compress(payload.state()));
      }
      if (payload.graphics() != null) {
        pr.setBytes(GRAPHICS_TAG, VR.OB, compress(payload.graphics()));
      }
    } catch (IOException e) {
      LOGGER.warn("The private part of the presentation state is not written", e);
    }
  }

  // ------------------------------------------------------------------------------- reading

  /**
   * Reads an object of one of the two planar MPR classes.
   *
   * @throws IllegalArgumentException when it cannot be shown at all, with the reason
   */
  public static Content read(Attributes pr) {
    if (!isPlanarMpr(pr.getString(Tag.SOPClassUID))) {
      throw new IllegalArgumentException("Not a planar MPR presentation state");
    }
    Set<Unapplied> unapplied = EnumSet.noneOf(Unapplied.class);
    MprViewGeometry geometry = readGeometry(pr);
    Sequence inputs = pr.getSequence(Tag.VolumetricPresentationStateInputSequence);
    if (inputs == null || inputs.isEmpty()) {
      throw new IllegalArgumentException("The presentation state has no input");
    }
    if (inputs.size() > 1) {
      unapplied.add(Unapplied.SEVERAL_INPUTS);
    }
    Attributes input = inputs.getFirst();
    VolumeInput volume = readInput(pr, input);
    if (YES.equals(input.getString(Tag.Crop)) || YES.equals(pr.getString(Tag.GlobalCrop))) {
      unapplied.add(Unapplied.CROPPING);
    }
    if (notEmpty(pr, Tag.PresentationLUTSequence)) {
      unapplied.add(Unapplied.PRESENTATION_TABLE);
    }
    if (notEmpty(pr, Tag.GraphicAnnotationSequence)) {
      unapplied.add(Unapplied.IMAGE_ANNOTATION);
    }
    if (pr.containsValue(Tag.PresentationAnimationStyle)) {
      unapplied.add(Unapplied.ANIMATION);
    }
    String frameOfReference = pr.getString(Tag.FrameOfReferenceUID);
    if (!StringUtil.hasText(frameOfReference)) {
      throw new IllegalArgumentException("The presentation state has no frame of reference");
    }
    MprPresentation view =
        new MprPresentation(
            nameOf(pr),
            pr.getString(Tag.PresentationDisplayCollectionUID),
            frameOfReference,
            volume,
            geometry,
            geometry.slab() > 0 ? readProjection(input) : null,
            readDisplay(pr, input, unapplied),
            readAnnotations(pr, unapplied),
            readPayload(pr));
    return new Content(view, unapplied);
  }

  /** The name the user gave: the description, since a label is a short upper case code. */
  public static String nameOf(Attributes pr) {
    String name = pr.getString(Tag.ContentDescription);
    return StringUtil.hasText(name) ? name : pr.getString(Tag.ContentLabel);
  }

  private static boolean notEmpty(Attributes attributes, int tag) {
    Sequence sequence = attributes.getSequence(tag);
    return sequence != null && !sequence.isEmpty();
  }

  private static MprViewGeometry readGeometry(Attributes pr) {
    String style = pr.getString(Tag.MultiPlanarReconstructionStyle, "PLANAR"); // NON-NLS
    if (!"PLANAR".equals(style)) { // NON-NLS
      throw new IllegalArgumentException("The reconstruction is not planar: " + style);
    }
    boolean slab = "SLAB".equals(pr.getString(Tag.MPRThicknessType)); // NON-NLS
    return new MprViewGeometry(
        readVector(pr, Tag.MPRTopLeftHandCorner),
        readVector(pr, Tag.MPRViewWidthDirection),
        readVector(pr, Tag.MPRViewHeightDirection),
        pr.getDouble(Tag.MPRViewWidth, 0),
        pr.getDouble(Tag.MPRViewHeight, 0),
        slab ? pr.getDouble(Tag.MPRSlabThickness, 0) : 0);
  }

  private static Vector3d readVector(Attributes pr, int tag) {
    double[] v = pr.getDoubles(tag);
    if (v == null || v.length != 3) {
      throw new IllegalArgumentException("The plane of the view is not defined");
    }
    return new Vector3d(v[0], v[1], v[2]);
  }

  private static VolumeInput readInput(Attributes pr, Attributes input) {
    String setUid = input.getString(Tag.VolumetricPresentationInputSetUID);
    Sequence sets = pr.getSequence(Tag.VolumetricPresentationInputSetSequence);
    Attributes set = null;
    if (sets != null) {
      for (Attributes item : sets) {
        if (setUid != null
            && setUid.equals(item.getString(Tag.VolumetricPresentationInputSetUID))) {
          set = item;
        }
      }
    }
    Sequence images = set == null ? null : set.getSequence(Tag.ReferencedImageSequence);
    if (images == null || images.isEmpty()) {
      throw new IllegalArgumentException("The presentation state names no image");
    }
    if (notEmpty(set, Tag.ReferencedSpatialRegistrationSequence)) {
      // Shown without its registration the volume would be at the wrong place
      throw new IllegalArgumentException("The volume needs a spatial registration");
    }
    List<Instance> instances = new ArrayList<>(images.size());
    for (Attributes image : images) {
      instances.add(
          new Instance(
              image.getString(Tag.ReferencedSOPClassUID),
              image.getString(Tag.ReferencedSOPInstanceUID),
              image.getInts(Tag.ReferencedFrameNumber)));
    }
    return new VolumeInput(seriesOf(pr, instances.getFirst().sopInstanceUID()), instances);
  }

  private static String seriesOf(Attributes pr, String sopInstanceUID) {
    Sequence series = pr.getSequence(Tag.ReferencedSeriesSequence);
    if (series == null) {
      return null;
    }
    for (Attributes item : series) {
      Sequence instances = item.getSequence(Tag.ReferencedInstanceSequence);
      if (instances != null) {
        for (Attributes instance : instances) {
          if (sopInstanceUID != null
              && sopInstanceUID.equals(instance.getString(Tag.ReferencedSOPInstanceUID))) {
            return item.getString(Tag.SeriesInstanceUID);
          }
        }
      }
    }
    return series.size() == 1 ? series.getFirst().getString(Tag.SeriesInstanceUID) : null;
  }

  private static Projection readProjection(Attributes input) {
    String method = input.getString(Tag.RenderingMethod);
    for (Projection projection : Projection.values()) {
      if (projection.name().equals(method)) {
        return projection;
      }
    }
    return Projection.MAXIMUM_IP;
  }

  private static Display readDisplay(Attributes pr, Attributes input, Set<Unapplied> unapplied) {
    double[] width = input.getDoubles(Tag.WindowWidth);
    double[] center = input.getDoubles(Tag.WindowCenter);
    boolean window = width != null && width.length > 0 && center != null && center.length > 0;
    if (!window && notEmpty(input, Tag.VOILUTSequence)) {
      unapplied.add(Unapplied.VOI_TABLE);
    }
    return new Display(
        window ? width[0] : null,
        window ? center[0] : null,
        window ? input.getString(Tag.VOILUTFunction) : null,
        "INVERSE".equals(pr.getString(Tag.PresentationLUTShape)), // NON-NLS
        readColors(pr, input, unapplied));
  }

  /**
   * The palette of the only component of a state in colors. Its identifier is the one of the
   * object: the same view always gives the same color map, and two views never share one.
   */
  private static ColorMap readColors(Attributes pr, Attributes input, Set<Unapplied> unapplied) {
    if (!TRUE_COLOR.equals(pr.getString(Tag.PixelPresentation))) {
      return null;
    }
    Sequence components = pr.getSequence(Tag.PresentationStateClassificationComponentSequence);
    if (components == null || components.size() != 1 || !readsOnly(components.getFirst(), input)) {
      unapplied.add(Unapplied.COLOR);
      return null;
    }
    Attributes component = components.getFirst();
    String function = component.getString(Tag.RGBLUTTransferFunction);
    if (EQUAL_RGB.equals(function)) {
      return null;
    }
    try {
      LookupTableCV table =
          TABLE.equals(function) ? PaletteColorUtils.getPaletteColorLookupTable(component) : null;
      if (table != null) {
        String uid = pr.getString(Tag.SOPInstanceUID);
        String name = nameOf(pr);
        ColorMap map =
            ColorMap.fromBgrTable(
                StringUtil.hasText(name) ? name : uid, toSrgb(table.getByteData(), pr));
        return map.toBuilder()
            .id("dicom." + uid) // NON-NLS
            .metadata(ColorMap.META_DICOM_UID, uid)
            .build();
      }
    } catch (IllegalArgumentException e) {
      LOGGER.warn("The palette of the presentation state cannot be read", e);
    }
    unapplied.add(Unapplied.COLOR);
    return null;
  }

  /** Whether a component gives its colors to that input and to nothing else. */
  private static boolean readsOnly(Attributes component, Attributes input) {
    Sequence inputs = component.getSequence(Tag.ComponentInputSequence);
    return ONE_TO_RGBA.equals(component.getString(Tag.ComponentType))
        && inputs != null
        && inputs.size() == 1
        && inputs.getFirst().getInt(Tag.VolumetricPresentationInputIndex, INPUT_NUMBER)
            == input.getInt(Tag.VolumetricPresentationInputNumber, INPUT_NUMBER);
  }

  /** The colors of the profile of the object in sRGB, which is what a color map holds. */
  private static byte[][] toSrgb(byte[][] bgr, Attributes pr) {
    // The label spares the rounding of a conversion between two versions of the sRGB profile
    IccProfile profile =
        SRGB.equals(pr.getString(Tag.ColorSpace))
            ? null
            : IccProfile.of(pr.getSafeBytes(Tag.ICCProfile)).orElse(null);
    if (profile == null || !profile.isRgb()) {
      return bgr;
    }
    ColorTransform transform = ColorManagement.to(profile, IccProfile.SRGB);
    if (transform.isIdentity()) {
      return bgr;
    }
    int entries = bgr[0].length;
    byte[] row = new byte[entries * 3];
    for (int i = 0; i < row.length; i++) {
      row[i] = bgr[i % 3][i / 3];
    }
    byte[] converted = new byte[row.length];
    transform.convertRow(row, converted, row.length);
    byte[][] srgb = new byte[3][entries];
    for (int i = 0; i < converted.length; i++) {
      srgb[i % 3][i / 3] = converted[i];
    }
    return srgb;
  }

  private static List<VolumetricAnnotation> readAnnotations(
      Attributes pr, Set<Unapplied> unapplied) {
    Sequence sequence = pr.getSequence(Tag.VolumetricAnnotationSequence);
    List<VolumetricAnnotation> annotations = new ArrayList<>();
    if (sequence == null) {
      return annotations;
    }
    for (Attributes item : sequence) {
      double[] data = item.getDoubles(Tag.GraphicData);
      Type type = typeOf(item.getString(Tag.GraphicType));
      if (type == Type.ELLIPSOID) {
        unapplied.add(Unapplied.ELLIPSOID);
      }
      if (type == null || data == null || data.length < type.minimumPoints() * 3) {
        LOGGER.warn("Annotation of a presentation state ignored: {}", type);
        continue;
      }
      List<Vector3d> points = new ArrayList<>(data.length / 3);
      for (int i = 0; i + 2 < data.length; i += 3) {
        points.add(new Vector3d(data[i], data[i + 1], data[i + 2]));
      }
      Attributes text = item.getNestedDataset(Tag.TextObjectSequence);
      annotations.add(
          new VolumetricAnnotation(
              type,
              points,
              text == null ? null : text.getString(Tag.UnformattedTextValue),
              !NO.equals(item.getString(Tag.AnnotationClipping))));
    }
    return annotations;
  }

  private static Type typeOf(String type) {
    for (Type t : Type.values()) {
      if (t.name().equals(type)) {
        return t;
      }
    }
    return null;
  }

  private static Payload readPayload(Attributes pr) {
    if (!PRIVATE_CREATOR.equals(pr.getString(PRIVATE_CREATOR_TAG))) {
      return Payload.NONE;
    }
    return new Payload(expand(pr, STATE_TAG), expand(pr, GRAPHICS_TAG));
  }

  private static byte[] compress(String text) throws IOException {
    java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
    try (java.util.zip.GZIPOutputStream gzip = new java.util.zip.GZIPOutputStream(out)) {
      gzip.write(text.getBytes(StandardCharsets.UTF_8));
    }
    return out.toByteArray();
  }

  private static String expand(Attributes pr, int tag) {
    byte[] bytes = pr.getSafeBytes(tag);
    if (bytes == null || bytes.length == 0) {
      return null;
    }
    try (java.util.zip.GZIPInputStream gzip =
        new java.util.zip.GZIPInputStream(new java.io.ByteArrayInputStream(bytes))) {
      byte[] text = gzip.readNBytes(MAX_PAYLOAD + 1);
      return text.length > MAX_PAYLOAD ? null : new String(text, StandardCharsets.UTF_8);
    } catch (IOException e) {
      LOGGER.warn("The private part of the presentation state cannot be read", e);
      return null;
    }
  }

  // ------------------------------------------------------------------------------- values

  /** A Content Label (CS): 16 characters among A to Z, 0 to 9, space and underscore. */
  static String codeString(String name) {
    String label =
        java.text.Normalizer.normalize(name == null ? "" : name, java.text.Normalizer.Form.NFD)
            .replaceAll("\\p{M}+", "")
            .toUpperCase(Locale.ROOT)
            .replaceAll("[^A-Z0-9_]+", "_")
            .replaceAll("^_+", "");
    label = label.length() > CODE_STRING_LENGTH ? label.substring(0, CODE_STRING_LENGTH) : label;
    label = label.replaceAll("_+$", ""); // NOSONAR 16 characters at most
    return label.isEmpty() ? "MPR" : label; // NON-NLS
  }

  private static String truncate(String text, int length) {
    return text == null || text.length() <= length ? text : text.substring(0, length);
  }
}
