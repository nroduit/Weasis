/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.editor.image;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsConfiguration;
import java.awt.GridBagConstraints;
import java.awt.Paint;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Stroke;
import java.awt.Window;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.beans.PropertyChangeEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import javax.swing.Action;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JProgressBar;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;
import javax.swing.ToolTipManager;
import org.opencv.core.CvType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.Messages;
import org.weasis.core.api.gui.Image2DViewer;
import org.weasis.core.api.gui.model.ViewModel;
import org.weasis.core.api.gui.util.ActionW;
import org.weasis.core.api.gui.util.CineClock;
import org.weasis.core.api.gui.util.ComboItemListener;
import org.weasis.core.api.gui.util.Feature;
import org.weasis.core.api.gui.util.Filter;
import org.weasis.core.api.gui.util.GeomUtil;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.gui.util.WinUtil;
import org.weasis.core.api.image.AffineTransformOp;
import org.weasis.core.api.image.ColorProfileOp;
import org.weasis.core.api.image.FilterOp;
import org.weasis.core.api.image.ImageOpEvent;
import org.weasis.core.api.image.ImageOpNode;
import org.weasis.core.api.image.OpManager;
import org.weasis.core.api.image.PseudoColorOp;
import org.weasis.core.api.image.WindowOp;
import org.weasis.core.api.image.ZoomOp.Interpolation;
import org.weasis.core.api.image.cv.ImageCVIO;
import org.weasis.core.api.image.util.KernelData;
import org.weasis.core.api.image.util.MeasurableLayer;
import org.weasis.core.api.image.util.Unit;
import org.weasis.core.api.media.data.ImageElement;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.Series;
import org.weasis.core.api.media.data.SeriesComparator;
import org.weasis.core.api.media.data.SeriesImporter;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.service.AuditLog;
import org.weasis.core.api.service.UICore;
import org.weasis.core.api.setting.CoreSettings;
import org.weasis.core.api.setting.Settings;
import org.weasis.core.api.util.Bundles;
import org.weasis.core.api.util.FontItem;
import org.weasis.core.ui.docking.DockableTool;
import org.weasis.core.ui.docking.ws.WorkspaceManager;
import org.weasis.core.ui.editor.image.SynchData.SyncState;
import org.weasis.core.ui.editor.image.dockable.MeasureTool;
import org.weasis.core.ui.event.ViewerEventBridge;
import org.weasis.core.ui.model.GraphicModel;
import org.weasis.core.ui.model.graphic.DragGraphic;
import org.weasis.core.ui.model.graphic.Graphic;
import org.weasis.core.ui.model.graphic.GraphicSelectionListener;
import org.weasis.core.ui.model.graphic.SpatialOverlays;
import org.weasis.core.ui.model.graphic.imp.seg.SegGraphic;
import org.weasis.core.ui.model.graphic.imp.seg.SegRegion;
import org.weasis.core.ui.model.imp.XmlGraphicModel;
import org.weasis.core.ui.model.layer.Layer;
import org.weasis.core.ui.model.layer.LayerAnnotation;
import org.weasis.core.ui.model.layer.LayerType;
import org.weasis.core.ui.model.layer.imp.RenderedImageLayer;
import org.weasis.core.ui.model.utils.Draggable;
import org.weasis.core.ui.model.utils.GraphicOutline;
import org.weasis.core.ui.model.utils.GraphicUndoHistory;
import org.weasis.core.ui.model.utils.bean.GraphicClipboard;
import org.weasis.core.ui.model.utils.bean.PanPoint;
import org.weasis.core.ui.model.utils.imp.DefaultViewModel;
import org.weasis.core.ui.pref.Monitor;
import org.weasis.core.ui.serialize.XmlSerializer;
import org.weasis.core.ui.util.MouseEventDouble;
import org.weasis.core.ui.util.TitleMenuItem;
import org.weasis.core.ui.util.WindowNotice;
import org.weasis.core.util.LangUtil;
import org.weasis.core.util.MathUtil;
import org.weasis.opencv.data.PlanarImage;
import org.weasis.opencv.op.lut.ColorLut;
import org.weasis.opencv.op.lut.colormap.ColorMap;

/**
 * @author Nicolas Roduit
 * @author Benoit Jacquemoud
 */
public abstract class DefaultView2d<E extends ImageElement> extends GraphicsPane
    implements ViewCanvas<E>, ViewProgress {

  private static final Logger LOGGER = LoggerFactory.getLogger(DefaultView2d.class);

  public enum ZoomType {
    CURRENT,
    BEST_FIT,
    PIXEL_SIZE,
    REAL
  }

  public static final int MINIMAL_IMAGES_FOR_3D = 5;

  /** Minimal hit distance, in display pixels, to a segmentation contour outline. */
  private static final float SEG_HOVER_TOLERANCE = 4f;

  public static final GraphicClipboard GRAPHIC_CLIPBOARD = new GraphicClipboard(true);

  public static final Cursor EDIT_CURSOR =
      Feature.getImageCursor("editPoint.png", "Edit Point", 0.5f, 0.5f); // NON-NLS

  /** Over the middle of a segment, where a press adds a vertex. */
  public static final Cursor ADD_POINT_CURSOR =
      Feature.getSvgCursor("addPoint.svg", "Add Point", 0.5f, 0.5f); // NON-NLS

  /** Over a vertex with Alt held, where a click removes it. */
  public static final Cursor REMOVE_POINT_CURSOR =
      Feature.getSvgCursor("removePoint.svg", "Remove Point", 0.5f, 0.5f); // NON-NLS

  public static final Cursor HAND_CURSOR =
      Feature.getSvgCursor("hand.svg", "hand", 0.5f, 0.5f); // NON-NLS
  public static final Cursor WAIT_CURSOR = DefaultView2d.getNewCursor(Cursor.WAIT_CURSOR);
  public static final Cursor CROSS_CURSOR = DefaultView2d.getNewCursor(Cursor.CROSSHAIR_CURSOR);

  /**
   * Not the platform move cursor, which is not displayed on some systems (seen on macOS): the
   * pointer would vanish over a graphic that can be moved.
   */
  public static final Cursor MOVE_CURSOR =
      Feature.getSvgCursor("move.svg", "move", 0.5f, 0.5f); // NON-NLS

  public static final Cursor DEFAULT_CURSOR = DefaultView2d.getNewCursor(Cursor.DEFAULT_CURSOR);

  protected final FocusHandler<E> focusHandler;
  protected final GraphicMouseHandler<E> graphicMouseHandler;
  private final SegHoverHandler segHoverHandler = new SegHoverHandler();

  /** Segmentation region currently hovered, highlighted with a thicker outline. */
  private SegRegion<?> highlightedSegRegion;

  /** Progress bar painted at the centre of the view while a background task runs. */
  private JProgressBar progressBar;

  private final PanPoint highlightedPosition = new PanPoint(PanPoint.State.CENTER);
  private final PanPoint startedDragPoint = new PanPoint(PanPoint.State.DRAGSTART);
  private int pointerType = 0;
  private static final int PROBE_GAP = 4;
  private static final int PROBE_ARM = 14;
  private Point2D probePosition;

  protected final RenderedImageLayer<E> imageLayer;

  private final SmoothZoomAnimator zoomAnimator =
      new SmoothZoomAnimator(
          new SmoothZoomAnimator.Target() {
            @Override
            public double getScale() {
              return getViewModel().getViewScale();
            }

            @Override
            public double clampScale(double scale) {
              ViewModel m = getViewModel();
              return adjustViewScale(
                  DefaultViewModel.cropViewScale(scale, m.getViewScaleMin(), m.getViewScaleMax()));
            }

            @Override
            public void zoomTo(double scale, Point2D anchor) {
              zoom(scale, anchor);
            }

            @Override
            public double snapScale(double from, double to) {
              return snapViewScale(from, to);
            }
          });

  /** Image currently pinned in the memory cache on behalf of this viewport (may be null). */
  private E pinnedImage;

  protected Panner<E> panner;
  protected ZoomWin<E> lens;
  private final List<ViewButton> viewButtons;
  protected SynchViewButton synchButton;
  protected ManualSynchViewButton manualSynchButton;

  protected MediaSeries<E> series = null;
  protected LayerAnnotation<E> infoLayer;
  protected int tileOffset;

  protected final ImageViewerEventManager<E> eventManager;

  protected DefaultView2d(ImageViewerEventManager<E> eventManager) {
    this(eventManager, null);
  }

  protected DefaultView2d(ImageViewerEventManager<E> eventManager, ViewModel viewModel) {
    super(viewModel);
    this.eventManager = Objects.requireNonNull(eventManager);
    this.viewButtons = new ArrayList<>();
    this.tileOffset = 0;

    this.imageLayer = new RenderedImageLayer<>();
    actionsInView.put(ActionW.LENS.cmd(), false);
    initActionWState();
    this.graphicMouseHandler = new GraphicMouseHandler<>(this);
    this.focusHandler = new FocusHandler<>(this);

    setBorder(viewBorder);
    setFocusable(true);
    // The colors are converted to the profile of the monitor the view is on
    addPropertyChangeListener("graphicsConfiguration", e -> updateDisplayScreen()); // NON-NLS
    // Must be larger to the screens to be resized correctly by the container
    setPreferredSize(new Dimension(4096, 4096));
    setMinimumSize(new Dimension(50, 50));
  }

  /** Tells the color operation which monitor shows the view, when it moved to another one. */
  private void updateDisplayScreen() {
    String screenId = DisplayColor.screenId(this);
    if (screenId == null) {
      return; // not displayed: the last monitor still holds
    }
    OpManager disOp = getDisplayOpManager();
    Object current =
        disOp.getParamValue(ColorProfileOp.OP_NAME, ColorProfileOp.P_DISPLAY_ID).orElse(null);
    if (!screenId.equals(current)
        && disOp.setParamValue(ColorProfileOp.OP_NAME, ColorProfileOp.P_DISPLAY_ID, screenId)
        && imageLayer.getSourceImage() != null) {
      imageLayer.updateDisplayOperations();
    }
  }

  @Override
  public void registerDefaultListeners() {
    addFocusListener(this);
    ToolTipManager.sharedInstance().registerComponent(this);
    imageLayer.addLayerChangeListener(this);
  }

  protected void buildPanner() {
    panner = Optional.ofNullable(panner).orElseGet(() -> new Panner<>(this));
  }

  /** Whether a map synchronized from another view may be applied here; all of them by default. */
  protected boolean acceptsSynchronizedLut(Object lut) {
    return true;
  }

  @Override
  public void copyActionWState(HashMap<String, Object> actionsInView) {
    actionsInView.putAll(this.actionsInView);
  }

  protected void initActionWState() {
    E img = getImage();
    actionsInView.put(
        ActionW.SPATIAL_UNIT.cmd(), img == null ? Unit.PIXEL : img.getPixelSpacingUnit());
    actionsInView.put(ZOOM_TYPE_CMD, ZoomType.BEST_FIT);
    actionsInView.put(ActionW.ZOOM.cmd(), 0.0);

    actionsInView.put(ActionW.DRAWINGS.cmd(), true);
    actionsInView.put(LayerType.CROSSLINES.name(), true);
    actionsInView.put(ActionW.INVERSE_STACK.cmd(), false);
    actionsInView.put(ActionW.FILTERED_SERIES.cmd(), null);
    actionsInView.put(ActionW.FLIP.cmd(), false);
    actionsInView.put(ActionW.ROTATION.cmd(), 0);
    actionsInView.put(JUSTIFY_CMD, null);
    actionsInView.put(SCALE_GROUP_CMD, null);
    actionsInView.put(LINK_GROUP_CMD, null);

    OpManager disOp = getDisplayOpManager();

    disOp.setParamValue(
        WindowOp.OP_NAME,
        WindowOp.P_APPLY_WL_COLOR,
        eventManager.getOptions().getBooleanProperty(WindowOp.P_APPLY_WL_COLOR, true));
    disOp.setParamValue(
        AffineTransformOp.OP_NAME,
        AffineTransformOp.P_INTERPOLATION,
        Interpolation.fromPosition(eventManager.getZoomSetting().getInterpolation()));
    disOp.setParamValue(AffineTransformOp.OP_NAME, AffineTransformOp.P_AFFINE_MATRIX, null);
    disOp.setParamValue(FilterOp.OP_NAME, FilterOp.P_KERNEL_DATA, KernelData.NONE);
    disOp.setParamValue(PseudoColorOp.OP_NAME, PseudoColorOp.P_LUT, ColorLut.IMAGE.getByteLut());
    disOp.setParamValue(PseudoColorOp.OP_NAME, PseudoColorOp.P_LUT_INVERSE, false);
    disOp.setParamValue(ColorProfileOp.OP_NAME, ColorProfileOp.P_MAPPED_COLORS, false);
    disOp.setParamValue(WindowOp.OP_NAME, WindowOp.P_OUTPUT_BITS, ColorMap.MIN_BITS);
    disOp.setParamValue(WindowOp.OP_NAME, WindowOp.P_OUTPUT_RANGE, null);
    disOp.setParamValue(PseudoColorOp.OP_NAME, PseudoColorOp.P_INPUT_BITS, ColorMap.MIN_BITS);
  }

  @Override
  public ImageViewerEventManager<E> getEventManager() {
    return eventManager;
  }

  /**
   * Render the sync overlay buttons from the per-view {@link ViewSynchData}. This method is the
   * single source of truth for button state — every other place that mutates {@link SyncState} on
   * the view must end with a call to {@code updateSynchState()} (typically through {@link
   * SynchManager#updateAllListeners}).
   */
  @Override
  public void updateSynchState() {
    ViewSynchData synchData = (ViewSynchData) actionsInView.get(ActionW.SYNCH_LINK.cmd());

    ensureSynchButtons();

    if (synchData == null) {
      hideSyncButtons();
      repaint();
      return;
    }
    renderAutoSyncButton(synchData);
    renderManualSyncButton(synchData);
    repaint();
  }

  /** Lazily create the two overlay buttons. Click handlers delegate to instance methods. */
  private void ensureSynchButtons() {
    if (synchButton == null) {
      // Clicking the per-view sync button opens a popup: it offers the on/off toggle for this
      // view AND lets the user choose which actions (zoom, pan, W/L, ...) propagate. A popup is
      // used (rather than a contextual right-click) because the right mouse button is already
      // bound to a configurable mouse action elsewhere in Weasis.
      synchButton = new SynchViewButton(this::showPerViewSyncPopup);
      synchButton.setPosition(
          GridBagConstraints.SOUTHEAST); // absolute side: a button drawn in the image corner
      if (!getViewButtons().contains(synchButton)) {
        getViewButtons().add(synchButton);
      }
    }
    if (manualSynchButton == null) {
      manualSynchButton = new ManualSynchViewButton(this::onManualSyncButtonClicked);
      manualSynchButton.setPosition(
          GridBagConstraints.SOUTHEAST); // absolute side: a button drawn in the image corner
      if (!getViewButtons().contains(manualSynchButton)) {
        getViewButtons().add(manualSynchButton);
      }
    }
  }

  /** Build and display the per-view sync popup. */
  private void showPerViewSyncPopup(java.awt.Component invoker, int x, int y) {
    ViewSynchData sd = (ViewSynchData) actionsInView.get(ActionW.SYNCH_LINK.cmd());
    if (sd == null) {
      // Falling back to the legacy single-click behaviour ensures the button is never inert.
      onAutoSyncButtonClicked();
      return;
    }

    boolean manualSyncOn = sd.isManualSynchActivated();
    // Manual sync is built on top of scroll: ensure Scroll is on (as a per-view override).
    if (manualSyncOn) {
      sd.setUserActionOverride(ActionW.SCROLL_SERIES.cmd(), true);
    }

    // Build the popup checkbox states from the per-view effective state (override or template).
    // Use a temporary view of the merged map so the popup builder sees the right initial values
    // without exposing internals.
    Map<String, Boolean> effective = new HashMap<>(sd.getActions());
    effective.putAll(sd.getUserActionOverrides());

    ImageViewerPlugin<E> container = eventManager.getSelectedView2dContainer();
    SynchOptionsCheckBoxGroup group =
        new SynchOptionsCheckBoxGroup(
            container != null
                ? container.getSyncOptions()
                : SynchOptionsCheckBoxGroup.getSyncOptions());
    JPopupMenu popup =
        group.buildPopupMenu(
            effective,
            (cmd, selected) -> {
              // Manual sync requires Scroll to stay enabled; silently ignore an attempt to
              // uncheck it. All other options remain freely toggleable.
              if (sd.isManualSynchActivated()
                  && ActionW.SCROLL_SERIES.cmd().equals(cmd)
                  && !selected) {
                return;
              }
              // Persist the user's choice as a per-view override (does NOT mutate the shared
              // template, so other views and future refreshes are unaffected).
              sd.setUserActionOverride(cmd, selected);
              sd.setOriginal(false);
              getJComponent().repaint();
            });

    // When manual sync is active, lock ONLY the Scroll checkbox (forced ticked, disabled).
    if (manualSyncOn) {
      for (java.awt.Component c : popup.getComponents()) {
        if (c instanceof JCheckBoxMenuItem item
            && ActionW.SCROLL_SERIES.cmd().equals(item.getActionCommand())) {
          item.setSelected(true);
          item.setEnabled(false);
          break;
        }
      }
    }

    // Prepend the on/off toggle for this view (closes the popup on click — single decisive action).
    JCheckBoxMenuItem syncToggle =
        new JCheckBoxMenuItem(
            Messages.getString("ViewerToolBar.synch_this_view"), sd.isAutoSynchActivated());
    syncToggle.setToolTipText(Messages.getString("ViewerToolBar.synch_this_view_tooltip"));
    syncToggle.addActionListener(e -> onAutoSyncButtonClicked());
    popup.insert(syncToggle, 0);
    popup.insert(new JPopupMenu.Separator(), 1);

    popup.addSeparator();
    JMenuItem applyToAll = new JMenuItem(Messages.common("apply_to_all_views"));
    // Decorate with this view's FoR chip so the user knows which group is being propagated.
    applyToAll.setIcon(
        FrameOfReferenceColor.swatch(
            resolveChipColor(sd.getFrameOfReferenceUID()), GuiUtils.getScaleLength(12)));
    applyToAll.addActionListener(e -> applySyncOptionsToOtherSynchronizedViews(sd));
    popup.add(applyToAll);

    popup.addSeparator();
    JMenuItem closeItem = new JMenuItem(Messages.common("close"));
    closeItem.addActionListener(e -> popup.setVisible(false));
    popup.add(closeItem);

    popup.show(invoker, x, y);
  }

  /**
   * Copy the given source view's effective sync options (template + per-view overrides) as explicit
   * per-view overrides on every other view in every open container that shares the source's {@code
   * FrameOfReferenceUID}. Views with a different (or missing) FrameOfReferenceUID — typically
   * manually-synced orphan views — are intentionally left untouched: they are not in the same
   * spatial reference frame, so propagating sync options across that boundary would not be
   * meaningful. Views with neither sync mode active are also skipped — there is nothing to keep
   * aligned. Manual targets keep Scroll forced on regardless of the source choice (manual sync is
   * built on top of scroll).
   *
   * @param source the source view's {@link ViewSynchData}; must not be {@code null}
   */
  private void applySyncOptionsToOtherSynchronizedViews(ViewSynchData source) {
    if (source == null) {
      return;
    }
    String sourceFruid = source.getFrameOfReferenceUID();
    if (sourceFruid == null) {
      return;
    }
    Map<String, Boolean> effective = new HashMap<>(source.getActions());
    effective.putAll(source.getUserActionOverrides());

    List<ViewerPlugin<?>> plugins = GuiUtils.getUICore().getViewerPlugins();
    synchronized (plugins) {
      for (ViewerPlugin<?> p : plugins) {
        if (p instanceof ImageViewerPlugin<?> ivp) {
          applyOverridesInContainer(ivp, sourceFruid, effective);
        }
      }
    }
  }

  private void applyOverridesInContainer(
      ImageViewerPlugin<?> container, String sourceFruid, Map<String, Boolean> effective) {
    List<String> managedCommands =
        SynchOptionsCheckBoxGroup.getAllManagedCommands(container.getSyncOptions());
    // Tiled viewports are isolated from cross-view synchronization: their canvases are excluded
    for (ViewCanvas<?> v : container.getSynchableImagePanels()) {
      if (v == this
          || !(v.getActionValue(ActionW.SYNCH_LINK.cmd()) instanceof ViewSynchData target)) {
        continue;
      }
      if (!sourceFruid.equals(target.getFrameOfReferenceUID())) {
        continue;
      }
      // Apply overrides even when the target's sync is currently OFF — the values stay on the
      // per-view SynchData and take effect the moment sync is re-enabled.
      // Mark non-original BEFORE writing so a concurrent updateAllListeners pass cannot replace
      // this instance via getOrCreateSynchData (which discards overrides on original instances).
      target.setOriginal(false);
      for (String cmd : managedCommands) {
        if (target.isManualSynchActivated() && ActionW.SCROLL_SERIES.cmd().equals(cmd)) {
          target.setUserActionOverride(cmd, true);
          continue;
        }
        target.setUserActionOverride(cmd, Boolean.TRUE.equals(effective.get(cmd)));
      }
      v.updateSynchState();
    }
  }

  private void hideSyncButtons() {
    if (synchButton != null) {
      synchButton.setState(SyncState.OFF);
      synchButton.setVisible(false);
    }
    if (manualSynchButton != null) {
      manualSynchButton.setState(SyncState.OFF);
      manualSynchButton.setVisible(false);
    }
  }

  private void renderAutoSyncButton(ViewSynchData synchData) {
    if (synchData.getMode() == SynchData.Mode.TILE) {
      synchButton.setVisible(false);
      return;
    }
    boolean activated = synchData.getAutoSyncState() == SyncState.ON;
    synchButton.setState(activated ? SyncState.ON : SyncState.OFF);
    // Container-local color: pick the slot from this view's position in the ordered set of
    // distinct FoRs in the container (no chip when alone — there's nothing to group with).
    synchButton.setChipColor(resolveChipColor(synchData.getFrameOfReferenceUID()));
    synchButton.setVisible(activated || synchData.canBeAutoSynced());
  }

  private Color resolveChipColor(String fruid) {
    if (fruid == null || fruid.isBlank()) {
      return null;
    }
    // Resolve the OWNING container so the "chip needed?" decision is local to this view's
    // container — a chip only appears when that container has at least two distinct FoRs to
    // disambiguate.
    @SuppressWarnings("unchecked")
    ImageViewerPlugin<E> container =
        (ImageViewerPlugin<E>)
            SwingUtilities.getAncestorOfClass(ImageViewerPlugin.class, getJComponent());
    if (container == null) {
      return null;
    }
    if (collectDistinctFrameOfReferenceUIDs(container).size() < 2) {
      return null;
    }
    // Color is derived from a GLOBAL ordered set covering every open ImageViewerPlugin, so the
    // same FoR UID always resolves to the same palette slot across containers.
    return FrameOfReferenceColor.colorFor(fruid, collectGlobalDistinctFrameOfReferenceUIDs());
  }

  private static LinkedHashSet<String> collectDistinctFrameOfReferenceUIDs(
      ImageViewerPlugin<?> container) {
    LinkedHashSet<String> distinct = new LinkedHashSet<>();
    for (ViewCanvas<?> v : container.getImagePanels()) {
      if (v.getActionValue(ActionW.SYNCH_LINK.cmd()) instanceof ViewSynchData vsd) {
        String uid = vsd.getFrameOfReferenceUID();
        if (uid != null && !uid.isBlank()) {
          distinct.add(uid);
        }
      }
    }
    return distinct;
  }

  private static LinkedHashSet<String> collectGlobalDistinctFrameOfReferenceUIDs() {
    LinkedHashSet<String> distinct = new LinkedHashSet<>();
    List<ViewerPlugin<?>> plugins = GuiUtils.getUICore().getViewerPlugins();
    synchronized (plugins) {
      for (ViewerPlugin<?> p : plugins) {
        if (p instanceof ImageViewerPlugin<?> ivp) {
          distinct.addAll(collectDistinctFrameOfReferenceUIDs(ivp));
        }
      }
    }
    return distinct;
  }

  /**
   * Build a reusable submenu containing the per-view sync option checkboxes (scroll, pan, zoom, …)
   * and an "Apply to all synchronized views" entry. Subclasses can drop this into their own popup
   */
  protected JMenu buildSynchOptionsMenu(String title) {
    ViewSynchData sd = (ViewSynchData) actionsInView.get(ActionW.SYNCH_LINK.cmd());
    if (sd == null) {
      return null;
    }
    boolean manualSyncOn = sd.isManualSynchActivated();
    if (manualSyncOn) {
      sd.setUserActionOverride(ActionW.SCROLL_SERIES.cmd(), true);
    }
    Map<String, Boolean> effective = new HashMap<>(sd.getActions());
    effective.putAll(sd.getUserActionOverrides());

    JMenu menu = new JMenu(title);
    new SynchOptionsCheckBoxGroup()
        .addStayOpenItemsTo(
            menu,
            effective,
            (cmd, selected) -> {
              if (sd.isManualSynchActivated()
                  && ActionW.SCROLL_SERIES.cmd().equals(cmd)
                  && !selected) {
                return;
              }
              sd.setUserActionOverride(cmd, selected);
              sd.setOriginal(false);
              getJComponent().repaint();
            });

    // Lock Scroll when manual sync is active (manual sync is built on top of scroll).
    if (manualSyncOn) {
      for (Component c : menu.getMenuComponents()) {
        if (c instanceof JCheckBoxMenuItem item
            && ActionW.SCROLL_SERIES.cmd().equals(item.getActionCommand())) {
          item.setSelected(true);
          item.setEnabled(false);
          break;
        }
      }
    }

    menu.addSeparator();
    JMenuItem applyToAll = new JMenuItem(Messages.common("apply_to_all_views"));
    applyToAll.setIcon(
        FrameOfReferenceColor.swatch(
            resolveChipColor(sd.getFrameOfReferenceUID()), GuiUtils.getScaleLength(12)));
    applyToAll.addActionListener(e -> applySyncOptionsToOtherSynchronizedViews(sd));
    menu.add(applyToAll);

    menu.addSeparator();
    JMenuItem closeItem = new JMenuItem(Messages.common("close"));
    closeItem.addActionListener(e -> MenuSelectionManager.defaultManager().clearSelectedPath());
    menu.add(closeItem);
    return menu;
  }

  private void renderManualSyncButton(ViewSynchData synchData) {
    if (synchData.getMode() == SynchData.Mode.TILE) {
      manualSynchButton.setVisible(false);
      return;
    }
    if (synchData.canBeManuallySynced() || synchData.isManualSynchActivated()) {
      manualSynchButton.setVisible(true);
      manualSynchButton.setState(synchData.isManualSynchActivated() ? SyncState.ON : SyncState.OFF);
    } else {
      manualSynchButton.setVisible(false);
    }
  }

  /** Toggle automatic synchronization for this view, then refresh all listeners. */
  private void onAutoSyncButtonClicked() {
    SynchData sd = (SynchData) actionsInView.get(ActionW.SYNCH_LINK.cmd());
    if (sd == null) {
      return;
    }
    sd.setOriginal(false);
    if (synchButton.getState() == SyncState.OFF) {
      sd.setAutoSyncState(SyncState.ON);
      synchButton.setState(SyncState.ON);
    } else {

      sd.setAutoSyncState(SyncState.OFF);
      synchButton.setState(SyncState.OFF);
    }
    refreshAllListeners();
  }

  /** Toggle manual synchronization for this view, then refresh all listeners. */
  private void onManualSyncButtonClicked(Component invoker, int x, int y) {
    // Always read synchData fresh — it may have been replaced since the button was created
    ViewSynchData currentSynchData = (ViewSynchData) actionsInView.get(ActionW.SYNCH_LINK.cmd());
    if (currentSynchData == null) {
      return;
    }
    if (manualSynchButton.getState() == SyncState.OFF) {
      activateManualSync(invoker, x, y);
    } else {
      deactivateManualSync(currentSynchData);
    }
    refreshAllListeners();
  }

  /** Recompute the synchronization wiring across all views in the active container. */
  private void refreshAllListeners() {
    ComboItemListener<SynchView> synchAction = eventManager.getAction(ActionW.SYNCH).orElse(null);
    SynchView selected =
        synchAction != null && synchAction.getSelectedItem() instanceof SynchView sv
            ? sv
            : SynchView.DEFAULT_STACK;
    eventManager.synchManager.updateAllListeners(
        eventManager.getSelectedView2dContainer(), selected);
  }

  private void activateManualSync(Component invoker, int x, int y) {
    ImageViewerPlugin<E> container = eventManager.getSelectedView2dContainer();
    if (container == null) return;

    ViewCanvas<E> pane = container.getSelectedViewCanvas();
    if (pane == null || pane.getSeries() == null) return;
    // A tiled viewport links to the other viewports automatically only
    if (ViewportPane.isTile(pane)) return;

    // Find all candidate views: same orientation, different FrameOfReferenceUID
    List<ViewCanvas<E>> candidates =
        container.getImagePanels().stream()
            .filter(
                view ->
                    view != null
                        && view != pane
                        && !ViewportPane.isTile(view)
                        && view.getSeries() != null
                        && eventManager.synchManager.hasSameOrientation(
                            view.getSeries(), pane.getSeries())
                        && !eventManager.synchManager.hasSameFrUid(
                            pane.getSeries(), view.getSeries()))
            .toList();

    if (candidates.isEmpty()) return;

    SynchData globalSynchData = getGlobalSynchData();
    if (globalSynchData != null && globalSynchData.isManualSynchActivated()) {
      // Join the existing manual sync group: collect ALL already-synced views
      Set<ViewCanvas<?>> existingGroup = new LinkedHashSet<>();
      for (ViewCanvas<E> v : candidates) {
        ViewSynchData sd = (ViewSynchData) v.getActionsInView().get(ActionW.SYNCH_LINK.cmd());
        if (sd != null && sd.isManualSynchActivated()) {
          existingGroup.add(v);
          for (ViewSynchData.ManualSyncData msd : sd.getManualSyncDataSet()) {
            existingGroup.add(msd.getTargetPane());
          }
        }
      }
      existingGroup.remove(pane);
      // Setup bidirectional links between the new pane and every member of the group
      for (ViewCanvas<?> member : existingGroup) {
        setupManualSync(pane, member);
      }
    } else if (candidates.size() == 1) {
      setupManualSync(pane, candidates.getFirst());
    } else {
      // Show a multi-select popup for choosing which views to sync with
      JPopupMenu popupMenu = new JPopupMenu();
      addOrphanSeriesSelectionMenu(popupMenu, pane, candidates);
      popupMenu.show(invoker, x, y);
    }
  }

  private void deactivateManualSync(ViewSynchData currentSynchData) {
    // Remove this view from its sync group. The actual button state is repainted by
    // updateSynchState() once the global wiring has been refreshed.
    currentSynchData.setManualSyncState(SyncState.OFF);

    for (ViewSynchData.ManualSyncData msd :
        new HashSet<>(currentSynchData.getManualSyncDataSet())) {
      ViewCanvas<?> targetPane = msd.getTargetPane();
      ViewSynchData targetSd =
          (ViewSynchData) targetPane.getActionsInView().get(ActionW.SYNCH_LINK.cmd());
      if (targetSd != null) {
        targetSd.getManualSyncDataSet().removeIf(d -> d.getTargetPane() == this);
        if (targetSd.getManualSyncDataSet().isEmpty()) {
          targetSd.setManualSyncState(SyncState.OFF);
          eventManager.removePropertyChangeListener(ActionW.SYNCH.cmd(), targetPane);
        }
      }
    }
    currentSynchData.clearManualSyncData();
    eventManager.removePropertyChangeListener(ActionW.SYNCH.cmd(), this);

    // Update global manual sync state if no view is manually synced anymore
    SynchData globalSd = getGlobalSynchData();
    if (globalSd != null) {
      ImageViewerPlugin<E> container = eventManager.getSelectedView2dContainer();
      boolean anyRemains =
          container != null
              && container.getImagePanels().stream()
                  .anyMatch(
                      v -> {
                        ViewSynchData sd =
                            (ViewSynchData) v.getActionsInView().get(ActionW.SYNCH_LINK.cmd());
                        return sd != null && sd.isManualSynchActivated();
                      });
      if (!anyRemains) {
        globalSd.setManualSyncState(SyncState.OFF);
      }
    }
  }

  @Override
  public void synchManuallyWith(ViewCanvas<?> other) {
    if (other == null
        || other == this
        || getImage() == null
        || other.getImage() == null
        || getImage().getTagValue(TagW.SlicePosition) == null
        || other.getImage().getTagValue(TagW.SlicePosition) == null) {
      return;
    }
    setupManualSync(this, other);
  }

  private void setupManualSync(ViewCanvas<?> source, ViewCanvas<?> target) {
    // No manual link from or to a tile: a tiled viewport links automatically only
    if (source == target || ViewportPane.isTile(source) || ViewportPane.isTile(target)) {
      return;
    }
    ViewSynchData synchDataSource =
        (ViewSynchData) source.getActionsInView().get(ActionW.SYNCH_LINK.cmd());
    ViewSynchData synchDataTarget =
        (ViewSynchData) target.getActionsInView().get(ActionW.SYNCH_LINK.cmd());
    if (synchDataSource == null || synchDataTarget == null) {
      return;
    }
    // Skip if already linked
    if (synchDataSource.getManualSyncDataByPane(target) != null) {
      return;
    }
    Double sourcePosition = (Double) source.getImage().getTagValue(TagW.SlicePosition);
    Double targetPosition = (Double) target.getImage().getTagValue(TagW.SlicePosition);
    // Cannot sync without slice locations — inform the user so the silent no-op is not confusing.
    if (sourcePosition == null || targetPosition == null) {
      LOGGER.warn("Cannot set up manual sync: SlicePosition tag is missing on one of the views");
      WindowNotice.show(
          SwingUtilities.getWindowAncestor(getJComponent()),
          Messages.getString("DefaultView2d.manual_sync_no_position"));
      return;
    }
    // A view that takes part in a manual sync group is no longer considered orphan
    synchDataSource.setManualSyncState(SyncState.ON);
    synchDataTarget.setManualSyncState(SyncState.ON);
    synchDataSource.setOrphan(false);
    synchDataTarget.setOrphan(false);
    synchDataSource.setOriginal(false);
    synchDataTarget.setOriginal(false);

    synchDataSource.addManualSyncData(sourcePosition, targetPosition, target);
    synchDataTarget.addManualSyncData(targetPosition, sourcePosition, source);

    source.setActionsInView(ActionW.SYNCH_LINK.cmd(), synchDataSource);
    target.setActionsInView(ActionW.SYNCH_LINK.cmd(), synchDataTarget);

    eventManager.addPropertyChangeListener(ActionW.SYNCH.cmd(), source);
    eventManager.addPropertyChangeListener(ActionW.SYNCH.cmd(), target);
    eventManager.synchManager.applyManualSync();
    // Button repaint is centralized in updateSynchState() — no manual setState here.
  }

  private void addOrphanSeriesSelectionMenu(
      JPopupMenu popupMenu, ViewCanvas<E> pane, List<ViewCanvas<E>> list) {
    if (list.isEmpty()) {
      return;
    }
    popupMenu.add(
        new TitleMenuItem(
            Bundles.field(Messages.getString("DefaultView2d.select_series_to_sync"))));
    popupMenu.addSeparator();
    for (ViewCanvas<E> entry : list) {
      // Label: series description + slice count
      MediaSeries<E> entrySeries = entry.getSeries();
      JMenuItem menuItem =
          new JMenuItem(GuiUtils.plainText(entrySeries + " -- " + entrySeries.size(null)));
      menuItem.addActionListener(
          e -> {
            setupManualSync(pane, entry);
            refreshAllListeners();
          });
      popupMenu.add(menuItem);
    }
  }

  protected PlanarImage getPreprocessedImage(E imageElement) {
    return imageElement.getImage((OpManager) actionsInView.get(ActionW.PREPROCESSING.cmd()));
  }

  protected void fillPixelInfo(final PixelInfo pixelInfo, final E imageElement, final double[] c) {
    if (c != null && c.length > 0) {
      pixelInfo.setValues(c);
    }
  }

  @Override
  public PixelInfo getPixelInfo(final Point p) {
    PixelInfo pixelInfo = new PixelInfo();
    E imageElement = imageLayer.getSourceImage();
    PlanarImage image = imageLayer.getSourceRenderedImage();
    if (imageElement != null && image != null) {
      Rectangle2D area = viewModel.getModelArea();
      Point offset = getImageLayer().getOffset();
      if (offset != null) {
        // Offset used for Crop operation
        area.setRect(offset.getX(), offset.getY(), area.getWidth(), area.getHeight());
        p.translate(-(int) area.getX(), -(int) area.getY());
      }

      if (area.contains(p)) {
        try {
          // Handle special case of non-square pixel image
          pixelInfo.setPosition(new Point(p.x, p.y));
          pixelInfo.setPixelSpacingUnit(imageElement.getPixelSpacingUnit());
          pixelInfo.setPixelSize(imageElement.getPixelSize());
          double[] c = image.get(p.y, p.x);
          pixelInfo.setPixelValueUnit(imageElement.getPixelValueUnit());
          fillPixelInfo(pixelInfo, imageElement, c);
          if (c != null && c.length >= 1) {
            pixelInfo.setChannelNames(getChannelNames(image));
          }
        } catch (Exception e) {
          LOGGER.error("Get pixel value", e);
        }
      }
    }
    return pixelInfo;
  }

  protected static String[] getChannelNames(PlanarImage image) {
    if (image != null) {
      int channels = CvType.channels(image.type());
      if (channels == 3) {
        return new String[] {
          Messages.getString("DefaultView2d.blue"),
          Messages.getString("DefaultView2d.green"),
          Messages.getString("DefaultView2d.red")
        };
      } else if (channels == 1) {
        return new String[] {Messages.getString("DefaultView2d.gray")};
      }
    }
    return null;
  }

  protected static class BulkDragSequence implements Draggable {
    private final List<Draggable> childDS;

    BulkDragSequence(List<DragGraphic> dragGraphList, MouseEventDouble mouseEvent) {
      childDS = new ArrayList<>(dragGraphList.size());

      for (DragGraphic dragGraph : dragGraphList) {
        Draggable dragSequence = dragGraph.createMoveDrag();
        if (dragSequence != null) {
          childDS.add(dragSequence);
        }
      }
    }

    @Override
    public void startDrag(MouseEventDouble mouseevent) {
      int i = 0;
      for (int j = childDS.size(); i < j; i++) {
        (childDS.get(i)).startDrag(mouseevent);
      }
    }

    @Override
    public void drag(MouseEventDouble mouseevent) {
      int i = 0;
      for (int j = childDS.size(); i < j; i++) {
        (childDS.get(i)).drag(mouseevent);
      }
    }

    @Override
    public Boolean completeDrag(MouseEventDouble mouseevent) {
      int i = 0;
      for (int j = childDS.size(); i < j; i++) {
        (childDS.get(i)).completeDrag(mouseevent);
      }
      return true;
    }
  }

  @Override
  @SuppressWarnings({"rawtypes", "unchecked"})
  public Panner getPanner() {
    return panner;
  }

  @Override
  public void closeLens() {
    if (lens != null) {
      lens.showLens(false);
      this.remove(lens);
      actionsInView.put(ActionW.LENS.cmd(), false);
      lens = null;
    }
  }

  @Override
  public void setSeries(MediaSeries<E> series) {
    setSeries(series, null);
  }

  @Override
  public void setSeries(MediaSeries<E> newSeries, E selectedMedia) {
    MediaSeries<E> oldSequence = this.series;
    this.series = newSeries;
    if (oldSequence != newSeries) {
      undoSettle.stop();
      graphicUndo.clear(); // the history belongs to one series
    }

    if (oldSequence == null && newSeries == null) {
      return;
    }
    if (oldSequence != newSeries) {
      // The loop belongs to the series it played
      releaseCine();
      ViewerEventBridge.seriesChanged(this, newSeries);
    }
    if (oldSequence != null
        && oldSequence.equals(newSeries)
        && imageLayer.getSourceImage() != null) {
      if (eventManager.isActionRegistered(ActionW.VOLUME)
          && !eventManager.isActionEnabled(ActionW.VOLUME)
          && newSeries.size(null) >= MINIMAL_IMAGES_FOR_3D) {
        // Force update to activate 3D buttons
        eventManager.updateComponentsListener(this);
      }
      return;
    }

    GuiUtils.getUICore().closeSeries(oldSequence);

    initActionWState();
    try {
      if (newSeries == null) {
        setImage(null);
        resetSynchState();
      } else {
        // A series shown before its pixel data is here is downloaded on demand
        SeriesImporter.startPending(newSeries);
        E media = selectedMedia;
        if (selectedMedia == null) {
          media =
              newSeries.getMedia(
                  Math.max(tileOffset, 0),
                  (Filter<E>) actionsInView.get(ActionW.FILTERED_SERIES.cmd()),
                  getCurrentSortComparator());
        }
        imageLayer.fireOpEvent(
            new ImageOpEvent(ImageOpEvent.OpEvent.SERIES_CHANGE, series, media, null));
        if (lens != null) {
          lens.setFreezeImage(null);
        }
        setImage(media);

        if (!(actionsInView.get(ActionW.SYNCH_LINK.cmd()) instanceof SynchData sd
            && sd.getMode() == SynchData.Mode.TILE)) {
          // A tiled canvas keeps its TILE synchronization when the series changes; resetting it
          // would break the auto sync of its ViewportPane.
          resetSynchState();
        }
      }
    } catch (Exception e) {
      AuditLog.logError(LOGGER, e, "Unexpected error:"); // NON-NLS
      imageLayer.setImage(null, null);
      closeLens();
    } finally {
      eventManager.updateComponentsListener(this);
      if (newSeries != null) {
        // A clip of a modality read in motion plays as soon as it is shown
        eventManager.autoStartCine(this);
      }
    }

    // Set the sequence to the state OPEN
    if (newSeries != null) {
      newSeries.setOpen(true);
    }
  }

  protected int getImageSize(E img, TagW tag1, TagW tag2) {
    Integer size = (Integer) img.getTagValue(tag1);
    if (size == null) {
      size = (Integer) img.getTagValue(tag2);
    }
    return (size == null) ? ImageCVIO.TILE_SIZE : size;
  }

  protected Rectangle getImageBounds(E img) {
    if (img != null) {
      PlanarImage source = getPreprocessedImage(img);
      // Get the displayed width (adapted in case of the aspect ratio is not 1/1)
      boolean nosquarePixel = MathUtil.isDifferent(img.getRescaleX(), img.getRescaleY());
      int width =
          source == null || nosquarePixel
              ? img.getRescaleWidth(
                  getImageSize(img, TagW.ImageWidth, TagW.get("Columns"))) // NON-NLS
              : source.width();
      int height =
          source == null || nosquarePixel
              ? img.getRescaleHeight(
                  getImageSize(img, TagW.ImageHeight, TagW.get("Rows"))) // NON-NLS
              : source.height();
      return new Rectangle(0, 0, width, height);
    }
    return new Rectangle(0, 0, 512, 512);
  }

  protected void updateCanvas(E img, boolean triggerViewModelChangeListeners) {
    final Rectangle modelArea = getImageBounds(img);
    if (!modelArea.equals(getViewModel().getModelArea())) {
      DefaultViewModel m = (DefaultViewModel) getViewModel();
      boolean oldVal = m.isEnableViewModelChangeListeners();
      if (!triggerViewModelChangeListeners) {
        m.setEnableViewModelChangeListeners(false);
      }
      m.adjustMinViewScaleFromImage(modelArea.width, modelArea.height);
      m.setModelArea(modelArea);
      if (!triggerViewModelChangeListeners) {
        m.setEnableViewModelChangeListeners(oldVal);
      }
    }
  }

  @Override
  public void updateCanvas(boolean triggerViewModelChangeListeners) {
    updateCanvas(getImage(), triggerViewModelChangeListeners);
  }

  /**
   * Keeps the image displayed by this viewport pinned in the memory cache so it is never evicted
   * under memory pressure while in use. The previously pinned image is released and becomes
   * eligible for eviction (and transparent reload). Tracking the pin per viewport keeps it correct
   * regardless of how subclasses reorder {@link #setImage} and {@code imageLayer} updates.
   */
  private void updatePinnedImage(E img) {
    if (!Objects.equals(pinnedImage, img)) {
      if (pinnedImage != null) {
        pinnedImage.unpinFromCache();
      }
      if (img != null) {
        img.pinInCache();
      }
      pinnedImage = img;
    }
  }

  public void setImage(E img) {
    updatePinnedImage(img);
    boolean updateGraphics = false;
    imageLayer.setEnableDispOperations(false);
    if (img == null) {
      if (!ViewportPane.isTile(this)) {
        // A tile past the end of the series is empty while its viewport goes on playing
        releaseCine();
      }
      actionsInView.put(ActionW.SPATIAL_UNIT.cmd(), Unit.PIXEL);
      if (eventManager.getSelectedViewPane() == this) {
        eventManager
            .getAction(ActionW.SPATIAL_UNIT)
            .ifPresent(
                c ->
                    c.setSelectedItemWithoutTriggerAction(
                        actionsInView.get(ActionW.SPATIAL_UNIT.cmd())));
      }

      // Force the update for null image
      imageLayer.setEnableDispOperations(true);
      imageLayer.setImage(null, null);
      imageLayer.setEnableDispOperations(false);

      setGraphicManager(new XmlGraphicModel());
      closeLens();
    } else {
      E oldImage = imageLayer.getSourceImage();
      if (!img.equals(oldImage)) {
        updateGraphics = true;
        Object oldUnit = actionsInView.get(ActionW.SPATIAL_UNIT.cmd());
        if (oldUnit == null || Unit.PIXEL.equals(oldUnit)) {
          actionsInView.put(ActionW.SPATIAL_UNIT.cmd(), img.getPixelSpacingUnit());
        }
        if (eventManager.getSelectedViewPane() == this) {
          eventManager
              .getAction(ActionW.SPATIAL_UNIT)
              .ifPresent(
                  c ->
                      c.setSelectedItemWithoutTriggerAction(
                          actionsInView.get(ActionW.SPATIAL_UNIT.cmd())));
        }
        actionsInView.put(ActionW.PREPROCESSING.cmd(), null);

        // Where the user panned the image, kept through a scroll when the next image has the
        // same geometry: a zoom type other than "current" fits the scale again and centers
        Rectangle2D area = getViewModel().getModelArea();
        Rectangle2D areaBefore = area == null ? null : area.getBounds2D(); // a copy
        double panX = getViewModel().getModelOffsetX();
        double panY = getViewModel().getModelOffsetY();
        boolean hadImage = oldImage != null;

        updateCanvas(img, false);

        imageLayer.fireOpEvent(
            new ImageOpEvent(ImageOpEvent.OpEvent.IMAGE_CHANGE, series, img, null));
        resetZoom();
        if (hadImage
            && areaBefore != null
            && areaBefore.equals(getViewModel().getModelArea())
            && (MathUtil.isDifferent(panX, getViewModel().getModelOffsetX())
                || MathUtil.isDifferent(panY, getViewModel().getModelOffsetY()))) {
          setCenter(panX, panY);
        }

        imageLayer.setImage(img, (OpManager) actionsInView.get(ActionW.PREPROCESSING.cmd()));

        if (AuditLog.LOGGER.isInfoEnabled()) {
          PlanarImage image = img.getImage();
          if (image != null) {
            int elemSize = CvType.ELEM_SIZE(image.type());
            int channels = CvType.channels(image.type());
            int bpp = (elemSize * 8) / channels;
            String[] elements = new String[channels];
            Arrays.fill(elements, Integer.toString(bpp));
            String pixSize = String.join(",", elements);

            AuditLog.LOGGER.info(
                "open:image size:{},{} depth:{}", image.width(), image.height(), pixSize);
          }
        }
      }
      // Apply all image processing operation for visualization
      imageLayer.setEnableDispOperations(true);

      updateGraphicManager(img, updateGraphics);

      if (panner != null) {
        panner.updateImage();
      }
      if (lens != null) {
        lens.updateImage();
        lens.updateZoom();
      }
    }
  }

  public void updateGraphicManager(E img, boolean updateGraphics) {
    if (updateGraphics) {
      GraphicModel modelList = (GraphicModel) img.getTagValue(TagW.PresentationModel);
      // After getting a new image iterator, update the measurements
      if (modelList == null) {
        modelList = new XmlGraphicModel(img);
        img.setTag(TagW.PresentationModel, modelList);
      }
      List<GraphicSelectionListener> gListeners =
          new ArrayList<>(graphicManager.getGraphicSelectionListeners());
      GraphicModel previous = graphicManager;
      setGraphicManager(modelList);
      gListeners.forEach(l -> graphicManager.addGraphicSelectionListener(l));
      SpatialOverlays.apply(this);
      trackGraphicUndo(previous, img, modelList);
    }
  }

  // ---- undo of the graphics: one history per view, fed by the model it shows ----

  /** Waits for a burst of changes (a drag fires one per pixel) to settle before one entry. */
  private static final int UNDO_SETTLE_MS = 300;

  private final GraphicUndoHistory graphicUndo = new GraphicUndoHistory(this::restoreGraphics);
  private final javax.swing.Timer undoSettle =
      new javax.swing.Timer(UNDO_SETTLE_MS, _ -> graphicUndo.commit());
  private final java.beans.PropertyChangeListener undoGraphicListener = _ -> scheduleUndoCommit();
  private final org.weasis.core.ui.model.layer.GraphicModelChangeListener undoModelListener =
      new org.weasis.core.ui.model.layer.GraphicModelChangeListener() {
        @Override
        public void handleModelChanged(GraphicModel modelList) {
          scheduleUndoCommit();
        }

        @Override
        public void handleLayerAdded(GraphicModel modelList, Layer layer) {
          scheduleUndoCommit();
        }

        @Override
        public void handleLayerRemoved(GraphicModel modelList, Layer layer) {
          scheduleUndoCommit();
        }
      };

  @Override
  public GraphicUndoHistory getGraphicUndo() {
    return graphicUndo;
  }

  private void scheduleUndoCommit() {
    undoSettle.setRepeats(false);
    undoSettle.restart();
  }

  /**
   * Records now what the settle timer would have recorded a moment later: a command that undoes
   * right after a command that drew must find the drawing in the history.
   */
  public void settleGraphicUndo() {
    if (undoSettle.isRunning()) {
      undoSettle.stop();
      graphicUndo.commit();
    }
  }

  private void trackGraphicUndo(GraphicModel previous, E img, GraphicModel model) {
    if (previous != null && previous != model) {
      previous.removeGraphicChangeHandler(undoGraphicListener);
      previous.removeChangeListener(undoModelListener);
    }
    undoSettle.stop();
    if (!graphicUndo.isEnabled()) {
      return;
    }
    graphicUndo.track(img, model);
    model.addGraphicChangeHandler(undoGraphicListener);
    model.addChangeListener(undoModelListener);
  }

  /** Puts a snapshot of the graphics back on an image, and on this view when it shows it. */
  private void restoreGraphics(ImageElement image, String xml) {
    GraphicModel restored;
    try {
      restored = XmlSerializer.readPresentationModel(new java.io.StringReader(xml));
    } catch (Exception e) {
      LOGGER.warn("Cannot restore the graphics", e);
      return;
    }
    if (restored == null) {
      restored = new XmlGraphicModel(image);
    }
    GraphicModel replaced = (GraphicModel) image.getTagValue(TagW.PresentationModel);
    image.setTag(TagW.PresentationModel, restored);
    if (image == getImage()) {
      @SuppressWarnings("unchecked")
      E shown = (E) image;
      updateGraphicManager(shown, true);
      graphicsRestored(replaced, restored);
      repaint();
    }
  }

  /**
   * Called when an undo or a redo has put another model on the shown image. A view that keeps the
   * graphics somewhere else than in the model of the image, as the MPR does for the whole volume,
   * brings that place in line here.
   *
   * @param replaced the model the image had, null when it had none
   * @param restored the model it has now
   */
  protected void graphicsRestored(GraphicModel replaced, GraphicModel restored) {
    // nothing to bring in line: the model of the image is the only place
  }

  /**
   * Starts the history again from the graphics shown now. For a view that has rebuilt the model of
   * its image rather than edited it: the entries describe a model that no longer exists, and the
   * rebuilding itself must not become one.
   */
  public void restartGraphicUndo() {
    undoSettle.stop();
    graphicUndo.clear();
    if (graphicUndo.isEnabled() && getImage() != null) {
      graphicUndo.track(getImage(), graphicManager);
    }
  }

  @Override
  public void updateGraphicSelectionListener(ImageViewerPlugin<E> viewerPlugin) {
    if (viewerPlugin != null) {
      List<DockableTool> tools = viewerPlugin.getSeriesViewerUI().tools;
      synchronized (tools) {
        for (DockableTool p : tools) {
          if (p instanceof GraphicSelectionListener selectionListener) {
            graphicManager.addGraphicSelectionListener(selectionListener);
          }
        }
      }
    }
  }

  @Override
  public double getBestFitViewScale() {
    return adjustViewScale(scaleGroupFit().orElseGet(super::getBestFitViewScale));
  }

  /** The best fit of this view alone, before the scale group and the zoom slider range. */
  protected double getOwnBestFitViewScale() {
    return super.getBestFitViewScale();
  }

  /**
   * The best fit shared by the scale group of the view: the largest physical scale (view pixels per
   * meter) at which the image of every view of the group fits, given back in this image's pixels.
   * Empty without a group, a laid out container or a calibrated image in every member.
   */
  private Optional<Double> scaleGroupFit() {
    Object group = actionsInView.get(SCALE_GROUP_CMD);
    double mine = metersPerPixel(getImage());
    if (group == null || mine <= 0.0 || getWidth() == 0 || getHeight() == 0) {
      return Optional.empty();
    }
    double physical = getOwnBestFitViewScale() / mine;
    for (DefaultView2d<?> other : scaleGroupMembers(group)) {
      double meters = metersPerPixel(other.getImage());
      if (meters <= 0.0) {
        return Optional.empty(); // a member without calibration: each one fits on its own
      }
      physical = Math.min(physical, other.getOwnBestFitViewScale() / meters);
    }
    return Optional.of(physical * mine);
  }

  /** The other laid out views of the container showing an image in the same scale group. */
  private List<DefaultView2d<?>> scaleGroupMembers(Object group) {
    ImageViewerPlugin<?> container =
        (ImageViewerPlugin<?>)
            SwingUtilities.getAncestorOfClass(ImageViewerPlugin.class, getJComponent());
    if (container == null) {
      return List.of();
    }
    List<DefaultView2d<?>> members = new ArrayList<>();
    for (ViewCanvas<?> view : container.getImagePanels()) {
      if (view != this
          && view instanceof DefaultView2d<?> other
          && group.equals(other.getActionValue(SCALE_GROUP_CMD))
          && other.getImage() != null
          && other.getWidth() > 0
          && other.getHeight() > 0) {
        members.add(other);
      }
    }
    return members;
  }

  /**
   * The size of a pixel the scale group compares, in meters; 0 when the image is not calibrated.
   * The pixel size of the image here; a modality may prefer a plane every image shares (the
   * detector for projection radiography).
   */
  protected double metersPerPixel(ImageElement image) {
    if (image == null) {
      return 0.0;
    }
    Unit unit = image.getPixelSpacingUnit();
    if (unit == null || Unit.PIXEL.equals(unit)) {
      return 0.0;
    }
    return image.getPixelSize() * unit.getFactorToMeters();
  }

  /** Set while the members of a scale group are zoomed again, so that they do not cascade. */
  private static boolean refreshingScaleGroup;

  /** Zooms again the members of the scale group whose shared fit changed with this view. */
  private void refreshScaleGroup() {
    Object group = actionsInView.get(SCALE_GROUP_CMD);
    if (group == null || refreshingScaleGroup) {
      return;
    }
    refreshingScaleGroup = true;
    try {
      for (DefaultView2d<?> other : scaleGroupMembers(group)) {
        if (other.getActionValue(ActionW.ZOOM.cmd()) instanceof Double zoom
            && zoom <= 0.0
            && MathUtil.isDifferent(Math.abs(zoom), Math.abs(other.getZoomRatioFromType(0.0)))) {
          other.zoom(0.0);
        }
      }
    } finally {
      refreshingScaleGroup = false;
    }
  }

  @Override
  public double getRealWorldViewScale() {
    double viewScale = 0.0;
    E img = getImage();
    if (img != null) {
      Window win = SwingUtilities.getWindowAncestor(this);
      if (win != null) {
        GraphicsConfiguration config = win.getGraphicsConfiguration();
        Monitor monitor = MeasureTool.viewSetting.getMonitor(config.getDevice());
        if (monitor != null) {
          double realFactor = monitor.getRealScaleFactor();
          if (realFactor > 0.0) {
            Unit imgUnit = img.getPixelSpacingUnit();
            if (!Unit.PIXEL.equals(imgUnit)) {
              viewScale = imgUnit.getFactorToMeters() * img.getPixelSize() / realFactor;
              viewScale = -adjustViewScale(viewScale);
            }
          }
        }
      }
    }
    return viewScale;
  }

  public double adjustViewScale(double viewScale) {
    double ratio = viewScale;
    if (ratio < DefaultViewModel.SCALE_MIN) {
      ratio = DefaultViewModel.SCALE_MIN;
    } else if (ratio > DefaultViewModel.SCALE_MAX) {
      ratio = DefaultViewModel.SCALE_MAX;
    }
    return adjustViewScale(eventManager, ratio);
  }

  @Override
  public RenderedImageLayer<E> getImageLayer() {
    return imageLayer;
  }

  @Override
  public MeasurableLayer getMeasurableLayer() {
    return imageLayer;
  }

  @Override
  public LayerAnnotation getInfoLayer() {
    return infoLayer;
  }

  @Override
  public int getTileOffset() {
    return tileOffset;
  }

  @Override
  public void setTileOffset(int tileOffset) {
    this.tileOffset = tileOffset;
  }

  @Override
  public MediaSeries<E> getSeries() {
    return series;
  }

  @Override
  public E getImage() {
    return imageLayer.getSourceImage();
  }

  @Override
  public PlanarImage getSourceImage() {
    E image = getImage();
    return image == null ? null : getPreprocessedImage(image);
  }

  @Override
  public final void center() {
    Point2D offset = justifiedOffset();
    setCenter(offset.getX(), offset.getY());
  }

  /** The model offset of the {@link Justification} of the view; the center without one. */
  private Point2D justifiedOffset() {
    if (!(actionsInView.get(JUSTIFY_CMD) instanceof Justification justify)
        || justify.isCentered()) {
      return new Point2D.Double();
    }
    Rectangle2D area = getViewModel().getModelArea();
    double scale = getViewModel().getViewScale();
    double width = area.getWidth() * scale;
    double height = area.getHeight() * scale;
    if (actionsInView.get(ActionW.ROTATION.cmd()) instanceof Integer degrees && degrees != 0) {
      double radians = Math.toRadians(degrees);
      double cos = Math.abs(Math.cos(radians));
      double sin = Math.abs(Math.sin(radians));
      double w = width * cos + height * sin;
      height = width * sin + height * cos;
      width = w;
    }
    return justify.modelOffset(getWidth(), getHeight(), width, height, scale);
  }

  @Override
  public final void setCenter(Double modelOffsetX, Double modelOffsetY) {
    // Only apply when the panel size is not zero.
    if (getWidth() != 0 && getHeight() != 0) {
      getViewModel().setModelOffset(modelOffsetX, modelOffsetY);
      Optional.ofNullable(panner).ifPresent(Panner::updateImageSize);
      Optional.ofNullable(lens).ifPresent(ZoomWin::updateZoom);
      updateAffineTransform();
    }
  }

  /** Provides panning */
  public final void moveOrigin(double x, double y) {
    setCenter(getViewModel().getModelOffsetX() + x, getViewModel().getModelOffsetY() + y);
  }

  @Override
  public final void moveOrigin(PanPoint point) {
    if (point != null) {
      if (PanPoint.State.CENTER.equals(point.getState())) {
        highlightedPosition.setHighlightedPosition(point.isHighlightedPosition());
        highlightedPosition.setLocation(point);
        Rectangle2D area = getViewModel().getModelArea();
        setCenter(area.getWidth() * 0.5 - point.getX(), area.getHeight() * 0.5 - point.getY());
      } else if (PanPoint.State.RESET.equals(point.getState())) {
        center();
      } else if (PanPoint.State.MOVE.equals(point.getState())) {
        moveOrigin(point.getX(), point.getY());
      } else if (PanPoint.State.DRAGSTART.equals(point.getState())) {
        startedDragPoint.setLocation(
            getViewModel().getModelOffsetX(), getViewModel().getModelOffsetY());
      } else if (PanPoint.State.DRAGGING.equals(point.getState())) {
        setCenter(startedDragPoint.getX() + point.getX(), startedDragPoint.getY() + point.getY());
      }
    }
  }

  @Override
  public Comparator<E> getCurrentSortComparator() {
    SeriesComparator<E> sort = (SeriesComparator<E>) actionsInView.get(ActionW.SORT_STACK.cmd());
    Boolean reverse = (Boolean) actionsInView.get(ActionW.INVERSE_STACK.cmd());
    return (reverse != null && reverse) ? sort.getReversOrderComparator() : sort;
  }

  @Override
  public int getFrameIndex() {
    if (series instanceof Series) {
      return ((Series<E>) series)
          .getImageIndex(
              imageLayer.getSourceImage(),
              (Filter<E>) actionsInView.get(ActionW.FILTERED_SERIES.cmd()),
              getCurrentSortComparator());
    }
    return -1;
  }

  @Override
  public void setActionsInView(String action, Object value) {
    setActionsInView(action, value, false);
  }

  @Override
  public void setActionsInView(String action, Object value, Boolean repaint) {
    if (action != null) {
      actionsInView.put(action, value);
      if (repaint) {
        repaint();
      }
    }
  }

  @Override
  public void setSelected(Boolean selected) {
    setBorder(selected ? focusBorder : viewBorder);
    // Remove the selection of graphics
    graphicManager.setSelectedGraphic(null);
    // Throws to the tool listener the current graphic selection.
    graphicManager.fireGraphicsSelectionChanged(imageLayer);

    if (selected && series != null) {
      AuditLog.LOGGER.info("select:series nb:{}", series.getSeriesNumber());
    }
  }

  @Override
  public Font getLayerFont() {
    Font font = FontItem.DEFAULT_SEMIBOLD.getFont();
    return getLayerFont(getFontMetrics(font), getWidth());
  }

  public static Font getLayerFont(FontMetrics fontMetrics, int width) {
    int minSize = fontMetrics.stringWidth("Cannot read this media!"); // NON-NLS
    if (minSize * 6 > width) {
      double ratio = (minSize * 6.0 - width) / minSize;
      if (ratio < 1) {
        return FontItem.SMALL_SEMIBOLD.getFont();
      } else if (ratio < 2) {
        return FontItem.MINI_SEMIBOLD.getFont();
      } else {
        return FontItem.MICRO_SEMIBOLD.getFont();
      }
    }
    return fontMetrics.getFont();
  }

  /** paint routine */
  @Override
  public void paintComponent(Graphics g) {
    if (g instanceof Graphics2D graphics2D) {
      draw(graphics2D);
    }
  }

  protected void draw(Graphics2D g2d) {
    Stroke oldStroke = g2d.getStroke();
    Paint oldColor = g2d.getPaint();

    g2d.setColor(Color.BLACK);
    g2d.fillRect(0, 0, getWidth(), getHeight());

    // Paint the visible area
    // Set font size for computing shared text areas that need to be repainted in different zoom
    // magnitudes.
    Font defaultFont = getFont();
    g2d.setFont(defaultFont);

    Point2D p = getClipViewCoordinatesOffset();
    g2d.translate(p.getX(), p.getY());
    drawImage(g2d);
    drawLayers(g2d, affineTransform, inverseTransform);
    g2d.translate(-p.getX(), -p.getY());

    drawPointer(g2d, pointerType);
    drawProbe(g2d);
    drawAffineInvariant(g2d);
    if (infoLayer != null) {
      g2d.setFont(getLayerFont());
      infoLayer.paint(g2d);
    }
    drawOnTop(g2d);

    g2d.setFont(defaultFont);
    g2d.setPaint(oldColor);
    g2d.setStroke(oldStroke);
  }

  /**
   * Paints the image under the graphics, with the graphics translated to the clip offset of the
   * view; a view that paints its image otherwise (tiles of a whole slide) overrides it.
   */
  protected void drawImage(Graphics2D g2d) {
    imageLayer.drawImage(g2d);
  }

  /**
   * Paints the image of this view into an off-screen copy of it (a capture); a view that paints its
   * image otherwise (tiles of a whole slide) overrides it with the transform of the copy.
   */
  protected void drawImage(Graphics2D g2d, DefaultView2d<E> export) {
    export.imageLayer.drawImage(g2d);
  }

  /**
   * Waits, off the event dispatch thread, until the pane shows all it should (the tiles of a whole
   * slide), at most that long; nothing for an image.
   */
  public void awaitDisplayed(long millis) {
    // an image is displayed at once
  }

  private void drawAffineInvariant(Graphics2D g2d) {}

  protected void drawOnTop(Graphics2D g2d) {
    drawProgressBar(g2d, progressBar);
  }

  @Override
  public void setProgressBar(JProgressBar bar) {
    this.progressBar = bar;
  }

  @Override
  public JProgressBar getProgressBar() {
    return progressBar;
  }

  public boolean requiredTextAntialiasing() {
    // Prevent to slow down cine
    CineClock<ViewCanvas<E>> clock = eventManager.getCineClock();
    return clock == null || !clock.isPlaying(this);
  }

  private void releaseCine() {
    CineClock<ViewCanvas<E>> clock = eventManager.getCineClock();
    if (clock != null) {
      clock.release(this);
    }
  }

  @Override
  public void drawLayers(
      Graphics2D g2d, AffineTransform transform, AffineTransform inverseTransform) {
    if (LangUtil.nullToTrue((Boolean) actionsInView.get(ActionW.DRAWINGS.cmd()))) {
      Object[] oldRenderingHints =
          GuiUtils.setRenderingHints(g2d, true, false, requiredTextAntialiasing());
      graphicManager.draw(g2d, transform, inverseTransform, null);
      GuiUtils.resetRenderingHints(g2d, oldRenderingHints);
    }
  }

  @Override
  public void zoom(Double viewScale) {
    zoom(viewScale, null);
  }

  /** The animation of the zoom of this view, see {@link #isSmoothZoom()}. */
  public SmoothZoomAnimator getZoomAnimator() {
    return zoomAnimator;
  }

  /** Whether the wheel zooms this view through an animation; off unless a view asks for it. */
  public boolean isSmoothZoom() {
    return false;
  }

  /**
   * The scale an animated relative zoom (wheel, double click) goes to, see {@link
   * SmoothZoomAnimator.Target#snapScale}: {@code to}, unless a view prefers a scale close to it.
   */
  protected double snapViewScale(double from, double to) {
    return to;
  }

  /** Whether the wheel zooms at the cursor, by default as the user setting says. */
  public boolean isZoomAtCursor() {
    return Settings.get(CoreSettings.ZOOM_AT_CURSOR);
  }

  /** The anchor of a wheel zoom: the cursor as an offset from the center, or null. */
  public Point2D wheelAnchor(MouseEvent e) {
    return isZoomAtCursor()
        ? new Point2D.Double(e.getX() - getWidth() / 2.0, e.getY() - getHeight() / 2.0)
        : null;
  }

  /**
   * Zooms around an anchor, see {@link GraphicsPane#zoomAt(double, Point2D)}.
   *
   * @param viewScale the scale, or 0.0 for the scale of the zoom type (best fit, real size)
   * @param anchor the anchor as an offset from the center of the view, in view pixels; null zooms
   *     around the center
   */
  public void zoom(Double viewScale, Point2D anchor) {
    if (!zoomAnimator.isApplying()) {
      zoomAnimator.stop(); // another zoom takes over
    }
    double ratio = getZoomRatioFromType(viewScale);
    actionsInView.put(ActionW.ZOOM.cmd(), ratio);
    if (anchor == null || MathUtil.isEqualToZero(viewScale)) {
      super.zoom(Math.abs(ratio));
    } else {
      zoomAt(Math.abs(ratio), anchor);
    }
    if (MathUtil.isEqualToZero(viewScale)) {
      /*
       * If the view has not been repainted once (the width and the height of the view is 0), it will be done
       * later and the componentResized event will call again the zoom.
       */
      center();
    }
    updateAffineTransform();
    if (panner != null) {
      panner.updateImageSize();
    }
    if (MathUtil.isEqualToZero(viewScale)) {
      refreshScaleGroup();
    }
  }

  /**
   * Brings graphics of the image into view: nothing moves when they are all visible and large
   * enough to be seen; else the view is centered on them, zoomed out when they do not fit and in
   * when they are only a dot.
   */
  public void showGraphics(Collection<? extends Graphic> graphics) {
    Rectangle2D bounds = GraphicsFraming.boundsOf(graphics);
    if (bounds == null) {
      return;
    }
    // A view just opened still has the size it was created with: the layout first, then the resize
    // events it posts, which fit the image to the size of the view
    Window window = SwingUtilities.getWindowAncestor(this);
    if (window != null) {
      window.validate();
    }
    SwingUtilities.invokeLater(() -> showBounds(bounds));
  }

  private void showBounds(Rectangle2D bounds) {
    if (getWidth() == 0 || getHeight() == 0) {
      return;
    }
    Rectangle2D shown = inView(bounds);
    double current = getViewModel().getViewScale();
    double scale =
        GraphicsFraming.scale(
            shown.getWidth(), shown.getHeight(), getWidth(), getHeight(), current);
    if (MathUtil.isDifferent(scale, current)) {
      zoom(scale);
      shown = inView(bounds);
    } else if (shown.getMinX() >= 0
        && shown.getMinY() >= 0
        && shown.getMaxX() <= getWidth()
        && shown.getMaxY() <= getHeight()) {
      return;
    }
    double applied = getViewModel().getViewScale();
    moveOrigin(
        (shown.getCenterX() - getWidth() / 2.0) / applied,
        (shown.getCenterY() - getHeight() / 2.0) / applied);
    if (eventManager.getSelectedViewPane() == this) {
      eventManager.updateComponentsListener(this); // the zoom slider follows
    }
    repaint();
  }

  /** The area of the view an area of the image takes. */
  private Rectangle2D inView(Rectangle2D imageArea) {
    Rectangle2D area = affineTransform.createTransformedShape(imageArea).getBounds2D();
    Point2D p = getClipViewCoordinatesOffset();
    area.setRect(area.getX() + p.getX(), area.getY() + p.getY(), area.getWidth(), area.getHeight());
    return area;
  }

  protected void updateAffineTransform() {
    Optional<ImageOpNode> node = getDisplayOpManager().getNode(AffineTransformOp.OP_NAME);
    super.updateAffineTransform(this, node.orElse(null), imageLayer, 0.0);
  }

  @Override
  public void setDrawingsVisibility(Boolean visible) {
    if (!Objects.equals(actionsInView.get(ActionW.DRAWINGS.cmd()), visible)) {
      actionsInView.put(ActionW.DRAWINGS.cmd(), visible);
      repaint();
    }
  }

  @Override
  public Object getLensActionValue(String action) {
    if (lens == null) {
      return null;
    }
    return lens.getActionValue(action);
  }

  @Override
  public void changeZoomInterpolation(Interpolation interpolation) {
    Optional<Interpolation> val =
        getDisplayOpManager()
            .getParamValue(
                AffineTransformOp.OP_NAME, AffineTransformOp.P_INTERPOLATION, Interpolation.class);
    boolean update = !Objects.equals(val.orElse(null), interpolation);
    if (update) {
      getDisplayOpManager()
          .setParamValue(
              AffineTransformOp.OP_NAME, AffineTransformOp.P_INTERPOLATION, interpolation);
      if (lens != null) {
        lens.getDisplayOpManager()
            .setParamValue(
                AffineTransformOp.OP_NAME, AffineTransformOp.P_INTERPOLATION, interpolation);
        lens.updateZoom();
      }
      imageLayer.updateDisplayOperations();
    }
  }

  @Override
  public OpManager getDisplayOpManager() {
    return imageLayer.getDisplayOpManager();
  }

  @Override
  @SuppressWarnings("unchecked")
  public void showCineFrame(int index) {
    if (series == null) {
      return;
    }
    E img =
        series.getMedia(
            index + Math.max(tileOffset, 0),
            (Filter<E>) actionsInView.get(ActionW.FILTERED_SERIES.cmd()),
            getCurrentSortComparator());
    if (img == null || img == getImage()) {
      return;
    }
    applyImagePreservingZoom(img);

    // The views linked to this one follow, as they follow the scroll of the selected view
    ImageViewerPlugin<E> container = WinUtil.getParentOfClass(this, ImageViewerPlugin.class);
    if (container != null) {
      SynchCineEvent synch = null;
      for (ViewCanvas<E> other : container.getView2ds()) {
        if (other != this
            && other.isScrollLinkedWith(this)
            && other instanceof DefaultView2d<E> v) {
          if (synch == null) {
            synch = new SynchCineEvent(this, img, index);
            if (img.getTagValue(TagW.SlicePosition) instanceof Double location) {
              synch.setLocation(location);
            }
          }
          v.propertyChange(synch);
        }
      }
    }
  }

  @Override
  public boolean isScrollLinkedWith(ViewCanvas<?> other) {
    if (other == null || other == this) {
      return false;
    }
    if (ViewportPane.isTile(this) && ViewportPane.isSameViewportPane(other, this)) {
      return true;
    }
    return other.getActionsInView().get(ActionW.SYNCH_LINK.cmd()) instanceof ViewSynchData issuer
        && actionsInView.get(ActionW.SYNCH_LINK.cmd()) instanceof ViewSynchData self
        && shouldAcceptSyncEvent(other, issuer, self);
  }

  public void propertyChange(SynchCineEvent synch) {
    graphicManager.deleteByLayerType(LayerType.CROSSLINES);

    ViewSynchData issuerSyncData =
        (ViewSynchData) synch.getView().getActionsInView().get(ActionW.SYNCH_LINK.cmd());
    ViewSynchData selfSyncData =
        (ViewSynchData) this.getActionsInView().get(ActionW.SYNCH_LINK.cmd());

    if (ViewportPane.isTile(this)) {
      if (synch.getView() == this || ViewportPane.isSameViewportPane(synch.getView(), this)) {
        // The pane scrolls: whatever links it to other panes, its tiles move together
        showTileImage(synch.getSeriesIndex());
      } else if (shouldAcceptSyncEvent(synch.getView(), issuerSyncData, selfSyncData)) {
        followLinkedView(synch, issuerSyncData, selfSyncData);
      }
      return;
    }

    if (synch.getView() != this
        && !shouldAcceptSyncEvent(synch.getView(), issuerSyncData, selfSyncData)) {
      return;
    }

    E imgElement = resolveImageForSyncEvent(synch, issuerSyncData, selfSyncData);
    if (imgElement == null) {
      // Crosslines were drawn or no image change required
      return;
    }
    applyImagePreservingZoom(imgElement);
  }

  /**
   * Answers, as a tile, the scroll of a view of another pane linked to this one. A view of another
   * orientation draws its crosslines on every tile. A view of the same orientation moves the pane
   * as a whole to its slice location: a tile never follows alone.
   */
  @SuppressWarnings("unchecked")
  private void followLinkedView(SynchCineEvent synch, ViewSynchData issuer, ViewSynchData self) {
    if (synch.getLocation() == null || series == null) {
      return;
    }
    Boolean cutlines = (Boolean) actionsInView.get(ActionW.SYNCH_CROSSLINE.cmd());
    boolean sameOrientation =
        synch.getMedia() instanceof ImageElement
            && eventManager.synchManager.hasSameOrientation(
                series, (MediaSeries<E>) synch.getView().getSeries());
    if (Boolean.TRUE.equals(cutlines) && !sameOrientation) {
      if (LangUtil.nullToTrue((Boolean) actionsInView.get(LayerType.CROSSLINES.name()))) {
        computeCrosslines(synch.getLocation().doubleValue());
      }
      return;
    }
    ViewportPane<?> pane = ViewportPane.getOwner(this);
    if (pane != null && sameOrientation) {
      pane.scrollTilesToLocation(
          synch, applyManualSyncOffset(synch.getLocation().doubleValue(), issuer, self));
    }
  }

  /**
   * Shows the image of a tile for a scroll position of its pane: the image at the offset of the
   * tile from that position, in the series as the tile filters and sorts it. A tile past the end of
   * the series is emptied, so that it never keeps an image the position no longer covers.
   */
  @SuppressWarnings("unchecked")
  private void showTileImage(int scrollIndex) {
    if (series == null) {
      return;
    }
    E img =
        series.getMedia(
            scrollIndex + tileOffset,
            (Filter<E>) actionsInView.get(ActionW.FILTERED_SERIES.cmd()),
            getCurrentSortComparator());
    if (img != null) {
      applyImagePreservingZoom(img);
    } else if (getImage() != null) {
      setImage(null);
    }
  }

  /**
   * Decide whether a sync event from another view must be propagated to this view. Returns {@code
   * true} when one of the three sync rules holds:
   *
   * <ul>
   *   <li>both views have auto-sync ON and share the same {@code FrameOfReferenceUID},
   *   <li>both views have manual-sync ON and the issuer holds a {@link
   *       ViewSynchData.ManualSyncData} entry pointing at this view,
   *   <li>both views are in TILE mode with auto-sync ON.
   * </ul>
   */
  private boolean shouldAcceptSyncEvent(
      ViewCanvas<?> issuerView, ViewSynchData issuer, ViewSynchData self) {
    // Issuer must be synchronized at all
    if (issuer != null && !issuer.isSynchActivated()) {
      return false;
    }
    // This view must be synchronized at all
    if (self != null && !self.isSynchActivated()) {
      return false;
    }
    boolean linked =
        isAutoSyncMatch(issuer, self)
            || isManualSyncMatch(issuer, self)
            || isTileSyncMatch(issuerView, issuer, self);
    if (!linked) {
      return false;
    }
    // Honour the per-view "Scroll Series" checkbox: a scroll/cine event links two views only when
    // both have that action enabled in their sync options (manual sync keeps Scroll forced on).
    return issuer.isActionEnable(ActionW.SCROLL_SERIES.cmd())
        && self.isActionEnable(ActionW.SCROLL_SERIES.cmd());
  }

  private boolean isAutoSyncMatch(ViewSynchData issuer, ViewSynchData self) {
    return issuer != null
        && self != null
        && issuer.isAutoSynchActivated()
        && self.isAutoSynchActivated()
        && issuer.getFrameOfReferenceUID() != null
        && issuer.getFrameOfReferenceUID().equals(self.getFrameOfReferenceUID());
  }

  private boolean isManualSyncMatch(ViewSynchData issuer, ViewSynchData self) {
    return issuer != null
        && self != null
        && issuer.isManualSynchActivated()
        && self.isManualSynchActivated()
        && issuer.getManualSyncDataByPane(this) != null;
  }

  private boolean isTileSyncMatch(
      ViewCanvas<?> issuerView, ViewSynchData issuer, ViewSynchData self) {
    return issuer != null
        && self != null
        && issuer.getMode() == SynchData.Mode.TILE
        && self.getMode() == SynchData.Mode.TILE
        && issuer.isAutoSynchActivated()
        && self.isAutoSynchActivated()
        // TILE synchronization is scoped to a single viewport
        && ViewportPane.isSameViewportPane(issuerView, this);
  }

  /**
   * Resolve which image to display for the given sync event. Returns {@code null} when crosslines
   * were drawn instead of changing the image.
   */
  @SuppressWarnings("unchecked")
  private E resolveImageForSyncEvent(
      SynchCineEvent synch, ViewSynchData issuer, ViewSynchData self) {
    Filter<E> filter = (Filter<E>) actionsInView.get(ActionW.FILTERED_SERIES.cmd());

    // Self-emitted event: use series index or carried media
    if (synch.getView() == this) {
      if (tileOffset != 0) {
        return series.getMedia(
            synch.getSeriesIndex() + tileOffset, filter, getCurrentSortComparator());
      }
      if (synch.getMedia() instanceof ImageElement) {
        return (E) synch.getMedia();
      }
      return getImage();
    }

    // External event with no slice location: fall back to series index
    if (synch.getLocation() == null) {
      AuditLog.LOGGER.info("synch:series nb:{}", series.getSeriesNumber());
      return series.getMedia(
          synch.getSeriesIndex() + tileOffset, filter, getCurrentSortComparator());
    }

    // External event with a slice location: either draw crosslines or pick the nearest image
    Boolean cutlines = (Boolean) actionsInView.get(ActionW.SYNCH_CROSSLINE.cmd());
    boolean sameOrientation =
        synch.getMedia() instanceof ImageElement
            && eventManager.synchManager.hasSameOrientation(
                series, (MediaSeries<E>) synch.getView().getSeries());

    if (Boolean.TRUE.equals(cutlines) && !sameOrientation) {
      if (LangUtil.nullToTrue((Boolean) actionsInView.get(LayerType.CROSSLINES.name()))) {
        computeCrosslines(synch.getLocation().doubleValue());
      }
      return null; // crosslines drawn, no image change
    }

    double location = applyManualSyncOffset(synch.getLocation().doubleValue(), issuer, self);
    AuditLog.LOGGER.info("synch:series nb:{}", series.getSeriesNumber());
    return series.getNearestImage(location, tileOffset, filter, getCurrentSortComparator());
  }

  /**
   * Translate the issuer slice location into this view's coordinate space when both views are
   * manually synchronized: {@code location += target - source}.
   */
  private double applyManualSyncOffset(double location, ViewSynchData issuer, ViewSynchData self) {
    if (self == null
        || issuer == null
        || self.getManualSyncState() != SyncState.ON
        || issuer.getManualSyncState() != SyncState.ON) {
      return location;
    }
    ViewSynchData.ManualSyncData msd = issuer.getManualSyncDataByPane(this);
    return msd == null ? location : location + msd.getTargetLocation() - msd.getSourceLocation();
  }

  /** Set the image while preserving the current zoom mode (best-fit / real-size / current). */
  private void applyImagePreservingZoom(E imgElement) {
    Double zoomFactor = (Double) actionsInView.get(ActionW.ZOOM.cmd());
    if (zoomFactor != null && zoomFactor >= 0.0) {
      Object zoomType = actionsInView.get(ViewCanvas.ZOOM_TYPE_CMD);
      actionsInView.put(ViewCanvas.ZOOM_TYPE_CMD, ZoomType.CURRENT);
      setImage(imgElement);
      actionsInView.put(ViewCanvas.ZOOM_TYPE_CMD, zoomType);
    } else {
      setImage(imgElement);
    }
  }

  @Override
  public void propertyChange(PropertyChangeEvent evt) {
    if (series == null) {
      return;
    }

    PlanarImage dispImage = imageLayer.getDisplayImage();
    OpManager manager = imageLayer.getDisplayOpManager();
    final String command = evt.getPropertyName();
    if (command.equals(ActionW.SYNCH.cmd())) {
      SynchEvent synch = (SynchEvent) evt.getNewValue();
      if (synch instanceof SynchCineEvent cineEvent) {
        propertyChange(cineEvent);
      } else {
        propertyChange(synch);
      }
    } else if (command.equals(ActionW.IMAGE_PIX_PADDING.cmd())) {
      if (manager.setParamValue(WindowOp.OP_NAME, command, evt.getNewValue())) {
        imageLayer.updateDisplayOperations();
      }
    } else if (command.equals(ActionW.PROGRESSION.cmd())) {
      actionsInView.put(command, evt.getNewValue());
      imageLayer.updateDisplayOperations();
    }

    if (Objects.nonNull(lens) && !Objects.equals(dispImage, imageLayer.getDisplayImage())) {
      /*
       * Transmit to the lens the command in case the source image has been freeze (for updating rotation and flip
       * => will keep consistent display)
       */
      lens.setCommandFromParentView(command, evt.getNewValue());
      lens.updateZoom();
    }
  }

  /** The synchronization data of the issuing view, null for a broadcast event without view. */
  private static SynchData getIssuerSynchData(SynchEvent synch) {
    return synch.getView() == null
        ? null
        : (SynchData) synch.getView().getActionsInView().get(ActionW.SYNCH_LINK.cmd());
  }

  /** Whether the view issuing the event is this view or is linked to it, whatever the action. */
  private boolean isLinkedToIssuer(SynchEvent synch) {
    if (synch.getView() == this) {
      return true;
    }
    SynchData issuerSyncData = getIssuerSynchData(synch);
    SynchData synchData = (SynchData) actionsInView.get(ActionW.SYNCH_LINK.cmd());
    // Block synchronization if either view has sync disabled
    if ((synchData != null && !synchData.isSynchActivated())
        || (issuerSyncData != null && !issuerSyncData.isSynchActivated())) {
      return false;
    }
    // TILE synchronization is scoped to a single viewport: block events crossing pane
    // boundaries when either side is in TILE mode (broadcast events with no view still apply)
    boolean tileInvolved =
        (issuerSyncData != null && issuerSyncData.getMode() == SynchData.Mode.TILE)
            || (synchData != null && synchData.getMode() == SynchData.Mode.TILE);
    return !tileInvolved
        || synch.getView() == null
        || ViewportPane.isSameViewportPane(synch.getView(), this);
  }

  /**
   * Whether this view applies an action of a synchronization event. The issuing view always does.
   * Another view does when it is linked to the issuing view and both have the action enabled in
   * their sync options.
   *
   * @param synch the event
   * @param command the command of the action
   * @return true when the action applies to this view
   */
  protected boolean acceptsSynchAction(SynchEvent synch, String command) {
    if (synch.getView() == this) {
      return true;
    }
    SynchData issuerSyncData = getIssuerSynchData(synch);
    SynchData synchData = (SynchData) actionsInView.get(ActionW.SYNCH_LINK.cmd());
    return isLinkedToIssuer(synch)
        && (synchData == null || synchData.isActionEnable(command))
        && (issuerSyncData == null || issuerSyncData.isActionEnable(command));
  }

  private void propertyChange(final SynchEvent synch) {
    if (!isLinkedToIssuer(synch)) {
      return;
    }

    OpManager manager = imageLayer.getDisplayOpManager();

    // Process each synchronized action from the event
    for (Entry<String, Object> entry : synch.getEvents().entrySet()) {
      String command = entry.getKey();
      // A synchronized action links two views only when BOTH have it checked in their per-view
      // sync options. The issuing view always applies the action to itself; for every other view
      // the action is skipped unless the issuer AND this receiving view both enabled it. This
      // keeps each action's sync group restricted to the views that opted into that action
      // (directly or through the "apply to all views" menu), instead of leaking to every view
      // sharing the same FrameOfReferenceUID.
      if (!acceptsSynchAction(synch, command)) {
        continue;
      }
      // Apply the synchronized action based on its type
      if (command.equals(ActionW.WINDOW.cmd()) || command.equals(ActionW.LEVEL.cmd())) {
        // Adjust window (brightness) or level (contrast)
        if (manager.setParamValue(
            WindowOp.OP_NAME, command, ((Number) entry.getValue()).doubleValue())) {
          imageLayer.updateDisplayOperations();
        }
      } else if (command.equals(ActionW.ROTATION.cmd())) {
        // Apply rotation transformation
        Object old = actionsInView.put(ActionW.ROTATION.cmd(), entry.getValue());
        if (!Objects.equals(old, entry.getValue())) {
          updateAffineTransform();
        }
      } else if (command.equals(ActionW.RESET.cmd())) {
        // Reset all settings to defaults
        reset();
      } else if (command.equals(ActionW.ZOOM.cmd())) {
        // Handle zoom with special values for best fit and real world size
        double val = (Double) entry.getValue();
        // Special values: -200.0 => best fit, -100.0 => real world size
        if (MathUtil.isDifferent(val, -200.0) && MathUtil.isDifferent(val, -100.0)) {
          // Standard zoom value, around the pointer when the mouse zooms and cursor zoom is on
          SynchData synchData = (SynchData) actionsInView.get(ActionW.SYNCH_LINK.cmd());
          zoom(
              val, ZoomChangeListener.getAnchor(synch, this, getIssuerSynchData(synch), synchData));
        } else {
          // Apply special zoom type
          Object zoomType = actionsInView.get(ViewCanvas.ZOOM_TYPE_CMD);
          actionsInView.put(
              ViewCanvas.ZOOM_TYPE_CMD,
              MathUtil.isEqual(val, -100.0) ? ZoomType.REAL : ZoomType.BEST_FIT);
          zoom(0.0);
          actionsInView.put(ViewCanvas.ZOOM_TYPE_CMD, zoomType);
        }
      } else if (command.equals(ActionW.LENS_ZOOM.cmd())) {
        // Update zoom level within the magnification lens
        if (lens != null) {
          lens.setActionInView(ActionW.ZOOM.cmd(), entry.getValue());
          lens.updateZoom();
        }
      } else if (command.equals(ActionW.LENS.cmd())) {
        // Toggle lens visibility and initialize if needed
        Boolean showLens = (Boolean) entry.getValue();
        actionsInView.put(command, showLens);
        if (showLens) {
          if (lens == null) {
            lens = new ZoomWin<>(this);
          }
          // Constrain lens size to 1/3 of view dimensions
          int maxWidth = getWidth() / 3;
          int maxHeight = getHeight() / 3;
          lens.setSize(Math.min(lens.getWidth(), maxWidth), Math.min(lens.getHeight(), maxHeight));
          this.add(lens);
          lens.showLens(true);

        } else {
          closeLens();
        }

      } else if (command.equals(ActionW.PAN.cmd())) {
        // Apply image translation (panning)
        Object point = entry.getValue();
        if (point instanceof PanPoint) {
          moveOrigin((PanPoint) entry.getValue());
        }

      } else if (command.equals(ActionW.FLIP.cmd())) {
        // Apply horizontal flip (executed after rotation per DICOM PR standard)
        Object old = actionsInView.put(ActionW.FLIP.cmd(), entry.getValue());
        if (!Objects.equals(old, entry.getValue())) {
          updateAffineTransform();
        }
      } else if (command.equals(ActionW.LUT.cmd())) {
        // Apply lookup table (color mapping)
        if ((this == synch.getView() || acceptsSynchronizedLut(entry.getValue()))
            && manager.setParamValue(
                PseudoColorOp.OP_NAME, PseudoColorOp.P_LUT, entry.getValue())) {
          int bits = WindowOp.outputBitsOf(entry.getValue());
          manager.setParamValue(WindowOp.OP_NAME, WindowOp.P_OUTPUT_BITS, bits);
          manager.setParamValue(
              WindowOp.OP_NAME,
              WindowOp.P_OUTPUT_RANGE,
              WindowOp.outputRangeOf(entry.getValue()).orElse(null));
          manager.setParamValue(PseudoColorOp.OP_NAME, PseudoColorOp.P_INPUT_BITS, bits);
          manager.setParamValue(
              ColorProfileOp.OP_NAME,
              ColorProfileOp.P_MAPPED_COLORS,
              PseudoColorOp.mapsColors(entry.getValue()));
          imageLayer.updateDisplayOperations();
        }
      } else if (command.equals(ActionW.INVERT_LUT.cmd())) {
        // Invert the lookup table colors
        if (manager.setParamValue(WindowOp.OP_NAME, command, entry.getValue())) {
          manager.setParamValue(
              PseudoColorOp.OP_NAME, PseudoColorOp.P_LUT_INVERSE, entry.getValue());
          imageLayer.updateDisplayOperations();
        }
      } else if (command.equals(ActionW.FILTER.cmd())) {
        // Apply image filter (e.g., smoothing, sharpening)
        if (manager.setParamValue(FilterOp.OP_NAME, FilterOp.P_KERNEL_DATA, entry.getValue())) {
          imageLayer.updateDisplayOperations();
        }
      } else if (command.equals(ActionW.SPATIAL_UNIT.cmd())) {
        // Change measurement unit (e.g., mm, pixels)
        actionsInView.put(command, entry.getValue());
        // Update measurement labels for all graphics in this view
        graphicManager.updateLabels(Boolean.TRUE, this);
      }
    }
  }

  protected void computeCrosslines(double location) {}

  @Override
  public void disposeView() {
    zoomAnimator.stop();
    undoSettle.stop();
    graphicUndo.clear();
    disableMouseAndKeyListener();
    removeFocusListener(this);
    ToolTipManager.sharedInstance().unregisterComponent(this);
    imageLayer.removeLayerChangeListener(this);
    Optional.ofNullable(lens).ifPresent(l -> l.showLens(false));
    resetSynchState();
    // the listeners of the event manager are rebuilt for the selected viewer only: when the last
    // viewer closes nothing rebuilds them, and its views would stay listed for good
    eventManager.removePropertyChangeListener(ActionW.SYNCH.cmd(), this);
    if (series != null) {
      setSeries(null);
    }
    super.disposeView();
    // Swing may keep a closed view for a while (the last component under the pointer): what its
    // operations were given, a series among them, must not stay with it
    var manager = imageLayer.getDisplayOpManager();
    manager.clearNodeParams();
    manager.clearNodeIOCache();
  }

  @Override
  public synchronized void disableMouseAndKeyListener() {
    ViewCanvas.super.disableMouseAndKeyListener(this);
    Optional.ofNullable(lens).ifPresent(ZoomWin::disableMouseAndKeyListener);
  }

  @Override
  public synchronized void iniDefaultMouseListener() {
    // focus listener is always on
    this.addMouseListener(focusHandler);
    this.addMouseMotionListener(focusHandler);
    this.addMouseWheelListener(focusHandler);
    this.addMouseListener(segHoverHandler);
    this.addMouseMotionListener(segHoverHandler);
    // All the mouse listeners have just been removed (see disableMouseAndKeyListener), so the
    // tooltip handling of this view must be restored as well.
    ToolTipManager.sharedInstance().registerComponent(this);
  }

  /**
   * Shows the properties of the segmentation region under the pointer. The hit test runs only when
   * the tooltip manager asks for a text (that is, after the hover delay and while the tooltip is
   * displayed), never on every mouse move.
   */
  @Override
  public String getToolTipText(MouseEvent event) {
    String valueTip = focusHandler.getInfoValueTooltip(event.getPoint());
    if (valueTip != null) {
      return valueTip;
    }
    LayerAnnotation<?> infoLayer = getInfoLayer();
    String infoTip =
        infoLayer == null ? null : infoLayer.getTooltipText(event.getX(), event.getY());
    if (infoTip != null) {
      return infoTip;
    }
    SegRegion<?> region = findSegRegionAt(event);
    setHighlightedSegRegion(region);
    return region == null ? null : region.getToolTipHtml();
  }

  /**
   * Hit test restricted to the segmentation graphics: their layer is not selectable, so they are
   * ignored by the regular graphic selection.
   */
  protected SegRegion<?> findSegRegionAt(MouseEvent event) {
    if (!LangUtil.nullToTrue((Boolean) actionsInView.get(ActionW.DRAWINGS.cmd()))) {
      return null;
    }
    Point2D p = getImageCoordinatesFromMouse(event.getX(), event.getY());
    double scale = GeomUtil.extractScalingFactor(affineTransform);
    List<Graphic> graphics = graphicManager.getAllGraphics();
    for (int i = graphics.size() - 1; i >= 0; i--) {
      if (graphics.get(i) instanceof SegGraphic seg && seg.getRegion() != null) {
        double tolerance = Math.max(seg.getLineThickness(), SEG_HOVER_TOLERANCE) / scale;
        if (seg.isOnOutline(p, tolerance)) {
          return seg.getRegion();
        }
      }
    }
    return null;
  }

  /** Highlights all the contours of {@code region} (may be null) and repaints only their bounds. */
  private void setHighlightedSegRegion(SegRegion<?> region) {
    highlightedSegRegion = region;
    Rectangle dirty = null;
    for (Graphic graphic : graphicManager.getAllGraphics()) {
      if (graphic instanceof SegGraphic seg) {
        boolean highlight = region != null && seg.getRegion() == region;
        if (seg.isHighlighted() != highlight) {
          seg.setHighlighted(highlight);
          Rectangle bounds = getSegHighlightBounds(seg);
          if (bounds != null) {
            dirty = dirty == null ? bounds : dirty.union(bounds);
          }
        }
      }
    }
    if (dirty != null) {
      repaint(dirty);
    }
  }

  private Rectangle getSegHighlightBounds(SegGraphic graphic) {
    if (graphic.getShape() == null) {
      return null;
    }
    Rectangle rect = graphic.getTransformedBounds(graphic.getShape(), affineTransform);
    if (rect == null) {
      return null;
    }
    int pad = (int) Math.ceil(SegGraphic.HIGHLIGHT_EXTRA_THICKNESS);
    rect.grow(pad, pad);
    Point2D offset = getClipViewCoordinatesOffset();
    rect.translate((int) offset.getX(), (int) offset.getY());
    return rect;
  }

  /**
   * Keeps the segmentation highlight consistent outside the tooltip lifecycle: the hit test is
   * evaluated on move only while a region is highlighted, and the highlight is dropped as soon as
   * the pointer leaves the view.
   */
  private class SegHoverHandler extends MouseAdapter {
    @Override
    public void mouseExited(MouseEvent e) {
      setHighlightedSegRegion(null);
    }

    @Override
    public void mouseMoved(MouseEvent e) {
      if (highlightedSegRegion != null) {
        setHighlightedSegRegion(findSegRegionAt(e));
      }
    }
  }

  @Override
  public synchronized void iniDefaultKeyListener() {
    this.addKeyListener(this);
  }

  @Override
  public GraphicMouseHandler<E> getGraphicMouseHandler() {
    return graphicMouseHandler;
  }

  @Override
  public void keyTyped(KeyEvent e) {}

  @Override
  public void keyReleased(KeyEvent e) {}

  @Override
  public void keyPressed(KeyEvent e) {
    defaultKeyPressed(eventManager, e);
  }

  @Override
  public int getPointerType() {
    return pointerType;
  }

  @Override
  public void setProbePosition(Point2D imagePoint) {
    if (!Objects.equals(probePosition, imagePoint)) {
      probePosition = imagePoint == null ? null : (Point2D) imagePoint.clone();
      repaint();
    }
  }

  /** Small crosshair, open at its centre so the pixel stays visible, on a dark halo. */
  private void drawProbe(Graphics2D g2d) {
    if (probePosition == null) {
      return;
    }
    Point p = getMouseCoordinatesFromImage(probePosition.getX(), probePosition.getY());
    Object[] oldHints = GuiUtils.setRenderingHints(g2d, true, true, false);
    Path2D cross = new Path2D.Double();
    for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
      cross.moveTo(p.getX() + d[0] * PROBE_GAP, p.getY() + d[1] * PROBE_GAP);
      cross.lineTo(p.getX() + d[0] * PROBE_ARM, p.getY() + d[1] * PROBE_ARM);
    }
    BasicStroke line = new BasicStroke(1.5f);
    GraphicOutline.draw(g2d, cross, line);
    g2d.setPaint(MeasureTool.viewSetting.getLineColor());
    g2d.setStroke(line);
    g2d.draw(cross);
    GuiUtils.resetRenderingHints(g2d, oldHints);
  }

  @Override
  public void setPointerType(int pointerType) {
    this.pointerType = pointerType;
  }

  @Override
  public void addPointerType(int i) {
    this.pointerType |= i;
  }

  @Override
  public void resetPointerType(int i) {
    this.pointerType &= ~i;
  }

  @Override
  public Point2D getHighlightedPosition() {
    return highlightedPosition;
  }

  @Override
  public void focusGained(FocusEvent e) {
    if (!e.isTemporary()) {
      ImageViewerPlugin<E> pane = eventManager.getSelectedView2dContainer();
      if (pane != null) {
        if (pane.isContainingView(this)) {
          pane.setSelectedImagePaneFromFocus(this);
        } else {
          UICore.getInstance()
              .getViewerPlugins()
              .forEach(
                  v -> {
                    if (v instanceof ImageViewerPlugin plugin && plugin.isContainingView(this)) {
                      // the focus reached another viewer (keyboard): it becomes the selection
                      WorkspaceManager manager = GuiUtils.getUICore().getWorkspaceManager();
                      if (manager != null && manager.isShowing(plugin)) {
                        manager.select(plugin);
                      } else {
                        plugin.setSelected(true);
                      }
                      plugin.setSelectedImagePaneFromFocus(this);
                    }
                  });
        }
      }
    }
  }

  @Override
  public void focusLost(FocusEvent e) {}

  @Override
  public List<Action> getExportActions() {
    List<Action> list = new ArrayList<>();
    list.add(
        CaptureAction.SCREENSHOT.action(
            ActionW.EXPORT_VIEW.getTitle(), _ -> ScreenshotDialog.showDialog(this)));
    return list;
  }

  public static AffineTransform getAffineTransform(MouseEvent mouseevent) {
    if (mouseevent != null && mouseevent.getSource() instanceof Image2DViewer<?> viewer) {
      return viewer.getAffineTransform();
    }
    return null;
  }

  @Override
  public void resetZoom() {
    ZoomType type = (ZoomType) actionsInView.get(ZOOM_TYPE_CMD);
    if (!ZoomType.CURRENT.equals(type)) {
      zoom(0.0);
    }
  }

  @Override
  public void resetPan() {
    center();
  }

  @Override
  public void reset() {
    imageLayer.setEnableDispOperations(false);
    ImageViewerPlugin<E> pane = eventManager.getSelectedView2dContainer();
    if (pane != null) {
      pane.resetMaximizedSelectedImagePane(this);
    }
    Object oldUnit = actionsInView.get(ActionW.SPATIAL_UNIT.cmd());
    initActionWState();
    imageLayer.fireOpEvent(
        new ImageOpEvent(ImageOpEvent.OpEvent.RESET_DISPLAY, series, getImage(), null));
    resetZoom();
    // Synch to zoom action
    if (ZoomType.CURRENT.equals(actionsInView.get(ZOOM_TYPE_CMD))) {
      zoom(0.0);
    }
    resetPan();
    imageLayer.setEnableDispOperations(true);
    eventManager.updateComponentsListener(this);
    // When pixel unit is reset
    if (!Objects.equals(oldUnit, actionsInView.get(ActionW.SPATIAL_UNIT.cmd()))) {
      graphicManager.updateLabels(Boolean.TRUE, this);
    }
  }

  @Override
  public List<ViewButton> getViewButtons() {
    return viewButtons;
  }

  /**
   * @deprecated use {@link GraphicEditActions#paste(ViewCanvas, GraphicClipboard.PasteMode,
   *     java.awt.geom.Point2D)}, which pastes where the user is looking and re-anchors on the
   *     target.
   */
  @Deprecated(since = "4.8.0", forRemoval = true)
  protected void copyGraphicsFromClipboard() {
    GraphicEditActions.paste(this, GraphicClipboard.PasteMode.IN_PLACE, null);
  }

  public static Cursor getNewCursor(int type) {
    return new Cursor(type);
  }

  protected void resetSynchState() {
    ViewSynchData synchData = (ViewSynchData) actionsInView.get(ActionW.SYNCH_LINK.cmd());
    if (synchData == null) return;
    SynchData globalSynchData = getGlobalSynchData();
    if (globalSynchData != null && globalSynchData.isAutoSynchActivated()) {
      globalSynchData.setOriginal(true);
      globalSynchData.setAutoSyncState(SyncState.OFF);
    }

    Set<ViewSynchData.ManualSyncData> manualSyncDataSet = synchData.getManualSyncDataSet();

    if (!manualSyncDataSet.isEmpty()) {
      for (ViewSynchData.ManualSyncData msd : new HashSet<>(manualSyncDataSet)) {
        ViewCanvas<?> targetPane = msd.getTargetPane();
        ViewSynchData targetSd =
            (ViewSynchData) targetPane.getActionsInView().get(ActionW.SYNCH_LINK.cmd());
        if (targetSd != null) {
          targetSd.getManualSyncDataSet().removeIf(d -> d.getTargetPane() == this);
          if (targetSd.getManualSyncDataSet().isEmpty()) {
            targetSd.setManualSyncState(SyncState.OFF);
          }
        }
      }
      manualSyncDataSet.clear();
      synchData.setManualSyncState(SyncState.OFF);

      // Also reset the global manual sync state when no peer view remains manually synced.
      // Without this, activateManualSync() would wrongly enter the "join existing group"
      // branch (because globalSynchData.isManualSynchActivated() is still true), find zero
      // live members, and silently do nothing — leaving the button red with no popup.
      if (globalSynchData != null && globalSynchData.isManualSynchActivated()) {
        ImageViewerPlugin<E> container = eventManager.getSelectedView2dContainer();
        if (container != null) {
          boolean anyRemains =
              container.getImagePanels().stream()
                  .filter(v -> v != this) // this view is still in the container during disposeView
                  .anyMatch(
                      v -> {
                        ViewSynchData sd =
                            (ViewSynchData) v.getActionsInView().get(ActionW.SYNCH_LINK.cmd());
                        return sd != null && sd.isManualSynchActivated();
                      });
          if (!anyRemains) {
            globalSynchData.setManualSyncState(SyncState.OFF);
          }
        }
      }
    }
    // Disable auto sync, will be recomputed afterwards if relevant
    synchData.setAutoSyncState(SyncState.OFF);
    synchData.setOriginal(true);
    synchData.setFrameOfReferenceUID(null);
  }

  /**
   * Sets up a manual synchronization link between this view and the given target view. Intended for
   * use when this view replaces another view that was previously manually synchronized, so that the
   * sync relationship is preserved after the replacement.
   */
  public void syncManuallyWith(ViewCanvas<?> target) {
    setupManualSync(this, target);
  }

  /**
   * Get the global SynchData stored at the container level. It returns the original instance and
   * not a copy to apply modifications
   *
   * @return null if synch data is not defined, the instance otherwise
   */
  private SynchData getGlobalSynchData() {
    ComboItemListener<SynchView> synchAction = eventManager.getAction(ActionW.SYNCH).orElse(null);
    return synchAction == null ? null : ((SynchView) synchAction.getSelectedItem()).getSynchData();
  }
}
