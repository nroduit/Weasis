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

import jakarta.json.JsonObject;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.command.ScriptGuide.Answer;
import org.weasis.core.api.command.ScriptGuide.SectionResult;

class QuizResultTest {

  @Test
  void theDocumentCountsTheSectionsByOutcomeAndKeepsTheAnswers() {
    QuizResult result =
        new QuizResult(
            "quiz.weasis",
            true,
            Instant.parse("2026-12-06T10:00:00.123Z"),
            Instant.parse("2026-12-06T10:04:30.900Z"),
            "5.0.0",
            List.of(
                new SectionResult(
                    1, "Which menu", "helped", 1, List.of(new Answer("Which?", "1", "Edit"))),
                new SectionResult(2, "Measure", "first-try", 0, List.of()),
                new SectionResult(3, "Find", "not-done", 1, List.of())));
    JsonObject json = result.toJson();
    JsonObject score = json.getJsonObject("score");
    JsonObject first = json.getJsonArray("sections").getJsonObject(0);
    assertAll(
        () -> assertEquals("weasis-quiz-result", json.getString("kind")),
        () -> assertEquals("assessment", json.getString("mode")),
        () -> assertEquals("2026-12-06T10:00:00Z", json.getString("started")),
        () -> assertEquals(1, score.getInt("firstTry")),
        () -> assertEquals(1, score.getInt("helped")),
        () -> assertEquals(0, score.getInt("shown")),
        () -> assertEquals(1, score.getInt("notDone")),
        () ->
            assertEquals("Edit", first.getJsonArray("answers").getJsonObject(0).getString("text")),
        () -> assertFalse(json.getJsonArray("sections").getJsonObject(1).containsKey("answers")),
        // nothing of who played it: the document has these fields and no other
        () ->
            assertEquals(
                Set.of(
                    "kind",
                    "version",
                    "script",
                    "mode",
                    "started",
                    "ended",
                    "weasis",
                    "score",
                    "sections"),
                json.keySet()));
  }
}
