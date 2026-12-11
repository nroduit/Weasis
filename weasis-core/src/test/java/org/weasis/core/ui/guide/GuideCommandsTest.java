/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.guide;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.pf4j.PluginManager;
import org.weasis.core.api.command.CommandAudit;
import org.weasis.core.api.command.CommandExtension;
import org.weasis.core.api.command.CommandManager;
import org.weasis.core.api.command.CommandOrigin;
import org.weasis.core.api.command.CommandResult;
import org.weasis.core.api.command.CommandVocabulary;
import org.weasis.core.api.command.RemotePolicy;
import org.weasis.core.ui.guide.GuideService.Caption;

class GuideCommandsTest {

  private static CommandManager manager() {
    PluginManager plugins = mock(PluginManager.class);
    when(plugins.getExtensions(CommandExtension.class)).thenReturn(List.of(new GuideCommands()));
    return new CommandManager(plugins, CommandAudit.disabled(), RemotePolicy.allowAll());
  }

  @Test
  void theGuideNamespaceFollowsTheVocabulary() {
    assertEquals(List.of(), CommandVocabulary.allViolations("guide", new GuideCommands()));
  }

  @Test
  void aCaptionWithATextHoldsUnlessItsAuthorGivesItNoTime() {
    Caption plain = new Caption("Read the lung window.", null, null, false, false, null);
    Caption timed = new Caption("Short.", null, null, false, false, 4.0);
    Caption passing = new Caption("While it scrolls.", null, null, false, false, 0.0);
    Caption outline = new Caption(null, null, null, false, true, null);
    String sentence = "x".repeat(200);
    assertAll(
        () -> assertTrue(plain.holds()),
        () -> assertEquals(GuideService.READING_FLOOR_MS, plain.readingMs()),
        () -> assertEquals(4_000, timed.readingMs()),
        () -> assertFalse(passing.holds()),
        () -> assertFalse(outline.holds()),
        () -> assertEquals(0, outline.readingMs()),
        () ->
            assertEquals(
                1_000 + 200 * GuideService.READING_PER_CHAR_MS,
                new Caption(sentence, null, null, false, false, null).readingMs()));
  }

  @Test
  void aCaptionIsRefusedWithoutTextOrTargetAndBeyondItsLength() {
    CommandManager manager = manager();
    CommandResult empty = manager.run(List.of("guide:show"), CommandOrigin.REMOTE);
    CommandResult dim =
        manager.run(List.of("guide:show", "--text", "a", "--dim"), CommandOrigin.REMOTE);
    CommandResult two =
        manager.run(
            List.of("guide:show", "--tool", "measure", "--toolbar", "viewer"),
            CommandOrigin.REMOTE);
    CommandResult longText =
        manager.run(List.of("guide:show", "--text", "x".repeat(501)), CommandOrigin.REMOTE);
    assertAll(
        () -> assertEquals(CommandResult.USAGE, empty.status(), empty.error()),
        () ->
            assertTrue(
                empty.error().contains("a --text, something to point at, or both"), empty.error()),
        () -> assertEquals(CommandResult.USAGE, dim.status(), dim.error()),
        () -> assertEquals(CommandResult.USAGE, two.status(), two.error()),
        () -> assertTrue(two.error().contains("one thing"), two.error()),
        () -> assertEquals(CommandResult.USAGE, longText.status(), longText.error()),
        () -> assertTrue(longText.error().contains("500 characters"), longText.error()));
  }

  @Test
  void aLinkIsNotGivenTheCaptions() {
    assertFalse(org.weasis.pref.LinkCommands.isAllowed("guide"));
  }

  @Test
  void theBarAnswersNothingWhenNoGuidedRunIsOnScreen() {
    CommandManager manager = manager();
    CommandResult info = manager.run(List.of("guide:info"), CommandOrigin.REMOTE);
    CommandResult next = manager.run(List.of("guide:answer", "next"), CommandOrigin.REMOTE);
    assertAll(
        () -> assertTrue(info.isOk(), info.error()),
        () -> assertTrue(info.body().contains("\"state\":\"none\""), info.body()),
        () -> assertFalse(next.isOk()),
        () -> assertTrue(next.error().contains("does not offer 'next'"), next.error()));
  }

  @Test
  void aLessonOfTheUserReplacesTheOneOfTheSiteThatHasItsName(
      @org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws java.io.IOException {
    java.nio.file.Path site = java.nio.file.Files.createDirectory(dir.resolve("site"));
    java.nio.file.Path user = java.nio.file.Files.createDirectory(dir.resolve("user"));
    java.nio.file.Files.writeString(site.resolve("b.weasis"), "# b of the site\nweasis:info\n");
    java.nio.file.Files.writeString(site.resolve("a.weasis"), "weasis:info\n");
    java.nio.file.Files.writeString(site.resolve("notes.txt"), "not a script");
    java.nio.file.Files.writeString(user.resolve("b.weasis"), "\n# b of the user\n");
    List<java.nio.file.Path> lessons = GuidedScriptStarter.lessons(site, user);
    assertAll(
        () -> assertEquals(List.of(site.resolve("a.weasis"), user.resolve("b.weasis")), lessons),
        () -> assertEquals("b of the user", GuidedScriptStarter.about(lessons.get(1))),
        () ->
            assertEquals(
                lessons.get(0).toString(),
                GuidedScriptStarter.about(lessons.get(0)),
                "no comment: the path"),
        () -> assertTrue(GuidedScriptStarter.lessons(dir.resolve("none"), user).size() == 1));
  }

  @Test
  void aDragAnOpenedMenuAndAPointerNeedWhatTheyGoWith() {
    CommandManager manager = manager();
    CommandResult drag =
        manager.run(List.of("guide:show", "--text", "x", "--to", "10,10"), CommandOrigin.REMOTE);
    CommandResult menu =
        manager.run(
            List.of("guide:show", "--action", "toolbar/lut/invert-colors", "--open"),
            CommandOrigin.REMOTE);
    CommandResult pointer =
        manager.run(List.of("guide:show", "--text", "x", "--pointer"), CommandOrigin.REMOTE);
    assertAll(
        () -> assertTrue(drag.error().contains("--to is the end of a drag"), drag.error()),
        () -> assertTrue(menu.error().contains("--open goes with the --action of a menu")),
        () -> assertTrue(pointer.error().contains("need something to point at")));
  }
}
