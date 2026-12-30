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

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.encoder.PatternLayoutEncoder;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.ConsoleAppender;
import ch.qos.logback.core.rolling.FixedWindowRollingPolicy;
import ch.qos.logback.core.rolling.RollingFileAppender;
import ch.qos.logback.core.rolling.SizeBasedTriggeringPolicy;
import ch.qos.logback.core.util.FileSize;
import java.io.File;
import java.io.PrintStream;
import java.lang.management.ManagementFactory;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.command.CommandError;
import org.weasis.core.api.command.CommandFailure;
import org.weasis.core.api.command.CommandManager;
import org.weasis.core.api.command.CommandOrigin;
import org.weasis.core.api.command.CommandResult;
import org.weasis.core.api.event.EventFilter;
import org.weasis.pref.ConfigData;
import org.weasis.pref.PlatformDirectories;

public class AppLauncher extends WeasisLauncher implements Singleton.SingletonApp {

  static {
    // Runs before the configuration is loaded, so the per-OS state directory is resolved directly
    // (XDG_STATE_HOME on Linux). In portable mode this initial boot.log lands here rather than next
    // to the executable.
    File bootLog =
        PlatformDirectories.get(PlatformDirectories.BaseDir.STATE)
            .resolve("log")
            .toFile(); // NON-NLS
    bootLog.mkdirs();

    LoggerContext loggerContext = (LoggerContext) LoggerFactory.getILoggerFactory();
    loggerContext.reset();

    PatternLayoutEncoder encoder = new PatternLayoutEncoder();
    encoder.setContext(loggerContext);
    encoder.setPattern("%d{dd.MM.yyyy HH:mm:ss.SSS} *%-5level* %msg%n"); // NON-NLS
    encoder.start();

    ConsoleAppender<ILoggingEvent> consoleAppender = new ConsoleAppender<>();
    consoleAppender.setContext(loggerContext);
    consoleAppender.setName("CONSOLE");
    consoleAppender.setEncoder(encoder);
    consoleAppender.start();

    RollingFileAppender<ILoggingEvent> rollingFileAppender = new RollingFileAppender<>();
    rollingFileAppender.setContext(loggerContext);
    rollingFileAppender.setName("BOOT_ROLLING_FILE"); // NON-NLS
    rollingFileAppender.setEncoder(encoder);
    rollingFileAppender.setFile(bootLog.getPath() + "/boot.log"); // NON-NLS

    FixedWindowRollingPolicy rollingPolicy = new FixedWindowRollingPolicy();
    rollingPolicy.setContext(loggerContext);
    rollingPolicy.setParent(rollingFileAppender);
    rollingPolicy.setFileNamePattern(bootLog.getPath() + "/boot.%i.log.zip"); // NON-NLS
    rollingPolicy.setMinIndex(1);
    rollingPolicy.setMaxIndex(3);
    rollingPolicy.start();

    SizeBasedTriggeringPolicy<ILoggingEvent> triggeringPolicy = new SizeBasedTriggeringPolicy<>();
    triggeringPolicy.setMaxFileSize(FileSize.valueOf("3MB")); // NON-NLS
    triggeringPolicy.start();

    rollingFileAppender.setRollingPolicy(rollingPolicy);
    rollingFileAppender.setTriggeringPolicy(triggeringPolicy);
    rollingFileAppender.start();

    ch.qos.logback.classic.Logger logger = loggerContext.getLogger("ROOT");
    logger.setLevel(Level.DEBUG);
    logger.setAdditive(false);
    logger.addAppender(consoleAppender);
    logger.addAppender(rollingFileAppender);
  }

  private static final org.slf4j.Logger LOGGER = LoggerFactory.getLogger(AppLauncher.class);

  public AppLauncher(ConfigData configData) {
    super(configData);
  }

  /**
   * The application process: stage 2 of a packaged launch (started by the bootstrap of the native
   * image, see {@link BootstrapContract}), or the whole process in a development launch.
   */
  static void main(String[] argv) throws Exception {
    logLaunchStatus(System.currentTimeMillis());
    Optional<String> refusal = BootstrapContract.refuseBootstrap();
    if (refusal.isPresent()) {
      refuse(refusal.get());
    }

    // Build the merged system trust store on a background thread
    PlatformCertificateLoader.startAsyncSetup();

    final Type launchType = Type.NATIVE;

    long startTime = System.currentTimeMillis();
    ConfigData configData = new ConfigData(argv);
    LOGGER.info(
        "*PERF* Loading config, type:INIT time:{}", (System.currentTimeMillis() - startTime));
    if (BootstrapContract.launchedByBootstrap()) {
      List<String> unsatisfied =
          BootstrapContract.unsatisfiedRequirements(configData.getPreferences());
      if (!unsatisfied.isEmpty()) {
        refuse("this runtime does not satisfy the package: " + String.join("; ", unsatisfied));
      }
    }
    // Before any native library loads: a Linux below the glibc floor of the bundled natives is
    // told so and stops, instead of failing on the first native load.
    GlibcFloor.enforce(
        configData.getConfigValue(GlibcFloor.P_GLIBC_MIN, null),
        System.getProperty(ConfigData.P_WEASIS_NAME, "Weasis")); // NON-NLS
    if (!Singleton.invoke(configData)) {
      AppLauncher instance = new AppLauncher(configData);

      Singleton.start(instance, configData.getSourceID());
      instance.launch(launchType);
    }
  }

  /** Stage 2 refuses this environment: one line for stage 1, the reserved exit code. */
  private static void refuse(String reason) {
    LOGGER.error("Refusing to start: {}", reason);
    PrintStream err = System.err; // NOSONAR told on the terminal as well
    err.println("Refusing to start: " + reason); // NON-NLS
    System.exit(BootstrapContract.EXIT_REFUSED);
  }

  /**
   * Logs how long this process took to reach {@code main}, its AOT mode and, after a bootstrap, the
   * time stage 1 took. {@link java.lang.management.RuntimeMXBean#getStartTime()} is the end of the
   * JVM initialization: the creation of the process, when the system gives it, splits the time of
   * stage 1 from that of the initialization ({@code init}).
   */
  private static void logLaunchStatus(long mainTime) {
    long vmReady = ManagementFactory.getRuntimeMXBean().getStartTime();
    Long created =
        ProcessHandle.current().info().startInstant().map(Instant::toEpochMilli).orElse(null);
    if (created == null) {
      LOGGER.info("*PERF* JVM start, type:INIT time:{}", mainTime - vmReady);
    } else {
      LOGGER.info(
          "*PERF* JVM start, type:INIT time:{} init:{}", mainTime - created, vmReady - created);
    }
    String mode = "off"; // NON-NLS
    for (String arg : ManagementFactory.getRuntimeMXBean().getInputArguments()) {
      if (arg.startsWith("-XX:AOTCacheOutput=")) { // NON-NLS
        mode = "train"; // NON-NLS
        break;
      } else if (arg.startsWith("-XX:AOTCache=")) { // NON-NLS
        mode = "use"; // NON-NLS
        break;
      }
    }
    LOGGER.info("*PERF* AOT cache, type:INIT mode:{}", mode);
    Long bootstrapStart = Long.getLong(BootstrapContract.P_T0);
    if (bootstrapStart != null) {
      long overhead = (created == null ? vmReady : created) - bootstrapStart;
      LOGGER.info(
          "*PERF* Bootstrap overhead, type:INIT time:{} set:{}",
          overhead,
          System.getProperty(BootstrapContract.P_SET));
    }
  }

  @Override
  public void newActivation(List<String> arguments, CommandOrigin origin) {
    waitWhenStarted();
    if (frameworkLoaded) {
      executeCommands(commandManager(), arguments, origin);
    }
  }

  @Override
  public CommandResult runCommand(List<String> arguments, boolean assumeYes) {
    waitWhenStarted();
    if (!frameworkLoaded) {
      return CommandResult.error("Weasis is still starting, retry in a moment");
    }
    return commandManager().run(arguments, CommandOrigin.REMOTE, assumeYes);
  }

  @Override
  public CommandManager.EventStreamGrant openEventStream(EventFilter filter) {
    waitWhenStarted();
    if (!frameworkLoaded) {
      throw new CommandFailure(
          CommandError.of(CommandError.FAILED, "Weasis is still starting, retry in a moment"));
    }
    return commandManager().openEventStream(filter, CommandOrigin.REMOTE);
  }

  private void waitWhenStarted() {
    synchronized (this) {
      int loop = 0;
      boolean runLoop = true;
      while (runLoop && !frameworkLoaded) {
        try {
          TimeUnit.MILLISECONDS.sleep(100);
          loop++;
          if (loop > 300) { // Let 30s max to set up the plugin framework
            runLoop = false;
          }
        } catch (InterruptedException e) {
          runLoop = false;
          Thread.currentThread().interrupt();
        }
      }
    }
  }

  @Override
  public boolean canStartNewActivation(Properties prop) {
    boolean sameUser =
        configData.isPropertyValueSimilar(
            ConfigData.P_WEASIS_USER, prop.getProperty(ConfigData.P_WEASIS_USER));
    boolean sameConfig =
        configData.isPropertyValueSimilar(
            ConfigData.P_WEASIS_CONFIG_HASH, prop.getProperty(ConfigData.P_WEASIS_CONFIG_HASH));
    return sameUser && sameConfig;
  }

  /**
   * An activation offered by the bootstrap names the instance by what its command line says: user,
   * codebase or configuration service URL, extended configuration file, and the profile when given.
   * The profile and the codebase of the running instance may come from its configuration, so a
   * value the bootstrap left empty is compared with what the launch resolved locally.
   */
  @Override
  public boolean isSameInstance(Properties prop) {
    if (!configData.isPropertyValueSimilar(
        ConfigData.P_WEASIS_USER, prop.getProperty(ConfigData.P_WEASIS_USER))) {
      return false;
    }
    if (!sameOrEmpty(prop, ConfigData.P_WEASIS_CONFIG_URL)
        || !sameOrEmpty(prop, ConfigData.EXTENDED_PROPERTIES_PROP)) {
      return false;
    }
    String profile = prop.getProperty(ConfigData.P_WEASIS_PROFILE, "");
    if (Utils.hasText(profile)
        && !Objects.equals(profile, configData.getProperty(ConfigData.P_WEASIS_PROFILE))) {
      return false;
    }
    if (Utils.hasText(prop.getProperty(ConfigData.P_WEASIS_CONFIG_URL))) {
      return true; // the service decides the codebase on both sides
    }
    String codebase = prop.getProperty(ConfigData.P_WEASIS_CODEBASE_URL, "");
    if (Utils.hasText(codebase)) {
      return Objects.equals(codebase, configData.getProperty(ConfigData.P_WEASIS_CODEBASE_URL));
    }
    return configData.getProperty(ConfigData.P_WEASIS_CODEBASE_LOCAL) != null;
  }

  private boolean sameOrEmpty(Properties prop, String key) {
    String offered = prop.getProperty(key, "");
    String mine = configData.getProperty(key, "");
    return Objects.equals(offered, mine);
  }

  @Override
  public boolean configurationChanged() {
    return configData.hasConfigurationChanged();
  }

  @Override
  protected void stopSingletonServer() {
    Singleton.stop();
  }
}
