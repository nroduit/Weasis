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

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javax.swing.JMenuItem;
import org.weasis.core.api.media.data.MediaElement;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.util.ResourceUtil;
import org.weasis.core.api.util.ResourceUtil.ActionIcon;
import org.weasis.dicom.codec.FilesExtractor;
import org.weasis.dicom.explorer.MimeSystemAppFactory;
import org.weasis.dicom.video.player.ExternalPlayers;
import org.weasis.dicom.video.player.ExternalPlayers.Player;

/**
 * Opens the video of a series outside Weasis, from the message of a view and from the menus: in the
 * program of the settings (the chosen one, or VLC), or in the one the system associates with the
 * file.
 */
public final class ExternalOpening {

  private ExternalOpening() {}

  /** Opens the video in this program; in the one of the system when it does not start. */
  public static void openIn(Player player, MediaSeries<?> series) {
    boolean opened = false;
    if (series instanceof FilesExtractor extractor) {
      for (File file : extractor.getExtractFiles()) {
        opened |= file != null && ExternalPlayers.open(player, file.toPath());
      }
    }
    if (!opened) {
      openWithSystem(series);
    }
  }

  /** Opens the video in the program the system associates with its file. */
  public static void openWithSystem(MediaSeries<?> series) {
    if (series != null) {
      @SuppressWarnings("unchecked")
      MediaSeries<MediaElement> media = (MediaSeries<MediaElement>) series;
      MimeSystemAppFactory.mimeSystemViewer.addSeries(media);
    }
  }

  /**
   * The entries of a menu that open the video of a series outside Weasis.
   *
   * @param withSystem whether the entry of the program of the system is wanted too: the menu of the
   *     explorer has its own
   */
  public static List<JMenuItem> menuItems(MediaSeries<?> series, boolean withSystem) {
    List<JMenuItem> items = new ArrayList<>();
    if (!(series instanceof FilesExtractor)) {
      return items;
    }
    Optional<Player> player = VideoSettings.externalPlayer(false);
    if (player.isPresent()) {
      Player target = player.get();
      JMenuItem inPlayer =
          new JMenuItem(
              Messages.format("VideoFallback.open_in", target.name()),
              ResourceUtil.getIcon(ActionIcon.OPEN_EXTERNAL));
      inPlayer.addActionListener(e -> openIn(target, series));
      items.add(inPlayer);
    }
    if (withSystem) {
      JMenuItem system = new JMenuItem(Messages.getString("VideoView.open_external"));
      if (player.isEmpty()) {
        system.setIcon(ResourceUtil.getIcon(ActionIcon.OPEN_EXTERNAL));
      }
      system.addActionListener(e -> openWithSystem(series));
      items.add(system);
    }
    return items;
  }
}
