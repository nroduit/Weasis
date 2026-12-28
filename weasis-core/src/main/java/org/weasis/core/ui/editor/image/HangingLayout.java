/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.editor.image;

import jakarta.json.JsonArray;
import jakarta.json.JsonArrayBuilder;
import jakarta.json.JsonObject;
import jakarta.json.JsonObjectBuilder;
import jakarta.json.JsonValue;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.TreeMap;
import org.weasis.core.api.gui.layout.CustomLayouts;
import org.weasis.core.api.util.JsonUtil;

/**
 * What a viewer hangs: a grid, the synchronization, the selected slot and, per cell of the grid,
 * the tiling of its viewport and the {@link ViewState} of every pane. It is the typed form of the
 * JSON {@link ImageViewerPlugin#saveState()} writes, the object a hanging plan produces, and the
 * one headless call {@link ImageViewerPlugin#hang} takes: "this series, in this cell of this grid,
 * shown this way".
 *
 * <p>A null {@code grid} keeps the grid of the viewer, a null {@code synch} keeps its
 * synchronization, {@code selected} 0 keeps the selection. A cell that is not listed is left as it
 * is; a listed cell is set exactly: its tiling (none = stack), its series (none = cleared) and the
 * presentation of its panes.
 *
 * @param grid the id of the grid, from the ones the viewer offers
 * @param synch the command of the synchronization
 * @param selected the 1-based slot to select, 0 for none
 * @param cells the cells to hang, by grid position; each one tells whether it starts playing its
 *     stack once hung (a cine run, an ultrasound clip), and a cell that does not ask stops the loop
 *     left running in it
 */
public record HangingLayout(String grid, String synch, int selected, List<Cell> cells) {

  public HangingLayout {
    cells = cells == null ? List.of() : List.copyOf(cells);
  }

  /** Whether a cell of the layout starts playing once hung. */
  public boolean cine() {
    return cells.stream().anyMatch(c -> c.cine() != null && c.cine().playing());
  }

  /**
   * The loop of a cell: whether it plays and the choices of the user over the timing of the object.
   * A tiled cell has one loop for its tiles.
   *
   * @param playing whether the loop starts once the cell is hung
   * @param factor the rate as a multiple of the rate of the object, null for the default
   * @param sweep true to play forth and back, false to loop, null to follow the object
   * @param everyFrame true to show each image and play slower rather than skip, null for the
   *     default
   * @param first the first image of the loop from 1, 0 for the range of the object
   * @param last the last image of the loop from 1, 0 for the range of the object
   * @param axis what the loop of a series with a time axis plays through, {@code time} or {@code
   *     space}; null for the default of the viewer
   */
  public record Cine(
      boolean playing,
      Double factor,
      Boolean sweep,
      Boolean everyFrame,
      int first,
      int last,
      String axis) {

    /** Plays with the timing of the object and the defaults of the user. */
    public static final Cine PLAY = new Cine(true, null, null, null, 0, 0, null);

    public Cine(
        boolean playing, Double factor, Boolean sweep, Boolean everyFrame, int first, int last) {
      this(playing, factor, sweep, everyFrame, first, last, null);
    }

    public JsonObject toJson() {
      JsonObjectBuilder json = JsonUtil.createObjectBuilder().add("playing", playing); // NON-NLS
      if (factor != null) {
        json.add("factor", factor); // NON-NLS
      }
      if (sweep != null) {
        json.add("sweep", sweep); // NON-NLS
      }
      if (everyFrame != null) {
        json.add("everyFrame", everyFrame); // NON-NLS
      }
      if (first > 0 && last > first) {
        json.add("from", first).add("to", last); // NON-NLS
      }
      if (axis != null) {
        json.add("axis", axis); // NON-NLS
      }
      return json.build();
    }

    public static Cine fromJson(JsonObject json) {
      return new Cine(
          json.getBoolean("playing", false), // NON-NLS
          json.containsKey("factor") ? json.getJsonNumber("factor").doubleValue() : null, // NON-NLS
          json.containsKey("sweep") ? json.getBoolean("sweep") : null, // NON-NLS
          json.containsKey("everyFrame") ? json.getBoolean("everyFrame") : null, // NON-NLS
          json.getInt("from", 0), // NON-NLS
          json.getInt("to", 0), // NON-NLS
          json.getString("axis", null)); // NON-NLS
    }
  }

  /** Side of a tiled viewport. */
  public record Tiling(int cols, int rows) {
    private static final int MAX_SIDE = CustomLayouts.MAX_TILES;

    public Tiling {
      cols = Math.max(1, cols);
      rows = Math.max(1, rows);
    }

    /**
     * Reads {@code <rows>x<cols>}, the order of the grid ids of a viewer ({@code 1x2} is one row of
     * two); each side goes from 1 to {@link CustomLayouts#MAX_TILES}, as in the tile grids of the
     * user.
     */
    public static Tiling parse(String text) {
      String[] parts = text == null ? new String[0] : text.trim().split("[xX]"); // NON-NLS
      try {
        if (parts.length == 2) {
          int rows = Integer.parseInt(parts[0].trim());
          int cols = Integer.parseInt(parts[1].trim());
          if (rows >= 1 && cols >= 1 && rows <= MAX_SIDE && cols <= MAX_SIDE) {
            return new Tiling(cols, rows);
          }
        }
      } catch (NumberFormatException e) {
        // reported below
      }
      throw new IllegalArgumentException(
          "Expected <rows>x<cols>, each from 1 to " + MAX_SIDE + ", got: " + text);
    }

    @Override
    public String toString() {
      return rows + "x" + cols; // NON-NLS
    }
  }

  /**
   * One cell of the grid: its 1-based position, its tiling (null = a single stack pane) and the
   * state of its panes in tile order. The series of the cell is the one of its first pane; a tiled
   * cell shows one series on every tile. {@code cine} is the loop of the cell, null for a cell that
   * stands still.
   */
  public record Cell(int position, Tiling tiling, List<ViewState> panes, Cine cine) {
    public Cell {
      panes = panes == null ? List.of() : List.copyOf(panes);
    }

    /** A cell that stands still. */
    public Cell(int position, Tiling tiling, List<ViewState> panes) {
      this(position, tiling, panes, null);
    }

    /** The same cell with other panes. */
    public Cell withPanes(List<ViewState> others) {
      return new Cell(position, tiling, others, cine);
    }

    /** The same cell at another position of the grid. */
    public Cell at(int other) {
      return new Cell(other, tiling, panes, cine);
    }

    /** The same cell with another loop, null to stand still. */
    public Cell withCine(Cine loop) {
      return new Cell(position, tiling, panes, loop);
    }

    /** A stack cell showing a series with the default presentation. */
    public static Cell of(int position, String seriesId) {
      return new Cell(
          position,
          null,
          List.of(
              new ViewState(
                  new ViewState.ViewData(seriesId, 0, null, null),
                  ViewState.ViewPresentation.DEFAULT)));
    }

    /** The same cell showing another series in its panes, from their first image. */
    public Cell withSeries(String seriesId) {
      List<ViewState> replaced =
          panes.stream()
              .map(
                  pane ->
                      new ViewState(
                          new ViewState.ViewData(seriesId, 0, null, null),
                          pane.view(),
                          pane.blend()))
              .toList();
      return new Cell(position, tiling, replaced.isEmpty() ? List.of() : replaced, cine);
    }

    /** The series id of the cell: the one of its first pane, empty for an empty cell. */
    public Optional<String> seriesId() {
      return panes.isEmpty()
          ? Optional.empty()
          : Optional.ofNullable(panes.getFirst().data().series());
    }

    public JsonObject toJson() {
      JsonObjectBuilder json = JsonUtil.createObjectBuilder().add("cell", position); // NON-NLS
      if (tiling != null) {
        json.add(
            "tiled", // NON-NLS
            JsonUtil.createObjectBuilder()
                .add("cols", tiling.cols()) // NON-NLS
                .add("rows", tiling.rows())); // NON-NLS
      }
      if (cine != null) {
        json.add("cine", cine.toJson()); // NON-NLS
      }
      JsonArrayBuilder views = JsonUtil.createArrayBuilder();
      panes.forEach(p -> views.add(p.toJson()));
      return json.add("views", views).build(); // NON-NLS
    }

    public static Cell fromJson(JsonObject json) {
      JsonObject tiled = json.getJsonObject("tiled"); // NON-NLS
      Tiling tiling =
          tiled == null
              ? null
              : new Tiling(tiled.getInt("cols", 1), tiled.getInt("rows", 1)); // NON-NLS
      JsonArray views = json.getJsonArray("views"); // NON-NLS
      List<ViewState> panes =
          views == null
              ? List.of()
              : views.getValuesAs(JsonObject.class).stream().map(ViewState::fromJson).toList();
      JsonObject cine = json.getJsonObject("cine"); // NON-NLS
      return new Cell(
          json.getInt("cell", -1), // NON-NLS
          tiling,
          panes,
          cine == null ? null : Cine.fromJson(cine));
    }
  }

  /** Writes the fields of this layout into {@code json}; the base state of the viewer is kept. */
  public JsonObjectBuilder writeTo(JsonObjectBuilder json) {
    if (grid != null) {
      json.add("grid", grid); // NON-NLS
    }
    if (synch != null) {
      json.add("synch", synch); // NON-NLS
    }
    if (selected > 0) {
      json.add("selected", selected); // NON-NLS
    }
    JsonArrayBuilder array = JsonUtil.createArrayBuilder();
    cells.forEach(c -> array.add(c.toJson()));
    return json.add("cells", array); // NON-NLS
  }

  public JsonObject toJson() {
    return writeTo(JsonUtil.createObjectBuilder()).build();
  }

  /** Reads a layout written by {@link #toJson()} or {@link ImageViewerPlugin#saveState()}. */
  public static HangingLayout fromJson(JsonObject json) {
    JsonArray array = json.getJsonArray("cells"); // NON-NLS
    List<Cell> cells =
        array == null
            ? List.of()
            : array.getValuesAs(JsonObject.class).stream().map(Cell::fromJson).toList();
    if (json.get("cine") == JsonValue.TRUE) { // NON-NLS
      // Written before the loop was a property of the cell: every cell plays
      cells = cells.stream().map(c -> c.cine() == null ? c.withCine(Cine.PLAY) : c).toList();
    }
    return new HangingLayout(
        json.getString("grid", null), // NON-NLS
        json.getString("synch", null), // NON-NLS
        json.getInt("selected", 0), // NON-NLS
        cells);
  }

  /** The same layout with the cell at {@code position} showing another series. */
  public HangingLayout withCellSeries(int position, String seriesId) {
    List<Cell> replaced =
        cells.stream()
            .map(cell -> cell.position() == position ? cell.withSeries(seriesId) : cell)
            .toList();
    return new HangingLayout(grid, synch, selected, replaced);
  }

  public static Builder builder() {
    return new Builder();
  }

  /** Assembles a layout cell by cell, the way a hanging plan or a verb does. */
  public static final class Builder {
    private String grid;
    private String synch;
    private int selected;
    private final TreeMap<Integer, Cell> cells = new TreeMap<>();

    private Builder() {}

    public Builder grid(String id) {
      this.grid = id;
      return this;
    }

    public Builder synch(String command) {
      this.synch = command;
      return this;
    }

    public Builder select(int slot) {
      this.selected = slot;
      return this;
    }

    /** Makes a cell already given play once hung, or stand still. */
    public Builder cine(int position, boolean start) {
      Cell current = cells.get(position);
      if (current != null) {
        cells.put(position, current.withCine(start ? Cine.PLAY : null));
      }
      return this;
    }

    /** Puts a series in a cell, keeping the tiling already given for that cell. */
    public Builder series(int position, String seriesId) {
      Cell current = cells.get(position);
      Tiling tiling = current == null ? null : current.tiling();
      ViewState state =
          new ViewState(
              new ViewState.ViewData(seriesId, 0, null, null), ViewState.ViewPresentation.DEFAULT);
      cells.put(
          position,
          new Cell(position, tiling, List.of(state), current == null ? null : current.cine()));
      return this;
    }

    /** Tiles a cell, keeping the series already given for that cell. */
    public Builder tiled(int position, Tiling tiling) {
      Cell current = cells.get(position);
      cells.put(
          position,
          new Cell(
              position,
              tiling,
              current == null ? List.of() : current.panes(),
              current == null ? null : current.cine()));
      return this;
    }

    public Builder cell(Cell cell) {
      cells.put(cell.position(), cell);
      return this;
    }

    public HangingLayout build() {
      return new HangingLayout(grid, synch, selected, new ArrayList<>(cells.values()));
    }
  }
}
