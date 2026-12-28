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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import javax.swing.JOptionPane;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.command.DialogRegistry.Entry;
import org.weasis.core.api.command.DialogRegistry.Kind;
import org.weasis.core.api.command.DialogRegistry.Option;
import org.weasis.core.api.command.DialogRegistry.Pane;

/** What the registry reads from an option pane: no window is needed for that. */
class DialogRegistryTest {

  @Test
  void aConfirmationIsAQuestionWhoseDefaultIsYes() {
    Pane pane =
        DialogRegistry.read(
            new JOptionPane(
                "Delete?", JOptionPane.QUESTION_MESSAGE, JOptionPane.YES_NO_CANCEL_OPTION));

    assertAll(
        () -> assertEquals(Kind.QUESTION, pane.kind()),
        () -> assertEquals("question", pane.level()),
        () -> assertEquals("Delete?", pane.message()),
        () ->
            assertEquals(
                List.of("yes", "no", "cancel"), pane.options().stream().map(Option::id).toList()),
        () -> assertTrue(pane.options().getFirst().preferred()),
        () -> assertFalse(pane.options().get(1).preferred()),
        () ->
            assertEquals(
                List.of(JOptionPane.YES_OPTION, JOptionPane.NO_OPTION, JOptionPane.CANCEL_OPTION),
                pane.values()));
  }

  @Test
  void aPaneWithOneAnswerIsAMessage() {
    Pane pane = DialogRegistry.read(new JOptionPane("Done", JOptionPane.WARNING_MESSAGE));

    assertAll(
        () -> assertEquals(Kind.MESSAGE, pane.kind()),
        () -> assertEquals("warning", pane.level()),
        () -> assertEquals(List.of("ok"), pane.options().stream().map(Option::id).toList()));
  }

  @Test
  void theOptionsOfTheCallerKeepTheirOrderAndTheInitialValueIsTheDefault() {
    Object[] answers = {"I accept", "No"};
    Pane first =
        DialogRegistry.read(
            new JOptionPane(
                "Terms",
                JOptionPane.WARNING_MESSAGE,
                JOptionPane.YES_NO_OPTION,
                null,
                answers,
                null));
    Pane second =
        DialogRegistry.read(
            new JOptionPane(
                "Terms",
                JOptionPane.WARNING_MESSAGE,
                JOptionPane.YES_NO_OPTION,
                null,
                answers,
                answers[1]));

    assertAll(
        () ->
            assertEquals(
                List.of("option-1", "option-2"), first.options().stream().map(Option::id).toList()),
        () -> assertEquals("I accept", first.options().getFirst().label()),
        () -> assertTrue(first.options().getFirst().preferred()),
        () -> assertTrue(second.options().get(1).preferred()),
        () -> assertFalse(second.options().getFirst().preferred()),
        () -> assertEquals(List.of(answers), first.values()));
  }

  @Test
  void aPaneThatAsksForAValueIsAnInput() {
    JOptionPane input =
        new JOptionPane("Name", JOptionPane.QUESTION_MESSAGE, JOptionPane.OK_CANCEL_OPTION);
    input.setWantsInput(true);

    assertEquals(Kind.INPUT, DialogRegistry.read(input).kind());
  }

  @Test
  void theSummaryHasNoText() {
    Entry entry =
        new Entry(
            7,
            Kind.QUESTION,
            true,
            "warning",
            "JDialog",
            "DOE^JOHN",
            "Delete DOE^JOHN?",
            List.of(new Option("yes", "Yes", true), new Option("no", "No", false)),
            "dicom:close");

    assertEquals("dialog 7, question, warning, options yes*/no", entry.summary());
  }

  @Test
  void aTimeoutWithNoDialogKeepsItsMessage() {
    CommandError error = DialogRegistry.global().timeout("Command timed out after 8 s");

    assertAll(
        () -> assertEquals(CommandError.TIMEOUT, error.code()),
        () -> assertEquals("Command timed out after 8 s", error.message()),
        () -> assertTrue(error.suggestions().isEmpty()));
  }

  @Test
  void aCommandWhoseQuestionWasDeclinedFails() {
    CommandContext context = new CommandContext(CommandOrigin.REMOTE);
    context.addDeclined("dialog 3, question, options yes*/no", true);

    CommandResult result = CommandManager.declined(CommandResult.ok("{}"), context);

    assertAll(
        () -> assertEquals(CommandResult.ERROR, result.status()),
        () -> assertEquals(CommandError.DECLINED, context.error().code()),
        () -> assertTrue(result.error().contains("-y"), result.error()),
        () -> assertTrue(result.error().contains("dialog 3"), result.error()));
  }

  @Test
  void aDeclineLeavesAnEarlierFailureAndAPlainSuccessAlone() {
    CommandContext declined = new CommandContext(CommandOrigin.REMOTE);
    declined.addDeclined("dialog 4, input, options ok*/cancel", false);
    CommandResult failed = CommandResult.error("No series");
    CommandResult fine = CommandResult.ok("{}");

    assertAll(
        () -> assertEquals(failed, CommandManager.declined(failed, declined)),
        () ->
            assertEquals(
                fine, CommandManager.declined(fine, new CommandContext(CommandOrigin.REMOTE))),
        () -> assertFalse(declined.declinedError().message().contains("-y")));
  }

  @Test
  void anUnknownDialogIsAnUnknownHandle() {
    CommandFailure failure =
        assertThrows(CommandFailure.class, () -> DialogRegistry.global().close(4242));

    assertAll(
        () -> assertEquals(CommandError.UNKNOWN_HANDLE, failure.error().code()),
        () -> assertEquals("ui:dialogs", failure.error().producedBy()),
        () -> assertNull(failure.error().policy()));
  }
}
