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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/**
 * Command namespace {@code script}: a list of commands in a file, run in one call. One connection
 * instead of one per command — a plan of an agent, a demonstration, or an integration test with its
 * expectations. The engine is the {@link CommandManager} itself, so a step is exactly the command a
 * caller would have sent: same origin, same masking, same restriction policies, one audit line
 * each.
 */
@Command(
    name = "script",
    description = "Runs a list of commands from a file, with variables and expectations.",
    subcommands = {
      ScriptCommands.Run.class,
      ScriptCommands.Check.class,
      ScriptCommands.Pause.class,
      ScriptCommands.Link.class,
      ScriptCommands.FileInfo.class
    })
public class ScriptCommands implements CommandExtension {

  private final CommandManager manager;

  public ScriptCommands(CommandManager manager) {
    this.manager = manager;
  }

  @Override
  public String getNamespace() {
    return "script"; // NON-NLS
  }

  @Override
  public Object getCommandModel() {
    return this;
  }

  /** Shared by the verbs that read a script file. */
  abstract static class ScriptVerb extends AbstractVerb {

    @Option(
        names = "--file",
        required = true,
        paramLabel = "<input-path>",
        description = "The script to read, one command per line.")
    @Since("5.0")
    InputPath file;

    /**
     * A {@code weasis://} link is an integration point, not a program: it names what to open, and a
     * script would let whoever writes the link run a list of commands on the machine that opens it.
     */
    void refuseFromALink() {
      if (CommandContext.current().origin() == CommandOrigin.URI) {
        throw new IllegalStateException("A weasis:// link does not carry a script");
      }
    }

    List<ScriptStep> steps() {
      refuseFromALink();
      try {
        return ScriptParser.parse(Files.readString(file.value(), StandardCharsets.UTF_8));
      } catch (java.nio.charset.CharacterCodingException e) {
        throw new IllegalArgumentException("Cannot read " + file + ": not UTF-8 text");
      } catch (IOException e) {
        throw new IllegalArgumentException("Cannot read " + file + ": " + e.getMessage());
      }
    }

    ScriptRunner runner() {
      return new ScriptRunner(manager(), CommandContext.current().origin());
    }

    CommandManager manager() {
      return ((ScriptCommands) spec.parent().userObject()).manager;
    }
  }

  @Command(
      name = "run",
      description =
          "Runs every command of the file and answers one JSON object per step, then a summary. A"
              + " line is a command ('$name = cmd' keeps its answer under the name), '@expect <ref> <op>"
              + " <value>', '@wait <event-glob> --timeout s', or '@fails cmd', a command that must"
              + " be refused: the step passes on the refusal and keeps the error as its body."
              + " '@section \"<title>\"' opens a section and '@hint \"<text>\"' explains the"
              + " @expect or the @wait above it; '@end' closes the last section, and the lines"
              + " below it are played whatever sections the run is limited to. With --guided the run is shown to the person at the screen:"
              + " each caption of 'guide:show' holds it until they go on, a @wait is their turn,"
              + " a failing step asks them whether to try the section again; the call answers at"
              + " once and the event script:run.finished carries the result.")
  @Since("5.0")
  static class Run extends ScriptVerb {

    @Option(
        names = "--set",
        paramLabel = "<name=value>",
        description = "A parameter the script reads as $${name}.")
    @Since("5.0")
    Map<String, String> parameters = new java.util.LinkedHashMap<>();

    @Option(names = "--keep-going", description = "Run the remaining steps after a failing one.")
    @Since("5.0")
    boolean keepGoing;

    @Option(
        names = "--delay",
        paramLabel = "<ms>",
        defaultValue = "0",
        description = "Wait this long between steps (default: ${DEFAULT-VALUE}).")
    @Since("5.0")
    long delay;

    @Option(
        names = "--from",
        paramLabel = "<n>",
        defaultValue = "1",
        description = "First step to run, counting from 1.")
    @Since("5.0")
    int from;

    @Option(
        names = "--to",
        paramLabel = "<n>",
        description = "Last step to run (default: the last one).")
    @Since("5.0")
    Integer to;

    @Option(
        names = "--timeout",
        paramLabel = "<s>",
        defaultValue = "0",
        description = "Give up after this long, 0 to wait as long as it takes.")
    @Since("5.0")
    long timeout;

    @Option(
        names = "--step-timeout",
        paramLabel = "<s>",
        defaultValue = "0",
        description =
            "Fail a command that takes longer than this and go on as for any failing step, 0 to"
                + " wait as long as it takes; --timeout also ends the command that is running.")
    @Since("5.0")
    long stepTimeout;

    @Option(
        names = "--from-section",
        paramLabel = "<n>",
        defaultValue = "1",
        description =
            "First section to run, counting from 1; the lines before the first section always"
                + " run.")
    @Since("5.0")
    int fromSection;

    @Option(
        names = "--to-section",
        paramLabel = "<n>",
        description = "Last section to run (default: the last one).")
    @Since("5.0")
    Integer toSection;

    @Option(
        names = "--guided",
        description =
            "Show the run to the person at the screen, who paces it from the guide bar; the call"
                + " answers at once.")
    @Since("5.0")
    boolean guided;

    @Option(
        names = "--pace",
        paramLabel = "<pace>",
        defaultValue = "manual",
        description =
            "What ends the hold of a caption in a guided run: manual, the person goes on; auto,"
                + " the reading time of the caption (default: ${DEFAULT-VALUE}).")
    @Since("5.0")
    String pace;

    @Option(
        names = "--assess",
        description =
            "With --guided, plays the script as an assessment: in a section, a failed check or a"
                + " turn that ran out of time gets no hint, no second try and no demonstration;"
                + " it is counted as not done and the run goes on with the next section.")
    @Since("5.0")
    boolean assess;

    @Option(names = "--brief", description = "Leave the body of each step out of the answer.")
    @Since("5.0")
    boolean brief;

    @Option(
        names = "--keep",
        description =
            "Leave the display as the failing step left it, instead of restoring the checkpoint "
                + "taken before the first step (the default for a remote caller).")
    @Since("5.0")
    boolean keep;

    @Option(
        names = "--rollback",
        description =
            "Restore the checkpoint taken before the first step when a step fails (the default "
                + "for a remote caller; a script of the launch arguments keeps the display).")
    @Since("5.0")
    boolean rollback;

    @Option(
        names = "--report",
        paramLabel = "<output-path>",
        description = "Write a JUnit XML report of the run to this file.")
    @Since("5.0")
    OutputPath report;

    @Override
    protected void run() throws IOException {
      List<ScriptStep> steps = steps();
      ScriptValues values = new ScriptValues();
      parameters.forEach(values::setParameter);
      if (keep && rollback) {
        throw new IllegalArgumentException("Give --keep or --rollback, not both");
      }
      if (stepTimeout < 0 || stepTimeout > 3600) {
        throw invalid("--step-timeout is between 0 and 3600 seconds");
      }
      ScriptRunner.Options options =
          new ScriptRunner.Options(
              keepGoing,
              delay,
              Math.max(0, from - 1),
              to == null ? Integer.MAX_VALUE : to,
              timeout,
              brief,
              CommandContext.current().assumeYes(),
              file.value().getFileName().toString(),
              keep ? Boolean.FALSE : rollback ? Boolean.TRUE : null,
              stepTimeout);
      if (fromSection < 1 || (toSection != null && toSection < fromSection)) {
        throw invalid("--from-section starts at 1 and --to-section is not before it");
      }
      List<ScriptRunner.Section> sections = ScriptRunner.sections(steps);
      ScriptRunner runner =
          runner().sections(fromSection, toSection == null ? Integer.MAX_VALUE : toSection);
      if (assess && !guided) {
        throw invalid("--assess goes with --guided: an assessment is played to a person");
      }
      if (guided) {
        guide(runner, steps, sections, values, options);
        return;
      }
      long start = System.nanoTime();
      List<ScriptRunner.StepResult> results =
          runner.run(steps, values, options, result -> print(stepJson(result, sections)));
      print(summary(results, steps.size(), sections.size(), start, runner));
      report(steps, results);
      results.stream()
          .filter(result -> !result.isOk())
          .findFirst()
          .ifPresent(
              result -> {
                throw new CommandFailure(
                    CommandError.of(CommandError.FAILED, ScriptRunner.failure(result)));
              });
    }

    /**
     * A guided run belongs to the person at the screen, who may take longer than any caller waits:
     * the script is checked first (a lesson must not break in front of a room), the bar is opened,
     * and the run goes on by itself. The caller is told so at once; the result is the event {@code
     * script:run.finished}, and the report when one was asked for.
     */
    private void guide(
        ScriptRunner runner,
        List<ScriptStep> steps,
        List<ScriptRunner.Section> sections,
        ScriptValues values,
        ScriptRunner.Options options) {
      ScriptGuide.Pace how =
          switch (pace.toLowerCase(java.util.Locale.ROOT)) {
            case "manual" -> ScriptGuide.Pace.MANUAL; // NON-NLS
            case "auto" -> ScriptGuide.Pace.AUTO; // NON-NLS
            default -> throw invalid("--pace is manual or auto");
          };
      ScriptGuide display = CommandManager.scriptGuide();
      if (display == null) {
        throw new CommandFailure(
            CommandError.of(
                CommandError.NOT_APPLICABLE, "This instance has no window to guide a script in"));
      }
      List<String> problems = runner.check(steps);
      if (!problems.isEmpty()) {
        throw new CommandFailure(
            CommandError.of(
                CommandError.USAGE,
                "The script would fail, see script:check: " + String.join("; ", problems)));
      }
      ScriptGuide.Session session;
      try {
        session =
            display.open(
                options.label(), sections.stream().map(ScriptRunner.Section::title).toList(), how);
      } catch (IllegalStateException e) {
        throw new CommandFailure(CommandError.of(CommandError.NOT_APPLICABLE, e.getMessage()));
      }
      runner.guided(session).assess(assess);
      if (assess) {
        session.assess();
      }
      CommandContext caller = CommandContext.current();
      Thread.ofPlatform()
          .daemon()
          .name("guided-script") // NON-NLS
          .start(
              () ->
                  CommandContext.runWith(
                      caller,
                      () -> {
                        try {
                          report(steps, runner.run(steps, values, options, _ -> {}));
                        } catch (IOException | RuntimeException e) {
                          session.finish(false, String.valueOf(e.getMessage()));
                        }
                        return null;
                      }));
      print(
          new JsonWriter()
              .beginObject()
              .name("guided") // NON-NLS
              .value(true)
              .name("script") // NON-NLS
              .value(options.label())
              .name("pace") // NON-NLS
              .value(pace.toLowerCase(java.util.Locale.ROOT))
              .name("steps") // NON-NLS
              .value(steps.size())
              .name("sections") // NON-NLS
              .value(sections.size())
              .endObject()
              .toString());
    }

    private void report(List<ScriptStep> steps, List<ScriptRunner.StepResult> results)
        throws IOException {
      if (report == null) {
        return;
      }
      Files.createDirectories(
          report.value().toAbsolutePath().getParent() == null
              ? Path.of(".")
              : report.value().toAbsolutePath().getParent());
      Files.writeString(report.value(), junit(steps, results), StandardCharsets.UTF_8);
      ScriptRunner.wrote(report.value());
    }

    private static String stepJson(
        ScriptRunner.StepResult result, List<ScriptRunner.Section> sections) {
      JsonWriter out = new JsonWriter(false);
      out.beginObject()
          .name("step") // NON-NLS
          .value(result.step())
          .name("line") // NON-NLS
          .value(result.line())
          .name("command") // NON-NLS
          .value(result.command())
          .name("status") // NON-NLS
          .value(result.status())
          .name("elapsedMs") // NON-NLS
          .value(result.elapsedMs());
      ScriptRunner.Section section = ScriptRunner.sectionAt(sections, result.line());
      if (section != null) {
        out.name("section").value(section.index()); // NON-NLS
      }
      if (!result.body().isEmpty()) {
        out.name("body").raw(jsonOf(result.body())); // NON-NLS
      }
      if (!result.error().isEmpty()) {
        out.name("error").raw(jsonOf(result.error())); // NON-NLS
      }
      return out.endObject().toString();
    }

    /** What a step printed: raw when it answered JSON, quoted when it answered a plain line. */
    private static String jsonOf(String printed) {
      String text = printed.strip();
      return text.startsWith("{") || text.startsWith("[")
          ? text
          : new JsonWriter(false).value(text).toString();
    }

    private String summary(
        List<ScriptRunner.StepResult> results,
        int steps,
        int sections,
        long start,
        ScriptRunner runner) {
      long failed = results.stream().filter(result -> !result.isOk()).count();
      JsonWriter out = new JsonWriter(false);
      out.beginObject()
          .name("summary") // NON-NLS
          .beginObject()
          .name("steps") // NON-NLS
          .value(steps)
          .name("ran") // NON-NLS
          .value(results.size())
          .name("failed") // NON-NLS
          .value(failed)
          .name("skipped") // NON-NLS
          .value(Math.max(0, steps - results.size()))
          .name("sections") // NON-NLS
          .value(sections)
          .name("elapsedMs") // NON-NLS
          .value(java.time.Duration.ofNanos(System.nanoTime() - start).toMillis());
      if (runner.checkpointId() != null) {
        // The transaction: where the display can be put back, and whether it was
        out.name("checkpoint").value(runner.checkpointId()); // NON-NLS
        out.name("rolledBack").value(runner.rolledBack()); // NON-NLS
        if (!runner.notRestored().isEmpty()) {
          out.name("notRestored").beginArray(); // NON-NLS
          runner.notRestored().forEach(out::value);
          out.endArray();
        }
      }
      out.endObject().endObject();
      return out.toString();
    }

    /** How much of an answer a failed step keeps in the report. */
    private static final int REPORT_ANSWER_MAX = 4000;

    private static final java.util.regex.Pattern REFERENCE =
        java.util.regex.Pattern.compile("\\$\\{([A-Za-z_][A-Za-z0-9_]*)"); // NON-NLS

    /**
     * What a reader needs to understand a failed step without running it again: the line as
     * written, and the answers it looked at (the answers of the steps an expectation refers to, as
     * the caller received them).
     */
    private static String context(
        ScriptRunner.StepResult failed,
        List<ScriptStep> steps,
        List<ScriptRunner.StepResult> results) {
      ScriptStep source =
          steps.stream().filter(step -> step.line() == failed.line()).findFirst().orElse(null);
      if (source == null) {
        return "";
      }
      StringBuilder text = new StringBuilder(source.text());
      java.util.regex.Matcher reference = REFERENCE.matcher(source.text());
      java.util.Set<String> seen = new java.util.LinkedHashSet<>();
      while (reference.find()) {
        seen.add(reference.group(1));
      }
      for (String name : seen) {
        // the last step before this one that binds the name
        ScriptStep bound = null;
        for (ScriptStep step : steps) {
          if (step.line() < failed.line() && name.equals(step.variable())) {
            bound = step;
          }
        }
        if (bound == null) {
          continue;
        }
        int line = bound.line();
        results.stream()
            .filter(result -> result.line() == line && result.body() != null)
            .reduce((first, last) -> last)
            .ifPresent(
                result ->
                    text.append("\n$")
                        .append(name)
                        .append(" (line ")
                        .append(line)
                        .append(") = ")
                        .append(
                            result.body().length() > REPORT_ANSWER_MAX
                                ? result.body().substring(0, REPORT_ANSWER_MAX) + "..."
                                : result.body()));
      }
      return text.toString();
    }

    /** One test case per step, the script as the suite, so any CI shows the run. */
    private String junit(List<ScriptStep> steps, List<ScriptRunner.StepResult> results) {
      long failed = results.stream().filter(result -> !result.isOk()).count();
      StringBuilder xml = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
      xml.append("<testsuite name=\"")
          .append(escape(file.value().getFileName().toString()))
          .append("\" tests=\"")
          .append(results.size())
          .append("\" failures=\"")
          .append(failed)
          .append("\">\n");
      for (ScriptRunner.StepResult result : results) {
        xml.append("  <testcase name=\"")
            .append(escape(result.step() + " " + result.command()))
            .append("\" classname=\"")
            .append(escape(className(steps, result)))
            .append("\" time=\"")
            .append(result.elapsedMs() / 1000.0)
            .append('"');
        if (result.isOk()) {
          xml.append("/>\n");
        } else {
          xml.append(">\n    <failure message=\"")
              .append(escape(result.error()))
              .append("\">")
              .append(escape(context(result, steps, results)))
              .append("</failure>\n  </testcase>\n");
        }
      }
      return xml.append("</testsuite>\n").toString();
    }

    /** The section a step belongs to, so a report groups the steps of a lesson by its titles. */
    private static String className(List<ScriptStep> steps, ScriptRunner.StepResult result) {
      ScriptRunner.Section section =
          ScriptRunner.sectionAt(ScriptRunner.sections(steps), result.line());
      return section == null ? "line " + result.line() : section.title(); // NON-NLS
    }

    private static String escape(String text) {
      return text.replace("&", "&amp;")
          .replace("<", "&lt;")
          .replace(">", "&gt;")
          .replace("\"", "&quot;");
    }
  }

  @Command(
      name = "check",
      description =
          "Parses every step against the command models without running anything, and answers what "
              + "would fail: unknown commands, bad options, unterminated quotes, a reference used "
              + "before the step that assigns it; the names the script never assigns are its "
              + "parameters, to give with --set.")
  @Since("5.0")
  static class Check extends ScriptVerb {

    @Override
    protected void run() {
      List<ScriptStep> steps = steps();
      List<String> problems = runner().check(steps);
      JsonWriter out = new JsonWriter();
      out.beginObject().name("steps").value(steps.size()); // NON-NLS
      out.name("parameters").beginArray(); // NON-NLS
      ScriptRunner.parameters(steps).forEach(out::value);
      out.endArray();
      out.name("problems").beginArray(); // NON-NLS
      problems.forEach(out::value);
      out.endArray().endObject();
      print(out.toString());
      if (!problems.isEmpty()) {
        throw new CommandFailure(
            CommandError.of(CommandError.USAGE, problems.size() + " step(s) would fail"));
      }
    }
  }

  @Command(
      name = "pause",
      description =
          "Waits, to pace a demonstration inside a script; in a guided run the person at the"
              + " screen can cut the wait short.")
  @Since("5.0")
  static class Pause extends AbstractVerb {

    @Option(
        names = "--seconds",
        required = true,
        paramLabel = "<s>",
        description = "How long to wait.")
    @Since("5.0")
    double seconds;

    @Override
    protected void run() {
      if (seconds < 0 || seconds > 600) {
        throw invalid("--seconds is between 0 and 600");
      }
      ScriptRunner.pause(Math.round(seconds * 1000));
      print(new JsonWriter().beginObject().name("waited").value(seconds).endObject().toString());
    }
  }

  @Command(
      name = "link",
      description =
          "Runs one command as a weasis:// link would run it, and answers what it got: whether it"
              + " ran, its status, and the code and the policy key of a refusal. The command leaves"
              + " its line in the audit file as a real link does. A refusal is an answer, not a"
              + " failure, so a script asserts on it. The rules of the caller hold as well.")
  @Since("5.0")
  static class Link extends AbstractVerb implements Returns {

    @Option(
        names = "--command",
        required = true,
        paramLabel = "<text>",
        description = "The command, written as after the $ of a link: 'dicom:unload --all'.")
    @Since("5.0")
    String command;

    @Override
    protected void run() {
      CommandOrigin caller = CommandContext.current().origin();
      if (caller == CommandOrigin.URI) {
        throw new IllegalStateException("A weasis:// link does not try a link");
      }
      CommandManager manager = ((ScriptCommands) spec.parent().userObject()).manager;
      CommandManager.LinkOutcome outcome = manager.runAsLink(command, caller);
      JsonWriter out =
          new JsonWriter()
              .beginObject()
              .name("command") // NON-NLS
              .value(command)
              .name("ran") // NON-NLS
              .value(outcome.result().isOk())
              .name("status") // NON-NLS
              .value(outcome.result().status());
      CommandError error = outcome.error();
      if (error != null) {
        out.name("code").value(error.code()).name("message").value(error.message()); // NON-NLS
        out.optional("policy", error.policy()); // NON-NLS
      }
      String body = outcome.result().body().strip();
      if (!body.isEmpty()) {
        out.name("output").value(body); // NON-NLS
      }
      print(out.endObject().toString());
    }

    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field("command", String.class, "The command tried.") // NON-NLS
          .field("ran", boolean.class, "Whether a link may run it and it succeeded.") // NON-NLS
          .field("status", int.class, "Its status: 0, or 6 for a refusal.") // NON-NLS
          .field("code", String.class, "The error code, such as refused-by-policy.") // NON-NLS
          .field("message", String.class, "The message of the refusal or the failure.") // NON-NLS
          .field("policy", String.class, "The policy key that refused, when one did.") // NON-NLS
          .field("output", String.class, "What the command printed.") // NON-NLS
          .build();
    }
  }

  @Command(
      name = "file",
      description =
          "Describes a file or a folder, so a script can assert on what a step wrote: whether it"
              + " exists, its size and its SHA-256; for a folder, the number of files under it and"
              + " their total size. A path that does not exist is an answer, not a failure.")
  @Since("5.0")
  static class FileInfo extends AbstractVerb implements Returns {

    @Option(
        names = "--path",
        required = true,
        paramLabel = "<input-path>",
        description = "The file or the folder to describe.")
    @Since("5.0")
    InputPath path;

    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field("path", String.class, "The absolute path.") // NON-NLS
          .field("exists", boolean.class, "Whether it is there.") // NON-NLS
          .field("kind", String.class, "file or folder; absent when it does not exist.") // NON-NLS
          .field(
              "size", // NON-NLS
              long.class,
              "Bytes of the file, or of every file under the folder.")
          .field(
              "sha256", // NON-NLS
              String.class,
              "Hexadecimal SHA-256 of the file; absent for a folder.")
          .field(
              "files", // NON-NLS
              long.class,
              "Number of files under the folder, at any depth; absent for a file.")
          .build();
    }

    @Override
    protected void run() throws IOException {
      Path target = path.value().toAbsolutePath().normalize();
      JsonWriter out = new JsonWriter();
      out.beginObject().name("path").value(target.toString()); // NON-NLS
      boolean exists = Files.exists(target);
      out.name("exists").value(exists); // NON-NLS
      if (exists && Files.isDirectory(target)) {
        long[] count = new long[2];
        try (java.util.stream.Stream<Path> walk = Files.walk(target)) {
          walk.filter(Files::isRegularFile)
              .forEach(
                  file -> {
                    count[0]++;
                    try {
                      count[1] += Files.size(file);
                    } catch (IOException e) {
                      throw new java.io.UncheckedIOException(e);
                    }
                  });
        } catch (java.io.UncheckedIOException e) {
          throw e.getCause();
        }
        out.name("kind").value("folder"); // NON-NLS
        out.name("size").value(count[1]); // NON-NLS
        out.name("files").value(count[0]); // NON-NLS
      } else if (exists) {
        out.name("kind").value("file"); // NON-NLS
        out.name("size").value(Files.size(target)); // NON-NLS
        out.name("sha256").value(sha256(target)); // NON-NLS
      }
      print(out.endObject().toString());
    }

    private static String sha256(Path file) throws IOException {
      try (java.io.InputStream in = Files.newInputStream(file)) {
        java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
        byte[] buffer = new byte[1 << 16];
        for (int read = in.read(buffer); read >= 0; read = in.read(buffer)) {
          digest.update(buffer, 0, read);
        }
        return java.util.HexFormat.of().formatHex(digest.digest());
      } catch (java.security.NoSuchAlgorithmException e) {
        throw new IllegalStateException(e);
      }
    }
  }

  /** The verbs of this namespace, for the listing of a manager that registers it itself. */
  public static List<String> verbs() {
    return new ArrayList<>(List.of("run", "check", "pause", "file")); // NON-NLS
  }
}
