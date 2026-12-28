/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.video.player;

import com.formdev.flatlaf.util.SystemInfo;
import java.io.IOException;
import java.nio.file.Path;
import java.util.function.BooleanSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.dicom.video.Messages;
import org.weasis.dicom.video.player.linux.Gst;
import org.weasis.dicom.video.player.linux.GstFrameScanner;
import org.weasis.dicom.video.player.linux.GstVideoEncoder;
import org.weasis.dicom.video.player.linux.GstVideoStream;

/**
 * The video framework Weasis drives on this system. Each system has its backend in a package of its
 * name: {@code linux} (GStreamer), {@code windows} (Media Foundation) and {@code macosx}
 * (AVFoundation). Only the one of Linux is written; nothing of another system's package is loaded.
 */
public final class VideoBackends {
  private static final Logger LOGGER = LoggerFactory.getLogger(VideoBackends.class);

  private static final boolean LINUX =
      System.getProperty("os.name", "")
          .toLowerCase(java.util.Locale.ROOT)
          .contains("linux"); // NON-NLS

  /**
   * {@code -Dweasis.video.player=external} keeps the videos out of the views, for a site that
   * prefers its own player: a video then shows the message with the players outside Weasis.
   */
  private static volatile boolean disabled =
      "external".equalsIgnoreCase(System.getProperty("weasis.video.player")); // NON-NLS

  private VideoBackends() {}

  /** Whether the videos are kept out of the views by the setting of the site. */
  public static boolean disabledBySetting() {
    return disabled;
  }

  /** Keeps the videos out of the views, or lets the views play them again. */
  public static void setDisabled(boolean external) {
    disabled = external;
  }

  /** The framework of the system, whatever the setting, or null when there is none. */
  public static String systemBackend() {
    return LINUX && Gst.isAvailable() ? Gst.version() : null;
  }

  /** Name of the framework that would decode a video, or null when there is none. */
  public static String available() {
    return LINUX && !disabled && Gst.isAvailable() ? Gst.version() : null;
  }

  /**
   * The time of every frame of a video, read by decoding it once; see {@link FrameIndex}.
   *
   * @return null when the scan was cancelled or failed
   */
  public static long[] scanFrameTimes(Path file, BooleanSupplier cancelled) {
    return LINUX && !disabled && Gst.isAvailable() ? GstFrameScanner.scan(file, cancelled) : null;
  }

  /** Names by which the decoders of a coding are known to GStreamer, software ones first. */
  private static final java.util.Map<String, java.util.List<String>> GST_DECODERS = decoderNames();

  private static java.util.Map<String, java.util.List<String>> decoderNames() {
    java.util.Map<String, java.util.List<String>> names = new java.util.LinkedHashMap<>();
    names.put(
        "MPEG-2", // NON-NLS
        java.util.List.of(
            "avdec_mpeg2video", "mpeg2dec", "vampeg2dec", "vaapimpeg2dec", "nvmpeg2videodec"));
    names.put(
        "H.264", // NON-NLS
        java.util.List.of(
            "avdec_h264", "openh264dec", "vah264dec", "vaapih264dec", "nvh264dec", "v4l2h264dec"));
    names.put(
        "HEVC", // NON-NLS
        java.util.List.of(
            "avdec_h265", "libde265dec", "vah265dec", "vaapih265dec", "nvh265dec", "v4l2h265dec"));
    return names;
  }

  /**
   * The decoders found for each coding of a DICOM video, by the names the framework gives them; an
   * empty list for a coding tells that a video of it will not play. Only the usual decoders are
   * looked for: one of another name is not seen here and still plays.
   */
  public static java.util.Map<String, java.util.List<String>> decoders() {
    java.util.Map<String, java.util.List<String>> found = new java.util.LinkedHashMap<>();
    boolean usable = LINUX && Gst.isAvailable();
    GST_DECODERS.forEach(
        (coding, names) ->
            found.put(
                coding,
                usable ? names.stream().filter(Gst::hasElement).toList() : java.util.List.of()));
    return found;
  }

  /** Whether a clip can be cut out of an MP4 video without decoding it. */
  public static boolean canCutClips() {
    return LINUX && !DISABLED && Gst.isAvailable();
  }

  /**
   * Cuts the frames between two times out of an MP4 video into a new MP4 file, without decoding.
   * The clip begins on the key frame at or before {@code start}.
   *
   * @param start time of the first frame asked for, in nanoseconds
   * @param stop time of the last frame asked for
   * @param sound whether the sound track goes with the picture
   * @return what was kept; its {@link Clip#frames()} is 0 when nothing could be cut
   */
  public static Clip cutClip(
      Path source, Path target, long start, long stop, long frameDuration, boolean sound)
      throws java.io.IOException {
    if (!canCutClips()) {
      throw new java.io.IOException("no video framework"); // NON-NLS
    }
    long first =
        ClipCut.startKey(
            org.weasis.dicom.video.player.linux.GstClipWriter.keyTimes(source),
            start,
            frameDuration);
    if (first < 0) {
      return new Clip(0, 0, 0);
    }
    ClipCut cut = new ClipCut(first, stop, frameDuration);
    org.weasis.dicom.video.player.linux.GstClipWriter.write(source, target, cut, sound);
    if (cut.frames() == 0) {
      java.nio.file.Files.deleteIfExists(target);
    }
    return new Clip(first, cut.lastTime(), cut.frames());
  }

  /**
   * A clip that was written.
   *
   * @param first time in the video of its first frame, in nanoseconds
   * @param last time in the video of its last frame
   */
  public record Clip(long first, long last, int frames) {}

  /**
   * The H.264 encoder of this computer, or null when it has none: a video file is then not among
   * the formats of an export. Only the Linux backend encodes for now.
   */
  public static String encoder() {
    return SystemInfo.isLinux ? GstVideoEncoder.encoderName() : null;
  }

  /**
   * Opens a video file to write pictures into.
   *
   * @param width of the pictures, even
   * @param height of the pictures, even
   * @param rateNum pictures in {@code rateDen} seconds
   * @throws IOException when there is no encoder, or when it refuses these pictures
   */
  public static VideoEncoder openEncoder(
      Path file, int width, int height, int rateNum, int rateDen, VideoEncoder.Quality quality)
      throws IOException {
    if (encoder() == null) {
      throw new IOException("no H.264 encoder"); // NON-NLS
    }
    return new GstVideoEncoder(file, width, height, rateNum, rateDen, quality);
  }

  public static VideoStream open(Path file) throws VideoUnavailableException {
    return open(VideoLocation.of(file));
  }

  /**
   * Whether the player of this system reads a video at an address, by pieces: what playing a video
   * left on its server needs.
   */
  public static boolean opensAddresses() {
    if (disabled) {
      return false;
    }
    if (SystemInfo.isMacOS) {
      return Av.readsAddresses();
    }
    return SystemInfo.isLinux ? Gst.isAvailable() : SystemInfo.isWindows && Mf.isAvailable();
  }

  /**
   * Whether a video of this coding can be left on its server and read by pieces. On Linux the
   * framework often comes without decoders, and sometimes without its reader of addresses: such a
   * video is then downloaded, so that a player outside Weasis has its file.
   *
   * @param coding MPEG-2, H.264 or HEVC, as {@link #decoders()} names them; null when not known
   */
  public static boolean opensAddresses(String coding) {
    if (!opensAddresses()) {
      return false;
    }
    if (!SystemInfo.isLinux) {
      return true;
    }
    java.util.List<String> found = coding == null ? null : decoders().get(coding);
    return found != null
        && !found.isEmpty()
        && (Gst.hasElement("souphttpsrc") || Gst.hasElement("curlhttpsrc")); // NON-NLS
  }

  /**
   * Whether the MPEG-2 decoder of this computer gives frames after a seek. The one of libmpeg2
   * (mpeg2dec) does not, and it is the only one of the systems that leave FFmpeg out (RHEL and its
   * kin): a program stream is then read from its start.
   */
  private static boolean seeksProgramStreams() {
    java.util.List<String> found = decoders().get("MPEG-2"); // NON-NLS
    return found == null || found.size() != 1 || !"mpeg2dec".equals(found.getFirst()); // NON-NLS
  }

  public static VideoStream open(VideoLocation location) throws VideoUnavailableException {
    Path file = location.file();
    if (file == null && !opensAddresses()) {
      throw new VideoUnavailableException(Messages.getString("VideoView.no_backend"));
    }
    if (!Gst.isAvailable()) {
      LOGGER.info("No video framework found: {}", Gst.unavailableReason());
      throw new VideoUnavailableException(Messages.getString("VideoView.no_backend"));
    }
    return new GstVideoStream(location.uri(), !location.isoMedia() && !seeksProgramStreams());
  }
}
