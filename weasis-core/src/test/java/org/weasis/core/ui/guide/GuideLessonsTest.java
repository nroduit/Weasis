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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.command.ScriptParser;
import org.weasis.core.api.command.ScriptRunner;
import org.weasis.core.api.command.ScriptStep;
import org.weasis.core.ui.guide.GuideLessons.Lesson;
import org.weasis.core.ui.guide.GuideLessons.Source;

class GuideLessonsTest {

  private static final Path SOURCES = Path.of("src/main/resources/guides"); // NON-NLS

  @Test
  void theIndexListsEveryPackagedLessonAndNothingElse() throws IOException {
    List<String> files;
    try (Stream<Path> list = Files.list(SOURCES)) {
      files =
          list.map(file -> file.getFileName().toString())
              .filter(name -> name.endsWith(".weasis")) // NON-NLS
              .sorted()
              .toList();
    }
    assertFalse(files.isEmpty());
    assertEquals(files, GuideLessons.packagedFiles().stream().sorted().toList());
  }

  /**
   * The examples of the skill that teaches how to write a script are copies of packaged lessons, so
   * an agent learns from lessons the build checks: a copy that differs is copied again.
   */
  @Test
  void theExamplesOfTheScriptSkillAreThePackagedLessons() throws IOException {
    Path examples = Path.of("../skills/weasis-scripts/examples"); // NON-NLS
    List<Path> files;
    try (Stream<Path> list = Files.list(examples)) {
      files = list.filter(file -> file.toString().endsWith(".weasis")).sorted().toList(); // NON-NLS
    }
    assertFalse(files.isEmpty());
    for (Path example : files) {
      Path packaged = SOURCES.resolve(example.getFileName());
      assertTrue(Files.isRegularFile(packaged), example + " is not a packaged lesson");
      assertEquals(
          Files.readString(packaged),
          Files.readString(example),
          example + " differs from " + packaged + ": copy the lesson again");
    }
  }

  @Test
  void aPackagedLessonHasANameATitleAndNoParameter() throws IOException {
    for (Lesson lesson : GuideLessons.packaged()) {
      assertTrue(GuideLessons.isName(lesson.name()), lesson.name());
      assertEquals(Source.PACKAGED, lesson.source());
      assertFalse(lesson.title().equals(lesson.name()), lesson.name() + " has no title line");
      List<ScriptStep> steps = ScriptParser.parse(text(lesson));
      // a lesson started from the help or from a link is given no value
      assertEquals(List.of(), ScriptRunner.parameters(steps), lesson.name());
    }
  }

  @Test
  void aPackagedLessonPutsTheDisplayBackInItsClosingLines() throws IOException {
    for (Lesson lesson : GuideLessons.packaged()) {
      if (GuidedScriptStarter.OPEN_IMAGES.equals(lesson.name())) {
        // the one lesson whose purpose is to leave something: the images the person opened
        continue;
      }
      String text = text(lesson);
      int end = text.indexOf("\n@end"); // NON-NLS
      assertTrue(end > 0, lesson.name() + " has no @end");
      assertTrue(
          text.indexOf("state:rollback", end) > end, // NON-NLS
          lesson.name() + " does not roll back after @end");
      assertTrue(text.indexOf("state:checkpoint") < end, lesson.name()); // NON-NLS
    }
  }

  @Test
  void aNameIsNeverAPath() {
    assertTrue(GuideLessons.isName("run-a-script"));
    assertFalse(GuideLessons.isName("../run-a-script"));
    assertFalse(GuideLessons.isName("a/b"));
    assertFalse(GuideLessons.isName("a.weasis"));
    assertFalse(GuideLessons.isName("C:\\a"));
    assertFalse(GuideLessons.isName(""));
    assertFalse(GuideLessons.isName(null));
  }

  @Test
  void aSiteLessonReplacesThePackagedOneAndAUserLessonReplacesBoth() {
    Lesson packaged = new Lesson("tour", "packaged", Source.PACKAGED, null);
    Lesson other = new Lesson("other", "packaged", Source.PACKAGED, null);
    Lesson site = new Lesson("tour", "site", Source.SITE, Path.of("site/tour.weasis"));
    Lesson user = new Lesson("tour", "user", Source.USER, Path.of("user/tour.weasis"));

    List<Lesson> trusted = GuideLessons.all(List.of(packaged, other), List.of(site), List.of());
    assertEquals(List.of(site, other), trusted);

    List<Lesson> all = GuideLessons.all(List.of(packaged, other), List.of(site), List.of(user));
    assertEquals(List.of(user, other), all);
  }

  @Test
  void aFolderGivesItsScriptsByName(@org.junit.jupiter.api.io.TempDir Path folder)
      throws IOException {
    Files.writeString(folder.resolve("b-lesson.weasis"), "# Second: a lesson\nweasis:info\n");
    Files.writeString(folder.resolve("a-lesson.weasis"), "weasis:info\n");
    Files.writeString(folder.resolve("notes.txt"), "not a lesson");

    List<Lesson> lessons = GuideLessons.folder(folder, Source.SITE);
    assertEquals(List.of("a-lesson", "b-lesson"), lessons.stream().map(Lesson::name).toList());
    assertEquals("Second: a lesson", lessons.get(1).title());
    assertEquals(List.of(), GuideLessons.folder(folder.resolve("missing"), Source.SITE));
  }

  private static String text(Lesson lesson) throws IOException {
    try (InputStream in =
        GuideLessons.class.getResourceAsStream(
            GuideLessons.RESOURCES + lesson.name() + ".weasis")) { // NON-NLS
      assertNotNull(in, lesson.name());
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  @Test
  void aLessonSaysInItsOpeningCommentsThatItNeedsAnImage() {
    assertTrue(GuideLessons.needsImage(List.of("# Title", "# @needs image", "guide:show")));
    assertFalse(GuideLessons.needsImage(List.of("# Title", "guide:show", "# @needs image")));
    assertFalse(GuideLessons.needsImage(List.of("# Title")));
  }

  @Test
  void theDataOfALessonIsAManifestOrAnArchiveOverHttpsOnly() {
    java.net.URI manifest =
        GuideLessons.data(List.of("# Title", "# @data https://example.org/demo/set.xml"));
    java.net.URI archive =
        GuideLessons.data(List.of("# Title", "# @data https://example.org/demo/SET.ZIP"));
    assertAll(
        () -> assertEquals("example.org", manifest.getHost()),
        () -> assertFalse(GuideLessons.isArchive(manifest)),
        () -> assertTrue(GuideLessons.isArchive(archive)),
        () -> assertNull(GuideLessons.data(List.of("# Title"))),
        () -> assertNull(GuideLessons.data(List.of("# @data http://example.org/set.xml"))),
        () -> assertNull(GuideLessons.data(List.of("# @data file:///tmp/set.xml"))),
        () -> assertNull(GuideLessons.data(List.of("# @data https://example.org/run.weasis"))),
        () -> assertNull(GuideLessons.data(List.of("# @data not an address"))),
        // only the opening comments count
        () ->
            assertNull(
                GuideLessons.data(List.of("guide:show", "# @data https://example.org/set.xml"))));
  }

  @Test
  void aLessonNamesItsTopicAndItsToolInItsOpeningComments() {
    List<String> lines = List.of("# Title", "# @topic measure", "# @tool measure", "guide:show");
    assertEquals("measure", GuideLessons.topic(lines));
    assertEquals("measure", GuideLessons.header(lines, "tool"));
    assertEquals("", GuideLessons.topic(List.of("# Title", "# @topic Not A Name")));
    assertEquals("", GuideLessons.header(List.of("# Title"), "tool"));
  }

  @Test
  void everyPackagedLessonIsUnderATopicOfWeasis() {
    for (Lesson lesson : GuideLessons.packaged()) {
      assertTrue(GuideLessons.TOPICS.contains(lesson.topic()), lesson.name());
    }
  }

  @Test
  void theTopicsOfWeasisComeFirstInTheirOrderThenTheOthersByName() {
    List<Lesson> lessons =
        List.of(
            new Lesson("a", "a", Source.SITE, null, "ward-round", ""),
            new Lesson("b", "b", Source.PACKAGED, null, "measure", ""),
            new Lesson("c", "c", Source.PACKAGED, null, "", ""),
            new Lesson("d", "d", Source.PACKAGED, null, "display", ""),
            new Lesson("e", "e", Source.SITE, null, "audit", ""));
    assertEquals(
        List.of("display", "measure", "audit", "ward-round"), GuidedScriptStarter.topics(lessons));
    assertEquals("Ward round", GuidedScriptStarter.topicName("ward-round"));
  }

  @Test
  void aLessonNamesTheSetupItStartsFromAndBringsItBesideItself(
      @org.junit.jupiter.api.io.TempDir Path folder) throws IOException {
    assertEquals("two-panes", GuideLessons.setup(List.of("# Title", "# @setup two-panes")));
    assertEquals("", GuideLessons.setup(List.of("# Title", "# @setup ../etc/passwd")));
    assertEquals("", GuideLessons.setup(List.of("# Title", "view2d:grid --panes 1")));

    Path script = folder.resolve("tour.weasis");
    Files.write(script, List.of("# Tour", "# @setup tour-layout", "view2d:grid --panes 1"));
    Lesson lesson = new Lesson("tour", "Tour", Source.USER, script);
    assertFalse(GuideLessons.setupReady(lesson), "neither installed nor beside the lesson");

    Path beside = folder.resolve("tour-layout.weasis-setup.json");
    Files.writeString(
        beside, "{\"kind\":\"weasis-setup\",\"version\":1,\"withData\":true,\"data\":{}}");
    assertFalse(GuideLessons.setupReady(lesson), "a setup with data is not taken from a lesson");

    Files.writeString(
        beside,
        "{\"kind\":\"weasis-setup\",\"version\":1,\"withData\":false,"
            + "\"around\":{\"toolbars\":[\"viewer\"]}}");
    assertTrue(GuideLessons.setupReady(lesson));
    assertTrue(org.weasis.core.ui.docking.ws.setup.Setups.find("tour-layout").isPresent());

    Lesson plain = new Lesson("open-images", "Open", Source.PACKAGED, null);
    assertTrue(GuideLessons.setupReady(plain), "a lesson that names no setup starts as before");
  }
}
