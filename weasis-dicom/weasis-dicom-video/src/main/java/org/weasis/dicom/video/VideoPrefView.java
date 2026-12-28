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

import com.formdev.flatlaf.util.SystemFileChooser;
import java.awt.Component;
import java.awt.FlowLayout;
import java.nio.file.Path;
import java.util.Optional;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextField;
import org.weasis.core.api.gui.util.AbstractItemDialogPage;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.setting.Settings;
import org.weasis.core.api.util.Bundles;
import org.weasis.core.ui.pref.PreferenceDialog;
import org.weasis.dicom.video.player.ExternalPlayers;
import org.weasis.dicom.video.player.ExternalPlayers.Player;
import org.weasis.dicom.video.player.VideoBackends;

/** Where the videos play and which program opens them outside Weasis. */
public class VideoPrefView extends AbstractItemDialogPage {

  /** The title and the position of the page in the preference tree, known before it is built. */
  public static final String PAGE_TITLE = Messages.getString("VideoPrefView.title");

  public static final int PAGE_POSITION = 509;

  private final JCheckBox external = new JCheckBox(Messages.getString("VideoPrefView.external"));
  private final JCheckBox preferVlc = new JCheckBox(Messages.getString("VideoPrefView.vlc"));
  private final JTextField player = new JTextField(28);
  private final JButton choose = new JButton(Messages.getString("VideoPrefView.choose"));
  private final JButton automatic = new JButton(Messages.getString("VideoPrefView.automatic"));
  private final JLabel inForce = new JLabel();

  public VideoPrefView() {
    super(PAGE_TITLE, PAGE_POSITION);
    initGUI();
    load();
  }

  private void initGUI() {
    add(GuiUtils.boxVerticalStrut(BLOCK_SEPARATOR));
    external.setToolTipText(Messages.getString("VideoPrefView.external_tip"));
    player.setEditable(false);
    player.setToolTipText(Messages.getString("VideoPrefView.player_tip"));

    JPanel playing = GuiUtils.getVerticalBoxLayoutPanel();
    playing.setBorder(GuiUtils.getTitledBorder(Messages.getString("VideoPrefView.playing")));
    String backend = VideoBackends.systemBackend();
    playing.add(
        row(
            new JLabel(
                backend == null
                    ? Messages.getString("VideoPrefView.no_backend")
                    : Messages.format("VideoPrefView.backend", backend))));
    playing.add(row(external));
    add(playing);
    add(GuiUtils.boxVerticalStrut(BLOCK_SEPARATOR));

    JPanel outside = GuiUtils.getVerticalBoxLayoutPanel();
    outside.setBorder(GuiUtils.getTitledBorder(Messages.getString("VideoPrefView.outside")));
    outside.add(
        row(
            new JLabel(Bundles.field(Messages.getString("VideoPrefView.player"))),
            player,
            choose,
            automatic));
    outside.add(row(preferVlc));
    outside.add(row(inForce));
    add(outside);

    choose.addActionListener(e -> choosePlayer(this).ifPresent(this::showPlayer));
    automatic.addActionListener(e -> showPlayer(""));
    preferVlc.addActionListener(e -> showInForce());

    add(GuiUtils.boxYLastElement(LAST_FILLER_HEIGHT));
    getProperties().setProperty(PreferenceDialog.KEY_SHOW_RESTORE, Boolean.TRUE.toString());
  }

  private static JPanel row(JComponent... components) {
    JPanel panel =
        GuiUtils.getFlowLayoutPanel(FlowLayout.LEADING, ITEM_SEPARATOR_SMALL, ITEM_SEPARATOR);
    panel.add(GuiUtils.boxHorizontalStrut(ITEM_SEPARATOR - ITEM_SEPARATOR_SMALL));
    for (JComponent c : components) {
      panel.add(c);
    }
    return panel;
  }

  /**
   * Asks for a program with the file dialog of the system.
   *
   * @return the path of a program that can be started; empty when none was chosen, or when the file
   *     chosen is not a program, which is told
   */
  static Optional<String> choosePlayer(Component parent) {
    SystemFileChooser chooser = new SystemFileChooser();
    chooser.setDialogTitle(Messages.getString("VideoPrefView.choose_title"));
    chooser.setFileSelectionMode(SystemFileChooser.FILES_ONLY);
    if (chooser.showOpenDialog(parent) != SystemFileChooser.APPROVE_OPTION
        || chooser.getSelectedFile() == null) {
      return Optional.empty();
    }
    Path chosen = chooser.getSelectedFile().toPath().toAbsolutePath();
    if (ExternalPlayers.playerAt(chosen).isEmpty()) {
      JOptionPane.showMessageDialog(
          parent,
          Messages.format("VideoPrefView.not_program", chosen.getFileName().toString()),
          Messages.getString("VideoPrefView.choose_title"),
          JOptionPane.WARNING_MESSAGE);
      return Optional.empty();
    }
    return Optional.of(chosen.toString());
  }

  private void showPlayer(String path) {
    player.setText(path);
    showInForce();
  }

  /** Tells which program opens a video with the values shown, before they are stored. */
  private void showInForce() {
    Optional<Player> chosen = Optional.empty();
    String path = player.getText().strip();
    if (!path.isEmpty()) {
      chosen = ExternalPlayers.playerAt(Path.of(path));
    }
    if (chosen.isEmpty() && preferVlc.isSelected()) {
      chosen = ExternalPlayers.vlc(false);
    }
    inForce.setText(
        chosen
            .map(p -> Messages.format("VideoPrefView.in_force", p.name()))
            .orElse(Messages.getString("VideoPrefView.in_force_system")));
    automatic.setEnabled(!path.isEmpty() && choose.isEnabled());
  }

  // The values in force; a locked setting is shown but cannot be changed
  private void load() {
    external.setSelected(VideoSettings.external());
    preferVlc.setSelected(Boolean.TRUE.equals(Settings.get(VideoSettings.PREFER_VLC)));
    String path = Settings.get(VideoSettings.EXTERNAL_PLAYER);
    player.setText(path == null ? "" : path);
    external.setEnabled(!Settings.isLocked(VideoSettings.PLAYER));
    preferVlc.setEnabled(!Settings.isLocked(VideoSettings.PREFER_VLC));
    choose.setEnabled(!Settings.isLocked(VideoSettings.EXTERNAL_PLAYER));
    showInForce();
  }

  @Override
  public void closeAdditionalWindow() {
    // Only what the user changed is stored: a value of the site stays the one of the site
    if (external.isEnabled() && external.isSelected() != VideoSettings.external()) {
      Settings.set(
          VideoSettings.PLAYER,
          external.isSelected() ? VideoSettings.EXTERNAL : VideoSettings.INTERNAL);
    }
    if (preferVlc.isEnabled()
        && preferVlc.isSelected() != Boolean.TRUE.equals(Settings.get(VideoSettings.PREFER_VLC))) {
      Settings.set(VideoSettings.PREFER_VLC, preferVlc.isSelected());
    }
    String path = player.getText().strip();
    String stored = Settings.get(VideoSettings.EXTERNAL_PLAYER);
    if (choose.isEnabled() && !path.equals(stored == null ? "" : stored.strip())) {
      Settings.set(VideoSettings.EXTERNAL_PLAYER, path);
    }
    VideoSettings.apply();
  }

  @Override
  public void resetToDefaultValues() {
    if (external.isEnabled()) {
      external.setSelected(false);
    }
    if (preferVlc.isEnabled()) {
      preferVlc.setSelected(true);
    }
    if (choose.isEnabled()) {
      player.setText("");
    }
    showInForce();
  }
}
