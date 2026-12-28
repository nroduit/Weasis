/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.codec.compare;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.function.Consumer;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.VR;
import org.junit.jupiter.api.Test;

class AttributeComparatorTest {

  private static final String CREATOR = "ACME 1.0";

  static Attributes dataset(Consumer<Attributes> content) {
    Attributes a = new Attributes();
    content.accept(a);
    return a;
  }

  private static List<AttributeDifference> differences(Attributes a, Attributes b) {
    return AttributeComparator.compare(new ObjectHeader(a), new ObjectHeader(b)).stream()
        .filter(d -> !d.isEqual())
        .toList();
  }

  private static AttributeDifference only(Attributes a, Attributes b) {
    List<AttributeDifference> list = differences(a, b);
    assertEquals(1, list.size(), list.toString());
    return list.getFirst();
  }

  private static Attributes code(String value, String meaning) {
    return dataset(
        a -> {
          a.setString(Tag.CodeValue, VR.SH, value);
          a.setString(Tag.CodingSchemeDesignator, VR.SH, "SCT");
          a.setString(Tag.CodeMeaning, VR.LO, meaning);
        });
  }

  @Test
  void numbersAreComparedByValue() {
    Attributes a = dataset(x -> x.setString(Tag.SliceThickness, VR.DS, "1.0"));
    Attributes same = dataset(x -> x.setString(Tag.SliceThickness, VR.DS, "1.00 "));
    Attributes exponent = dataset(x -> x.setString(Tag.SliceThickness, VR.DS, "10E-1"));
    Attributes rounded = dataset(x -> x.setString(Tag.SliceThickness, VR.DS, "1.0000001"));
    Attributes other = dataset(x -> x.setString(Tag.SliceThickness, VR.DS, "1.25"));
    assertAll(
        () -> assertEquals(List.of(), differences(a, same)),
        () -> assertEquals(List.of(), differences(a, exponent)),
        () -> assertEquals(DifferenceClass.ROUNDING, only(a, rounded).type()),
        () -> assertEquals(DifferenceClass.SETTING, only(a, other).type()));
  }

  @Test
  void textIsComparedInTheCharacterSetOfItsObject() {
    Attributes latin =
        dataset(
            x -> {
              x.setString(Tag.SpecificCharacterSet, VR.CS, "ISO_IR 100");
              x.setString(Tag.InstitutionName, VR.LO, "Hôpital");
            });
    Attributes utf =
        dataset(
            x -> {
              x.setString(Tag.SpecificCharacterSet, VR.CS, "ISO_IR 192");
              x.setString(Tag.InstitutionName, VR.LO, "Hôpital");
            });
    latin.setBytes(
        Tag.InstitutionName,
        VR.LO,
        "Hôpital ".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
    utf.setBytes(
        Tag.InstitutionName, VR.LO, "Hôpital".getBytes(java.nio.charset.StandardCharsets.UTF_8));
    assertEquals(Tag.SpecificCharacterSet, only(latin, utf).path().leaf().tag());
  }

  @Test
  void emptyComponentsOfANameAreNotADifference() {
    Attributes a = dataset(x -> x.setString(Tag.PatientName, VR.PN, "DOE^JANE"));
    Attributes b = dataset(x -> x.setString(Tag.PatientName, VR.PN, "DOE^JANE^^^"));
    assertEquals(List.of(), differences(a, b));
  }

  @Test
  void absentEmptyAndPresentAreThreeStates() {
    Attributes absent = new Attributes();
    Attributes empty = dataset(x -> x.setNull(Tag.ContrastBolusAgent, VR.LO));
    Attributes present = dataset(x -> x.setString(Tag.ContrastBolusAgent, VR.LO, "Iohexol"));
    assertAll(
        () -> assertEquals(DifferenceState.ONLY_COMPARED, only(absent, present).state()),
        () -> assertEquals(DifferenceState.ONLY_REFERENCE, only(empty, absent).state()),
        () -> assertEquals(DifferenceState.EMPTY, only(empty, present).state()),
        () -> assertEquals(AttributeTopic.CONTRAST, only(empty, present).topic()),
        () -> assertEquals(List.of(), differences(empty, empty)));
  }

  @Test
  void aPrivateBlockMayMove() {
    Attributes a = new Attributes();
    a.setString("OTHER", 0x00190010, VR.LO, "x");
    a.setString(CREATOR, 0x00190020, VR.LO, "value");
    Attributes b = new Attributes();
    b.setString(CREATOR, 0x00190020, VR.LO, "value");
    AttributeDifference difference = only(a, b);
    assertAll(
        () -> assertEquals("OTHER", difference.path().leaf().creator()),
        () -> assertEquals(DifferenceClass.PRIVATE, difference.type()));
  }

  @Test
  void anItemInsertedFirstLeavesTheOthersEqual() {
    Attributes a = new Attributes();
    a.newSequence(Tag.AnatomicRegionSequence, 1).add(code("1", "Chest"));
    Attributes b = new Attributes();
    var items = b.newSequence(Tag.AnatomicRegionSequence, 2);
    items.add(code("2", "Abdomen"));
    items.add(code("1", "Chest"));
    List<AttributeDifference> list = differences(a, b);
    assertAll(
        () -> assertEquals(3, list.size(), list.toString()),
        () ->
            assertTrue(
                list.stream()
                    .allMatch(
                        d ->
                            d.state() == DifferenceState.ONLY_COMPARED
                                && "SCT:2".equals(d.path().root().item()))));
  }

  @Test
  void codesInAnotherOrderAreEqualAndASingleItemKeepsItsPlace() {
    Attributes a = new Attributes();
    a.newSequence(Tag.AnatomicRegionSequence, 2).add(code("1", "Chest"));
    a.getSequence(Tag.AnatomicRegionSequence).add(code("2", "Abdomen"));
    Attributes b = new Attributes();
    b.newSequence(Tag.AnatomicRegionSequence, 2).add(code("2", "Abdomen"));
    b.getSequence(Tag.AnatomicRegionSequence).add(code("1", "Chest"));
    Attributes one = new Attributes();
    one.newSequence(Tag.ViewCodeSequence, 1).add(code("1", "Same"));
    Attributes two = new Attributes();
    two.newSequence(Tag.ViewCodeSequence, 1).add(code("9", "Same"));
    assertAll(
        () -> assertEquals(List.of(), differences(a, b)),
        () -> assertEquals(DifferenceState.DIFFERENT, only(one, two).state()),
        () -> assertEquals("(0054,0220)[1]/(0008,0100)", only(one, two).path().toString()));
  }

  @Test
  void aReferenceIsMatchedByTheObjectItNames() {
    Attributes a = new Attributes();
    Attributes b = new Attributes();
    for (String uid : List.of("1.1", "1.2", "1.3")) {
      a.ensureSequence(Tag.ReferencedImageSequence, 3)
          .add(dataset(x -> x.setString(Tag.ReferencedSOPInstanceUID, VR.UI, uid)));
      if (!"1.1".equals(uid)) {
        b.ensureSequence(Tag.ReferencedImageSequence, 2)
            .add(dataset(x -> x.setString(Tag.ReferencedSOPInstanceUID, VR.UI, uid)));
      }
    }
    assertEquals(DifferenceState.ONLY_REFERENCE, only(a, b).state());
  }

  @Test
  void swappingTheSidesMirrorsTheResult() {
    Attributes a = sample("1.1", "SOFT", "20260101");
    a.setNull(Tag.ProtocolName, VR.LO);
    Attributes b = sample("1.2", "LUNG", "20260202");
    b.setString(Tag.StationName, VR.SH, "CT2");
    b.setString(Tag.ProtocolName, VR.LO, "Chest");
    List<AttributeDifference> forth = differences(a, b);
    List<AttributeDifference> back = differences(b, a);
    assertEquals(forth.size(), back.size());
    for (int i = 0; i < forth.size(); i++) {
      AttributeDifference f = forth.get(i);
      AttributeDifference r = back.get(i);
      assertAll(
          () -> assertEquals(f.path(), r.path()),
          () -> assertEquals(f.reference(), r.compared()),
          () -> assertEquals(f.compared(), r.reference()),
          () -> assertEquals(f.type(), r.type()));
    }
    assertEquals(List.of(), differences(a, a));
  }

  static Attributes sample(String uid, String kernel, String date) {
    return dataset(
        x -> {
          x.setString(Tag.StudyInstanceUID, VR.UI, "1");
          x.setString(Tag.SOPInstanceUID, VR.UI, uid);
          x.setString(Tag.FrameOfReferenceUID, VR.UI, uid + ".9");
          x.setString(Tag.AcquisitionDate, VR.DA, date);
          x.setString(Tag.ConvolutionKernel, VR.SH, kernel);
          x.setString(Tag.PatientBirthDate, VR.DA, date);
        });
  }

  @Test
  void expectedDifferencesHaveTheirClass() {
    Attributes a = sample("1.1", "SOFT", "20260101");
    Attributes b = sample("1.2", "LUNG", "20260202");
    Attributes elsewhere = sample("1.2", "LUNG", "20260202");
    elsewhere.setString(Tag.StudyInstanceUID, VR.UI, "2");
    assertAll(
        () -> assertEquals(DifferenceClass.IDENTIFIER, typeOf(a, b, Tag.SOPInstanceUID)),
        () -> assertEquals(DifferenceClass.DATE_TIME, typeOf(a, b, Tag.AcquisitionDate)),
        () -> assertEquals(DifferenceClass.SETTING, typeOf(a, b, Tag.PatientBirthDate)),
        () -> assertEquals(DifferenceClass.SETTING, typeOf(a, b, Tag.ConvolutionKernel)),
        // two series of one study should share their frame of reference
        () -> assertEquals(DifferenceClass.SETTING, typeOf(a, b, Tag.FrameOfReferenceUID)),
        () ->
            assertEquals(
                DifferenceClass.IDENTIFIER, typeOf(a, elsewhere, Tag.FrameOfReferenceUID)));
  }

  private static DifferenceClass typeOf(Attributes a, Attributes b, int tag) {
    return differences(a, b).stream()
        .filter(d -> d.path().leaf().tag() == tag)
        .findFirst()
        .orElseThrow()
        .type();
  }

  @Test
  void aFrameOfAnEnhancedObjectFacesAClassicImage() {
    Attributes enhanced = enhanced("0", "5");
    Attributes classic =
        dataset(
            x -> {
              x.setString(Tag.PixelSpacing, VR.DS, "0.5", "0.5");
              x.setString(Tag.ImagePositionPatient, VR.DS, "0", "0", "5");
            });
    List<AttributeDifference> second =
        AttributeComparator.compare(new ObjectHeader(null, enhanced, 1), new ObjectHeader(classic))
            .stream()
            .filter(d -> !d.isEqual())
            .toList();
    List<AttributeDifference> first = differences(enhanced, classic);
    assertAll(
        () -> assertEquals(List.of(), second),
        () -> assertEquals(1, first.size(), first.toString()),
        () -> assertEquals(DifferenceClass.PER_IMAGE, first.getFirst().type()));
  }

  static Attributes enhanced(String... positions) {
    Attributes root = new Attributes();
    Attributes shared = new Attributes();
    shared
        .newSequence(Tag.PixelMeasuresSequence, 1)
        .add(dataset(x -> x.setString(Tag.PixelSpacing, VR.DS, "0.5", "0.5")));
    root.newSequence(Tag.SharedFunctionalGroupsSequence, 1).add(shared);
    var frames = root.newSequence(Tag.PerFrameFunctionalGroupsSequence, positions.length);
    for (String z : positions) {
      Attributes frame = new Attributes();
      frame
          .newSequence(Tag.PlanePositionSequence, 1)
          .add(dataset(x -> x.setString(Tag.ImagePositionPatient, VR.DS, "0", "0", z)));
      frames.add(frame);
    }
    return root;
  }

  @Test
  void binaryIsComparedByContentAndPixelsAreLeftOut() {
    Attributes a = dataset(x -> x.setBytes(Tag.ICCProfile, VR.OB, new byte[] {1, 2, 3, 4}));
    Attributes b = dataset(x -> x.setBytes(Tag.ICCProfile, VR.OB, new byte[] {1, 2, 3, 5}));
    a.setBytes(Tag.PixelData, VR.OW, new byte[] {1, 2});
    b.setBytes(Tag.PixelData, VR.OW, new byte[] {3, 4});
    AttributeDifference difference = only(a, b);
    assertEquals(4, ((ElementValue) difference.compared()).byteLength());
  }

  @Test
  void longValuesThatDifferAtTheirEndAreDifferent() {
    String start = "x".repeat(400);
    Attributes a = dataset(x -> x.setString(Tag.ImageComments, VR.LT, start + "a"));
    Attributes b = dataset(x -> x.setString(Tag.ImageComments, VR.LT, start + "b"));
    assertEquals(DifferenceState.DIFFERENT, only(a, b).state());
  }

  @Test
  void anElementOfAnUnknownCreatorHasNoKeyword() {
    assertAll(
        () -> assertEquals("", AttributePath.Step.of(0x00291027, "ACME").keyword()),
        () -> assertEquals("(0029,xx27)", AttributePath.Step.of(0x00291027, "ACME").tagText()),
        () -> assertEquals("Rows", AttributePath.Step.of(Tag.Rows, null).keyword()));
  }
}
