/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.wado;

import java.util.Locale;
import java.util.Optional;
import java.util.function.Supplier;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.setting.Setting;
import org.weasis.core.api.setting.SettingType;
import org.weasis.core.api.setting.Settings;

/**
 * Which series of a remote load are downloaded without being asked for. The series that are not
 * stay in the explorer, counted as not downloaded, and showing one downloads it.
 *
 * <p>The two protocol strategies need to know what a series is before its images are here: one
 * instance of each series is fetched first, then the hanging protocol of the study says which
 * series it shows. When no protocol hangs the study, every series is downloaded.
 */
public enum DownloadStrategy {
  /** Every series, the ones the protocol shows first. */
  ALL,
  /** The series the protocol shows, then the others behind them. */
  PROTOCOL_THEN_REST,
  /** The series the protocol shows only; the others when they are opened. */
  PROTOCOL,
  /** Nothing until a series is opened. */
  NONE;

  /** The setting of 4.x this one replaces: false is {@link #NONE}, true is {@link #ALL}. */
  public static final String LEGACY_IMMEDIATELY = "weasis.download.immediately"; // NON-NLS

  public static final Setting<DownloadStrategy> SETTING =
      Setting.builder(
              SettingType.of(DownloadStrategy.class),
              "weasis-dicom-explorer", // NON-NLS
              "weasis.download.strategy", // NON-NLS
              ALL)
          .since("5.0") // NON-NLS
          .description(
              "Series of a remote load downloaded without being asked for: ALL downloads every "
                  + "series, PROTOCOL_THEN_REST the series the hanging protocol shows then the "
                  + "others, PROTOCOL only the series the hanging protocol shows (the others when "
                  + "they are opened), NONE nothing until a series is opened")
          .declare();

  private static final ThreadLocal<DownloadStrategy> OVERRIDE = new ThreadLocal<>();

  /**
   * The strategy of the load being started: the one given for this load, else the setting. Where
   * the setting was never set, the 4.x choice of not downloading at once still holds.
   */
  public static DownloadStrategy current() {
    DownloadStrategy forced = OVERRIDE.get();
    return forced != null ? forced : Settings.get(SETTING, DownloadStrategy::legacy);
  }

  /** The strategy given for the load being started on this thread, null when none was. */
  public static DownloadStrategy forced() {
    return OVERRIDE.get();
  }

  private static DownloadStrategy legacy() {
    try {
      return GuiUtils.getUICore()
              .getSystemPreferences()
              .getBooleanProperty(LEGACY_IMMEDIATELY, true)
          ? ALL
          : NONE;
    } catch (IllegalStateException e) {
      return ALL; // no application around, as in a test
    }
  }

  /**
   * Runs the start of a load under a strategy of its own. The load must read {@link #current()} on
   * this thread: a task that starts later is given the value with {@link #with}.
   */
  public static <T> T with(DownloadStrategy strategy, Supplier<T> start) {
    DownloadStrategy before = OVERRIDE.get();
    if (strategy != null) {
      OVERRIDE.set(strategy);
    }
    try {
      return start.get();
    } finally {
      if (before == null) {
        OVERRIDE.remove();
      } else {
        OVERRIDE.set(before);
      }
    }
  }

  /** The strategy named as the commands and a manifest do: {@code protocol-then-rest}. */
  public static Optional<DownloadStrategy> parse(String text) {
    if (text == null || text.isBlank()) {
      return Optional.empty();
    }
    String name = text.trim().toUpperCase(Locale.ROOT).replace('-', '_');
    for (DownloadStrategy strategy : values()) {
      if (strategy.name().equals(name)) {
        return Optional.of(strategy);
      }
    }
    return Optional.empty();
  }

  /** The name the commands and a manifest use. */
  public String id() {
    return name().toLowerCase(Locale.ROOT).replace('_', '-');
  }

  /** Whether the downloads start with the load. */
  public boolean startsAtOnce() {
    return this != NONE;
  }

  /** Whether the hanging protocol decides which series are downloaded. */
  public boolean followsProtocol() {
    return this == PROTOCOL_THEN_REST || this == PROTOCOL;
  }
}
