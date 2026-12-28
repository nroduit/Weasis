/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.viewer3d;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import jakarta.json.Json;
import jakarta.json.JsonObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.weasis.core.api.image.lut.ColorMapRegistry;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.viewer3d.VolumeState.CameraState;
import org.weasis.dicom.viewer3d.VolumeState.Cut;
import org.weasis.dicom.viewer3d.VolumeState.LightingState;
import org.weasis.dicom.viewer3d.VolumeState.Rendering;
import org.weasis.dicom.viewer3d.vr.CrosshairCutMode;
import org.weasis.dicom.viewer3d.vr.EnvironmentMap;
import org.weasis.dicom.viewer3d.vr.Preset;
import org.weasis.dicom.viewer3d.vr.RenderingLayer;
import org.weasis.dicom.viewer3d.vr.ShadingOptions;
import org.weasis.opencv.data.LookupTableCV;
import org.weasis.opencv.op.lut.LutShape;
import org.weasis.opencv.op.lut.colormap.ColorMap;

class VolumeStateTest {

  private static final LightingState LIGHTING =
      new LightingState(
          0.1f, 0.7f, 0.4f, 12.5f, 0.3f, 0.25f, 1.6f, 40f, -15f, EnvironmentMap.WARM.name(), 0.8f);

  private static final Cut CUT =
      new Cut("up_left_back", new double[] {0.4, 0.5, 0.6}, new double[] {0, 0.6, 0, 0.8});

  @BeforeAll
  static void installRegistry() {
    ColorMapRegistry registry = new ColorMapRegistry(null, _ -> {});
    registry.addBuiltIn(Preset.builtInMaps());
    ColorMapRegistry.useInstance(registry);
  }

  @Test
  void theVolumePartSurvivesJson() {
    VolumeState state =
        new VolumeState(
            "1.2.3", // NON-NLS
            "1x1", // NON-NLS
            "ct-bone", // NON-NLS
            new CameraState(new double[] {0, 0, -500}, new double[] {0, 0.5, 0, 0.866}, 1.5, true),
            new Rendering("mip_max", true, false, 3, 0.8, 1500, 300, true, "SIGMOID"), // NON-NLS
            null,
            LIGHTING,
            CUT);
    JsonObject json =
        state.writeTo(Json.createObjectBuilder().add("name", "CT")).build(); // NON-NLS
    VolumeState read = VolumeState.fromJson(json);
    assertAll(
        () -> assertEquals("CT", json.getString("name")), // NON-NLS
        () -> assertEquals("1.2.3", json.getJsonArray("series").getString(0)), // NON-NLS
        () -> assertEquals("ct-bone", read.preset()), // NON-NLS
        () -> assertArrayEquals(state.camera().position(), read.camera().position()),
        () -> assertArrayEquals(state.camera().rotation(), read.camera().rotation()),
        () -> assertEquals(1.5, read.camera().zoom()),
        () -> assertTrue(read.camera().orthographic()),
        () -> assertEquals(state.rendering(), read.rendering()),
        () -> assertNull(read.colorMap()),
        () -> assertEquals(LIGHTING, read.lighting()),
        () -> assertEquals(CUT, read.cut()),
        () -> assertEquals(CrosshairCutMode.UP_LEFT_BACK, read.cut().cutMode()));
  }

  @Test
  void aStateWithoutTheVolumePartReadsAsUnknown() {
    VolumeState read = VolumeState.fromJson(Json.createObjectBuilder().build());
    assertAll(
        () -> assertNull(read.series()),
        () -> assertNull(read.preset()),
        () -> assertNull(read.camera()),
        () -> assertNull(read.rendering()),
        () -> assertNull(read.colorMap()),
        () -> assertNull(read.lighting()),
        () -> assertNull(read.cut()));
  }

  @Test
  void theLightingIsReadFromAndSetOnTheOptions() {
    ShadingOptions options = new RenderingLayer<DicomImageElement>().getShadingOptions();
    LIGHTING.applyTo(options);
    assertEquals(LIGHTING, LightingState.capture(options));
  }

  @Test
  void aMissingLightingValueKeepsItsDefault() {
    LightingState read =
        LightingState.fromJson(Json.createObjectBuilder().add("ambient", 0.5).build()); // NON-NLS
    assertAll(
        () -> assertEquals(0.5f, read.ambient()),
        () -> assertEquals(ShadingOptions.DEFAULT_EXPOSURE, read.exposure()),
        () -> assertEquals(ShadingOptions.DEFAULT_ENVIRONMENT.name(), read.environment()));
  }

  @Test
  void theShapeOfTheWindowIsNamedByItsFunction() {
    LutShape table = new LutShape(mock(LookupTableCV.class), "table"); // NON-NLS
    assertAll(
        () -> assertEquals("LOG_INV", Rendering.nameOf(LutShape.LOG_INV)), // NON-NLS
        () -> assertEquals(LutShape.LOG_INV, LutShape.getLutShape("LOG_INV")), // NON-NLS
        () -> assertNull(LutShape.getLutShape("spiral")), // NON-NLS
        () -> assertNull(Rendering.nameOf(null)),
        () -> assertNull(Rendering.nameOf(table)));
  }

  @Test
  void anUnknownCutModeCutsNothing() {
    assertEquals(
        CrosshairCutMode.NONE,
        new Cut("sphere", new double[0], new double[0]).cutMode()); // NON-NLS
  }

  @Test
  void aBuiltInPresetIsKeptByItsIdOnly() {
    Preset preset = Preset.basicPresets.getFirst();
    assertAll(
        () -> assertNull(VolumeState.ownMap(preset)),
        () -> assertSame(preset, withPreset(preset).findPreset().orElseThrow()));
  }

  @Test
  void anEditedPresetIsKeptWithItsMap() {
    Preset builtIn = Preset.basicPresets.getFirst();
    ColorMap edited = builtIn.toColorMap().toBuilder().name("Edited").build(); // NON-NLS
    VolumeState read =
        VolumeState.fromJson(
            JsonUtil.readObject(withPreset(Preset.preview(edited)).toJson().toString()));
    Preset found = read.findPreset().orElseThrow();
    assertAll(
        () -> assertEquals(builtIn.getMapId(), read.preset(), "same id as the built-in"),
        () -> assertEquals("Edited", found.getName()), // NON-NLS
        () -> assertEquals(edited.stops(), found.toColorMap().stops()),
        () -> assertTrue(found.isPreview()));
  }

  @Test
  void anUnreadableMapFallsBackOnThePresetId() {
    Preset builtIn = Preset.basicPresets.getFirst();
    VolumeState state =
        new VolumeState(
            null,
            null,
            builtIn.getMapId(),
            null,
            null,
            Json.createObjectBuilder().add("name", "broken").build(), // NON-NLS
            null,
            null);
    assertSame(builtIn, state.findPreset().orElseThrow());
  }

  private static VolumeState withPreset(Preset preset) {
    return new VolumeState(
        null, null, preset.getMapId(), null, null, VolumeState.ownMap(preset), null, null);
  }
}
