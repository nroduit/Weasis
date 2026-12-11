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

import com.formdev.flatlaf.util.SystemFileChooser;
import com.formdev.flatlaf.util.SystemFileChooser.FileNameExtensionFilter;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.Messages;
import org.weasis.core.api.command.CommandManager;
import org.weasis.core.api.command.CommandOrigin;
import org.weasis.core.api.command.CommandResult;
import org.weasis.core.api.command.ScriptParser;
import org.weasis.core.api.command.ScriptRunner;
import org.weasis.core.api.command.ScriptStep;
import org.weasis.core.api.command.ScriptValues;
import org.weasis.core.api.gui.util.AppProperties;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.service.WProperties;
import org.weasis.core.api.util.SiteDocuments;
import org.weasis.launcher.SourceTexts;

/**
 * Starts a guided script from the viewer, for the person who has no terminal: a file is picked, the
 * parameters the script names are asked for, and the run begins as {@code script:run --guided}
 * would start it. The run is the user's own, so it is not policed as a remote caller is.
 */
public final class GuidedScriptStarter {

  private static final Logger LOGGER = LoggerFactory.getLogger(GuidedScriptStarter.class);

  /** The extension of a script, as the scenarios of the skill are written. */
  public static final String EXTENSION = "weasis"; // NON-NLS

  private static final String LAST_DIR = "guide.lastDir"; // NON-NLS
  private static final String LAST_VALUE = "guide.param."; // NON-NLS

  /**
   * The folder of the lessons: under {@code config} of the resources package for those a site
   * ships, and under the folder of the user's settings for their own. A file of the user replaces
   * the one of the site that has its name.
   */
  public static final String FOLDER = "guides"; // NON-NLS

  private static final String RECENT = "guide.recent"; // NON-NLS
  private static final int RECENT_MAX = 8;

  private GuidedScriptStarter() {}

  /**
   * Fills the menu of the guided scripts: the lessons of the site and of the user, the scripts
   * played lately from a file, then the entry that picks a file.
   */
  public static void fill(JMenu menu, Component parent) {
    List<Path> lessons = lessons();
    lessons.forEach(script -> menu.add(item(parent, script)));
    List<Path> recent = recent().stream().filter(script -> !lessons.contains(script)).toList();
    if (!lessons.isEmpty() && !recent.isEmpty()) {
      menu.addSeparator();
    }
    recent.forEach(script -> menu.add(item(parent, script)));
    if (menu.getMenuComponentCount() > 0) {
      menu.addSeparator();
    }
    JMenuItem choose = new JMenuItem(Messages.getString("Guide.choose"));
    choose.addActionListener(e -> choose(parent));
    menu.add(choose);
  }

  /**
   * Fills the menu of the lessons of the help: those packaged with Weasis and those of the site,
   * each under the short title its first comment line gives before the colon.
   */
  public static void fillLessons(JMenu menu, Component parent) {
    List<GuideLessons.Lesson> lessons = GuideLessons.all(true);
    // the lessons that name no topic first, then one sub-menu per topic
    lessons.stream()
        .filter(lesson -> lesson.topic().isEmpty())
        .forEach(lesson -> menu.add(lessonItem(parent, lesson)));
    for (String topic : topics(lessons)) {
      JMenu group = new JMenu(topicName(topic));
      // the id of the sub-menu is the topic as written, whatever the language of its name
      group.putClientProperty(org.weasis.core.ui.editor.ActionEntry.SLUG_PROPERTY, topic);
      lessons.stream()
          .filter(lesson -> lesson.topic().equals(topic))
          .forEach(lesson -> group.add(lessonItem(parent, lesson)));
      menu.add(group);
    }
  }

  /** The topics the lessons name: those of Weasis in their order, then the others by name. */
  static List<String> topics(List<GuideLessons.Lesson> lessons) {
    List<String> named =
        lessons.stream().map(GuideLessons.Lesson::topic).filter(t -> !t.isEmpty()).toList();
    List<String> topics =
        new ArrayList<>(GuideLessons.TOPICS.stream().filter(named::contains).toList());
    named.stream()
        .filter(t -> !GuideLessons.TOPICS.contains(t))
        .distinct()
        .sorted()
        .forEach(topics::add);
    return topics;
  }

  /** The name of a topic in the menu: translated for a topic of Weasis, as written otherwise. */
  static String topicName(String topic) {
    if (GuideLessons.TOPICS.contains(topic)) {
      return Messages.getString("Guide.topic." + topic); // NON-NLS
    }
    String words = topic.replace('-', ' ');
    return words.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + words.substring(1);
  }

  private static JMenuItem lessonItem(Component parent, GuideLessons.Lesson lesson) {
    String title = lesson.title();
    int colon = title.indexOf(':');
    JMenuItem item = new JMenuItem(colon > 0 ? title.substring(0, colon).strip() : title);
    item.setToolTipText(title);
    // the id of the entry is the name of the lesson, whatever the language of its title
    String english = SourceTexts.of(title);
    int end = english.indexOf(':');
    SourceTexts.record(item.getText(), end > 0 ? english.substring(0, end) : english);
    item.putClientProperty(org.weasis.core.ui.editor.ActionEntry.SLUG_PROPERTY, lesson.name());
    item.addActionListener(e -> run(parent, lesson, false, How.DEFAULT));
    return item;
  }

  /**
   * Starts a lesson; on the event dispatch thread.
   *
   * @param ask true when the lesson was not asked for by the person at the screen (a link): a card
   *     says what the lesson is and where it comes from, and nothing runs before they agree
   * @param pace manual or auto, null for the default
   */
  public static void run(Component parent, GuideLessons.Lesson lesson, boolean ask, String pace) {
    run(parent, lesson, ask, new How(pace, false));
  }

  /**
   * How a run is played.
   *
   * @param pace manual or auto, null for the default
   * @param assess true for an assessment: no hint, no second try, no demonstration
   */
  public record How(String pace, boolean assess) {
    static final How DEFAULT = new How(null, false);

    How learning() {
      return new How(pace, false);
    }
  }

  /** Starts a lesson as {@link #run(Component, GuideLessons.Lesson, boolean, String)} does. */
  public static void run(Component parent, GuideLessons.Lesson lesson, boolean ask, How pace) {
    // the card first: the person agrees to the lesson before anything is fetched for it
    if ((ask || pace.assess()) && !agreed(parent, lesson, pace.assess())) {
      return;
    }
    if (!GuideLessons.setupReady(lesson)) {
      JOptionPane.showMessageDialog(
          parent,
          Messages.format("Guide.setup_missing", lesson.title(), GuideLessons.setup(lesson)),
          Messages.getString("Guide.needs_title"),
          JOptionPane.WARNING_MESSAGE);
      return;
    }
    URI data = GuideLessons.data(lesson);
    if (data != null) {
      runWithData(parent, lesson, data, ask, pace);
      return;
    }
    if (!GuideLessons.needsImage(lesson)) {
      runChecked(parent, lesson, ask, pace);
      return;
    }
    // the probe is a command: off the event dispatch thread
    Thread.ofVirtual()
        .name("lesson-needs") // NON-NLS
        .start(
            () -> {
              boolean image = imageOpen();
              SwingUtilities.invokeLater(
                  () -> {
                    if (image) {
                      runChecked(parent, lesson, ask, pace);
                    } else {
                      needsImage(parent, lesson, pace);
                    }
                  });
            });
  }

  /** How long the images of a lesson may take to come, in seconds. */
  private static final int DATA_TIMEOUT = 300;

  /**
   * A lesson that names public images: the person is asked before anything is fetched, the images
   * are loaded and waited for, then the lesson starts and opens what it wants of them.
   */
  private static void runWithData(
      Component parent, GuideLessons.Lesson lesson, URI data, boolean ask, How pace) {
    Object[] options = {Messages.getString("Guide.download"), Messages.getString("Guide.cancel")};
    int answer =
        JOptionPane.showOptionDialog(
            parent,
            Messages.format("Guide.data_ask", lesson.title(), data.getHost()),
            Messages.getString("Guide.data_title"),
            JOptionPane.DEFAULT_OPTION,
            JOptionPane.QUESTION_MESSAGE,
            null,
            options,
            options[0]);
    CommandManager manager = CommandManager.current();
    if (answer != 0 || manager == null) {
      return;
    }
    List<String> argv =
        List.of(
            "dicom:load", // NON-NLS
            GuideLessons.isArchive(data) ? "--zip" : "--manifest", // NON-NLS
            data.toString(),
            "--wait", // NON-NLS
            "all", // NON-NLS
            "--timeout", // NON-NLS
            String.valueOf(DATA_TIMEOUT),
            "--json"); // NON-NLS
    Cursor before = parent == null ? null : parent.getCursor();
    if (parent != null) {
      parent.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
    }
    Thread.ofVirtual()
        .name("lesson-data") // NON-NLS
        .start(
            () -> {
              CommandResult result = manager.run(argv, CommandOrigin.LAUNCH_ARGS);
              if (result.isOk()) {
                shown();
              }
              SwingUtilities.invokeLater(
                  () -> {
                    if (parent != null) {
                      parent.setCursor(before);
                    }
                    if (result.isOk()) {
                      runChecked(parent, lesson, ask, pace);
                    } else {
                      LOGGER.warn("Images of the lesson {} not loaded: {}", data, result.error());
                      failed(parent, result.error().strip());
                    }
                  });
            });
  }

  /**
   * Waits a little for the viewer to show what was just loaded, when it opens a study by itself:
   * the lesson then arranges a display that is settled, not one that the opening changes under it.
   */
  private static void shown() {
    try {
      for (int i = 0; i < 25 && !imageOpen(); i++) {
        Thread.sleep(200);
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  /** The lesson that shows how to open images, offered when a lesson needs one. */
  static final String OPEN_IMAGES = "open-images"; // NON-NLS

  /** True when the selected view shows an image: what the lessons on the display work on. */
  private static boolean imageOpen() {
    CommandManager manager = CommandManager.current();
    // with no argument the verb changes nothing and fails when no 2D viewer is selected
    return manager != null
        && manager
            .run(List.of("view2d:zoom", "--json"), CommandOrigin.LAUNCH_ARGS)
            .isOk(); // NON-NLS
  }

  /** Says the lesson needs an image, and offers the lesson that shows how to open one. */
  private static void needsImage(Component parent, GuideLessons.Lesson lesson, How pace) {
    GuideLessons.Lesson open = GuideLessons.find(OPEN_IMAGES, true).orElse(null);
    String text = Messages.format("Guide.needs_image", lesson.title());
    String title = Messages.getString("Guide.needs_title");
    if (open == null) {
      JOptionPane.showMessageDialog(parent, text, title, JOptionPane.INFORMATION_MESSAGE);
      return;
    }
    Object[] options = {Messages.getString("Guide.show_open"), Messages.getString("Guide.cancel")};
    int answer =
        JOptionPane.showOptionDialog(
            parent,
            text,
            title,
            JOptionPane.DEFAULT_OPTION,
            JOptionPane.INFORMATION_MESSAGE,
            null,
            options,
            options[0]);
    if (answer == 0) {
      runChecked(parent, open, false, pace.learning());
    }
  }

  private static void runChecked(
      Component parent, GuideLessons.Lesson lesson, boolean ask, How pace) {
    Path script;
    try {
      script = GuideLessons.file(lesson);
    } catch (IOException e) {
      failed(parent, e.getMessage());
      return;
    }
    open(parent, script, false, pace);
  }

  /** The card of a lesson started by a link: what it is, whose it is, and that nothing stays. */
  private static boolean agreed(Component parent, GuideLessons.Lesson lesson, boolean assess) {
    String source =
        Messages.getString(
            lesson.source() == GuideLessons.Source.PACKAGED
                ? "Guide.card_packaged" // NON-NLS
                : "Guide.card_site"); // NON-NLS
    String text =
        lesson.title()
            + "\n\n"
            + source
            + "\n"
            + (assess ? Messages.getString("Guide.card_assess") + "\n" : "")
            + Messages.getString("Guide.card_restore");
    Object[] options = {Messages.getString("Guide.start"), Messages.getString("Guide.cancel")};
    int answer =
        JOptionPane.showOptionDialog(
            parent,
            text,
            Messages.getString("Guide.card_title"),
            JOptionPane.DEFAULT_OPTION,
            JOptionPane.QUESTION_MESSAGE,
            null,
            options,
            options[1]);
    return answer == 0;
  }

  /** The lessons of the site and of the user, by file name. */
  public static List<Path> lessons() {
    return lessons(
        SiteDocuments.folder().resolve(FOLDER), AppProperties.WEASIS_PATH.resolve(FOLDER));
  }

  static List<Path> lessons(Path site, Path user) {
    Map<String, Path> byName = new TreeMap<>();
    for (Path folder : List.of(site, user)) {
      if (!Files.isDirectory(folder)) {
        continue;
      }
      try (Stream<Path> files = Files.list(folder)) {
        files
            .filter(Files::isRegularFile)
            .filter(file -> file.getFileName().toString().endsWith("." + EXTENSION))
            .forEach(file -> byName.put(file.getFileName().toString(), file));
      } catch (IOException e) {
        LOGGER.warn("Cannot list the guided scripts of {}", folder, e);
      }
    }
    return List.copyOf(byName.values());
  }

  /** The scripts played lately from a file that still exist, the last one first. */
  static List<Path> recent() {
    String kept = GuiUtils.getUICore().getLocalPersistence().getProperty(RECENT, "");
    return kept.lines()
        .filter(line -> !line.isBlank())
        .map(Path::of)
        .filter(Files::isRegularFile)
        .limit(RECENT_MAX)
        .toList();
  }

  private static void remember(Path script) {
    List<String> kept = new ArrayList<>();
    kept.add(script.toAbsolutePath().toString());
    recent().stream().map(Path::toString).filter(path -> !kept.contains(path)).forEach(kept::add);
    GuiUtils.getUICore()
        .getLocalPersistence()
        .setProperty(RECENT, String.join("\n", kept.subList(0, Math.min(RECENT_MAX, kept.size()))));
  }

  private static JMenuItem item(Component parent, Path script) {
    String name = script.getFileName().toString();
    JMenuItem item = new JMenuItem(name.substring(0, name.length() - EXTENSION.length() - 1));
    item.setToolTipText(about(script));
    item.addActionListener(e -> open(parent, script, false));
    return item;
  }

  /** What a script says of itself: its first comment line, or its path. */
  static String about(Path script) {
    try (Stream<String> lines = Files.lines(script, StandardCharsets.UTF_8)) {
      return lines
          .map(String::strip)
          .filter(line -> line.startsWith("#")) // NON-NLS
          .map(line -> line.substring(1).strip())
          .filter(line -> !line.isEmpty())
          .findFirst()
          .map(ScriptValues::withLabels)
          .orElse(script.toString());
    } catch (IOException | java.io.UncheckedIOException e) {
      return script.toString();
    }
  }

  /** Asks for a script and its parameters, then plays it; on the event dispatch thread. */
  public static void choose(Component parent) {
    WProperties persistence = GuiUtils.getUICore().getLocalPersistence();
    SystemFileChooser chooser = new SystemFileChooser(persistence.getProperty(LAST_DIR, ""));
    chooser.setFileSelectionMode(SystemFileChooser.FILES_ONLY);
    chooser.setFileFilter(
        new FileNameExtensionFilter(Messages.getString("Guide.scripts"), EXTENSION));
    if (chooser.showOpenDialog(parent) != SystemFileChooser.APPROVE_OPTION) {
      return;
    }
    File file = chooser.getSelectedFile();
    if (file == null) {
      return;
    }
    if (file.getParentFile() != null) {
      persistence.setProperty(LAST_DIR, file.getParentFile().getPath());
    }
    open(parent, file.toPath(), true);
  }

  /** True for a file with the extension of the scripts. */
  public static boolean isScript(Path file) {
    String name = file.getFileName() == null ? "" : file.getFileName().toString();
    return name.toLowerCase(java.util.Locale.ROOT).endsWith("." + EXTENSION)
        && Files.isRegularFile(file);
  }

  /**
   * Takes the scripts out of files the person dropped on the window or opened: the first one is
   * played as a file chosen in the menu, once the drop has ended, and the others are left out since
   * one guided run is on screen at a time.
   *
   * @return the files that are not scripts, for the caller to open
   */
  public static List<Path> takeScripts(Component parent, List<Path> files) {
    Component owner = parent == null ? null : javax.swing.SwingUtilities.getWindowAncestor(parent);
    // after the drop: a dialog opened inside it would freeze the application the file comes from
    return takeScripts(
        files,
        script ->
            javax.swing.SwingUtilities.invokeLater(
                () -> open(owner == null ? parent : owner, script, true)));
  }

  static List<Path> takeScripts(List<Path> files, java.util.function.Consumer<Path> player) {
    if (files == null || files.stream().noneMatch(GuidedScriptStarter::isScript)) {
      return files;
    }
    List<Path> scripts = files.stream().filter(GuidedScriptStarter::isScript).toList();
    if (scripts.size() > 1) {
      LOGGER.warn("Several scripts dropped, only {} is played", scripts.getFirst());
    }
    player.accept(scripts.getFirst());
    return files.stream().filter(f -> !isScript(f)).toList();
  }

  /**
   * Asks for the parameters of a script, then plays it.
   *
   * @param picked true for a file the person picked, kept with the recent scripts
   */
  static void open(Component parent, Path script, boolean picked) {
    open(parent, script, picked, How.DEFAULT);
  }

  static void open(Component parent, Path script, boolean picked, How pace) {
    WProperties persistence = GuiUtils.getUICore().getLocalPersistence();
    List<String> names;
    List<ScriptStep> steps;
    try {
      steps = ScriptParser.parse(Files.readString(script, StandardCharsets.UTF_8));
      names = ScriptRunner.parameters(steps);
    } catch (IOException | RuntimeException e) {
      failed(parent, e.getMessage());
      return;
    }
    Map<String, String> values = ask(parent, script, names, persistence);
    if (values == null) {
      return;
    }
    boolean guided = isGuided(steps);
    if (!guided && !agreedToRun(parent, script, steps)) {
      return;
    }
    if (picked) {
      remember(script);
    }
    if (guided) {
      start(parent, script, values, pace);
    } else {
      runPlain(parent, script, values);
    }
  }

  private static final java.util.regex.Pattern GUIDE_COMMAND =
      java.util.regex.Pattern.compile("^(\\$\\w+\\s*=\\s*)?guide:"); // NON-NLS

  /**
   * True for a script written to be shown to a person: it has a section, a hint or a caption. Any
   * other script is a batch of commands, run at once with no guide bar.
   */
  static boolean isGuided(List<ScriptStep> steps) {
    return steps.stream()
        .anyMatch(
            step ->
                step.isSection()
                    || step.isHint()
                    || (step.isCommand() && GUIDE_COMMAND.matcher(step.text().strip()).find()));
  }

  /** Asks before a script with no captions runs: nothing on screen shows what it does. */
  private static boolean agreedToRun(Component parent, Path script, List<ScriptStep> steps) {
    long commands = steps.stream().filter(ScriptStep::isCommand).count();
    Object[] options = {Messages.getString("Guide.run"), Messages.getString("Guide.cancel")};
    int answer =
        JOptionPane.showOptionDialog(
            parent,
            Messages.format("Guide.plain_text", script.getFileName(), commands),
            Messages.getString("Guide.plain_title"),
            JOptionPane.DEFAULT_OPTION,
            JOptionPane.QUESTION_MESSAGE,
            null,
            options,
            options[1]);
    return answer == 0;
  }

  /** The number of steps a run answered for, one line each. */
  static long steps(String body) {
    return body == null
        ? 0
        : body.lines().filter(line -> line.strip().startsWith("{\"step\"")).count(); // NON-NLS
  }

  /** What a run that stopped says: its error, else the last line it printed. */
  static String why(CommandResult result) {
    String error = result.error() == null ? "" : result.error().strip();
    if (!error.isEmpty() || result.body() == null) {
      return error;
    }
    return result
        .body()
        .lines()
        .filter(line -> !line.isBlank())
        .reduce((_, last) -> last)
        .orElse("");
  }

  /** Runs a script with no captions off the event dispatch thread, then says how it ended. */
  static void runPlain(Component parent, Path script, Map<String, String> values) {
    CommandManager manager = CommandManager.current();
    if (manager == null) {
      failed(parent, Messages.getString("Guide.commands_not_started"));
      return;
    }
    List<String> argv =
        new ArrayList<>(List.of("script:run", "--json", "--file", script.toString())); // NON-NLS
    values.forEach(
        (name, value) -> {
          argv.add("--set"); // NON-NLS
          argv.add(name + "=" + value);
        });
    Thread.ofVirtual()
        .name("script-start") // NON-NLS
        .start(
            () -> {
              CommandResult result = manager.run(argv, CommandOrigin.LAUNCH_ARGS);
              String name = String.valueOf(script.getFileName());
              SwingUtilities.invokeLater(
                  () -> {
                    if (result.isOk()) {
                      JOptionPane.showMessageDialog(
                          parent,
                          Messages.format("Guide.plain_done", name, steps(result.body())),
                          Messages.getString("Guide.plain_header"),
                          JOptionPane.INFORMATION_MESSAGE);
                    } else {
                      LOGGER.warn("Script {} stopped: {}", script, result.error());
                      JOptionPane.showMessageDialog(
                          parent,
                          Messages.format("Guide.plain_failed", name, why(result)),
                          Messages.getString("Guide.plain_header"),
                          JOptionPane.ERROR_MESSAGE);
                    }
                  });
            });
  }

  /** The value of each parameter of the script, or null when the person gave up. */
  private static Map<String, String> ask(
      Component parent, Path script, List<String> names, WProperties persistence) {
    Map<String, String> values = new LinkedHashMap<>();
    if (names.isEmpty()) {
      return values;
    }
    JPanel form = new JPanel(new GridBagLayout());
    GridBagConstraints c = new GridBagConstraints();
    c.insets = new Insets(3, 3, 3, 3);
    c.anchor = GridBagConstraints.LINE_START;
    Map<String, JTextField> fields = new LinkedHashMap<>();
    for (String name : names) {
      c.gridx = 0;
      c.weightx = 0;
      c.fill = GridBagConstraints.NONE;
      form.add(new JLabel(name), c);
      JTextField field = new JTextField(persistence.getProperty(LAST_VALUE + name, ""), 32);
      c.gridx = 1;
      c.weightx = 1;
      c.fill = GridBagConstraints.HORIZONTAL;
      form.add(field, c);
      fields.put(name, field);
    }
    int answer =
        JOptionPane.showConfirmDialog(
            parent,
            form,
            Messages.format("Guide.parameters", script.getFileName()),
            JOptionPane.OK_CANCEL_OPTION,
            JOptionPane.PLAIN_MESSAGE);
    if (answer != JOptionPane.OK_OPTION) {
      return null;
    }
    fields.forEach(
        (name, field) -> {
          values.put(name, field.getText().strip());
          persistence.setProperty(LAST_VALUE + name, field.getText().strip());
        });
    return values;
  }

  /** Starts the guided run off the event dispatch thread; a refusal is shown to the person. */
  static void start(Component parent, Path script, Map<String, String> values, How pace) {
    CommandManager manager = CommandManager.current();
    if (manager == null) {
      failed(parent, Messages.getString("Guide.commands_not_started"));
      return;
    }
    List<String> argv =
        new ArrayList<>(List.of("script:run", "--guided", "--file", script.toString())); // NON-NLS
    if (pace.assess()) {
      argv.add("--assess"); // NON-NLS
    }
    if (pace.pace() != null) {
      argv.add("--pace"); // NON-NLS
      argv.add(pace.pace());
    }
    values.forEach(
        (name, value) -> {
          argv.add("--set"); // NON-NLS
          argv.add(name + "=" + value);
        });
    Thread.ofVirtual()
        .name("guided-script-start") // NON-NLS
        .start(
            () -> {
              CommandResult result = manager.run(argv, CommandOrigin.LAUNCH_ARGS);
              if (!result.isOk()) {
                LOGGER.warn("Guided script {} not started: {}", script, result.error());
                SwingUtilities.invokeLater(() -> failed(parent, result.error().strip()));
              }
            });
  }

  private static void failed(Component parent, String why) {
    JOptionPane.showMessageDialog(
        parent,
        Messages.format("Guide.not_started", why == null ? "" : why),
        Messages.getString("Guide.header"),
        JOptionPane.ERROR_MESSAGE);
  }
}
