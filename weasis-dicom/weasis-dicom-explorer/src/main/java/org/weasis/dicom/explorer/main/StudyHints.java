/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.main;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import javax.swing.SwingWorker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.dicom.codec.hp.HangingEngine;
import org.weasis.dicom.codec.hp.HangingEngine.ProtocolScore;
import org.weasis.dicom.codec.hp.ProtocolNames;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.Messages;
import org.weasis.dicom.explorer.hp.HpStudies;
import org.weasis.dicom.explorer.hp.Session;
import org.weasis.dicom.explorer.hp.SessionActions;

/**
 * The hint a study shows after its title: the protocol that would hang the study and the kept
 * session offered for it. Computed off the event thread, since it matches the protocols, and kept
 * until the study leaves the explorer.
 */
final class StudyHints {

  private static final Logger LOGGER = LoggerFactory.getLogger(StudyHints.class);

  private final Map<MediaSeriesGroup, String> hints = new HashMap<>();
  private final DicomModel model;
  private final Predicate<MediaSeriesGroup> listed;
  private final Runnable changed;

  /**
   * @param listed whether the explorer still lists a study when its hint is ready
   * @param changed run on the event thread when a hint differs from the one before
   */
  StudyHints(DicomModel model, Predicate<MediaSeriesGroup> listed, Runnable changed) {
    this.model = Objects.requireNonNull(model);
    this.listed = Objects.requireNonNull(listed);
    this.changed = Objects.requireNonNull(changed);
  }

  /** The last computed hint of a study, null when there is none. */
  String get(MediaSeriesGroup study) {
    return hints.get(study);
  }

  /** Forgets the hints of the studies the explorer no longer lists. */
  void prune() {
    hints.keySet().removeIf(listed.negate());
  }

  void set(MediaSeriesGroup study, String hint) {
    if (listed.test(study) && !Objects.equals(hints.get(study), hint)) {
      if (hint == null) {
        hints.remove(study);
      } else {
        hints.put(study, hint);
      }
      changed.run();
    }
  }

  /** Computes the hint of a study in the background, then keeps it. */
  void refresh(MediaSeriesGroup study) {
    new SwingWorker<String, Void>() {
      @Override
      protected String doInBackground() {
        List<ProtocolScore> candidates;
        try {
          candidates = HpStudies.candidates(model, study);
        } catch (RuntimeException e) {
          LOGGER.debug("No protocol hint for {}", study, e);
          candidates = List.of();
        }
        return hint(candidates, SessionActions.offerFor(study));
      }

      @Override
      protected void done() {
        try {
          set(study, get());
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
        } catch (Exception e) {
          LOGGER.debug("No hint for {}", study, e);
        }
      }
    }.execute();
  }

  /**
   * The hint text: the name of the protocol that hangs the study when it opens, then the session;
   * null when there is neither.
   */
  static String hint(List<ProtocolScore> candidates, Optional<Session> session) {
    StringBuilder hint = new StringBuilder();
    ProtocolScore best = HangingEngine.automatic(candidates).orElse(null);
    if (best != null) {
      String name =
          ProtocolNames.name(
              best.document().id(), best.document().protocol().getHangingProtocolName());
      hint.append(name == null ? best.document().id() : name);
    }
    session.ifPresent(
        s -> {
          if (!hint.isEmpty()) {
            hint.append(", ");
          }
          hint.append(Messages.format("StudyHints.session", SessionActions.label(s)));
        });
    return hint.isEmpty() ? null : hint.toString();
  }
}
