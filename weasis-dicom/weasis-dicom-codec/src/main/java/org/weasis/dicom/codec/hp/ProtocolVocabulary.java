/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.codec.hp;

import jakarta.json.JsonArrayBuilder;
import jakarta.json.JsonObject;
import jakarta.json.JsonObjectBuilder;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.core.ui.editor.image.DefaultView2d.ZoomType;
import org.weasis.dicom.codec.hp.FeatureSelector.Extreme;
import org.weasis.dicom.codec.hp.FeatureSelector.Key;
import org.weasis.dicom.codec.hp.FeatureSelector.Usage;
import org.weasis.dicom.codec.hp.SeriesFeatures.Contrast;
import org.weasis.dicom.codec.hp.SeriesFeatures.CtKernel;
import org.weasis.dicom.codec.hp.SeriesFeatures.MrWeighting;
import org.weasis.dicom.codec.hp.SeriesFeatures.Orientation;
import org.weasis.dicom.codec.hp.SeriesFeatures.Role;
import org.weasis.dicom.codec.hp.SeriesFeatures.Temporal;
import org.weasis.dicom.codec.hp.WeasisExtensions.Dock;
import org.weasis.dicom.codec.hp.WeasisExtensions.ViewerType;
import org.weasis.dicom.ref.RegionGroup;

/**
 * What the author of a protocol can write in the {@code weasis} block of an entry: the features a
 * selector tests with the values each one takes, and the members of an image set, a display set and
 * its display. The lint reads the same tables, so what is listed here is what is checked.
 */
public final class ProtocolVocabulary {

  /** How a feature reads its value, which decides what a selector may say about it. */
  public enum Type {
    /** One name of a closed list. */
    ENUM,
    /** A text compared as a whole, upper case. */
    TEXT,
    /** Several texts, the selector matching when one of them does. */
    TOKENS,
    /** A number, for a {@code MIN} or {@code MAX} preference or an exact value. */
    NUMBER,
    /** {@code TRUE} or {@code FALSE}. */
    BOOLEAN;

    public String key() {
      return name().toLowerCase(Locale.ROOT);
    }
  }

  /**
   * A member of a JSON object of the block.
   *
   * @param type the JSON type, or the name of the list its value comes from
   * @param note what it does
   * @param values the accepted values when they are a closed list, else empty
   * @param reserved whether this version keeps the member without acting on it
   * @param open whether a plugin may add to the values
   */
  public record Member(
      String type, String note, List<String> values, boolean reserved, boolean open) {
    Member(String type, String note) {
      this(type, note, List.of(), false, false);
    }

    Member(String type, String note, List<String> values) {
      this(type, note, values, false, false);
    }

    static Member reserved(String type, String note) {
      return new Member(type, note, List.of(), true, false);
    }
  }

  /** The other spellings the reader takes for a value of a closed list. */
  private static final Map<String, List<String>> ALSO_READ =
      Map.of(
          "position", // NON-NLS
          List.of("start", "center", "centre", "end"), // NON-NLS
          "mode", // NON-NLS
          List.of("MAX", "MAXIMUM", "MIN", "MINIMUM")); // NON-NLS

  /** Whether the reader takes that value of a member although the list does not name it. */
  public static boolean alsoRead(String member, String value) {
    return ALSO_READ.getOrDefault(member, List.of()).stream().anyMatch(value::equalsIgnoreCase);
  }

  private static final String TEXT = "string"; // NON-NLS
  private static final String NUMBER = "number"; // NON-NLS
  private static final String BOOLEAN = "boolean"; // NON-NLS
  private static final String OBJECT = "object"; // NON-NLS
  private static final String IMAGE_SET = "image set number"; // NON-NLS

  public static final List<String> PLANES = List.of("AXIAL", "CORONAL", "SAGITTAL"); // NON-NLS
  public static final List<String> PROJECTION_MODES = List.of("MIP", "MINIP", "MEAN"); // NON-NLS
  public static final List<String> DERIVE_KINDS = List.of("mpr", "subtraction"); // NON-NLS
  public static final List<String> POSITIONS =
      List.of("first", "middle", "last", "auto", "interest"); // NON-NLS
  public static final List<String> LOADING_STRATEGIES =
      List.of("ALL", "PROTOCOL_THEN_REST", "PROTOCOL", "NONE"); // NON-NLS
  public static final List<String> LOADING_ORDERS =
      List.of("DISPLAY", "STEPS", "SERIES"); // NON-NLS

  /** The members of the {@code weasis} block. */
  public static final Map<String, Member> BLOCK = block();

  /** The members of one entry of {@code imageSets}. */
  public static final Map<String, Member> IMAGE_SET_MEMBERS = imageSet();

  /** The members of one selector. */
  public static final Map<String, Member> SELECTOR = selector();

  /** The members of one entry of {@code displaySets}. */
  public static final Map<String, Member> DISPLAY_SET = displaySet();

  /** The members of {@code display}. */
  public static final Map<String, Member> DISPLAY = display();

  public static final Map<String, Member> DERIVE = derive();
  public static final Map<String, Member> FUSION = fusion();
  public static final Map<String, Member> PROJECTION = projection();
  public static final Map<String, Member> MPR = mpr();
  public static final Map<String, Member> CELL = cell();
  public static final Map<String, Member> LOADING = loading();

  private ProtocolVocabulary() {}

  public static Type typeOf(Key feature) {
    return switch (feature) {
      case ROLE, ORIENTATION, CONTRAST, CONTRAST_PHASE, MR_WEIGHTING, CT_KERNEL_FAMILY, TEMPORAL ->
          Type.ENUM;
      case ANATOMY_GROUP, DESCRIPTION -> Type.TOKENS;
      case SLICE_THICKNESS, SPACING, INTEREST_COUNT, IMAGE_COUNT -> Type.NUMBER;
      case PET_ATTENUATION_CORRECTED, PET_SUV_CAPABLE, NM_ATTENUATION_CORRECTED, INTEREST, VOLUME ->
          Type.BOOLEAN;
      case MODALITY,
          SOP_CLASS,
          ANATOMY,
          LATERALITY,
          VIEW,
          CT_KERNEL,
          NM_IMAGE_TYPE,
          NM_EMISSION,
          FRAME_OF_REFERENCE ->
          Type.TEXT;
    };
  }

  /** The values a selector may name for a feature of a closed list, empty for an open one. */
  public static List<String> valuesOf(Key feature) {
    return switch (feature) {
      case ROLE -> names(Role.values());
      case ORIENTATION -> names(Orientation.values());
      case CONTRAST -> names(Contrast.Agent.values());
      case CONTRAST_PHASE -> names(Contrast.Phase.values());
      case MR_WEIGHTING -> names(MrWeighting.values());
      case CT_KERNEL_FAMILY -> names(CtKernel.Family.values());
      case TEMPORAL -> names(Temporal.values());
      case ANATOMY_GROUP -> names(RegionGroup.values());
      default -> typeOf(feature) == Type.BOOLEAN ? List.of("TRUE", "FALSE") : List.of(); // NON-NLS
    };
  }

  /** Whether the values of the feature are a closed list a selector must stay in. */
  public static boolean isClosed(Key feature) {
    return !valuesOf(feature).isEmpty();
  }

  static String noteOf(Key feature) {
    return switch (feature) {
      case MODALITY -> "Modality (0008,0060): CT, MR, MG, US...";
      case SOP_CLASS -> "SOP Class UID of the images";
      case ROLE -> "what the series is for, from Image Type and the SOP class";
      case ORIENTATION -> "the plane of the images, MIXED when they disagree";
      case ANATOMY -> "the coded region: a Body Part Examined term (CHEST) or <scheme>:<code>";
      case ANATOMY_GROUP -> "the region groups the region lies in";
      case LATERALITY -> "L, R or B";
      case VIEW -> "the view of a projection image: CC, MLO, PA, LL...";
      case CONTRAST -> "whether a contrast agent was given";
      case CONTRAST_PHASE -> "the phase after the injection, when known";
      case MR_WEIGHTING -> "the weighting of an MR series";
      case CT_KERNEL -> "Convolution Kernel (0018,1210) as the modality writes it";
      case CT_KERNEL_FAMILY -> "the family of the CT kernel";
      case SLICE_THICKNESS -> "Slice Thickness in mm";
      case SPACING -> "the distance between slices in mm";
      case PET_ATTENUATION_CORRECTED -> "whether a PET series is attenuation corrected";
      case PET_SUV_CAPABLE -> "whether SUV can be computed from a PET series";
      case NM_IMAGE_TYPE -> "Image Type value 3 of an NM series: STATIC, WHOLE BODY, TOMO...";
      case NM_EMISSION -> "Image Type value 4 of an NM series: EMISSION or TRANSMISSION";
      case NM_ATTENUATION_CORRECTED -> "whether an NM series is attenuation corrected";
      case TEMPORAL -> "a static stack, a dynamic acquisition or a cine";
      case FRAME_OF_REFERENCE -> "Frame of Reference UID";
      case DESCRIPTION -> "the words of the Series Description, upper case";
      case INTEREST -> "whether the series has images of interest (key objects, annotations)";
      case INTEREST_COUNT -> "the number of images of interest";
      case IMAGE_COUNT -> "the number of images";
      case VOLUME -> "whether the series is a volume a reformat can be built from";
    };
  }

  private static Map<String, Member> block() {
    Map<String, Member> m = new LinkedHashMap<>();
    m.put(
        "imageSets", // NON-NLS
        new Member(OBJECT, "the extension of each image set, by Image Set Number"));
    m.put(
        "displaySets", // NON-NLS
        new Member(OBJECT, "the extension of each display set, by Display Set Number"));
    m.put(
        "steps", // NON-NLS
        new Member(OBJECT, "the UI profile id of a reading step, by presentation group number"));
    m.put(
        "layouts", // NON-NLS
        new Member(
            OBJECT,
            "the grid of a reading step, by presentation group number, in place of the grid "
                + "derived from the number of cells: <rows>x<cols>, then _m<row>.<col>-<rows>x"
                + "<cols> per merged cell, _c<w>-<w>... the relative widths of the columns and "
                + "_r<w>-<w>... the relative heights of the rows (2x2_m1.1-2x1_c60-40); used when "
                + "the grid has a cell for every cell the step hangs"));
    m.put("uiProfile", new Member(TEXT, "the UI profile id of the protocol, from 'ui:profiles'"));
    m.put("loading", new Member(OBJECT, "the loading strategy of the protocol"));
    // read and written, but nothing hangs by them yet: told as such, so that an author does not
    // count on a masking that is not applied
    m.put("maskingProfile", Member.reserved(TEXT, "the masking profile applied when it hangs"));
    m.put("placement", Member.reserved(OBJECT, "the workspace tree the viewers open in"));
    m.put(
        WeasisExtensions.AUTOMATIC,
        new Member(
            BOOLEAN,
            "false for a protocol that waits to be asked for: it stays ranked and offered for "
                + "the studies it fits, and is not the one hung when a study opens"));
    return m;
  }

  private static Map<String, Member> imageSet() {
    Map<String, Member> m = new LinkedHashMap<>();
    m.put("label", new Member(TEXT, "the label the why panel shows"));
    m.put("selectors", new Member("array", "the feature selectors, filters and preferences"));
    m.put(
        "required", // NON-NLS
        new Member(BOOLEAN, "the protocol applies only to a study that fills this image set"));
    m.put(
        "sameAnatomy", // NON-NLS
        new Member(BOOLEAN, "a prior fills it only with series of the anatomy of the current"));
    return m;
  }

  private static Map<String, Member> selector() {
    Map<String, Member> m = new LinkedHashMap<>();
    m.put("feature", new Member(TEXT, "the feature tested", featureIds()));
    m.put(
        "usage", // NON-NLS
        new Member(
            TEXT,
            "MATCH keeps the series with one of the values, NO_MATCH drops them, PREFER ranks "
                + "them first without dropping the others",
            names(Usage.values())));
    m.put("values", new Member("array", "the values, upper case; none for a MIN or MAX rule"));
    m.put("weight", new Member(NUMBER, "the weight of a PREFER rule, 1 by default"));
    m.put(
        "prefer", // NON-NLS
        new Member(
            TEXT,
            "on a number feature, ranks first the series with the smallest or the largest value",
            names(Extreme.values())));
    return m;
  }

  private static Map<String, Member> displaySet() {
    Map<String, Member> m = new LinkedHashMap<>();
    m.put(
        "viewer", // NON-NLS
        new Member(
            TEXT, "the viewer of the cell, the one of the series when absent", viewerNames()));
    m.put("display", new Member(OBJECT, "the display state of the cell"));
    m.put(
        "repeat", // NON-NLS
        new Member(
            NUMBER,
            "one cell per series of the image set no cell of the step shows yet, up to that many "
                + "(0: no limit); the grid grows"));
    m.put(
        "remaining", // NON-NLS
        new Member(
            BOOLEAN,
            "with repeat, only the series no earlier step shows, continued over further steps"));
    m.put(
        "shared", // NON-NLS
        new Member(BOOLEAN, "shows the best series even when another cell of the step shows it"));
    m.put(
        "onlyWith", // NON-NLS
        new Member(IMAGE_SET, "the cell is left out when that image set resolves nothing"));
    m.put("derive", new Member(OBJECT, "a computed series shown instead of an acquired one"));
    m.put(
        "dock", // NON-NLS
        new Member(
            TEXT,
            "where the own viewer of an MPR, 3D, waveform or report cell opens",
            Arrays.stream(Dock.values()).map(Dock::key).toList()));
    m.put(
        "screen", new Member(TEXT, "the screen role the cell opens on, from 'workspace:screens'"));
    m.put("loading", new Member(OBJECT, "the loading strategy of the image set"));
    m.put(
        "cells", // NON-NLS
        new Member(
            "array", // NON-NLS
            "on a 2D cell, the non-image cells that take the grid cells after it"));
    return m;
  }

  private static Map<String, Member> display() {
    Map<String, Member> m = new LinkedHashMap<>();
    m.put("preset", new Member(TEXT, "a window preset id, from 'view2d:preset'"));
    m.put("colorMap", new Member(TEXT, "a color map id, from 'color:maps'"));
    m.put("lutShape", new Member(TEXT, "a LUT shape name"));
    m.put(
        "zoomMode", // NON-NLS
        new Member(
            TEXT,
            "how the image is scaled in the cell",
            Arrays.stream(ZoomType.values()).map(z -> z.name().toLowerCase(Locale.ROOT)).toList()));
    m.put(
        "synch", // NON-NLS
        new Member(TEXT, "the synchronization mode of the step, a mode of 'view2d:sync'"));
    m.put(
        "scaleGroup", // NON-NLS
        new Member(TEXT, "the cells of a step with the same name show the same physical scale"));
    m.put("position", new Member("string or number", "the image the cell starts on", POSITIONS));
    m.put(
        "cine", new Member(BOOLEAN, "starts playing the stack of the cell when its step is hung"));
    m.put(
        "phase", // NON-NLS
        new Member(
            "string or number",
            "the phase of a dynamic series the cell starts on: a number from 1 or a name; peak is"
                + " the phase the furthest from the baseline",
            WeasisExtensions.Display.PHASES));
    m.put("projection", new Member(OBJECT, "a slab projection shown instead of the images"));
    m.put("fusion", new Member(OBJECT, "a second series blended over the one of the cell"));
    m.put("measurementProfile", Member.reserved(TEXT, "a measurement profile id"));
    m.put("mpr", new Member(OBJECT, "on an MPR cell, the slab of its three planes"));
    m.put(
        "preset3d", // NON-NLS
        new Member(TEXT, "on a VOLUME_3D cell, a preset id from 'color:maps --volume'"));
    return m;
  }

  private static Map<String, Member> derive() {
    Map<String, Member> m = new LinkedHashMap<>();
    m.put("kind", new Member(TEXT, "the derivation", DERIVE_KINDS, false, true));
    m.put("imageSet", new Member(IMAGE_SET, "the series derived from, the cell's own if absent"));
    m.put("maskImageSet", new Member(IMAGE_SET, "the series a subtraction takes away"));
    m.put("factor", new Member(NUMBER, "the weight of the mask, 1 by default"));
    m.put("plane", new Member(TEXT, "the plane of a reformat", PLANES));
    m.put(
        "fallback", // NON-NLS
        new Member(BOOLEAN, "derive only when the image set of the cell resolves nothing"));
    return m;
  }

  private static Map<String, Member> fusion() {
    Map<String, Member> m = new LinkedHashMap<>();
    m.put("overlay", new Member(IMAGE_SET, "the series blended over the cell"));
    m.put("base", new Member(IMAGE_SET, "the image set of the cell itself, or absent"));
    m.put("colorMap", new Member(TEXT, "the color map id of the overlay, from 'color:maps'"));
    m.put("opacity", new Member(NUMBER, "the opacity of the overlay, 0 to 1"));
    return m;
  }

  private static Map<String, Member> projection() {
    Map<String, Member> m = new LinkedHashMap<>();
    m.put("mode", new Member(TEXT, "the projection", PROJECTION_MODES));
    m.put("thickness", new Member(NUMBER, "the slab thickness in mm"));
    return m;
  }

  private static Map<String, Member> mpr() {
    Map<String, Member> m = new LinkedHashMap<>();
    m.put("mode", new Member(TEXT, "the projection of the slab", PROJECTION_MODES));
    m.put("thickness", new Member(NUMBER, "the slab thickness in mm"));
    m.put(
        "planes", // NON-NLS
        new Member(
            "array", // NON-NLS
            "the first plane takes the large pane; the three planes are always shown",
            PLANES));
    return m;
  }

  private static Map<String, Member> cell() {
    Map<String, Member> m = new LinkedHashMap<>();
    m.put(
        "type", // NON-NLS
        new Member(
            TEXT,
            "what the cell shows: the attributes of the image, its histogram, the values along "
                + "the selected line, the ECG or the report of the study",
            List.of("INFO", "HISTOGRAM", "PROFILE", "WAVEFORM", "SR_TEXT"), // NON-NLS
            false,
            true));
    m.put(
        "follows", // NON-NLS
        new Member(NUMBER, "on a repeated display set, the image cell it follows; 1 by default"));
    return m;
  }

  private static Map<String, Member> loading() {
    Map<String, Member> m = new LinkedHashMap<>();
    m.put(
        "strategy", // NON-NLS
        new Member(
            TEXT,
            "on the protocol, which series of its studies are downloaded before they are shown, "
                + "in place of the strategy of a load that follows the protocols",
            LOADING_STRATEGIES));
    m.put("order", new Member(TEXT, "in which order", LOADING_ORDERS, true, false));
    m.put("sampling", Member.reserved(NUMBER, "one image out of n, 1 for all"));
    m.put(
        "skip", // NON-NLS
        new Member(
            BOOLEAN, "on a display set, its series are downloaded only when a cell shows them"));
    return m;
  }

  private static List<String> featureIds() {
    return Arrays.stream(Key.values()).map(Key::id).toList();
  }

  private static List<String> viewerNames() {
    return names(ViewerType.values());
  }

  private static List<String> names(Enum<?>[] values) {
    return Arrays.stream(values).map(Enum::name).toList();
  }

  /** The whole vocabulary, as {@code hp:vocabulary} answers it. */
  public static JsonObject toJson() {
    JsonArrayBuilder features = JsonUtil.createArrayBuilder();
    for (Key key : Key.values()) {
      JsonObjectBuilder f =
          JsonUtil.createObjectBuilder()
              .add("feature", key.id()) // NON-NLS
              .add("type", typeOf(key).key()) // NON-NLS
              .add("note", noteOf(key)); // NON-NLS
      List<String> values = valuesOf(key);
      if (!values.isEmpty()) {
        f.add("values", JsonUtil.createArrayBuilder(values)); // NON-NLS
      }
      features.add(f);
    }
    JsonObjectBuilder grids = JsonUtil.createObjectBuilder();
    for (int cells = 1; cells <= 12; cells++) {
      grids.add(String.valueOf(cells), HangingEngine.gridFor(cells));
    }
    return JsonUtil.createObjectBuilder()
        .add("schema", ProtocolJson.SCHEMA) // NON-NLS
        .add("features", features) // NON-NLS
        .add("selector", members(SELECTOR)) // NON-NLS
        .add("block", members(BLOCK)) // NON-NLS
        .add("imageSet", members(IMAGE_SET_MEMBERS)) // NON-NLS
        .add("displaySet", members(DISPLAY_SET)) // NON-NLS
        .add("display", members(DISPLAY)) // NON-NLS
        .add("derive", members(DERIVE)) // NON-NLS
        .add("fusion", members(FUSION)) // NON-NLS
        .add("projection", members(PROJECTION)) // NON-NLS
        .add("mpr", members(MPR)) // NON-NLS
        .add("cell", members(CELL)) // NON-NLS
        .add("loading", members(LOADING)) // NON-NLS
        .add("grids", grids) // NON-NLS
        .build();
  }

  private static JsonArrayBuilder members(Map<String, Member> members) {
    JsonArrayBuilder array = JsonUtil.createArrayBuilder();
    members.forEach(
        (key, member) -> {
          JsonObjectBuilder m =
              JsonUtil.createObjectBuilder()
                  .add("key", key) // NON-NLS
                  .add("type", member.type()) // NON-NLS
                  .add("note", member.note()); // NON-NLS
          if (!member.values().isEmpty()) {
            m.add("values", JsonUtil.createArrayBuilder(member.values())); // NON-NLS
          }
          if (member.reserved()) {
            m.add("reserved", true); // NON-NLS
          }
          array.add(m);
        });
    return array;
  }

  /** A text form: one line per feature and per member. */
  public static String text(JsonObject json) {
    StringBuilder out = new StringBuilder("features\n"); // NON-NLS
    for (JsonObject f : json.getJsonArray("features").getValuesAs(JsonObject.class)) { // NON-NLS
      out.append("  ")
          .append(f.getString("feature")) // NON-NLS
          .append(" (")
          .append(f.getString("type")) // NON-NLS
          .append(")");
      if (f.containsKey("values")) { // NON-NLS
        out.append(' ').append(JsonUtil.getStringList(f, "values")); // NON-NLS
      }
      out.append(": ").append(f.getString("note")).append('\n'); // NON-NLS
    }
    for (String section :
        List.of(
            "selector", // NON-NLS
            "block", // NON-NLS
            "imageSet", // NON-NLS
            "displaySet", // NON-NLS
            "display", // NON-NLS
            "derive", // NON-NLS
            "fusion", // NON-NLS
            "projection", // NON-NLS
            "mpr", // NON-NLS
            "cell", // NON-NLS
            "loading")) { // NON-NLS
      out.append(section).append('\n');
      for (JsonObject m : json.getJsonArray(section).getValuesAs(JsonObject.class)) {
        out.append("  ")
            .append(m.getString("key")) // NON-NLS
            .append(" (")
            .append(m.getString("type")) // NON-NLS
            .append(")");
        if (m.containsKey("values")) { // NON-NLS
          out.append(' ').append(JsonUtil.getStringList(m, "values")); // NON-NLS
        }
        out.append(": ").append(m.getString("note")); // NON-NLS
        if (m.getBoolean("reserved", false)) { // NON-NLS
          out.append(" (kept, not acted on by this version)");
        }
        out.append('\n');
      }
    }
    return out.toString().stripTrailing();
  }
}
