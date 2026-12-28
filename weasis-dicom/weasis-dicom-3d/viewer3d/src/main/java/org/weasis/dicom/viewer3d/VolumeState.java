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

import jakarta.json.JsonArray;
import jakarta.json.JsonArrayBuilder;
import jakarta.json.JsonNumber;
import jakarta.json.JsonObject;
import jakarta.json.JsonObjectBuilder;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.image.lut.ColorMapJson;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.viewer3d.geometry.Camera;
import org.weasis.dicom.viewer3d.vr.CrosshairCutMode;
import org.weasis.dicom.viewer3d.vr.DicomVolTexture;
import org.weasis.dicom.viewer3d.vr.EnvironmentMap;
import org.weasis.dicom.viewer3d.vr.Preset;
import org.weasis.dicom.viewer3d.vr.RenderingLayer;
import org.weasis.dicom.viewer3d.vr.RenderingType;
import org.weasis.dicom.viewer3d.vr.ShadingOptions;
import org.weasis.dicom.viewer3d.vr.View3d;
import org.weasis.opencv.op.lut.LutShape;
import org.weasis.opencv.op.lut.colormap.ColorMap;

/**
 * What a session keeps of a volume rendering viewer: the series, the grid, the preset, the camera,
 * the rendering parameters, the lighting and the cut of its view.
 *
 * @param series id of the series the volume is built from
 * @param grid id of the grid
 * @param preset id of the volume preset, null for the default
 * @param camera the camera, null when unknown
 * @param rendering the rendering parameters, null when unknown
 * @param colorMap the map of the preset when it is not a built-in one (saved by the user, or edited
 *     and not saved), null otherwise
 * @param lighting the coefficients of the shading and of the cinematic lighting, null when unknown
 * @param cut the part of the volume cut away, null when unknown
 */
public record VolumeState(
    String series,
    String grid,
    String preset,
    CameraState camera,
    Rendering rendering,
    JsonObject colorMap,
    LightingState lighting,
    Cut cut) {
  private static final Logger LOGGER = LoggerFactory.getLogger(VolumeState.class);

  /** Position, rotation ({@code x, y, z, w}), zoom and projection of the camera. */
  public record CameraState(
      double[] position, double[] rotation, double zoom, boolean orthographic) {

    @Override
    public boolean equals(Object o) {
      return o instanceof CameraState(double[] p, double[] r, double z, boolean ortho)
          && Arrays.equals(position, p)
          && Arrays.equals(rotation, r)
          && Double.compare(zoom, z) == 0
          && orthographic == ortho;
    }

    @Override
    public int hashCode() {
      return Objects.hash(Arrays.hashCode(position), Arrays.hashCode(rotation), zoom, orthographic);
    }

    @Override
    public String toString() {
      return "CameraState[position=%s, rotation=%s, zoom=%s, orthographic=%s]" // NON-NLS
          .formatted(Arrays.toString(position), Arrays.toString(rotation), zoom, orthographic);
    }
  }

  /**
   * Rendering type, shading, quality, opacity, window and inversion of the rendering layer, and the
   * shape of the window by the name of its function, null when it is not a predefined function.
   */
  public record Rendering(
      String type,
      boolean shading,
      boolean cinematic,
      int quality,
      double opacity,
      int window,
      int level,
      boolean invert,
      String lutShape) {

    static String nameOf(LutShape shape) {
      return shape == null || !shape.isFunction() ? null : shape.getFunctionType().name();
    }
  }

  /** The values of {@link ShadingOptions}; the environment by name. */
  public record LightingState(
      float ambient,
      float diffuse,
      float specular,
      float specularPower,
      float shadow,
      float occlusion,
      float exposure,
      float azimuth,
      float elevation,
      String environment,
      float environmentStrength) {

    static LightingState capture(ShadingOptions options) {
      return new LightingState(
          options.getAmbient(),
          options.getDiffuse(),
          options.getSpecular(),
          options.getSpecularPower(),
          options.getShadowStrength(),
          options.getAoStrength(),
          options.getExposure(),
          options.getLightAzimuth(),
          options.getLightElevation(),
          options.getEnvironment().name(),
          options.getEnvironmentStrength());
    }

    void applyTo(ShadingOptions options) {
      options.setAmbient(ambient);
      options.setDiffuse(diffuse);
      options.setSpecular(specular);
      options.setSpecularPower(specularPower);
      options.setShadowStrength(shadow);
      options.setAoStrength(occlusion);
      options.setExposure(exposure);
      options.setLightAzimuth(azimuth);
      options.setLightElevation(elevation);
      options.setEnvironment(EnvironmentMap.fromName(environment));
      options.setEnvironmentStrength(environmentStrength);
    }

    JsonObjectBuilder toJson() {
      return JsonUtil.createObjectBuilder()
          .add("ambient", JsonUtil.decimal(ambient)) // NON-NLS
          .add("diffuse", JsonUtil.decimal(diffuse)) // NON-NLS
          .add("specular", JsonUtil.decimal(specular)) // NON-NLS
          .add("specularPower", JsonUtil.decimal(specularPower)) // NON-NLS
          .add("shadow", JsonUtil.decimal(shadow)) // NON-NLS
          .add("occlusion", JsonUtil.decimal(occlusion)) // NON-NLS
          .add("exposure", JsonUtil.decimal(exposure)) // NON-NLS
          .add("azimuth", JsonUtil.decimal(azimuth)) // NON-NLS
          .add("elevation", JsonUtil.decimal(elevation)) // NON-NLS
          .add("environment", environment) // NON-NLS
          .add("environmentStrength", JsonUtil.decimal(environmentStrength)); // NON-NLS
    }

    /** A value missing from {@code json} keeps the default of {@link ShadingOptions}. */
    static LightingState fromJson(JsonObject json) {
      LightingState def = capture(new RenderingLayer<DicomImageElement>().getShadingOptions());
      return new LightingState(
          JsonUtil.getFloat(json, "ambient", def.ambient), // NON-NLS
          JsonUtil.getFloat(json, "diffuse", def.diffuse), // NON-NLS
          JsonUtil.getFloat(json, "specular", def.specular), // NON-NLS
          JsonUtil.getFloat(json, "specularPower", def.specularPower), // NON-NLS
          JsonUtil.getFloat(json, "shadow", def.shadow), // NON-NLS
          JsonUtil.getFloat(json, "occlusion", def.occlusion), // NON-NLS
          JsonUtil.getFloat(json, "exposure", def.exposure), // NON-NLS
          JsonUtil.getFloat(json, "azimuth", def.azimuth), // NON-NLS
          JsonUtil.getFloat(json, "elevation", def.elevation), // NON-NLS
          json.getString("environment", def.environment), // NON-NLS
          JsonUtil.getFloat(json, "environmentStrength", def.environmentStrength)); // NON-NLS
    }
  }

  /**
   * The cut through the MPR crosshair: its mode, and the crosshair it goes through, in the
   * normalized space of the volume (position) and as {@code x, y, z, w} (rotation). The crosshair
   * is kept because the MPR it comes from may not be open when the state is applied.
   */
  public record Cut(String mode, double[] position, double[] rotation) {

    @Override
    public boolean equals(Object o) {
      return o instanceof Cut(String m, double[] p, double[] r)
          && Objects.equals(mode, m)
          && Arrays.equals(position, p)
          && Arrays.equals(rotation, r);
    }

    @Override
    public int hashCode() {
      return Objects.hash(mode, Arrays.hashCode(position), Arrays.hashCode(rotation));
    }

    @Override
    public String toString() {
      return "Cut[mode=%s, position=%s, rotation=%s]" // NON-NLS
          .formatted(mode, Arrays.toString(position), Arrays.toString(rotation));
    }

    static Cut capture(View3d view) {
      Vector3d p = view.getCrossHairPosition();
      Quaterniond r = view.getCrossHairRotation();
      return new Cut(
          view.getCrossHairCutMode().name().toLowerCase(Locale.ROOT),
          p == null ? new double[0] : new double[] {p.x, p.y, p.z},
          r == null ? new double[0] : new double[] {r.x, r.y, r.z, r.w});
    }

    void applyTo(View3d view) {
      view.setCrossHairCut(
          cutMode(),
          position.length == 3 ? new Vector3d(position[0], position[1], position[2]) : null,
          rotation.length == 4
              ? new Quaterniond(rotation[0], rotation[1], rotation[2], rotation[3])
              : null);
    }

    /** The mode, {@link CrosshairCutMode#NONE} when this version does not know it. */
    CrosshairCutMode cutMode() {
      return Arrays.stream(CrosshairCutMode.values())
          .filter(m -> m.name().equalsIgnoreCase(mode))
          .findFirst()
          .orElse(CrosshairCutMode.NONE);
    }
  }

  /** The id of the series the volume of the container was built from. */
  public static Optional<String> seriesId(View3DContainer container) {
    View3d view = firstView(container);
    DicomVolTexture texture = view == null ? null : view.getVolTexture();
    MediaSeries<DicomImageElement> series = texture == null ? null : texture.getSeries();
    if (series == null) {
      return Optional.empty();
    }
    Object id = series.getTagValue(series.getTagID());
    return Optional.ofNullable(id).map(Object::toString);
  }

  static View3d firstView(View3DContainer container) {
    return container.getImagePanels().stream()
        .filter(View3d.class::isInstance)
        .map(View3d.class::cast)
        .findFirst()
        .orElse(null);
  }

  public static VolumeState capture(View3DContainer container) {
    View3d view = firstView(container);
    String grid = container.getLayoutModel().getId();
    if (view == null) {
      return new VolumeState(null, grid, null, null, null, null, null, null);
    }
    Camera camera = view.getCamera();
    Vector3d position = camera.getPosition();
    Quaterniond rotation = camera.getRotation();
    RenderingLayer<DicomImageElement> layer = view.getRenderingLayer();
    Preset preset = view.getVolumePreset();
    return new VolumeState(
        seriesId(container).orElse(null),
        grid,
        preset == null ? null : preset.getMapId(),
        new CameraState(
            new double[] {position.x, position.y, position.z},
            new double[] {rotation.x, rotation.y, rotation.z, rotation.w},
            camera.getZoomFactor(),
            camera.isOrthographicProjection()),
        new Rendering(
            layer.getRenderingType().name().toLowerCase(Locale.ROOT),
            layer.isShading(),
            layer.isCinematic(),
            layer.getQuality(),
            layer.getOpacity(),
            layer.getWindowWidth(),
            layer.getWindowCenter(),
            layer.isInvertLut(),
            Rendering.nameOf(layer.getLutShape())),
        preset == null ? null : ownMap(preset),
        LightingState.capture(layer.getShadingOptions()),
        Cut.capture(view));
  }

  /** The map of a preset that its id alone does not give back, null for a built-in preset. */
  static JsonObject ownMap(Preset preset) {
    ColorMap map = preset.toColorMap();
    return Preset.basicPresets.stream().anyMatch(p -> p.toColorMap().equals(map))
        ? null
        : ColorMapJson.toJson(map);
  }

  /**
   * The preset of this state: the listed one with the same map, else one made from the saved map,
   * else the listed one with the same id.
   */
  Optional<Preset> findPreset() {
    List<Preset> listed = Preset.getAllPresets();
    if (colorMap != null) {
      String saved = colorMap.toString();
      Optional<Preset> same =
          listed.stream()
              .filter(p -> ColorMapJson.toJson(p.toColorMap()).toString().equals(saved))
              .findFirst();
      if (same.isPresent()) {
        return same;
      }
      try {
        return Optional.of(Preset.preview(ColorMapJson.fromJson(colorMap)));
      } catch (RuntimeException e) {
        LOGGER.warn("Cannot read the saved volume preset {}", preset, e);
      }
    }
    return listed.stream().filter(p -> p.getMapId().equals(preset)).findFirst();
  }

  /** Drives the view of the container to this state; the volume must be loaded. */
  public void applyTo(View3DContainer container) {
    View3d view = firstView(container);
    if (view == null) {
      return;
    }
    findPreset().ifPresent(view::setVolumePreset);
    RenderingLayer<DicomImageElement> layer = view.getRenderingLayer();
    if (rendering != null) {
      boolean repaint = layer.isEnableRepaint();
      layer.setEnableRepaint(false);
      try {
        renderingType(rendering.type()).ifPresent(layer::setRenderingType);
        layer.setShading(rendering.shading());
        layer.setCinematic(rendering.cinematic());
        layer.setQuality(rendering.quality());
        layer.setOpacity(rendering.opacity());
        layer.setWindowWidth(rendering.window());
        layer.setWindowCenter(rendering.level());
        layer.setInvertLut(rendering.invert());
        LutShape shape =
            rendering.lutShape() == null ? null : LutShape.getLutShape(rendering.lutShape());
        if (shape != null) {
          layer.setLutShape(shape);
        }
      } finally {
        layer.setEnableRepaint(repaint);
      }
    }
    // After the preset, which sets the shading coefficients to its own
    if (lighting != null) {
      boolean repaint = layer.isEnableRepaint();
      layer.setEnableRepaint(false);
      try {
        lighting.applyTo(layer.getShadingOptions());
      } finally {
        layer.setEnableRepaint(repaint);
      }
    }
    if (cut != null) {
      cut.applyTo(view);
    }
    if (camera != null && camera.position().length == 3 && camera.rotation().length == 4) {
      Camera cam = view.getCamera();
      cam.setOrthographicProjection(camera.orthographic());
      double[] p = camera.position();
      double[] r = camera.rotation();
      cam.set(
          new Vector3d(p[0], p[1], p[2]), new Quaterniond(r[0], r[1], r[2], r[3]), camera.zoom());
    }
    // The toolbar and the tools show the restored values, the cut mode among them
    EventManager.getInstance().updateComponentsListener(view);
    view.display();
  }

  private static Optional<RenderingType> renderingType(String name) {
    if (name == null) {
      return Optional.empty();
    }
    for (RenderingType type : RenderingType.values()) {
      if (type.name().equalsIgnoreCase(name)) {
        return Optional.of(type);
      }
    }
    return Optional.empty();
  }

  public JsonObjectBuilder writeTo(JsonObjectBuilder json) {
    if (series != null) {
      json.add("series", JsonUtil.createArrayBuilder().add(series)); // NON-NLS
    }
    if (grid != null) {
      json.add("grid", grid); // NON-NLS
    }
    JsonObjectBuilder volume = JsonUtil.createObjectBuilder();
    if (preset != null) {
      volume.add("preset", preset); // NON-NLS
    }
    if (camera != null) {
      volume.add(
          "camera", // NON-NLS
          JsonUtil.createObjectBuilder()
              .add("position", numbers(camera.position())) // NON-NLS
              .add("rotation", numbers(camera.rotation())) // NON-NLS
              .add("zoom", camera.zoom()) // NON-NLS
              .add("orthographic", camera.orthographic())); // NON-NLS
    }
    if (rendering != null) {
      JsonObjectBuilder ren =
          JsonUtil.createObjectBuilder()
              .add("type", rendering.type()) // NON-NLS
              .add("shading", rendering.shading()) // NON-NLS
              .add("cinematic", rendering.cinematic()) // NON-NLS
              .add("quality", rendering.quality()) // NON-NLS
              .add("opacity", rendering.opacity()) // NON-NLS
              .add("window", rendering.window()) // NON-NLS
              .add("level", rendering.level()) // NON-NLS
              .add("invert", rendering.invert()); // NON-NLS
      JsonUtil.addIfPresent(ren, "lutShape", rendering.lutShape()); // NON-NLS
      volume.add("rendering", ren); // NON-NLS
    }
    if (colorMap != null) {
      volume.add("colorMap", colorMap); // NON-NLS
    }
    if (lighting != null) {
      volume.add("lighting", lighting.toJson()); // NON-NLS
    }
    if (cut != null) {
      JsonObjectBuilder cutJson = JsonUtil.createObjectBuilder().add("mode", cut.mode()); // NON-NLS
      if (cut.position().length > 0) {
        cutJson.add("position", numbers(cut.position())); // NON-NLS
      }
      if (cut.rotation().length > 0) {
        cutJson.add("rotation", numbers(cut.rotation())); // NON-NLS
      }
      volume.add("cut", cutJson); // NON-NLS
    }
    return json.add("volume", volume); // NON-NLS
  }

  public JsonObject toJson() {
    return writeTo(JsonUtil.createObjectBuilder()).build();
  }

  public static VolumeState fromJson(JsonObject json) {
    JsonArray series = json.getJsonArray("series"); // NON-NLS
    JsonObject volume = json.getJsonObject("volume"); // NON-NLS
    JsonObject cam = volume == null ? null : volume.getJsonObject("camera"); // NON-NLS
    JsonObject ren = volume == null ? null : volume.getJsonObject("rendering"); // NON-NLS
    JsonObject light = volume == null ? null : volume.getJsonObject("lighting"); // NON-NLS
    JsonObject cutJson = volume == null ? null : volume.getJsonObject("cut"); // NON-NLS
    return new VolumeState(
        series == null || series.isEmpty() ? null : series.getString(0),
        json.getString("grid", null), // NON-NLS
        volume == null ? null : volume.getString("preset", null), // NON-NLS
        cam == null
            ? null
            : new CameraState(
                doubles(cam.getJsonArray("position")), // NON-NLS
                doubles(cam.getJsonArray("rotation")), // NON-NLS
                cam.getJsonNumber("zoom").doubleValue(), // NON-NLS
                cam.getBoolean("orthographic", false)), // NON-NLS
        ren == null
            ? null
            : new Rendering(
                ren.getString("type", null), // NON-NLS
                ren.getBoolean("shading", false), // NON-NLS
                ren.getBoolean("cinematic", false), // NON-NLS
                ren.getInt("quality", 0), // NON-NLS
                ren.getJsonNumber("opacity").doubleValue(), // NON-NLS
                ren.getInt("window", 0), // NON-NLS
                ren.getInt("level", 0), // NON-NLS
                ren.getBoolean("invert", false), // NON-NLS
                ren.getString("lutShape", null)), // NON-NLS
        volume == null ? null : volume.getJsonObject("colorMap"), // NON-NLS
        light == null ? null : LightingState.fromJson(light),
        cutJson == null
            ? null
            : new Cut(
                cutJson.getString("mode", null), // NON-NLS
                doubles(cutJson.getJsonArray("position")), // NON-NLS
                doubles(cutJson.getJsonArray("rotation")))); // NON-NLS
  }

  private static JsonArrayBuilder numbers(double[] values) {
    JsonArrayBuilder array = JsonUtil.createArrayBuilder();
    for (double v : values) {
      array.add(v);
    }
    return array;
  }

  private static double[] doubles(JsonArray array) {
    if (array == null) {
      return new double[0];
    }
    return array.getValuesAs(JsonNumber.class).stream()
        .mapToDouble(JsonNumber::doubleValue)
        .toArray();
  }
}
