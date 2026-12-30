/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.pref;

import static java.util.stream.Collectors.*;

import com.formdev.flatlaf.json.Json;
import com.formdev.flatlaf.json.ParseException;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.command.CommandOrigin;
import org.weasis.launcher.BootstrapContract;
import org.weasis.launcher.FileUtil;
import org.weasis.launcher.Prerelease;
import org.weasis.launcher.Utils;
import org.weasis.launcher.VersionFacts;
import org.weasis.launcher.WeasisLauncher.Type;
import org.weasis.launcher.integrity.Integrity;
import org.weasis.plugin.WeasisPluginManager;

public class ConfigData {
  private static final org.slf4j.Logger LOGGER = LoggerFactory.getLogger(ConfigData.class);

  /** Name of the configuration directory. */
  public static final String CONFIG_DIRECTORY = "conf"; // NON-NLS

  public static final String APP_PROPERTY_FILE = "weasis.properties";
  public static final String P_WEASIS_VERSION = "weasis.version";
  public static final String P_WEASIS_PROFILE = "weasis.profile";
  public static final String P_WEASIS_NAME = "weasis.name";
  public static final String P_PLUGIN_DIR_PROP = "weasis.plugin.cache.dir";
  public static final String P_WEASIS_PATH = "weasis.path";
  public static final String P_WEASIS_CONFIG_DIR = "weasis.config.dir";
  public static final String P_WEASIS_DATA_DIR = "weasis.data.dir";
  public static final String P_WEASIS_CACHE_DIR = "weasis.cache.dir";
  public static final String P_WEASIS_LOG_DIR = "weasis.log.dir";
  public static final String P_WEASIS_PORTABLE_DIR = "weasis.portable.dir";
  public static final String P_WEASIS_RES_DATE = "weasis.resources.date";
  public static final String P_WEASIS_CODEBASE_LOCAL = "weasis.codebase.local";
  public static final String P_WEASIS_SOURCE_ID = "weasis.source.id";
  public static final String P_WEASIS_CODEBASE_URL = "weasis.codebase.url";
  public static final String P_WEASIS_CONFIG_HASH = "weasis.config.hash";
  public static final String P_WEASIS_PREFS_URL = "weasis.pref.url";
  public static final String P_WEASIS_CONFIG_URL = "weasis.config.url";
  public static final String P_WEASIS_USER = "weasis.user";
  public static final String P_WEASIS_SHOW_DISCLAIMER = "weasis.show.disclaimer";
  public static final String P_WEASIS_ACCEPT_DISCLAIMER = "weasis.accept.disclaimer";
  public static final String P_WEASIS_SHOW_RELEASE = "weasis.show.release";
  public static final String P_WEASIS_VERSION_RELEASE = "weasis.version.release";
  public static final String P_WEASIS_I18N = "weasis.i18n";
  public static final String P_OS_NAME = "os.name";
  public static final String P_WEASIS_LOOK = "weasis.theme";
  public static final String P_WEASIS_CLEAN_CACHE = "weasis.clean.cache";
  public static final String P_HTTP_AUTHORIZATION = "http.authorization";
  public static final String P_NATIVE_LIB_SPEC = "native.library.spec";
  public static final String P_WEASIS_MIN_NATIVE_VERSION = "weasis.min.native.version";

  /**
   * Set by a package server that has no package this installation can run: the reason, in place of
   * a codebase. The launcher then runs the installed package.
   */
  public static final String P_WEASIS_PACKAGE_REFUSED = "weasis.package.refused";

  public static final String P_WEASIS_RESOURCES_URL = "weasis.resources.url";
  public static final String F_RESOURCES = "resources"; // NON-NLS

  /** The Maven repository of a development build, named by its configuration. */
  static final String P_MAVEN_LOCAL_REPO = "maven.local.repo"; // NON-NLS

  /** The Maven repository of a development build, as a Java option. */
  static final String P_MAVEN_REPOSITORY = "maven.localRepository"; // NON-NLS

  public static final String F_ROOT_PLUGIN_FOLDER = "cache-plugins";
  public static final String F_PLUGIN_FOLDER = "plugins";
  public static final String F_LIB_FOLDER = "common-lib";
  public static final String F_TRANSLATION_FOLDER = "i18n";

  /**
   * Properties computed by the launcher. They resolve to filesystem locations, so a launch argument
   * (see {@link #PARAM_PROPERTY}) must never override them.
   */
  private static final Set<String> PROTECTED_PROPERTIES =
      Set.of(
          P_WEASIS_SOURCE_ID,
          P_WEASIS_PATH,
          P_WEASIS_CODEBASE_LOCAL,
          P_WEASIS_CONFIG_HASH,
          // The folders of the application, computed from the platform
          P_WEASIS_CONFIG_DIR,
          P_WEASIS_DATA_DIR,
          P_WEASIS_CACHE_DIR,
          P_WEASIS_LOG_DIR,
          LinkCommands.P_SCOPES,
          ConfigData.P_LINK_PROPERTIES,
          OriginPolicy.P_TRUSTED_ORIGINS,
          FileServerPolicy.P_TRUSTED_SERVERS,
          // The log file and its line pattern: they would let a launch write any file
          "org.apache.sling.commons.log.file", // NON-NLS
          "org.apache.sling.commons.log.file.pattern", // NON-NLS
          "org.apache.sling.commons.log.pattern"); // NON-NLS

  /**
   * Properties a {@code weasis://} link cannot set: a proxy could replace the plugins downloaded
   * from a trusted plain-http server, and the folders are where preferences and secrets are read
   * and written. A configuration service or the user preferences can still set them.
   */
  private static final Set<String> LINK_PROTECTED_PROPERTIES =
      Set.of(
          // Only a configuration service refuses a package
          P_WEASIS_PACKAGE_REFUSED,
          "http.proxyHost", // NON-NLS
          "http.proxyPort", // NON-NLS
          "https.proxyHost", // NON-NLS
          "https.proxyPort", // NON-NLS
          "socksProxyHost", // NON-NLS
          "socksProxyPort", // NON-NLS
          "http.nonProxyHosts", // NON-NLS
          "http.proxyAuth", // NON-NLS
          // Folders and resources read or written by the application
          "weasis.pref.dir", // NON-NLS
          "weasis.resources.path", // NON-NLS
          "weasis.tmp.dir", // NON-NLS
          ConfigData.P_WEASIS_PORTABLE_DIR,
          ConfigData.P_WEASIS_RESOURCES_URL,
          // Part of the plugin locations: a space in it would add a location to the list
          P_NATIVE_LIB_SPEC,
          // The plugins of a development build are loaded from this trusted folder
          P_MAVEN_LOCAL_REPO,
          P_MAVEN_REPOSITORY,
          // The statistics of the loaded series go to this URL
          "weasis.stat.url", // NON-NLS
          // The settings the administrator locks
          "weasis.settings.locked"); // NON-NLS

  /**
   * Namespaces a link cannot set: the plugin manager (policy, lock, publishers, drop-in folder),
   * the command policy of the remote callers, the integrity level and its keys, the configuration
   * the bootstrap fetched; FlatLaf and JOGL load native libraries from a folder property ({@code
   * jogamp.primary.library.path} is searched first for the OpenGL library).
   */
  private static final List<String> LINK_PROTECTED_PREFIXES =
      List.of(
          "weasis.plugins.", // NON-NLS
          "weasis.plugin.", // NON-NLS
          "weasis.commands.", // NON-NLS
          "weasis.integrity", // NON-NLS
          "weasis.config.cache", // NON-NLS
          // The program that opens a video outside the application
          "weasis.video.external.", // NON-NLS
          "flatlaf.", // NON-NLS
          "jogamp.", // NON-NLS
          "jnlp.", // NON-NLS
          "jogl.", // NON-NLS
          "nativewindow.", // NON-NLS
          "newt."); // NON-NLS

  /**
   * Properties a site lets its links set, besides the known ones: keys separated by commas, where
   * {@code my.plugin.*} is a namespace. Only the installation and the site settings give it, and it
   * never opens a protected key.
   */
  static final String P_LINK_PROPERTIES = "weasis.link.properties"; // NON-NLS

  /**
   * The properties a link can set: who the user is and how the application looks. The addresses
   * (configuration, preferences, translations) go through the {@link OriginPolicy} like the plugins
   * (a file of the installed package, such as {@code file:conf/dicomizer.json}, or a trusted
   * server). Any other key is refused, so that a new property is closed to the links until it is
   * added here.
   */
  private static final Set<String> LINK_ALLOWED_PROPERTIES =
      Set.of(
          ConfigData.CONFIG_PROPERTIES_PROP,
          ConfigData.EXTENDED_PROPERTIES_PROP,
          // The same as the parameters cdb, wcfg and auth
          P_WEASIS_CODEBASE_URL,
          P_WEASIS_CONFIG_URL,
          P_HTTP_AUTHORIZATION,
          P_WEASIS_PREFS_URL,
          P_WEASIS_I18N,
          P_WEASIS_PROFILE,
          P_WEASIS_USER,
          "weasis.pref.store.local.session", // NON-NLS
          "weasis.aet", // NON-NLS
          "weasis.theme", // NON-NLS
          "weasis.ui.orientation", // NON-NLS
          "weasis.confirm.closing", // NON-NLS
          "weasis.measure.profile.default", // NON-NLS
          "weasis.download.immediately", // NON-NLS
          "weasis.color.wl.apply", // NON-NLS
          "weasis.level.inverse", // NON-NLS
          "weasis.apply.latest.pr", // NON-NLS
          "weasis.force.3d", // NON-NLS
          "weasis.rt.dvh.recalculate.enable"); // NON-NLS

  /** Namespaces a link can set: display, exchange and Dicomizer options. */
  private static final List<String> LINK_ALLOWED_PREFIXES =
      List.of(
          "locale.", // NON-NLS
          "dicom.qido.", // NON-NLS
          "download.concurrent.", // NON-NLS
          "weasis.acquire.", // NON-NLS
          "weasis.contextmenu.", // NON-NLS
          "weasis.dicom.explorer.", // NON-NLS
          "weasis.dicom.seg.", // NON-NLS
          "weasis.export.", // NON-NLS
          "weasis.import.", // NON-NLS
          "weasis.toolbar."); // NON-NLS

  /** Shows or hides a component of the interface, or a packaged one by the name of its factory. */
  private static final Pattern LINK_COMPONENT =
      Pattern.compile(
          "(weasis-[a-z0-9-]+|weasis)\\.all\\.[a-z0-9]+\\.(visible|enable)" // NON-NLS
              + "|org\\.weasis\\.[A-Za-z0-9.]+Factory"); // NON-NLS

  /**
   * Namespaces owned by the JVM. Weasis derives paths from them (user.home, java.io.tmpdir) or
   * selects native code with them (os.name, java.library.path). Swing reads its own switches from
   * {@code swing.*}: {@code swing.html.object} lets the HTML text of a label create Java objects.
   */
  private static final List<String> PROTECTED_PREFIXES =
      List.of(
          "java.", // NON-NLS
          "javax.", // NON-NLS
          "jdk.", // NON-NLS
          "sun.", // NON-NLS
          "os.", // NON-NLS
          "user.", // NON-NLS
          "swing.", // NON-NLS
          "awt.", // NON-NLS
          // Set by the bootstrap for this launch, including the origins it allowed
          "weasis.bootstrap."); // NON-NLS

  /**
   * Properties that name a folder. They are concatenated into the preferences location, so a launch
   * argument must not turn them into a path.
   */
  private static final Set<String> FOLDER_NAME_PROPERTIES = Set.of(P_WEASIS_PROFILE, P_WEASIS_USER);

  /** Path separators and the characters Windows rejects in a file name. */
  private static final Pattern PATH_CHARS = Pattern.compile("[\\\\/:*?\"<>|\\p{Cntrl}]");

  /** The property name used to specify a URL to the application configuration file. */
  public static final String CONFIG_PROPERTIES_PROP = "weasis.config.properties";

  /** The default name used for the configuration file. */
  public static final String CONFIG_PROPERTIES_FILE_VALUE = "base.json";

  /** The property name used to specify a URL to the extended configuration file. */
  public static final String EXTENDED_PROPERTIES_PROP = "weasis.extended.config.properties";

  // Params, see
  // https://nroduit.github.io/en/getting-started/weasis-protocol/#modify-the-launch-parameters
  public static final String PARAM_CONFIG_URL = "wcfg"; // NON-NLS
  public static final String PARAM_ARGUMENT = "arg"; // NON-NLS
  public static final String PARAM_PROPERTY = "pro"; // NON-NLS
  public static final String PARAM_CODEBASE = "cdb"; // NON-NLS
  public static final String PARAM_AUTHORIZATION = "auth"; // NON-NLS

  private final List<String> arguments = new ArrayList<>();
  private boolean linkLaunch;

  /** The Maven repository given as a Java option, read before the arguments of the launch. */
  private String javaOptionMavenRepo;

  private boolean serviceCommands;
  private final Properties properties = new Properties();

  private final StringBuilder configOutput = new StringBuilder();
  private final Map<String, String> systemProps = new HashMap<>();
  private final AppPreferences preferences = new AppPreferences();
  private final WeasisPluginManager pluginManager = new WeasisPluginManager();

  /** The bootstrap forced the installed package: remote configuration files are not applied. */
  private boolean localOnly;

  /** The configuration files this instance read, hashed into {@link #P_WEASIS_CONFIG_HASH}. */
  private final List<URI> loadedConfigFiles = new ArrayList<>();

  public ConfigData(String[] args) {
    init(args);
  }

  public void init(String[] args) {
    this.clear();
    LOGGER.info("Starting Weasis...");
    LOGGER.info("Initialization of the launch configuration...");
    // The settings of the administrator, before the arguments: a link never overrides them
    SiteSettings.applyDefault();
    javaOptionMavenRepo = System.getProperty(P_MAVEN_REPOSITORY);

    if (args != null) {
      for (int i = 0; i < args.length; i++) {
        LOGGER.info("Main arg {} = {}", i, args[i]);
      }

      linkLaunch = Utils.getWeasisProtocolIndex(args) >= 0;
      if (linkLaunch) {
        OriginPolicy.enableForLink();
      } else {
        OriginPolicy.set(null);
      }
      addCommands(arguments, args);
    }

    // Define the HttpUrlConnection userAgent (without Weasis Version) for the writeRequests() call
    // that gets remote configuration files
    System.setProperty("http.agent", getHttpAgent("", ""));

    // Add config and weasis properties from previously set Java System Properties
    // It avoids any given launch arguments from overloading them.
    applyJavaProperties();

    // Extract config and weasis properties from arguments, but has no effect on those already set
    applyConfigFromArguments();

    // Load the application configuration (base.json + profile)
    loadConfigProperties();

    // Set "application config" properties, but has no effect on those already set
    initWeasisProperties(preferences);
  }

  private String getHttpAgent(String revision, String profile) {
    return "Weasis/" // NON-NLS
        + System.getProperty("jpackage.app-version", "") // NON-NLS
        + " ("
        + System.getProperty(P_OS_NAME)
        + "; "
        + System.getProperty("os.version")
        + "; "
        + System.getProperty("os.arch")
        + "; pf:" // NON-NLS
        + profile
        + "; rv:" // NON-NLS
        + revision
        + "; jv:" // NON-NLS
        + Runtime.version().feature()
        + "; bp:" // NON-NLS
        + BootstrapContract.bootstrapProtocol().orElse(BootstrapContract.PROTOCOL_MAX)
        + ")"
        + " Java/" // NON-NLS
        + System.getProperty("java.version");
  }

  private void applyJavaProperties() {
    applyJavaProperty(CONFIG_PROPERTIES_PROP);
    applyJavaProperty(EXTENDED_PROPERTIES_PROP);
    for (String propertyName : System.getProperties().stringPropertyNames()) {
      if (propertyName.startsWith("weasis.")) { // NON-NLS
        applyJavaProperty(propertyName);
      }
    }
  }

  private void applyJavaProperty(String key) {
    addProperty(key, System.getProperty(key));
  }

  /**
   * Adds the saved preferences to the values given to the application. The value of the launch
   * configuration a preference replaces is kept under {@code def.<key>}: a reset and a setting
   * locked by the site go back to it.
   */
  public static void transmitPreferences(Properties preferences, Map<String, String> values) {
    Set<String> keys = preferences.stringPropertyNames();
    Map<String, String> siteValues = new HashMap<>();
    for (String key : keys) {
      String value = values.get(key);
      if (value != null) {
        siteValues.put("def." + key, value); // NON-NLS
      }
    }
    keys.forEach(key -> values.put(key, preferences.getProperty(key)));
    // A logging preference has its own already, taken before its value was set
    siteValues.forEach(values::putIfAbsent);
    values.put("wp.list", String.join(",", keys)); // NON-NLS
  }

  public Map<String, String> getSystemProps() {
    return systemProps;
  }

  private void initWeasisProperties(AppPreferences preferences) {
    // Set system property for dynamically loading only native libraries corresponding of the
    // current platform
    setNativeLibSpecification();

    String profile = preferences.getValue(P_WEASIS_PROFILE, "default");
    addProperty(P_WEASIS_PROFILE, profile);

    String name = preferences.getValue(P_WEASIS_NAME, "Weasis"); // NON-NLS
    addProperty(P_WEASIS_NAME, name);

    String version = preferences.getValue(P_WEASIS_VERSION, "0.0.0");
    addProperty(P_WEASIS_VERSION, version);

    String codebase = properties.getProperty(P_WEASIS_CODEBASE_URL);
    addProperty(
        P_WEASIS_SOURCE_ID,
        HexFormat.of().withUpperCase().toHexDigits((codebase + profile).hashCode()));

    String user = properties.getProperty(P_WEASIS_USER);
    if (!Utils.hasText(user)) {
      user = System.getProperty("user.name", "unknown"); // NON-NLS
      addProperty(P_WEASIS_USER, user);
      addProperty("weasis.pref.local.session", Boolean.TRUE.toString());
    }

    // Define the http user agent
    addProperty("http.agent", getHttpAgent(version, profile));

    String portable = properties.getProperty(P_WEASIS_PORTABLE_DIR);
    if (portable != null) {
      LOGGER.info("Set default relative folders");
      String pkey = "weasis.portable.dicom.directory";
      addProperty(pkey, preferences.getValue(pkey, "dicom,DICOM,IMAGES,images")); // NON-NLS
    }

    // Resolve the per-OS base directories (XDG on Linux, ~/Library on macOS, %APPDATA% on
    // Windows). Done before variable substitution so base.json can reference ${weasis.cache.dir}.
    WeasisDirectories dirs = resolveBaseDirectories(portable);

    // Set weasis properties to Java System Properties before variables substitution.
    applyConfigToSystemProperties();

    filterConfigProperties(preferences);
    if (LOGGER.isTraceEnabled()) {
      systemProps.forEach((k, v) -> LOGGER.trace("Config: {} = {}", k, v));
    }

    // weasis.path is kept as a backward-compatible alias of the data directory.
    addProperty(P_WEASIS_PATH, dirs.data().toString(), true);
    System.setProperty(P_WEASIS_PATH, dirs.data().toString());
    dirs.createDirectories();
    Prerelease build = Prerelease.of(getProperty(P_WEASIS_VERSION, null));
    if (portable != null) {
      // a portable installation keeps everything in its own folder
    } else if (build.isPreview()) {
      // a preview never moves the settings of the 4.x release the user still runs; the import
      // of a 4.x installation is an explicit action of the preferences
      LOGGER.info(
          "Preview build {}: the one-time migration of ~/.weasis stays off", build.version());
    } else {
      PlatformDirectories.migrateLegacyLayout(dirs.config(), dirs.data(), dirs.state());
    }
    LOGGER.info("Properties: {}", properties);
  }

  /**
   * Resolves the config/data/cache/state directories and exposes them as system properties. Uses a
   * single historical {@code ~/.weasis} root in portable mode or when {@code weasis.path} is set
   * explicitly; otherwise the per-OS {@link PlatformDirectories} locations.
   */
  private WeasisDirectories resolveBaseDirectories(String portable) {
    String explicitPath = properties.getProperty(P_WEASIS_PATH);
    WeasisDirectories dirs;
    if (portable != null || Utils.hasText(explicitPath)) {
      Path root =
          Utils.hasText(explicitPath) ? Paths.get(explicitPath) : PlatformDirectories.legacyDir();
      dirs = new WeasisDirectories(root, root, root, root);
    } else {
      dirs =
          new WeasisDirectories(
              PlatformDirectories.get(PlatformDirectories.BaseDir.CONFIG),
              PlatformDirectories.get(PlatformDirectories.BaseDir.DATA),
              PlatformDirectories.get(PlatformDirectories.BaseDir.CACHE),
              PlatformDirectories.get(PlatformDirectories.BaseDir.STATE));
    }
    addProperty(P_WEASIS_CONFIG_DIR, dirs.config().toString());
    addProperty(P_WEASIS_DATA_DIR, dirs.data().toString());
    addProperty(P_WEASIS_CACHE_DIR, dirs.cache().toString());
    addProperty(P_WEASIS_LOG_DIR, dirs.state().toString());
    return dirs;
  }

  private record WeasisDirectories(Path config, Path data, Path cache, Path state) {
    void createDirectories() {
      for (Path p : List.of(config, data, state)) {
        try {
          Files.createDirectories(p);
        } catch (IOException e) {
          LOGGER.error("Cannot create directory {}", p, e);
        }
      }
    }
  }

  private void filterConfigProperties(AppPreferences preferences) {
    // Only required for dev purposes (running the app in IDE)
    String mvnRepo =
        System.getProperty(P_MAVEN_REPOSITORY, preferences.getValue(P_MAVEN_LOCAL_REPO));
    if (mvnRepo != null) {
      System.setProperty(P_MAVEN_REPOSITORY, Utils.adaptPathToUri(mvnRepo));
      trustMavenRepository();
    }

    // Perform variable substitution for system properties and convert to dictionary.
    for (Preference p : preferences.values()) {
      String name = p.getCode();
      systemProps.put(name, preferences.substVars(p.getValue(), name, null));
    }
  }

  public void extractArgFromUri(String uri) {
    commandsOfUri(arguments, uri);
  }

  /**
   * The commands of a launch command line, appended to {@code out}: those of a {@code weasis://}
   * URI and the other arguments, the {@code $}-prefixed commands with their parameters, or else the
   * files and URIs to load.
   */
  static void addCommands(List<String> out, String... args) {
    if (args == null) {
      return;
    }
    int index = Utils.getWeasisProtocolIndex(args);
    if (index < 0) {
      splitArgToCmd(out, args);
      return;
    }
    commandsOfUri(out, args[index]);
    if (args.length > 1) {
      List<String> otherArgs = new ArrayList<>(args.length - 1);
      for (int i = 0; i < args.length; i++) {
        if (i != index) {
          otherArgs.add(args[i]);
        }
      }
      splitArgToCmd(out, otherArgs.toArray(new String[0]));
    }
  }

  /**
   * The commands a running instance runs for the command line of another launch handed over to it
   * (the bootstrap offers the raw command line), without the launch configuration ({@code
   * weasis:config}), which only a new instance applies.
   */
  public static List<String> commandsOf(List<String> args) {
    List<String> out = new ArrayList<>();
    if (args != null && !args.isEmpty()) {
      addCommands(out, args.toArray(new String[0]));
    }
    out.removeIf(c -> c.startsWith("weasis:config")); // NON-NLS
    return out;
  }

  private static void commandsOfUri(List<String> arguments, String uri) {
    String url = URLDecoder.decode(uri, StandardCharsets.UTF_8);
    String[] cmds = url.split("\\$");
    boolean windows = System.getProperty(P_OS_NAME, "").toLowerCase().startsWith("win"); // NON-NLS
    if (cmds.length > 0) {
      for (int i = 1; i < cmds.length; i++) {
        // Fix Windows issue (add a trailing slash)
        if (windows && i == cmds.length - 1 && cmds[i].endsWith("/")) {
          cmds[i] = cmds[i].substring(0, cmds[i].length() - 1);
        }
        arguments.add(cmds[i]);
      }
    }
  }

  /**
   * First extract $weasis:config arguments from command launch. If serviceConfigUrl is given then
   * config parameters will be read from this URl. <br>
   * If none codebase/or weasis properties URLs are given from arguments, then default values will
   * be set.<br>
   * Local path is considered when codebaseUrl is not defined.
   *
   * <p>Any command launch argument takes priority over serviceConfig parameters. <br>
   */
  private void applyConfigFromArguments() {
    List<String> configArgs = extractWeasisConfigArguments();
    applyConfigParams(getConfigParamsFromArgs(configArgs), linkLaunch, false);
    // The commands of a configuration service come from a remote server
    applyConfigParams(getConfigParamsFromServicePath(), false, true);

    String codeBaseUrl = properties.getProperty(P_WEASIS_CODEBASE_URL, "");
    String refused = properties.getProperty(P_WEASIS_PACKAGE_REFUSED);
    if (Utils.hasText(refused)) {
      // A refusal is a normal answer: the installed package runs, whatever codebase came with it
      LOGGER.warn("The package server has no package for this installation: {}", refused);
      properties.remove(CONFIG_PROPERTIES_PROP);
      String extended = properties.getProperty(EXTENDED_PROPERTIES_PROP, "");
      if (!extended.startsWith("file:")) { // NON-NLS
        properties.remove(EXTENDED_PROPERTIES_PROP);
      }
      applyLocalCodebase(true);
      codeBaseUrl = properties.getProperty(P_WEASIS_CODEBASE_URL, "");
    } else if (!Utils.hasText(codeBaseUrl)) {
      applyLocalCodebase();
    }

    if (!properties.containsKey(CONFIG_PROPERTIES_PROP) && Utils.hasText(codeBaseUrl)) {
      String configProp =
          String.format(
              "%s/%s/%s", codeBaseUrl, CONFIG_DIRECTORY, CONFIG_PROPERTIES_FILE_VALUE); // NON-NLS
      addProperty(CONFIG_PROPERTIES_PROP, configProp);
    }

    configOutput.append("\n  Application local codebase = "); // NON-NLS
    configOutput.append(properties.getProperty(P_WEASIS_CODEBASE_LOCAL));
    configOutput.append("\n  Application codebase URL = "); // NON-NLS
    configOutput.append(properties.getProperty(P_WEASIS_CODEBASE_URL));
  }

  private void applyLocalCodebase() {
    applyLocalCodebase(false);
  }

  private void applyLocalCodebase(boolean force) {
    File localCodebase = findLocalCodebase();
    String baseURI = localCodebase.toURI().toString();
    if (baseURI.endsWith("/")) {
      baseURI = baseURI.substring(0, baseURI.length() - 1);
    }
    try {
      addProperty(P_WEASIS_CODEBASE_LOCAL, localCodebase.getAbsolutePath(), force);
      addProperty(P_WEASIS_CODEBASE_URL, baseURI, force);
      baseURI += "/" + CONFIG_DIRECTORY + "/";
      addProperty(CONFIG_PROPERTIES_PROP, baseURI + CONFIG_PROPERTIES_FILE_VALUE, force);
    } catch (Exception e) {
      LOGGER.error("Apply Codebase", e);
    }
  }

  /**
   * @param fromLink the parameters come from a {@code weasis://} link
   * @param fromService the parameters come from a configuration service
   */
  private void applyConfigParams(
      Map<String, List<String>> configParams, boolean fromLink, boolean fromService) {
    if (configParams == null) {
      return;
    }

    configParams.forEach(
        (k, v) -> {
          switch (k) {
            case PARAM_CONFIG_URL -> addAndReplaceProperty(P_WEASIS_CONFIG_URL, v.getFirst());
            case PARAM_CODEBASE -> addProperty(P_WEASIS_CODEBASE_URL, v.getFirst());
            case PARAM_AUTHORIZATION -> addProperty(P_HTTP_AUTHORIZATION, v.getFirst());
            case PARAM_PROPERTY -> addProperties(v, fromLink);
            case PARAM_ARGUMENT -> {
              addArguments(v);
              serviceCommands |= fromService && !v.isEmpty();
            }
            default -> throw new IllegalStateException("Unexpected value: " + k);
          }
        });
  }

  public WeasisPluginManager getPluginManager() {
    return pluginManager;
  }

  public AppPreferences getPreferences() {
    return preferences;
  }

  public List<String> getArguments() {
    return arguments;
  }

  private void addArguments(Collection<String> args) {
    if (args != null) {
      arguments.addAll(args);
    }
  }

  /**
   * The origin of the commands of this launch: {@link CommandOrigin#URI} when a {@code weasis://}
   * link or a configuration service gives them, so that the command manager applies the rules of a
   * link ({@link LinkCommands}); the command line of the workstation otherwise.
   */
  public CommandOrigin commandOrigin() {
    return linkLaunch || serviceCommands ? CommandOrigin.URI : CommandOrigin.LAUNCH_ARGS;
  }

  public boolean isLinkLaunch() {
    return linkLaunch;
  }

  public Properties getProperties() {
    return properties;
  }

  private void addProperty(String key, String val) {
    addProperty(key, val, false);
  }

  private void addAndReplaceProperty(String key, String val) {
    addProperty(key, val, true);
  }

  private void addProperty(String key, String val, boolean forceIfPresent) {
    if (Utils.hasText(key) && Utils.hasText(val)) {
      if (forceIfPresent) properties.put(key, val);
      else properties.putIfAbsent(key, val);
    }
  }

  private void addProperties(Collection<String> properties, boolean fromLink) {
    Pattern pattern = Pattern.compile("\\s+");

    properties.forEach(
        value -> {
          String[] result = pattern.split(value, 2);
          if (result.length != 2) {
            LOGGER.warn("Cannot parse property: {}", value);
          } else if (isProtected(result[0]) || (fromLink && isLinkProtected(result[0]))) {
            LOGGER.warn("Reject the launch property {}: it cannot be set externally", result[0]);
          } else if (isInvalidFolderName(result[0], result[1])) {
            LOGGER.warn(
                "Reject the launch property {}: '{}' is not a folder name", result[0], result[1]);
          } else {
            addProperty(result[0], result[1]);
          }
        });
  }

  private static boolean isLinkProtected(String key) {
    if (LINK_ALLOWED_PROPERTIES.contains(key)) {
      return false;
    }
    return LINK_PROTECTED_PROPERTIES.contains(key)
        || LINK_PROTECTED_PREFIXES.stream().anyMatch(key::startsWith)
        || !(LINK_ALLOWED_PREFIXES.stream().anyMatch(key::startsWith)
            || LINK_COMPONENT.matcher(key).matches()
            || isAllowedBySite(key));
  }

  private static boolean isAllowedBySite(String key) {
    for (String entry : System.getProperty(P_LINK_PROPERTIES, "").split(",")) {
      String allowed = entry.strip();
      if (allowed.endsWith(".*") // NON-NLS
          ? allowed.length() > 2 && key.startsWith(allowed.substring(0, allowed.length() - 1))
          : key.equals(allowed)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Whether a user preference ({@code weasis.properties}) must be ignored: what decides which
   * plugins and native libraries load belongs to the installation and the administrator. The rules
   * of the remote callers ({@code weasis.commands.policy.*}) are a preference of the user.
   */
  public static boolean isFrameworkKey(String key) {
    return key.startsWith("weasis.plugins.") // NON-NLS
        || key.startsWith("weasis.plugin.") // NON-NLS
        || key.startsWith("weasis.integrity") // NON-NLS
        || key.startsWith("weasis.config.cache") // NON-NLS
        || key.startsWith("weasis.bootstrap.") // NON-NLS
        || key.startsWith("jogamp.") // NON-NLS
        || key.startsWith("jnlp.") // NON-NLS
        || key.equals("flatlaf.nativeLibraryPath"); // NON-NLS
  }

  /**
   * Whether a preference of a remote preferences service must be ignored: the framework keys, and
   * the files, folders, URLs and credentials the launcher and the application use.
   */
  public static boolean isLauncherOwned(String key) {
    return isFrameworkKey(key)
        || isProtected(key)
        || key.startsWith("weasis.commands.") // NON-NLS
        || key.equals(P_WEASIS_PREFS_URL)
        || key.equals("weasis.pref.dir") // NON-NLS
        || key.equals("weasis.resources.path") // NON-NLS
        || key.equals(P_WEASIS_RESOURCES_URL)
        || key.equals(P_WEASIS_CODEBASE_URL)
        || key.equals(P_WEASIS_I18N)
        || key.equals(P_HTTP_AUTHORIZATION)
        || key.equals(P_WEASIS_PORTABLE_DIR)
        || key.equals("weasis.tmp.dir") // NON-NLS
        || key.equals("weasis.stat.url") // NON-NLS
        || key.equals("weasis.settings.locked") // NON-NLS
        || key.equals(P_WEASIS_PACKAGE_REFUSED)
        || key.equals("http.proxyAuth"); // NON-NLS
  }

  private static boolean isProtected(String key) {
    return PROTECTED_PROPERTIES.contains(key)
        || PROTECTED_PREFIXES.stream().anyMatch(key::startsWith);
  }

  /** A property naming a folder must stay a single path element. */
  private static boolean isInvalidFolderName(String key, String value) {
    if (!FOLDER_NAME_PROPERTIES.contains(key)) {
      return false;
    }
    String name = value.strip();
    return PATH_CHARS.matcher(name).find() || name.chars().allMatch(c -> c == '.');
  }

  /** The configuration files read at start, in the order they were read. */
  public List<URI> getLoadedConfigFiles() {
    return List.copyOf(loadedConfigFiles);
  }

  public StringBuilder getConfigOutput() {
    return configOutput;
  }

  public boolean isPropertyValueSimilar(String prop, String value) {
    String p = properties.getProperty(Objects.requireNonNull(prop));
    return Objects.equals(p, value);
  }

  public String getSourceID() {
    return properties.getProperty(P_WEASIS_SOURCE_ID);
  }

  private void clear() {
    arguments.clear();
    properties.clear();
  }

  private void applyConfigToSystemProperties() {
    for (String key : properties.stringPropertyNames()) {
      System.setProperty(key, properties.getProperty(key));
    }
  }

  /**
   * Applies the manual proxy of this workstation before anything is downloaded. The values are
   * those of {@code weasis-core} in the machine settings store, or of the earlier {@code
   * persistence.properties} until the store has been written once.
   *
   * @param machineFile {@code <config>/machine/settings/weasis-core.json}
   * @param legacyDir the core data folder holding {@code persistence.properties}
   */
  public void applyProxy(Path machineFile, String legacyDir) {
    Properties p = new Properties();
    if (Files.isRegularFile(machineFile)) {
      readMachineValues(machineFile, p);
    } else {
      File file = new File(legacyDir, "persistence.properties");
      if (!file.canRead()) {
        // Fix old name
        File oldFile = new File(legacyDir, "persitence.properties");
        if (!oldFile.canRead() || !oldFile.renameTo(file)) {
          return;
        }
      }
      FileUtil.loadProperties(file.toPath(), p);
    }

    boolean mproxy = Utils.emptyToFalse(p.getProperty("proxy.manual"));

    if (mproxy) {
      String exceptions = p.getProperty("proxy.exceptions");
      String val = p.getProperty("proxy.http.host");
      applyProxyProperty("http.proxyHost", val, mproxy);
      if (Utils.hasText(val)) {
        applyProxyProperty("http.proxyPort", p.getProperty("proxy.http.port"), mproxy); // NON-NLS
        applyProxyProperty("http.nonProxyHosts", exceptions, mproxy);
      }

      val = p.getProperty("proxy.https.host");
      applyProxyProperty("https.proxyHost", val, mproxy);
      if (Utils.hasText(val)) {
        applyProxyProperty("https.proxyPort", p.getProperty("proxy.https.port"), mproxy); // NON-NLS
        applyProxyProperty("http.nonProxyHosts", exceptions, mproxy);
      }

      val = p.getProperty("proxy.ftp.host");
      applyProxyProperty("ftp.proxyHost", val, mproxy);
      if (Utils.hasText(val)) {
        applyProxyProperty("ftp.proxyPort", p.getProperty("proxy.ftp.port"), mproxy); // NON-NLS
        applyProxyProperty("ftp.nonProxyHosts", exceptions, mproxy);
      }

      val = p.getProperty("proxy.socks.host");
      applyProxyProperty("socksProxyHost", val, mproxy);
      if (Utils.hasText(val)) {
        applyProxyProperty("socksProxyPort", p.getProperty("proxy.socks.port"), mproxy); // NON-NLS
      }
    }
  }

  /** The {@code values} of a settings file of the machine store, as written by weasis-core. */
  static void readMachineValues(Path file, Properties target) {
    try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
      if (Json.parse(reader) instanceof Map<?, ?> json
          && json.get("values") instanceof Map<?, ?> values) { // NON-NLS
        values.forEach(
            (k, v) -> {
              if (k instanceof String key && v instanceof String value) {
                target.setProperty(key, value);
              }
            });
      }
    } catch (IOException | ParseException e) {
      LOGGER.warn("Cannot read the machine settings {}", file, e);
    }
  }

  private static void applyProxyProperty(String key, String value, boolean manual) {
    if (manual && Utils.hasText(value)) {
      System.setProperty(key, value);
    }
  }

  private static void splitArgToCmd(List<String> arguments, String... args) {
    boolean files = true;
    int length = args.length;
    for (int i = 0; i < length; i++) {
      if (args[i].startsWith("$") && args[i].length() > 1) {
        files = false;
        StringBuilder command = new StringBuilder(args[i].substring(1));
        // look for parameters
        while (i + 1 < length && !args[i + 1].startsWith("$")) {
          i++;
          command.append(' ');
          command.append(args[i]);
        }
        arguments.add(command.toString());
      }
    }

    if (files) {
      for (String arg : args) {
        Utils.toLoadCommand(arg).ifPresent(arguments::add);
      }
    }
  }

  private List<String> extractWeasisConfigArguments() {
    String configCmd = "weasis:config"; // NON-NLS
    for (String cmd : arguments) {
      if (cmd.startsWith(configCmd) && cmd.length() > configCmd.length() + 2) {
        arguments.remove(cmd);
        return Utils.splitSpaceExceptInQuotes(cmd.substring(configCmd.length() + 1));
      }
    }
    return Collections.emptyList();
  }

  private Map<String, List<String>> getConfigParamsFromArgs(List<String> configArguments) {
    Map<String, List<String>> configParams = new HashMap<>();
    configArguments.forEach(a -> addConfigParam(configParams, a));
    return configParams;
  }

  private void addConfigParam(Map<String, List<String>> configParams, String argument) {
    if (argument == null) {
      return;
    }

    String[] vals = argument.split("=", 2);
    if (vals.length != 2) {
      return;
    }

    addConfigParam(configParams, vals[0], vals[1]);
  }

  private void addConfigParam(Map<String, List<String>> configParams, String name, String value) {
    if (!Utils.hasText(name) || value == null) {
      return;
    }

    List<String> paramList = configParams.computeIfAbsent(name, p -> new LinkedList<>());
    paramList.add(Utils.removeEnglobingQuotes(value));
  }

  private URI adaptConfigServiceURI(URI configServiceUri) throws URISyntaxException {
    List<String> paramsToOverride = List.of("user", "host"); // NON-NLS

    String configServiceQueryString = configServiceUri.getQuery();
    Map<String, List<String>> queryParamsMap;

    if (!Utils.hasText(configServiceQueryString)) {
      queryParamsMap = new LinkedHashMap<>();
    } else {
      queryParamsMap =
          Arrays.stream(configServiceQueryString.split("&"))
              .filter(s -> s != null && !s.isEmpty())
              .map(s -> Arrays.copyOf(s.split("=", 2), 2))
              .collect(
                  groupingBy(
                      s ->
                          paramsToOverride.contains(s[0].toLowerCase()) ? s[0].toLowerCase() : s[0],
                      mapping(s -> s[1], toList())));
    }

    // If 'weasis.user' prop is already defined, it replaces the config service query parameter
    String user = properties.getProperty(P_WEASIS_USER);

    if (Utils.hasText(user)) {
      queryParamsMap.put("user", List.of(user)); // NON-NLS
    } else if (!queryParamsMap.containsKey("user")) { // NON-NLS
      user = System.getProperty("user.name");
      if (user != null) {
        queryParamsMap.putIfAbsent("user", List.of(user)); // NON-NLS
      } else {
        LOGGER.error("Cannot get system user.name from Launcher");
      }
    }

    // Add or Force replace the 'host' parameter defined in config service query parameter.
    String hostFromLocal = null;

    List<String> queryParamHosts = queryParamsMap.get("host"); // NON-NLS
    String queryParamHost = (queryParamHosts != null) ? queryParamHosts.getFirst() : null;

    try {
      hostFromLocal = getHostName();
      queryParamsMap.put("host", List.of(hostFromLocal)); // NON-NLS
    } catch (Exception e) {
      String err = "Cannot get local hostname from Launcher";
      if (Utils.hasText(queryParamHost))
        err += ", the query param 'host' given is used instead : " + queryParamHost;
      LOGGER.error(err, e);
    }

    if (Utils.hasText(hostFromLocal)
        && Utils.hasText(queryParamHost)
        && !queryParamHost.equalsIgnoreCase(hostFromLocal)) {
      LOGGER.info(
          "LocalHost name found '{}' differs from the one given in LaunchConfigService URL parameter '{}'",
          hostFromLocal,
          queryParamHost);
    }

    String queryParamString =
        queryParamsMap.entrySet().stream()
            .flatMap(entry -> entry.getValue().stream().map(val -> entry.getKey() + "=" + val))
            .collect(Collectors.joining("&"));

    return new URI(
        configServiceUri.getScheme(),
        null,
        configServiceUri.getHost(),
        configServiceUri.getPort(),
        configServiceUri.getPath(),
        queryParamString,
        null);
  }

  private static String getHostName() throws UnknownHostException, SocketException {
    InetAddress localhost = InetAddress.getLocalHost();
    String hostName = localhost.getHostName();

    // Verify if the host name is an IP address
    if (hostName.equals(localhost.getHostAddress())) {
      Enumeration<NetworkInterface> networkInterfaces = NetworkInterface.getNetworkInterfaces();
      while (networkInterfaces.hasMoreElements()) {
        NetworkInterface networkInterface = networkInterfaces.nextElement();
        Enumeration<InetAddress> inetAddresses = networkInterface.getInetAddresses();
        while (inetAddresses.hasMoreElements()) {
          InetAddress inetAddress = inetAddresses.nextElement();
          if (!inetAddress.isLoopbackAddress() && inetAddress.isSiteLocalAddress()) {
            hostName = inetAddress.getCanonicalHostName();
            break;
          }
        }
        if (!hostName.equals(localhost.getHostAddress())) {
          break;
        }
      }
    }
    return hostName;
  }

  private Map<String, List<String>> getConfigParamsFromServicePath() {

    String configServicePath = properties.getProperty(P_WEASIS_CONFIG_URL);
    if (!Utils.hasText(configServicePath)
        || !OriginPolicy.get().allows(configServicePath, "configuration service")) { // NON-NLS
      return null;
    }

    InputStream stream = null;
    try {
      URI configServiceUri = new URI(configServicePath);

      if (configServiceUri.getScheme().startsWith("file")) { // NON-NLS
        stream = new FileInputStream(new File(configServiceUri));
      } else {
        URI adaptedConfigServiceUri = adaptConfigServiceURI(configServiceUri);
        URLConnection urlConnection =
            FileUtil.getAdaptedConnection(adaptedConfigServiceUri.toURL(), false);

        urlConnection.setRequestProperty("Accept", "application/xml"); // NON-NLS
        // The same facts as stage 1 reports, so that the service chooses the same package
        urlConnection.setRequestProperty(
            BootstrapContract.MODULES_HEADER, BootstrapContract.modulesHeader());
        BootstrapContract.failedHeader(System.getProperty(BootstrapContract.P_FAILED_SET))
            .ifPresent(
                sha -> urlConnection.setRequestProperty(BootstrapContract.FAILED_HEADER, sha));
        urlConnection.setConnectTimeout(
            Integer.parseInt(System.getProperty("UrlConnectionTimeout", "3000"))); // NON-NLS
        urlConnection.setReadTimeout(
            Integer.parseInt((System.getProperty("UrlReadTimeout", "7000")))); // NON-NLS

        URLConnection response = FileUtil.followRedirects(urlConnection);
        if (response instanceof HttpURLConnection httpURLConnection) {
          if (httpURLConnection.getResponseCode() != HttpURLConnection.HTTP_OK) {
            throw new IOException(httpURLConnection.getResponseMessage());
            // TODO ## redirection stream is not handled
            // @see weasis.core.api.util.NetworkUtil.applyRedirectionStream()
          }
        }
        stream = response.getInputStream();
      }

      XMLStreamReader xmler = null;
      try {
        XMLInputFactory factory = XMLInputFactory.newInstance();
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, Boolean.FALSE);
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, Boolean.FALSE);
        xmler = factory.createXMLStreamReader(stream);
        return readServiceConfigStream(xmler);
      } finally {
        FileUtil.safeClose(xmler);
      }

    } catch (Exception e) {
      LOGGER.error("Error Loading config service {}", configServicePath, e);
    } finally {
      FileUtil.safeClose(stream);
    }

    return null;
  }

  private Map<String, List<String>> readServiceConfigStream(XMLStreamReader xmler)
      throws XMLStreamException {

    Map<String, List<String>> configParams = new HashMap<>();

    while (xmler.hasNext()) {
      if (xmler.next() == XMLStreamConstants.START_ELEMENT) {
        String localName = xmler.getLocalName();
        if ("property".equals(localName)) { // NON-NLS
          String name = xmler.getAttributeValue(null, "name"); // NON-NLS
          String value = xmler.getAttributeValue(null, "value"); // NON-NLS
          addConfigParam(
              configParams, PARAM_PROPERTY, String.format("%s %s", name, value)); // NON-NLS
        } else if ("argument".equals(localName)) { // NON-NLS
          addConfigParam(configParams, PARAM_ARGUMENT, xmler.getElementText());
        }
      }
    }
    return configParams;
  }

  /**
   * A development launch from a link loads its plugins from the Maven repository, without listing
   * it in {@link OriginPolicy#P_TRUSTED_ORIGINS}. Trusted only as named by the installation: the
   * Java option {@link #P_MAVEN_REPOSITORY} or the installed configuration. A link cannot set them,
   * and a remote configuration is not read here.
   */
  private void trustMavenRepository() {
    OriginPolicy policy = OriginPolicy.get();
    if (!policy.isEnabled()) {
      return;
    }
    trustFolder(policy, javaOptionMavenRepo);
    URI localURI = getLocalPropertiesURI(CONFIG_PROPERTIES_FILE_VALUE);
    if (localURI != null) {
      AppPreferences local = new AppPreferences();
      if (local.readJson(localURI)) {
        trustFolder(policy, local.getValue(P_MAVEN_LOCAL_REPO));
      }
    }
  }

  /** Trusts an absolute folder: a relative one would depend on the working directory. */
  private static void trustFolder(OriginPolicy policy, String folder) {
    if (!Utils.hasText(folder)) {
      return;
    }
    try {
      Path path = Paths.get(folder.strip());
      if (path.isAbsolute()) {
        policy.trustFolder(path);
        return;
      }
    } catch (InvalidPathException e) {
      // Logged below
    }
    LOGGER.warn("Not an absolute folder, the Maven repository is not trusted: {}", folder);
  }

  /**
   * Reads application config files and compute WEASIS_CONFIG_HASH to check if those had been
   * updated.
   */
  public void loadConfigProperties() {
    URI propURI = getPropertiesURI(CONFIG_PROPERTIES_PROP, CONFIG_PROPERTIES_FILE_VALUE);

    // Read the properties file
    if (propURI != null) {
      configOutput.append("\n  Application configuration file = "); // NON-NLS
      configOutput.append(propURI);
      boolean refused = !OriginPolicy.get().allows(propURI.toString(), "configuration"); // NON-NLS
      if (bootstrapFallback(propURI)) {
        // The bootstrap could not run the launcher set of the remote package: the embedded
        // launcher runs the installed configuration, never the remote plugins.
        readLocalConfiguration(getLocalPropertiesURI(CONFIG_PROPERTIES_FILE_VALUE));
      } else if (!refused && readConfiguration(propURI)) {
        loadedConfigFiles.add(propURI);
      } else {
        // The configuration server is unreachable (or returned an invalid file): fall back to the
        // self-contained local installation so Weasis can still start without the remote server.
        URI localURI = getLocalPropertiesURI(CONFIG_PROPERTIES_FILE_VALUE);
        if (localURI != null && !localURI.equals(propURI)) {
          LOGGER.warn(
              "Cannot load configuration from {}, falling back to the local installation {}",
              propURI,
              localURI);
          // Force the codebase to local so bundle locations resolve to the bundled jars, and
          // ignore a remote extended configuration: unsigned, it would change the installed one
          readLocalConfiguration(localURI);
        }
      }

    } else {
      LOGGER.error("No base.json path found, Weasis cannot start!");
    }

    propURI = getPropertiesURI(EXTENDED_PROPERTIES_PROP, null);
    if (propURI != null && localOnly && !"file".equalsIgnoreCase(propURI.getScheme())) { // NON-NLS
      LOGGER.warn("Remote extended configuration {} ignored with the installed package", propURI);
      propURI = null;
    }
    if (propURI != null
        && OriginPolicy.get().allows(propURI.toString(), "extended configuration")) { // NON-NLS
      configOutput.append("\n  Application extension configuration file = "); // NON-NLS
      configOutput.append(propURI);
      // Extended properties, add or override existing properties
      Map<String, Preference> vouched = signedRemoteKeys(preferences);
      preferences.readJson(propURI);
      if (vouched != null) {
        keepSignedKeys(preferences, vouched, propURI);
      }
      loadedConfigFiles.add(propURI);
    }
    if (Type.NATIVE.name().equals(System.getProperty("weasis.launch.type"))) {
      checkMinimalVersion(preferences);
    }

    if (preferences.isEmpty()) {
      throw new IllegalStateException("Cannot load weasis configuration file!");
    }

    // Build a hash the properties just after reading. It will allow comparing with a new app
    // instance.
    properties.put(P_WEASIS_CONFIG_HASH, String.valueOf(preferences.hashCode()));
  }

  /** Reads the installed configuration instead of the remote one, with the local codebase. */
  private void readLocalConfiguration(URI localURI) {
    localOnly = true;
    applyLocalCodebase(true);
    configOutput.append("\n  Fallback to local configuration file = "); // NON-NLS
    configOutput.append(localURI);
    preferences.readJson(localURI);
    loadedConfigFiles.add(localURI);
  }

  /**
   * The protected keys of a signed remote configuration, before an extended configuration is
   * merged; null when the configuration is not signed (nothing is vouched for, the extended file
   * may change anything, as before).
   */
  private Map<String, Preference> signedRemoteKeys(AppPreferences preferences) {
    if (!signedRemote) {
      return null;
    }
    Map<String, Preference> keys = new HashMap<>();
    preferences.forEach(
        (k, v) -> {
          if (Integrity.isProtectedKey(k)) {
            keys.put(k, v);
          }
        });
    return keys;
  }

  /**
   * Undoes what an unsigned extended configuration did to the keys the signature vouches for: a
   * protected key it added is removed, one it changed gets its signed value back.
   */
  private static void keepSignedKeys(
      AppPreferences preferences, Map<String, Preference> vouched, URI extended) {
    List<String> ignored = new ArrayList<>();
    for (String key : List.copyOf(preferences.keySet())) {
      if (!Integrity.isProtectedKey(key)) {
        continue;
      }
      Preference signed = vouched.get(key);
      if (signed == null) {
        preferences.remove(key);
        ignored.add(key);
      } else if (!Objects.equals(signed, preferences.get(key))) {
        preferences.put(key, signed);
        ignored.add(key);
      }
    }
    if (!ignored.isEmpty()) {
      LOGGER.warn(
          "The extended configuration {} may not change {}: the signed configuration keeps them",
          extended,
          ignored);
    }
  }

  /** True when the bootstrap forces the installed configuration for a remote launch. */
  private boolean bootstrapFallback(URI propURI) {
    return Utils.hasText(System.getProperty(BootstrapContract.P_FALLBACK))
        && getProperty(P_WEASIS_CODEBASE_LOCAL) == null
        && !"file".equalsIgnoreCase(propURI.getScheme()); // NON-NLS
  }

  /**
   * Reads the configuration: from the file the bootstrap fetched when it is the same URI, so the
   * document is not fetched twice, else from {@code propURI}.
   */
  private boolean readConfiguration(URI propURI) {
    String cache = System.getProperty(BootstrapContract.P_CONFIG_CACHE);
    String cacheUri = System.getProperty(BootstrapContract.P_CONFIG_CACHE_URI);
    boolean remote = !"file".equalsIgnoreCase(propURI.getScheme()); // NON-NLS
    if (Utils.hasText(cache) && propURI.toString().equals(cacheUri)) {
      Path file = Path.of(cache);
      if (Files.isRegularFile(file) && preferences.readJson(file.toUri())) {
        configOutput.append("\n  Configuration read from the bootstrap cache = "); // NON-NLS
        configOutput.append(file);
        return checkIntegrity(file.toUri(), remote);
      }
    }
    return preferences.readJson(propURI) && checkIntegrity(propURI, remote);
  }

  /**
   * Reads the integrity list and the signature of the configuration; a remote configuration that
   * does not reach the required level is refused, which makes the launcher fall back to the
   * installed one.
   */
  /** Whether the configuration read is a remote one whose signature verified. */
  private boolean signedRemote;

  private boolean checkIntegrity(URI propURI, boolean remote) {
    if (remote) {
      // The signature of a remote configuration is not mandatory for a preview installation
      Integrity.setRequiredByDefault(
          installedBuild().isPreview() ? Integrity.Level.NONE : Integrity.Level.SIGNED);
    }
    try {
      Integrity.load(propURI, remote);
      Integrity.Report report = Integrity.report();
      signedRemote = remote && report.level() == Integrity.Level.SIGNED;
      configOutput.append("\n  Configuration integrity = "); // NON-NLS
      configOutput.append(report.level().key());
      if (report.keyId() != null) {
        configOutput.append(" (key ").append(report.keyId()).append(')');
      }
      return true;
    } catch (Integrity.Refused e) {
      LOGGER.error("{}", e.getMessage());
      return false;
    } catch (IOException e) {
      LOGGER.warn("Cannot check the integrity of {}", propURI, e);
      return true;
    }
  }

  /** The build of this installation, from its own configuration and never from a remote one. */
  private Prerelease installedBuild() {
    try {
      AppPreferences localPrefs = new AppPreferences();
      if (localPrefs.readJson(getLocalPropertiesURI(CONFIG_PROPERTIES_FILE_VALUE))) {
        return Prerelease.of(localPrefs.getValue(P_WEASIS_VERSION));
      }
    } catch (Exception e) {
      LOGGER.warn("Cannot read the version of the installed package", e);
    }
    return Prerelease.of("0.0.0");
  }

  /**
   * Whether the configuration files changed since this instance read them: the same URIs are read
   * again and hashed like at start. Unreachable files count as unchanged.
   */
  public boolean hasConfigurationChanged() {
    if (loadedConfigFiles.isEmpty()) {
      return false;
    }
    AppPreferences current = new AppPreferences();
    for (URI uri : loadedConfigFiles) {
      if (!current.readJson(uri)) {
        return false;
      }
    }
    String hash = String.valueOf(current.hashCode());
    return !hash.equals(properties.getProperty(P_WEASIS_CONFIG_HASH));
  }

  private void checkMinimalVersion(AppPreferences preferences) {
    String val = preferences.getValue(P_WEASIS_MIN_NATIVE_VERSION);
    if (Utils.hasText(val) && getProperty(P_WEASIS_CODEBASE_LOCAL) == null) {
      try {
        URI propURI = getLocalPropertiesURI(CONFIG_PROPERTIES_FILE_VALUE);
        AppPreferences localPrefs = new AppPreferences();
        localPrefs.readJson(propURI);
        // Numeric parts only: 5.0.0-SNAPSHOT and 5.0.0.1 both satisfy a minimum of 5.0.0
        String loc = localPrefs.getValue(P_WEASIS_VERSION);
        Optional<Boolean> below = VersionFacts.isBelow(loc, val);
        if (below.isEmpty()) {
          LOGGER.warn(
              "Cannot compare the local version ({}) with the minimal version ({}) required remotely: check skipped",
              loc,
              val);
        } else if (below.get()) {
          LOGGER.warn(
              "Start only with the native plug-ins because the version ({}) is lower the minimal version ({}) required remotely",
              loc,
              val);
          preferences.clear();
          preferences.putAll(localPrefs);
          loadedConfigFiles.clear();
          loadedConfigFiles.add(propURI);
          System.setProperty(P_WEASIS_MIN_NATIVE_VERSION, val);
        }
      } catch (Exception e) {
        LOGGER.error("Cannot check compatibility with remote package", e);
      }
    }
  }

  public URI getPropertiesURI(String configProp, String configFile) {
    // See if the property URL was specified as a property.
    URI propURL;
    String custom = properties.getProperty(configProp);
    if (Utils.hasText(custom)) {
      try {
        if (custom.startsWith("file:conf/")) { // NON-NLS
          propURL = new File(findLocalCodebase(), custom.substring(5)).toURI();
        } else {
          propURL = new URI(custom);
        }
      } catch (URISyntaxException e) {
        LOGGER.error(configProp, e);
        return null;
      }
    } else {
      propURL = getLocalPropertiesURI(configFile);
    }
    return propURL;
  }

  private URI getLocalPropertiesURI(String configFile) {
    if (Utils.hasText(configFile)) {
      File confDir = new File(findLocalCodebase(), CONFIG_DIRECTORY);
      try {
        return new File(confDir, configFile).toURI();
      } catch (Exception ex) {
        LOGGER.error(configFile, ex);
      }
    }
    return null;
  }

  public static File findLocalCodebase() {
    // Started by the bootstrap: the launcher jar is in a cached set, the image is where it says.
    String appDir = System.getProperty(BootstrapContract.P_APPDIR);
    if (Utils.hasText(appDir)) {
      return new File(appDir);
    }
    // Determine where the configuration directory is by figuring
    // out where weasis-launcher.jar is located on the system class path.
    String jarLocation = null;
    String classpath = System.getProperty("java.class.path");
    String[] vals = classpath.split(File.pathSeparator);
    for (String cp : vals) {
      if (cp.endsWith("weasis-launcher.jar")) { // NON-NLS
        jarLocation = cp;
      }
    }
    if (jarLocation == null) {
      return new File(
              ConfigData.class.getProtectionDomain().getCodeSource().getLocation().getPath())
          .getParentFile();
    } else {
      return new File(new File(jarLocation).getAbsolutePath()).getParentFile();
    }
  }

  public String getProperty(String key) {
    return properties.getProperty(key);
  }

  public String getProperty(String key, String defaultValue) {
    return properties.getProperty(key, defaultValue);
  }

  /**
   * A value of the served configuration ({@code base.json} and the profile files) that a launch
   * argument or a system property may override: the launcher's own properties first, then the
   * preferences the configuration files were read into, else the default. The keys the launcher
   * reads before any plugin loads (the plugin policy, the glibc floor) go through here.
   */
  public String getConfigValue(String key, String defaultValue) {
    String value = properties.getProperty(key);
    if (!Utils.hasText(value)) {
      value = System.getProperty(key);
    }
    if (!Utils.hasText(value)) {
      value = preferences.getValue(key, null);
    }
    return Utils.hasText(value) ? value : defaultValue;
  }

  public static void setNativeLibSpecification() {
    // The value format intentionally follows the OSGi os-names specification:
    // See https://docs.osgi.org/reference/osnames.html
    String osName = System.getProperty(P_OS_NAME);
    String osArch = System.getProperty("os.arch");
    if (Utils.hasText(osName) && Utils.hasText(osArch)) {
      if (osName.toLowerCase().startsWith("win")) {
        // All Windows versions with a specific processor architecture (x86 or x86-64) are grouped
        // under windows. If you need to make different native libraries for the Windows versions,
        // define it in the Bundle-NativeCode tag of the bundle fragment.
        osName = "windows"; // NON-NLS
      } else if (osName.toLowerCase().startsWith("mac")) {
        osName = "macosx"; // NON-NLS
      } else if (osName.toLowerCase().startsWith("linux")) {
        osName = "linux"; // NON-NLS
      } else if (osName.equals("SymbianOS")) {
        osName = "epoc32"; // NON-NLS
      } else if (osName.equals("hp-ux")) {
        osName = "hpux"; // NON-NLS
      } else if (osName.equals("OS/2")) {
        osName = "os2"; // NON-NLS
      } else if (osName.equals("procnto")) {
        osName = "qnx"; // NON-NLS
      } else {
        osName = osName.toLowerCase();
      }

      if (osArch.equals("pentium")
          || osArch.equals("i386")
          || osArch.equals("i486")
          || osArch.equals("i586")
          || osArch.equals("i686")) {
        osArch = "x86"; // NON-NLS
      } else if (osArch.equals("amd64") || osArch.equals("em64t") || osArch.equals("x86_64")) {
        osArch = "x86-64"; // NON-NLS
      } else if (osArch.equals("arm")) {
        osArch = "armv7a"; // NON-NLS
      } else if (osArch.equals("power ppc")) {
        osArch = "powerpc"; // NON-NLS
      } else if (osArch.equals("psc1k")) {
        osArch = "ignite"; // NON-NLS
      } else {
        osArch = osArch.toLowerCase();
      }
      System.setProperty(P_NATIVE_LIB_SPEC, osName + "-" + osArch);
    }
  }
}
