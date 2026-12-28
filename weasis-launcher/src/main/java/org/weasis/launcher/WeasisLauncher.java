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

import static java.time.temporal.ChronoUnit.DAYS;
import static org.weasis.pref.ConfigData.F_RESOURCES;
import static org.weasis.pref.ConfigData.P_PLUGIN_DIR_PROP;
import static org.weasis.pref.ConfigData.P_WEASIS_CODEBASE_LOCAL;
import static org.weasis.pref.ConfigData.P_WEASIS_CODEBASE_URL;
import static org.weasis.pref.ConfigData.P_WEASIS_I18N;
import static org.weasis.pref.ConfigData.P_WEASIS_LOOK;
import static org.weasis.pref.ConfigData.P_WEASIS_PATH;
import static org.weasis.pref.ConfigData.P_WEASIS_RESOURCES_URL;
import static org.weasis.pref.ConfigData.P_WEASIS_RES_DATE;
import static org.weasis.pref.ConfigData.P_WEASIS_SOURCE_ID;
import static org.weasis.pref.ConfigData.P_WEASIS_VERSION;

import com.formdev.flatlaf.FlatSystemProperties;
import com.formdev.flatlaf.ui.FlatNativeLinuxLibrary;
import com.formdev.flatlaf.util.SystemInfo;
import java.awt.Desktop;
import java.awt.Desktop.Action;
import java.awt.EventQueue;
import java.awt.GraphicsEnvironment;
import java.awt.desktop.OpenFilesEvent;
import java.awt.desktop.OpenURIEvent;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.management.ManagementFactory;
import java.net.URI;
import java.net.URL;
import java.net.URLConnection;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.FileTime;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.Timer;
import java.util.TimerTask;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import javax.management.ObjectName;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JOptionPane;
import javax.swing.JTextPane;
import javax.swing.UIManager;
import javax.swing.UIManager.LookAndFeelInfo;
import javax.swing.border.EmptyBorder;
import javax.swing.event.HyperlinkEvent;
import org.pf4j.PluginManager;
import org.pf4j.PluginState;
import org.pf4j.PluginWrapper;
import org.semver4j.Semver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.command.CommandManager;
import org.weasis.core.api.command.CommandOrigin;
import org.weasis.core.api.command.CommandPolicy;
import org.weasis.core.api.event.Event;
import org.weasis.core.api.event.EventBus;
import org.weasis.core.api.event.WeasisEvents;
import org.weasis.launcher.LookAndFeels.ReadableLookAndFeelInfo;
import org.weasis.plugin.WeasisPluginManager;
import org.weasis.plugin.manager.LoadedPlugins;
import org.weasis.plugin.manager.PluginGate;
import org.weasis.plugin.manager.PluginPolicy;
import org.weasis.plugin.manager.UserPluginRegistry;
import org.weasis.pref.ConfigData;
import org.weasis.pref.OriginPolicy;

/**
 * @author Richard S. Hall
 * @author Nicolas Roduit
 */
public class WeasisLauncher {

  private static final Logger LOGGER = LoggerFactory.getLogger(WeasisLauncher.class);

  public enum Type {
    DEFAULT,
    NATIVE
  }

  protected volatile boolean frameworkLoaded = false;

  protected String look = null;
  protected RemotePrefService remotePrefs;
  protected String localPrefsDir;
  protected volatile boolean closing = false;

  protected final Properties modulesi18n;
  protected final ConfigData configData;

  private final List<String> pendingCommands = new ArrayList<>();
  private volatile CommandManager commandManager; // NOSONAR only the reference is published
  // Completed on the event dispatch thread once the look and feel and the main frame are set
  private final CompletableFuture<Void> lookAndFeelSet = new CompletableFuture<>();

  public WeasisLauncher(ConfigData configData) {
    this.configData = Objects.requireNonNull(configData);
    this.modulesi18n = new Properties();
  }

  public final void launch(Type type) throws Exception {
    Map<String, String> serverProp = configData.getSystemProps();
    String cacheDir = serverProp.get(P_PLUGIN_DIR_PROP) + "-" + configData.getSourceID();
    // If there is a passed in the plugin cache directory, then
    // that overwrites anything in the config file.
    serverProp.put(P_PLUGIN_DIR_PROP, cacheDir);

    // Load local properties and clean if necessary the previous version
    WeasisLoader loader = loadProperties(serverProp, configData.getConfigOutput());
    WeasisMainFrame mainFrame = loader.getMainFrame();

    String minVersion = System.getProperty(ConfigData.P_WEASIS_MIN_NATIVE_VERSION);
    String fallback = System.getProperty(BootstrapContract.P_FALLBACK);
    String appName = System.getProperty(ConfigData.P_WEASIS_NAME);
    if (Utils.hasText(minVersion)) {
      askToContinueLocal(
          mainFrame, Messages.format("WeasisLauncher.update_min", appName, minVersion));
    } else if (Utils.hasText(fallback)) {
      askToContinueLocal(
          mainFrame, Messages.format("WeasisLauncher.bootstrap_fallback", appName, fallback));
    } else if (Utils.hasText(configData.getProperty(ConfigData.P_WEASIS_PACKAGE_REFUSED))) {
      askToContinueLocal(
          mainFrame,
          Messages.format(
              "WeasisLauncher.package_refused",
              appName,
              configData.getProperty(ConfigData.P_WEASIS_PACKAGE_REFUSED)));
    }

    Runtime.getRuntime().addShutdownHook(new Thread(this::shutdownHook));

    displayStartingAsciiIcon();

    int exitStatus = 0;
    try {
      if (closing) {
        return;
      }

      // Create PF4J Plugin Manager with the plugins directory path
      Path pluginsDir = Paths.get(cacheDir, ConfigData.F_PLUGIN_FOLDER);
      WeasisPluginManager pluginManager = configData.getPluginManager();
      pluginManager.addPluginCachePath(pluginsDir);
      // The plugin manager: the site policy read from the served configuration before any
      // plugin class loads, the user's drop-in folder as a second root judged by the gate
      PluginPolicy pluginPolicy =
          PluginPolicy.of(
              key -> configData.getConfigValue(key, null),
              Optional.ofNullable(configData.getConfigValue(ConfigData.P_WEASIS_CONFIG_DIR, null))
                  .map(Path::of)
                  .orElse(null));
      UserPluginRegistry registry =
          pluginPolicy.dropInDir() == null
              ? null
              : new UserPluginRegistry(pluginPolicy.dropInDir()).load();
      Map<String, String> lockedSet =
          pluginPolicy.lock() ? PluginGate.readLockedSet(pluginPolicy.lockedList()) : null;
      pluginManager.setGate(
          new PluginGate(
              pluginPolicy, pluginsDir, registry, CommandManager.API_VERSION, lockedSet));
      if (pluginPolicy.policy() != PluginPolicy.Policy.OFF
          && pluginPolicy.policy() != PluginPolicy.Policy.CORE_ONLY) {
        pluginManager.addUserRoot(pluginPolicy.dropInDir());
      }
      LOGGER.info(
          "Plugin policy {}{}, user plugins in {}",
          pluginPolicy.policy().key(),
          pluginPolicy.lock() ? " (locked set)" : "",
          pluginPolicy.dropInDir());

      loader.setPluginManager(serverProp, pluginManager, modulesi18n);
      loader.writeLabel(
          Messages.format("WeasisLauncher.starting", System.getProperty(ConfigData.P_WEASIS_NAME)));

      if (closing) {
        return;
      }

      // Shared libraries (e.g. weasis-core) were downloaded by AutoProcessor above. Publish them
      // through the common library classloader now, before plugins are loaded and started, so
      // plugin classloaders resolve org.weasis.core.* through their parent on the first launch
      // with a clean cache.
      pluginManager.loadCommonLibraries();

      // Load plugins
      pluginManager.loadPlugins();
      LOGGER.info("Loaded {} plugins", pluginManager.getPlugins().size());

      // Activators build components and read the theme: wait until the event dispatch thread has
      // set it, which it does while this thread loads the configuration and the plugins
      lookAndFeelSet.join();
      // Start plugins (instrumented: logs per-plugin *PERF* start times to rank slow activators)
      pluginManager.startPluginsTimed();
      LoadedPlugins manifest = pluginManager.manifest(Paths.get(cacheDir)).store();
      LoadedPlugins.install(manifest);
      manifest
          .plugins()
          .forEach(
              p ->
                  LOGGER.info(
                      "Plugin {}@{} source={} tier={} state={}{}",
                      p.id(),
                      p.version(),
                      p.source(),
                      p.tier().key(),
                      p.state(),
                      p.reason() == null ? "" : " (" + p.reason() + ")"));

      // End of splash screen
      loader.close();
      loader = null;

      String logActivation = serverProp.get("org.apache.sling.commons.log.file");
      if (Utils.hasText(logActivation)) {
        LOGGER.info("Logs can be read in {}", logActivation);
      }

      CommandManager commandManager = commandManager();
      executeCommands(commandManager, configData.getArguments(), configData.commandOrigin());

      // Log plugin states
      for (PluginWrapper plugin : pluginManager.getPlugins()) {
        LOGGER.debug(
            "Plugin: {} - {} - State: {}",
            plugin.getPluginId(),
            plugin.getDescriptor().getVersion(),
            plugin.getPluginState());
      }

      checkPluginUI(serverProp);

      List<String> deferred;
      synchronized (pendingCommands) {
        frameworkLoaded = true;
        // Keep the manager built above: commandManager() only caches once the framework is loaded,
        // so without this every remote command would build a second one.
        this.commandManager = commandManager;
        deferred = List.copyOf(pendingCommands);
        pendingCommands.clear();
      }
      if (!deferred.isEmpty()) {
        executeCommands(commandManager, deferred, CommandOrigin.URI);
      }
      BootstrapContract.signalReady();
      commandManager
          .eventBus()
          .publish(
              Event.of(WeasisEvents.READY)
                  .put("version", CommandManager.applicationVersion()) // NON-NLS
                  .put("apiVersion", CommandManager.API_VERSION) // NON-NLS
                  .put("profile", System.getProperty("weasis.profile"))); // NON-NLS

      showMessage(mainFrame, serverProp);

      if (closing) {
        return;
      }

      // Keep application running
      synchronized (this) {
        while (!closing) {
          wait();
        }
      }
      System.exit(0);
    } catch (Throwable ex) {
      if (ex instanceof InterruptedException) {
        Thread.currentThread().interrupt();
      }
      exitStatus = -1;
      LOGGER.error("Cannot start plugin framework.", ex);
      LOGGER.error("Weasis cache will be cleaned at next launch.");
      LOGGER.error("State of the plugins:");
      configData
          .getPluginManager()
          .getPlugins()
          .forEach(
              p ->
                  LOGGER.error(
                      " * {}-{} {}",
                      p.getPluginId(),
                      p.getDescriptor().getVersion(),
                      p.getPluginState()));
      resetPluginCache();
    } finally {
      Runtime.getRuntime().halt(exitStatus);
    }
  }

  /** The remote package cannot run on this installation: continue with the local one, or quit. */
  private static void askToContinueLocal(WeasisMainFrame mainFrame, String message)
      throws Exception {
    EventQueue.invokeAndWait(
        () -> {
          int response =
              JOptionPane.showOptionDialog(
                  mainFrame.getWindow(),
                  String.format(
                      "%s\n\n%s", // NON-NLS
                      message, Messages.getString("WeasisLauncher.continue_local")),
                  null,
                  JOptionPane.YES_NO_OPTION,
                  JOptionPane.ERROR_MESSAGE,
                  null,
                  null,
                  null);

          if (response != 0) {
            LOGGER.error("Do not continue the launch with the local version");
            System.exit(-1);
          }
        });
  }

  private void checkPluginUI(Map<String, String> serverProp) {
    String mainUI = serverProp.getOrDefault("weasis.main.ui", "").trim(); // NON-NLS
    if (Utils.hasText(mainUI)) {
      boolean uiStarted =
          configData.getPluginManager().getPlugins().stream()
              .anyMatch(
                  p -> p.getPluginId().equals(mainUI) && p.getPluginState() == PluginState.STARTED);
      if (!uiStarted) {
        throw new IllegalStateException("Main User Interface plugin cannot be started");
      }
    }
  }

  private static void displayStartingAsciiIcon() {
    String asciiArt =
"""

Starting PF4J Plugins...

        __        __             _    \s
        \\ \\      / /__  __ _ ___(_)___\s
         \\ \\ /\\ / / _ \\/ _` / __| / __|
          \\ V  V /  __/ (_| \\__ \\ \\__ \\
           \\_/\\_/ \\___|\\__,_|___/_|___/

                     """;
    LOGGER.info("\u001B[32m{}\u001B[0m", asciiArt);
  }

  // Run the commands now if the framework is ready, otherwise queue them until it is loaded. Used
  // by the macOS Apple "open file/URI" events, which can arrive while the plugin framework is still
  // starting (e.g. cold start from a Finder file association), before the dicom:get command exists.
  // The command manager is resolved only once the framework is loaded: before that the plugin
  // manager does not exist and building one throws, which the event thread swallowed, so the
  // event was lost instead of queued.
  protected void executeCommandsWhenLoaded(List<String> commandList) {
    synchronized (pendingCommands) {
      if (!frameworkLoaded) {
        pendingCommands.addAll(commandList);
        return;
      }
    }
    executeCommands(commandManager(), commandList, CommandOrigin.URI);
  }

  /** The commands queued until the framework is loaded. */
  List<String> pendingCommands() {
    synchronized (pendingCommands) {
      return List.copyOf(pendingCommands);
    }
  }

  /**
   * Execute commands through the command manager
   *
   * @param commands list of command strings
   */
  public void executeCommands(CommandManager commandManager, List<String> commands) {
    executeCommands(commandManager, commands, CommandOrigin.LAUNCH_ARGS);
  }

  public void executeCommands(
      CommandManager commandManager, List<String> commands, CommandOrigin origin) {
    if (commandManager == null || commands == null || commands.isEmpty()) {
      return;
    }

    try {
      commandManager.executeCommands(commands, origin);
    } catch (Exception e) {
      LOGGER.error("Error executing commands", e);
    }
  }

  /** The command manager, cached once the plugin framework is loaded. */
  protected CommandManager commandManager() {
    CommandManager manager = commandManager;
    if (manager == null) {
      manager =
          new CommandManager(
              configData.getPluginManager(),
              CommandPolicy.fromConfiguration(configData.getLoadedConfigFiles()));
      if (frameworkLoaded) {
        commandManager = manager;
      }
    }
    return manager;
  }

  private static void resetPluginCache() {
    // Set flag to clean cache at next launch
    Path sourceIdProps =
        Path.of(
            System.getProperty(P_WEASIS_PATH, ""),
            System.getProperty(P_WEASIS_SOURCE_ID) + ".properties"); // NON-NLS
    Properties localSourceProp = new Properties();
    FileUtil.loadProperties(sourceIdProps, localSourceProp);
    localSourceProp.setProperty(ConfigData.P_WEASIS_CLEAN_CACHE, Boolean.TRUE.toString());
    FileUtil.storeProperties(sourceIdProps, localSourceProp, null);
  }

  private void showMessage(final WeasisMainFrame mainFrame, Map<String, String> serverProp) {
    String versionOld = serverProp.get("prev." + P_WEASIS_VERSION); // NON-NLS
    String versionNew = serverProp.getOrDefault(P_WEASIS_VERSION, "0.0.0");
    if (org.weasis.core.api.command.DialogRegistry.isUnattended()) {
      // Nobody is at the screen: the disclaimer and the release notes are written for a person,
      // and a disclaimer left unanswered would have to be taken as refused
      if (versionOld == null
          && Utils.emptyToTrue(
              serverProp.get("prev." + ConfigData.P_WEASIS_SHOW_DISCLAIMER)) // NON-NLS
          && !Utils.emptyToFalse(serverProp.get(ConfigData.P_WEASIS_ACCEPT_DISCLAIMER))) {
        LOGGER.warn(
            "Unattended instance, the disclaimer of the first start is not shown: {}",
            Messages.format("WeasisLauncher.msg", System.getProperty(ConfigData.P_WEASIS_NAME))
                .replaceAll("<[^>]*>", " ") // NON-NLS
                .replaceAll("\\s+", " ") // NON-NLS
                .strip());
      }
      return;
    }
    // First time launch
    if (versionOld == null) {
      String val = serverProp.get("prev." + ConfigData.P_WEASIS_SHOW_DISCLAIMER); // NON-NLS
      String accept = serverProp.get(ConfigData.P_WEASIS_ACCEPT_DISCLAIMER);
      if (Utils.emptyToTrue(val) && !Utils.emptyToFalse(accept)) {

        EventQueue.invokeLater(
            () -> {
              Object[] options = {
                Messages.getString("WeasisLauncher.ok"), Messages.getString("WeasisLauncher.no")
              };

              String appName = System.getProperty(ConfigData.P_WEASIS_NAME);
              int response =
                  JOptionPane.showOptionDialog(
                      mainFrame.getWindow(),
                      Messages.format("WeasisLauncher.msg", appName),
                      Messages.format("WeasisLauncher.first", appName),
                      JOptionPane.YES_NO_OPTION,
                      JOptionPane.WARNING_MESSAGE,
                      null,
                      options,
                      null);

              if (response == 0) {
                // Write "false" in weasis.properties. It can be useful when preferences are stored
                // remotely. The user will accept the disclaimer only once.
                System.setProperty(ConfigData.P_WEASIS_ACCEPT_DISCLAIMER, Boolean.TRUE.toString());
              } else {
                Path path =
                    Path.of(
                        System.getProperty(P_WEASIS_PATH, ""),
                        System.getProperty(P_WEASIS_SOURCE_ID) + ".properties");
                // delete the properties file to ask again
                FileUtil.delete(path);
                LOGGER.error("Refusing the disclaimer");
                System.exit(-1);
              }
            });
      }
    } else if (versionNew != null && !versionNew.equals(versionOld)) {
      String val = serverProp.get("prev." + ConfigData.P_WEASIS_SHOW_RELEASE); // NON-NLS
      if (Utils.emptyToTrue(val)) {
        try {
          Semver vOld = new Semver(versionOld);
          Semver vNew = new Semver(versionNew);
          if (vNew.isGreaterThan(vOld)) {
            String lastTag = serverProp.get(ConfigData.P_WEASIS_VERSION_RELEASE);
            if (lastTag != null) {
              vOld = new Semver(lastTag);
              if (vNew.isLowerThanOrEqualTo(vOld)) {
                // Message has been already displayed once.
                return;
              }
            }
            System.setProperty(ConfigData.P_WEASIS_VERSION_RELEASE, vNew.toString());
          }
        } catch (Exception e2) {
          LOGGER.error("Cannot read version", e2);
          return;
        }
        final String releaseNotesUrl = serverProp.get("weasis.releasenotes"); // NON-NLS
        final StringBuilder message = new StringBuilder("<P>"); // NON-NLS
        message.append(
            Messages.format(
                "WeasisLauncher.change.version",
                System.getProperty(ConfigData.P_WEASIS_NAME),
                versionOld,
                versionNew));

        EventQueue.invokeLater(
            () -> {
              JTextPane jTextPane1 = new JTextPane();
              jTextPane1.setBorder(new EmptyBorder(5, 5, 15, 5));
              jTextPane1.setContentType("text/html");
              jTextPane1.setEditable(false);
              jTextPane1.addHyperlinkListener(
                  e -> {
                    JTextPane pane = (JTextPane) e.getSource();
                    if (e.getEventType() == HyperlinkEvent.EventType.ENTERED) {
                      pane.setToolTipText(e.getDescription());
                    } else if (e.getEventType() == HyperlinkEvent.EventType.EXITED) {
                      pane.setToolTipText(null);
                    } else if (e.getEventType() == HyperlinkEvent.EventType.ACTIVATED) {
                      Utils.openInDefaultBrowser(e.getURL());
                    }
                  });

              message.append("<BR>");
              String rn = Messages.getString("WeasisLauncher.release"); // NON-NLS
              message.append(
                  String.format(
                      "<a href=\"%s", // NON-NLS
                      releaseNotesUrl));
              message.append("\">"); // NON-NLS
              message.append(rn);
              message.append("</a>"); // NON-NLS
              message.append("</P>"); // NON-NLS
              jTextPane1.setText(message.toString());
              JOptionPane.showMessageDialog(
                  mainFrame.getWindow(),
                  jTextPane1,
                  Messages.getString("WeasisLauncher.News"),
                  JOptionPane.INFORMATION_MESSAGE);
            });
      }
    }
  }

  /** Derived from the Apache Felix project (Main.java), kept for attribution. */
  public static void readProperties(URI propURI, Properties props) {
    try (InputStream is = FileUtil.getAdaptedConnection(propURI.toURL(), false).getInputStream()) {
      props.load(is);
    } catch (Exception ex) {
      LOGGER.error("Cannot read properties file: {}", propURI, ex);
    }
  }

  /**
   * Tells whether the windows get the FlatLaf title bar on Linux, which holds the menu bar.
   *
   * <p>The system title bar is kept when the FlatLaf native library is missing, as moving and
   * resizing would not go through the window manager (no snapping, no window menu). With the
   * Wayland toolkit FlatLaf itself keeps the system title bar. The property {@code
   * weasis.linux.windows.decoration=false}, from the system or the server configuration, forces the
   * system title bar.
   */
  private static boolean useLinuxWindowDecorations(Map<String, String> serverProp) {
    String key = "weasis.linux.windows.decoration";
    String forced = System.getProperty(key, serverProp.get(key));
    if (forced != null && !Utils.emptyToFalse(forced)) {
      return false;
    }
    try {
      return !GraphicsEnvironment.isHeadless() && FlatNativeLinuxLibrary.isLoaded();
    } catch (LinkageError | RuntimeException e) {
      LOGGER.warn("Cannot check the FlatLaf native library, keeping the system title bar", e);
      return false;
    }
  }

  private static String getGeneralProperty(
      String key,
      String defaultValue,
      Map<String, String> serverProp,
      Properties localProp,
      boolean storeInLocalPref,
      boolean serviceProperty) {
    String value = localProp.getProperty(key, null);
    String defaultVal = System.getProperty(key, null);
    if (defaultVal == null) {
      defaultVal = serverProp.getOrDefault(key, defaultValue);
    }

    if (value == null) {
      value = defaultVal;
      if (storeInLocalPref && value != null) {
        // When first launch, set property that can be written later
        localProp.setProperty(key, value);
      }
    }
    if (serviceProperty) {
      serverProp.put(key, value);
      serverProp.put("def." + key, defaultVal); // NON-NLS
    }
    LOGGER.info("Config of {} = {}", key, value);
    return value;
  }

  public WeasisLoader loadProperties(Map<String, String> serverProp, StringBuilder conf) {
    String dir = configData.getProperty(P_WEASIS_PATH);
    String configDir = configData.getProperty(ConfigData.P_WEASIS_CONFIG_DIR, dir);
    String profileName = configData.getProperty(ConfigData.P_WEASIS_PROFILE, "default"); // NON-NLS
    String user = configData.getProperty(ConfigData.P_WEASIS_USER);

    // If proxy configuration, activate it
    configData.applyProxy(
        Path.of(configDir, "machine", "settings", "weasis-core.json"), // NON-NLS
        dir + File.separator + "data" + File.separator + "weasis-core"); // NON-NLS

    String bufDir =
        configDir
            + File.separator
            + "preferences" // NON-NLS
            + File.separator
            + user
            + File.separator
            + profileName;
    File prefDir = new File(bufDir);
    try {
      prefDir.mkdirs();
    } catch (Exception e) {
      prefDir = new File(dir);
      LOGGER.error("Cannot create preferences folders", e);
    }
    localPrefsDir = prefDir.getPath();
    serverProp.put("weasis.pref.dir", prefDir.getPath());

    Properties currentProps = new Properties();
    FileUtil.loadProperties(Path.of(prefDir.getPath(), ConfigData.APP_PROPERTY_FILE), currentProps);
    removeKeys(currentProps, ConfigData::isFrameworkKey, "local preferences"); // NON-NLS
    currentProps
        .stringPropertyNames()
        .forEach(key -> serverProp.put("wp.init." + key, currentProps.getProperty(key))); // NON-NLS

    String remotePrefURL = configData.getProperty(ConfigData.P_WEASIS_PREFS_URL);
    if (Utils.hasText(remotePrefURL)
        && OriginPolicy.get().allows(remotePrefURL, "preferences service")) { // NON-NLS
      String storeLocalSession = "weasis.pref.store.local.session";
      String defaultVal = configData.getProperty(storeLocalSession, null);
      if (defaultVal == null) {
        defaultVal = serverProp.getOrDefault(storeLocalSession, Boolean.FALSE.toString());
      }
      serverProp.put(storeLocalSession, defaultVal);
      try {
        remotePrefs = new RemotePrefService(remotePrefURL, serverProp, user, profileName);
        Properties remote = remotePrefs.readLauncherPref(null);
        removeKeys(remote, ConfigData::isLauncherOwned, "remote preferences"); // NON-NLS
        currentProps.putAll(remote); // merge remote to local
        if (remote.size() < currentProps.size()) {
          // Force to have difference for saving preferences
          serverProp.put("wp.init.diff.remote.pref", Boolean.TRUE.toString()); // NON-NLS
        }
      } catch (Exception e) {
        LOGGER.error("Cannot read Launcher preference for user: {}", user, e);
      }
    }

    // General Preferences priority order:
    // 1) Last value (does not exist for the first launch of Weasis in an operating system session).
    // 2) Java System property
    // 3) Property defined in base.json or in other JSON files (profile)
    // 4) default value
    final String lang =
        getGeneralProperty(
            "locale.lang.code", "en", serverProp, currentProps, true, false); // NON-NLS
    getGeneralProperty(
        "locale.format.code", "system", serverProp, currentProps, true, false); // NON-NLS

    // Set value back to the system properties used by the logging configuration
    getGeneralProperty(
        "org.apache.sling.commons.log.level", "INFO", serverProp, currentProps, true, true);
    // Empty string make the file log writer disable
    String logActivation =
        getGeneralProperty(
            "org.apache.sling.commons.log.file.activate",
            Boolean.FALSE.toString(),
            serverProp,
            currentProps,
            true,
            true);
    if (Utils.emptyToFalse(logActivation)) {
      String logDir = configData.getProperty(ConfigData.P_WEASIS_LOG_DIR, dir);
      String logFile = logDir + File.separator + "log" + File.separator + "default.log"; // NON-NLS
      serverProp.put("org.apache.sling.commons.log.file", logFile);
      currentProps.remove("org.apache.sling.commons.log.file");
    }

    getGeneralProperty(
        "org.apache.sling.commons.log.file.number", "20", serverProp, currentProps, true, true);
    getGeneralProperty(
        "org.apache.sling.commons.log.file.size",
        "10MB", // NON-NLS
        serverProp,
        currentProps,
        true,
        true);
    getGeneralProperty(
        "org.apache.sling.commons.log.stack.limit", "3", serverProp, currentProps, true, true);
    getGeneralProperty(
        "org.apache.sling.commons.log.pattern",
        "%d{dd.MM.yyyy HH:mm:ss.SSS} *%-5level* [%thread] %logger{36}: %msg%ex{3}%n", // NON-NLS
        serverProp,
        currentProps,
        false,
        true);

    loadI18nModules();

    Locale locale = textToLocale(lang);
    // JVM Locale
    Locale.setDefault(locale);
    // LookAndFeel Locale
    UIManager.getDefaults().setDefaultLocale(locale);
    // For new components
    JComponent.setDefaultLocale(locale);
    // Right to left for Arabic, Persian, Hebrew, Urdu..., before the first window (the splash)
    String orientation =
        getGeneralProperty(
            UiOrientation.PREFERENCE, UiOrientation.AUTO, serverProp, currentProps, true, false);
    UiOrientation.install(UiOrientation.resolve(locale, orientation));

    if (Locale.ENGLISH.getLanguage().equals(locale.getLanguage())
        || PseudoLocale.isPseudo(locale)) {
      // English and the pseudo-locales en-XA and ar-XB need no translation package
      modulesi18n.clear();
    } else {
      // The launcher strings and the Swing dialogs, before the first window is displayed
      String cacheDir = serverProp.get(P_PLUGIN_DIR_PROP);
      Translations.loadLauncher(cacheDir == null ? null : Path.of(cacheDir), modulesi18n);
    }

    String nativeLook;
    String sysSpec = System.getProperty(ConfigData.P_NATIVE_LIB_SPEC, "unknown"); // NON-NLS
    int index = sysSpec.indexOf('-');
    if (index > 0) {
      nativeLook = "weasis.theme." + sysSpec.substring(0, index); // NON-NLS
      look = System.getProperty(nativeLook, null);
      if (look == null) {
        look = serverProp.get(nativeLook);
      }
    }
    if (look == null) {
      look = System.getProperty(P_WEASIS_LOOK, null);
      if (look == null) {
        look = serverProp.get(P_WEASIS_LOOK);
      }
    }
    String localLook = currentProps.getProperty(P_WEASIS_LOOK, null);
    // If look is in local preferences, use it
    if (localLook != null) {
      look = localLook;
    }
    final LookAndFeels lookAndFeels = new LookAndFeels();
    final ReadableLookAndFeelInfo lookAndFeelInfo =
        lookAndFeels.getAvailableLookAndFeel(look, profileName);

    if (SystemInfo.isLinux) {
      if (useLinuxWindowDecorations(serverProp)) {
        // The menu bar goes into the title bar, as on Windows
        JFrame.setDefaultLookAndFeelDecorated(true);
        JDialog.setDefaultLookAndFeelDecorated(true);
      }
    } else if (SystemInfo.isMacOS) {
      // Enable screen menu bar - MUST BE initialized before UI components
      System.setProperty("apple.laf.useScreenMenuBar", "true");
      System.setProperty(
          "apple.awt.application.name", System.getProperty(ConfigData.P_WEASIS_NAME));
      System.setProperty(
          "apple.awt.application.appearance",
          lookAndFeelInfo.isDark() ? "NSAppearanceNameDarkAqua" : "NSAppearanceNameAqua");
    }

    UIManager.setInstalledLookAndFeels(
        lookAndFeels.getLookAndFeels().toArray(new LookAndFeelInfo[0]));

    final String scaleFactor =
        getGeneralProperty(
            FlatSystemProperties.UI_SCALE, null, serverProp, currentProps, true, false);
    if (scaleFactor != null) {
      System.setProperty(FlatSystemProperties.UI_SCALE, scaleFactor);
    }

    final String useSystemFileChooser =
        getGeneralProperty(
            "weasis.use.system.file.chooser", null, serverProp, currentProps, true, false);
    if (useSystemFileChooser != null) {
      System.setProperty(FlatSystemProperties.USE_SYSTEM_FILE_CHOOSER, useSystemFileChooser);
    }

    // Init handler for open URI and open file events (after setting the locale for Toolkit init)
    // The desktop integration is missing where its libraries are (GTK on Linux: a container, a
    // minimal session); the application then starts without these handlers
    if (Desktop.isDesktopSupported()) {
      Desktop desktopApp = Desktop.getDesktop();
      if (desktopApp.isSupported(Action.APP_OPEN_URI)) {
        long time = System.currentTimeMillis();
        boolean noArgs = configData.getArguments().isEmpty();
        desktopApp.setOpenURIHandler(e -> handleOpenURI(e, time, noArgs, this));
      }
      if (desktopApp.isSupported(Action.APP_OPEN_FILE)) {
        desktopApp.setOpenFileHandler(e -> handleOpenFile(e, this));
      }
    }

    /*
     * Build a Frame
     *
     * This will ensure the popup message or other dialogs to have frame parent. When the parent is
     *  null the dialog can be hidden under the main frame
     */
    final WeasisMainFrame mainFrame = new WeasisMainFrame();

    // Set on the event dispatch thread without waiting: the loading window and every later Swing
    // task are queued after it, and the plugins start once it is done (lookAndFeelSet)
    look = lookAndFeels.className(lookAndFeelInfo);
    EventQueue.invokeLater(
        () -> {
          try {
            lookAndFeels.setLookAndFeel(lookAndFeelInfo);
            mainFrame.setConfigData(configData);
            // Build a JFrame which will be used later in base.ui module
            ObjectName objectName2 = new ObjectName("weasis:name=MainWindow"); // NON-NLS
            mainFrame.setRootPaneContainer(new JFrame());
            ManagementFactory.getPlatformMBeanServer().registerMBean(mainFrame, objectName2);
          } catch (Exception e) {
            LOGGER.error("Cannot register the main frame", e);
          } finally {
            lookAndFeelSet.complete(null);
          }
        });
    currentProps.put(P_WEASIS_LOOK, look);

    Path sourceIDProps =
        Path.of(dir, configData.getProperty(P_WEASIS_SOURCE_ID) + ".properties"); // NON-NLS
    Properties localSourceProp = new Properties();
    FileUtil.loadProperties(sourceIDProps, localSourceProp);

    final String versionOld = localSourceProp.getProperty(P_WEASIS_VERSION);
    if (Utils.hasText(versionOld)) {
      serverProp.put("prev." + P_WEASIS_VERSION, versionOld); // NON-NLS
    }
    final String versionNew = serverProp.getOrDefault(P_WEASIS_VERSION, "0.0.0"); // NON-NLS
    String cleanCacheAfterCrash = localSourceProp.getProperty(ConfigData.P_WEASIS_CLEAN_CACHE);

    boolean update = false;
    // Loads the resource files
    String defaultResources = "/resources.zip"; // NON-NLS
    boolean mavenRepo = Utils.hasText(System.getProperty("maven.localRepository", null));
    String resPath = configData.getProperty(P_WEASIS_RESOURCES_URL, null);
    if (!Utils.hasText(resPath)) {
      resPath = serverProp.getOrDefault(P_WEASIS_RESOURCES_URL, null);
      if (!mavenRepo && !Utils.hasText(resPath)) {
        String cdb = configData.getProperty(P_WEASIS_CODEBASE_URL, null);
        // Don't try to guess remote URL from pure local distribution
        if (Utils.hasText(cdb) && !cdb.startsWith("file:")) { // NON-NLS
          resPath = cdb + defaultResources;
        }
      }
    }
    Path cacheDir = null;
    try {
      if (isZipResource(resPath) && OriginPolicy.get().allows(resPath, "resources")) { // NON-NLS
        cacheDir =
            Path.of(
                dir
                    + File.separator
                    + "data"
                    + File.separator
                    + System.getProperty(P_WEASIS_SOURCE_ID),
                F_RESOURCES);
        String date =
            FileUtil.writeResources(
                resPath, cacheDir, localSourceProp.getProperty(P_WEASIS_RES_DATE));
        if (date != null) {
          update = true;
          localSourceProp.put(P_WEASIS_RES_DATE, date);
        }
      }
    } catch (Exception e) {
      cacheDir = null;
      LOGGER.error("Loads the resource folder", e);
    }

    if (cacheDir == null) {
      if (mavenRepo) {
        // In Development mode
        File f = new File(System.getProperty("user.dir"));
        cacheDir = Path.of(f.getParent(), "weasis-distributions" + File.separator + F_RESOURCES);
      } else {
        String cdbl = configData.getProperty(P_WEASIS_CODEBASE_LOCAL);
        cacheDir = Path.of(cdbl, F_RESOURCES);
      }
    }
    serverProp.put("weasis.resources.path", cacheDir.toString());

    // Splash screen that shows plugins loading
    final WeasisLoader loader = new WeasisLoader(cacheDir, mainFrame);
    // Display splash screen
    loader.open();

    if (versionNew != null) {
      localSourceProp.put(P_WEASIS_VERSION, versionNew);
      if (versionOld == null || !versionOld.equals(versionNew)) {
        update = true;
      }
    }
    String showDisclaimer =
        getGeneralProperty(
            ConfigData.P_WEASIS_SHOW_DISCLAIMER,
            Boolean.TRUE.toString(),
            serverProp,
            currentProps,
            false,
            false);
    if (Utils.hasText(showDisclaimer)) {
      serverProp.put("prev." + ConfigData.P_WEASIS_SHOW_DISCLAIMER, showDisclaimer); // NON-NLS
    }
    String showRelease =
        getGeneralProperty(
            ConfigData.P_WEASIS_SHOW_RELEASE,
            Boolean.TRUE.toString(),
            serverProp,
            currentProps,
            false,
            false);
    if (Utils.hasText(showRelease)) {
      serverProp.put("prev." + ConfigData.P_WEASIS_SHOW_RELEASE, showRelease); // NON-NLS
    }

    // Clean cache if Weasis has crashed during the previous launch
    boolean cleanCache = Boolean.parseBoolean(serverProp.get("weasis.clean.previous.version"));
    if (Boolean.TRUE.toString().equals(cleanCacheAfterCrash)) {
      serverProp.put(
          AutoProcessor.PLUGIN_STORAGE_CLEAN, AutoProcessor.PLUGIN_STORAGE_CLEAN_ONFIRSTINIT);
      localSourceProp.remove(ConfigData.P_WEASIS_CLEAN_CACHE);
      update = true;
      LOGGER.info("Clean plugin cache because Weasis has crashed during the previous launch");
    }
    // Clean cache when version has changed
    else if (cleanCache && versionNew != null && !versionNew.equals(versionOld)) {
      LOGGER.info("Clean previous Weasis version: {}", versionOld);
      serverProp.put(
          AutoProcessor.PLUGIN_STORAGE_CLEAN, AutoProcessor.PLUGIN_STORAGE_CLEAN_ONFIRSTINIT);
      LOGGER.info("Clean plugin cache because the version has changed");
    }

    if (update) {
      FileUtil.storeProperties(sourceIDProps, localSourceProp, null);
      // Reset message when deploying a new release
      currentProps.setProperty("weasis.show.update.next.release", Boolean.TRUE.toString());
    }

    // Transmit weasis.properties
    ConfigData.transmitPreferences(currentProps, serverProp);

    String pevConf = conf.toString();
    conf.setLength(0);
    conf.append("\n***** Configuration *****"); // NON-NLS
    conf.append("\n  Last running version = "); // NON-NLS
    conf.append(versionOld);
    conf.append("\n  Current version = "); // NON-NLS
    conf.append(versionNew);
    conf.append("\n  Application name = "); // NON-NLS
    conf.append(configData.getProperty(ConfigData.P_WEASIS_NAME));
    conf.append("\n  Application Source ID = "); // NON-NLS
    conf.append(System.getProperty(P_WEASIS_SOURCE_ID));
    conf.append("\n  Application Profile = "); // NON-NLS
    conf.append(profileName);
    conf.append(pevConf);
    conf.append("\n  User = "); // NON-NLS
    conf.append(System.getProperty(ConfigData.P_WEASIS_USER, "user")); // NON-NLS
    conf.append("\n  User home directory = "); // NON-NLS
    conf.append(dir);
    conf.append("\n  Resources path = "); // NON-NLS
    conf.append(cacheDir);
    conf.append("\n  Preferences directory = "); // NON-NLS
    conf.append(prefDir.getPath());
    conf.append("\n  Look and Feel = "); // NON-NLS
    conf.append(look);
    String i18nPath = System.getProperty(P_WEASIS_I18N);
    if (Utils.hasText(i18nPath)) {
      conf.append("\n  Languages path = "); // NON-NLS
      conf.append(i18nPath);
    }
    conf.append("\n  Languages available = "); // NON-NLS
    conf.append(System.getProperty("weasis.languages", "en")); // NON-NLS
    conf.append("\n  Native specs = "); // NON-NLS
    conf.append(System.getProperty(ConfigData.P_NATIVE_LIB_SPEC));
    conf.append("\n  HTTP user agent = "); // NON-NLS
    conf.append(System.getProperty("http.agent")); // NON-NLS
    conf.append("\n  Operating system = "); // NON-NLS
    conf.append(System.getProperty(ConfigData.P_OS_NAME));
    conf.append(' ');
    conf.append(System.getProperty("os.version"));
    conf.append(' ');
    conf.append(System.getProperty("os.arch"));
    conf.append("\n  Java vendor = "); // NON-NLS
    conf.append(System.getProperty("java.vendor"));
    conf.append("\n  Java version = "); // NON-NLS
    conf.append(System.getProperty("java.version")); // NON-NLS
    conf.append("\n  Java Path = "); // NON-NLS
    conf.append(System.getProperty("java.home")); // NON-NLS
    conf.append("\n  Java max memory (less survivor space) = "); // NON-NLS
    conf.append(FileUtil.humanReadableByte(Runtime.getRuntime().maxMemory(), false));

    conf.append("\n***** End of Configuration *****"); // NON-NLS
    LOGGER.info(conf.toString());
    return loader;
  }

  private static boolean isZipResource(String path) {
    if (Utils.hasText(path) && path.endsWith(".zip")) {
      if (path.startsWith("file:")) { // NON-NLS
        try {
          URLConnection connection = new URL(path).openConnection();
          return connection.getContentLength() > 0;
        } catch (IOException e) {
          // Do nothing
        }
      } else {
        return true;
      }
    }
    return false;
  }

  /** Drops the preferences that belong to the launcher. */
  static void removeKeys(
      Properties props, java.util.function.Predicate<String> launcherOwned, String source) {
    for (String key : props.stringPropertyNames()) {
      if (launcherOwned.test(key)) {
        props.remove(key);
        LOGGER.warn("Ignore the {} key {}: it belongs to the launcher", source, key);
      }
    }
  }

  private void loadI18nModules() {
    try {
      String cdbl = configData.getProperty(P_WEASIS_CODEBASE_LOCAL);
      String path = configData.getProperty(P_WEASIS_I18N, null);
      if (Utils.hasText(path)) {
        path +=
            path.endsWith("/") ? "buildNumber.properties" : "/buildNumber.properties"; // NON-NLS
        if (OriginPolicy.get().allows(path, "translations")) { // NON-NLS
          WeasisLauncher.readProperties(new URI(path), modulesi18n);
        }
      } else if (cdbl == null) {
        String cdb = configData.getProperty(P_WEASIS_CODEBASE_URL, null);
        if (Utils.hasText(cdb) && OriginPolicy.get().allows(cdb, "translations")) { // NON-NLS
          path = cdb.substring(0, cdb.lastIndexOf('/')) + "/weasis-i18n"; // NON-NLS
          WeasisLauncher.readProperties(
              new URI(path + "/buildNumber.properties"), modulesi18n); // NON-NLS
          if (!modulesi18n.isEmpty()) {
            System.setProperty(P_WEASIS_I18N, path);
          }
        }
      }

      // Try to find the native installation
      if (modulesi18n.isEmpty()) {
        if (cdbl == null) {
          cdbl = ConfigData.findLocalCodebase().getPath();
        }
        File file =
            new File(cdbl, "bundle-i18n" + File.separator + "buildNumber.properties"); // NON-NLS
        if (file.canRead()) {
          WeasisLauncher.readProperties(file.toURI(), modulesi18n);
          if (!modulesi18n.isEmpty()) {
            System.setProperty(P_WEASIS_I18N, file.getParentFile().toURI().toString());
          }
        }
      }

      if (!modulesi18n.isEmpty()) {
        System.setProperty("weasis.languages", modulesi18n.getProperty("languages", "")); // NON-NLS
        System.setProperty(
            "weasis.languages.percentage", modulesi18n.getProperty("percentages", "")); // NON-NLS
      }
    } catch (Exception e) {
      LOGGER.error("Cannot load translation modules", e);
    }
  }

  static class HaltTask extends TimerTask {
    @Override
    public void run() {
      LOGGER.info("Force to close the application");
      Runtime.getRuntime().halt(1);
    }
  }

  /**
   * Returns the <code>Locale</code> value according the IETF BCP 47 language tag or the suffix of
   * the i18n jars. Null or empty string will return the ENGLISH <code>Locale</code>. The value
   * "system" returns the system default <code>Locale</code>.
   *
   * @return the <code>Locale</code> value
   */
  public static Locale textToLocale(String value) {
    if (!Utils.hasText(value)) {
      return Locale.ENGLISH;
    }

    if (!"system".equals(value)) { // NON-NLS
      return Locale.forLanguageTag(value.replace("_", "-"));
    }
    return Locale.getDefault();
  }

  private static void handleOpenURI(
      OpenURIEvent e, long time, boolean noArgs, WeasisLauncher instance) {
    String uri = e.getURI().toString();
    LOGGER.info("Get URI event from OS. URI: {}", uri);
    int index = Utils.getWeasisProtocolIndex(uri);
    if (index < 0) {
      Utils.toLoadCommand(uri)
          .ifPresent(command -> instance.executeCommandsWhenLoaded(List.of(command)));
    } else {
      boolean sameInstance = System.currentTimeMillis() - time < 3000;
      String[] args = getArgsForURI(uri);
      Thread.ofVirtual().start(() -> launchProcess(args, sameInstance, noArgs, instance));
    }
  }

  private static String[] getArgsForURI(String uri) {
    if (SystemInfo.isMacOS) {
      // This bundle by its path: by bundle id, LaunchServices would pick the registered Weasis,
      // which can be another installation sharing the id (a 4.x next to the 5.0 preview).
      Optional<Path> bundle =
          appBundle(
              System.getProperty("jpackage.app-path"), // NON-NLS
              System.getProperty(BootstrapContract.P_APPDIR));
      return macOpenArgs(bundle, uri);
    } else if (SystemInfo.isWindows) {
      return windowsRelaunchArgs(uri);
    } else {
      return new String[] {"xdg-open", uri}; // NON-NLS
    }
  }

  /**
   * Relaunches Weasis for a {@code weasis://} URI on Windows by running the native launcher
   * directly with the URI as one argument. Never through {@code cmd /c start}: {@code cmd.exe}
   * re-parses {@code & | ^ " < >} even inside quotes, so a crafted URI could break out of the
   * {@code start} command and run arbitrary commands. jpackage sets {@code jpackage.app-path} to
   * the launcher executable of the installed image.
   *
   * @return the process arguments, or an empty array when the launcher path is unknown (a
   *     development run): the caller then keeps the current instance instead of using a shell
   */
  static String[] windowsRelaunchArgs(String uri) {
    String appPath = System.getProperty("jpackage.app-path"); // NON-NLS
    if (appPath == null || appPath.isBlank()) {
      LOGGER.warn("Cannot relaunch Weasis for the URI without the native launcher path: {}", uri);
      return new String[0];
    }
    return new String[] {appPath, uri};
  }

  /** The {@code open} command starting a new instance of the bundle (or of the bundle id). */
  static String[] macOpenArgs(Optional<Path> bundle, String uri) {
    return bundle
        .map(b -> new String[] {"open", "-n", "-a", b.toString(), "--args", uri}) // NON-NLS
        .orElseGet(
            () ->
                new String[] {
                  "open", "-n", "-b", "org.weasis.launcher", "--args", uri // NON-NLS
                });
  }

  /**
   * The {@code .app} directory holding one of these paths (the native launcher, {@code
   * jpackage.app-path}, or the application directory of the image); empty outside a bundle, as in a
   * development launch.
   */
  static Optional<Path> appBundle(String... paths) {
    for (String p : paths) {
      if (p == null || p.isBlank()) {
        continue;
      }
      for (Path d = Path.of(p).toAbsolutePath().normalize(); d != null; d = d.getParent()) {
        Path name = d.getFileName();
        if (name != null && name.toString().endsWith(".app")) { // NON-NLS
          return Optional.of(d);
        }
      }
    }
    return Optional.empty();
  }

  private static void launchProcess(
      String[] args, boolean sameInstance, boolean noArgs, WeasisLauncher instance) {
    if (args == null || args.length == 0) {
      return;
    }
    try {
      ProcessBuilder pb = new ProcessBuilder(args);
      // Do not leak JVM options of this process into a URI-triggered secondary instance
      pb.environment().remove("JAVA_TOOL_OPTIONS");
      pb.start().waitFor(15, TimeUnit.SECONDS);
      if (sameInstance && noArgs) {
        LOGGER.info("Configuration with URI is different, restart Weasis with new configuration");
        instance.shutdownHook();
      }
    } catch (Exception ex) {
      LOGGER.error("Cannot start Weasis from URI", ex);
      if (ex instanceof InterruptedException) {
        Thread.currentThread().interrupt();
      }
    }
  }

  private static void handleOpenFile(OpenFilesEvent e, WeasisLauncher instance) {
    List<String> files = new ArrayList<>();
    for (File f : e.getFiles()) {
      Utils.toLoadCommand(f.getPath()).ifPresent(files::add);
    }
    LOGGER.info("Get open file event from OS. Files: {}", files);
    instance.executeCommandsWhenLoaded(files);
  }

  protected void shutdownHook() {
    closing = true;
    LOGGER.info("Stop the plugin framework and clean files before closing");
    EventBus.global().publish(Event.of(WeasisEvents.SHUTDOWN));
    try {
      PluginManager pluginManager = configData.getPluginManager();
      pluginManager.stopPlugins();
      // Do not unload the plugins: closing their class loaders while the other JVM shutdown hooks
      // are still running breaks the ones that need to load classes to release native resources
      // (the 3D viewer tearing down its OpenGL context). The JVM is exiting, so there is nothing to
      // reclaim.

      // Wake up main thread
      synchronized (this) {
        notifyAll();
      }
    } catch (Exception ex) {
      LOGGER.error("Error stopping framework", ex);
    } finally {
      cleanImageCache();
      stopSingletonServer();
      cleanOldFolders();

      // If System.exit() hangs call Runtime.getRuntime().halt(1) to kill the application
      Timer timer = new Timer();
      timer.schedule(new HaltTask(), 15000);
    }
  }

  private void cleanOldFolders() {
    String dir = System.getProperty(P_WEASIS_PATH);
    if (Utils.hasText(dir)) {
      Path path = Paths.get(dir);
      if (Files.isDirectory(path)) {
        try {
          List<Path> folders = listOldFolders(path);
          folders.forEach(
              p -> {
                LOGGER.error("Delete old folder: {}", p);
                FileUtil.delete(p);
                Optional<String> id = getID(p.getFileName().toString());
                if (id.isPresent()) {
                  Path file = Paths.get(dir, id.get() + ".properties");
                  if (Files.isReadable(file)) {
                    FileUtil.delete(file);
                  }
                  Path data = Paths.get(dir, "data", id.get());
                  if (Files.isReadable(data)) {
                    FileUtil.delete(data);
                  }
                }
              });
        } catch (IOException e) {
          LOGGER.error("Cannot clean old folders", e);
        }
      }
    }
  }

  private List<Path> listOldFolders(Path dir) throws IOException {
    long days =
        Math.max(Long.parseLong(System.getProperty("weasis.clean.old.version.days", "100")), 30);
    try (Stream<Path> stream = Files.list(dir)) {
      return stream
          .filter(
              path ->
                  Files.isDirectory(path)
                      && path.getFileName().toString().startsWith("cache-") // NON-NLS
                      && isOlderThan(path, days))
          .toList();
    }
  }

  private boolean isOlderThan(Path path, long days) {
    try {
      FileTime fileTime = Files.getLastModifiedTime(path);
      LocalDateTime now = LocalDateTime.now(ZoneId.systemDefault());
      LocalDateTime convertedFileTime =
          LocalDateTime.ofInstant(fileTime.toInstant(), ZoneId.systemDefault());
      long daysBetween = DAYS.between(convertedFileTime, now);
      return daysBetween > days;
    } catch (Exception e) {
      LOGGER.error("Cannot get the last modified time", e);
    }
    return false;
  }

  public Optional<String> getID(String filename) {
    return Optional.ofNullable(filename)
        .filter(f -> f.contains("-"))
        .map(f -> f.substring(filename.lastIndexOf("-") + 1));
  }

  protected void stopSingletonServer() {
    // Do nothing in this class
  }

  static void cleanImageCache() {
    // Remove the temp folder of this instance (its own directory, see InstanceTempDirectory)
    String dir = System.getProperty("weasis.tmp.dir");
    if (Utils.hasText(dir)) {
      long startTime = System.currentTimeMillis();
      FileUtil.recursiveDelete(Path.of(dir), true);
      LOGGER.info(
          "*PERF* Clean temp folder, type:CLOSE time:{}", System.currentTimeMillis() - startTime);
    }
  }
}
