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

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.pf4j.PluginManager;
import org.weasis.core.api.command.CommandManagerTest.MathExtension;
import org.weasis.core.api.event.Event;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Spec;

/**
 * A list of commands in a file, run in one call: the plan of an agent, or a test with its values.
 */
class ScriptCommandsTest {

  private static CommandManager manager() {
    PluginManager plugins = mock(PluginManager.class);
    when(plugins.getExtensions(CommandExtension.class))
        .thenReturn(List.of(new MathExtension(), new PlainExtension()));
    return new CommandManager(plugins, CommandAudit.disabled(), RemotePolicy.allowAll());
  }

  /** A verb answering a plain line even to a remote caller, as {@code weasis:info -v} does. */
  static final class PlainExtension implements CommandExtension {

    @Command(name = "plain", description = "Verbs that answer a plain line.")
    static final class PlainModel {

      @Command(name = "line", description = "Prints a version, not JSON.")
      static final class Line implements Callable<Integer> {
        @Spec CommandSpec self;

        @Override
        public Integer call() {
          self.commandLine().getOut().println("4.8.0-SNAPSHOT");
          return 0;
        }
      }
    }

    @Override
    public String getNamespace() {
      return "plain";
    }

    @Override
    public Object getCommandModel() {
      return CommandSpec.forAnnotatedObject(new PlainModel())
          .addSubcommand("line", CommandSpec.forAnnotatedObject(new PlainModel.Line()));
    }
  }

  private static CommandResult run(Path script, String... options) {
    return run(CommandOrigin.REMOTE, script, options);
  }

  private static CommandResult run(CommandOrigin origin, Path script, String... options) {
    List<String> argv =
        new java.util.ArrayList<>(List.of("script:run", "--file", script.toString()));
    argv.addAll(List.of(options));
    return manager().run(argv, origin);
  }

  /** A boundary that remembers what was asked of it, in place of the viewer's. */
  static final class RecordingBoundary implements StateBoundary {
    final List<String> labels = new java.util.ArrayList<>();
    final List<String> rollbacks = new java.util.ArrayList<>();

    @Override
    public java.util.Optional<String> checkpoint(String label, CommandOrigin origin) {
      labels.add(label);
      return java.util.Optional.of("cp-" + labels.size());
    }

    @Override
    public List<String> rollback(String checkpointId) {
      rollbacks.add(checkpointId);
      return List.of();
    }
  }

  @Test
  void aFailedRemoteScriptRollsBackToTheCheckpointTakenBeforeItsFirstStep(@TempDir Path dir)
      throws IOException {
    Path script = write(dir, "fail.weasis", "math:add --a 1 --b 1\n@expect 1 == 2\n");
    RecordingBoundary boundary = new RecordingBoundary();
    CommandManager.setStateBoundary(boundary);
    try {
      CommandResult remote = run(script);
      assertAll(
          () -> assertEquals(List.of("before script fail.weasis"), boundary.labels),
          () -> assertEquals(List.of("cp-1"), boundary.rollbacks),
          () -> assertTrue(remote.body().contains("\"checkpoint\":\"cp-1\""), remote.body()),
          () -> assertTrue(remote.body().contains("\"rolledBack\":true"), remote.body()));

      CommandResult kept = run(script, "--keep");
      CommandResult launch = run(CommandOrigin.LAUNCH_ARGS, script);
      CommandResult forced = run(CommandOrigin.LAUNCH_ARGS, script, "--rollback");
      assertAll(
          "--keep and a launch script leave the display, --rollback forces the return",
          () -> assertEquals(4, boundary.labels.size()),
          () -> assertEquals(List.of("cp-1", "cp-4"), boundary.rollbacks),
          () -> assertTrue(kept.body().contains("\"rolledBack\":false"), kept.body()),
          () -> assertTrue(launch.body().contains("\"rolledBack\":false"), launch.body()),
          () -> assertTrue(forced.body().contains("\"rolledBack\":true"), forced.body()));
    } finally {
      CommandManager.setStateBoundary(null);
    }
  }

  @Test
  void aSuccessfulScriptKeepsItsCheckpointForAManualRollback(@TempDir Path dir) throws IOException {
    Path script = write(dir, "ok.weasis", "math:add --a 1 --b 1\n");
    RecordingBoundary boundary = new RecordingBoundary();
    CommandManager.setStateBoundary(boundary);
    try {
      CommandResult result = run(script);
      assertAll(
          () -> assertEquals(1, boundary.labels.size()),
          () -> assertTrue(boundary.rollbacks.isEmpty()),
          () -> assertTrue(result.body().contains("\"rolledBack\":false"), result.body()));
    } finally {
      CommandManager.setStateBoundary(null);
    }
  }

  private static Path write(Path dir, String name, String text) throws IOException {
    return Files.writeString(dir.resolve(name), text);
  }

  @Test
  void theFullTraceMarksTheStepsOfAScriptAndGivesThemItsSession(@TempDir Path dir)
      throws IOException {
    Path script = write(dir, "one.weasis", "math:add --a 1 --b 1\n");
    Path logs = Files.createDirectory(dir.resolve("audit"));
    PluginManager plugins = mock(PluginManager.class);
    when(plugins.getExtensions(CommandExtension.class)).thenReturn(List.of(new MathExtension()));
    CommandManager manager =
        new CommandManager(
            plugins, new CommandAudit(logs, CommandAudit.Mode.FULL), RemotePolicy.allowAll());
    CommandResult result =
        CommandAudit.withSession(
            "run-1",
            () ->
                manager.run(
                    List.of("script:run", "--file", script.toString()), CommandOrigin.REMOTE));
    List<String> lines;
    try (var files = Files.list(logs)) {
      lines = Files.readAllLines(files.findFirst().orElseThrow());
    }
    String step = lines.stream().filter(l -> l.contains("\"verb\":\"add\"")).findFirst().orElse("");
    String run = lines.stream().filter(l -> l.contains("\"verb\":\"run\"")).findFirst().orElse("");
    assertAll(
        () -> assertEquals(CommandResult.OK, result.status(), result.error()),
        () -> assertTrue(step.contains("\"nested\":true"), lines.toString()),
        () -> assertTrue(step.contains("\"session\":\"run-1\""), step),
        () -> assertTrue(run.contains("\"session\":\"run-1\""), run),
        () -> assertFalse(run.contains("\"nested\""), run));
  }

  @Test
  void aStepReadsWhatAnEarlierStepReturned(@TempDir Path dir) throws IOException {
    Path script =
        write(
            dir,
            "sum.weasis",
            """
            # two steps, the second reading the first
            $first = math:add --a ${a} --b 3
            @expect ${first.sum} == 5
            math:add --a ${first.sum} --b 0
            """);
    CommandResult result = run(script, "--set", "a=2");
    assertAll(
        () -> assertEquals(CommandResult.OK, result.status(), result.error()),
        () -> assertTrue(result.body().contains("\"step\":1"), result.body()),
        () -> assertTrue(result.body().contains("\"sum\":5"), result.body()),
        () -> assertTrue(result.body().contains("\"failed\":0"), result.body()),
        () -> assertTrue(result.body().contains("\"steps\":3"), result.body()));
  }

  @Test
  void aFailedExpectationFailsTheRunAndNamesTheStep(@TempDir Path dir) throws IOException {
    Path script =
        write(
            dir,
            "wrong.weasis",
            """
            $first = math:add --a 2 --b 3
            @expect ${first.sum} ~ 9 +-0.5
            math:add --a 1 --b 1
            """);
    CommandResult stops = run(script);
    CommandResult keepsGoing = run(script, "--keep-going");
    assertAll(
        () -> assertFalse(stops.isOk()),
        () -> assertTrue(stops.error().contains("Step 2 (line 2)"), stops.error()),
        () -> assertTrue(stops.body().contains("\"failed\":1"), stops.body()),
        () -> assertTrue(stops.body().contains("\"skipped\":1"), stops.body()),
        () -> assertTrue(keepsGoing.body().contains("\"ran\":3"), keepsGoing.body()));
  }

  @Test
  void aRunAnswersOneObjectPerStepThenASummary(@TempDir Path dir) throws IOException {
    Path script = write(dir, "two.weasis", "math:add --a 1 --b 1\nmath:add --a 2 --b 2\n");
    CommandResult result = run(script, "--brief");
    List<String> lines = result.body().lines().filter(line -> !line.isBlank()).toList();
    assertAll(
        () -> assertEquals(3, lines.size(), result.body()),
        () -> assertTrue(lines.get(0).startsWith("{"), lines.get(0)),
        () -> assertTrue(lines.get(0).contains("\"command\":\"math:add\""), lines.get(0)),
        () -> assertFalse(lines.get(0).contains("\"body\""), "--brief leaves the bodies out"),
        () -> assertTrue(lines.get(2).contains("\"summary\""), lines.get(2)));
  }

  @Test
  void aPlainStepBodyIsQuoted(@TempDir Path dir) throws IOException {
    Path script = write(dir, "plain.weasis", "plain:line\n");
    CommandResult result = run(script);
    String step =
        result.body().lines().filter(line -> line.contains("\"step\":1")).findFirst().orElseThrow();
    assertAll(
        () -> assertEquals(CommandResult.OK, result.status(), result.error()),
        () -> assertTrue(step.contains("\"body\":\"4.8.0-SNAPSHOT\""), step));
  }

  @Test
  void checkParsesWithoutRunning(@TempDir Path dir) throws IOException {
    Path good = write(dir, "good.weasis", "math:add --a 1\n@expect ${x.sum} == 1\n");
    Path bad = write(dir, "bad.weasis", "math:pow --a 1\nscript:run --file x\n@expect nothing\n");
    CommandResult ok =
        manager()
            .run(List.of("script:check", "--file", good.toString()), CommandOrigin.LAUNCH_ARGS);
    CommandResult wrong =
        manager().run(List.of("script:check", "--file", bad.toString()), CommandOrigin.LAUNCH_ARGS);
    assertAll(
        () -> assertEquals(CommandResult.OK, ok.status(), ok.error()),
        () -> assertTrue(ok.body().replace(" ", "").contains("\"problems\":[]"), ok.body()),
        () -> assertFalse(wrong.isOk()),
        () -> assertTrue(wrong.body().contains("unknown command 'math:pow'"), wrong.body()),
        () -> assertTrue(wrong.body().contains("does not run a script"), wrong.body()),
        () -> assertTrue(wrong.body().contains("line 3"), wrong.body()));
  }

  @Test
  void aLinkDoesNotCarryAScript(@TempDir Path dir) throws IOException {
    Path script = write(dir, "link.weasis", "math:add --a 1 --b 1\n");
    CommandResult fromLink =
        manager().run(List.of("script:run", "--file", script.toString()), CommandOrigin.URI);
    assertAll(
        () -> assertFalse(fromLink.isOk()),
        () -> assertTrue(fromLink.error().contains("weasis://"), fromLink.error()));
  }

  @Test
  void aReportIsWrittenForTheContinuousIntegration(@TempDir Path dir) throws IOException {
    Path script =
        write(dir, "report.weasis", "$sum = math:add --a 1 --b 1\n@expect ${sum.sum} == 3\n");
    Path report = dir.resolve("report.xml");
    run(script, "--keep-going", "--report", report.toString());
    String xml = Files.readString(report);
    assertAll(
        () -> assertTrue(xml.contains("<testsuite name=\"report.weasis\""), xml),
        () -> assertTrue(xml.contains("failures=\"1\""), xml),
        () -> assertTrue(xml.contains("<failure message="), xml),
        // the failed line as written and the answer it looked at
        () -> assertTrue(xml.contains(">${sum.sum} == 3"), xml),
        () -> assertTrue(xml.contains("$sum (line 1) = {"), xml));
  }

  @Test
  void aWaitStepBlocksUntilTheEventAndBindsIt(@TempDir Path dir) throws Exception {
    CommandManager manager = manager();
    Path script = dir.resolve("wait.weasis");
    Files.writeString(
        script,
        """
        math:add --a 1 --b 2
        $e = @wait test:done --timeout 5 --where step=two
        @expect ${event.step} == two
        @expect ${e.count} == 3
        """);
    Thread.ofVirtual()
        .start(
            () -> {
              try {
                Thread.sleep(200);
              } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
              }
              manager.eventBus().publish(Event.of("test:done").put("step", "one").put("count", 1));
              manager.eventBus().publish(Event.of("test:done").put("step", "two").put("count", 3));
            });
    CommandResult result =
        manager.run(List.of("script:run", "--file", script.toString()), CommandOrigin.LAUNCH_ARGS);
    assertAll(
        () -> assertTrue(result.isOk(), result.error()),
        () -> assertTrue(result.body().contains("\"command\":\"@wait\""), result.body()),
        () -> assertTrue(result.body().contains("\"failed\":0"), result.body()));
  }

  @Test
  void theLimitOfTheRunEndsAWaitThatWouldOutliveIt(@TempDir Path dir) throws Exception {
    CommandManager manager = manager();
    Path script = dir.resolve("long-wait.weasis");
    Files.writeString(script, "@wait test:never --timeout 60\n");
    long start = System.currentTimeMillis();

    CommandResult result =
        manager.run(
            List.of("script:run", "--file", script.toString(), "--timeout", "1"),
            CommandOrigin.LAUNCH_ARGS);

    long waited = System.currentTimeMillis() - start;
    assertAll(
        () -> assertEquals(CommandResult.ERROR, result.status()),
        () -> assertTrue(result.body().contains("\"status\":4"), result.body()),
        () -> assertTrue(waited < 10_000, "waited " + waited + " ms"));
  }

  @Test
  void aWaitThatTimesOutFailsItsStepAndCheckSeesABadWait(@TempDir Path dir) throws Exception {
    CommandManager manager = manager();
    Path script = dir.resolve("wait.weasis");
    Files.writeString(script, "@wait test:never --timeout 0.2\n");
    CommandResult result =
        manager.run(List.of("script:run", "--file", script.toString()), CommandOrigin.LAUNCH_ARGS);
    Path bad = dir.resolve("bad.weasis");
    Files.writeString(bad, "@wait --timeout 3\n@wait nonamespace\n@wait a:b --later 2\n");
    CommandResult check =
        manager.run(List.of("script:check", "--file", bad.toString()), CommandOrigin.LAUNCH_ARGS);
    assertAll(
        () -> assertEquals(CommandResult.ERROR, result.status()),
        () -> assertTrue(result.body().contains("\"status\":4"), result.body()),
        () -> assertTrue(result.error().contains("No event matching 'test:never'"), result.error()),
        () -> assertEquals(CommandResult.ERROR, check.status()),
        () ->
            assertTrue(check.body().contains("line 1: A wait names the event first"), check.body()),
        () -> assertTrue(check.body().contains("line 2: An event is named"), check.body()),
        () ->
            assertTrue(
                check.body().contains("line 3: Unknown option of @wait: --later"), check.body()));
  }

  @Test
  void checkFindsQuotesEarlyReferencesAndParameters(@TempDir Path dir) throws IOException {
    Path script =
        write(
            dir,
            "refs.weasis",
            """
            math:add --a "${data} --b 1
            @expect ${y.sum} == 1
            $y = math:add --a ${data} --b ${count}
            @wait math:done --timeout 1
            @expect ${event.sum} == ${y.sum}
            """);
    CommandResult result =
        manager()
            .run(List.of("script:check", "--file", script.toString()), CommandOrigin.LAUNCH_ARGS);
    String body = result.body().replace(" ", "").replace("\n", "");
    assertAll(
        () -> assertFalse(result.isOk()),
        () -> assertTrue(result.body().contains("line 1: unterminated quote"), result.body()),
        () ->
            assertTrue(
                result.body().contains("line 2: '${y}' is used before line 3 assigns it"),
                result.body()),
        () ->
            assertFalse(
                result.body().contains("'${event}'"), "the wait assigns event: " + result.body()),
        () ->
            assertTrue(
                body.contains("\"parameters\":[\"data\",\"count\"]"),
                "the names never assigned are the parameters, in order of use: " + body));
  }

  @Test
  void anEmptyArgumentIsAUsageErrorNotAStackMessage() {
    CommandResult result = manager().run(List.of("math:add", ""), CommandOrigin.REMOTE);
    assertAll(
        () -> assertEquals(CommandResult.USAGE, result.status(), result.error()),
        () -> assertTrue(result.error().contains("Unexpected empty argument"), result.error()),
        () -> assertFalse(result.error().contains("IndexOutOfBounds"), result.error()));
  }

  @Test
  void aFailsStepPassesOnARefusalAndFailsOnASuccess(@TempDir Path dir) throws IOException {
    Path refused =
        write(
            dir,
            "refused.weasis",
            "$bad = @fails math:add --a nope\n@expect ${bad.code} == usage\nmath:add --a 1 --b 2\n");
    Path passed = write(dir, "passed.weasis", "@fails math:add --a 1 --b 2\n");
    CommandResult ok =
        manager()
            .run(List.of("script:run", "--file", refused.toString()), CommandOrigin.LAUNCH_ARGS);
    CommandResult wrong =
        manager()
            .run(List.of("script:run", "--file", passed.toString()), CommandOrigin.LAUNCH_ARGS);
    CommandResult checked =
        manager()
            .run(List.of("script:check", "--file", refused.toString()), CommandOrigin.LAUNCH_ARGS);
    assertAll(
        () -> assertEquals(CommandResult.OK, ok.status(), ok.error() + ok.body()),
        () -> assertTrue(ok.body().contains("\"ran\":3,\"failed\":0"), ok.body()),
        () -> assertFalse(wrong.isOk()),
        () -> assertTrue(wrong.error().contains("@fails expected a refusal"), wrong.error()),
        () -> assertEquals(CommandResult.OK, checked.status(), checked.error()));
  }

  @Test
  void checkValidatesTheOptionsOfEachStepWithoutRunningIt(@TempDir Path dir) throws IOException {
    Path script =
        write(
            dir,
            "options.weasis",
            "math:add --a 1 --b 2\n"
                + "math:add --a ${p} --b ${q.value}\n"
                + "math:add --a 1 --bogus 2\n"
                + "math:add --a nope --b 2\n"
                + "@fails math:add --a nope\n"
                + "script:file --path \"${out}/x.png\"\n"
                + "script:pause --seconds soon\n");
    CommandResult checked =
        manager()
            .run(List.of("script:check", "--file", script.toString()), CommandOrigin.LAUNCH_ARGS);
    String body = checked.body();
    assertAll(
        () -> assertFalse(checked.isOk()),
        () -> assertFalse(body.contains("line 1:"), body),
        () -> assertFalse(body.contains("line 2:"), "a reference passes any type: " + body),
        () -> assertTrue(body.contains("line 3:") && body.contains("--bogus"), body),
        () -> assertTrue(body.contains("line 4:") && body.contains("nope"), body),
        () -> assertFalse(body.contains("line 5:"), "a refusal may be wrong on purpose: " + body),
        () -> assertFalse(body.contains("line 6:"), body),
        () -> assertTrue(body.contains("line 7:") && body.contains("soon"), body),
        () -> assertFalse(body.contains(String.valueOf(CommandModel.UNKNOWN_VALUE)), body));
  }

  @Test
  void aStepThatOutlivesItsLimitTimesOutAndTheRunGoesOn(@TempDir Path dir) throws IOException {
    Path script = write(dir, "slow.weasis", "script:pause --seconds 30\nmath:add --a 1 --b 2\n");
    long start = System.nanoTime();
    CommandResult step =
        manager()
            .run(
                List.of(
                    "script:run",
                    "--file",
                    script.toString(),
                    "--step-timeout",
                    "1",
                    "--keep-going"),
                CommandOrigin.LAUNCH_ARGS);
    CommandResult whole =
        manager()
            .run(
                List.of("script:run", "--file", script.toString(), "--timeout", "1"),
                CommandOrigin.LAUNCH_ARGS);
    long seconds = java.time.Duration.ofNanos(System.nanoTime() - start).toSeconds();
    assertAll(
        () -> assertFalse(step.isOk()),
        () -> assertTrue(step.body().contains("\"ran\":2,\"failed\":1"), step.body()),
        () -> assertTrue(step.body().contains("timed out"), step.body()),
        () -> assertFalse(whole.isOk()),
        () -> assertTrue(whole.body().contains("timed out"), whole.body()),
        () -> assertTrue(seconds < 15, "both runs gave up on the pause: " + seconds + " s"));
  }

  @Test
  void aScriptAssertsOnTheFileAStepWrote(@TempDir Path dir) throws IOException {
    Path file = Files.writeString(dir.resolve("out.csv"), "abc");
    Files.createDirectories(dir.resolve("export/sub"));
    Files.writeString(dir.resolve("export/a.dcm"), "12");
    Files.writeString(dir.resolve("export/sub/b.dcm"), "345");
    Path script =
        write(
            dir,
            "file.weasis",
            "$f = script:file --path \"${dir}/out.csv\"\n"
                + "@expect ${f.exists} == true\n"
                + "@expect ${f.kind} == file\n"
                + "@expect ${f.size} == 3\n"
                + "@expect ${f.sha256} == "
                + "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad\n"
                + "$d = script:file --path \"${dir}/export\"\n"
                + "@expect ${d.kind} == folder\n"
                + "@expect ${d.files} == 2\n"
                + "@expect ${d.size} == 5\n"
                + "$none = script:file --path \"${dir}/missing.pdf\"\n"
                + "@expect ${none.exists} == false\n");
    CommandResult ran =
        manager()
            .run(
                List.of(
                    "script:run", "--file", script.toString(), "--set", "dir=" + file.getParent()),
                CommandOrigin.LAUNCH_ARGS);
    assertAll(
        () -> assertEquals(CommandResult.OK, ran.status(), ran.error() + ran.body()),
        () -> assertTrue(ran.body().contains("\"failed\":0"), ran.body()));
  }

  /** A guide bar played by the test: it records what it is told and answers from a list. */
  static final class RecordingGuide implements ScriptGuide, ScriptGuide.Session {
    final List<String> told = new java.util.concurrent.CopyOnWriteArrayList<>();
    final java.util.Deque<Choice> onFailure = new java.util.concurrent.ConcurrentLinkedDeque<>();
    final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
    volatile Choice onSettle = Choice.NEXT;
    volatile Choice onTurn;
    volatile boolean busy;
    volatile Runnable closing;

    @Override
    public void onClose(Runnable task) {
      closing = task;
    }

    @Override
    public Session open(String label, List<String> sections, Pace pace) {
      if (busy) {
        throw new IllegalStateException("Another guided script is on screen");
      }
      told.add("open " + label + " " + sections + " " + pace);
      return this;
    }

    @Override
    public void section(int index, String title) {
      told.add("section " + index + " " + title);
    }

    @Override
    public Choice settle(boolean turnFollows) {
      told.add("settle " + turnFollows);
      return onSettle;
    }

    @Override
    public Choice pause(long millis) {
      told.add("pause " + millis);
      return Choice.NEXT;
    }

    @Override
    public void turn(long timeoutMillis) {
      told.add("turn " + timeoutMillis);
    }

    @Override
    public Choice turnChoice() {
      return onTurn;
    }

    @Override
    public void turnEnded() {
      told.add("turn ended");
    }

    @Override
    public void assess() {
      told.add("assess");
    }

    @Override
    public void results(List<ScriptGuide.SectionResult> sections, boolean assessment) {
      sections.forEach(
          r ->
              told.add(
                  "result "
                      + r.index()
                      + " "
                      + r.title()
                      + " "
                      + r.outcome()
                      + " "
                      + r.failures()));
      told.add("results assessment " + assessment);
    }

    @Override
    public Choice failed(String message, String hint, boolean canRestart) {
      told.add("failed " + message + " | " + hint + " | " + canRestart);
      Choice choice = onFailure.poll();
      return choice == null ? Choice.NEXT : choice;
    }

    @Override
    public Choice failed(String message, String hint, boolean canRestart, boolean canShow) {
      told.add("failed " + message + " | " + hint + " | " + canRestart + " | show " + canShow);
      Choice choice = onFailure.poll();
      return choice == null ? Choice.NEXT : choice;
    }

    @Override
    public void score(int first, int helped, int shown, int missed) {
      told.add("score " + first + " " + helped + " " + shown + " " + missed);
    }

    @Override
    public void notRestored(List<String> what) {
      told.add("not restored " + what);
    }

    @Override
    public void finish(boolean ok, String message) {
      told.add("finish " + ok + " " + message);
      done.countDown();
    }

    boolean await() throws InterruptedException {
      return done.await(10, java.util.concurrent.TimeUnit.SECONDS);
    }
  }

  @Test
  void aSectionNamesTheStepsBelowItAndARunCanBeLimitedToSome(@TempDir Path dir) throws IOException {
    Path script =
        write(
            dir,
            "sections.weasis",
            "math:add --a 1 --b 1\n"
                + "@section \"First\"\n"
                + "math:add --a 2 --b 2\n"
                + "@section \"Second\"\n"
                + "$s = math:add --a 3 --b 3\n"
                + "@expect ${s.sum} == 6\n"
                + "@hint \"Add again.\"\n");
    CommandResult all = run(CommandOrigin.LAUNCH_ARGS, script);
    CommandResult second = run(CommandOrigin.LAUNCH_ARGS, script, "--from-section", "2");
    CommandResult check =
        manager().run(List.of("script:check", "--file", script.toString()), CommandOrigin.REMOTE);
    assertAll(
        () -> assertTrue(all.isOk(), all.error() + all.body()),
        () -> assertTrue(all.body().contains("\"command\":\"@section\""), all.body()),
        () -> assertTrue(all.body().contains("\"section\":2"), all.body()),
        () -> assertTrue(all.body().contains("\"sections\":2"), all.body()),
        () -> assertTrue(second.isOk(), second.error() + second.body()),
        () -> assertTrue(second.body().contains("\"ran\":5"), second.body()),
        () -> assertFalse(second.body().contains("\"section\":1"), second.body()),
        () -> assertTrue(check.isOk(), check.body() + check.error()));
  }

  @Test
  void checkReportsAnEmptySectionAndAHintThatExplainsNothing(@TempDir Path dir) throws IOException {
    Path script =
        write(
            dir,
            "bad.weasis",
            "@section\n"
                + "@section \"Empty\"\n"
                + "@section \"Last\"\n"
                + "math:add --a 1 --b 1\n"
                + "@hint \"Nothing above to explain.\"\n");
    CommandResult check =
        manager().run(List.of("script:check", "--file", script.toString()), CommandOrigin.REMOTE);
    String body = check.body();
    assertAll(
        () -> assertFalse(check.isOk()),
        () -> assertTrue(body.contains("line 1: a section has a title"), body),
        () -> assertTrue(body.contains("line 1: the section has no line"), body),
        () -> assertTrue(body.contains("line 2: the section has no line"), body),
        () -> assertTrue(body.contains("line 5: a hint follows the @expect or the @wait"), body));
  }

  @Test
  void aGuidedRunAnswersAtOnceHoldsOnItsCommandsAndPlaysAFailedSectionAgain(@TempDir Path dir)
      throws Exception {
    Path script =
        write(
            dir,
            "lesson.weasis",
            "math:add --a 1 --b 1\n"
                + "@section \"Add\"\n"
                + "$s = math:add --a 2 --b 2\n"
                + "script:pause --seconds 5\n"
                + "@expect ${s} == 5\n"
                + "@hint \"Two and two.\"\n");
    RecordingGuide guide = new RecordingGuide();
    guide.onFailure.add(ScriptGuide.Choice.RESTART);
    RecordingBoundary boundary = new RecordingBoundary();
    CommandManager.setStateBoundary(boundary);
    CommandManager.setScriptGuide(guide);
    try {
      CommandManager manager = manager();
      long before = manager.eventBus().lastSequence();
      long start = System.nanoTime();
      CommandResult result =
          manager.run(
              List.of("script:run", "--guided", "--file", script.toString()), CommandOrigin.REMOTE);
      assertTrue(result.isOk(), result.error() + result.body());
      assertTrue(result.body().contains("\"guided\": true"), result.body());
      assertTrue(guide.await(), "the run did not end: " + guide.told);
      long seconds = java.time.Duration.ofNanos(System.nanoTime() - start).toSeconds();
      java.util.Optional<Event> finished =
          manager
              .eventBus()
              .await(
                  org.weasis.core.api.event.EventFilter.parse("script:run.finished", List.of()),
                  before,
                  java.time.Duration.ofSeconds(5));
      String told = String.join("\n", guide.told);
      assertAll(
          () -> assertTrue(told.contains("open lesson.weasis [Add] MANUAL"), told),
          () -> assertTrue(told.contains("section 1 Add"), told),
          () -> assertTrue(told.contains("pause 5000"), told),
          () -> assertTrue(seconds < 5, "the pause was left to the guide: " + seconds + " s"),
          () -> assertTrue(told.contains("| Two and two. | true"), told),
          () -> assertEquals(2, guide.told.stream().filter("section 1 Add"::equals).count()),
          () -> assertTrue(told.contains("finish false Step 5 (line 5) failed"), told),
          () -> assertEquals(List.of("cp-2"), boundary.rollbacks, "the section, not the run"),
          () -> assertTrue(finished.isPresent(), "no script:run.finished"),
          () -> assertEquals(1, finished.orElseThrow().payload().get("restarts")),
          () -> assertEquals(1, finished.orElseThrow().payload().get("failed")));
    } finally {
      CommandManager.setScriptGuide(null);
      CommandManager.setStateBoundary(null);
    }
  }

  @Test
  void aGuidedRunStopsWhereThePersonSaysAndATurnCanBeSkipped(@TempDir Path dir) throws Exception {
    Path script =
        write(
            dir,
            "turn.weasis",
            "math:add --a 1 --b 1\n"
                + "@wait test:never --timeout 30\n"
                + "math:add --a 2 --b 2\n"
                + "math:add --a 3 --b 3\n");
    RecordingGuide guide = new RecordingGuide();
    guide.onTurn = ScriptGuide.Choice.NEXT;
    CommandManager.setScriptGuide(guide);
    try {
      CommandManager manager = manager();
      Thread.ofVirtual()
          .start(
              () -> {
                // the person stops at the first hold after their turn
                while (!guide.told.contains("turn ended")) {
                  Thread.onSpinWait();
                }
                guide.onSettle = ScriptGuide.Choice.STOP;
              });
      CommandResult result =
          manager.run(
              List.of("script:run", "--guided", "--pace", "auto", "--file", script.toString()),
              CommandOrigin.REMOTE);
      assertTrue(result.isOk(), result.error());
      assertTrue(guide.await(), "the run did not end: " + guide.told);
      String told = String.join("\n", guide.told);
      assertAll(
          () -> assertTrue(told.contains("AUTO"), told),
          () -> assertTrue(told.contains("settle true"), "the caption stays for the turn: " + told),
          () -> assertTrue(told.contains("turn 30000"), told),
          () ->
              assertTrue(
                  guide.told.stream().noneMatch(t -> t.startsWith("failed")),
                  "a skipped turn asks nothing: " + told),
          () -> assertEquals(2, guide.told.stream().filter(t -> t.startsWith("settle")).count()));
      guide.busy = true;
      CommandResult second =
          manager.run(
              List.of("script:run", "--guided", "--file", script.toString()), CommandOrigin.REMOTE);
      assertFalse(second.isOk());
      assertTrue(second.error().contains("Another guided script"), second.error());
    } finally {
      CommandManager.setScriptGuide(null);
    }
    CommandResult none =
        manager()
            .run(
                List.of("script:run", "--guided", "--file", script.toString()),
                CommandOrigin.REMOTE);
    assertFalse(none.isOk());
    assertTrue(none.error().contains("no window"), none.error());
  }

  @Test
  void aCaptionHasNoReaderWhileAPlainScriptRuns(@TempDir Path dir) throws IOException {
    assertFalse(ScriptRunner.isPlainRunActive());
    Path script = write(dir, "plain.weasis", "math:add --a 1 --b 1\n");
    boolean[] during = new boolean[1];
    new ScriptRunner(manager(), CommandOrigin.LAUNCH_ARGS)
        .run(
            ScriptParser.parse(Files.readString(script)),
            new ScriptValues(),
            ScriptRunner.Options.defaults(),
            _ -> during[0] = ScriptRunner.isPlainRunActive());
    assertTrue(during[0]);
    assertFalse(ScriptRunner.isPlainRunActive());
  }

  @Test
  void aNamespaceWrittenWithAMinusIsClosedToRemoteCallers() {
    RemotePolicy policy = new RemotePolicy(true, java.util.Set.of("*", "-guide"));
    assertAll(
        () -> assertTrue(policy.allows("dicom")),
        () -> assertFalse(policy.allows("guide")),
        () -> assertTrue(RemotePolicy.allowAll().allows("guide")));
  }

  @Test
  void aReferenceGivesANumberWithTheDecimalsItAsksFor() {
    ScriptValues values = new ScriptValues();
    values.setBody(
        "m", "{\"value\":24.4140625,\"unit\":\"mm\",\"codes\":[{\"key\":\"SCT:1\",\"n\":2}]}");
    assertAll(
        () -> assertEquals("24.4 mm", values.substitute("${m.value:1} ${m.unit}")),
        () -> assertEquals("24", values.substitute("${m.value:0}")),
        () -> assertEquals("24.4140625", values.substitute("${m.value}")),
        () -> assertEquals("mm", values.substitute("${m.unit:2}"), "not a number: left as it is"),
        () ->
            assertEquals("2", values.substitute("${m.codes[key=SCT:1].n}"), "a colon in an index"));
  }

  @Test
  void aKeptAnswerIsStructuredWhateverStartedTheScript(@TempDir Path dir) throws IOException {
    Path script =
        write(
            dir,
            "menu.weasis",
            """
            $first = math:add --a 2 --b 3
            @expect ${first.sum} == 5
            """);
    CommandResult result = run(CommandOrigin.LAUNCH_ARGS, script);
    assertEquals(CommandResult.OK, result.status(), result.error() + result.body());
  }

  @Test
  void theLinesBelowTheEndArePlayedWhateverSectionsARunIsLimitedTo(@TempDir Path dir)
      throws IOException {
    Path script =
        write(
            dir,
            "end.weasis",
            "math:add --a 1 --b 1\n"
                + "@section \"First\"\n"
                + "math:add --a 2 --b 2\n"
                + "@section \"Second\"\n"
                + "math:add --a 3 --b 3\n"
                + "@end\n"
                + "$last = math:add --a 4 --b 4\n"
                + "@expect ${last.sum} == 8\n");
    Path bad = write(dir, "bad.weasis", "@end\nmath:add --a 1 --b 1\n");
    CommandResult first = run(script, "--to-section", "1");
    CommandResult check =
        manager().run(List.of("script:check", "--file", bad.toString()), CommandOrigin.REMOTE);
    String body = check.body() + check.error();
    assertAll(
        () -> assertTrue(first.isOk(), first.error() + first.body()),
        // the preparation, the title and the line of the first section, the end and its two lines
        () -> assertTrue(first.body().contains("\"ran\":6"), first.body()),
        () -> assertTrue(first.body().contains("\"sum\":8"), first.body()),
        () -> assertFalse(first.body().contains("\"sum\":6"), first.body()),
        () -> assertTrue(body.contains("@end closes a section, and none is open"), body));
  }

  /** Stands for the verbs of the viewer that draw a text in an image and take it away. */
  static final class DrawExtension implements CommandExtension {
    static final List<String> CLEARED = new java.util.concurrent.CopyOnWriteArrayList<>();

    @Command(name = "view2d", description = "Verbs that draw.")
    static final class DrawModel {

      @Command(name = "annotate", description = "Draws a text.")
      static final class Annotate implements Callable<Integer> {
        @Option(names = "--text")
        String text;

        @Mixin OutputOptions output;
        @Spec CommandSpec self;

        @Override
        public Integer call() {
          self.commandLine()
              .getOut()
              .println("{\"id\":\"g-" + text + "\",\"target\":{\"view\":\"v1\",\"pane\":2}}");
          return 0;
        }
      }

      @Command(name = "clear-ai", description = "Removes what was drawn.")
      static final class Clear implements Callable<Integer> {
        @Option(names = "--view")
        String view;

        @Option(names = "--pane")
        int pane;

        @Option(names = "--id")
        List<String> ids;

        @Mixin OutputOptions output;

        @Override
        public Integer call() {
          CLEARED.add(view + " " + pane + " " + ids);
          return 0;
        }
      }
    }

    @Override
    public String getNamespace() {
      return "view2d";
    }

    @Override
    public Object getCommandModel() {
      return CommandSpec.forAnnotatedObject(new DrawModel())
          .addSubcommand("annotate", CommandSpec.forAnnotatedObject(new DrawModel.Annotate()))
          .addSubcommand("clear-ai", CommandSpec.forAnnotatedObject(new DrawModel.Clear()));
    }
  }

  @Test
  void whatAGuidedRunDrewInTheImagesGoesWhenItsBarIsClosed(@TempDir Path dir) throws Exception {
    Path script =
        write(
            dir,
            "draw.weasis",
            "view2d:annotate --text a\nmath:add --a 1 --b 1\nview2d:annotate --text b\n");
    PluginManager plugins = mock(PluginManager.class);
    when(plugins.getExtensions(CommandExtension.class))
        .thenReturn(List.of(new MathExtension(), new DrawExtension()));
    CommandManager manager =
        new CommandManager(plugins, CommandAudit.disabled(), RemotePolicy.allowAll());
    DrawExtension.CLEARED.clear();
    RecordingGuide guide = new RecordingGuide();
    RecordingGuide kept = new RecordingGuide();
    try {
      CommandManager.setScriptGuide(guide);
      manager.run(
          List.of("script:run", "--guided", "--file", script.toString()), CommandOrigin.REMOTE);
      assertTrue(guide.await(), "the run did not end: " + guide.told);
      assertEquals(List.of(), DrawExtension.CLEARED, "nothing goes before the bar is closed");
      guide.closing.run();
      CommandManager.setScriptGuide(kept);
      manager.run(
          List.of("script:run", "--guided", "--keep", "--file", script.toString()),
          CommandOrigin.REMOTE);
      assertTrue(kept.await(), "the run did not end: " + kept.told);
      assertAll(
          () -> assertEquals(List.of("v1 2 [g-a, g-b]"), DrawExtension.CLEARED),
          () -> assertEquals(null, kept.closing, "--keep leaves the display as it is"));
    } finally {
      CommandManager.setScriptGuide(null);
    }
  }

  @Test
  void anAssessmentCountsAFailedCheckAndGoesOnWithoutAsking(@TempDir Path dir) throws Exception {
    Path script =
        write(
            dir,
            "assess.weasis",
            "@section \"Wrong\"\n"
                + "$a = math:add --a 2 --b 2\n"
                + "@expect ${a.sum} == 5\n"
                + "@hint \"Two and two.\"\n"
                + "@expect ${a.sum} == 6\n"
                + "@show\n"
                + "math:add --a 20 --b 20\n"
                + "@section \"Right\"\n"
                + "$b = math:add --a 1 --b 1\n"
                + "@expect ${b.sum} == 2\n");
    RecordingGuide guide = new RecordingGuide();
    RecordingBoundary boundary = new RecordingBoundary();
    CommandManager.setStateBoundary(boundary);
    CommandManager.setScriptGuide(guide);
    try {
      CommandManager manager = manager();
      CommandResult result =
          manager.run(
              List.of("script:run", "--guided", "--assess", "--file", script.toString()),
              CommandOrigin.REMOTE);
      assertTrue(result.isOk(), result.error() + result.body());
      assertTrue(guide.await(), "the run did not end: " + guide.told);
      String told = String.join("\n", guide.told);
      CommandResult plain =
          manager.run(
              List.of("script:run", "--assess", "--file", script.toString()), CommandOrigin.REMOTE);
      assertAll(
          () -> assertTrue(guide.told.contains("assess"), told),
          () -> assertEquals(0, guide.told.stream().filter(t -> t.startsWith("failed")).count()),
          () -> assertEquals(1, guide.told.stream().filter("section 1 Wrong"::equals).count()),
          () -> assertEquals(1, guide.told.stream().filter("section 2 Right"::equals).count()),
          () -> assertTrue(told.contains("score 1 0 0 1"), told),
          () -> assertTrue(guide.told.contains("result 1 Wrong not-done 1"), told),
          () -> assertTrue(guide.told.contains("result 2 Right first-try 0"), told),
          () -> assertTrue(guide.told.contains("results assessment true"), told),
          () -> assertFalse(plain.isOk(), "an assessment is a guided run"));
    } finally {
      CommandManager.setScriptGuide(null);
      CommandManager.setStateBoundary(null);
    }
  }

  @Test
  void goingOnAfterAFailedCheckLeavesTheRestOfTheSection(@TempDir Path dir) throws Exception {
    Path script =
        write(
            dir,
            "missed.weasis",
            "@section \"Wrong\"\n"
                + "$a = math:add --a 2 --b 2\n"
                + "@expect ${a.sum} == 5\n"
                + "@expect ${a.sum} == 6\n"
                + "@section \"Next\"\n"
                + "$b = math:add --a 1 --b 1\n"
                + "@expect ${b.sum} == 2\n");
    RecordingGuide guide = new RecordingGuide();
    guide.onFailure.add(ScriptGuide.Choice.NEXT);
    RecordingBoundary boundary = new RecordingBoundary();
    CommandManager.setStateBoundary(boundary);
    CommandManager.setScriptGuide(guide);
    try {
      CommandResult result =
          manager()
              .run(
                  List.of("script:run", "--guided", "--file", script.toString()),
                  CommandOrigin.REMOTE);
      assertTrue(result.isOk(), result.error() + result.body());
      assertTrue(guide.await(), "the run did not end: " + guide.told);
      String told = String.join("\n", guide.told);
      assertAll(
          // the second check of the section is not played
          () -> assertEquals(1, guide.told.stream().filter(t -> t.startsWith("failed")).count()),
          () -> assertEquals(1, guide.told.stream().filter("section 2 Next"::equals).count()),
          () -> assertTrue(told.contains("score 1 0 0 1"), told));
    } finally {
      CommandManager.setScriptGuide(null);
      CommandManager.setStateBoundary(null);
    }
  }

  @Test
  void aDemonstrationIsPlayedOnlyWhenAskedThenTheSectionAgainAndTheRunIsScored(@TempDir Path dir)
      throws Exception {
    Path script =
        write(
            dir,
            "quiz.weasis",
            "@section \"Right\"\n"
                + "$a = math:add --a 1 --b 1\n"
                + "@expect ${a.sum} == 2\n"
                + "@show\n"
                + "math:add --a 10 --b 10\n"
                + "@section \"Wrong\"\n"
                + "$b = math:add --a 2 --b 2\n"
                + "@expect ${b.sum} == 5\n"
                + "@hint \"Two and two.\"\n"
                + "@show 2\n"
                + "math:add --a 20 --b 20\n"
                + "@section \"No check\"\n"
                + "math:add --a 3 --b 3\n"
                + "@end\n"
                + "math:add --a 4 --b 4\n");
    RecordingGuide guide = new RecordingGuide();
    // first failure: try again; second: show me; third (after the demonstration): go on
    guide.onFailure.add(ScriptGuide.Choice.RESTART);
    guide.onFailure.add(ScriptGuide.Choice.SHOW);
    guide.onFailure.add(ScriptGuide.Choice.NEXT);
    RecordingBoundary boundary = new RecordingBoundary();
    CommandManager.setStateBoundary(boundary);
    CommandManager.setScriptGuide(guide);
    try {
      CommandManager manager = manager();
      CommandResult result =
          manager.run(
              List.of("script:run", "--guided", "--file", script.toString()), CommandOrigin.REMOTE);
      assertTrue(result.isOk(), result.error() + result.body());
      assertTrue(guide.await(), "the run did not end: " + guide.told);
      String told = String.join("\n", guide.told);
      List<String> failures = guide.told.stream().filter(t -> t.startsWith("failed")).toList();
      assertAll(
          () -> assertEquals(3, failures.size(), told),
          () -> assertTrue(failures.get(0).endsWith("| true | show false"), told),
          () -> assertTrue(failures.get(1).endsWith("| true | show true"), told),
          () -> assertEquals(3, guide.told.stream().filter("section 2 Wrong"::equals).count()),
          () -> assertEquals(1, guide.told.stream().filter("section 1 Right"::equals).count()),
          () -> assertEquals(1, guide.told.stream().filter("section 3 No check"::equals).count()),
          // one first try, none helped, one shown, none missed; the section with no check is not
          // counted
          () -> assertTrue(told.contains("score 1 0 1 0"), told));
    } finally {
      CommandManager.setScriptGuide(null);
      CommandManager.setStateBoundary(null);
    }
  }

  @Test
  void aPlainRunSkipsADemonstrationAndTheCheckSaysWhereOneMayBe(@TempDir Path dir)
      throws IOException {
    Path script =
        write(
            dir,
            "plain.weasis",
            "@section \"One\"\n"
                + "$a = math:add --a 1 --b 1\n"
                + "@expect ${a.sum} == 2\n"
                + "@show\n"
                + "nothing:here\n"
                + "@end\n");
    CommandResult ran =
        manager().run(List.of("script:run", "--file", script.toString()), CommandOrigin.REMOTE);
    assertTrue(ran.isOk(), ran.error() + ran.body());
    assertFalse(ran.body().contains("nothing:here"), ran.body());

    List<String> problems =
        new ScriptRunner(manager(), CommandOrigin.LAUNCH_ARGS)
            .check(
                ScriptParser.parse(
                    "@show\nmath:add --a 1 --b 1\n@section \"S\"\nmath:add --a 1 --b 1\n@show\n"));
    String all = String.join("\n", problems);
    assertAll(
        () -> assertTrue(all.contains("@show is the demonstration of a section"), all),
        () -> assertTrue(all.contains("@show comes after a check"), all),
        () -> assertTrue(all.contains("the demonstration has no line"), all));
  }
}
