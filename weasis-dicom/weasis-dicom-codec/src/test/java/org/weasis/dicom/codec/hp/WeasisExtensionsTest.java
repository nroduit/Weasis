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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.json.Json;
import jakarta.json.JsonObject;
import java.io.StringReader;
import org.junit.jupiter.api.Test;

class WeasisExtensionsTest {

  @Test
  void aDisplaySetNamesTheScreenItOpensOn() {
    JsonObject json =
        Json.createObjectBuilder()
            .add(
                "displaySets",
                Json.createObjectBuilder()
                    .add("1", Json.createObjectBuilder().add("viewer", "VIEWER_2D"))
                    .add("2", Json.createObjectBuilder().add("screen", "viewer-2")))
            .build();
    WeasisExtensions extensions = WeasisExtensions.fromJson(json);
    JsonObject back = extensions.toJson();
    assertAll(
        () -> assertNull(extensions.displaySets().get(1).screen()),
        () -> assertEquals("viewer-2", extensions.displaySets().get(2).screen()),
        () ->
            assertEquals(
                "viewer-2",
                back.getJsonObject("displaySets").getJsonObject("2").getString("screen")),
        () -> assertEquals(extensions, WeasisExtensions.fromJson(back)));
  }

  @Test
  void aDisplaySetNamesTheDockOfItsOwnViewer() {
    JsonObject json =
        Json.createObjectBuilder()
            .add(
                "displaySets",
                Json.createObjectBuilder()
                    .add("1", Json.createObjectBuilder().add("viewer", "VIEWER_2D"))
                    .add("2", Json.createObjectBuilder().add("viewer", "MPR").add("dock", "right")))
            .build();
    WeasisExtensions extensions = WeasisExtensions.fromJson(json);
    JsonObject back = extensions.toJson();
    JsonObject unknown =
        Json.createObjectBuilder()
            .add(
                "displaySets",
                Json.createObjectBuilder()
                    .add("1", Json.createObjectBuilder().add("dock", "floating")))
            .build();
    assertAll(
        () -> assertNull(extensions.displaySets().get(1).dock()),
        () -> assertEquals(WeasisExtensions.Dock.RIGHT, extensions.displaySets().get(2).dock()),
        () ->
            assertEquals(
                "right", back.getJsonObject("displaySets").getJsonObject("2").getString("dock")),
        () -> assertEquals(extensions, WeasisExtensions.fromJson(back)),
        () ->
            org.junit.jupiter.api.Assertions.assertThrows(
                IllegalArgumentException.class, () -> WeasisExtensions.fromJson(unknown)));
  }

  @Test
  void aDisplaySetDerivesItsSeriesFromAnotherImageSet() {
    JsonObject json =
        Json.createObjectBuilder()
            .add(
                "displaySets",
                Json.createObjectBuilder()
                    .add(
                        "3",
                        Json.createObjectBuilder()
                            .add(
                                "derive",
                                Json.createObjectBuilder()
                                    .add("kind", "subtraction")
                                    .add("maskImageSet", 1)
                                    .add("factor", 0.8))))
            .build();
    WeasisExtensions extensions = WeasisExtensions.fromJson(json);
    WeasisExtensions.Derive derive = extensions.displaySets().get(3).derive();
    JsonObject back = extensions.toJson();
    assertAll(
        () -> assertEquals("subtraction", derive.kind()),
        () -> assertEquals(1, derive.maskImageSet()),
        () -> assertEquals(0.8, derive.factor()),
        () ->
            assertEquals(
                1,
                back.getJsonObject("displaySets")
                    .getJsonObject("3")
                    .getJsonObject("derive")
                    .getInt("maskImageSet")),
        () -> assertEquals(extensions, WeasisExtensions.fromJson(back)));
  }

  @Test
  void aDisplaySetFallsBackToAReformatOfAnotherImageSet() {
    JsonObject json =
        Json.createObjectBuilder()
            .add(
                "displaySets",
                Json.createObjectBuilder()
                    .add(
                        "3",
                        Json.createObjectBuilder()
                            .add(
                                "derive",
                                Json.createObjectBuilder()
                                    .add("kind", "mpr")
                                    .add("imageSet", 1)
                                    .add("plane", "CORONAL")
                                    .add("fallback", true))))
            .build();
    WeasisExtensions extensions = WeasisExtensions.fromJson(json);
    WeasisExtensions.Derive derive = extensions.displaySets().get(3).derive();
    JsonObject back = extensions.toJson().getJsonObject("displaySets").getJsonObject("3");
    assertAll(
        () -> assertEquals("mpr", derive.kind()),
        () -> assertEquals(1, derive.imageSet()),
        () -> assertNull(derive.maskImageSet()),
        () -> assertEquals("CORONAL", derive.plane()),
        () -> assertTrue(derive.fallback()),
        () -> assertEquals("CORONAL", back.getJsonObject("derive").getString("plane")),
        () -> assertFalse(back.getJsonObject("derive").containsKey("maskImageSet")),
        () -> assertEquals(extensions, WeasisExtensions.fromJson(extensions.toJson())),
        () -> assertNull(new WeasisExtensions.Derive("subtraction", 1, null).plane()));
  }

  @Test
  void aRequiredImageSetAndAFusedDisplaySetSurviveTheJsonRoundTrip() {
    WeasisExtensions extensions =
        WeasisExtensions.fromJson(
            Json.createReader(
                    new StringReader(
                        """
                        {"imageSets": {"1": {"selectors": [], "required": true},
                                       "2": {"selectors": []}},
                         "displaySets": {"3": {"display": {"fusion":
                             {"overlay": 2, "colorMap": "weasis.turbo", "opacity": 0.5}}}}}
                        """))
                .readObject());
    WeasisExtensions back = WeasisExtensions.fromJson(extensions.toJson());
    WeasisExtensions.Fusion fusion = back.displaySets().get(3).display().fusion();
    assertAll(
        () -> assertTrue(back.imageSets().get(1).required()),
        () -> assertFalse(back.imageSets().get(2).required()),
        () ->
            assertFalse(
                extensions
                    .toJson()
                    .getJsonObject("imageSets")
                    .getJsonObject("2")
                    .containsKey("required"), // NON-NLS
                "written only when set"),
        () -> assertEquals(2, fusion.overlay()),
        () -> assertNull(fusion.base()),
        () -> assertEquals("weasis.turbo", fusion.colorMap()), // NON-NLS
        () -> assertEquals(0.5, fusion.opacity()));
  }

  @Test
  void aDisplaySetProjectsItsImagesThroughASlab() {
    JsonObject json =
        Json.createObjectBuilder()
            .add(
                "displaySets",
                Json.createObjectBuilder()
                    .add(
                        "4",
                        Json.createObjectBuilder()
                            .add(
                                "display",
                                Json.createObjectBuilder()
                                    .add(
                                        "projection",
                                        Json.createObjectBuilder()
                                            .add("mode", "MIP")
                                            .add("thickness", 30)))))
            .build();
    WeasisExtensions extensions = WeasisExtensions.fromJson(json);
    WeasisExtensions.Projection projection = extensions.displaySets().get(4).display().projection();
    JsonObject back = extensions.toJson();
    assertAll(
        () -> assertEquals("MIP", projection.mode()),
        () -> assertEquals(30.0, projection.thickness()),
        () ->
            assertEquals(
                "MIP",
                back.getJsonObject("displaySets")
                    .getJsonObject("4")
                    .getJsonObject("display")
                    .getJsonObject("projection")
                    .getString("mode")),
        () -> assertEquals(extensions, WeasisExtensions.fromJson(back)));
  }

  @Test
  void theComparisonCatchAllSharedAndCineOptionsSurviveTheJsonRoundTrip() {
    String text =
        """
        {"imageSets": {"5": {"selectors": [], "sameAnatomy": true}},
         "displaySets": {
           "1": {"onlyWith": 5},
           "2": {"shared": true, "display": {"preset": "weasis.ct.lung"}},
           "3": {"repeat": 6, "remaining": true, "display": {"cine": true}}}}
        """;
    WeasisExtensions extensions;
    try (var reader = Json.createReader(new StringReader(text))) {
      extensions = WeasisExtensions.fromJson(reader.readObject());
    }
    WeasisExtensions back = WeasisExtensions.fromJson(extensions.toJson());
    assertAll(
        () -> assertTrue(back.imageSets().get(5).sameAnatomy()),
        () -> assertEquals(5, back.displaySets().get(1).onlyWith()),
        () -> assertFalse(back.displaySets().get(1).remaining()),
        () -> assertTrue(back.displaySets().get(2).shared()),
        () -> assertNull(back.displaySets().get(2).display().cine()),
        () -> assertTrue(back.displaySets().get(3).remaining()),
        () -> assertEquals(Boolean.TRUE, back.displaySets().get(3).display().cine()),
        () -> assertEquals(extensions, back));
  }

  @Test
  void thePhaseOfACellSurvivesTheJsonRoundTripAsANumberOrAName() {
    String text =
        """
        {"displaySets": {
           "1": {"display": {"phase": 3}},
           "2": {"display": {"phase": "Peak"}},
           "3": {"display": {"phase": "LAST", "position": "middle"}},
           "4": {"display": {"phase": "sometime"}},
           "5": {"display": {"phase": 0}}}}
        """;
    WeasisExtensions extensions;
    try (var reader = Json.createReader(new StringReader(text))) {
      extensions = WeasisExtensions.fromJson(reader.readObject());
    }
    var json = extensions.toJson();
    WeasisExtensions back = WeasisExtensions.fromJson(json);
    assertAll(
        () -> assertEquals("3", back.displaySets().get(1).display().phase()),
        () ->
            assertEquals(
                3,
                json.getJsonObject("displaySets")
                    .getJsonObject("1")
                    .getJsonObject("display")
                    .getInt("phase")),
        () -> assertEquals("peak", back.displaySets().get(2).display().phase()),
        () -> assertEquals("last", back.displaySets().get(3).display().phase()),
        () -> assertNull(back.displaySets().get(4).display().phase(), "an unknown name"),
        () -> assertNull(back.displaySets().get(5).display().phase(), "phases start at 1"),
        () -> assertEquals(extensions, back));
  }
}
