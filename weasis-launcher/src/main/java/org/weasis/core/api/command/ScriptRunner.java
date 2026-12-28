/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.api.command;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Runs the steps of a script, one after the other, through the same {@link CommandManager} as a
 * single call: a script gains no right, it only saves turns. Each step is answered as it finishes,
 * as one JSON object per line, and the run ends with a summary; the status of the run is that of
 * its first failing step.
 */
public final class ScriptRunner {

  /** What a run may change about its pace and its extent. */
  public record Options(
      boolean keepGoing,
      long delayMillis,
      int from,
      int to,
      long timeoutSeconds,
      boolean brief,
      boolean assumeYes,
      String label,
      Boolean rollback,
      long stepTimeoutSeconds) {

    /** The options of a run that gives no limit to a step. */
    public Options(
        boolean keepGoing,
        long delayMillis,
        int from,
        int to,
        long timeoutSeconds,
        boolean brief,
        boolean assumeYes,
        String label,
        Boolean rollback) {
      this(keepGoing, delayMillis, from, to, timeoutSeconds, brief, assumeYes, label, rollback, 0);
    }

    /** The options of a run that keeps no label and decides the rollback by its origin. */
    public Options(
        boolean keepGoing,
        long delayMillis,
        int from,
        int to,
        long timeoutSeconds,
        boolean brief,
        boolean assumeYes) {
      this(keepGoing, delayMillis, from, to, timeoutSeconds, brief, assumeYes, null, null);
    }

    public static Options defaults() {
      return new Options(false, 0, 0, Integer.MAX_VALUE, 0, false, false);
    }
  }

  /** What a step did, in the order a report needs it. */
  private static final org.slf4j.Logger LOGGER =
      org.slf4j.LoggerFactory.getLogger(ScriptRunner.class);

  public record StepResult(
      int step, int line, String command, int status, long elapsedMs, String body, String error) {

    public boolean isOk() {
      return status == CommandResult.OK;
    }
  }

  /** The name a wait step binds the event it received to: {@code ${event.seq}}. */
  public static final String EVENT_VARIABLE = "event"; // NON-NLS

  private static final Duration DEFAULT_WAIT = Duration.ofSeconds(30);

  private final CommandManager manager;
  private final CommandOrigin origin;

  /** The sequence number before the last command step ran: what a wait considers "after". */
  private long watermark;

  /** The checkpoint taken before the first step, when the display could be captured. */
  private String checkpointId;

  /** Whether the display was rolled back to the checkpoint after a failing step. */
  private boolean rolledBack;

  /** What the rollback could not restore, one line each. */
  private List<String> notRestored = List.of();

  /** The bar of a guided run, or null for a run that waits for nobody. */
  private ScriptGuide.Session session;

  /** True when the guided run is an assessment: a failed check is counted and the run goes on. */
  private boolean assess;

  /**
   * Plays the guided run as an assessment: in a section, a failed check or a turn that ran out of
   * time gets no hint, no second try and no demonstration; it is counted as not done and the run
   * goes on with the next section.
   */
  public ScriptRunner assess(boolean assess) {
    this.assess = assess;
    return this;
  }

  /** The sections a run is limited to, counted from 1; the lines before the first always run. */
  private int fromSection = 1;

  private int toSection = Integer.MAX_VALUE;

  /** What the person asked for during the step that just ran (a pause, a wait), or null. */
  private volatile ScriptGuide.Choice pending;

  private boolean stopped;
  private int restarts;

  /** The guided run under way, for the pause of a script to be cut short by the person. */
  private static volatile ScriptRunner guidedRun; // NOSONAR only the reference is shared

  /** Runs that wait for nobody and are under way: a caption has no reader then. */
  private static final java.util.concurrent.atomic.AtomicInteger PLAIN_RUNS =
      new java.util.concurrent.atomic.AtomicInteger();

  public ScriptRunner(CommandManager manager, CommandOrigin origin) {
    this.manager = manager;
    this.origin = origin;
    this.watermark = manager.eventBus().lastSequence();
  }

  /** Makes the run a guided one: it holds where the session says, and a failure asks the person. */
  public ScriptRunner guided(ScriptGuide.Session guide) {
    this.session = guide;
    return this;
  }

  /** Limits the run to these sections, counted from 1; the preparation always runs. */
  public ScriptRunner sections(int from, int to) {
    this.fromSection = Math.max(1, from);
    this.toSection = to;
    return this;
  }

  /** True when the person ended a guided run before its last line. */
  public boolean stopped() {
    return stopped;
  }

  /** How many times a section was played again. */
  public int restarts() {
    return restarts;
  }

  /**
   * True while a script runs with nobody to read it (a test, a batch): the verbs that show a
   * caption draw nothing then, so the same file is a lesson and a test.
   */
  public static boolean isPlainRunActive() {
    return PLAIN_RUNS.get() > 0;
  }

  /**
   * Waits as {@code script:pause} asks. In a guided run the person can cut the pause short, or stop
   * there; elsewhere it is a plain sleep.
   */
  public static void pause(long millis) {
    ScriptRunner run = guidedRun;
    if (run != null && run.session != null) {
      run.pending = run.session.pause(millis);
    } else {
      sleep(millis);
    }
  }

  /** A section of a script: its index from 1, its title and the line that opens it. */
  public record Section(int index, String title, int line, int end) {

    /** True for a line of this section, from its title to the next title or the {@code @end}. */
    public boolean holds(int at) {
      return line <= at && at < end;
    }
  }

  /** The sections of a script, in order. */
  public static List<Section> sections(List<ScriptStep> steps) {
    List<Section> sections = new ArrayList<>();
    for (ScriptStep step : steps) {
      if (step.isSection() || step.isEnd()) {
        if (!sections.isEmpty()) {
          Section open = sections.removeLast();
          sections.add(
              new Section(
                  open.index(), open.title(), open.line(), Math.min(open.end(), step.line())));
        }
        if (step.isSection()) {
          sections.add(
              new Section(
                  sections.size() + 1,
                  ScriptValues.withLabels(step.text()),
                  step.line(),
                  Integer.MAX_VALUE));
        }
      }
    }
    return sections;
  }

  /** The section a line belongs to, or null for a line above the first section or below the end. */
  public static Section sectionAt(List<Section> sections, int line) {
    for (Section section : sections) {
      if (section.holds(line)) {
        return section;
      }
    }
    return null;
  }

  /**
   * Parses every step against the models without resolving or running anything: the grammar of each
   * step, its command, its quotes, and the references that name a step the script assigns later (a
   * name the script never assigns is a parameter, see {@link #parameters}).
   */
  public List<String> check(List<ScriptStep> steps) {
    List<String> problems = new ArrayList<>();
    Map<String, Integer> assignedAt = new HashMap<>();
    for (ScriptStep step : steps) {
      if (step.variable() != null) {
        assignedAt.putIfAbsent(step.variable(), step.line());
      }
    }
    Set<String> assigned = new HashSet<>();
    for (int i = 0; i < steps.size(); i++) {
      ScriptStep step = steps.get(i);
      String text = step.text();
      for (String reference : ScriptValues.unknownLabels(text)) {
        problems.add(
            "line " + step.line() + ": no text of the interface at '${" + reference + "}'");
      }
      if (step.isSection()) {
        if (text.isEmpty()) {
          problems.add("line " + step.line() + ": a section has a title: @section \"<title>\"");
        }
        if (i + 1 == steps.size() || steps.get(i + 1).isSection() || steps.get(i + 1).isEnd()) {
          problems.add("line " + step.line() + ": the section has no line");
        }
        if (steps.subList(0, i).stream().anyMatch(ScriptStep::isEnd)) {
          problems.add("line " + step.line() + ": no section opens below @end");
        }
        continue;
      }
      if (step.isEnd()) {
        if (!text.isEmpty()) {
          problems.add("line " + step.line() + ": @end takes nothing");
        }
        if (steps.subList(0, i).stream().noneMatch(ScriptStep::isSection)) {
          problems.add("line " + step.line() + ": @end closes a section, and none is open");
        }
        if (steps.subList(0, i).stream().anyMatch(ScriptStep::isEnd)) {
          problems.add("line " + step.line() + ": a script has one @end");
        }
        continue;
      }
      if (step.isShow()) {
        int opened = -1;
        for (int k = i - 1; k >= 0 && opened < 0; k--) {
          if (steps.get(k).isEnd()) {
            break;
          }
          if (steps.get(k).isSection()) {
            opened = k;
          }
        }
        if (opened < 0) {
          problems.add("line " + step.line() + ": @show is the demonstration of a section");
        } else {
          List<ScriptStep> above = steps.subList(opened + 1, i);
          if (above.stream().anyMatch(ScriptStep::isShow)) {
            problems.add("line " + step.line() + ": a section has one @show");
          }
          if (above.stream().noneMatch(s -> s.isExpectation() || s.isWait())) {
            problems.add("line " + step.line() + ": @show comes after a check (@expect or @wait)");
          }
        }
        if (!text.isEmpty() && !text.matches("[1-9]\\d?")) { // NON-NLS
          problems.add("line " + step.line() + ": @show takes a number of failures, or nothing");
        }
        if (i + 1 == steps.size() || steps.get(i + 1).isSection() || steps.get(i + 1).isEnd()) {
          problems.add("line " + step.line() + ": the demonstration has no line");
        }
        continue;
      }
      if (step.isHint()) {
        if (text.isEmpty()) {
          problems.add("line " + step.line() + ": a hint has a text: @hint \"<text>\"");
        }
        if (i == 0 || !(steps.get(i - 1).isExpectation() || steps.get(i - 1).isWait())) {
          problems.add(
              "line " + step.line() + ": a hint follows the @expect or the @wait it explains");
        }
        continue;
      }
      if (unterminatedQuote(text)) {
        problems.add("line " + step.line() + ": unterminated quote");
      }
      for (String name : referencedNames(text)) {
        Integer later = assignedAt.get(name);
        if (!assigned.contains(name) && later != null && later >= step.line()) {
          problems.add(
              "line "
                  + step.line()
                  + ": '${"
                  + name
                  + "}' is used before line "
                  + later
                  + " assigns it");
        }
      }
      if (step.isWait()) {
        assigned.add(EVENT_VARIABLE);
      }
      if (step.variable() != null) {
        assigned.add(step.variable());
      }
      if (step.isExpectation()) {
        try {
          if (ScriptExpectation.presence(text) == null) {
            ScriptExpectation.parse(withoutReferences(text));
          }
        } catch (IllegalArgumentException e) {
          problems.add("line " + step.line() + ": " + e.getMessage());
        }
        continue;
      }
      if (step.isWait()) {
        try {
          Wait.parse(withoutReferences(text));
        } catch (IllegalArgumentException e) {
          problems.add("line " + step.line() + ": " + e.getMessage());
        }
        continue;
      }
      List<String> argv = tokens(withUnknownValues(text));
      if (argv.isEmpty()) {
        problems.add("line " + step.line() + ": empty command");
        continue;
      }
      String command = argv.getFirst();
      if (nestedScript(command)) {
        problems.add("line " + step.line() + ": a script does not run a script");
      } else if (!manager.knows(command)) {
        problems.add("line " + step.line() + ": unknown command '" + command + "'");
      } else if (!step.isFailureExpected()) {
        // a step that must be refused may be wrong on purpose: only its verb is checked
        manager
            .problem(argv)
            .ifPresent(problem -> problems.add("line " + step.line() + ": " + problem));
      }
    }
    return problems;
  }

  /**
   * Runs the steps, handing each result to {@code report} as it finishes.
   *
   * @return the results, in order; a section that was played again keeps its last attempt only
   */
  public List<StepResult> run(
      List<ScriptStep> steps, ScriptValues values, Options options, Consumer<StepResult> report) {
    boolean guided = session != null;
    if (guided) {
      guidedRun = this;
    } else {
      PLAIN_RUNS.incrementAndGet();
    }
    try {
      return play(steps, values, options, report);
    } finally {
      if (guided) {
        guidedRun = null;
      } else {
        PLAIN_RUNS.decrementAndGet();
      }
    }
  }

  private List<StepResult> play(
      List<ScriptStep> steps, ScriptValues values, Options options, Consumer<StepResult> report) {
    List<StepResult> results = new ArrayList<>();
    long start = System.nanoTime();
    boolean failed = false;
    boolean first = true;
    int section = 0;
    // where the section being played starts, to play it again
    int sectionStep = -1;
    int sectionResults = 0;
    ScriptValues sectionValues = null;
    String sectionCheckpoint = null;
    Outcome outcome = null;
    boolean showing = false;
    for (int i = 0; i < steps.size(); i++) {
      ScriptStep step = steps.get(i);
      int number = i + 1;
      if (showing && (step.isSection() || step.isEnd())) {
        // the demonstration is over: the person does it themselves, from the start of the section
        showing = false;
        if (sectionCheckpoint != null) {
          session.notRestored(rollbackTo(sectionCheckpoint));
        }
        values.restore(sectionValues);
        while (results.size() > sectionResults) {
          results.removeLast();
        }
        watermark = manager.eventBus().lastSequence();
        section--;
        i = sectionStep - 1;
        continue;
      }
      if ((step.isSection() || step.isEnd()) && sectionStep >= 0 && i != sectionStep) {
        scored(steps, sectionStep, outcome);
        outcome = null;
      }
      if (step.isSection()) {
        section++;
      } else if (step.isEnd()) {
        // the closing lines are played like the preparation, and never again with a section
        section = 0;
        sectionStep = -1;
        sectionValues = null;
        sectionCheckpoint = null;
      }
      if (number <= options.from()
          || number > options.to()
          || (section > 0 && (section < fromSection || section > toSection))) {
        continue;
      }
      if (step.isShow() && !showing) {
        // the checks passed, or nobody asked: the demonstration is not played
        i = boundary(steps, i) - 1;
        continue;
      }
      if (first) {
        openTransaction(options);
      }
      if (options.delayMillis() > 0 && !first) {
        sleep(options.delayMillis());
      }
      first = false;
      if (step.isSection()) {
        if (i != sectionStep) {
          // a new section, not the same one played again: its count starts
          outcome = new Outcome();
        }
        sectionStep = i;
        sectionResults = results.size();
        sectionValues = values.snapshot();
        sectionCheckpoint = session == null ? null : checkpoint("section " + section);
        entered(section, step, values, options);
      }
      pending = null;
      StepResult result = one(step, number, values, options, start);
      results.add(result);
      report.accept(result);
      if (session != null && result.isOk() && step.kind() == ScriptStep.Kind.COMMAND) {
        drawn(result);
      }
      if (session != null && result.isOk() && step.isCommand() && !showing) {
        answered(step, values, outcome);
      }
      if (session != null) {
        ScriptGuide.Choice choice = pending;
        if (choice == null) {
          if (result.isOk()) {
            choice = step.isCommand() ? session.settle(waitFollows(steps, i)) : null;
          } else if (assess && sectionStep >= 0 && (step.isExpectation() || step.isWait())) {
            // an assessment: nobody is asked, the task is not done and the next one comes
            if (outcome != null) {
              outcome.failures++;
              outcome.missed = true;
            }
            i = boundary(steps, i) - 1;
            continue;
          } else {
            int show = showing || sectionStep < 0 ? -1 : showOf(steps, sectionStep);
            if (outcome != null && !showing) {
              outcome.failures++;
            }
            boolean canShow =
                show >= 0 && outcome != null && outcome.failures >= showFrom(steps.get(show));
            choice =
                show >= 0
                    ? session.failed(why(result), hintOf(steps, i, values), true, canShow)
                    : session.failed(why(result), hintOf(steps, i, values), sectionStep >= 0);
            if (choice == ScriptGuide.Choice.SHOW && show >= 0) {
              outcome.shown = true;
              showing = true;
              i = show;
              continue;
            }
            if (choice == ScriptGuide.Choice.NEXT && outcome != null && !showing) {
              outcome.missed = true;
            }
          }
        } else if (choice == ScriptGuide.Choice.NEXT && step.isWait() && outcome != null) {
          // the person skipped their turn
          outcome.missed = true;
        }
        if (choice == ScriptGuide.Choice.STOP) {
          stopped = true;
          break;
        }
        if (choice == ScriptGuide.Choice.NEXT
            && !result.isOk()
            && step.isExpectation()
            && sectionStep >= 0
            && !showing) {
          // the person goes on without passing: what follows the check in the section tells the
          // answer was right, or checks it further, and is not for them
          i = boundary(steps, i) - 1;
          continue;
        }
        if (choice == ScriptGuide.Choice.RESTART && sectionStep >= 0 && !assess) {
          if (sectionCheckpoint != null) {
            session.notRestored(rollbackTo(sectionCheckpoint));
          }
          values.restore(sectionValues);
          while (results.size() > sectionResults) {
            results.removeLast();
          }
          watermark = manager.eventBus().lastSequence();
          restarts++;
          section--;
          i = sectionStep - 1;
          continue;
        }
      } else if (!result.isOk() && !options.keepGoing()) {
        failed = true;
        break;
      }
      if (expired(start, options)) {
        results.add(
            new StepResult(
                number + 1,
                step.line(),
                "",
                CommandResult.TIMEOUT,
                elapsed(start),
                "",
                "The script ran longer than " + options.timeoutSeconds() + " s"));
        report.accept(results.getLast());
        failed = true;
        break;
      }
    }
    if (session != null) {
      if (sectionStep >= 0 && !stopped) {
        scored(steps, sectionStep, outcome);
      }
      if (firstTry + helped + shown + missed > 0) {
        session.score(firstTry, helped, shown, missed);
        session.results(List.copyOf(sectionOutcomes), assess);
      }
      finished(results, options);
      // the person is looking at the display: it is put back only when the caller asked for it
      if (results.stream().anyMatch(r -> !r.isOk())
          && Boolean.TRUE.equals(options.rollback())
          && checkpointId != null) {
        rollback();
      }
    } else if (failed && rollsBack(options)) {
      rollback();
    }
    return results;
  }

  /** Tells the bar and whoever follows the events that a section starts. */
  private void entered(int section, ScriptStep step, ScriptValues values, Options options) {
    String title = step.text();
    try {
      title = values.substitute(title);
    } catch (IllegalArgumentException e) {
      // the step itself reports the reference that is not known
    }
    if (session != null) {
      session.section(section, title);
    }
    manager
        .eventBus()
        .publish(
            org.weasis.core.api.event.Event.of(
                    org.weasis.core.api.event.WeasisEvents.SCRIPT_SECTION_STARTED)
                .origin(origin)
                .put("script", options.label() == null ? "" : options.label()) // NON-NLS
                .put("section", section) // NON-NLS
                .put("title", title)); // NON-NLS
  }

  /** The end of a guided run: the bar says how it went, and an event carries the result. */
  private void finished(List<StepResult> results, Options options) {
    StepResult bad = results.stream().filter(r -> !r.isOk()).findFirst().orElse(null);
    long failures = results.stream().filter(r -> !r.isOk()).count();
    // the display is the person's: what the run drew in the images goes when they close the bar,
    // unless the caller asked to keep the display as the run left it
    if (!annotations.isEmpty() && !Boolean.FALSE.equals(options.rollback())) {
      Map<List<String>, List<String>> drawn = new LinkedHashMap<>(annotations);
      CommandContext script = CommandContext.isBound() ? CommandContext.current() : null;
      session.onClose(
          () -> {
            if (script == null) {
              erase(drawn);
            } else {
              CommandContext.runWith(
                  script,
                  () -> {
                    erase(drawn);
                    return null;
                  });
            }
          });
    }
    session.finish(bad == null, bad == null ? "" : failure(bad));
    manager
        .eventBus()
        .publish(
            org.weasis.core.api.event.Event.of(
                    org.weasis.core.api.event.WeasisEvents.SCRIPT_RUN_FINISHED)
                .origin(origin)
                .put("script", options.label() == null ? "" : options.label()) // NON-NLS
                .put("status", bad == null ? CommandResult.OK : bad.status()) // NON-NLS
                .put("failed", (int) failures) // NON-NLS
                .put("stopped", stopped) // NON-NLS
                .put("restarts", restarts) // NON-NLS
                .put("firstTry", firstTry) // NON-NLS
                .put("helped", helped) // NON-NLS
                .put("shown", shown) // NON-NLS
                .put("missed", missed)); // NON-NLS
  }

  private static final String ANNOTATE = "view2d:annotate"; // NON-NLS
  private static final String CLEAR = "view2d:clear-ai"; // NON-NLS

  /** The graphics a guided run drew with {@code view2d:annotate}, by view and pane. */
  private final Map<List<String>, List<String>> annotations = new LinkedHashMap<>();

  /** Keeps the graphic an annotation of the script drew, to take it away when the run is closed. */
  private void drawn(StepResult result) {
    if (!result.command().startsWith(ANNOTATE) || result.body().isBlank()) {
      return;
    }
    ScriptValues read = new ScriptValues();
    read.setBody("a", result.body()); // NON-NLS
    Object id = read.value("a.id"); // NON-NLS
    Object view = read.value("a.target.view"); // NON-NLS
    Object pane = read.value("a.target.pane"); // NON-NLS
    if (id != null && view != null && pane != null) {
      annotations
          .computeIfAbsent(
              List.of(ScriptValues.asText(view), ScriptValues.asText(pane)), _ -> new ArrayList<>())
          .add(ScriptValues.asText(id));
    }
  }

  /** Removes the annotations of a run; one that is gone already (a restart, a clear) is ignored. */
  private void erase(Map<List<String>, List<String>> drawn) {
    drawn.forEach(
        (where, ids) -> {
          List<String> argv = new ArrayList<>(List.of(CLEAR, "--view", where.get(0))); // NON-NLS
          argv.add("--pane"); // NON-NLS
          argv.add(where.get(1));
          ids.forEach(
              id -> {
                argv.add("--id"); // NON-NLS
                argv.add(id);
              });
          CommandResult result = manager.run(argv, origin, true);
          if (!result.isOk()) {
            LOGGER.debug("Annotations of the guided run not removed: {}", result.error());
          }
        });
  }

  /** What the caller reads: which step stopped the run, where it is written and why. */
  public static String failure(StepResult result) {
    return "Step " + result.step() + " (line " + result.line() + ") failed: " + why(result);
  }

  private static String why(StepResult result) {
    return result.error().isEmpty() ? "status " + result.status() : result.error();
  }

  /** True when the line after {@code index} waits for an event: the caption stays for it. */
  /** How a checked section went, kept while the section is played, again or not. */
  private static final class Outcome {
    int failures;
    boolean shown;
    boolean missed;
    final List<ScriptGuide.Answer> answers = new ArrayList<>();
  }

  /** The checked sections of the run, in the order they ended. */
  private final List<ScriptGuide.SectionResult> sectionOutcomes = new ArrayList<>();

  /** The command that asks the person a question, whose answers a result keeps. */
  private static final String ASK = "guide:ask"; // NON-NLS

  /** Keeps the answer a question of the section just got, read from the variable it was put in. */
  private static void answered(ScriptStep step, ScriptValues values, Outcome outcome) {
    if (outcome == null || step.variable() == null || !step.text().startsWith(ASK)) {
      return;
    }
    try {
      List<String> argv = tokens(values.substitute(step.text()));
      int at = argv.indexOf("--text"); // NON-NLS
      String question = at >= 0 && at + 1 < argv.size() ? argv.get(at + 1) : "";
      outcome.answers.add(
          new ScriptGuide.Answer(
              question,
              values.substitute("${" + step.variable() + ".answer}"), // NON-NLS
              values.substitute("${" + step.variable() + ".text}"))); // NON-NLS
    } catch (RuntimeException e) {
      // an answer that cannot be read is left out of the result; the run is not concerned
    }
  }

  /** The counts of the checked sections of the run, by how they ended. */
  private int firstTry;

  private int helped;
  private int shown;
  private int missed;

  /** Counts the section that ends, when it has a check above its demonstration. */
  private void scored(List<ScriptStep> steps, int sectionStep, Outcome outcome) {
    if (outcome == null || session == null) {
      return;
    }
    boolean checked = false;
    for (int i = sectionStep + 1; i < steps.size(); i++) {
      ScriptStep step = steps.get(i);
      if (step.isSection() || step.isEnd() || step.isShow()) {
        break;
      }
      checked |= step.isExpectation() || step.isWait();
    }
    if (!checked) {
      return;
    }
    String how;
    if (outcome.shown) {
      shown++;
      how = "shown"; // NON-NLS
    } else if (outcome.missed) {
      missed++;
      how = "not-done"; // NON-NLS
    } else if (outcome.failures > 0) {
      helped++;
      how = "helped"; // NON-NLS
    } else {
      firstTry++;
      how = "first-try"; // NON-NLS
    }
    int line = steps.get(sectionStep).line();
    Section section =
        sections(steps).stream().filter(s -> s.line() == line).findFirst().orElse(null);
    sectionOutcomes.add(
        new ScriptGuide.SectionResult(
            section == null ? sectionOutcomes.size() + 1 : section.index(),
            section == null ? "" : section.title(),
            how,
            outcome.failures,
            List.copyOf(outcome.answers)));
  }

  /** The index of the next section or of {@code @end} after a step, or the number of steps. */
  private static int boundary(List<ScriptStep> steps, int from) {
    for (int i = from + 1; i < steps.size(); i++) {
      if (steps.get(i).isSection() || steps.get(i).isEnd()) {
        return i;
      }
    }
    return steps.size();
  }

  /** The index of the demonstration of the section that starts at a step, or -1. */
  private static int showOf(List<ScriptStep> steps, int sectionStep) {
    for (int i = sectionStep + 1; i < boundary(steps, sectionStep); i++) {
      if (steps.get(i).isShow()) {
        return i;
      }
    }
    return -1;
  }

  /** The number of failed checks from which a demonstration is offered: 1 unless it says more. */
  private static int showFrom(ScriptStep show) {
    try {
      return show.text().isEmpty() ? 1 : Math.max(1, Integer.parseInt(show.text()));
    } catch (NumberFormatException e) {
      return 1;
    }
  }

  private static boolean waitFollows(List<ScriptStep> steps, int index) {
    return index + 1 < steps.size() && steps.get(index + 1).isWait();
  }

  /** The hint written under a failed expectation or a wait that ran out of time, or null. */
  private static String hintOf(List<ScriptStep> steps, int index, ScriptValues values) {
    if (!(steps.get(index).isExpectation() || steps.get(index).isWait())
        || index + 1 >= steps.size()
        || !steps.get(index + 1).isHint()) {
      return null;
    }
    String hint = steps.get(index + 1).text();
    try {
      return values.substitute(hint);
    } catch (IllegalArgumentException e) {
      return hint;
    }
  }

  private String checkpoint(String label) {
    try {
      return CommandManager.stateBoundary().checkpoint(label, origin).orElse(null);
    } catch (RuntimeException e) {
      return null;
    }
  }

  private List<String> rollbackTo(String checkpoint) {
    try {
      return List.copyOf(CommandManager.stateBoundary().rollback(checkpoint));
    } catch (RuntimeException e) {
      return List.of("Rollback failed: " + e.getMessage());
    }
  }

  /** The checkpoint taken before the first step, or null when none could be taken. */
  public String checkpointId() {
    return checkpointId;
  }

  /** True when the display was put back to the checkpoint after a failing step. */
  public boolean rolledBack() {
    return rolledBack;
  }

  /** What the rollback could not restore; empty when it restored everything or did not run. */
  public List<String> notRestored() {
    return notRestored;
  }

  /**
   * The boundary of the run: a checkpoint of the display before the first step, labeled with the
   * script, so a failed run can be rolled back and a successful one undone by hand.
   */
  private void openTransaction(Options options) {
    String label = "before script" + (options.label() == null ? "" : " " + options.label());
    try {
      checkpointId = CommandManager.stateBoundary().checkpoint(label, origin).orElse(null);
    } catch (RuntimeException e) {
      checkpointId = null;
    }
  }

  /**
   * A failed script from a remote caller leaves the display as it was before the run, unless the
   * caller asked to keep the intermediate state; a script of the launch arguments or of a link
   * keeps it by default, the presenter continues from there.
   */
  private boolean rollsBack(Options options) {
    if (checkpointId == null) {
      return false;
    }
    return options.rollback() != null ? options.rollback() : origin == CommandOrigin.REMOTE;
  }

  private void rollback() {
    try {
      notRestored = List.copyOf(CommandManager.stateBoundary().rollback(checkpointId));
      rolledBack = true;
    } catch (RuntimeException e) {
      notRestored = List.of("Rollback failed: " + e.getMessage());
    }
  }

  private StepResult one(
      ScriptStep step, int number, ScriptValues values, Options options, long runStart) {
    long start = System.nanoTime();
    if (step.isExpectation()) {
      ScriptExpectation.Presence presence = ScriptExpectation.presence(step.text());
      if (presence != null) {
        return expectation(step, number, step.text(), presence.failure(values), start);
      }
    }
    String text;
    try {
      text = values.substitute(step.text());
    } catch (IllegalArgumentException e) {
      return new StepResult(
          number,
          step.line(),
          step.text(),
          CommandResult.ERROR,
          elapsed(start),
          "",
          e.getMessage());
    }
    if (step.isSection()) {
      return new StepResult(
          number, step.line(), ScriptParser.SECTION, CommandResult.OK, elapsed(start), text, "");
    }
    if (step.isHint()) {
      return new StepResult(
          number, step.line(), ScriptParser.HINT, CommandResult.OK, elapsed(start), "", "");
    }
    if (step.isShow()) {
      return new StepResult(
          number, step.line(), ScriptParser.SHOW, CommandResult.OK, elapsed(start), "", "");
    }
    if (step.isEnd()) {
      return new StepResult(
          number, step.line(), ScriptParser.END, CommandResult.OK, elapsed(start), "", "");
    }
    if (step.isExpectation()) {
      String failure;
      try {
        failure = ScriptExpectation.parse(step.text(), values::substitute).failure();
      } catch (IllegalArgumentException e) {
        failure = e.getMessage();
      }
      return expectation(step, number, text, failure, start);
    }
    if (step.isWait()) {
      return waitFor(step, number, text, values, start, options, runStart);
    }
    List<String> argv = new ArrayList<>(tokens(text));
    if (argv.isEmpty()) {
      return new StepResult(
          number, step.line(), text, CommandResult.USAGE, elapsed(start), "", "Empty command");
    }
    if (nestedScript(argv.getFirst())) {
      return new StepResult(
          number,
          step.line(),
          argv.getFirst(),
          CommandResult.USAGE,
          elapsed(start),
          "",
          "A script does not run a script");
    }
    structured(step, argv);
    watermark = manager.eventBus().lastSequence();
    CommandResult result = command(argv, options, runStart);
    if (step.isFailureExpected() && result.status() != CommandResult.TIMEOUT) {
      return expectedFailure(step, number, argv.getFirst(), result, values, options, start);
    }
    if (step.variable() != null) {
      values.setBody(step.variable(), result.body());
    }
    return new StepResult(
        number,
        step.line(),
        argv.getFirst(),
        result.status(),
        elapsed(start),
        options.brief() ? "" : result.body().strip(),
        result.error().strip());
  }

  /**
   * An answer the script keeps under a name is read field by field, so it is asked as JSON. A
   * remote caller gets JSON anyway; a script of the launch arguments, or one started from the menu,
   * would get the text written for a terminal and every {@code ${name.field}} would point at
   * nothing.
   */
  private void structured(ScriptStep step, List<String> argv) {
    if (step.variable() == null || origin == CommandOrigin.REMOTE || argv.contains(JSON)) {
      return;
    }
    List<String> asked = new ArrayList<>(argv);
    asked.add(JSON);
    if (manager.problem(asked).isEmpty()) {
      argv.add(JSON);
    }
  }

  private static final String JSON = "--json"; // NON-NLS

  /**
   * Runs the command of a step, within the time the run leaves it: the limit of a step, or what is
   * left of the limit of the run, whichever ends first. A command that outlives it is answered as a
   * timeout and the script goes on or stops as for any failing step; the command itself is
   * interrupted, and what it had started in the viewer may still finish.
   */
  private CommandResult command(List<String> argv, Options options, long runStart) {
    // With no limit the step still runs on a thread of its own (a null limit waits for it): a
    // step that opens a modal window then returns with the dialog, as a single command does,
    // instead of holding the script behind a window nobody closes.
    Duration limit = stepLimit(options, runStart);
    // the step stays a step of this script on the thread that runs it
    CommandContext script = CommandContext.isBound() ? CommandContext.current() : null;
    // and of the session of its caller, which the full trace writes with each step
    String session = CommandAudit.session();
    return CommandManager.runWithTimeout(
        () ->
            CommandAudit.withSession(
                session,
                () ->
                    script == null
                        ? manager.run(argv, origin, options.assumeYes())
                        : CommandContext.runWith(
                            script, () -> manager.run(argv, origin, options.assumeYes()))),
        limit);
  }

  /** How long the next step may take, or null when neither the step nor the run has a limit. */
  private static Duration stepLimit(Options options, long runStart) {
    Duration limit =
        options.stepTimeoutSeconds() > 0 ? Duration.ofSeconds(options.stepTimeoutSeconds()) : null;
    if (options.timeoutSeconds() > 0) {
      Duration left = Duration.ofSeconds(options.timeoutSeconds()).minusMillis(elapsed(runStart));
      if (left.isNegative() || left.isZero()) {
        left = Duration.ofMillis(1);
      }
      if (limit == null || left.compareTo(limit) < 0) {
        limit = left;
      }
    }
    return limit;
  }

  /**
   * A {@code @fails} step: the refusal is the expected outcome, so the step passes with the error
   * object as its body (bound to the variable, {@code ${bad.code}}), and a command that went
   * through is the failure.
   */
  private StepResult expectedFailure(
      ScriptStep step,
      int number,
      String command,
      CommandResult result,
      ScriptValues values,
      Options options,
      long start) {
    if (result.isOk()) {
      return new StepResult(
          number,
          step.line(),
          command,
          CommandResult.ERROR,
          elapsed(start),
          options.brief() ? "" : result.body().strip(),
          "The command succeeded; @fails expected a refusal");
    }
    String error = result.error().strip();
    if (!error.startsWith("{")) {
      // a plain-text refusal (a local caller): give it the shape of the remote error object
      error =
          new JsonWriter()
              .beginObject()
              .name("code") // NON-NLS
              .value(
                  switch (result.status()) {
                    case CommandResult.USAGE -> "usage"; // NON-NLS
                    case CommandResult.FORBIDDEN -> "refused-by-policy"; // NON-NLS
                    case CommandResult.TIMEOUT -> "timeout"; // NON-NLS
                    default -> "failed"; // NON-NLS
                  })
              .name("message") // NON-NLS
              .value(error)
              .endObject()
              .toString();
    }
    if (step.variable() != null) {
      values.setBody(step.variable(), error);
    }
    return new StepResult(
        number,
        step.line(),
        command,
        CommandResult.OK,
        elapsed(start),
        options.brief() ? "" : error,
        "");
  }

  /**
   * Blocks until an event matching the step is published, counting from before the previous command
   * ran so an event that command caused is not missed; the event is bound to {@code ${event…}} and
   * to the step's variable.
   */
  private StepResult waitFor(
      ScriptStep step,
      int number,
      String text,
      ScriptValues values,
      long start,
      Options options,
      long runStart) {
    Wait wait;
    try {
      wait = Wait.parse(text);
      if (options.timeoutSeconds() > 0) {
        // the limit of the run ends a wait as it ends a command: the run then answers in time
        Duration left = Duration.ofSeconds(options.timeoutSeconds()).minusMillis(elapsed(runStart));
        if (left.compareTo(wait.timeout()) < 0) {
          wait = new Wait(wait.filter(), left.isNegative() ? Duration.ZERO : left);
        }
      }
    } catch (IllegalArgumentException e) {
      return new StepResult(
          number,
          step.line(),
          ScriptParser.WAIT,
          CommandResult.USAGE,
          elapsed(start),
          text,
          e.getMessage());
    }
    Optional<org.weasis.core.api.event.Event> event;
    try {
      event = session == null ? awaitEvent(wait) : awaitTurn(wait);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return new StepResult(
          number,
          step.line(),
          ScriptParser.WAIT,
          CommandResult.ERROR,
          elapsed(start),
          text,
          "Interrupted");
    }
    if (event.isEmpty() && pending != null) {
      // the person skipped the wait or stopped the run: no need to ask them what to do next
      return new StepResult(
          number,
          step.line(),
          ScriptParser.WAIT,
          CommandResult.TIMEOUT,
          elapsed(start),
          text,
          "Skipped");
    }
    if (event.isEmpty()) {
      return new StepResult(
          number,
          step.line(),
          ScriptParser.WAIT,
          CommandResult.TIMEOUT,
          elapsed(start),
          text,
          "No event matching '"
              + wait.filter().describe()
              + "' within "
              + wait.timeout().toSeconds()
              + " s");
    }
    org.weasis.core.api.event.Event received = event.get();
    watermark = received.seq();
    String body =
        (origin == CommandOrigin.REMOTE ? manager.eventBus().maskForRemote(received) : received)
            .toJson();
    values.setBody(EVENT_VARIABLE, body);
    if (step.variable() != null) {
      values.setBody(step.variable(), body);
    }
    return new StepResult(
        number, step.line(), ScriptParser.WAIT, CommandResult.OK, elapsed(start), body, "");
  }

  private Optional<org.weasis.core.api.event.Event> awaitEvent(Wait wait)
      throws InterruptedException {
    return manager.eventBus().await(wait.filter(), watermark, wait.timeout());
  }

  /**
   * The wait of a guided run: the person is told it is their turn, and can skip it or stop there,
   * so the event is awaited in short slices between which the bar is asked.
   */
  private Optional<org.weasis.core.api.event.Event> awaitTurn(Wait wait)
      throws InterruptedException {
    session.turn(wait.timeout().toMillis());
    try {
      long deadline = System.nanoTime() + wait.timeout().toNanos();
      while (true) {
        long left = deadline - System.nanoTime();
        if (left <= 0) {
          return Optional.empty();
        }
        Optional<org.weasis.core.api.event.Event> event =
            manager
                .eventBus()
                .await(wait.filter(), watermark, Duration.ofNanos(Math.min(left, TURN_SLICE)));
        if (event.isPresent()) {
          return event;
        }
        ScriptGuide.Choice choice = session.turnChoice();
        if (choice != null) {
          pending = choice;
          return Optional.empty();
        }
      }
    } finally {
      session.turnEnded();
    }
  }

  /** How often a wait of a guided run looks at the bar, in nanoseconds. */
  private static final long TURN_SLICE = Duration.ofMillis(200).toNanos();

  /** What a wait step asks for: {@code <event-glob> [--timeout s] [--where key=value]...}. */
  record Wait(org.weasis.core.api.event.EventFilter filter, Duration timeout) {

    static Wait parse(String text) {
      List<String> tokens = tokens(text);
      if (tokens.isEmpty() || tokens.getFirst().startsWith("-")) {
        throw new IllegalArgumentException(
            "A wait names the event first: @wait <event-glob> [--timeout s] [--where key=value]");
      }
      String glob = tokens.getFirst();
      if (glob.indexOf(':') <= 0) {
        throw new IllegalArgumentException("An event is named namespace:subject.change: " + glob);
      }
      Duration timeout = DEFAULT_WAIT;
      List<String> where = new ArrayList<>();
      for (int i = 1; i < tokens.size(); i++) {
        String option = tokens.get(i);
        String value = i + 1 < tokens.size() ? tokens.get(++i) : null;
        if (value == null) {
          throw new IllegalArgumentException(option + " takes a value");
        }
        switch (option) {
          case "--timeout" -> timeout = seconds(value); // NON-NLS
          case "--where" -> where.add(value); // NON-NLS
          default -> throw new IllegalArgumentException("Unknown option of @wait: " + option);
        }
      }
      return new Wait(org.weasis.core.api.event.EventFilter.parse(glob, where), timeout);
    }

    private static Duration seconds(String value) {
      try {
        double seconds = Double.parseDouble(value);
        if (seconds <= 0 || seconds > 3600) {
          throw new IllegalArgumentException("--timeout is between 0 and 3600 seconds");
        }
        return Duration.ofMillis(Math.round(seconds * 1000));
      } catch (NumberFormatException e) {
        throw new IllegalArgumentException("--timeout takes a number of seconds: " + value);
      }
    }
  }

  private static StepResult expectation(
      ScriptStep step, int number, String text, String failure, long start) {
    return new StepResult(
        number,
        step.line(),
        ScriptParser.EXPECT,
        failure == null ? CommandResult.OK : CommandResult.ERROR,
        elapsed(start),
        text,
        failure == null ? "" : failure);
  }

  /** The text of a step with its references blanked, to parse it without running anything. */
  private static String withoutReferences(String text) {
    return text.replaceAll("\\$\\{[^}]*}", "x"); // NON-NLS
  }

  /** The text of a command with its references marked as values known only when it runs. */
  private static String withUnknownValues(String text) {
    return text.replaceAll("\\$\\{[^}]*}", String.valueOf(CommandModel.UNKNOWN_VALUE)); // NON-NLS
  }

  /**
   * The names a script takes from its caller: every name it references and never assigns, in the
   * order of first use, so {@code --set} knows what to give.
   */
  public static List<String> parameters(List<ScriptStep> steps) {
    Set<String> assigned = new HashSet<>();
    for (ScriptStep step : steps) {
      if (step.variable() != null) {
        assigned.add(step.variable());
      }
      if (step.isWait()) {
        assigned.add(EVENT_VARIABLE);
      }
    }
    List<String> parameters = new ArrayList<>();
    for (ScriptStep step : steps) {
      for (String name : referencedNames(step.text())) {
        if (!assigned.contains(name) && !parameters.contains(name)) {
          parameters.add(name);
        }
      }
    }
    return parameters;
  }

  private static final Pattern REFERENCE_NAME =
      Pattern.compile("\\$\\{\\s*(?!ui:)([A-Za-z_][A-Za-z0-9_]*)"); // NON-NLS

  /** The first name of every {@code ${…}} reference of a line, the labels left out. */
  static List<String> referencedNames(String text) {
    List<String> names = new ArrayList<>();
    Matcher matcher = REFERENCE_NAME.matcher(text);
    while (matcher.find()) {
      names.add(matcher.group(1));
    }
    return names;
  }

  /** True when a quote opened on the line is never closed (the parser would swallow the rest). */
  static boolean unterminatedQuote(String text) {
    char quote = 0;
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      if (quote != 0) {
        if (c == quote) {
          quote = 0;
        }
      } else if (c == '"' || c == '\'') {
        quote = c;
      }
    }
    return quote != 0;
  }

  private static List<String> tokens(String text) {
    return Arrays.asList(CommandManager.parseCommandString(text));
  }

  /**
   * A script never runs or checks a script; 'script:pause' paces one, 'script:file' reads what a
   * step wrote and 'script:link' tries one command as a link would: the three are plain steps.
   */
  private static boolean nestedScript(String command) {
    return command.startsWith("script:") // NON-NLS
        && !command.equals("script:pause") // NON-NLS
        && !command.equals("script:file") // NON-NLS
        && !command.equals("script:link"); // NON-NLS
  }

  private static boolean expired(long start, Options options) {
    return options.timeoutSeconds() > 0
        && elapsed(start) > Duration.ofSeconds(options.timeoutSeconds()).toMillis();
  }

  private static long elapsed(long start) {
    return Duration.ofNanos(System.nanoTime() - start).toMillis();
  }

  static void sleep(long millis) {
    try {
      Thread.sleep(millis);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  /** The file a report is written to, reported as every written file is. */
  public static void wrote(Path file) {
    CommandContext.current().addFile(file);
  }
}
