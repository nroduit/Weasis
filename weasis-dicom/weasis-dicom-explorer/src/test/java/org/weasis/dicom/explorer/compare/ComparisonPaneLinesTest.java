/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.compare;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.VR;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.media.data.AnonymizationAction;
import org.weasis.core.api.media.data.IdentityMask;
import org.weasis.dicom.codec.compare.AttributeComparator;
import org.weasis.dicom.codec.compare.ComparisonScope;
import org.weasis.dicom.codec.compare.DifferenceClass;
import org.weasis.dicom.codec.compare.ObjectHeader;
import org.weasis.dicom.explorer.compare.ComparisonPane.Line;
import org.weasis.dicom.explorer.compare.ComparisonReport.Section;

/** The lines of the table, built without a display. */
class ComparisonPaneLinesTest {

  private static ObjectHeader header(String uid, String kernel, String name) {
    Attributes a = new Attributes();
    a.setString(Tag.SOPInstanceUID, VR.UI, uid);
    a.setString(Tag.ConvolutionKernel, VR.SH, kernel);
    a.setString(Tag.PatientName, VR.PN, name);
    a.setString(Tag.KVP, VR.DS, "120");
    return new ObjectHeader(a);
  }

  private static ComparisonReport report(ObjectHeader a, ObjectHeader b) {
    return ComparisonReports.objects("a", "b", List.of(), AttributeComparator.compare(a, b));
  }

  private static List<String> names(List<Line> lines) {
    return lines.stream().filter(l -> l.row() != null).map(l -> l.row().name()).toList();
  }

  private static final Set<DifferenceClass> SETTINGS = Set.of(DifferenceClass.SETTING);

  @Test
  void theFoldedClassesAreCountedAndTheEqualRowsHidden() {
    ComparisonReport report =
        report(header("1.1", "SOFT", "DOE^A"), header("1.2", "LUNG", "DOE^A"));
    assertAll(
        () ->
            assertEquals(
                Map.of(DifferenceClass.SETTING, 1, DifferenceClass.IDENTIFIER, 1), report.counts()),
        () ->
            assertEquals(
                List.of("ConvolutionKernel"),
                names(ComparisonPane.lines(report, SETTINGS, true, _ -> true))),
        () ->
            assertEquals(
                Set.of("ConvolutionKernel", "SOPInstanceUID", "KVP", "PatientName"),
                Set.copyOf(
                    names(
                        ComparisonPane.lines(
                            report,
                            Set.of(DifferenceClass.SETTING, DifferenceClass.IDENTIFIER),
                            false,
                            _ -> true)))));
  }

  @Test
  void nothingIsCalledEqualWhileADifferenceIsFolded() {
    ComparisonReport report =
        report(header("1.1", "SOFT", "DOE^A"), header("1.2", "SOFT", "DOE^A"));
    ComparisonReport same = report(header("1.1", "SOFT", "DOE^A"), header("1.1", "SOFT", "DOE^A"));
    String folded = ComparisonPane.notices(report, 1, SETTINGS).getFirst();
    assertAll(
        () -> assertTrue(folded.contains("1"), folded),
        () -> assertEquals(1, ComparisonPane.notices(same, 0, SETTINGS).size()));
  }

  @Test
  void theMaskHidesOrReplacesTheIdentity() {
    ObjectHeader jane = header("1.1", "SOFT", "DOE^JANE");
    ObjectHeader john = header("1.1", "SOFT", "DOE^JOHN");
    ComparisonReport removed =
        IdentityMask.uniform(AnonymizationAction.REMOVE).callMasked(() -> report(jane, john));
    ComparisonReport replaced =
        IdentityMask.uniform(AnonymizationAction.PSEUDONYMIZE).callMasked(() -> report(jane, john));
    var row =
        replaced.sections().getFirst().rows().stream()
            .filter(r -> "PatientName".equals(r.name()))
            .findFirst()
            .orElseThrow();
    assertAll(
        () -> assertTrue(removed.hidden() > 0),
        () ->
            assertTrue(
                removed.sections().getFirst().rows().stream()
                    .noneMatch(r -> "PatientName".equals(r.name()))),
        () -> assertEquals("≠", row.marker()),
        () -> assertTrue(!row.reference().contains("DOE") && !row.compared().contains("DOE")),
        () -> assertTrue(!row.reference().equals(row.compared())));
  }

  @Test
  void aClosedSectionKeepsItsTitle() {
    ComparisonReport full = report(header("1.1", "SOFT", "A"), header("1.1", "LUNG", "A"));
    ComparisonReport sectioned =
        new ComparisonReport(
            ComparisonScope.SERIES,
            "a",
            "b",
            List.of(),
            List.of(new Section("Varying", false, full.sections().getFirst().rows())),
            0);
    List<Line> lines = ComparisonPane.lines(sectioned, SETTINGS, true, Section::open);
    assertEquals(List.of(new Line(null, "Varying", true, 1)), lines);
  }

  @Test
  void theColumnsAlwaysFillTheWidthWithBothValues() {
    int[] wide = ComparisonPane.columnWidths(new int[] {20, 80, 150, 40, 60}, 900, 500);
    int[] narrow = ComparisonPane.columnWidths(new int[] {20, 80, 150, 300, 300}, 400, 500);
    int[] uneven = ComparisonPane.columnWidths(new int[] {20, 80, 100, 30, 600}, 700, 500);
    assertAll(
        () -> assertEquals(900, Arrays.stream(wide).sum()),
        () -> assertEquals(80, wide[ComparisonPane.TAG]),
        () -> assertEquals(400, Arrays.stream(narrow).sum()),
        () -> assertEquals(0, narrow[ComparisonPane.TAG]),
        () -> assertTrue(narrow[ComparisonPane.REFERENCE] >= 120),
        () -> assertTrue(narrow[ComparisonPane.COMPARED] >= 120),
        // a short value leaves its room to a long one
        () -> assertEquals(30, uneven[ComparisonPane.REFERENCE]),
        () -> assertEquals(700, Arrays.stream(uneven).sum()));
  }
}
