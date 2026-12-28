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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.BitSet;
import java.util.List;
import java.util.function.BiConsumer;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.VR;
import org.junit.jupiter.api.Test;

class SeriesComparisonTest {

  private static SeriesProfile profile(int objects, BiConsumer<Integer, Attributes> content) {
    SeriesProfile.Builder builder = new SeriesProfile.Builder();
    for (int i = 0; i < objects; i++) {
      Attributes a = new Attributes();
      a.setString(Tag.StudyInstanceUID, VR.UI, "1");
      content.accept(i, a);
      builder.add(new ObjectHeader(a));
    }
    return builder.build();
  }

  private static AttributeVariation of(SeriesProfile profile, int tag) {
    return profile.attributes().stream()
        .filter(v -> v.path().leaf().tag() == tag)
        .findFirst()
        .orElseThrow();
  }

  private static List<Integer> tags(List<AttributeVariation> list) {
    return list.stream().map(v -> v.path().leaf().tag()).toList();
  }

  @Test
  void aSeriesIsSortedInConstantVaryingAndOdd() {
    SeriesProfile profile =
        profile(
            20,
            (i, a) -> {
              a.setDouble(Tag.SliceLocation, VR.DS, -10 + i * 2.5);
              a.setString(Tag.KVP, VR.DS, "120");
              a.setString(Tag.ConvolutionKernel, VR.SH, i == 7 ? "LUNG" : "SOFT");
              if (i != 3 && i != 4) {
                a.setString(Tag.ProtocolName, VR.LO, "Chest");
              }
            });
    BitSet odd = of(profile, Tag.ConvolutionKernel).oddObjects();
    BitSet without = of(profile, Tag.ProtocolName).oddObjects();
    AttributeVariation location = of(profile, Tag.SliceLocation);
    assertAll(
        () ->
            assertEquals(
                List.of(Tag.StudyInstanceUID, Tag.KVP), tags(profile.constant()).reversed()),
        () -> assertEquals(List.of(Tag.SliceLocation), tags(profile.varying())),
        () -> assertEquals("{7}", odd.toString()),
        () -> assertEquals("{3, 4}", without.toString()),
        () -> assertEquals(-10, location.range().min()),
        () -> assertEquals(37.5, location.range().max()),
        () -> assertEquals(2.5, location.range().step(), 1e-9),
        () -> assertEquals(20, location.distinct()));
  }

  @Test
  void aSmallSeriesHasNoOddObjectButOneAlone() {
    BiConsumer<Integer, Attributes> oneApart =
        (i, a) -> a.setString(Tag.KVP, VR.DS, i == 0 ? "80" : "120");
    BiConsumer<Integer, Attributes> twoApart =
        (i, a) -> a.setString(Tag.KVP, VR.DS, i < 2 ? "80" : "120");
    assertAll(
        () -> assertTrue(profile(4, oneApart).odd().isEmpty()),
        () -> assertEquals(1, profile(5, oneApart).odd().size()),
        () -> assertTrue(profile(6, twoApart).odd().isEmpty()));
  }

  @Test
  void aLongSeriesKeepsTheSpanOfItsNumbers() {
    SeriesProfile profile = profile(500, (i, a) -> a.setDouble(Tag.SliceLocation, VR.DS, 500 - i));
    AttributeVariation location = of(profile, Tag.SliceLocation);
    assertAll(
        () -> assertTrue(location.more()),
        () -> assertEquals(SeriesProfile.MAX_VALUES, location.distinct()),
        () -> assertEquals(1, location.range().min()),
        () -> assertEquals(500, location.range().max()),
        () -> assertEquals(1, location.range().step(), 1e-9),
        () -> assertTrue(location.oddObjects().isEmpty()));
  }

  @Test
  void unequalStepsHaveNoStepAndTextHasNoRange() {
    SeriesProfile profile =
        profile(
            6,
            (i, a) -> {
              a.setInt(Tag.XRayTubeCurrent, VR.IS, i * i);
              a.setString(Tag.ImageComments, VR.LT, "c" + i);
            });
    assertAll(
        () -> assertEquals(0, of(profile, Tag.XRayTubeCurrent).range().step()),
        () -> assertNull(of(profile, Tag.ImageComments).range()));
  }

  @Test
  void anUnreadableObjectTakesNoPart() {
    SeriesProfile.Builder builder = new SeriesProfile.Builder();
    Attributes a = new Attributes();
    a.setString(Tag.KVP, VR.DS, "120");
    builder.add(new ObjectHeader(a));
    builder.skip();
    builder.add(new ObjectHeader(a));
    SeriesProfile profile = builder.build();
    assertAll(
        () -> assertEquals(3, profile.objects()),
        () -> assertEquals(1, profile.unread()),
        () -> assertTrue(of(profile, Tag.KVP).isConstant()));
  }

  @Test
  void everyFrameCountsAsAnObject() {
    Attributes enhanced = AttributeComparatorTest.enhanced("0", "5", "10");
    SeriesProfile.Builder builder = new SeriesProfile.Builder();
    for (int f = 0; f < 3; f++) {
      builder.add(new ObjectHeader(null, enhanced, f));
    }
    SeriesProfile profile = builder.build();
    assertAll(
        () -> assertEquals(3, of(profile, Tag.ImagePositionPatient).distinct()),
        () -> assertTrue(of(profile, Tag.PixelSpacing).isConstant()));
  }

  @Test
  void theNoiseOfADirectionIsRounding() {
    SeriesProfile profile =
        profile(
            10,
            (i, a) -> {
              a.setDouble(Tag.ImageOrientationPatient, VR.DS, 1, 0, 1e-8 * i, 0, 1, 0);
              a.setDouble(Tag.RescaleSlope, VR.DS, 1e-8 * (i + 1));
            });
    ComparisonRules rules = ComparisonRules.getInstance();
    assertAll(
        () ->
            assertEquals(
                DifferenceClass.ROUNDING, rules.classOf(of(profile, Tag.ImageOrientationPatient))),
        // a small number alone keeps its own scale
        () -> assertEquals(DifferenceClass.SETTING, rules.classOf(of(profile, Tag.RescaleSlope))));
  }

  @Test
  void twoSeriesAreComparedByWhatIsConstantInEach() {
    SeriesProfile plain =
        profile(
            10,
            (i, a) -> {
              a.setString(Tag.SOPInstanceUID, VR.UI, "1.1." + i);
              a.setString(Tag.SeriesDescription, VR.LO, "Without");
              a.setInt(Tag.InstanceNumber, VR.IS, i);
              a.setInt(Tag.Exposure, VR.IS, 200);
              a.setDouble(Tag.SliceLocation, VR.DS, i);
              a.setInt(Tag.XRayTubeCurrent, VR.IS, 100 + i);
            });
    SeriesProfile contrast =
        profile(
            10,
            (i, a) -> {
              a.setString(Tag.SOPInstanceUID, VR.UI, "1.2." + i);
              a.setString(Tag.SeriesDescription, VR.LO, "With");
              a.setInt(Tag.InstanceNumber, VR.IS, i);
              a.setInt(Tag.Exposure, VR.IS, 150 + 10 * i);
              a.setDouble(Tag.SliceLocation, VR.DS, i);
              a.setInt(Tag.XRayTubeCurrent, VR.IS, 200 + i);
              a.setString(Tag.ContrastBolusAgent, VR.LO, "Iohexol");
            });
    SeriesComparison comparison = SeriesComparison.of(plain, contrast);
    List<AttributeDifference> settings =
        comparison.settings().stream().filter(d -> !d.isEqual()).toList();
    AttributeDifference exposure = comparison.mixed().getFirst();
    assertAll(
        () -> assertTrue(comparison.sameStudy()),
        () ->
            assertEquals(
                List.of(Tag.SeriesDescription, Tag.ContrastBolusAgent),
                settings.stream().map(d -> d.path().leaf().tag()).toList()),
        () -> assertEquals(DifferenceState.ONLY_COMPARED, settings.getLast().state()),
        () -> assertEquals(1, comparison.mixed().size()),
        () -> assertEquals("200", ((ElementValue) exposure.reference()).text()),
        () -> assertEquals(240, ((AttributeVariation) exposure.compared()).range().max()),
        // the instance numbers span the same, the tube current does not
        () ->
            assertEquals(
                List.of(Tag.SOPInstanceUID, Tag.XRayTubeCurrent),
                comparison.varying().stream().map(d -> d.path().leaf().tag()).toList()));
  }

  @Test
  void aSeriesComparedWithItselfGivesNothing() {
    SeriesProfile profile =
        profile(
            100,
            (i, a) -> {
              a.setInt(Tag.InstanceNumber, VR.IS, i);
              a.setString(Tag.SOPInstanceUID, VR.UI, "1." + i);
              a.setString(Tag.KVP, VR.DS, "120");
            });
    SeriesComparison comparison = SeriesComparison.of(profile, profile);
    assertAll(
        () -> assertFalse(comparison.settings().isEmpty()),
        () -> assertTrue(comparison.settings().stream().allMatch(AttributeDifference::isEqual)),
        () -> assertTrue(comparison.mixed().isEmpty()),
        () -> assertTrue(comparison.varying().isEmpty()));
  }
}
