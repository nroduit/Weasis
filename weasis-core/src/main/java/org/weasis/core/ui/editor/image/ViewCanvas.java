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
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.event.FocusListener;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.KeyListener;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.awt.event.MouseMotionListener;
import java.awt.event.MouseWheelListener;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Point2D;
import java.beans.PropertyChangeListener;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import javax.swing.Action;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JPopupMenu;
import javax.swing.JProgressBar;
import javax.swing.JSeparator;
import javax.swing.border.Border;
import org.opencv.core.Point3;
import org.weasis.core.api.gui.Image2DViewer;
import org.weasis.core.api.gui.util.ActionState;
import org.weasis.core.api.gui.util.ActionW;
import org.weasis.core.api.gui.util.Feature;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.gui.util.GuiUtils.IconColor;
import org.weasis.core.api.gui.util.KeyBinding;
import org.weasis.core.api.gui.util.MouseActionAdapter;
import org.weasis.core.api.gui.util.WinUtil;
import org.weasis.core.api.image.OpManager;
import org.weasis.core.api.image.WindowOp;
import org.weasis.core.api.image.ZoomOp.Interpolation;
import org.weasis.core.api.media.data.ImageElement;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.ui.editor.image.dockable.MeasureTool;
import org.weasis.core.ui.model.graphic.Graphic;
import org.weasis.core.ui.model.layer.LayerAnnotation;
import org.weasis.core.ui.model.utils.ImageLayerChangeListener;
import org.weasis.core.ui.model.utils.bean.PanPoint;
import org.weasis.core.ui.model.utils.bean.PanPoint.State;
import org.weasis.core.util.LangUtil;

public interface ViewCanvas<E extends ImageElement>
    extends Canvas,
        Image2DViewer<E>,
        PropertyChangeListener,
        FocusListener,
        ImageLayerChangeListener<E>,
        KeyListener {

  String ZOOM_TYPE_CMD = "zoom.type";

  /** The {@link Justification} of the image in the view, null when centered. */
  String JUSTIFY_CMD = "justify";

  /**
   * The id of a scale group: the views of one container sharing it show their images at the same
   * physical scale under a zoom type, the largest that fits every image; null for none.
   */
  String SCALE_GROUP_CMD = "scale.group";

  /**
   * The id of a link group: the views carrying one follow the synchronization of a stack only with
   * the views that carry the same id, so the cells a hanging protocol links in separate groups
   * scroll apart; null for a view linked as the synchronization of its viewer says.
   */
  String LINK_GROUP_CMD = "link.group";

  int CENTER_POINTER = 1 << 1;
  int HIGHLIGHTED_POINTER = 1 << 2;

  // Border
  Border focusBorder =
      BorderFactory.createMatteBorder(1, 1, 1, 1, IconColor.ACTIONS_YELLOW.getColor());
  Border viewBorder = BorderFactory.createMatteBorder(1, 1, 1, 1, Color.GRAY);

  // Specific points
  PanPoint highlightedPosition = new PanPoint(State.CENTER);
  PanPoint startedDragPoint = new PanPoint(State.DRAGSTART);

  // Graphics for building a pointer
  Color pointerColor1 = Color.black;
  Color pointerColor2 = Color.white;
  Ellipse2D pointerCircle = new Ellipse2D.Double(-27.0, -27.0, 54.0, 54.0);
  Line2D pointerLeft = new Line2D.Double(-40.0, 0.0, -5.0, 0.0);
  Line2D pointerRight = new Line2D.Double(5.0, 0.0, 40.0, 0.0);
  Line2D pointerUp = new Line2D.Double(0.0, -40.0, 0.0, -5.0);
  Line2D pointerDown = new Line2D.Double(0.0, 5.0, 0.0, 40.0);

  /** The undo history of the graphics of this view; null when the view keeps none. */
  default org.weasis.core.ui.model.utils.GraphicUndoHistory getGraphicUndo() {
    return null;
  }

  default MouseActionAdapter getAction(Feature<?> action) {
    Optional<?> a = getEventManager().getAction(action);
    if (a.isPresent() && a.get() instanceof MouseActionAdapter actionAdapter) {
      return actionAdapter;
    }
    return null;
  }

  default void addModifierMask(String action, int mask) {
    MouseActionAdapter adapter = getMouseAdapter(action);
    if (adapter != null) {
      adapter.setButtonMaskEx(adapter.getButtonMaskEx() | mask);
      if (ActionW.WINLEVEL.cmd().equals(action)) {
        MouseActionAdapter win = getMouseAdapter(ActionW.WINDOW.cmd());
        if (win != null) {
          win.setButtonMaskEx(win.getButtonMaskEx() | mask);
        }
      }
    }
  }

  /**
   * Scrolls this pane and another one together from their current images on, the manual
   * synchronization a user sets between series of different frames of reference (two studies of the
   * patient); nothing happens when a pane has no slice position. Default: unsupported.
   */
  default void synchManuallyWith(ViewCanvas<?> other) {
    // a canvas that cannot synchronize manually ignores the request
  }

  default void resetMouseAdapter() {
    for (ActionState adapter : getEventManager().getAllActionValues()) {
      if (adapter instanceof MouseActionAdapter mouseActionAdapter) {
        mouseActionAdapter.setButtonMaskEx(0);
      }
    }
  }

  default void addMouseAdapter(String actionName, int buttonMask) {
    MouseActionAdapter adapter = getMouseAdapter(actionName);
    if (adapter == null) {
      return;
    }
    JComponent c = getJComponent();
    adapter.setButtonMaskEx(adapter.getButtonMaskEx() | buttonMask);
    if (adapter instanceof GraphicMouseHandler) {
      c.addKeyListener(getDrawingsKeyListeners());
    } else if (adapter instanceof PannerListener pannerListener) {
      pannerListener.reset();
      c.addKeyListener(pannerListener);
    }

    if (actionName.equals(ActionW.WINLEVEL.cmd())) {
      // For window/level action set window action on x-axis
      MouseActionAdapter win = getAction(ActionW.WINDOW);
      if (win != null) {
        win.setButtonMaskEx(win.getButtonMaskEx() | buttonMask);
        win.setMoveOnX(true);
        c.addMouseListener(win);
        c.addMouseMotionListener(win);
      }
      // set level action with inverse progression (moving the cursor down will decrease the values)
      adapter.setInverse(
          getEventManager().getOptions().getBooleanProperty(WindowOp.P_INVERSE_LEVEL, true));
    } else if (actionName.equals(ActionW.WINDOW.cmd())) {
      adapter.setMoveOnX(false);
    } else if (actionName.equals(ActionW.LEVEL.cmd())) {
      adapter.setInverse(
          getEventManager().getOptions().getBooleanProperty(WindowOp.P_INVERSE_LEVEL, true));
    }
    c.addMouseListener(adapter);
    c.addMouseMotionListener(adapter);
  }

  default void disableMouseAndKeyListener(Component c) {
    MouseListener[] listener = c.getMouseListeners();

    MouseMotionListener[] motionListeners = c.getMouseMotionListeners();
    KeyListener[] keyListeners = c.getKeyListeners();
    MouseWheelListener[] wheelListeners = c.getMouseWheelListeners();
    for (MouseListener mouseListener : listener) {
      c.removeMouseListener(mouseListener);
    }
    for (MouseMotionListener motionListener : motionListeners) {
      c.removeMouseMotionListener(motionListener);
    }
    for (KeyListener keyListener : keyListeners) {
      c.removeKeyListener(keyListener);
    }
    for (MouseWheelListener wheelListener : wheelListeners) {
      c.removeMouseWheelListener(wheelListener);
    }
  }

  default void enableMouseAndKeyListener(MouseActions actions) {
    disableMouseAndKeyListener();
    iniDefaultMouseListener();
    iniDefaultKeyListener();
    // Set the buttonMask to 0 of all the actions
    resetMouseAdapter();

    getJComponent().setCursor(DefaultView2d.DEFAULT_CURSOR);

    addMouseAdapter(actions.getLeft(), InputEvent.BUTTON1_DOWN_MASK); // left mouse button
    if (actions.getMiddle().equals(actions.getLeft())) {
      // If mouse action is already registered, only add the modifier mask
      addModifierMask(actions.getMiddle(), InputEvent.BUTTON2_DOWN_MASK);
    } else {
      addMouseAdapter(actions.getMiddle(), InputEvent.BUTTON2_DOWN_MASK); // middle mouse button
    }
    if (actions.getRight().equals(actions.getLeft())
        || actions.getRight().equals(actions.getMiddle())) {
      // If mouse action is already registered, only add the modifier mask
      addModifierMask(actions.getRight(), InputEvent.BUTTON3_DOWN_MASK);
    } else {
      addMouseAdapter(actions.getRight(), InputEvent.BUTTON3_DOWN_MASK); // right mouse button
    }
    getJComponent().addMouseWheelListener(getMouseAdapter(actions.getWheel()));
  }

  MouseActionAdapter getMouseAdapter(String command);

  default boolean isDrawActionActive() {
    ViewerPlugin<?> container = WinUtil.getParentOfClass(getJComponent(), ViewerPlugin.class);
    if (container != null) {
      final ViewerToolBar<?> toolBar = container.getViewerToolBar();
      if (toolBar != null) {
        return toolBar.isCommandActive(ActionW.MEASURE.cmd())
            || toolBar.isCommandActive(ActionW.DRAW.cmd());
      }
    }
    return false;
  }

  void registerDefaultListeners();

  /**
   * Marks a position of the image with a small crosshair, for instance the pixel a chart is
   * pointing at; {@code null} removes the mark.
   *
   * @param imagePoint position in the coordinates of the graphics
   */
  default void setProbePosition(Point2D imagePoint) {
    // No mark by default
  }

  /**
   * Gives an image back the calibration it has without the user's one: the image's own, and for the
   * displayed image whatever the view applies on top of it.
   */
  default void restoreCalibration(ImageElement image) {
    image.initPixelConfiguration();
  }

  /**
   * Whether what the view applies to the image, as a presentation state, has a calibration of its
   * own.
   */
  default boolean hasStateCalibration(ImageElement image) {
    return false;
  }

  /** Applies the calibration {@link #hasStateCalibration} tells about to the displayed image. */
  default void applyStateCalibration(ImageElement image) {
    // No state by default
  }

  /** True when a manual calibration applies to the whole series unless the user says otherwise. */
  default boolean isSeriesCalibrationDefault() {
    return false;
  }

  void copyActionWState(HashMap<String, Object> actionsInView);

  ImageViewerEventManager<E> getEventManager();

  void updateSynchState();

  PixelInfo getPixelInfo(Point p);

  Panner<E> getPanner();

  void setSeries(MediaSeries<E> series);

  void setSeries(MediaSeries<E> newSeries, E selectedMedia);

  default void setFocused(Boolean focused) {
    boolean isFocused = LangUtil.nullToFalse(focused);
    MediaSeries<E> series = getSeries();
    if (series != null) {
      series.setFocused(isFocused);
    }
    if (isFocused && getBorder() == viewBorder) {
      setBorder(focusBorder);
    } else if (!isFocused && getBorder() == focusBorder) {
      setBorder(viewBorder);
    }

    //    if (isFocused) {
    //      if (WinUtil.getParentOfClass(getJComponent(), ViewerPlugin.class)
    //          instanceof ViewerPlugin<?> viewerPlugin) {
    //        FocusController focusController =
    //            UICore.getInstance().getDockingApi().getController().getFocusController();
    //        focusController.focus(
    //            new DefaultFocusRequest(viewerPlugin.getDockable().intern(), getJComponent(),
    // true));
    //      } else {
    //        // Delay the request focus
    //        Timer timer = new Timer();
    //        timer.schedule(
    //            new TimerTask() {
    //              @Override
    //              public void run() {
    //                SwingUtilities.invokeLater(() -> getJComponent().requestFocus());
    //              }
    //            },
    //            500);
    //      }
    //    }
  }

  default Point3 getVolumePoint3FromMouse(int x, int y) {
    return null;
  }

  void setBorder(Border focusBorder);

  Border getBorder();

  LayerAnnotation getInfoLayer();

  /**
   * The graphics this view computes for {@code image} rather than keeps in its model, such as the
   * contours of a segmentation: new instances, for a rendering of another image than the displayed
   * one.
   */
  default List<Graphic> getDerivedGraphics(E image) {
    return List.of();
  }

  int getTileOffset();

  /**
   * Shows the image at a position of the series for a cine loop, when this view is not the selected
   * one: the image changes without going through the scroll slider, which belongs to the selected
   * view. The views linked to this one by the scroll synchronization follow.
   *
   * @param index the position from 0, in the series as the view filters and sorts it
   */
  default void showCineFrame(int index) {}

  /**
   * Whether the view can play a cine loop while another view is selected. A view whose images come
   * from the controls of the selected view (a reformatted plane) cannot.
   */
  default boolean playsUnselected() {
    return true;
  }

  /**
   * Adds what this kind of view shows besides the series and the image to the state the commands
   * report for its pane (the phase of a dynamic series).
   */
  /** View value: what the loop of a series with a time axis plays through, when not the default. */
  String CINE_AXIS_CMD = "cine.axis"; // NON-NLS

  default void describeContent(jakarta.json.JsonObjectBuilder json) {}

  /**
   * Whether this view follows the scroll of another view of its viewer: by the frame of reference,
   * by a manual link, or as a tile of the same viewport.
   */
  default boolean isScrollLinkedWith(ViewCanvas<?> other) {
    return false;
  }

  void setTileOffset(int tileOffset);

  /** Center the image into the view. */
  void center();

  /**
   * Set the offset from the center of the view. (0,0) will center the image into the view.
   *
   * @param modelOffsetX the X-offset
   * @param modelOffsetY the Y-offset
   */
  void setCenter(Double modelOffsetX, Double modelOffsetY);

  void moveOrigin(PanPoint point);

  Comparator<E> getCurrentSortComparator();

  void setActionsInView(String action, Object value);

  void setActionsInView(String action, Object value, Boolean repaint);

  void setSelected(Boolean selected);

  default Font getFont() {
    // required when used getGraphics().getFont() in DefaultGraphicLabel
    return MeasureTool.viewSetting.getFont();
  }

  Font getLayerFont();

  void setDrawingsVisibility(Boolean visible);

  Object getLensActionValue(String action);

  void changeZoomInterpolation(Interpolation interpolation);

  OpManager getDisplayOpManager();

  /** Translates presets and stack orders to ids for {@link ViewState}; none by default. */
  default ViewStateAdapter<E> getViewStateAdapter() {
    return ViewStateAdapter.none();
  }

  void disableMouseAndKeyListener();

  void iniDefaultMouseListener();

  void iniDefaultKeyListener();

  int getPointerType();

  void setPointerType(int pointerType);

  void addPointerType(int i);

  void resetPointerType(int i);

  Point2D getHighlightedPosition();

  default void drawPointer(Graphics2D g, double x, double y, boolean circle) {
    Object[] oldRenderingHints = GuiUtils.setRenderingHints(g, true, true, false);
    float[] dash = {5.0f};
    g.translate(x, y);
    g.setStroke(new BasicStroke(3.0f));
    g.setPaint(pointerColor1);
    if (circle) {
      g.draw(pointerCircle);
    }
    g.draw(pointerLeft);
    g.draw(pointerRight);
    g.draw(pointerUp);
    g.draw(pointerDown);

    g.setStroke(
        new BasicStroke(1.0f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 5.0f, dash, 0.0f));
    g.setPaint(pointerColor2);
    if (circle) {
      g.draw(pointerCircle);
    }
    g.draw(pointerLeft);
    g.draw(pointerRight);
    g.draw(pointerUp);
    g.draw(pointerDown);
    g.translate(-x, -y);
    GuiUtils.resetRenderingHints(g, oldRenderingHints);
  }

  default void drawProgressBar(Graphics2D g2d, JProgressBar bar) {
    if (bar != null && bar.isVisible()) {
      int centerX = getJComponent().getWidth() / 2;
      int centerY = getJComponent().getHeight() / 2;
      int shiftX = centerX - bar.getWidth() / 2;
      int shiftY = centerY - bar.getHeight() / 2;
      g2d.translate(shiftX, shiftY);
      bar.paint(g2d);
      g2d.translate(-shiftX, -shiftY);
    }
  }

  List<Action> getExportActions();

  void resetZoom();

  void resetPan();

  void reset();

  List<ViewButton> getViewButtons();

  void closeLens();

  void updateCanvas(boolean triggerViewModelChangeListeners);

  void updateGraphicSelectionListener(ImageViewerPlugin<E> viewerPlugin);

  boolean requiredTextAntialiasing();

  JPopupMenu buildGraphicContextMenu(MouseEvent evt, List<Graphic> selected);

  JPopupMenu buildContextMenu(MouseEvent evt);

  /** A context menu that starts with the actions of the left mouse button, in a row of icons. */
  default JPopupMenu buildLeftMouseActionMenu() {
    JPopupMenu popupMenu = new JPopupMenu();
    ImageViewerEventManager<E> eventManager = getEventManager();
    ImageViewerPlugin<E> view = eventManager.getSelectedView2dContainer();
    if (view != null && view.getViewerToolBar() != null) {
      List<Feature<?>> actions;
      synchronized (ViewerToolBar.actionsButtons) {
        actions =
            ViewerToolBar.actionsButtons.stream().filter(eventManager::isActionEnabled).toList();
      }
      if (!actions.isEmpty()) {
        popupMenu.add(
            new MouseActionRow(
                actions,
                eventManager.getMouseActions().getLeft(),
                eventManager::changeLeftMouseAction));
        popupMenu.add(new JSeparator());
      }
    }
    return popupMenu;
  }

  default int addSeparatorToPopupMenu(JPopupMenu popupMenu, int count) {
    int size = popupMenu.getComponentCount();
    if (count < size) {
      // what was added may already end with a separator: one line between two groups, not two
      if (!(popupMenu.getComponent(size - 1) instanceof JSeparator)) {
        popupMenu.add(new JSeparator());
      }
      return popupMenu.getComponentCount();
    }
    return count;
  }

  boolean hasValidContent();

  default void drawPointer(Graphics2D g, int pointerType) {
    if (pointerType < 1) {
      return;
    }
    if ((pointerType & CENTER_POINTER) == CENTER_POINTER) {
      drawPointer(
          g,
          (getJComponent().getWidth() - 1) * 0.5,
          (getJComponent().getHeight() - 1) * 0.5,
          false);
    }
    if ((pointerType & HIGHLIGHTED_POINTER) == HIGHLIGHTED_POINTER
        && highlightedPosition.isHighlightedPosition()) {
      // Display the position in the center of the pixel (constant position even with a high zoom
      // factor)
      double offsetX =
          modelToViewLength(highlightedPosition.getX() + 0.5 - getViewModel().getModelOffsetX());
      double offsetY =
          modelToViewLength(highlightedPosition.getY() + 0.5 - getViewModel().getModelOffsetY());
      drawPointer(g, offsetX, offsetY, true);
    }
  }

  default void defaultKeyPressed(ImageViewerEventManager<?> eventManager, KeyEvent e) {
    // A drawing in progress owns Escape and Backspace: cancelling the draft comes before the
    // display reset of the common shortcuts, which this view canvas is the first to receive.
    if (getDrawingsKeyListeners().handleDrawingKeys(e)) {
      e.consume();
      return;
    }

    if (eventManager.dispatchViewShortcuts(e)) {
      return;
    }
    Optional<Feature<? extends ActionState>> feature =
        eventManager.getLeftMouseActionFromKeyEvent(e.getKeyCode(), KeyBinding.modifiersOf(e));
    if (feature.isPresent()) {
      eventManager.holdLeftMouseAction(e.getKeyCode(), feature.get().cmd());
    } else {
      eventManager.keyPressed(e);
    }
  }
}
