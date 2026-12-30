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

import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.KeyListener;
import java.awt.event.MouseWheelEvent;
import java.awt.geom.Point2D;
import java.beans.PropertyChangeListener;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import javax.swing.BoundedRangeModel;
import javax.swing.Icon;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JSeparator;
import javax.swing.SwingUtilities;
import javax.swing.event.SwingPropertyChangeSupport;
import org.weasis.core.Messages;
import org.weasis.core.api.gui.layout.CustomLayouts;
import org.weasis.core.api.gui.layout.MigLayoutModel;
import org.weasis.core.api.gui.util.ActionState;
import org.weasis.core.api.gui.util.ActionW;
import org.weasis.core.api.gui.util.CineClock;
import org.weasis.core.api.gui.util.CinePlayer;
import org.weasis.core.api.gui.util.CineTimeline;
import org.weasis.core.api.gui.util.ComboItemListener;
import org.weasis.core.api.gui.util.DecFormatter;
import org.weasis.core.api.gui.util.Feature;
import org.weasis.core.api.gui.util.Filter;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.gui.util.ShortcutActions;
import org.weasis.core.api.gui.util.ShortcutManager;
import org.weasis.core.api.gui.util.SliderChangeListener;
import org.weasis.core.api.gui.util.SliderCineListener;
import org.weasis.core.api.gui.util.SliderCineListener.TIME;
import org.weasis.core.api.gui.util.ToggleButtonListener;
import org.weasis.core.api.image.util.Unit;
import org.weasis.core.api.media.data.ImageElement;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.Series;
import org.weasis.core.api.service.WProperties;
import org.weasis.core.api.setting.CoreSettings;
import org.weasis.core.api.setting.Settings;
import org.weasis.core.api.util.ResourceUtil;
import org.weasis.core.api.util.ResourceUtil.ActionIcon;
import org.weasis.core.ui.editor.SeriesViewerEvent;
import org.weasis.core.ui.editor.SeriesViewerEvent.EVENT;
import org.weasis.core.ui.editor.SeriesViewerListener;
import org.weasis.core.ui.editor.UiProfiles;
import org.weasis.core.ui.editor.image.SynchData.SyncState;
import org.weasis.core.ui.editor.image.dockable.MeasureTool;
import org.weasis.core.ui.event.ViewerEventBridge;
import org.weasis.core.ui.launcher.Launcher;
import org.weasis.core.ui.model.graphic.Graphic;
import org.weasis.core.ui.model.graphic.GraphicRegistry;
import org.weasis.core.ui.model.graphic.ToolCategory;
import org.weasis.core.ui.model.graphic.profile.MeasurementProfileRegistry;
import org.weasis.core.ui.model.graphic.profile.MeasurementProfiles;
import org.weasis.core.ui.model.utils.bean.PanPoint;
import org.weasis.core.ui.model.utils.imp.DefaultViewModel;
import org.weasis.core.ui.pref.ZoomSetting;
import org.weasis.core.ui.util.ColorLayerUI;
import org.weasis.core.ui.util.PrintDialog;

public abstract class ImageViewerEventManager<E extends ImageElement> implements KeyListener {
  public static final int WINDOW_SMALLEST = 0;
  public static final int WINDOW_LARGEST = 4096;
  public static final int WINDOW_DEFAULT = 700;
  public static final int LEVEL_SMALLEST = 0;
  public static final int LEVEL_LARGEST = 4096;
  public static final int LEVEL_DEFAULT = 300;

  protected final ArrayList<SeriesViewerListener> seriesViewerListeners = new ArrayList<>();
  protected final MouseActions mouseActions = new MouseActions(null);
  private final HeldMouseAction heldAction =
      new HeldMouseAction(
          mouseActions::getLeft,
          mouseActions::getFormerLeft,
          this::changeLeftMouseAction,
          this::restoreLeftMouseActions,
          this::isDrawing);
  protected final ZoomSetting zoomSetting = new ZoomSetting();
  protected final WProperties options = new WProperties();
  // Manages all PropertyChangeListeners in EDT
  protected final SwingPropertyChangeSupport propertySupport = new SwingPropertyChangeSupport(this);
  protected final HashMap<Feature<? extends ActionState>, ActionState> actions = new HashMap<>();
  protected final SynchManager<E> synchManager;
  private final ShortcutActions commonShortcuts = buildCommonShortcuts();
  private final ShortcutActions viewShortcuts = buildViewShortcuts();

  protected volatile boolean enabledAction = true;
  protected ImageViewerPlugin<E> selectedView2dContainer;

  /** The viewer that keeps the lead of the linked scrolling for a while, see {@link #leadFrom}. */
  private ViewerPlugin<?> leadingViewer;

  private long leadingUntil;

  private static final ExecutorService CINE_LOADER =
      Executors.newFixedThreadPool(
          2,
          r -> {
            Thread thread = new Thread(r, "Cine image loader"); // NON-NLS
            thread.setDaemon(true);
            return thread;
          });

  private final CineClock<ViewCanvas<E>> cineClock = new CineClock<>(new CineDriver());
  // The frames a loop waits for, decoded off the event dispatch thread
  private final Map<ImageElement, Future<?>> cineLoads = new HashMap<>();
  private double cineFallbackRate = CineTimeline.DEFAULT_RATE;

  protected ImageViewerEventManager() {
    super();
    this.synchManager = createSynchManager();
    cineClock.setDefaultFactor(Settings.get(CoreSettings.CINE_DEFAULT_FACTOR));
    cineClock.setDefaultEveryFrame(Settings.get(CoreSettings.CINE_EVERY_FRAME));
    Settings.addListener(
        CoreSettings.CINE_DEFAULT_FACTOR,
        v -> GuiExecutor.execute(() -> cineClock.setDefaultFactor(v)));
    Settings.addListener(
        CoreSettings.CINE_EVERY_FRAME,
        v -> GuiExecutor.execute(() -> cineClock.setDefaultEveryFrame(v)));
  }

  public void setAction(ActionState action) {
    actions.put(action.getActionW(), action);
    if (action instanceof SliderCineListener cine
        && ActionW.SCROLL_SERIES.equals(action.getActionW())) {
      cineFallbackRate = cine.getSpeed();
      cine.setCineControl(new SelectedViewCine());
    }
  }

  /** The clock of the cine loops of this viewer: one player per view. */
  public CineClock<ViewCanvas<E>> getCineClock() {
    return cineClock;
  }

  /** The rate of a loop whose object gives none, in frames per second. */
  public double getCineFallbackRate() {
    return cineFallbackRate;
  }

  public void setCineFallbackRate(double rate) {
    if (CineTimeline.isValidRate(rate)) {
      this.cineFallbackRate = rate;
    }
  }

  /**
   * The timing of the loop a view can play: the frames of its series at the rate of its object. The
   * default is the fallback rate over all the images.
   *
   * @return the timing, or null when the view shows no series
   */
  protected CineTimeline cineTimeline(ViewCanvas<E> view) {
    int count = cineFrameCount(view);
    return count < 1 ? null : CineTimeline.constant(count, cineFallbackRate);
  }

  /** The number of positions a view scrolls through, 0 when it shows nothing. */
  @SuppressWarnings("unchecked")
  public int cineFrameCount(ViewCanvas<E> view) {
    if (view == null) {
      return 0;
    }
    if (view == getSelectedViewPane()) {
      return getAction(ActionW.SCROLL_SERIES)
          .filter(SliderCineListener::isActionEnabled)
          .map(a -> a.getSliderMax() - a.getSliderMin() + 1)
          .orElse(0);
    }
    if (ViewportPane.isTile(view) && ViewportPane.getOwner(view) instanceof ViewportPane<?> pane) {
      return pane.getTileScrollCount();
    }
    MediaSeries<E> series = view.getSeries();
    return series == null
        ? 0
        : series.size((Filter<E>) view.getActionValue(ActionW.FILTERED_SERIES.cmd()));
  }

  /**
   * Puts the cine controls in the state of the view that becomes selected: the play buttons, the
   * speed and the sweep are the ones of its player. Nothing stops: the loops of the other views go
   * on, except the ones that can only play as the selected view.
   */
  protected void bindCine(ViewCanvas<E> view) {
    for (ViewCanvas<E> playing : cineClock.playingViews()) {
      if (playing != view && !playing.playsUnselected()) {
        cineClock.stop(playing);
      }
    }
    // In a group of linked views the selected one plays and the others follow it
    cineClock.selected(view);
    CinePlayer player = cineClock.player(view);
    if (player != null && !player.isRunning()) {
      cineClock.refresh(view);
      player = cineClock.existingPlayer(view);
    }
    CinePlayer p = player;
    getAction(ActionW.SCROLL_SERIES)
        .ifPresent(
            a -> {
              if (p != null) {
                a.showSpeed(p.getRate());
              }
              a.updateCineState();
            });
    getAction(ActionW.CINE_SWEEP)
        .ifPresent(a -> a.setSelectedWithoutTriggerAction(p != null && p.getTimeline().isSweep()));
  }

  /**
   * Whether what a view shows plays by itself when it is opened, outside a hanging protocol that
   * decides it. Nothing does by default.
   */
  public boolean startsCineByDefault(ViewCanvas<E> view) {
    return false;
  }

  /** Starts the loop of a view whose content plays by itself when opened. */
  public void autoStartCine(ViewCanvas<E> view) {
    if (view != null
        && (view == getSelectedViewPane() || view.playsUnselected())
        && startsCineByDefault(view)) {
      cineClock.start(view);
    }
  }

  /** The views of a viewer that can play now: more than one frame, and free to play unselected. */
  public List<ViewCanvas<E>> cineViews(ImageViewerPlugin<E> container) {
    List<ViewCanvas<E>> views = new ArrayList<>();
    if (container != null) {
      ViewCanvas<E> selected = getSelectedViewPane();
      for (ViewCanvas<E> view : container.getView2ds()) {
        if ((view == selected || view.playsUnselected()) && cineFrameCount(view) > 1) {
          views.add(view);
        }
      }
    }
    return views;
  }

  /** Whether a view of the viewer plays. */
  public boolean isAnyCinePlaying(ImageViewerPlugin<E> container) {
    if (container != null) {
      for (ViewCanvas<E> view : container.getView2ds()) {
        if (cineClock.isPlaying(view)) {
          return true;
        }
      }
    }
    return false;
  }

  /** Starts every view of the viewer that holds more than one frame. */
  public void playAllCine(ImageViewerPlugin<E> container) {
    cineClock.startAll(cineViews(container));
  }

  /** Pauses every view of the viewer on its frame. */
  public void stopAllCine(ImageViewerPlugin<E> container) {
    if (container != null) {
      cineClock.stopAll(container.getView2ds());
    }
  }

  /** All the views of the selected viewer stop when one plays, else they all start. */
  public void toggleAllCine() {
    ImageViewerPlugin<E> container = getSelectedView2dContainer();
    if (isAnyCinePlaying(container)) {
      stopAllCine(container);
    } else {
      playAllCine(container);
    }
  }

  /** Puts the cine controls in the state of the player of the selected view, after a change. */
  public void refreshCineControls() {
    ViewCanvas<E> view = getSelectedViewPane();
    if (view != null) {
      bindCine(view);
    }
  }

  /** The cine controls of the viewer act on the selected view. */
  private final class SelectedViewCine implements SliderCineListener.CineControl {

    @Override
    public void start() {
      cineClock.start(getSelectedViewPane());
    }

    @Override
    public void stop() {
      cineClock.stop(getSelectedViewPane());
    }

    @Override
    public boolean isPlaying() {
      return cineClock.isPlaying(getSelectedViewPane());
    }

    @Override
    public double reachedRate() {
      CinePlayer player = cineClock.existingPlayer(cineClock.playingView(getSelectedViewPane()));
      return player == null ? 0 : player.getReachedRate();
    }

    @Override
    public void speedChanged(double speed) {
      ViewCanvas<E> view = getSelectedViewPane();
      ViewCanvas<E> playing = cineClock.playingView(view);
      ViewCanvas<E> target = playing == null ? view : playing;
      CinePlayer player = cineClock.player(target);
      if (player != null) {
        cineClock.setFactor(target, speed / player.getTimeline().rate());
      }
    }

    @Override
    public void sweepChanged(boolean sweep) {
      ViewCanvas<E> view = getSelectedViewPane();
      ViewCanvas<E> playing = cineClock.playingView(view);
      CinePlayer player = cineClock.player(playing == null ? view : playing);
      if (player != null) {
        player.setUserSweep(sweep, cineClock.now());
      }
    }

    @Override
    public void stepped() {
      if (!cinePausesOnScroll(getSelectedViewPane())) {
        return;
      }
      cineClock.stop(getSelectedViewPane());
    }
  }

  /** Gives the clock the frames of the views: the slider for the selected one, the view else. */
  /**
   * Makes the loop of a view play through another axis of its series, for the viewers whose series
   * have one besides their images (the phases of a dynamic series).
   *
   * @param axis {@code time} or {@code space}
   */
  public void setCineAxis(ViewCanvas<E> view, String axis) {
    // one axis by default
  }

  /** The position of a view in what its loop plays, from 0; −1 when it shows nothing. */
  protected int cinePosition(ViewCanvas<E> view) {
    if (view == getSelectedViewPane()) {
      return getAction(ActionW.SCROLL_SERIES).map(a -> a.getSliderValue() - 1).orElse(-1);
    }
    if (ViewportPane.isTile(view) && ViewportPane.getOwner(view) instanceof ViewportPane<?> pane) {
      return pane.getTileScrollIndex();
    }
    return view.getFrameIndex(); // NOSONAR never called without a view
  }

  /** Shows a position of what the loop of a view plays, from 0. */
  protected void showCinePosition(ViewCanvas<E> view, int position) {
    if (view == getSelectedViewPane()) {
      getAction(ActionW.SCROLL_SERIES).ifPresent(a -> a.setSliderValueFromPlayer(position + 1));
    } else if (ViewportPane.isTile(view)
        && ViewportPane.getOwner(view) instanceof ViewportPane<?> pane) {
      pane.scrollTilesTo(position);
    } else {
      view.showCineFrame(position); // NOSONAR never called without a view
    }
  }

  /** The image a view shows at a position of its loop, null when there is none to get ready. */
  @SuppressWarnings("unchecked")
  protected E cineImage(ViewCanvas<E> view, int position) {
    if (!(view.getSeries() instanceof Series<E> series)) {
      return null;
    }
    return series.getMedia(
        position,
        (Filter<E>) view.getActionValue(ActionW.FILTERED_SERIES.cmd()),
        view.getCurrentSortComparator());
  }

  /**
   * Whether a scroll by hand pauses the loop of the selected view. False when the loop plays
   * another axis than the one the reader scrolls.
   */
  protected boolean cinePausesOnScroll(ViewCanvas<E> view) {
    return true;
  }

  private final class CineDriver implements CineClock.Driver<ViewCanvas<E>> {

    @Override
    public CineTimeline timeline(ViewCanvas<E> view) {
      return cineTimeline(view);
    }

    @Override
    public int frameCount(ViewCanvas<E> view) {
      return cineFrameCount(view);
    }

    @Override
    public int frame(ViewCanvas<E> view) {
      return cinePosition(view);
    }

    @Override
    public boolean isShowing(ViewCanvas<E> view) {
      return view.getJComponent().isShowing();
    }

    @Override
    public boolean prepare(ViewCanvas<E> view, int frame) {
      if (!view.playsUnselected()) {
        return true;
      }
      E image = cineImage(view, frame);
      if (image == null) {
        return true;
      }
      Future<?> load = cineLoads.get(image);
      if (load != null) {
        if (load.isDone()) {
          // Shown whatever the result: an image that cannot be read does not block the loop
          cineLoads.remove(image);
          return true;
        }
        return false;
      }
      if (image.isImageInCache() || !image.isReadable()) {
        return true;
      }
      cineLoads.put(image, CINE_LOADER.submit(() -> image.getImage()));
      return false;
    }

    @Override
    public void show(ViewCanvas<E> view, int frame) {
      showCinePosition(view, frame);
    }

    @Override
    public boolean isSelected(ViewCanvas<E> view) {
      return view == getSelectedViewPane();
    }

    @Override
    public boolean isLinked(ViewCanvas<E> view, ViewCanvas<E> other) {
      return other.isScrollLinkedWith(view);
    }

    @Override
    public void playStateChanged(ViewCanvas<E> view) {
      if (!cineClock.isAnyPlaying()) {
        cineLoads.clear();
      }
      getAction(ActionW.SCROLL_SERIES).ifPresent(SliderCineListener::updateCineState);
      view.getJComponent().repaint();
      cineStateChanged(view);
      for (Runnable listener : cineStateListeners) {
        listener.run();
      }
    }
  }

  /** Tells a control when a view starts or stops playing; called on the event thread. */
  public void addCineStateListener(Runnable listener) {
    cineStateListeners.add(listener);
  }

  private final List<Runnable> cineStateListeners =
      new java.util.concurrent.CopyOnWriteArrayList<>();

  /** Called when a view started or stopped playing. */
  protected void cineStateChanged(ViewCanvas<E> view) {}

  public void removeAction(Feature<?> action) {
    actions.remove(action);
  }

  /**
   * Factory method to create the appropriate SynchManager for this event manager. Subclasses can
   * override this to provide specialized synchronization behavior.
   */
  protected SynchManager<E> createSynchManager() {
    return new DefaultSynchManager<>(this);
  }

  protected SliderCineListener getMoveTroughSliceAction(
      double speed, final TIME time, double mouseSensitivity) {
    return new SliderCineListener(ActionW.SCROLL_SERIES, 1, 2, 1, speed, time, mouseSensitivity) {

      @Override
      public void stateChanged(BoundedRangeModel model) {

        ViewCanvas<ImageElement> view2d = null;
        Series<ImageElement> series = null;
        SynchCineEvent mediaEvent = null;
        ImageElement image = null;

        if (selectedView2dContainer != null) {
          view2d = (ViewCanvas<ImageElement>) selectedView2dContainer.getSelectedViewCanvas();
        }

        if (view2d != null && view2d.getSeries() instanceof Series) {
          series = (Series<ImageElement>) view2d.getSeries();
          if (series != null) {
            // Model contains display value, value-1 is the index value of a sequence
            int index = model.getValue() - 1;
            image =
                series.getMedia(
                    index,
                    (Filter<ImageElement>) view2d.getActionValue(ActionW.FILTERED_SERIES.cmd()),
                    view2d.getCurrentSortComparator());
            mediaEvent = new SynchCineEvent(view2d, image, index);
            // Ensure to load image before calling the default preset (requires pixel min and max)
            if (image != null && !image.isImageAvailable()) {
              image.getImage();
            }
          }
        }

        // Always sent: the issuing view shows the image, the other views apply their own synch
        // rules (a viewer without synch link, like the default viewer, has only the issuer).
        firePropertyChange(ActionW.SYNCH.cmd(), null, mediaEvent);
        if (image != null) {
          fireSeriesViewerListeners(
              new SeriesViewerEvent(selectedView2dContainer, series, image, EVENT.SELECT));
        }
      }

      @Override
      public void mouseWheelMoved(MouseWheelEvent e) {
        setSliderValue(getSliderValue() + e.getWheelRotation());
      }
    };
  }

  protected ToggleButtonListener newLoopSweepAction() {
    return new ToggleButtonListener(ActionW.CINE_SWEEP, false) {

      @Override
      public void actionPerformed(boolean selected) {
        getAction(ActionW.SCROLL_SERIES).ifPresent(a -> a.setSweeping(selected));
      }
    };
  }

  protected SliderChangeListener newWindowAction() {

    SliderChangeListener action =
        new SliderChangeListener(
            ActionW.WINDOW, WINDOW_SMALLEST, WINDOW_LARGEST, WINDOW_DEFAULT, true, 1.25) {

          @Override
          public void stateChanged(BoundedRangeModel model) {
            firePropertyChange(
                ActionW.SYNCH.cmd(),
                null,
                new SynchEvent(getSelectedViewPane(), getActionW().cmd(), getRealValue()));
            if (selectedView2dContainer != null) {
              fireSeriesViewerListeners(
                  new SeriesViewerEvent(selectedView2dContainer, null, null, EVENT.WIN_LEVEL));
            }
          }

          @Override
          public String getValueToDisplay() {
            return DecFormatter.windowLevel(getRealValue());
          }
        };
    action.setExactValueKept(true);
    return action;
  }

  protected SliderChangeListener newLevelAction() {
    SliderChangeListener action =
        new SliderChangeListener(
            ActionW.LEVEL, LEVEL_SMALLEST, LEVEL_LARGEST, LEVEL_DEFAULT, true, 1.25) {

          @Override
          public void stateChanged(BoundedRangeModel model) {
            firePropertyChange(
                ActionW.SYNCH.cmd(),
                null,
                new SynchEvent(getSelectedViewPane(), getActionW().cmd(), getRealValue()));
            if (selectedView2dContainer != null) {
              fireSeriesViewerListeners(
                  new SeriesViewerEvent(selectedView2dContainer, null, null, EVENT.WIN_LEVEL));
            }
          }

          @Override
          public String getValueToDisplay() {
            return DecFormatter.windowLevel(getRealValue());
          }
        };
    action.setExactValueKept(true);
    return action;
  }

  protected SliderChangeListener newRotateAction() {
    return new SliderChangeListener(ActionW.ROTATION, 0, 360, 0, true, 0.25) {

      @Override
      public void stateChanged(BoundedRangeModel model) {
        firePropertyChange(
            ActionW.SYNCH.cmd(),
            null,
            new SynchEvent(getSelectedViewPane(), getActionW().cmd(), model.getValue()));
      }

      @Override
      public String getValueToDisplay() {
        return getSliderValue() + " °";
      }
    };
  }

  protected SliderChangeListener newZoomAction() {

    return new ZoomChangeListener(
        ActionW.ZOOM, DefaultViewModel.SCALE_MIN, DefaultViewModel.SCALE_MAX, 1.0, true, 0.3, 300) {

      @Override
      public void stateChanged(BoundedRangeModel model) {
        firePropertyChange(
            ActionW.SYNCH.cmd(),
            null,
            withAnchor(
                new SynchEvent(
                    getSelectedViewPane(), getActionW().cmd(), toModelValue(model.getValue()))));
      }

      @Override
      public String getValueToDisplay() {
        return DecFormatter.percentTwoDecimal(getRealValue());
      }

      // A view that asks for it zooms through an animation, at the cursor when it says so
      @Override
      protected void wheel(MouseWheelEvent e) {
        if (e.getSource() instanceof DefaultView2d<?> view && view.isSmoothZoom()) {
          view.getZoomAnimator().wheel(e, view.wheelAnchor(e));
        } else {
          super.wheel(e);
        }
      }

      @Override
      public int toSliderValue(double viewScale) {
        double v = Math.log(viewScale) / Math.log(DefaultViewModel.SCALE_MAX) * getSliderMax();
        return (int) Math.round(v);
      }

      @Override
      public double toModelValue(int sliderValue) {
        double v = sliderValue / (double) getSliderMax();
        double viewScale = Math.exp(v * Math.log(DefaultViewModel.SCALE_MAX));
        return roundAndCropViewScale(
            viewScale, DefaultViewModel.SCALE_MIN, DefaultViewModel.SCALE_MAX);
      }
    };
  }

  protected PannerListener newPanAction() {
    return new PannerListener(ActionW.PAN, null) {

      @Override
      public void pointChanged(Point2D point) {
        firePropertyChange(
            ActionW.SYNCH.cmd(),
            null,
            new SynchEvent(getSelectedViewPane(), getActionW().cmd(), point));
      }
    };
  }

  protected CrosshairListener newCrosshairAction() {
    return new CrosshairListener(ActionW.CROSSHAIR, null) {

      @Override
      public void pointChanged(PanPoint point) {
        firePropertyChange(
            ActionW.SYNCH.cmd(),
            null,
            new SynchEvent(getSelectedViewPane(), getActionW().cmd(), point));
      }
    };
  }

  protected ToggleButtonListener newFlipAction() {
    return new ToggleButtonListener(ActionW.FLIP, false) {

      @Override
      public void actionPerformed(boolean selected) {
        firePropertyChange(
            ActionW.SYNCH.cmd(),
            null,
            new SynchEvent(getSelectedViewPane(), action.cmd(), selected));
      }
    };
  }

  protected ToggleButtonListener newInverseLutAction() {
    return new ToggleButtonListener(ActionW.INVERT_LUT, false) {

      @Override
      public void actionPerformed(boolean selected) {
        firePropertyChange(
            ActionW.SYNCH.cmd(),
            null,
            new SynchEvent(getSelectedViewPane(), action.cmd(), selected));
        if (selectedView2dContainer != null) {
          fireSeriesViewerListeners(
              new SeriesViewerEvent(selectedView2dContainer, null, null, EVENT.LUT));
        }
      }
    };
  }

  protected ToggleButtonListener newLensAction() {
    return new ToggleButtonListener(ActionW.LENS, false) {

      @Override
      public void actionPerformed(boolean selected) {
        firePropertyChange(
            ActionW.SYNCH.cmd(),
            null,
            new SynchEvent(getSelectedViewPane(), action.cmd(), selected));
      }
    };
  }

  protected SliderChangeListener newLensZoomAction() {
    return new SliderChangeListener(
        ActionW.LENS_ZOOM,
        DefaultViewModel.SCALE_MIN,
        DefaultViewModel.SCALE_MAX,
        2.0,
        true,
        0.3,
        300) {

      @Override
      public void stateChanged(BoundedRangeModel model) {
        firePropertyChange(
            ActionW.SYNCH.cmd(),
            null,
            new SynchEvent(
                getSelectedViewPane(), getActionW().cmd(), toModelValue(model.getValue())));
      }

      @Override
      public String getValueToDisplay() {
        return DecFormatter.percentTwoDecimal(getRealValue());
      }

      @Override
      public int toSliderValue(double viewScale) {
        double v = Math.log(viewScale) / Math.log(DefaultViewModel.SCALE_MAX) * getSliderMax();
        return (int) Math.round(v);
      }

      @Override
      public double toModelValue(int sliderValue) {
        double v = sliderValue / (double) getSliderMax();
        double viewScale = Math.exp(v * Math.log(DefaultViewModel.SCALE_MAX));
        return roundAndCropViewScale(
            viewScale, DefaultViewModel.SCALE_MIN, DefaultViewModel.SCALE_MAX);
      }
    };
  }

  protected ComboItemListener<MigLayoutModel> newLayoutAction(MigLayoutModel[] layouts) {
    return new ComboItemListener<>(
        ActionW.LAYOUT, Optional.ofNullable(layouts).orElseGet(() -> new MigLayoutModel[0])) {

      @Override
      public void itemStateChanged(Object object) {
        if (selectedView2dContainer != null && object instanceof MigLayoutModel layoutModel) {
          // change layout
          clearAllPropertyChangeListeners();
          ViewCanvas<E> view = selectedView2dContainer.getSelectedViewCanvas();
          selectedView2dContainer.setLayoutModel(layoutModel);
          if (!selectedView2dContainer.isContainingView(view)) {
            view = selectedView2dContainer.getSelectedViewCanvas();
          }
          selectedView2dContainer.setSelectedImagePane(view);
          getAction(ActionW.SYNCH)
              .ifPresent(
                  s -> selectedView2dContainer.setSynchView((SynchView) s.getSelectedItem()));
        }
      }
    };
  }

  protected ComboItemListener<SynchView> newSynchAction(SynchView defaultSynchView) {
    return new ComboItemListener<>(ActionW.SYNCH, new SynchView[] {defaultSynchView}) {

      @Override
      public void itemStateChanged(Object object) {
        if (object instanceof SynchView synchView && selectedView2dContainer != null) {
          selectedView2dContainer.setSynchView(synchView);
        }
      }
    };
  }

  protected ToggleButtonListener newSynchModeAction() {
    return new ToggleButtonListener(ActionW.SYNCH_MODE, false) {
      @Override
      public void actionPerformed(boolean selected) {
        getAction(ActionW.SYNCH)
            .ifPresent(
                a -> {
                  if (a.getSelectedItem() instanceof SynchView sel) {
                    // If selected is false, deactivate manual sync, if selected is true, manual
                    // sync is deactivated as well since it must be set from the view
                    sel.getSynchData().setManualSyncState(SyncState.OFF);
                    sel.getSynchData().setAutoSyncState(SyncState.OFF);
                    sel.getSynchData().setOriginal(selected);
                    refreshAllContainers(sel);
                  }
                });
      }
    };
  }

  /**
   * Gives one viewer the lead of the linked scrolling for a while. A viewer that becomes the
   * selected one tells its position again and the other visible viewers of the patient follow it; a
   * window opened or selected by a hanging gains the focus a moment later and would then move the
   * viewer the reading starts in. Until the delay ends only {@code viewer} tells its position when
   * the selection changes; a scroll by the user is never held back.
   *
   * @param viewer the viewer that leads, null to end the hold
   * @param millis how long the others are kept from leading
   */
  public void leadFrom(ViewerPlugin<?> viewer, int millis) {
    leadingViewer = viewer;
    leadingUntil = viewer == null ? 0 : System.currentTimeMillis() + millis;
  }

  /** Whether a viewer may tell its position to the linked ones when it becomes the selected one. */
  public boolean mayLead(ViewerPlugin<?> viewer) {
    if (leadingViewer == null || viewer == leadingViewer) {
      return true;
    }
    if (System.currentTimeMillis() > leadingUntil) {
      leadingViewer = null;
      return true;
    }
    return false;
  }

  /**
   * Re-register property change listeners and refresh per-view sync button state across every open
   * container served by this event manager — needed because the SYNCH toggle is global state but
   * each container's views must be re-wired and repainted, not just the selected container's.
   */
  private void refreshAllContainers(SynchView sel) {
    clearAllPropertyChangeListeners();
    ImageViewerPlugin<E> selectedContainer = getSelectedView2dContainer();
    if (selectedContainer != null) {
      synchManager.updateAllListeners(selectedContainer, sel);
      restoreTiledPaneSynch(selectedContainer);
    }
    List<ViewerPlugin<?>> plugins = GuiUtils.getUICore().getViewerPlugins();
    synchronized (plugins) {
      for (ViewerPlugin<?> p : plugins) {
        if (p instanceof ImageViewerPlugin<?> ivp
            && ivp != selectedContainer
            && ivp.getEventManager() == this) {
          @SuppressWarnings("unchecked")
          ImageViewerPlugin<E> typed = (ImageViewerPlugin<E>) ivp;
          synchManager.updateAllListeners(typed, sel);
          restoreTiledPaneSynch(typed);
        }
      }
    }
  }

  protected ToggleButtonListener newInverseStackAction() {
    return new ToggleButtonListener(ActionW.INVERSE_STACK, false) {

      @Override
      public void actionPerformed(boolean selected) {
        firePropertyChange(
            ActionW.SYNCH.cmd(),
            null,
            new SynchEvent(getSelectedViewPane(), action.cmd(), selected));
        realignTiledPanes();
      }
    };
  }

  /**
   * Lays out again the tiles of every TILED pane of the selected container, after an action changed
   * the order of the series: a tile keeps its image as a stack view does, so the tiles would no
   * longer be consecutive.
   */
  protected void realignTiledPanes() {
    ImageViewerPlugin<E> container = getSelectedView2dContainer();
    if (container != null) {
      for (ViewportPane<E> pane : container.getViewportPanes()) {
        pane.realignTiles();
      }
    }
  }

  /** Measurement palette fed by the {@link GraphicRegistry} and refreshed when it changes. */
  protected ComboItemListener<Graphic> newMeasurementAction() {
    return newToolAction(ActionW.DRAW_MEASURE, ToolCategory.MEASURE);
  }

  /** Drawing palette fed by the {@link GraphicRegistry} and refreshed when it changes. */
  protected ComboItemListener<Graphic> newDrawAction() {
    return newToolAction(ActionW.DRAW_GRAPHICS, ToolCategory.DRAW);
  }

  private static ComboItemListener<Graphic> newToolAction(
      Feature<ComboItemListener<Graphic>> action, ToolCategory category) {
    ComboItemListener<Graphic> listener =
        new ComboItemListener<>(
            action, MeasurementProfiles.activeTools(category).toArray(new Graphic[0])) {
          @Override
          public void itemStateChanged(Object object) {
            // Do nothing
          }
        };
    Runnable refresh =
        () ->
            GuiExecutor.execute(
                () ->
                    listener.setDataListWithoutTriggerAction(
                        MeasurementProfiles.activeTools(category).toArray(new Graphic[0])));
    GraphicRegistry.getInstance().addListener(refresh);
    MeasurementProfileRegistry.getInstance().addListener(refresh);
    return listener;
  }

  protected static ComboItemListener<Graphic> newMeasurementAction(Graphic[] graphics) {
    return new ComboItemListener<>(
        ActionW.DRAW_MEASURE, Optional.ofNullable(graphics).orElseGet(() -> new Graphic[0])) {

      @Override
      public void itemStateChanged(Object object) {
        // Do nothing
      }
    };
  }

  protected static ComboItemListener<Graphic> newDrawAction(Graphic[] graphics) {
    return new ComboItemListener<>(
        ActionW.DRAW_GRAPHICS, Optional.ofNullable(graphics).orElseGet(() -> new Graphic[0])) {

      @Override
      public void itemStateChanged(Object object) {
        // Do nothing
      }
    };
  }

  protected ToggleButtonListener newDrawOnlyOnceAction() {
    return new ToggleButtonListener(ActionW.DRAW_ONLY_ONCE, true) {

      @Override
      public void actionPerformed(boolean selected) {
        firePropertyChange(
            ActionW.SYNCH.cmd(),
            null,
            new SynchEvent(getSelectedViewPane(), action.cmd(), selected));
        MeasureTool.viewSetting.setDrawOnlyOnce(selected);
      }
    };
  }

  protected ComboItemListener<Unit> newSpatialUnit(Unit[] units) {
    return new ComboItemListener<>(
        ActionW.SPATIAL_UNIT, Optional.ofNullable(units).orElseGet(() -> new Unit[0])) {

      @Override
      public void itemStateChanged(Object object) {
        firePropertyChange(
            ActionW.SYNCH.cmd(), null, new SynchEvent(getSelectedViewPane(), action.cmd(), object));
      }
    };
  }

  public abstract boolean updateComponentsListener(ViewCanvas<E> viewCanvas);

  public static double roundAndCropViewScale(
      double viewScale, double minViewScale, double maxViewScale) {
    double ratio = viewScale;
    ratio *= 1000.0;
    double v = Math.floor(ratio);
    if (ratio - v >= 0.5) {
      v += 0.5;
    }
    ratio = v / 1000.0;
    if (ratio < minViewScale) {
      ratio = minViewScale;
    }
    if (ratio > maxViewScale) {
      ratio = maxViewScale;
    }
    return ratio;
  }

  /** Fire property change event. */
  public void firePropertyChange(String propertyName, Object oldValue, Object newValue) {
    propertySupport.firePropertyChange(propertyName, oldValue, newValue);
  }

  /** Add a property change listener. */
  public void addPropertyChangeListener(String propertyName, PropertyChangeListener listener) {
    propertySupport.addPropertyChangeListener(propertyName, listener);
  }

  /** Remove a property change listener. */
  public void removePropertyChangeListener(String propertyName, PropertyChangeListener listener) {
    propertySupport.removePropertyChangeListener(propertyName, listener);
  }

  public void addSeriesViewerListener(SeriesViewerListener listener) {
    if (!seriesViewerListeners.contains(listener)) {
      seriesViewerListeners.add(listener);
    }
  }

  /** Remove a property change listener. */
  public void removeSeriesViewerListener(SeriesViewerListener listener) {
    seriesViewerListeners.remove(listener);
  }

  public void fireSeriesViewerListeners(SeriesViewerEvent event) {
    if (event != null) {
      for (SeriesViewerListener listener : seriesViewerListeners) {
        listener.changingViewContentEvent(event);
      }
      ViewerEventBridge.publish(this, event);
    }
  }

  public void clearAllPropertyChangeListeners() {
    PropertyChangeListener[] changeListeners = propertySupport.getPropertyChangeListeners();
    for (PropertyChangeListener propertyChangeListener : changeListeners) {
      propertySupport.removePropertyChangeListener(propertyChangeListener);
    }
  }

  public <T> Optional<T> getAction(Feature<T> feature) {
    return Optional.ofNullable((T) actions.get(feature));
  }

  public boolean isActionRegistered(Feature<?> feature) {
    if (feature != null) {
      return actions.containsKey(feature);
    }
    return false;
  }

  public boolean isActionEnabled(Feature<?> feature) {
    if (feature != null) {
      ActionState action = actions.get(feature);
      if (action != null) {
        return action.isActionEnabled();
      }
    }
    return false;
  }

  public Optional<Feature<? extends ActionState>> getActionKey(String command) {
    if (command == null) {
      return Optional.empty();
    }
    return actions.keySet().stream().filter(k -> k.cmd().equals(command)).findFirst();
  }

  public <T> Optional<T> getActionFromActionKey(String command, Class<T> type) {
    if (command == null) {
      return Optional.empty();
    }
    Objects.requireNonNull(type);

    return actions.keySet().stream()
        .filter(k -> k.cmd().equals(command))
        .findFirst()
        .map(actions::get)
        .filter(type::isInstance)
        .map(type::cast);
  }

  public Optional<Feature<? extends ActionState>> getLeftMouseActionFromKeyEvent(
      int keyEvent, int modifier) {
    if (keyEvent == 0) {
      return Optional.empty();
    }
    return actions.keySet().stream()
        .filter(k -> k != null && k.getKeyCode() == keyEvent && k.getModifier() == modifier)
        .findFirst();
  }

  public void changeLeftMouseAction(String command) {
    ImageViewerPlugin<E> view = getSelectedView2dContainer();
    if (view != null) {
      ViewerToolBar<E> toolBar = view.getViewerToolBar();
      if (toolBar != null) {
        MouseActions mActions = getMouseActions();
        if (!command.equals(mActions.getAction(MouseActions.T_LEFT))) {
          mActions.setAction(MouseActions.T_LEFT, command);
          view.setMouseActions(mActions);
          toolBar.changeButtonState(MouseActions.T_LEFT, command);
        }
      }
    }
  }

  /**
   * The key of an action is pressed: the action takes the left button, for good when the key is
   * released at once, until its release when the button is used in the meantime.
   */
  void holdLeftMouseAction(int keyCode, String command) {
    heldAction.press(keyCode, command);
  }

  /** Whether the action of the left button lasts only until its key is released. */
  public boolean isLeftMouseActionHeld() {
    return heldAction.isActive();
  }

  private void restoreLeftMouseActions(String command, String former) {
    changeLeftMouseAction(command);
    mouseActions.setFormerLeft(former);
  }

  /**
   * Swaps the last two actions of the left button. Nothing happens when it never changed, or when
   * the view does not offer the former action.
   *
   * @param keyCode the key pressed, which can be held like the one of an action
   */
  void swapLeftMouseAction(int keyCode) {
    if (heldAction.isActive()) {
      return; // the key repeated by the system must not swap again, and a lent action comes back
    }
    String former = mouseActions.getFormerLeft();
    if (getActionKey(former).filter(this::isActionEnabled).isPresent()) {
      holdLeftMouseAction(keyCode, former);
    }
  }

  /**
   * A graphic was drawn with a one-shot tool: the left button goes back to the action it had before
   * the drawing ones, when the user asked for it. The release of a held key does it already.
   */
  void giveBackAfterDrawing() {
    if (!isLeftMouseActionHeld()
        && GuiUtils.getUICore()
            .getSystemPreferences()
            .getBooleanProperty(MouseActions.P_BACK_AFTER_DRAWING, false)) {
      mouseActions
          .getLeftAfterDrawing()
          .filter(cmd -> getActionKey(cmd).filter(this::isActionEnabled).isPresent())
          .ifPresent(this::changeLeftMouseAction);
    }
  }

  private boolean isDrawing() {
    ImageViewerPlugin<E> view = getSelectedView2dContainer();
    ViewCanvas<E> canvas = view == null ? null : view.getSelectedViewCanvas();
    GraphicMouseHandler<?> handler = canvas == null ? null : canvas.getGraphicMouseHandler();
    return handler != null && handler.isDrawing();
  }

  public void nextLeftMouseAction() {
    ImageViewerPlugin<E> view = getSelectedView2dContainer();
    if (view != null) {
      @SuppressWarnings("unchecked")
      ViewerToolBar<E> toolBar = view.getViewerToolBar();
      if (toolBar != null) {
        String command =
            ViewerToolBar.getNextCommand(
                    ViewerToolBar.actionsButtons, toolBar.getMouseLeft().getActionCommand())
                .cmd();
        changeLeftMouseAction(command);
      }
    }
  }

  public Optional<Feature<? extends ActionState>> getMouseAction(int modifiers) {
    Optional<Feature<? extends ActionState>> action = Optional.empty();
    // left mouse button, always active
    if ((modifiers & InputEvent.BUTTON1_DOWN_MASK) != 0) {
      action = getActionKey(mouseActions.getLeft());
    }
    // middle mouse button
    else if ((modifiers & InputEvent.BUTTON2_DOWN_MASK) != 0
        && ((mouseActions.getActiveButtons() & InputEvent.BUTTON2_DOWN_MASK) != 0)) {
      action = getActionKey(mouseActions.getMiddle());
    }
    // right mouse button
    else if ((modifiers & InputEvent.BUTTON3_DOWN_MASK) != 0
        && ((mouseActions.getActiveButtons() & InputEvent.BUTTON3_DOWN_MASK) != 0)) {
      action = getActionKey(mouseActions.getRight());
    }
    return action;
  }

  public Collection<ActionState> getAllActionValues() {
    return actions.values().stream().filter(Objects::nonNull).toList();
  }

  public MouseActions getMouseActions() {
    return mouseActions;
  }

  public ZoomSetting getZoomSetting() {
    return zoomSetting;
  }

  public WProperties getOptions() {
    return options;
  }

  public synchronized void enableActions(boolean enabled) {
    enabledAction = enabled;
    for (ActionState a : getAllActionValues()) {
      a.enableAction(enabled);
    }
  }

  public ViewCanvas<E> getSelectedViewPane() {
    ImageViewerPlugin<E> container = selectedView2dContainer;
    if (container != null) {
      return container.getSelectedViewCanvas();
    }
    return null;
  }

  public ViewportPane<E> getSelectedViewPortPane() {
    ImageViewerPlugin<E> container = selectedView2dContainer;
    if (container != null) {
      return container.getSelectedViewportPane();
    }
    return null;
  }

  /**
   * Whether a context-menu entry is shown: its site switch ({@code weasis.contextmenu.*}, true by
   * default) and the active UI profile both allow it.
   *
   * @param prop the switch key, null for an entry that is always shown
   */
  public static boolean isMenuEnabled(String prop) {
    return GuiUtils.getUICore().getSystemPreferences().getBooleanProperty(prop, true)
        && UiProfiles.showsMenu(prop);
  }

  /**
   * Builds a "Viewport Layout" submenu that lets the user switch the selected {@link ViewportPane}
   * between STACK mode and various TILED presets.
   *
   * @param prop preference key enabling the menu; {@code null} to always show it
   * @return the menu, or {@code null} when the selected container does not support viewport panes
   *     or the menu is disabled by the preference
   */
  public JMenu getViewportLayoutMenu(String prop) {
    ImageViewerPlugin<E> container = getSelectedView2dContainer();
    ViewportPane<E> pane = getSelectedViewPortPane();
    if (container == null
        || !container.supportsViewportPanes()
        || pane == null
        || !isMenuEnabled(prop)) {
      return null;
    }

    JMenu menu = new JMenu(Messages.getString("ImageViewerEventManager.viewport_layout"));

    boolean isTiled = pane.isTiled();
    JCheckBoxMenuItem stackItem =
        new JCheckBoxMenuItem(
            Messages.getString("ImageViewerEventManager.viewport_stack"), !isTiled);
    stackItem.addActionListener(
        e -> {
          pane.switchToStack();
          updateComponentsListener(pane.getSelectedCanvas());
        });
    // the icon of scrolling a series, at the size of the other icons of a menu
    Icon stackIcon = ResourceUtil.getIcon(ActionIcon.SEQUENCE).derive(MENU_ICON, MENU_ICON);
    stackItem.setIcon(stackIcon);
    menu.add(stackItem);
    // The entry itself shows the mode of the selected viewport, without opening the submenu
    menu.setIcon(isTiled ? tilesIcon(pane.getTiledRows(), pane.getTiledCols()) : stackIcon);
    menu.add(new JSeparator());

    // Rows then columns, as the ids of the grids of views (1x2 is one row of two)
    List<CustomLayouts.Tiles> grids = new ArrayList<>();
    for (int[] preset : new int[][] {{1, 2}, {2, 2}, {2, 3}, {3, 3}}) {
      grids.add(new CustomLayouts.Tiles(preset[0], preset[1]));
    }
    int presets = grids.size();
    for (CustomLayouts.Tiles custom : CustomLayouts.tiles()) {
      if (!grids.contains(custom)) {
        grids.add(custom);
      }
    }
    if (isTiled) {
      // a grid applied by a command or a protocol stays visible as the current one
      CustomLayouts.Tiles current =
          new CustomLayouts.Tiles(pane.getTiledRows(), pane.getTiledCols());
      if (!grids.contains(current)) {
        grids.add(current);
      }
    }
    for (int i = 0; i < grids.size(); i++) {
      CustomLayouts.Tiles grid = grids.get(i);
      boolean isCurrent =
          isTiled && pane.getTiledCols() == grid.cols() && pane.getTiledRows() == grid.rows();
      if (i == presets) {
        menu.add(new JSeparator());
      }
      String label =
          Messages.format("ImageViewerEventManager.viewport_tiled", grid.rows(), grid.cols());
      JCheckBoxMenuItem item = new JCheckBoxMenuItem(label, isCurrent);
      // the picture of the grid, so the order of rows and columns needs no reading
      item.setIcon(tilesIcon(grid.rows(), grid.cols()));
      item.addActionListener(
          e -> {
            if (!isCurrent) {
              applyTiles(grid);
            }
          });
      menu.add(item);
    }
    menu.add(new JSeparator());
    JMenuItem customItem =
        new JMenuItem(Messages.getString("ImageViewerEventManager.viewport_custom"));
    customItem.addActionListener(e -> openCustomLayouts(container, true));
    menu.add(customItem);
    return menu;
  }

  /** Side of an icon of a menu, in logical pixels. */
  private static final int MENU_ICON = 16;

  /**
   * The picture of a grid of tiles at the size of the icons of a menu: the picture of a layout is
   * drawn larger, for the layout list, and stood out among the other entries of a menu.
   */
  private static Icon tilesIcon(int rows, int cols) {
    Icon picture =
        ImageViewerPlugin.buildMigLayoutModel(
                rows, cols, ImageViewerPlugin.VIEWPORT_CLASS.getName())
            .getIcon();
    // as the other icons, the side follows the scale of the interface
    int side = GuiUtils.getScaleLength(MENU_ICON);
    return new Icon() {
      @Override
      public void paintIcon(Component c, Graphics g, int x, int y) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.translate(x, y);
        g2.scale(side / (double) picture.getIconWidth(), side / (double) picture.getIconHeight());
        picture.paintIcon(c, g2, 0, 0);
        g2.dispose();
      }

      @Override
      public int getIconWidth() {
        return side;
      }

      @Override
      public int getIconHeight() {
        return side;
      }
    };
  }

  /** Shows the selected viewport on that grid of tiles. */
  public void applyTiles(CustomLayouts.Tiles grid) {
    ImageViewerPlugin<E> container = getSelectedView2dContainer();
    ViewportPane<E> pane = getSelectedViewPortPane();
    if (container == null || pane == null || !container.supportsViewportPanes()) {
      return;
    }
    if (grid.rows() == 1 && grid.cols() == 1) {
      pane.switchToStack();
    } else {
      pane.switchToTiled(grid.cols(), grid.rows(), () -> container.createDefaultView(null));
    }
    updateComponentsListener(pane.getSelectedCanvas());
  }

  /** Gives the layout action the grids of the selected viewer again, after the user's changed. */
  public void refreshLayouts() {
    ImageViewerPlugin<E> container = getSelectedView2dContainer();
    Optional<ComboItemListener<MigLayoutModel>> layout = getAction(ActionW.LAYOUT);
    if (container == null || layout.isEmpty()) {
      return;
    }
    layout
        .get()
        .setDataListWithoutTriggerAction(container.getLayoutList().toArray(new MigLayoutModel[0]));
    layout.get().setSelectedItemWithoutTriggerAction(container.getOriginalLayoutModel());
  }

  /**
   * Opens the editor of the layouts of the user; what it saves reaches the layout menu, and its
   * Apply button shows the selected grid in the selected viewer.
   *
   * @param tiled opens on the grids of tiles
   */
  public void openCustomLayouts(Component parent, boolean tiled) {
    ImageViewerPlugin<E> container = getSelectedView2dContainer();
    CustomLayoutDialog dialog =
        new CustomLayoutDialog(
            parent == null ? null : SwingUtilities.getWindowAncestor(parent),
            grid -> showCustomLayout(grid.id()),
            this::applyTiles,
            tiled,
            LayoutComponents.kindsFor(container));
    GuiUtils.showCenterScreen(dialog, parent);
    refreshLayouts();
    // the layout on screen may be one that was edited: show it as it is now
    if (container != null && CustomLayouts.isCustom(container.getLayoutModel().getId())) {
      showCustomLayout(container.getLayoutModel().getId());
    }
  }

  /**
   * Shows the layout of the user of that id in the selected viewer, as it is now saved. The layout
   * on screen is compared, not the entry of the menu: the menu already holds the edited layout
   * under the same id, so going through its selection alone would change nothing.
   */
  private void showCustomLayout(String id) {
    refreshLayouts();
    ImageViewerPlugin<E> container = getSelectedView2dContainer();
    Optional<ComboItemListener<MigLayoutModel>> layout = getAction(ActionW.LAYOUT);
    if (container == null || layout.isEmpty()) {
      return;
    }
    container
        .findLayout(id)
        .filter(model -> !model.equals(container.getLayoutModel()))
        .ifPresent(
            model -> {
              layout.get().setSelectedItemWithoutTriggerAction(null);
              layout.get().setSelectedItem(model);
            });
  }

  public ImageViewerPlugin<E> getSelectedView2dContainer() {
    return selectedView2dContainer;
  }

  public void updateAllListeners(ImageViewerPlugin<E> viewerPlugin, SynchView synchView) {
    clearAllPropertyChangeListeners();
    synchManager.updateAllListeners(viewerPlugin, synchView);
    restoreTiledPaneSynch(viewerPlugin);
  }

  /**
   * Restores the TILE synchronization of every tiled {@link ViewportPane} after the global listener
   * rebuild (which removes all SYNCH listeners), and adapts the scroll range when the selected
   * canvas belongs to a tiled pane so the last tiles cannot run past the series end.
   */
  private void restoreTiledPaneSynch(ImageViewerPlugin<E> viewerPlugin) {
    if (viewerPlugin == null) {
      return;
    }
    for (ViewportPane<E> pane : viewerPlugin.getViewportPanes()) {
      pane.updateSynchRegistration();
    }

    ViewportPane<E> selectedPane = viewerPlugin.getSelectedViewportPane();
    if (selectedPane != null
        && selectedPane.isTiled()
        && selectedPane.getSelectedCanvas().getSeries() != null) {
      // The tiles may just have changed order (sort, inverse): they are laid out again around
      // the selected tile before the position is read
      selectedPane.realignTiles();
      // The position is the one of the pane: the selected tile may be empty past the series end
      int max = selectedPane.getTileScrollCount();
      int value = selectedPane.getTileScrollIndex() + 1;
      getAction(ActionW.SCROLL_SERIES)
          .ifPresent(
              a -> {
                a.setSliderMinMaxValue(1, max, value, false);
                // The viewport tells the linked views the slice of its selected tile, without
                // changing its position
                a.stateChanged(a.getSliderModel());
              });
    }
  }

  /**
   * The last position of the scroll slider (from 1) of a tiled pane: the first tile shows the image
   * at that position and the last tile the last image of the series.
   */
  static int tiledScrollMax(int imageCount, int tileCount) {
    return Math.max(imageCount - tileCount + 1, 1);
  }

  protected boolean commonDisplayShortcuts(KeyEvent e) {
    return commonShortcuts.dispatch(e);
  }

  /** Shortcuts of the selected view, evaluated before the mouse action keys. */
  boolean dispatchViewShortcuts(KeyEvent e) {
    return viewShortcuts.dispatch(e);
  }

  private ShortcutActions buildCommonShortcuts() {
    return new ShortcutActions()
        .on(ShortcutManager.ID_VIEWER_ESCAPE, this::resetDisplay)
        .on(ActionW.CINESTART.cmd(), this::toggleCine)
        .on(ShortcutManager.ID_VIEWER_CINE_ALL, this::toggleAllCine)
        .on(ShortcutManager.ID_VIEWER_PRINT, this::showPrintDialog)
        .on(ShortcutManager.ID_VIEWER_SCREENSHOT, () -> capture(CaptureAction.SCREENSHOT))
        .on(ShortcutManager.ID_VIEWER_EXPORT_ANIMATION, () -> capture(CaptureAction.ANIMATION))
        .on(ShortcutManager.ID_VIEWER_RECORD, () -> capture(CaptureAction.RECORD))
        .on(ShortcutManager.ID_VIEWER_SCROLL_UP, () -> scroll(-1))
        .on(ShortcutManager.ID_VIEWER_SCROLL_UP_FAST, () -> scroll(-10))
        .on(ShortcutManager.ID_VIEWER_SCROLL_DOWN, () -> scroll(1))
        .on(ShortcutManager.ID_VIEWER_SCROLL_DOWN_FAST, () -> scroll(10))
        .on(
            ShortcutManager.ID_VIEWER_SCROLL_FIRST,
            () ->
                getAction(ActionW.SCROLL_SERIES).ifPresent(a -> a.setSliderValue(a.getSliderMin())))
        .on(
            ShortcutManager.ID_VIEWER_SCROLL_LAST,
            () ->
                getAction(ActionW.SCROLL_SERIES).ifPresent(a -> a.setSliderValue(a.getSliderMax())))
        .on(ShortcutManager.ID_VIEWER_ZOOM_OUT, () -> zoomStep(-1))
        .on(ShortcutManager.ID_VIEWER_ZOOM_IN, () -> zoomStep(1))
        .on(
            ShortcutManager.ID_VIEWER_BEST_FIT,
            () ->
                firePropertyChange(
                    ActionW.SYNCH.cmd(),
                    null,
                    new SynchEvent(getSelectedViewPane(), ActionW.ZOOM.cmd(), -200.0)));
  }

  private ShortcutActions buildViewShortcuts() {
    Runnable toggleInfo =
        () ->
            fireSeriesViewerListeners(
                new SeriesViewerEvent(getSelectedView2dContainer(), null, null, EVENT.TOGGLE_INFO));
    return new ShortcutActions()
        .on(ShortcutManager.ID_VIEWER_NEXT_MOUSE_ACTION, this::nextLeftMouseAction)
        .on(ShortcutManager.ID_VIEWER_FORMER_MOUSE_ACTION, e -> swapLeftMouseAction(e.getKeyCode()))
        .on(ShortcutManager.ID_VIEWER_TOGGLE_INFO, toggleInfo)
        .on(ShortcutManager.ID_VIEWER_TOGGLE_INFO_ALT, toggleInfo)
        .on(ShortcutManager.ID_VIEWER_FULLSCREEN, this::maximizeSelectedView)
        .on(ShortcutManager.ID_VIEWER_ROTATE_LEFT, () -> rotate(270))
        .on(ShortcutManager.ID_VIEWER_ROTATE_RIGHT, () -> rotate(90))
        .on(
            ShortcutManager.ID_VIEWER_FLIP_HORIZONTAL,
            () -> getAction(ActionW.FLIP).ifPresent(f -> f.setSelected(!f.isSelected())));
  }

  private void toggleCine() {
    getAction(ActionW.SCROLL_SERIES)
        .filter(SliderCineListener::isActionEnabled)
        .ifPresent(SliderCineListener::toggle);
  }

  /** Runs the capture of that kind the selected view offers, if any. */
  private void capture(CaptureAction kind) {
    ViewCanvas<E> view = getSelectedViewPane();
    if (view == null) {
      return;
    }
    kind.find(view.getExportActions())
        .ifPresent(
            a ->
                a.actionPerformed(
                    new ActionEvent(
                        view.getJComponent(), ActionEvent.ACTION_PERFORMED, kind.name())));
  }

  private void showPrintDialog() {
    ImageViewerPlugin<? extends ImageElement> view = getSelectedView2dContainer();
    if (view != null) {
      ColorLayerUI layer = ColorLayerUI.createTransparentLayerUI(view);
      PrintDialog<?> dialog =
          new PrintDialog<>(
              SwingUtilities.getWindowAncestor(view),
              Messages.getString("ImageViewerPlugin.print_layout"),
              this);
      ColorLayerUI.showCenterScreen(dialog, layer);
    }
  }

  private void scroll(int step) {
    getAction(ActionW.SCROLL_SERIES).ifPresent(a -> a.setSliderValue(a.getSliderValue() + step));
  }

  private void zoomStep(int step) {
    getAction(ActionW.ZOOM).ifPresent(a -> a.setSliderValue(a.getSliderValue() + step));
  }

  /** Rotates the selected view clockwise by the angle in degrees. */
  private void rotate(int angle) {
    getAction(ActionW.ROTATION)
        .ifPresent(a -> a.setSliderValue((a.getSliderValue() + angle) % 360));
  }

  private void maximizeSelectedView() {
    ImageViewerPlugin<E> c = getSelectedView2dContainer();
    if (c != null) {
      c.maximizedSelectedImagePane(c.getSelectedViewCanvas(), null);
    }
  }

  protected void triggerDrawingToolKeyEvent(int keyEvent, int modifiers) {
    triggerDrawActionKeyEvent(ActionW.DRAW_MEASURE, ActionW.MEASURE.cmd(), keyEvent, modifiers);
    triggerDrawActionKeyEvent(ActionW.DRAW_GRAPHICS, ActionW.DRAW.cmd(), keyEvent, modifiers);
  }

  private void triggerDrawActionKeyEvent(
      Feature<? extends ComboItemListener<Graphic>> action,
      String cmd,
      int keyEvent,
      int modifiers) {
    Optional<? extends ComboItemListener<Graphic>> drawAction = getAction(action);
    if (drawAction.isPresent() && drawAction.get().isActionEnabled()) {
      for (Object obj : drawAction.get().getAllItem()) {
        if (obj instanceof Graphic g) {
          if (keyEvent != 0 && g.getKeyCode() == keyEvent && g.getModifier() == modifiers) {
            ImageViewerPlugin<E> view = getSelectedView2dContainer();
            if (view != null) {
              final ViewerToolBar<?> toolBar = view.getViewerToolBar();
              if (toolBar != null && !toolBar.isCommandActive(cmd)) {
                holdLeftMouseAction(keyEvent, cmd);
              }
            }
            drawAction.get().setSelectedItem(obj);
            return;
          }
        }
      }
    }
  }

  protected boolean isCompatible(MediaSeries<E> series, MediaSeries<E> series2) {
    return true;
  }

  public void setSelectedView2dContainer(ImageViewerPlugin<E> selectedView2dContainer) {
    if (this.selectedView2dContainer != null) {
      this.selectedView2dContainer.setMouseActions(null);
    }

    this.selectedView2dContainer = selectedView2dContainer;
    if (selectedView2dContainer != null) {
      selectedView2dContainer.setMouseActions(mouseActions);
    }
  }

  public abstract void resetDisplay();

  /** Resets one tool of the selected pane; by default only the whole display is reset. */
  public void reset(ResetTools action) {
    if (ResetTools.ALL.equals(action)) {
      resetDisplay();
    }
  }

  public String resolvePlaceholders(String template) {
    return template;
  }

  public void dicomExportAction(Launcher launcher) {
    // Do nothing
  }
}
