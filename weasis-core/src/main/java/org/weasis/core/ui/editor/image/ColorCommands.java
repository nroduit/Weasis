/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.editor.image;

import jakarta.json.JsonArrayBuilder;
import jakarta.json.JsonObject;
import jakarta.json.JsonObjectBuilder;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Optional;
import java.util.TreeSet;
import org.pf4j.Extension;
import org.weasis.core.api.command.AbstractVerb;
import org.weasis.core.api.command.Capability;
import org.weasis.core.api.command.CommandExtension;
import org.weasis.core.api.command.InputPath;
import org.weasis.core.api.command.Needs;
import org.weasis.core.api.command.Since;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.image.ColorProfileOp;
import org.weasis.core.api.image.color.ColorManagement;
import org.weasis.core.api.image.color.IccProfile;
import org.weasis.core.api.image.lut.ColorMapRegistry;
import org.weasis.core.api.setting.CoreSettings;
import org.weasis.core.api.setting.Settings;
import org.weasis.core.api.util.BuiltInNames;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.core.api.util.LayeredEntries.Origin;
import org.weasis.core.ui.editor.ScreenRoles;
import org.weasis.opencv.op.lut.colormap.ColorMap;
import picocli.CommandLine.ArgGroup;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;

/**
 * Command namespace {@code color}: color management of the display, the display profile and the
 * conversion a view applies.
 */
@Extension
@Command(
    name = "color",
    description =
        "Color management of the display (switch, display profile, view conversion) and the color "
            + "maps a pane, a fusion or a hanging protocol names by id.",
    subcommands = {ColorCommands.Status.class, ColorCommands.Set.class, ColorCommands.Maps.class})
@Since("5.0")
public class ColorCommands implements CommandExtension {

  @Override
  public String getNamespace() {
    return "color"; // NON-NLS
  }

  @Override
  public Object getCommandModel() {
    return this;
  }

  @Command(
      name = "maps",
      description =
          "The color maps, each with the id a pane, a fusion overlay ('view2d:fusion "
              + "--color-map') or a hanging protocol names it by: the bundled, site and user "
              + "maps of a 2D view, or with --volume the presets of a volume rendering; "
              + "--modality keeps the maps offered for a modality.")
  static class Maps extends AbstractVerb {
    @Option(
        names = "--modality",
        paramLabel = "<modality>",
        description = "Only the maps offered for this modality (CT, MR, PT...).")
    String modality;

    @Option(names = "--volume", description = "The volume rendering presets instead.")
    boolean volume;

    @Override
    protected void run() {
      JsonObject json = maps(ColorMapRegistry.getInstance(), modality, volume);
      if (isJson()) {
        print(json.toString());
        return;
      }
      StringBuilder out = new StringBuilder();
      for (JsonObject map : json.getJsonArray("maps").getValuesAs(JsonObject.class)) { // NON-NLS
        out.append(map.getString("id")) // NON-NLS
            .append(": ")
            .append(map.getString("name")) // NON-NLS
            .append(" [")
            .append(map.getString("origin")) // NON-NLS
            .append("]\n");
      }
      print(out.toString().stripTrailing());
    }
  }

  /** The maps of a registry for a 2D view or a volume rendering, with their English names. */
  static JsonObject maps(ColorMapRegistry registry, String modality, boolean volume) {
    String code = modality == null ? null : modality.trim().toUpperCase(Locale.ROOT);
    JsonArrayBuilder array = JsonUtil.createArrayBuilder();
    for (ColorMap map : registry.query(ColorMapRegistry.Query.forModality(code, volume))) {
      JsonObjectBuilder json =
          JsonUtil.createObjectBuilder()
              .add("id", map.id()) // NON-NLS
              .add(
                  "name", // NON-NLS
                  BuiltInNames.source(BuiltInNames.COLOR_MAP, map.id(), map.name()));
      JsonUtil.addIfPresent(
          json,
          "category", // NON-NLS
          BuiltInNames.source(BuiltInNames.COLOR_MAP_CATEGORY, map.category()));
      Origin origin = registry.origin(map);
      json.add(
          "origin", // NON-NLS
          origin == null ? "" : origin.name().toLowerCase(Locale.ROOT).replace('_', '-'));
      if (!map.modalities().isEmpty()) {
        json.add(
            "modalities", // NON-NLS
            JsonUtil.createArrayBuilder(new TreeSet<>(map.modalities())));
      }
      array.add(json.add("volume", map.lighting() != null)); // NON-NLS
    }
    return JsonUtil.createObjectBuilder().add("maps", array).build(); // NON-NLS
  }

  @Command(
      name = "status",
      description =
          "Whether color management is on, the display profile, and the profile and conversion of"
              + " a view.")
  static class Status extends AbstractVerb {
    @Mixin PaneOptions target;

    @Override
    protected void run() {
      print(GuiExecutor.invokeAndRethrow(() -> status(target)).toString());
    }
  }

  /** Exactly one way to choose the display profile. */
  static class DisplayChoice {
    @Option(
        names = "--display-profile",
        paramLabel = "<input-path>",
        description = "ICC profile file (.icc, .icm) of the display of this workstation.")
    InputPath file;

    @Option(names = "--srgb", description = "No display profile: the display is sRGB.")
    boolean srgb;
  }

  @Command(
      name = "set",
      description =
          "Switches color management or sets the display profile, then prints the status.")
  @Needs(Capability.FILE_READ)
  static class Set extends AbstractVerb {
    @Option(
        names = "--enabled",
        paramLabel = "<true|false>",
        arity = "1",
        description = "Convert color images to the display profile.")
    Boolean enabled;

    @ArgGroup(exclusive = true)
    DisplayChoice display;

    @Option(
        names = "--screen",
        paramLabel = "<id>",
        description =
            "A screen id of 'workspace:screens': --display-profile gives this monitor a profile"
                + " of its own, --auto takes it back.")
    String screen;

    @Option(
        names = "--auto",
        description = "With --screen: the monitor follows the display profile again.")
    boolean useDefault;

    @Override
    protected void run() throws IOException {
      if (enabled == null && display == null && !useDefault) {
        throw invalid("Give --enabled, --display-profile, --srgb or --screen with --auto");
      }
      if (useDefault && (screen == null || display != null)) {
        throw invalid("--auto goes with --screen, without --display-profile or --srgb");
      }
      if (screen != null) {
        if (!ScreenRoles.devices().containsKey(screen)) {
          throw invalid("No screen " + screen + ": see 'workspace:screens'");
        }
        if (display != null && display.file == null) {
          throw invalid("--srgb is the display profile; give --screen a file or --auto");
        }
      }
      if (enabled != null && !DisplayColor.setEnabled(enabled)) {
        throw invalid("Color management is locked by the site configuration");
      }
      if (screen != null) {
        if (useDefault) {
          DisplayColor.resetScreenProfile(screen);
        } else if (display != null) {
          DisplayColor.setScreenProfile(screen, display.file.value());
        }
      } else if (display != null) {
        if (display.file != null) {
          DisplayColor.setDisplayProfile(display.file.value());
        } else if (!DisplayColor.resetDisplayProfile()) {
          throw invalid("The display profile is locked by the site configuration");
        }
      }
      print(GuiExecutor.invokeAndRethrow(() -> status(new PaneOptions())).toString());
    }
  }

  static JsonObject status(PaneOptions target) {
    JsonObjectBuilder body =
        JsonUtil.createObjectBuilder()
            .add("enabled", ColorManagement.isEnabled()) // NON-NLS
            .add("locked", Settings.isLocked(CoreSettings.DISPLAY_PROFILE)); // NON-NLS
    JsonObjectBuilder display = describe(ColorManagement.displayProfile());
    ColorManagement.displayProfileFile().ifPresent(f -> display.add("file", f.toString()));
    body.add("display", display); // NON-NLS
    JsonArrayBuilder screens = JsonUtil.createArrayBuilder();
    for (String id : ScreenRoles.devices().keySet()) {
      JsonObjectBuilder screen = JsonUtil.createObjectBuilder().add("id", id); // NON-NLS
      Optional<Path> file = ColorManagement.screenProfileFile(id);
      screen.add("own", file.isPresent()); // NON-NLS
      if (file.isPresent()) {
        screen.add("profile", describe(ColorManagement.displayProfile(id))); // NON-NLS
        screen.add("file", file.get().toString()); // NON-NLS
      }
      screens.add(screen);
    }
    body.add("screens", screens); // NON-NLS
    target
        .resolve()
        .ifPresent(
            view -> {
              Object value =
                  view.getDisplayOpManager()
                      .getParamValue(ColorProfileOp.OP_NAME, ColorProfileOp.P_SOURCE_PROFILE)
                      .orElse(null);
              IccProfile source = value instanceof IccProfile p ? p : null;
              String screenId = DisplayColor.screenId(view.getJComponent());
              JsonObjectBuilder v =
                  JsonUtil.createObjectBuilder()
                      .add(
                          "managed",
                          view.getDisplayOpManager()
                              .getNode(ColorProfileOp.OP_NAME)
                              .isPresent()) // NON-NLS
                      .add("source", describe(source == null ? IccProfile.SRGB : source)) // NON-NLS
                      .add("declared", source != null) // NON-NLS
                      .add(
                          "conversion", // NON-NLS
                          ColorManagement.toDisplay(source, screenId)
                              .kind()
                              .name()
                              .toLowerCase(Locale.ROOT));
              if (screenId != null) {
                v.add("screen", screenId); // NON-NLS
              }
              body.add("view", v); // NON-NLS
            });
    return body.build();
  }

  private static JsonObjectBuilder describe(IccProfile profile) {
    return JsonUtil.createObjectBuilder()
        .add("description", profile.description().orElse("")) // NON-NLS
        .add("srgb", ColorManagement.to(profile, IccProfile.SRGB).isIdentity()) // NON-NLS
        .add("class", profile.deviceClass()) // NON-NLS
        .add("colorSpace", profile.colorSpace().strip()) // NON-NLS
        .add("size", profile.size()) // NON-NLS
        .add("id", profile.id()); // NON-NLS
  }
}
