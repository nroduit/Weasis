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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.awt.EventQueue;
import java.awt.Frame;
import java.awt.GraphicsEnvironment;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import javax.swing.JDialog;
import javax.swing.JOptionPane;
import javax.swing.WindowConstants;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.command.DialogRegistry.Ended;
import org.weasis.core.api.command.DialogRegistry.Entry;
import org.weasis.core.api.command.DialogRegistry.Kind;
import org.weasis.core.api.command.DialogRegistry.Outcome;

/**
 * The rules on real dialogs: what {@code -y} and an unattended instance do to a question, a message
 * and an input, and what the verbs can do to the ones left open. It opens windows, so it runs only
 * when asked ({@code -Dweasis.test.windows=true}), on a display that is nobody's screen: {@code
 * xvfb-run mvn -pl weasis-launcher test -Dtest=DialogRegistryWindowTest
 * -Dweasis.test.windows=true}.
 */
class DialogRegistryWindowTest {

  private static final long LIMIT_MS = 10_000;

  @BeforeAll
  static void install() {
    assumeTrue(Boolean.getBoolean("weasis.test.windows"), "window tests not asked for");
    assumeFalse(GraphicsEnvironment.isHeadless(), "no display");
    DialogRegistry.global().install();
  }

  @AfterEach
  void attended() {
    System.clearProperty(DialogRegistry.UNATTENDED_PROP);
  }

  @Test
  void anUnattendedInstanceClosesAnInput() throws Exception {
    System.setProperty(DialogRegistry.UNATTENDED_PROP, "true");
    CommandContext context = new CommandContext(CommandOrigin.REMOTE);

    Object value = show(context, () -> JOptionPane.showInputDialog(null, "Name"), null);

    Ended ended = last();
    assertAll(
        () -> assertNull(value),
        () -> assertEquals(Kind.INPUT, ended.entry().kind()),
        () -> assertEquals(Outcome.DECLINED, ended.outcome()),
        () -> assertEquals(CommandError.DECLINED, context.declinedError().code()),
        () -> assertTrue(DialogRegistry.global().entries().isEmpty()));
  }

  @Test
  void anInputIsLeftToThePersonEvenWithYesAndCanOnlyBeClosed() throws Exception {
    CommandContext context = new CommandContext(CommandOrigin.REMOTE, true);
    AtomicReference<CommandError> refused = new AtomicReference<>();

    Object value =
        show(
            context,
            () -> JOptionPane.showInputDialog(null, "Name"),
            entry -> {
              try {
                DialogRegistry.global().answer(entry.id(), null);
              } catch (CommandFailure e) {
                refused.set(e.error());
              }
              DialogRegistry.global().close(entry.id());
            });

    Ended ended = last();
    assertAll(
        () -> assertNull(value),
        () -> assertEquals(CommandError.NOT_APPLICABLE, refused.get().code()),
        () -> assertEquals(Kind.INPUT, ended.entry().kind()),
        () -> assertEquals(Outcome.CLOSED_BY_COMMAND, ended.outcome()),
        () -> assertTrue(context.dialogNotices().isEmpty()));
  }

  @Test
  void yesAcknowledgesAMessageOnAnAttendedInstance() throws Exception {
    CommandContext context = new CommandContext(CommandOrigin.REMOTE, true);

    show(
        context,
        () -> {
          JOptionPane.showMessageDialog(null, "Done");
          return null;
        },
        null);

    Ended ended = last();
    assertAll(
        () -> assertEquals(Kind.MESSAGE, ended.entry().kind()),
        () -> assertEquals(Outcome.ACKNOWLEDGED, ended.outcome()),
        () -> assertEquals(1, context.dialogNotices().size()));
  }

  @Test
  void anUnattendedInstanceAcknowledgesAMessage() throws Exception {
    System.setProperty(DialogRegistry.UNATTENDED_PROP, "true");
    CommandContext context = new CommandContext(CommandOrigin.REMOTE);

    show(
        context,
        () -> {
          JOptionPane.showMessageDialog(null, "Done");
          return null;
        },
        null);

    assertEquals(Outcome.ACKNOWLEDGED, last().outcome());
  }

  @Test
  void yesTakesTheDefaultAnswerOfAQuestion() throws Exception {
    CommandContext context = new CommandContext(CommandOrigin.REMOTE, true);

    Object answer =
        show(
            context,
            () -> JOptionPane.showConfirmDialog(null, "Sure?", "T", JOptionPane.YES_NO_OPTION),
            null);

    Ended ended = last();
    assertAll(
        () -> assertEquals(JOptionPane.YES_OPTION, answer),
        () -> assertEquals(Outcome.ACCEPTED, ended.outcome()),
        () -> assertEquals(DialogRegistry.YES, ended.option()),
        () -> assertEquals(1, context.dialogNotices().size()));
  }

  @Test
  void anUnattendedInstanceDeclinesAQuestion() throws Exception {
    System.setProperty(DialogRegistry.UNATTENDED_PROP, "true");
    CommandContext context = new CommandContext(CommandOrigin.REMOTE);

    Object answer =
        show(
            context,
            () -> JOptionPane.showConfirmDialog(null, "Sure?", "T", JOptionPane.YES_NO_OPTION),
            null);

    assertAll(
        () -> assertEquals(JOptionPane.CLOSED_OPTION, answer),
        () -> assertEquals(CommandError.DECLINED, context.declinedError().code()),
        () -> assertEquals(Outcome.DECLINED, last().outcome()),
        () -> assertTrue(context.dialogNotices().isEmpty()));
  }

  @Test
  void aQuestionOfAnAttendedInstanceWaitsForAnAnswer() throws Exception {
    CommandContext context = new CommandContext(CommandOrigin.REMOTE);

    Object answer =
        show(
            context,
            () -> JOptionPane.showConfirmDialog(null, "Sure?", "T", JOptionPane.YES_NO_OPTION),
            entry -> DialogRegistry.global().answer(entry.id(), DialogRegistry.NO));

    Ended ended = last();
    assertAll(
        () -> assertEquals(JOptionPane.NO_OPTION, answer),
        () -> assertEquals(Outcome.ANSWERED, ended.outcome()),
        () -> assertEquals(DialogRegistry.NO, ended.option()),
        () -> assertTrue(context.dialogNotices().isEmpty()));
  }

  @Test
  void aCallReturnsWhenItsCommandOpensAModalWindow() throws Exception {
    DialogRegistry registry = DialogRegistry.global();
    CommandContext context = new CommandContext(CommandOrigin.REMOTE);
    long start = System.currentTimeMillis();

    CommandResult result =
        CommandManager.runWithTimeout(
            () -> {
              registry.commandStarted(context, "test:open"); // NON-NLS
              try {
                EventQueue.invokeAndWait(
                    () ->
                        CommandContext.runWith(
                            context,
                            () -> {
                              JDialog window = new JDialog((Frame) null, "T", true);
                              window.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
                              window.setSize(200, 100);
                              window.setVisible(true);
                              return null;
                            }));
              } finally {
                registry.commandFinished(context);
              }
              return CommandResult.ok("late"); // NON-NLS
            },
            Duration.ofMillis(LIMIT_MS));

    long waited = System.currentTimeMillis() - start;
    List<Entry> open = registry.entries();
    EventQueue.invokeAndWait(() -> open.forEach(entry -> registry.close(entry.id())));
    assertAll(
        () -> assertEquals(CommandResult.OK, result.status()),
        () ->
            assertTrue(result.body().replace(" ", "").contains("\"waiting\":true"), result.body()),
        () -> assertTrue(waited < LIMIT_MS / 2, "waited " + waited + " ms"),
        () -> assertEquals(1, open.size()),
        () -> assertEquals(Kind.WINDOW, open.getFirst().kind()),
        () -> assertEquals("test:open", open.getFirst().command()),
        () -> assertTrue(registry.entries().isEmpty()));
  }

  private static Ended last() {
    return DialogRegistry.global().recent().getLast();
  }

  /**
   * Shows a dialog on the event thread inside a command. A dialog that no rule ends is handed to
   * {@code left}, on the event thread, as a verb would get it; with no {@code left} it is a
   * failure, and the dialog is closed so the test ends.
   */
  private static Object show(CommandContext context, Callable<Object> dialog, Consumer<Entry> left)
      throws Exception {
    AtomicReference<Object> result = new AtomicReference<>();
    AtomicReference<Throwable> failure = new AtomicReference<>();
    Thread shower =
        new Thread(
            () -> {
              try {
                EventQueue.invokeAndWait(
                    () -> {
                      try {
                        result.set(CommandContext.runWith(context, dialog::call));
                      } catch (Throwable e) { // NOSONAR reported to the test thread
                        failure.set(e);
                      }
                    });
              } catch (Exception e) {
                failure.set(e);
              }
            });
    shower.start();
    long end = System.currentTimeMillis() + LIMIT_MS;
    boolean handed = false;
    while (shower.isAlive() && System.currentTimeMillis() < end) {
      Thread.sleep(300);
      List<Entry> open = DialogRegistry.global().entries();
      if (!shower.isAlive() || open.isEmpty() || handed) {
        continue;
      }
      // still open after the rules had their turn
      Thread.sleep(300);
      if (shower.isAlive() && !DialogRegistry.global().entries().isEmpty()) {
        handed = true;
        Entry entry = open.getFirst();
        EventQueue.invokeAndWait(
            () -> {
              if (left != null) {
                left.accept(entry);
              } else {
                failure.set(new AssertionError("no rule ended " + entry.summary()));
                DialogRegistry.global().close(entry.id());
              }
            });
      }
    }
    shower.join(LIMIT_MS);
    if (failure.get() != null) {
      throw new AssertionError(failure.get());
    }
    assertTrue(!shower.isAlive(), "the dialog is still open");
    return result.get();
  }
}
