/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.util;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(ReplaceUnderscores.class)
class CsvExporterTest {

  @Test
  void quoted_name_is_wrapped_in_quotes() {
    CsvExporter csv = new CsvExporter();
    csv.addQuotedName("Label");
    assertEquals("\"Label\"", csv.getBuilder().toString());
  }

  @Test
  void quote_inside_a_name_is_doubled() {
    // RFC 4180: a quote inside a quoted field is escaped by writing it twice.
    CsvExporter csv = new CsvExporter();
    csv.addQuotedName("GTV \"boost\"");
    assertEquals("\"GTV \"\"boost\"\"\"", csv.getBuilder().toString());
  }

  @Test
  void label_with_a_quote_stays_in_its_own_column() {
    CsvExporter csv = new CsvExporter();
    csv.addQuotedNameAndSeparator("GTV \"boost\"");
    csv.addQuotedName("12.5");
    assertEquals("\"GTV \"\"boost\"\"\",\"12.5\"", csv.getBuilder().toString());
  }

  @Test
  void blank_name_writes_nothing() {
    CsvExporter csv = new CsvExporter();
    csv.addQuotedName("");
    csv.addQuotedName(null);
    assertEquals("", csv.getBuilder().toString());
  }

  @Test
  void line_breaks_become_spaces() {
    assertEquals("\"GTV boost ring\"", CsvExporter.quoted("GTV\r\nboost\nring"));
  }

  @Test
  void text_read_as_a_formula_gets_an_apostrophe() {
    assertEquals(
        "\"'=HYPERLINK(\"\"http://x\"\")\"", CsvExporter.quoted("=HYPERLINK(\"http://x\")"));
    assertEquals("'+1", CsvExporter.field("+1"));
    assertEquals("'-ring", CsvExporter.field("-ring"));
    assertEquals("'@SUM(A1)", CsvExporter.field("@SUM(A1)"));
    assertEquals("'\tcmd", CsvExporter.field("\tcmd"));
    assertEquals("PTV-1", CsvExporter.field("PTV-1"));
  }

  @Test
  void field_is_quoted_only_when_needed() {
    assertEquals("PTV", CsvExporter.field("PTV"));
    assertEquals("\"PTV, left\"", CsvExporter.field("PTV, left"));
    assertEquals("\"GTV \"\"boost\"\"\"", CsvExporter.field("GTV \"boost\""));
    assertEquals("", CsvExporter.field(null));
    assertEquals("", CsvExporter.field(""));
  }
}
