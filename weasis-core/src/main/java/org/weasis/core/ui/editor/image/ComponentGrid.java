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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.weasis.core.api.gui.layout.ConstraintSpec;
import org.weasis.core.api.gui.layout.CustomLayouts;
import org.weasis.core.api.gui.layout.CustomLayouts.Span;
import org.weasis.core.api.gui.layout.MigCell;
import org.weasis.core.api.gui.layout.MigLayoutModel;

/**
 * A grid of viewports that is more than {@code <rows>x<cols>}: some cells merged, columns or rows
 * of unequal size, or some cells holding a component instead of a viewport (a histogram, the
 * attributes of the image), as a hanging protocol asks. Its id says all of it, so a command, a
 * protocol or a kept session names the grid without a registry.
 *
 * <p>The id is {@code <rows>x<cols>} followed, in this order, by
 *
 * <ul>
 *   <li>{@code _m<row>.<col>-<rows>x<cols>} for each merged cell: its top left cell, from 1, and
 *       the rows and columns it covers;
 *   <li>{@code _c<w>-<w>…}, the relative widths of the columns, one number per column;
 *   <li>{@code _r<w>-<w>…}, the relative heights of the rows;
 *   <li>{@code +<kind>@<cell>} for each component, the cells counted from 1 along the rows, a
 *       merged cell counting once.
 * </ul>
 *
 * <p>{@code 2x2_m1.1-2x1_c60-40+histogram@3} is a tall cell on the left taking 60% of the width
 * beside two cells, the lower one a histogram.
 *
 * @param rows rows of the grid
 * @param cols columns of the grid
 * @param components the id of the kind of component ({@link LayoutComponents}) by cell position,
 *     from 0
 * @param spans the merged cells
 * @param columnWeights the relative widths of the columns, empty when they are equal
 * @param rowWeights the relative heights of the rows, empty when they are equal
 */
public record ComponentGrid(
    int rows,
    int cols,
    Map<Integer, String> components,
    List<Span> spans,
    List<Integer> columnWeights,
    List<Integer> rowWeights) {

  private static final String WEIGHTS = "\\d{1,3}(?:-\\d{1,3})*+"; // NON-NLS
  private static final Pattern ID =
      Pattern.compile(
          "(\\d{1,2})x(\\d{1,2})" // NON-NLS
              + "((?:_m\\d{1,2}\\.\\d{1,2}-\\d{1,2}x\\d{1,2})*)" // NON-NLS
              + "(?:_c(" // NON-NLS
              + WEIGHTS
              + "))?(?:_r(" // NON-NLS
              + WEIGHTS
              + "))?((?:\\+[a-z0-9][a-z0-9._-]*@\\d{1,3})*)"); // NON-NLS
  private static final Pattern MERGE =
      Pattern.compile("_m(\\d+)\\.(\\d+)-(\\d+)x(\\d+)"); // NON-NLS

  public ComponentGrid {
    components = components == null ? Map.of() : Map.copyOf(new TreeMap<>(components));
    spans = spans == null ? List.of() : List.copyOf(spans);
    columnWeights = columnWeights == null ? List.of() : List.copyOf(columnWeights);
    rowWeights = rowWeights == null ? List.of() : List.copyOf(rowWeights);
  }

  /** A uniform grid in which some cells hold a component. */
  public ComponentGrid(int rows, int cols, Map<Integer, String> components) {
    this(rows, cols, components, List.of(), List.of(), List.of());
  }

  /** The grid of an id, when the id says more than {@code <rows>x<cols>}. */
  public static Optional<ComponentGrid> parse(String id) {
    Matcher m = id == null ? null : ID.matcher(id);
    if (m == null || !m.matches()) {
      return Optional.empty();
    }
    int rows = Integer.parseInt(m.group(1));
    int cols = Integer.parseInt(m.group(2));
    if (rows < 1 || cols < 1 || rows > CustomLayouts.MAX_GRID || cols > CustomLayouts.MAX_GRID) {
      return Optional.empty();
    }
    List<Span> spans = new ArrayList<>();
    Matcher merge = MERGE.matcher(m.group(3));
    while (merge.find()) {
      Span span =
          new Span(
              Integer.parseInt(merge.group(1)) - 1,
              Integer.parseInt(merge.group(2)) - 1,
              Integer.parseInt(merge.group(3)),
              Integer.parseInt(merge.group(4)));
      if (!valid(span, rows, cols) || spans.stream().anyMatch(s -> overlap(s, span))) {
        return Optional.empty();
      }
      spans.add(span);
    }
    List<Integer> columnWeights = weights(m.group(4));
    List<Integer> rowWeights = weights(m.group(5));
    if ((!columnWeights.isEmpty() && columnWeights.size() != cols)
        || (!rowWeights.isEmpty() && rowWeights.size() != rows)
        || columnWeights.contains(0)
        || rowWeights.contains(0)) {
      return Optional.empty();
    }
    ComponentGrid plain = new ComponentGrid(rows, cols, Map.of(), spans, List.of(), List.of());
    int cells = plain.cellCount();
    Map<Integer, String> components = new TreeMap<>();
    if (!m.group(6).isEmpty()) {
      for (String part : m.group(6).substring(1).split("\\+")) { // NON-NLS
        int at = part.lastIndexOf('@');
        int position = Integer.parseInt(part.substring(at + 1)) - 1;
        if (position < 0 || position >= cells || components.containsKey(position)) {
          return Optional.empty();
        }
        components.put(position, part.substring(0, at));
      }
    }
    if (components.size() >= cells) {
      return Optional.empty(); // one viewport at least
    }
    ComponentGrid grid =
        new ComponentGrid(rows, cols, components, spans, columnWeights, rowWeights);
    return grid.isPlain() ? Optional.empty() : Optional.of(grid);
  }

  private static boolean valid(Span span, int rows, int cols) {
    return span.row() >= 0
        && span.col() >= 0
        && span.rowSpan() >= 1
        && span.colSpan() >= 1
        && span.rowSpan() * span.colSpan() > 1
        && span.row() + span.rowSpan() <= rows
        && span.col() + span.colSpan() <= cols;
  }

  private static boolean overlap(Span a, Span b) {
    return a.row() < b.row() + b.rowSpan()
        && b.row() < a.row() + a.rowSpan()
        && a.col() < b.col() + b.colSpan()
        && b.col() < a.col() + a.colSpan();
  }

  private static List<Integer> weights(String text) {
    List<Integer> list = new ArrayList<>();
    if (text != null) {
      for (String part : text.split("-")) { // NON-NLS
        list.add(Integer.parseInt(part));
      }
    }
    return list;
  }

  /**
   * The grid a layout of viewports shows now, with its merged cells and the sizes its columns and
   * rows were given, by hand included. Empty when a cell holds something else than a viewport, or
   * when the cells are not numbered along the rows.
   *
   * @param viewportClass the class of a viewport
   */
  public static Optional<ComponentGrid> of(MigLayoutModel model, String viewportClass) {
    if (model == null || model.getCells().isEmpty()) {
      return Optional.empty();
    }
    int cols = model.getGridSize().width;
    int rows = model.getGridSize().height;
    List<MigCell> ordered =
        model.getCells().stream()
            .sorted(java.util.Comparator.comparingInt(MigCell::position))
            .toList();
    List<Span> spans = new ArrayList<>();
    List<Span> shown = new ArrayList<>();
    for (MigCell cell : ordered) {
      if (!cell.type().equals(viewportClass)) {
        return Optional.empty();
      }
      Span span = new Span(cell.y(), cell.x(), cell.spanY(), cell.spanX());
      shown.add(span);
      if (span.rowSpan() * span.colSpan() > 1) {
        spans.add(span);
      }
    }
    ComponentGrid grid =
        new ComponentGrid(
            rows,
            cols,
            Map.of(),
            spans,
            weights(ConstraintSpec.parseAll(model.getColumnConstraints(), cols)),
            weights(ConstraintSpec.parseAll(model.getRowConstraints(), rows)));
    return grid.cells().equals(shown) ? Optional.of(grid) : Optional.empty();
  }

  /**
   * The grid whose cells are those rectangles, each one {@code left, top, right, bottom} in any
   * unit, the top of the area at the lowest value: the area they cover together is the grid, the
   * edges they share its lines. The last cells of the grid may have no rectangle. Empty when the
   * rectangles overlap, leave a cell out before the last one, or do not come along the rows, a
   * merged cell at its top left corner, as the cells of a grid do.
   */
  public static Optional<ComponentGrid> ofRectangles(List<double[]> rectangles) {
    if (rectangles == null || rectangles.isEmpty()) {
      return Optional.empty();
    }
    List<Double> xs = new ArrayList<>();
    List<Double> ys = new ArrayList<>();
    for (double[] r : rectangles) {
      if (r == null || r.length != 4 || !(r[2] > r[0]) || !(r[3] > r[1])) {
        return Optional.empty();
      }
      xs.add(r[0]);
      xs.add(r[2]);
      ys.add(r[1]);
      ys.add(r[3]);
    }
    double[] columns = lines(xs);
    double[] rows = lines(ys);
    if (columns.length - 1 > CustomLayouts.MAX_GRID || rows.length - 1 > CustomLayouts.MAX_GRID) {
      return Optional.empty();
    }
    List<Span> spans = new ArrayList<>();
    List<Span> shown = new ArrayList<>();
    for (double[] r : rectangles) {
      int col = lineOf(columns, r[0]);
      int row = lineOf(rows, r[1]);
      Span span = new Span(row, col, lineOf(rows, r[3]) - row, lineOf(columns, r[2]) - col);
      shown.add(span);
      if (span.rowSpan() * span.colSpan() > 1) {
        spans.add(span);
      }
    }
    ComponentGrid grid =
        new ComponentGrid(
            rows.length - 1,
            columns.length - 1,
            Map.of(),
            spans,
            weights(gaps(columns)),
            weights(gaps(rows)));
    // the cells of the grid in their order, the last ones possibly left empty: nothing overlaps
    List<Span> cells = grid.cells();
    return cells.size() >= shown.size()
            && cells.subList(0, shown.size()).equals(shown)
            && parsable(grid)
        ? Optional.of(grid)
        : Optional.empty();
  }

  private static boolean parsable(ComponentGrid grid) {
    return grid.isPlain() || parse(grid.id()).isPresent();
  }

  /** The distinct values in order, two that differ by less than 0.5% of the extent being one. */
  private static double[] lines(List<Double> values) {
    List<Double> sorted = values.stream().sorted().toList();
    double tolerance = (sorted.getLast() - sorted.getFirst()) * LINE_TOLERANCE;
    List<Double> lines = new ArrayList<>();
    for (double value : sorted) {
      if (lines.isEmpty() || value - lines.getLast() > tolerance) {
        lines.add(value);
      }
    }
    return lines.stream().mapToDouble(Double::doubleValue).toArray();
  }

  private static int lineOf(double[] lines, double value) {
    int best = 0;
    for (int i = 1; i < lines.length; i++) {
      if (Math.abs(lines[i] - value) < Math.abs(lines[best] - value)) {
        best = i;
      }
    }
    return best;
  }

  private static double[] gaps(double[] lines) {
    double[] gaps = new double[lines.length - 1];
    for (int i = 0; i < gaps.length; i++) {
      gaps[i] = lines[i + 1] - lines[i];
    }
    return gaps;
  }

  /**
   * The smallest whole weights that give those sizes, within the tolerance of a line; none when the
   * sizes are equal.
   */
  private static List<Integer> weights(double[] sizes) {
    double sum = 0;
    for (double size : sizes) {
      sum += size;
    }
    if (sizes.length < 2 || sum <= 0) {
      return List.of();
    }
    for (int total = sizes.length; total <= 200; total++) {
      List<Integer> weights = new ArrayList<>();
      for (double size : sizes) {
        long weight = Math.round(size * total / sum);
        if (weight < 1 || Math.abs(weight - size * total / sum) > WEIGHT_TOLERANCE * total) {
          break;
        }
        weights.add((int) weight);
      }
      if (weights.size() == sizes.length
          && weights.stream().mapToInt(Integer::intValue).sum() == total) {
        return weights.stream().distinct().count() == 1 ? List.of() : weights;
      }
    }
    return List.of();
  }

  private static final double LINE_TOLERANCE = 0.005;
  private static final double WEIGHT_TOLERANCE = 0.001;

  /**
   * The rectangle of every cell in order, each one {@code left, top, right, bottom} as shares of
   * the width and of the height of the grid, the top at 0.
   */
  public List<double[]> rectangles() {
    double[] columns = edges(columnShares());
    double[] lines = edges(rowShares());
    List<double[]> rectangles = new ArrayList<>();
    for (Span cell : cells()) {
      rectangles.add(
          new double[] {
            columns[cell.col()],
            lines[cell.row()],
            columns[cell.col() + cell.colSpan()],
            lines[cell.row() + cell.rowSpan()]
          });
    }
    return rectangles;
  }

  private static double[] edges(double[] shares) {
    double[] edges = new double[shares.length + 1];
    for (int i = 0; i < shares.length; i++) {
      edges[i + 1] = edges[i] + shares[i];
    }
    edges[shares.length] = 1;
    return edges;
  }

  /** The grow weights as whole percentages, reduced; none when the sizes are equal. */
  private static List<Integer> weights(ConstraintSpec[] specs) {
    double sum = 0;
    for (ConstraintSpec spec : specs) {
      sum += spec.growWeight();
    }
    if (specs.length < 2 || sum <= 0) {
      return List.of();
    }
    int[] percents = new int[specs.length];
    int divisor = 0;
    boolean equal = true;
    for (int i = 0; i < specs.length; i++) {
      percents[i] = (int) Math.max(1, Math.round(specs[i].growWeight() * 100 / sum));
      divisor = gcd(divisor, percents[i]);
      equal &= percents[i] == percents[0];
    }
    if (equal) {
      return List.of();
    }
    List<Integer> weights = new ArrayList<>();
    for (int percent : percents) {
      weights.add(percent / divisor);
    }
    return weights;
  }

  private static int gcd(int a, int b) {
    return b == 0 ? a : gcd(b, a % b);
  }

  /** Whether the grid is uniform and holds viewports only: its id is {@code <rows>x<cols>}. */
  public boolean isPlain() {
    return components.isEmpty()
        && spans.isEmpty()
        && columnWeights.isEmpty()
        && rowWeights.isEmpty();
  }

  /** The id of this grid: the plain {@code <rows>x<cols>} when it says nothing more. */
  public String id() {
    StringBuilder id = new StringBuilder().append(rows).append('x').append(cols);
    spans.stream()
        .sorted(java.util.Comparator.comparingInt((Span s) -> s.row() * cols + s.col()))
        .forEach(
            s ->
                id.append("_m") // NON-NLS
                    .append(s.row() + 1)
                    .append('.')
                    .append(s.col() + 1)
                    .append('-')
                    .append(s.rowSpan())
                    .append('x')
                    .append(s.colSpan()));
    append(id, "_c", columnWeights); // NON-NLS
    append(id, "_r", rowWeights); // NON-NLS
    new TreeMap<>(components)
        .forEach((position, kind) -> id.append('+').append(kind).append('@').append(position + 1));
    return id.toString();
  }

  private static void append(StringBuilder id, String prefix, List<Integer> weights) {
    if (!weights.isEmpty()) {
      id.append(prefix);
      for (int i = 0; i < weights.size(); i++) {
        id.append(i == 0 ? "" : "-").append(weights.get(i));
      }
    }
  }

  /** The merged cell that covers a cell of the uniform grid, if any. */
  public Optional<Span> spanAt(int row, int col) {
    return spans.stream()
        .filter(
            s ->
                row >= s.row()
                    && row < s.row() + s.rowSpan()
                    && col >= s.col()
                    && col < s.col() + s.colSpan())
        .findFirst();
  }

  /**
   * The cells in order, along the rows, a merged cell at its top left corner: each one as the row,
   * the column, the rows and the columns it covers.
   */
  public List<Span> cells() {
    List<Span> cells = new ArrayList<>();
    for (int row = 0; row < rows; row++) {
      for (int col = 0; col < cols; col++) {
        Span span = spanAt(row, col).orElse(null);
        if (span == null) {
          cells.add(new Span(row, col, 1, 1));
        } else if (span.row() == row && span.col() == col) {
          cells.add(span);
        }
      }
    }
    return cells;
  }

  /** The number of cells, a merged cell counting once. */
  public int cellCount() {
    return cells().size();
  }

  /** The number of cells that hold a viewport. */
  public int viewportCount() {
    return cellCount() - components.size();
  }

  /** The position of the viewport of that rank, from 0, or -1 when the grid has fewer. */
  public int positionOfViewport(int rank) {
    int seen = 0;
    int count = cellCount();
    for (int position = 0; position < count; position++) {
      if (!components.containsKey(position) && seen++ == rank) {
        return position;
      }
    }
    return -1;
  }

  /** The rank among the viewports of the cell at that position, or -1 for a component. */
  public int viewportRank(int position) {
    if (position < 0 || position >= cellCount() || components.containsKey(position)) {
      return -1;
    }
    int rank = 0;
    for (int p = 0; p < position; p++) {
      if (!components.containsKey(p)) {
        rank++;
      }
    }
    return rank;
  }

  /** The share of the width each column takes, their sum 1. */
  public double[] columnShares() {
    return shares(columnWeights, cols);
  }

  /** The share of the height each row takes, their sum 1. */
  public double[] rowShares() {
    return shares(rowWeights, rows);
  }

  private static double[] shares(List<Integer> weights, int count) {
    double[] shares = new double[count];
    double sum = weights.isEmpty() ? count : weights.stream().mapToInt(Integer::intValue).sum();
    for (int i = 0; i < count; i++) {
      shares[i] = (weights.isEmpty() ? 1 : weights.get(i)) / sum;
    }
    return shares;
  }

  /** The same grid with other components. */
  public ComponentGrid withComponents(Map<Integer, String> kinds) {
    return new ComponentGrid(rows, cols, kinds, spans, columnWeights, rowWeights);
  }

  /**
   * The layout a viewer applies. A component whose kind is not declared (its plugin is absent)
   * leaves its cell a viewport.
   *
   * @param viewportClass the class of a viewport
   */
  public MigLayoutModel toModel(String viewportClass) {
    CustomLayouts.Grid grid =
        new CustomLayouts.Grid(id(), rows + "x" + cols, rows, cols, spans); // NON-NLS
    List<Span> cells = cells();
    for (Map.Entry<Integer, String> entry : components.entrySet()) {
      Span cell = cells.get(entry.getKey());
      grid = grid.withContent(cell.row(), cell.col(), entry.getValue());
    }
    MigLayoutModel model =
        grid.toModel(
            viewportClass,
            LayoutComponents::typeOf,
            kind -> LayoutComponents.find(kind).map(LayoutComponents.Kind::toString).orElse(null));
    if (!columnWeights.isEmpty()) {
      model.setColumnConstraintSpecs(specs(columnWeights));
    }
    if (!rowWeights.isEmpty()) {
      model.setRowConstraintSpecs(specs(rowWeights));
    }
    return model;
  }

  /** Grow weights in the scale the grids use: the percentage of the whole each one takes. */
  private static ConstraintSpec[] specs(List<Integer> weights) {
    double sum = weights.stream().mapToInt(Integer::intValue).sum();
    ConstraintSpec[] specs = new ConstraintSpec[weights.size()];
    for (int i = 0; i < specs.length; i++) {
      specs[i] = new ConstraintSpec(Math.round(weights.get(i) * 1000.0 / sum) / 10.0);
    }
    return specs;
  }
}
