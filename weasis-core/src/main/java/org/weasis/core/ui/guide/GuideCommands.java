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

import jakarta.json.JsonArrayBuilder;
import jakarta.json.JsonObjectBuilder;
import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.util.List;
import java.util.Optional;
import javax.swing.JMenu;
import org.pf4j.Extension;
import org.weasis.core.api.command.AbstractVerb;
import org.weasis.core.api.command.CommandContext;
import org.weasis.core.api.command.CommandError;
import org.weasis.core.api.command.CommandExtension;
import org.weasis.core.api.command.CommandFailure;
import org.weasis.core.api.command.CommandOrigin;
import org.weasis.core.api.command.ImagePoint;
import org.weasis.core.api.command.ResultSchema;
import org.weasis.core.api.command.Returns;
import org.weasis.core.api.command.ScriptRunner;
import org.weasis.core.api.command.Since;
import org.weasis.core.api.command.Term;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.core.ui.docking.DockableTool;
import org.weasis.core.ui.docking.Shell;
import org.weasis.core.ui.editor.ActionCatalog;
import org.weasis.core.ui.editor.ActionEntry;
import org.weasis.core.ui.editor.image.PaneOptions;
import org.weasis.core.ui.editor.image.ViewCanvas;
import org.weasis.core.ui.util.ToolBarContainer;
import org.weasis.core.ui.util.Toolbar;
import org.weasis.launcher.SourceTexts;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;

/**
 * The {@code guide:} namespace: a text on the screen and what it points at. A script that shows how
 * to proceed, or an agent that explains what it does, writes its captions with it; a guided run
 * ({@code script:run --guided}) holds on each of them until the person at the screen goes on.
 */
@Extension
@Command(
    name = "guide",
    description =
        "Captions for the person at the screen: a text in the guide bar, or a callout next to the"
            + " pane, the tool, the toolbar or the action it points at, which is outlined. A"
            + " caption is plain text in a frame of its own, so it is never taken for a message of"
            + " the application. In a guided run ('script:run --guided') each caption holds the"
            + " script until the person goes on. A place inside the image is pointed at with"
            + " 'view2d:annotate'.",
    subcommands = {
      GuideCommands.Show.class,
      GuideCommands.Clear.class,
      GuideCommands.Info.class,
      GuideCommands.Answer.class,
      GuideCommands.Ask.class,
      GuideCommands.Lessons.class,
      GuideCommands.Result.class,
      GuideCommands.Run.class
    })
@Since("5.0")
public class GuideCommands implements CommandExtension {

  /** Longest text of a caption: a caption is a sentence or two, not a page. */
  static final int MAX_TEXT = 500;

  static final String NOT_VISIBLE = "not-visible"; // NON-NLS

  @Override
  public String getNamespace() {
    return "guide"; // NON-NLS
  }

  @Override
  public Object getCommandModel() {
    return this;
  }

  @Override
  public List<Term> getTerms() {
    return List.of(
        Term.of(
            "caption", // NON-NLS
            "a text shown to the person at the screen by a script or an agent, in the guide bar or"
                + " next to what it points at"),
        Term.of(
            "lesson", // NON-NLS
            "a guided script started by its name: packaged with Weasis, shipped by the site or"
                + " kept by the user"));
  }

  /** What a caption points at, once found on the screen. */
  record Target(String kind, String id, Component component, GuideOverlay.Spot spot) {

    Target(String kind, String id, Component component) {
      this(kind, id, component, null);
    }
  }

  @Command(
      name = "show",
      description =
          "Shows a caption, replacing the one on screen. When it points at something (--pane,"
              + " --view, --tool, --toolbar, --action, or a place of the image with --at) the"
              + " text is a callout next to it and that thing is outlined; without --text only"
              + " the outline is drawn. --pointer and --to draw a pointer that shows where to"
              + " press or what to drag; they move nothing and press nothing. What is not"
              + " on screen cannot be pointed at: the code is not-visible. Returns at once: in a guided run"
              + " the script is held after the verb, until the person goes on or, at the automatic"
              + " pace, for --seconds.")
  @Since("5.0")
  static class Show extends AbstractVerb implements Returns {

    @Option(
        names = "--text",
        paramLabel = "<text>",
        description = "The caption, plain text, 500 characters at most.")
    String text;

    @Option(
        names = "--title",
        paramLabel = "<text>",
        description = "A short line in bold above the text.")
    String title;

    @Option(
        names = "--seconds",
        paramLabel = "<s>",
        description =
            "How long the caption holds a guided run at the automatic pace, or stays on screen"
                + " outside a run (default: a reading time from the length of the text; outside a"
                + " run, until it is replaced or closed). 0 for a caption that does not hold.")
    Double seconds;

    @Mixin PaneOptions pane;

    @Option(
        names = "--tool",
        paramLabel = "<tool-id>",
        description = "Points at this tool panel, id from 'workspace:panel'.")
    String tool;

    @Option(
        names = "--toolbar",
        paramLabel = "<toolbar-id>",
        description = "Points at this toolbar, id from the state the 'ui' verbs return.")
    String toolbar;

    @Option(
        names = "--action",
        paramLabel = "<action-id>",
        description =
            "Points at the button of this action, or at the menu that holds it, id from"
                + " 'ui:actions'.")
    String action;

    @Option(
        names = "--at",
        paramLabel = "<image-point>",
        description =
            "Points at this place of the image of the pane: a ring that follows the image under"
                + " a zoom, a pan or a scroll, with the callout next to it.")
    ImagePoint at;

    @Option(
        names = "--to",
        paramLabel = "<image-point>",
        description =
            "With --at, shows a drag from --at to this place of the image: a drawn pointer"
                + " travels it three times with the button held, for a gesture the person is"
                + " about to make.")
    ImagePoint to;

    @Option(
        names = "--pointer",
        description =
            "Draws a pointer that travels to what the caption points at, from what the caption"
                + " before pointed at, and presses there.")
    boolean pointer;

    @Option(
        names = "--open",
        description =
            "With --action, opens the menu down to the entry of the action, which is highlighted,"
                + " instead of outlining the menu only.")
    boolean open;

    @Option(
        names = "--dim",
        description = "Darkens the rest of the window around what the caption points at.")
    boolean dim;

    @Option(
        names = "--pulse",
        description = "Animates the outline twice, for what is about to be pressed.")
    boolean pulse;

    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field("shown", boolean.class, "Whether the caption is on screen.") // NON-NLS
          .field("holds", boolean.class, "Whether it holds a guided run.") // NON-NLS
          .field(
              "readingMs", // NON-NLS
              long.class,
              "How long it holds at the automatic pace, in milliseconds.")
          .field("at", Object.class, "What it points at, when it points.") // NON-NLS
          .field("at.kind", String.class, "pane, view, tool, toolbar or action") // NON-NLS
          .field("at.id", String.class, "the id of what it points at") // NON-NLS
          .build();
    }

    @Override
    protected void run() {
      boolean hasText = text != null && !text.isBlank();
      int targets =
          (pane.isGiven() || at != null ? 1 : 0)
              + (tool == null ? 0 : 1)
              + (toolbar == null ? 0 : 1)
              + (action == null ? 0 : 1);
      if (targets > 1) {
        throw invalid(
            "a caption points at one thing: --pane/--view, --tool, --toolbar or --action");
      }
      if (!hasText && targets == 0) {
        throw invalid("a caption has a --text, something to point at, or both");
      }
      if (hasText && text.length() > MAX_TEXT) {
        throw invalid("--text is " + MAX_TEXT + " characters at most, got " + text.length());
      }
      if (title != null && title.length() > 80) {
        throw invalid("--title is 80 characters at most");
      }
      if (seconds != null && (seconds < 0 || seconds > 600)) {
        throw invalid("--seconds is between 0 and 600");
      }
      if ((dim || pulse || pointer) && targets == 0) {
        throw invalid("--dim, --pulse and --pointer need something to point at");
      }
      if (to != null && at == null) {
        throw invalid("--to is the end of a drag that starts at --at");
      }
      if (open && (action == null || !action.startsWith("menu/"))) { // NON-NLS
        throw invalid("--open goes with the --action of a menu");
      }
      // a script that runs with nobody to read it, or an instance with no window, draws nothing
      boolean drawn = !ScriptRunner.isPlainRunActive() && !GraphicsEnvironment.isHeadless();
      Target target =
          targets == 0 || GraphicsEnvironment.isHeadless()
              ? null
              : GuiExecutor.invokeAndRethrow(this::resolve);
      GuideService.Caption caption =
          new GuideService.Caption(
              hasText ? text.strip() : null,
              title == null || title.isBlank() ? null : title.strip(),
              target == null ? null : target.component(),
              dim,
              pulse,
              seconds,
              target == null ? null : target.spot(),
              pointer,
              null);
      boolean shown =
          drawn
              && GuiExecutor.invokeAndRethrow(
                  () -> {
                    if (GuiUtils.getUICore().getApplicationWindow() == null) {
                      return false;
                    }
                    javax.swing.JComponent menu =
                        open && target != null && target.component() instanceof JMenu top
                            ? GuideMenus.open(top, action)
                            : null;
                    GuideService.get()
                        .show(menu == null ? caption : caption.on(menu, GuideMenus.closer(menu)));
                    return true;
                  });
      JsonObjectBuilder json =
          JsonUtil.createObjectBuilder()
              .add("shown", shown) // NON-NLS
              .add("holds", caption.holds()) // NON-NLS
              .add("readingMs", caption.readingMs()); // NON-NLS
      if (target != null) {
        json.add(
            "at", // NON-NLS
            JsonUtil.createObjectBuilder()
                .add("kind", target.kind()) // NON-NLS
                .add("id", target.id())); // NON-NLS
      }
      print(json.build().toString());
    }

    /** Finds the target on the screen, on the event dispatch thread. */
    private Target resolve() {
      Target found;
      if (tool != null) {
        found = new Target("tool", tool, toolComponent(tool)); // NON-NLS
      } else if (toolbar != null) {
        found = new Target("toolbar", toolbar, toolbarComponent(toolbar)); // NON-NLS
      } else if (action != null) {
        ActionEntry entry =
            ActionCatalog.find(action)
                .orElseThrow(
                    () ->
                        CommandFailure.unknownHandle(
                            "Unknown action id: " + action, "ui:actions")); // NON-NLS
        found = new Target("action", action, entry.anchor()); // NON-NLS
      } else {
        PaneOptions.Pane resolved =
            pane.resolvePane()
                .orElseThrow(
                    () ->
                        new CommandFailure(
                            CommandError.of(
                                CommandError.NOT_APPLICABLE, "No image view is selected")));
        ViewCanvas<?> view = resolved.view();
        found =
            at != null
                ? new Target(
                    "pane", // NON-NLS
                    String.valueOf(resolved.container().getImagePanels().indexOf(view) + 1),
                    view.getJComponent(),
                    new GuideOverlay.Spot(
                        () -> view.getMouseCoordinatesFromImage(at.x(), at.y()),
                        to == null
                            ? null
                            : () -> view.getMouseCoordinatesFromImage(to.x(), to.y())))
                : pane.hasPane()
                    ? new Target(
                        "pane", // NON-NLS
                        String.valueOf(
                            resolved.container().getImagePanels().indexOf(resolved.view()) + 1),
                        resolved.view().getJComponent())
                    : new Target(
                        "view", resolved.container().viewId(), resolved.container()); // NON-NLS
      }
      if (found.component() == null || !found.component().isShowing()) {
        throw new CommandFailure(
            CommandError.of(
                NOT_VISIBLE,
                "The "
                    + found.kind()
                    + " '"
                    + found.id()
                    + "' is not on screen; show it first"
                    + switch (found.kind()) {
                      case "tool" -> " with workspace:panel --tool or ui:reveal --tool"; // NON-NLS
                      case "toolbar" -> " with ui:reveal --toolbar"; // NON-NLS
                      case "action" -> ", or point at its toolbar or its tool"; // NON-NLS
                      default -> " with workspace:select"; // NON-NLS
                    }));
      }
      return found;
    }

    private static Component toolComponent(String id) {
      Shell shell = Shell.current();
      Optional<DockableTool> found = Optional.empty();
      if (shell != null) {
        found = shell.tools().tool(id).or(() -> shell.explorer().tool(id));
      }
      return found
          .orElseThrow(
              () -> CommandFailure.unknownHandle("Unknown tool id: " + id, "workspace:panel"))
          .getToolComponent();
    }

    private static Component toolbarComponent(String id) {
      ToolBarContainer container = GuiUtils.getUICore().getToolbarContainer();
      List<Toolbar> bars = container == null ? List.of() : container.getRegisteredToolBars();
      return bars.stream()
          .filter(bar -> id.equals(bar.getToolbarId()))
          .findFirst()
          .orElseThrow(
              () -> CommandFailure.unknownHandle("Unknown toolbar id: " + id, "ui:profiles"))
          .getComponent();
    }
  }

  /** The state of the bar, as both verbs below return it. */
  static String barJson() {
    GuideService.BarState bar =
        GraphicsEnvironment.isHeadless()
            ? new GuideService.BarState("none", "", 0, 0, "", "", List.of()) // NON-NLS
            : GuiExecutor.invokeAndRethrow(() -> GuideService.get().state());
    JsonObjectBuilder json = JsonUtil.createObjectBuilder().add("state", bar.state()); // NON-NLS
    if (!"none".equals(bar.state())) { // NON-NLS
      json.add("script", bar.script()) // NON-NLS
          .add("section", bar.section()) // NON-NLS
          .add("sections", bar.sections()) // NON-NLS
          .add("title", bar.title()) // NON-NLS
          .add("text", bar.text()); // NON-NLS
    }
    jakarta.json.JsonArrayBuilder choices = JsonUtil.createArrayBuilder();
    bar.choices().forEach(choices::add);
    return json.add("choices", choices).build().toString(); // NON-NLS
  }

  static ResultSchema barSchema() {
    return ResultSchema.of()
        .field(
            "state", // NON-NLS
            String.class,
            "none (no guided run), working, hold, turn (the person acts), ask (a question is on"
                + " screen), failed or finished")
        .field("script", String.class, "file name of the guided script") // NON-NLS
        .field("section", int.class, "index of the section being played, from 1") // NON-NLS
        .field("sections", int.class, "number of sections of the script") // NON-NLS
        .field("title", String.class, "title of the section being played") // NON-NLS
        .field("text", String.class, "the text of the bar") // NON-NLS
        .field("choices", String[].class, "what guide:answer takes now") // NON-NLS
        .build();
  }

  @Command(
      name = "info",
      description =
          "Describes the guide bar of the guided run on screen: the section being played, whether"
              + " the run holds, waits for the person or has ended, and the choices its buttons"
              + " offer now.")
  @Since("5.0")
  static class Info extends AbstractVerb implements Returns {

    @Override
    public ResultSchema result() {
      return barSchema();
    }

    @Override
    protected void run() {
      print(barJson());
    }
  }

  @Command(
      name = "result",
      description =
          "Returns how the last quiz that ended in this instance went: the script, the mode, the"
              + " score, and each checked section with its outcome and the answers given to its"
              + " questions. It says nothing of who played it and nothing of the images. The"
              + " person saves the same document from the guide bar when the quiz ends.")
  @Since("5.0")
  static class Result extends AbstractVerb implements Returns {

    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field("kind", String.class, "weasis-quiz-result") // NON-NLS
          .field("version", int.class, "the version of this document") // NON-NLS
          .field("script", String.class, "the file name of the script") // NON-NLS
          .field("mode", String.class, "learning or assessment") // NON-NLS
          .field("started", String.class, "when the run began, ISO 8601") // NON-NLS
          .field("ended", String.class, "when it ended, ISO 8601") // NON-NLS
          .field("weasis", String.class, "the version of Weasis") // NON-NLS
          .field("score", "object", "the count of sections by outcome") // NON-NLS
          .field("score.firstTry", int.class, "passed with no failed check") // NON-NLS
          .field("score.helped", int.class, "passed after a failed check") // NON-NLS
          .field("score.shown", int.class, "the demonstration was played") // NON-NLS
          .field("score.notDone", int.class, "left without passing") // NON-NLS
          .field("sections", "array", "the checked sections, in order") // NON-NLS
          .field("sections[].section", int.class, "the section, from 1") // NON-NLS
          .field("sections[].title", String.class, "its title") // NON-NLS
          .field(
              "sections[].outcome", String.class, "first-try, helped, shown or not-done") // NON-NLS
          .field("sections[].failures", int.class, "the checks that failed in it") // NON-NLS
          .field("sections[].answers", "array", "the answers given to its questions") // NON-NLS
          .build();
    }

    @Override
    protected void run() {
      QuizResult last = GuideService.lastResult();
      if (last == null) {
        throw new CommandFailure(
            CommandError.of(CommandError.NOT_APPLICABLE, "No quiz has ended in this instance yet"));
      }
      print(last.toJson().toString());
    }
  }

  @Command(
      name = "lessons",
      description =
          "Lists the lessons that 'guide:run' starts by name: the guided scripts packaged with"
              + " Weasis, those of the site (config/guides of its resources package) and those of"
              + " the user (guides of the settings folder). A lesson of the site replaces the"
              + " packaged one of its name, and one of the user replaces both.")
  @Since("5.0")
  static class Lessons extends AbstractVerb implements Returns {

    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field("lessons", "array", "the lessons, one per name") // NON-NLS
          .field("lessons[].name", String.class, "what guide:run --lesson takes") // NON-NLS
          .field("lessons[].title", String.class, "the first comment line of the script") // NON-NLS
          .field("lessons[].source", String.class, "packaged, site or user") // NON-NLS
          .field(
              "lessons[].topic", // NON-NLS
              String.class,
              "the topic the lesson is listed under, empty when it names none") // NON-NLS
          .field(
              "lessons[].tool", // NON-NLS
              String.class,
              "the tool panel the lesson is about, empty when it names none") // NON-NLS
          .build();
    }

    @Override
    protected void run() {
      JsonArrayBuilder lessons = JsonUtil.createArrayBuilder();
      for (GuideLessons.Lesson lesson : GuideLessons.all(false)) {
        lessons.add(lessonJson(lesson));
      }
      print(JsonUtil.createObjectBuilder().add("lessons", lessons).build().toString()); // NON-NLS
    }
  }

  static JsonObjectBuilder lessonJson(GuideLessons.Lesson lesson) {
    return JsonUtil.createObjectBuilder()
        .add("name", lesson.name()) // NON-NLS
        .add("title", SourceTexts.of(lesson.title())) // NON-NLS
        .add("source", lesson.source().word()) // NON-NLS
        .add("topic", lesson.topic()) // NON-NLS
        .add("tool", lesson.tool()); // NON-NLS
  }

  @Command(
      name = "run",
      description =
          "Starts a lesson of 'guide:lessons' by its name, as a guided run that the person at the"
              + " screen paces from the guide bar; the call answers at once. This is the one guide"
              + " verb a weasis:// link may call: a link starts only a lesson packaged with Weasis"
              + " or shipped by the site, never a file of the user, and the person is asked first"
              + " on a card that says what the lesson is and where it comes from.")
  @Since("5.0")
  static class Run extends AbstractVerb implements Returns {

    @Option(
        names = "--lesson",
        required = true,
        paramLabel = "<lesson-name>",
        description = "A name from 'lessons'.")
    @Since("5.0")
    String lesson;

    @Option(
        names = "--pace",
        paramLabel = "<pace>",
        description =
            "What ends the hold of a caption: manual, the person goes on (the default); auto, the"
                + " reading time of the caption.")
    @Since("5.0")
    String pace;

    @Option(
        names = "--assess",
        description =
            "Plays the lesson as an assessment: a failed check gets no hint, no second try and no"
                + " demonstration, it is counted and the run goes on. The person is told so on"
                + " the card before the run.")
    @Since("5.0")
    boolean assess;

    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field("name", String.class, "the lesson") // NON-NLS
          .field("title", String.class, "the first comment line of the script") // NON-NLS
          .field("source", String.class, "packaged, site or user") // NON-NLS
          .field("topic", String.class, "the topic the lesson is listed under") // NON-NLS
          .field("tool", String.class, "the tool panel the lesson is about") // NON-NLS
          .field("asked", boolean.class, "true when the person is asked first, as for a link")
          .build();
    }

    @Override
    protected void run() {
      if (pace != null && !pace.equals("manual") && !pace.equals("auto")) { // NON-NLS
        throw invalid("--pace is manual or auto");
      }
      if (!GuideLessons.isName(lesson)) {
        throw invalid("--lesson is a name from 'guide:lessons', not a path");
      }
      CommandContext context = CommandContext.isBound() ? CommandContext.current() : null;
      boolean link = context != null && context.origin() == CommandOrigin.URI;
      GuideLessons.Lesson found =
          GuideLessons.find(lesson, link)
              .orElseThrow(
                  () ->
                      new CommandFailure(
                          CommandError.of(
                              CommandError.UNKNOWN_HANDLE,
                              "No lesson named '" + lesson + "'; see guide:lessons")));
      if (GraphicsEnvironment.isHeadless() || GuiUtils.getUICore().getApplicationWindow() == null) {
        throw new CommandFailure(
            CommandError.of(CommandError.NOT_APPLICABLE, "No window to show a lesson in"));
      }
      String barState = GuiExecutor.invokeAndRethrow(() -> GuideService.get().state().state());
      if (!"none".equals(barState)) { // NON-NLS
        throw new CommandFailure(
            CommandError.of(
                CommandError.NOT_APPLICABLE, "A guided run is on screen; close it first"));
      }
      javax.swing.SwingUtilities.invokeLater(
          () ->
              GuidedScriptStarter.run(
                  GuiUtils.getUICore().getApplicationWindow(),
                  found,
                  link,
                  new GuidedScriptStarter.How(pace, assess)));
      print(lessonJson(found).add("asked", link || assess).build().toString()); // NON-NLS
    }
  }

  @Command(
      name = "ask",
      description =
          "Asks the person a question in the bar of a guided run, with one button per choice, and"
              + " returns the choice pressed: a step of a quiz, whose answer a script keeps in a"
              + " variable and checks with @expect. It waits until the person answers or stops the"
              + " run. Refused when no guided run is on screen.")
  @Since("5.0")
  static class Ask extends AbstractVerb implements Returns {

    @Option(
        names = "--text",
        required = true,
        paramLabel = "<text>",
        description = "The question, plain text, 500 characters at most.")
    String text;

    @Option(
        names = "--title",
        paramLabel = "<text>",
        description = "A short line in bold above the question.")
    String title;

    @Option(
        names = "--choice",
        required = true,
        paramLabel = "<text>",
        description = "A possible answer, 60 characters at most; given two to six times.")
    List<String> choices;

    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field(
              "answer", // NON-NLS
              int.class,
              "index of the choice pressed, from 1; 0 when the person stopped the run")
          .field("text", String.class, "the choice pressed, empty when none") // NON-NLS
          .build();
    }

    @Override
    protected void run() {
      if (choices.size() < 2 || choices.size() > 6) {
        throw new CommandFailure(
            CommandError.of(CommandError.USAGE, "A question has two to six --choice"));
      }
      if (text.length() > 500 || choices.stream().anyMatch(c -> c.isBlank() || c.length() > 60)) {
        throw new CommandFailure(
            CommandError.of(
                CommandError.USAGE, "The question has 500 characters at most, a choice 1 to 60"));
      }
      if (GraphicsEnvironment.isHeadless() || !GuideService.get().isGuiding()) {
        throw new CommandFailure(
            CommandError.of(
                CommandError.NOT_APPLICABLE,
                "guide:ask is a step of a guided script, and no guided run is on screen"));
      }
      int answer;
      try {
        answer = GuideService.get().ask(title, text, choices);
      } catch (IllegalStateException e) {
        throw new CommandFailure(CommandError.of(CommandError.NOT_APPLICABLE, e.getMessage()));
      }
      print(
          JsonUtil.createObjectBuilder()
              .add("answer", answer) // NON-NLS
              .add("text", answer > 0 ? choices.get(answer - 1) : "") // NON-NLS
              .build()
              .toString());
    }
  }

  @Command(
      name = "answer",
      description =
          "Presses a button of the guide bar, as the person at the screen would, for a presenter"
              + " who paces a guided run from another device: next goes on (or skips a wait),"
              + " restart plays the section again, show plays the demonstration of a section whose"
              + " check failed, a number answers the question on screen, stop ends the run, close"
              + " removes the bar of a run that has ended. Refused when the bar does not offer that choice now, see"
              + " 'guide:info'.")
  @Since("5.0")
  static class Answer extends AbstractVerb implements Returns {

    @picocli.CommandLine.Parameters(
        index = "0",
        paramLabel = "<choice>",
        description =
            "next, restart, show (the demonstration, after a failed check), stop, close, or the"
                + " number of a choice of the question on screen.")
    String choice;

    @Override
    public ResultSchema result() {
      return barSchema();
    }

    @Override
    protected void run() {
      boolean pressed =
          !GraphicsEnvironment.isHeadless()
              && GuiExecutor.invokeAndRethrow(() -> GuideService.get().answer(choice));
      if (!pressed) {
        throw new CommandFailure(
            CommandError.of(
                CommandError.NOT_APPLICABLE,
                "The guide bar does not offer '" + choice + "' now; see guide:info"));
      }
      print(barJson());
    }
  }

  @Command(
      name = "clear",
      description =
          "Removes the caption on screen and the outline of its target; the bar of a guided run"
              + " stays.")
  @Since("5.0")
  static class Clear extends AbstractVerb {

    @Override
    protected void run() {
      if (!GraphicsEnvironment.isHeadless()) {
        GuiExecutor.invokeAndRethrow(() -> GuideService.get().clear());
      }
      print(JsonUtil.createObjectBuilder().add("shown", false).build().toString()); // NON-NLS
    }
  }
}
