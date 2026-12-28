/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.api.media.data;

import java.awt.Color;
import java.lang.reflect.Array;
import java.text.DecimalFormat;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.TemporalAccessor;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.DoubleStream;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.Messages;
import org.weasis.core.util.StringUtil;
import org.weasis.launcher.UiOrientation;

/**
 * Common DICOM tags used by the application. The role of these tags is to provide a high level
 * accessibility of common tags (DICOM and non DICOM).
 */
public class TagW {
  private static final Logger LOGGER = LoggerFactory.getLogger(TagW.class);

  private static final AtomicInteger idCounter = new AtomicInteger(Integer.MAX_VALUE);

  protected static final Map<String, TagW> tags = Collections.synchronizedMap(new HashMap<>());

  public static final String NO_VALUE = "UNKNOWN";

  public enum TagType {
    // Period is 3 digits followed by one of the characters 'D' (Day),'W' (Week), 'M' (Month) or 'Y'
    // (Year)

    STRING(String.class),
    TEXT(String.class),
    URI(String.class),
    DATE(LocalDate.class),
    DATETIME(LocalDateTime.class),
    TIME(LocalTime.class),
    BOOLEAN(Boolean.class),
    BYTE(Byte.class),
    INTEGER(Integer.class),
    FLOAT(Float.class),
    DOUBLE(Double.class),
    COLOR(Color.class),
    THUMBNAIL(Thumbnailable.class),
    LIST(List.class),
    OBJECT(Object.class),
    DICOM_DATE(LocalDate.class),
    DICOM_DATETIME(LocalDateTime.class),
    DICOM_TIME(LocalTime.class),
    DICOM_PERIOD(String.class),
    DICOM_PERSON_NAME(String.class),
    DICOM_SEQUENCE(Object.class),
    DICOM_SEX(String.class);

    private final Class<?> clazz;

    TagType(Class<?> clazz) {
      this.clazz = clazz;
    }

    public Class<?> getClazz() {
      return clazz;
    }

    public boolean isInstanceOf(Object value) {
      if (value == null) {
        return true;
      }
      return clazz.isAssignableFrom(value.getClass());
    }
  }

  public static final TagW UnknownTag =
      new TagW(0, "UnknownTag", "Unknown Tag", TagType.STRING); // NON-NLS

  public static final TagW Group =
      new TagW("Group", Messages.getString("TagW.group"), TagType.STRING); // NON-NLS
  // Pseudo unique identifier: as PatientID is not a unique identifier for the patient outside an
  // institution, PatientPseudoUID tend to be unique (PatientID, PatientName and PatientBirthDate
  // can be used simultaneously to enforce the unique behavior)
  public static final TagW PatientPseudoUID =
      new TagW("PatientPseudoUID", Messages.getString("TagElement.pat_uid"), TagType.STRING);
  public static final TagW SeriesLoading =
      new TagW("SeriesLoading", Messages.getString("TagElement.laod"), TagType.INTEGER);
  public static final TagW Thumbnail =
      new TagW("Thumbnail", Messages.getString("TagElement.thumb"), TagType.THUMBNAIL); // NON-NLS
  public static final TagW ThumbnailPath = new TagW("ThumbnailPath", TagType.STRING);
  public static final TagW ExplorerModel =
      new TagW("ExplorerModel", Messages.getString("TagElement.exp_model"), TagType.OBJECT);
  public static final TagW PresentationModel = new TagW("PresentationModel", TagType.OBJECT);
  public static final TagW PresentationModelBinary =
      new TagW("PresentationModelBinary", TagType.BYTE);

  /**
   * @deprecated use {@link #PresentationModelBinary}.
   */
  @Deprecated(since = "4.8.0", forRemoval = true)
  public static final TagW PresentationModelBirary = PresentationModelBinary;

  public static final TagW SplitSeriesNumber =
      new TagW("SplitSeriesNumber", Messages.getString("TagElement.split_no"), TagType.INTEGER);
  public static final TagW SeriesSelected =
      new TagW("SeriesSelected", Messages.getString("TagElement.select"), TagType.BOOLEAN);
  public static final TagW SeriesOpen =
      new TagW("SeriesOpen", Messages.common("open"), TagType.BOOLEAN);
  public static final TagW SeriesFocused = new TagW("SeriesFocused", TagType.BOOLEAN);
  public static final TagW ImageWidth =
      new TagW("ImageWidth", Messages.getString("TagElement.img_w"), TagType.INTEGER);
  public static final TagW ImageHeight =
      new TagW("ImageHeight", Messages.getString("TagElement.img_h"), TagType.INTEGER);
  public static final TagW ImageDepth =
      new TagW("ImageDepth", Messages.getString("TagElement.img_d"), TagType.INTEGER);
  public static final TagW ImageOrientationPlane =
      new TagW("ImageOrientationPlane", Messages.getString("TagElement.img_or"), TagType.STRING);
  public static final TagW ImageBitsPerPixel =
      new TagW("ImageBitsPerPixel", Messages.getString("TagElement.img_bpp"), TagType.INTEGER);
  public static final TagW ImageCache = new TagW("ImageCache", TagType.BOOLEAN);
  public static final TagW ShutterFinalShape = new TagW("ShutterFinalShape", TagType.OBJECT);

  /** Holds the redaction mask; value is an {@code org.weasis.dicom.codec.Redaction.Mask}. */
  public static final TagW RedactionMask = new TagW("RedactionMask", TagType.OBJECT);

  /**
   * Holds the review a person made of the pixels; value is an {@code
   * org.weasis.dicom.codec.PixelAttestation}.
   */
  public static final TagW PixelAttestation = new TagW("PixelAttestation", TagType.OBJECT);

  public static final TagW ShutterRGBColor = new TagW("ShutterRGBColor", TagType.COLOR);
  public static final TagW ShutterPSValue = new TagW("ShutterPSValue", TagType.INTEGER);
  public static final TagW ImageDescriptor = new TagW("ImageDescriptor", TagType.OBJECT);
  public static final TagW ObjectToSave = new TagW("ObjectToSave", TagType.BOOLEAN);
  public static final TagW stepNDimensions = new TagW("StepNDimension", TagType.INTEGER);

  public static final TagW WadoCompressionRate = new TagW("WadoCompressionRate", TagType.INTEGER);
  public static final TagW WadoTransferSyntaxUID =
      new TagW("WadoTransferSyntaxUID", TagType.STRING);
  public static final TagW DirectDownloadFile = new TagW("DirectDownloadFile", TagType.STRING);
  public static final TagW DirectDownloadThumbnail =
      new TagW("DirectDownloadThumbnail", TagType.STRING);
  public static final TagW ReadFromDicomdir = new TagW("ReadFromDicomdir", TagType.BOOLEAN);

  public static final TagW WadoParameters = new TagW("WadoParameters", TagType.OBJECT);

  /** The DICOMweb server a study was loaded from (explorer {@code DicomWebOrigin}). */
  public static final TagW DicomWebOrigin = new TagW("DicomWebOrigin", TagType.OBJECT);

  public static final TagW WadoInstanceReferenceList =
      new TagW("WadoInstanceReferenceList", TagType.LIST);
  public static final TagW DicomSpecialElementList =
      new TagW("DicomSpecialElementList", TagType.LIST);
  public static final TagW SlicePosition = new TagW("SlicePosition", TagType.DOUBLE);

  /** Short label of a series Weasis derived in this session ({@code SUB}, {@code MIP}). */
  public static final TagW Derivation = new TagW("Derivation", TagType.STRING);

  /**
   * The {@link org.weasis.core.api.provenance.Provenance} of a series Weasis computed (MPR, MIP,
   * subtraction, curved reformat).
   */
  public static final TagW Provenance = new TagW("Provenance", TagType.OBJECT); // NON-NLS

  public static final TagW SuvFactor = new TagW("SUVFactor", TagType.DOUBLE);

  /**
   * Pixel value that a percent color map takes as 100 %, e.g. the prescribed dose of a dose grid.
   */
  public static final TagW PercentReference = new TagW("PercentReference", TagType.DOUBLE);

  public static final TagW RootElement = new TagW("RootElement", TagType.STRING);
  public static final TagW FilePath = new TagW("FilePath", TagType.STRING);
  public static final TagW FileName = new TagW("FileName", TagType.STRING);
  public static final TagW CurrentFolder =
      new TagW("CurrentFolder", Messages.getString("TagElement.cur_dir"), TagType.STRING);
  public static final TagW Checked = new TagW("Checked", TagType.BOOLEAN); // NON-NLS

  /** DICOM common tags */
  public static final TagW SubseriesInstanceUID = new TagW("SubseriesInstanceUID", TagType.STRING);

  // Only a single Item shall be included in this sequence
  public static final TagW PRLUTsExplanation = new TagW("PRLUTsExplanation", TagType.STRING);
  public static final TagW PrDicomObject = new TagW("PrDicomObject", TagType.OBJECT);

  /**
   * ICC profile describing the colors of the pixels; value is an {@code
   * org.weasis.core.api.image.color.IccProfile}. Absent means sRGB.
   */
  public static final TagW IccProfile = new TagW("IccProfile", TagType.OBJECT);

  public static final TagW MonoChrome = new TagW("MonoChrome", TagType.BOOLEAN);

  public static TagW AnatomicRegion = new TagW("AnatomicRegion", TagType.OBJECT);

  // Date and Time
  public static final TagW Timezone = new TagW("Timezone", TagType.OBJECT); // NON-NLS

  /** Basic EXIF tags: https://www.media.mit.edu/pia/Research/deepview/exif.html */
  public static final TagW ExifImageDescription = new TagW("ExifImageDescription", TagType.STRING);

  public static final TagW ExifMake = new TagW("ExifMake", TagType.STRING);
  public static final TagW ExifModel = new TagW("ExifModel", TagType.STRING);
  public static final TagW ExifOrientation = new TagW("ExifOrientation", TagType.STRING);
  public static final TagW ExifXResolution = new TagW("ExifXResolution", TagType.STRING);
  public static final TagW ExifYResolution = new TagW("ExifYResolution", TagType.STRING);
  public static final TagW ExifResolutionUnit = new TagW("ExifResolutionUnit", TagType.STRING);
  public static final TagW ExifSoftware = new TagW("ExifSoftware", TagType.STRING);
  public static final TagW ExifDateTime = new TagW("ExifDateTime", TagType.STRING);
  public static final TagW ExifCopyright = new TagW("ExifCopyright", TagType.STRING);

  /** Display duration of one frame of an animated image (GIF, APNG), in milliseconds. */
  public static final TagW FrameDuration = new TagW("AnimationFrameDuration", TagType.DOUBLE);

  /** Playback rate of an animated image (GIF, APNG), in frames per second. */
  public static final TagW FrameRate = new TagW("AnimationFrameRate", TagType.DOUBLE);

  static {
    addTag(ImageBitsPerPixel);
    addTag(ImageCache);
    addTag(ImageDepth);
    addTag(ImageHeight);
    addTag(ImageOrientationPlane);
    addTag(ImageWidth);
    addTag(SeriesFocused);
    addTag(SeriesLoading);
    addTag(SeriesOpen);
    addTag(SeriesSelected);
    addTag(SlicePosition);
    addTag(Derivation);
    addTag(Provenance);
    addTag(SuvFactor);
    addTag(PercentReference);
    addTag(DirectDownloadFile);
    addTag(DirectDownloadThumbnail);
    addTag(RootElement);
    addTag(FileName);
    addTag(FilePath);
    addTag(CurrentFolder);
    addTag(FrameDuration);
    addTag(FrameRate);

    // DICOM
    addTag(PatientPseudoUID);
    addTag(SubseriesInstanceUID);
    addTag(PRLUTsExplanation);
    addTag(PrDicomObject);
    addTag(MonoChrome);
    addTag(AnatomicRegion);
  }

  protected final int id;
  protected final String keyword;
  protected final String displayedName;
  protected final TagType type;
  protected TagCategory category;
  protected final int vmMin;
  protected final int vmMax;
  protected final transient Object defaultValue;

  public TagW(
      int id,
      String keyword,
      String displayedName,
      TagType type,
      int vmMin,
      int vmMax,
      Object defaultValue) {
    this.id = id;
    this.keyword = keyword;
    this.displayedName = displayedName;
    this.type = type == null ? TagType.STRING : type;
    this.category = TagCategory.OTHER;
    this.defaultValue = defaultValue;
    this.vmMax = Math.max(vmMax, 1);
    this.vmMin = Math.max(vmMin, 1);

    if (!isTypeCompliant(defaultValue)) {
      throw new IllegalArgumentException("defaultValue is not compliant to the tag type");
    }
  }

  public TagW(int id, String keyword, TagType type, int vmMin, int vmMax) {
    this(id, keyword, null, type, vmMin, vmMax, null);
  }

  public TagW(int id, String keyword, String displayedName, TagType type) {
    this(id, keyword, displayedName, type, 1, 1, null);
  }

  public TagW(int id, String keyword, TagType type) {
    this(id, keyword, null, type, 1, 1, null);
  }

  public TagW(String name, TagType type, int vmMin, int vmMax) {
    this(idCounter.getAndDecrement(), name, null, type, vmMin, vmMax, null);
  }

  public TagW(String keyword, String displayedName, TagType type) {
    this(idCounter.getAndDecrement(), keyword, displayedName, type, 1, 1, null);
  }

  public TagW(String keyword, TagType type) {
    this(idCounter.getAndDecrement(), keyword, null, type);
  }

  public int getId() {
    return id;
  }

  public String getKeyword() {
    return keyword;
  }

  public String getDisplayedName() {
    if (displayedName == null) {
      return StringUtil.splitCamelCaseString(getKeyword());
    }
    return displayedName;
  }

  public TagType getType() {
    return type;
  }

  public int getValueMultiplicity() {
    return vmMax;
  }

  public boolean isTypeCompliant(Object value) {
    if (value == null) {
      return true;
    }
    Object clazz;
    if (value.getClass().isArray()) {
      if (vmMax == 1) {
        return false;
      }
      clazz = value.getClass().getComponentType();

      // Check the number of values
      int vmValue = Array.getLength(value);
      if (vmMax != Integer.MAX_VALUE && vmMax != vmValue) {
        return false;
      } else {
        // Fix in case of array type
        return type.getClazz().isAssignableFrom((Class<?>) clazz);
      }
    } else {
      clazz = value;
    }

    return type.isInstanceOf(clazz);
  }

  public static int getValueMultiplicity(Object value) {
    if (value == null) {
      return 0;
    }

    if (value.getClass().isArray()) {
      return Array.getLength(value);
    }
    return 1;
  }

  public static Object getValueFromIndex(Object value, int index) {
    if (value == null || !value.getClass().isArray()) {
      return value;
    }

    if (index >= 0 && index < Array.getLength(value)) {
      return Array.get(value, index);
    }
    return null;
  }

  @Override
  public String toString() {
    return getDisplayedName();
  }

  @Override
  public boolean equals(Object obj) {
    if (this == obj) {
      return true;
    }
    if (obj == null) {
      return false;
    }
    if (getClass() != obj.getClass()) {
      return false;
    }
    TagW other = (TagW) obj;
    if (id != other.id) {
      return false;
    }
    if (keyword == null) {
      return other.keyword == null;
    } else return keyword.equals(other.keyword);
  }

  @Override
  public int hashCode() {
    final int prime = 31;
    int result = 1;
    result = prime * result + id;
    result = prime * result + ((keyword == null) ? 0 : keyword.hashCode());
    return result;
  }

  public void readValue(Object data, Taggable taggable) {
    taggable.setTagNoNull(this, getValue(data));
  }

  public Object getValue(Object data) {
    if (data instanceof AttributeSource source) {
      return getValue(source);
    }
    return null;
  }

  protected Object getValue(AttributeSource source) {
    Object value;
    if (isStringFamilyType()) {
      value =
          vmMax > 1
              ? TagUtil.getStringArrayTagAttribute(source, keyword, (String[]) defaultValue)
              : TagUtil.getTagAttribute(source, keyword, (String) defaultValue);
    } else if (TagType.DATE.equals(type)
        || TagType.TIME.equals(type)
        || TagType.DATETIME.equals(type)) {
      value =
          vmMax > 1
              ? TagUtil.getDatesFromElement(
                  source, keyword, type, (TemporalAccessor[]) defaultValue)
              : TagUtil.getDateFromElement(source, keyword, type, (TemporalAccessor) defaultValue);
    } else if (TagType.INTEGER.equals(type)) {
      value =
          vmMax > 1
              ? TagUtil.getIntArrayTagAttribute(source, keyword, (int[]) defaultValue)
              : TagUtil.getIntegerTagAttribute(source, keyword, (Integer) defaultValue);
    } else if (TagType.FLOAT.equals(type)) {
      value =
          vmMax > 1
              ? TagUtil.getFloatArrayTagAttribute(source, keyword, (float[]) defaultValue)
              : TagUtil.getFloatTagAttribute(source, keyword, (Float) defaultValue);
    } else if (TagType.DOUBLE.equals(type)) {
      value =
          vmMax > 1
              ? TagUtil.getDoubleArrayTagAttribute(source, keyword, (double[]) defaultValue)
              : TagUtil.getDoubleTagAttribute(source, keyword, (Double) defaultValue);
    } else {
      value =
          vmMax > 1
              ? TagUtil.getStringArrayTagAttribute(source, keyword, (String[]) defaultValue)
              : TagUtil.getTagAttribute(source, keyword, (String) defaultValue);
    }
    return value;
  }

  public boolean isStringFamilyType() {
    return TagType.STRING.equals(type) || TagType.TEXT.equals(type) || TagType.URI.equals(type);
  }

  /**
   * What kind of information this tag carries; {@link TagCategory#OTHER} by default. The action to
   * take is decided by the {@link MaskingProfile} in force, not here, so several profiles can be
   * active at once on different threads.
   */
  public synchronized TagCategory getCategory() {
    return category;
  }

  public synchronized void setCategory(TagCategory category) {
    this.category = category == null ? TagCategory.OTHER : category;
  }

  /** Keys by which a masking configuration may name this tag, see {@link MaskingModel}. */
  public List<String> maskingKeys() {
    return keyword == null ? List.of() : List.of(MaskingModel.INTERNAL_PREFIX + keyword);
  }

  public String addGMTOffset(String format, TagReadable readable) {
    if (TagType.DICOM_TIME.equals(type)) {
      TimeZone timeZone = TagW.getTagValue(readable, TagW.Timezone, TimeZone.class);
      if (timeZone != null) {
        String offset = timeZone.getDisplayName(true, TimeZone.SHORT);
        if (StringUtil.hasText(format)) {
          return format + " " + offset;
        } else {
          return "$V " + offset; // NON-NLS
        }
      }
    }
    return format;
  }

  public String getFormattedTagValue(Object value, String format) {
    return getFormattedText(value, format);
  }

  protected static String getFormattedText(Object value, String format) {
    if (value == null) {
      return StringUtil.EMPTY_STRING;
    }

    String str;

    if (value instanceof String val) {
      str = val;
    } else if (value instanceof String[] stringArray) {
      str = String.join("\\", stringArray);
    } else if (value instanceof TemporalAccessor temporalAccessor) {
      str = TagUtil.formatDateTime(temporalAccessor);
    } else if (value instanceof TemporalAccessor[] temporalArray) {
      str = Stream.of(temporalArray).map(TagUtil::formatDateTime).collect(Collectors.joining(", "));
    } else if (value instanceof float[] floats) {
      str =
          IntStream.range(0, floats.length)
              .mapToObj(i -> String.valueOf(floats[i]))
              .collect(Collectors.joining(", "));
    } else if (value instanceof double[] doubles) {
      str = DoubleStream.of(doubles).mapToObj(String::valueOf).collect(Collectors.joining(", "));
    } else if (value instanceof int[] ints) {
      str = IntStream.of(ints).mapToObj(String::valueOf).collect(Collectors.joining(", "));
    } else {
      str = value.toString();
    }

    if (StringUtil.hasText(format) && !"$V".equals(format.trim())) {
      return formatValue(str, value instanceof Float || value instanceof Double, format);
    }

    return str == null ? StringUtil.EMPTY_STRING : str;
  }

  protected static String formatValue(String value, boolean decimal, String format) {
    String str = value;
    int index = format.indexOf("$V");
    int fmLength = 2;
    if (index != -1) {
      boolean suffix = format.length() > index + fmLength;
      // If the value ($V) is followed by ':' that means a number formatter is used
      if (suffix && format.charAt(index + fmLength) == ':') {
        fmLength++;
        if (format.charAt(index + fmLength) == 'f' && decimal) { // NON-NLS
          fmLength++;
          String pattern = getPattern(index + fmLength, format);
          if (pattern != null) {
            fmLength += pattern.length() + 2;
            try {
              str = new DecimalFormat(pattern).format(Double.parseDouble(str));
            } catch (NumberFormatException e) {
              LOGGER.warn("Cannot apply pattern to decimal value", e);
            }
          }
        } else if (format.charAt(index + fmLength) == 'l') { // NON-NLS
          fmLength++;
          String pattern = getPattern(index + fmLength, format);
          if (pattern != null) {
            fmLength += pattern.length() + 2;
            try {
              int limit = Integer.parseInt(pattern);
              int size = str.length();
              if (size > limit) {
                str = str.substring(0, limit) + "...";
              }
            } catch (NumberFormatException e) {
              LOGGER.warn("Cannot apply pattern to decimal value", e);
            }
          }
        }
      }
      if (index > 0 || format.length() > index + fmLength) {
        str = UiOrientation.isolate(str);
      }
      str = format.substring(0, index) + str;
      if (format.length() > index + fmLength) {
        str += format.substring(index + fmLength);
      }
    }
    return str;
  }

  private static String getPattern(int startIndex, String format) {
    int beginIndex = format.indexOf('$', startIndex);
    int endIndex = format.indexOf('$', startIndex + 2);
    if (beginIndex == -1 || endIndex == -1) {
      return null;
    }
    return format.substring(beginIndex + 1, endIndex);
  }

  public static void addTag(TagW tag) {
    if (tag != null) {
      tags.put(tag.getKeyword(), tag);
    }
  }

  public static TagW get(String keyword) {
    return tags.get(keyword);
  }

  public static <T> T getTagValue(TagReadable taggable, TagW tag, Class<T> type) {
    if (taggable != null && tag != null) {
      try {
        return type.cast(taggable.getTagValue(tag));
      } catch (ClassCastException e) {
        LOGGER.error("Cannot cast the value of \"{}\" into {}", tag.getKeyword(), type, e);
      }
    }
    return null;
  }
}
