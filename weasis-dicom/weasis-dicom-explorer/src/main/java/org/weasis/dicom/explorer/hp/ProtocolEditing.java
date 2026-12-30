/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.hp;

import jakarta.json.JsonObject;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.weasis.core.api.hp.HangingProtocolDocuments;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.MediaSeriesGroupNode;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.core.api.util.LayeredDocument.Entry;
import org.weasis.core.api.util.LayeredEntries.Origin;
import org.weasis.dicom.codec.hp.HangingEngine;
import org.weasis.dicom.codec.hp.HangingEngine.Candidate;
import org.weasis.dicom.codec.hp.HangingPlan;
import org.weasis.dicom.codec.hp.HangingPlan.CellPlan;
import org.weasis.dicom.codec.hp.PriorStudy;
import org.weasis.dicom.codec.hp.ProtocolDeriver;
import org.weasis.dicom.codec.hp.ProtocolDraft;
import org.weasis.dicom.codec.hp.ProtocolJson;
import org.weasis.dicom.codec.hp.StudySeries;
import org.weasis.dicom.codec.hp.ValidationReport;
import org.weasis.dicom.explorer.DicomModel;

/**
 * What the visual editor of a protocol does besides drawing: opening the draft of an entry of the
 * layers or of a new protocol, checking it as {@code hp:validate --file} does, planning it on a
 * loaded study for the preview, the dry run over the loaded studies, and saving it to the user
 * layer.
 */
public final class ProtocolEditing {

  /** The source name the lint reports for a draft. */
  private static final String SOURCE = "editor"; // NON-NLS

  /** The errors that refuse a save and the warnings that do not. */
  public record Problems(List<String> errors, List<String> warnings) {
    public boolean isClean() {
      return errors.isEmpty() && warnings.isEmpty();
    }
  }

  /** A loaded study the preview can plan: its series with their features and its priors. */
  public record Sample(List<StudySeries> series, List<PriorStudy> priors) {

    /** What a series is, for the cell that shows it. */
    public String describe(String seriesUid) {
      for (StudySeries s : series) {
        if (s.uid().equals(seriesUid)) {
          return s.describe();
        }
      }
      for (PriorStudy prior : priors) {
        for (StudySeries s : prior.series()) {
          if (s.uid().equals(seriesUid)) {
            return s.describe();
          }
        }
      }
      return seriesUid;
    }
  }

  private ProtocolEditing() {}

  /**
   * The draft of a protocol of the layers.
   *
   * @throws IllegalArgumentException when the id is unknown or the entry cannot be edited
   */
  public static ProtocolDraft open(String id) {
    Entry entry =
        HangingProtocolDocuments.protocols()
            .find(id)
            .orElseThrow(() -> new IllegalArgumentException("Unknown protocol: " + id));
    return ProtocolDraft.of(entry.json());
  }

  /** Whether the protocol is one of the user, which a save replaces. */
  public static boolean isOwn(String id) {
    return HangingProtocolDocuments.protocols()
        .find(id)
        .map(entry -> entry.origin() == Origin.USER)
        .orElse(true);
  }

  /** The draft of a new protocol of the user, under an id no protocol has. */
  public static ProtocolDraft create(String name, String modality, String cellLabel) {
    return ProtocolDraft.blank(
        freeId(ProtocolDeriver.idOf(name)), name, List.of(modality), cellLabel);
  }

  /**
   * Turns the draft of a built-in or site protocol into a protocol of the user: another id, the
   * user level. Nothing is stored before {@link #save}.
   */
  public static void toOwn(ProtocolDraft draft) {
    draft.setId(freeId(draft.id() + ".copy")); // NON-NLS
    draft.setLevel(ProtocolDraft.LEVELS.getFirst());
  }

  /**
   * The id of a user protocol saved under a name: the id derived from the name when it is free or
   * when the protocol that has it carries the same name (saving it again replaces it), else that id
   * with the first number that is. Two names can derive the same id ("CT chest" and "ct-chest", or
   * any two names without Latin letters), and the second must not replace the first.
   */
  public static String idForName(String name) {
    return idForName(
        name,
        id ->
            HangingProtocolDocuments.protocols()
                .find(id)
                .map(entry -> nameOf(entry.json()).orElse(""))); // NON-NLS
  }

  static String idForName(String name, Function<String, Optional<String>> nameOfId) {
    String base = ProtocolDeriver.idOf(name);
    String id = base;
    for (int i = 2; ; i++) {
      Optional<String> taken = nameOfId.apply(id);
      if (taken.isEmpty() || taken.get().equals(name)) {
        return id;
      }
      id = base + i;
    }
  }

  private static Optional<String> nameOf(JsonObject entry) {
    try {
      return Optional.ofNullable(ProtocolJson.fromJson(entry).protocol().getHangingProtocolName());
    } catch (RuntimeException e) {
      return Optional.empty(); // an entry that cannot be read is not replaced by a guess
    }
  }

  /** The id when no protocol has it, else the id with the first free number. */
  public static String freeId(String id) {
    String free = id;
    for (int i = 2; HangingProtocolDocuments.protocols().find(free).isPresent(); i++) {
      free = id + i;
    }
    return free;
  }

  /** The check of {@code hp:validate --file} on the draft, the ids against this instance. */
  public static Problems check(ProtocolDraft draft) {
    return check(draft, ProtocolLint.Known.ofInstance());
  }

  static Problems check(ProtocolDraft draft, ProtocolLint.Known known) {
    JsonObject report = ProtocolLint.check(SOURCE, List.of(draft.toJson()), known);
    List<String> errors = new ArrayList<>();
    List<String> warnings = new ArrayList<>();
    for (JsonObject protocol : JsonUtil.objects(report.getJsonArray("protocols"))) { // NON-NLS
      errors.addAll(JsonUtil.getStringList(protocol, "errors")); // NON-NLS
      warnings.addAll(JsonUtil.getStringList(protocol, "warnings")); // NON-NLS
    }
    if (draft.name() == null) {
      errors.addFirst("the protocol has no name"); // NON-NLS
    }
    return new Problems(List.copyOf(errors), List.copyOf(warnings));
  }

  /** The loaded studies, for the list the preview chooses from. */
  public static List<MediaSeriesGroup> studies(DicomModel model) {
    List<MediaSeriesGroup> studies = new ArrayList<>();
    for (MediaSeriesGroup patient : model.getChildren(MediaSeriesGroupNode.rootNode)) {
      studies.addAll(model.getChildren(patient));
    }
    return studies;
  }

  /** The series of a loaded study and its loaded priors; reads the images, off the EDT. */
  public static Sample sample(DicomModel model, MediaSeriesGroup study) {
    List<StudySeries> series = HpCommands.studySeries(model, study);
    return new Sample(series, HpCommands.priorsOf(model, study, series));
  }

  /**
   * What the draft hangs on a study, by cell: the key is the rank of the cell over the steps of the
   * draft, from 1, the value the cells the engine plans for it (none when the study leaves it out,
   * several when it repeats). Empty when the draft cannot be read as a protocol yet.
   */
  public static Map<Integer, List<CellPlan>> preview(ProtocolDraft draft, Sample sample) {
    Map<Integer, List<CellPlan>> cells = new LinkedHashMap<>();
    plan(draft, sample)
        .ifPresent(
            plan -> {
              for (HangingPlan.Step step : plan.steps()) {
                for (CellPlan cell : step.cells()) {
                  cells.computeIfAbsent(cell.displaySet(), k -> new ArrayList<>()).add(cell);
                }
              }
            });
    return cells;
  }

  static Optional<HangingPlan> plan(ProtocolDraft draft, Sample sample) {
    try {
      return Optional.of(HangingEngine.plan(draft.document(), sample.series(), sample.priors()));
    } catch (RuntimeException e) {
      return Optional.empty();
    }
  }

  /**
   * The dry run of <i>Save as protocol</i>: among the loaded studies, how many the draft would hang
   * if it were the only protocol.
   *
   * @return the studies it applies to, then the studies loaded
   */
  public static int[] dryRun(ProtocolDraft draft, DicomModel model) {
    List<ValidationReport.Input> inputs = new ArrayList<>();
    for (MediaSeriesGroup study : studies(model)) {
      String uid = String.valueOf(study.getTagValue(study.getTagID()));
      inputs.add(new ValidationReport.Input(uid, uid, HpCommands.studySeries(model, study)));
    }
    ValidationReport report =
        ValidationReport.run(List.of(new Candidate(draft.document(), Origin.USER, true)), inputs);
    long applies = report.studies().stream().filter(line -> line.protocol() != null).count();
    return new int[] {(int) applies, report.studies().size()};
  }

  /**
   * Stores the draft in the user layer.
   *
   * @return the id it is stored under
   * @throws IllegalStateException when the check finds an error
   */
  public static String save(ProtocolDraft draft) throws IOException {
    return save(draft, ProtocolLint.Known.ofInstance());
  }

  static String save(ProtocolDraft draft, ProtocolLint.Known known) throws IOException {
    Problems problems = check(draft, known);
    if (!problems.errors().isEmpty()) {
      throw new IllegalStateException(String.join("\n", problems.errors()));
    }
    draft.renewInstance(); // what is saved is no longer the object the protocol was read from
    HangingProtocolDocuments.protocols().put(draft.toJson());
    return draft.id();
  }
}
