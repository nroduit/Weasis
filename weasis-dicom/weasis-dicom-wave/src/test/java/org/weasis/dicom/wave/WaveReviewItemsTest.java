/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.wave;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Code;
import org.dcm4che3.data.Sequence;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;
import org.dcm4che3.data.VR;
import org.dcm4che3.io.DicomInputStream;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.weasis.core.api.command.CommandVocabulary;

/** The items of the waveform viewer specification closed after the review of the code. */
@DisplayNameGeneration(ReplaceUnderscores.class)
class WaveReviewItemsTest {

  private static Caliper time(int start, int stop, String label, double duration) {
    Caliper c = Caliper.time(start, stop, label);
    c.setResults(duration, 0.1, 1.0, 0, null);
    return c;
  }

  private static IntervalSummary summary() {
    return IntervalSummary.of(
        List.of(
            time(0, 400, "RR", 0.8),
            time(0, 80, "PR", 0.16),
            time(0, 45, "QRS", 0.09),
            time(0, 200, "QT", 0.40)),
        null);
  }

  @Test
  void the_four_qt_corrections_follow_their_formulas() {
    IntervalSummary s = summary();
    assertEquals(0.40 / Math.sqrt(0.8), s.qtc(QtcFormula.BAZETT), 1e-9);
    assertEquals(0.40 / Math.cbrt(0.8), s.qtc(QtcFormula.FRIDERICIA), 1e-9);
    // Framingham: QT + 0.154 (1 - RR), in seconds
    assertEquals(0.40 + 0.154 * 0.2, s.qtc(QtcFormula.FRAMINGHAM), 1e-9);
    // Hodges: QT + 1.75 ms per beat per minute above 60 (75 bpm here)
    assertEquals(0.40 + 0.00175 * 15, s.qtc(QtcFormula.HODGES), 1e-9);
    // At 60 bpm no formula corrects
    IntervalSummary rest =
        IntervalSummary.of(List.of(time(0, 500, "RR", 1.0), time(0, 200, "QT", 0.40)), null);
    for (QtcFormula formula : QtcFormula.values()) {
      assertEquals(0.40, rest.qtc(formula), 1e-9, formula.name());
    }
    assertNull(IntervalSummary.EMPTY.qtc(QtcFormula.HODGES));
    assertSame(QtcFormula.HODGES, QtcFormula.of("hodges"));
    assertSame(QtcFormula.BAZETT, QtcFormula.of("unknown"));
  }

  @Test
  void a_lead_of_another_coding_scheme_is_placed_by_its_meaning() {
    assertSame(Lead.II, Lead.buildLead(macro("X-2", "99LOCAL", null, "Lead II")));
    assertSame(Lead.AVR, Lead.buildLead(macro("X-4", "99LOCAL", null, "aVR")));
    assertSame(Lead.V6, Lead.buildLead(macro("X-12", "99LOCAL", null, "lead v6")));
    // A meaning that only ends like a lead is not one
    assertTrue(
        "Pressure I"
            .equalsIgnoreCase(Lead.buildLead(macro("X", "99LOCAL", null, "Pressure I")).getName()));
    assertNull(Lead.ofMeaning("Lead V7"));
    assertNull(Lead.ofMeaning(null));
    // The known schemes still win
    assertSame(Lead.I, Lead.buildLead(macro("2:1", "MDC", null, "Lead II")));
  }

  @Test
  void a_channel_without_sensitivity_has_no_unit_and_is_not_divided() {
    Attributes dcm = new Attributes();
    dcm.newSequence(Tag.ChannelSourceSequence, 1)
        .add(new Code("2:2", "MDC", null, "Lead II").toItem());
    ChannelDefinition channel = new ChannelDefinition(dcm, 0);
    assertFalse(channel.isCalibrated());
    assertFalse(channel.isCalibratedVoltage());
    assertEquals(1500, channel.toDisplay(channel.toPhysical(1500)), 1e-9);
    assertEquals("", channel.getDisplayUnit());
    String number = WaveFormats.VALUE.format(12.5);
    assertEquals(number, WaveFormats.value(12.5, channel.getDisplayUnit()));
    assertEquals(number + " mV", WaveFormats.value(12.5, "mV"));
  }

  @Test
  void the_pages_of_a_paper_format_start_every_ten_seconds() {
    assertEquals(0, WaveView.pageStartOf(0, 35), 1e-9);
    assertEquals(0, WaveView.pageStartOf(9.99, 35), 1e-9);
    assertEquals(10, WaveView.pageStartOf(10, 35), 1e-9);
    assertEquals(30, WaveView.pageStartOf(34, 35), 1e-9);
    // Never past the last page, never before the first one
    assertEquals(30, WaveView.pageStartOf(500, 35), 1e-9);
    assertEquals(0, WaveView.pageStartOf(-3, 35), 1e-9);
    // A recording of exactly two pages has no third one
    assertEquals(10, WaveView.pageStartOf(20, 20), 1e-9);
    assertArrayEquals(new int[] {4, 4}, WaveView.pageOf(30, 10, 35));
  }

  @Test
  void the_scale_of_the_printout_is_taken_when_the_page_fits() {
    double pxPerMm = 4;
    // 10 s at 25 mm/s: 250 mm, 1000 px and a gutter; 3 rows of 4 cells at 10 mm/mV: 120 mm
    boolean[] wide = WaveLayoutManager.paperScaleFits(1200, 600, 10, 1, 24, 3, 4, pxPerMm);
    assertArrayEquals(new boolean[] {true, true}, wide);
    boolean[] narrow = WaveLayoutManager.paperScaleFits(900, 600, 10, 1, 24, 3, 4, pxPerMm);
    assertArrayEquals(new boolean[] {false, true}, narrow);
    // Twelve stacked leads at 10 mm/mV are taller than a screen
    boolean[] stacked = WaveLayoutManager.paperScaleFits(1200, 900, 10, 1, 24, 12, 4, pxPerMm);
    assertArrayEquals(new boolean[] {true, false}, stacked);
  }

  @Test
  void dark_paper_lightens_the_dark_inks_only() {
    assertSame(WavePalette.LIGHT, WavePalette.of(WavePalette.Tone.THEME, false));
    assertSame(WavePalette.DARK, WavePalette.of(WavePalette.Tone.THEME, true));
    assertSame(WavePalette.LIGHT, WavePalette.of(WavePalette.Tone.LIGHT, true));
    assertSame(WavePalette.DARK, WavePalette.of(WavePalette.Tone.DARK, false));
    assertSame(WavePalette.Tone.THEME, WavePalette.Tone.of("nothing"));
    assertEquals(Color.BLACK, WavePalette.LIGHT.onPaper(Color.BLACK));
    assertEquals(WavePalette.DARK.ink(), WavePalette.DARK.onPaper(Color.BLACK));
    Color blue = WavePalette.DARK.onPaper(new Color(0, 90, 200));
    assertTrue(blue.getBlue() > 200 && blue.getRed() > 100, blue.toString());
    Color yellow = new Color(250, 220, 60);
    assertEquals(yellow, WavePalette.DARK.onPaper(yellow));
    assertEquals(140, WavePalette.DARK.onPaper(new Color(90, 90, 90, 140)).getAlpha());
  }

  @Test
  void a_format_reads_as_rows_and_columns() {
    assertEquals(3, (Format.FOUR.getLeads().length - Format.FOUR.getRhythmCount()) / 4);
    assertEquals(1, Format.FOUR_RHYTHM.getRhythmCount());
    assertEquals(3, Format.FOUR_RHYTHM3.getRhythmCount());
    assertNull(ToolPanel.reading(Format.SUPERIMPOSED));
    assertNotNull(ToolPanel.reading(Format.TWO));
    assertSame(Format.FOUR_RHYTHM3, WaveCommands.formatOf("four-rhythm3"));
    assertSame(Format.DEFAULT, WaveCommands.formatOf("default"));
    assertNull(WaveCommands.formatOf("3x4"));
    assertEquals(-1, WaveCommands.scaleOf("fit"), 0);
    assertEquals(12.5, WaveCommands.scaleOf("12.5"), 0);
    assertThrows(NumberFormatException.class, () -> WaveCommands.scaleOf("0"));
  }

  @Test
  void the_measurements_are_written_as_a_table() {
    Caliper beats = Caliper.time(250, 1250, null);
    beats.setResults(2.0, 0.05, 1.2, 3, 0.8);
    Caliper level = Caliper.amplitude(100, 0.2, 1.1, null);
    level.setResults(null, 0.9, null, 0, null);
    List<String> lines =
        WaveMeasurements.csvLines(
            summary(),
            QtcFormula.FRIDERICIA,
            List.of(
                new WaveMeasurements.CaliperRow("II", "mV", beats),
                new WaveMeasurements.CaliperRow("V1, rhythm", "mV", level)),
            500);
    assertEquals(WaveMeasurements.CSV_HEADER, lines.getFirst());
    assertTrue(lines.contains("interval,,,heart rate,75,bpm"), lines.toString());
    assertTrue(lines.contains("interval,,,RR,800,ms"));
    assertTrue(lines.contains("interval,,,QT,400,ms"));
    // The reference formula comes first
    int fridericia = lines.indexOf("interval,,,QTc Fridericia,430.8869,ms");
    assertTrue(fridericia > 0, lines.toString());
    assertTrue(lines.get(fridericia + 1).startsWith("interval,,,QTc Bazett,"));
    assertTrue(lines.contains("caliper,II,,start,0.5,s"));
    assertTrue(lines.contains("caliper,II,,duration,2000,ms"));
    assertTrue(lines.contains("caliper,II,,mean RR,800,ms"));
    // A name holding a comma is quoted
    assertTrue(lines.contains("caliper,\"V1, rhythm\",,amplitude,0.9,mV"), lines.toString());
  }

  @Test
  void the_intervals_are_written_as_an_ecg_report(@TempDir Path folder) throws Exception {
    Attributes source = new Attributes();
    source.setString(Tag.PatientID, VR.LO, "P1");
    source.setString(Tag.StudyInstanceUID, VR.UI, "1.2.3");
    source.setString(Tag.SeriesInstanceUID, VR.UI, "1.2.3.4");
    source.setString(Tag.SOPClassUID, VR.UI, UID.TwelveLeadECGWaveformStorage);
    source.setString(Tag.SOPInstanceUID, VR.UI, "1.2.3.4.5");
    source.setString(Tag.AcquisitionDateTime, VR.DT, "20260102030405");
    Attributes report = WaveMeasurements.buildReport(source, summary(), QtcFormula.HODGES);
    Path file = folder.resolve("report.dcm");
    WaveMeasurements.writeReport(report, file);
    assertTrue(Files.size(file) > 500);

    Attributes read;
    try (DicomInputStream in = new DicomInputStream(file.toFile())) {
      read = in.readDataset();
    }
    assertEquals(UID.ComprehensiveSRStorage, read.getString(Tag.SOPClassUID));
    assertEquals("P1", read.getString(Tag.PatientID));
    assertEquals("1.2.3", read.getString(Tag.StudyInstanceUID));
    assertEquals(
        "28010-7", read.getNestedDataset(Tag.ConceptNameCodeSequence).getString(Tag.CodeValue));
    assertEquals(
        "3700",
        read.getNestedDataset(Tag.ContentTemplateSequence).getString(Tag.TemplateIdentifier));
    Sequence content = read.getSequence(Tag.ContentSequence);
    Attributes information = find(content, "55111-9");
    Attributes waveform = find(information.getSequence(Tag.ContentSequence), "121112");
    assertEquals("WAVEFORM", waveform.getString(Tag.ValueType));
    assertEquals(
        "1.2.3.4.5",
        waveform
            .getNestedDataset(Tag.ReferencedSOPSequence)
            .getString(Tag.ReferencedSOPInstanceUID));
    assertNotNull(find(information.getSequence(Tag.ContentSequence), "122146"));

    Attributes global = find(find(content, "122144").getSequence(Tag.ContentSequence), "122158");
    Sequence values = global.getSequence(Tag.ContentSequence);
    assertEquals(75, number(find(values, "2:16016")), 1e-6);
    assertEquals(400, number(find(values, "2:16160")), 1e-6);
    assertEquals(160, number(find(values, "2:15872")), 1e-6);
    assertEquals(90, number(find(values, "2:16156")), 1e-6);
    assertEquals(800, number(find(values, "2:16168")), 1e-6);
    Attributes qtc = find(values, "2:15876");
    assertEquals(426.25, number(qtc), 1e-6);
    Attributes algorithm = qtc.getNestedDataset(Tag.ContentSequence);
    assertEquals("HAS PROPERTIES", algorithm.getString(Tag.RelationshipType));
    assertEquals(
        "122731", algorithm.getNestedDataset(Tag.ConceptCodeSequence).getString(Tag.CodeValue));
    assertTrue(WaveMeasurements.isComplete(summary()));
    assertFalse(WaveMeasurements.isComplete(IntervalSummary.of(List.of(), 70.0)));
    assertThrows(
        IllegalStateException.class,
        () -> WaveMeasurements.buildReport(source, IntervalSummary.EMPTY, QtcFormula.BAZETT));
  }

  private static org.weasis.dicom.macro.Code macro(
      String value, String scheme, String version, String meaning) {
    return new org.weasis.dicom.macro.Code(new Code(value, scheme, version, meaning).toItem());
  }

  private static Attributes find(Sequence items, String conceptCode) {
    for (Attributes item : items) {
      Attributes name = item.getNestedDataset(Tag.ConceptNameCodeSequence);
      if (name != null && conceptCode.equals(name.getString(Tag.CodeValue))) {
        return item;
      }
    }
    throw new AssertionError("No content item " + conceptCode);
  }

  private static double number(Attributes num) {
    return num.getNestedDataset(Tag.MeasuredValueSequence).getDouble(Tag.NumericValue, Double.NaN);
  }

  @Test
  void the_wave_namespace_follows_the_command_vocabulary() {
    assertEquals(List.of(), CommandVocabulary.allViolations("wave", new WaveCommands()));
  }
}
