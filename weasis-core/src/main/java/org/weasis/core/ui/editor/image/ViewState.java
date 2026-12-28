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

import jakarta.json.JsonNumber;
import jakarta.json.JsonObject;
import jakarta.json.JsonObjectBuilder;
import java.beans.PropertyChangeEvent;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.weasis.core.api.gui.util.ActionW;
import org.weasis.core.api.gui.util.Filter;
import org.weasis.core.api.image.OpManager;
import org.weasis.core.api.image.PseudoColorOp;
import org.weasis.core.api.image.WindowOp;
import org.weasis.core.api.image.lut.ColorMapRegistry;
import org.weasis.core.api.media.data.ImageElement;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.Series;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.media.data.Taggable;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.core.ui.editor.SeriesResolver;
import org.weasis.core.ui.editor.image.DefaultView2d.ZoomType;
import org.weasis.opencv.op.lut.ByteLut;
import org.weasis.opencv.op.lut.ColorLut;
import org.weasis.opencv.op.lut.LutShape;

/**
 * State of one pane in two parts. The {@link ViewData data} names what the pane shows: the series,
 * the image, the instance. It is patient data and is what a session binds. The {@link
 * ViewPresentation view} says how the pane shows it and holds no identifier: zoom, pan, rotation,
 * flip, window/level or preset id, LUT shape, color map id, inversion, stack order, and a position
 * rule in the stack. A session is the combination, restored exactly; the view part alone is a
 * display template that an adapter applies to other data, solving the differences (image count,
 * pixel size, modality) with the rules in {@link ViewPresentation#applyTo}.
 *
 * <p>Values that refer to registries are ids, never copied definitions. {@link #capture} reads a
 * pane; applying drives it through the same events the synchronization uses.
 */
public record ViewState(ViewData data, ViewPresentation view, Blend blend) {

  /** The state of an empty pane with the default presentation. */
  public static final ViewState EMPTY =
      new ViewState(ViewData.NONE, ViewPresentation.DEFAULT, null);

  /**
   * The key under which a pane keeps the position a restore asked for while its series is still
   * loading, so that the images arriving after the restore do not leave it on the wrong slice.
   */
  public static final String PENDING_CMD = "view.pending"; // NON-NLS

  /**
   * What a pane remembers of a restore until its series is loaded: the state and the image picked.
   */
  private record Pending(ViewPresentation view, ViewData data, ImageElement shown) {}

  public ViewState {
    if (data == null) {
      data = ViewData.NONE;
    }
    if (view == null) {
      view = ViewPresentation.DEFAULT;
    }
  }

  /** A state without a blended series. */
  public ViewState(ViewData data, ViewPresentation view) {
    this(data, view, null);
  }

  /** Reads the state of a pane; an empty pane gives {@link #EMPTY}. */
  public static <E extends ImageElement> ViewState capture(ViewCanvas<E> canvas) {
    MediaSeries<E> series = canvas.getSeries();
    if (series == null) {
      return EMPTY;
    }
    return new ViewState(
        ViewData.capture(canvas),
        ViewPresentation.capture(canvas),
        canvas.getViewStateAdapter().blend(canvas).orElse(null));
  }

  /** Restores the pane exactly, without its blended series (no resolver to find it). */
  public <E extends ImageElement> void apply(ViewCanvas<E> canvas) {
    apply(canvas, id -> Optional.empty());
  }

  /**
   * Restores the pane exactly: the pane already shows {@link ViewData#series()}; the blended
   * series, when there is one, is found through the resolver and blended by the adapter, and a
   * state without one clears the blend the pane had.
   */
  @SuppressWarnings("unchecked")
  public <E extends ImageElement> void apply(ViewCanvas<E> canvas, SeriesResolver resolver) {
    // a projection may turn the pane into another canvas: the rest of the state goes to that one
    ViewCanvas<E> target =
        view.projection() == null
            ? canvas
            : canvas.getViewStateAdapter().project(canvas, view.projection());
    view.applyTo(target, data);
    if (target.getSeries() == null) {
      return;
    }
    if (blend == null || blend.overlay() == null) {
      target.getViewStateAdapter().clearBlend(target);
    } else {
      resolver
          .resolve(blend.overlay())
          .ifPresent(
              overlay ->
                  target
                      .getViewStateAdapter()
                      .blend(target, (MediaSeries<E>) overlay, blend.params()));
    }
  }

  public JsonObject toJson() {
    JsonObjectBuilder json = JsonUtil.createObjectBuilder();
    if (data.series() != null) {
      json.add("data", data.toJson()); // NON-NLS
    }
    json.add("view", view.toJson()); // NON-NLS
    if (blend != null) {
      json.add("blend", blend.toJson()); // NON-NLS
    }
    return json.build();
  }

  /** Reads a state written by {@link #toJson()}; missing keys take their default value. */
  public static ViewState fromJson(JsonObject json) {
    JsonObject data = json.getJsonObject("data"); // NON-NLS
    JsonObject view = json.getJsonObject("view"); // NON-NLS
    JsonObject blend = json.getJsonObject("blend"); // NON-NLS
    return new ViewState(
        data == null ? ViewData.NONE : ViewData.fromJson(data),
        view == null ? ViewPresentation.DEFAULT : ViewPresentation.fromJson(view),
        blend == null ? null : Blend.fromJson(blend));
  }

  /**
   * Seeks again the image a restore asked for, after images joined the series of the pane: the rule
   * (exact image, slice location, relative position) is applied on the stack as it is now. Nothing
   * happens once the user moved to another image, and nothing is remembered after the loading
   * finished.
   *
   * @param finished whether the loading of the series is over
   */
  @SuppressWarnings("unchecked")
  public static <E extends ImageElement> void repositionPending(
      ViewCanvas<E> canvas, boolean finished) {
    if (!(canvas.getActionValue(PENDING_CMD) instanceof Pending pending)) {
      return;
    }
    MediaSeries<E> series = canvas.getSeries();
    if (series == null || (pending.shown() != null && pending.shown() != canvas.getImage())) {
      canvas.setActionsInView(PENDING_CMD, null);
      return;
    }
    ViewData data = pending.data();
    if (data != null) {
      canvas.getViewStateAdapter().locate(canvas, data);
    }
    pending.view().locatePhase(canvas, data);
    Filter<E> filter = (Filter<E>) canvas.getActionValue(ActionW.FILTERED_SERIES.cmd());
    ViewPresentation.Picked<E> picked =
        data != null && data.image() > 0
            ? pending.view().exactImage(canvas, series, data, filter)
            : pending.view().positionedImage(canvas, series, filter);
    if (picked != null && picked.media() != canvas.getImage()) {
      fire(
          canvas,
          new SynchCineEvent(canvas, picked.media(), picked.index() - canvas.getTileOffset()));
    }
    canvas.setActionsInView(
        PENDING_CMD,
        finished
            ? null
            : new Pending(pending.view(), data, picked == null ? pending.shown() : picked.media()));
  }

  // ---- blend part --------------------------------------------------------------------------

  /**
   * A second series blended over the shown one (fusion): the id of that series is data, the
   * parameters of the blend (color map, window, opacities) are presentation the adapter of the
   * viewer type owns, opaque here.
   */
  public record Blend(String overlay, JsonObject params) {

    public Blend {
      if (params == null) {
        params = JsonUtil.createObjectBuilder().build();
      }
    }

    public JsonObject toJson() {
      JsonObjectBuilder json = JsonUtil.createObjectBuilder();
      if (overlay != null) {
        json.add("overlay", overlay); // NON-NLS
      }
      return json.add("params", params).build(); // NON-NLS
    }

    public static Blend fromJson(JsonObject json) {
      return new Blend(json.getString("overlay", null), json.getJsonObject("params")); // NON-NLS
    }
  }

  // ---- data part ---------------------------------------------------------------------------

  /**
   * What a pane shows: the series id, the 1-based position of the image in the sorted stack, and
   * the instance id and frame of that image when the media gives them.
   */
  public record ViewData(String series, int image, String instance, Integer frame) {

    public static final ViewData NONE = new ViewData(null, 0, null, null);

    static <E extends ImageElement> ViewData capture(ViewCanvas<E> canvas) {
      MediaSeries<E> series = canvas.getSeries();
      Object seriesId = series.getTagValue(series.getTagID());
      ImageElement image = canvas.getImage();
      if (image == null) {
        return new ViewData(seriesId == null ? null : seriesId.toString(), 0, null, null);
      }
      Object instance = tagValue(image, "SOPInstanceUID"); // NON-NLS
      Integer frame = ViewDisplayState.frame(image).orElse(null);
      return new ViewData(
          seriesId == null ? null : seriesId.toString(),
          canvas.getFrameIndex() + 1,
          instance == null ? null : instance.toString(),
          frame);
    }

    public JsonObject toJson() {
      JsonObjectBuilder json = JsonUtil.createObjectBuilder();
      if (series != null) {
        json.add("series", series); // NON-NLS
      }
      json.add("image", image); // NON-NLS
      if (instance != null) {
        json.add("instance", instance); // NON-NLS
      }
      if (frame != null) {
        json.add("frame", frame); // NON-NLS
      }
      return json.build();
    }

    public static ViewData fromJson(JsonObject json) {
      return new ViewData(
          json.getString("series", null), // NON-NLS
          json.getInt("image", 0), // NON-NLS
          json.getString("instance", null), // NON-NLS
          json.containsKey("frame") ? json.getInt("frame") : null); // NON-NLS
    }
  }

  // ---- view part ---------------------------------------------------------------------------

  /**
   * Where the shown image sits in its stack, independent of the image count.
   *
   * @param relative from 0 (the first image) to 1 (the last)
   * @param location the position along the normal of the slices in mm ({@link TagW#SlicePosition}),
   *     which wins over the relative one; null when unknown
   * @param phase the phase of a dynamic series the view starts on when no exact image is given: its
   *     number from 1, or a name the adapter of the viewer knows ({@code first}, {@code last},
   *     {@code peak}); null for the phase the view is on
   */
  public record Position(double relative, Double location, String phase) {
    public static final Position START = new Position(0, null);

    public Position(double relative, Double location) {
      this(relative, location, null);
    }
  }

  /** What the presentation was captured on, for the adapter to judge compatibility. */
  public record Context(String modality, Double pixelSize) {
    public static final Context UNKNOWN = new Context(null, null);
  }

  /**
   * A projection through a slab of the stack shown instead of the single image: the type of the
   * projection ({@code MAX}, {@code MEAN}, {@code MIN}), the slab as a number of images on each
   * side of the shown one (what the pane computes) and as a thickness in mm (what a protocol asks);
   * either may be null, the adapter takes the one it has.
   */
  public record Projection(String type, Integer extent, Double thickness) {

    public Projection {
      type = type == null ? "MAX" : type.toUpperCase(Locale.ROOT); // NON-NLS
    }

    public JsonObject toJson() {
      JsonObjectBuilder json =
          JsonUtil.createObjectBuilder().add("type", type.toLowerCase(Locale.ROOT)); // NON-NLS
      if (extent != null) {
        json.add("extent", extent); // NON-NLS
      }
      if (thickness != null) {
        json.add("thickness", thickness); // NON-NLS
      }
      return json.build();
    }

    public static Projection fromJson(JsonObject json) {
      return new Projection(
          json.getString("type", null), // NON-NLS
          json.containsKey("extent") ? json.getInt("extent") : null, // NON-NLS
          optionalNumber(json, "thickness")); // NON-NLS
    }
  }

  /**
   * How a pane presents, without any identifier of the data.
   *
   * @param position where the image sits in the stack, used when no exact image is given
   * @param context modality and pixel size of the capture, for the adapter
   * @param zoomType the zoom mode
   * @param zoom the scale when the user set it explicitly, 0 when the zoom mode derives it
   * @param panX horizontal model offset, applied with an explicit zoom only
   * @param panY vertical model offset, applied with an explicit zoom only
   * @param rotation degrees
   * @param flip horizontal flip
   * @param window window width, {@code null} without a window operation
   * @param level window center, {@code null} without a window operation
   * @param preset id of the applied preset, {@code null} for free values
   * @param lutShape name of the LUT function, {@code null} for the default or a custom table
   * @param colorMap id of the color map, {@code null} for the image's own
   * @param invert whether the LUT is inverted
   * @param sort key of the stack order, {@code null} for the default
   * @param inverseStack whether the stack order is reversed
   * @param justify where the image sits when it does not fill the view, null to center it
   * @param scaleGroup the scale group of the pane (see {@link ViewCanvas#SCALE_GROUP_CMD}), null
   *     for none
   * @param projection the slab projection the pane shows instead of the image, null for none
   * @param linkGroup the link group of the pane (see {@link ViewCanvas#LINK_GROUP_CMD}), null for
   *     none
   */
  public record ViewPresentation(
      Position position,
      Context context,
      ZoomType zoomType,
      double zoom,
      double panX,
      double panY,
      int rotation,
      boolean flip,
      Double window,
      Double level,
      String preset,
      String lutShape,
      String colorMap,
      boolean invert,
      String sort,
      boolean inverseStack,
      Justification justify,
      String scaleGroup,
      Projection projection,
      String linkGroup) {

    public static final ViewPresentation DEFAULT =
        new ViewPresentation(
            Position.START,
            Context.UNKNOWN,
            ZoomType.BEST_FIT,
            0,
            0,
            0,
            0,
            false,
            null,
            null,
            null,
            null,
            null,
            false,
            null,
            false);

    /** Pixel sizes closer than this fraction are treated as equal by the adapter. */
    private static final double PIXEL_SIZE_TOLERANCE = 0.01;

    public ViewPresentation {
      if (position == null) {
        position = Position.START;
      }
      if (context == null) {
        context = Context.UNKNOWN;
      }
      if (zoomType == null) {
        zoomType = ZoomType.BEST_FIT;
      }
      if (justify != null && justify.isCentered()) {
        justify = null;
      }
    }

    /** The same presentation framed by an explicit scale and offset, on what it was captured on. */
    public ViewPresentation withFraming(
        Context on, double scale, double x, double y, int degrees, boolean mirrored) {
      return new ViewPresentation(
          position,
          on,
          ZoomType.CURRENT,
          scale,
          x,
          y,
          degrees,
          mirrored,
          window,
          level,
          preset,
          lutShape,
          colorMap,
          invert,
          sort,
          inverseStack,
          null,
          null,
          projection,
          linkGroup);
    }

    /**
     * The same presentation with other gray levels and colors, under no named preset.
     *
     * @param map id of the color map, as in {@link #colorMap()}
     */
    public ViewPresentation withGrayLevels(
        Double width, Double center, String shape, String map, boolean inverse) {
      return new ViewPresentation(
          position,
          context,
          zoomType,
          zoom,
          panX,
          panY,
          rotation,
          flip,
          width,
          center,
          null,
          shape,
          map,
          inverse,
          sort,
          inverseStack,
          justify,
          scaleGroup,
          projection,
          linkGroup);
    }

    /** A presentation centered in its pane and outside any scale group. */
    public ViewPresentation(
        Position position,
        Context context,
        ZoomType zoomType,
        double zoom,
        double panX,
        double panY,
        int rotation,
        boolean flip,
        Double window,
        Double level,
        String preset,
        String lutShape,
        String colorMap,
        boolean invert,
        String sort,
        boolean inverseStack) {
      this(
          position,
          context,
          zoomType,
          zoom,
          panX,
          panY,
          rotation,
          flip,
          window,
          level,
          preset,
          lutShape,
          colorMap,
          invert,
          sort,
          inverseStack,
          null,
          null);
    }

    /** A presentation of a pane that is in no link group. */
    public ViewPresentation(
        Position position,
        Context context,
        ZoomType zoomType,
        double zoom,
        double panX,
        double panY,
        int rotation,
        boolean flip,
        Double window,
        Double level,
        String preset,
        String lutShape,
        String colorMap,
        boolean invert,
        String sort,
        boolean inverseStack,
        Justification justify,
        String scaleGroup,
        Projection projection) {
      this(
          position,
          context,
          zoomType,
          zoom,
          panX,
          panY,
          rotation,
          flip,
          window,
          level,
          preset,
          lutShape,
          colorMap,
          invert,
          sort,
          inverseStack,
          justify,
          scaleGroup,
          projection,
          null);
    }

    /** The same presentation in a link group, or in none with null. */
    public ViewPresentation withLinkGroup(String group) {
      return with(position, group);
    }

    /** The same presentation starting on another image of the stack. */
    public ViewPresentation withPosition(Position start) {
      return with(start, linkGroup);
    }

    private ViewPresentation with(Position start, String group) {
      return new ViewPresentation(
          start,
          context,
          zoomType,
          zoom,
          panX,
          panY,
          rotation,
          flip,
          window,
          level,
          preset,
          lutShape,
          colorMap,
          invert,
          sort,
          inverseStack,
          justify,
          scaleGroup,
          projection,
          group);
    }

    /** A presentation showing the image itself, without a slab projection. */
    public ViewPresentation(
        Position position,
        Context context,
        ZoomType zoomType,
        double zoom,
        double panX,
        double panY,
        int rotation,
        boolean flip,
        Double window,
        Double level,
        String preset,
        String lutShape,
        String colorMap,
        boolean invert,
        String sort,
        boolean inverseStack,
        Justification justify,
        String scaleGroup) {
      this(
          position,
          context,
          zoomType,
          zoom,
          panX,
          panY,
          rotation,
          flip,
          window,
          level,
          preset,
          lutShape,
          colorMap,
          invert,
          sort,
          inverseStack,
          justify,
          scaleGroup,
          null);
    }

    @SuppressWarnings("unchecked")
    static <E extends ImageElement> ViewPresentation capture(ViewCanvas<E> canvas) {
      MediaSeries<E> series = canvas.getSeries();
      ViewStateAdapter<E> adapter = canvas.getViewStateAdapter();
      OpManager manager = canvas.getDisplayOpManager();
      ImageElement image = canvas.getImage();
      if (manager == null) {
        // a canvas without display operations (volume rendering) has no 2D presentation
        return new ViewPresentation(
            position(canvas, series, image),
            context(series, image),
            ZoomType.BEST_FIT,
            0,
            0,
            0,
            0,
            false,
            null,
            null,
            null,
            null,
            null,
            false,
            null,
            false);
      }
      return new ViewPresentation(
          position(canvas, series, image),
          context(series, image),
          canvas.getActionValue(ViewCanvas.ZOOM_TYPE_CMD) instanceof ZoomType type
              ? type
              : ZoomType.BEST_FIT,
          explicitZoom(canvas),
          canvas.getViewModel().getModelOffsetX(),
          canvas.getViewModel().getModelOffsetY(),
          canvas.getActionValue(ActionW.ROTATION.cmd()) instanceof Integer degrees ? degrees : 0,
          Boolean.TRUE.equals(canvas.getActionValue(ActionW.FLIP.cmd())),
          manager.getParamValue(WindowOp.OP_NAME, ActionW.WINDOW.cmd(), Double.class).orElse(null),
          manager.getParamValue(WindowOp.OP_NAME, ActionW.LEVEL.cmd(), Double.class).orElse(null),
          manager
              .getParamValue(WindowOp.OP_NAME, ActionW.PRESET.cmd())
              .flatMap(adapter::presetId)
              .orElse(null),
          manager
              .getParamValue(WindowOp.OP_NAME, ActionW.LUT_SHAPE.cmd(), LutShape.class)
              .filter(LutShape::isFunction)
              .map(shape -> shape.getFunctionType().name())
              .orElse(null),
          manager
              .getParamValue(PseudoColorOp.OP_NAME, PseudoColorOp.P_LUT, ByteLut.class)
              .map(ViewPresentation::colorMapId)
              .orElse(null),
          manager
              .getParamValue(WindowOp.OP_NAME, ActionW.INVERT_LUT.cmd(), Boolean.class)
              .orElse(false),
          canvas.getActionValue(ActionW.SORT_STACK.cmd()) instanceof Comparator<?> comparator
              ? adapter.sortKey(comparator).orElse(null)
              : null,
          Boolean.TRUE.equals(canvas.getActionValue(ActionW.INVERSE_STACK.cmd())),
          canvas.getActionValue(ViewCanvas.JUSTIFY_CMD) instanceof Justification j ? j : null,
          canvas.getActionValue(ViewCanvas.SCALE_GROUP_CMD) instanceof String g ? g : null,
          adapter.projection(canvas).orElse(null),
          canvas.getActionValue(ViewCanvas.LINK_GROUP_CMD) instanceof String l ? l : null);
    }

    @SuppressWarnings("unchecked")
    private static <E extends ImageElement> Position position(
        ViewCanvas<E> canvas, MediaSeries<E> series, ImageElement image) {
      if (image == null) {
        return Position.START;
      }
      int count = series.size((Filter<E>) canvas.getActionValue(ActionW.FILTERED_SERIES.cmd()));
      double relative = count > 1 ? (double) canvas.getFrameIndex() / (count - 1) : 0;
      // Not Slice Location (0020,1041), whose origin and direction are those of the manufacturer
      Object location = image.getTagValue(TagW.SlicePosition);
      return new Position(
          Math.clamp(relative, 0, 1),
          location instanceof Number n ? n.doubleValue() : null,
          canvas.getViewStateAdapter().phase(canvas).orElse(null));
    }

    private static Context context(MediaSeries<?> series, ImageElement image) {
      return new Context(modality(series, image), image == null ? null : image.getPixelSize());
    }

    /** The modality of the series, else of the image; null when neither gives one. */
    private static String modality(MediaSeries<?> series, ImageElement image) {
      Object modality = tagValue(series, "Modality"); // NON-NLS
      if (modality == null && image != null) {
        modality = tagValue(image, "Modality"); // NON-NLS
      }
      return modality == null ? null : modality.toString();
    }

    /**
     * Drives a pane showing some series to this presentation. With {@code data} the restore is
     * exact (a session): the image by index, the scale and the window values as stored. Without it
     * the pane holds other data (a template) and the adapter decides: the image by slice location
     * or relative position, the explicit scale only for the same pixel size, the window values only
     * for the same modality, the preset by id when the image offers it, color map and stack order
     * by id when known. A template only navigates a pane that owns its presentation (see {@link
     * ViewStateAdapter#ownsPresentation}).
     */
    public <E extends ImageElement> void applyTo(ViewCanvas<E> canvas, ViewData data) {
      applyTo(canvas, data, true);
    }

    /**
     * As {@link #applyTo(ViewCanvas, ViewData)}; without {@code navigate} the stack order and the
     * shown image are left alone, for panes whose image is chosen elsewhere (the planes of an MPR
     * follow the crosshair).
     */
    @SuppressWarnings("unchecked")
    public <E extends ImageElement> void applyTo(
        ViewCanvas<E> canvas, ViewData data, boolean navigate) {
      MediaSeries<E> series = canvas.getSeries();
      if (series == null) {
        return;
      }
      boolean exact = data != null && data.image() > 0;
      ViewStateAdapter<E> adapter = canvas.getViewStateAdapter();
      if (navigate && data != null) {
        adapter.locate(canvas, data);
      }
      if (navigate) {
        locatePhase(canvas, data);
      }
      Filter<E> filter = (Filter<E>) canvas.getActionValue(ActionW.FILTERED_SERIES.cmd());
      // who the pane scrolls with is the layout's, whoever owns its presentation
      canvas.setActionsInView(ViewCanvas.LINK_GROUP_CMD, linkGroup);

      if (navigate) {
        SynchEvent order = new SynchEvent(canvas);
        Optional.ofNullable(sort)
            .flatMap(adapter::sort)
            .ifPresent(comparator -> order.put(ActionW.SORT_STACK.cmd(), comparator));
        order.put(ActionW.INVERSE_STACK.cmd(), inverseStack);
        fire(canvas, order);

        Picked<E> picked = exact ? exactImage(canvas, series, data, filter) : null;
        if (!exact) {
          // a template may name the instance it starts on (an image of interest of the series)
          picked = data == null ? null : namedImage(canvas, series, data, filter);
          if (picked == null) {
            picked = positionedImage(canvas, series, filter);
          }
        }
        canvas.setActionsInView(
            PENDING_CMD, new Pending(this, data, picked == null ? null : picked.media()));
        if (picked != null && picked.media() != canvas.getImage()) {
          fire(
              canvas,
              new SynchCineEvent(canvas, picked.media(), picked.index() - canvas.getTileOffset()));
        }
      }

      if (!exact && adapter.ownsPresentation(canvas)) {
        // A template keeps the zoom, orientation and rendering of a presentation state
        return;
      }

      boolean sameScale = exact || samePixelSize(canvas.getImage());
      canvas.setActionsInView(ViewCanvas.ZOOM_TYPE_CMD, zoomType);
      canvas.setActionsInView(ViewCanvas.JUSTIFY_CMD, justify);
      canvas.setActionsInView(ViewCanvas.SCALE_GROUP_CMD, scaleGroup);
      SynchEvent framing = new SynchEvent(canvas);
      // zoom(0) derives the scale from the zoom type; an explicit scale is applied as such
      framing.put(ActionW.ZOOM.cmd(), zoom > 0 && sameScale ? zoom : 0.0);
      framing.put(ActionW.ROTATION.cmd(), rotation);
      framing.put(ActionW.FLIP.cmd(), flip);
      fire(canvas, framing);
      if (zoom > 0 && sameScale) {
        // the model keeps the offsets of a view not laid out yet; setCenter refreshes a shown one
        canvas.getViewModel().setModelOffset(panX, panY);
        canvas.setCenter(panX, panY);
      } else if (justify != null || rotation != 0) {
        // the zoom centered the image before the rotation: place it again on the rotated bounds
        canvas.center();
      }

      // the preset first (it also carries the LUT shape and stays the named preset of the pane),
      // then the stored values, which may have been adjusted after the preset was chosen
      SynchEvent rendering = new SynchEvent(canvas);
      Object presetValue = preset == null ? null : adapter.preset(canvas, preset).orElse(null);
      if (presetValue != null) {
        rendering.put(ActionW.PRESET.cmd(), presetValue);
      }
      colorMapOf(colorMap).ifPresent(lut -> rendering.put(ActionW.LUT.cmd(), lut));
      rendering.put(ActionW.INVERT_LUT.cmd(), invert);
      fire(canvas, rendering);

      SynchEvent values = new SynchEvent(canvas);
      if (window != null && level != null && (exact || sameModality(series, canvas.getImage()))) {
        if (preset == null) {
          // free values: the preset the pane held before (the one of the series when it was
          // opened) would otherwise stay named on the window operation, and a capture of the
          // restored pane would differ from the state it restores
          OpManager manager = canvas.getDisplayOpManager();
          manager.setParamValue(WindowOp.OP_NAME, ActionW.PRESET.cmd(), null);
          manager.setParamValue(WindowOp.OP_NAME, ActionW.DEFAULT_PRESET.cmd(), false);
          canvas.setActionsInView(ActionW.PRESET.cmd(), null);
        }
        values.put(ActionW.WINDOW.cmd(), window);
        values.put(ActionW.LEVEL.cmd(), level);
      }
      LutShape shape = presetValue == null ? LutShape.getLutShape(lutShape) : null;
      if (shape != null) {
        values.put(ActionW.LUT_SHAPE.cmd(), shape);
      }
      if (!values.getEvents().isEmpty()) {
        fire(canvas, values);
      }
    }

    /** An image of the stack and its index in the current order. */
    private record Picked<E extends ImageElement>(E media, int index) {}

    /**
     * The image of the instance when the data names one and the stack holds it, else by index. The
     * frames of a multiframe instance share its UID: the frame the data names is the one picked.
     */
    private static <E extends ImageElement> Picked<E> exactImage(
        ViewCanvas<E> canvas, MediaSeries<E> series, ViewData data, Filter<E> filter) {
      if (data.instance() != null) {
        List<E> images = series.copyOfMedias(filter, canvas.getCurrentSortComparator());
        Picked<E> first = null;
        for (int i = 0; i < images.size(); i++) {
          E image = images.get(i);
          Object sop = tagValue(image, "SOPInstanceUID"); // NON-NLS
          if (sop == null || !data.instance().equals(sop.toString())) {
            continue;
          }
          if (data.frame() == null
              || (image.getKey() instanceof Integer key && key == data.frame() - 1)) {
            return new Picked<>(image, i);
          }
          if (first == null) {
            first = new Picked<>(image, i);
          }
        }
        if (first != null) {
          return first;
        }
      }
      int index = data.image() - 1;
      E media = series.getMedia(index, filter, canvas.getCurrentSortComparator());
      return media == null ? null : new Picked<>(media, index);
    }

    /** The image of the instance the data names, null when it names none or the stack lacks it. */
    private static <E extends ImageElement> Picked<E> namedImage(
        ViewCanvas<E> canvas, MediaSeries<E> series, ViewData data, Filter<E> filter) {
      if (data.instance() == null) {
        return null;
      }
      List<E> images = series.copyOfMedias(filter, canvas.getCurrentSortComparator());
      for (int i = 0; i < images.size(); i++) {
        Object sop = tagValue(images.get(i), "SOPInstanceUID"); // NON-NLS
        if (sop != null && data.instance().equals(sop.toString())) {
          return new Picked<>(images.get(i), i);
        }
      }
      return null;
    }

    /** Without an exact image, the view goes to the phase the position names. */
    <E extends ImageElement> void locatePhase(ViewCanvas<E> canvas, ViewData data) {
      if (position.phase() != null && (data == null || data.instance() == null)) {
        canvas.getViewStateAdapter().locatePhase(canvas, position.phase());
      }
    }

    /** The image at the slice position when both sides have one, else at the relative position. */
    private <E extends ImageElement> Picked<E> positionedImage(
        ViewCanvas<E> canvas, MediaSeries<E> series, Filter<E> filter) {
      Comparator<E> sort = canvas.getCurrentSortComparator();
      if (position.location() != null
          && canvas.getImage() != null
          && canvas.getImage().getTagValue(TagW.SlicePosition) != null
          && series instanceof Series<E> stack) {
        E nearest = series.getNearestImage(position.location(), 0, filter, sort);
        if (nearest != null) {
          return new Picked<>(nearest, stack.getImageIndex(nearest, filter, sort));
        }
      }
      int count = series.size(filter);
      if (count <= 1) {
        return null;
      }
      int index = Math.clamp(Math.round(position.relative() * (count - 1)), 0, count - 1);
      E media = series.getMedia(index, filter, sort);
      return media == null ? null : new Picked<>(media, index);
    }

    private boolean samePixelSize(ImageElement image) {
      if (context.pixelSize() == null || image == null) {
        return false;
      }
      double size = image.getPixelSize();
      return size > 0
          && Math.abs(size - context.pixelSize()) <= PIXEL_SIZE_TOLERANCE * context.pixelSize();
    }

    private boolean sameModality(MediaSeries<?> series, ImageElement image) {
      return context.modality() != null && context.modality().equals(modality(series, image));
    }

    /**
     * The scale the user set, or 0 when the zoom mode computed it: the zoom action keeps a negative
     * value for a derived scale (see {@code Canvas.getZoomRatioFromType}).
     */
    private static double explicitZoom(ViewCanvas<?> canvas) {
      return canvas.getActionValue(ActionW.ZOOM.cmd()) instanceof Double ratio && ratio > 0
          ? canvas.getViewModel().getViewScale()
          : 0;
    }

    /** The registry id of a color map, or the name of a built-in LUT. */
    private static String colorMapId(ByteLut lut) {
      return lut.source() != null ? lut.source().id() : lut.name();
    }

    public JsonObject toJson() {
      JsonObjectBuilder json = JsonUtil.createObjectBuilder();
      JsonObjectBuilder pos =
          JsonUtil.createObjectBuilder().add("relative", position.relative()); // NON-NLS
      if (position.location() != null) {
        pos.add("location", position.location()); // NON-NLS
      }
      if (position.phase() != null) {
        pos.add("phase", position.phase()); // NON-NLS
      }
      json.add("position", pos); // NON-NLS
      JsonObjectBuilder ctx = JsonUtil.createObjectBuilder();
      if (context.modality() != null) {
        ctx.add("modality", context.modality()); // NON-NLS
      }
      if (context.pixelSize() != null) {
        ctx.add("pixelSize", context.pixelSize()); // NON-NLS
      }
      json.add("context", ctx) // NON-NLS
          .add("zoomType", zoomType.name().toLowerCase(Locale.ROOT)) // NON-NLS
          .add("zoom", zoom) // NON-NLS
          .add("pan", JsonUtil.createObjectBuilder().add("x", panX).add("y", panY)) // NON-NLS
          .add("rotation", rotation) // NON-NLS
          .add("flip", flip); // NON-NLS
      boolean values = window != null && level != null;
      if (values || preset != null || lutShape != null) {
        // a protocol names a preset or a LUT shape without values: they come from the image
        JsonObjectBuilder wl = JsonUtil.createObjectBuilder();
        if (values) {
          wl.add("window", window).add("level", level); // NON-NLS
        }
        if (preset != null) {
          wl.add("preset", preset); // NON-NLS
        }
        if (lutShape != null) {
          wl.add("shape", lutShape); // NON-NLS
        }
        json.add("windowLevel", wl); // NON-NLS
      }
      if (colorMap != null) {
        json.add("colorMap", colorMap); // NON-NLS
      }
      json.add("invert", invert); // NON-NLS
      JsonObjectBuilder stack = JsonUtil.createObjectBuilder();
      if (sort != null) {
        stack.add("sort", sort); // NON-NLS
      }
      stack.add("inverse", inverseStack); // NON-NLS
      json.add("stack", stack); // NON-NLS
      if (justify != null) {
        json.add("justify", justify.toJson()); // NON-NLS
      }
      if (scaleGroup != null) {
        json.add("scaleGroup", scaleGroup); // NON-NLS
      }
      if (projection != null) {
        json.add("projection", projection.toJson()); // NON-NLS
      }
      if (linkGroup != null) {
        json.add("linkGroup", linkGroup); // NON-NLS
      }
      return json.build();
    }

    public static ViewPresentation fromJson(JsonObject json) {
      JsonObject pos = json.getJsonObject("position"); // NON-NLS
      JsonObject ctx = json.getJsonObject("context"); // NON-NLS
      JsonObject pan = json.getJsonObject("pan"); // NON-NLS
      JsonObject wl = json.getJsonObject("windowLevel"); // NON-NLS
      JsonObject stack = json.getJsonObject("stack"); // NON-NLS
      return new ViewPresentation(
          pos == null
              ? Position.START
              : new Position(
                  number(pos, "relative"), // NON-NLS
                  optionalNumber(pos, "location"), // NON-NLS
                  pos.getString("phase", null)), // NON-NLS
          ctx == null
              ? Context.UNKNOWN
              : new Context(
                  ctx.getString("modality", null), optionalNumber(ctx, "pixelSize")), // NON-NLS
          zoomType(json.getString("zoomType", null)), // NON-NLS
          number(json, "zoom"), // NON-NLS
          pan == null ? 0 : number(pan, "x"), // NON-NLS
          pan == null ? 0 : number(pan, "y"), // NON-NLS
          json.getInt("rotation", 0), // NON-NLS
          json.getBoolean("flip", false), // NON-NLS
          wl == null ? null : optionalNumber(wl, "window"), // NON-NLS
          wl == null ? null : optionalNumber(wl, "level"), // NON-NLS
          wl == null ? null : wl.getString("preset", null), // NON-NLS
          wl == null ? null : wl.getString("shape", null), // NON-NLS
          json.getString("colorMap", null), // NON-NLS
          json.getBoolean("invert", false), // NON-NLS
          stack == null ? null : stack.getString("sort", null), // NON-NLS
          stack != null && stack.getBoolean("inverse", false), // NON-NLS
          json.get("justify") instanceof JsonObject j // NON-NLS
              ? Justification.fromJson(j)
              : null,
          json.getString("scaleGroup", null), // NON-NLS
          json.get("projection") instanceof JsonObject p // NON-NLS
              ? Projection.fromJson(p)
              : null,
          json.getString("linkGroup", null)); // NON-NLS
    }

    private static ZoomType zoomType(String name) {
      if (name == null) {
        return ZoomType.BEST_FIT;
      }
      try {
        return ZoomType.valueOf(name.toUpperCase(Locale.ROOT));
      } catch (IllegalArgumentException e) {
        return ZoomType.BEST_FIT;
      }
    }
  }

  /** The color map of that id: a built-in LUT by name, else one of the registry. */
  public static Optional<ByteLut> colorMapOf(String id) {
    if (id == null) {
      return Optional.empty();
    }
    for (ColorLut lut : ColorLut.values()) {
      if (id.equals(lut.getByteLut().name())) {
        return Optional.of(lut.getByteLut());
      }
    }
    ColorMapRegistry registry = ColorMapRegistry.getInstance();
    return registry.findById(id).map(registry::byteLut);
  }

  // ---- helpers -----------------------------------------------------------------------------

  private static void fire(ViewCanvas<?> canvas, SynchEvent event) {
    canvas.propertyChange(new PropertyChangeEvent(canvas, ActionW.SYNCH.cmd(), null, event));
  }

  /** A tag value by keyword, or {@code null} when the tag is unknown here or absent. */
  private static Object tagValue(Taggable taggable, String keyword) {
    if (taggable == null) {
      return null;
    }
    TagW tag = TagW.get(keyword);
    return tag == null ? null : taggable.getTagValue(tag);
  }

  private static double number(JsonObject json, String key) {
    Double value = optionalNumber(json, key);
    return value == null ? 0 : value;
  }

  private static Double optionalNumber(JsonObject json, String key) {
    return json.get(key) instanceof JsonNumber n ? n.doubleValue() : null;
  }
}
