/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.video;

import java.nio.file.Path;
import java.util.Optional;
import org.weasis.core.api.setting.Scope;
import org.weasis.core.api.setting.Setting;
import org.weasis.core.api.setting.SettingType;
import org.weasis.core.api.setting.Settings;
import org.weasis.dicom.codec.DicomVideoElement;
import org.weasis.dicom.video.player.ExternalPlayers;
import org.weasis.dicom.video.player.ExternalPlayers.Player;
import org.weasis.dicom.video.player.VideoBackends;
import org.weasis.dicom.video.player.VideoEncoder;

/**
 * The settings of the videos: whether Weasis plays them itself, and which program outside Weasis
 * opens them. They are facts of the workstation, its decoders and its programs, so they are kept
 * with it and not with the user.
 */
public final class VideoSettings {

  private static final String GROUP = "weasis-dicom-video"; // NON-NLS

  public static final String INTERNAL = "internal"; // NON-NLS
  public static final String EXTERNAL = "external"; // NON-NLS

  /** Whether the views play the videos, or leave them to a player outside Weasis. */
  public static final Setting<String> PLAYER =
      Setting.builder(SettingType.STRING, GROUP, "weasis.video.player", INTERNAL) // NON-NLS
          .scope(Scope.MACHINE)
          .since("5.0") // NON-NLS
          .description(
              "Where videos play: internal (in the views, with the decoders of the system) or"
                  + " external (a view shows a message with the players outside Weasis)")
          .declare();

  /** The program that opens a video outside Weasis; empty to let Weasis choose. */
  public static final Setting<String> EXTERNAL_PLAYER =
      Setting.builder(SettingType.STRING, GROUP, "weasis.video.external.player", "") // NON-NLS
          .scope(Scope.MACHINE)
          .program()
          .since("5.0") // NON-NLS
          .description(
              "Absolute path of the program that opens a video outside Weasis; empty for VLC when"
                  + " it is found, else the program the system associates with the file")
          .declare();

  /** Whether VLC, when it is found, comes before the program the system associates. */
  public static final Setting<Boolean> PREFER_VLC =
      Setting.builder(SettingType.BOOLEAN, GROUP, "weasis.video.external.vlc", true) // NON-NLS
          .scope(Scope.MACHINE)
          .since("5.0") // NON-NLS
          .description(
              "Open videos in VLC when it is installed, before the program the system associates"
                  + " with the file")
          .declare();

  /** How much a video that Weasis writes is compressed. */
  public static final Setting<String> RECORD_QUALITY =
      Setting.builder(
              SettingType.STRING, GROUP, "weasis.video.record.quality", "balanced") // NON-NLS
          .since("5.0") // NON-NLS
          .description(
              "Quality of the MP4 files of the animation export and of the recording: smaller"
                  + " (smaller file), balanced or higher (higher quality)")
          .declare();

  private VideoSettings() {}

  /** The quality of the setting; balanced for a value that is not one of the three. */
  public static VideoEncoder.Quality recordQuality() {
    String value = Settings.get(RECORD_QUALITY);
    for (VideoEncoder.Quality quality : VideoEncoder.Quality.values()) {
      if (quality.name().equalsIgnoreCase(value == null ? "" : value.trim())) {
        return quality;
      }
    }
    return VideoEncoder.Quality.BALANCED;
  }

  /** Whether the videos are left to a player outside Weasis. */
  public static boolean external() {
    return EXTERNAL.equalsIgnoreCase(Settings.get(PLAYER));
  }

  /**
   * Puts the setting of the player in force: the videos opened from now on play in the views, or
   * show the message. The views already open stay as they are.
   */
  public static void apply() {
    boolean external = external();
    VideoBackends.setDisabled(external);
    DicomVideoElement.setFrameSource(
        !external && VideoBackends.available() != null ? VideoSession.FRAME_SOURCE : null);
    DicomVideoElement.setStreaming(
        syntax -> VideoBackends.opensAddresses(VideoControls.codingOf(syntax)));
  }

  /** The program of the setting, when it is one that can be started. */
  public static Optional<Player> configuredPlayer() {
    String path = Settings.get(EXTERNAL_PLAYER);
    if (path == null || path.isBlank()) {
      return Optional.empty();
    }
    try {
      return ExternalPlayers.playerAt(Path.of(path.strip()));
    } catch (java.nio.file.InvalidPathException e) {
      return Optional.empty();
    }
  }

  /**
   * The program a video is opened with outside Weasis: the one of the setting, else VLC when it is
   * found and preferred; empty when the system is left to choose by the type of the file.
   *
   * @param again true to look for VLC once more, after the user may have installed it
   */
  public static Optional<Player> externalPlayer(boolean again) {
    Optional<Player> configured = configuredPlayer();
    if (configured.isPresent()) {
      return configured;
    }
    return Boolean.TRUE.equals(Settings.get(PREFER_VLC))
        ? ExternalPlayers.vlc(again)
        : Optional.empty();
  }
}
