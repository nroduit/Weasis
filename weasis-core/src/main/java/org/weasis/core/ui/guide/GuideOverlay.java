/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.guide;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Polygon;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Window;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.RoundRectangle2D;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JLayeredPane;
import javax.swing.RootPaneContainer;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.ui.util.ColorLayerUI;

/**
 * What a guide draws over one window: the outline of the component a caption points at, the callout
 * next to it, the dimming of the rest and the guide bar. It lies on the layered pane of the window,
 * above the content and under the popups, and lets every mouse event through that is not on one of
 * its own panes, so the viewer under it stays usable. It follows its target while the layout moves.
 */
final class GuideOverlay extends JComponent {

  /** Above the content, the docking and the dialogs laid in the window; under menus and tips. */
  private static final Integer LAYER = JLayeredPane.MODAL_LAYER + 50;

  static final Color ACCENT = new Color(255, 179, 0);
  private static final Color DIM = new Color(0, 0, 0, 120);
  private static final int TRACK_MS = 120;
  private static final int PULSE_FRAMES = 16;

  private static final Map<Window, GuideOverlay> OVERLAYS = new WeakHashMap<>();

  private final JLayeredPane host;
  private final Timer tracker = new Timer(TRACK_MS, _ -> track());
  private GuidePane bar;
  private GuidePane bubble;
  private Component anchor;
  private boolean dim;
  private int pulse;
  private Rectangle target;

  /** The place of the open menus when the callout was laid out, null with none. */
  private Rectangle covered;

  /** The dim comes in with the fade of the other shades of the interface. */
  private float dimAlpha;

  private long dimStart;
  private final Timer fade = new Timer(ColorLayerUI.FRAME_DELAY, _ -> fade());

  /** A short message over a component, which goes by itself and takes no mouse event. */
  private JLabel notice;

  private Component noticeOver;
  private Timer noticeTimer;

  /**
   * A place inside the component pointed at, in its coordinates and asked again at each look since
   * an image moves under a zoom or a scroll; with {@code to}, the end of a drag shown from it.
   */
  record Spot(Supplier<Point> at, Supplier<Point> to) {}

  private static final int MOTION_MS = 33;
  private static final int TRAVEL_MS = 900;
  private static final int DRAG_MS = 1300;
  private static final int DRAG_REST_MS = 600;
  private static final int DRAG_LOOPS = 3;

  private Spot spot;

  /** A drawn pointer travels to the target, or shows the drag of the spot. */
  private boolean pointer;

  /** What to undo when the caption goes: a menu that was opened for it. */
  private Runnable release;

  /** Where the last thing pointed at was: the drawn pointer leaves from there. */
  private Point lastCenter;

  private Point travelFrom;
  private long motionStart;
  private boolean arrived;
  private final Timer motion = new Timer(MOTION_MS, _ -> move());

  private GuideOverlay(JLayeredPane host) {
    this.host = host;
    setOpaque(false);
    setLayout(null);
    host.addComponentListener(
        new ComponentAdapter() {
          @Override
          public void componentResized(ComponentEvent e) {
            setBounds(0, 0, host.getWidth(), host.getHeight());
            revalidate();
          }
        });
  }

  /** The overlay of a window, created on first use; null for a window with no layered pane. */
  static GuideOverlay of(Window window) {
    if (!(window instanceof RootPaneContainer container)) {
      return null;
    }
    return OVERLAYS.computeIfAbsent(window, _ -> new GuideOverlay(container.getLayeredPane()));
  }

  /** The overlay of the window a component is shown in. */
  static GuideOverlay of(Component component) {
    Window window = component instanceof Window w ? w : SwingUtilities.getWindowAncestor(component);
    // an open menu can be a small window of its own: what is drawn for it goes in the window that
    // owns it, next to the menu
    while (window != null
        && !(window instanceof java.awt.Frame || window instanceof java.awt.Dialog)
        && window.getOwner() != null) {
      window = window.getOwner();
    }
    return window == null ? null : of(window);
  }

  void setBar(GuidePane pane) {
    if (bar != null) {
      remove(bar);
    }
    bar = pane;
    if (pane != null) {
      pane.applyComponentOrientation(host.getComponentOrientation());
      add(pane);
    }
    refresh();
  }

  GuidePane bar() {
    return bar;
  }

  /** Points at a component: its outline, and a callout next to it when there is a text. */
  void point(Component component, GuidePane callout, boolean dimRest, boolean pulsing) {
    point(component, callout, dimRest, pulsing, null, false, null);
  }

  /**
   * Points at a component or at a place inside it.
   *
   * @param place a place inside the component, or null for the whole of it
   * @param drawnPointer true to draw a pointer that travels to the target
   * @param whenCleared what to undo when the caption goes, or null
   */
  void point(
      Component component,
      GuidePane callout,
      boolean dimRest,
      boolean pulsing,
      Spot place,
      boolean drawnPointer,
      Runnable whenCleared) {
    // a caption that follows a dimmed one keeps the shade: only the first one fades in
    boolean shaded = dim && dimAlpha > 0f;
    clearPoint();
    anchor = component;
    spot = place;
    pointer = drawnPointer || (place != null && place.to() != null);
    release = whenCleared;
    if (pointer) {
      travelFrom = lastCenter;
      motionStart = System.currentTimeMillis();
      arrived = false;
      motion.start();
    }
    dim = dimRest;
    if (dimRest && !shaded) {
      dimAlpha = 0f;
      dimStart = System.currentTimeMillis();
      fade.start();
    } else if (dimRest) {
      dimAlpha = 1f;
    }
    pulse = pulsing ? PULSE_FRAMES * 2 : 0;
    bubble = callout;
    if (callout != null) {
      callout.applyComponentOrientation(host.getComponentOrientation());
      add(callout);
    }
    refresh();
  }

  void clearPoint() {
    if (bubble != null) {
      remove(bubble);
    }
    bubble = null;
    anchor = null;
    spot = null;
    pointer = false;
    motion.stop();
    Runnable undo = release;
    release = null;
    if (undo != null) {
      undo.run();
    }
    dim = false;
    fade.stop();
    pulse = 0;
    target = null;
    refresh();
  }

  /** One frame of the drawn pointer; the timer stops once it rests. */
  private void move() {
    long elapsed = System.currentTimeMillis() - motionStart;
    boolean drag = spot != null && spot.to() != null;
    if (!drag && elapsed >= TRAVEL_MS) {
      if (!arrived) {
        // the pointer is there: the outline answers as a press would
        arrived = true;
        pulse = Math.max(pulse, PULSE_FRAMES * 2);
      }
      motion.stop();
    } else if (drag && elapsed >= (long) DRAG_LOOPS * (DRAG_MS + DRAG_REST_MS)) {
      motion.stop();
    }
    repaint();
  }

  private static Point center(Rectangle r) {
    return new Point(r.x + r.width / 2, r.y + r.height / 2);
  }

  /** The offset of the anchor in this overlay, through the screen: a popup is not a child of it. */
  private Point anchorOffset() {
    Point origin = anchor.getLocationOnScreen();
    Point mine = getLocationOnScreen();
    return new Point(origin.x - mine.x, origin.y - mine.y);
  }

  private void paintPointer(Graphics2D g2) {
    long elapsed = System.currentTimeMillis() - motionStart;
    boolean drag = spot != null && spot.to() != null;
    Point from;
    Point to;
    float progress;
    if (drag) {
      Point end = spot.to().get();
      if (end == null) {
        return;
      }
      Point offset = anchorOffset();
      from = center(target);
      to = new Point(offset.x + end.x, offset.y + end.y);
      long cycle = (long) DRAG_MS + DRAG_REST_MS;
      boolean over = elapsed >= DRAG_LOOPS * cycle;
      progress = over ? 1f : Math.min(1f, (elapsed % cycle) / (float) DRAG_MS);
    } else {
      to = center(target);
      from = travelFrom == null ? new Point(getWidth() / 2, getHeight() / 2) : travelFrom;
      progress = Math.min(1f, elapsed / (float) TRAVEL_MS);
    }
    float eased = drag ? progress : ColorLayerUI.easeOutCubic(progress);
    float x = from.x + (to.x - from.x) * eased;
    float y = from.y + (to.y - from.y) * eased;
    if (drag) {
      // what the drag has drawn so far, then the button held down under the pointer
      g2.setColor(ACCENT);
      g2.setStroke(new BasicStroke(GuiUtils.getScaleLength(2f)));
      g2.draw(new java.awt.geom.Line2D.Float(from.x, from.y, x, y));
      float dot = GuiUtils.getScaleLength(5f);
      g2.fill(new Ellipse2D.Float(x - dot, y - dot, 2 * dot, 2 * dot));
    }
    float unit = GuiUtils.getScaleLength(1.5f);
    float[][] arrow = {{0, 0}, {0, 16}, {4, 12}, {7, 19}, {9.5f, 18}, {6.5f, 11}, {11.5f, 11}};
    java.awt.geom.Path2D.Float shape = new java.awt.geom.Path2D.Float();
    for (int i = 0; i < arrow.length; i++) {
      float px = x + arrow[i][0] * unit;
      float py = y + arrow[i][1] * unit;
      if (i == 0) {
        shape.moveTo(px, py);
      } else {
        shape.lineTo(px, py);
      }
    }
    shape.closePath();
    g2.setColor(Color.WHITE);
    g2.fill(shape);
    g2.setColor(Color.BLACK);
    g2.setStroke(new BasicStroke(GuiUtils.getScaleLength(1.2f)));
    g2.draw(shape);
  }

  private void fade() {
    float progress =
        Math.min(
            1f, (System.currentTimeMillis() - dimStart) / (float) ColorLayerUI.ANIMATION_DURATION);
    dimAlpha = ColorLayerUI.easeOutCubic(progress);
    if (progress >= 1f) {
      fade.stop();
    }
    repaint();
  }

  /**
   * Shows a short message at the bottom of a component for a while, as {@code ViewNotification}
   * asks: no focus taken, nothing to answer, the mouse goes through.
   */
  void notice(Component over, String message, int millis) {
    clearNotice();
    JLabel label =
        new JLabel(message) {
          @Override
          protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int arc = GuiUtils.getScaleLength(10);
            g2.setColor(GuidePane.BACKGROUND);
            g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
            g2.setColor(GuidePane.BORDER);
            g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
            g2.dispose();
            super.paintComponent(g);
          }
        };
    label.setOpaque(false);
    label.setForeground(GuidePane.FOREGROUND);
    label.setBorder(
        BorderFactory.createEmptyBorder(
            GuiUtils.getScaleLength(6),
            GuiUtils.getScaleLength(12),
            GuiUtils.getScaleLength(6),
            GuiUtils.getScaleLength(12)));
    label.applyComponentOrientation(host.getComponentOrientation());
    notice = label;
    noticeOver = over;
    add(label);
    noticeTimer = new Timer(millis, _ -> clearNotice());
    noticeTimer.setRepeats(false);
    noticeTimer.start();
    refresh();
  }

  private void clearNotice() {
    if (noticeTimer != null) {
      noticeTimer.stop();
      noticeTimer = null;
    }
    if (notice != null) {
      remove(notice);
      notice = null;
      noticeOver = null;
      refresh();
    }
  }

  boolean isPointing() {
    return anchor != null;
  }

  /** Lays the panes again after their content changed. */
  void refresh() {
    boolean used = bar != null || anchor != null || notice != null;
    if (used && getParent() == null) {
      host.add(this, LAYER);
      setBounds(0, 0, host.getWidth(), host.getHeight());
    }
    if (!used && getParent() != null) {
      host.remove(this);
      host.repaint();
    }
    if (anchor != null) {
      tracker.start();
    } else {
      tracker.stop();
    }
    target = targetBounds();
    revalidate();
    doLayout();
    repaint();
  }

  /** The target moved with the layout, or went away: follow it. */
  private void track() {
    Rectangle now = targetBounds();
    Rectangle menus = openMenus();
    boolean moved =
        (now == null ? target != null : !now.equals(target))
            || !java.util.Objects.equals(menus, covered);
    if (moved) {
      target = now;
      covered = menus;
      doLayout();
    }
    if (moved || pulse > 0) {
      if (pulse > 0) {
        pulse--;
      }
      repaint();
    }
  }

  /**
   * The place the open menus take in this overlay, null when none is open. A menu is drawn above
   * the overlay, so a callout under it would be hidden.
   */
  private Rectangle openMenus() {
    if (!isShowing()) {
      return null;
    }
    Rectangle all = null;
    Point mine = getLocationOnScreen();
    for (javax.swing.MenuElement element :
        javax.swing.MenuSelectionManager.defaultManager().getSelectedPath()) {
      if (element instanceof javax.swing.JPopupMenu popup && popup.isShowing()) {
        Point at = popup.getLocationOnScreen();
        Rectangle r =
            new Rectangle(at.x - mine.x, at.y - mine.y, popup.getWidth(), popup.getHeight());
        all = all == null ? r : all.union(r);
      }
    }
    return all;
  }

  private Rectangle targetBounds() {
    if (anchor == null || !anchor.isShowing() || !isShowing()) {
      return null;
    }
    Point offset = anchorOffset();
    Rectangle bounds;
    if (spot == null) {
      bounds = new Rectangle(offset.x, offset.y, anchor.getWidth(), anchor.getHeight());
    } else {
      Point at = spot.at().get();
      // a place scrolled or zoomed out of its component is not on screen
      if (at == null || !new Rectangle(anchor.getSize()).contains(at)) {
        return null;
      }
      int radius = GuiUtils.getScaleLength(18);
      bounds =
          new Rectangle(offset.x + at.x - radius, offset.y + at.y - radius, 2 * radius, 2 * radius);
    }
    Rectangle seen = bounds.intersection(new Rectangle(0, 0, getWidth(), getHeight()));
    if (!seen.isEmpty()) {
      lastCenter = center(seen);
    }
    return seen;
  }

  @Override
  public void doLayout() {
    int margin = GuiUtils.getScaleLength(24);
    if (bar != null) {
      int width =
          Math.min(
              Math.max(GuiUtils.getScaleLength(420), bar.naturalWidth()),
              Math.min(GuiUtils.getScaleLength(820), getWidth() - 2 * margin));
      Dimension size = bar.fit(Math.max(GuiUtils.getScaleLength(200), width));
      bar.setBounds(
          (getWidth() - size.width) / 2,
          getHeight() - size.height - margin,
          size.width,
          size.height);
    }
    if (notice != null) {
      Dimension size = notice.getPreferredSize();
      Rectangle over =
          noticeOver != null && noticeOver.isShowing() && noticeOver.getParent() != null
              ? SwingUtilities.convertRectangle(
                  noticeOver.getParent(), noticeOver.getBounds(), this)
              : new Rectangle(0, 0, getWidth(), getHeight());
      int width = Math.min(size.width, Math.max(GuiUtils.getScaleLength(60), over.width - margin));
      notice.setBounds(
          over.x + Math.max(0, (over.width - width) / 2),
          over.y + over.height - size.height - margin,
          width,
          size.height);
    }
    if (bubble != null) {
      int width =
          Math.min(
              Math.min(GuiUtils.getScaleLength(380), bubble.naturalWidth()),
              Math.max(GuiUtils.getScaleLength(160), getWidth() - 2 * margin));
      Dimension size = bubble.fit(width);
      bubble.setBounds(place(size));
      bubble.setVisible(target != null);
    }
  }

  /**
   * Where the callout goes: under its target when there is room, else above, else beside it, and
   * inside the window in every case. It never covers the target unless the window leaves no place.
   */
  private Rectangle place(Dimension size) {
    if (target == null) {
      return new Rectangle(0, 0, size.width, size.height);
    }
    int gap = GuiUtils.getScaleLength(14);
    int edge = GuiUtils.getScaleLength(8);
    int floor = bar == null ? getHeight() - edge : bar.getY() - edge;
    if (covered != null && covered.intersects(target)) {
      // an entry of an open menu: beside the menus, at the height of the entry, else under them
      int beside =
          Math.clamp(
              (long) target.y + (target.height - size.height) / 2,
              edge,
              Math.max(edge, floor - size.height));
      if (covered.x + covered.width + gap + size.width <= getWidth() - edge) {
        return new Rectangle(covered.x + covered.width + gap, beside, size.width, size.height);
      }
      if (covered.x - gap - size.width >= edge) {
        return new Rectangle(covered.x - gap - size.width, beside, size.width, size.height);
      }
      int under = Math.clamp(covered.x, edge, Math.max(edge, getWidth() - size.width - edge));
      if (covered.y + covered.height + gap + size.height <= floor) {
        return new Rectangle(under, covered.y + covered.height + gap, size.width, size.height);
      }
    }
    int band = GuiUtils.getScaleLength(56);
    if (target.x + target.width <= band || target.x >= getWidth() - band) {
      // a button of the icon bar along an edge of the window: beside it, so the callout does not
      // cover the buttons above and under it
      int level =
          Math.clamp(
              (long) target.y + (target.height - size.height) / 2,
              edge,
              Math.max(edge, floor - size.height));
      if (target.x + target.width + gap + size.width <= getWidth() - edge) {
        return new Rectangle(target.x + target.width + gap, level, size.width, size.height);
      }
      if (target.x - gap - size.width >= edge) {
        return new Rectangle(target.x - gap - size.width, level, size.width, size.height);
      }
    }
    int centered = target.x + (target.width - size.width) / 2;
    int x = Math.clamp(centered, edge, Math.max(edge, getWidth() - size.width - edge));
    int middle = target.y + (target.height - size.height) / 2;
    int y = Math.clamp(middle, edge, Math.max(edge, floor - size.height));
    if (target.y + target.height + gap + size.height <= floor) {
      return new Rectangle(x, target.y + target.height + gap, size.width, size.height);
    }
    if (target.y - gap - size.height >= edge) {
      return new Rectangle(x, target.y - gap - size.height, size.width, size.height);
    }
    if (target.x + target.width + gap + size.width <= getWidth() - edge) {
      return new Rectangle(target.x + target.width + gap, y, size.width, size.height);
    }
    if (target.x - gap - size.width >= edge) {
      return new Rectangle(target.x - gap - size.width, y, size.width, size.height);
    }
    // a target as large as the window (a pane, a view): inside it, at the top
    return new Rectangle(x, Math.max(edge, target.y + gap), size.width, size.height);
  }

  /** Only the panes take the mouse: everything else goes to the viewer under the overlay. */
  @Override
  public boolean contains(int x, int y) {
    for (Component child : getComponents()) {
      if (child != notice && child.isVisible() && child.getBounds().contains(x, y)) {
        return true;
      }
    }
    return false;
  }

  @Override
  protected void paintComponent(Graphics g) {
    if (target == null || target.isEmpty()) {
      return;
    }
    Graphics2D g2 = (Graphics2D) g.create();
    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    int arc = GuiUtils.getScaleLength(8);
    int grow = GuiUtils.getScaleLength(3);
    // a place in an image is a ring, a thing of the interface a frame
    java.awt.geom.RectangularShape outline =
        spot != null
            ? new Ellipse2D.Float(target.x, target.y, target.width - 1f, target.height - 1f)
            : new RoundRectangle2D.Float(
                target.x - (float) grow,
                target.y - (float) grow,
                target.width + 2f * grow - 1,
                target.height + 2f * grow - 1,
                arc,
                arc);
    if (dim) {
      Area rest = new Area(new Rectangle(0, 0, getWidth(), getHeight()));
      rest.subtract(new Area(outline));
      g2.setColor(new Color(0, 0, 0, Math.round(DIM.getAlpha() * dimAlpha)));
      g2.fill(rest);
    }
    g2.setColor(ACCENT);
    g2.setStroke(new BasicStroke(GuiUtils.getScaleLength(2.5f)));
    g2.draw(outline);
    if (pulse > 0) {
      // a ring that widens and fades, twice
      float phase = 1f - (pulse % PULSE_FRAMES) / (float) PULSE_FRAMES;
      float spread = GuiUtils.getScaleLength(14f) * phase;
      g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.7f * (1f - phase)));
      float rx = (float) outline.getX() - spread;
      float ry = (float) outline.getY() - spread;
      float rw = (float) outline.getWidth() + 2 * spread;
      float rh = (float) outline.getHeight() + 2 * spread;
      g2.draw(
          spot != null
              ? new Ellipse2D.Float(rx, ry, rw, rh)
              : new RoundRectangle2D.Float(rx, ry, rw, rh, arc + spread, arc + spread));
      g2.setComposite(AlphaComposite.SrcOver);
    }
    if (bubble != null && bubble.isVisible()) {
      paintTail(g2, bubble.getBounds());
    }
    if (pointer) {
      paintPointer(g2);
    }
    g2.dispose();
  }

  /** The small triangle that ties a callout to its target, on the side that faces it. */
  private void paintTail(Graphics2D g2, Rectangle box) {
    int half = GuiUtils.getScaleLength(7);
    int cx =
        Math.clamp(
            (long) target.x + target.width / 2, box.x + 2 * half, box.x + box.width - 2 * half);
    int cy =
        Math.clamp(
            (long) target.y + target.height / 2, box.y + 2 * half, box.y + box.height - 2 * half);
    Polygon tail = new Polygon();
    if (box.y >= target.y + target.height) {
      tail.addPoint(cx - half, box.y + 1);
      tail.addPoint(cx + half, box.y + 1);
      tail.addPoint(cx, box.y - half);
    } else if (box.y + box.height <= target.y) {
      tail.addPoint(cx - half, box.y + box.height - 1);
      tail.addPoint(cx + half, box.y + box.height - 1);
      tail.addPoint(cx, box.y + box.height + half);
    } else if (box.x >= target.x + target.width) {
      tail.addPoint(box.x + 1, cy - half);
      tail.addPoint(box.x + 1, cy + half);
      tail.addPoint(box.x - half, cy);
    } else if (box.x + box.width <= target.x) {
      tail.addPoint(box.x + box.width - 1, cy - half);
      tail.addPoint(box.x + box.width - 1, cy + half);
      tail.addPoint(box.x + box.width + half, cy);
    } else {
      return;
    }
    g2.setColor(GuidePane.BACKGROUND);
    g2.fill(tail);
    g2.setColor(GuidePane.BORDER);
    g2.setStroke(new BasicStroke(1f));
    g2.drawLine(tail.xpoints[0], tail.ypoints[0], tail.xpoints[2], tail.ypoints[2]);
    g2.drawLine(tail.xpoints[1], tail.ypoints[1], tail.xpoints[2], tail.ypoints[2]);
  }
}
