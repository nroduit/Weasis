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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.weasis.dicom.video.player.ExternalPlayers.Player;

@DisplayNameGeneration(ReplaceUnderscores.class)
class ExternalPlayersTest {

  private static Optional<Player> find(
      String os, Map<String, String> env, Set<Path> programs, Set<Path> folders, String registry) {
    return ExternalPlayers.findVlc(
        os, env, "/home/u", programs::contains, folders::contains, () -> registry);
  }

  @Test
  void on_linux_vlc_is_taken_from_the_path_first() {
    Optional<Player> vlc =
        find(
            "Linux",
            Map.of("PATH", "/usr/local/bin" + java.io.File.pathSeparator + "/usr/bin"),
            Set.of(Path.of("/usr/bin/vlc"), Path.of("/snap/bin/vlc")),
            Set.of(),
            null);
    assertEquals(List.of(Path.of("/usr/bin/vlc").toString()), vlc.orElseThrow().command());
  }

  @Test
  void on_linux_the_snap_and_the_flatpak_are_found_too() {
    assertEquals(
        List.of(Path.of("/snap/bin/vlc").toString()),
        find("Linux", Map.of("PATH", "/usr/bin"), Set.of(Path.of("/snap/bin/vlc")), Set.of(), null)
            .orElseThrow()
            .command());
    assertEquals(
        List.of("flatpak", "run", "org.videolan.VLC"),
        find(
                "Linux",
                Map.of("PATH", "/usr/bin"),
                Set.of(),
                Set.of(Path.of("/home/u/.local/share/flatpak/app/org.videolan.VLC")),
                null)
            .orElseThrow()
            .command());
  }

  @Test
  void a_sandboxed_weasis_does_not_look_for_vlc() {
    Map<String, String> env = Map.of("PATH", "/usr/bin", "SNAP", "/snap/weasis/1");
    assertTrue(ExternalPlayers.sandboxed(env));
    assertTrue(find("Linux", env, Set.of(Path.of("/usr/bin/vlc")), Set.of(), null).isEmpty());
  }

  @Test
  void on_windows_the_registry_folder_comes_before_the_program_folders() {
    Path fromRegistry = Path.of("D:\\Apps\\VLC", "vlc.exe");
    Path standard = Path.of("C:\\Program Files", "VideoLAN", "VLC", "vlc.exe");
    Map<String, String> env = Map.of("ProgramFiles", "C:\\Program Files");
    assertEquals(
        List.of(fromRegistry.toString()),
        find("Windows 11", env, Set.of(fromRegistry, standard), Set.of(), "D:\\Apps\\VLC")
            .orElseThrow()
            .command());
    assertEquals(
        List.of(standard.toString()),
        find("Windows 11", env, Set.of(standard), Set.of(), null).orElseThrow().command());
    assertTrue(find("Windows 11", env, Set.of(), Set.of(), null).isEmpty());
  }

  @Test
  void a_chosen_player_is_an_absolute_path_to_a_program() {
    // An absolute path on every system: on Windows it takes the letter of the current drive
    Path mpv = Path.of("/usr/bin/mpv").toAbsolutePath();
    Path text = Path.of("/home/u/notes.txt").toAbsolutePath();
    Set<Path> files = Set.of(mpv, text);
    Set<Path> programs = Set.of(mpv);
    Player player =
        ExternalPlayers.playerAt(mpv, files::contains, programs::contains, p -> false)
            .orElseThrow();
    assertEquals("mpv", player.name());
    assertEquals(List.of(mpv.toString()), player.command());
    assertTrue(
        ExternalPlayers.playerAt(text, files::contains, programs::contains, p -> false).isEmpty());
    assertTrue(
        ExternalPlayers.playerAt(Path.of("mpv"), p -> true, p -> true, p -> false).isEmpty());
    assertTrue(
        ExternalPlayers.playerAt(
                Path.of("/usr/bin/missing").toAbsolutePath(),
                files::contains,
                programs::contains,
                p -> false)
            .isEmpty());
    assertTrue(ExternalPlayers.playerAt(null).isEmpty());
  }

  @Test
  void a_chosen_application_of_macos_is_opened_by_the_system() {
    Path app = Path.of("/Applications/IINA.app").toAbsolutePath();
    Player player =
        ExternalPlayers.playerAt(app, p -> false, p -> false, Set.of(app)::contains).orElseThrow();
    assertEquals("IINA", player.name());
    assertEquals(List.of("open", "-a", app.toString()), player.command());
  }

  @Test
  void on_macos_the_application_is_opened_by_the_system() {
    assertEquals(
        List.of("open", "-a", Path.of("/Applications/VLC.app").toString()),
        find("Mac OS X", Map.of(), Set.of(), Set.of(Path.of("/Applications/VLC.app")), null)
            .orElseThrow()
            .command());
    assertTrue(find("Mac OS X", Map.of(), Set.of(), Set.of(), null).isEmpty());
  }
}
