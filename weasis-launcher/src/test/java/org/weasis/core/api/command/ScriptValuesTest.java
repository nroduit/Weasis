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
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.ListResourceBundle;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.weasis.launcher.SourceTexts;

class ScriptValuesTest {

  @BeforeAll
  static void labels() {
    SourceTexts.register(
        "labels",
        ScriptValuesTest.class.getClassLoader(),
        new ListResourceBundle() {
          @Override
          protected Object[][] getContents() {
            return new Object[][] {
              {"test.file", "Fichier"},
              {"test.open", "Ouvrir des images…"},
              {"test.quoted", "Le \"journal\""}
            };
          }
        });
  }

  @Test
  void aReferenceToLabelsIsThePathAsTheInterfaceShowsIt() {
    ScriptValues values = new ScriptValues();
    values.setParameter("name", "A");
    assertAll(
        () ->
            assertEquals(
                "Fichier > Ouvrir des images: A",
                values.substitute("${ui:test.file > test.open}: ${name}")),
        // a quote cannot end the argument the label stands in
        () -> assertEquals("\"Le ”journal”\"", values.substitute("\"${ui:test.quoted}\"")),
        () ->
            assertThrows(
                IllegalArgumentException.class, () -> values.substitute("${ui:test.missing}")));
  }

  @Test
  void aTextReadOutsideARunHasItsLabelsOnly() {
    assertEquals(
        "Fichier ${name} ${ui:test.missing}",
        ScriptValues.withLabels("${ui:test.file} ${name} ${ui:test.missing}"));
  }

  @Test
  void aLabelIsNoParameterAndAnUnknownOneIsAProblem() {
    List<ScriptStep> steps =
        ScriptParser.parse(
            "@section \"${ui:test.file}\"\nweasis:info --x \"${ui:test.missing} ${name}\"\n");
    assertAll(
        () -> assertEquals(List.of("name"), ScriptRunner.parameters(steps)),
        () -> assertEquals("Fichier", ScriptRunner.sections(steps).getFirst().title()),
        () ->
            assertEquals(
                List.of("ui:test.missing"), ScriptValues.unknownLabels(steps.get(1).text())));
  }
}
