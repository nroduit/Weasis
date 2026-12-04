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
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.io.File;
import java.io.IOException;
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
import org.weasis.core.api.gui.util.AppProperties;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.service.WProperties;
import org.weasis.core.api.util.SiteDocuments;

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
    for (GuideLessons.Lesson lesson : GuideLessons.all(true)) {
      String title = lesson.title();
      int colon = title.indexOf(':');
      JMenuItem item = new JMenuItem(colon > 0 ? title.substring(0, colon).strip() : title);
      item.setToolTipText(title);
      item.addActionListener(e -> run(parent, lesson, false, null));
      menu.add(item);
    }
  }

  /**
   * Starts a lesson; on the event dispatch thread.
   *
   * @param ask true when the lesson was not asked for by the person at the screen (a link): a card
   *     says what the lesson is and where it comes from, and nothing runs before they agree
   * @param pace manual or auto, null for the default
   */
  public static void run(Component parent, GuideLessons.Lesson lesson, boolean ask, String pace) {
    if (ask && !agreed(parent, lesson)) {
      return;
    }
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
  private static boolean agreed(Component parent, GuideLessons.Lesson lesson) {
    String source =
        Messages.getString(
            lesson.source() == GuideLessons.Source.PACKAGED
                ? "Guide.card_packaged" // NON-NLS
                : "Guide.card_site"); // NON-NLS
    String text =
        lesson.title() + "\n\n" + source + "\n" + Messages.getString("Guide.card_restore");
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

  /**
   * Asks for the parameters of a script, then plays it.
   *
   * @param picked true for a file the person picked, kept with the recent scripts
   */
  static void open(Component parent, Path script, boolean picked) {
    open(parent, script, picked, null);
  }

  static void open(Component parent, Path script, boolean picked, String pace) {
    WProperties persistence = GuiUtils.getUICore().getLocalPersistence();
    List<String> names;
    try {
      List<ScriptStep> steps = ScriptParser.parse(Files.readString(script, StandardCharsets.UTF_8));
      names = ScriptRunner.parameters(steps);
    } catch (IOException | RuntimeException e) {
      failed(parent, e.getMessage());
      return;
    }
    Map<String, String> values = ask(parent, script, names, persistence);
    if (values == null) {
      return;
    }
    if (picked) {
      remember(script);
    }
    start(parent, script, values, pace);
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
  static void start(Component parent, Path script, Map<String, String> values, String pace) {
    CommandManager manager = CommandManager.current();
    if (manager == null) {
      failed(parent, "The commands are not started yet");
      return;
    }
    List<String> argv =
        new ArrayList<>(List.of("script:run", "--guided", "--file", script.toString())); // NON-NLS
    if (pace != null) {
      argv.add("--pace"); // NON-NLS
      argv.add(pace);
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
