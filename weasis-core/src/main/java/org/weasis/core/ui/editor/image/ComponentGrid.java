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

import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.weasis.core.api.gui.layout.CustomLayouts;
import org.weasis.core.api.gui.layout.MigLayoutModel;

/**
 * A uniform grid of viewports in which some cells hold a component instead (a histogram, the
 * attributes of the image), as a hanging protocol asks. Its id says all of it, so a command, a
 * protocol or a kept session names the grid without a registry: {@code 2x2+histogram@2} is two rows
 * of two whose second cell is the histogram, the cells counted from 1 along the rows.
 *
 * @param rows rows of the grid
 * @param cols columns of the grid
 * @param components the id of the kind of component ({@link LayoutComponents}) by cell position,
 *     from 0
 */
public record ComponentGrid(int rows, int cols, Map<Integer, String> components) {

  private static final Pattern ID =
      Pattern.compile("(\\d{1,2})x(\\d{1,2})((?:\\+[a-z0-9][a-z0-9._-]*@\\d{1,3})+)"); // NON-NLS

  public ComponentGrid {
    components = components == null ? Map.of() : Map.copyOf(new TreeMap<>(components));
  }

  /** The grid of an id, when the id names components. */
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
    Map<Integer, String> components = new TreeMap<>();
    for (String part : m.group(3).substring(1).split("\\+")) { // NON-NLS
      int at = part.lastIndexOf('@');
      int position = Integer.parseInt(part.substring(at + 1)) - 1;
      if (position < 0 || position >= rows * cols || components.containsKey(position)) {
        return Optional.empty();
      }
      components.put(position, part.substring(0, at));
    }
    return components.size() < rows * cols
        ? Optional.of(new ComponentGrid(rows, cols, components))
        : Optional.empty(); // one viewport at least
  }

  /** The id of this grid: the plain {@code <rows>x<cols>} when it holds no component. */
  public String id() {
    StringBuilder id = new StringBuilder().append(rows).append('x').append(cols);
    new TreeMap<>(components)
        .forEach((position, kind) -> id.append('+').append(kind).append('@').append(position + 1));
    return id.toString();
  }

  /** The position of the viewport of that rank, from 0, or -1 when the grid has fewer. */
  public int positionOfViewport(int rank) {
    int seen = 0;
    for (int position = 0; position < rows * cols; position++) {
      if (!components.containsKey(position) && seen++ == rank) {
        return position;
      }
    }
    return -1;
  }

  /** The rank among the viewports of the cell at that position, or -1 for a component. */
  public int viewportRank(int position) {
    if (position < 0 || position >= rows * cols || components.containsKey(position)) {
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

  /**
   * The layout a viewer applies. A component whose kind is not declared (its plugin is absent)
   * leaves its cell a viewport.
   *
   * @param viewportClass the class of a viewport
   */
  public MigLayoutModel toModel(String viewportClass) {
    CustomLayouts.Grid grid =
        new CustomLayouts.Grid(id(), rows + "x" + cols, rows, cols, null); // NON-NLS
    for (Map.Entry<Integer, String> entry : components.entrySet()) {
      grid = grid.withContent(entry.getKey() / cols, entry.getKey() % cols, entry.getValue());
    }
    return grid.toModel(
        viewportClass,
        LayoutComponents::typeOf,
        kind -> LayoutComponents.find(kind).map(LayoutComponents.Kind::toString).orElse(null));
  }
}
