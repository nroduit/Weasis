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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.core.api.util.ListDocument;
import org.weasis.dicom.codec.hp.FeatureSelector.Key;
import org.weasis.dicom.codec.hp.SeriesFeatures.Role;

/**
 * Writes the entry of a new protocol from its reading steps and the labels of their cells: the
 * DICOM part an author would otherwise type by hand (image sets with their time-based item, display
 * sets per presentation group, scrolling groups, definitions) and a {@code weasis} block with one
 * image set per label, ready to receive its selectors. The result passes the lint and hangs the
 * first series of the modality in every cell until the selectors are written.
 */
public final class ProtocolScaffold {

  /** A cell label that starts with it shows the most recent prior instead of the current study. */
  public static final String PRIOR_PREFIX = "prior:"; // NON-NLS

  static final List<String> NOT_READ =
      List.of(
          Role.LOCALIZER.name(),
          Role.DOSE_REPORT.name(),
          Role.SCREENSHOT.name(),
          Role.DOCUMENT.name());

  private record Cell(String label, boolean prior) {
    String key() {
      return (prior ? PRIOR_PREFIX : "") + label.toLowerCase(Locale.ROOT);
    }

    String shown() {
      return prior ? "Prior " + label : label; // NON-NLS
    }
  }

  private ProtocolScaffold() {}

  /**
   * The entry of a protocol.
   *
   * @param id the entry id
   * @param name the protocol name
   * @param modalities the modalities the protocol applies to, at least one
   * @param steps the reading steps in order, each one the labels of its cells; the same label names
   *     the same image set wherever it appears, and a label that starts with {@link #PRIOR_PREFIX}
   *     an image set of the most recent prior
   * @throws IllegalArgumentException when a name, a modality, a step or a label is missing
   */
  public static JsonObject entry(
      String id, String name, List<String> modalities, List<List<String>> steps) {
    if (id == null || id.isBlank() || name == null || name.isBlank()) {
      throw new IllegalArgumentException("A protocol needs an id and a name");
    }
    List<String> upper =
        modalities.stream().map(m -> m.trim().toUpperCase(Locale.ROOT)).distinct().toList();
    if (upper.isEmpty() || upper.stream().anyMatch(String::isEmpty)) {
      throw new IllegalArgumentException("A protocol needs a modality");
    }
    List<List<Cell>> cells = cells(steps);
    Map<String, Integer> sets = new LinkedHashMap<>();
    Map<Integer, Cell> firstOf = new LinkedHashMap<>();
    for (List<Cell> step : cells) {
      for (Cell cell : step) {
        if (sets.putIfAbsent(cell.key(), sets.size() + 1) == null) {
          firstOf.put(sets.get(cell.key()), cell);
        }
      }
    }

    JsonArrayBuilder definitions = JsonUtil.createArrayBuilder();
    upper.forEach(m -> definitions.add(JsonUtil.createObjectBuilder().add("Modality", m)));
    JsonArrayBuilder imageSets = JsonUtil.createArrayBuilder();
    JsonObjectBuilder imageSetExtensions = JsonUtil.createObjectBuilder();
    firstOf.forEach(
        (number, cell) -> {
          imageSets.add(imageSet(number, cell.prior(), upper));
          imageSetExtensions.add(String.valueOf(number), imageSetExtension(cell, upper));
        });

    JsonArrayBuilder displaySets = JsonUtil.createArrayBuilder();
    JsonObjectBuilder displaySetExtensions = JsonUtil.createObjectBuilder();
    JsonArrayBuilder scrolling = JsonUtil.createArrayBuilder();
    boolean extended = false;
    boolean scrolled = false;
    boolean priors = false;
    int number = 0;
    for (int s = 0; s < cells.size(); s++) {
      List<Cell> step = cells.get(s);
      Integer prior =
          step.stream().filter(Cell::prior).map(c -> sets.get(c.key())).findFirst().orElse(null);
      priors |= prior != null;
      List<Integer> shown = new ArrayList<>();
      JsonArrayBuilder group = JsonUtil.createArrayBuilder();
      for (Cell cell : step) {
        number++;
        int set = sets.get(cell.key());
        displaySets.add(
            JsonUtil.createObjectBuilder()
                .add("ImageSetNumber", set)
                .add("DisplaySetNumber", number)
                .add("DisplaySetLabel", cell.shown())
                .add("DisplaySetPresentationGroup", s + 1)
                .add(
                    "ImageBoxesSequence",
                    JsonUtil.createArrayBuilder()
                        .add(JsonUtil.createObjectBuilder().add("ImageBoxNumber", 1))));
        JsonObjectBuilder extension = JsonUtil.createObjectBuilder();
        boolean any = false;
        if (prior != null && !cell.prior()) {
          // the step compares with a prior: without one its current cells go too
          extension.add("onlyWith", prior); // NON-NLS
          any = true;
        }
        if (shown.contains(set)) {
          extension.add("shared", true); // NON-NLS
          any = true;
        }
        if (any) {
          displaySetExtensions.add(String.valueOf(number), extension);
          extended = true;
        }
        shown.add(set);
        group.add(number);
      }
      if (step.size() > 1) {
        scrolling.add(JsonUtil.createObjectBuilder().add("DisplaySetScrollingGroup", group));
        scrolled = true;
      }
    }

    JsonObjectBuilder dicom =
        JsonUtil.createObjectBuilder()
            .add("HangingProtocolName", name)
            .add("HangingProtocolLevel", "SINGLE_USER") // NON-NLS
            .add("HangingProtocolCreator", "Weasis") // NON-NLS
            .add("HangingProtocolDefinitionSequence", definitions)
            .add("ImageSetsSequence", imageSets)
            .add("DisplaySetsSequence", displaySets)
            .add("PartialDataDisplayHandling", "ADAPT_LAYOUT"); // NON-NLS
    if (scrolled) {
      dicom.add("SynchronizedScrollingSequence", scrolling);
    }
    if (priors) {
      dicom.add("NumberOfPriorsReferenced", 1);
    }
    JsonObjectBuilder weasis =
        JsonUtil.createObjectBuilder().add("imageSets", imageSetExtensions); // NON-NLS
    if (extended) {
      weasis.add("displaySets", displaySetExtensions); // NON-NLS
    }
    // the image boxes state the place of their cell in the grid of the step
    return ImageBoxPositions.write(
        JsonUtil.createObjectBuilder()
            .add(ListDocument.ID, id)
            .add(ProtocolJson.SCHEMA_KEY, ProtocolJson.SCHEMA)
            .add(ProtocolJson.DICOM, dicom)
            .add(ProtocolJson.WEASIS, weasis)
            .build());
  }

  private static List<List<Cell>> cells(List<List<String>> steps) {
    if (steps.isEmpty()) {
      throw new IllegalArgumentException("A protocol needs a reading step");
    }
    List<List<Cell>> result = new ArrayList<>();
    for (List<String> step : steps) {
      List<Cell> cells = new ArrayList<>();
      for (String text : step) {
        String label = text.trim();
        boolean prior = label.toLowerCase(Locale.ROOT).startsWith(PRIOR_PREFIX);
        if (prior) {
          label = label.substring(PRIOR_PREFIX.length()).trim();
        }
        if (label.isEmpty()) {
          throw new IllegalArgumentException("A cell needs a label: '" + text + "'");
        }
        cells.add(new Cell(label, prior));
      }
      if (cells.isEmpty()) {
        throw new IllegalArgumentException("A reading step needs a cell");
      }
      result.add(cells);
    }
    return result;
  }

  /** An image set of the current study, or of the priors from the most recent to the oldest. */
  static JsonObjectBuilder imageSet(int number, boolean prior, List<String> modalities) {
    JsonArrayBuilder selectors = JsonUtil.createArrayBuilder();
    if (modalities.size() == 1) {
      selectors.add(
          JsonUtil.createObjectBuilder()
              .add("ImageSetSelectorUsageFlag", "MATCH") // NON-NLS
              .add("SelectorAttribute", "00080060") // NON-NLS
              .add("SelectorValueNumber", 1)
              .add("SelectorAttributeVR", "CS") // NON-NLS
              .add("SelectorCSValue", modalities.getFirst()));
    }
    JsonObjectBuilder time = JsonUtil.createObjectBuilder().add("ImageSetNumber", number);
    if (prior) {
      time.add("ImageSetSelectorCategory", "ABSTRACT_PRIOR") // NON-NLS
          .add("AbstractPriorValue", JsonUtil.createArrayBuilder().add(1).add(-1));
    } else {
      time.add("ImageSetSelectorCategory", "RELATIVE_TIME") // NON-NLS
          .add("RelativeTime", JsonUtil.createArrayBuilder().add(0).add(0))
          .add("RelativeTimeUnits", "DAYS"); // NON-NLS
    }
    return JsonUtil.createObjectBuilder()
        .add("ImageSetSelectorSequence", selectors)
        .add("TimeBasedImageSetsSequence", JsonUtil.createArrayBuilder().add(time));
  }

  private static JsonObjectBuilder imageSetExtension(Cell cell, List<String> modalities) {
    List<FeatureSelector> selectors = new ArrayList<>();
    if (modalities.size() > 1) {
      // one DICOM selector names one modality: several go through the feature
      selectors.add(FeatureSelector.match(Key.MODALITY, modalities.toArray(String[]::new)));
    }
    selectors.add(FeatureSelector.noMatch(Key.ROLE, NOT_READ.toArray(String[]::new)));
    JsonArrayBuilder array = JsonUtil.createArrayBuilder();
    selectors.forEach(s -> array.add(s.toJson()));
    JsonObjectBuilder json =
        JsonUtil.createObjectBuilder()
            .add("label", cell.shown()) // NON-NLS
            .add("selectors", array); // NON-NLS
    if (cell.prior()) {
      json.add("sameAnatomy", true); // NON-NLS
    }
    return json;
  }
}
