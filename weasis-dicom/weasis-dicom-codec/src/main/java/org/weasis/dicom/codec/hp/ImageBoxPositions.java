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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Sequence;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.VR;
import org.weasis.core.api.command.ScreenRole;
import org.weasis.core.api.gui.layout.CustomLayouts;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.core.ui.editor.image.ComponentGrid;
import org.weasis.dicom.hp.HPDisplaySet;
import org.weasis.dicom.hp.HPImageBox;
import org.weasis.dicom.hp.HPScreenDefinition;
import org.weasis.dicom.hp.HangingProtocol;

/**
 * The place of the cells of a reading step as DICOM states it: the Display Environment Spatial
 * Position (0072,0108) of the first image box of every display set, {@code x1\y1\x2\y2} with the
 * upper left corner first and the origin at the lower left of the display environment.
 *
 * <p>Written, the positions are the cells of the grid of the step in order, the grid taking the
 * whole environment: a reader that knows nothing of the {@code weasis} block hangs the same
 * arrangement. Read, they give the grid of a step that names none in {@code layouts}, as a protocol
 * of another application does: the area the image boxes of the step cover together is the grid, so
 * a step spread over several screens is folded into one grid when it is hung in one window.
 * Positions that do not fill a grid, overlap or do not follow the order of the display sets are not
 * used.
 *
 * <p>The Nominal Screen Definition Sequence (0072,0102) says which screen an image box sits on
 * ({@link #screens}); the cells of a second screen are then hung on a screen of their own when the
 * workstation has one, in the grid the image boxes of that screen describe.
 */
public final class ImageBoxPositions {

  static final String POSITION = "DisplayEnvironmentSpatialPosition"; // NON-NLS
  private static final String BOXES = "ImageBoxesSequence"; // NON-NLS
  private static final String DISPLAY_SETS = "DisplaySetsSequence"; // NON-NLS
  private static final String GROUP = "DisplaySetPresentationGroup"; // NON-NLS

  /** A grid of equal cells, rows first: {@code 2x3}. */
  static final Pattern PLAIN_GRID = Pattern.compile("(\\d{1,2})x(\\d{1,2})"); // NON-NLS

  private ImageBoxPositions() {}

  /** The display sets one screen of a step shows at most: a full grid of the largest size. */
  static final int MAX_CELLS = CustomLayouts.MAX_GRID * CustomLayouts.MAX_GRID;

  /**
   * The grid of that id without components, a uniform one included; null when it is none, or when a
   * side has more than {@value CustomLayouts#MAX_GRID} cells.
   */
  public static ComponentGrid gridOf(String id) {
    Matcher plain = id == null ? null : PLAIN_GRID.matcher(id);
    if (plain == null) {
      return null;
    }
    if (plain.matches()) {
      int rows = Integer.parseInt(plain.group(1));
      int cols = Integer.parseInt(plain.group(2));
      return rows < 1 || cols < 1 || rows > CustomLayouts.MAX_GRID || cols > CustomLayouts.MAX_GRID
          ? null
          : new ComponentGrid(rows, cols, Map.of());
    }
    return ComponentGrid.parse(id).filter(grid -> grid.components().isEmpty()).orElse(null);
  }

  /** The positions of the cells of a grid in order, each one as DICOM writes it. */
  public static List<double[]> positions(ComponentGrid grid) {
    List<double[]> positions = new ArrayList<>();
    for (double[] r : grid.rectangles()) {
      positions.add(new double[] {round(r[0]), round(1 - r[1]), round(r[2]), round(1 - r[3])});
    }
    return positions;
  }

  private static double round(double value) {
    return Math.round(value * 10000) / 10000.0;
  }

  /**
   * The grid the positions of the cells of a step describe, in the order of its display sets.
   *
   * @param positions one position per display set, null for a display set that has none
   */
  public static Optional<ComponentGrid> grid(List<double[]> positions) {
    List<double[]> rectangles = new ArrayList<>();
    for (double[] p : positions) {
      if (p == null || p.length != 4) {
        return Optional.empty();
      }
      // the upper left corner has the highest y: the top of the area becomes the lowest value
      rectangles.add(new double[] {p[0], -p[1], p[2], -p[3]});
    }
    return ComponentGrid.ofRectangles(rectangles);
  }

  /** The positions of the display sets of a step, null for each one that states none. */
  public static List<double[]> positions(HangingProtocol protocol, int group) {
    List<double[]> positions = new ArrayList<>();
    for (HPDisplaySet displaySet : protocol.getDisplaySets()) {
      Integer g = displaySet.getDisplaySetPresentationGroup();
      if ((g == null ? 1 : g) == group) {
        List<HPImageBox> boxes = displaySet.getImageBoxes();
        double[] position =
            boxes.isEmpty() ? null : boxes.getFirst().getDisplayEnvironmentSpatialPosition();
        positions.add(position == null || position.length != 4 ? null : position);
      }
    }
    return positions;
  }

  /**
   * The nominal screen every display set of a step sits on, by Display Set Number: the rank, from
   * 1, of the screen among the ones the step uses, from left to right then from top to bottom. A
   * display set is on the screen that holds the center of its first image box. Empty unless the
   * protocol defines the place of its screens and the image boxes of the step lie on two of them at
   * least, each one on a screen.
   */
  public static Map<Integer, Integer> screens(HangingProtocol protocol, int group) {
    List<double[]> defined = new ArrayList<>();
    for (HPScreenDefinition screen : protocol.getNominalScreenDefinitions()) {
      double[] p = screen.getDisplayEnvironmentSpatialPosition();
      if (p != null && p.length == 4 && p[2] > p[0] && p[1] > p[3]) {
        defined.add(p);
      }
    }
    if (defined.size() < 2) {
      return Map.of();
    }
    // from left to right, then from top to bottom
    defined.sort(
        java.util.Comparator.comparingDouble((double[] p) -> p[0]).thenComparing(p -> -p[1]));
    Map<Integer, double[]> onScreen = new LinkedHashMap<>();
    List<double[]> used = new ArrayList<>();
    int index = 0;
    for (HPDisplaySet displaySet : protocol.getDisplaySets()) {
      index++;
      Integer g = displaySet.getDisplaySetPresentationGroup();
      if ((g == null ? 1 : g) != group) {
        continue;
      }
      List<HPImageBox> boxes = displaySet.getImageBoxes();
      double[] box =
          boxes.isEmpty() ? null : boxes.getFirst().getDisplayEnvironmentSpatialPosition();
      if (box == null || box.length != 4) {
        return Map.of();
      }
      double x = (box[0] + box[2]) / 2;
      double y = (box[1] + box[3]) / 2;
      double[] screen =
          defined.stream()
              .filter(p -> x >= p[0] && x <= p[2] && y <= p[1] && y >= p[3])
              .findFirst()
              .orElse(null);
      if (screen == null) {
        return Map.of();
      }
      if (!used.contains(screen)) {
        used.add(screen);
      }
      Integer number = displaySet.getDisplaySetNumber();
      onScreen.put(number == null ? index : number, screen);
    }
    if (used.size() < 2) {
      return Map.of();
    }
    used.sort(java.util.Comparator.comparingInt(defined::indexOf));
    Map<Integer, Integer> screens = new LinkedHashMap<>();
    onScreen.forEach((number, screen) -> screens.put(number, used.indexOf(screen) + 1));
    return screens;
  }

  /**
   * The grid the image boxes of some display sets of a protocol describe together, in the order of
   * the display sets: the cells of a step that sit on one screen.
   *
   * @param displaySets the Display Set Numbers
   */
  public static Optional<ComponentGrid> grid(HangingProtocol protocol, Set<Integer> displaySets) {
    List<double[]> positions = new ArrayList<>();
    int index = 0;
    for (HPDisplaySet displaySet : protocol.getDisplaySets()) {
      index++;
      Integer number = displaySet.getDisplaySetNumber();
      if (displaySets.contains(number == null ? index : number)) {
        List<HPImageBox> boxes = displaySet.getImageBoxes();
        positions.add(
            boxes.isEmpty() ? null : boxes.getFirst().getDisplayEnvironmentSpatialPosition());
      }
    }
    return positions.isEmpty() ? Optional.empty() : grid(positions);
  }

  /**
   * The id of the grid the image boxes of a step ask for, when it is another than the grid derived
   * from the number of its display sets; the positions of the derived grid ask for nothing, so the
   * grid of the step still follows the cells that are hung.
   */
  public static Optional<String> askedGrid(HangingProtocol protocol, int group) {
    List<double[]> positions = positions(protocol, group);
    return grid(positions)
        .map(ComponentGrid::id)
        .filter(id -> !id.equals(HangingEngine.gridFor(positions.size())));
  }

  /**
   * Where the image boxes of a protocol are written.
   *
   * @param screens the screens in the order of their strips: the screen of the step, an empty text,
   *     then the roles the display sets name
   * @param positions the position of the image box of every display set, in their order
   */
  record Places(List<String> screens, List<double[]> positions) {

    /** The place of the screens: equal strips side by side, the whole height. */
    List<double[]> strips() {
      List<double[]> strips = new ArrayList<>();
      for (int k = 0; k < screens.size(); k++) {
        strips.add(strip(k, screens.size()));
      }
      return strips;
    }
  }

  private static double[] strip(int index, int count) {
    return new double[] {round((double) index / count), 1, round((double) (index + 1) / count), 0};
  }

  /** The key of the screen role a display set names, an empty text for the screen of its step. */
  static String roleOf(String screen) {
    if (screen == null || screen.isBlank()) {
      return "";
    }
    try {
      return ScreenRole.parse(screen).key();
    } catch (IllegalArgumentException e) {
      return ""; // not a role: the display set is hung on the screen of its step
    }
  }

  /**
   * The place of every image box. The screens the display sets name are equal strips of the display
   * environment side by side, the screen of the steps first, then the roles in the order of {@link
   * ScreenRole}; a protocol that names none has one screen, the whole environment. On its screen a
   * display set takes its cell of the grid: the grid of the step when the whole step is on that
   * screen ({@code layouts}, else the derived one), else the grid derived from the number of
   * display sets of the step on that screen, which is the one hung there.
   *
   * @param groups the presentation group of every display set, in their order
   * @param roles the screen role of every display set, an empty text for the screen of the step
   * @param layouts the grid id the steps name, by presentation group
   */
  static Places places(List<Integer> groups, List<String> roles, Map<Integer, String> layouts) {
    List<String> screens = new ArrayList<>();
    screens.add("");
    for (ScreenRole role : ScreenRole.values()) {
      if (roles.contains(role.key())) {
        screens.add(role.key());
      }
    }
    double[][] positions = new double[groups.size()][];
    Map<Integer, Map<String, List<Integer>>> steps = new LinkedHashMap<>();
    for (int i = 0; i < groups.size(); i++) {
      steps
          .computeIfAbsent(groups.get(i), g -> new LinkedHashMap<>())
          .computeIfAbsent(roles.get(i), r -> new ArrayList<>())
          .add(i);
    }
    steps.forEach(
        (group, onScreen) ->
            onScreen.forEach(
                (role, indexes) -> {
                  ComponentGrid grid =
                      onScreen.size() == 1
                          ? gridFor(layouts == null ? null : layouts.get(group), indexes.size())
                          : derivedGrid(indexes.size());
                  List<double[]> cells = positions(grid);
                  int strip = screens.indexOf(role);
                  for (int i = 0; i < indexes.size(); i++) {
                    double[] cell = cells.get(i);
                    positions[indexes.get(i)] =
                        new double[] {
                          round((strip + cell[0]) / screens.size()),
                          cell[1],
                          round((strip + cell[2]) / screens.size()),
                          cell[3]
                        };
                  }
                }));
    return new Places(screens, List.of(positions));
  }

  /** Whether those are the strips this class writes for that many screens, two at least. */
  static boolean areStrips(List<double[]> screens) {
    if (screens.size() < 2) {
      return false;
    }
    for (int k = 0; k < screens.size(); k++) {
      double[] strip = strip(k, screens.size());
      double[] screen = screens.get(k);
      if (screen == null || screen.length != 4) {
        return false;
      }
      for (int i = 0; i < 4; i++) {
        if (Math.abs(screen[i] - strip[i]) > 1e-4) {
          return false;
        }
      }
    }
    return true;
  }

  private static final int LONG_SIDE = 1920;
  private static final int SHORT_SIDE = 1080;
  private static final int BIT_DEPTH = 8;

  private static boolean isPortrait(String role) {
    return ScreenRole.PORTRAIT.key().equals(role);
  }

  private static boolean isColor(String role) {
    return ScreenRole.COLOR.key().equals(role);
  }

  /**
   * Writes the position of every image box of a protocol from the grid of its step: the one {@code
   * layouts} names when it has a cell for every display set, else the derived one.
   */
  public static void write(HangingProtocol protocol, Map<Integer, String> layouts) {
    write(protocol, layouts, Map.of());
  }

  /**
   * Writes the position of every image box of a protocol ({@link #places}) and, when its display
   * sets name screen roles, the nominal screen definitions that place those screens: a nominal 1920
   * x 1080 screen each, upright for the role {@code portrait}, with a minimum color bit depth for
   * the role {@code color} and a grayscale one for the others. A protocol that names no role keeps
   * the definitions it has, but for the strips written here for roles it no longer names.
   *
   * @param screens the screen role the display sets name, by Display Set Number
   */
  public static void write(
      HangingProtocol protocol, Map<Integer, String> layouts, Map<Integer, String> screens) {
    List<HPDisplaySet> displaySets = protocol.getDisplaySets();
    List<Integer> groups = new ArrayList<>();
    List<String> roles = new ArrayList<>();
    for (int i = 0; i < displaySets.size(); i++) {
      Integer g = displaySets.get(i).getDisplaySetPresentationGroup();
      Integer number = displaySets.get(i).getDisplaySetNumber();
      groups.add(g == null ? 1 : g);
      roles.add(roleOf(screens == null ? null : screens.get(number == null ? i + 1 : number)));
    }
    Places places = places(groups, roles, layouts);
    for (int i = 0; i < displaySets.size(); i++) {
      List<HPImageBox> boxes = displaySets.get(i).getImageBoxes();
      if (!boxes.isEmpty()) {
        boxes.getFirst().setDisplayEnvironmentSpatialPosition(places.positions().get(i));
      }
    }
    List<double[]> defined = new ArrayList<>();
    protocol
        .getNominalScreenDefinitions()
        .forEach(screen -> defined.add(screen.getDisplayEnvironmentSpatialPosition()));
    if (places.screens().size() > 1 || areStrips(defined)) {
      protocol.removeAllNominalScreenDefinitions();
    }
    if (places.screens().size() > 1) {
      List<double[]> strips = places.strips();
      for (int k = 0; k < strips.size(); k++) {
        String role = places.screens().get(k);
        HPScreenDefinition screen = new HPScreenDefinition();
        screen.setNumberOfVerticalPixels(isPortrait(role) ? LONG_SIDE : SHORT_SIDE);
        screen.setNumberOfHorizontalPixels(isPortrait(role) ? SHORT_SIDE : LONG_SIDE);
        screen.setDisplayEnvironmentSpatialPosition(strips.get(k));
        if (isColor(role)) {
          screen.setScreenMinimumColorBitDepth(BIT_DEPTH);
        } else {
          screen.setScreenMinimumGrayscaleBitDepth(BIT_DEPTH);
        }
        protocol.addNominalScreenDefinition(screen);
      }
    }
  }

  /**
   * Completes the dataset of a protocol for a DICOM object: when an image box states no position,
   * or when display sets name screen roles and the dataset defines no screen, the positions and the
   * nominal screen definitions are written as {@link #write(HangingProtocol, Map, Map)} does, with
   * the number of screens. A dataset that states them is left as it is.
   */
  public static void complete(Attributes dataset, WeasisExtensions weasis) {
    Sequence displaySets = dataset.getSequence(Tag.DisplaySetsSequence);
    if (displaySets == null) {
      return;
    }
    List<Integer> groups = new ArrayList<>();
    List<String> roles = new ArrayList<>();
    List<Attributes> boxes = new ArrayList<>();
    boolean stated = true;
    for (int i = 0; i < displaySets.size(); i++) {
      Attributes displaySet = displaySets.get(i);
      Sequence sequence = displaySet.getSequence(Tag.ImageBoxesSequence);
      Attributes box = sequence == null || sequence.isEmpty() ? null : sequence.getFirst();
      double[] position =
          box == null ? null : box.getDoubles(Tag.DisplayEnvironmentSpatialPosition);
      stated &= box == null || (position != null && position.length == 4);
      boxes.add(box);
      groups.add(displaySet.getInt(Tag.DisplaySetPresentationGroup, 1));
      WeasisExtensions.DisplaySet extension =
          weasis.displaySets().get(displaySet.getInt(Tag.DisplaySetNumber, i + 1));
      roles.add(roleOf(extension == null ? null : extension.screen()));
    }
    Places places = places(groups, roles, weasis.layouts());
    Sequence defined = dataset.getSequence(Tag.NominalScreenDefinitionSequence);
    boolean screens = defined != null && !defined.isEmpty();
    if (!stated || (places.screens().size() > 1 && !screens)) {
      for (int i = 0; i < boxes.size(); i++) {
        if (boxes.get(i) != null) {
          boxes
              .get(i)
              .setDouble(Tag.DisplayEnvironmentSpatialPosition, VR.FD, places.positions().get(i));
        }
      }
      if (places.screens().size() > 1) {
        List<double[]> strips = places.strips();
        Sequence sequence = dataset.newSequence(Tag.NominalScreenDefinitionSequence, strips.size());
        for (int k = 0; k < strips.size(); k++) {
          String role = places.screens().get(k);
          Attributes screen = new Attributes();
          screen.setInt(
              Tag.NumberOfVerticalPixels, VR.US, isPortrait(role) ? LONG_SIDE : SHORT_SIDE);
          screen.setInt(
              Tag.NumberOfHorizontalPixels, VR.US, isPortrait(role) ? SHORT_SIDE : LONG_SIDE);
          screen.setDouble(Tag.DisplayEnvironmentSpatialPosition, VR.FD, strips.get(k));
          screen.setInt(
              isColor(role) ? Tag.ScreenMinimumColorBitDepth : Tag.ScreenMinimumGrayscaleBitDepth,
              VR.US,
              BIT_DEPTH);
          sequence.add(screen);
        }
      }
    }
    Sequence written = dataset.getSequence(Tag.NominalScreenDefinitionSequence);
    if (written != null && !written.isEmpty() && !dataset.containsValue(Tag.NumberOfScreens)) {
      dataset.setInt(Tag.NumberOfScreens, VR.US, written.size());
    }
  }

  /** The grid a step of that many cells takes: the named one when it has room, else the derived. */
  static ComponentGrid gridFor(String named, int cells) {
    ComponentGrid grid = gridOf(named);
    return grid != null && grid.cellCount() >= cells ? grid : derivedGrid(cells);
  }

  /**
   * The grid derived from a number of display sets.
   *
   * @throws IllegalArgumentException when no grid holds that many
   */
  static ComponentGrid derivedGrid(int cells) {
    if (cells > MAX_CELLS) {
      throw new IllegalArgumentException(
          "A step shows %d display sets on one screen, a grid holds %d at most"
              .formatted(cells, MAX_CELLS));
    }
    return gridOf(HangingEngine.gridFor(cells));
  }

  private static final String SCREENS = "NominalScreenDefinitionSequence"; // NON-NLS

  /**
   * The same entry with the position of every image box and, when its display sets name screen
   * roles, the nominal screen definitions, as {@link #write(HangingProtocol, Map, Map)} writes
   * them.
   */
  public static JsonObject write(JsonObject entry) {
    if (!(entry.get("dicom") instanceof JsonObject dicom) // NON-NLS
        || !(dicom.get(DISPLAY_SETS) instanceof JsonArray displaySets)) {
      return entry;
    }
    JsonObject weasis =
        entry.get("weasis") instanceof JsonObject w ? w : JsonValue.EMPTY_JSON_OBJECT; // NON-NLS
    JsonObject named =
        weasis.get("layouts") instanceof JsonObject l ? l : JsonValue.EMPTY_JSON_OBJECT; // NON-NLS
    JsonObject extensions =
        weasis.get("displaySets") instanceof JsonObject e // NON-NLS
            ? e
            : JsonValue.EMPTY_JSON_OBJECT;
    Map<Integer, String> layouts = new LinkedHashMap<>();
    List<Integer> groups = new ArrayList<>();
    List<String> roles = new ArrayList<>();
    for (int i = 0; i < displaySets.size(); i++) {
      JsonValue item = displaySets.get(i);
      int group = groupOf(item);
      groups.add(group);
      if (named.get(String.valueOf(group)) instanceof JsonString text) {
        layouts.put(group, text.getString());
      }
      int number =
          item instanceof JsonObject o
                  && o.get("DisplaySetNumber") instanceof JsonNumber n // NON-NLS
              ? n.intValue()
              : i + 1;
      roles.add(
          roleOf(
              extensions.get(String.valueOf(number)) instanceof JsonObject extension
                      && extension.get("screen") instanceof JsonString screen // NON-NLS
                  ? screen.getString()
                  : null));
    }
    Places places = places(groups, roles, layouts);
    JsonArrayBuilder written = JsonUtil.createArrayBuilder();
    for (int i = 0; i < displaySets.size(); i++) {
      if (!(displaySets.get(i) instanceof JsonObject displaySet)) {
        written.add(displaySets.get(i));
        continue;
      }
      JsonArray boxes =
          displaySet.get(BOXES) instanceof JsonArray a ? a : JsonValue.EMPTY_JSON_ARRAY;
      JsonObjectBuilder box =
          !boxes.isEmpty() && boxes.getFirst() instanceof JsonObject first
              ? JsonUtil.createObjectBuilder(first)
              : JsonUtil.createObjectBuilder().add("ImageBoxNumber", 1); // NON-NLS
      box.add(POSITION, array(places.positions().get(i)));
      JsonArrayBuilder boxArray = JsonUtil.createArrayBuilder().add(box);
      boxes.stream().skip(1).forEach(boxArray::add);
      written.add(JsonUtil.createObjectBuilder(displaySet).add(BOXES, boxArray));
    }
    JsonObjectBuilder d = JsonUtil.createObjectBuilder(dicom).add(DISPLAY_SETS, written);
    List<double[]> defined = new ArrayList<>();
    if (dicom.get(SCREENS) instanceof JsonArray screens) {
      for (JsonValue screen : screens) {
        defined.add(
            screen instanceof JsonObject o && o.get(POSITION) instanceof JsonArray values
                ? doubles(values)
                : null);
      }
    }
    if (places.screens().size() > 1) {
      List<double[]> strips = places.strips();
      JsonArrayBuilder screens = JsonUtil.createArrayBuilder();
      for (int k = 0; k < strips.size(); k++) {
        String role = places.screens().get(k);
        screens.add(
            JsonUtil.createObjectBuilder()
                .add("NumberOfVerticalPixels", isPortrait(role) ? LONG_SIDE : SHORT_SIDE) // NON-NLS
                .add(
                    "NumberOfHorizontalPixels", // NON-NLS
                    isPortrait(role) ? SHORT_SIDE : LONG_SIDE)
                .add(POSITION, array(strips.get(k)))
                .add(
                    isColor(role)
                        ? "ScreenMinimumColorBitDepth" // NON-NLS
                        : "ScreenMinimumGrayscaleBitDepth", // NON-NLS
                    BIT_DEPTH));
      }
      d.add(SCREENS, screens);
    } else if (areStrips(defined)) {
      d.remove(SCREENS);
    }
    return JsonUtil.createObjectBuilder(entry).add("dicom", d).build(); // NON-NLS
  }

  private static JsonArrayBuilder array(double[] values) {
    JsonArrayBuilder array = JsonUtil.createArrayBuilder();
    for (double value : values) {
      array.add(value);
    }
    return array;
  }

  private static double[] doubles(JsonArray values) {
    double[] doubles = new double[values.size()];
    for (int i = 0; i < doubles.length; i++) {
      if (!(values.get(i) instanceof JsonNumber number)) {
        return null;
      }
      doubles[i] = number.doubleValue();
    }
    return doubles;
  }

  /** The position the first image box of a display set of an entry states, or null. */
  static double[] positionOf(JsonObject displaySet) {
    if (displaySet.get(BOXES) instanceof JsonArray boxes
        && !boxes.isEmpty()
        && boxes.getFirst() instanceof JsonObject box
        && box.get(POSITION) instanceof JsonArray values
        && values.size() == 4) {
      return doubles(values);
    }
    return null;
  }

  private static int groupOf(JsonValue displaySet) {
    return displaySet instanceof JsonObject o && o.get(GROUP) instanceof JsonNumber n
        ? n.intValue()
        : 1;
  }
}
