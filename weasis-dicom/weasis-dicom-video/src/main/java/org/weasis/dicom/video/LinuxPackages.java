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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * What to install on a Linux computer so that its GStreamer plays a video: the packages of the
 * distribution, or the fact that the distribution has no decoder for the coding.
 *
 * <p>The lists are what was measured on each distribution with its official repositories: the
 * smallest set that brings the decoders, the readers of the MPEG-2 and bare H.264 streams, and the
 * reader of addresses. Fedora, openSUSE and RHEL build FFmpeg without H.264 and HEVC: H.264 comes
 * from OpenH264 where the distribution has it, and HEVC from nowhere.
 */
final class LinuxPackages {

  /** The distributions told apart, by what their package names and their decoders are. */
  enum Family {
    DEBIAN,
    FEDORA,
    RHEL,
    SUSE,
    ARCH,
    UNKNOWN
  }

  /**
   * The advice for a video.
   *
   * @param distribution the name of the distribution as it tells it, null when not known
   * @param packages the packages to install, empty when nothing can be named
   * @param provided false when the distribution has no decoder for the coding of the video
   */
  record Advice(String distribution, List<String> packages, boolean provided) {}

  private static final List<Path> RELEASE_FILES =
      List.of(Path.of("/etc/os-release"), Path.of("/usr/lib/os-release")); // NON-NLS

  private static volatile Map<String, String> release; // NOSONAR never changed once read

  private LinuxPackages() {}

  /** The advice on this computer for a video of this coding; coding may be null. */
  static Advice advice(String coding) {
    Map<String, String> values = release;
    if (values == null) {
      values = readRelease();
      release = values;
    }
    return advice(values, coding);
  }

  /**
   * @param release the values of the os-release file of the system
   * @param coding MPEG-2, H.264 or HEVC; null when not known, the packages are then given
   */
  static Advice advice(Map<String, String> release, String coding) {
    String name = release.get("NAME"); // NON-NLS
    int major = major(release.get("VERSION_ID")); // NON-NLS
    return switch (family(release)) {
      case DEBIAN ->
          new Advice(
              name,
              List.of(
                  "gstreamer1.0-plugins-good", // NON-NLS
                  "gstreamer1.0-plugins-bad", // NON-NLS
                  "gstreamer1.0-libav"), // NON-NLS
              true);
      case ARCH ->
          new Advice(
              name, List.of("gst-plugins-good", "gst-plugins-bad", "gst-libav"), true); // NON-NLS
      case FEDORA ->
          new Advice(
              name,
              List.of(
                  "gstreamer1-plugins-good", // NON-NLS
                  "gstreamer1-plugins-bad-free", // NON-NLS
                  "gstreamer1-plugin-libav", // NON-NLS
                  "gstreamer1-plugin-openh264"), // NON-NLS
              !"HEVC".equals(coding)); // NON-NLS
      case SUSE -> {
        List<String> packages =
            new java.util.ArrayList<>(
                List.of(
                    "gstreamer-plugins-good", // NON-NLS
                    "gstreamer-plugins-bad", // NON-NLS
                    "gstreamer-plugins-libav")); // NON-NLS
        // OpenH264 is a package of its own before Leap 16
        if (major == 15) {
          packages.add("gstreamer-plugin-openh264"); // NON-NLS
        }
        yield new Advice(name, List.copyOf(packages), !"HEVC".equals(coding)); // NON-NLS
      }
      case RHEL ->
          // Only the MPEG-2 decoder of libmpeg2, and from version 9
          new Advice(
              name,
              List.of(
                  "gstreamer1-plugins-good", // NON-NLS
                  "gstreamer1-plugins-bad-free", // NON-NLS
                  "gstreamer1-plugins-ugly-free"), // NON-NLS
              (coding == null || "MPEG-2".equals(coding)) && major != 8); // NON-NLS
      case UNKNOWN -> new Advice(name, List.of(), true);
    };
  }

  static Family family(Map<String, String> release) {
    String id = lower(release.get("ID")); // NON-NLS
    List<String> like = List.of(lower(release.get("ID_LIKE")).split("\\s+")); // NON-NLS
    if (id.equals("debian") || id.equals("ubuntu") || like.contains("debian")) { // NON-NLS
      return Family.DEBIAN;
    }
    if (like.contains("ubuntu")) { // NON-NLS
      return Family.DEBIAN;
    }
    // Amazon Linux names Fedora as its kin but has other packages and decoders
    if (id.equals("amzn")) { // NON-NLS
      return Family.UNKNOWN;
    }
    // AlmaLinux and Rocky Linux name RHEL, and Fedora too: RHEL comes first
    if (id.equals("rhel") || like.contains("rhel")) { // NON-NLS
      return Family.RHEL;
    }
    if (id.equals("fedora") || like.contains("fedora")) { // NON-NLS
      return Family.FEDORA;
    }
    if (id.startsWith("opensuse") || id.equals("sles") || like.contains("suse")) { // NON-NLS
      return Family.SUSE;
    }
    if (id.equals("arch") || like.contains("arch")) { // NON-NLS
      return Family.ARCH;
    }
    return Family.UNKNOWN;
  }

  /** Reads the KEY=value lines of an os-release file, values without their quotes. */
  static Map<String, String> parse(List<String> lines) {
    Map<String, String> values = new HashMap<>();
    for (String line : lines) {
      int equals = line.indexOf('=');
      if (equals <= 0 || line.startsWith("#")) {
        continue;
      }
      String value = line.substring(equals + 1).trim();
      if (value.length() >= 2
          && (value.charAt(0) == '"' || value.charAt(0) == '\'')
          && value.charAt(value.length() - 1) == value.charAt(0)) {
        value = value.substring(1, value.length() - 1);
      }
      values.put(line.substring(0, equals).trim(), value);
    }
    return values;
  }

  private static Map<String, String> readRelease() {
    for (Path file : RELEASE_FILES) {
      try {
        if (Files.isReadable(file)) {
          return parse(Files.readAllLines(file));
        }
      } catch (IOException | RuntimeException e) {
        // The next file, then a system that is not known
      }
    }
    return Map.of();
  }

  private static int major(String version) {
    if (version == null) {
      return -1;
    }
    int end = 0;
    while (end < version.length() && Character.isDigit(version.charAt(end))) {
      end++;
    }
    try {
      return end == 0 ? -1 : Integer.parseInt(version.substring(0, end));
    } catch (NumberFormatException e) {
      return -1;
    }
  }

  private static String lower(String value) {
    return value == null ? "" : value.toLowerCase(Locale.ROOT);
  }
}
