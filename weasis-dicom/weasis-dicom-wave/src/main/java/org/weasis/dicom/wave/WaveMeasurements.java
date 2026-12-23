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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Code;
import org.dcm4che3.data.Sequence;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;
import org.dcm4che3.data.VR;
import org.dcm4che3.io.DicomOutputStream;
import org.dcm4che3.util.UIDUtils;
import org.weasis.core.ui.util.CsvExporter;

/**
 * The measurements of an ECG outside the viewer: a CSV table of the interval summary and of every
 * caliper, and a DICOM Structured Report following TID 3700 "ECG Report" with the global
 * measurements of TID 3713 (heart rate, R-R, PR, QRS, QT and the QTc of the reference formula named
 * by CID 3678). The calipers themselves are not in the report: the template takes values, not the
 * places they were measured at.
 */
public final class WaveMeasurements {

  private static final String DCM = "DCM"; // NON-NLS
  private static final String MDC = "MDC"; // NON-NLS
  private static final String UCUM = "UCUM"; // NON-NLS
  private static final String CONTAINS = "CONTAINS"; // NON-NLS

  /** The device observer of the reports written by Weasis (as the measurement reports). */
  static final String DEVICE_OBSERVER_UID = "1.2.826.0.1.3680043.10.1497.1"; // NON-NLS

  static final Code REPORT = new Code("28010-7", "LN", null, "ECG Report"); // NON-NLS
  static final Code LANGUAGE =
      new Code("121049", DCM, null, "Language of Content Item and Descendants"); // NON-NLS
  static final Code ENGLISH = new Code("eng", "RFC5646", null, "English"); // NON-NLS
  static final Code OBSERVER_TYPE = new Code("121005", DCM, null, "Observer Type"); // NON-NLS
  static final Code DEVICE = new Code("121007", DCM, null, "Device"); // NON-NLS
  static final Code DEVICE_UID = new Code("121012", DCM, null, "Device Observer UID"); // NON-NLS
  static final Code DEVICE_NAME = new Code("121013", DCM, null, "Device Observer Name"); // NON-NLS
  static final Code PROCEDURE_DESCRIPTIONS =
      new Code("55111-9", "LN", null, "Current Procedure Descriptions"); // NON-NLS
  static final Code SOURCE = new Code("121112", DCM, null, "Source of Measurement"); // NON-NLS
  static final Code PROCEDURE_DATETIME =
      new Code("122146", DCM, null, "Procedure DateTime"); // NON-NLS
  static final Code QUANTITATIVE =
      new Code("122144", DCM, null, "Quantitative Analysis"); // NON-NLS
  static final Code GLOBAL = new Code("122158", DCM, null, "ECG Global Measurements"); // NON-NLS
  static final Code HEART_RATE =
      new Code("2:16016", MDC, null, "Ventricular Heart Rate"); // NON-NLS
  static final Code QT = new Code("2:16160", MDC, null, "QT interval global"); // NON-NLS
  static final Code QTC = new Code("2:15876", MDC, null, "QTc interval global"); // NON-NLS
  static final Code PR = new Code("2:15872", MDC, null, "PR interval global"); // NON-NLS
  static final Code QRS = new Code("2:16156", MDC, null, "QRS duration global"); // NON-NLS
  static final Code RR = new Code("2:16168", MDC, null, "RR interval global"); // NON-NLS
  static final Code ALGORITHM = new Code("111001", DCM, null, "Algorithm Name"); // NON-NLS
  static final Code MS = new Code("ms", UCUM, null, "ms"); // NON-NLS
  static final Code BPM = new Code("{H.B.}/min", UCUM, null, "BPM"); // NON-NLS

  private WaveMeasurements() {}

  /** The code of CID 3678 "QT Correction Algorithm" naming a formula. */
  static Code algorithm(QtcFormula formula) {
    return switch (formula) {
      case BAZETT -> new Code("122730", DCM, null, "Bazett QTc Algorithm"); // NON-NLS
      case HODGES -> new Code("122731", DCM, null, "Hodges QTc Algorithm"); // NON-NLS
      case FRIDERICIA -> new Code("122732", DCM, null, "Fridericia QTc Algorithm"); // NON-NLS
      case FRAMINGHAM -> new Code("122733", DCM, null, "Framingham QTc Algorithm"); // NON-NLS
    };
  }

  /** One caliper of a lead, with what the viewer measured on it. */
  public record CaliperRow(String lead, String unit, Caliper caliper) {}

  /** The complete calipers of the displayed leads, in reading order. */
  public static List<CaliperRow> calipers(WaveView view) {
    List<CaliperRow> rows = new ArrayList<>();
    for (LeadPanel lead : view.getLeadPanels()) {
      for (Caliper c : lead.getCalipers()) {
        if (!c.isEmpty()) {
          rows.add(new CaliperRow(lead.getDisplayTitle(), lead.getUnit(), c));
        }
      }
    }
    return rows;
  }

  // ---- CSV --------------------------------------------------------------------------------

  /** The header of the CSV table. */
  static final String CSV_HEADER = "section,lead,label,measure,value,unit"; // NON-NLS

  /**
   * The CSV lines of a summary and of calipers: one line per value, numbers with a point whatever
   * the locale, times in seconds from the start of the recording.
   */
  static List<String> csvLines(
      IntervalSummary summary, QtcFormula reference, List<CaliperRow> calipers, double frequency) {
    List<String> lines = new ArrayList<>();
    lines.add(CSV_HEADER);
    String intervals = "interval"; // NON-NLS
    if (summary.rr() != null) {
      lines.add(csv(intervals, "", "", "heart rate", summary.heartRate(), "bpm")); // NON-NLS
      lines.add(csv(intervals, "", "", "RR", summary.rr() * 1000, "ms")); // NON-NLS
    }
    addMillis(lines, intervals, "PR", summary.pr()); // NON-NLS
    addMillis(lines, intervals, "QRS", summary.qrs()); // NON-NLS
    addMillis(lines, intervals, "QT", summary.qt()); // NON-NLS
    List<QtcFormula> formulas = new ArrayList<>(List.of(QtcFormula.values()));
    formulas.remove(reference);
    formulas.addFirst(reference);
    for (QtcFormula formula : formulas) {
      addMillis(lines, intervals, "QTc " + formula.getLabel(), summary.qtc(formula)); // NON-NLS
    }
    String section = "caliper"; // NON-NLS
    double fs = Math.max(1e-9, frequency);
    for (CaliperRow row : calipers) {
      Caliper c = row.caliper();
      String label = c.getLabel() == null ? "" : c.getLabel();
      if (c.isTime()) {
        lines.add(csv(section, row.lead(), label, "start", c.getStart() / fs, "s")); // NON-NLS
        if (c.getDuration() != null) {
          lines.add(
              csv(section, row.lead(), label, "duration", c.getDuration() * 1000, "ms")); // NON-NLS
        }
        if (c.getBeats() >= 2 && c.getMeanRR() != null) {
          lines.add(csv(section, row.lead(), label, "beats", (double) c.getBeats(), "")); // NON-NLS
          lines.add(csv(section, row.lead(), label, "mean RR", c.getMeanRR() * 1000, "ms"));
        }
        if (c.getDelta() != null) {
          lines.add(csv(section, row.lead(), label, "difference", c.getDelta(), row.unit()));
        }
        if (c.getPeakToPeak() != null) {
          lines.add(csv(section, row.lead(), label, "peak to peak", c.getPeakToPeak(), row.unit()));
        }
      } else if (c.getDelta() != null) {
        lines.add(
            csv(section, row.lead(), label, "amplitude", c.getDelta(), row.unit())); // NON-NLS
      }
    }
    return lines;
  }

  private static void addMillis(List<String> lines, String section, String name, Double seconds) {
    if (seconds != null) {
      lines.add(csv(section, "", "", name, seconds * 1000, "ms")); // NON-NLS
    }
  }

  private static String csv(
      String section, String lead, String label, String measure, Double value, String unit) {
    return String.join(
        ",",
        quote(section),
        quote(lead),
        quote(label),
        quote(measure),
        value == null ? "" : number(value),
        quote(unit));
  }

  private static String number(double value) {
    String text = String.format(Locale.ROOT, "%.4f", value); // NON-NLS
    if (text.indexOf('.') < 0) {
      return text;
    }
    // Drop the trailing zeros, then the point when nothing follows it
    int end = text.length();
    while (text.charAt(end - 1) == '0') {
      end--;
    }
    if (text.charAt(end - 1) == '.') {
      end--;
    }
    return text.substring(0, end);
  }

  private static String quote(String text) {
    return CsvExporter.field(text);
  }

  /** Writes the interval summary and the calipers of the view as a CSV table (UTF-8). */
  public static int writeCsv(WaveView view, Path file) throws IOException {
    List<CaliperRow> rows = calipers(view);
    List<String> lines =
        csvLines(
            view.getIntervalSummary(), view.getQtcFormula(), rows, view.getSamplingFrequency());
    if (file.getParent() != null) {
      Files.createDirectories(file.getParent());
    }
    Files.write(file, lines, StandardCharsets.UTF_8);
    return lines.size() - 1;
  }

  // ---- Structured Report ------------------------------------------------------------------

  /** Whether a summary holds every value TID 3713 asks for: rate, R-R, PR, QRS and QT. */
  public static boolean isComplete(IntervalSummary summary) {
    return summary.rr() != null
        && summary.pr() != null
        && summary.qrs() != null
        && summary.qt() != null;
  }

  /**
   * Builds the ECG report of a summary.
   *
   * @param source the waveform object: patient, study and the reference to the waveform
   * @param summary the intervals; the values it lacks are left out
   * @param reference the formula of the QTc the report carries
   * @throws IllegalStateException when the summary holds no value
   */
  public static Attributes buildReport(
      Attributes source, IntervalSummary summary, QtcFormula reference) {
    if (summary == null || summary.isEmpty()) {
      throw new IllegalStateException("No interval to report");
    }
    int[] copied = {
      Tag.SpecificCharacterSet,
      Tag.StudyDate,
      Tag.StudyTime,
      Tag.AccessionNumber,
      Tag.IssuerOfAccessionNumberSequence,
      Tag.ReferringPhysicianName,
      Tag.PatientName,
      Tag.PatientID,
      Tag.IssuerOfPatientID,
      Tag.PatientBirthDate,
      Tag.PatientSex,
      Tag.StudyInstanceUID,
      Tag.StudyID
    };
    Arrays.sort(copied);
    Attributes sr = new Attributes(source, copied);
    sr.setString(Tag.SpecificCharacterSet, VR.CS, "ISO_IR 192"); // NON-NLS
    sr.setString(Tag.SOPClassUID, VR.UI, UID.ComprehensiveSRStorage);
    sr.setString(Tag.SOPInstanceUID, VR.UI, UIDUtils.createUID());
    sr.setString(Tag.Modality, VR.CS, "SR"); // NON-NLS
    sr.setString(Tag.Manufacturer, VR.LO, "Weasis"); // NON-NLS
    sr.setString(Tag.SeriesInstanceUID, VR.UI, UIDUtils.createUID());
    sr.setString(Tag.SeriesNumber, VR.IS, "9901"); // NON-NLS
    sr.setString(Tag.SeriesDescription, VR.LO, "Weasis ECG measurements"); // NON-NLS
    sr.setString(Tag.InstanceNumber, VR.IS, "1"); // NON-NLS
    Date now = new Date();
    sr.setDate(Tag.ContentDateAndTime, now);
    sr.setDate(Tag.SeriesDateAndTime, now);
    sr.setNull(Tag.ReferencedPerformedProcedureStepSequence, VR.SQ);
    sr.setNull(Tag.PerformedProcedureCodeSequence, VR.SQ);
    sr.setString(Tag.CompletionFlag, VR.CS, "PARTIAL"); // NON-NLS
    sr.setString(Tag.VerificationFlag, VR.CS, "UNVERIFIED"); // NON-NLS
    sr.setString(Tag.PreliminaryFlag, VR.CS, "PRELIMINARY"); // NON-NLS
    evidence(sr, source);

    sr.setString(Tag.ValueType, VR.CS, "CONTAINER"); // NON-NLS
    sr.newSequence(Tag.ConceptNameCodeSequence, 1).add(REPORT.toItem());
    sr.setString(Tag.ContinuityOfContent, VR.CS, "SEPARATE"); // NON-NLS
    template(sr, "3700"); // NON-NLS
    Sequence content = sr.newSequence(Tag.ContentSequence, 6);
    content.add(code("HAS CONCEPT MOD", LANGUAGE, ENGLISH)); // NON-NLS
    content.add(code("HAS OBS CONTEXT", OBSERVER_TYPE, DEVICE)); // NON-NLS
    Attributes uid = item("HAS OBS CONTEXT", "UIDREF", DEVICE_UID); // NON-NLS
    uid.setString(Tag.UID, VR.UI, DEVICE_OBSERVER_UID);
    content.add(uid);
    Attributes name = item("HAS OBS CONTEXT", "TEXT", DEVICE_NAME); // NON-NLS
    name.setString(Tag.TextValue, VR.UT, "Weasis"); // NON-NLS
    content.add(name);
    content.add(waveformInformation(source));

    Attributes quantitative = container(QUANTITATIVE, null);
    Attributes global = container(GLOBAL, "3713"); // NON-NLS
    Sequence values = global.newSequence(Tag.ContentSequence, 6);
    // In the order of the template: rate, QT, QTc, PR, QRS, R-R
    if (summary.heartRate() != null) {
      values.add(num(HEART_RATE, summary.heartRate(), BPM));
    }
    addMillis(values, QT, summary.qt());
    Double qtc = summary.qtc(reference);
    if (qtc != null) {
      Attributes item = num(QTC, qtc * 1000, MS);
      Attributes algorithm = code("HAS PROPERTIES", ALGORITHM, algorithm(reference)); // NON-NLS
      item.newSequence(Tag.ContentSequence, 1).add(algorithm);
      values.add(item);
    }
    addMillis(values, PR, summary.pr());
    addMillis(values, QRS, summary.qrs());
    addMillis(values, RR, summary.rr());
    quantitative.newSequence(Tag.ContentSequence, 1).add(global);
    content.add(quantitative);
    return sr;
  }

  private static void addMillis(Sequence values, Code concept, Double seconds) {
    if (seconds != null) {
      values.add(num(concept, seconds * 1000, MS));
    }
  }

  /** TID 3708: the waveform the values were measured on and when it was acquired. */
  private static Attributes waveformInformation(Attributes source) {
    Attributes information = container(PROCEDURE_DESCRIPTIONS, "3708"); // NON-NLS
    Sequence content = information.newSequence(Tag.ContentSequence, 2);
    String sopClass = source.getString(Tag.SOPClassUID);
    String sopInstance = source.getString(Tag.SOPInstanceUID);
    if (sopClass != null && sopInstance != null) {
      Attributes waveform = item(CONTAINS, "WAVEFORM", SOURCE); // NON-NLS
      Attributes ref = new Attributes(2);
      ref.setString(Tag.ReferencedSOPClassUID, VR.UI, sopClass);
      ref.setString(Tag.ReferencedSOPInstanceUID, VR.UI, sopInstance);
      waveform.newSequence(Tag.ReferencedSOPSequence, 1).add(ref);
      content.add(waveform);
    }
    Date acquired = source.getDate(Tag.AcquisitionDateTime);
    if (acquired == null) {
      acquired = source.getDate(Tag.ContentDateAndTime);
    }
    if (acquired == null) {
      acquired = source.getDate(Tag.StudyDateAndTime);
    }
    if (acquired != null) {
      Attributes time = item(CONTAINS, "DATETIME", PROCEDURE_DATETIME); // NON-NLS
      time.setDate(Tag.DateTime, VR.DT, acquired);
      content.add(time);
    }
    return information;
  }

  // Current Requested Procedure Evidence: the study, series and instance of the waveform
  private static void evidence(Attributes sr, Attributes source) {
    String study = source.getString(Tag.StudyInstanceUID);
    String series = source.getString(Tag.SeriesInstanceUID);
    String sopClass = source.getString(Tag.SOPClassUID);
    String sopInstance = source.getString(Tag.SOPInstanceUID);
    if (study == null || series == null || sopClass == null || sopInstance == null) {
      return;
    }
    Attributes sop = new Attributes(2);
    sop.setString(Tag.ReferencedSOPClassUID, VR.UI, sopClass);
    sop.setString(Tag.ReferencedSOPInstanceUID, VR.UI, sopInstance);
    Attributes seriesItem = new Attributes(2);
    seriesItem.setString(Tag.SeriesInstanceUID, VR.UI, series);
    seriesItem.newSequence(Tag.ReferencedSOPSequence, 1).add(sop);
    Attributes studyItem = new Attributes(2);
    studyItem.setString(Tag.StudyInstanceUID, VR.UI, study);
    studyItem.newSequence(Tag.ReferencedSeriesSequence, 1).add(seriesItem);
    sr.newSequence(Tag.CurrentRequestedProcedureEvidenceSequence, 1).add(studyItem);
  }

  private static Attributes num(Code concept, double value, Code unit) {
    Attributes item = item(CONTAINS, "NUM", concept); // NON-NLS
    Attributes measured = new Attributes(2);
    measured.setString(Tag.NumericValue, VR.DS, number(value));
    measured.newSequence(Tag.MeasurementUnitsCodeSequence, 1).add(unit.toItem());
    item.newSequence(Tag.MeasuredValueSequence, 1).add(measured);
    return item;
  }

  private static Attributes container(Code name, String templateId) {
    Attributes item = item(CONTAINS, "CONTAINER", name); // NON-NLS
    item.setString(Tag.ContinuityOfContent, VR.CS, "SEPARATE"); // NON-NLS
    if (templateId != null) {
      template(item, templateId);
    }
    return item;
  }

  private static void template(Attributes item, String templateId) {
    Attributes template = new Attributes(2);
    template.setString(Tag.MappingResource, VR.CS, "DCMR"); // NON-NLS
    template.setString(Tag.TemplateIdentifier, VR.CS, templateId);
    item.newSequence(Tag.ContentTemplateSequence, 1).add(template);
  }

  private static Attributes code(String relationship, Code name, Code value) {
    Attributes item = item(relationship, "CODE", name); // NON-NLS
    item.newSequence(Tag.ConceptCodeSequence, 1).add(value.toItem());
    return item;
  }

  private static Attributes item(String relationship, String valueType, Code name) {
    Attributes item = new Attributes(4);
    item.setString(Tag.RelationshipType, VR.CS, relationship);
    item.setString(Tag.ValueType, VR.CS, valueType);
    item.newSequence(Tag.ConceptNameCodeSequence, 1).add(name.toItem());
    return item;
  }

  /** Writes a report as an Explicit VR Little Endian file. */
  public static void writeReport(Attributes report, Path file) throws IOException {
    if (file.getParent() != null) {
      Files.createDirectories(file.getParent());
    }
    try (DicomOutputStream out =
        new DicomOutputStream(Files.newOutputStream(file), UID.ExplicitVRLittleEndian)) {
      out.writeDataset(report.createFileMetaInformation(UID.ExplicitVRLittleEndian), report);
    }
  }

  /** Writes the ECG report of the intervals of the view; returns the report. */
  public static Attributes writeReport(WaveView view, Path file) throws IOException {
    Attributes source = view.getDicomObject();
    if (source == null) {
      throw new IllegalStateException("No waveform displayed");
    }
    Attributes report = buildReport(source, view.getIntervalSummary(), view.getQtcFormula());
    writeReport(report, file);
    return report;
  }
}
