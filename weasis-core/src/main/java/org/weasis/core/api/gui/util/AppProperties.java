/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.api.gui.util;

import com.formdev.flatlaf.util.SystemInfo;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.regex.Pattern;
import org.semver4j.Semver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.util.StringUtil;

/** The Class AppProperties provides application-wide configuration and utility methods. */
public final class AppProperties {
  private static final Logger LOGGER = LoggerFactory.getLogger(AppProperties.class);

  private static final String UNKNOWN = "unknown"; // NON-NLS

  public static final String CORE_PLUGIN_ID = "weasis-core"; // NON-NLS

  /**
   * Matches the path separators of every platform and the characters Windows rejects in a file
   * name. Letters of any script are kept, so a user name is not mangled.
   */
  private static final Pattern UNSAFE_PATH_CHARS = Pattern.compile("[\\\\/:*?\"<>|\\p{Cntrl}]");

  /** The version of the application (for display) */
  public static final String WEASIS_VERSION =
      System.getProperty("weasis.version", "0.0.0"); // NON-NLS

  /** The name of the application (for display) */
  public static final String WEASIS_NAME = System.getProperty("weasis.name", "Weasis"); // NON-NLS

  /**
   * The current user of the application (defined either in the launch property "weasis.user" or by
   * the user of the operating system session if the property is null)
   */
  public static final String WEASIS_USER = getUserName();

  /**
   * The name of the configuration profile (defined in config-ext.properties). The value is
   * "default" if null. This property allows to have separated preferences (in a new directory).
   */
  public static final String WEASIS_PROFILE =
      System.getProperty("weasis.profile", "default"); // NON-NLS

  /** The User-Agent header to be used with HttpURLConnection */
  public static final String WEASIS_USER_AGENT = System.getProperty("http.agent"); // NON-NLS

  /** The directory for writing temporary files */
  public static final Path APP_TEMP_DIR = initializeTempDirectory();

  /** The base directory for user data (per-bundle data and downloaded resources). */
  public static final Path WEASIS_PATH = initializeWeasisPath();

  /** The base directory for user configuration (preferences). */
  public static final Path WEASIS_CONFIG_PATH = initWeasisDir("weasis.config.dir"); // NON-NLS

  /** The base directory for state data such as logs. */
  public static final Path WEASIS_LOG_PATH = initWeasisDir("weasis.log.dir"); // NON-NLS

  /** The base directory for the regenerable cache (plugin cache). */
  public static final Path WEASIS_CACHE_PATH = initWeasisDir("weasis.cache.dir"); // NON-NLS

  public static final String CACHE_NAME = "cache";

  /** The cache directory for files */
  public static final Path FILE_CACHE_DIR = buildAccessibleTempDirectory(CACHE_NAME); // NON-NLS

  /** The global glass pane instance */
  public static final GhostGlassPane glassPane = new GhostGlassPane();

  // Private constructor to prevent instantiation
  private AppProperties() {}

  /** Gets the username, applying Windows-specific uppercase transformation if needed. */
  private static String getUserName() {
    String user = System.getProperty("weasis.user", UNKNOWN).trim();
    return SystemInfo.isWindows ? user.toUpperCase() : user;
  }

  private static Path initializeTempDirectory() {
    Path tempDir = getTempDirectoryPath();
    /*
     * Set the username and the id (weasis source instance on web) to avoid mixing files by several users (Linux)
     * or by running multiple instances of Weasis from different sources. Each running instance works in its
     * own locked directory: the startup cleaning only removes the directories of the instances that are gone
     * (crashed), never the files another running instance still has in its model.
     */
    String baseName =
        "weasis-"
            + toSafePathElement(System.getProperty("user.name"), "tmp") // NON-NLS
            + "."
            + toSafePathElement(System.getProperty("weasis.source.id"), UNKNOWN);
    Path appTempDir;
    try {
      Files.createDirectories(tempDir);
      appTempDir = InstanceTempDirectory.create(tempDir, baseName);
    } catch (Exception e) {
      LOGGER.error("Error preparing the temporary directory", e);
      appTempDir = tempDir.resolve(baseName);
    }

    System.setProperty("weasis.tmp.dir", appTempDir.toAbsolutePath().toString());
    return appTempDir;
  }

  /**
   * Reduces a launch property to a single path element: such a value can be supplied by a {@code
   * weasis://} link and the resulting directory is deleted recursively at startup.
   */
  private static String toSafePathElement(String value, String defaultValue) {
    if (!StringUtil.hasText(value)) {
      return defaultValue;
    }
    return UNSAFE_PATH_CHARS.matcher(value.strip()).replaceAll("_");
  }

  private static Path getTempDirectoryPath() {
    return resolveTempDirectory(
        System.getProperty("java.io.tmpdir"), System.getProperty("user.home", "")); // NON-NLS
  }

  /**
   * Returns the directory holding the temporary files: the system one, absolute and without
   * redundant segments, or the user home when the system one is not usable.
   *
   * <p>A temporary folder declared as {@code app/../../profile/tmp} keeps its {@code ..} segments
   * in every cached file path, which then reaches the path limit of the native libraries on Windows
   * sooner than its real length would.
   */
  static Path resolveTempDirectory(String tempDir, String userHome) {
    if (tempDir == null || tempDir.length() <= 1) {
      return Paths.get(userHome);
    }
    return Paths.get(tempDir).toAbsolutePath().normalize();
  }

  private static Path initializeWeasisPath() {
    String weasisPath =
        System.getProperty(
            "weasis.path", System.getProperty("user.home") + File.separator + ".weasis"); // NON-NLS
    return Paths.get(weasisPath);
  }

  /** Reads a per-OS base directory property, falling back to the data directory if unset. */
  private static Path initWeasisDir(String key) {
    String value = System.getProperty(key);
    return StringUtil.hasText(value) ? Paths.get(value) : WEASIS_PATH;
  }

  /**
   * Builds a directory path within the application's temporary directory, creating it if it does
   * not exist. If no subfolder names are provided, returns the main temporary directory.
   *
   * @param subFolderNames the names of subfolders to create within the temporary directory
   * @return the path to the created or existing directory
   */
  public static Path buildAccessibleTempDirectory(String... subFolderNames) {
    if (subFolderNames == null || subFolderNames.length == 0) {
      return APP_TEMP_DIR;
    }

    Path result = APP_TEMP_DIR;
    for (String folder : subFolderNames) {
      result = result.resolve(folder);
    }
    try {
      Files.createDirectories(result);
      return result;
    } catch (Exception e) {
      LOGGER.error("Cannot build directory: {}", result, e);
      return APP_TEMP_DIR;
    }
  }

  /**
   * Creates a temporary file in a specific subdirectory of the application's temporary directory.
   *
   * @param subDirectory the subdirectory name
   * @param prefix the prefix string to be used in generating the file's name
   * @param suffix the suffix string to be used in generating the file's name
   * @return the created temporary file path
   * @throws IOException if the file cannot be created
   */
  public static Path createTempFile(String subDirectory, String prefix, String suffix)
      throws IOException {
    Path tempDir = buildAccessibleTempDirectory(subDirectory);
    return Files.createTempFile(tempDir, prefix, suffix);
  }

  /**
   * Parses a version string leniently: a leading 'v', a missing patch number and trailing build
   * information are all accepted. Returns {@link Semver#ZERO} when nothing can be parsed.
   */
  public static Semver getVersion(String version) {
    Semver semver = StringUtil.hasText(version) ? Semver.coerce(version) : null;
    return semver == null ? Semver.ZERO : semver;
  }
}
