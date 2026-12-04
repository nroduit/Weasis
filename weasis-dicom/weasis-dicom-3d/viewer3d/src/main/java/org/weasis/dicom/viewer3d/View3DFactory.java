/*
 * Copyright (c) 2012 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.viewer3d;

import java.awt.Component;
import java.awt.Window;
import java.util.List;
import javax.swing.Action;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.pf4j.Extension;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.command.CommandContext;
import org.weasis.core.api.explorer.DataExplorerView;
import org.weasis.core.api.explorer.model.DataExplorerModel;
import org.weasis.core.api.gui.layout.MigCell;
import org.weasis.core.api.gui.layout.MigLayoutModel;
import org.weasis.core.api.gui.util.ActionW;
import org.weasis.core.api.gui.util.ComboItemListener;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.gui.util.WinUtil;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.service.AuditLog;
import org.weasis.core.api.service.WProperties;
import org.weasis.core.api.util.GraphicsInfo;
import org.weasis.core.api.util.ResourceUtil;
import org.weasis.core.api.util.ResourceUtil.ActionIcon;
import org.weasis.core.ui.editor.PromptPolicy;
import org.weasis.core.ui.editor.SeriesViewer;
import org.weasis.core.ui.editor.SeriesViewerFactory;
import org.weasis.core.ui.editor.ViewerOpenOptions;
import org.weasis.core.ui.editor.image.ImageViewerPlugin;
import org.weasis.core.ui.editor.image.ImageViewerPlugin.LayoutModel;
import org.weasis.core.ui.pref.PreferenceDialog;
import org.weasis.core.ui.util.ColorLayerUI;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.codec.DicomMediaIO;
import org.weasis.dicom.explorer.main.DicomExplorer;
import org.weasis.dicom.viewer2d.EventManager;
import org.weasis.dicom.viewer3d.gl.Gl;
import org.weasis.dicom.viewer3d.gl.GlRuntime;
import org.weasis.dicom.viewer3d.gl.GlThread;
import org.weasis.dicom.viewer3d.vr.DicomVolTexture;
import org.weasis.plugin.SingletonExtension;

@Extension
@SingletonExtension
public class View3DFactory implements SeriesViewerFactory {
  private static final Logger LOGGER = LoggerFactory.getLogger(View3DFactory.class);

  public static final String NAME = Messages.getString("3d.viewer");

  public static final String P_DEFAULT_LAYOUT = "volume.default.layout";
  public static final String P_OPENGL_ENABLE = "opengl.enable";
  public static final String P_OPENGL_PREV_INIT = "opengl.prev.init";

  /**
   * System property / preference key that forces the FBO-based fragment-shader path even when
   * compute shaders are available (OpenGL >= 4.3). Useful for testing the OpenGL 3.3 fallback on
   * any platform.
   *
   * <p>Set via JVM argument: {@code -Dweasis.3d.force.fbo=true}
   */
  public static final String P_FORCE_FBO = "weasis.3d.force.fbo"; // NON-NLS

  private static OpenGLInfo openGLInfo;

  public View3DFactory() {
    LOGGER.info("3D Viewer is activated");
    WProperties prefs = GuiUtils.getUICore().getLocalPersistence();
    if (GuiUtils.getUICore().getSystemPreferences().getBooleanProperty("weasis.force.3d", false)) {
      prefs.putBooleanProperty(P_OPENGL_PREV_INIT, true);
      prefs.putBooleanProperty(P_OPENGL_ENABLE, true);
    }

    boolean openglPrevInit = prefs.getBooleanProperty(P_OPENGL_PREV_INIT, true);
    if (!openglPrevInit && isOpenglEnable()) {
      LOGGER.info("Do not enable OpenGL because of the last initialization has failed.");
      prefs.putBooleanProperty(P_OPENGL_ENABLE, false);
    }

    if (isOpenglEnable()) {
      getOpenGLInfo();
    }
  }

  @Override
  public Icon getIcon() {
    return ResourceUtil.getIcon(ActionIcon.VOLUME);
  }

  @Override
  public String getViewerTypeId() {
    return "3d"; // NON-NLS
  }

  @Override
  public String getUIName() {
    return NAME;
  }

  @Override
  public String getDescription() {
    return NAME;
  }

  public static MigLayoutModel getDefaultMigLayoutModel() {
    String defLayout =
        GuiUtils.getUICore().getSystemPreferences().getProperty(View3DFactory.P_DEFAULT_LAYOUT);
    if (StringUtil.hasText(defLayout)) {
      return View3DContainer.LAYOUT_LIST.stream()
          .filter(g -> defLayout.equals(g.getId()))
          .findFirst()
          .orElse(View3DContainer.VIEWS_vr);
    }
    return View3DContainer.VIEWS_vr;
  }

  @Override
  public SeriesViewer createSeriesViewer(ViewerOpenOptions options, DataExplorerModel model) {
    if (isOpenglEnable()) {
      ComboItemListener<MigLayoutModel> layoutAction =
          EventManager.getInstance().getAction(ActionW.LAYOUT).orElse(null);
      LayoutModel layout =
          ImageViewerPlugin.getLayoutModel(options, getDefaultMigLayoutModel(), layoutAction);
      View3DContainer instance =
          new View3DContainer(layout.model(), layout.uid(), getUIName(), getIcon(), null);
      instance.setPromptPolicy(options == null ? PromptPolicy.ASK : options.promptPolicy());
      ImageViewerPlugin.registerInDataExplorerModel(model, instance);
      return instance;
    }

    if (CommandContext.isBound()) {
      // a command answers the refusal; a modal dialog would hold it on a screen nobody watches
      throw new IllegalStateException(OPENGL_UNAVAILABLE);
    }
    showOpenglErrorMessage(GuiUtils.getUICore().getCenterWorkspace());
    return null;
  }

  public static int getViewTypeNumber(MigLayoutModel layout, Class<?> defaultClass) {
    int val = 0;
    if (layout != null && defaultClass != null) {
      for (MigCell cell : layout.getCells()) {
        try {
          Class<?> clazz = Class.forName(cell.type());
          if (defaultClass.isAssignableFrom(clazz)) {
            val++;
          }
        } catch (Exception e) {
          LOGGER.error("Checking view", e);
        }
      }
    }
    return val;
  }

  public static void closeSeriesViewer(View3DContainer view3dContainer) {
    // Unregister the PropertyChangeListener
    DataExplorerView dicomView = GuiUtils.getUICore().getExplorerPlugin(DicomExplorer.NAME);
    if (dicomView != null) {
      dicomView.getDataExplorerModel().removePropertyChangeListener(view3dContainer);
    }
    if (view3dContainer.volumeBuilder != null) {
      try {
        DicomVolTexture retired = view3dContainer.volumeBuilder.getVolTexture();
        GlRuntime.submit(retired::destroy);
      } catch (Exception e) {
        LOGGER.error("Closing viewer", e);
      }
    }
  }

  @Override
  public boolean canReadMimeType(String mimeType) {
    return DicomMediaIO.SERIES_MIMETYPE.equals(mimeType);
  }

  @Override
  public boolean isViewerCreatedByThisFactory(SeriesViewer viewer) {
    return viewer instanceof View3DContainer;
  }

  @Override
  public int getLevel() {
    return 10;
  }

  @Override
  public boolean canAddSeries() {
    return false;
  }

  @Override
  public boolean canExternalizeSeries() {
    return true;
  }

  @Override
  public boolean canReadSeries(MediaSeries<?> series) {
    return series != null && series.isSuitableFor3d();
  }

  @Override
  public List<Action> getOpenActions() {
    return null;
  }

  public static OpenGLInfo getOpenGLInfo() {
    if (openGLInfo == null && isOpenglEnable()) {
      WProperties localPersistence = GuiUtils.getUICore().getLocalPersistence();
      localPersistence.putBooleanProperty(P_OPENGL_PREV_INIT, false);
      try {
        initOpenGLInfo();
      } catch (Throwable e) {
        localPersistence.putBooleanProperty(P_OPENGL_ENABLE, false);
        LOGGER.error("Cannot get basic OpenGL information");
      }
    }
    return openGLInfo;
  }

  public static int getMax3dTextureSize() {
    boolean previous =
        GuiUtils.getUICore().getLocalPersistence().getBooleanProperty(P_OPENGL_PREV_INIT, true);
    if (previous) {
      OpenGLInfo info = getOpenGLInfo();
      if (info != null) {
        return info.max3dTextureSize();
      }
    }
    return 512;
  }

  private static void initOpenGLInfo() {
    WProperties localPersistence = GuiUtils.getUICore().getLocalPersistence();
    try {
      long startTime = System.currentTimeMillis();
      LOGGER.info("Checking 3D capabilities");
      GlThread glThread = GlRuntime.thread();
      openGLInfo =
          glThread.invokeAndWait(
              gl -> {
                String version = gl.glGetString(Gl.GL_VERSION);
                return new OpenGLInfo(
                    StringUtil.hasText(version) ? version : "0",
                    glThread.context().description(),
                    gl.glGetString(Gl.GL_VENDOR),
                    gl.glGetString(Gl.GL_RENDERER),
                    gl.glGetInteger(Gl.GL_MAX_3D_TEXTURE_SIZE));
              });
      GraphicsInfo.set(
          openGLInfo.vendor(),
          openGLInfo.renderer(),
          openGLInfo.shortVersion(),
          openGLInfo.looksSoftware());
      LOGGER.info(
          "{} 3D initialization, type:INIT time:{}",
          AuditLog.MARKER_PERF,
          (System.currentTimeMillis() - startTime));
      localPersistence.putBooleanProperty(P_OPENGL_PREV_INIT, true);
      // version() carries the context description, which already names the vendor, the renderer
      // and the binding it was obtained through.
      LOGGER.info("Video card for OpenGL: {}", openGLInfo.version());
      if (!openGLInfo.isVersionCompliant()) {
        throw new IllegalStateException(
            "OpenGL %s is below the minimum required version 3.3"
                .formatted(openGLInfo.shortVersion()));
      }
      if (!openGLInfo.isComputeShaderCapable()) {
        LOGGER.info(
            "OpenGL {} does not support compute shaders (requires 4.3). Using FBO-based fragment shader fallback.",
            openGLInfo.shortVersion());
      }
      if (openGLInfo.looksSoftware()) {
        throw new IllegalStateException(
            "The OpenGL renderer seems to be a software renderer without real GPU: "
                + openGLInfo.renderer());
      }
    } catch (Exception e) {
      localPersistence.putBooleanProperty(P_OPENGL_ENABLE, false);
      localPersistence.putBooleanProperty(P_OPENGL_PREV_INIT, false);
      LOGGER.error("Cannot init OpenGL", e);
    }
  }

  /** What a command answers when it asks for volume rendering on a machine without OpenGL. */
  static final String OPENGL_UNAVAILABLE =
      "Volume rendering needs OpenGL, which is not available here (see view3d:info)"; // NON-NLS

  public static boolean isOpenglEnable() {
    return GuiUtils.getUICore().getLocalPersistence().getBooleanProperty(P_OPENGL_ENABLE, true);
  }

  /**
   * Returns {@code true} when the FBO-based fragment-shader fallback should be used regardless of
   * the actual OpenGL version. This is controlled by:
   *
   * <ul>
   *   <li>The JVM system property {@code -Dweasis.3d.force.fbo=true}, or
   *   <li>The local persistence preference {@value P_FORCE_FBO}.
   * </ul>
   *
   * Use this to test the macOS fallback path on a machine that has OpenGL 4.3+.
   */
  public static boolean isFboForced() {
    if (Boolean.getBoolean(P_FORCE_FBO)) {
      return true;
    }
    return GuiUtils.getUICore().getLocalPersistence().getBooleanProperty(P_FORCE_FBO, false);
  }

  /** Tells the user that OpenGL is missing; says nothing inside a command, which answers it. */
  public static void showOpenglErrorMessage(Component parent) {
    if (CommandContext.isBound()) {
      LOGGER.info(OPENGL_UNAVAILABLE);
      return;
    }
    String msg = Messages.getString("opengl.error.msg");
    JButton prefButton = new JButton(Messages.getString("check.in.preferences"));
    prefButton.addActionListener(
        e -> {
          SwingUtilities.getWindowAncestor(prefButton).dispose();
          Window win = GuiUtils.getUICore().getApplicationWindow();
          ColorLayerUI layer = ColorLayerUI.createTransparentLayerUI(win);
          PreferenceDialog dialog = new PreferenceDialog(win);
          dialog.showPage(NAME);
          ColorLayerUI.showCenterScreen(dialog, layer);
        });
    JPanel panel =
        GuiUtils.getVerticalBoxLayoutPanel(GuiUtils.getScaleLength(7), new JLabel(msg), prefButton);
    JOptionPane.showMessageDialog(
        WinUtil.getValidComponent(parent),
        panel,
        Messages.getString("opengl.error"),
        JOptionPane.ERROR_MESSAGE);
  }
}
