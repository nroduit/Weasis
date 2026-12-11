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

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.gui.util.AppProperties;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.core.api.util.SiteDocuments;

/**
 * The lessons a person can start by name: the guided scripts packaged with Weasis, those of the
 * site and those of the user.
 *
 * <p>A packaged lesson is a resource of this jar, so the signed list of digests of the distribution
 * covers it as it covers the code: it is trusted as the viewer is. The resources package of a site
 * is outside that list and is trusted as the administrator's. A file of the user is the person's
 * own, and nothing else: a {@code weasis://} link, which anyone can write, never starts one.
 */
public final class GuideLessons {

  private static final Logger LOGGER = LoggerFactory.getLogger(GuideLessons.class);

  /** The folder of the packaged lessons in the jar, with the list of its files. */
  static final String RESOURCES = "/guides/"; // NON-NLS

  static final String INDEX = "index.txt"; // NON-NLS

  private static final String SUFFIX = "." + GuidedScriptStarter.EXTENSION;

  /** A lesson is named by a word, never by a path. */
  private static final Pattern NAME = Pattern.compile("[a-z0-9][a-z0-9-]{0,63}"); // NON-NLS

  /** Where a lesson comes from, which is what it is trusted for. */
  public enum Source {
    /** Shipped in the jar of Weasis. */
    PACKAGED,
    /** {@code config/guides} of the resources package of the site. */
    SITE,
    /** {@code guides} of the settings folder of the user. */
    USER;

    /** The word of the command vocabulary. */
    public String word() {
      return name().toLowerCase(java.util.Locale.ROOT);
    }
  }

  /**
   * A lesson.
   *
   * @param name its file name without the extension, what a command or a link names
   * @param title what it says of itself: its first comment line
   * @param source where it comes from
   * @param file its file, null for a packaged lesson until {@link #file(Lesson)} unpacks it
   */
  public record Lesson(
      String name, String title, Source source, Path file, String topic, String tool) {

    /** A lesson that names no topic and no tool. */
    public Lesson(String name, String title, Source source, Path file) {
      this(name, title, source, file, "", "");
    }
  }

  /** The topics of the packaged lessons, in the order of the menu; a site may name others. */
  public static final List<String> TOPICS =
      List.of("getting-started", "display", "measure", "compare", "export"); // NON-NLS

  /**
   * The value of a line {@code # @<word> <value>} of the opening comments of a lesson, empty when
   * the lesson has none: {@code @topic} groups the lessons in the menu, {@code @tool} names the
   * tool panel the lesson is about, {@code @needs} what must be open.
   */
  static String header(List<String> lines, String word) {
    String prefix = "@" + word + " ";
    return lines.stream()
        .takeWhile(line -> line.startsWith("#")) // NON-NLS
        .map(line -> line.substring(1).strip())
        .filter(line -> line.startsWith(prefix))
        .map(line -> line.substring(prefix.length()).strip())
        .findFirst()
        .orElse("");
  }

  /** The topic a lesson names, kept only when it is written as a name. */
  static String topic(List<String> lines) {
    String topic = header(lines, "topic"); // NON-NLS
    return isName(topic) ? topic : "";
  }

  private GuideLessons() {}

  /** Whether the text can be the name of a lesson. */
  public static boolean isName(String text) {
    return text != null && NAME.matcher(text).matches();
  }

  /** The lessons packaged with Weasis, in the order of their index. */
  public static List<Lesson> packaged() {
    List<Lesson> lessons = new ArrayList<>();
    for (String file : packagedFiles()) {
      String name = file.substring(0, file.length() - SUFFIX.length());
      List<String> lines = packagedLines(file);
      String english = title(lines, name);
      lessons.add(
          new Lesson(
              name,
              LessonTexts.title(name, english, GuideLessons::message),
              Source.PACKAGED,
              null,
              topic(lines),
              header(lines, "tool"))); // NON-NLS
    }
    return lessons;
  }

  /** The file names the index of the jar lists. */
  static List<String> packagedFiles() {
    return packagedLines(INDEX).stream()
        .map(String::strip)
        .filter(line -> line.endsWith(SUFFIX))
        .toList();
  }

  private static List<String> packagedLines(String file) {
    try (InputStream in = GuideLessons.class.getResourceAsStream(RESOURCES + file)) {
      if (in == null) {
        return List.of();
      }
      try (BufferedReader reader =
          new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
        return reader.lines().toList();
      }
    } catch (IOException e) {
      LOGGER.warn("Cannot read the packaged lesson {}", file, e);
      return List.of();
    }
  }

  /** The lessons of a folder of the site or of the user, by file name. */
  static List<Lesson> folder(Path folder, Source source) {
    if (folder == null || !Files.isDirectory(folder)) {
      return List.of();
    }
    try (Stream<Path> files = Files.list(folder)) {
      return files
          .filter(Files::isRegularFile)
          .filter(file -> file.getFileName().toString().endsWith(SUFFIX))
          .sorted()
          .map(
              file -> {
                String fileName = file.getFileName().toString();
                String name = fileName.substring(0, fileName.length() - SUFFIX.length());
                List<String> lines;
                try {
                  lines = Files.readAllLines(file, StandardCharsets.UTF_8);
                } catch (IOException | RuntimeException e) {
                  lines = List.of();
                }
                return new Lesson(
                    name,
                    GuidedScriptStarter.about(file),
                    source,
                    file,
                    topic(lines),
                    header(lines, "tool")); // NON-NLS
              })
          .toList();
    } catch (IOException e) {
      LOGGER.warn("Cannot list the lessons of {}", folder, e);
      return List.of();
    }
  }

  /**
   * Every lesson that can be started by name, one per name.
   *
   * @param trustedOnly true for what a link may start: the packaged lessons and those of the site,
   *     a site lesson replacing the packaged one of its name; false adds the files of the user,
   *     which replace both
   */
  public static List<Lesson> all(boolean trustedOnly) {
    return all(
        packaged(),
        folder(SiteDocuments.folder().resolve(GuidedScriptStarter.FOLDER), Source.SITE),
        trustedOnly
            ? List.of()
            : folder(AppProperties.WEASIS_PATH.resolve(GuidedScriptStarter.FOLDER), Source.USER));
  }

  static List<Lesson> all(List<Lesson> packaged, List<Lesson> site, List<Lesson> user) {
    Map<String, Lesson> byName = new LinkedHashMap<>();
    for (List<Lesson> layer : List.of(packaged, site, user)) {
      layer.forEach(lesson -> byName.put(lesson.name(), lesson));
    }
    return List.copyOf(byName.values());
  }

  /** The lesson of that name, among those {@link #all(boolean)} gives. */
  public static Optional<Lesson> find(String name, boolean trustedOnly) {
    if (!isName(name)) {
      return Optional.empty();
    }
    return all(trustedOnly).stream().filter(lesson -> lesson.name().equals(name)).findFirst();
  }

  /**
   * The file to play: the lesson's own, or for a packaged lesson a copy written in the temporary
   * folder of this instance, which the script engine reads as any file.
   */
  /**
   * True when the lesson says, in its opening comments, that it needs an image open: it is not
   * started without one, the person is told to open an image first.
   */
  public static boolean needsImage(Lesson lesson) {
    try {
      List<String> lines =
          lesson.file() != null
              ? Files.readAllLines(lesson.file(), StandardCharsets.UTF_8)
              : packagedLines(lesson.name() + SUFFIX);
      return needsImage(lines);
    } catch (IOException | RuntimeException e) {
      return false;
    }
  }

  static boolean needsImage(List<String> lines) {
    return "image".equals(header(lines, "needs")); // NON-NLS
  }

  /**
   * The public images a lesson works on, named in its opening comments by {@code @data}: the
   * address of a WADO manifest or of a ZIP archive of DICOM files. Null when the lesson names none,
   * or names something else than such an address over https.
   */
  public static URI data(Lesson lesson) {
    try {
      List<String> lines =
          lesson.file() != null
              ? Files.readAllLines(lesson.file(), StandardCharsets.UTF_8)
              : packagedLines(lesson.name() + SUFFIX);
      return data(lines);
    } catch (IOException | RuntimeException e) {
      return null;
    }
  }

  static URI data(List<String> lines) {
    String value = header(lines, "data"); // NON-NLS
    if (value.isEmpty()) {
      return null;
    }
    try {
      URI uri = new URI(value);
      String path = uri.getPath() == null ? "" : uri.getPath().toLowerCase(Locale.ROOT);
      boolean known = path.endsWith(".xml") || path.endsWith(".zip"); // NON-NLS
      return "https".equals(uri.getScheme()) && uri.getHost() != null && known ? uri : null;
    } catch (URISyntaxException e) {
      return null;
    }
  }

  /**
   * The setup a lesson starts from, named in its opening comments by {@code @setup}: the id of a
   * setup without data of the installed layers, or of the file {@code <id>.weasis-setup.json}
   * beside the lesson. Empty when the lesson names none or the text is not a name. The script opens
   * it itself ({@code setup:open --name <id>}) after its checkpoint, so that its closing rollback
   * gives the reader's interface back.
   */
  public static String setup(Lesson lesson) {
    try {
      List<String> lines =
          lesson.file() != null
              ? Files.readAllLines(lesson.file(), StandardCharsets.UTF_8)
              : packagedLines(lesson.name() + SUFFIX);
      return setup(lines);
    } catch (IOException | RuntimeException e) {
      return "";
    }
  }

  static String setup(List<String> lines) {
    String name = header(lines, "setup"); // NON-NLS
    return isName(name) ? name : "";
  }

  /**
   * Makes the setup of a lesson ready: found in the layers, or read from the file beside the lesson
   * and lent for the session.
   *
   * @return false when the lesson names a setup that is neither installed nor beside it, or that
   *     holds data
   */
  public static boolean setupReady(Lesson lesson) {
    String id = setup(lesson);
    if (id.isEmpty()) {
      return true;
    }
    if (org.weasis.core.ui.docking.ws.setup.Setups.find(id).isPresent()) {
      return true;
    }
    Path beside =
        lesson.file() == null || lesson.file().getParent() == null
            ? null
            : lesson
                .file()
                .getParent()
                .resolve(id + org.weasis.core.ui.docking.ws.setup.Setup.EXTENSION);
    if (beside == null || !Files.isRegularFile(beside)) {
      return false;
    }
    try (java.io.Reader in = Files.newBufferedReader(beside, StandardCharsets.UTF_8);
        jakarta.json.JsonReader reader = JsonUtil.createReader(in)) {
      org.weasis.core.ui.docking.ws.setup.Setups.lend(id, reader.readObject());
      return true;
    } catch (IOException | RuntimeException e) {
      return false;
    }
  }

  /** True when the data of a lesson is a ZIP archive, false when it is a manifest. */
  static boolean isArchive(URI data) {
    return data.getPath().toLowerCase(Locale.ROOT).endsWith(".zip"); // NON-NLS
  }

  public static Path file(Lesson lesson) throws IOException {
    if (lesson.file() != null) {
      return lesson.file();
    }
    Path folder = AppProperties.APP_TEMP_DIR.resolve(GuidedScriptStarter.FOLDER);
    Files.createDirectories(folder);
    Path target = folder.resolve(lesson.name() + SUFFIX);
    List<String> lines = packagedLines(lesson.name() + SUFFIX);
    if (lines.isEmpty()) {
      throw new IOException("No packaged lesson " + lesson.name());
    }
    // the copy that is played is in the language of the interface
    Files.write(
        target,
        LessonTexts.translate(lesson.name(), lines, GuideLessons::message),
        StandardCharsets.UTF_8);
    return target;
  }

  /** The bundle of the texts of the packaged lessons, beside them in the jar. */
  static final String BUNDLE = "guides.messages"; // NON-NLS

  private static java.util.ResourceBundle texts;

  /**
   * The message of a key of the lessons in the language of the interface, null when the bundle has
   * none: the English of the script is shown then.
   */
  static synchronized String message(String key) {
    try {
      if (texts == null) {
        texts = org.weasis.core.api.util.Bundles.of(BUNDLE, GuideLessons.class);
      }
      return texts.containsKey(key) ? texts.getString(key) : null;
    } catch (java.util.MissingResourceException e) {
      return null;
    }
  }

  /** The first comment line of a script, or the fallback. */
  static String title(List<String> lines, String fallback) {
    return lines.stream()
        .map(String::strip)
        .filter(line -> line.startsWith("#")) // NON-NLS
        .map(line -> line.substring(1).strip())
        .filter(line -> !line.isEmpty())
        .findFirst()
        .orElse(fallback);
  }
}
