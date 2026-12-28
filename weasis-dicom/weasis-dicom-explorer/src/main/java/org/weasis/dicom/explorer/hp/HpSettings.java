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

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.weasis.core.api.setting.Setting;
import org.weasis.core.api.setting.SettingType;
import org.weasis.core.api.setting.Settings;
import org.weasis.dicom.codec.hp.SeriesFeatureExtractor;

/** The settings of the hanging protocols, declared in the catalog by the explorer. */
public final class HpSettings {

  private static final String GROUP = "weasis-dicom-explorer"; // NON-NLS

  /** How a study opens: hung by its best protocol, or on its first series as before. */
  public enum Opening {
    /** The best protocol hangs the study once its series are known; the first series otherwise. */
    PROTOCOL,
    /** The first series received opens the viewer, as before the hanging protocols. */
    FIRST_SERIES
  }

  public static final Setting<Opening> OPENING =
      Setting.builder(SettingType.of(Opening.class), GROUP, "weasis.hp.open", Opening.PROTOCOL)
          .since("5.0") // NON-NLS
          .description(
              "How a study opens: hung by its best hanging protocol, or on its first series")
          .declare();

  /** Where the priors of a comparison protocol come from. */
  public enum Priors {
    /** The other loaded studies of the patient only. */
    LOADED,
    /**
     * When no loaded study fills a prior image set, the archive the study came from is asked for
     * the older studies of the patient and the ones the protocol takes are loaded.
     */
    ARCHIVE
  }

  public static final Setting<Priors> PRIORS =
      Setting.builder(SettingType.of(Priors.class), GROUP, "weasis.hp.priors", Priors.LOADED)
          .since("5.0") // NON-NLS
          .description(
              "Where the priors of a comparison protocol come from: the loaded studies only, or "
                  + "also the archive the study was loaded from (a DICOM node or a DICOMweb "
                  + "service), asked for the older studies of the patient")
          .declare();

  /** The most prior studies one opening fetches from the archive. */
  public static final Setting<Integer> PRIORS_MAX =
      Setting.builder(SettingType.INTEGER, GROUP, "weasis.hp.priors.max", 2) // NON-NLS
          .since("5.0") // NON-NLS
          .description(
              "Maximum number of prior studies fetched from the archive for one opened study")
          .declare();

  /** What happens when a study with a kept session is opened again. */
  public enum Restore {
    /** The latest session of the study is restored instead of hanging a protocol. */
    AUTO,
    /** The session is offered: a hint on the study row and an entry of the protocol bar. */
    OFFER,
    /** Sessions are restored on request only ({@code state:restore}). */
    NEVER
  }

  /** Whether the display is kept as a session when Weasis closes. */
  public static final Setting<Boolean> KEEP_ON_CLOSE =
      Setting.builder(SettingType.BOOLEAN, GROUP, "weasis.hp.keepOnClose", false) // NON-NLS
          .since("5.0") // NON-NLS
          .description("Keep the display as a session when Weasis closes")
          .declare();

  /** Whether the display kept when Weasis closed comes back when it starts without data. */
  public static final Setting<Boolean> RESTORE_ON_START =
      Setting.builder(SettingType.BOOLEAN, GROUP, "weasis.hp.restoreOnStart", false) // NON-NLS
          .since("5.0") // NON-NLS
          .description(
              "Continue where the last run stopped: keep the display when Weasis closes and "
                  + "restore it at the next start, when Weasis is started without data to open. "
                  + "Local files are read again; studies of an archive are listed and loaded "
                  + "once the user agrees")
          .declare();

  /** How a study with a kept session opens again. */
  public static final Setting<Restore> RESTORE =
      Setting.builder(SettingType.of(Restore.class), GROUP, "weasis.hp.restore", Restore.OFFER)
          .since("5.0") // NON-NLS
          .description(
              "When a study with a kept session is opened again: restore it automatically, offer "
                  + "it, or never")
          .declare();

  /** The sessions kept per user, the oldest unpinned ones purged beyond it; 0 for no limit. */
  public static final Setting<Integer> SESSIONS_MAX =
      Setting.builder(SettingType.INTEGER, GROUP, "weasis.hp.sessions.max", 100) // NON-NLS
          .since("5.0") // NON-NLS
          .description("Maximum number of sessions kept per user, 0 for no limit")
          .declare();

  /** Sessions not kept or restored for that many days are purged, pinned too; 0 for no limit. */
  public static final Setting<Integer> SESSIONS_MAX_DAYS =
      Setting.builder(SettingType.INTEGER, GROUP, "weasis.hp.sessions.max.days", 90) // NON-NLS
          .since("5.0") // NON-NLS
          .description("Days after which a session not used again is deleted, 0 for no limit")
          .declare();

  /** The checkpoints kept in memory per instance, the oldest dropped beyond it. */
  public static final Setting<Integer> CHECKPOINTS_MAX =
      Setting.builder(SettingType.INTEGER, GROUP, "weasis.state.checkpoints.max", 10) // NON-NLS
          .since("5.0") // NON-NLS
          .description(
              "Checkpoints of the display kept for a rollback (before a script, a remote batch, "
                  + "a hanging, a restore); the oldest is dropped beyond this number")
          .declare();

  /** Whether the explorer shows a notice after an agent changed the display, with a restore. */
  public static final Setting<Boolean> REMOTE_NOTICE =
      Setting.builder(SettingType.BOOLEAN, GROUP, "weasis.state.notice.remote", true) // NON-NLS
          .since("5.0") // NON-NLS
          .description(
              "Show a notice in the explorer when a remote caller (an agent, a script) changed "
                  + "the display, with a way to restore it")
          .declare();

  private static final Map<String, Setting<Double>> PROVIDER_THRESHOLDS = new ConcurrentHashMap<>();

  /**
   * The confidence a classifier of a feature provider needs to fill or replace a value, {@code
   * weasis.hp.provider.<id>.threshold}, declared on first use with the default of the extractor.
   */
  public static double providerThreshold(String providerId) {
    Setting<Double> setting =
        PROVIDER_THRESHOLDS.computeIfAbsent(
            providerId,
            id ->
                Setting.builder(
                        SettingType.DOUBLE,
                        GROUP,
                        "weasis.hp.provider." + id + ".threshold", // NON-NLS
                        SeriesFeatureExtractor.DEFAULT_THRESHOLD)
                    .since("5.0") // NON-NLS
                    .description(
                        "Confidence the feature provider "
                            + id
                            + " needs to fill or replace a "
                            + "series feature; below it the provider only contests")
                    .declare());
    return Settings.get(setting);
  }

  private HpSettings() {}
}
