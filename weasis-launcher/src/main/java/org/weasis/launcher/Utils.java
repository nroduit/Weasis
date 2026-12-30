/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.launcher;

import com.formdev.flatlaf.util.SystemInfo;
import java.awt.Desktop;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.LoggerFactory;
import org.weasis.pref.LinkCommands;

public class Utils {
  private static final org.slf4j.Logger LOGGER = LoggerFactory.getLogger(Utils.class);

  /** The scheme of a hierarchical URI; two characters at least, as one is a Windows drive. */
  private static final Pattern URI_SCHEME = Pattern.compile("^([a-zA-Z][a-zA-Z0-9+.-]+)://");

  private Utils() {}

  /**
   * Converts a string to a boolean, returning false if the string is null or empty.
   *
   * @param value the input string, may be null or empty
   * @return true if the string equals "true" (case-insensitive), false otherwise
   */
  public static boolean emptyToFalse(String value) {
    return hasText(value) && Boolean.parseBoolean(value);
  }

  /**
   * Converts a string to a boolean, returning true if the string is null or empty.
   *
   * @param value the input string, may be null or empty
   * @return false if the string equals "false" (case-insensitive), true otherwise
   */
  public static boolean emptyToTrue(String value) {
    return !hasText(value) || Boolean.parseBoolean(value);
  }

  public static boolean hasLength(CharSequence str) {
    return str != null && !str.isEmpty();
  }

  public static boolean hasText(CharSequence str) {
    return hasLength(str) && str.chars().anyMatch(c -> !Character.isWhitespace(c));
  }

  /**
   * The {@code weasis://} (or {@code weasis-<profile>://}) scheme of a link. Case-insensitive,
   * because a URI scheme is case-insensitive (RFC 3986 §3.1) and the OS or the browser may hand it
   * over in any case: a scheme such as {@code WEASIS://} must still be recognized as a link so the
   * origin and command rules apply to it. {@code DOTALL} lets the rest span newlines.
   */
  private static final Pattern WEASIS_URI =
      Pattern.compile("^weasis(-\\w+)?://.*", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

  public static Pattern getWeasisProtocolPattern() {
    return WEASIS_URI;
  }

  public static int getWeasisProtocolIndex(String... params) {
    if (params == null) {
      return -1;
    }
    for (int i = 0; i < params.length; i++) {
      if (params[i] != null && WEASIS_URI.matcher(params[i]).matches()) {
        return i;
      }
    }
    return -1;
  }

  /**
   * The command that loads what the OS, a browser or the command line hands over: a path, a {@code
   * file:} URI or an {@code http(s)} URL. A {@code file:} URI is a local file whatever its form, so
   * it is loaded by its path and never goes through the download code. The value is single-quoted
   * so that a crafted name cannot break out of the command and reach the Gogo shell (see {@link
   * LinkCommands#quoteArgument}).
   *
   * @param source the raw path or URI, may be null
   * @return the command, or empty (the reason is logged) when the source cannot be loaded
   */
  public static Optional<String> toLoadCommand(String source) {
    return toLoadCommand(source, SystemInfo.isWindows);
  }

  static Optional<String> toLoadCommand(String source, boolean windows) {
    if (!hasText(source)) {
      return Optional.empty();
    }
    String option = "-l"; // NON-NLS
    String value = source;
    try {
      if (source.regionMatches(true, 0, "file:", 0, 5)) { // NON-NLS
        value = fileUriToPath(new URI(source), windows);
      } else {
        // Only "scheme://" is a URI: "C:\\dir" and "study:1.dcm" are paths
        Matcher matcher = URI_SCHEME.matcher(source);
        if (matcher.lookingAt()) {
          String scheme = matcher.group(1);
          if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) { // NON-NLS
            LOGGER.warn("Ignore a URI whose scheme cannot be loaded: {}", source);
            return Optional.empty();
          }
          value = new URI(source).toString();
          option = "-r"; // NON-NLS
        }
      }
    } catch (URISyntaxException | IllegalArgumentException e) {
      LOGGER.warn("Ignore a URI that cannot be loaded: {}", source, e);
      return Optional.empty();
    }

    Optional<String> quoted = LinkCommands.quoteArgument(value);
    if (quoted.isEmpty()) {
      LOGGER.warn("Ignore a file or URI that cannot be passed safely: {}", source);
      return Optional.empty();
    }
    return Optional.of("dicom:get " + option + " " + quoted.get()); // NON-NLS
  }

  /**
   * The path of a {@code file:} URI. {@code localhost} is this machine (RFC 8089); another host is
   * a network share, which only Windows can open by name.
   *
   * @throws IllegalArgumentException if the URI does not name a file this system can open
   */
  private static String fileUriToPath(URI uri, boolean windows) throws URISyntaxException {
    if (uri.isOpaque()) {
      return Path.of(uri.getSchemeSpecificPart()).toString(); // file:C:/dir/a.dcm
    }
    String host = uri.getAuthority();
    if (host == null) {
      return Path.of(uri).toString();
    }
    if ("localhost".equalsIgnoreCase(host)) { // NON-NLS
      return Path.of(new URI("file", null, uri.getPath(), null)).toString(); // NON-NLS
    }
    if (windows) {
      return "\\\\" + host + uri.getPath();
    }
    throw new IllegalArgumentException(
        "'" + host + "' is read as a host name; a local file is file:///path"); // NON-NLS
  }

  public static String removeEnglobingQuotes(String value) {
    return value.replaceAll("(?:^\")|(?:\"$)", "");
  }

  public static String adaptPathToUri(String value) {
    return value.replace("\\", "/").replace(" ", "%20");
  }

  public static List<String> splitSpaceExceptInQuotes(String s) {
    if (s == null) {
      return Collections.emptyList();
    }
    List<String> matchList = new ArrayList<>();
    Pattern patternSpaceExceptQuotes = Pattern.compile("'[^']*'|\"[^\"]*\"|( )");
    Matcher m = patternSpaceExceptQuotes.matcher(s);
    StringBuilder b = new StringBuilder();
    while (m.find()) {
      if (m.group(1) == null) {
        m.appendReplacement(b, m.group(0));
        String arg = b.toString();
        b.setLength(0);
        if (Utils.hasText(arg)) {
          matchList.add(arg.trim());
        }
      }
    }
    b.setLength(0);
    m.appendTail(b);
    String arg = b.toString();
    if (Utils.hasText(arg)) {
      matchList.add(arg.trim());
    }
    return matchList;
  }

  public static void openInDefaultBrowser(URL url) {
    if (url != null) {
      if (SystemInfo.isLinux) {
        openInLinuxBrowser(url);
      } else if (Desktop.isDesktopSupported()) {
        final Desktop desktop = Desktop.getDesktop();
        if (desktop.isSupported(Desktop.Action.BROWSE)) {
          try {
            desktop.browse(url.toURI());
          } catch (IOException | URISyntaxException e) {
            LOGGER.error("Cannot open URL to the desktop browser", e);
          }
        }
      } else {
        LOGGER.warn("Cannot open URL to the system browser");
      }
    }
  }

  private static void openInLinuxBrowser(URL url) {
    try {
      Process process =
          new ProcessBuilder("xdg-open", url.toString()) // NON-NLS
              .redirectOutput(ProcessBuilder.Redirect.DISCARD)
              .redirectError(ProcessBuilder.Redirect.DISCARD)
              .start();
      process.getOutputStream().close();
      if (process.waitFor(5, TimeUnit.SECONDS) && process.exitValue() != 0) {
        LOGGER.error("'xdg-open' failed (exit {}) for {}", process.exitValue(), url); // NON-NLS
      }
    } catch (IOException e) {
      LOGGER.error("Cannot open URL to the system browser", e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  /**
   * A web address of the configuration as the value of an HTML attribute.
   *
   * @return null when it is not an http or https address
   */
  public static String webLinkAttribute(String url) {
    if (url == null) {
      return null;
    }
    String link = url.strip();
    String lower = link.toLowerCase(java.util.Locale.ROOT);
    if (!lower.startsWith("http://") && !lower.startsWith("https://")) { // NON-NLS
      return null;
    }
    return link.replace("&", "&amp;") // NON-NLS
        .replace("<", "&lt;") // NON-NLS
        .replace(">", "&gt;") // NON-NLS
        .replace("\"", "&quot;") // NON-NLS
        .replace("'", "&#39;"); // NON-NLS
  }
}
