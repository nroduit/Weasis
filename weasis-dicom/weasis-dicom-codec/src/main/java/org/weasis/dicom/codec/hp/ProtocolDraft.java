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
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.weasis.core.api.command.ScreenRole;
import org.weasis.core.api.gui.layout.CustomLayouts;
import org.weasis.core.api.gui.layout.CustomLayouts.Span;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.core.api.util.ListDocument;
import org.weasis.core.ui.editor.image.ComponentGrid;
import org.weasis.dicom.codec.hp.FeatureSelector.Key;

/**
 * A protocol entry being edited, as the display it produces: reading steps, each one its cells in
 * order, and for every cell the rule (image set) that fills it and its presentation. The model the
 * visual editor works on.
 *
 * <p>It is read from the JSON of an entry and written back to it. Every item keeps the members the
 * draft does not model, so an edit never loses what the author wrote by hand; the numbers (Image
 * Set Number, Display Set Number, presentation group) are given again on writing, and the members
 * that refer to them follow.
 */
public final class ProtocolDraft {

  private static final String DEFINITIONS = "HangingProtocolDefinitionSequence"; // NON-NLS
  private static final String IMAGE_SETS = "ImageSetsSequence"; // NON-NLS
  private static final String DISPLAY_SETS = "DisplaySetsSequence"; // NON-NLS
  private static final String SCROLLING = "SynchronizedScrollingSequence"; // NON-NLS
  private static final String SCROLLING_GROUP = "DisplaySetScrollingGroup"; // NON-NLS
  private static final String NAVIGATION = "NavigationIndicatorSequence"; // NON-NLS
  private static final String PRIORS = "NumberOfPriorsReferenced"; // NON-NLS
  private static final String SELECTORS = "ImageSetSelectorSequence"; // NON-NLS
  private static final String TIME_BASED = "TimeBasedImageSetsSequence"; // NON-NLS
  private static final String IMAGE_SET_NUMBER = "ImageSetNumber"; // NON-NLS
  private static final String DISPLAY_SET_NUMBER = "DisplaySetNumber"; // NON-NLS
  private static final String GROUP = "DisplaySetPresentationGroup"; // NON-NLS
  private static final String GROUP_LABEL = "DisplaySetPresentationGroupDescription"; // NON-NLS
  private static final String BOXES = "ImageBoxesSequence"; // NON-NLS
  private static final String SORTING = "SortingOperationsSequence"; // NON-NLS
  private static final String MODALITY = "Modality"; // NON-NLS
  private static final String MODALITY_TAG = "00080060"; // NON-NLS
  private static final String W_IMAGE_SETS = "imageSets"; // NON-NLS
  private static final String W_DISPLAY_SETS = "displaySets"; // NON-NLS
  private static final String W_STEPS = "steps"; // NON-NLS
  private static final String W_LAYOUTS = "layouts"; // NON-NLS
  private static final String W_SELECTORS = "selectors"; // NON-NLS
  private static final String W_DISPLAY = "display"; // NON-NLS

  /** The levels a protocol is written for, as Hanging Protocol Level names them. */
  public static final List<String> LEVELS =
      List.of("SINGLE_USER", "USER_GROUP", "SITE", "MANUFACTURER"); // NON-NLS

  /** How the images of a cell are ordered, the names the view state uses. */
  public static final List<String> SORTS =
      List.of("slice-position", "acquisition-time", "instance"); // NON-NLS

  /**
   * The rule that fills cells: an image set, with the selectors that keep and rank the series.
   * Several cells may show the same rule.
   */
  public static final class Rule {
    private final int origin;
    private final Map<String, JsonValue> dicom;
    private final Map<String, JsonValue> extension;

    private Rule(int origin, JsonObject dicom, JsonObject extension) {
      this.origin = origin;
      this.dicom = new LinkedHashMap<>(dicom);
      this.extension = extension == null ? new LinkedHashMap<>() : new LinkedHashMap<>(extension);
    }

    public String label() {
      return text(extension.get("label")); // NON-NLS
    }

    public void setLabel(String label) {
      put(extension, "label", label); // NON-NLS
    }

    /** The feature selectors, the ones this version reads. */
    public List<FeatureSelector> selectors() {
      List<FeatureSelector> list = new ArrayList<>();
      for (JsonObject json : objects(extension.get(W_SELECTORS))) {
        FeatureSelector.fromJson(json).ifPresent(list::add);
      }
      return list;
    }

    public void setSelectors(List<FeatureSelector> selectors) {
      JsonArrayBuilder array = JsonUtil.createArrayBuilder();
      selectors.forEach(s -> array.add(s.toJson()));
      extension.put(W_SELECTORS, array.build());
    }

    /** The selectors on raw DICOM attributes, described as {@code Modality = CT}. */
    public List<String> dicomSelectors() {
      List<String> list = new ArrayList<>();
      for (JsonObject selector : objects(dicom.get(SELECTORS))) {
        StringBuilder text = new StringBuilder(attributeName(selector));
        boolean exclude =
            "NO_MATCH".equalsIgnoreCase(text(selector.get("ImageSetSelectorUsageFlag"))); // NON-NLS
        List<String> values = selectorValues(selector);
        text.append(exclude ? " ≠ " : " = ").append(String.join(", ", values)); // NON-NLS
        list.add(text.toString());
      }
      return list;
    }

    public void removeDicomSelector(int index) {
      List<JsonObject> selectors = new ArrayList<>(objects(dicom.get(SELECTORS)));
      if (index >= 0 && index < selectors.size()) {
        selectors.remove(index);
        dicom.put(SELECTORS, JsonUtil.createArrayBuilder(selectors).build());
      }
    }

    public boolean required() {
      return JsonValue.TRUE.equals(extension.get("required")); // NON-NLS
    }

    public void setRequired(boolean required) {
      flag(extension, "required", required); // NON-NLS
    }

    public boolean sameAnatomy() {
      return JsonValue.TRUE.equals(extension.get("sameAnatomy")); // NON-NLS
    }

    public void setSameAnatomy(boolean same) {
      flag(extension, "sameAnatomy", same); // NON-NLS
    }

    /**
     * 0 when the rule takes its series in the current study, else the rank of the prior study it
     * starts from (1 the most recent); -1 for a time rule the draft does not model.
     */
    public int prior() {
      List<JsonObject> items = objects(dicom.get(TIME_BASED));
      if (items.isEmpty()) {
        return 0;
      }
      JsonObject item = items.getFirst();
      if (item.get("AbstractPriorValue") instanceof JsonArray range
          && !range.isEmpty()) { // NON-NLS
        return Math.max(1, range.getInt(0));
      }
      if (item.containsKey("AbstractPriorCodeSequence")) { // NON-NLS
        return -1;
      }
      if (item.get("RelativeTime") instanceof JsonArray window && !window.isEmpty()) { // NON-NLS
        return window.getInt(0) == 0 ? 0 : -1;
      }
      return 0;
    }

    /** The current study (0) or the priors from that rank to the oldest. */
    public void setPrior(int rank) {
      if (rank == prior()) {
        return;
      }
      JsonObject time =
          objects(ProtocolScaffold.imageSet(0, rank > 0, List.of()).build().get(TIME_BASED))
              .getFirst();
      JsonObjectBuilder item = JsonUtil.createObjectBuilder(time);
      if (rank > 0) {
        item.add("AbstractPriorValue", JsonUtil.createArrayBuilder().add(rank).add(-1)); // NON-NLS
      }
      dicom.put(TIME_BASED, JsonUtil.createArrayBuilder().add(item).build());
      if (rank > 0) {
        setSameAnatomy(true);
      } else {
        setSameAnatomy(false);
      }
    }

    /** The modalities the rule asks for by itself, empty when it names none. */
    private Set<String> ownModalities() {
      Set<String> own = new LinkedHashSet<>();
      for (JsonObject selector : objects(dicom.get(SELECTORS))) {
        if (MODALITY_TAG.equalsIgnoreCase(text(selector.get("SelectorAttribute")))) { // NON-NLS
          own.addAll(selectorValues(selector));
        }
      }
      for (FeatureSelector selector : selectors()) {
        if (selector.feature() == Key.MODALITY && selector.usage() == FeatureSelector.Usage.MATCH) {
          own.addAll(selector.values());
        }
      }
      return own;
    }

    /** Replaces the Modality selector of the rule when the modalities of the protocol change. */
    private void modalities(List<String> modalities) {
      List<JsonObject> kept = new ArrayList<>();
      for (JsonObject selector : objects(dicom.get(SELECTORS))) {
        if (!MODALITY_TAG.equalsIgnoreCase(text(selector.get("SelectorAttribute")))) { // NON-NLS
          kept.add(selector);
        }
      }
      for (JsonObject selector :
          objects(ProtocolScaffold.imageSet(0, false, modalities).build().get(SELECTORS))) {
        kept.addFirst(selector);
      }
      dicom.put(SELECTORS, JsonUtil.createArrayBuilder(kept).build());
      List<FeatureSelector> selectors = new ArrayList<>(selectors());
      selectors.removeIf(
          s -> s.feature() == Key.MODALITY && s.usage() == FeatureSelector.Usage.MATCH);
      if (modalities.size() > 1) {
        selectors.addFirst(FeatureSelector.match(Key.MODALITY, modalities.toArray(String[]::new)));
      }
      setSelectors(selectors);
    }
  }

  /** A cell of a reading step: a display set, with the rule that fills it. */
  public static final class Cell {
    private final int origin;
    private final Map<String, JsonValue> dicom;
    private final Map<String, JsonValue> extension;
    private Rule rule;
    private Integer link;

    private Cell(int origin, JsonObject dicom, JsonObject extension, Rule rule) {
      this.origin = origin;
      this.dicom = new LinkedHashMap<>(dicom);
      this.extension = extension == null ? new LinkedHashMap<>() : new LinkedHashMap<>(extension);
      this.rule = Objects.requireNonNull(rule);
    }

    public String label() {
      return text(dicom.get("DisplaySetLabel")); // NON-NLS
    }

    public void setLabel(String label) {
      put(dicom, "DisplaySetLabel", label); // NON-NLS
    }

    public Rule rule() {
      return rule;
    }

    public void setRule(Rule rule) {
      this.rule = Objects.requireNonNull(rule);
    }

    /** The cells of a step with the same number scroll together, null for a cell on its own. */
    public Integer link() {
      return link;
    }

    public void setLink(Integer link) {
      this.link = link;
    }

    /** The viewer name ({@code MPR}, {@code VOLUME_3D}…), null for the viewer of the series. */
    public String viewer() {
      return text(extension.get("viewer")); // NON-NLS
    }

    public void setViewer(String viewer) {
      put(extension, "viewer", viewer); // NON-NLS
    }

    /** The key of the screen role the cell is hung on, null for the screen of its step. */
    public String screen() {
      String role = ImageBoxPositions.roleOf(text(extension.get("screen"))); // NON-NLS
      return role.isEmpty() ? null : role;
    }

    /** A member of the display set extension ({@code repeat}, {@code shared}…), null if absent. */
    public JsonValue extension(String member) {
      return extension.get(member);
    }

    public void setExtension(String member, JsonValue value) {
      if (value == null || value == JsonValue.NULL) {
        extension.remove(member);
      } else {
        extension.put(member, value);
      }
    }

    /** A text member of {@code display} ({@code preset}, {@code colorMap}…), null if absent. */
    public String display(String member) {
      return extension.get(W_DISPLAY) instanceof JsonObject display
          ? text(display.get(member))
          : null;
    }

    public void setDisplay(String member, String value) {
      JsonObjectBuilder display =
          extension.get(W_DISPLAY) instanceof JsonObject current
              ? JsonUtil.createObjectBuilder(current)
              : JsonUtil.createObjectBuilder();
      if (value == null || value.isBlank()) {
        display.remove(member);
      } else {
        display.add(member, value.trim());
      }
      JsonObject built = display.build();
      if (built.isEmpty()) {
        extension.remove(W_DISPLAY);
      } else {
        extension.put(W_DISPLAY, built);
      }
    }

    public boolean inverted() {
      return "Y".equalsIgnoreCase(text(dicom.get("ShowGrayscaleInverted"))); // NON-NLS
    }

    public void setInverted(boolean inverted) {
      put(dicom, "ShowGrayscaleInverted", inverted ? "Y" : null); // NON-NLS
    }

    /** One of {@link #SORTS}, null for the order of the series or a sort the draft keeps as is. */
    public String sort() {
      List<JsonObject> sorting = objects(dicom.get(SORTING));
      if (sorting.isEmpty()) {
        return null;
      }
      JsonObject first = sorting.getFirst();
      String category = text(first.get("SortByCategory")); // NON-NLS
      if ("ALONG_AXIS".equalsIgnoreCase(category)) { // NON-NLS
        return SORTS.get(0);
      }
      if ("BY_ACQ_TIME".equalsIgnoreCase(category)) { // NON-NLS
        return SORTS.get(1);
      }
      return "00200013".equals(text(first.get("SelectorAttribute")))
          ? SORTS.get(2)
          : null; // NON-NLS
    }

    public boolean sortDecreasing() {
      List<JsonObject> sorting = objects(dicom.get(SORTING));
      return !sorting.isEmpty()
          && "DECREASING"
              .equalsIgnoreCase(text(sorting.getFirst().get("SortingDirection"))); // NON-NLS
    }

    /** Orders the images of the cell; a null sort gives the order of the series back. */
    public void setSort(String sort, boolean decreasing) {
      if (sort == null || !SORTS.contains(sort)) {
        dicom.remove(SORTING);
        return;
      }
      JsonObjectBuilder item = JsonUtil.createObjectBuilder();
      switch (SORTS.indexOf(sort)) {
        case 0 -> item.add("SortByCategory", "ALONG_AXIS"); // NON-NLS
        case 1 -> item.add("SortByCategory", "BY_ACQ_TIME"); // NON-NLS
        default ->
            item.add("SelectorAttribute", "00200013") // NON-NLS
                .add("SelectorValueNumber", 1); // NON-NLS
      }
      item.add("SortingDirection", decreasing ? "DECREASING" : "INCREASING"); // NON-NLS
      dicom.put(SORTING, JsonUtil.createArrayBuilder().add(item).build());
    }

    /** {@code LEFT}, {@code CENTER} or {@code RIGHT}, null when the protocol says nothing. */
    public String horizontalJustification() {
      return text(dicom.get("DisplaySetHorizontalJustification")); // NON-NLS
    }

    public void setHorizontalJustification(String side) {
      put(dicom, "DisplaySetHorizontalJustification", side); // NON-NLS
    }

    /** {@code TOP}, {@code CENTER} or {@code BOTTOM}, null when the protocol says nothing. */
    public String verticalJustification() {
      return text(dicom.get("DisplaySetVerticalJustification")); // NON-NLS
    }

    public void setVerticalJustification(String side) {
      put(dicom, "DisplaySetVerticalJustification", side); // NON-NLS
    }

    /** The columns of images the cell shows at once, 1 for a stack. */
    public int tileColumns() {
      return tile("ImageBoxTileHorizontalDimension"); // NON-NLS
    }

    /** The rows of images the cell shows at once, 1 for a stack. */
    public int tileRows() {
      return tile("ImageBoxTileVerticalDimension"); // NON-NLS
    }

    private int tile(String member) {
      List<JsonObject> boxes = objects(dicom.get(BOXES));
      if (boxes.isEmpty()
          || !"TILED"
              .equalsIgnoreCase(text(boxes.getFirst().get("ImageBoxLayoutType")))) { // NON-NLS
        return 1;
      }
      return boxes.getFirst().get(member) instanceof JsonNumber n ? Math.max(1, n.intValue()) : 1;
    }

    /** Shows that many images of the series side by side in the cell; 1 x 1 is a stack. */
    public void setTiles(int columns, int rows) {
      List<JsonObject> boxes = objects(dicom.get(BOXES));
      JsonObjectBuilder box =
          boxes.isEmpty()
              ? JsonUtil.createObjectBuilder().add("ImageBoxNumber", 1) // NON-NLS
              : JsonUtil.createObjectBuilder(boxes.getFirst());
      box.remove("ImageBoxLayoutType"); // NON-NLS
      box.remove("ImageBoxTileHorizontalDimension"); // NON-NLS
      box.remove("ImageBoxTileVerticalDimension"); // NON-NLS
      if (columns > 1 || rows > 1) {
        box.add("ImageBoxLayoutType", "TILED") // NON-NLS
            .add("ImageBoxTileHorizontalDimension", Math.max(1, columns)) // NON-NLS
            .add("ImageBoxTileVerticalDimension", Math.max(1, rows)); // NON-NLS
      }
      JsonArrayBuilder array = JsonUtil.createArrayBuilder().add(box);
      boxes.stream().skip(1).forEach(array::add);
      dicom.put(BOXES, array.build());
    }
  }

  /** A reading step: the cells hung together, in the order they take in the grid. */
  public static final class Step {
    private String label;
    private String uiProfile;
    private final List<Cell> cells = new ArrayList<>();
    private ComponentGrid layout;

    private Step() {}

    /** The name of the step, null when the protocol gives none. */
    public String label() {
      return label;
    }

    public void setLabel(String label) {
      this.label = label == null || label.isBlank() ? null : label.trim();
    }

    /** The UI profile of the step, null for the one of the protocol. */
    public String uiProfile() {
      return uiProfile;
    }

    public void setUiProfile(String profile) {
      this.uiProfile = profile == null || profile.isBlank() ? null : profile.trim();
    }

    /** The cells in order, not to be modified: the draft adds, removes and moves them. */
    public List<Cell> cells() {
      return List.copyOf(cells);
    }

    /** The id of the grid the step hangs in ({@code 2x3}, {@code 2x2_m1.1-2x1_c60-40}). */
    public String grid() {
      return layout().id();
    }

    /** Whether the step names its grid, in place of the one derived from its number of cells. */
    public boolean hasOwnGrid() {
      return layout != null && layout.cellCount() >= cells.size();
    }

    /**
     * The grid of the step: its own when it has a place for every cell, else the uniform grid the
     * engine derives. The cells take its places in order, a merged place counting once.
     */
    public ComponentGrid layout() {
      return hasOwnGrid() ? layout : derivedGrid(cells.size());
    }

    /** Leaves the grid to the engine again: the uniform grid of the number of cells. */
    public void resetGrid() {
      layout = null;
    }

    /** Whether the columns or the rows of the grid have sizes of their own. */
    public boolean isSized() {
      ComponentGrid grid = layout();
      return !grid.columnWeights().isEmpty() || !grid.rowWeights().isEmpty();
    }

    /**
     * Sizes the columns and the rows: one relative weight per column and per row, an empty list for
     * equal sizes.
     */
    public boolean setSizes(List<Integer> columnWeights, List<Integer> rowWeights) {
      ComponentGrid grid = layout();
      if ((!columnWeights.isEmpty() && columnWeights.size() != grid.cols())
          || (!rowWeights.isEmpty() && rowWeights.size() != grid.rows())
          || columnWeights.stream().anyMatch(w -> w < 1)
          || rowWeights.stream().anyMatch(w -> w < 1)) {
        return false;
      }
      layout =
          new ComponentGrid(
              grid.rows(),
              grid.cols(),
              Map.of(),
              grid.spans(),
              reduced(columnWeights),
              reduced(rowWeights));
      return true;
    }

    /**
     * Splits the place of a cell in two, side by side or one above the other; the other cells keep
     * their size. A place that covers one column (or row) gets a new one, which the places beside
     * it then cover too.
     *
     * @return the rank of the new place among the places of the grid, -1 when the grid is full
     */
    private int splitPlace(Cell cell, boolean down) {
      ComponentGrid grid = layout();
      int index = cells.indexOf(cell);
      if (index < 0 || index >= grid.cellCount()) {
        return -1;
      }
      Places places = new Places(grid);
      Span p = places.list.get(index);
      int span = down ? p.rowSpan() : p.colSpan();
      int head = 1;
      if (span >= 2) {
        head = (span + 1) / 2;
      } else {
        if ((down ? places.rows : places.cols) >= CustomLayouts.MAX_GRID) {
          return -1;
        }
        places.insertLine(down ? p.row() : p.col(), down, index);
        span = 2;
      }
      Span second =
          down
              ? new Span(p.row() + head, p.col(), span - head, p.colSpan())
              : new Span(p.row(), p.col() + head, p.rowSpan(), span - head);
      places.list.set(
          index,
          down
              ? new Span(p.row(), p.col(), head, p.colSpan())
              : new Span(p.row(), p.col(), p.rowSpan(), head));
      places.list.add(second);
      layout = places.build();
      return layout.cells().indexOf(second);
    }

    /**
     * What merging a cell with the place on its right, or below it, gives: one place over both and
     * over the places that reach into it, whose cells leave the step.
     */
    private Merge merge(Cell cell, boolean down) {
      ComponentGrid grid = layout();
      int index = cells.indexOf(cell);
      if (index < 0 || index >= grid.cellCount()) {
        return null;
      }
      Places places = new Places(grid);
      Span p = places.list.get(index);
      int row = down ? p.row() + p.rowSpan() : p.row();
      int col = down ? p.col() : p.col() + p.colSpan();
      if (row >= places.rows || col >= places.cols) {
        return null;
      }
      int r0 = p.row();
      int c0 = p.col();
      int r1 = Math.max(p.row() + p.rowSpan(), row + 1);
      int c1 = Math.max(p.col() + p.colSpan(), col + 1);
      boolean grown = true;
      while (grown) {
        grown = false;
        for (Span q : places.list) {
          if (q.row() < r1
              && r0 < q.row() + q.rowSpan()
              && q.col() < c1
              && c0 < q.col() + q.colSpan()) {
            int nr0 = Math.min(r0, q.row());
            int nc0 = Math.min(c0, q.col());
            int nr1 = Math.max(r1, q.row() + q.rowSpan());
            int nc1 = Math.max(c1, q.col() + q.colSpan());
            grown |= nr0 != r0 || nc0 != c0 || nr1 != r1 || nc1 != c1;
            r0 = nr0;
            c0 = nc0;
            r1 = nr1;
            c1 = nc1;
          }
        }
      }
      List<Span> kept = new ArrayList<>();
      List<Cell> owners = new ArrayList<>();
      List<Cell> dropped = new ArrayList<>();
      for (int i = 0; i < places.list.size(); i++) {
        Span q = places.list.get(i);
        Cell owner = i < cells.size() ? cells.get(i) : null;
        boolean inside = q.row() >= r0 && q.col() >= c0 && q.row() < r1 && q.col() < c1;
        if (!inside) {
          kept.add(q);
          owners.add(owner);
        } else if (owner != null && owner != cell) {
          dropped.add(owner);
        }
      }
      kept.add(new Span(r0, c0, r1 - r0, c1 - c0));
      owners.add(cell);
      places.list.clear();
      places.list.addAll(kept);
      places.dropUnusedLines();
      List<Integer> order = new ArrayList<>();
      for (int i = 0; i < places.list.size(); i++) {
        order.add(i);
      }
      int columns = places.cols;
      order.sort(
          java.util.Comparator.comparingInt(
              i -> places.list.get(i).row() * columns + places.list.get(i).col()));
      List<Cell> remaining = new ArrayList<>();
      for (int i : order) {
        if (owners.get(i) != null) {
          remaining.add(owners.get(i));
        }
      }
      return new Merge(places.build(), remaining, dropped);
    }

    /**
     * A cell more or less: a uniform grid of its own that no longer has one place per cell is left
     * to the engine again, another grid gets a row when it has no place left.
     */
    private void resized() {
      if (layout == null) {
        return;
      }
      if (layout.isPlain()) {
        if (layout.cellCount() != cells.size()) {
          layout = null;
        }
      } else if (layout.cellCount() < cells.size()) {
        layout =
            layout.rows() >= CustomLayouts.MAX_GRID
                ? null
                : new ComponentGrid(
                    layout.rows() + 1,
                    layout.cols(),
                    Map.of(),
                    layout.spans(),
                    layout.columnWeights(),
                    List.of());
      }
    }

    /** Whether the grid of the step is another than the one derived from its number of cells. */
    public boolean isCustomGrid() {
      return stored() != null;
    }

    /** What the entry stores: nothing for the grid the engine derives anyway. */
    private String stored() {
      if (!hasOwnGrid()) {
        return null;
      }
      String id = layout.id();
      return id.equals(HangingEngine.gridFor(cells.size())) ? null : id;
    }
  }

  /** The outcome of a merge: the grid, the cells left in the order of its places, the others. */
  private record Merge(ComponentGrid grid, List<Cell> cells, List<Cell> dropped) {}

  /** The places of a grid as rectangles, with the sizes of its columns and rows. */
  private static final class Places {
    private int rows;
    private int cols;
    private final List<Span> list;
    private List<Integer> columnWeights;
    private List<Integer> rowWeights;

    private Places(ComponentGrid grid) {
      rows = grid.rows();
      cols = grid.cols();
      list = new ArrayList<>(grid.cells());
      columnWeights = full(grid.columnWeights(), cols);
      rowWeights = full(grid.rowWeights(), rows);
    }

    private static List<Integer> full(List<Integer> weights, int count) {
      return weights.isEmpty()
          ? new ArrayList<>(java.util.Collections.nCopies(count, 1))
          : new ArrayList<>(weights);
    }

    /**
     * Cuts a column (or a row) in two halves: the places that cover it cover both, but the place
     * that is split.
     */
    private void insertLine(int at, boolean row, int split) {
      for (int i = 0; i < list.size(); i++) {
        Span q = list.get(i);
        int start = row ? q.row() : q.col();
        int length = row ? q.rowSpan() : q.colSpan();
        if (i == split) {
          continue;
        }
        if (start > at) {
          start++;
        } else if (start + length > at) {
          length++;
        }
        list.set(
            i,
            row
                ? new Span(start, q.col(), length, q.colSpan())
                : new Span(q.row(), start, q.rowSpan(), length));
      }
      List<Integer> weights = row ? rowWeights : columnWeights;
      List<Integer> cut = new ArrayList<>();
      for (int k = 0; k < weights.size(); k++) {
        if (k == at) {
          cut.add(weights.get(k));
          cut.add(weights.get(k));
        } else {
          cut.add(weights.get(k) * 2);
        }
      }
      if (row) {
        rowWeights = cut;
        rows++;
      } else {
        columnWeights = cut;
        cols++;
      }
    }

    /** Joins the columns and the rows that no place separates any more. */
    private void dropUnusedLines() {
      for (int line = cols - 1; line >= 1; line--) {
        int at = line;
        if (list.stream().noneMatch(q -> q.col() == at)) {
          list.replaceAll(
              q ->
                  q.col() > at
                      ? new Span(q.row(), q.col() - 1, q.rowSpan(), q.colSpan())
                      : q.col() + q.colSpan() > at
                          ? new Span(q.row(), q.col(), q.rowSpan(), q.colSpan() - 1)
                          : q);
          columnWeights.set(at - 1, columnWeights.get(at - 1) + columnWeights.remove(at));
          cols--;
        }
      }
      for (int line = rows - 1; line >= 1; line--) {
        int at = line;
        if (list.stream().noneMatch(q -> q.row() == at)) {
          list.replaceAll(
              q ->
                  q.row() > at
                      ? new Span(q.row() - 1, q.col(), q.rowSpan(), q.colSpan())
                      : q.row() + q.rowSpan() > at
                          ? new Span(q.row(), q.col(), q.rowSpan() - 1, q.colSpan())
                          : q);
          rowWeights.set(at - 1, rowWeights.get(at - 1) + rowWeights.remove(at));
          rows--;
        }
      }
    }

    private ComponentGrid build() {
      return new ComponentGrid(
          rows,
          cols,
          Map.of(),
          list.stream().filter(q -> q.rowSpan() * q.colSpan() > 1).toList(),
          reduced(columnWeights),
          reduced(rowWeights));
    }
  }

  /** Weights in their simplest form: none when they are equal, never over three digits. */
  private static List<Integer> reduced(List<Integer> weights) {
    if (weights.isEmpty() || weights.stream().distinct().count() == 1) {
      return List.of();
    }
    int gcd = 0;
    for (int w : weights) {
      gcd = java.math.BigInteger.valueOf(gcd).gcd(java.math.BigInteger.valueOf(w)).intValue();
    }
    int divisor = Math.max(1, gcd);
    List<Integer> list = weights.stream().map(w -> w / divisor).toList();
    int max = list.stream().mapToInt(Integer::intValue).max().orElse(1);
    return max <= 999
        ? list
        : list.stream().map(w -> Math.max(1, (int) Math.round(w * 999.0 / max))).toList();
  }

  /** The grid derived from a number of cells, the largest one when they are too many for any. */
  private static ComponentGrid derivedGrid(int cells) {
    return gridOf(HangingEngine.gridFor(Math.min(cells, ImageBoxPositions.MAX_CELLS)));
  }

  /** The grid a step names, null when the text is no grid of viewports the viewer can build. */
  private static ComponentGrid gridOf(String id) {
    return ImageBoxPositions.gridOf(id);
  }

  private String id;
  private final Map<String, JsonValue> entry;
  private final Map<String, JsonValue> dicom;
  private final Map<String, JsonValue> weasis;
  private final List<Rule> rules = new ArrayList<>();
  private final List<Step> steps = new ArrayList<>();

  private ProtocolDraft(JsonObject json) {
    this.id = json.getString(ListDocument.ID, null);
    this.entry = new LinkedHashMap<>(json);
    JsonObject d =
        json.get(ProtocolJson.DICOM) instanceof JsonObject o ? o : JsonValue.EMPTY_JSON_OBJECT;
    JsonObject w =
        json.get(ProtocolJson.WEASIS) instanceof JsonObject o ? o : JsonValue.EMPTY_JSON_OBJECT;
    this.dicom = new LinkedHashMap<>(d);
    this.weasis = new LinkedHashMap<>(w);
    read(d, w);
  }

  /**
   * The draft of an entry.
   *
   * @throws IllegalArgumentException when the entry has no {@code dicom} block or a display set
   *     names an image set the entry does not hold
   */
  public static ProtocolDraft of(JsonObject entry) {
    if (!(entry.get(ProtocolJson.DICOM) instanceof JsonObject)) {
      throw new IllegalArgumentException("The protocol entry has no dicom block");
    }
    return new ProtocolDraft(entry);
  }

  /** The draft of a new protocol: one step with one cell showing the best series. */
  public static ProtocolDraft blank(String id, String name, List<String> modalities, String cell) {
    return of(ProtocolScaffold.entry(id, name, modalities, List.of(List.of(cell))));
  }

  private void read(JsonObject d, JsonObject w) {
    JsonObject setExtensions =
        w.get(W_IMAGE_SETS) instanceof JsonObject o ? o : JsonValue.EMPTY_JSON_OBJECT;
    Map<Integer, Rule> byNumber = new HashMap<>();
    int index = 0;
    for (JsonObject item : objects(d.get(IMAGE_SETS))) {
      index++;
      int number = index;
      List<JsonObject> time = objects(item.get(TIME_BASED));
      if (!time.isEmpty() && time.getFirst().get(IMAGE_SET_NUMBER) instanceof JsonNumber n) {
        number = n.intValue();
      }
      Rule rule =
          new Rule(
              number,
              item,
              setExtensions.get(String.valueOf(number)) instanceof JsonObject o ? o : null);
      rules.add(rule);
      byNumber.putIfAbsent(number, rule);
    }
    JsonObject cellExtensions =
        w.get(W_DISPLAY_SETS) instanceof JsonObject o ? o : JsonValue.EMPTY_JSON_OBJECT;
    JsonObject stepProfiles =
        w.get(W_STEPS) instanceof JsonObject o ? o : JsonValue.EMPTY_JSON_OBJECT;
    JsonObject stepLayouts =
        w.get(W_LAYOUTS) instanceof JsonObject o ? o : JsonValue.EMPTY_JSON_OBJECT;
    Map<Integer, Step> byGroup = new java.util.TreeMap<>();
    Map<Integer, Cell> cellByNumber = new HashMap<>();
    Map<Integer, List<double[]>> boxPositions = new HashMap<>();
    int position = 0;
    for (JsonObject item : objects(d.get(DISPLAY_SETS))) {
      position++;
      int number = item.get(DISPLAY_SET_NUMBER) instanceof JsonNumber n ? n.intValue() : position;
      int set = item.get(IMAGE_SET_NUMBER) instanceof JsonNumber n ? n.intValue() : 0;
      Rule rule = byNumber.get(set);
      if (rule == null) {
        throw new IllegalArgumentException(
            "Display set " + number + " names the image set " + set + ", which does not exist");
      }
      int group = item.get(GROUP) instanceof JsonNumber n ? n.intValue() : 1;
      Step step =
          byGroup.computeIfAbsent(
              group,
              g -> {
                Step s = new Step();
                s.uiProfile = text(stepProfiles.get(String.valueOf(g)));
                s.layout = gridOf(text(stepLayouts.get(String.valueOf(g))));
                return s;
              });
      if (step.label == null) {
        step.setLabel(text(item.get(GROUP_LABEL)));
      }
      Cell cell =
          new Cell(
              number,
              item,
              cellExtensions.get(String.valueOf(number)) instanceof JsonObject o ? o : null,
              rule);
      step.cells.add(cell);
      cellByNumber.putIfAbsent(number, cell);
      boxPositions
          .computeIfAbsent(group, g -> new ArrayList<>())
          .add(ImageBoxPositions.positionOf(item));
    }
    // a step that names no grid takes the one the positions of its image boxes describe
    byGroup.forEach(
        (group, step) -> {
          boolean screens =
              step.cells.stream()
                  .anyMatch(
                      cell ->
                          cell.extension.get("screen") instanceof JsonString role // NON-NLS
                              && !ImageBoxPositions.roleOf(role.getString()).isEmpty());
          // not when cells name a screen: the positions then spread the step over its screens
          if (step.layout == null && !screens) {
            step.layout = ImageBoxPositions.grid(boxPositions.get(group)).orElse(null);
          }
        });
    steps.addAll(byGroup.values());
    int link = 0;
    for (JsonObject group : objects(d.get(SCROLLING))) {
      link++;
      if (group.get(SCROLLING_GROUP) instanceof JsonArray numbers) {
        for (JsonValue v : numbers) {
          Cell cell = v instanceof JsonNumber n ? cellByNumber.get(n.intValue()) : null;
          if (cell != null) {
            cell.link = link;
          }
        }
      }
    }
  }

  // ---- the protocol ---------------------------------------------------------------------------

  public String id() {
    return id;
  }

  public void setId(String id) {
    this.id = Objects.requireNonNull(id);
  }

  /**
   * Forgets the SOP Instance UID a protocol read from a DICOM object came with: the protocol as it
   * is edited is another object, and an export gives it a UID of its own. Two objects of different
   * content must never share one.
   */
  public void renewInstance() {
    dicom.remove("SOPInstanceUID"); // NON-NLS
  }

  public String name() {
    return text(dicom.get("HangingProtocolName")); // NON-NLS
  }

  public void setName(String name) {
    put(dicom, "HangingProtocolName", name); // NON-NLS
  }

  /** One of {@link #LEVELS}. */
  public String level() {
    return text(dicom.get("HangingProtocolLevel")); // NON-NLS
  }

  public void setLevel(String level) {
    put(dicom, "HangingProtocolLevel", level); // NON-NLS
  }

  /** Whether the protocol is a candidate for the studies it fits. */
  public boolean enabled() {
    return !JsonValue.FALSE.equals(entry.get(HangingEngine.ENABLED));
  }

  public void setEnabled(boolean enabled) {
    if (enabled) {
      entry.remove(HangingEngine.ENABLED);
    } else {
      entry.put(HangingEngine.ENABLED, JsonValue.FALSE);
    }
  }

  /** Whether the protocol hangs by itself the studies it fits best, or waits to be asked for. */
  public boolean automatic() {
    return !JsonValue.FALSE.equals(weasis.get(WeasisExtensions.AUTOMATIC));
  }

  public void setAutomatic(boolean automatic) {
    if (automatic) {
      weasis.remove(WeasisExtensions.AUTOMATIC);
    } else {
      weasis.put(WeasisExtensions.AUTOMATIC, JsonValue.FALSE);
    }
  }

  /** The modalities the protocol is defined for, in order. */
  public List<String> modalities() {
    List<String> list = new ArrayList<>();
    for (JsonObject definition : objects(dicom.get(DEFINITIONS))) {
      String modality = text(definition.get(MODALITY));
      if (modality != null && !list.contains(modality)) {
        list.add(modality);
      }
    }
    return list;
  }

  /**
   * Defines the protocol for other modalities: the definitions keep what else they say (anatomy,
   * laterality) and the rules of the cells follow.
   */
  public void setModalities(List<String> modalities) {
    List<String> upper =
        modalities.stream()
            .map(m -> m.trim().toUpperCase(Locale.ROOT))
            .filter(m -> !m.isEmpty())
            .distinct()
            .toList();
    if (upper.isEmpty() || upper.equals(modalities())) {
      return;
    }
    List<JsonObject> current = objects(dicom.get(DEFINITIONS));
    JsonObject model = current.isEmpty() ? JsonValue.EMPTY_JSON_OBJECT : current.getFirst();
    JsonArrayBuilder definitions = JsonUtil.createArrayBuilder();
    for (String modality : upper) {
      definitions.add(JsonUtil.createObjectBuilder(model).add(MODALITY, modality));
    }
    // a rule with a modality of its own (the CT of a PET/CT protocol) keeps it: only the rules
    // that followed the modalities of the protocol follow them again
    Set<String> before = Set.copyOf(modalities());
    dicom.put(DEFINITIONS, definitions.build());
    for (Rule rule : rules) {
      Set<String> own = rule.ownModalities();
      if (own.isEmpty() || own.equals(before)) {
        rule.modalities(upper);
      }
    }
  }

  /**
   * A coded body region of the definitions of a protocol.
   *
   * @param scheme the coding scheme designator ({@code SCT})
   * @param code the code value
   * @param meaning the code meaning, null when the protocol gives none
   */
  public record Region(String scheme, String code, String meaning) {}

  /** The sides a definition names: right, left, both, unpaired. */
  public static final List<String> LATERALITIES = List.of("R", "L", "B", "U"); // NON-NLS

  private static final String REGIONS = "AnatomicRegionSequence"; // NON-NLS
  private static final String LATERALITY = "Laterality"; // NON-NLS

  /**
   * The body region the protocol is defined for: the first region its definitions name, null when
   * they name none and the protocol applies whatever the region.
   */
  public Region anatomy() {
    for (JsonObject definition : objects(dicom.get(DEFINITIONS))) {
      for (JsonObject code : objects(definition.get(REGIONS))) {
        String value = text(code.get("CodeValue")); // NON-NLS
        if (value != null) {
          return new Region(
              text(code.get("CodingSchemeDesignator")), // NON-NLS
              value,
              text(code.get("CodeMeaning"))); // NON-NLS
        }
      }
    }
    return null;
  }

  /**
   * Defines the protocol for a body region, or for any with null: every definition names that
   * region alone. A protocol without definition gets one, which then applies to that region
   * whatever the modality.
   */
  public void setAnatomy(Region region) {
    JsonValue regions = null;
    if (region != null && region.code() != null && !region.code().isBlank()) {
      JsonObjectBuilder code =
          JsonUtil.createObjectBuilder()
              .add("CodeValue", region.code().trim()) // NON-NLS
              .add(
                  "CodingSchemeDesignator", // NON-NLS
                  region.scheme() == null || region.scheme().isBlank() ? "SCT" : region.scheme());
      if (region.meaning() != null && !region.meaning().isBlank()) {
        code.add("CodeMeaning", region.meaning()); // NON-NLS
      }
      regions = JsonUtil.createArrayBuilder().add(code).build();
    }
    define(REGIONS, regions);
  }

  /** The side the protocol is defined for, one of {@link #LATERALITIES}, null for any. */
  public String laterality() {
    for (JsonObject definition : objects(dicom.get(DEFINITIONS))) {
      String side = text(definition.get(LATERALITY));
      if (side != null) {
        return side.toUpperCase(Locale.ROOT);
      }
    }
    return null;
  }

  /**
   * Defines the protocol for the images of a side, or of any with null.
   *
   * @throws IllegalArgumentException when the text is none of {@link #LATERALITIES}
   */
  public void setLaterality(String side) {
    String value = side == null || side.isBlank() ? null : side.trim().toUpperCase(Locale.ROOT);
    if (value != null && !LATERALITIES.contains(value)) {
      throw new IllegalArgumentException("not a laterality: " + side); // NON-NLS
    }
    define(LATERALITY, value == null ? null : JsonUtil.createValue(value));
  }

  /** Sets a member of every definition of the protocol, or removes it with null. */
  private void define(String member, JsonValue value) {
    List<JsonObject> current = objects(dicom.get(DEFINITIONS));
    if (current.isEmpty()) {
      if (value == null) {
        return;
      }
      current = List.of(JsonValue.EMPTY_JSON_OBJECT);
    }
    JsonArrayBuilder definitions = JsonUtil.createArrayBuilder();
    boolean kept = false;
    for (JsonObject definition : current) {
      JsonObjectBuilder changed = JsonUtil.createObjectBuilder(definition);
      if (value == null) {
        changed.remove(member);
      } else {
        changed.add(member, value);
      }
      JsonObject built = changed.build();
      if (!built.isEmpty()) {
        definitions.add(built);
        kept = true;
      }
    }
    if (kept) {
      dicom.put(DEFINITIONS, definitions.build());
    } else {
      dicom.remove(DEFINITIONS); // the definition said nothing else: a protocol of last resort
    }
  }

  /** The UI profile of the protocol, null for none. */
  public String uiProfile() {
    return text(weasis.get("uiProfile")); // NON-NLS
  }

  public void setUiProfile(String profile) {
    put(weasis, "uiProfile", profile); // NON-NLS
  }

  // ---- steps, cells and rules ----------------------------------------------------------------

  public List<Step> steps() {
    return List.copyOf(steps);
  }

  /** The rules the cells can show, the ones no cell shows included. */
  public List<Rule> rules() {
    return List.copyOf(rules);
  }

  /** The cells that show a rule, over every step. */
  public List<Cell> cellsOf(Rule rule) {
    return steps.stream().flatMap(s -> s.cells.stream()).filter(c -> c.rule == rule).toList();
  }

  /** Adds a step with one cell after the last one. */
  public Step addStep(String cellLabel) {
    Step step = new Step();
    steps.add(step);
    addCell(step, cellLabel);
    return step;
  }

  /**
   * The link groups of a step: the numbers its cells carry, in the order of the first cell of each
   * group. The cells of a group scroll together; a group of one cell is not written.
   */
  public List<Integer> linksOf(Step step) {
    List<Integer> links = new ArrayList<>();
    for (Cell cell : step.cells) {
      if (cell.link != null && !links.contains(cell.link)) {
        links.add(cell.link);
      }
    }
    return links;
  }

  /** The cells of a link group of a step, in their order. */
  public List<Cell> linked(Step step, int link) {
    return step.cells.stream().filter(c -> c.link != null && c.link == link).toList();
  }

  /** A link number no cell of the protocol carries, for a new group. */
  public int newLink() {
    int max = 0;
    for (Step step : steps) {
      for (Cell cell : step.cells) {
        max = cell.link == null ? max : Math.max(max, cell.link);
      }
    }
    return max + 1;
  }

  /**
   * Hangs a cell on the screen of a role, or on the screen of its step again with null. When no
   * cell names a role any more, the screen definitions written for the roles, equal strips side by
   * side, leave the protocol, as they do when it is written.
   *
   * @throws IllegalArgumentException when the text is no screen role
   */
  public void setScreen(Cell cell, String role) {
    if (role == null || role.isBlank()) {
      cell.extension.remove("screen"); // NON-NLS
    } else {
      cell.extension.put("screen", JsonUtil.createValue(ScreenRole.parse(role).key())); // NON-NLS
    }
    boolean named = steps.stream().flatMap(s -> s.cells.stream()).anyMatch(c -> c.screen() != null);
    if (!named) {
      List<double[]> defined = new ArrayList<>();
      for (JsonObject screen : objects(dicom.get(SCREENS))) {
        defined.add(
            screen.get(ImageBoxPositions.POSITION) instanceof JsonArray values
                    && values.stream().allMatch(JsonNumber.class::isInstance)
                ? values.stream().mapToDouble(v -> ((JsonNumber) v).doubleValue()).toArray()
                : null);
      }
      if (ImageBoxPositions.areStrips(defined)) {
        dicom.remove(SCREENS);
      }
    }
  }

  private static final String SCREENS = "NominalScreenDefinitionSequence"; // NON-NLS

  /**
   * A screen of a reading step, as it is hung on a workstation that has it.
   *
   * @param role the key of the screen role, an empty text for the screen of the step
   * @param area the place of the screen in the area of the step: {@code left, top, right, bottom}
   *     as shares of its width and of its height, the top at 0
   * @param grid the grid the cells of the screen are hung in, null when they keep their place in
   *     the grid of the step, which the area of the screen only outlines
   * @param cells the cells of the screen, in their order
   */
  public record ScreenView( // NOSONAR a carrier, never compared
      String role, double[] area, ComponentGrid grid, List<Cell> cells) {
    public ScreenView {
      cells = List.copyOf(cells);
    }
  }

  /**
   * The screens the cells of a step are hung on, none when the step is on one screen that no cell
   * names. Cells that name a screen role give a screen per role, the screen of the step first, side
   * by side, each one in the grid derived from the number of its cells, the one hung there. A
   * protocol that defines nominal screens without naming a role, as one of another application
   * does, gives the screens its cells sit on in the grid of the step: the second one is hung on the
   * first viewer screen, the next ones on the second.
   */
  public List<ScreenView> screensOf(Step step) {
    Map<String, List<Cell>> named = new LinkedHashMap<>();
    for (Cell cell : step.cells) {
      String role =
          cell.extension.get("screen") instanceof JsonString text // NON-NLS
              ? ImageBoxPositions.roleOf(text.getString())
              : "";
      named.computeIfAbsent(role, r -> new ArrayList<>()).add(cell);
    }
    if (named.keySet().stream().anyMatch(role -> !role.isEmpty())) {
      List<String> roles = new ArrayList<>();
      if (named.containsKey("")) {
        roles.add("");
      }
      for (ScreenRole role : ScreenRole.values()) {
        if (named.containsKey(role.key())) {
          roles.add(role.key());
        }
      }
      List<ScreenView> screens = new ArrayList<>();
      for (int k = 0; k < roles.size(); k++) {
        List<Cell> cells = named.get(roles.get(k));
        screens.add(
            new ScreenView(
                roles.get(k),
                new double[] {(double) k / roles.size(), 0, (double) (k + 1) / roles.size(), 1},
                roles.size() == 1 ? step.layout() : derivedGrid(cells.size()),
                cells));
      }
      return screens;
    }
    // the nominal screens: where the image boxes will be written, in the grid of the step
    List<double[]> defined = new ArrayList<>();
    for (JsonObject screen : objects(dicom.get(SCREENS))) {
      if (screen.get(ImageBoxPositions.POSITION) instanceof JsonArray values
          && values.size() == 4
          && values.stream().allMatch(JsonNumber.class::isInstance)) {
        double[] p = values.stream().mapToDouble(v -> ((JsonNumber) v).doubleValue()).toArray();
        if (p[2] > p[0] && p[1] > p[3]) {
          defined.add(new double[] {p[0], 1 - p[1], p[2], 1 - p[3]});
        }
      }
    }
    if (defined.size() < 2) {
      return List.of();
    }
    defined.sort(
        java.util.Comparator.comparingDouble((double[] p) -> p[0]).thenComparing(p -> p[1]));
    List<double[]> places = step.layout().rectangles();
    Map<Integer, List<Cell>> onScreen = new java.util.TreeMap<>();
    for (int i = 0; i < step.cells.size(); i++) {
      double x = (places.get(i)[0] + places.get(i)[2]) / 2;
      double y = (places.get(i)[1] + places.get(i)[3]) / 2;
      int screen = -1;
      for (int k = 0; k < defined.size() && screen < 0; k++) {
        double[] p = defined.get(k);
        if (x >= p[0] && x <= p[2] && y >= p[1] && y <= p[3]) {
          screen = k;
        }
      }
      if (screen < 0) {
        return List.of();
      }
      onScreen.computeIfAbsent(screen, k -> new ArrayList<>()).add(step.cells.get(i));
    }
    if (onScreen.size() < 2) {
      return List.of();
    }
    List<ScreenView> screens = new ArrayList<>();
    for (Map.Entry<Integer, List<Cell>> entry : onScreen.entrySet()) {
      String role =
          screens.isEmpty()
              ? ""
              : (screens.size() == 1 ? ScreenRole.VIEWER_1 : ScreenRole.VIEWER_2).key();
      screens.add(new ScreenView(role, defined.get(entry.getKey()), null, entry.getValue()));
    }
    return screens;
  }

  /** Removes a step and its cells; the last step stays. */
  public boolean removeStep(Step step) {
    if (steps.size() < 2 || !steps.remove(step)) {
      return false;
    }
    dropUnusedRules();
    return true;
  }

  /** Moves a step earlier (negative) or later in the reading order. */
  public boolean moveStep(Step step, int delta) {
    return move(steps, step, delta);
  }

  /** A new rule on the current study that keeps the series a reader looks at. */
  public Rule addRule(String label) {
    List<String> modalities = modalities();
    Rule rule = new Rule(0, ProtocolScaffold.imageSet(0, false, modalities).build(), null);
    rule.setLabel(label);
    List<FeatureSelector> selectors = new ArrayList<>();
    if (modalities.size() > 1) {
      selectors.add(FeatureSelector.match(Key.MODALITY, modalities.toArray(String[]::new)));
    }
    selectors.add(
        FeatureSelector.noMatch(Key.ROLE, ProtocolScaffold.NOT_READ.toArray(String[]::new)));
    rule.setSelectors(selectors);
    rules.add(rule);
    return rule;
  }

  /** Adds a cell with its own new rule at the end of a step. */
  public Cell addCell(Step step, String label) {
    return addCell(step, label, addRule(label));
  }

  /** Adds a cell that shows an existing rule at the end of a step. */
  public Cell addCell(Step step, String label, Rule rule) {
    JsonObject item =
        JsonUtil.createObjectBuilder()
            .add("DisplaySetLabel", label) // NON-NLS
            .add(
                BOXES,
                JsonUtil.createArrayBuilder()
                    .add(JsonUtil.createObjectBuilder().add("ImageBoxNumber", 1))) // NON-NLS
            .build();
    Cell cell = new Cell(0, item, null, rule);
    step.cells.add(cell);
    step.resized();
    return cell;
  }

  /**
   * Splits a cell in two, side by side or one above the other: the new half is a cell with a rule
   * of its own, and the other cells keep their size. The step has a grid of its own from then on.
   *
   * @return the new cell, null when the grid cannot be cut further
   */
  public Cell splitCell(Step step, Cell cell, boolean down, String label) {
    int place = step.splitPlace(cell, down);
    if (place < 0) {
      return null;
    }
    ComponentGrid grid = step.layout;
    Cell added = addCell(step, label);
    step.layout = grid;
    step.cells.remove(added);
    step.cells.add(Math.min(place, step.cells.size()), added);
    return added;
  }

  /**
   * The cells that leave the step when a cell is merged with the place on its right, or below it;
   * empty when there is no place on that side.
   */
  public Optional<List<Cell>> mergeDrops(Step step, Cell cell, boolean down) {
    return Optional.ofNullable(step.merge(cell, down)).map(m -> List.copyOf(m.dropped()));
  }

  /**
   * Merges a cell with the place on its right, or below it, and with the places that reach into the
   * rectangle of both; their cells leave the step, and their rules when nothing else uses them.
   */
  public boolean mergeCell(Step step, Cell cell, boolean down) {
    Merge merge = step.merge(cell, down);
    if (merge == null) {
      return false;
    }
    step.layout = merge.grid();
    step.cells.clear();
    step.cells.addAll(merge.cells());
    dropUnusedRules();
    return true;
  }

  /**
   * Gives a cell another rule of the protocol; the rule it leaves goes when no other cell or member
   * refers to it, since an image set no display set shows is an error.
   */
  public void assignRule(Cell cell, Rule rule) {
    cell.setRule(rule);
    dropUnusedRules();
  }

  /** Removes a cell, and its rule when no other cell or member refers to it; the last stays. */
  public boolean removeCell(Step step, Cell cell) {
    if (step.cells.size() < 2 || !step.cells.remove(cell)) {
      return false;
    }
    step.resized();
    dropUnusedRules();
    return true;
  }

  /** Moves a cell earlier (negative) or later in the grid of its step. */
  public boolean moveCell(Step step, Cell cell, int delta) {
    return move(step.cells, cell, delta);
  }

  /** Gives a cell a rule of its own, a copy of the one it shares with other cells. */
  public Rule detachRule(Cell cell) {
    Rule shared = cell.rule;
    if (cellsOf(shared).size() < 2) {
      return shared;
    }
    Rule copy =
        new Rule(
            0,
            JsonUtil.createObjectBuilder(shared.dicom).build(),
            JsonUtil.createObjectBuilder(shared.extension).build());
    copy.setLabel(cell.label());
    rules.add(copy);
    cell.rule = copy;
    return copy;
  }

  private static <T> boolean move(List<T> list, T item, int delta) {
    int from = list.indexOf(item);
    int to = from + delta;
    if (from < 0 || to < 0 || to >= list.size() || delta == 0) {
      return false;
    }
    list.remove(from);
    list.add(to, item);
    return true;
  }

  /**
   * A rule stays while a cell shows it, or while a cell needs its series to build what it shows (a
   * derivation, a fusion). A condition is no such need: a cell shown only beside the series of a
   * rule ({@code onlyWith}) loses that condition with the last cell of the rule, or removing the
   * prior of a comparison would leave a cell that still waits for it and an image set nothing
   * shows.
   */
  private void dropUnusedRules() {
    Set<Integer> shown = new HashSet<>();
    for (Rule rule : rules) {
      if (rule.origin > 0 && !cellsOf(rule).isEmpty()) {
        shown.add(rule.origin);
      }
    }
    for (Step step : steps) {
      for (Cell cell : step.cells) {
        if (cell.extension.get("onlyWith") instanceof JsonNumber n // NON-NLS
            && !shown.contains(n.intValue())) {
          cell.extension.remove("onlyWith"); // NON-NLS
        }
      }
    }
    List<Integer> referred = new ArrayList<>();
    for (Step step : steps) {
      for (Cell cell : step.cells) {
        references(JsonUtil.createObjectBuilder(cell.extension).build(), referred);
      }
    }
    rules.removeIf(
        rule -> cellsOf(rule).isEmpty() && (rule.origin == 0 || !referred.contains(rule.origin)));
  }

  private static void references(JsonObject extension, List<Integer> numbers) {
    number(extension.get("onlyWith"), numbers); // NON-NLS
    if (extension.get("derive") instanceof JsonObject derive) { // NON-NLS
      number(derive.get("imageSet"), numbers); // NON-NLS
      number(derive.get("maskImageSet"), numbers); // NON-NLS
    }
    if (extension.get(W_DISPLAY) instanceof JsonObject display
        && display.get("fusion") instanceof JsonObject fusion) { // NON-NLS
      // the base is the image set of the cell itself, written from its rule: no reference
      number(fusion.get("overlay"), numbers); // NON-NLS
    }
  }

  private static void number(JsonValue value, List<Integer> numbers) {
    if (value instanceof JsonNumber n) {
      numbers.add(n.intValue());
    }
  }

  // ---- writing -------------------------------------------------------------------------------

  /** The entry as edited, numbered again. */
  public JsonObject toJson() {
    Map<Rule, Integer> ruleNumber = new java.util.IdentityHashMap<>();
    Map<Integer, Integer> setRenumbered = new HashMap<>();
    JsonArrayBuilder imageSets = JsonUtil.createArrayBuilder();
    JsonObjectBuilder setExtensions = JsonUtil.createObjectBuilder();
    boolean priors = false;
    for (Rule rule : rules) {
      int number = ruleNumber.size() + 1;
      ruleNumber.put(rule, number);
      if (rule.origin > 0) {
        setRenumbered.putIfAbsent(rule.origin, number);
      }
      priors |= rule.prior() != 0;
      imageSets.add(numbered(rule.dicom, number));
      if (!rule.extension.isEmpty()) {
        setExtensions.add(String.valueOf(number), JsonUtil.createObjectBuilder(rule.extension));
      }
    }

    Map<Integer, Integer> cellRenumbered = new HashMap<>();
    int count = 0;
    for (Step step : steps) {
      for (Cell cell : step.cells) {
        count++;
        if (cell.origin > 0) {
          cellRenumbered.putIfAbsent(cell.origin, count);
        }
      }
    }
    JsonArrayBuilder displaySets = JsonUtil.createArrayBuilder();
    JsonObjectBuilder cellExtensions = JsonUtil.createObjectBuilder();
    JsonObjectBuilder stepProfiles = JsonUtil.createObjectBuilder();
    JsonObjectBuilder stepLayouts = JsonUtil.createObjectBuilder();
    boolean laidOut = false;
    Map<String, List<Integer>> links = new LinkedHashMap<>();
    boolean extended = false;
    boolean profiled = false;
    int number = 0;
    for (int s = 0; s < steps.size(); s++) {
      Step step = steps.get(s);
      if (step.uiProfile != null) {
        stepProfiles.add(String.valueOf(s + 1), step.uiProfile);
        profiled = true;
      }
      String grid = step.stored();
      if (grid != null) {
        stepLayouts.add(String.valueOf(s + 1), grid);
        laidOut = true;
      }
      boolean first = true;
      for (Cell cell : step.cells) {
        number++;
        JsonObjectBuilder item = JsonUtil.createObjectBuilder();
        item.add(IMAGE_SET_NUMBER, ruleNumber.get(cell.rule)).add(DISPLAY_SET_NUMBER, number);
        for (Map.Entry<String, JsonValue> member : cell.dicom.entrySet()) {
          String key = member.getKey();
          if (!key.equals(IMAGE_SET_NUMBER)
              && !key.equals(DISPLAY_SET_NUMBER)
              && !key.equals(GROUP)
              && !key.equals(GROUP_LABEL)) {
            item.add(key, member.getValue());
          }
          if (key.equals("DisplaySetLabel")) { // NON-NLS
            item.add(GROUP, s + 1);
            if (first && step.label != null) {
              item.add(GROUP_LABEL, step.label);
            }
          }
        }
        if (!cell.dicom.containsKey("DisplaySetLabel")) { // NON-NLS
          item.add(GROUP, s + 1);
          if (first && step.label != null) {
            item.add(GROUP_LABEL, step.label);
          }
        }
        displaySets.add(item);
        JsonObject extension =
            ownFusionBase(
                renumbered(JsonUtil.createObjectBuilder(cell.extension).build(), setRenumbered),
                ruleNumber.get(cell.rule));
        if (!extension.isEmpty()) {
          cellExtensions.add(String.valueOf(number), extension);
          extended = true;
        }
        if (cell.link != null) {
          links.computeIfAbsent(s + ":" + cell.link, k -> new ArrayList<>()).add(number);
        }
        first = false;
      }
    }

    JsonObjectBuilder d = JsonUtil.createObjectBuilder();
    boolean written = false;
    for (Map.Entry<String, JsonValue> member : dicom.entrySet()) {
      String key = member.getKey();
      switch (key) {
        case IMAGE_SETS -> {
          d.add(IMAGE_SETS, imageSets);
          d.add(DISPLAY_SETS, displaySets);
          written = true;
        }
        case DISPLAY_SETS, SCROLLING, PRIORS -> {
          // written with the image sets, or below
        }
        case NAVIGATION -> {
          JsonArray navigation = navigation(member.getValue(), cellRenumbered);
          if (!navigation.isEmpty()) {
            d.add(NAVIGATION, navigation);
          }
        }
        default -> d.add(key, member.getValue());
      }
    }
    if (!written) {
      d.add(IMAGE_SETS, imageSets);
      d.add(DISPLAY_SETS, displaySets);
    }
    JsonArrayBuilder scrolling = JsonUtil.createArrayBuilder();
    boolean scrolled = false;
    for (List<Integer> group : links.values()) {
      if (group.size() > 1) {
        scrolling.add(
            JsonUtil.createObjectBuilder()
                .add(SCROLLING_GROUP, JsonUtil.createArrayBuilder(group)));
        scrolled = true;
      }
    }
    if (scrolled) {
      d.add(SCROLLING, scrolling);
    }
    if (priors) {
      int referenced = dicom.get(PRIORS) instanceof JsonNumber n ? n.intValue() : 0;
      d.add(PRIORS, Math.max(1, referenced));
    }

    JsonObjectBuilder w = JsonUtil.createObjectBuilder();
    w.add(W_IMAGE_SETS, setExtensions);
    if (extended) {
      w.add(W_DISPLAY_SETS, cellExtensions);
    }
    if (profiled) {
      w.add(W_STEPS, stepProfiles);
    }
    if (laidOut) {
      w.add(W_LAYOUTS, stepLayouts);
    }
    for (Map.Entry<String, JsonValue> member : weasis.entrySet()) {
      String key = member.getKey();
      if (!key.equals(W_IMAGE_SETS)
          && !key.equals(W_DISPLAY_SETS)
          && !key.equals(W_STEPS)
          && !key.equals(W_LAYOUTS)) {
        w.add(key, member.getValue());
      }
    }

    JsonObjectBuilder json =
        JsonUtil.createObjectBuilder()
            .add(ListDocument.ID, id)
            .add(ProtocolJson.SCHEMA_KEY, ProtocolJson.SCHEMA)
            .add(ProtocolJson.DICOM, d)
            .add(ProtocolJson.WEASIS, w);
    for (Map.Entry<String, JsonValue> member : entry.entrySet()) {
      String key = member.getKey();
      if (!key.equals(ListDocument.ID)
          && !key.equals(ProtocolJson.SCHEMA_KEY)
          && !key.equals(ProtocolJson.DICOM)
          && !key.equals(ProtocolJson.WEASIS)) {
        json.add(key, member.getValue());
      }
    }
    // the image boxes state the place of their cell in the grid of the step
    return ImageBoxPositions.write(json.build());
  }

  /** The protocol as edited, for the engine. */
  public ProtocolJson.Document document() {
    return ProtocolJson.fromJson(toJson());
  }

  /** The image set item with its number in the time-based items, where DICOM keeps it. */
  private static JsonObject numbered(Map<String, JsonValue> item, int number) {
    JsonObjectBuilder json = JsonUtil.createObjectBuilder();
    boolean timed = false;
    for (Map.Entry<String, JsonValue> member : item.entrySet()) {
      if (member.getKey().equals(TIME_BASED)) {
        JsonArrayBuilder items = JsonUtil.createArrayBuilder();
        for (JsonObject time : objects(member.getValue())) {
          items.add(JsonUtil.createObjectBuilder(time).add(IMAGE_SET_NUMBER, number));
          timed = true;
        }
        json.add(TIME_BASED, items);
      } else {
        json.add(member.getKey(), member.getValue());
      }
    }
    if (!timed) {
      json.add(
          TIME_BASED, ProtocolScaffold.imageSet(number, false, List.of()).build().get(TIME_BASED));
    }
    return json.build();
  }

  /**
   * The base of a fusion is the image set of its display set. A cell given another rule, or a rule
   * of its own, kept the number of the rule it left, which the lint refuses.
   */
  private static JsonObject ownFusionBase(JsonObject extension, Integer imageSet) {
    if (imageSet != null
        && extension.get(W_DISPLAY) instanceof JsonObject display
        && display.get("fusion") instanceof JsonObject fusion // NON-NLS
        && fusion.get("base") instanceof JsonNumber base // NON-NLS
        && base.intValue() != imageSet) {
      return JsonUtil.createObjectBuilder(extension)
          .add(
              W_DISPLAY,
              JsonUtil.createObjectBuilder(display)
                  .add("fusion", JsonUtil.createObjectBuilder(fusion).add("base", imageSet)))
          .build();
    }
    return extension;
  }

  /** The members of a display set extension that name an image set, on the new numbers. */
  private static JsonObject renumbered(JsonObject extension, Map<Integer, Integer> sets) {
    JsonObjectBuilder json = JsonUtil.createObjectBuilder(extension);
    renumber(json, extension, "onlyWith", sets); // NON-NLS
    if (extension.get("derive") instanceof JsonObject derive) { // NON-NLS
      JsonObjectBuilder d = JsonUtil.createObjectBuilder(derive);
      renumber(d, derive, "imageSet", sets); // NON-NLS
      renumber(d, derive, "maskImageSet", sets); // NON-NLS
      json.add("derive", d); // NON-NLS
    }
    if (extension.get(W_DISPLAY) instanceof JsonObject display
        && display.get("fusion") instanceof JsonObject fusion) { // NON-NLS
      JsonObjectBuilder f = JsonUtil.createObjectBuilder(fusion);
      renumber(f, fusion, "base", sets); // NON-NLS
      renumber(f, fusion, "overlay", sets); // NON-NLS
      json.add(W_DISPLAY, JsonUtil.createObjectBuilder(display).add("fusion", f)); // NON-NLS
    }
    return json.build();
  }

  private static void renumber(
      JsonObjectBuilder json, JsonObject source, String member, Map<Integer, Integer> numbers) {
    if (source.get(member) instanceof JsonNumber n) {
      Integer renumbered = numbers.get(n.intValue());
      if (renumbered == null) {
        json.remove(member);
      } else {
        json.add(member, renumbered);
      }
    }
  }

  /** The navigation indicators on the new display set numbers, without the ones left hanging. */
  private static JsonArray navigation(JsonValue value, Map<Integer, Integer> cells) {
    JsonArrayBuilder array = JsonUtil.createArrayBuilder();
    for (JsonObject item : objects(value)) {
      JsonObjectBuilder json = JsonUtil.createObjectBuilder(item);
      boolean kept = true;
      if (item.get("NavigationDisplaySet") instanceof JsonNumber n) { // NON-NLS
        Integer renumbered = cells.get(n.intValue());
        kept = renumbered != null;
        if (kept) {
          json.add("NavigationDisplaySet", renumbered); // NON-NLS
        }
      }
      if (item.get("ReferenceDisplaySets") instanceof JsonArray references) { // NON-NLS
        JsonArrayBuilder renumbered = JsonUtil.createArrayBuilder();
        int found = 0;
        for (JsonValue v : references) {
          Integer n = v instanceof JsonNumber number ? cells.get(number.intValue()) : null;
          if (n != null) {
            renumbered.add(n);
            found++;
          }
        }
        kept &= found > 0;
        json.add("ReferenceDisplaySets", renumbered); // NON-NLS
      }
      if (kept) {
        array.add(json);
      }
    }
    return array.build();
  }

  // ---- JSON helpers --------------------------------------------------------------------------

  private static String text(JsonValue value) {
    if (value instanceof JsonString s) {
      return s.getString().isBlank() ? null : s.getString();
    }
    return value instanceof JsonNumber n ? n.toString() : null;
  }

  private static void put(Map<String, JsonValue> map, String member, String value) {
    if (value == null || value.isBlank()) {
      map.remove(member);
    } else {
      map.put(member, JsonUtil.createValue(value.trim()));
    }
  }

  private static void flag(Map<String, JsonValue> map, String member, boolean value) {
    if (value) {
      map.put(member, JsonValue.TRUE);
    } else {
      map.remove(member);
    }
  }

  private static List<JsonObject> objects(JsonValue value) {
    return value instanceof JsonArray array ? JsonUtil.objects(array) : List.of();
  }

  private static String attributeName(JsonObject selector) {
    String tag = text(selector.get("SelectorAttribute")); // NON-NLS
    if (tag == null) {
      return "?";
    }
    try {
      String keyword =
          org.dcm4che3.data.ElementDictionary.keywordOf((int) Long.parseLong(tag, 16), null);
      return keyword == null || keyword.isEmpty() ? tag : keyword;
    } catch (NumberFormatException e) {
      return tag;
    }
  }

  private static List<String> selectorValues(JsonObject selector) {
    List<String> values = new ArrayList<>();
    for (Map.Entry<String, JsonValue> member : selector.entrySet()) {
      String key = member.getKey();
      if (key.startsWith("Selector") && key.endsWith("Value")) { // NON-NLS
        if (member.getValue() instanceof JsonArray array) {
          array.forEach(v -> values.add(v instanceof JsonString s ? s.getString() : v.toString()));
        } else {
          String text = text(member.getValue());
          if (text != null) {
            values.add(text);
          }
        }
      }
    }
    return values;
  }
}
