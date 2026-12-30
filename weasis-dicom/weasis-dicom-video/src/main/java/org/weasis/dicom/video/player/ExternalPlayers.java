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
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.gui.util.ExternalOpen;
import org.weasis.core.api.gui.util.StartupActivation;

/**
 * The players outside Weasis a video is handed to when the viewer cannot play it. VLC is looked for
 * by name, because it carries its own decoders and so plays every coding of a DICOM video on every
 * system, whatever the system itself decodes.
 *
 * <p>A player is started with the path of the video as its last argument, never through a shell.
 */
public final class ExternalPlayers {
  private static final Logger LOGGER = LoggerFactory.getLogger(ExternalPlayers.class);

  /** Where VLC is downloaded from. */
  public static final String VLC_SITE = "https://www.videolan.org/vlc/"; // NON-NLS

  private static final String VLC_FLATPAK = "org.videolan.VLC"; // NON-NLS

  /**
   * A program that plays videos.
   *
   * @param command the program and its arguments, to which the path of the video is added
   */
  public record Player(String name, List<String> command) {
    public Player {
      command = List.copyOf(command);
    }
  }

  private static volatile Player vlc; // NOSONAR immutable record
  private static volatile boolean vlcSearched;

  private ExternalPlayers() {}

  /**
   * VLC on this computer, looked for once in a session.
   *
   * @param again true to look for it once more, after the user may have installed it
   */
  /** The system as the search of VLC names it. */
  private static String systemName() {
    if (SystemInfo.isWindows) {
      return "windows"; // NON-NLS
    }
    return SystemInfo.isMacOS ? "mac" : "linux"; // NON-NLS
  }

  public static Optional<Player> vlc(boolean again) {
    // the flag is read first and written last: once it is set, the player is the one found
    boolean searched = vlcSearched;
    Player found = vlc;
    if (!searched || again && found == null) {
      found =
          findVlc(
                  systemName(),
                  System.getenv(),
                  System.getProperty("user.home", ""), // NON-NLS
                  Files::isExecutable,
                  Files::isDirectory,
                  ExternalPlayers::windowsRegistryFolder)
              .orElse(null);
      vlc = found;
      vlcSearched = true;
    }
    return Optional.ofNullable(found);
  }

  /**
   * Whether Weasis runs in a Snap or a Flatpak: the programs of the computer are then out of sight,
   * and a file is opened by the desktop, with the program the system associates with it.
   */
  public static boolean sandboxed(Map<String, String> env) {
    return env.containsKey("SNAP") || env.containsKey("FLATPAK_ID"); // NON-NLS
  }

  /**
   * Looks for VLC where each system installs it.
   *
   * @param executable whether a path is a program that can be started
   * @param folder whether a path is a folder
   * @param registryFolder the install folder the Windows registry tells, null when it tells none
   */
  static Optional<Player> findVlc(
      String osName,
      Map<String, String> env,
      String home,
      Predicate<Path> executable,
      Predicate<Path> folder,
      Supplier<String> registryFolder) {
    String os = osName.toLowerCase(Locale.ROOT);
    if (os.contains("win")) { // NON-NLS
      List<Path> places = new ArrayList<>();
      String registry = registryFolder.get();
      if (registry != null && !registry.isBlank()) {
        places.add(Path.of(registry.strip(), "vlc.exe")); // NON-NLS
      }
      for (String key : new String[] {"ProgramFiles", "ProgramFiles(x86)"}) { // NON-NLS
        String dir = env.get(key);
        if (dir != null && !dir.isBlank()) {
          places.add(Path.of(dir, "VideoLAN", "VLC", "vlc.exe")); // NON-NLS
        }
      }
      return places.stream().filter(executable).findFirst().map(p -> vlcAt(List.of(p.toString())));
    }
    if (os.contains("mac")) { // NON-NLS
      for (Path app :
          List.of(
              Path.of("/Applications/VLC.app"), // NON-NLS
              Path.of(home, "Applications", "VLC.app"))) { // NON-NLS
        if (folder.test(app)) {
          return Optional.of(vlcAt(List.of("open", "-a", app.toString()))); // NON-NLS
        }
      }
      return Optional.empty();
    }
    if (sandboxed(env)) {
      return Optional.empty();
    }
    String path = env.getOrDefault("PATH", ""); // NON-NLS
    for (String dir : path.split(java.io.File.pathSeparator)) {
      if (!dir.isBlank()) {
        Path program = Path.of(dir, "vlc"); // NON-NLS
        if (executable.test(program)) {
          return Optional.of(vlcAt(List.of(program.toString())));
        }
      }
    }
    Path snap = Path.of("/snap/bin/vlc"); // NON-NLS
    if (executable.test(snap)) {
      return Optional.of(vlcAt(List.of(snap.toString())));
    }
    for (Path apps :
        List.of(
            Path.of("/var/lib/flatpak/app"), // NON-NLS
            Path.of(home, ".local", "share", "flatpak", "app"))) { // NON-NLS
      if (folder.test(apps.resolve(VLC_FLATPAK))) {
        return Optional.of(vlcAt(List.of("flatpak", "run", VLC_FLATPAK))); // NON-NLS
      }
    }
    return Optional.empty();
  }

  /**
   * A program the user or the site chose to open videos.
   *
   * @return empty unless the path is absolute and names a file that can be started, or an
   *     application folder of macOS
   */
  public static Optional<Player> playerAt(Path program) {
    return playerAt(program, Files::isRegularFile, Files::isExecutable, Files::isDirectory);
  }

  static Optional<Player> playerAt(
      Path program, Predicate<Path> file, Predicate<Path> executable, Predicate<Path> folder) {
    if (program == null || !program.isAbsolute() || program.getFileName() == null) {
      return Optional.empty();
    }
    String name = program.getFileName().toString();
    if (name.toLowerCase(Locale.ROOT).endsWith(".app") && folder.test(program)) { // NON-NLS
      return Optional.of(
          new Player(
              name.substring(0, name.length() - 4),
              List.of("open", "-a", program.toString()))); // NON-NLS
    }
    if (!file.test(program) || !executable.test(program)) {
      return Optional.empty();
    }
    int dot = name.lastIndexOf('.');
    String shown = dot > 0 ? name.substring(0, dot) : name;
    return Optional.of(new Player(shown, List.of(program.toString())));
  }

  private static Player vlcAt(List<String> command) {
    return new Player("VLC", command); // NON-NLS
  }

  /** The install folder VLC wrote in the registry of Windows, null when there is none. */
  private static String windowsRegistryFolder() {
    // The program of Windows by its full path: a name alone is looked for in the current folder
    // and in the folders of PATH, where another reg.exe could be found first
    String windows = System.getenv().getOrDefault("SystemRoot", "C:\\Windows"); // NON-NLS
    String reg = Path.of(windows, "System32", "reg.exe").toString(); // NON-NLS
    for (String key :
        new String[] {
          "HKLM\\SOFTWARE\\VideoLAN\\VLC", "HKLM\\SOFTWARE\\WOW6432Node\\VideoLAN\\VLC" // NON-NLS
        }) {
      try {
        Process process =
            new ProcessBuilder(reg, "query", key, "/v", "InstallDir") // NON-NLS
                .redirectErrorStream(true)
                .start();
        process.getOutputStream().close();
        String folder = null;
        try (BufferedReader reader =
            new BufferedReader(
                new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
          String line;
          while ((line = reader.readLine()) != null) {
            int type = line.indexOf("REG_SZ"); // NON-NLS
            if (type >= 0 && line.contains("InstallDir")) { // NON-NLS
              folder = line.substring(type + 6).strip();
            }
          }
        }
        if (!process.waitFor(5, TimeUnit.SECONDS)) {
          process.destroyForcibly();
        }
        if (folder != null && !folder.isEmpty()) {
          return folder;
        }
      } catch (IOException e) {
        return null;
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return null;
      }
    }
    return null;
  }

  /**
   * Starts the player on a video file.
   *
   * @return false when the file may not be opened outside, or the player did not start
   */
  public static boolean open(Player player, Path video) {
    if (player == null
        || video == null
        || !Files.isReadable(video)
        || !ExternalOpen.allowsDocument(null, video)) {
      return false;
    }
    List<String> command = new ArrayList<>(player.command());
    command.add(video.toString());
    try {
      ProcessBuilder builder =
          new ProcessBuilder(command)
              .redirectOutput(ProcessBuilder.Redirect.DISCARD)
              .redirectError(ProcessBuilder.Redirect.DISCARD);
      StartupActivation.prepare(builder);
      Process process = builder.start();
      process.getOutputStream().close();
      return true;
    } catch (IOException e) {
      LOGGER.error("Starting {} on a video", player.name(), e);
      return false;
    }
  }
}
