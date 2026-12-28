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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.joml.Vector3d;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.ui.editor.image.HangingLayout;
import org.weasis.core.ui.editor.image.ViewState;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.SortSeriesStack;
import org.weasis.dicom.codec.hp.HangingEngine.Resolution;
import org.weasis.dicom.codec.hp.HangingPlan.CellPlan;
import org.weasis.dicom.codec.hp.ProtocolJson.Document;
import org.weasis.dicom.codec.hp.WeasisExtensions.DisplaySet;
import org.weasis.dicom.codec.hp.WeasisExtensions.ViewerType;
import org.weasis.dicom.codec.utils.DicomMediaUtils;

/**
 * The common level of a PET and the anatomical series it is read with. Each stack starts on its
 * first image, and the two are often numbered in opposite directions: they would open at the two
 * ends of the patient. The axial cells whose start is {@code auto} open at the level of the first
 * image of the anatomical series instead, within the part every series covers.
 *
 * <p>Two series are at the same level when they share a frame of reference, or cover the same
 * positions, the rule the fusion follows.
 */
final class PetLevel {

  private static final String PET = "PT"; // NON-NLS

  /** Cosine of the angle under which two stacks are parallel. */
  private static final double PARALLEL = 0.999;

  private PetLevel() {}

  /** The positions a stack covers along its normal. */
  private record Extent(String frame, Vector3d normal, double first, double min, double max) {

    static Extent of(StudySeries source) {
      Vector3d normal = null;
      double first = 0;
      double min = Double.POSITIVE_INFINITY;
      double max = Double.NEGATIVE_INFINITY;
      for (DicomImageElement image :
          source.series().copyOfMedias(null, SortSeriesStack.instanceNumber)) {
        if (!(image.getTagValue(TagW.SlicePosition) instanceof Double position)) {
          continue;
        }
        if (normal == null) {
          normal = DicomMediaUtils.computeImageNormal(image);
          first = position;
        }
        min = Math.min(min, position);
        max = Math.max(max, position);
      }
      return normal == null
          ? null
          : new Extent(source.features().frameOfReference(), normal, first, min, max);
    }

    boolean overlaps(Extent other) {
      return min <= other.max && other.min <= max;
    }

    boolean sameSpace(Extent other) {
      return normal.dot(other.normal) > PARALLEL
          && (frame != null && frame.equals(other.frame) || overlaps(other));
    }
  }

  /** The layout of a step, its PET and anatomical cells opening at the same level. */
  static HangingLayout align(
      HangingLayout layout,
      List<CellPlan> cells,
      Document document,
      Map<Integer, Resolution> resolutions) {
    Map<Integer, StudySeries> sources = new HashMap<>();
    for (CellPlan cell : cells) {
      if (startsAutomatically(cell, document)) {
        StudySeries source = sourceOf(cell, resolutions);
        if (source != null) {
          sources.put(cell.cell(), source);
        }
      }
    }
    CellPlan anatomy =
        cells.stream()
            .filter(c -> sources.containsKey(c.cell()) && !isPet(sources.get(c.cell())))
            .findFirst()
            .orElse(null);
    if (anatomy == null || sources.values().stream().noneMatch(PetLevel::isPet)) {
      return layout;
    }
    Extent reference = Extent.of(sources.get(anatomy.cell()));
    if (reference == null) {
      return layout;
    }

    Map<Integer, Extent> aligned = new HashMap<>();
    Map<String, Extent> known = new HashMap<>();
    double level = reference.first();
    boolean pet = false;
    for (CellPlan cell : cells) {
      StudySeries source = sources.get(cell.cell());
      if (source == null || !Objects.equals(cell.study(), anatomy.study())) {
        continue;
      }
      Extent extent = known.computeIfAbsent(source.uid(), _ -> Extent.of(source));
      if (extent == null || !extent.sameSpace(reference)) {
        continue;
      }
      aligned.put(cell.cell(), extent);
      if (isPet(source)) {
        pet = true;
        if (extent.overlaps(reference)) {
          level = Math.clamp(level, extent.min(), extent.max());
        }
      }
    }
    return pet ? startingAt(layout, aligned, level) : layout;
  }

  private static HangingLayout startingAt(
      HangingLayout layout, Map<Integer, Extent> aligned, double level) {
    List<HangingLayout.Cell> placed = new ArrayList<>();
    for (HangingLayout.Cell cell : layout.cells()) {
      placed.add(
          aligned.containsKey(cell.position())
              ? new HangingLayout.Cell(
                  cell.position(),
                  cell.tiling(),
                  cell.panes().stream().map(pane -> startingAt(pane, level)).toList())
              : cell);
    }
    return new HangingLayout(
        layout.grid(), layout.synch(), layout.selected(), placed, layout.cine());
  }

  private static ViewState startingAt(ViewState pane, double level) {
    ViewState.Position start = new ViewState.Position(pane.view().position().relative(), level);
    return new ViewState(pane.data(), pane.view().withPosition(start), pane.blend());
  }

  /** Whether the cell shows the images of an axial series and leaves its start to Weasis. */
  private static boolean startsAutomatically(CellPlan cell, Document document) {
    DisplaySet extension = document.weasis().displaySets().get(cell.displaySet());
    return cell.viewer() == ViewerType.VIEWER_2D
        && cell.derivation() == null
        && cell.series() != null
        && extension != null
        && extension.display() != null
        && extension.display().position() != null
        && extension.display().position().isAuto();
  }

  private static StudySeries sourceOf(CellPlan cell, Map<Integer, Resolution> resolutions) {
    return resolutions.values().stream()
        .flatMap(r -> r.candidates().stream())
        .map(HangingEngine.Scored::series)
        .filter(s -> cell.series().equals(s.uid()) && !s.isView())
        .filter(s -> s.features() != null)
        .filter(s -> s.features().orientation() == SeriesFeatures.Orientation.AXIAL)
        .findFirst()
        .orElse(null);
  }

  private static boolean isPet(StudySeries source) {
    return PET.equals(source.features().modality());
  }
}
