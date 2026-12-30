/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.launcher;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class UtilsTest {

  @ParameterizedTest
  @ValueSource(
      strings = {
        "weasis://",
        "weasis://host/study",
        "weasis-pro://host/study",
        // A URI scheme is case-insensitive (RFC 3986 §3.1); the OS or browser may hand it over in
        // any case. All of these must be treated as a link so the origin and command rules apply.
        "WEASIS://host/study",
        "Weasis://host/study",
        "WEASIS-PRO://host/study",
        // The rest may span newlines (DOTALL).
        "weasis://host/\nstudy",
      })
  void getWeasisProtocolIndexDetectsLinkWhateverTheCase(String uri) {
    assertEquals(0, Utils.getWeasisProtocolIndex(uri));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "https://host/study",
        "file:/tmp/study.dcm",
        "/tmp/study.dcm",
        // Must be the scheme, not merely contain the word.
        "not-weasis://host",
        "xweasis://host",
      })
  void getWeasisProtocolIndexIgnoresNonLinks(String arg) {
    assertEquals(-1, Utils.getWeasisProtocolIndex(arg));
  }

  @Test
  void getWeasisProtocolIndexReturnsFirstMatchingArgument() {
    assertEquals(1, Utils.getWeasisProtocolIndex("/tmp/a.dcm", "WEASIS://host", "weasis://other"));
  }

  @Test
  void getWeasisProtocolIndexIsNullSafe() {
    assertEquals(-1, Utils.getWeasisProtocolIndex((String[]) null));
    assertEquals(-1, Utils.getWeasisProtocolIndex((String) null));
    assertEquals(1, Utils.getWeasisProtocolIndex(null, "weasis://host"));
  }

  /**
   * A path or URI quoted by {@link Utils#quoteCommandArgument}, once placed after {@code dicom:get
   * -l}, must be read back by the command parser as exactly three tokens, the last being the
   * untouched value: a crafted name cannot split into extra arguments.
   */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "/home/me/study.dcm",
        "C:\\Users\\me\\DICOM\\study.dcm",
        "/tmp/with space/study.dcm",
        "/tmp/study$(id).dcm",
        "/tmp/a\";rm -rf ~;\".dcm",
        "/tmp/O'Brien.dcm",
        "/tmp/${weird}.dcm",
        "https://pacs.org/manifest?a=1&b=2",
      })
  void quotedArgumentParsesBackAsOneToken(String value) throws Exception {
    String[] tokens =
        parseCommandString("dicom:get -l " + Utils.quoteCommandArgument(value).orElseThrow());
    assertEquals(3, tokens.length, java.util.Arrays.toString(tokens));
    assertEquals("dicom:get", tokens[0]);
    assertEquals("-l", tokens[1]);
    assertEquals(value, tokens[2]);
  }

  @Test
  void quoteCommandArgumentRejectsUnrepresentableAndControl() {
    assertTrue(Utils.quoteCommandArgument(null).isEmpty());
    assertTrue(Utils.quoteCommandArgument("").isEmpty());
    // Both quote kinds cannot be represented by a parser without an escape character.
    assertTrue(Utils.quoteCommandArgument("a\"b'c").isEmpty());
    for (String value :
        new String[] {"/tmp/a\nb.dcm", "/tmp/a\tb.dcm", "/tmp/a\u2028b.dcm", "/tmp/a\u0000b.dcm"}) {
      assertTrue(Utils.quoteCommandArgument(value).isEmpty(), value);
    }
  }

  /** The value as the command line of this branch quotes it. */
  private static String command(String option, String value) {
    return "dicom:get " + option + " \"" + value + "\"";
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "http://host/a.dcm",
        "https://host:8443/wado?objectUID=1.2&contentType=application%2Fdicom",
        "HTTPS://host/a.dcm",
      })
  void anHttpUrlIsDownloaded(String url) {
    assertEquals(Optional.of(command("-r", url)), Utils.toLoadCommand(url));
  }

  @Test
  void aFileUriIsLoadedByItsPath(@TempDir Path dir) {
    Path file = dir.resolve("a b.dcm");
    String rawPath = file.toUri().getRawPath();
    Optional<String> expected = Optional.of(command("-l", file.toString()));
    for (String uri :
        List.of(
            "file:" + rawPath,
            "file://" + rawPath,
            "FILE://" + rawPath,
            "file://localhost" + rawPath)) {
      assertEquals(expected, Utils.toLoadCommand(uri), uri);
    }
  }

  @Test
  void aFileUriWithAHostIsAShareOnWindowsOnly() {
    assertEquals(
        Optional.of(command("-l", "\\\\server/share/a b.dcm")),
        Utils.toLoadCommand("file://server/share/a%20b.dcm", true));
    // "home" is a host here, not a folder
    assertEquals(Optional.empty(), Utils.toLoadCommand("file://home/file.dcm", false));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"/tmp/a b.dcm", "C:\\data\\a.dcm", "C:/data/a.dcm", "study:1.dcm", "a.dcm"})
  void aPathIsLoadedAsIs(String path) {
    assertEquals(Optional.of(command("-l", path)), Utils.toLoadCommand(path));
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(
      strings = {
        " ",
        "ftp://host/a.dcm",
        "weasis://host",
        "http://host/a b.dcm",
        "http://host/$(x y)",
        "file:///tmp/a%00.dcm",
        "file:///tmp/a%0Ab.dcm",
        "file:///tmp/a b.dcm",
        "/tmp/a\nb.dcm",
      })
  void whatCannotBeLoadedIsIgnored(String source) {
    assertEquals(Optional.empty(), Utils.toLoadCommand(source));
  }

  /** Reflectively calls the package-private command parser, to check the real round trip. */
  private static String[] parseCommandString(String commandString) throws Exception {
    var m =
        Class.forName("org.weasis.core.api.command.CommandManager")
            .getDeclaredMethod("parseCommandString", String.class);
    m.setAccessible(true);
    return (String[]) m.invoke(null, commandString);
  }

  @Test
  void aWebLinkOfTheConfigurationCannotLeaveItsAttribute() {
    org.junit.jupiter.api.Assertions.assertEquals(
        "https://weasis.org/a?b=1&amp;c=&quot;&gt;&lt;object&gt;", // NON-NLS
        Utils.webLinkAttribute(" https://weasis.org/a?b=1&c=\"><object>")); // NON-NLS
    org.junit.jupiter.api.Assertions.assertNull(Utils.webLinkAttribute("javascript:alert(1)"));
    org.junit.jupiter.api.Assertions.assertNull(Utils.webLinkAttribute("\"><object>"));
    org.junit.jupiter.api.Assertions.assertNull(Utils.webLinkAttribute(null));
  }
}
