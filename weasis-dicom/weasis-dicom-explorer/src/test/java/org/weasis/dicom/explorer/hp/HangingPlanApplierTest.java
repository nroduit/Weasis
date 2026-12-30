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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.json.JsonObject;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.weasis.core.api.explorer.model.DataExplorerModel;
import org.weasis.core.api.media.data.MediaElement;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.core.ui.editor.DerivedSeriesProvider;
import org.weasis.core.ui.editor.SeriesResolver;
import org.weasis.core.ui.editor.SeriesViewerFactory;
import org.weasis.core.ui.editor.ViewerPlacement;
import org.weasis.core.ui.editor.image.HangingLayout;
import org.weasis.core.ui.editor.image.Justification;
import org.weasis.core.ui.editor.image.ViewState;
import org.weasis.core.ui.editor.image.ViewerPlugin;
import org.weasis.dicom.codec.hp.HangingPlan;
import org.weasis.dicom.codec.hp.HangingPlan.CellPlan;
import org.weasis.dicom.codec.hp.HangingPlan.Match;
import org.weasis.dicom.codec.hp.HangingPlan.Step;
import org.weasis.dicom.codec.hp.WeasisExtensions.ViewerType;
import org.weasis.dicom.explorer.hp.HangingPlanApplier.Applied;

class HangingPlanApplierTest {

  private static final String SOFT = "1.2.3.1"; // NON-NLS
  private static final String LUNG = "1.2.3.2"; // NON-NLS
  private static final String VOLUME = "1.2.3.3"; // NON-NLS

  private final List<ViewerPlugin<?>> shown = new ArrayList<>();
  private final List<ViewerPlugin<?>> open = new ArrayList<>();

  private static CellPlan cell(int position, String series, ViewerType type, Match match) {
    return new CellPlan(
        position,
        position + 1,
        "cell " + position,
        1,
        series,
        match,
        1,
        type,
        List.of(),
        List.of());
  }

  /** Two 2D cells, one MPR cell and one empty 2D cell, in one step. */
  private static HangingPlan plan() {
    HangingLayout layout =
        HangingLayout.builder()
            .grid("2x2") // NON-NLS
            .synch("stack") // NON-NLS
            .select(2)
            .series(0, SOFT)
            .series(1, LUNG)
            .series(2, VOLUME)
            .series(3, null)
            .build();
    List<CellPlan> cells =
        List.of(
            cell(0, SOFT, ViewerType.VIEWER_2D, Match.EXACT),
            cell(1, LUNG, ViewerType.VIEWER_2D, Match.PREFERRED),
            cell(2, VOLUME, ViewerType.MPR, Match.EXACT),
            cell(3, null, ViewerType.VIEWER_2D, Match.EMPTY));
    return new HangingPlan(
        "ct-chest",
        "CT chest",
        "MANUFACTURER",
        3,
        List.of(), // NON-NLS
        List.of(new Step(1, "reading", layout, cells)), // NON-NLS
        List.of());
  }

  private HangingPlanApplier applier(SeriesViewerFactory... factories) {
    return new HangingPlanApplier(
        () -> List.of(factories), () -> List.copyOf(open), (p, o) -> shown.add(p));
  }

  @SuppressWarnings("unchecked")
  private static SeriesViewerFactory factory(String type, ViewerPlugin<?> plugin) {
    SeriesViewerFactory factory = mock(SeriesViewerFactory.class);
    when(factory.getViewerTypeId()).thenReturn(type);
    doReturn(plugin).when(factory).createSeriesViewer(any(), any());
    return factory;
  }

  @SuppressWarnings("unchecked")
  private static ViewerPlugin<MediaElement> viewer(String id, boolean takesState) {
    ViewerPlugin<MediaElement> plugin = mock(ViewerPlugin.class);
    when(plugin.viewId()).thenReturn(id);
    when(plugin.restoreState(any(), any())).thenReturn(takesState);
    return plugin;
  }

  @SuppressWarnings("unchecked")
  private static DataExplorerModel model() {
    DataExplorerModel model = mock(DataExplorerModel.class);
    when(model.findSeries(any())).thenReturn(Optional.empty());
    for (String uid : List.of(SOFT, LUNG, VOLUME)) {
      MediaSeries<MediaElement> series = mock(MediaSeries.class);
      when(model.findSeries(uid)).thenReturn(Optional.of(series));
    }
    return model;
  }

  @Test
  void theTwoDCellsGoToOneViewerAndTheMprCellToItsOwn() {
    ViewerPlugin<MediaElement> twoD = viewer("v-2d", true); // NON-NLS
    ViewerPlugin<MediaElement> mpr = viewer("v-mpr", true); // NON-NLS
    MediaSeriesGroup patient = mock(MediaSeriesGroup.class);
    DataExplorerModel model = model();

    Applied applied =
        applier(factory("2d", twoD), factory("mpr", mpr)) // NON-NLS
            .apply(plan(), 0, model, patient, ViewerPlacement.reuseViewer());

    ArgumentCaptor<JsonObject> state = ArgumentCaptor.forClass(JsonObject.class);
    ArgumentCaptor<SeriesResolver> resolver = ArgumentCaptor.forClass(SeriesResolver.class);
    verify(twoD).restoreState(state.capture(), resolver.capture());
    HangingLayout layout = HangingLayout.fromJson(state.getValue());
    ArgumentCaptor<JsonObject> mprState = ArgumentCaptor.forClass(JsonObject.class);
    verify(mpr).restoreState(mprState.capture(), any());
    JsonObject json = applied.toJson();
    assertAll(
        () -> assertEquals(List.of(twoD, mpr), applied.viewers()),
        () -> assertEquals(List.of(twoD, mpr), shown, "both viewers are docked"),
        () -> assertEquals("1x3", layout.grid(), "the 2D grid holds the three 2D cells"),
        () -> assertEquals(3, layout.cells().size()),
        () -> assertEquals(Optional.of(SOFT), layout.cells().get(0).seriesId()),
        () -> assertEquals(Optional.of(LUNG), layout.cells().get(1).seriesId()),
        () -> assertEquals(Optional.empty(), layout.cells().get(2).seriesId()),
        () -> assertEquals(2, layout.selected(), "the selection follows its cell"),
        () -> assertEquals("stack", layout.synch()), // NON-NLS
        () -> assertEquals(VOLUME, mprState.getValue().getJsonArray("series").getString(0)),
        () -> assertTrue(resolver.getValue().resolve(SOFT).isPresent()),
        () -> assertEquals("v-2d", json.getString("window")), // NON-NLS
        () -> assertEquals(4, json.getJsonArray("displaySets").size()), // NON-NLS
        () ->
            assertEquals(
                "v-mpr", json.getJsonArray("displaySets").getJsonObject(2).getString("viewId")),
        () -> assertEquals(1, json.getJsonArray("unmatched").size(), "the empty cell"), // NON-NLS
        () -> assertEquals(0, json.getJsonArray("warnings").size()), // NON-NLS
        () -> assertSame(applied, HangingPlanApplier.activeOn(twoD).orElseThrow()),
        () -> assertSame(applied, HangingPlanApplier.activeOn(mpr).orElseThrow()));
    verify(twoD).setGroupID(patient);

    // the MPR viewer is closed: its hanging, which names every viewer and the patient, goes
    HangingPlanApplier.forgetClosed(List.of(twoD));
    assertAll(
        () -> assertTrue(HangingPlanApplier.activeOn(mpr).isEmpty()),
        () -> assertSame(applied, HangingPlanApplier.activeOn(twoD).orElseThrow()));
    HangingPlanApplier.forget(twoD);
    assertTrue(HangingPlanApplier.activeOn(twoD).isEmpty());
  }

  @Test
  void aViewerOfTheSamePatientIsReHungInsteadOfOpened() {
    ViewerPlugin<MediaElement> existing = viewer("v-old", true); // NON-NLS
    MediaSeriesGroup patient = mock(MediaSeriesGroup.class);
    doReturn(patient).when(existing).getGroupID();
    when(existing.typeId()).thenReturn("2d"); // NON-NLS
    open.add(existing);
    SeriesViewerFactory factory = factory("2d", viewer("v-new", true)); // NON-NLS

    Applied reused =
        applier(factory).apply(plan(), 0, model(), patient, ViewerPlacement.reuseViewer());
    Applied fresh = applier(factory).apply(plan(), 0, model(), patient, ViewerPlacement.newTab());

    assertAll(
        () -> assertEquals("v-old", reused.viewers().getFirst().viewId()), // NON-NLS
        () -> assertEquals("v-new", fresh.viewers().getFirst().viewId()), // NON-NLS
        () -> assertEquals(1, shown.size(), "only the new viewer is docked"),
        () ->
            assertTrue(
                reused.warnings().stream().anyMatch(w -> w.contains("mpr")), // NON-NLS
                "no MPR factory: " + reused.warnings()));
    verify(existing).setSelectedAndGetFocus();
    verify(existing).restoreState(any(), any());
  }

  @Test
  void aViewerThatRefusesItsSeriesIsClosedAndReported() {
    ViewerPlugin<MediaElement> mpr = viewer("v-mpr", false); // NON-NLS
    Applied applied =
        applier(factory("2d", viewer("v-2d", true)), factory("mpr", mpr)) // NON-NLS
            .apply(plan(), 0, model(), null, ViewerPlacement.newTab());

    verify(mpr).close();
    assertAll(
        () -> assertEquals(1, applied.viewers().size()),
        () -> assertTrue(applied.warnings().getFirst().contains(VOLUME)),
        () ->
            assertTrue(
                applied.placed().stream()
                    .filter(p -> p.cell().cell() == 2)
                    .allMatch(p -> p.viewer() == null)));
  }

  @Test
  void aMissingStepOrViewerTypeIsAWarningOrAnError() {
    HangingPlan plan = plan();
    HangingPlanApplier none = applier();
    HangingPlan waveform =
        new HangingPlan(
            "ecg",
            null,
            null,
            1,
            List.of(), // NON-NLS
            List.of(
                new Step(
                    1,
                    null,
                    HangingLayout.builder().grid("1x1").series(0, SOFT).build(), // NON-NLS
                    List.of(cell(0, SOFT, ViewerType.WAVEFORM, Match.EXACT)))),
            List.of());
    Applied applied = none.apply(waveform, 0, model(), null, ViewerPlacement.newTab());
    assertAll(
        () ->
            assertThrows(
                IllegalArgumentException.class,
                () -> none.apply(plan, 1, model(), null, ViewerPlacement.newTab())),
        () -> assertTrue(applied.viewers().isEmpty()),
        () -> assertEquals(1, applied.warnings().size()),
        () -> assertTrue(applied.warnings().getFirst().contains("waveform"))); // NON-NLS
  }

  /** A pane of a mammography step, held against the edge it shares with the other breast. */
  private static HangingLayout.Cell against(int position, String series, String side) {
    ViewState plain =
        new ViewState(
            new ViewState.ViewData(series, 0, null, null), ViewState.ViewPresentation.DEFAULT);
    ViewState pane =
        ViewState.fromJson(
            JsonUtil.createObjectBuilder(plain.toJson())
                .add(
                    "view",
                    JsonUtil.createObjectBuilder(plain.toJson().getJsonObject("view"))
                        .add("justify", Justification.of(side, null).toJson()))
                .build());
    return new HangingLayout.Cell(position, null, List.of(pane));
  }

  @Test
  void twoCellsAreStackedForAPortraitScreenUnlessTheyFaceEachOther() {
    HangingLayout two = HangingLayout.builder().grid("1x2").series(0, SOFT).series(1, LUNG).build();
    HangingLayout three = HangingLayout.builder().grid("1x3").series(0, SOFT).build();
    HangingLayout breasts =
        HangingLayout.builder()
            .grid("1x2")
            .cell(against(0, SOFT, "right"))
            .cell(against(1, LUNG, "left"))
            .build();
    assertAll(
        () -> assertEquals("2x1", HangingPlanApplier.stacked(two).grid()),
        () -> assertEquals(two.cells(), HangingPlanApplier.stacked(two).cells()),
        () -> assertSame(three, HangingPlanApplier.stacked(three)),
        () -> assertSame(breasts, HangingPlanApplier.stacked(breasts)));
  }

  @Test
  void theLayoutOfAStepKeepsTheTilingOfItsCells() {
    HangingLayout full =
        HangingLayout.builder()
            .grid("1x3") // NON-NLS
            .series(0, SOFT)
            .tiled(1, new HangingLayout.Tiling(2, 2))
            .series(1, LUNG)
            .series(2, VOLUME)
            .select(3)
            .build();
    Step step =
        new Step(
            1,
            null,
            full,
            List.of(
                cell(0, SOFT, ViewerType.VIEWER_2D, Match.EXACT),
                cell(1, LUNG, ViewerType.VIEWER_2D, Match.EXACT),
                cell(2, VOLUME, ViewerType.VOLUME_3D, Match.EXACT)));
    HangingLayout reduced =
        HangingPlanApplier.layoutOf(step, List.of(step.cells().get(0), step.cells().get(1)));
    assertAll(
        () -> assertEquals("1x2", reduced.grid()), // NON-NLS
        () -> assertEquals(new HangingLayout.Tiling(2, 2), reduced.cells().get(1).tiling()),
        () -> assertEquals(1, reduced.selected(), "the selected cell left: the first is selected"),
        () -> assertSame(full, HangingPlanApplier.layoutOf(step, step.cells())));
  }

  @Test
  void aDisplaySetOnAnotherScreenGetsItsOwnViewerOrFoldsIntoATab() {
    ViewerPlugin<MediaElement> first = viewer("v-1", true); // NON-NLS
    ViewerPlugin<MediaElement> second = viewer("v-2", true); // NON-NLS
    MediaSeriesGroup patient = mock(MediaSeriesGroup.class);
    DataExplorerModel model = model();
    jakarta.json.JsonObject extensions =
        jakarta.json.Json.createObjectBuilder()
            .add(
                "displaySets", // NON-NLS
                jakarta.json.Json.createObjectBuilder()
                    .add("2", jakarta.json.Json.createObjectBuilder().add("screen", "viewer-2")))
            .build();
    org.weasis.dicom.codec.hp.ProtocolJson.Document document =
        new org.weasis.dicom.codec.hp.ProtocolJson.Document(
            "ct-chest", // NON-NLS
            new org.weasis.dicom.hp.HangingProtocol(),
            org.weasis.dicom.codec.hp.WeasisExtensions.fromJson(extensions));
    HangingPlanApplier.Context context =
        new HangingPlanApplier.Context(
            model,
            patient,
            null,
            List.of(
                new org.weasis.dicom.codec.hp.HangingEngine.Candidate(
                    document, org.weasis.core.api.util.LayeredEntries.Origin.USER, true)),
            List.of());
    HangingLayout layout =
        HangingLayout.builder().grid("1x2").series(0, SOFT).series(1, LUNG).build(); // NON-NLS
    HangingPlan plan =
        new HangingPlan(
            "ct-chest", // NON-NLS
            "CT chest", // NON-NLS
            "USER", // NON-NLS
            1,
            List.of(),
            List.of(
                new Step(
                    1,
                    "reading", // NON-NLS
                    layout,
                    List.of(
                        cell(0, SOFT, ViewerType.VIEWER_2D, Match.EXACT),
                        cell(1, LUNG, ViewerType.VIEWER_2D, Match.EXACT)))),
            List.of());
    SeriesViewerFactory factory = mock(SeriesViewerFactory.class);
    when(factory.getViewerTypeId()).thenReturn("2d"); // NON-NLS
    doReturn(first, second).when(factory).createSeriesViewer(any(), any());

    // no monitor for viewer-2: the second display set folds into a tab, with a warning
    Applied folded =
        applier(factory)
            .withMonitors(role -> false)
            .apply(plan, 0, context, ViewerPlacement.reuseViewer(), null);
    assertAll(
        () -> assertEquals(2, folded.viewers().size(), "one viewer per screen"),
        () -> assertEquals(1, folded.warnings().size(), folded.warnings().toString()),
        () -> assertTrue(folded.warnings().getFirst().contains("viewer-2")),
        () -> assertTrue(folded.warnings().getFirst().contains("tab")));
    assertEquals(java.util.Map.of(2, "viewer-2"), HangingPlanApplier.screensOf(context, plan));

    // an explicit screen for the whole step wins over the display sets' screens
    shown.clear();
    open.clear();
    doReturn(viewer("v-3", true)).when(factory).createSeriesViewer(any(), any()); // NON-NLS
    Applied whole =
        applier(factory)
            .withMonitors(role -> false)
            .apply(
                plan,
                0,
                context,
                ViewerPlacement.external(
                    org.weasis.core.ui.editor.ExternalDisplay.atBounds(
                        new java.awt.Rectangle(0, 0, 10, 10))),
                null);
    assertAll(
        () -> assertEquals(1, whole.viewers().size()),
        () -> assertTrue(whole.warnings().isEmpty(), whole.warnings().toString()));
  }

  private static HangingPlan twoCells(String protocol) {
    return new HangingPlan(
        protocol,
        "CT chest", // NON-NLS
        "USER", // NON-NLS
        1,
        List.of(),
        List.of(
            new Step(
                1,
                "reading", // NON-NLS
                HangingLayout.builder().grid("1x2").series(0, SOFT).series(1, LUNG).build(),
                List.of(
                    cell(0, SOFT, ViewerType.VIEWER_2D, Match.EXACT),
                    cell(1, LUNG, ViewerType.VIEWER_2D, Match.EXACT)))),
        List.of());
  }

  private static String seriesOf(jakarta.json.JsonObject state) {
    return HangingLayout.fromJson(state).cells().getFirst().seriesId().orElse(null);
  }

  @Test
  void aHangingWithAScreenRoleIsHungAgainInTheSameViewers() {
    MediaSeriesGroup patient = mock(MediaSeriesGroup.class);
    ViewerPlugin<MediaElement> first = viewer("v-1", true); // NON-NLS
    ViewerPlugin<MediaElement> second = viewer("v-2", true); // NON-NLS
    ViewerPlugin<MediaElement> third = viewer("v-3", true); // NON-NLS
    for (ViewerPlugin<MediaElement> v : List.of(first, second, third)) {
      when(v.typeId()).thenReturn("2d"); // NON-NLS
      when(v.getGroupID()).thenReturn(patient);
    }
    org.weasis.dicom.codec.hp.ProtocolJson.Document document =
        new org.weasis.dicom.codec.hp.ProtocolJson.Document(
            "ct-chest", // NON-NLS
            new org.weasis.dicom.hp.HangingProtocol(),
            org.weasis.dicom.codec.hp.WeasisExtensions.fromJson(
                jakarta.json.Json.createObjectBuilder()
                    .add(
                        "displaySets", // NON-NLS
                        jakarta.json.Json.createObjectBuilder()
                            .add(
                                "2",
                                jakarta.json.Json.createObjectBuilder()
                                    .add("screen", "viewer-2"))) // NON-NLS
                    .build()));
    HangingPlanApplier.Context context =
        new HangingPlanApplier.Context(
            model(),
            patient,
            null,
            List.of(
                new org.weasis.dicom.codec.hp.HangingEngine.Candidate(
                    document, org.weasis.core.api.util.LayeredEntries.Origin.USER, true)),
            List.of());
    SeriesViewerFactory factory = mock(SeriesViewerFactory.class);
    when(factory.getViewerTypeId()).thenReturn("2d"); // NON-NLS
    doReturn(first, second, third).when(factory).createSeriesViewer(any(), any());
    HangingPlanApplier applier = applier(factory).withMonitors(role -> false);

    Applied once =
        applier.apply(twoCells("ct-chest"), 0, context, ViewerPlacement.reuseViewer(), null);
    open.addAll(once.viewers()); // the role container is the last one opened
    Applied again =
        applier.apply(twoCells("ct-chest"), 0, context, ViewerPlacement.reuseViewer(), null);
    org.mockito.ArgumentCaptor<jakarta.json.JsonObject> onFirst =
        org.mockito.ArgumentCaptor.forClass(jakarta.json.JsonObject.class);
    org.mockito.ArgumentCaptor<jakarta.json.JsonObject> onSecond =
        org.mockito.ArgumentCaptor.forClass(jakarta.json.JsonObject.class);
    org.mockito.Mockito.verify(first, org.mockito.Mockito.times(2))
        .restoreState(onFirst.capture(), any());
    org.mockito.Mockito.verify(second, org.mockito.Mockito.times(2))
        .restoreState(onSecond.capture(), any());
    assertAll(
        () -> assertEquals(List.of(first, second), once.viewers()),
        () -> assertEquals(List.of(first, second), again.viewers(), "no viewer more"),
        () -> assertEquals(first, again.container().orElseThrow()),
        () ->
            assertEquals(
                SOFT,
                seriesOf(onFirst.getAllValues().getLast()),
                "the cell of the step stays in the viewer of the step"),
        () -> assertEquals(LUNG, seriesOf(onSecond.getAllValues().getLast())),
        () ->
            org.mockito.Mockito.verify(third, org.mockito.Mockito.never())
                .restoreState(any(), any()),
        () -> org.mockito.Mockito.verify(second, org.mockito.Mockito.never()).close());

    // a hanging that names no screen takes the viewer of the step and closes the other one
    Applied plain =
        applier.apply(
            twoCells("other"), 0, context, ViewerPlacement.reuseViewer(), null); // NON-NLS
    assertAll(
        () -> assertEquals(List.of(first), plain.viewers()),
        () -> org.mockito.Mockito.verify(second).close());
  }

  /** Two screens side by side: one cell on the left one, two cells one above the other beside. */
  private static org.weasis.dicom.hp.HangingProtocol twoScreens() {
    org.weasis.dicom.hp.HangingProtocol protocol = new org.weasis.dicom.hp.HangingProtocol();
    for (double[] place : List.of(new double[] {0, 1, 0.5, 0}, new double[] {0.5, 1, 1, 0})) {
      org.weasis.dicom.hp.HPScreenDefinition screen = new org.weasis.dicom.hp.HPScreenDefinition();
      screen.setDisplayEnvironmentSpatialPosition(place);
      protocol.addNominalScreenDefinition(screen);
    }
    List<double[]> boxes =
        List.of(
            new double[] {0, 1, 0.5, 0},
            new double[] {0.5, 1, 1, 0.5},
            new double[] {0.5, 0.5, 1, 0});
    for (int i = 0; i < boxes.size(); i++) {
      org.weasis.dicom.hp.HPDisplaySet displaySet = new org.weasis.dicom.hp.HPDisplaySet();
      displaySet.setDisplaySetNumber(i + 1);
      displaySet.setDisplaySetPresentationGroup(1);
      org.weasis.dicom.hp.HPImageBox box = new org.weasis.dicom.hp.HPImageBox();
      box.setImageBoxNumber(1);
      box.setDisplayEnvironmentSpatialPosition(boxes.get(i));
      displaySet.addImageBox(box);
      protocol.addDisplaySet(displaySet);
    }
    return protocol;
  }

  @Test
  void theCellsOfASecondNominalScreenAreHungOnItInTheGridOfTheirImageBoxes() {
    ViewerPlugin<MediaElement> first = viewer("v-1", true); // NON-NLS
    ViewerPlugin<MediaElement> second = viewer("v-2", true); // NON-NLS
    org.weasis.dicom.codec.hp.ProtocolJson.Document document =
        new org.weasis.dicom.codec.hp.ProtocolJson.Document(
            "two-screens", // NON-NLS
            twoScreens(),
            org.weasis.dicom.codec.hp.WeasisExtensions.fromJson(
                jakarta.json.JsonValue.EMPTY_JSON_OBJECT));
    HangingPlanApplier.Context context =
        new HangingPlanApplier.Context(
            model(),
            mock(MediaSeriesGroup.class),
            null,
            List.of(
                new org.weasis.dicom.codec.hp.HangingEngine.Candidate(
                    document, org.weasis.core.api.util.LayeredEntries.Origin.USER, true)),
            List.of());
    HangingLayout layout =
        HangingLayout.builder()
            .grid("2x2_m1.1-2x1") // NON-NLS
            .series(0, SOFT)
            .series(1, LUNG)
            .series(2, SOFT)
            .build();
    HangingPlan plan =
        new HangingPlan(
            "two-screens", // NON-NLS
            "Two screens", // NON-NLS
            "USER", // NON-NLS
            1,
            List.of(),
            List.of(
                new Step(
                    1,
                    "reading", // NON-NLS
                    layout,
                    List.of(
                        cell(0, SOFT, ViewerType.VIEWER_2D, Match.EXACT),
                        cell(1, LUNG, ViewerType.VIEWER_2D, Match.EXACT),
                        cell(2, SOFT, ViewerType.VIEWER_2D, Match.EXACT)))),
            List.of());
    SeriesViewerFactory factory = mock(SeriesViewerFactory.class);
    when(factory.getViewerTypeId()).thenReturn("2d"); // NON-NLS
    doReturn(first, second).when(factory).createSeriesViewer(any(), any());

    Applied split =
        applier(factory)
            .withMonitors(role -> true)
            .withDisplayOfRole(
                role ->
                    org.weasis.core.ui.editor.ExternalDisplay.atBounds(
                        new java.awt.Rectangle(0, 0, 10, 10)))
            .apply(plan, 0, context, ViewerPlacement.reuseViewer(), null);
    org.mockito.ArgumentCaptor<jakarta.json.JsonObject> onFirst =
        org.mockito.ArgumentCaptor.forClass(jakarta.json.JsonObject.class);
    org.mockito.ArgumentCaptor<jakarta.json.JsonObject> onSecond =
        org.mockito.ArgumentCaptor.forClass(jakarta.json.JsonObject.class);
    org.mockito.Mockito.verify(first).restoreState(onFirst.capture(), any());
    org.mockito.Mockito.verify(second).restoreState(onSecond.capture(), any());
    assertAll(
        () -> assertEquals(2, split.viewers().size(), "one viewer per screen"),
        () -> assertTrue(split.warnings().isEmpty(), split.warnings().toString()),
        () -> assertEquals("1x1", HangingLayout.fromJson(onFirst.getValue()).grid()), // NON-NLS
        () ->
            assertEquals(
                "2x1", // NON-NLS
                HangingLayout.fromJson(onSecond.getValue()).grid(),
                "one above the other, as the image boxes of that screen say"));

    // a workstation with one screen: the step stays in one window, in the grid of the plan
    shown.clear();
    open.clear();
    ViewerPlugin<MediaElement> only = viewer("v-3", true); // NON-NLS
    doReturn(only).when(factory).createSeriesViewer(any(), any());
    Applied folded =
        applier(factory)
            .withMonitors(role -> false)
            .apply(plan, 0, context, ViewerPlacement.reuseViewer(), null);
    org.mockito.ArgumentCaptor<jakarta.json.JsonObject> onOnly =
        org.mockito.ArgumentCaptor.forClass(jakarta.json.JsonObject.class);
    org.mockito.Mockito.verify(only).restoreState(onOnly.capture(), any());
    assertAll(
        () -> assertEquals(1, folded.viewers().size()),
        () -> assertTrue(folded.warnings().isEmpty(), folded.warnings().toString()),
        () ->
            assertEquals(
                "2x2_m1.1-2x1", HangingLayout.fromJson(onOnly.getValue()).grid())); // NON-NLS
  }

  /** The context of {@link #plan()} whose MPR display set (number 3) asks for a dock. */
  private static HangingPlanApplier.Context docked(
      DataExplorerModel model, MediaSeriesGroup patient, String dock) {
    jakarta.json.JsonObject extensions =
        jakarta.json.Json.createObjectBuilder()
            .add(
                "displaySets", // NON-NLS
                jakarta.json.Json.createObjectBuilder()
                    .add("3", jakarta.json.Json.createObjectBuilder().add("dock", dock))) // NON-NLS
            .build();
    org.weasis.dicom.codec.hp.ProtocolJson.Document document =
        new org.weasis.dicom.codec.hp.ProtocolJson.Document(
            "ct-chest", // NON-NLS
            new org.weasis.dicom.hp.HangingProtocol(),
            org.weasis.dicom.codec.hp.WeasisExtensions.fromJson(extensions));
    return new HangingPlanApplier.Context(
        model,
        patient,
        null,
        List.of(
            new org.weasis.dicom.codec.hp.HangingEngine.Candidate(
                document, org.weasis.core.api.util.LayeredEntries.Origin.USER, true)),
        List.of());
  }

  @Test
  void theMprViewerDocksWhereItsDisplaySetSays() {
    MediaSeriesGroup patient = mock(MediaSeriesGroup.class);
    DataExplorerModel model = model();
    java.util.Map<ViewerPlugin<?>, ViewerPlacement> docked = new java.util.HashMap<>();
    java.util.function.BiFunction<String, ViewerPlugin<?>[], HangingPlanApplier> applier =
        (dock, pair) ->
            new HangingPlanApplier(
                () -> List.of(factory("2d", pair[0]), factory("mpr", pair[1])), // NON-NLS
                () -> List.copyOf(open),
                (p, o) -> docked.put(p, o.placement()));

    // a split on the right of the 2D viewer, which keeps the selection
    ViewerPlugin<?>[] right = {viewer("v-2d", true), viewer("v-mpr", true)}; // NON-NLS
    Applied split =
        applier
            .apply("right", right)
            .apply(plan(), 0, docked(model, patient, "right"), ViewerPlacement.newTab(), null);
    assertAll(
        () -> assertTrue(split.warnings().isEmpty(), split.warnings().toString()),
        () ->
            assertEquals(
                ViewerPlacement.split(
                    org.weasis.core.ui.editor.SplitLayout.of(
                        org.weasis.core.ui.editor.SplitPosition.RIGHT)),
                docked.get(right[1])));
    verify(right[0], org.mockito.Mockito.times(2)).setSelectedAndGetFocus();

    // a window on another screen, or a tab with a warning when there is none
    ViewerPlugin<?>[] window = {viewer("v-2d", true), viewer("v-mpr", true)}; // NON-NLS
    org.weasis.core.ui.editor.ExternalDisplay other =
        org.weasis.core.ui.editor.ExternalDisplay.atBounds(new java.awt.Rectangle(0, 0, 10, 10));
    Applied external =
        applier
            .apply("window", window)
            .withOtherScreen(() -> other)
            .apply(plan(), 0, docked(model, patient, "window"), ViewerPlacement.newTab(), null);
    assertAll(
        () -> assertTrue(external.warnings().isEmpty(), external.warnings().toString()),
        () -> assertEquals(ViewerPlacement.external(other), docked.get(window[1])));

    ViewerPlugin<?>[] single = {viewer("v-2d", true), viewer("v-mpr", true)}; // NON-NLS
    Applied folded =
        applier
            .apply("window", single)
            .withOtherScreen(() -> null)
            .apply(plan(), 0, docked(model, patient, "window"), ViewerPlacement.newTab(), null);
    assertAll(
        () -> assertEquals(1, folded.warnings().size(), folded.warnings().toString()),
        () -> assertTrue(folded.warnings().getFirst().contains("tab")), // NON-NLS
        () -> assertEquals(ViewerPlacement.newTab(), docked.get(single[1])));
  }

  @Test
  void hangingAgainKeepsTheMprViewerOfTheSameSeriesAndClosesTheOthers() {
    ViewerPlugin<MediaElement> twoD = viewer("v-2d", true); // NON-NLS
    ViewerPlugin<MediaElement> mpr = viewer("v-mpr", true); // NON-NLS
    MediaSeriesGroup patient = mock(MediaSeriesGroup.class);
    doReturn(patient).when(twoD).getGroupID();
    when(twoD.typeId()).thenReturn("2d"); // NON-NLS
    DataExplorerModel model = model();
    SeriesViewerFactory mprFactory = factory("mpr", mpr); // NON-NLS
    HangingPlanApplier applier =
        new HangingPlanApplier(
            () -> List.of(factory("2d", twoD), mprFactory), // NON-NLS
            () -> List.copyOf(open),
            (p, o) -> open.add(p));

    Applied first = applier.apply(plan(), 0, model, patient, ViewerPlacement.reuseViewer());
    Applied again = applier.apply(plan(), 0, model, patient, ViewerPlacement.reuseViewer());

    assertAll(
        () -> assertEquals(List.of(twoD, mpr), first.viewers()),
        () -> assertEquals(List.of(twoD, mpr), again.viewers()));
    verify(mprFactory, org.mockito.Mockito.times(1)).createSeriesViewer(any(), any());
    verify(mpr, org.mockito.Mockito.never()).close();

    // a step without the MPR cell closes the viewer the previous hanging made
    HangingLayout layout = HangingLayout.builder().grid("1x1").series(0, SOFT).build(); // NON-NLS
    HangingPlan flat =
        new HangingPlan(
            "ct-chest", // NON-NLS
            "CT chest", // NON-NLS
            "MANUFACTURER", // NON-NLS
            3,
            List.of(),
            List.of(
                new Step(
                    1,
                    "reading", // NON-NLS
                    layout,
                    List.of(cell(0, SOFT, ViewerType.VIEWER_2D, Match.EXACT)))),
            List.of());
    Applied without = applier.apply(flat, 0, model, patient, ViewerPlacement.reuseViewer());

    assertEquals(List.of(twoD), without.viewers());
    verify(mpr).close();
  }

  @Test
  void aPriorIsSynchronizedWithTheCurrentPaneOfItsLinkGroup() {
    List<String> studies = java.util.Arrays.asList("cur", "cur", "prior", "prior"); // NON-NLS
    List<String> frames = java.util.Arrays.asList("f1", "f1", "f2", "f2"); // NON-NLS
    List<int[]> pairs =
        HangingPlanApplier.manualSynchPairs(
            studies,
            frames,
            java.util.Arrays.asList("group-1", "group-2", "group-2", "alone-4"), // NON-NLS
            "cur"); // NON-NLS
    assertAll(
        () -> assertEquals(1, pairs.size(), "the prior alone has no pane to follow"),
        () -> assertEquals(2, pairs.getFirst()[0]),
        () -> assertEquals(1, pairs.getFirst()[1], "the current pane of the same group"));
  }

  @Test
  void thePriorsOfAnotherFrameOfReferenceAreSynchronizedManuallyWithTheCurrentStudy() {
    List<String> studies = java.util.Arrays.asList("cur", "cur", "prior", "prior", null); // NON-NLS
    List<String> frames = java.util.Arrays.asList("f1", "f1", "f1", "f2", null); // NON-NLS
    List<int[]> pairs = HangingPlanApplier.manualSynchPairs(studies, frames, "cur"); // NON-NLS
    assertAll(
        () -> assertEquals(1, pairs.size(), "the prior of the same frame scrolls by itself"),
        () -> assertEquals(3, pairs.getFirst()[0]),
        () -> assertEquals(0, pairs.getFirst()[1]),
        () ->
            assertTrue(
                HangingPlanApplier.manualSynchPairs(studies, frames, "none").isEmpty(), // NON-NLS
                "no current pane"),
        () ->
            assertEquals(
                2,
                HangingPlanApplier.manualSynchPairs(
                        studies,
                        java.util.Arrays.asList(null, null, "f1", "f2", null),
                        "cur") // NON-NLS
                    .size(),
                "a current pane without a frame synchronizes every prior"));
  }

  @Test
  @SuppressWarnings("unchecked")
  void prepareGivesADerivingCellTheSeriesItsPluginBuilds() throws IOException {
    CellPlan deriving =
        cell(0, SOFT, ViewerType.VIEWER_2D, Match.EXACT)
            .withDerivation(
                new HangingPlan.Derivation("subtraction", SOFT, 2, LUNG, 0.5), // NON-NLS
                List.of("derived")); // NON-NLS
    HangingLayout layout =
        HangingLayout.builder().grid("1x2").series(0, SOFT).series(1, LUNG).build(); // NON-NLS
    HangingPlan plan =
        new HangingPlan(
            "p",
            "p",
            "SITE",
            1,
            List.of(), // NON-NLS
            List.of(
                new Step(
                    1,
                    "s", // NON-NLS
                    layout,
                    List.of(deriving, cell(1, LUNG, ViewerType.VIEWER_2D, Match.EXACT)))),
            List.of());
    MediaSeries<MediaElement> derived = mock(MediaSeries.class);
    TagW id = TagW.get("SeriesInstanceUID"); // NON-NLS
    when(derived.getTagID()).thenReturn(id);
    when(derived.getTagValue(id)).thenReturn("2.25.9"); // NON-NLS
    List<String> asked = new ArrayList<>();
    DerivedSeriesProvider provider =
        new DerivedSeriesProvider() {
          @Override
          public String kind() {
            return "subtraction"; // NON-NLS
          }

          @Override
          public Optional<JsonObject> describe(MediaSeries<? extends MediaElement> series) {
            return Optional.empty();
          }

          @Override
          public void rebuild(JsonObject spec) {}

          @Override
          public MediaSeries<? extends MediaElement> derive(
              String series, String mask, JsonObject params) {
            asked.add(series + "-" + mask + "-" + params.getJsonNumber("factor")); // NON-NLS
            return derived;
          }
        };
    List<String> planes = new ArrayList<>();
    DerivedSeriesProvider reformats =
        new DerivedSeriesProvider() {
          @Override
          public String kind() {
            return "mpr"; // NON-NLS
          }

          @Override
          public Optional<JsonObject> describe(MediaSeries<? extends MediaElement> series) {
            return Optional.empty();
          }

          @Override
          public void rebuild(JsonObject spec) {}

          @Override
          public MediaSeries<? extends MediaElement> derive(
              String series, String mask, JsonObject params) {
            planes.add(series + "-" + mask + "-" + params.getString("plane")); // NON-NLS
            return derived;
          }
        };
    CellPlan reformatting =
        cell(0, SOFT, ViewerType.VIEWER_2D, Match.FALLBACK)
            .withDerivation(
                new HangingPlan.Derivation("mpr", SOFT, 0, null, null, "SAGITTAL"), // NON-NLS
                List.of("fallback")); // NON-NLS
    HangingPlan reformatPlan =
        new HangingPlan(
            "p",
            "p",
            "SITE",
            1,
            List.of(), // NON-NLS
            List.of(new Step(1, "s", layout, List.of(reformatting))), // NON-NLS
            List.of());
    HangingPlan reformatted = HangingPlanApplier.prepare(reformatPlan, 0, List.of(reformats));

    HangingPlan prepared = HangingPlanApplier.prepare(plan, 0, List.of(provider));
    HangingPlan unprepared = HangingPlanApplier.prepare(plan, 0, List.of());
    Step step = prepared.steps().getFirst();
    assertAll(
        () -> assertEquals(List.of(SOFT + "-" + LUNG + "-0.5"), asked),
        () -> assertEquals(List.of(SOFT + "-null-SAGITTAL"), planes),
        () -> assertEquals("2.25.9", reformatted.steps().getFirst().cells().getFirst().series()),
        () -> assertEquals("2.25.9", step.cells().getFirst().series()),
        () -> assertEquals(Optional.of("2.25.9"), step.layout().cells().getFirst().seriesId()),
        () -> assertEquals(LUNG, step.cells().get(1).series()),
        () -> assertEquals(SOFT, unprepared.steps().getFirst().cells().getFirst().series()),
        () ->
            assertTrue(
                unprepared.steps().getFirst().cells().getFirst().reasons().stream()
                    .anyMatch(r -> r.contains("no plugin"))));
  }

  private static org.weasis.dicom.codec.hp.WeasisExtensions.Display display(String json) {
    try (var reader = jakarta.json.Json.createReader(new java.io.StringReader(json))) {
      return org.weasis.dicom.codec.hp.WeasisExtensions.fromJson(reader.readObject())
          .displaySets()
          .get(1)
          .display();
    }
  }

  @Test
  void theOwnViewerOfACellGetsTheSlabOrThePresetOfItsDisplaySet() {
    var display =
        display(
            """
            {"displaySets": {"1": {"display": {
              "mpr": {"mode": "MIP", "thickness": 20}, "preset3d": "weasis.vr.bone"}}}}
            """);
    jakarta.json.JsonObject mpr =
        HangingPlanApplier.ownState(cell(0, "1.2.3", ViewerType.MPR, Match.EXACT), display);
    jakarta.json.JsonObject volume =
        HangingPlanApplier.ownState(cell(0, "1.2.3", ViewerType.VOLUME_3D, Match.EXACT), display);
    jakarta.json.JsonObject plain =
        HangingPlanApplier.ownState(cell(0, "1.2.3", ViewerType.MPR, Match.EXACT), null);
    assertAll(
        () -> assertEquals("1.2.3", mpr.getJsonArray("series").getString(0)), // NON-NLS
        () -> assertEquals("max", mpr.getJsonObject("mpr").getString("mip")), // NON-NLS
        () ->
            assertEquals(
                20.0, mpr.getJsonObject("mpr").getJsonNumber("slab").doubleValue()), // NON-NLS
        () -> assertFalse(mpr.containsKey("volume")), // NON-NLS
        () ->
            assertEquals(
                "weasis.vr.bone", volume.getJsonObject("volume").getString("preset")), // NON-NLS
        () -> assertFalse(volume.containsKey("mpr")), // NON-NLS
        () -> assertEquals(1, plain.size()));
  }

  @Test
  void theNonImageCellsTakeTheGridCellsAfterTheirImageCell() {
    HangingLayout layout =
        HangingLayout.builder()
            .grid("1x2") // NON-NLS
            .select(2)
            .cell(HangingLayout.Cell.of(0, SOFT))
            .cell(HangingLayout.Cell.of(1, LUNG))
            .build();
    List<CellPlan> cells =
        List.of(
            cell(0, SOFT, ViewerType.VIEWER_2D, Match.EXACT),
            cell(1, LUNG, ViewerType.VIEWER_2D, Match.EXACT));
    var asked =
        java.util.Map.of(
            1,
            List.of(
                new org.weasis.dicom.codec.hp.WeasisExtensions.Cell("HISTOGRAM", null), // NON-NLS
                new org.weasis.dicom.codec.hp.WeasisExtensions.Cell("DOSE_CHART", null)), // NON-NLS
            2,
            List.of(new org.weasis.dicom.codec.hp.WeasisExtensions.Cell("INFO", 1))); // NON-NLS
    List<String> warnings = new ArrayList<>();
    HangingLayout hung =
        HangingPlanApplier.withComponents(
            layout, cells, true, asked, kind -> !"dose-chart".equals(kind), warnings); // NON-NLS
    HangingLayout plain =
        HangingPlanApplier.withComponents(
            layout, cells, true, java.util.Map.of(), kind -> true, new ArrayList<>());
    assertAll(
        () -> assertEquals("2x2+histogram@2+dicom-information@4", hung.grid()), // NON-NLS
        () -> assertEquals(List.of(0, 2), hung.cells().stream().map(c -> c.position()).toList()),
        () -> assertEquals(2, hung.selected(), "the slots are the viewports"),
        () -> assertEquals(1, warnings.size(), warnings.toString()),
        () -> assertTrue(warnings.getFirst().contains("DOSE_CHART"), warnings.toString()),
        () -> assertEquals(layout, plain),
        () -> assertEquals("line-profile", HangingPlanApplier.componentKind("PROFILE")),
        () -> assertEquals("sr-text", HangingPlanApplier.componentKind("SR_TEXT")), // NON-NLS
        () -> assertEquals("waveform", HangingPlanApplier.componentKind("waveform")), // NON-NLS
        () -> assertEquals("mpr2", HangingPlanApplier.mprGrid(List.of("CORONAL", "AXIAL"))),
        () -> assertEquals("mpr4", HangingPlanApplier.mprGrid(List.of("sagittal"))), // NON-NLS
        () -> assertEquals(null, HangingPlanApplier.mprGrid(List.of())));
  }
}
