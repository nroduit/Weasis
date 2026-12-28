/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.viewer2d;

import jakarta.json.JsonArray;
import jakarta.json.JsonArrayBuilder;
import jakarta.json.JsonException;
import jakarta.json.JsonObject;
import jakarta.json.JsonObjectBuilder;
import jakarta.json.JsonReader;
import jakarta.json.JsonString;
import jakarta.json.JsonValue;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.awt.image.RenderedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.dcm4che3.data.Tag;
import org.dcm4che3.img.lut.PresetWindowLevel;
import org.pf4j.Extension;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.command.AbstractVerb;
import org.weasis.core.api.command.CanvasRect;
import org.weasis.core.api.command.CommandContext;
import org.weasis.core.api.command.CommandError;
import org.weasis.core.api.command.CommandExtension;
import org.weasis.core.api.command.CommandFailure;
import org.weasis.core.api.command.Definition;
import org.weasis.core.api.command.Degrees;
import org.weasis.core.api.command.GraphicId;
import org.weasis.core.api.command.GridId;
import org.weasis.core.api.command.ImageIndex;
import org.weasis.core.api.command.ImagePoint;
import org.weasis.core.api.command.ImagePolygon;
import org.weasis.core.api.command.ImageRect;
import org.weasis.core.api.command.InputPath;
import org.weasis.core.api.command.LayerName;
import org.weasis.core.api.command.ListOptions;
import org.weasis.core.api.command.Magnification;
import org.weasis.core.api.command.OutputPath;
import org.weasis.core.api.command.PaneIndex;
import org.weasis.core.api.command.Produces;
import org.weasis.core.api.command.ResultSchema;
import org.weasis.core.api.command.Returns;
import org.weasis.core.api.command.SemanticType;
import org.weasis.core.api.command.Since;
import org.weasis.core.api.command.ViewId;
import org.weasis.core.api.command.WindowCenter;
import org.weasis.core.api.command.WindowWidth;
import org.weasis.core.api.gui.layout.MigLayoutModel;
import org.weasis.core.api.gui.util.ActionW;
import org.weasis.core.api.gui.util.CineClock;
import org.weasis.core.api.gui.util.CinePlayer;
import org.weasis.core.api.gui.util.CineTimeline;
import org.weasis.core.api.gui.util.ComboItemListener;
import org.weasis.core.api.gui.util.Feature;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.gui.util.SliderChangeListener;
import org.weasis.core.api.gui.util.SliderCineListener;
import org.weasis.core.api.gui.util.ToggleButtonListener;
import org.weasis.core.api.image.OpManager;
import org.weasis.core.api.image.util.Unit;
import org.weasis.core.api.media.data.IdentityMask;
import org.weasis.core.api.media.data.ImageElement;
import org.weasis.core.api.media.data.MaskingProfile;
import org.weasis.core.api.media.data.MediaElement;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.provenance.Provenance;
import org.weasis.core.api.service.AuditLog;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.core.ui.docking.ws.WorkspaceManager;
import org.weasis.core.ui.editor.SeriesResolver;
import org.weasis.core.ui.editor.image.DefaultView2d;
import org.weasis.core.ui.editor.image.DisplayProfile;
import org.weasis.core.ui.editor.image.HangingLayout;
import org.weasis.core.ui.editor.image.HistogramData;
import org.weasis.core.ui.editor.image.ImageRegionStatistics;
import org.weasis.core.ui.editor.image.ImageViewerEventManager;
import org.weasis.core.ui.editor.image.ImageViewerPlugin;
import org.weasis.core.ui.editor.image.MouseActionType;
import org.weasis.core.ui.editor.image.MouseActions;
import org.weasis.core.ui.editor.image.MouseButton;
import org.weasis.core.ui.editor.image.PixelInfo;
import org.weasis.core.ui.editor.image.SynchEvent;
import org.weasis.core.ui.editor.image.SynchView;
import org.weasis.core.ui.editor.image.ViewCanvas;
import org.weasis.core.ui.editor.image.ViewDisplayState;
import org.weasis.core.ui.editor.image.ViewState;
import org.weasis.core.ui.editor.image.ViewTransferHandler;
import org.weasis.core.ui.editor.image.ViewerToolBar;
import org.weasis.core.ui.editor.image.ViewportPane;
import org.weasis.core.ui.editor.image.export.CaptureScope;
import org.weasis.core.ui.editor.image.export.CineFrameSource;
import org.weasis.core.ui.editor.image.export.FrameGrabber;
import org.weasis.core.ui.editor.image.export.FrameSink;
import org.weasis.core.ui.editor.image.export.FrameSinkFactory;
import org.weasis.core.ui.editor.image.export.ViewCapture;
import org.weasis.core.ui.model.AbstractGraphicModel;
import org.weasis.core.ui.model.GraphicModel;
import org.weasis.core.ui.model.graphic.Graphic;
import org.weasis.core.ui.model.graphic.GraphicArea;
import org.weasis.core.ui.model.graphic.imp.AnnotationGraphic;
import org.weasis.core.ui.model.graphic.imp.angle.AngleToolGraphic;
import org.weasis.core.ui.model.graphic.imp.area.EllipseGraphic;
import org.weasis.core.ui.model.graphic.imp.area.ObliqueRectangleGraphic;
import org.weasis.core.ui.model.graphic.imp.area.PolygonGraphic;
import org.weasis.core.ui.model.graphic.imp.area.ThreePointsCircleGraphic;
import org.weasis.core.ui.model.graphic.imp.line.LineGraphic;
import org.weasis.core.ui.model.graphic.imp.line.PolylineGraphic;
import org.weasis.core.ui.model.layer.GraphicLayer;
import org.weasis.core.ui.model.layer.LayerType;
import org.weasis.core.ui.model.layer.imp.DefaultLayer;
import org.weasis.core.ui.model.utils.GraphicUndoHistory;
import org.weasis.core.ui.model.utils.ImageStatistics;
import org.weasis.core.ui.model.utils.bean.MeasureItem;
import org.weasis.core.ui.model.utils.bean.Measurement;
import org.weasis.core.ui.model.utils.bean.MeasurementVocabulary;
import org.weasis.core.ui.model.utils.bean.PanPoint;
import org.weasis.core.ui.model.utils.exceptions.InvalidShapeException;
import org.weasis.dicom.codec.DicomImageElement;
import org.weasis.dicom.codec.PixelAttestation;
import org.weasis.dicom.codec.PixelPrivacy;
import org.weasis.dicom.codec.Redaction;
import org.weasis.dicom.codec.SortSeriesStack;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.TimeAxis;
import org.weasis.dicom.codec.TimeCurve;
import org.weasis.dicom.codec.TimeMaps;
import org.weasis.dicom.codec.display.PresetNames;
import org.weasis.dicom.explorer.SeriesUid;
import org.weasis.dicom.viewer2d.fusion.FusionController;
import org.weasis.dicom.viewer2d.fusion.FusionOp;
import org.weasis.dicom.viewer2d.fusion.FusionState;
import org.weasis.dicom.viewer2d.mip.MipView;
import org.weasis.dicom.viewer2d.mip.Slab;
import picocli.CommandLine.ArgGroup;
import picocli.CommandLine.Command;
import picocli.CommandLine.ITypeConverter;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.TypeConversionException;

/** Command namespace {@code view2d}: display of a 2D DICOM view. */
@Extension
@Command(
    name = "view2d",
    description =
        "Display of a 2D DICOM view: zoom, window/level, pan, scrolling, grid, mouse action, "
            + "and the agent verbs capture, stats, probe, profile and measure. Every verb works on the pane given "
            + "by --view and --pane, the selected one by default, and returns its display state.",
    subcommands = {
      View2dCommands.Undo.class,
      View2dCommands.Redo.class,
      View2dCommands.Zoom.class,
      View2dCommands.WindowLevelVerb.class,
      View2dCommands.Pan.class,
      View2dCommands.Scroll.class,
      View2dCommands.Cine.class,
      View2dCommands.Phase.class,
      View2dCommands.TimeAxisVerb.class,
      View2dCommands.TimeTiles.class,
      View2dCommands.Curve.class,
      View2dCommands.TimeMap.class,
      View2dCommands.Sort.class,
      View2dCommands.Fusion.class,
      View2dCommands.Grid.class,
      View2dCommands.Viewport.class,
      View2dCommands.Hang.class,
      View2dCommands.MouseAction.class,
      View2dCommands.Reset.class,
      View2dCommands.Sync.class,
      View2dCommands.Preset.class,
      View2dCommands.Rotate.class,
      View2dCommands.Flip.class,
      View2dCommands.SlabVerb.class,
      View2dCommands.Capture.class,
      View2dCommands.ExportCine.class,
      View2dCommands.Stats.class,
      View2dCommands.Probe.class,
      View2dCommands.Profile.class,
      View2dCommands.Measure.class,
      View2dCommands.Annotate.class,
      View2dCommands.Graphics.class,
      View2dCommands.Match.class,
      View2dCommands.ClearAi.class
    })
public class View2dCommands implements CommandExtension {
  private static final Logger LOGGER = LoggerFactory.getLogger(View2dCommands.class);

  @Override
  public List<org.weasis.core.api.command.Term> getTerms() {
    return List.of(
        org.weasis.core.api.command.Term.of(
            "thickness", "the depth of a thick slab around its center, in millimeters"), // NON-NLS
        org.weasis.core.api.command.Term.of(
            "axis", // NON-NLS
            "what a cine loop plays through: the slices of a series, or its phases over time"),
        org.weasis.core.api.command.Term.of(
            "baseline", // NON-NLS
            // the same words as the wave namespace: one word has one definition
            "the level a signal is read from: the slow wander of an ECG a display filter removes,"
                + " or the mean of the leading phases of a curve over time"),
        org.weasis.core.api.command.Term.of(
            "peak", "the value of a curve over time the furthest from its baseline"), // NON-NLS
        org.weasis.core.api.command.Term.of(
            "enhancement", // NON-NLS
            "the peak of a curve over time relative to its baseline, in percent"),
        org.weasis.core.api.command.Term.of(
            "wash", // NON-NLS
            "wash-in is the steepest change of a curve over time up to its peak, wash-out its"
                + " change from the peak to the last phase"),
        org.weasis.core.api.command.Term.of(
            "pattern", // NON-NLS
            "how a curve over time goes on after its peak: persistent, plateau or washout"),
        org.weasis.core.api.command.Term.of(
            "threshold", // NON-NLS
            "the baseline value under which a pixel of a map over time has no meaning and is 0"),
        org.weasis.core.api.command.Term.of(
            "relative", "a value given in percent of the baseline of its curve"), // NON-NLS
        org.weasis.core.api.command.Term.of(
            "deviation", "the standard deviation of the values of a region"), // NON-NLS
        org.weasis.core.api.command.Term.of(
            "link", // NON-NLS
            "what makes the cine loops of several panes show the same image together"));
  }

  @Override
  public String getNamespace() {
    return "view2d"; // NON-NLS
  }

  @Override
  public boolean isRelevantFor(String viewerTypeId) {
    return viewerTypeId != null && !"3d".equals(viewerTypeId); // NON-NLS
  }

  @Override
  public Object getCommandModel() {
    return this;
  }

  /**
   * The shared action of the selected 2D viewer, from its own event manager: the DICOM viewer or
   * the default viewer of plain images (verbs that change a pane select it first).
   */
  static <T> T action(Feature<T> feature) {
    return selectedContainer()
        .getEventManager()
        .getAction(feature)
        .orElseThrow(
            () ->
                new IllegalStateException(
                    "Not available in this viewer: " + feature.cmd())); // NON-NLS
  }

  /**
   * The selected 2D viewer: the selected view of the workspace when it shows 2D panes (DICOM or
   * plain images), else the last DICOM 2D viewer.
   */
  @SuppressWarnings("unchecked")
  static ImageViewerPlugin<DicomImageElement> selectedContainer() {
    ImageViewerPlugin<DicomImageElement> container =
        GuiUtils.getUICore()
            .getSelectedPlugin()
            .filter(View2dCommands::is2dViewer)
            .map(p -> (ImageViewerPlugin<DicomImageElement>) p)
            .orElseGet(() -> EventManager.getInstance().getSelectedView2dContainer());
    if (container == null) {
      throw new IllegalStateException("No 2D viewer selected");
    }
    return container;
  }

  private static boolean is2dViewer(Object plugin) {
    return plugin instanceof ImageViewerPlugin<?> viewer
        && viewer.getEventManager() != null
        && viewer.getSelectedViewCanvas() instanceof DefaultView2d<?>;
  }

  @SuppressWarnings("unchecked")
  static ImageViewerPlugin<DicomImageElement> containerOf(String id) {
    WorkspaceManager manager = GuiUtils.getUICore().getWorkspaceManager();
    if (manager == null) {
      throw new IllegalStateException("No workspace available");
    }
    return manager
        .findView(id)
        .filter(ImageViewerPlugin.class::isInstance)
        .map(v -> (ImageViewerPlugin<DicomImageElement>) v)
        .orElseThrow(
            () ->
                CommandFailure.unknownHandle(
                    "Unknown 2D viewer id: " + id, "workspace:list")); // NON-NLS
  }

  /** A resolved pane: the viewer that owns it and the canvas itself. */
  public record Target(
      ImageViewerPlugin<DicomImageElement> container, DefaultView2d<DicomImageElement> view) {}

  /**
   * Makes a pane the selected one before a change: the shared actions, the toolbars and the
   * window/level range then apply to it, exactly as after a click. Verbs that only read the state
   * leave the selection alone.
   */
  public static void focus(Target target) {
    focus(target.container());
    if (target.container().getSelectedViewCanvas() != target.view()) {
      target.container().setSelectedImagePane(target.view());
    }
  }

  static void focus(ImageViewerPlugin<DicomImageElement> container) {
    ImageViewerEventManager<DicomImageElement> manager = container.getEventManager();
    if (manager == null || manager.getSelectedView2dContainer() != container) {
      container.setSelectedAndGetFocus();
      container.setSelected(true);
    }
  }

  /** Selects the target viewer: an id from 'workspace:list', else the selected viewer. */
  public static class ViewerOptions {
    @Option(
        names = "--view",
        paramLabel = "<view-id>",
        description = "View id from 'workspace:list' (default: the selected view).")
    ViewId viewId;

    ImageViewerPlugin<DicomImageElement> resolve() {
      return viewId == null ? selectedContainer() : containerOf(viewId.value());
    }
  }

  /** Selects the target 2D pane: a viewer from 'workspace:list' and a pane of its layout. */
  public static class ViewOptions {
    @Mixin ViewerOptions viewer;

    @Option(
        names = "--pane",
        paramLabel = "<pane-index>",
        description = "Pane index in the grid of the view, from 1 (default: the selected pane).")
    PaneIndex pane;

    public Target resolve() {
      ImageViewerPlugin<DicomImageElement> container = viewer.resolve();
      ViewCanvas<DicomImageElement> canvas;
      if (pane == null) {
        canvas = container.getSelectedViewCanvas();
      } else {
        List<ViewCanvas<DicomImageElement>> panels = container.getImagePanels();
        if (pane.value() > panels.size()) {
          throw new IllegalArgumentException(
              "Pane index out of range: " + pane + " (" + panels.size() + " panes)");
        }
        canvas = panels.get(pane.toOffset());
      }
      if (!(canvas instanceof DefaultView2d<DicomImageElement> view)) {
        throw new IllegalStateException("The pane is not a 2D image view");
      }
      return new Target(container, view);
    }

    /**
     * The pane and the image it shows; an empty pane is an error for the verbs that read pixels.
     */
    public Target withImage() {
      Target target = resolve();
      if (target.view().getImage() == null) {
        throw new IllegalStateException("No image displayed in the pane");
      }
      return target;
    }

    public DefaultView2d<DicomImageElement> view() {
      return withImage().view();
    }
  }

  /**
   * A verb that changes, or only reports, the display of one pane: it echoes the state of the pane
   * it resolved, and a call with no argument reports it without changing anything.
   */
  abstract static class DisplayVerb extends AbstractVerb {
    @Mixin ViewOptions target;

    @Override
    protected void run() {
      boolean change = hasChange();
      if (change) {
        validate();
      }
      JsonObject state =
          GuiExecutor.invokeAndRethrow(
              () -> {
                Target resolved = target.resolve();
                if (change) {
                  focus(resolved);
                  apply(resolved);
                }
                return ViewDisplayState.of(resolved.container(), resolved.view());
              });
      print(isJson() ? state.toString() : ViewDisplayState.text(state));
    }

    /** Whether the call carries a change; without one the verb only reports the state. */
    abstract boolean hasChange();

    /** Checks the combination of arguments before any viewer is touched. */
    void validate() {
      // nothing to check by default
    }

    abstract void apply(Target target);
  }

  /** A verb that changes, or only reports, a whole viewer: layout and synchronization. */
  abstract static class ViewerVerb extends AbstractVerb {
    @Mixin ViewerOptions target;

    @Override
    protected void run() {
      boolean change = hasChange();
      if (change) {
        validate();
      }
      JsonObject state =
          GuiExecutor.invokeAndRethrow(
              () -> {
                ImageViewerPlugin<DicomImageElement> container = target.resolve();
                if (change) {
                  focus(container);
                  apply(container);
                }
                return ViewDisplayState.ofViewer(container);
              });
      print(isJson() ? state.toString() : ViewDisplayState.textViewer(state));
    }

    abstract boolean hasChange();

    /** Checks the combination of arguments before any viewer is touched. */
    void validate() {
      // nothing to check by default
    }

    abstract void apply(ImageViewerPlugin<DicomImageElement> container);
  }

  /** How a zoom fits the image in the pane, when no magnification is given. */
  /** What a capture frames: the pane as displayed, or the image alone at its own size. */
  enum CaptureFrame {
    CANVAS,
    IMAGE;

    @Override
    public String toString() {
      return name().toLowerCase(Locale.ROOT);
    }
  }

  /** An on/off switch of an option that otherwise follows what is displayed. */
  enum Toggle {
    ON,
    OFF;

    @Override
    public String toString() {
      return name().toLowerCase(Locale.ROOT);
    }
  }

  enum ZoomFit {
    /** The zoom the preferences give to a newly opened image. */
    DEFAULT(0.0),
    /** One image pixel per screen pixel of the display. */
    REAL_SIZE(-100.0),
    /** The whole image in the pane. */
    BEST_FIT(-200.0);

    private final double command;

    ZoomFit(double command) {
      this.command = command;
    }

    /** The value the view understands, kept out of the surface (it was the 4.x magic number). */
    double command() {
      return command;
    }

    @Override
    public String toString() {
      return name().toLowerCase(Locale.ROOT).replace('_', '-');
    }
  }

  /** How much to zoom: a magnification, a fit, or a number of steps on the slider. */
  static class ZoomChoice {
    Magnification set;
    ZoomFit fit;
    Integer steps;

    @Option(
        names = "--set",
        paramLabel = "<magnification>",
        description = "Magnification, 1 being one image pixel per canvas pixel.")
    void setMagnification(Magnification value) {
      this.set = value;
    }

    @Option(
        names = "--fit",
        paramLabel = "<zoom-fit>",
        description = "default, real-size or best-fit.")
    void setFit(ZoomFit value) {
      this.fit = value;
    }

    @Option(
        names = "--by",
        paramLabel = "<steps>",
        description = "Moves the zoom slider by this many steps, negative to zoom out.")
    void setSteps(Integer value) {
      this.steps = value;
    }
  }

  @Command(
      name = "zoom",
      description =
          "Changes the zoom of a pane and returns its display state; with no argument the state is "
              + "returned unchanged.")
  static class Zoom extends DisplayVerb {
    @ArgGroup(exclusive = true)
    ZoomChoice choice;

    @Override
    boolean hasChange() {
      return choice != null;
    }

    @Override
    void apply(Target target) {
      SliderChangeListener zoom = action(ActionW.ZOOM);
      if (choice.set != null) {
        // Sent as given, within the range: the steps of the slider would round it (2 into 2.005)
        double scale =
            Math.clamp(
                choice.set.value(),
                zoom.toModelValue(zoom.getSliderMin()),
                zoom.toModelValue(zoom.getSliderMax()));
        zoom.setRealValue(scale, false);
        target
            .container()
            .getEventManager()
            .firePropertyChange(
                ActionW.SYNCH.cmd(),
                null,
                new SynchEvent(target.view(), ActionW.ZOOM.cmd(), scale));
      } else if (choice.fit != null) {
        // A fit is not a slider value: the view computes it, so it goes straight to the pane.
        target
            .container()
            .getEventManager()
            .firePropertyChange(
                ActionW.SYNCH.cmd(),
                null,
                new SynchEvent(target.view(), ActionW.ZOOM.cmd(), choice.fit.command()));
      } else if (choice.steps != null) {
        zoom.setSliderValue(zoom.getSliderValue() + choice.steps);
      }
    }
  }

  /** Absolute window and level, both required together. */
  static class WindowLevel {
    @Option(
        names = "--window",
        required = true,
        paramLabel = "<window-width>",
        description = "Width of the window, in the unit of the pixels.")
    @Since("5.0")
    WindowWidth window;

    @Option(
        names = "--level",
        required = true,
        paramLabel = "<window-center>",
        description = "Centre of the window, in the unit of the pixels.")
    @Since("5.0")
    WindowCenter level;
  }

  @Command(
      name = "window-level",
      description =
          "Window and level of a pane: absolute with --window and --level, relative with "
              + "--window-by and --level-by in slider steps (range 4096). With no argument the "
              + "state is returned unchanged.")
  static class WindowLevelVerb extends DisplayVerb {
    @ArgGroup(exclusive = false)
    WindowLevel absolute;

    @Option(
        names = "--window-by",
        paramLabel = "<steps>",
        description = "Widens the window by this many slider steps, negative to narrow it.")
    @Since("5.0")
    Integer windowBy;

    @Option(
        names = "--level-by",
        paramLabel = "<steps>",
        description = "Raises the level by this many slider steps, negative to lower it.")
    @Since("5.0")
    Integer levelBy;

    @Override
    boolean hasChange() {
      return absolute != null || windowBy != null || levelBy != null;
    }

    @Override
    void validate() {
      boolean relative = windowBy != null || levelBy != null;
      if (absolute == null && !relative || absolute != null && relative) {
        throw invalid("Give --window and --level, or --window-by and --level-by");
      }
    }

    @Override
    void apply(Target target) {
      SliderChangeListener window = action(ActionW.WINDOW);
      SliderChangeListener level = action(ActionW.LEVEL);
      if (absolute != null) {
        window.setRealValue(absolute.window.value());
        level.setRealValue(absolute.level.value());
        return;
      }
      if (windowBy != null) {
        window.setSliderValue(window.getSliderValue() + windowBy);
      }
      if (levelBy != null) {
        level.setSliderValue(level.getSliderValue() + levelBy);
      }
    }
  }

  @Command(
      name = "pan",
      description =
          "Moves the image inside a pane by an offset in canvas pixels and returns its display "
              + "state; with no argument the state is returned unchanged.")
  static class Pan extends DisplayVerb {
    @Option(
        names = "--dx",
        paramLabel = "<canvas-pixels>",
        description = "Horizontal offset, positive to the right.")
    @Since("5.0")
    Integer dx;

    @Option(
        names = "--dy",
        paramLabel = "<canvas-pixels>",
        description = "Vertical offset, positive downwards.")
    @Since("5.0")
    Integer dy;

    @Override
    boolean hasChange() {
      return dx != null || dy != null;
    }

    @Override
    void apply(Target target) {
      PanPoint point = new PanPoint(PanPoint.State.MOVE, dx == null ? 0 : dx, dy == null ? 0 : dy);
      target.container().getEventManager().getAction(ActionW.PAN).ifPresent(a -> a.setPoint(point));
    }
  }

  /** Where to scroll: an image of the series, or a number of images from the current one. */
  static class ScrollChoice {
    ImageIndex image;
    Integer steps;

    @Option(names = "--image", paramLabel = "<image-index>", description = "Image to show, from 1.")
    void setImage(ImageIndex value) {
      this.image = value;
    }

    @Option(
        names = "--by",
        paramLabel = "<images>",
        description = "Moves by this many images, negative towards the first one.")
    void setSteps(Integer value) {
      this.steps = value;
    }
  }

  @Command(
      name = "scroll",
      description =
          "Moves through the images of the series a pane shows, and stops a cine loop that is "
              + "playing, so the pane stays on the image asked for; with no argument the current "
              + "position is returned unchanged.")
  static class Scroll extends DisplayVerb {
    @ArgGroup(exclusive = true)
    ScrollChoice choice;

    @Override
    boolean hasChange() {
      return choice != null;
    }

    @Override
    void apply(Target target) {
      SliderCineListener cine = action(ActionW.SCROLL_SERIES);
      if (!cine.isActionEnabled()) {
        throw new IllegalStateException("No series to scroll in the pane");
      }
      boolean overTime =
          target.container().getEventManager() instanceof EventManager manager
              && manager.playsOverTime(target.view());
      if (cine.isCining() && !overTime) {
        // a hanging protocol may have started the loop: the caller names an image, not a moment;
        // a loop over time goes on at the slice asked for
        cine.stop();
      }
      if (choice.image != null) {
        cine.setSliderValue(choice.image.value());
      } else if (choice.steps != null) {
        cine.setSliderValue(cine.getSliderValue() + choice.steps);
      }
    }
  }

  /** Where to go in time: a phase of the series, or a number of phases from the current one. */
  static class PhaseChoice {
    Integer phase;
    Integer steps;

    @Option(names = "--phase", paramLabel = "<phase>", description = "Phase to show, from 1.")
    void setPhase(Integer value) {
      this.phase = value;
    }

    @Option(
        names = "--by",
        paramLabel = "<phases>",
        description =
            "Moves by this many phases, negative towards the first one; a gated series wraps "
                + "around.")
    void setSteps(Integer value) {
      this.steps = value;
    }
  }

  @Command(
      name = "phase",
      description =
          "Moves a pane through time: shows another phase of a series acquired several times over "
              + "the same anatomy (dynamic contrast, perfusion, gated cardiac phases), at the "
              + "slice the pane is on. The window, the zoom and the graphics are kept, the panes "
              + "of the same series linked to it follow, and a loop playing over time is paused. "
              + "The state of the pane is returned with phase, phaseCount and time; with no "
              + "argument nothing changes. 'view2d:time-axis' lists the phases.")
  @Since("5.0")
  static class Phase extends DisplayVerb {
    @ArgGroup(exclusive = true)
    PhaseChoice choice;

    @Override
    boolean hasChange() {
      return choice != null;
    }

    @Override
    void validate() {
      if (choice.phase != null && choice.phase < 1) {
        throw invalid("--phase starts at 1");
      }
    }

    @Override
    void apply(Target target) {
      TimeAxis axis = EventManager.timeAxisOf(target.view());
      if (axis == null || !(target.container().getEventManager() instanceof EventManager manager)) {
        throw new IllegalStateException(
            "The series of the pane has no time axis ('view2d:time-axis' tells why)");
      }
      if (choice.phase != null && choice.phase > axis.size()) {
        throw new IllegalArgumentException(
            "The series has " + axis.size() + " phases, not " + choice.phase);
      }
      int current = EventManager.phaseOf(target.view());
      manager.stepPhase(
          target.view(), choice.phase != null ? choice.phase - current : choice.steps);
    }
  }

  @Command(
      name = "time-tiles",
      description =
          "Tile over time: the viewer takes a grid whose panes show the series of a pane at the "
              + "slice it is on and at successive phases. The panes scroll through the slices "
              + "together and keep their distance in time when one of them changes phase. The "
              + "state of the viewer is returned, each pane with its phase.")
  @Since("5.0")
  static class TimeTiles extends AbstractVerb {
    @Mixin ViewOptions target;

    @Option(
        names = "--panes",
        paramLabel = "<n>",
        description = "Number of panes, 2 to 12 and the phases of the series at most (default: 4).")
    int panes = 4;

    @Option(
        names = "--phase",
        paramLabel = "<phase>",
        description = "Phase of the first pane, from 1 (default: the phase the pane is on).")
    Integer phase;

    @Option(
        names = "--step",
        paramLabel = "<phases>",
        description = "Phases between two panes (default: 1).")
    int step = 1;

    @Override
    protected void run() {
      if (panes < 2 || panes > EventManager.MAX_TIME_TILES) {
        throw invalid("--panes is between 2 and " + EventManager.MAX_TIME_TILES);
      }
      if (step < 1) {
        throw invalid("--step is at least 1");
      }
      if (phase != null && phase < 1) {
        throw invalid("--phase starts at 1");
      }
      String body =
          GuiExecutor.invokeAndRethrow(
              () -> {
                Target resolved = target.resolve();
                TimeAxis axis = EventManager.timeAxisOf(resolved.view());
                if (axis == null
                    || !(resolved.container().getEventManager() instanceof EventManager manager)) {
                  throw new IllegalStateException(
                      "The series of the pane has no time axis ('view2d:time-axis' tells why)");
                }
                if (phase != null && phase > axis.size()) {
                  throw new IllegalArgumentException(
                      "The series has " + axis.size() + " phases, not " + phase);
                }
                focus(resolved.container());
                manager.tileOverTime(
                    resolved.view(),
                    panes,
                    phase != null ? phase : EventManager.phaseOf(resolved.view()),
                    step);
                JsonObject state = ViewDisplayState.ofViewer(resolved.container());
                return isJson() ? state.toString() : ViewDisplayState.textViewer(state);
              });
      print(body);
    }
  }

  @Command(
      name = "time-axis",
      description =
          "Lists the time axis of the series a pane shows: its phases with their number of images "
              + "and their position in time, what decided the grouping (provenance), the unit "
              + "(s from the origin, or ms from the R wave of a gated series) and whether the "
              + "pane is navigated along time. A series that stays a plain stack tells why in "
              + "plainReason.")
  @Since("5.0")
  static class TimeAxisVerb extends AbstractVerb {
    @Mixin ViewOptions target;

    @Override
    protected void run() {
      JsonObject result =
          GuiExecutor.invokeAndRethrow(
              () -> {
                Target resolved = target.resolve();
                MediaSeries<DicomImageElement> series = resolved.view().getSeries();
                if (series == null) {
                  throw new IllegalStateException("No series in the pane");
                }
                return describe(TimeAxis.of(series), EventManager.phaseOf(resolved.view()));
              });
      if (isJson()) {
        print(result.toString());
        return;
      }
      StringBuilder text = new StringBuilder();
      text.append(result.getInt("phaseCount")).append(" phase(s), "); // NON-NLS
      text.append(result.getString("grouping")).append(", ").append(result.getString("kind"));
      text.append(
          result.getBoolean("navigable")
              ? ""
              : " (plain stack: " // NON-NLS
                  + result.getString("plainReason", "")
                  + ")");
      for (JsonValue value : result.getJsonArray("phases")) { // NON-NLS
        JsonObject phase = value.asJsonObject();
        text.append('\n').append(phase.getInt("phase")).append('\t'); // NON-NLS
        text.append(phase.getInt("count")).append('\t').append(phase.getString("label", ""));
      }
      print(text.toString());
    }

    static JsonObject describe(TimeAxis axis, int current) {
      JsonArrayBuilder phases = JsonUtil.createArrayBuilder();
      for (TimeAxis.Phase phase : axis.phases()) {
        JsonObjectBuilder json =
            JsonUtil.createObjectBuilder()
                .add("phase", phase.index()) // NON-NLS
                .add("count", phase.count()); // NON-NLS
        if (phase.offset() != null && axis.hasTimes()) {
          json.add("time", Math.round(phase.offset() * 1000.0) / 1000.0); // NON-NLS
          json.add("label", axis.label(phase.index())); // NON-NLS
        }
        if (phase.time() != null) {
          json.add("timeOfDay", phase.time().toString()); // NON-NLS
        }
        phases.add(json);
      }
      JsonObjectBuilder json =
          JsonUtil.createObjectBuilder()
              .add("series", TimeAxis.uidOf(axis.series())) // NON-NLS
              .add("phaseCount", axis.size()) // NON-NLS
              .add("navigable", axis.isNavigable()) // NON-NLS
              .add("grouping", axis.grouping().name().toLowerCase(Locale.ROOT)) // NON-NLS
              .add("kind", axis.kind().name().toLowerCase(Locale.ROOT)) // NON-NLS
              .add("origin", axis.origin().name().toLowerCase(Locale.ROOT)); // NON-NLS
      if (axis.hasTimes()) {
        json.add("timeUnit", axis.kind() == TimeAxis.Kind.CARDIAC ? "ms" : "s"); // NON-NLS
      }
      if (axis.plainReason() != null) {
        json.add("plainReason", axis.plainReason()); // NON-NLS
      }
      if (current > 0) {
        json.add("phase", current); // NON-NLS
      }
      if (!axis.members().isEmpty()) {
        JsonArrayBuilder members = JsonUtil.createArrayBuilder();
        axis.members().forEach(m -> members.add(TimeAxis.uidOf(m)));
        json.add("members", members); // NON-NLS
      }
      return json.add("provenance", axis.provenance().toJsonBuilder()) // NON-NLS
          .add("phases", phases) // NON-NLS
          .build();
    }
  }

  @Command(
      name = "time-map",
      description =
          "Computes a map over time of the dynamic series of the pane, as a derived series of one "
              + "image per slice listed in its study: every pixel holds what the curve of that "
              + "pixel over the phases gives, by the definitions of view2d:curve. The maps are "
              + "peak-enhancement (percent of the baseline), time-to-peak (unit of the time "
              + "axis), wash-in (value per time unit) and wash-out (percent of the peak). A pixel "
              + "whose baseline is under the threshold is 0. The values are 32-bit floats. The "
              + "same map asked again is not computed again.")
  @Since("5.0")
  static class TimeMap extends AbstractVerb implements Returns {
    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field("series", String.class, "the Series Instance UID of the map") // NON-NLS
          .field("map", String.class, "the map computed") // NON-NLS
          .field("unit", String.class, "the unit of its values, when it has one") // NON-NLS
          .field("imageCount", int.class, "its number of images, one per slice") // NON-NLS
          .field("phaseCount", int.class, "the number of phases it was computed from") // NON-NLS
          .field("baselinePhases", int.class, "the leading phases averaged as baseline") // NON-NLS
          .field(
              "threshold",
              double.class,
              "the baseline value under which a pixel is 0, in the unit of the images") // NON-NLS
          .field(
              "minimum", double.class, "1st percentile of the middle image, zeros out") // NON-NLS
          .field("maximum", double.class, "99th percentile of the middle image") // NON-NLS
          .field("target", "object", "the pane the map is shown in, with --open") // NON-NLS
          .build();
    }

    @Mixin ViewOptions target;

    @Option(
        names = "--map",
        required = true,
        paramLabel = "<name>",
        description = "peak-enhancement, time-to-peak, wash-in or wash-out.")
    String map;

    @Option(
        names = "--baseline",
        paramLabel = "<phases>",
        description =
            "Number of leading phases whose mean is the baseline (default: the phases before the"
                + " injection when its time is known, else the first phase).")
    Integer baseline;

    @Option(
        names = "--threshold",
        paramLabel = "<percent>",
        description =
            "A pixel is 0 when its baseline is under this share of the largest baseline of the"
                + " middle slice (default: 10).")
    Double threshold;

    @Option(names = "--open", description = "Also shows the map in the pane.")
    boolean open;

    @Override
    protected void run() throws IOException {
      TimeMaps.Kind kind;
      try {
        kind = TimeMaps.Kind.of(map);
      } catch (IllegalArgumentException e) {
        throw invalid("--map is peak-enhancement, time-to-peak, wash-in or wash-out");
      }
      if (baseline != null && baseline < 1) {
        throw invalid("--baseline is at least 1");
      }
      if (threshold != null && (threshold < 0 || threshold > 100)) {
        throw invalid("--threshold is a percentage, from 0 to 100");
      }
      MediaSeries<DicomImageElement> series =
          GuiExecutor.invokeAndRethrow(
              () -> {
                DefaultView2d<DicomImageElement> view = target.withImage().view();
                CaptureGuard.requireReadablePixels(view);
                return view.getSeries();
              });
      // every image of the series is read: off the event thread
      TimeMapService.TimeMap built;
      try {
        built =
            TimeMapService.create(
                series,
                kind,
                baseline,
                threshold == null ? TimeMapService.DEFAULT_THRESHOLD_PERCENT : threshold);
      } catch (IllegalArgumentException e) {
        throw invalid(e.getMessage());
      }
      JsonObject shown =
          open
              ? GuiExecutor.invokeAndRethrow(
                  () -> {
                    focus(target.resolve());
                    return DerivedSeries.open(built.series());
                  })
              : null;
      JsonObjectBuilder json =
          JsonUtil.createObjectBuilder()
              .add("series", built.seriesUid()) // NON-NLS
              .add("map", built.kind().id()); // NON-NLS
      if (built.unit() != null) {
        json.add("unit", built.unit()); // NON-NLS
      }
      json.add("imageCount", built.slices()) // NON-NLS
          .add("phaseCount", built.phases()) // NON-NLS
          .add("baselinePhases", built.baselinePhases()) // NON-NLS
          .add("threshold", rounded(built.floor())) // NON-NLS
          .add("minimum", rounded(built.low())) // NON-NLS
          .add("maximum", rounded(built.high())); // NON-NLS
      if (shown != null) {
        json.add("target", shown); // NON-NLS
      }
      JsonObject result = json.build();
      if (isJson()) {
        print(result.toString());
      } else {
        print(
            built.kind().id()
                + " "
                + built.seriesUid()
                + ": "
                + built.slices()
                + " images from "
                + built.phases()
                + " phases");
      }
    }
  }

  @Command(
      name = "curve",
      description =
          "The values of a region over the phases of a dynamic series (time-intensity curve): the "
              + "region is measured at the slice the pane shows in every phase, on the stored "
              + "values through the modality lookup of each image, and the answer gives the mean, "
              + "minimum, maximum and standard deviation by phase with what is read from the "
              + "curve: baseline, peak, time to peak, enhancement, wash-in, wash-out and the "
              + "pattern after the peak (persistent, plateau, washout), which describes the curve "
              + "and concludes nothing about the tissue. --out also writes the curve as CSV.")
  @Since("5.0")
  static class Curve extends AbstractVerb implements Returns {
    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field("target", "object", "the view and pane the command resolved") // NON-NLS
          .field("phaseCount", int.class, "the number of phases") // NON-NLS
          .field("timeUnit", String.class, "s or ms; absent when times holds indexes") // NON-NLS
          .field("unit", String.class, "UCUM code of the value unit, when it has one") // NON-NLS
          .field("times", "array", "the position of each phase on the time axis") // NON-NLS
          .field("mean", "array", "the mean of the region by phase; null where unread") // NON-NLS
          .field("minimum", "array", "the smallest value of the region by phase") // NON-NLS
          .field("maximum", "array", "the largest value of the region by phase") // NON-NLS
          .field("deviation", "array", "the standard deviation of the region by phase") // NON-NLS
          .field(
              "relative",
              "array",
              "the mean relative to the baseline in percent, 0 at the baseline") // NON-NLS
          .field("baselinePhases", int.class, "the leading phases averaged as baseline") // NON-NLS
          .field("baseline", double.class, "the mean of the baseline phases") // NON-NLS
          .field("peak", double.class, "the value the furthest from the baseline") // NON-NLS
          .field("peakPhase", int.class, "the phase of the peak, from 1") // NON-NLS
          .field("peakTime", double.class, "the position of the peak on the time axis") // NON-NLS
          .field("timeToPeak", double.class, "from the last baseline phase to the peak") // NON-NLS
          .field(
              "enhancement",
              double.class,
              "the peak relative to the baseline in percent; negative for a signal drop") // NON-NLS
          .field(
              "washIn",
              double.class,
              "the steepest change between two phases up to the peak, per time unit") // NON-NLS
          .field(
              "washOut",
              double.class,
              "the change from the peak to the last phase, in percent of the peak") // NON-NLS
          .field(
              "pattern",
              String.class,
              "persistent, plateau, washout or none: the curve after its peak") // NON-NLS
          .field("file", String.class, "the CSV file written, with --out") // NON-NLS
          .build();
    }

    @Mixin ViewOptions target;

    @ArgGroup(exclusive = true, multiplicity = "1")
    Region region;

    @Option(
        names = "--baseline",
        paramLabel = "<phases>",
        description =
            "Number of leading phases whose mean is the baseline (default: the phases before the"
                + " injection when its time is known, else the first phase).")
    Integer baseline;

    @Option(
        names = "--out",
        paramLabel = "<output-path>",
        description = "Also writes the curve to this CSV file: one line per phase.")
    OutputPath out;

    @Option(
        names = "--force",
        description = "Replace the file when it exists and was not written by this session.")
    boolean force;

    @Mixin SpaceOptions space;

    @Override
    protected void run() throws IOException {
      if (region.polygon != null && region.polygon.points().size() < 3) {
        throw invalid("--polygon needs at least three x,y pairs");
      }
      if (baseline != null && baseline < 1) {
        throw invalid("--baseline is at least 1");
      }
      Path file = out == null ? null : out.value();
      if (file != null) {
        AnimationVerbs.requireWritable(file, force);
      }
      record Prepared(JsonObject target, TimeAxis axis, int slice, GraphicArea area) {}
      Prepared prepared =
          GuiExecutor.invokeAndRethrow(
              () -> {
                Target resolved = target.withImage();
                DefaultView2d<DicomImageElement> view = resolved.view();
                CaptureGuard.requireReadablePixels(view);
                TimeAxis axis = TimeCurveSampler.axisOf(view.getSeries());
                if (axis == null) {
                  throw new IllegalStateException(
                      "The series of the pane has one phase: no curve over time");
                }
                int slice = TimeCurveSampler.sliceOf(axis, view.getImage());
                if (slice < 0) {
                  throw new IllegalStateException("The image of the pane is in no phase");
                }
                return new Prepared(
                    ViewDisplayState.target(resolved.container(), view).build(),
                    axis,
                    slice,
                    region.toGraphic(view, space));
              });
      // every phase is read: off the event thread
      TimeCurve curve =
          TimeCurveSampler.sample(
              prepared.axis(), prepared.slice(), prepared.area(), "region", null); // NON-NLS
      if (baseline != null) {
        if (baseline >= curve.size()) {
          throw invalid("--baseline is below the number of phases, " + curve.size());
        }
        curve = curve.withBaseline(baseline);
      }
      JsonObjectBuilder json =
          JsonUtil.createObjectBuilder()
              .add("target", prepared.target()) // NON-NLS
              .add("phaseCount", curve.size()); // NON-NLS
      if (curve.timeUnit() != null) {
        json.add("timeUnit", curve.timeUnit()); // NON-NLS
      }
      String unit = MeasurementVocabulary.pixelValue(curve.unit());
      if (unit != null) {
        json.add("unit", unit); // NON-NLS
      }
      json.add("times", numbers(curve.times())) // NON-NLS
          .add("mean", numbers(curve.mean())) // NON-NLS
          .add("minimum", numbers(curve.min())) // NON-NLS
          .add("maximum", numbers(curve.max())) // NON-NLS
          .add("deviation", numbers(curve.stdDev())) // NON-NLS
          .add("relative", numbers(curve.relative())) // NON-NLS
          .add("baselinePhases", curve.baselinePhases()); // NON-NLS
      TimeCurve.Derived derived = curve.derived();
      if (derived != null) {
        number(json, "baseline", derived.baseline()); // NON-NLS
        number(json, "peak", derived.peak()); // NON-NLS
        json.add("peakPhase", derived.peakPhase()); // NON-NLS
        number(json, "peakTime", derived.peakTime()); // NON-NLS
        number(json, "timeToPeak", derived.timeToPeak()); // NON-NLS
        number(json, "enhancement", derived.enhancement()); // NON-NLS
        number(json, "washIn", derived.washIn()); // NON-NLS
        number(json, "washOut", derived.washOut()); // NON-NLS
        json.add("pattern", derived.shape().name().toLowerCase(Locale.ROOT)); // NON-NLS
      }
      if (file != null) {
        Files.writeString(file, TimeCurve.toCsv(List.of(curve)));
        json.add("file", file.toString()); // NON-NLS
      }
      JsonObject result = json.build();
      if (isJson()) {
        print(result.toString());
        return;
      }
      StringBuilder text = new StringBuilder(TimeCurve.toCsv(List.of(curve)));
      for (String name :
          List.of(
              "baseline",
              "peak",
              "peakPhase",
              "peakTime",
              "timeToPeak",
              "enhancement", // NON-NLS
              "washIn",
              "washOut",
              "pattern")) { // NON-NLS
        if (result.containsKey(name)) {
          text.append(name).append('\t').append(result.get(name)).append('\n');
        }
      }
      print(text.toString().stripTrailing());
    }

    private static JsonArrayBuilder numbers(double[] values) {
      JsonArrayBuilder array = JsonUtil.createArrayBuilder();
      for (double value : values) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
          array.addNull();
        } else {
          array.add(rounded(value));
        }
      }
      return array;
    }

    private static void number(JsonObjectBuilder json, String name, double value) {
      if (!Double.isNaN(value) && !Double.isInfinite(value)) {
        json.add(name, rounded(value));
      }
    }
  }

  /** What the loop of a pane plays through. */
  enum CineAxis {
    TIME,
    SPACE;

    @Override
    public String toString() {
      return name().toLowerCase(Locale.ROOT);
    }
  }

  /** What to do with the loop of a pane. */
  enum CineAction {
    START,
    STOP,
    TOGGLE;

    @Override
    public String toString() {
      return name().toLowerCase(Locale.ROOT);
    }
  }

  @Command(
      name = "cine",
      description =
          "Plays the series of a pane as a loop, or pauses it on its image. Each pane has its own "
              + "loop and its own rate, and a pane plays whether it is selected or not; panes "
              + "linked by the scroll synchronization share one loop. --all acts on every pane of "
              + "the viewer that holds more than one image. The state of the viewer is returned, "
              + "with the cine state of each pane; with no argument nothing changes.")
  @Since("5.0")
  static class Cine extends AbstractVerb {
    @Mixin ViewOptions target;

    @Parameters(
        arity = "0..1",
        paramLabel = "start|stop|toggle",
        description = "${COMPLETION-CANDIDATES}.")
    CineAction action;

    @Option(
        names = "--all",
        description =
            "Every pane of the viewer instead of one; toggle then stops all the panes when one "
                + "plays.")
    boolean all;

    @Option(
        names = "--rate",
        paramLabel = "<fps>",
        description = "Frames per second, from 0.5 to 120 (default: the rate of the object).")
    Double rate;

    @Option(
        names = "--factor",
        paramLabel = "<factor>",
        description = "Rate as a multiple of the rate of the object, 1 being that rate.")
    Double factor;

    @Option(
        names = "--sweep",
        paramLabel = "on|off",
        description = "on plays to the last image then back to the first, off loops.")
    Switch sweep;

    @Option(
        names = "--all-frames",
        paramLabel = "on|off",
        description =
            "on shows each image and plays slower when the display cannot keep the rate, off "
                + "follows the clock and skips late images.")
    Switch everyFrame;

    @Option(
        names = "--from",
        paramLabel = "<image-index>",
        description = "First image of the loop, from 1.")
    ImageIndex from;

    @Option(
        names = "--to",
        paramLabel = "<image-index>",
        description = "Last image of the loop, from 1.")
    ImageIndex to;

    @Option(
        names = "--whole",
        description = "Plays the range of the object again, after --from or --to.")
    boolean whole;

    @Option(
        names = "--link",
        paramLabel = "<cine-link>",
        description =
            "none lets each pane play at its own rate, frame makes all the panes that play show "
                + "the same image of their loop at the rate of the selected pane; linked panes "
                + "pause and resume together. It applies to every 2D viewer.")
    CineClock.Link link;

    @Option(
        names = "--axis",
        paramLabel = "<axis>",
        description =
            "For a series with a time axis: time plays over its phases at the slice the pane is "
                + "on (default), space plays through the slices of the phase shown.")
    CineAxis axis;

    @Override
    protected void run() {
      if (rate != null && factor != null) {
        throw invalid("--rate and --factor cannot be given together");
      }
      if (rate != null && !CineTimeline.isValidRate(rate)) {
        throw invalid("--rate must be between 0.5 and 120");
      }
      if (factor != null && !(factor > 0 && Double.isFinite(factor))) {
        throw invalid("--factor must be greater than 0");
      }
      if (whole && (from != null || to != null)) {
        throw invalid("--whole cannot be given with --from or --to");
      }
      JsonObject state =
          GuiExecutor.invokeAndRethrow(
              () -> {
                Target resolved = target.resolve();
                apply(resolved);
                return ViewDisplayState.ofViewer(resolved.container());
              });
      print(isJson() ? state.toString() : text(state));
    }

    private void apply(Target resolved) {
      ImageViewerPlugin<DicomImageElement> container = resolved.container();
      ImageViewerEventManager<DicomImageElement> manager = container.getEventManager();
      CineClock<ViewCanvas<DicomImageElement>> clock = manager.getCineClock();
      List<ViewCanvas<DicomImageElement>> views =
          all ? manager.cineViews(container) : List.of(resolved.view());
      if (!all && action != null && manager.cineFrameCount(resolved.view()) < 2) {
        throw new IllegalStateException("No series of several images in the pane");
      }
      if (link != null) {
        clock.setLink(link);
      }
      if (axis != null) {
        for (ViewCanvas<DicomImageElement> view : all ? container.getView2ds() : views) {
          if (EventManager.timeAxisOf(view) != null && manager instanceof EventManager dicom) {
            dicom.setCineAxis(view, axis == CineAxis.TIME);
          } else if (!all) {
            throw new IllegalStateException("The series of the pane has no time axis");
          }
        }
      }
      for (ViewCanvas<DicomImageElement> view : views) {
        // The settings of a pane that follows a linked pane are the ones of the loop it follows
        ViewCanvas<DicomImageElement> playing = clock.playingView(view);
        ViewCanvas<DicomImageElement> owner = playing == null ? view : playing;
        CinePlayer player = clock.player(owner);
        if (player == null) {
          continue;
        }
        long now = clock.now();
        if (sweep != null) {
          player.setUserSweep(sweep == Switch.ON, now);
        }
        if (everyFrame != null) {
          player.setEveryFrame(everyFrame == Switch.ON);
        }
        if (whole) {
          player.setUserRange(null, now);
        } else if (from != null || to != null) {
          int count = player.getTimeline().count();
          int first = from == null ? player.getTimeline().first() + 1 : from.value();
          int last = to == null ? player.getTimeline().last() + 1 : to.value();
          if (first < 1 || last > count || first >= last) {
            throw new IllegalArgumentException(
                "The range must hold at least two images between 1 and " + count);
          }
          player.setUserRange(new int[] {first - 1, last - 1}, now);
        }
        // After the range: the mean rate of a loop with a frame time vector depends on it
        if (rate != null) {
          clock.setFactor(owner, rate / player.getTimeline().rate());
        } else if (factor != null) {
          clock.setFactor(owner, factor);
        }
      }
      if (action != null) {
        boolean stop =
            action == CineAction.STOP
                || (action == CineAction.TOGGLE
                    && (all
                        ? manager.isAnyCinePlaying(container)
                        : clock.isPlaying(resolved.view())));
        for (ViewCanvas<DicomImageElement> view : all ? container.getView2ds() : views) {
          if (stop) {
            clock.stop(view);
          } else if (views.contains(view)) {
            clock.start(view);
          }
        }
      }
      clock.adjustTimer();
      manager.refreshCineControls();
    }

    private static String text(JsonObject state) {
      StringBuilder text = new StringBuilder(ViewDisplayState.textViewer(state));
      JsonArray panes = state.getJsonArray("panes"); // NON-NLS
      for (int i = 0; i < panes.size(); i++) {
        JsonObject pane = panes.getJsonObject(i);
        JsonObject cine = pane.getJsonObject("cine"); // NON-NLS
        if (cine == null) {
          continue;
        }
        text.append("\npane=") // NON-NLS
            .append(pane.getInt("pane", 0)) // NON-NLS
            .append(cine.getBoolean("playing") ? " playing" : " stopped") // NON-NLS
            .append(" image=") // NON-NLS
            .append(pane.getInt("image", 0)) // NON-NLS
            .append('/')
            .append(pane.getInt("imageCount", 0)) // NON-NLS
            .append(" rate=") // NON-NLS
            .append(cine.getJsonNumber("rate").doubleValue()) // NON-NLS
            .append(" factor=") // NON-NLS
            .append(cine.getJsonNumber("factor").doubleValue()); // NON-NLS
        if (cine.containsKey("reachedRate")) { // NON-NLS
          text.append(" reached=") // NON-NLS
              .append(cine.getJsonNumber("reachedRate").doubleValue()); // NON-NLS
        }
        if (cine.getBoolean("sweep", false)) { // NON-NLS
          text.append(" sweep"); // NON-NLS
        }
        if (cine.containsKey("follows")) { // NON-NLS
          text.append(" follows=").append(cine.getInt("follows")); // NON-NLS
        }
      }
      return text.toString();
    }
  }

  /** Which grid to apply, or which one to ask about. */
  static class GridChoice {
    Integer panes;
    GridId grid;
    Integer bestFor;

    @Option(
        names = "--panes",
        paramLabel = "<n>",
        description = "Applies the best grid for this number of panes.")
    void setPanes(Integer value) {
      this.panes = value;
    }

    @Option(
        names = "--grid",
        paramLabel = "<grid-id>",
        description = "Applies this grid, by id from the bare verb.")
    void setGrid(GridId value) {
      this.grid = value;
    }

    @Option(
        names = "--best-for",
        paramLabel = "<n>",
        description = "Returns the best grid for this number of panes without applying it.")
    @Since("5.0")
    void setBestFor(Integer value) {
      this.bestFor = value;
    }
  }

  @Command(
      name = "grid",
      description =
          "Grid of panes of a viewer: with no argument it lists the grids of its layout menu, the "
              + "same on every screen, with the layouts of the user (user.<n>); --panes and --grid "
              + "apply one and return the state of the viewer, --best-for answers without changing "
              + "anything. A 2D viewer also takes any uniform grid <rows>x<cols>, such as 3x4, that "
              + "the menu does not list. An unknown grid id fails.")
  @Produces({GridId.class})
  static class Grid extends AbstractVerb implements Returns {
    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field("grids", "array", "the grids the view offers, when none was applied") // NON-NLS
          .field("grids[].grid", GridId.class, "the grid id") // NON-NLS
          .field("grids[].panes", int.class, "panes of the grid") // NON-NLS
          .field("grids[].selected", boolean.class, "true for the grid in use") // NON-NLS
          .field("grid", GridId.class, "the grid applied, when one was") // NON-NLS
          .field("panes", int.class, "panes of the grid applied") // NON-NLS
          .build();
    }

    @Mixin ViewerOptions target;

    @ArgGroup(exclusive = true)
    GridChoice choice;

    @Override
    protected void run() {
      print(GuiExecutor.invokeAndRethrow(this::applyOrDescribe));
    }

    private String applyOrDescribe() {
      ImageViewerPlugin<DicomImageElement> container = target.resolve();
      if (choice == null) {
        return list(container);
      }
      if (choice.bestFor != null) {
        return best(container, choice.bestFor);
      }
      focus(container);
      MigLayoutModel layout =
          choice.panes != null
              ? container.getBestDefaultViewLayout(choice.panes)
              : requireGrid(container, choice.grid);
      EventManager.getInstance()
          .getAction(ActionW.LAYOUT)
          .ifPresent(a -> a.setSelectedItem(layout));
      JsonObject state = ViewDisplayState.ofViewer(container);
      return isJson() ? state.toString() : ViewDisplayState.textViewer(state);
    }

    private String list(ImageViewerPlugin<DicomImageElement> container) {
      String current = container.getLayoutModel().getId();
      JsonArrayBuilder grids = JsonUtil.createArrayBuilder();
      for (MigLayoutModel layout : layouts(container)) {
        grids.add(
            JsonUtil.createObjectBuilder()
                .add("grid", layout.getId()) // NON-NLS
                .add("panes", ImageViewerPlugin.getViewTypeNumber(layout)) // NON-NLS
                .add("selected", layout.getId().equals(current))); // NON-NLS
      }
      JsonObject body = JsonUtil.createObjectBuilder().add("grids", grids).build(); // NON-NLS
      if (isJson()) {
        return body.toString();
      }
      return body.getJsonArray("grids").stream() // NON-NLS
          .map(JsonValue::asJsonObject)
          .map(g -> g.getString("grid") + " (" + g.getInt("panes") + " panes)") // NON-NLS
          .collect(Collectors.joining(", "));
    }

    private String best(ImageViewerPlugin<DicomImageElement> container, int panes) {
      MigLayoutModel layout = container.getBestDefaultViewLayout(panes);
      JsonObject body =
          JsonUtil.createObjectBuilder()
              .add("grid", layout.getId()) // NON-NLS
              .add("panes", ImageViewerPlugin.getViewTypeNumber(layout)) // NON-NLS
              .build();
      return isJson() ? body.toString() : body.getString("grid"); // NON-NLS
    }

    /**
     * The grid of that id: one of the layout menu of the viewer, or any uniform grid {@code
     * <rows>x<cols>} where the viewer takes one; otherwise an error naming the ids of the menu (it
     * used to fall back).
     */
    static MigLayoutModel requireGrid(ImageViewerPlugin<DicomImageElement> container, GridId id) {
      return container
          .findLayout(id.value())
          .orElseThrow(
              () ->
                  new IllegalArgumentException(
                      "Unknown grid '"
                          + id
                          + "', available: "
                          + layouts(container).stream().map(MigLayoutModel::getId).toList()
                          + ", or <rows>x<cols> in a 2D viewer"));
    }

    /**
     * The grids of that viewer: the LAYOUT action holds the ones of the selected viewer, which is
     * not the one addressed by {@code --view}.
     */
    static List<MigLayoutModel> layouts(ImageViewerPlugin<DicomImageElement> container) {
      return container.getLayoutList();
    }
  }

  @Command(
      name = "mouse-action",
      description =
          "Binds an action to a mouse button and returns the bindings; with no action the current "
              + "ones are returned unchanged.")
  static class MouseAction extends AbstractVerb {
    @Option(
        names = "--button",
        paramLabel = "<mouse-button>",
        defaultValue = "left",
        description = "left, middle, right or wheel (default: ${DEFAULT-VALUE}).")
    @Since("5.0")
    MouseButton button;

    @Option(
        names = "--action",
        paramLabel = "<mouse-action-type>",
        description =
            "sequence, time, window-level, zoom, pan, rotation, crosshair, measure, draw, "
                + "context-menu "
                + "or none.")
    @Since("5.0")
    MouseActionType action;

    @Override
    protected void run() {
      if (action != null) {
        AuditLog.LOGGER.info("source:command mouse:{} action:{}", button, action);
        GuiExecutor.invokeAndRethrow(() -> bind(button, action));
      }
      print(bindings());
    }

    private String bindings() {
      MouseActions actions = EventManager.getInstance().getMouseActions();
      JsonObjectBuilder json = JsonUtil.createObjectBuilder();
      for (MouseButton value : MouseButton.values()) {
        json.add(
            value.toString(), MouseActionType.ofCommand(actions.getAction(value.key())).toString());
      }
      JsonObject body = json.build();
      return isJson()
          ? body.toString()
          : body.entrySet().stream()
              .map(e -> e.getKey() + "=" + ((JsonString) e.getValue()).getString())
              .collect(Collectors.joining(" "));
    }

    private static void bind(MouseButton button, MouseActionType action) {
      EventManager e = EventManager.getInstance();
      String command = action.command();
      if (command.equals(e.getMouseActions().getAction(button.key()))) {
        return;
      }
      e.getMouseActions().setAction(button.key(), command);
      ImageViewerPlugin<DicomImageElement> view = e.getSelectedView2dContainer();
      if (view == null) {
        return;
      }
      view.setMouseActions(e.getMouseActions());
      ViewerToolBar toolBar = view.getViewerToolBar();
      if (toolBar != null) {
        // Test if mouse action exist and if not NO_ACTION is set
        Feature<?> feature = toolBar.getToolBarAction(command);
        toolBar.changeButtonState(
            button.key(), feature == null ? ActionW.NO_ACTION.cmd() : command);
      }
    }
  }

  /** A part of the display a reset puts back to the state the image opened in. */
  enum ResetPart {
    WINDOW_LEVEL(ResetTools.WL),
    ZOOM(ResetTools.ZOOM),
    PAN(ResetTools.PAN),
    ROTATION(ResetTools.ROTATION);

    private final ResetTools tool;

    ResetPart(ResetTools tool) {
      this.tool = tool;
    }

    ResetTools tool() {
      return tool;
    }

    @Override
    public String toString() {
      return name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    /** Reads the name of a part as the surface spells it, {@code window-level} included. */
    static class Converter implements ITypeConverter<ResetPart> {
      @Override
      public ResetPart convert(String value) {
        String text = value == null ? "" : value.trim();
        for (ResetPart part : values()) {
          if (part.toString().equalsIgnoreCase(text)) {
            return part;
          }
        }
        throw new TypeConversionException(
            "expected one of " + Stream.of(values()).map(Object::toString).toList());
      }
    }
  }

  @Command(
      name = "reset",
      description =
          "Puts the display of a pane back as the image opened, whole or part by part, and returns "
              + "its state; with no argument the state is returned unchanged.")
  static class Reset extends DisplayVerb {
    @Option(names = "--all", description = "Reset everything to the original display.")
    boolean all;

    @Option(
        names = "--part",
        paramLabel = "<reset-part>",
        converter = ResetPart.Converter.class,
        description =
            "The part of the display to reset: window-level, zoom, pan or rotation; repeat it for "
                + "several.")
    @Since("5.0")
    List<ResetPart> parts = new ArrayList<>();

    @Override
    boolean hasChange() {
      return all || !parts.isEmpty();
    }

    @Override
    void apply(Target target) {
      List<ResetTools> chosen =
          all ? List.of(ResetTools.ALL) : parts.stream().map(ResetPart::tool).toList();
      ImageViewerEventManager<DicomImageElement> manager = target.container().getEventManager();
      if (manager instanceof EventManager dicom) {
        chosen.forEach(dicom::reset);
      } else {
        // The default viewer of plain images: the same tools in the core enumeration
        chosen.forEach(
            tool -> manager.reset(org.weasis.core.ui.editor.image.ResetTools.valueOf(tool.name())));
      }
    }
  }

  // ------------------------------------------------------------------------------------------
  // Agent verbs: capture, stats, measure, clear-ai
  // ------------------------------------------------------------------------------------------

  /** Name of the graphic layers that hold what the agent draws. */
  public static final String AI_LAYER_NAME = "AI"; // NON-NLS

  private static final int DEFAULT_MAX_PIXELS = 2_000_000;
  private static final Set<String> IMAGE_FORMATS = Set.of("png", "jpg", "jpeg"); // NON-NLS

  /**
   * The space the coordinates of a call are given in: the image (default), the canvas of the pane,
   * or the file of a capture, whose pixels a caller read on the picture it looked at.
   */
  static class SpaceOptions {
    private static final String CAPTURE_PREFIX = "capture:"; // NON-NLS
    private static final String NORMALIZED_SUFFIX = ":norm"; // NON-NLS

    @Option(
        names = "--canvas",
        description = "Coordinates are canvas pixels (as in a capture) instead of image pixels.")
    boolean canvas;

    @Option(
        names = "--space",
        paramLabel = "<space>",
        description =
            "What the coordinates are: image (default) for image pixels, canvas for the pixels of"
                + " the pane, capture:<id> for the pixels of the file a capture wrote (the"
                + " 'capture' of its result), capture:<id>:norm for 0 to 1000 across the width"
                + " and the height of that file.")
    @Since("5.0")
    String space;

    Point2D toImage(DefaultView2d<?> view, double x, double y) {
      String name = space == null ? (canvas ? "canvas" : "image") : space.strip(); // NON-NLS
      if (canvas && space != null && !"canvas".equals(name)) { // NON-NLS
        throw new IllegalArgumentException("--canvas and --space name two different spaces");
      }
      if ("image".equals(name)) { // NON-NLS
        return new Point2D.Double(x, y);
      }
      if ("canvas".equals(name)) { // NON-NLS
        return view.getImageCoordinatesFromMouse((int) Math.round(x), (int) Math.round(y));
      }
      if (name.startsWith(CAPTURE_PREFIX)) {
        boolean normalized = name.endsWith(NORMALIZED_SUFFIX);
        String id =
            name.substring(
                CAPTURE_PREFIX.length(),
                name.length() - (normalized ? NORMALIZED_SUFFIX.length() : 0));
        return CaptureSpaces.require(id, view).toImage(x, y, normalized);
      }
      throw new IllegalArgumentException(
          "--space is image, canvas, capture:<id> or capture:<id>:norm, not '" + name + "'");
    }
  }

  static Point2D toImage(DefaultView2d<?> view, ImagePoint point, SpaceOptions space) {
    return space.toImage(view, point.x(), point.y());
  }

  static List<Point2D> toImage(DefaultView2d<?> view, ImagePolygon polygon, SpaceOptions space) {
    List<Point2D> points = new ArrayList<>(polygon.points().size());
    for (Point2D point : polygon.points()) {
      points.add(space.toImage(view, point.getX(), point.getY()));
    }
    return points;
  }

  static Rectangle2D toImage(DefaultView2d<?> view, ImageRect rect, SpaceOptions space) {
    Point2D a = space.toImage(view, rect.x(), rect.y());
    Point2D b = space.toImage(view, rect.x() + rect.width(), rect.y() + rect.height());
    return corners(a, b);
  }

  static Rectangle2D corners(Point2D a, Point2D b) {
    Rectangle2D r = new Rectangle2D.Double();
    r.setFrameFromDiagonal(a, b);
    return r;
  }

  static Unit spatialUnit() {
    return EventManager.getInstance()
        .getAction(ActionW.SPATIAL_UNIT)
        .map(c -> (Unit) c.getSelectedItem())
        .orElse(Unit.MILLIMETER);
  }

  static GraphicLayer aiLayer(DefaultView2d<?> view, LayerType type) {
    return view.getGraphicManager().getLayers().stream()
        .filter(l -> l.getType() == type && AI_LAYER_NAME.equals(l.getName()))
        .findFirst()
        .orElseGet(
            () -> {
              DefaultLayer layer = new DefaultLayer(type);
              layer.setName(AI_LAYER_NAME);
              return layer;
            });
  }

  /**
   * Measured values as JSON: the stable key of the measurement, its English name, the value and its
   * UCUM unit. A statistic computed on one channel of a colour image, or on the PET layer of a
   * fusion, carries the channel number or the label of that layer.
   */
  static JsonArrayBuilder measurementsJson(
      List<MeasureItem> items, Unit spatial, String pixelValueUnit) {
    return measurementsJson(items, spatial, pixelValueUnit, null);
  }

  /** A length, an area or a volume in the spatial unit, not a pixel value or a count. */
  private static boolean isSpatial(String unit, Unit spatial) {
    String u = spatial.getUcum();
    return u != null && (unit.equals(u) || unit.equals(u + "2") || unit.equals(u + "3"));
  }

  /** The calibration the spatial measurements of a view rest on, null without a spacing. */
  static Provenance calibrationOf(ViewCanvas<?> view) {
    return view != null && view.getImage() instanceof ImageElement image
        ? image.calibrationProvenance()
        : null;
  }

  /**
   * The measurements with, on every spatial one, the provenance of the calibration: the header the
   * pixel spacing was read from, or the user's calibration.
   */
  static JsonArrayBuilder measurementsJson(
      List<MeasureItem> items, Unit spatial, String pixelValueUnit, Provenance calibration) {
    JsonArrayBuilder array = JsonUtil.createArrayBuilder();
    for (MeasureItem item : items) {
      Measurement m = item.getMeasurement();
      JsonObjectBuilder o =
          JsonUtil.createObjectBuilder()
              .add("key", m.getKey()) // NON-NLS
              .add("name", MeasurementVocabulary.nameOf(m)); // NON-NLS
      Object value = item.getValue();
      if (value instanceof Number n && Double.isFinite(n.doubleValue())) {
        o.add("value", n.doubleValue()); // NON-NLS
      } else if (value != null) {
        o.add("value", String.valueOf(value)); // NON-NLS
      } else {
        o.addNull("value"); // NON-NLS
      }
      String unit = MeasurementVocabulary.unitOf(m, spatial, pixelValueUnit);
      if (unit != null) {
        o.add("unit", unit); // NON-NLS
      }
      if (calibration != null && unit != null && spatial != null && isSpatial(unit, spatial)) {
        o.add("provenance", calibration.toJsonBuilder()); // NON-NLS
      }
      qualify(o, item.getLabelExtension());
      array.add(o);
    }
    return array;
  }

  /** The channel or the fused series a statistic was computed on, when there is more than one. */
  private static void qualify(JsonObjectBuilder o, String labelExtension) {
    String label = labelExtension == null ? "" : labelExtension.trim();
    if (label.isEmpty()) {
      return;
    }
    try {
      o.add("channel", Integer.parseInt(label)); // NON-NLS
    } catch (NumberFormatException e) {
      o.add("fusion", label); // NON-NLS
    }
  }

  /** A graphic layer as JSON: its name and its kind. */
  static JsonObjectBuilder layerJson(GraphicLayer layer) {
    JsonObjectBuilder json = JsonUtil.createObjectBuilder();
    if (layer.getName() != null) {
      json.add("name", layer.getName()); // NON-NLS
    }
    json.add("type", SemanticType.valueOf(layer.getType())); // NON-NLS
    return json;
  }

  static List<MeasureItem> geometryOnly(List<MeasureItem> items) {
    Set<Measurement> stats = Set.of(ImageStatistics.ALL_MEASUREMENTS);
    return items.stream().filter(i -> !stats.contains(i.getMeasurement())).toList();
  }

  @Command(
      name = "capture",
      description =
          "Renders a view as displayed (window/level, annotations, identity masking) into a PNG "
              + "or JPEG file and returns how image pixels map to the capture; --frame image "
              + "renders the image alone at its own size, for exact comparisons.")
  @Since("5.0")
  static class Capture extends AbstractVerb {
    private static final long CAPTURE_WAIT_MS = 10_000;

    @Mixin ViewOptions target;

    @Option(
        names = "--out",
        required = true,
        paramLabel = "<output-path>",
        description = "File to write; the extension selects PNG or JPEG (.jpg).")
    OutputPath out;

    @Option(
        names = "--force",
        description = "Replace the file when it exists and was not written by this session.")
    @Since("5.0")
    boolean force;

    @Option(
        names = "--crop",
        paramLabel = "<canvas-rect>",
        description = "Crop to this region of the canvas before scaling.")
    @Since("5.0")
    CanvasRect crop;

    @Option(
        names = "--max-pixels",
        paramLabel = "<n>",
        description =
            "Downscale so the file has at most this many pixels (default: "
                + DEFAULT_MAX_PIXELS
                + " for the canvas, none for the image frame).")
    Integer maxPixels;

    @Option(
        names = "--frame",
        paramLabel = "<frame>",
        description =
            "canvas (default): the pane as displayed, its size and zoom; image: one pixel per"
                + " displayed image pixel, whatever the pane, the zoom and the pan.")
    @Since("5.0")
    CaptureFrame frame = CaptureFrame.CANVAS;

    @Option(
        names = "--annotations",
        paramLabel = "<on|off>",
        description =
            "Text, scale, orientation, drawings and cross-lines: on or off (default: as displayed"
                + " for the canvas, off for the image frame).")
    @Since("5.0")
    Toggle annotations;

    @Option(
        names = "--scope",
        paramLabel = "<view|layout|window>",
        description =
            "What the file shows: the pane (default), the whole layout of the view, or the"
                + " application window as displayed; --crop, --frame and --annotations apply to"
                + " the pane only.")
    @Since("5.0")
    ViewCapture.Scope scope = ViewCapture.Scope.VIEW;

    @Option(
        names = "--coordinate-grid",
        paramLabel = "<pixels>",
        arity = "0..1",
        fallbackValue = "0",
        description =
            "Draw a line every so many pixels of the file on both axes, each labeled with its"
                + " coordinate, to read positions from and pass back with --space capture:<id>"
                + " (no value: about eight lines).")
    @Since("5.0")
    Integer coordinateGrid;

    @Option(
        names = "--montage",
        paramLabel = "<rows>x<cols>",
        description =
            "One file with several images of the series as tiles, each labeled with its image"
                + " index, to find the image of interest in one call: 4x4 shows sixteen of them,"
                + " spread over the series unless --from, --to or --step say otherwise. The"
                + " pane comes back to the image it showed.")
    @Since("5.0")
    String montage;

    @Option(
        names = "--from",
        paramLabel = "<image-index>",
        description = "First image of a montage, from 1 (default: 1).")
    @Since("5.0")
    ImageIndex from;

    @Option(
        names = "--to",
        paramLabel = "<image-index>",
        description = "Last image of a montage (default: the last of the series).")
    @Since("5.0")
    ImageIndex to;

    @Option(
        names = "--step",
        paramLabel = "<images>",
        description =
            "Images between two tiles of a montage (default: what spreads the tiles from the first"
                + " image to the last).")
    @Since("5.0")
    Integer step;

    private static final Pattern MONTAGE = Pattern.compile("(\\d{1,2})x(\\d{1,2})"); // NON-NLS
    private static final int MONTAGE_MAX_TILES = 64;

    /** What the EDT rendered, plus the geometry needed to map pixels. */
    record Rendered( // NOSONAR a carrier from the EDT, never compared
        BufferedImage image,
        JsonObject target,
        Rectangle2D modelArea,
        Point[] corners,
        String modality,
        double[] pixelSpacing,
        String pixelSpacingUnit,
        AffineTransform toImage) {}

    /** The tiles of a montage as the EDT rendered them. */
    record Sheet( // NOSONAR a carrier from the EDT, never compared
        JsonObject target, List<BufferedImage> tiles, List<Integer> images, int imageCount) {}

    @Override
    protected void run() throws IOException {
      if (maxPixels != null && maxPixels <= 0) {
        throw invalid("--max-pixels must be positive");
      }
      int limit =
          maxPixels != null
              ? maxPixels
              : frame == CaptureFrame.IMAGE ? Integer.MAX_VALUE : DEFAULT_MAX_PIXELS;
      String format = format(out.value());
      if (coordinateGrid != null && coordinateGrid < 0) {
        throw invalid("--coordinate-grid must be positive");
      }
      if (montage == null && (from != null || to != null || step != null)) {
        throw invalid("--from, --to and --step go with --montage");
      }
      if (scope != ViewCapture.Scope.VIEW) {
        if (montage != null || coordinateGrid != null) {
          throw invalid("--montage and --coordinate-grid apply to the pane, not to --scope");
        }
        captureScope(limit, format);
        return;
      }
      if (montage != null) {
        if (crop != null || coordinateGrid != null) {
          throw invalid("--montage does not go with --crop or --coordinate-grid");
        }
        captureMontage(limit, format);
        return;
      }
      Target resolved = GuiExecutor.invokeAndRethrow(target::withImage);
      // A whole slide is painted from tiles that load in the background
      resolved.view().awaitDisplayed(CAPTURE_WAIT_MS);
      Rendered r = GuiExecutor.invokeAndRethrow(() -> render(resolved, frame, annotations));

      BufferedImage source = r.image();
      Rectangle cropped =
          crop == null
              ? null
              : crop.toRectangle()
                  .intersection(new Rectangle(0, 0, source.getWidth(), source.getHeight()));
      if (cropped != null && cropped.isEmpty()) {
        throw invalid(
            "--crop is outside the canvas (" + source.getWidth() + "x" + source.getHeight() + ")");
      }
      BufferedImage image =
          cropped == null
              ? source
              : source.getSubimage(cropped.x, cropped.y, cropped.width, cropped.height);
      double scale = ViewCapture.scaleFor(image.getWidth(), image.getHeight(), limit);
      BufferedImage scaled = ViewCapture.scale(image, scale);
      Integer gridStep =
          coordinateGrid == null
              ? null
              : coordinateGrid > 0
                  ? coordinateGrid
                  : CaptureOverlay.gridStep(scaled.getWidth(), scaled.getHeight());
      BufferedImage result =
          grayWhenNeutral(gridStep == null ? scaled : CaptureOverlay.grid(scaled, gridStep));
      Path file = out.value();
      if (file.getParent() != null) {
        Files.createDirectories(file.getParent());
      }
      ViewCapture.write(result, format, file, resolved.view().getJComponent());
      CommandContext.current().addFile(file);

      int dx = cropped == null ? 0 : cropped.x;
      int dy = cropped == null ? 0 : cropped.y;
      String captureId =
          CaptureSpaces.register(
              resolved.view(),
              result.getWidth(),
              result.getHeight(),
              CaptureSpaces.fileToImage(r.toImage(), dx, dy, scale));
      JsonArrayBuilder corners = JsonUtil.createArrayBuilder();
      for (Point p : r.corners()) {
        corners.add(JsonUtil.createArrayBuilder().add((p.x - dx) * scale).add((p.y - dy) * scale));
      }
      JsonObjectBuilder json =
          JsonUtil.createObjectBuilder()
              .add("target", r.target()) // NON-NLS
              .add("file", out.toAbsolutePath().toString()) // NON-NLS
              .add("capture", captureId) // NON-NLS
              .add("format", format) // NON-NLS
              .add("width", result.getWidth()) // NON-NLS
              .add("height", result.getHeight()) // NON-NLS
              .add("scale", scale) // NON-NLS
              .add("frame", frame.toString()) // NON-NLS
              .add(
                  "canvas", // NON-NLS
                  JsonUtil.createObjectBuilder()
                      .add("width", source.getWidth()) // NON-NLS
                      .add("height", source.getHeight())) // NON-NLS
              .add(
                  "imageSize", // NON-NLS
                  JsonUtil.createObjectBuilder()
                      .add("width", r.modelArea().getWidth()) // NON-NLS
                      .add("height", r.modelArea().getHeight())) // NON-NLS
              .add("modality", r.modality() == null ? "" : r.modality()) // NON-NLS
              .add(
                  "pixelSpacing", // NON-NLS
                  JsonUtil.createArrayBuilder().add(r.pixelSpacing()[0]).add(r.pixelSpacing()[1]))
              .add("pixelSpacingUnit", r.pixelSpacingUnit()) // NON-NLS
              .add("imageCorners", corners); // NON-NLS
      if (cropped != null) {
        json.add(
            "crop", // NON-NLS
            JsonUtil.createObjectBuilder()
                .add("x", cropped.x)
                .add("y", cropped.y)
                .add("width", cropped.width) // NON-NLS
                .add("height", cropped.height)); // NON-NLS
      }
      if (gridStep != null) {
        json.add("coordinateGrid", gridStep); // NON-NLS
      }
      print(json.build().toString());
    }

    /** Several images of the series of the pane in one file, each tile labeled with its index. */
    private void captureMontage(int limit, String format) throws IOException {
      Matcher layout = MONTAGE.matcher(montage.strip());
      if (!layout.matches()) {
        throw invalid("--montage is <rows>x<cols>, e.g. 4x4");
      }
      int rows = Integer.parseInt(layout.group(1));
      int columns = Integer.parseInt(layout.group(2));
      if (rows < 1 || columns < 1 || rows * columns > MONTAGE_MAX_TILES) {
        throw invalid("--montage takes 1 to " + MONTAGE_MAX_TILES + " tiles");
      }
      Sheet sheet = GuiExecutor.invokeAndRethrow(() -> renderTiles(rows * columns, limit));
      List<CaptureOverlay.Tile> placed = new ArrayList<>();
      BufferedImage result =
          grayWhenNeutral(CaptureOverlay.montage(sheet.tiles(), sheet.images(), columns, placed));
      Path file = out.value();
      if (file.getParent() != null) {
        Files.createDirectories(file.getParent());
      }
      ViewCapture.write(result, format, file);
      CommandContext.current().addFile(file);
      JsonArrayBuilder tiles = JsonUtil.createArrayBuilder();
      for (CaptureOverlay.Tile tile : placed) {
        tiles.add(
            JsonUtil.createObjectBuilder()
                .add("image", tile.image()) // NON-NLS
                .add("x", tile.x()) // NON-NLS
                .add("y", tile.y()) // NON-NLS
                .add("width", tile.width()) // NON-NLS
                .add("height", tile.height())); // NON-NLS
      }
      print(
          JsonUtil.createObjectBuilder()
              .add("target", sheet.target()) // NON-NLS
              .add("file", out.toAbsolutePath().toString()) // NON-NLS
              .add("format", format) // NON-NLS
              .add("width", result.getWidth()) // NON-NLS
              .add("height", result.getHeight()) // NON-NLS
              .add("frame", frame.toString()) // NON-NLS
              .add("rows", (placed.size() + columns - 1) / columns) // NON-NLS
              .add("columns", Math.min(columns, placed.size())) // NON-NLS
              .add("imageCount", sheet.imageCount()) // NON-NLS
              .add("tiles", tiles) // NON-NLS
              .build()
              .toString());
    }

    /** Shows each image of the montage in the pane, renders it, and comes back to the first. */
    private Sheet renderTiles(int wanted, int limit) {
      Target resolved = target.withImage();
      focus(resolved);
      SliderCineListener cine = action(ActionW.SCROLL_SERIES);
      if (!cine.isActionEnabled()) {
        throw new IllegalStateException("No series to scroll in the pane");
      }
      if (cine.isCining()) {
        cine.stop();
      }
      int count = cine.getSliderMax();
      int first = from == null ? 1 : from.value();
      int last = to == null ? count : Math.min(to.value(), count);
      if (first > count) {
        throw new IllegalArgumentException("--from is past the " + count + " images of the series");
      }
      List<Integer> images = CaptureOverlay.montageImages(first, last, step, wanted);
      int shown = cine.getSliderValue();
      Toggle notes = annotations == null ? Toggle.OFF : annotations;
      int tileLimit = Math.max(1, limit / images.size());
      List<BufferedImage> tiles = new ArrayList<>(images.size());
      try {
        for (int image : images) {
          cine.setSliderValue(image);
          BufferedImage rendered = render(resolved, frame, notes).image();
          tiles.add(
              ViewCapture.scale(
                  rendered,
                  ViewCapture.scaleFor(rendered.getWidth(), rendered.getHeight(), tileLimit)));
        }
      } finally {
        cine.setSliderValue(shown);
      }
      return new Sheet(
          ViewDisplayState.target(resolved.container(), resolved.view()).build(),
          tiles,
          images,
          count);
    }

    /** A layout or a window, painted as displayed, under the mask of the caller. */
    private void captureScope(int limit, String format) throws IOException {
      CaptureScope captureScope = scope.toCaptureScope();
      BufferedImage source =
          GuiExecutor.invokeAndRethrow(
              () -> {
                Target resolved = target.resolve();
                CaptureGuard.requireCapturable(
                    CaptureGuard.panesOf(captureScope, resolved.view(), resolved.container()));
                boolean remoteWindow =
                    captureScope == CaptureScope.APPLICATION_WINDOW
                        && CommandContext.current().isRemote();
                boolean wasMasking = IdentityMask.isSessionMasking();
                MaskingProfile wasProfile = IdentityMask.sessionProfile();
                if (remoteWindow) {
                  // tab titles and explorer labels are cached: only the session mask reaches them
                  IdentityMask.setSessionMasking(true, MaskingProfile.aiRequest());
                }
                try {
                  return IdentityMask.callForCommand(
                      () ->
                          ViewCapture.render(
                              captureScope, resolved.view(), resolved.container(), v -> null));
                } finally {
                  if (remoteWindow) {
                    IdentityMask.setSessionMasking(wasMasking, wasProfile);
                  }
                }
              });
      if (source == null) {
        throw new IllegalStateException("Nothing to capture: the " + scope + " has no size");
      }
      double scale = ViewCapture.scaleFor(source.getWidth(), source.getHeight(), limit);
      BufferedImage result = ViewCapture.scale(source, scale);
      Path file = out.value();
      if (file.getParent() != null) {
        Files.createDirectories(file.getParent());
      }
      ViewCapture.write(result, format, file);
      CommandContext.current().addFile(file);
      print(
          JsonUtil.createObjectBuilder()
              .add("file", out.toAbsolutePath().toString()) // NON-NLS
              .add("format", format) // NON-NLS
              .add("width", result.getWidth()) // NON-NLS
              .add("height", result.getHeight()) // NON-NLS
              .add("scale", scale) // NON-NLS
              .add("scope", scope.toString()) // NON-NLS
              .build()
              .toString());
    }

    private String format(Path file) {
      String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
      int dot = name.lastIndexOf('.');
      String ext = dot < 0 ? "" : name.substring(dot + 1);
      if (!IMAGE_FORMATS.contains(ext)) {
        throw invalid("--out must end with .png, .jpg or .jpeg");
      }
      return "jpeg".equals(ext) ? "jpg" : ext; // NON-NLS
    }

    private static Rendered render(Target resolved, CaptureFrame frame, Toggle annotations) {
      DefaultView2d<DicomImageElement> view = resolved.view();
      // Also a plain image of the default viewer
      ImageElement image = view.getImage();
      String modality = TagD.getTagValue(image, Tag.Modality, String.class);
      if (CommandContext.current().isRemote()
          && PixelPrivacy.requiresReview(image, modality)
          && !Redaction.isRedacted(image, view.getSeries())
          && !PixelAttestation.covers(image, view.getSeries())) {
        throw new IllegalStateException(
            "The image may carry burned-in identification; apply a redaction, or have a person"
                + " review it (redact:attest), before capturing it remotely");
      }
      // null: the canvas as displayed; otherwise what the view shows, annotations on or off
      DisplayProfile profile =
          annotations == null && frame == CaptureFrame.CANVAS
              ? null
              : annotations == Toggle.ON
                  ? DisplayProfile.of(view)
                  : DisplayProfile.of(view).imageOnly();
      BufferedImage buffered;
      Rectangle2D area;
      Point[] corners;
      AffineTransform toImage;
      if (frame == CaptureFrame.IMAGE) {
        ViewTransferHandler.ImageFrame rendered =
            IdentityMask.callForCommand(() -> ViewTransferHandler.createImageFrame(view, profile));
        buffered = rendered.image();
        area = rendered.modelArea();
        corners = rendered.corners();
        // the corners of the image in the rendering give the way back, rotation and flip included
        toImage =
            invert(
                new AffineTransform(
                    (corners[1].x - corners[0].x) / area.getWidth(),
                    (corners[1].y - corners[0].y) / area.getWidth(),
                    (corners[3].x - corners[0].x) / area.getHeight(),
                    (corners[3].y - corners[0].y) / area.getHeight(),
                    corners[0].x,
                    corners[0].y));
        toImage.preConcatenate(
            AffineTransform.getTranslateInstance(area.getMinX(), area.getMinY()));
      } else {
        RenderedImage rendered =
            IdentityMask.callForCommand(
                () -> ViewTransferHandler.createComponentImage(view, profile));
        if (!(rendered instanceof BufferedImage b)) {
          throw new IllegalStateException("The view could not be rendered");
        }
        buffered = b;
        area = view.getViewModel().getModelArea();
        corners =
            new Point[] {
              view.getMouseCoordinatesFromImage(area.getMinX(), area.getMinY()),
              view.getMouseCoordinatesFromImage(area.getMaxX(), area.getMinY()),
              view.getMouseCoordinatesFromImage(area.getMaxX(), area.getMaxY()),
              view.getMouseCoordinatesFromImage(area.getMinX(), area.getMaxY())
            };
        toImage =
            CaptureSpaces.fromAxes(
                view.getImageCoordinatesFromMouse(0, 0),
                view.getImageCoordinatesFromMouse(AXIS, 0),
                view.getImageCoordinatesFromMouse(0, AXIS),
                AXIS);
      }
      return new Rendered(
          buffered,
          ViewDisplayState.target(resolved.container(), view).build(),
          area,
          corners,
          modality,
          // DICOM orders pixel spacing as row then column spacing
          new double[] {image.getPixelSizeY(), image.getPixelSizeX()},
          image.getPixelSpacingUnit().getUcum(),
          toImage);
    }

    /** Length of the canvas axes the transform of a pane is read from. */
    private static final int AXIS = 1000;

    private static AffineTransform invert(AffineTransform transform) {
      try {
        return transform.createInverse();
      } catch (java.awt.geom.NoninvertibleTransformException e) {
        throw new IllegalStateException("The image has no size in the capture", e);
      }
    }

    /**
     * The same pixels in one 8-bit gray channel when every pixel is neutral (red = green = blue),
     * as a monochrome image without colored annotations renders: a third of the file, same values.
     */
    static BufferedImage grayWhenNeutral(BufferedImage image) {
      int w = image.getWidth();
      int h = image.getHeight();
      int[] row = new int[w];
      for (int y = 0; y < h; y++) {
        image.getRGB(0, y, w, 1, row, 0, w);
        for (int rgb : row) {
          int r = (rgb >> 16) & 0xff;
          if (r != ((rgb >> 8) & 0xff) || r != (rgb & 0xff)) {
            return image;
          }
        }
      }
      BufferedImage gray = new BufferedImage(w, h, BufferedImage.TYPE_BYTE_GRAY);
      java.awt.image.WritableRaster raster = gray.getRaster();
      int[] values = new int[w];
      for (int y = 0; y < h; y++) {
        image.getRGB(0, y, w, 1, row, 0, w);
        for (int x = 0; x < w; x++) {
          values[x] = row[x] & 0xff;
        }
        raster.setPixels(0, y, w, 1, values);
      }
      return gray;
    }
  }

  /** Exclusive region of interest of the stats verb. */
  static class Region {
    @Option(
        names = "--rect",
        paramLabel = "<image-rect>",
        description = "Axis-aligned rectangle, in image pixels unless --canvas is given.")
    ImageRect rect;

    @Option(
        names = "--ellipse",
        paramLabel = "<image-rect>",
        description = "Ellipse inscribed in this rectangle.")
    ImageRect ellipse;

    @Option(
        names = "--polygon",
        paramLabel = "<image-polygon>",
        description = "Polygon vertices as x,y pairs (three at least).")
    ImagePolygon polygon;

    @Option(
        names = "--graphic",
        paramLabel = "<graphic-id>",
        description = "Id of an existing area graphic of the view, from 'graphics'.")
    GraphicId graphicId;

    GraphicArea toGraphic(DefaultView2d<DicomImageElement> view, SpaceOptions space) {
      try {
        if (rect != null) {
          return new ObliqueRectangleGraphic().buildGraphic(toImage(view, rect, space));
        }
        if (ellipse != null) {
          return new EllipseGraphic().buildGraphic(toImage(view, ellipse, space));
        }
        if (polygon != null) {
          return (GraphicArea) new PolygonGraphic().buildGraphic(toImage(view, polygon, space));
        }
      } catch (InvalidShapeException e) {
        throw new IllegalArgumentException("Invalid region: " + e.getMessage(), e);
      }
      Graphic graphic =
          view.getGraphicManager().getAllGraphics().stream()
              .filter(g -> graphicId.value().equals(g.getUuid()))
              .findFirst()
              .orElseThrow(
                  () ->
                      CommandFailure.unknownHandle(
                          "Unknown graphic id: " + graphicId, "view2d:graphics")); // NON-NLS
      if (!(graphic instanceof GraphicArea area)) {
        throw new IllegalArgumentException("Graphic is not an area: " + graphicId);
      }
      return area;
    }
  }

  @Command(
      name = "stats",
      description =
          "Pixel statistics of a region (min, max, mean, median, standard deviation, ...) in the "
              + "image value unit, e.g. HU, plus the region geometry in the spatial unit.")
  @Since("5.0")
  static class Stats extends AbstractVerb {
    @Mixin ViewOptions target;

    @ArgGroup(exclusive = true, multiplicity = "1")
    Region region;

    @Option(
        names = "--bins",
        paramLabel = "<n>",
        description =
            "Also the histogram of the region: the count of pixels in this many bins of equal"
                + " width, 2 to 256, from the smallest value of the region to the largest.")
    @Since("5.0")
    Integer bins;

    @Mixin SpaceOptions space;

    @Override
    protected void run() {
      if (bins != null && (bins < 2 || bins > RegionHistogram.MAX_BINS)) {
        throw invalid("--bins must be between 2 and " + RegionHistogram.MAX_BINS);
      }
      if (region.polygon != null && region.polygon.points().size() < 3) {
        throw invalid("--polygon needs at least three x,y pairs");
      }
      String body =
          GuiExecutor.invokeAndRethrow(
              () -> {
                Target resolved = target.withImage();
                DefaultView2d<DicomImageElement> view = resolved.view();
                CaptureGuard.requireReadablePixels(view);
                GraphicArea area = region.toGraphic(view, space);
                var layer = view.getMeasurableLayer();
                Unit spatial = spatialUnit();
                // a caller of the commands gets every value, not the ones the user displays
                List<MeasureItem> stats =
                    Measurement.computingAll(
                        () -> ImageRegionStatistics.computeStatistics(area, layer));
                List<MeasureItem> geometry =
                    geometryOnly(
                        Measurement.computingAll(
                            () -> area.computeMeasurements(layer, true, spatial)));
                String values = layer.getPixelValueUnit();
                JsonObjectBuilder json =
                    JsonUtil.createObjectBuilder()
                        .add(
                            "target",
                            ViewDisplayState.target(resolved.container(), view)) // NON-NLS
                        .add("statistics", measurementsJson(stats, spatial, values)) // NON-NLS
                        .add(
                            "geometry", // NON-NLS
                            measurementsJson(geometry, spatial, values, calibrationOf(view)));
                if (bins != null) {
                  List<HistogramData> histogram = ImageRegionStatistics.getHistogram(area, layer);
                  if (histogram.size() != 1) {
                    throw new IllegalStateException(
                        "--bins counts the values of a monochrome image; this one has "
                            + histogram.size()
                            + " channels");
                  }
                  HistogramData data = histogram.getFirst();
                  RegionHistogram counted =
                      RegionHistogram.of(
                          data.getHistValues(), data.getPixMin(), data.getPixMax(), bins);
                  if (counted != null) {
                    JsonArrayBuilder counts = JsonUtil.createArrayBuilder();
                    for (long count : counted.counts()) {
                      counts.add(count);
                    }
                    double low = layer.pixelToRealValue(counted.first());
                    double next = layer.pixelToRealValue(counted.first() + counted.width());
                    JsonObjectBuilder h =
                        JsonUtil.createObjectBuilder()
                            .add("minimum", rounded(low)) // NON-NLS
                            .add("binWidth", rounded(Math.abs(next - low))) // NON-NLS
                            .add("inverse", next < low) // NON-NLS
                            .add("bins", counts); // NON-NLS
                    String unit = MeasurementVocabulary.pixelValue(values);
                    if (unit != null) {
                      h.add("unit", unit); // NON-NLS
                    }
                    json.add("histogram", h); // NON-NLS
                  }
                }
                return json.build().toString();
              });
      print(body);
    }
  }

  /** The value of the image pixel a point falls in, as the viewer shows it under the pointer. */
  private static PixelInfo pixelAt(DefaultView2d<DicomImageElement> view, Point2D point) {
    PixelInfo info =
        view.getPixelInfo(
            new Point((int) Math.floor(point.getX()), (int) Math.floor(point.getY())));
    return info == null || info.getValues() == null || info.getValues().length == 0 ? null : info;
  }

  /** A value without the digits a conversion adds after the fourth decimal. */
  private static double rounded(double value) {
    return Math.rint(value * 1e4) / 1e4;
  }

  /** The channels of a color pixel by name: the image holds them as blue, green, red. */
  private static final String[] COLOR_CHANNELS = {"blue", "green", "red"}; // NON-NLS

  @Command(
      name = "probe",
      description =
          "The value of one image pixel in the image value unit, e.g. HU, without a capture: the"
              + " pixel the point falls in, and whether it is inside the image. A color image"
              + " answers its red, green and blue channels.")
  @Since("5.0")
  static class Probe extends AbstractVerb implements Returns {
    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field("target", "object", "the view and pane the command resolved") // NON-NLS
          .field("point", "object", "the image pixel read: x, y") // NON-NLS
          .field("inside", boolean.class, "false when the point is outside the image") // NON-NLS
          .field("value", double.class, "the value of a monochrome pixel") // NON-NLS
          .field("color", "object", "the red, green and blue of a color pixel") // NON-NLS
          .field("unit", String.class, "UCUM code of the value unit, when it has one") // NON-NLS
          .build();
    }

    @Mixin ViewOptions target;

    @Option(
        names = "--at",
        required = true,
        paramLabel = "<image-point>",
        description = "The place to read, x,y in image pixels unless --canvas is given.")
    ImagePoint at;

    @Mixin SpaceOptions space;

    @Override
    protected void run() {
      String body =
          GuiExecutor.invokeAndRethrow(
              () -> {
                Target resolved = target.withImage();
                DefaultView2d<DicomImageElement> view = resolved.view();
                CaptureGuard.requireReadablePixels(view);
                Point2D point = toImage(view, at, space);
                PixelInfo info = pixelAt(view, point);
                JsonObjectBuilder json =
                    JsonUtil.createObjectBuilder()
                        .add(
                            "target",
                            ViewDisplayState.target(resolved.container(), view)) // NON-NLS
                        .add(
                            "point", // NON-NLS
                            JsonUtil.createObjectBuilder()
                                .add("x", (int) Math.floor(point.getX())) // NON-NLS
                                .add("y", (int) Math.floor(point.getY()))) // NON-NLS
                        .add("inside", info != null); // NON-NLS
                if (info != null) {
                  double[] values = info.getValues();
                  if (values.length == COLOR_CHANNELS.length) {
                    JsonObjectBuilder channels = JsonUtil.createObjectBuilder();
                    for (int c = values.length - 1; c >= 0; c--) {
                      channels.add(COLOR_CHANNELS[c], rounded(values[c]));
                    }
                    json.add("color", channels); // NON-NLS
                  } else {
                    json.add("value", rounded(values[0])); // NON-NLS
                  }
                  String unit = MeasurementVocabulary.pixelValue(info.getPixelValueUnit());
                  if (unit != null) {
                    json.add("unit", unit); // NON-NLS
                  }
                }
                return json.build().toString();
              });
      print(body);
    }
  }

  @Command(
      name = "profile",
      description =
          "The pixel values along a line or a polyline, in the image value unit, e.g. HU: one call"
              + " in place of a region read pixel by pixel, to find an edge or a peak. The"
              + " samples are at equal steps of the path, both ends included; a sample outside"
              + " the image is null.")
  @Since("5.0")
  static class Profile extends AbstractVerb implements Returns {
    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field("target", "object", "the view and pane the command resolved") // NON-NLS
          .field("points", "array", "the vertices of the path in image pixels: x, y") // NON-NLS
          .field("samples", int.class, "the number of values") // NON-NLS
          .field("lengthPixels", double.class, "the length of the path in image pixels") // NON-NLS
          .field(
              "length",
              "object",
              "the length of the path as value and unit, in the spatial unit of the image") // NON-NLS
          .field(
              "values",
              "array",
              "the values of a monochrome image, from the first point to the last") // NON-NLS
          .field(
              "color",
              "object",
              "for a color image, the values as three arrays: red, green, blue") // NON-NLS
          .field("unit", String.class, "UCUM code of the value unit, when it has one") // NON-NLS
          .field("minimum", double.class, "the smallest value of a monochrome path") // NON-NLS
          .field("maximum", double.class, "the largest value") // NON-NLS
          .field("mean", double.class, "the mean of the values inside the image") // NON-NLS
          .build();
    }

    @Mixin ViewOptions target;

    @Option(
        names = "--points",
        required = true,
        paramLabel = "<image-polygon>",
        description =
            "The path as x,y pairs: two for a line, more for a polyline; image pixels unless"
                + " --canvas is given.")
    ImagePolygon points;

    @Option(
        names = "--samples",
        paramLabel = "<n>",
        description =
            "Number of values, 2 to "
                + PixelProfile.MAX_SAMPLES
                + " (default: one per image pixel crossed).")
    Integer samples;

    @Mixin SpaceOptions space;

    @Override
    protected void run() {
      if (samples != null && (samples < 2 || samples > PixelProfile.MAX_SAMPLES)) {
        throw invalid("--samples must be between 2 and " + PixelProfile.MAX_SAMPLES);
      }
      String body =
          GuiExecutor.invokeAndRethrow(
              () -> {
                Target resolved = target.withImage();
                DefaultView2d<DicomImageElement> view = resolved.view();
                CaptureGuard.requireReadablePixels(view);
                List<Point2D> path = toImage(view, points, space);
                int count = samples == null ? PixelProfile.defaultSamples(path) : samples;
                return profileJson(resolved, path, PixelProfile.points(path, count));
              });
      print(body);
    }

    private static String profileJson(Target resolved, List<Point2D> path, List<Point2D> places) {
      DefaultView2d<DicomImageElement> view = resolved.view();
      ImageElement image = view.getImage();
      JsonArrayBuilder vertices = JsonUtil.createArrayBuilder();
      for (Point2D vertex : path) {
        vertices.add(
            JsonUtil.createObjectBuilder()
                .add("x", rounded(vertex.getX())) // NON-NLS
                .add("y", rounded(vertex.getY()))); // NON-NLS
      }
      JsonObjectBuilder json =
          JsonUtil.createObjectBuilder()
              .add("target", ViewDisplayState.target(resolved.container(), view)) // NON-NLS
              .add("points", vertices) // NON-NLS
              .add("samples", places.size()) // NON-NLS
              .add("lengthPixels", rounded(PixelProfile.length(path, 1, 1))); // NON-NLS
      String spatial = image.getPixelSpacingUnit().getUcum();
      if (spatial != null && image.getPixelSpacingUnit() != Unit.PIXEL) {
        json.add(
            "length", // NON-NLS
            JsonUtil.createObjectBuilder()
                .add(
                    "value", // NON-NLS
                    rounded(
                        PixelProfile.length(path, image.getPixelSizeX(), image.getPixelSizeY())))
                .add("unit", spatial)); // NON-NLS
      }
      JsonArrayBuilder[] arrays = null;
      String unit = null;
      double minimum = Double.POSITIVE_INFINITY;
      double maximum = Double.NEGATIVE_INFINITY;
      double sum = 0;
      int inside = 0;
      for (int i = 0; i < places.size(); i++) {
        PixelInfo info = pixelAt(view, places.get(i));
        if (arrays == null && info != null) {
          // the first pixel inside the image says how many channels the path has
          arrays = new JsonArrayBuilder[info.getValues().length];
          for (int c = 0; c < arrays.length; c++) {
            arrays[c] = JsonUtil.createArrayBuilder();
            for (int before = 0; before < i; before++) {
              arrays[c].addNull();
            }
          }
          unit = MeasurementVocabulary.pixelValue(info.getPixelValueUnit());
        }
        if (arrays == null) {
          continue;
        }
        for (int c = 0; c < arrays.length; c++) {
          if (info == null || info.getValues().length != arrays.length) {
            arrays[c].addNull();
          } else {
            arrays[c].add(rounded(info.getValues()[c]));
          }
        }
        if (info != null && arrays.length == 1) {
          double value = info.getValues()[0];
          minimum = Math.min(minimum, value);
          maximum = Math.max(maximum, value);
          sum += value;
          inside++;
        }
      }
      if (arrays == null) {
        throw new IllegalArgumentException("The path is outside the image");
      }
      if (arrays.length == COLOR_CHANNELS.length) {
        JsonObjectBuilder channels = JsonUtil.createObjectBuilder();
        for (int c = arrays.length - 1; c >= 0; c--) {
          channels.add(COLOR_CHANNELS[c], arrays[c]);
        }
        json.add("color", channels); // NON-NLS
      } else {
        json.add("values", arrays[0]); // NON-NLS
      }
      if (unit != null) {
        json.add("unit", unit); // NON-NLS
      }
      if (inside > 0) {
        json.add("minimum", rounded(minimum)) // NON-NLS
            .add("maximum", rounded(maximum)) // NON-NLS
            .add("mean", rounded(sum / inside)); // NON-NLS
      }
      return json.build().toString();
    }
  }

  /** Measurement graphics the agent can draw, with the number of vertices each one takes. */
  enum MeasureType {
    LINE(2, 2),
    POLYLINE(2, Integer.MAX_VALUE),
    RECTANGLE(2, 2),
    ELLIPSE(2, 2),
    CIRCLE(3, 3),
    POLYGON(3, Integer.MAX_VALUE),
    ANGLE(3, 3);

    final int minPoints;
    final int maxPoints;

    MeasureType(int minPoints, int maxPoints) {
      this.minPoints = minPoints;
      this.maxPoints = maxPoints;
    }

    Graphic build(List<Point2D> points) throws InvalidShapeException {
      return switch (this) {
        case LINE -> new LineGraphic().buildGraphic(points);
        case POLYLINE -> new PolylineGraphic().buildGraphic(points);
        case RECTANGLE ->
            new ObliqueRectangleGraphic().buildGraphic(corners(points.get(0), points.get(1)));
        case ELLIPSE -> new EllipseGraphic().buildGraphic(corners(points.get(0), points.get(1)));
        case CIRCLE -> new ThreePointsCircleGraphic().buildGraphic(points);
        case POLYGON -> new PolygonGraphic().buildGraphic(points);
        case ANGLE -> new AngleToolGraphic().buildGraphic(points);
      };
    }
  }

  @Command(
      name = "measure",
      description =
          "Draws a measurement on the AI layer of the view and returns its values, in the spatial "
              + "unit of the viewer (mm when the image is calibrated).")
  @Since("5.0")
  @Produces({GraphicId.class})
  static class Measure extends AbstractVerb implements Returns {
    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field("target", "object", "the view and pane the command resolved") // NON-NLS
          .field("target.view", ViewId.class, "the view") // NON-NLS
          .field("target.pane", PaneIndex.class, "the pane in its grid") // NON-NLS
          .field("target.viewerType", String.class, "the viewer type id") // NON-NLS
          .field("target.series", SeriesUid.class, "the series the pane shows") // NON-NLS
          .field("target.image", ImageIndex.class, "the image shown, from 1") // NON-NLS
          .field("target.imageCount", int.class, "images of the series") // NON-NLS
          .field("id", GraphicId.class, "the graphic drawn") // NON-NLS
          .field("type", String.class, "the graphic type") // NON-NLS
          .field("layer", "object", "the layer of the graphic") // NON-NLS
          .field("layer.name", LayerName.class, "the layer name, AI for a remote caller") // NON-NLS
          .field("layer.type", String.class, "the layer type") // NON-NLS
          .field("measurements", "array", "the measured values of the graphic") // NON-NLS
          .field("measurements[].key", String.class, "stable name of the measurement") // NON-NLS
          .field("measurements[].name", String.class, "English name") // NON-NLS
          .field("measurements[].value", double.class, "the value") // NON-NLS
          .field("measurements[].unit", String.class, "UCUM code of the unit") // NON-NLS
          .field(
              "measurements[].provenance", "object", "where the calibration comes from") // NON-NLS
          .build();
    }

    @Mixin ViewOptions target;

    @Option(
        names = "--type",
        paramLabel = "<type>",
        description = "${COMPLETION-CANDIDATES}; or --tool-key for any tool of the registry.")
    MeasureType type;

    @Option(
        names = "--tool-key",
        paramLabel = "<key>",
        description = "A tool key from 'measure:tools', for the tools --type does not name.")
    String tool;

    @Option(
        names = "--points",
        required = true,
        paramLabel = "<image-polygon>",
        description = "Vertices as x,y pairs; rectangle and ellipse take two opposite corners.")
    ImagePolygon points;

    @Mixin SpaceOptions space;

    @Override
    protected void run() {
      if ((type == null) == (tool == null)) {
        throw invalid("Give --type or --tool-key");
      }
      int count = points.points().size();
      org.weasis.core.ui.model.graphic.GraphicToolDescriptor descriptor = null;
      if (type != null) {
        if (count < type.minPoints || count > type.maxPoints) {
          String expected =
              type.maxPoints == Integer.MAX_VALUE
                  ? "at least " + type.minPoints
                  : String.valueOf(type.minPoints);
          throw invalid(type.name().toLowerCase(Locale.ROOT) + " needs " + expected + " x,y pairs");
        }
      } else {
        descriptor =
            org.weasis.core.ui.model.graphic.GraphicRegistry.getInstance()
                .descriptor(tool)
                .orElseThrow(
                    () ->
                        CommandFailure.unknownHandle(
                            "Unknown tool: " + tool, "measure:tools")); // NON-NLS
        if (count < descriptor.minPoints()) {
          throw invalid(tool + " needs at least " + descriptor.minPoints() + " x,y pairs");
        }
      }
      final org.weasis.core.ui.model.graphic.GraphicToolDescriptor chosen = descriptor;
      String body =
          GuiExecutor.invokeAndRethrow(
              () -> {
                Target resolved = target.withImage();
                DefaultView2d<DicomImageElement> view = resolved.view();
                Graphic graphic;
                try {
                  List<Point2D> pts = toImage(view, points, space);
                  graphic =
                      chosen == null ? type.build(pts) : chosen.prototype().get().buildGraphic(pts);
                } catch (InvalidShapeException e) {
                  throw new IllegalArgumentException("Invalid shape: " + e.getMessage(), e);
                }
                GraphicLayer layer = aiLayer(view, LayerType.MEASURE);
                AbstractGraphicModel.addGraphicToModel(view, layer, graphic);
                view.settleGraphicUndo(); // one undo step per command, not per 300 ms burst
                view.getJComponent().repaint();
                var measurable = view.getMeasurableLayer();
                Unit spatial = spatialUnit();
                List<MeasureItem> items =
                    Measurement.computingAll(
                        () -> graphic.computeMeasurements(measurable, true, spatial));
                return JsonUtil.createObjectBuilder()
                    .add("target", ViewDisplayState.target(resolved.container(), view)) // NON-NLS
                    .add("id", graphic.getUuid()) // NON-NLS
                    .add(
                        "type", // NON-NLS
                        chosen == null ? type.name().toLowerCase(Locale.ROOT) : chosen.key())
                    .add("layer", layerJson(layer)) // NON-NLS
                    .add(
                        "measurements", // NON-NLS
                        measurementsJson(
                            items, spatial, measurable.getPixelValueUnit(), calibrationOf(view)))
                    .build()
                    .toString();
              });
      print(body);
    }
  }

  @Command(
      name = "clear-ai",
      description =
          "Removes every graphic drawn by the agent in the view, or only those of --id; an id the"
              + " view no longer holds is ignored.")
  @Since("5.0")
  static class ClearAi extends AbstractVerb {
    @Mixin ViewOptions target;

    @Option(
        names = "--id",
        paramLabel = "<graphic-id>",
        description = "Graphic to remove, from 'graphics' or the verb that drew it; repeatable.")
    @Since("5.0")
    List<GraphicId> ids;

    @Override
    protected void run() {
      String body =
          GuiExecutor.invokeAndRethrow(
              () -> {
                Target resolved = target.resolve();
                DefaultView2d<DicomImageElement> view = resolved.view();
                GraphicModel model = view.getGraphicManager();
                List<Graphic> ours =
                    model.getAllGraphics().stream()
                        .filter(
                            g ->
                                g.getLayer() != null
                                    && AI_LAYER_NAME.equals(g.getLayer().getName())
                                    && (ids == null
                                        || ids.stream()
                                            .anyMatch(id -> id.value().equals(g.getUuid()))))
                        .toList();
                ours.forEach(model::removeGraphic);
                view.getJComponent().repaint();
                return JsonUtil.createObjectBuilder()
                    .add("target", ViewDisplayState.target(resolved.container(), view)) // NON-NLS
                    .add("removed", ours.size()) // NON-NLS
                    .build()
                    .toString();
              });
      print(body);
    }
  }

  /** How the panes of a viewer follow each other. */
  enum SyncMode {
    NONE,
    STACK,
    TILE;

    @Override
    public String toString() {
      return name().toLowerCase(Locale.ROOT);
    }
  }

  @Command(
      name = "sync",
      description =
          "Sets how the panes of a viewer follow each other and returns its state: none turns the "
              + "synchronization off, another mode turns it on; with no argument the state is "
              + "returned unchanged.")
  static class Sync extends ViewerVerb {
    @Option(
        names = "--mode",
        paramLabel = "<sync-mode>",
        description = "none, stack or tile, among the modes the viewer offers.")
    @Since("5.0")
    SyncMode mode;

    @Override
    boolean hasChange() {
      return mode != null;
    }

    @Override
    void apply(ImageViewerPlugin<DicomImageElement> container) {
      ToggleButtonListener synchMode = action(ActionW.SYNCH_MODE);
      if (mode == SyncMode.NONE) {
        synchMode.setSelected(false);
        return;
      }
      ComboItemListener<SynchView> synch = action(ActionW.SYNCH);
      List<String> offered = new ArrayList<>();
      offered.add(SyncMode.NONE.toString());
      for (Object item : synch.getAllItem()) {
        if (item instanceof SynchView view) {
          if (mode.toString().equalsIgnoreCase(view.getCommand())) {
            synch.setSelectedItem(view);
            synchMode.setSelected(true);
            return;
          }
          offered.add(view.getCommand().toLowerCase(Locale.ROOT));
        }
      }
      throw new IllegalArgumentException(
          "This viewer does not offer the '" + mode + "' synchronization, only: " + offered);
    }
  }

  /** How a viewport shows its series: one image, or a grid of tiles. */
  static class ViewportMode {
    @Option(
        names = "--tiled",
        paramLabel = "<rows>x<cols>",
        description =
            "Shows the series of the pane on this grid of tiles, successive images; rows then "
                + "columns, as in the grid ids (1x2 is one row of two).")
    @Since("5.0")
    String tiled;

    @Option(names = "--stack", description = "Returns the pane to a single image.")
    @Since("5.0")
    boolean stack;
  }

  @Command(
      name = "viewport",
      description =
          "Viewport of a pane: --tiled shows its series on a grid of tiles, --stack returns it to "
              + "one image; the state of the viewer, with its cells, is returned. With no "
              + "argument the state is returned unchanged.")
  @Since("5.0")
  static class Viewport extends AbstractVerb {
    @Mixin ViewOptions target;

    @ArgGroup(exclusive = true)
    ViewportMode mode;

    @Override
    protected void run() {
      HangingLayout.Tiling tiling =
          mode != null && mode.tiled != null ? HangingLayout.Tiling.parse(mode.tiled) : null;
      JsonObject state =
          GuiExecutor.invokeAndRethrow(
              () -> {
                Target resolved = target.resolve();
                ImageViewerPlugin<DicomImageElement> container = resolved.container();
                if (mode != null) {
                  ViewportPane<DicomImageElement> pane = container.getOwningPane(resolved.view());
                  if (pane == null) {
                    throw new IllegalStateException("The pane is not a viewport of the viewer");
                  }
                  focus(resolved);
                  if (tiling != null) {
                    pane.switchToTiled(
                        tiling.cols(), tiling.rows(), () -> container.createDefaultView(null));
                  } else {
                    pane.switchToStack();
                  }
                }
                return ViewDisplayState.ofViewer(container);
              });
      print(isJson() ? state.toString() : ViewDisplayState.textViewer(state));
    }
  }

  @Command(
      name = "hang",
      description =
          "Hangs series in the cells of a viewer in one call: --grid picks the grid, each --cell "
              + "puts a series in a cell (an empty value clears it), --tiled tiles a cell, --sync "
              + "and --select set the synchronization and the selected cell; --file applies a "
              + "layout saved by 'workspace:save'. The state of the viewer is returned. With no "
              + "argument the current layout is returned, in the form --file takes.")
  @Since("5.0")
  static class Hang extends AbstractVerb {
    @Mixin ViewerOptions target;

    @Option(
        names = "--grid",
        paramLabel = "<grid-id>",
        description = "Grid to apply, by id from 'grid'.")
    GridId grid;

    @Option(
        names = "--cell",
        paramLabel = "<cell>=<series-uid>",
        description = "Series shown in that cell, from 1; an empty value clears the cell.")
    Map<Integer, String> cells;

    @Option(
        names = "--tiled",
        paramLabel = "<cell>=<rows>x<cols>",
        description = "Tiles of that cell; 1x1 returns it to a single image.")
    Map<Integer, String> tiled;

    @Option(
        names = "--sync",
        paramLabel = "<sync-mode>",
        description = "none, stack or tile, among the modes the viewer offers.")
    SyncMode sync;

    @Option(names = "--select", paramLabel = "<cell>", description = "Cell to select, from 1.")
    Integer select;

    @Option(
        names = "--file",
        paramLabel = "<input-path>",
        description = "A layout written by 'workspace:save' or by this verb without argument.")
    InputPath file;

    boolean hasChange() {
      return grid != null
          || cells != null
          || tiled != null
          || sync != null
          || select != null
          || file != null;
    }

    @Override
    protected void run() {
      if (!hasChange()) {
        JsonObject layout =
            GuiExecutor.invokeAndRethrow(() -> target.resolve().captureLayout().toJson());
        print(layout.toString());
        return;
      }
      HangingLayout layout = file != null ? readFile() : build();
      if (file != null && (grid != null || cells != null || tiled != null || sync != null)) {
        throw new IllegalArgumentException("--file cannot be combined with the other options");
      }
      Map<String, MediaSeries<? extends MediaElement>> resolved = resolveSeries(layout);
      JsonObject state =
          GuiExecutor.invokeAndRethrow(
              () -> {
                ImageViewerPlugin<DicomImageElement> container = target.resolve();
                focus(container);
                MigLayoutModel gridModel =
                    layout.grid() != null
                        ? Grid.requireGrid(container, new GridId(layout.grid()))
                        : container.getLayoutModel();
                int cells = gridModel.getCellCount();
                for (HangingLayout.Cell cell : layout.cells()) {
                  if (cell.position() >= cells) {
                    throw new IllegalArgumentException(
                        "No cell "
                            + (cell.position() + 1)
                            + " in the grid "
                            + gridModel.getId()
                            + " ("
                            + cells
                            + " cells)");
                  }
                }
                if (!container.hang(layout, id -> Optional.ofNullable(resolved.get(id)))) {
                  throw new IllegalStateException("This viewer does not hang layouts");
                }
                return ViewDisplayState.ofViewer(container);
              });
      print(isJson() ? state.toString() : ViewDisplayState.textViewer(state));
    }

    private HangingLayout build() {
      HangingLayout.Builder builder = HangingLayout.builder();
      if (grid != null) {
        builder.grid(grid.value());
      }
      if (sync != null) {
        builder.synch(sync.toString());
      }
      if (select != null) {
        builder.select(select);
      }
      if (cells != null) {
        cells.forEach(
            (cell, uid) ->
                builder.series(position(cell), uid == null || uid.isBlank() ? null : uid));
      }
      if (tiled != null) {
        tiled.forEach(
            (cell, grid) -> {
              HangingLayout.Tiling tiling = HangingLayout.Tiling.parse(grid);
              builder.tiled(
                  position(cell), tiling.cols() == 1 && tiling.rows() == 1 ? null : tiling);
            });
      }
      return builder.build();
    }

    /** Cells are numbered from 1 on the command line and from 0 in the layout. */
    private static int position(int cell) {
      if (cell < 1) {
        throw new IllegalArgumentException("Cells are numbered from 1, got: " + cell);
      }
      return cell - 1;
    }

    private HangingLayout readFile() {
      try (JsonReader reader = JsonUtil.createReader(Files.newBufferedReader(file.value()))) {
        return HangingLayout.fromJson(reader.readObject());
      } catch (IOException | JsonException e) {
        throw new IllegalArgumentException(
            "Cannot read the layout " + file + ": " + e.getMessage());
      }
    }

    /** Every series the layout names must be loaded: an unknown id fails before any change. */
    private static Map<String, MediaSeries<? extends MediaElement>> resolveSeries(
        HangingLayout layout) {
      SeriesResolver resolver = SeriesResolver.ofApplication();
      Map<String, MediaSeries<? extends MediaElement>> resolved = new HashMap<>();
      for (HangingLayout.Cell cell : layout.cells()) {
        cell.seriesId()
            .ifPresent(
                id ->
                    resolved.put(
                        id,
                        resolver
                            .resolve(id)
                            .orElseThrow(
                                () ->
                                    CommandFailure.unknownHandle(
                                        "Unknown series id: " + id, "dicom:list")))); // NON-NLS
      }
      return resolved;
    }
  }

  // ------------------------------------------------------------------------------------------
  // Display verbs: preset, rotate, flip
  // ------------------------------------------------------------------------------------------

  /** Identifies a window/level preset: the id of a configured one, or its name. */
  @Definition(value = "the id of a window level preset, from view2d:preset", handle = true)
  public record PresetId(String value) implements SemanticType {

    private static final String EXPECTED = "a preset id or name from 'preset'"; // NON-NLS

    public PresetId {
      value = SemanticType.handle(value, EXPECTED);
    }

    public static PresetId parse(String text) {
      return new PresetId(text);
    }

    @Override
    public String toString() {
      return value;
    }
  }

  @Command(
      name = "preset",
      description =
          "Applies a window/level preset to a pane and returns its display state, or lists the "
              + "presets of its image when none is given. The presets belong to the image, so the "
              + "pane given by --view and --pane is selected first.")
  @Since("5.0")
  @Produces({PresetId.class})
  static class Preset extends AbstractVerb implements Returns {
    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field(
              "presets", "array", "the presets of the series, the selected one marked") // NON-NLS
          .field("presets[].preset", PresetId.class, "the preset id") // NON-NLS
          .field("presets[].name", String.class, "English name") // NON-NLS
          .field("presets[].selected", boolean.class, "true for the preset applied") // NON-NLS
          .field("presets[].window", WindowWidth.class, "the window width") // NON-NLS
          .field("presets[].level", WindowCenter.class, "the window center") // NON-NLS
          .build();
    }

    @Mixin ViewOptions target;

    @Option(
        names = "--preset",
        paramLabel = "<preset-id>",
        description = "Preset id, or its name: in English or as the viewer shows it.")
    @Since("5.0")
    PresetId preset;

    @Override
    protected void run() {
      print(
          GuiExecutor.invokeAndRethrow(
              () -> {
                Target resolved = target.resolve();
                focus(resolved);
                ComboItemListener<Object> presets = action(ActionW.PRESET);
                if (preset == null) {
                  return presetsJson(presets);
                }
                presets.setSelectedItem(require(presets, preset));
                return state(resolved);
              }));
    }

    private String state(Target resolved) {
      JsonObject state = ViewDisplayState.of(resolved.container(), resolved.view());
      return isJson() ? state.toString() : ViewDisplayState.text(state);
    }

    /** The preset of that id or name, or an error naming the ones the image offers. */
    private static Object require(ComboItemListener<Object> presets, PresetId id) {
      for (Object item : presets.getAllItem()) {
        if (item != null
            && (id.value().equalsIgnoreCase(presetId(item))
                || id.value().equalsIgnoreCase(PresetNames.englishName(item))
                || id.value().equalsIgnoreCase(PresetNames.displayName(item)))) {
          return item;
        }
      }
      throw new IllegalArgumentException(
          "Unknown preset '" + id + "', available: " + presetIds(presets));
    }

    /** The configured id, or one derived from the name for a preset the image itself carries. */
    private static String presetId(Object item) {
      if (item instanceof PresetWindowLevel preset) {
        return DicomViewStateAdapter.idOf(preset);
      }
      return DicomViewStateAdapter.slugOf(item.toString());
    }

    private static List<String> presetIds(ComboItemListener<Object> presets) {
      List<String> ids = new ArrayList<>();
      for (Object item : presets.getAllItem()) {
        if (item != null) {
          ids.add(presetId(item));
        }
      }
      return ids;
    }

    private static String presetsJson(ComboItemListener<Object> presets) {
      Object selected = presets.getSelectedItem();
      JsonArrayBuilder array = JsonUtil.createArrayBuilder();
      for (Object item : presets.getAllItem()) {
        if (item == null) {
          continue;
        }
        JsonObjectBuilder o =
            JsonUtil.createObjectBuilder()
                .add("preset", presetId(item)) // NON-NLS
                .add("name", PresetNames.englishName(item)) // NON-NLS
                .add("selected", item.equals(selected)); // NON-NLS
        if (item instanceof PresetWindowLevel p) {
          o.add("window", p.getWindow()).add("level", p.getLevel()); // NON-NLS
        }
        array.add(o);
      }
      return JsonUtil.createObjectBuilder().add("presets", array).build().toString(); // NON-NLS
    }
  }

  @Command(
      name = "rotate",
      description =
          "Turns the image of a pane clockwise and returns its display state; with no argument the "
              + "state is returned unchanged.")
  @Since("5.0")
  static class Rotate extends DisplayVerb {
    @Option(
        names = "--degrees",
        paramLabel = "<degrees>",
        description = "Absolute angle, clockwise; any integer, reduced to 0-359.")
    Degrees degrees;

    @Option(
        names = "--by",
        paramLabel = "<degrees>",
        description = "Turns by this many degrees, negative counter-clockwise.")
    @Since("5.0")
    Integer by;

    @Override
    boolean hasChange() {
      return degrees != null || by != null;
    }

    @Override
    void validate() {
      if (degrees != null && by != null) {
        throw invalid("Give --degrees or --by, not both");
      }
    }

    @Override
    void apply(Target target) {
      SliderChangeListener rotation = action(ActionW.ROTATION);
      int value = degrees != null ? degrees.value() : rotation.getSliderValue() + by;
      rotation.setSliderValue(new Degrees(value).value());
    }
  }

  @Command(
      name = "sort",
      description =
          "Orders the images of the stack a pane shows, by a sort key and a direction, and returns "
              + "the display state ('sort', 'inverseStack'); with no argument the state is "
              + "returned unchanged. 'slice-position' orders along the positive patient axis "
              + "whatever the acquisition direction (feet to head for an axial stack, right to "
              + "left, front to back), so --inverse true reads head to feet.")
  @Since("5.0")
  static class Sort extends DisplayVerb {
    @Option(
        names = "--key",
        paramLabel = "<sort-key>",
        description =
            "instance, slice-position, slice-location, content-time, acquisition-time, b-value.")
    String key;

    @Option(
        names = "--inverse",
        paramLabel = "<true|false>",
        arity = "1",
        description = "Reads the stack backwards.")
    Boolean inverse;

    @Override
    boolean hasChange() {
      return key != null || inverse != null;
    }

    @Override
    void validate() {
      if (key != null && SortSeriesStack.fromKey(key).isEmpty()) {
        throw invalid("Unknown sort key: " + key);
      }
    }

    @Override
    void apply(Target target) {
      if (key != null) {
        ComboItemListener<?> sort = action(ActionW.SORT_STACK);
        sort.setSelectedItem(SortSeriesStack.fromKey(key).orElseThrow());
      }
      if (inverse != null) {
        ToggleButtonListener direction = action(ActionW.INVERSE_STACK);
        direction.setSelected(inverse);
      }
    }
  }

  @Command(
      name = "fusion",
      description =
          "Blends another series of the study over the one a pane shows (PET over CT, SPECT over "
              + "MR...): --series starts or replaces the overlay, --color-map and --opacity change "
              + "the blend, --off removes it; the display state returns the blend under 'blend'. "
              + "With no argument the state is returned unchanged.")
  @Since("5.0")
  static class Fusion extends DisplayVerb {
    @Option(
        names = "--series",
        paramLabel = "<series-uid>",
        description =
            "The overlay series, from 'dicom:list'; it must share the frame of reference.")
    SeriesUid series;

    @Option(
        names = "--color-map",
        paramLabel = "<color-map-id>",
        description = "Color map of the overlay, from 'color:maps'.")
    String colorMap;

    @Option(
        names = "--opacity",
        paramLabel = "<0-1>",
        description = "Opacity of the overlay, 0 transparent to 1 opaque.")
    Double opacity;

    @Option(names = "--off", description = "Removes the overlay.")
    boolean off;

    @Override
    boolean hasChange() {
      return series != null || colorMap != null || opacity != null || off;
    }

    @Override
    void validate() {
      if (off && (series != null || colorMap != null || opacity != null)) {
        throw invalid("--off cannot be combined with the other options");
      }
      if (opacity != null && (opacity < 0 || opacity > 1)) {
        throw invalid("--opacity is between 0 and 1");
      }
      if (colorMap != null && ViewState.colorMapOf(colorMap).isEmpty()) {
        throw invalid("Unknown color map: " + colorMap);
      }
    }

    @Override
    @SuppressWarnings("unchecked")
    void apply(Target target) {
      ViewCanvas<DicomImageElement> view = target.view();
      if (off) {
        OpManager disOp = view.getDisplayOpManager();
        disOp.setParamValue(FusionOp.OP_NAME, FusionOp.P_FUSION_ENABLED, Boolean.FALSE);
        disOp.setParamValue(FusionOp.OP_NAME, FusionOp.P_FUSION_SERIES, null);
        view.getImageLayer().updateDisplayOperations();
        EventManager.getInstance().refreshFusionWindowControl();
        return;
      }
      if (view.getImage() == null) {
        throw new IllegalStateException("No image displayed in the pane");
      }
      FusionState current = FusionController.snapshot(view);
      if (series == null && current == null) {
        throw new IllegalStateException("No overlay on the pane: give --series");
      }
      MediaSeries<DicomImageElement> overlay =
          series == null
              ? current.series()
              : (MediaSeries<DicomImageElement>)
                  SeriesResolver.ofApplication()
                      .resolve(series.value())
                      .orElseThrow(
                          () ->
                              CommandFailure.unknownHandle(
                                  "Unknown series id: " + series, "dicom:list")); // NON-NLS
      JsonObjectBuilder params = JsonUtil.createObjectBuilder();
      if (current != null && series == null) {
        view.getViewStateAdapter().blend(view).ifPresent(b -> b.params().forEach(params::add));
      }
      if (colorMap != null) {
        params.add("colorMap", colorMap); // NON-NLS
      }
      if (opacity != null) {
        params.add("overlayOpacity", opacity); // NON-NLS
      }
      view.getViewStateAdapter().blend(view, overlay, params.build());
    }
  }

  enum Switch {
    ON,
    OFF;

    @Override
    public String toString() {
      return name().toLowerCase(Locale.ROOT);
    }
  }

  /** The axis a flip mirrors the image about. */
  enum FlipAxis {
    HORIZONTAL,
    VERTICAL;

    @Override
    public String toString() {
      return name().toLowerCase(Locale.ROOT);
    }
  }

  @Command(
      name = "flip",
      description =
          "Mirrors the image of a pane and returns its display state; with no argument the state "
              + "is returned unchanged. A vertical flip is the horizontal one turned by 180°, the "
              + "form DICOM presentation states use.")
  @Since("5.0")
  static class Flip extends DisplayVerb {
    @Parameters(arity = "0..1", paramLabel = "on|off", description = "${COMPLETION-CANDIDATES}.")
    Switch state;

    @Option(
        names = "--axis",
        paramLabel = "<flip-axis>",
        defaultValue = "horizontal",
        description = "horizontal or vertical (default: ${DEFAULT-VALUE}).")
    @Since("5.0")
    FlipAxis axis;

    @Override
    boolean hasChange() {
      return state != null;
    }

    @Override
    void apply(Target target) {
      boolean on = state == Switch.ON;
      action(ActionW.FLIP).setSelected(on);
      if (axis == FlipAxis.VERTICAL) {
        SliderChangeListener rotation = action(ActionW.ROTATION);
        int half = on ? 180 : -180;
        rotation.setSliderValue(new Degrees(rotation.getSliderValue() + half).value());
      }
    }
  }

  /** The projection of a thick slab, as the Slab menu names them. */
  enum SlabMode {
    NONE(MipView.Type.NONE),
    MIP(MipView.Type.MAX),
    MINIP(MipView.Type.MIN),
    MEAN(MipView.Type.MEAN);

    final MipView.Type type;

    SlabMode(MipView.Type type) {
      this.type = type;
    }

    static SlabMode of(MipView.Type type) {
      return Arrays.stream(values()).filter(m -> m.type == type).findFirst().orElse(NONE);
    }

    @Override
    public String toString() {
      return name().toLowerCase(Locale.ROOT);
    }
  }

  @Command(
      name = "slab",
      description =
          "Shows a pane through a thick slab, as the Slab menu does: a projection (mip, minip or"
              + " mean) over a thickness in mm around the current image of a stack or the plane of"
              + " an MPR view; 'none' comes back to plain slices. Waits until the slab is built and"
              + " returns the display state of the pane with its slab; with no argument the state"
              + " is returned unchanged.")
  @Since("5.0")
  static class SlabVerb extends AbstractVerb {
    private static final long BUILD_TIMEOUT_MS = 120_000;

    @Mixin ViewOptions target;

    @Option(
        names = "--mode",
        paramLabel = "<slab-mode>",
        description = "none, mip, minip or mean (default: mip when a thickness is given).")
    SlabMode mode;

    @Option(
        names = "--thickness",
        paramLabel = "<mm>",
        description =
            "Thickness of the slab in mm, rounded to whole images or voxels (default: the current"
                + " one, or 10 mm).")
    Double thickness;

    @Override
    protected void run() {
      if (thickness != null && thickness <= 0) {
        throw invalid("--thickness is positive");
      }
      if (mode == SlabMode.NONE && thickness != null) {
        throw invalid("--thickness has no meaning with --mode none");
      }
      boolean change = mode != null || thickness != null;
      Slab[] applied = new Slab[1];
      Target[] resolved = new Target[1];
      GuiExecutor.invokeAndRethrow(
          () -> {
            resolved[0] = target.resolve();
            if (change) {
              focus(resolved[0]);
            }
            Slab slab =
                Slab.of(resolved[0].view())
                    .orElseThrow(
                        () ->
                            new IllegalStateException(
                                "The pane cannot show a slab: it needs a series of at least "
                                    + DefaultView2d.MINIMAL_IMAGES_FOR_3D
                                    + " images that make a volume"));
            if (change) {
              MipView.Type type =
                  mode != null ? mode.type : slab.isOn() ? slab.type() : MipView.Type.MAX;
              int extent =
                  thickness != null
                      ? slab.extentOf(thickness)
                      : slab.isOn() ? slab.extent() : slab.extentOf(Slab.DEFAULT_MM);
              slab = slab.apply(type, extent);
            }
            applied[0] = slab;
            return null;
          });
      // a stack builds its slab in the background: the answer describes the picture, not a promise
      if (applied[0].view() instanceof MipView mip) {
        long limit = System.currentTimeMillis() + BUILD_TIMEOUT_MS;
        while (mip.isProcessRunning() && System.currentTimeMillis() < limit) {
          try {
            Thread.sleep(50);
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            break;
          }
        }
      }
      JsonObject state =
          GuiExecutor.invokeAndRethrow(
              () -> {
                Slab slab = applied[0];
                JsonObjectBuilder body =
                    JsonUtil.createObjectBuilder(
                        ViewDisplayState.of(resolved[0].container(), slab.view()));
                return body.add(
                        "slab", // NON-NLS
                        JsonUtil.createObjectBuilder()
                            .add("on", slab.isOn()) // NON-NLS
                            .add("mode", SlabMode.of(slab.type()).toString()) // NON-NLS
                            .add("thicknessMm", round2(slab.millimeters())) // NON-NLS
                            .add("extent", slab.extent()) // NON-NLS
                            .add("maxExtent", slab.maxExtent())) // NON-NLS
                    .build();
              });
      print(
          isJson()
              ? state.toString()
              : ViewDisplayState.text(state)
                  + " slab="
                  + (applied[0].isOn() ? applied[0].summary() : "none")); // NON-NLS
    }

    private static double round2(double v) {
      return Math.round(v * 100.0) / 100.0;
    }
  }

  @Command(
      name = "annotate",
      description =
          "Adds a text annotation on the AI layer of a pane: with --at it points at that place with "
              + "an arrow, with --label-at alone it is a caption, text where you put it and nothing "
              + "else drawn.")
  @Since("5.0")
  static class Annotate extends AbstractVerb {
    private static final double LABEL_OFFSET = 30;

    @Mixin ViewOptions target;

    @Option(
        names = "--at",
        paramLabel = "<image-point>",
        description = "Place the annotation points at; without it the text stands alone.")
    ImagePoint at;

    @Option(names = "--text", required = true, paramLabel = "<text>", description = "Text to show.")
    String text;

    @Option(
        names = "--label-at",
        paramLabel = "<image-point>",
        description = "Position of the text itself (default: above and right of --at).")
    ImagePoint labelAt;

    @Mixin SpaceOptions space;

    @Override
    protected void run() {
      if (text.isBlank()) {
        throw invalid("--text must not be blank");
      }
      if (at == null && labelAt == null) {
        throw invalid("Give --at to point at a place, or --label-at to write a caption");
      }
      String body =
          GuiExecutor.invokeAndRethrow(
              () -> {
                Target resolved = target.withImage();
                DefaultView2d<DicomImageElement> view = resolved.view();
                Point2D anchorPt = at == null ? null : toImage(view, at, space);
                Point2D labelPt =
                    labelAt == null
                        ? new Point2D.Double(
                            anchorPt.getX() + LABEL_OFFSET, anchorPt.getY() - LABEL_OFFSET)
                        : toImage(view, labelAt, space);
                AnnotationGraphic graphic = new AnnotationGraphic();
                try {
                  // a null anchor is the caption form: the graphic then draws the label alone
                  graphic.buildGraphic(Arrays.asList(anchorPt, labelPt));
                } catch (InvalidShapeException e) {
                  throw new IllegalArgumentException("Invalid annotation: " + e.getMessage(), e);
                }
                graphic.setLabels(new String[] {text});
                GraphicLayer layer = aiLayer(view, LayerType.ANNOTATION);
                AbstractGraphicModel.addGraphicToModel(view, layer, graphic);
                view.settleGraphicUndo(); // one undo step per command, not per 300 ms burst
                view.getJComponent().repaint();
                return JsonUtil.createObjectBuilder()
                    .add("target", ViewDisplayState.target(resolved.container(), view)) // NON-NLS
                    .add("id", graphic.getUuid()) // NON-NLS
                    .add("layer", layerJson(layer)) // NON-NLS
                    .add("text", text) // NON-NLS
                    .add("arrow", anchorPt != null) // NON-NLS
                    .build()
                    .toString();
              });
      print(body);
    }
  }

  /** Undo or redo of the graphics of a pane: the history the view keeps, driven headlessly. */
  abstract static class UndoVerb extends AbstractVerb {
    @Mixin ViewOptions target;

    abstract boolean act(GraphicUndoHistory history);

    abstract String key();

    @Override
    protected void run() {
      JsonObject json =
          GuiExecutor.invokeAndRethrow(
              () -> {
                Target resolved = target.withImage();
                DefaultView2d<DicomImageElement> view = resolved.view();
                GraphicUndoHistory history = view.getGraphicUndo();
                if (history == null || !history.isEnabled()) {
                  throw new CommandFailure(
                      CommandError.of(
                          CommandError.NOT_APPLICABLE,
                          "The undo of the drawings is off (weasis.draw.undo.limit is 0)"));
                }
                view.settleGraphicUndo();
                boolean done = act(history);
                return JsonUtil.createObjectBuilder()
                    .add("target", ViewDisplayState.target(resolved.container(), view)) // NON-NLS
                    .add(key(), done)
                    .add("canUndo", history.canUndo()) // NON-NLS
                    .add("canRedo", history.canRedo()) // NON-NLS
                    .add("graphics", view.getGraphicManager().getAllGraphics().size()) // NON-NLS
                    .build();
              });
      print(isJson() ? json.toString() : (json.getBoolean(key()) ? key() : "nothing to " + key()));
    }
  }

  @Command(
      name = "undo",
      description =
          "Undoes the last change of the drawings of a pane (a graphic added, moved, resized, "
              + "deleted or pasted, by the mouse or by a command) and returns whether something "
              + "was undone and what remains to undo or redo. Closing a view or changing its "
              + "series clears the history.")
  @Since("5.0")
  static class Undo extends UndoVerb {
    @Override
    boolean act(GraphicUndoHistory history) {
      return history.undo();
    }

    @Override
    String key() {
      return "undone"; // NON-NLS
    }
  }

  @Command(
      name = "export-cine",
      description =
          "Writes the images of the series a pane shows as an animation, frame by frame as the pane"
              + " displays them (window/level, annotations, identity masking): --out names the file"
              + " and its format (.apng or .png, .gif, or .dcm for a DICOM Secondary Capture that"
              + " can be imported next to the study); the verb returns once the file is written.")
  @Since("5.0")
  static class ExportCine extends AbstractVerb implements Returns {
    @Mixin ViewOptions target;

    @Option(
        names = "--out",
        required = true,
        paramLabel = "<output-path>",
        description =
            "File to write; the extension selects APNG (.apng, .png), GIF, DICOM (.dcm), or MP4"
                + " (.mp4) where the computer has an H.264 encoder.")
    OutputPath out;

    @Option(
        names = "--force",
        description = "Replace the file when it exists and was not written by this session.")
    boolean force;

    @Option(
        names = "--first",
        paramLabel = "<image-index>",
        description = "First image of the loop, from 1 (default: the first of the series).")
    ImageIndex first;

    @Option(
        names = "--last",
        paramLabel = "<image-index>",
        description = "Last image of the loop (default: the last of the series).")
    ImageIndex last;

    @Option(
        names = "--step",
        paramLabel = "<images>",
        description = "Images skipped between two frames (default: 1, every image).")
    int step = 1;

    @Option(
        names = "--rate",
        paramLabel = "<fps>",
        description = "Frames per second of the animation (default: the cine speed of the pane).")
    Double rate;

    @Option(
        names = "--scope",
        paramLabel = "<view|layout|window>",
        description = "What each frame shows: the pane (default), the whole layout, or the window.")
    ViewCapture.Scope scope = ViewCapture.Scope.VIEW;

    @Option(
        names = "--scale",
        paramLabel = "<factor>",
        description = "Size of the frames against the display, 0.1 to 1 (default: 1).")
    double scale = 1.0;

    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field("target", "object", "the view and pane exported") // NON-NLS
          .field("target.view", ViewId.class, "the view") // NON-NLS
          .field("target.pane", PaneIndex.class, "the pane in its grid") // NON-NLS
          .field("target.series", "series-uid", "the series shown") // NON-NLS
          .field("file", String.class, "the file written") // NON-NLS
          .field("format", String.class, "apng, gif or dcm") // NON-NLS
          .field("frames", int.class, "frames written") // NON-NLS
          .field("durationMs", long.class, "length of the animation") // NON-NLS
          .field("frameDurationMs", int.class, "milliseconds per frame") // NON-NLS
          .field("width", int.class, "width of a frame") // NON-NLS
          .field("height", int.class, "height of a frame") // NON-NLS
          .field("scope", String.class, "view, layout or window") // NON-NLS
          .field("first", int.class, "first image of the loop") // NON-NLS
          .field("last", int.class, "last image of the loop") // NON-NLS
          .field("step", int.class, "images between two frames") // NON-NLS
          .build();
    }

    @Override
    protected void run() throws IOException {
      if (step < 1) {
        throw invalid("--step is at least 1");
      }
      if (scale <= 0 || scale > 1) {
        throw invalid("--scale is between 0.1 and 1");
      }
      Path file = out.value();
      AnimationVerbs.requireWritable(file, force);
      record Prepared(
          Target target,
          FrameGrabber grabber,
          CineFrameSource source,
          FrameSink sink,
          int firstImage,
          int lastImage,
          int durationMs) {}
      CaptureScope captureScope = scope.toCaptureScope();
      Prepared prepared =
          GuiExecutor.invokeAndRethrow(
              () -> {
                Target resolved = target.withImage();
                focus(resolved);
                CaptureGuard.requireCapturable(
                    CaptureGuard.panesOf(captureScope, resolved.view(), resolved.container()));
                SliderCineListener cine = action(ActionW.SCROLL_SERIES);
                if (!cine.isActionEnabled() || cine.getSliderMax() <= cine.getSliderMin()) {
                  throw new IllegalStateException("The pane shows one image: nothing to animate");
                }
                int min = cine.getSliderMin();
                int max = cine.getSliderMax();
                int from = first == null ? min : first.value();
                int to = last == null ? max : last.value();
                if (from < min || from > max || to < min || to > max || to < from) {
                  throw new IllegalArgumentException(
                      "--first and --last are between "
                          + min
                          + " and "
                          + max
                          + ", first before last");
                }
                double fps = rate == null ? Math.max(1, cine.getSpeed()) : rate;
                int durationMs = AnimationVerbs.frameDurationMs(fps);
                FrameSinkFactory factory =
                    AnimationVerbs.sinkFor(
                        file, resolved.view().getSeries(), "export-cine"); // NON-NLS
                FrameGrabber grabber =
                    new FrameGrabber(
                        captureScope,
                        resolved.view(),
                        resolved.container(),
                        AnimationVerbs.maskingForCommand(),
                        scale);
                grabber.prepare();
                FrameSink sink;
                try {
                  sink = factory.create(file, AnimationVerbs.maskingForCommand());
                } catch (IOException e) {
                  grabber.release();
                  throw new IllegalStateException(
                      "Cannot create " + file + ": " + e.getMessage(), e);
                }
                return new Prepared(
                    resolved,
                    grabber,
                    new CineFrameSource(grabber, cine, from, to, step, durationMs),
                    sink,
                    from,
                    to,
                    durationMs);
              });
      int frames = AnimationVerbs.export(prepared.source(), prepared.sink(), prepared.grabber());
      CommandContext.current().addFile(file);
      JsonObject targetJson =
          GuiExecutor.invokeAndRethrow(
              () ->
                  ViewDisplayState.target(prepared.target().container(), prepared.target().view())
                      .build());
      print(
          AnimationVerbs.describe(
                  file,
                  AnimationVerbs.extensionOf(file).equals("png")
                      ? "apng"
                      : AnimationVerbs.extensionOf(file), // NON-NLS
                  frames,
                  prepared.durationMs(),
                  prepared.grabber(),
                  scope.toString())
              .add("target", targetJson) // NON-NLS
              .add("first", prepared.firstImage()) // NON-NLS
              .add("last", prepared.lastImage()) // NON-NLS
              .add("step", step) // NON-NLS
              .build()
              .toString());
    }
  }

  @Command(name = "redo", description = "Redoes the last undone change of the drawings of a pane.")
  @Since("5.0")
  static class Redo extends UndoVerb {
    @Override
    boolean act(GraphicUndoHistory history) {
      return history.redo();
    }

    @Override
    String key() {
      return "redone"; // NON-NLS
    }
  }

  @Command(
      name = "graphics",
      description =
          "Lists the graphics of the view: id, type, layer, vertices and measurements, so measured "
              + "values come from the viewer rather than from a picture.")
  @Since("5.0")
  @Produces({GraphicId.class})
  static class Graphics extends AbstractVerb implements Returns {
    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field("target", "object", "the view and pane the command resolved") // NON-NLS
          .field("target.view", ViewId.class, "the view") // NON-NLS
          .field("target.pane", PaneIndex.class, "the pane in its grid") // NON-NLS
          .field("target.viewerType", String.class, "the viewer type id") // NON-NLS
          .field("target.series", SeriesUid.class, "the series the pane shows") // NON-NLS
          .field("target.image", ImageIndex.class, "the image shown, from 1") // NON-NLS
          .field("target.imageCount", int.class, "images of the series") // NON-NLS
          .field("graphics", "array", "the graphics of the image") // NON-NLS
          .field("graphics[].id", GraphicId.class, "the graphic id") // NON-NLS
          .field("graphics[].type", String.class, "the graphic type") // NON-NLS
          .field("graphics[].layer", "object", "the layer of the graphic") // NON-NLS
          .field("graphics[].layer.name", LayerName.class, "the layer name") // NON-NLS
          .field("graphics[].layer.type", String.class, "the layer type") // NON-NLS
          .field(
              "graphics[].points", "array", "the points in image pixels, as x,y pairs") // NON-NLS
          .field("graphics[].labels", "array", "the labels drawn next to the graphic") // NON-NLS
          .field(
              "graphics[].measurements", "array", "the measured values of the graphic") // NON-NLS
          .field(
              "graphics[].measurements[].key",
              String.class,
              "stable name of the measurement") // NON-NLS
          .field("graphics[].measurements[].name", String.class, "English name") // NON-NLS
          .field("graphics[].measurements[].value", double.class, "the value") // NON-NLS
          .field("graphics[].measurements[].unit", String.class, "UCUM code of the unit") // NON-NLS
          .field(
              "graphics[].measurements[].provenance",
              "object",
              "where the calibration comes from") // NON-NLS
          .field("total", int.class, "graphics before the window") // NON-NLS
          .field("truncated", boolean.class, "true when the window cut the list") // NON-NLS
          .field("next", int.class, "offset of the next window, when truncated") // NON-NLS
          .build();
    }

    @Mixin ViewOptions target;

    @Option(
        names = "--layer",
        paramLabel = "<layer-name>",
        description = "Only the graphics of this layer name, e.g. AI.")
    LayerName layerName;

    @Option(names = "--no-measurements", description = "Skip the measurement values.")
    boolean noMeasurements;

    @Mixin ListOptions bounds;

    @Override
    protected void run() {
      String body =
          GuiExecutor.invokeAndRethrow(
              () -> {
                Target resolved = target.withImage();
                DefaultView2d<DicomImageElement> view = resolved.view();
                var measurable = view.getMeasurableLayer();
                Unit spatial = spatialUnit();
                String values = measurable.getPixelValueUnit();
                List<JsonObject> graphics = new ArrayList<>();
                for (Graphic graphic : view.getGraphicManager().getAllGraphics()) {
                  GraphicLayer graphicLayer = graphic.getLayer();
                  String name = graphicLayer == null ? null : graphicLayer.getName();
                  if (layerName != null && !layerName.value().equalsIgnoreCase(name)) {
                    continue;
                  }
                  JsonObjectBuilder o =
                      JsonUtil.createObjectBuilder()
                          .add("id", graphic.getUuid()) // NON-NLS
                          .add("type", typeName(graphic)); // NON-NLS
                  if (graphicLayer != null) {
                    o.add("layer", layerJson(graphicLayer)); // NON-NLS
                  }
                  JsonArrayBuilder points = JsonUtil.createArrayBuilder();
                  for (Point2D p : graphic.getPts()) {
                    if (p != null) {
                      points.add(JsonUtil.createArrayBuilder().add(p.getX()).add(p.getY()));
                    }
                  }
                  o.add("points", points); // NON-NLS
                  String[] labels =
                      graphic.getGraphicLabel() == null
                          ? null
                          : graphic.getGraphicLabel().getLabels();
                  if (labels != null && labels.length > 0) {
                    JsonArrayBuilder l = JsonUtil.createArrayBuilder();
                    for (String label : labels) {
                      l.add(label);
                    }
                    o.add("labels", l); // NON-NLS
                  }
                  if (!noMeasurements) {
                    o.add(
                        "measurements", // NON-NLS
                        measurementsJson(
                            Measurement.computingAll(
                                () -> graphic.computeMeasurements(measurable, true, spatial)),
                            spatial,
                            values,
                            calibrationOf(view)));
                  }
                  graphics.add(o.build());
                }
                JsonObjectBuilder listing =
                    JsonUtil.createObjectBuilder()
                        .add(
                            "target", // NON-NLS
                            ViewDisplayState.target(resolved.container(), view));
                return JsonUtil.window(listing, "graphics", graphics, bounds) // NON-NLS
                    .build()
                    .toString();
              });
      print(body);
    }

    /**
     * The name of a graphic in the vocabulary of {@code measure --type}: {@code LineGraphic} gives
     * {@code line}, {@code OpenAngleToolGraphic} gives {@code open-angle}, and the two circle tools
     * both give {@code circle}.
     */
    static String typeName(Graphic graphic) {
      String name = SemanticType.nameOf(graphic.getClass());
      for (String suffix : List.of("-tool-graphic", "-graphic")) { // NON-NLS
        if (name.endsWith(suffix)) {
          name = name.substring(0, name.length() - suffix.length());
          break;
        }
      }
      if (name.isEmpty()) {
        return "graphic"; // NON-NLS
      }
      return "three-points-circle".equals(name) ? "circle" : name; // NON-NLS
    }
  }

  /** The reference a graphic is compared with: one of a point, a rectangle, a polygon. */
  static class Reference {
    @Option(
        names = "--point",
        paramLabel = "<image-point>",
        description = "A point in image pixels: the place to mark.")
    ImagePoint point;

    @Option(
        names = "--rect",
        paramLabel = "<image-rect>",
        description = "A rectangle in image pixels: the region to find or to outline.")
    ImageRect rect;

    @Option(
        names = "--polygon",
        paramLabel = "<image-polygon>",
        description = "A region as polygon vertices in image pixels (three at least).")
    ImagePolygon polygon;
  }

  @Command(
      name = "match",
      description =
          "Compares a graphic of the view with a reference point or region and returns how far "
              + "and how much they agree: the distance of its center and of its closest vertex, "
              + "whether one is inside the other or touches it, and how much two areas overlap, with the measured values of the graphic. What a lesson "
              + "checks when it asks the person to mark a place or to outline a region. With no "
              + "--graphic it takes the last graphic that a command did not draw. It changes "
              + "nothing.")
  @Since("5.0")
  static class Match extends AbstractVerb implements Returns {
    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field("target", "object", "the view, the pane and the image shown") // NON-NLS
          .field("graphic", GraphicId.class, "the graphic compared") // NON-NLS
          .field("type", String.class, "its type") // NON-NLS
          .field("center", "array", "the center of its bounds, in image pixels") // NON-NLS
          .field(
              "distance",
              double.class,
              "from that center to the reference point, or to the center of the reference "
                  + "region, in the spatial unit of the viewer") // NON-NLS
          .field("nearest", double.class, "from its closest vertex to the same point") // NON-NLS
          .field("unit", String.class, "UCUM code of the unit of both distances") // NON-NLS
          .field("distancePixels", double.class, "the distance in image pixels") // NON-NLS
          .field("nearestPixels", double.class, "the nearest in image pixels") // NON-NLS
          .field(
              "inside",
              boolean.class,
              "true when the center of the graphic is in the reference region; with a reference "
                  + "point, true when the point is in the area of the graphic") // NON-NLS
          .field(
              "touches",
              boolean.class,
              "with a reference region: true when a vertex of the graphic is in it, as the end "
                  + "of a line or the tip of an arrow that points at it") // NON-NLS
          .field(
              "overlap",
              double.class,
              "for an area graphic and a reference region: the area in common over the area of "
                  + "both together, from 0 to 1") // NON-NLS
          .field(
              "measurements",
              "array",
              "the measured values of the graphic, as 'graphics' gives them: key, name, value, "
                  + "unit") // NON-NLS
          .build();
    }

    @Mixin ViewOptions target;

    @ArgGroup(exclusive = true, multiplicity = "1")
    Reference reference;

    @Option(
        names = "--graphic",
        paramLabel = "<graphic-id>",
        description =
            "The graphic to compare, from 'graphics' or from the event graphic:completed "
                + "(default: the last one that a command did not draw).")
    GraphicId graphicId;

    @Override
    protected void run() {
      if (reference.polygon != null && reference.polygon.points().size() < 3) {
        throw invalid("--polygon needs at least three x,y pairs");
      }
      String body =
          GuiExecutor.invokeAndRethrow(
              () -> {
                Target resolved = target.withImage();
                DefaultView2d<DicomImageElement> view = resolved.view();
                Graphic graphic = graphic(view);
                List<Point2D> vertices =
                    graphic.getPts().stream().filter(Objects::nonNull).toList();
                if (vertices.isEmpty()) {
                  throw new IllegalArgumentException("The graphic has no point yet");
                }
                boolean area = graphic instanceof GraphicArea;
                GraphicMatch match =
                    reference.point != null
                        ? GraphicMatch.toPoint(
                            graphic.getShape(),
                            area,
                            vertices,
                            new Point2D.Double(reference.point.x(), reference.point.y()))
                        : GraphicMatch.toRegion(graphic.getShape(), area, vertices, region());
                var adapter = view.getMeasurableLayer().getMeasurementAdapter(spatialUnit());
                double ratio = adapter == null ? 1 : adapter.calibrationRatio();
                JsonObjectBuilder o =
                    JsonUtil.createObjectBuilder()
                        .add(
                            "target",
                            ViewDisplayState.target(resolved.container(), view)) // NON-NLS
                        .add("graphic", graphic.getUuid()) // NON-NLS
                        .add("type", Graphics.typeName(graphic)) // NON-NLS
                        .add(
                            "center", // NON-NLS
                            JsonUtil.createArrayBuilder()
                                .add(match.center().getX())
                                .add(match.center().getY()))
                        .add("distance", match.distance() * ratio) // NON-NLS
                        .add("nearest", match.nearest() * ratio) // NON-NLS
                        .add("unit", adapter == null ? "px" : adapter.unit()) // NON-NLS
                        .add("distancePixels", match.distance()) // NON-NLS
                        .add("nearestPixels", match.nearest()) // NON-NLS
                        .add("inside", match.inside()); // NON-NLS
                if (match.touches() != null) {
                  o.add("touches", match.touches()); // NON-NLS
                }
                if (match.overlap() != null) {
                  o.add("overlap", match.overlap()); // NON-NLS
                }
                var measurable = view.getMeasurableLayer();
                Unit spatial = spatialUnit();
                o.add(
                    "measurements", // NON-NLS
                    measurementsJson(
                        Measurement.computingAll(
                            () -> graphic.computeMeasurements(measurable, true, spatial)),
                        spatial,
                        measurable.getPixelValueUnit(),
                        calibrationOf(view)));
                return o.build().toString();
              });
      print(body);
    }

    private Shape region() {
      if (reference.rect != null) {
        ImageRect r = reference.rect;
        return new Rectangle2D.Double(r.x(), r.y(), r.width(), r.height());
      }
      Path2D path = new Path2D.Double();
      List<Point2D> points = reference.polygon.points();
      path.moveTo(points.getFirst().getX(), points.getFirst().getY());
      points.stream().skip(1).forEach(p -> path.lineTo(p.getX(), p.getY()));
      path.closePath();
      return path;
    }

    private Graphic graphic(DefaultView2d<DicomImageElement> view) {
      List<Graphic> all = view.getGraphicManager().getAllGraphics();
      if (graphicId != null) {
        return all.stream()
            .filter(g -> graphicId.value().equals(g.getUuid()))
            .findFirst()
            .orElseThrow(
                () ->
                    CommandFailure.unknownHandle(
                        "Unknown graphic id: " + graphicId, "view2d:graphics")); // NON-NLS
      }
      return all.reversed().stream()
          .filter(g -> g.getLayer() == null || !AI_LAYER_NAME.equals(g.getLayer().getName()))
          .findFirst()
          .orElseThrow(
              () ->
                  new IllegalArgumentException(
                      "No graphic drawn by the person in this view: draw one, or name one with "
                          + "--graphic"));
    }
  }
}
