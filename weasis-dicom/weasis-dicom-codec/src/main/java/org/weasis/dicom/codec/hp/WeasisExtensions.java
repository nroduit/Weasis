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

import jakarta.json.JsonArray;
import jakarta.json.JsonArrayBuilder;
import jakarta.json.JsonNumber;
import jakarta.json.JsonObject;
import jakarta.json.JsonObjectBuilder;
import jakarta.json.JsonString;
import jakarta.json.JsonValue;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.weasis.core.api.util.JsonUtil;

/**
 * What a Weasis protocol says beyond the DICOM Hanging Protocol IOD: display state by reference to
 * the registries (preset, color map, measurement profile ids, never copied values), the viewer type
 * and the non-image cells of a display set, the workspace placement, the masking profile, the
 * loading strategy and the UI profile. Members this version does not know are kept in {@link
 * #extra} and written back unchanged, so an older Weasis never loses what a newer one wrote.
 *
 * @param imageSets the extension of each image set, by Image Set Number
 * @param displaySets the extension of each display set, by Display Set Number
 * @param steps the UI profile of each presentation group (a reading step), by group number
 * @param placement the workspace node tree the display sets live in, in the form of the workspace
 *     snapshot; null when the protocol lets the engine place the viewers
 * @param maskingProfile the identity masking profile applied when the protocol hangs
 * @param loading the loading strategy of the protocol, overridden per image set
 * @param uiProfile the UI profile of the protocol
 * @param extra members of the {@code weasis} block this version does not read
 * @param layouts the grid of a presentation group (a reading step), by group number: a grid id such
 *     as {@code 1x4} or {@code 2x2_m1.1-2x1_c60-40} ({@code ComponentGrid}), in place of the grid
 *     the engine derives from the number of cells
 * @param automatic false when the protocol waits to be asked for: it stays a candidate, ranked and
 *     offered for the studies it fits, and is not the protocol hung when a study opens
 */
public record WeasisExtensions(
    Map<Integer, ImageSet> imageSets,
    Map<Integer, DisplaySet> displaySets,
    Map<Integer, String> steps,
    JsonObject placement,
    String maskingProfile,
    Loading loading,
    String uiProfile,
    JsonObject extra,
    Map<Integer, String> layouts,
    boolean automatic) {

  /** The member of the {@code weasis} block that is false for {@link #automatic}. */
  public static final String AUTOMATIC = "automatic"; // NON-NLS

  public static final WeasisExtensions NONE =
      new WeasisExtensions(
          Map.of(), Map.of(), Map.of(), null, null, null, null, JsonValue.EMPTY_JSON_OBJECT);

  private static final Set<String> KNOWN =
      Set.of(
          "imageSets", // NON-NLS
          "displaySets", // NON-NLS
          "steps", // NON-NLS
          "placement", // NON-NLS
          "maskingProfile", // NON-NLS
          "loading", // NON-NLS
          "uiProfile", // NON-NLS
          "layouts", // NON-NLS
          AUTOMATIC);

  /** Extensions of a protocol that applies automatically. */
  public WeasisExtensions(
      Map<Integer, ImageSet> imageSets,
      Map<Integer, DisplaySet> displaySets,
      Map<Integer, String> steps,
      JsonObject placement,
      String maskingProfile,
      Loading loading,
      String uiProfile,
      JsonObject extra,
      Map<Integer, String> layouts) {
    this(
        imageSets,
        displaySets,
        steps,
        placement,
        maskingProfile,
        loading,
        uiProfile,
        extra,
        layouts,
        true);
  }

  /** Extensions without a grid of their own for any step. */
  public WeasisExtensions(
      Map<Integer, ImageSet> imageSets,
      Map<Integer, DisplaySet> displaySets,
      Map<Integer, String> steps,
      JsonObject placement,
      String maskingProfile,
      Loading loading,
      String uiProfile,
      JsonObject extra) {
    this(
        imageSets,
        displaySets,
        steps,
        placement,
        maskingProfile,
        loading,
        uiProfile,
        extra,
        Map.of());
  }

  public WeasisExtensions {
    layouts = layouts == null ? Map.of() : Map.copyOf(layouts);
    imageSets = imageSets == null ? Map.of() : Map.copyOf(imageSets);
    displaySets = displaySets == null ? Map.of() : Map.copyOf(displaySets);
    steps = steps == null ? Map.of() : Map.copyOf(steps);
  }

  /** These extensions with another UI profile for the whole protocol. */
  public WeasisExtensions withUiProfile(String profileId) {
    return new WeasisExtensions(
        imageSets,
        displaySets,
        steps,
        placement,
        maskingProfile,
        loading,
        profileId,
        extra,
        layouts,
        automatic);
  }

  /** These extensions for a protocol that applies automatically, or waits to be asked for. */
  public WeasisExtensions withAutomatic(boolean applied) {
    return applied == automatic
        ? this
        : new WeasisExtensions(
            imageSets,
            displaySets,
            steps,
            placement,
            maskingProfile,
            loading,
            uiProfile,
            extra,
            layouts,
            applied);
  }

  /** These extensions with other image sets, the rest kept as it is. */
  public WeasisExtensions withImageSets(Map<Integer, ImageSet> sets) {
    return new WeasisExtensions(
        sets,
        displaySets,
        steps,
        placement,
        maskingProfile,
        loading,
        uiProfile,
        extra,
        layouts,
        automatic);
  }

  /**
   * The UI profile of a reading step: the one named for its presentation group, else the
   * protocol's.
   */
  public Optional<String> uiProfileOf(int presentationGroup) {
    return Optional.ofNullable(steps.getOrDefault(presentationGroup, uiProfile));
  }

  /**
   * The extension of one image set: selectors on the normalized series features next to the DICOM
   * selectors on raw attributes, filters and weighted preferences alike.
   *
   * @param label a label for the why panel, null for the DICOM label
   * @param selectors the feature selectors, in order
   * @param required whether the protocol applies only to a study that fills this image set, which
   *     is how a protocol asks for two kinds of series at once (a SPECT and a CT)
   * @param sameAnatomy whether a prior study fills this image set only with series of the anatomy
   *     of the current study (the same region, or a region of the same group); a series or a
   *     current study without known anatomy is not excluded
   */
  public record ImageSet(
      String label, List<FeatureSelector> selectors, boolean required, boolean sameAnatomy) {
    public ImageSet {
      selectors = selectors == null ? List.of() : List.copyOf(selectors);
    }

    /** An image set that takes its priors whatever their anatomy. */
    public ImageSet(String label, List<FeatureSelector> selectors, boolean required) {
      this(label, selectors, required, false);
    }

    /** An image set the protocol does not require. */
    public ImageSet(String label, List<FeatureSelector> selectors) {
      this(label, selectors, false);
    }
  }

  /** How a series is viewed: 2D, MPR, 3D, curved MPR, waveform, SR, audio, video, document. */
  public enum ViewerType {
    VIEWER_2D,
    MPR,
    VOLUME_3D,
    CURVED_MPR,
    WAVEFORM,
    SR,
    AUDIO,
    VIDEO,
    DOCUMENT
  }

  /**
   * Where the own viewer of a display set opens: a tab of the window of the step, a split of that
   * window on a side of its 2D viewer, or a viewer window of its own, on the screen the display set
   * names or else on another screen than the main window.
   */
  public enum Dock {
    TAB,
    RIGHT,
    BOTTOM,
    LEFT,
    TOP,
    WINDOW;

    /** The key of the protocol JSON. */
    public String key() {
      return name().toLowerCase(Locale.ROOT);
    }

    /**
     * @throws IllegalArgumentException when the key names no dock
     */
    public static Dock parse(String key) {
      for (Dock dock : values()) {
        if (dock.key().equalsIgnoreCase(key)) {
          return dock;
        }
      }
      throw new IllegalArgumentException(
          "Unknown dock '" + key + "', one of tab, right, bottom, left, top, window"); // NON-NLS
    }

    public boolean isSplit() {
      return this == RIGHT || this == BOTTOM || this == LEFT || this == TOP;
    }
  }

  /**
   * The extension of one display set.
   *
   * @param viewerType the viewer, null for the default of the series
   * @param display the display state by reference
   * @param cells the non-image cells that follow the image cell
   * @param loading the loading strategy of the image set, overriding the protocol's
   * @param repeat when set, the display set is repeated for every series of its image set that no
   *     cell of the step shows yet, up to that many cells ({@code 0}: no limit); the grid grows
   *     with the cells. One cell per series, the Weasis way of hanging a study whose series are all
   *     to be seen (radiographs, cine runs, ultrasound clips)
   */
  /**
   * @param screen the role of the screen the display set opens on ({@code viewer-2}, {@code
   *     color}...), null for the screen of the step; a role no monitor fills folds the display set
   *     into the main window
   */
  /**
   * @param derive when set, the cell shows a series derived from the one its image set gives and
   *     the series of another image set, instead of the acquired one
   */
  /**
   * @param onlyWith the Image Set Number the cell depends on: the display set is left out of its
   *     step when that image set resolves nothing, whatever the partial data handling, so a
   *     comparison step (current beside prior) disappears without a prior; null for none
   * @param remaining whether the display set shows only the series no earlier step of the protocol
   *     shows, and continues over further steps when they exceed {@code repeat}: the catch-all of a
   *     protocol
   * @param shared whether the cell shows the best series of its image set even when another cell of
   *     the step shows it, the way to hang one series twice with two windows
   * @param dock where the viewer of a display set that has its own viewer (MPR, volume rendering,
   *     waveform, report, audio) opens beside the 2D viewer of the step; null for the placement of
   *     the step
   */
  public record DisplaySet(
      ViewerType viewerType,
      Display display,
      List<Cell> cells,
      Loading loading,
      Integer repeat,
      String screen,
      Derive derive,
      Integer onlyWith,
      boolean remaining,
      boolean shared,
      Dock dock) {

    public DisplaySet(
        ViewerType viewerType,
        Display display,
        List<Cell> cells,
        Loading loading,
        Integer repeat,
        String screen,
        Derive derive,
        Integer onlyWith,
        boolean remaining,
        boolean shared) {
      this(
          viewerType,
          display,
          cells,
          loading,
          repeat,
          screen,
          derive,
          onlyWith,
          remaining,
          shared,
          null);
    }

    public DisplaySet(
        ViewerType viewerType,
        Display display,
        List<Cell> cells,
        Loading loading,
        Integer repeat,
        String screen,
        Derive derive) {
      this(viewerType, display, cells, loading, repeat, screen, derive, null, false, false);
    }

    public DisplaySet(
        ViewerType viewerType,
        Display display,
        List<Cell> cells,
        Loading loading,
        Integer repeat,
        String screen) {
      this(viewerType, display, cells, loading, repeat, screen, null);
    }

    public DisplaySet(
        ViewerType viewerType, Display display, List<Cell> cells, Loading loading, Integer repeat) {
      this(viewerType, display, cells, loading, repeat, null, null);
    }

    public DisplaySet(ViewerType viewerType, Display display, List<Cell> cells, Loading loading) {
      this(viewerType, display, cells, loading, null, null);
    }
  }

  /**
   * A series the cell derives from the series of image sets, so a protocol shows what no acquired
   * series gives: a subtraction of a series minus the series of a mask image set, or a multiplanar
   * reformat of a series in another plane.
   *
   * @param kind the derivation, the kind of the plugin that does it ({@code subtraction}, {@code
   *     mpr})
   * @param imageSet the Image Set Number of the series derived from, null for the display set's own
   * @param maskImageSet the Image Set Number of the series subtracted, null when the kind takes
   *     none
   * @param factor the weight of the mask, null for 1
   * @param plane the plane of a reformat ({@code AXIAL}, {@code CORONAL}, {@code SAGITTAL})
   * @param fallback whether the derivation happens only when the display set's own image set
   *     resolves no series, an acquired series being preferred to a computed one
   */
  public record Derive(
      String kind,
      Integer imageSet,
      Integer maskImageSet,
      Double factor,
      String plane,
      boolean fallback) {
    public Derive {
      Objects.requireNonNull(kind, "kind");
    }

    /** A subtraction of the display set's series minus the series of the mask image set. */
    public Derive(String kind, int maskImageSet, Double factor) {
      this(kind, null, maskImageSet, factor, null, false);
    }
  }

  /**
   * The display state by reference.
   *
   * @param preset W/L preset id
   * @param colorMap color map id
   * @param lutShape LUT shape name
   * @param preset3d 3D preset id
   * @param fusion fusion configuration
   * @param mpr MPR configuration
   * @param measurementProfile measurement profile id
   * @param zoomMode zoom mode name, as a {@code ZoomType}
   * @param synch synchronization rule, as a {@code SynchView} command
   * @param scaleGroup the cells of a step sharing it show their images at the same physical scale
   *     (e.g. current and prior mammograms), the largest that fits all of them
   * @param projection the slab projection a 2D cell shows instead of its images
   * @param position the image the cell starts on, null for the first image
   * @param cine whether the stack of the cell starts playing when its step is hung (a cine run, an
   *     ultrasound clip), each cell having its own loop; null for no
   * @param phase the phase of a dynamic series the cell starts on: its number from 1, {@code
   *     first}, {@code last} or {@code peak}; null for the first
   */
  public record Display(
      String preset,
      String colorMap,
      String lutShape,
      String preset3d,
      Fusion fusion,
      Mpr mpr,
      String measurementProfile,
      String zoomMode,
      String synch,
      String scaleGroup,
      Projection projection,
      Start position,
      Boolean cine,
      String phase) {

    public Display {
      phase = phaseName(phase);
    }

    /** The phase as a protocol writes it, null when it is not one. */
    public static String phaseName(String phase) {
      if (phase == null || phase.isBlank()) {
        return null;
      }
      String name = phase.trim().toLowerCase(Locale.ROOT);
      if (name.matches("[1-9]\\d{0,3}") || PHASES.contains(name)) { // NON-NLS
        return name;
      }
      return null;
    }

    /** The names of a phase a cell can start on, besides a number. */
    public static final List<String> PHASES = List.of("first", "last", "peak"); // NON-NLS

    public Display(
        String preset,
        String colorMap,
        String lutShape,
        String preset3d,
        Fusion fusion,
        Mpr mpr,
        String measurementProfile,
        String zoomMode,
        String synch,
        String scaleGroup,
        Projection projection,
        Start position,
        Boolean cine) {
      this(
          preset,
          colorMap,
          lutShape,
          preset3d,
          fusion,
          mpr,
          measurementProfile,
          zoomMode,
          synch,
          scaleGroup,
          projection,
          position,
          cine,
          null);
    }

    public Display(
        String preset,
        String colorMap,
        String lutShape,
        String preset3d,
        Fusion fusion,
        Mpr mpr,
        String measurementProfile,
        String zoomMode,
        String synch,
        String scaleGroup,
        Projection projection,
        Start position) {
      this(
          preset,
          colorMap,
          lutShape,
          preset3d,
          fusion,
          mpr,
          measurementProfile,
          zoomMode,
          synch,
          scaleGroup,
          projection,
          position,
          null);
    }

    public Display(
        String preset,
        String colorMap,
        String lutShape,
        String preset3d,
        Fusion fusion,
        Mpr mpr,
        String measurementProfile,
        String zoomMode,
        String synch,
        String scaleGroup,
        Projection projection) {
      this(
          preset,
          colorMap,
          lutShape,
          preset3d,
          fusion,
          mpr,
          measurementProfile,
          zoomMode,
          synch,
          scaleGroup,
          projection,
          null);
    }

    public Display(
        String preset,
        String colorMap,
        String lutShape,
        String preset3d,
        Fusion fusion,
        Mpr mpr,
        String measurementProfile,
        String zoomMode,
        String synch,
        String scaleGroup) {
      this(
          preset,
          colorMap,
          lutShape,
          preset3d,
          fusion,
          mpr,
          measurementProfile,
          zoomMode,
          synch,
          scaleGroup,
          null);
    }

    public Display(
        String preset,
        String colorMap,
        String lutShape,
        String preset3d,
        Fusion fusion,
        Mpr mpr,
        String measurementProfile,
        String zoomMode,
        String synch) {
      this(
          preset,
          colorMap,
          lutShape,
          preset3d,
          fusion,
          mpr,
          measurementProfile,
          zoomMode,
          synch,
          null);
    }
  }

  /**
   * The image a cell starts on: a relative position in its stack, from 0 (the first image) to 1
   * (the last), {@link #AUTO} to choose it from the plane of the series, or {@link #INTEREST} for
   * the first image of interest. In JSON, a number or {@code first}, {@code middle}, {@code last},
   * {@code auto}, {@code interest}.
   *
   * @param relative the relative position, null for {@link #AUTO}
   * @param interest whether the cell starts on the first image of interest of its series (a key
   *     image, an annotated or a segmented one, one drawn on), the relative position being what a
   *     series without one starts on
   */
  public record Start(Double relative, boolean interest) {
    public static final Start FIRST = new Start(0.0);
    public static final Start MIDDLE = new Start(0.5);
    public static final Start LAST = new Start(1.0);

    /**
     * The first image of an axial stack, which starts at one end of the volume as readers expect,
     * and the middle one of a sagittal, coronal or oblique stack, whose ends show little anatomy;
     * the first image when the plane is unknown or mixed.
     */
    public static final Start AUTO = new Start(null);

    /** The first image of interest of the series, and as {@link #AUTO} when it has none. */
    public static final Start INTEREST = new Start(null, true);

    public Start {
      if (relative != null) {
        relative = Math.clamp(relative, 0.0, 1.0);
      }
    }

    public Start(Double relative) {
      this(relative, false);
    }

    public boolean isAuto() {
      return relative == null && !interest;
    }

    /** The relative position for a series in that plane, which may be null when unknown. */
    public double relativeFor(SeriesFeatures.Orientation plane) {
      if (relative != null) {
        return relative;
      }
      if (plane == null) {
        return 0.0;
      }
      return switch (plane) {
        case CORONAL, SAGITTAL, OBLIQUE -> 0.5;
        case AXIAL, MIXED, UNKNOWN -> 0.0;
      };
    }

    public JsonValue toJson() {
      if (interest) {
        return JsonUtil.createValue("interest"); // NON-NLS
      }
      if (relative == null) {
        return JsonUtil.createValue("auto"); // NON-NLS
      }
      if (relative == 0.0) {
        return JsonUtil.createValue("first"); // NON-NLS
      }
      if (relative == 0.5) {
        return JsonUtil.createValue("middle"); // NON-NLS
      }
      if (relative == 1.0) {
        return JsonUtil.createValue("last"); // NON-NLS
      }
      return JsonUtil.createValue(relative);
    }

    /** Reads a number or a name; null or an unknown name gives null. */
    public static Start fromJson(JsonValue value) {
      if (value instanceof JsonNumber n) {
        return new Start(n.doubleValue());
      }
      if (value instanceof JsonString s) {
        return switch (s.getString().trim().toLowerCase(Locale.ROOT)) {
          case "first", "start" -> FIRST; // NON-NLS
          case "middle", "center", "centre" -> MIDDLE; // NON-NLS
          case "last", "end" -> LAST; // NON-NLS
          case "auto" -> AUTO; // NON-NLS
          case "interest" -> INTEREST; // NON-NLS
          default -> null;
        };
      }
      return null;
    }
  }

  /**
   * A fused cell: the best series of another image set blended over the series of the cell.
   *
   * @param base image set number of the base series, null for the display set's own: the cell
   *     always shows the series of its display set as the base
   * @param overlay image set number of the overlay series
   * @param colorMap color map id of the overlay, null for the default of the viewer
   * @param opacity opacity of the overlay, 0 to 1, null for the default of the viewer
   */
  public record Fusion(Integer base, Integer overlay, String colorMap, Double opacity) {}

  /**
   * @param planes the planes shown, {@code AXIAL}, {@code CORONAL}, {@code SAGITTAL}
   * @param thickness slab thickness in mm
   * @param mode {@code MEAN}, {@code MIP} or {@code MINIP}
   */
  public record Mpr(List<String> planes, Double thickness, String mode) {}

  /**
   * A thick-slab projection shown by a 2D cell, the Weasis form of a {@code SLAB} Reformatting
   * Operation Type whose rendering the IOD cannot name.
   *
   * @param mode {@code MIP}, {@code MINIP} or {@code MEAN}
   * @param thickness slab thickness in mm, null to take the Reformatting Thickness
   */
  public record Projection(String mode, Double thickness) {}

  /**
   * A non-image cell of a layout.
   *
   * @param type {@code INFO}, {@code HISTOGRAM}, {@code PROFILE}, {@code WAVEFORM}, {@code SR_TEXT}
   * @param follows the Image Box Number of the image cell it follows
   */
  public record Cell(String type, Integer follows) {}

  /**
   * @param strategy {@code ALL}, {@code PROTOCOL_THEN_REST}, {@code PROTOCOL} or {@code NONE}
   * @param order {@code DISPLAY}, {@code STEPS} or {@code SERIES}
   * @param sampling 1/n sampling of the images, 1 for all
   * @param skip true when the image set is not downloaded
   */
  public record Loading(String strategy, String order, Integer sampling, Boolean skip) {}

  public JsonObject toJson() {
    JsonObjectBuilder json = JsonUtil.createObjectBuilder();
    if (!imageSets.isEmpty()) {
      JsonObjectBuilder sets = JsonUtil.createObjectBuilder();
      imageSets.forEach((n, is) -> sets.add(String.valueOf(n), imageSet(is)));
      json.add("imageSets", sets); // NON-NLS
    }
    if (!displaySets.isEmpty()) {
      JsonObjectBuilder sets = JsonUtil.createObjectBuilder();
      displaySets.forEach((n, ds) -> sets.add(String.valueOf(n), displaySet(ds)));
      json.add("displaySets", sets); // NON-NLS
    }
    if (!steps.isEmpty()) {
      JsonObjectBuilder s = JsonUtil.createObjectBuilder();
      steps.forEach((n, profile) -> s.add(String.valueOf(n), profile));
      json.add("steps", s); // NON-NLS
    }
    if (!layouts.isEmpty()) {
      JsonObjectBuilder l = JsonUtil.createObjectBuilder();
      new java.util.TreeMap<>(layouts).forEach((n, grid) -> l.add(String.valueOf(n), grid));
      json.add("layouts", l); // NON-NLS
    }
    if (placement != null) {
      json.add("placement", placement); // NON-NLS
    }
    JsonUtil.addIfPresent(json, "maskingProfile", maskingProfile); // NON-NLS
    if (loading != null) {
      json.add("loading", loading(loading)); // NON-NLS
    }
    JsonUtil.addIfPresent(json, "uiProfile", uiProfile); // NON-NLS
    if (!automatic) {
      json.add(AUTOMATIC, false);
    }
    if (extra != null) {
      extra.forEach(
          (k, v) -> {
            if (!KNOWN.contains(k)) {
              json.add(k, v);
            }
          });
    }
    return json.build();
  }

  public static WeasisExtensions fromJson(JsonObject json) {
    if (json == null) {
      return NONE;
    }
    Map<Integer, ImageSet> imageSets = new LinkedHashMap<>();
    if (json.get("imageSets") instanceof JsonObject o) { // NON-NLS
      o.forEach(
          (k, v) -> {
            if (v instanceof JsonObject is) {
              imageSets.put(Integer.valueOf(k), imageSet(is));
            }
          });
    }
    Map<Integer, DisplaySet> sets = new LinkedHashMap<>();
    if (json.get("displaySets") instanceof JsonObject o) { // NON-NLS
      o.forEach(
          (k, v) -> {
            if (v instanceof JsonObject ds) {
              sets.put(Integer.valueOf(k), displaySet(ds));
            }
          });
    }
    Map<Integer, String> steps = new LinkedHashMap<>();
    if (json.get("steps") instanceof JsonObject o) { // NON-NLS
      o.forEach(
          (k, v) -> {
            if (v instanceof JsonString s) {
              steps.put(Integer.valueOf(k), s.getString());
            }
          });
    }
    Map<Integer, String> layouts = new LinkedHashMap<>();
    if (json.get("layouts") instanceof JsonObject o) { // NON-NLS
      o.forEach(
          (k, v) -> {
            if (v instanceof JsonString s) {
              layouts.put(Integer.valueOf(k), s.getString());
            }
          });
    }
    JsonObjectBuilder extra = JsonUtil.createObjectBuilder();
    json.forEach(
        (k, v) -> {
          if (!KNOWN.contains(k)) {
            extra.add(k, v);
          }
        });
    return new WeasisExtensions(
        Map.copyOf(imageSets),
        Map.copyOf(sets),
        Map.copyOf(steps),
        json.get("placement") instanceof JsonObject p ? p : null, // NON-NLS
        json.getString("maskingProfile", null), // NON-NLS
        json.get("loading") instanceof JsonObject l ? loading(l) : null, // NON-NLS
        json.getString("uiProfile", null), // NON-NLS
        extra.build(),
        layouts,
        !JsonValue.FALSE.equals(json.get(AUTOMATIC)));
  }

  private static JsonObjectBuilder imageSet(ImageSet is) {
    JsonObjectBuilder json = JsonUtil.createObjectBuilder();
    JsonUtil.addIfPresent(json, "label", is.label()); // NON-NLS
    JsonArrayBuilder selectors = JsonUtil.createArrayBuilder();
    is.selectors().forEach(sel -> selectors.add(sel.toJson()));
    json.add("selectors", selectors); // NON-NLS
    if (is.required()) {
      json.add("required", true); // NON-NLS
    }
    if (is.sameAnatomy()) {
      json.add("sameAnatomy", true); // NON-NLS
    }
    return json;
  }

  private static ImageSet imageSet(JsonObject json) {
    List<FeatureSelector> selectors =
        json.get("selectors") instanceof JsonArray a // NON-NLS
            ? JsonUtil.objects(a).stream()
                .map(FeatureSelector::fromJson)
                .flatMap(Optional::stream)
                .toList()
            : List.of();
    return new ImageSet(
        json.getString("label", null), // NON-NLS
        selectors,
        json.getBoolean("required", false), // NON-NLS
        json.getBoolean("sameAnatomy", false)); // NON-NLS
  }

  private static JsonObjectBuilder displaySet(DisplaySet ds) {
    JsonObjectBuilder json = JsonUtil.createObjectBuilder();
    if (ds.viewerType() != null) {
      json.add("viewer", ds.viewerType().name()); // NON-NLS
    }
    if (ds.display() != null) {
      json.add("display", display(ds.display())); // NON-NLS
    }
    if (ds.cells() != null && !ds.cells().isEmpty()) {
      JsonArrayBuilder cells = JsonUtil.createArrayBuilder();
      for (Cell cell : ds.cells()) {
        JsonObjectBuilder c = JsonUtil.createObjectBuilder().add("type", cell.type()); // NON-NLS
        if (cell.follows() != null) {
          c.add("follows", cell.follows()); // NON-NLS
        }
        cells.add(c);
      }
      json.add("cells", cells); // NON-NLS
    }
    if (ds.loading() != null) {
      json.add("loading", loading(ds.loading())); // NON-NLS
    }
    if (ds.repeat() != null) {
      json.add("repeat", ds.repeat()); // NON-NLS
    }
    if (ds.screen() != null) {
      json.add("screen", ds.screen()); // NON-NLS
    }
    if (ds.derive() != null) {
      Derive d = ds.derive();
      JsonObjectBuilder derive = JsonUtil.createObjectBuilder().add("kind", d.kind()); // NON-NLS
      if (d.imageSet() != null) {
        derive.add("imageSet", d.imageSet()); // NON-NLS
      }
      if (d.maskImageSet() != null) {
        derive.add("maskImageSet", d.maskImageSet()); // NON-NLS
      }
      if (d.factor() != null) {
        derive.add("factor", d.factor()); // NON-NLS
      }
      JsonUtil.addIfPresent(derive, "plane", d.plane()); // NON-NLS
      if (d.fallback()) {
        derive.add("fallback", true); // NON-NLS
      }
      json.add("derive", derive); // NON-NLS
    }
    if (ds.onlyWith() != null) {
      json.add("onlyWith", ds.onlyWith()); // NON-NLS
    }
    if (ds.remaining()) {
      json.add("remaining", true); // NON-NLS
    }
    if (ds.shared()) {
      json.add("shared", true); // NON-NLS
    }
    if (ds.dock() != null) {
      json.add("dock", ds.dock().key()); // NON-NLS
    }
    return json;
  }

  private static DisplaySet displaySet(JsonObject json) {
    List<Cell> cells = List.of();
    if (json.get("cells") instanceof JsonArray a) { // NON-NLS
      cells =
          JsonUtil.objects(a).stream()
              .map(c -> new Cell(c.getString("type", null), integer(c, "follows"))) // NON-NLS
              .toList();
    }
    String viewer = json.getString("viewer", null); // NON-NLS
    return new DisplaySet(
        viewer == null ? null : ViewerType.valueOf(viewer),
        json.get("display") instanceof JsonObject d ? display(d) : null, // NON-NLS
        cells,
        json.get("loading") instanceof JsonObject l ? loading(l) : null, // NON-NLS
        integer(json, "repeat"), // NON-NLS
        json.getString("screen", null), // NON-NLS
        json.get("derive") instanceof JsonObject d ? derive(d) : null, // NON-NLS
        integer(json, "onlyWith"), // NON-NLS
        json.getBoolean("remaining", false), // NON-NLS
        json.getBoolean("shared", false), // NON-NLS
        json.containsKey("dock") ? Dock.parse(json.getString("dock")) : null); // NON-NLS
  }

  private static Derive derive(JsonObject json) {
    JsonNumber factor = json.getJsonNumber("factor"); // NON-NLS
    return new Derive(
        json.getString("kind"), // NON-NLS
        integer(json, "imageSet"), // NON-NLS
        integer(json, "maskImageSet"), // NON-NLS
        factor == null ? null : factor.doubleValue(),
        json.getString("plane", null), // NON-NLS
        json.getBoolean("fallback", false)); // NON-NLS
  }

  private static JsonObjectBuilder display(Display d) {
    JsonObjectBuilder json = JsonUtil.createObjectBuilder();
    JsonUtil.addIfPresent(json, "preset", d.preset()); // NON-NLS
    JsonUtil.addIfPresent(json, "colorMap", d.colorMap()); // NON-NLS
    JsonUtil.addIfPresent(json, "lutShape", d.lutShape()); // NON-NLS
    JsonUtil.addIfPresent(json, "preset3d", d.preset3d()); // NON-NLS
    if (d.fusion() != null) {
      JsonObjectBuilder f = JsonUtil.createObjectBuilder();
      if (d.fusion().base() != null) {
        f.add("base", d.fusion().base()); // NON-NLS
      }
      if (d.fusion().overlay() != null) {
        f.add("overlay", d.fusion().overlay()); // NON-NLS
      }
      JsonUtil.addIfPresent(f, "colorMap", d.fusion().colorMap()); // NON-NLS
      if (d.fusion().opacity() != null) {
        f.add("opacity", d.fusion().opacity()); // NON-NLS
      }
      json.add("fusion", f); // NON-NLS
    }
    if (d.mpr() != null) {
      JsonObjectBuilder m = JsonUtil.createObjectBuilder();
      if (d.mpr().planes() != null) {
        JsonArrayBuilder planes = JsonUtil.createArrayBuilder();
        d.mpr().planes().forEach(planes::add);
        m.add("planes", planes); // NON-NLS
      }
      if (d.mpr().thickness() != null) {
        m.add("thickness", d.mpr().thickness()); // NON-NLS
      }
      JsonUtil.addIfPresent(m, "mode", d.mpr().mode()); // NON-NLS
      json.add("mpr", m); // NON-NLS
    }
    JsonUtil.addIfPresent(json, "measurementProfile", d.measurementProfile()); // NON-NLS
    JsonUtil.addIfPresent(json, "zoomMode", d.zoomMode()); // NON-NLS
    JsonUtil.addIfPresent(json, "synch", d.synch()); // NON-NLS
    JsonUtil.addIfPresent(json, "scaleGroup", d.scaleGroup()); // NON-NLS
    if (d.projection() != null) {
      JsonObjectBuilder p = JsonUtil.createObjectBuilder();
      JsonUtil.addIfPresent(p, "mode", d.projection().mode()); // NON-NLS
      if (d.projection().thickness() != null) {
        p.add("thickness", d.projection().thickness()); // NON-NLS
      }
      json.add("projection", p); // NON-NLS
    }
    if (d.position() != null) {
      json.add("position", d.position().toJson()); // NON-NLS
    }
    if (d.cine() != null) {
      json.add("cine", d.cine().booleanValue()); // NON-NLS
    }
    if (d.phase() != null) {
      if (d.phase().matches("\\d+")) { // NON-NLS
        json.add("phase", Integer.parseInt(d.phase())); // NON-NLS
      } else {
        json.add("phase", d.phase()); // NON-NLS
      }
    }
    return json;
  }

  private static Display display(JsonObject json) {
    Fusion fusion = null;
    if (json.get("fusion") instanceof JsonObject f) { // NON-NLS
      fusion =
          new Fusion(
              integer(f, "base"), // NON-NLS
              integer(f, "overlay"), // NON-NLS
              f.getString("colorMap", null), // NON-NLS
              f.containsKey("opacity")
                  ? f.getJsonNumber("opacity").doubleValue()
                  : null); // NON-NLS
    }
    Mpr mpr = null;
    if (json.get("mpr") instanceof JsonObject m) { // NON-NLS
      mpr =
          new Mpr(
              m.containsKey("planes") ? JsonUtil.getStringList(m, "planes") : null, // NON-NLS
              m.containsKey("thickness")
                  ? m.getJsonNumber("thickness").doubleValue()
                  : null, // NON-NLS
              m.getString("mode", null)); // NON-NLS
    }
    return new Display(
        json.getString("preset", null), // NON-NLS
        json.getString("colorMap", null), // NON-NLS
        json.getString("lutShape", null), // NON-NLS
        json.getString("preset3d", null), // NON-NLS
        fusion,
        mpr,
        json.getString("measurementProfile", null), // NON-NLS
        json.getString("zoomMode", null), // NON-NLS
        json.getString("synch", null), // NON-NLS
        json.getString("scaleGroup", null), // NON-NLS
        json.get("projection") instanceof JsonObject p // NON-NLS
            ? new Projection(
                p.getString("mode", null), // NON-NLS
                p.containsKey("thickness")
                    ? p.getJsonNumber("thickness").doubleValue()
                    : null) // NON-NLS
            : null,
        Start.fromJson(json.get("position")), // NON-NLS
        json.containsKey("cine") ? json.getBoolean("cine") : null, // NON-NLS
        json.get("phase") instanceof JsonNumber n // NON-NLS
            ? Integer.toString(n.intValue())
            : json.get("phase") instanceof JsonString t ? t.getString() : null); // NON-NLS
  }

  private static JsonObjectBuilder loading(Loading l) {
    JsonObjectBuilder json = JsonUtil.createObjectBuilder();
    JsonUtil.addIfPresent(json, "strategy", l.strategy()); // NON-NLS
    JsonUtil.addIfPresent(json, "order", l.order()); // NON-NLS
    if (l.sampling() != null) {
      json.add("sampling", l.sampling()); // NON-NLS
    }
    if (l.skip() != null) {
      json.add("skip", l.skip()); // NON-NLS
    }
    return json;
  }

  private static Loading loading(JsonObject json) {
    return new Loading(
        json.getString("strategy", null), // NON-NLS
        json.getString("order", null), // NON-NLS
        integer(json, "sampling"), // NON-NLS
        json.containsKey("skip") ? json.getBoolean("skip") : null); // NON-NLS
  }

  private static Integer integer(JsonObject json, String key) {
    return json.containsKey(key) && !json.isNull(key) ? json.getInt(key) : null;
  }
}
