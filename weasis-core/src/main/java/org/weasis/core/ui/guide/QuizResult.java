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
import jakarta.json.JsonObject;
import jakarta.json.JsonObjectBuilder;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.weasis.core.api.command.ScriptGuide;
import org.weasis.core.api.util.JsonUtil;

/**
 * How a quiz went, as a document that can leave the screen: the script, when it was played, in
 * which mode, the score, and each checked section with its outcome and the answers given. It says
 * nothing of who played it and nothing of the images: a course that wants a name asks for it
 * itself.
 *
 * @param script the file name of the script
 * @param assessment true when the run was an assessment
 * @param started when the bar opened
 * @param ended when the run told its results
 */
public record QuizResult(
    String script,
    boolean assessment,
    Instant started,
    Instant ended,
    String weasis,
    List<ScriptGuide.SectionResult> sections) {

  /** The kind of the document, for whoever reads the file. */
  static final String KIND = "weasis-quiz-result"; // NON-NLS

  static final int VERSION = 1;

  private long count(String outcome) {
    return sections.stream().filter(s -> outcome.equals(s.outcome())).count();
  }

  public JsonObject toJson() {
    JsonArrayBuilder list = JsonUtil.createArrayBuilder();
    for (ScriptGuide.SectionResult section : sections) {
      JsonArrayBuilder answers = JsonUtil.createArrayBuilder();
      for (ScriptGuide.Answer answer : section.answers()) {
        JsonObjectBuilder a =
            JsonUtil.createObjectBuilder().add("question", answer.question()); // NON-NLS
        try {
          a.add("answer", Integer.parseInt(answer.answer())); // NON-NLS
        } catch (NumberFormatException e) {
          a.add("answer", answer.answer()); // NON-NLS
        }
        answers.add(a.add("text", answer.text())); // NON-NLS
      }
      JsonObjectBuilder o =
          JsonUtil.createObjectBuilder()
              .add("section", section.index()) // NON-NLS
              .add("title", section.title()) // NON-NLS
              .add("outcome", section.outcome()) // NON-NLS
              .add("failures", section.failures()); // NON-NLS
      if (!section.answers().isEmpty()) {
        o.add("answers", answers); // NON-NLS
      }
      list.add(o);
    }
    return JsonUtil.createObjectBuilder()
        .add("kind", KIND) // NON-NLS
        .add("version", VERSION) // NON-NLS
        .add("script", script) // NON-NLS
        .add("mode", assessment ? "assessment" : "learning") // NON-NLS
        .add("started", started.truncatedTo(ChronoUnit.SECONDS).toString()) // NON-NLS
        .add("ended", ended.truncatedTo(ChronoUnit.SECONDS).toString()) // NON-NLS
        .add("weasis", weasis) // NON-NLS
        .add(
            "score", // NON-NLS
            JsonUtil.createObjectBuilder()
                .add("firstTry", count("first-try")) // NON-NLS
                .add("helped", count("helped")) // NON-NLS
                .add("shown", count("shown")) // NON-NLS
                .add("notDone", count("not-done"))) // NON-NLS
        .add("sections", list) // NON-NLS
        .build();
  }
}
