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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;
import org.dcm4che3.data.VR;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.media.data.MediaElement;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.TagW;
import org.weasis.dicom.codec.DcmMediaReader;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.DicomMediaIO;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.DicomVideoElement;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.hp.HangingEngine.Candidate;
import org.weasis.dicom.codec.hp.HangingEngine.ProtocolScore;
import org.weasis.dicom.codec.hp.HangingPlan.CellPlan;
import org.weasis.dicom.codec.hp.HangingPlan.Match;
import org.weasis.dicom.codec.hp.ProtocolJson.Document;
import org.weasis.dicom.codec.hp.SeriesFeatures.Role;
import org.weasis.dicom.codec.hp.WeasisExtensions.DisplaySet;
import org.weasis.dicom.codec.hp.WeasisExtensions.ViewerType;
import org.weasis.dicom.hp.HPDefinition;
import org.weasis.dicom.hp.HPDisplaySet;
import org.weasis.dicom.hp.HPImageBox;
import org.weasis.dicom.hp.HPImageSet;
import org.weasis.dicom.hp.HPSelectorFactory;
import org.weasis.dicom.hp.HangingProtocol;

/** The series that hold no image in the matching: a waveform, a report. */
class NonImageSeriesTest {

  private static final SeriesFeatureExtractor EXTRACTOR =
      new SeriesFeatureExtractor(new DerivationTables(), InterestProvider.NONE);

  /** A series whose only object is kept beside the images, with the MIME type of its viewer. */
  private static DicomSeries object(String uid, String modality, String sopClass, String mime) {
    Attributes a = TestSeries.image(modality, sopClass, 1);
    a.setString(Tag.SeriesInstanceUID, VR.UI, uid);
    a.setString(Tag.SeriesDescription, VR.LO, "Resting 12 lead"); // NON-NLS
    DcmMediaReader reader = mock(DcmMediaReader.class);
    when(reader.getDicomObject()).thenReturn(a);
    when(reader.getTagValue(any())).thenAnswer(inv -> ((TagW) inv.getArgument(0)).getValue(a));
    MediaElement element = mock(MediaElement.class);
    org.mockito.Mockito.doReturn(reader).when(element).getMediaReader();
    when(element.getTagValue(any())).thenAnswer(inv -> ((TagW) inv.getArgument(0)).getValue(a));
    DicomSeries series =
        new DicomSeries(uid) {
          @Override
          public String getMimeType() {
            return mime;
          }
        };
    series.setTag(TagD.get(Tag.Modality), modality);
    series.setTag(TagD.get(Tag.SOPClassUID), sopClass);
    series.setTag(TagD.get(Tag.SeriesDescription), "Resting 12 lead"); // NON-NLS
    series.setTag(TagW.DicomSpecialElementList, List.of(element));
    return series;
  }

  private static DicomSeries ct(String uid) {
    List<Attributes> slices = new ArrayList<>();
    for (int i = 1; i <= 5; i++) {
      Attributes a = TestSeries.ctSlice(i, i * 2.5);
      a.setString(Tag.SeriesInstanceUID, VR.UI, uid);
      slices.add(a);
    }
    return TestSeries.series(slices.toArray(Attributes[]::new));
  }

  private static List<StudySeries> study() {
    List<MediaSeries<DicomImageElement>> series = new ArrayList<>();
    series.add(ct("CT1")); // NON-NLS
    series.add(object("ECG1", "ECG", UID.TwelveLeadECGWaveformStorage, "wf/dicom")); // NON-NLS
    series.add(object("SR1", "SR", UID.BasicTextSRStorage, "sr/dicom")); // NON-NLS
    series.add(object("PR1", "PR", UID.GrayscaleSoftcopyPresentationStateStorage, "pr/dicom"));
    return StudySeries.of(series, EXTRACTOR);
  }

  private static HPImageSet imageSet(HangingProtocol hp, String modality) {
    HPImageSet set = hp.addNewImageSet(null);
    if (modality != null) {
      set.addImageSetSelector(
          HPSelectorFactory.createAttributeValueSelector(
              "MATCH", null, Tag.Modality, 1, VR.CS, new String[] {modality})); // NON-NLS
    }
    return set;
  }

  private static void displaySet(HangingProtocol hp, int number, HPImageSet imageSet) {
    HPDisplaySet set = new HPDisplaySet();
    set.setDisplaySetNumber(number);
    set.setDisplaySetLabel("Cell " + number); // NON-NLS
    set.setImageSet(imageSet);
    set.setDisplaySetPresentationGroup(1);
    set.addImageBox(new HPImageBox());
    hp.addDisplaySet(set);
  }

  /** Any series in cell 1, the ECG in a waveform cell, any series again in a waveform cell. */
  private static Document protocol(String definitionModality) {
    HangingProtocol hp = new HangingProtocol();
    hp.setHangingProtocolName("Images and ECG"); // NON-NLS
    HPDefinition def = new HPDefinition();
    def.setModality(definitionModality);
    hp.addHangingProtocolDefinition(def);
    displaySet(hp, 1, imageSet(hp, null));
    displaySet(hp, 2, imageSet(hp, "ECG")); // NON-NLS
    displaySet(hp, 3, imageSet(hp, null));
    DisplaySet waveform = new DisplaySet(ViewerType.WAVEFORM, null, List.of(), null);
    WeasisExtensions weasis =
        new WeasisExtensions(
            Map.of(), Map.of(2, waveform, 3, waveform), Map.of(), null, null, null, null, null);
    return new Document("images-ecg", hp, weasis); // NON-NLS
  }

  @Test
  void aSeriesWithoutImageGivesAnEntryWithTheFeaturesOfItsHeader() {
    List<StudySeries> study = study();
    StudySeries ecg = study.get(1);
    StudySeries report = study.get(2);
    assertAll(
        () ->
            assertEquals(
                List.of("CT1", "ECG1", "SR1"), // NON-NLS
                study.stream().map(StudySeries::uid).toList(),
                "an object no viewer shows on its own is left out"), // NON-NLS
        () -> assertNull(study.getFirst().viewer()),
        () -> assertEquals(ViewerType.WAVEFORM, ecg.viewer()),
        () -> assertEquals("ECG", ecg.features().modality()), // NON-NLS
        () -> assertEquals(Role.ORIGINAL, ecg.features().role()),
        () -> assertEquals(List.of("RESTING", "12", "LEAD"), ecg.features().descriptionTokens()),
        () -> assertEquals(1, ecg.imageCount()),
        () -> assertTrue(ecg.describe().endsWith("(1 objects)"), ecg.describe()), // NON-NLS
        () -> assertEquals("ECG", ecg.dataset().getString(Tag.Modality)), // NON-NLS
        () -> assertEquals(ViewerType.SR, report.viewer()),
        () -> assertEquals(Role.DOCUMENT, report.features().role()));
  }

  @Test
  void aSeriesWithoutImageIsHungOnlyByADisplaySetOfItsViewer() {
    HangingPlan plan = HangingEngine.plan(protocol("CT"), study()); // NON-NLS
    List<CellPlan> cells = plan.steps().getFirst().cells();
    assertAll(
        () -> assertEquals("CT1", cells.get(0).series(), "an image cell takes images only"),
        () -> assertTrue(cells.get(0).alternatives().isEmpty()),
        () -> assertEquals("ECG1", cells.get(1).series()), // NON-NLS
        () -> assertEquals(ViewerType.WAVEFORM, cells.get(1).viewer()),
        () -> assertEquals(Match.EXACT, cells.get(1).match()),
        () ->
            assertEquals(
                "ECG1", // NON-NLS
                cells.get(2).series(),
                "a waveform cell takes neither the images nor the report")); // NON-NLS
  }

  @Test
  void aStudyOfWaveformsAloneIsMatchedByAProtocolMadeForIt() {
    List<StudySeries> ecgOnly = List.of(study().get(1));
    List<ProtocolScore> forEcg =
        HangingEngine.select(List.of(Candidate.of(protocol("ECG"))), ecgOnly); // NON-NLS
    Optional<HangingPlan> plan =
        HangingEngine.match(List.of(Candidate.of(protocol("ECG"))), ecgOnly);
    assertAll(
        () -> assertEquals(1, forEcg.size()),
        () ->
            assertTrue(
                HangingEngine.select(List.of(Candidate.of(protocol("CT"))), ecgOnly).isEmpty(),
                "the definition of another modality does not apply"), // NON-NLS
        () -> assertNull(plan.orElseThrow().steps().getFirst().cells().get(0).series()),
        () -> assertEquals("ECG1", plan.orElseThrow().steps().getFirst().cells().get(1).series()));
  }

  private static List<Candidate> library() {
    return BuiltInProtocols.entries().stream()
        .map(
            e ->
                new Candidate(
                    ProtocolJson.fromJson(e),
                    org.weasis.core.api.util.LayeredEntries.Origin.BUILT_IN,
                    true))
        .toList();
  }

  @Test
  void theBuiltInLibraryHangsAnEcgStudyAndKeepsTheImagesOfAMixedOneFirst() {
    List<MediaSeries<DicomImageElement>> alone = new ArrayList<>();
    alone.add(object("ECG9", "ECG", UID.TwelveLeadECGWaveformStorage, "wf/dicom")); // NON-NLS
    List<StudySeries> ecgStudy = StudySeries.of(alone, EXTRACTOR);

    List<ProtocolScore> forEcg = HangingEngine.select(library(), ecgStudy);
    List<ProtocolScore> forMixed = HangingEngine.select(library(), study());

    assertAll(
        () -> assertEquals("weasis.ecg", forEcg.getFirst().candidate().document().id()),
        () ->
            assertEquals(
                ViewerType.WAVEFORM,
                HangingEngine.plan(forEcg.getFirst(), ecgStudy)
                    .firstStep()
                    .orElseThrow()
                    .cells()
                    .getFirst()
                    .viewer()),
        () ->
            assertTrue(
                forMixed.getFirst().candidate().document().id().startsWith("weasis.ct"),
                "a CT protocol hangs the mixed study"),
        () ->
            assertEquals(
                "weasis.ecg",
                forMixed.getLast().candidate().document().id(),
                "after the last resort, which hangs the images"));
  }

  @Test
  void aVideoIsHungByAnImageDisplaySetOnlyWhereAnImageViewPlaysIt() {
    List<MediaSeries<DicomImageElement>> series = new ArrayList<>();
    series.add(ct("CT1")); // NON-NLS
    series.add(
        object(
            "VID1", "XC", UID.VideoPhotographicImageStorage, DicomMediaIO.SERIES_VIDEO_MIMETYPE));
    List<StudySeries> study = StudySeries.of(series, EXTRACTOR);
    java.util.function.Function<Set<ViewerType>, List<String>> shown =
        viewers -> HangingEngine.shownBy(study, viewers).stream().map(StudySeries::uid).toList();

    // no decoder: the video belongs to a video display set alone
    assertEquals(List.of("CT1"), shown.apply(Set.of(ViewerType.VIEWER_2D)));
    assertEquals(List.of("VID1"), shown.apply(Set.of(ViewerType.VIDEO)));
    DicomVideoElement.setFrameSource(video -> null);
    try {
      assertEquals(List.of("CT1", "VID1"), shown.apply(Set.of(ViewerType.VIEWER_2D)));
      assertEquals(List.of("VID1"), shown.apply(Set.of(ViewerType.VIDEO)));
      // a cell of another viewer of objects still does not take it
      assertEquals(List.of(), shown.apply(Set.of(ViewerType.WAVEFORM)));
    } finally {
      DicomVideoElement.setFrameSource(null);
    }
  }
}
