/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.video;

import com.formdev.flatlaf.util.SystemInfo;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Graphics;
import java.net.URI;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import net.miginfocom.swing.MigLayout;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.util.ResourceUtil;
import org.weasis.core.api.util.ResourceUtil.ActionIcon;
import org.weasis.dicom.video.player.ExternalPlayers;
import org.weasis.dicom.video.player.ExternalPlayers.Player;
import org.weasis.dicom.video.player.VideoBackends;

/**
 * What a view shows when it cannot play a video: why, what to install or update on this system so
 * that it can, and the way out, a player outside Weasis. VLC is named because it plays every coding
 * of a DICOM video on every system: when it is found on the computer the video opens in it by one
 * click, else the message tells where to get it.
 *
 * <p>The message is in the view, not in a dialog: the layout and the other views stay as they are.
 */
public class VideoFallbackPanel extends JPanel {

  /** Why the view cannot play, which decides what the message advises to install. */
  public enum Cause {
    /** The site keeps the videos out of the views. */
    DISABLED,
    /** Weasis has no player for this system. */
    NO_PLAYER_FOR_SYSTEM,
    /** The video framework of the system is not installed, or too old to be used. */
    NO_FRAMEWORK,
    /** The framework is there but did not play this video: a decoder is missing, or the stream. */
    STREAM
  }

  private static final int WIDTH = 460;

  private final Supplier<MediaSeries<?>> series;
  private final JPanel actions = new JPanel();
  private final JLabel vlcAdvice = new JLabel();

  /**
   * @param series the series of the video, asked when the user opens it outside
   * @param coding the coding of the video as a reader names it (H.264), null when not known
   * @param detail what the framework told, for a support request; may be null
   */
  public VideoFallbackPanel(
      Supplier<MediaSeries<?>> series, Cause cause, String coding, String detail) {
    this.series = series;
    setOpaque(false);
    setLayout(new MigLayout("wrap 1, insets 14, gapy 8", "[" + WIDTH + "!]")); // NON-NLS
    setBorder(BorderFactory.createEmptyBorder());

    String what =
        coding == null
            ? Messages.getString("VideoFallback.cannot")
            : Messages.format("VideoFallback.cannot_coding", coding);
    JLabel title = text("<b>" + what + "</b>"); // NON-NLS
    add(title);
    JLabel why = text(reason(cause, coding));
    if (detail != null && !detail.isBlank()) {
      why.setToolTipText(detail);
    }
    add(why);
    add(vlcAdvice);
    actions.setOpaque(false);
    actions.setLayout(new BoxLayout(actions, BoxLayout.PAGE_AXIS));
    add(actions);
    refresh(false);
  }

  /** The sentence that tells the reason and what to install or update on this system. */
  static String reason(Cause cause, String coding) {
    if (SystemInfo.isLinux && (cause == Cause.NO_FRAMEWORK || cause == Cause.STREAM)) {
      return linuxReason(cause, System.getenv(), LinuxPackages.advice(coding), coding);
    }
    String text = reasonOnly(cause, coding);
    // Windows decodes H.264 by itself; the two other codings come with an add-on
    if (SystemInfo.isWindows && cause == Cause.STREAM && !"H.264".equals(coding)) { // NON-NLS
      return text + " " + Messages.getString("VideoFallback.windows_extensions");
    }
    // macOS has no decoder for the oldest coding
    if (SystemInfo.isMacOS && cause == Cause.STREAM && "MPEG-2".equals(coding)) { // NON-NLS
      return text + " " + Messages.getString("VideoFallback.macos_mpeg2");
    }
    return text;
  }

  /**
   * The reason and the advice on Linux. When the distribution has no decoder for the coding,
   * nothing can be installed: the reason then comes without the advice to install.
   */
  static String linuxReason(
      Cause cause, Map<String, String> env, LinuxPackages.Advice advice, String coding) {
    String text =
        nothingToInstall(env, advice, coding)
            ? cause == Cause.NO_FRAMEWORK
                ? Messages.getString("VideoFallback.no_framework_only")
                : Messages.format("VideoFallback.no_decoder_only", coding)
            : reasonOnly(cause, coding);
    return text + " " + linuxAdvice(env, advice, coding);
  }

  /** Whether the distribution, outside a sandbox, has no decoder for the coding of the video. */
  private static boolean nothingToInstall(
      Map<String, String> env, LinuxPackages.Advice advice, String coding) {
    return !ExternalPlayers.sandboxed(env)
        && !advice.provided()
        && coding != null
        && advice.distribution() != null;
  }

  /**
   * What to install on Linux. In a Snap or a Flatpak the packages of the system are out of reach:
   * the decoders come with the sandbox.
   *
   * @param env the environment of the program, which names the sandbox
   */
  static String linuxAdvice(Map<String, String> env, LinuxPackages.Advice advice, String coding) {
    if (env.containsKey("FLATPAK_ID")) { // NON-NLS
      return Messages.format(
          "VideoFallback.flatpak", "org.freedesktop.Platform.codecs-extra"); // NON-NLS
    }
    if (env.containsKey("SNAP")) { // NON-NLS
      return Messages.getString("VideoFallback.snap");
    }
    String distribution = advice.distribution();
    if (nothingToInstall(env, advice, coding)) {
      return Messages.format("VideoFallback.linux_not_provided", distribution, coding);
    }
    if (advice.packages().isEmpty() || distribution == null) {
      return Messages.getString("VideoFallback.linux_unknown");
    }
    return Messages.format(
        "VideoFallback.linux_install", distribution, String.join(", ", advice.packages()));
  }

  static String reasonOnly(Cause cause, String coding) {
    return switch (cause) {
      case DISABLED -> Messages.getString("VideoFallback.disabled");
      case NO_PLAYER_FOR_SYSTEM -> Messages.getString("VideoFallback.no_player");
      case NO_FRAMEWORK ->
          Messages.getString(
              SystemInfo.isWindows
                  ? "VideoFallback.no_framework_windows"
                  : "VideoFallback.no_framework");
      case STREAM ->
          coding == null
              ? Messages.getString("VideoFallback.no_decoder")
              : Messages.format("VideoFallback.no_decoder_coding", coding);
    };
  }

  /** The cause when no stream was even tried, from what the system offers. */
  public static Cause causeWithoutBackend() {
    if (VideoSettings.external()) {
      return Cause.DISABLED;
    }
    return VideoBackends.hasBackendForSystem() ? Cause.NO_FRAMEWORK : Cause.NO_PLAYER_FOR_SYSTEM;
  }

  /** Looks for the player outside Weasis and offers what fits: opening in it, or getting VLC. */
  private void refresh(boolean again) {
    boolean vlcFound = ExternalPlayers.vlc(again).isPresent();
    Optional<Player> chosen = VideoSettings.externalPlayer(false);
    boolean configured = VideoSettings.configuredPlayer().isPresent();
    boolean sandboxed = ExternalPlayers.sandboxed(System.getenv());
    String advice;
    if (configured) {
      advice = Messages.format("VideoFallback.player_set", chosen.get().name());
    } else if (vlcFound) {
      advice = Messages.getString("VideoFallback.vlc_found");
    } else {
      advice =
          Messages.getString(sandboxed ? "VideoFallback.vlc_default" : "VideoFallback.vlc_missing");
    }
    vlcAdvice.setText(html(advice));
    actions.removeAll();
    JPanel open = line();
    if (chosen.isPresent()) {
      Player target = chosen.get();
      JButton inPlayer = button(Messages.format("VideoFallback.open_in", target.name()));
      inPlayer.setIcon(ResourceUtil.getIcon(ActionIcon.OPEN_EXTERNAL));
      inPlayer.addActionListener(e -> openIn(target));
      open.add(inPlayer);
    }
    JButton system = button(Messages.getString("VideoView.open_external"));
    if (chosen.isEmpty()) {
      system.setIcon(ResourceUtil.getIcon(ActionIcon.OPEN_EXTERNAL));
    }
    system.addActionListener(e -> openWithSystem());
    open.add(system);
    actions.add(open);

    JPanel more = line();
    if (!sandboxed
        && !org.weasis.core.api.setting.Settings.isLocked(VideoSettings.EXTERNAL_PLAYER)) {
      JButton choose = button(Messages.getString("VideoFallback.choose"));
      choose.setToolTipText(Messages.getString("VideoFallback.choose_tip"));
      choose.addActionListener(e -> choosePlayer());
      more.add(choose);
    }
    if (!vlcFound && !configured) {
      JButton get = button(Messages.getString("VideoFallback.get_vlc"));
      get.setToolTipText(ExternalPlayers.VLC_SITE);
      get.addActionListener(
          e -> GuiUtils.openInDefaultBrowser(this, URI.create(ExternalPlayers.VLC_SITE)));
      more.add(get);
      if (!sandboxed) {
        JButton check = button(Messages.getString("VideoFallback.check_again"));
        check.addActionListener(e -> refresh(true));
        more.add(check);
      }
    }
    if (more.getComponentCount() > 0) {
      actions.add(more);
    }
    revalidate();
    repaint();
    if (getParent() != null) {
      center(getParent());
    }
  }

  private static JPanel line() {
    JPanel line =
        new JPanel(
            new java.awt.FlowLayout(java.awt.FlowLayout.LEADING, GuiUtils.getScaleLength(8), 0));
    line.setOpaque(false);
    line.setAlignmentX(LEFT_ALIGNMENT);
    // The first button starts where the text does, and a second line keeps off the first
    line.setBorder(
        BorderFactory.createEmptyBorder(
            GuiUtils.getScaleLength(3),
            -GuiUtils.getScaleLength(8),
            GuiUtils.getScaleLength(3),
            0));
    return line;
  }

  /** The user picks a program: it becomes the player of the workstation and opens the video. */
  private void choosePlayer() {
    VideoPrefView.choosePlayer(this)
        .ifPresent(
            path -> {
              org.weasis.core.api.setting.Settings.set(VideoSettings.EXTERNAL_PLAYER, path);
              refresh(false);
              VideoSettings.configuredPlayer().ifPresent(this::openIn);
            });
  }

  private void openIn(Player player) {
    ExternalOpening.openIn(player, series.get());
  }

  private void openWithSystem() {
    ExternalOpening.openWithSystem(series.get());
  }

  private static JButton button(String title) {
    JButton button = new JButton(title);
    button.setFocusable(false);
    return button;
  }

  private static JLabel text(String content) {
    JLabel label = new JLabel(html(content));
    label.setForeground(Color.WHITE);
    return label;
  }

  private static String html(String content) {
    // A pixel of the HTML of a label is larger than one of the layout
    return "<html><div style='width:" // NON-NLS
        + (int) ((WIDTH - 20) / 1.34)
        + "px'>" // NON-NLS
        + content
        + "</div></html>"; // NON-NLS
  }

  private final java.util.function.Consumer<String> playerChanged =
      value -> javax.swing.SwingUtilities.invokeLater(() -> refresh(false));
  private final java.util.function.Consumer<Boolean> vlcChanged =
      value -> javax.swing.SwingUtilities.invokeLater(() -> refresh(false));

  /** While it is shown the message follows the player chosen in the preferences. */
  @Override
  public void addNotify() {
    super.addNotify();
    vlcAdvice.setForeground(Color.WHITE);
    org.weasis.core.api.setting.Settings.addListener(VideoSettings.EXTERNAL_PLAYER, playerChanged);
    org.weasis.core.api.setting.Settings.addListener(VideoSettings.PREFER_VLC, vlcChanged);
  }

  @Override
  public void removeNotify() {
    org.weasis.core.api.setting.Settings.removeListener(
        VideoSettings.EXTERNAL_PLAYER, playerChanged);
    org.weasis.core.api.setting.Settings.removeListener(VideoSettings.PREFER_VLC, vlcChanged);
    super.removeNotify();
  }

  /** A dark plate behind the text, so that it reads over a frame as over the empty view. */
  @Override
  protected void paintComponent(Graphics g) {
    g.setColor(new Color(20, 20, 20, 215));
    int arc = GuiUtils.getScaleLength(12);
    g.fillRoundRect(0, 0, getWidth(), getHeight(), arc, arc);
    super.paintComponent(g);
  }

  /** Puts the message in the middle of its parent, at the size of its content. */
  public void center(Component parent) {
    Dimension size = getPreferredSize();
    int width = Math.min(size.width, Math.max(0, parent.getWidth() - 8));
    int height = Math.min(size.height, Math.max(0, parent.getHeight() - 8));
    setBounds((parent.getWidth() - width) / 2, (parent.getHeight() - height) / 2, width, height);
    revalidate();
  }
}
