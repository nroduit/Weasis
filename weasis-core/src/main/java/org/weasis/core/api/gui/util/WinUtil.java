/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.api.gui.util;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.Frame;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.Window;
import javax.swing.JFrame;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import org.weasis.core.api.util.Bundles;
import org.weasis.core.util.StringUtil;

/** The Class WinUtil. */
public class WinUtil {

  private WinUtil() {}

  /**
   * Tells the user that an action failed: the translated sentence first, then the detail of the
   * failure, which is often technical and in English.
   *
   * @param message what failed, a translated text without a final period
   */
  public static void showError(Component parent, String title, String message, Throwable failure) {
    JOptionPane.showMessageDialog(
        parent, message + "\n" + detail(failure), title, JOptionPane.ERROR_MESSAGE);
  }

  /** What failed and the detail of the failure on one line, for a status label. */
  public static String errorLine(String message, Throwable failure) {
    return Bundles.labeled(message, detail(failure));
  }

  /** The message of the failure, translated when it has a translation, or the name of its type. */
  static String detail(Throwable failure) {
    String detail = failure.getLocalizedMessage();
    return StringUtil.hasText(detail) ? detail : failure.getClass().getSimpleName();
  }

  public static JFrame getParentJFrame(Component c) {
    return getParentOfClass(c, JFrame.class);
  }

  public static Frame getParentFrame(Component c) {
    return getParentOfClass(c, Frame.class);
  }

  public static Dialog getParentDialog(Component c) {
    return getParentOfClass(c, Dialog.class);
  }

  public static Component getValidComponent(Component c) {
    if (c != null && c.isDisplayable()) {
      return c;
    }
    return GuiUtils.getUICore().getActiveWindow();
  }

  public static Window getParentWindow(Component c) {
    return getParentOfClass(c, Window.class);
  }

  @SuppressWarnings("unchecked")
  public static <T> T getParentOfClass(Component comp, Class<T> clazz) {
    if (clazz.isInstance(comp)) {
      return (T) comp;
    }
    Component obj = comp;
    while (obj != null && !clazz.isInstance(obj)) {
      obj = obj.getParent();
    }
    return (T) (obj);
  }

  public static void center(Component component, int i, int j, int k, int l) {
    int i1 = component.getSize().width;
    int j1 = component.getSize().height;
    int k1 = (k - i1) / 2;
    int l1 = (l - j1) / 2;
    int i2 = i + k1;
    int j2 = j + l1;
    Dimension dimension = getScreenSize();
    if (i2 + i1 >= dimension.width) {
      i2 = dimension.width - i1;
    }
    if (j2 + j1 >= dimension.height) {
      j2 = dimension.height - j1;
    }
    if (i2 < 0) {
      i2 = 0;
    }
    if (j2 < 0) {
      j2 = 0;
    }
    component.setLocation(i2, j2);
  }

  public static GraphicsConfiguration getGraphicsDeviceConfig(Point p) {
    GraphicsConfiguration gc = null;
    // Try to find GraphicsConfiguration, that includes mouse
    // pointer position
    GraphicsEnvironment ge = GraphicsEnvironment.getLocalGraphicsEnvironment();
    GraphicsDevice[] gd = ge.getScreenDevices();
    for (GraphicsDevice graphicsDevice : gd) {
      if (graphicsDevice.getType() == GraphicsDevice.TYPE_RASTER_SCREEN) {
        GraphicsConfiguration dgc = graphicsDevice.getDefaultConfiguration();
        if (dgc.getBounds().contains(p)) {
          gc = dgc;
          break;
        }
      }
    }
    return gc;
  }

  /**
   * The bounds of a window restored from its last session on the usable bounds of a screen: kept
   * when at least a quarter of it lies on that screen, then shrunk to the screen and moved whole
   * onto it. Returns null when too little of the window is on the screen.
   */
  public static Rectangle restoredBounds(Rectangle last, Rectangle screen) {
    Rectangle intersection = last.intersection(screen);
    long area = (long) last.width * last.height;
    long visible = intersection.isEmpty() ? 0L : (long) intersection.width * intersection.height;
    if (area <= 0 || visible < 0.25 * area) {
      return null;
    }
    int w = Math.min(last.width, screen.width);
    int h = Math.min(last.height, screen.height);
    int x = Math.max(screen.x, Math.min(last.x, screen.x + screen.width - w));
    int y = Math.max(screen.y, Math.min(last.y, screen.y + screen.height - h));
    return new Rectangle(x, y, w, h);
  }

  /** Whether the component is on a screen taller than wide; false while it is on none. */
  public static boolean isOnPortraitScreen(Component c) {
    GraphicsConfiguration config = c == null ? null : c.getGraphicsConfiguration();
    return config != null && isPortrait(config.getBounds());
  }

  /** Whether an area is taller than wide. */
  public static boolean isPortrait(Rectangle area) {
    return area != null && area.height > area.width;
  }

  public static Rectangle getClosedScreenBound(Rectangle bound) {
    Toolkit toolkit = Toolkit.getDefaultToolkit();
    GraphicsEnvironment ge = GraphicsEnvironment.getLocalGraphicsEnvironment();
    GraphicsDevice[] gd = ge.getScreenDevices();
    Rectangle screenBounds = null;
    Rectangle intersect = null;
    for (GraphicsDevice graphicsDevice : gd) {
      GraphicsConfiguration config = graphicsDevice.getDefaultConfiguration();
      Rectangle b = config.getBounds();
      Rectangle intersection = bound.intersection(b);
      if (intersection.width > 0 && intersection.height > 0) {
        if (intersect == null
            || (intersect.width * intersect.height) < (intersection.width * intersection.height)) {
          Insets inset = toolkit.getScreenInsets(config);
          b.x += inset.left;
          b.y += inset.top;
          b.width -= (inset.left + inset.right);
          b.height -= (inset.top + inset.bottom);

          screenBounds = b;
          intersect = intersection;
        }
      }
    }
    return screenBounds;
  }

  public static void adjustLocationToFitScreen(Component cp, Point p) {
    if (cp == null) {
      return;
    }
    if (p == null) {
      centerOnScreen(cp);
      return;
    }
    Toolkit toolkit = Toolkit.getDefaultToolkit();
    Rectangle screenBounds;
    Insets screenInsets;
    GraphicsConfiguration gc = getGraphicsDeviceConfig(p);
    if (gc != null) {
      // If we have GraphicsConfiguration use it to get
      // screen bounds and insets
      screenInsets = toolkit.getScreenInsets(gc);
      screenBounds = gc.getBounds();
    } else {
      // If we don't have GraphicsConfiguration use primary screen
      // and empty insets
      screenInsets = new Insets(0, 0, 0, 0);
      screenBounds = new Rectangle(toolkit.getScreenSize());
    }
    int scrWidth = screenBounds.width - (screenInsets.left + screenInsets.right);
    int scrHeight = screenBounds.height - (screenInsets.top + screenInsets.bottom);
    Dimension size = cp.getPreferredSize();
    if ((p.x + size.width) > screenBounds.x + scrWidth) {
      p.x = screenBounds.x + scrWidth - (size.width + 2);
    }
    if ((p.y + size.height) > screenBounds.y + scrHeight) {
      p.y = screenBounds.y + scrHeight - (size.height + 2);
    }
    /*
     * Change is made to the desired (X,Y) values, when the PopupMenu is too tall OR too wide for the screen
     */
    if (p.x < screenBounds.x) {
      p.x = screenBounds.x;
    }
    if (p.y < screenBounds.y) {
      p.y = screenBounds.y;
    }
    cp.setLocation(p);
  }

  public static void center(Component component, Point point, Dimension dimension) {
    center(component, point.x, point.y, dimension.width, dimension.height);
  }

  public static void center(Component component, Component component1) {
    if (component1 == null) {
      center(component);
    } else {
      center(component, component1.getLocation(), component1.getSize());
    }
  }

  private static void center(Component component) {
    Container container = component != null ? component.getParent() : null;
    if (container != null) {
      Window window = SwingUtilities.getWindowAncestor(container);
      if (window == null) {
        centerOnScreen(component);
      } else {
        center(component, window);
      }
    }
  }

  public static void centerOnScreen(Component component) {
    Dimension dimension = getScreenSize();
    center(component, 0, 0, dimension.width, dimension.height);
  }

  public static Point translate(Component component, Point point) {
    if (point == null || component == null) {
      return null;
    } else {
      Point point1 = component.getLocationOnScreen();
      point1.translate(point.x, point.y);
      return point1;
    }
  }

  public static Dimension getScreenSize() {
    return Toolkit.getDefaultToolkit().getScreenSize();
  }
}
