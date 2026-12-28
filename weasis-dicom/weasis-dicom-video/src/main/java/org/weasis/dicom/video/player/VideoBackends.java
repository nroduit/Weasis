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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.BooleanSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.util.Bundles;
import org.weasis.dicom.video.Messages;
import org.weasis.dicom.video.player.linux.Gst;
import org.weasis.dicom.video.player.linux.GstClipWriter;
import org.weasis.dicom.video.player.linux.GstFrameScanner;
import org.weasis.dicom.video.player.linux.GstVideoEncoder;
import org.weasis.dicom.video.player.linux.GstVideoStream;
import org.weasis.dicom.video.player.macosx.Av;
import org.weasis.dicom.video.player.macosx.AvClipWriter;
import org.weasis.dicom.video.player.macosx.AvVideoEncoder;
import org.weasis.dicom.video.player.macosx.AvVideoStream;
import org.weasis.dicom.video.player.windows.Mf;
import org.weasis.dicom.video.player.windows.MfClipWriter;
import org.weasis.dicom.video.player.windows.MfVideoEncoder;
import org.weasis.dicom.video.player.windows.MfVideoStream;

/**
 * The video framework Weasis drives on this system. Each system has its backend in a package of its
 * name: {@code linux} (GStreamer), {@code windows} (Media Foundation) and {@code macosx}
 * (AVFoundation). Nothing of another system's package is loaded.
 */
public final class VideoBackends {
  private static final Logger LOGGER = LoggerFactory.getLogger(VideoBackends.class);

  /**
   * {@code -Dweasis.video.player=external} keeps the videos out of the views, for a site that
   * prefers its own player: a video then shows the message with the players outside Weasis.
   */
  private static volatile boolean disabled =
      "external".equalsIgnoreCase(System.getProperty("weasis.video.player")); // NON-NLS

  private VideoBackends() {}

  /** Whether Weasis has a player for this system, whether its framework is installed or not. */
  public static boolean hasBackendForSystem() {
    return SystemInfo.isLinux || SystemInfo.isWindows || SystemInfo.isMacOS;
  }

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
    if (SystemInfo.isLinux) {
      return Gst.isAvailable() ? Gst.version() : null;
    }
    if (SystemInfo.isMacOS) {
      return Av.isAvailable() ? Av.version() : null;
    }
    return SystemInfo.isWindows && Mf.isAvailable() ? Mf.version() : null;
  }

  /** Name of the framework that would decode a video, or null when there is none. */
  public static String available() {
    return disabled ? null : systemBackend();
  }

  /**
   * The time of every frame of a video, read by decoding it once; see {@link FrameIndex}.
   *
   * @return null when the scan was cancelled or failed
   */
  public static long[] scanFrameTimes(Path file, BooleanSupplier cancelled) {
    if (disabled) {
      return null;
    }
    if (SystemInfo.isWindows) {
      return Mf.isAvailable() ? MfVideoStream.scan(file, cancelled) : null;
    }
    if (SystemInfo.isMacOS) {
      return Av.isAvailable() ? AvVideoStream.scan(file, cancelled) : null;
    }
    return SystemInfo.isLinux && Gst.isAvailable() ? GstFrameScanner.scan(file, cancelled) : null;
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
    if (SystemInfo.isWindows) {
      // Windows tells the decoders of a coding itself
      for (String coding : GST_DECODERS.keySet()) {
        found.put(coding, Mf.decoders(coding));
      }
      return found;
    }
    if (SystemInfo.isMacOS) {
      // What macOS decodes by itself, as Apple documents it: the system is not asked
      boolean usable = Av.isAvailable();
      found.put("MPEG-2", java.util.List.of()); // NON-NLS
      found.put(
          "H.264", usable ? java.util.List.of("VideoToolbox") : java.util.List.of()); // NON-NLS
      found.put(
          "HEVC", usable ? java.util.List.of("VideoToolbox") : java.util.List.of()); // NON-NLS
      return found;
    }
    boolean usable = SystemInfo.isLinux && Gst.isAvailable();
    GST_DECODERS.forEach(
        (coding, names) ->
            found.put(
                coding,
                usable ? names.stream().filter(Gst::hasElement).toList() : java.util.List.of()));
    return found;
  }

  /** Whether a clip can be cut out of an MP4 video without decoding it. */
  public static boolean canCutClips() {
    if (disabled) {
      return false;
    }
    if (SystemInfo.isMacOS) {
      return Av.cutsClips();
    }
    if (SystemInfo.isLinux) {
      // The reader and the writer of MP4 files come with the plugin set called "good"
      return Gst.isAvailable() && Gst.hasElement("qtdemux") && Gst.hasElement("mp4mux"); // NON-NLS
    }
    return SystemInfo.isWindows && Mf.isAvailable();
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
      throws IOException {
    if (!canCutClips()) {
      throw new IOException("no video framework"); // NON-NLS
    }
    long[] keyTimes;
    if (SystemInfo.isWindows) {
      keyTimes = MfClipWriter.keyTimes(source);
    } else if (SystemInfo.isMacOS) {
      keyTimes = AvClipWriter.keyTimes(source);
    } else {
      keyTimes = GstClipWriter.keyTimes(source);
    }
    long first = ClipCut.startKey(keyTimes, start, frameDuration);
    if (first < 0) {
      return new Clip(0, 0, 0);
    }
    ClipCut cut = new ClipCut(first, stop, frameDuration);
    if (SystemInfo.isWindows) {
      MfClipWriter.write(source, target, cut, first, sound);
    } else if (SystemInfo.isMacOS) {
      AvClipWriter.write(source, target, cut, first, sound);
    } else {
      GstClipWriter.write(source, target, cut, sound);
    }
    if (cut.frames() == 0) {
      Files.deleteIfExists(target);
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
   * the formats of an export.
   */
  public static String encoder() {
    if (SystemInfo.isWindows) {
      return MfVideoEncoder.encoderName();
    }
    if (SystemInfo.isMacOS) {
      return AvVideoEncoder.encoderName();
    }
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
    if (SystemInfo.isMacOS) {
      return new AvVideoEncoder(file, width, height, rateNum, rateDen, quality);
    }
    return SystemInfo.isWindows
        ? new MfVideoEncoder(file, width, height, rateNum, rateDen, quality)
        : new GstVideoEncoder(file, width, height, rateNum, rateDen, quality);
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
   * framework often comes without decoders, and sometimes without its reader of addresses; Windows
   * has the decoders of HEVC and MPEG-2 only with an add-on. Such a video is then downloaded, so
   * that a player outside Weasis has its file.
   *
   * @param coding MPEG-2, H.264 or HEVC, as {@link #decoders()} names them; null when not known
   */
  public static boolean opensAddresses(String coding) {
    if (!opensAddresses()) {
      return false;
    }
    if (SystemInfo.isWindows) {
      // An MPEG-2 video is never in an MP4 file, see readsByPieces
      return !"MPEG-2".equals(coding) // NON-NLS
          && (coding == null || !Mf.decoders(coding).isEmpty());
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

  /**
   * Whether the player of this system reads the stream at this address by pieces. Media Foundation
   * tells the duration of a program or transport stream at an address from its first bytes and goes
   * no further than that; a bare stream has no container to read. Only an MP4 file is read that way
   * on Windows: the other streams are fetched whole and played as files.
   */
  static boolean readsByPieces(VideoLocation location) {
    return !SystemInfo.isWindows || location.isoMedia();
  }

  // In English for the logs, in the language of the interface for the view
  private static VideoUnavailableException noBackend() {
    String key = "VideoView.no_backend"; // NON-NLS
    return new VideoUnavailableException(
        Bundles.english(Messages.class, key), Messages.getString(key));
  }

  public static VideoStream open(VideoLocation location) throws VideoUnavailableException {
    Path file = location.file();
    if (file == null && !opensAddresses()) {
      throw noBackend();
    }
    if (!hasBackendForSystem() || disabled) {
      throw noBackend();
    }
    if (SystemInfo.isWindows) {
      if (!Mf.isAvailable()) {
        LOGGER.info("No video framework found: {}", Mf.unavailableReason());
        throw noBackend();
      }
      if (file != null) {
        return new MfVideoStream(file);
      }
      if (!readsByPieces(location)) {
        throw new VideoUnavailableException("not an MP4 file at the address"); // NON-NLS
      }
      return new MfVideoStream(location.address());
    }
    if (SystemInfo.isMacOS) {
      if (!Av.isAvailable()) {
        LOGGER.info("No video framework found: {}", Av.unavailableReason());
        throw noBackend();
      }
      return file != null ? new AvVideoStream(file) : new AvVideoStream(location.address());
    }
    if (!Gst.isAvailable()) {
      LOGGER.info("No video framework found: {}", Gst.unavailableReason());
      throw noBackend();
    }
    return new GstVideoStream(location.uri(), !location.isoMedia() && !seeksProgramStreams());
  }
}
