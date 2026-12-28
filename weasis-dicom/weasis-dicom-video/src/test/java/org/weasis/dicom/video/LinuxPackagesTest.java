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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.weasis.dicom.video.LinuxPackages.Advice;
import org.weasis.dicom.video.LinuxPackages.Family;

/** The values are those of the os-release file of each distribution. */
@DisplayNameGeneration(ReplaceUnderscores.class)
class LinuxPackagesTest {

  private static final Map<String, String> UBUNTU =
      Map.of("NAME", "Ubuntu", "ID", "ubuntu", "ID_LIKE", "debian", "VERSION_ID", "24.04");
  private static final Map<String, String> DEBIAN =
      Map.of("NAME", "Debian GNU/Linux", "ID", "debian", "VERSION_ID", "13");
  private static final Map<String, String> FEDORA =
      Map.of("NAME", "Fedora Linux", "ID", "fedora", "VERSION_ID", "45");
  private static final Map<String, String> ALMA_8 = alma("8.10");
  private static final Map<String, String> ALMA_10 = alma("10.3");
  private static final Map<String, String> LEAP_15 = leap("15.6");
  private static final Map<String, String> LEAP_16 = leap("16.0");
  private static final Map<String, String> TUMBLEWEED =
      Map.of(
          "NAME", "openSUSE Tumbleweed",
          "ID", "opensuse-tumbleweed",
          "ID_LIKE", "opensuse suse",
          "VERSION_ID", "20261227");
  private static final Map<String, String> ARCH =
      Map.of("NAME", "Arch Linux", "ID", "arch", "VERSION_ID", "20261227.0.654923");
  private static final Map<String, String> AMAZON =
      Map.of("NAME", "Amazon Linux", "ID", "amzn", "ID_LIKE", "fedora", "VERSION_ID", "2023");

  private static Map<String, String> alma(String version) {
    return Map.of(
        "NAME",
        "AlmaLinux",
        "ID",
        "almalinux",
        "ID_LIKE",
        "rhel centos fedora",
        "VERSION_ID",
        version);
  }

  private static Map<String, String> leap(String version) {
    return Map.of(
        "NAME",
        "openSUSE Leap",
        "ID",
        "opensuse-leap",
        "ID_LIKE",
        "suse opensuse",
        "VERSION_ID",
        version);
  }

  @Test
  void each_distribution_is_put_in_its_family() {
    assertEquals(Family.DEBIAN, LinuxPackages.family(UBUNTU));
    assertEquals(Family.DEBIAN, LinuxPackages.family(DEBIAN));
    assertEquals(
        Family.DEBIAN, LinuxPackages.family(Map.of("ID", "linuxmint", "ID_LIKE", "ubuntu")));
    assertEquals(Family.FEDORA, LinuxPackages.family(FEDORA));
    assertEquals(Family.RHEL, LinuxPackages.family(ALMA_10));
    assertEquals(Family.RHEL, LinuxPackages.family(Map.of("ID", "rhel")));
    assertEquals(Family.SUSE, LinuxPackages.family(LEAP_16));
    assertEquals(Family.SUSE, LinuxPackages.family(TUMBLEWEED));
    assertEquals(Family.ARCH, LinuxPackages.family(ARCH));
    assertEquals(Family.ARCH, LinuxPackages.family(Map.of("ID", "manjaro", "ID_LIKE", "arch")));
    assertEquals(Family.UNKNOWN, LinuxPackages.family(AMAZON));
    assertEquals(Family.UNKNOWN, LinuxPackages.family(Map.of()));
  }

  @Test
  void debian_and_ubuntu_install_three_packages_for_every_coding() {
    for (String coding : new String[] {"MPEG-2", "H.264", "HEVC", null}) {
      Advice advice = LinuxPackages.advice(UBUNTU, coding);
      assertTrue(advice.provided());
      assertEquals(
          List.of("gstreamer1.0-plugins-good", "gstreamer1.0-plugins-bad", "gstreamer1.0-libav"),
          advice.packages());
    }
    assertEquals("Debian GNU/Linux", LinuxPackages.advice(DEBIAN, "H.264").distribution());
  }

  @Test
  void fedora_and_opensuse_have_no_hevc_decoder() {
    assertTrue(LinuxPackages.advice(FEDORA, "H.264").provided());
    assertTrue(LinuxPackages.advice(FEDORA, "MPEG-2").provided());
    assertFalse(LinuxPackages.advice(FEDORA, "HEVC").provided());
    assertTrue(
        LinuxPackages.advice(FEDORA, "H.264").packages().contains("gstreamer1-plugin-openh264"));
    assertFalse(LinuxPackages.advice(LEAP_16, "HEVC").provided());
    assertTrue(LinuxPackages.advice(TUMBLEWEED, "H.264").provided());
  }

  @Test
  void openh264_is_a_package_of_its_own_on_leap_15_only() {
    assertTrue(
        LinuxPackages.advice(LEAP_15, "H.264").packages().contains("gstreamer-plugin-openh264"));
    assertFalse(
        LinuxPackages.advice(LEAP_16, "H.264").packages().contains("gstreamer-plugin-openh264"));
    assertFalse(
        LinuxPackages.advice(TUMBLEWEED, "H.264").packages().contains("gstreamer-plugin-openh264"));
  }

  @Test
  void rhel_has_the_mpeg2_decoder_only_and_from_version_9() {
    assertTrue(LinuxPackages.advice(ALMA_10, "MPEG-2").provided());
    assertFalse(LinuxPackages.advice(ALMA_10, "H.264").provided());
    assertFalse(LinuxPackages.advice(ALMA_10, "HEVC").provided());
    assertFalse(LinuxPackages.advice(ALMA_8, "MPEG-2").provided());
    assertFalse(LinuxPackages.advice(ALMA_8, null).provided());
  }

  @Test
  void arch_installs_its_own_package_names() {
    assertEquals(
        List.of("gst-plugins-good", "gst-plugins-bad", "gst-libav"),
        LinuxPackages.advice(ARCH, "MPEG-2").packages());
  }

  @Test
  void an_unknown_distribution_gets_no_package_name() {
    Advice advice = LinuxPackages.advice(AMAZON, "H.264");
    assertTrue(advice.packages().isEmpty());
    assertTrue(advice.provided());
    assertTrue(LinuxPackages.advice(Map.of(), "H.264").packages().isEmpty());
  }

  @Test
  void the_release_file_is_read_with_and_without_quotes() {
    Map<String, String> values =
        LinuxPackages.parse(
            List.of(
                "NAME=\"AlmaLinux\"",
                "# a comment",
                "",
                "ID=almalinux",
                "ID_LIKE='rhel centos fedora'",
                "VERSION_ID=\"10.3\""));
    assertEquals("AlmaLinux", values.get("NAME"));
    assertEquals("almalinux", values.get("ID"));
    assertEquals("rhel centos fedora", values.get("ID_LIKE"));
    assertEquals(Family.RHEL, LinuxPackages.family(values));
  }

  @Test
  void the_message_names_the_distribution_and_its_packages() {
    String text =
        VideoFallbackPanel.linuxAdvice(Map.of(), LinuxPackages.advice(UBUNTU, "H.264"), "H.264");
    assertTrue(text.contains("Ubuntu"), text);
    assertTrue(text.contains("gstreamer1.0-libav"), text);
  }

  @Test
  void the_message_says_when_the_distribution_has_no_decoder() {
    String text =
        VideoFallbackPanel.linuxAdvice(Map.of(), LinuxPackages.advice(FEDORA, "HEVC"), "HEVC");
    assertTrue(text.contains("Fedora Linux") && text.contains("HEVC"), text);
    assertFalse(text.contains("gstreamer1"), text);
  }

  @Test
  void a_sandbox_never_names_the_packages_of_the_system() {
    Advice ubuntu = LinuxPackages.advice(UBUNTU, "H.264");
    String flatpak =
        VideoFallbackPanel.linuxAdvice(
            Map.of("FLATPAK_ID", "io.github.nroduit.Weasis"), ubuntu, "H.264");
    assertTrue(flatpak.contains("org.freedesktop.Platform.codecs-extra"), flatpak);
    assertFalse(flatpak.contains("gstreamer1.0"), flatpak);
    String snap = VideoFallbackPanel.linuxAdvice(Map.of("SNAP", "/snap/weasis/1"), ubuntu, "H.264");
    assertFalse(snap.contains("gstreamer1.0"), snap);
  }

  @Test
  void an_unknown_distribution_gets_the_general_sentence() {
    String text =
        VideoFallbackPanel.linuxAdvice(Map.of(), LinuxPackages.advice(Map.of(), "H.264"), "H.264");
    assertTrue(text.contains("GStreamer"), text);
  }

  @Test
  void no_advice_to_install_when_the_distribution_has_no_decoder() {
    String none =
        VideoFallbackPanel.linuxReason(
            VideoFallbackPanel.Cause.STREAM,
            Map.of(),
            LinuxPackages.advice(FEDORA, "HEVC"),
            "HEVC");
    assertFalse(none.contains("Install"), none);
    assertTrue(none.contains("VLC"), none);
    String missing =
        VideoFallbackPanel.linuxReason(
            VideoFallbackPanel.Cause.NO_FRAMEWORK,
            Map.of(),
            LinuxPackages.advice(ALMA_8, "H.264"),
            "H.264");
    assertFalse(missing.contains("Install"), missing);
    assertTrue(missing.contains("GStreamer") && missing.contains("VLC"), missing);
  }

  @Test
  void the_advice_to_install_stays_when_packages_exist() {
    String text =
        VideoFallbackPanel.linuxReason(
            VideoFallbackPanel.Cause.STREAM,
            Map.of(),
            LinuxPackages.advice(FEDORA, "H.264"),
            "H.264");
    assertTrue(text.contains("Install") && text.contains("gstreamer1-plugin-openh264"), text);
    // In a sandbox the distribution does not count
    String flatpak =
        VideoFallbackPanel.linuxReason(
            VideoFallbackPanel.Cause.STREAM,
            Map.of("FLATPAK_ID", "io.github.nroduit.Weasis"),
            LinuxPackages.advice(FEDORA, "HEVC"),
            "HEVC");
    assertTrue(flatpak.contains("org.freedesktop.Platform.codecs-extra"), flatpak);
  }
}
