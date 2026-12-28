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
import org.weasis.core.api.gui.util.AppProperties;
import org.weasis.core.api.gui.util.ComboItemListener;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.gui.util.WinUtil;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.service.AuditLog;
import org.weasis.core.api.service.WProperties;
import org.weasis.core.api.setting.SettingsFileStore;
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

  /** The choice of the user; whether the machine is up to it is found at each launch. */
  static final String P_OPENGL_ENABLE = "opengl.enable"; // NON-NLS

  /** Not written anymore, see {@link OpenGLStartGuard#migrate}. */
  static final String P_OPENGL_PREV_INIT = "opengl.prev.init"; // NON-NLS

  /**
   * System property / preference key that forces the FBO-based fragment-shader path even when
   * compute shaders are available (OpenGL >= 4.3). Useful for testing the OpenGL 3.3 fallback on
   * any platform.
   *
   * <p>Set via JVM argument: {@code -Dweasis.3d.force.fbo=true}
   */
  public static final String P_FORCE_FBO = "weasis.3d.force.fbo"; // NON-NLS

  // Several threads may create the factory at the same time: guarded by the class
  private static OpenGLInfo openGLInfo;
  private static boolean prepared;
  private static boolean probed;

  public View3DFactory() {
    LOGGER.info("3D Viewer is activated");
    getOpenGLInfo();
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
    showOpenglErrorMessage(GuiUtils.getUICore().getActiveWindow());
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

  /**
   * The graphics adapter, looked for once per launch; null when the user disabled 3D or when no
   * OpenGL context could be created. See {@link #isOpenglEnable()} for whether it can be used.
   */
  public static synchronized OpenGLInfo getOpenGLInfo() {
    prepare();
    if (!probed && isEnabledByUser()) {
      probed = true;
      probe();
    }
    return openGLInfo;
  }

  private static void prepare() {
    if (prepared) {
      return;
    }
    prepared = true;
    WProperties prefs = GuiUtils.getUICore().getLocalPersistence();
    OpenGLStartGuard.migrate(prefs);
    if (GuiUtils.getUICore().getSystemPreferences().getBooleanProperty("weasis.force.3d", false)) {
      OpenGLStartGuard.reset(prefs);
      prefs.putBooleanProperty(P_OPENGL_ENABLE, true);
    }
  }

  public static int getMax3dTextureSize() {
    OpenGLInfo info = getOpenGLInfo();
    return info == null ? 512 : info.max3dTextureSize();
  }

  private static void probe() {
    WProperties prefs = GuiUtils.getUICore().getLocalPersistence();
    String environment =
        AppProperties.WEASIS_VERSION + " / " + System.getProperty("os.version"); // NON-NLS
    if (!OpenGLStartGuard.begin(prefs, environment)) {
      LOGGER.warn(
          "OpenGL is not started: the last {} starts did not finish",
          OpenGLStartGuard.MAX_UNFINISHED);
      return;
    }
    // On disk before the driver is called: a crash leaves no other trace
    save(prefs);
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
      // version() carries the context description, which already names the vendor, the renderer
      // and the binding it was obtained through.
      LOGGER.info("Video card for OpenGL: {}", openGLInfo.version());
      if (!openGLInfo.isSufficient()) {
        LOGGER.warn(
            "3D is not available: it needs a graphics card with OpenGL 3.3, not {} ({})",
            openGLInfo.renderer(),
            openGLInfo.shortVersion());
      } else if (!openGLInfo.isComputeShaderCapable()) {
        LOGGER.info(
            "OpenGL {} does not support compute shaders (requires 4.3). Using FBO-based fragment shader fallback.",
            openGLInfo.shortVersion());
      }
    } catch (Exception | LinkageError e) {
      LOGGER.error("Cannot init OpenGL", e);
    }
    OpenGLStartGuard.reset(prefs);
    save(prefs);
  }

  private static void save(WProperties prefs) {
    SettingsFileStore.machine().store(AppProperties.CORE_PLUGIN_ID, "", prefs);
    SettingsFileStore.machine().flushAll();
  }

  /** What a command answers when it asks for volume rendering on a machine without OpenGL. */
  static final String OPENGL_UNAVAILABLE =
      "Volume rendering needs OpenGL, which is not available here (see view3d:info)"; // NON-NLS

  /** Whether 3D can be used: the user did not disable it and the machine meets the minimum. */
  public static boolean isOpenglEnable() {
    OpenGLInfo info = getOpenGLInfo();
    return info != null && info.isSufficient() && isEnabledByUser();
  }

  /** The choice of the user alone, whatever the machine. */
  public static boolean isEnabledByUser() {
    return GuiUtils.getUICore().getLocalPersistence().getBooleanProperty(P_OPENGL_ENABLE, true);
  }

  /** Enabling 3D looks for the adapter again; one below the minimum is still refused. */
  public static synchronized void setEnabledByUser(boolean enabled) {
    WProperties prefs = GuiUtils.getUICore().getLocalPersistence();
    prefs.putBooleanProperty(P_OPENGL_ENABLE, enabled);
    if (enabled && (openGLInfo == null || !openGLInfo.isSufficient())) {
      OpenGLStartGuard.reset(prefs);
      probed = false;
    }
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
          Window win = GuiUtils.getUICore().getActiveWindow();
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
