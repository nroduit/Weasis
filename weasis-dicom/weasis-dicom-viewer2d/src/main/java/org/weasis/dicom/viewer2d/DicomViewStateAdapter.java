/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.viewer2d;

import jakarta.json.JsonObject;
import jakarta.json.JsonObjectBuilder;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import javax.swing.SwingUtilities;
import org.dcm4che3.data.Tag;
import org.dcm4che3.img.lut.PresetWindowLevel;
import org.weasis.core.api.gui.util.ActionW;
import org.weasis.core.api.image.WindowOp;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.util.BuiltInNames;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.core.ui.editor.image.DefaultView2d;
import org.weasis.core.ui.editor.image.ImageViewerPlugin;
import org.weasis.core.ui.editor.image.ViewCanvas;
import org.weasis.core.ui.editor.image.ViewState;
import org.weasis.core.ui.editor.image.ViewState.Projection;
import org.weasis.core.ui.editor.image.ViewStateAdapter;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.PRSpecialElement;
import org.weasis.dicom.codec.SortSeriesStack;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.viewer2d.fusion.FusionController;
import org.weasis.dicom.viewer2d.fusion.FusionOp;
import org.weasis.dicom.viewer2d.fusion.FusionState;
import org.weasis.dicom.viewer2d.fusion.FusionWindow;
import org.weasis.dicom.viewer2d.mip.MipView;
import org.weasis.opencv.op.lut.ByteLut;
import org.weasis.opencv.op.lut.WlPresentation;

/**
 * Ids of the DICOM viewer for {@link org.weasis.core.ui.editor.image.ViewState}: configured
 * window/level presets by id (a preset the image itself carries by a slug of its name, as the
 * {@code view2d:preset} verb names it) and the stack orders of {@link SortSeriesStack}.
 */
final class DicomViewStateAdapter implements ViewStateAdapter<DicomImageElement> {

  static final DicomViewStateAdapter INSTANCE = new DicomViewStateAdapter();

  private DicomViewStateAdapter() {}

  /** A view of a dynamic series takes the phase of the image it is restored on. */
  @Override
  public void locate(
      ViewCanvas<DicomImageElement> view, org.weasis.core.ui.editor.image.ViewState.ViewData data) {
    if (!(view instanceof View2d v) || v.getTimeAxis() == null || data.instance() == null) {
      return;
    }
    for (DicomImageElement image : v.getSeries().getMedias(null, null)) {
      if (data.instance().equals(TagD.getTagValue(image, Tag.SOPInstanceUID, String.class))
          && (data.frame() == null
              || !(image.getKey() instanceof Integer key)
              || key + 1 == data.frame())) {
        int phase = v.getTimeAxis().phaseOf(image);
        if (phase > 0 && v.showPhase(phase) && v.getEventManager() instanceof EventManager m) {
          m.refreshTimeControls();
        }
        return;
      }
    }
  }

  @Override
  public Optional<String> phase(ViewCanvas<DicomImageElement> view) {
    return view instanceof View2d v && v.getTimeAxis() != null
        ? Optional.of(Integer.toString(v.getPhase()))
        : Optional.empty();
  }

  @Override
  public void locatePhase(ViewCanvas<DicomImageElement> view, String phase) {
    if (!(view instanceof View2d v)
        || v.getTimeAxis() == null
        || phase == null
        || !(v.getEventManager() instanceof EventManager manager)) {
      return;
    }
    org.weasis.dicom.codec.TimeAxis axis = v.getTimeAxis();
    String name = phase.trim().toLowerCase(java.util.Locale.ROOT);
    switch (name) {
      case "first" -> show(v, 1, manager); // NON-NLS
      case "last" -> show(v, axis.size(), manager); // NON-NLS
      case "peak" -> showPeak(v, axis, manager); // NON-NLS
      default -> {
        try {
          show(v, Integer.parseInt(name), manager);
        } catch (NumberFormatException e) {
          // an unknown name: the view stays on its phase
        }
      }
    }
  }

  /** The view alone goes to the phase: the cells of a layout each have their own. */
  private static void show(View2d view, int phase, EventManager manager) {
    if (view.showPhase(phase)) {
      manager.refreshTimeControls();
      view.getJComponent().repaint();
    }
  }

  /**
   * Shows the phase whose image differs the most from the baseline, measured on the whole image of
   * the middle slice: every phase is read, so off the event thread, and the view changes when the
   * answer comes if it still shows that series.
   */
  private static void showPeak(
      View2d view, org.weasis.dicom.codec.TimeAxis axis, EventManager manager) {
    int slice = axis.phase(1).count() / 2;
    Thread.ofVirtual()
        .name("time-axis-peak") // NON-NLS
        .start(
            () -> {
              org.weasis.dicom.codec.TimeCurve curve =
                  TimeCurveSampler.sample(axis, slice, null, "image", null); // NON-NLS
              org.weasis.dicom.codec.TimeCurve.Derived derived =
                  curve == null ? null : curve.derived();
              if (derived == null) {
                return;
              }
              org.weasis.core.api.gui.util.GuiExecutor.execute(
                  () -> {
                    if (view.getTimeAxis() == axis) {
                      show(view, derived.peakPhase(), manager);
                    }
                  });
            });
  }

  @Override
  public Optional<String> presetId(Object preset) {
    return preset instanceof PresetWindowLevel p ? Optional.of(idOf(p)) : Optional.empty();
  }

  @Override
  public Optional<Object> preset(ViewCanvas<DicomImageElement> view, String id) {
    DicomImageElement image = view.getImage();
    if (image == null || id == null) {
      return Optional.empty();
    }
    WlPresentation wlp =
        view.getDisplayOpManager().getNode(WindowOp.OP_NAME).stream()
            .filter(WindowOp.class::isInstance)
            .map(node -> ((WindowOp) node).getWlPresentation())
            .findFirst()
            .orElse(null);
    return image.getPresetList(wlp).stream()
        .filter(p -> id.equalsIgnoreCase(idOf(p)) || id.equalsIgnoreCase(p.getName()))
        .findFirst()
        .map(Object.class::cast);
  }

  /** A presentation state applied to the image sets its own zoom, orientation and rendering. */
  @Override
  public boolean ownsPresentation(ViewCanvas<DicomImageElement> view) {
    return view.getActionValue(ActionW.PR_STATE.cmd()) instanceof PRSpecialElement;
  }

  @Override
  public Optional<String> sortKey(Comparator<?> comparator) {
    return SortSeriesStack.keyOf(comparator);
  }

  @Override
  public Optional<Comparator<DicomImageElement>> sort(String key) {
    return SortSeriesStack.fromKey(key).map(Comparator.class::cast);
  }

  @Override
  public Optional<ViewState.Blend> blend(ViewCanvas<DicomImageElement> view) {
    FusionState fusion = FusionController.snapshot(view);
    if (fusion == null) {
      return Optional.empty();
    }
    MediaSeries<DicomImageElement> overlay = fusion.series();
    Object id = overlay.getTagValue(overlay.getTagID());
    JsonObjectBuilder params =
        JsonUtil.createObjectBuilder()
            .add("baseOpacity", fusion.baseOpacity()) // NON-NLS
            .add("overlayOpacity", fusion.overlayOpacity()); // NON-NLS
    if (fusion.lut() != null) {
      params.add(
          "colorMap", // NON-NLS
          fusion.lut().source() != null ? fusion.lut().source().id() : fusion.lut().name());
    }
    FusionWindow window = fusion.window();
    if (window != null) {
      JsonObjectBuilder w =
          JsonUtil.createObjectBuilder()
              .add("min", window.min()) // NON-NLS
              .add("max", window.max()) // NON-NLS
              .add("factor", window.displayFactor()); // NON-NLS
      if (window.displayUnit() != null) {
        w.add("unit", window.displayUnit()); // NON-NLS
      }
      params.add("window", w); // NON-NLS
    }
    return Optional.of(new ViewState.Blend(id == null ? null : id.toString(), params.build()));
  }

  @Override
  public void clearBlend(ViewCanvas<DicomImageElement> view) {
    FusionController.clear(view);
  }

  /**
   * Blends the overlay with the stored map, window and opacities; the fusion volume is built again
   * for the pane, as when the user picks the overlay.
   */
  @Override
  public void blend(
      ViewCanvas<DicomImageElement> view, MediaSeries<DicomImageElement> overlay, JsonObject p) {
    ByteLut lut =
        Optional.ofNullable(p.getString("colorMap", null)) // NON-NLS
            .flatMap(ViewState::colorMapOf)
            .orElse(null);
    JsonObject w = p.getJsonObject("window"); // NON-NLS
    FusionWindow window =
        w == null
            ? null
            : new FusionWindow(
                w.getJsonNumber("min").doubleValue(), // NON-NLS
                w.getJsonNumber("max").doubleValue(), // NON-NLS
                w.containsKey("factor") ? w.getJsonNumber("factor").doubleValue() : 1, // NON-NLS
                w.getString("unit", null)); // NON-NLS
    double base =
        p.containsKey("baseOpacity") // NON-NLS
            ? p.getJsonNumber("baseOpacity").doubleValue() // NON-NLS
            : FusionOp.DEFAULT_BASE_OPACITY;
    double over =
        p.containsKey("overlayOpacity") // NON-NLS
            ? p.getJsonNumber("overlayOpacity").doubleValue() // NON-NLS
            : FusionOp.DEFAULT_OVERLAY_OPACITY;
    FusionController.applyState(
        List.of(view), new FusionState(overlay, lut, window, base, over, null));
  }

  /** A MIP view projects: its type and the slab, in images and in mm when the spacing is known. */
  @Override
  public Optional<Projection> projection(ViewCanvas<DicomImageElement> view) {
    if (!(view instanceof MipView mip)
        || !(mip.getActionValue(MipView.MIP.cmd()) instanceof MipView.Type type)
        || type == MipView.Type.NONE
        || !(mip.getActionValue(MipView.MIP_THICKNESS.cmd()) instanceof Integer extent)) {
      return Optional.empty();
    }
    double mm = MipView.slabThickness(mip.getSeries(), extent);
    return Optional.of(new Projection(type.name(), extent, mm > 0 ? mm : null));
  }

  /**
   * Puts a MIP view in the pane when the view is not one yet and builds the slab; a series too
   * short to project, or a pane outside a viewer, keeps the view as it is.
   */
  @Override
  public ViewCanvas<DicomImageElement> project(
      ViewCanvas<DicomImageElement> view, Projection projection) {
    MediaSeries<DicomImageElement> series = view.getSeries();
    MipView.Type type = projectionType(projection.type());
    if (series == null
        || type == MipView.Type.NONE
        || series.size(null) < DefaultView2d.MINIMAL_IMAGES_FOR_3D) {
      return view;
    }
    MipView mip;
    if (view instanceof MipView m) {
      mip = m;
    } else {
      @SuppressWarnings("unchecked")
      ImageViewerPlugin<DicomImageElement> container =
          (ImageViewerPlugin<DicomImageElement>)
              SwingUtilities.getAncestorOfClass(ImageViewerPlugin.class, view.getJComponent());
      if (container == null) {
        return view;
      }
      mip = MipView.swapIn(EventManager.getInstance(), container, view);
      if (mip == null) {
        return view;
      }
    }
    int extent =
        projection.extent() != null
            ? Math.max(1, projection.extent())
            : MipView.slabExtent(
                series, projection.thickness() == null ? 0 : projection.thickness());
    mip.setActionsInView(MipView.MIP.cmd(), type);
    mip.setActionsInView(MipView.MIP_THICKNESS.cmd(), extent);
    MipView.buildMip(mip);
    return mip;
  }

  private static MipView.Type projectionType(String type) {
    try {
      return MipView.Type.valueOf(type.toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException e) {
      return MipView.Type.MAX;
    }
  }

  /** The configured id, or one derived from the name for a preset the image itself carries. */
  static String idOf(PresetWindowLevel preset) {
    if (StringUtil.hasText(preset.getId())) {
      return preset.getId();
    }
    return slugOf(preset.getName());
  }

  /** Lower case letters and digits, each other run as one dash, without a dash at either end. */
  static String slugOf(String name) {
    return BuiltInNames.slug(name);
  }
}
