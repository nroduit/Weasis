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

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.*;
import java.nio.charset.StandardCharsets;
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
import org.osgi.framework.Constants;
import org.osgi.framework.Version;
import org.slf4j.LoggerFactory;
import org.weasis.launcher.FileUtil;
import org.weasis.launcher.Utils;
import org.weasis.launcher.WeasisLauncher.Type;

public class ConfigData {
  private static final org.slf4j.Logger LOGGER = LoggerFactory.getLogger(ConfigData.class);

  /** Name of the configuration directory. */
  public static final String CONFIG_DIRECTORY = "conf"; // NON-NLS

  public static final String APP_PROPERTY_FILE = "weasis.properties";
  public static final String P_WEASIS_VERSION = "weasis.version";
  public static final String P_WEASIS_PROFILE = "weasis.profile";
  public static final String P_WEASIS_NAME = "weasis.name";
  public static final String P_WEASIS_PATH = "weasis.path";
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
  public static final String P_GOSH_ARGS = "gosh.args";
  public static final String P_WEASIS_CLEAN_CACHE = "weasis.clean.cache";
  public static final String P_HTTP_AUTHORIZATION = "http.authorization";
  public static final String P_NATIVE_LIB_SPEC = "native.library.spec";
  public static final String P_WEASIS_MIN_NATIVE_VERSION = "weasis.min.native.version";
  public static final String P_WEASIS_RESOURCES_URL = "weasis.resources.url";
  public static final String F_RESOURCES = "resources"; // NON-NLS

  /** The Maven repository of a development build, named by its configuration. */
  static final String P_MAVEN_LOCAL_REPO = "maven.local.repo"; // NON-NLS

  /** The Maven repository of a development build, as a Java option. */
  static final String P_MAVEN_REPOSITORY = "maven.localRepository"; // NON-NLS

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
          LinkCommands.P_SCOPES,
          OriginPolicy.P_TRUSTED_ORIGINS,
          LinkCommands.P_FILE_SERVERS,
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
          "http.proxyHost", // NON-NLS
          "http.proxyPort", // NON-NLS
          "https.proxyHost", // NON-NLS
          "https.proxyPort", // NON-NLS
          "socksProxyHost", // NON-NLS
          "socksProxyPort", // NON-NLS
          "http.nonProxyHosts", // NON-NLS
          "http.proxyAuth", // NON-NLS
          // The name of the application in its dialogs: a link would sign its own message
          "weasis.name", // NON-NLS
          // Folders and resources read or written by the application
          "weasis.pref.dir", // NON-NLS
          "weasis.resources.path", // NON-NLS
          ConfigData.P_WEASIS_RESOURCES_URL,
          // Part of the plugin locations: a space in it would add a location to the list
          P_NATIVE_LIB_SPEC,
          // The plugins of a development build are loaded from this trusted folder
          P_MAVEN_LOCAL_REPO,
          P_MAVEN_REPOSITORY);

  /**
   * Namespaces a link cannot set. The bundles read the framework properties through the bundle
   * context, which falls back to the Java properties (Config Admin takes its storage folder from
   * {@code felix.cm.dir}, the shell its telnet options from {@code gosh.args} and {@code
   * gosh.port}); FlatLaf and JOGL load native libraries from a folder property ({@code
   * jogamp.primary.library.path} is searched first for the OpenGL library).
   */
  private static final List<String> LINK_PROTECTED_PREFIXES =
      List.of(
          "felix.", // NON-NLS
          "org.osgi.", // NON-NLS
          "org.apache.felix.", // NON-NLS
          "obr.", // NON-NLS
          "gosh.", // NON-NLS
          "flatlaf.", // NON-NLS
          "jogamp.", // NON-NLS
          "jnlp.", // NON-NLS
          "jogl.", // NON-NLS
          "nativewindow.", // NON-NLS
          "newt."); // NON-NLS

  /**
   * Keys of the protected namespaces a link can still set. The configuration files go through the
   * {@link OriginPolicy} like the plugins they list (a file of the installed package, such as
   * {@code file:conf/dicomizer.json}, or a trusted server).
   */
  private static final Set<String> LINK_ALLOWED_PROPERTIES =
      Set.of(ConfigData.CONFIG_PROPERTIES_PROP, ConfigData.EXTENDED_PROPERTIES_PROP);

  /**
   * Namespaces owned by the JVM. Weasis derives paths from them (user.home, java.io.tmpdir) or
   * selects native code with them (os.name, java.library.path). Swing reads its own switches from
   * {@code swing.*}: {@code swing.html.object} lets the HTML text of a label create Java objects.
   */
  private static final List<String> PROTECTED_PREFIXES =
      List.of("java.", "javax.", "jdk.", "sun.", "os.", "user.", "swing.", "awt."); // NON-NLS

  /**
   * Properties that name a folder. They are concatenated into the preferences location, so a launch
   * argument must not turn them into a path.
   */
  private static final Set<String> FOLDER_NAME_PROPERTIES = Set.of(P_WEASIS_PROFILE, P_WEASIS_USER);

  /** Path separators and the characters Windows rejects in a file name. */
  private static final Pattern PATH_CHARS = Pattern.compile("[\\\\/:*?\"<>|\\p{Cntrl}]");

  /**
   * The property name used to specify a URL to the configuration property file to be used for the
   * created the framework instance.
   */
  public static final String CONFIG_PROPERTIES_PROP = "felix.config.properties";

  /** The default name used for the configuration file. */
  public static final String CONFIG_PROPERTIES_FILE_VALUE = "base.json";

  /** The property name used to specify a URL to the extended configuration file. */
  public static final String EXTENDED_PROPERTIES_PROP = "felix.extended.config.properties";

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

  private final Properties properties = new Properties();

  private final StringBuilder configOutput = new StringBuilder();
  private final Map<String, String> felixProps = new HashMap<>();
  private final AppPreferences preferences = new AppPreferences();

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

      int index = Utils.getWeasisProtocolIndex(args);
      linkLaunch = index >= 0;
      if (linkLaunch) {
        OriginPolicy.enableForLink();
      } else {
        OriginPolicy.set(null);
      }
      if (index < 0) {
        splitArgToCmd(args);
      } else {
        extractArgFromUri(args[index]);
        if (args.length > 1) {
          ArrayList<String> otherArgs = new ArrayList<>(args.length - 1);
          for (int i = 0; i < args.length; i++) {
            if (i != index) {
              otherArgs.add(args[i]);
            }
          }
          splitArgToCmd(otherArgs.toArray(new String[0]));
        }
      }
    }

    // Define the HttpUrlConnection userAgent (without Weasis Version) for the writeRequests() call
    // that gets remote configuration files
    System.setProperty("http.agent", getHttpAgent("", ""));

    // Add config and weasis properties from previously set Java System Properties
    // It avoids any given launch arguments from overloading them.
    applyJavaProperties();

    // Extract config and weasis properties from arguments, but has no effect on those already set
    applyConfigFromArguments();

    // Load all the felix properties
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

  public Map<String, String> getFelixProps() {
    return felixProps;
  }

  private void initWeasisProperties(AppPreferences preferences) {
    // Set system property for dynamically loading only native libraries corresponding of the
    // current platform
    setOsgiNativeLibSpecification();

    String profile = preferences.getValue(P_WEASIS_PROFILE, "default");
    addProperty(P_WEASIS_PROFILE, profile);

    String name = preferences.getValue(P_WEASIS_NAME, "Weasis"); // NON-NLS
    addProperty(P_WEASIS_NAME, name);

    String version = preferences.getValue(P_WEASIS_VERSION, "0.0.0");
    addProperty(P_WEASIS_VERSION, version);

    String codebase = properties.getProperty(P_WEASIS_CODEBASE_URL);
    addProperty(P_WEASIS_SOURCE_ID, toHex((codebase + profile).hashCode()));

    String user = properties.getProperty(P_WEASIS_USER);
    if (!Utils.hasText(user)) {
      user = System.getProperty("user.name", "unknown"); // NON-NLS
      addProperty(P_WEASIS_USER, user);
      addProperty("weasis.pref.local.session", Boolean.TRUE.toString());
    }

    // Define the http user agent
    addProperty("http.agent", getHttpAgent(version, profile));

    String portable = properties.getProperty("weasis.portable.dir");
    if (portable != null) {
      LOGGER.info("Set default relative folders");
      String pkey = "weasis.portable.dicom.directory";
      addProperty(pkey, preferences.getValue(pkey, "dicom,DICOM,IMAGES,images")); // NON-NLS
    }

    // Set weasis properties to Java System Properties before variables substitution.
    applyConfigToSystemProperties();

    filterConfigProperties(preferences);
    if (LOGGER.isTraceEnabled()) {
      felixProps.forEach((k, v) -> LOGGER.trace("Felix config: {} = {}", k, v));
    }

    File appFolder = new File(felixProps.get(Constants.FRAMEWORK_STORAGE)).getParentFile();
    appFolder.mkdirs();
    addProperty(P_WEASIS_PATH, appFolder.getPath());
    System.setProperty(P_WEASIS_PATH, appFolder.getPath());
    LOGGER.info("Properties: {}", properties);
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
      felixProps.put(name, preferences.substVars(p.getValue(), name, null));
    }
  }

  public void extractArgFromUri(String uri) {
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
    applyConfigParams(getConfigParamsFromArgs(configArgs), linkLaunch, linkLaunch);
    // The commands of a configuration service come from a remote server
    applyConfigParams(getConfigParamsFromServicePath(), false, true);
    if (linkLaunch) {
      removeRefusedCommands(arguments);
    }

    String codeBaseUrl = properties.getProperty(P_WEASIS_CODEBASE_URL, "");
    if (!Utils.hasText(codeBaseUrl)) {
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
   * @param checkCommands the commands must pass {@link LinkCommands}
   */
  private void applyConfigParams(
      Map<String, List<String>> configParams, boolean fromLink, boolean checkCommands) {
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
            case PARAM_ARGUMENT -> addArguments(checkCommands ? withoutRefused(v) : v);
            default -> throw new IllegalStateException("Unexpected value: " + k);
          }
        });
  }

  public AppPreferences getPreferences() {
    return preferences;
  }

  public List<String> getArguments() {
    return arguments;
  }

  private void addArgument(String arg) {
    if (arg != null) {
      arguments.add(arg);
    }
  }

  private void addArguments(Collection<String> args) {
    if (args != null) {
      arguments.addAll(args);
    }
  }

  private static List<String> withoutRefused(Collection<String> commands) {
    List<String> list = new ArrayList<>(commands);
    removeRefusedCommands(list);
    return list;
  }

  /**
   * Removes the commands a link or a configuration service is not allowed to run, and marks the
   * others as coming from a link.
   */
  private static void removeRefusedCommands(List<String> commands) {
    Set<String> scopes = LinkCommands.allowedScopes();
    commands.removeIf(
        cmd -> {
          Optional<String> refusal = LinkCommands.refusal(cmd, scopes);
          refusal.ifPresent(
              why -> LOGGER.warn("Reject the command from a link ({}): {}", why, cmd));
          return refusal.isPresent();
        });
    commands.replaceAll(LinkCommands::markAsLink);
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
        || LINK_PROTECTED_PREFIXES.stream().anyMatch(key::startsWith);
  }

  /**
   * Whether a user preference ({@code weasis.properties}) must be ignored: the framework
   * configuration belongs to the installed configuration. Felix runs a command of its
   * configuration, deletes its storage folder and installs bundles from it.
   */
  public static boolean isFrameworkKey(String key) {
    return key.startsWith("org.osgi.") // NON-NLS
        || key.startsWith("org.apache.felix.") // NON-NLS
        || key.startsWith("felix.") // NON-NLS
        || key.startsWith("gosh.") // NON-NLS
        || key.startsWith("obr.") // NON-NLS
        || key.equals("flatlaf.nativeLibraryPath"); // NON-NLS
  }

  /**
   * Whether a preference of a remote preferences service must be ignored: the framework keys, and
   * the files, folders, URLs and credentials the launcher and the application use.
   */
  public static boolean isLauncherOwned(String key) {
    return isFrameworkKey(key)
        || isProtected(key)
        || key.equals(P_WEASIS_PREFS_URL)
        || key.equals("weasis.pref.dir") // NON-NLS
        || key.equals("weasis.resources.path") // NON-NLS
        || key.equals(P_WEASIS_RESOURCES_URL)
        || key.equals(P_WEASIS_CODEBASE_URL)
        || key.equals(P_WEASIS_I18N)
        || key.equals(P_HTTP_AUTHORIZATION)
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

  public void applyProxy(String dir) {
    File file = new File(dir, "persistence.properties");
    if (!file.canRead()) {
      // Fix old name
      File oldFile = new File(dir, "persitence.properties");
      if (!oldFile.canRead() || !oldFile.renameTo(file)) {
        return;
      }
    }
    Properties p = new Properties();
    FileUtil.loadProperties(file.toPath(), p);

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

  private static void applyProxyProperty(String key, String value, boolean manual) {
    if (manual && Utils.hasText(value)) {
      System.setProperty(key, value);
    }
  }

  private void splitArgToCmd(String... args) {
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
      if (refused || !preferences.readJson(propURI)) {
        // The configuration server is unreachable (or returned an invalid file): fall back to the
        // self-contained local installation so Weasis can still start without the remote server.
        URI localURI = getLocalPropertiesURI(CONFIG_PROPERTIES_FILE_VALUE);
        if (localURI != null && !localURI.equals(propURI)) {
          LOGGER.warn(
              "Cannot load configuration from {}, falling back to the local installation {}",
              propURI,
              localURI);
          // Force the codebase to local so bundle locations resolve to the bundled jars.
          applyLocalCodebase(true);
          configOutput.append("\n  Fallback to local configuration file = "); // NON-NLS
          configOutput.append(localURI);
          preferences.readJson(localURI);
        }
      }

    } else {
      LOGGER.error("No base.json path found, Weasis cannot start!");
    }

    propURI = getPropertiesURI(EXTENDED_PROPERTIES_PROP, null);
    if (propURI != null
        && OriginPolicy.get().allows(propURI.toString(), "extended configuration")) { // NON-NLS
      configOutput.append("\n  Application extension configuration file = "); // NON-NLS
      configOutput.append(propURI);
      // Extended properties, add or override existing properties
      preferences.readJson(propURI);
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

  private void checkMinimalVersion(AppPreferences preferences) {
    String val = preferences.getValue(P_WEASIS_MIN_NATIVE_VERSION);
    if (Utils.hasText(val) && getProperty(P_WEASIS_CODEBASE_LOCAL) == null) {
      try {
        URI propURI = getLocalPropertiesURI(CONFIG_PROPERTIES_FILE_VALUE);
        AppPreferences localPrefs = new AppPreferences();
        localPrefs.readJson(propURI);
        Version loc = new Version(localPrefs.getValue(P_WEASIS_VERSION).replaceFirst("-", "."));
        Version min = new Version(val.replaceFirst("-", "."));
        if (loc.compareTo(min) < 0) {
          LOGGER.warn(
              "Start only with the native plug-ins because the version ({}) is lower the minimal version ({}) required remotely",
              loc,
              min);
          preferences.clear();
          preferences.putAll(localPrefs);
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

  private static String toHex(int val) {
    final char[] hexDigit = {
      '0', '1', '2', '3', '4', '5', '6', '7', '8', '9', 'A', 'B', 'C', 'D', 'E', 'F' // NON-NLS
    };
    char[] ch8 = new char[8];
    for (int i = 8; --i >= 0; val >>= 4) {
      ch8[i] = hexDigit[val & 0xf];
    }
    return String.valueOf(ch8);
  }

  public static File findLocalCodebase() {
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

  public static void setOsgiNativeLibSpecification() {
    // Follows the OSGI specification to use Bundle-NativeCode in the bundle fragment:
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
