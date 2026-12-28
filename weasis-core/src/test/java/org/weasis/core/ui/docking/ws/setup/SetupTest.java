/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.docking.ws.setup;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.json.Json;
import jakarta.json.JsonObject;
import jakarta.json.JsonObjectBuilder;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.weasis.core.ui.docking.ws.setup.Setup.Part;
import org.weasis.core.ui.docking.ws.setup.Setup.Slot;

class SetupTest {

  /** A window split in two groups: a 2D viewer with two panes, and a viewer of one series. */
  private static final String SNAPSHOT =
      """
      {"version":"1","windows":[{"screenId":":0.0","main":true,"role":"control",
       "maximizedViewId":"B",
       "root":{"type":"split","vertical":false,"ratio":0.5,
        "first":{"type":"group","selected":0,"views":[
         {"id":"A","type":"2d","state":{"name":"DOE^JOHN","series":["1.2.10","1.2.11"],
          "grid":"1x2","synch":"Stack","selected":1,"cells":[
           {"cell":0,"views":[{"data":{"series":"1.2.10","image":2,"instance":"1.2.10.2"},
             "view":{"rotation":0,"context":{"modality":"CT"}}}]},
           {"cell":1,"views":[{"data":{"series":"1.2.11","image":1},
             "view":{"rotation":90,"context":{"modality":"CT"}}}]}]}}]},
        "second":{"type":"group","selected":0,"views":[
         {"id":"B","type":"mpr","state":{"name":"DOE^JOHN","series":["1.2.10"],"grid":"mpr",
          "mpr":{"crosshair":[1.0,2.0,3.0],"mip":"none",
           "planes":{"axial":{"thickness":0,"view":{"rotation":0}}}}}}]}}}],
       "shell":{"explorer":{"slots":["dicom-explorer",null],"width":200,"ratio":0.6,
         "collapsed":false},
        "tools":{"slots":["image",null],"width":310,"ratio":0.6,"collapsed":false},
        "strip":"mini"}}
      """;

  private static JsonObject snapshot() {
    return Json.createReader(new StringReader(SNAPSHOT)).readObject();
  }

  private static JsonObject around() {
    return Json.createObjectBuilder()
        .add("toolbars", Json.createArrayBuilder().add("viewer").add("measure"))
        .build();
  }

  private static JsonObject setup(Set<Part> parts, boolean widths) {
    JsonObject sources =
        parts.contains(Part.DATA)
            ? Json.createObjectBuilder()
                .add(
                    "sources",
                    Json.createArrayBuilder()
                        .add(
                            Json.createObjectBuilder()
                                .add("archive", "local")
                                .add("studies", Json.createArrayBuilder().add("1.2"))))
                .build()
            : null;
    JsonObject graphics =
        parts.contains(Part.GRAPHICS)
            ? Json.createObjectBuilder().add("1.2.10.2#0", "<xml/>").build()
            : null;
    return Setup.compose(
        "Two panes",
        "2026-12-06T10:00:00Z",
        "5.0.0",
        "2.52",
        parts,
        snapshot(),
        around(),
        widths,
        sources,
        graphics);
  }

  @Test
  void anArrangementNamesNoDataAndPassesTheCheck() {
    JsonObject setup = setup(Part.arrangement(), false);

    assertFalse(Setup.withData(setup));
    assertEquals(Part.arrangement(), Setup.parts(setup));
    assertTrue(Setup.identifiers(setup).isEmpty());
    Setup.check(setup);
    String text = setup.toString();
    assertFalse(text.contains("DOE"), "the name of a viewer is data");
    assertFalse(text.contains("1.2.10"), "a series id is data");
    assertFalse(text.contains("crosshair"), "a position in the patient is data");
    assertFalse(text.contains("\"A\""), "the ids of the views are not kept");
    assertTrue(text.contains("\"rotation\":90"), "the display of a pane is kept");
  }

  @Test
  void theWidthsOfTheSidesAreKeptOnlyWhenAsked() {
    JsonObject plain = setup(Part.arrangement(), false).getJsonObject("around");
    JsonObject sized = setup(Part.arrangement(), true).getJsonObject("around");

    assertFalse(plain.getJsonObject("shell").getJsonObject("tools").containsKey("width"));
    assertEquals(310, sized.getJsonObject("shell").getJsonObject("tools").getInt("width"));
    assertEquals("measure", plain.getJsonArray("toolbars").getString(1));
  }

  @Test
  void aSetupWithDataGivesTheSnapshotBackWithNewViewIds() {
    JsonObject setup = setup(Part.all(), false);
    Setup.check(setup);
    assertTrue(Setup.withData(setup));
    assertEquals(Part.all(), Setup.parts(setup));

    JsonObject back = Setup.snapshot(setup, Part.all());

    JsonObject window = back.getJsonArray("windows").getJsonObject(0);
    JsonObject first =
        window.getJsonObject("root").getJsonObject("first").getJsonArray("views").getJsonObject(0);
    JsonObject original =
        snapshot()
            .getJsonArray("windows")
            .getJsonObject(0)
            .getJsonObject("root")
            .getJsonObject("first")
            .getJsonArray("views")
            .getJsonObject(0);
    assertEquals(original.getJsonObject("state"), first.getJsonObject("state"));
    assertNotEquals("A", first.getString("id"));
    JsonObject second =
        window.getJsonObject("root").getJsonObject("second").getJsonArray("views").getJsonObject(0);
    assertEquals(second.getString("id"), window.getString("maximizedViewId"));
    assertEquals(List.of("1.2.10", "1.2.11"), Setup.series(back));
  }

  @Test
  void aPartNotAskedIsLeftOut() {
    JsonObject setup = setup(Part.all(), false);

    JsonObject layoutOnly = Setup.snapshot(setup, Set.of(Part.LAYOUT));

    assertFalse(layoutOnly.toString().contains("rotation\":90"));
    assertTrue(Setup.series(layoutOnly).isEmpty());
    assertNull(Setup.snapshot(setup, Set.of(Part.AROUND)));
  }

  @Test
  void theDisplayOfAVolumeIsPartOfTheViews() {
    String volume =
        """
        {"preset":"ct","colorMap":{"id":"ct","name":"Edited"},"lighting":{"ambient":0.3},
         "cut":{"mode":"left","position":[0.5,0.5,0.5]}}""";
    JsonObject snapshot =
        Json.createReader(
                new StringReader(
                    SNAPSHOT.replace(
                        "\"grid\":\"mpr\",", "\"grid\":\"mpr\",\"volume\":" + volume + ",")))
            .readObject();
    JsonObject setup =
        Setup.compose(
            "Volume",
            "2026-12-28T10:00:00Z",
            "5.0.0",
            "2.52",
            Part.all(),
            snapshot,
            around(),
            false,
            null,
            null);

    String layoutOnly = Setup.snapshot(setup, Set.of(Part.LAYOUT)).toString();
    String back = Setup.snapshot(setup, Set.of(Part.LAYOUT, Part.VIEWS)).toString();
    for (String key : List.of("colorMap", "lighting", "cut")) {
      assertFalse(layoutOnly.contains(key), key);
      assertTrue(back.contains(key), key);
    }
  }

  @Test
  void aFileThatClaimsNoDataAndHoldsSomeIsRefused() {
    JsonObjectBuilder lying = Json.createObjectBuilder(setup(Part.all(), false));
    lying.add(Setup.WITH_DATA, false);
    assertThrows(IllegalArgumentException.class, () -> Setup.check(lying.build()));

    JsonObject clean = setup(Part.arrangement(), false);
    JsonObject layout =
        Json.createObjectBuilder(clean.getJsonObject("layout")).add("series", "1.2.10").build();
    JsonObject hidden = Json.createObjectBuilder(clean).add("layout", layout).build();
    assertThrows(IllegalArgumentException.class, () -> Setup.check(hidden));
  }

  @Test
  void aSecretOrAnotherKindOrALaterVersionIsRefused() {
    JsonObject clean = setup(Part.arrangement(), false);
    assertThrows(
        IllegalArgumentException.class,
        () -> Setup.check(Json.createObjectBuilder(clean).add("token", "x").build()));
    assertThrows(
        IllegalArgumentException.class,
        () -> Setup.check(Json.createObjectBuilder(clean).add("kind", "other").build()));
    assertThrows(
        IllegalArgumentException.class,
        () -> Setup.check(Json.createObjectBuilder(clean).add("version", 99).build()));
  }

  @Test
  void aMouldIsFilledInTheOrderOfItsPlaces() {
    JsonObject mould = Setup.snapshot(setup(Part.arrangement(), false), Part.arrangement());

    List<Slot> slots = Setup.slots(mould);
    assertEquals(3, slots.size());
    assertEquals(new Slot("w0/0/v0", "2d", 1, "CT", null), slots.get(0));
    assertEquals(2, slots.get(1).pane());
    assertEquals(new Slot("w0/1/v0", "mpr", 0, null, null), slots.get(2));

    Iterator<String> series = List.of("9.1", "9.2").iterator();
    JsonObject filled = Setup.fill(mould, slot -> series.hasNext() ? series.next() : null);

    assertEquals(List.of("9.1", "9.2"), Setup.series(filled));
    List<Slot> after = Setup.slots(filled);
    assertEquals("9.1", after.get(0).series());
    assertEquals("9.2", after.get(1).series());
    assertNull(after.get(2).series());

    List<String> dropped = new ArrayList<>();
    JsonObject shown = Setup.withoutEmptyViewers(filled, dropped);
    assertEquals(List.of("w0/1/v0"), dropped);
    assertEquals(
        "group",
        shown.getJsonArray("windows").getJsonObject(0).getJsonObject("root").getString("type"),
        "a split with one side left is that side");
    assertNull(Setup.withoutEmptyViewers(Setup.fill(mould, slot -> null), new ArrayList<>()));
  }

  @Test
  void aPlaceKeepsItsImageWhenItsSeriesStays() {
    JsonObject named = Setup.snapshot(setup(Part.all(), false), Part.all());

    JsonObject filled =
        Setup.fill(named, slot -> "1.2.11".equals(slot.series()) ? "9.9" : slot.series());

    JsonObject cells =
        filled
            .getJsonArray("windows")
            .getJsonObject(0)
            .getJsonObject("root")
            .getJsonObject("first")
            .getJsonArray("views")
            .getJsonObject(0)
            .getJsonObject("state");
    JsonObject kept =
        cells.getJsonArray("cells").getJsonObject(0).getJsonArray("views").getJsonObject(0);
    JsonObject changed =
        cells.getJsonArray("cells").getJsonObject(1).getJsonArray("views").getJsonObject(0);
    assertEquals(2, kept.getJsonObject("data").getInt("image"));
    assertEquals("9.9", changed.getJsonObject("data").getString("series"));
    assertFalse(changed.getJsonObject("data").containsKey("image"));
    assertEquals(90, changed.getJsonObject("view").getInt("rotation"));
  }

  @Test
  void thePartsAreReadFromTheirNames() {
    assertEquals(Set.of(Part.AROUND, Part.VIEWS), Part.parse(List.of("around", " Views ")));
    assertEquals(Set.of(Part.LAYOUT, Part.DATA), Part.parse(List.of("layout,data")));
    assertThrows(IllegalArgumentException.class, () -> Part.parse(List.of("pixels")));
    assertTrue(Part.DATA.identifies());
    assertFalse(Part.VIEWS.identifies());
  }
}
