/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.codec.hp;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.json.JsonObject;
import java.util.List;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.VR;
import org.junit.jupiter.api.Test;
import org.weasis.dicom.codec.hp.FeatureSelector.Key;
import org.weasis.dicom.codec.hp.HangingPlan.CellPlan;
import org.weasis.dicom.codec.hp.ProtocolJson.Document;
import org.weasis.dicom.codec.hp.ProtocolVocabulary.Type;

class ProtocolScaffoldTest {

  private static final SeriesFeatureExtractor EXTRACTOR =
      new SeriesFeatureExtractor(new DerivationTables(), InterestProvider.NONE);

  private static StudySeries ct(String study, String date, String uid) {
    Attributes[] slices = new Attributes[6];
    for (int i = 0; i < slices.length; i++) {
      Attributes a = TestSeries.ctSlice(i + 1, i * 2.5);
      a.setString(Tag.StudyInstanceUID, VR.UI, study);
      a.setString(Tag.StudyDate, VR.DA, date);
      a.setString(Tag.SeriesInstanceUID, VR.UI, uid);
      a.setString(Tag.FrameOfReferenceUID, VR.UI, study + ".9"); // NON-NLS
      slices[i] = a;
    }
    return StudySeries.of(List.of(TestSeries.series(slices)), EXTRACTOR).getFirst();
  }

  private static List<String> series(HangingPlan.Step step) {
    return step.cells().stream().map(CellPlan::series).toList();
  }

  private static JsonObject chest() {
    return ProtocolScaffold.entry(
        "user.chest", // NON-NLS
        "Chest", // NON-NLS
        List.of("ct"), // NON-NLS
        List.of(
            List.of("Soft tissue", " Lung "), // NON-NLS
            List.of("soft tissue", "Soft tissue"), // NON-NLS
            List.of("Soft tissue", "prior: Soft tissue"))); // NON-NLS
  }

  @Test
  void theDraftReadsBackWithOneImageSetPerLabelAndOneGroupPerStep() {
    JsonObject entry = chest();
    Document document = ProtocolJson.fromJson(entry);
    WeasisExtensions weasis = document.weasis();
    assertAll(
        () -> assertEquals("user.chest", document.id()), // NON-NLS
        () -> assertEquals("Chest", document.protocol().getHangingProtocolName()), // NON-NLS
        () -> assertEquals(3, document.protocol().getImageSets().size(), "two labels, one prior"),
        () -> assertEquals(6, document.protocol().getDisplaySets().size()),
        () -> assertEquals(3, document.protocol().getNumberOfPresentationGroups()),
        () -> assertEquals("Lung", weasis.imageSets().get(2).label()), // NON-NLS
        () -> assertTrue(weasis.imageSets().get(3).sameAnatomy(), "the prior image set"),
        () -> assertFalse(weasis.imageSets().get(1).sameAnatomy()),
        () -> assertTrue(weasis.displaySets().get(4).shared(), "the same label twice in a step"),
        () -> assertEquals(3, weasis.displaySets().get(5).onlyWith(), "beside the prior"),
        () ->
            assertEquals(
                "CT", // NON-NLS
                entry
                    .getJsonObject("dicom") // NON-NLS
                    .getJsonArray("HangingProtocolDefinitionSequence") // NON-NLS
                    .getJsonObject(0)
                    .getString("Modality"))); // NON-NLS
  }

  @Test
  void theDraftHangsAsItIsAndItsComparisonStepNeedsAPrior() {
    Document document = ProtocolJson.fromJson(chest());
    List<StudySeries> current =
        List.of(ct("1.2", "20240110", "A"), ct("1.2", "20240110", "B")); // NON-NLS
    List<PriorStudy> priors =
        PriorStudy.of(current, List.of(List.of(ct("1.1", "20230110", "P")))); // NON-NLS
    HangingPlan alone = HangingEngine.plan(document, current);
    HangingPlan compared = HangingEngine.plan(document, current, priors);
    assertAll(
        () -> assertEquals(2, alone.steps().size(), "no comparison without a prior"),
        () -> assertEquals(List.of("A", "B"), series(alone.steps().getFirst())), // NON-NLS
        () -> assertEquals(List.of("A", "A"), series(alone.steps().get(1))), // NON-NLS
        () -> assertEquals(3, compared.steps().size()),
        () -> assertEquals(List.of("A", "P"), series(compared.steps().get(2)))); // NON-NLS
  }

  @Test
  void severalModalitiesGoThroughTheFeatureSelector() {
    Document document =
        ProtocolJson.fromJson(
            ProtocolScaffold.entry(
                "user.pet", "PET", List.of("PT", "CT"), List.of(List.of("Fused")))); // NON-NLS
    FeatureSelector first = document.weasis().imageSets().get(1).selectors().getFirst();
    assertAll(
        () -> assertEquals(2, document.protocol().getHangingProtocolDefinitions().size()),
        () -> assertEquals(Key.MODALITY, first.feature()),
        () -> assertTrue(first.values().containsAll(List.of("PT", "CT"))), // NON-NLS
        () ->
            assertTrue(
                document.protocol().getImageSets().getFirst().getImageSetSelectors().isEmpty()));
  }

  @Test
  void aDraftNeedsItsNameModalityStepsAndLabels() {
    List<List<String>> step = List.of(List.of("A")); // NON-NLS
    assertAll(
        () ->
            assertThrows(
                IllegalArgumentException.class,
                () -> ProtocolScaffold.entry("id", " ", List.of("CT"), step)), // NON-NLS
        () ->
            assertThrows(
                IllegalArgumentException.class,
                () -> ProtocolScaffold.entry("id", "n", List.of(), step)), // NON-NLS
        () ->
            assertThrows(
                IllegalArgumentException.class,
                () -> ProtocolScaffold.entry("id", "n", List.of("CT"), List.of())), // NON-NLS
        () ->
            assertThrows(
                IllegalArgumentException.class,
                () ->
                    ProtocolScaffold.entry(
                        "id", "n", List.of("CT"), List.of(List.of("A", "prior:"))))); // NON-NLS
  }

  @Test
  void everyFeatureHasATypeANoteAndTheValuesOfItsList() {
    JsonObject vocabulary = ProtocolVocabulary.toJson();
    assertAll(
        () ->
            assertEquals(
                Key.values().length, vocabulary.getJsonArray("features").size()), // NON-NLS
        () -> assertEquals(Type.ENUM, ProtocolVocabulary.typeOf(Key.ROLE)),
        () -> assertTrue(ProtocolVocabulary.valuesOf(Key.ORIENTATION).contains("AXIAL")), // NON-NLS
        () ->
            assertTrue(ProtocolVocabulary.valuesOf(Key.ANATOMY_GROUP).contains("CHEST")), // NON-NLS
        () -> assertEquals(List.of("TRUE", "FALSE"), ProtocolVocabulary.valuesOf(Key.VOLUME)),
        () -> assertFalse(ProtocolVocabulary.isClosed(Key.DESCRIPTION)),
        () -> assertEquals("2x2", vocabulary.getJsonObject("grids").getString("4")), // NON-NLS
        () -> assertTrue(ProtocolVocabulary.alsoRead("position", "center")), // NON-NLS
        () ->
            assertTrue(ProtocolVocabulary.text(vocabulary).contains("ctKernel.family"))); // NON-NLS
  }
}
