/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.hp;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;
import org.dcm4che3.data.VR;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.MediaSeriesGroupNode;
import org.weasis.core.api.media.data.Series;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.util.LayeredEntries.Origin;
import org.weasis.core.ui.editor.ViewerPlacement;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.DicomMediaIO;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.DicomSpecialElement;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.hp.BuiltInProtocols;
import org.weasis.dicom.codec.hp.HangingEngine.Candidate;
import org.weasis.dicom.codec.hp.HangingPlan;
import org.weasis.dicom.codec.hp.ProtocolJson;
import org.weasis.dicom.codec.hp.WeasisExtensions;
import org.weasis.dicom.explorer.DicomModel;

class HangingOpenerTest {

  private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
  private final List<HangingPlan> hung = new CopyOnWriteArrayList<>();
  private final List<Series<?>> legacy = new CopyOnWriteArrayList<>();
  private final Set<MediaSeriesGroup> open = new HashSet<>();

  @AfterEach
  void stop() {
    scheduler.shutdownNow();
  }

  private static List<Candidate> library() {
    return BuiltInProtocols.entries().stream()
        .map(e -> new Candidate(ProtocolJson.fromJson(e), Origin.BUILT_IN, true))
        .toList();
  }

  private HangingOpener opener(List<Candidate> candidates) {
    return new HangingOpener(
        scheduler,
        () -> candidates,
        (plan, context, placement) -> {
          hung.add(plan);
          return HangingOpener.firstStepSeries(plan);
        },
        (patient, model, series) -> legacy.add(series),
        open::contains,
        open::add,
        30,
        300);
  }

  private static DicomSeries ctSeries(String uid, String kernel) {
    return ExplorerFixtures.ctSeries(uid, kernel);
  }

  /** A series whose only object is a waveform, kept beside the images as the loader does. */
  private static DicomSeries ecgSeries(String uid) {
    Attributes a = new Attributes();
    a.setString(Tag.Modality, VR.CS, "ECG"); // NON-NLS
    a.setString(Tag.SOPClassUID, VR.UI, UID.TwelveLeadECGWaveformStorage);
    a.setString(Tag.SeriesInstanceUID, VR.UI, uid);
    a.setString(Tag.StudyInstanceUID, VR.UI, "9.9"); // NON-NLS
    DicomMediaIO reader = mock(DicomMediaIO.class);
    when(reader.getDicomObject()).thenReturn(a);
    when(reader.getTagValue(any())).thenAnswer(inv -> ((TagW) inv.getArgument(0)).getValue(a));
    DicomSpecialElement element = mock(DicomSpecialElement.class);
    org.mockito.Mockito.doReturn(reader).when(element).getMediaReader();
    when(element.getTagValue(any())).thenAnswer(inv -> ((TagW) inv.getArgument(0)).getValue(a));
    DicomSeries series =
        new DicomSeries(uid) {
          @Override
          public String getMimeType() {
            return "wf/dicom"; // NON-NLS
          }
        };
    series.setTag(TagD.get(Tag.Modality), "ECG"); // NON-NLS
    series.setTag(TagD.get(Tag.SOPClassUID), UID.TwelveLeadECGWaveformStorage);
    series.setTag(TagW.DicomSpecialElementList, List.of(element));
    return series;
  }

  private static DicomModel model(
      MediaSeriesGroup patient, MediaSeriesGroup study, DicomSeries... all) {
    DicomModel model = mock(DicomModel.class);
    when(model.getParent(any(), any())).thenReturn(null);
    List<MediaSeriesGroup> children = new ArrayList<>(List.of(all));
    when(model.getChildren(study)).thenReturn(children);
    for (DicomSeries s : all) {
      when(model.getParent(s, DicomModel.study)).thenReturn(study);
      when(model.getParent(s, DicomModel.patient)).thenReturn(patient);
    }
    return model;
  }

  private static void await(java.util.function.BooleanSupplier done) throws InterruptedException {
    long end = System.currentTimeMillis() + 3000;
    while (!done.getAsBoolean() && System.currentTimeMillis() < end) {
      Thread.sleep(10);
    }
  }

  @Test
  void theSeriesOfAStudyAreHungTogetherAfterTheQuietPeriod() throws InterruptedException {
    MediaSeriesGroup patient = mock(MediaSeriesGroup.class);
    MediaSeriesGroup study = mock(MediaSeriesGroup.class);
    DicomSeries soft = ctSeries("1.1", "B30f"); // NON-NLS
    DicomSeries lung = ctSeries("1.2", "B70f"); // NON-NLS
    DicomModel model = model(patient, study, soft, lung);
    HangingOpener opener = opener(library());

    boolean first = opener.offer(patient, model, soft);
    boolean second = opener.offer(patient, model, lung);
    await(() -> !hung.isEmpty());

    assertAll(
        () -> assertTrue(first && second, "both series are taken by the opener"),
        () -> assertTrue(open.contains(patient), "the patient counts as open"),
        () -> assertEquals(1, hung.size(), "one hanging for the study"),
        () -> assertEquals("weasis.ct", hung.getFirst().protocolId()), // NON-NLS
        () ->
            assertEquals(
                Set.of("1.1", "1.2"), HangingOpener.firstStepSeries(hung.getFirst())), // NON-NLS
        () -> assertTrue(legacy.isEmpty()),
        () -> assertTrue(opener.handles(study)));
  }

  @Test
  void aLateSeriesFillsAnEmptyCellByHangingAgain() throws InterruptedException {
    MediaSeriesGroup patient = mock(MediaSeriesGroup.class);
    MediaSeriesGroup study = mock(MediaSeriesGroup.class);
    DicomSeries soft = ctSeries("2.1", "B30f"); // NON-NLS
    DicomSeries lung = ctSeries("2.2", "B70f"); // NON-NLS
    DicomModel model = mock(DicomModel.class);
    List<MediaSeriesGroup> children = new ArrayList<>(List.of(soft));
    when(model.getChildren(study)).thenReturn(children);
    for (DicomSeries s : List.of(soft, lung)) {
      when(model.getParent(s, DicomModel.study)).thenReturn(study);
    }
    HangingOpener opener = opener(library());

    opener.offer(patient, model, soft);
    await(() -> hung.size() == 1);
    children.add(lung);
    opener.offer(patient, model, lung);
    await(() -> hung.size() == 2);

    assertAll(
        () -> assertEquals(2, hung.size(), "hung again for the lung series"),
        () -> assertEquals(Set.of("2.1"), HangingOpener.firstStepSeries(hung.get(0))), // NON-NLS
        () ->
            assertEquals(
                Set.of("2.1", "2.2"), HangingOpener.firstStepSeries(hung.get(1)))); // NON-NLS
  }

  @Test
  void aLateSeriesLeavesAHangingTheUserChanged() throws InterruptedException {
    MediaSeriesGroup patient = mock(MediaSeriesGroup.class);
    MediaSeriesGroup study = mock(MediaSeriesGroup.class);
    DicomSeries soft = ctSeries("2.1", "B30f"); // NON-NLS
    DicomSeries lung = ctSeries("2.2", "B70f"); // NON-NLS
    DicomModel model = mock(DicomModel.class);
    List<MediaSeriesGroup> children = new ArrayList<>(List.of(soft));
    when(model.getChildren(study)).thenReturn(children);
    for (DicomSeries s : List.of(soft, lung)) {
      when(model.getParent(s, DicomModel.study)).thenReturn(study);
    }
    List<String> asked = new CopyOnWriteArrayList<>();
    HangingOpener.Hanger hanger =
        new HangingOpener.Hanger() {
          @Override
          public Set<String> hang(
              HangingPlan plan, HangingPlanApplier.Context context, ViewerPlacement placement) {
            hung.add(plan);
            return HangingOpener.firstStepSeries(plan);
          }

          @Override
          public boolean untouched(MediaSeriesGroup hungStudy, String protocolId) {
            asked.add(protocolId);
            return false; // the user went to the next step, or chose another protocol
          }
        };
    HangingOpener opener =
        new HangingOpener(
            scheduler,
            HangingOpenerTest::library,
            hanger,
            (p, m, series) -> legacy.add(series),
            open::contains,
            open::add,
            30,
            300);

    opener.offer(patient, model, soft);
    await(() -> hung.size() == 1);
    children.add(lung);
    opener.offer(patient, model, lung);
    await(() -> !asked.isEmpty());

    assertAll(
        () -> assertEquals(1, hung.size(), "the display of the user is left as it is"),
        () -> assertEquals(List.of(hung.getFirst().protocolId()), asked));
  }

  /**
   * A download tells the opener at every image: the quiet period never came while images kept
   * arriving, and the series a cell waited for was only hung at the end of the whole download.
   */
  @Test
  void aLateSeriesIsHungWhileImagesKeepArriving() throws InterruptedException {
    MediaSeriesGroup patient = mock(MediaSeriesGroup.class);
    MediaSeriesGroup study = mock(MediaSeriesGroup.class);
    DicomSeries soft = ctSeries("2.1", "B30f"); // NON-NLS
    DicomSeries lung = ctSeries("2.2", "B70f"); // NON-NLS
    DicomModel model = mock(DicomModel.class);
    List<MediaSeriesGroup> children = new CopyOnWriteArrayList<>(List.of(soft));
    when(model.getChildren(study)).thenReturn(children);
    for (DicomSeries s : List.of(soft, lung)) {
      when(model.getParent(s, DicomModel.study)).thenReturn(study);
    }
    HangingOpener opener = opener(library());

    opener.offer(patient, model, soft);
    await(() -> hung.size() == 1);
    children.add(lung);
    long end = System.currentTimeMillis() + 1500; // five times the longest wait
    while (hung.size() < 2 && System.currentTimeMillis() < end) {
      opener.offer(patient, model, lung); // an image every 5 ms, the quiet period is 30 ms
      Thread.sleep(5);
    }

    assertEquals(2, hung.size(), "hung again without waiting for the end of the stream");
  }

  @Test
  void aHangingThatAlwaysFailsEndsByOpeningTheFirstSeriesTheOldWay() throws InterruptedException {
    MediaSeriesGroup patient = mock(MediaSeriesGroup.class);
    MediaSeriesGroup study = mock(MediaSeriesGroup.class);
    DicomSeries soft = ctSeries("7.1", "B30f"); // NON-NLS
    DicomModel model = model(patient, study, soft);
    List<Long> tries = new CopyOnWriteArrayList<>();
    HangingOpener opener =
        new HangingOpener(
            scheduler,
            HangingOpenerTest::library,
            (plan, context, placement) -> {
              tries.add(System.nanoTime());
              throw new IllegalStateException("a viewer that cannot be built");
            },
            (p, m, series) -> legacy.add(series),
            open::contains,
            open::add,
            30,
            300);

    opener.offer(patient, model, soft);
    await(() -> !legacy.isEmpty());
    Thread.sleep(200);

    assertAll(
        () -> assertEquals(3, tries.size(), "a few tries, not an endless loop"),
        () -> assertSame(soft, legacy.getFirst(), "the patient opens all the same"),
        () -> assertEquals(1, legacy.size()),
        () ->
            assertTrue(
                tries.get(2) - tries.get(1) >= 50_000_000L, "each try later than the one before"));
  }

  @Test
  void aPatientClosedAndLoadedAgainIsHungAgain() throws InterruptedException {
    MediaSeriesGroup study = mock(MediaSeriesGroup.class);
    DicomSeries soft = ctSeries("8.1", "B30f"); // NON-NLS
    // two nodes of the same patient: the second one is made by the load that follows the closing
    MediaSeriesGroup first = new MediaSeriesGroupNode(TagW.PatientPseudoUID, "p8", null); // NON-NLS
    MediaSeriesGroup again = new MediaSeriesGroupNode(TagW.PatientPseudoUID, "p8", null); // NON-NLS
    DicomModel model = model(first, study, soft);
    HangingOpener opener =
        new HangingOpener(
            scheduler,
            HangingOpenerTest::library,
            (plan, context, placement) -> {
              hung.add(plan);
              return HangingOpener.firstStepSeries(plan);
            },
            (p, m, series) -> legacy.add(series),
            p -> false,
            p -> {},
            30,
            300);

    opener.offer(first, model, soft);
    await(() -> hung.size() == 1);
    assertTrue(opener.offer(again, model, soft));
    await(() -> hung.size() == 2);

    assertEquals(2, hung.size(), "the study loaded again is hung, not taken for the one closed");
  }

  @Test
  void withoutAProtocolTheFirstSeriesOpensTheOldWay() throws InterruptedException {
    MediaSeriesGroup patient = mock(MediaSeriesGroup.class);
    MediaSeriesGroup study = mock(MediaSeriesGroup.class);
    DicomSeries soft = ctSeries("3.1", "B30f"); // NON-NLS
    DicomSeries lung = ctSeries("3.2", "B70f"); // NON-NLS
    DicomModel model = model(patient, study, soft, lung);
    HangingOpener opener = opener(List.of());

    opener.offer(patient, model, soft);
    opener.offer(patient, model, lung);
    await(() -> !legacy.isEmpty());

    assertAll(
        () -> assertEquals(1, legacy.size()),
        () -> assertSame(soft, legacy.getFirst(), "the first series, as before"),
        () -> assertTrue(hung.isEmpty()),
        () -> assertTrue(opener.offer(patient, model, lung), "later series stay silent"),
        () -> assertEquals(1, legacy.size()));
  }

  @Test
  void aPatientAlreadyShownAndANonImageSeriesAreLeftToTheOldPath() {
    MediaSeriesGroup patient = mock(MediaSeriesGroup.class);
    MediaSeriesGroup study = mock(MediaSeriesGroup.class);
    DicomSeries soft = ctSeries("4.1", "B30f"); // NON-NLS
    DicomModel model = model(patient, study, soft);
    open.add(patient);
    HangingOpener opener = opener(library());
    DicomSeries empty = new DicomSeries("4.9"); // NON-NLS
    assertAll(
        () -> assertFalse(opener.offer(patient, model, soft), "the patient has its viewer"),
        () -> assertFalse(HangingOpener.isImageSeries(empty)),
        () -> assertTrue(HangingOpener.isImageSeries(soft)),
        () -> assertTrue(soft.getMedia(0, null, null) instanceof DicomImageElement));
  }

  @Test
  void aStudyOfWaveformsAloneIsHungByItsProtocol() throws InterruptedException {
    MediaSeriesGroup patient = mock(MediaSeriesGroup.class);
    MediaSeriesGroup study = mock(MediaSeriesGroup.class);
    DicomSeries ecg = ecgSeries("7.1"); // NON-NLS
    DicomModel model = model(patient, study, ecg);
    HangingOpener opener = opener(library());

    boolean taken = opener.offer(patient, model, ecg);
    await(() -> !hung.isEmpty());

    assertAll(
        () -> assertTrue(taken, "a waveform series is taken by the opener"),
        () -> assertTrue(HangingOpener.isOwnViewerSeries(ecg)),
        () -> assertFalse(HangingOpener.isImageSeries(ecg)),
        () -> assertEquals(1, hung.size()),
        () -> assertEquals("weasis.ecg", hung.getFirst().protocolId()), // NON-NLS
        () -> assertEquals(Set.of("7.1"), HangingOpener.firstStepSeries(hung.getFirst())),
        () -> assertTrue(legacy.isEmpty()));
  }

  @Test
  void aWaveformArrivingFirstDoesNotHideTheImagesOfItsStudy() throws InterruptedException {
    MediaSeriesGroup patient = mock(MediaSeriesGroup.class);
    MediaSeriesGroup study = mock(MediaSeriesGroup.class);
    DicomSeries ecg = ecgSeries("8.1"); // NON-NLS
    DicomSeries soft = ctSeries("8.2", "B30f"); // NON-NLS
    DicomModel model = model(patient, study, ecg, soft);

    HangingOpener opener = opener(library());
    opener.offer(patient, model, ecg);
    opener.offer(patient, model, soft);
    await(() -> !hung.isEmpty());

    HangingOpener none = opener(List.of());
    open.clear();
    none.offer(patient, model, ecg);
    none.offer(patient, model, soft);
    await(() -> !legacy.isEmpty());

    assertAll(
        () -> assertEquals("weasis.ct", hung.getFirst().protocolId()), // NON-NLS
        () -> assertEquals(Set.of("8.2"), HangingOpener.firstStepSeries(hung.getFirst())),
        () -> assertSame(soft, legacy.getFirst(), "without a protocol, the first image series"));
  }

  @Test
  void aPatientOpensOnItsMostRecentStudyWithTheOlderOneAsPrior() throws InterruptedException {
    MediaSeriesGroup patient = mock(MediaSeriesGroup.class);
    MediaSeriesGroup older = mock(MediaSeriesGroup.class);
    MediaSeriesGroup recent = mock(MediaSeriesGroup.class);
    List<DicomSeries> priorViews = new ArrayList<>();
    List<DicomSeries> currentViews = new ArrayList<>();
    for (String view : List.of("CC", "MLO")) { // NON-NLS
      for (String lat : List.of("R", "L")) { // NON-NLS
        priorViews.add(ExplorerFixtures.mgSeries("6.1", "20060118", lat, view)); // NON-NLS
        currentViews.add(ExplorerFixtures.mgSeries("6.2", "20070119", lat, view)); // NON-NLS
      }
    }
    DicomModel model = mock(DicomModel.class);
    when(model.getChildren(older)).thenReturn(new ArrayList<>(priorViews));
    when(model.getChildren(recent)).thenReturn(new ArrayList<>(currentViews));
    when(model.getChildren(patient)).thenReturn(List.of(older, recent));
    when(model.getParent(older, DicomModel.patient)).thenReturn(patient);
    when(model.getParent(recent, DicomModel.patient)).thenReturn(patient);
    priorViews.forEach(s -> when(model.getParent(s, DicomModel.study)).thenReturn(older));
    currentViews.forEach(s -> when(model.getParent(s, DicomModel.study)).thenReturn(recent));
    HangingOpener opener = opener(library());

    // the prior arrives first
    priorViews.forEach(s -> opener.offer(patient, model, s));
    currentViews.forEach(s -> opener.offer(patient, model, s));
    await(() -> !hung.isEmpty());

    HangingPlan plan = hung.getFirst();
    assertAll(
        () -> assertEquals(1, hung.size(), "one hanging for the patient"),
        () -> assertEquals("weasis.mg", plan.protocolId()), // NON-NLS
        () ->
            assertEquals(
                Set.of(
                    "6.2.RCC", // NON-NLS
                    "6.2.LCC", // NON-NLS
                    "6.2.RMLO", // NON-NLS
                    "6.2.LMLO", // NON-NLS
                    "6.1.RCC", // NON-NLS
                    "6.1.LCC", // NON-NLS
                    "6.1.RMLO", // NON-NLS
                    "6.1.LMLO"), // NON-NLS
                HangingOpener.firstStepSeries(plan),
                "the overview shows the current views and the prior ones"),
        () ->
            assertEquals(
                List.of("6.2.RCC", "6.2.LCC", "6.1.RCC", "6.1.LCC"), // NON-NLS
                plan.steps().get(1).cells().stream().map(c -> c.series()).toList()),
        () -> assertEquals(1, plan.steps().get(1).cells().get(2).prior()),
        () -> assertTrue(opener.handles(older) && opener.handles(recent)),
        () -> assertTrue(legacy.isEmpty()));
  }

  /** Downloads that follow the hanging: what was asked for, and whether series are probed. */
  private static final class Asked implements HangingOpener.Downloads {
    final AtomicBoolean probing = new AtomicBoolean();
    final List<List<String>> requests = new CopyOnWriteArrayList<>();
    final AtomicInteger all = new AtomicInteger();

    @Override
    public boolean isProbing(DicomModel model, MediaSeriesGroup patient) {
      return probing.get();
    }

    @Override
    public void request(DicomModel model, MediaSeriesGroup patient, List<String> seriesUids) {
      requests.add(seriesUids);
    }

    @Override
    public void requestAll(DicomModel model, MediaSeriesGroup patient) {
      all.incrementAndGet();
    }

    final List<Predicate<String>> held = new CopyOnWriteArrayList<>();
    final List<Predicate<String>> others = new CopyOnWriteArrayList<>();

    @Override
    public void hold(DicomModel model, MediaSeriesGroup patient, Predicate<String> seriesUid) {
      held.add(seriesUid);
    }

    @Override
    public void requestOthers(
        DicomModel model, MediaSeriesGroup patient, Predicate<String> except) {
      others.add(except);
    }

    final List<Predicate<String>> released = new CopyOnWriteArrayList<>();

    @Override
    public void releaseRest(DicomModel model, MediaSeriesGroup patient, Predicate<String> except) {
      released.add(except);
    }
  }

  /** The library whose CT protocol names a download strategy and skips some display sets. */
  private static List<Candidate> ctLoading(String strategy, Set<Integer> skipped) {
    List<Candidate> candidates = new ArrayList<>();
    for (Candidate candidate : library()) {
      ProtocolJson.Document document = candidate.document();
      if ("weasis.ct".equals(document.id())) { // NON-NLS
        WeasisExtensions w = document.weasis();
        Map<Integer, WeasisExtensions.DisplaySet> sets = new HashMap<>(w.displaySets());
        for (Integer number : skipped) {
          WeasisExtensions.DisplaySet set = sets.get(number);
          WeasisExtensions.Loading skip = new WeasisExtensions.Loading(null, null, null, true);
          sets.put(
              number,
              set == null
                  ? new WeasisExtensions.DisplaySet(null, null, List.of(), skip)
                  : new WeasisExtensions.DisplaySet(
                      set.viewerType(),
                      set.display(),
                      set.cells(),
                      skip,
                      set.repeat(),
                      set.screen(),
                      set.derive(),
                      set.onlyWith(),
                      set.remaining(),
                      set.shared(),
                      set.dock()));
        }
        WeasisExtensions changed =
            new WeasisExtensions(
                w.imageSets(),
                sets,
                w.steps(),
                w.placement(),
                w.maskingProfile(),
                strategy == null ? null : new WeasisExtensions.Loading(strategy, null, null, null),
                w.uiProfile(),
                w.extra(),
                w.layouts(),
                w.automatic());
        document = new ProtocolJson.Document(document.id(), document.protocol(), changed);
      }
      candidates.add(new Candidate(document, candidate.origin(), candidate.enabled()));
    }
    return candidates;
  }

  private HangingPlan hangCt(List<Candidate> candidates, Asked asked) throws InterruptedException {
    MediaSeriesGroup patient = mock(MediaSeriesGroup.class);
    MediaSeriesGroup study = mock(MediaSeriesGroup.class);
    DicomSeries soft = ctSeries("5.1", "B30f"); // NON-NLS
    DicomSeries lung = ctSeries("5.2", "B70f"); // NON-NLS
    DicomModel model = model(patient, study, soft, lung);
    HangingOpener opener = opener(candidates, asked);
    opener.offer(patient, model, soft);
    opener.offer(patient, model, lung);
    await(() -> !hung.isEmpty());
    return hung.getFirst();
  }

  @Test
  void aProtocolThatKeepsToItsSeriesLeavesTheOthersUntilTheyAreOpened()
      throws InterruptedException {
    Asked asked = new Asked();
    HangingPlan plan = hangCt(ctLoading("PROTOCOL", Set.of()), asked); // NON-NLS
    List<String> shown = HangingOpener.seriesInReadingOrder(plan);
    assertAll(
        () -> assertEquals(List.of(shown), asked.requests),
        () -> assertEquals(1, asked.held.size()),
        () -> assertTrue(asked.held.getFirst().test("another series")), // NON-NLS
        () -> assertFalse(asked.held.getFirst().test(shown.getFirst())),
        () -> assertTrue(asked.others.isEmpty()),
        () -> assertTrue(asked.released.isEmpty(), "nothing follows"),
        () -> assertEquals(0, asked.all.get()));
  }

  @Test
  void aProtocolThatWantsEverySeriesBringsTheOthersBehindTheOnesItShows()
      throws InterruptedException {
    Asked asked = new Asked();
    HangingPlan plan = hangCt(ctLoading("protocol-then-rest", Set.of()), asked); // NON-NLS
    assertAll(
        () -> assertEquals(List.of(HangingOpener.seriesInReadingOrder(plan)), asked.requests),
        () -> assertEquals(1, asked.others.size()),
        () -> assertFalse(asked.others.getFirst().test("another series"), "none left out"));
  }

  @Test
  void aProtocolThatAsksForNothingAheadLeavesEverySeriesToItsDisplay() throws InterruptedException {
    Asked asked = new Asked();
    HangingPlan plan = hangCt(ctLoading("NONE", Set.of()), asked); // NON-NLS
    String first = HangingOpener.seriesInReadingOrder(plan).getFirst();
    assertAll(
        () -> assertEquals(List.of(List.of()), asked.requests),
        () -> assertTrue(asked.held.getFirst().test(first)),
        () -> assertTrue(asked.others.isEmpty()));
  }

  @Test
  void aSkippedDisplaySetLeavesItsSeriesForTheTimeItIsShown() throws InterruptedException {
    HangingPlan plain = hangCt(library(), new Asked());
    HangingPlan.CellPlan lung =
        plain.steps().stream()
            .flatMap(step -> step.cells().stream())
            .filter(cell -> "5.2".equals(cell.series())) // NON-NLS
            .findFirst()
            .orElseThrow();
    Set<Integer> showingLung = new HashSet<>();
    plain.steps().stream()
        .flatMap(step -> step.cells().stream())
        .filter(cell -> lung.series().equals(cell.series()))
        .forEach(cell -> showingLung.add(cell.displaySet()));
    hung.clear();

    Asked asked = new Asked();
    hangCt(ctLoading(null, showingLung), asked);
    assertAll(
        () -> assertEquals(1, asked.requests.size()),
        () -> assertFalse(asked.requests.getFirst().contains("5.2")), // NON-NLS
        () -> assertTrue(asked.requests.getFirst().contains("5.1")), // NON-NLS
        () -> assertEquals(1, asked.held.size()),
        () -> assertTrue(asked.held.getFirst().test("5.2")), // NON-NLS
        () -> assertFalse(asked.held.getFirst().test("5.1")), // NON-NLS
        () -> assertTrue(asked.others.isEmpty(), "the load decides for the other series"),
        () -> assertEquals(1, asked.released.size(), "the series that follow may start"),
        () -> assertTrue(asked.released.getFirst().test("5.2")), // NON-NLS
        () -> assertFalse(asked.released.getFirst().test("5.1"))); // NON-NLS
  }

  private HangingOpener opener(List<Candidate> candidates, HangingOpener.Downloads downloads) {
    return new HangingOpener(
        scheduler,
        () -> candidates,
        (plan, context, placement) -> {
          hung.add(plan);
          return HangingOpener.firstStepSeries(plan);
        },
        (patient, model, series) -> legacy.add(series),
        open::contains,
        open::add,
        30,
        300,
        (model, study) -> false,
        downloads);
  }

  @Test
  void theHangingWaitsForOneInstanceOfEverySeriesThenAsksForWhatItShows()
      throws InterruptedException {
    MediaSeriesGroup patient = mock(MediaSeriesGroup.class);
    MediaSeriesGroup study = mock(MediaSeriesGroup.class);
    DicomSeries soft = ctSeries("7.1", "B30f"); // NON-NLS
    DicomSeries lung = ctSeries("7.2", "B70f"); // NON-NLS
    DicomModel model = model(patient, study, soft, lung);
    Asked asked = new Asked();
    asked.probing.set(true);
    HangingOpener opener = opener(library(), asked);

    opener.offer(patient, model, soft);
    Thread.sleep(600); // twice the longest wait of a load that is not probed
    boolean hungWhileProbing = !hung.isEmpty();
    opener.offer(patient, model, lung);
    asked.probing.set(false);
    await(() -> !hung.isEmpty());

    assertAll(
        () -> assertFalse(hungWhileProbing, "a series still unknown may be the one a cell shows"),
        () -> assertEquals(1, hung.size()),
        () -> assertEquals(1, asked.requests.size(), "asked once, before the cells are filled"),
        () ->
            assertEquals(
                HangingOpener.seriesInReadingOrder(hung.getFirst()), asked.requests.getFirst()),
        () ->
            assertEquals(Set.of("7.1", "7.2"), new HashSet<>(asked.requests.getFirst())), // NON-NLS
        () -> assertEquals(0, asked.all.get(), "the protocol says which series matter"));
  }

  @Test
  void withoutAProtocolEverySeriesIsDownloaded() throws InterruptedException {
    MediaSeriesGroup patient = mock(MediaSeriesGroup.class);
    MediaSeriesGroup study = mock(MediaSeriesGroup.class);
    DicomSeries soft = ctSeries("8.1", "B30f"); // NON-NLS
    DicomModel model = model(patient, study, soft);
    Asked asked = new Asked();
    HangingOpener opener = opener(List.of(), asked);

    opener.offer(patient, model, soft);
    await(() -> !legacy.isEmpty());

    assertAll(
        () -> assertEquals(1, legacy.size()),
        () -> assertEquals(1, asked.all.get(), "nothing says which series the study shows"),
        () -> assertTrue(asked.requests.isEmpty()));
  }

  @Test
  void theSeriesOfAPlanAreReadStepAfterStepWithoutRepeat() throws InterruptedException {
    MediaSeriesGroup patient = mock(MediaSeriesGroup.class);
    MediaSeriesGroup study = mock(MediaSeriesGroup.class);
    DicomSeries soft = ctSeries("6.1", "B30f"); // NON-NLS
    DicomSeries lung = ctSeries("6.2", "B70f"); // NON-NLS
    DicomModel model = model(patient, study, soft, lung);
    HangingOpener opener = opener(library());

    opener.offer(patient, model, soft);
    opener.offer(patient, model, lung);
    await(() -> !hung.isEmpty());
    HangingPlan plan = hung.getFirst();
    List<String> order = HangingOpener.seriesInReadingOrder(plan);

    List<String> firstStep =
        plan.steps().getFirst().cells().stream()
            .map(HangingPlan.CellPlan::series)
            .filter(java.util.Objects::nonNull)
            .distinct()
            .toList();
    assertAll(
        () -> assertEquals(order.size(), new HashSet<>(order).size(), "each series once"),
        () -> assertEquals(firstStep, order.subList(0, firstStep.size()), "the first step first"));
  }

  @Test
  void aHungStudyTellsItsProtocolToTheSearchForPriors() throws InterruptedException {
    MediaSeriesGroup patient = mock(MediaSeriesGroup.class);
    MediaSeriesGroup study = mock(MediaSeriesGroup.class);
    DicomSeries soft = ctSeries("5.1", "B30f"); // NON-NLS
    DicomModel model = model(patient, study, soft);
    List<String> looked = new CopyOnWriteArrayList<>();
    HangingOpener opener =
        opener(library())
            .withPriors((m, p, s, document) -> looked.add(s == study ? document.id() : "?"));

    opener.offer(patient, model, soft);
    await(() -> !looked.isEmpty());
    opener.offer(patient, model, soft); // a later arrival hangs nothing new
    Thread.sleep(150);

    assertEquals(List.of("weasis.ct"), looked, "once, with the protocol that hung"); // NON-NLS
  }

  @Test
  void finishingHangsTheWaitingStudiesAtOnce() throws InterruptedException {
    MediaSeriesGroup patient = mock(MediaSeriesGroup.class);
    MediaSeriesGroup study = mock(MediaSeriesGroup.class);
    DicomSeries soft = ctSeries("5.1", "B30f"); // NON-NLS
    DicomModel model = model(patient, study, soft);
    HangingOpener opener =
        new HangingOpener(
            scheduler,
            HangingOpenerTest::library,
            (plan, context, placement) -> {
              hung.add(plan);
              return HangingOpener.firstStepSeries(plan);
            },
            (p, m, s) -> legacy.add(s),
            open::contains,
            open::add,
            60_000,
            60_000);
    opener.offer(patient, model, soft);
    opener.finish();
    await(() -> !hung.isEmpty());
    assertEquals(1, hung.size(), "finish hangs without waiting for the quiet period");
  }
}
