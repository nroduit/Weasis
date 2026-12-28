/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.viewer2d.mpr;

import java.awt.Component;
import java.text.DateFormat;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.stream.Collectors;
import javax.swing.ButtonGroup;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPopupMenu;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.gui.util.ActionState.NoneLabel;
import org.weasis.core.api.gui.util.RadioMenuItem;
import org.weasis.core.api.gui.util.WinUtil;
import org.weasis.core.api.util.ResourceUtil;
import org.weasis.core.api.util.ResourceUtil.OtherIcon;
import org.weasis.core.ui.editor.image.ViewButton;
import org.weasis.core.ui.util.TitleMenuItem;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.codec.VolumetricPrSpecialElement;
import org.weasis.dicom.codec.vps.Unapplied;
import org.weasis.dicom.viewer2d.Messages;
import org.weasis.dicom.viewer2d.mpr.MprPresentations.Applied;
import org.weasis.dicom.viewer2d.mpr.MprPresentations.Obstacle;
import org.weasis.dicom.viewer2d.mpr.MprView.Plane;

/** The menus and the dialogs of the presentation states of an MPR. */
final class MprPresentationMenu {
  private static final Logger LOGGER = LoggerFactory.getLogger(MprPresentationMenu.class);

  static final String BUTTON = "mpr.presentation"; // NON-NLS

  private MprPresentationMenu() {}

  /** The entry that saves the given planes, disabled with the reason when they cannot be. */
  static JMenuItem saveItem(MprContainer container, Collection<Plane> planes, String title) {
    JMenuItem item = new JMenuItem(title);
    MprPresentations.obstacle(container)
        .ifPresent(
            obstacle -> {
              item.setEnabled(false);
              item.setToolTipText(describe(obstacle));
            });
    item.addActionListener(_ -> askAndSave(container, planes));
    return item;
  }

  private static void askAndSave(MprContainer container, Collection<Plane> planes) {
    Component parent = WinUtil.getValidComponent(container);
    String title = Messages.getString("mpr.pr.save_title");
    Object name =
        JOptionPane.showInputDialog(
            parent,
            Messages.getString("mpr.pr.name"),
            title,
            JOptionPane.PLAIN_MESSAGE,
            null,
            null,
            "MPR"); // NON-NLS
    if (name == null || !StringUtil.hasText(name.toString())) {
      return;
    }
    try {
      container.savePresentation(name.toString().strip(), planes);
    } catch (RuntimeException e) {
      LOGGER.error("Cannot save the views of the MPR", e);
      JOptionPane.showMessageDialog(
          parent, Messages.getString("mpr.pr.save_error"), title, JOptionPane.ERROR_MESSAGE);
    }
  }

  /** The button that lists the states of the volume, null when it has none. */
  static ViewButton button(MprContainer container) {
    if (MprPresentations.choices(container).isEmpty()) {
      return null;
    }
    ViewButton button =
        new ViewButton(
            (invoker, x, y) -> popup(container).show(invoker, x, y),
            ResourceUtil.getIcon(OtherIcon.IMAGE_PRESENTATION).derive(24, 24),
            BUTTON);
    button.setVisible(true);
    return button;
  }

  private static JPopupMenu popup(MprContainer container) {
    JPopupMenu popup = new JPopupMenu();
    popup.add(new TitleMenuItem(Messages.getString("mpr.pr.title")));
    popup.addSeparator();
    ButtonGroup group = new ButtonGroup();
    VolumetricPrSpecialElement current = container.getShownPresentation();
    RadioMenuItem none = new RadioMenuItem(NoneLabel.NONE.toString(), null, null, current == null);
    none.addActionListener(_ -> container.leavePresentation());
    group.add(none);
    popup.add(none);
    for (VolumetricPrSpecialElement state : MprPresentations.choices(container)) {
      boolean selected =
          state == current
              || (current != null
                  && current.getCollectionUID() != null
                  && current.getCollectionUID().equals(state.getCollectionUID()));
      RadioMenuItem item = new RadioMenuItem(title(state), null, state, selected);
      item.addActionListener(_ -> container.showVolumetricPr(state));
      group.add(item);
      popup.add(item);
    }
    Applied applied = container.getAppliedPresentation();
    if (applied != null && !applied.unapplied().isEmpty()) {
      popup.addSeparator();
      JMenuItem missing =
          new JMenuItem(
              Messages.format(
                  "mpr.pr.not_shown",
                  applied.unapplied().stream()
                      .map(MprPresentationMenu::describe)
                      .collect(Collectors.joining(", "))));
      missing.setEnabled(false);
      popup.add(missing);
    }
    return popup;
  }

  private static String title(VolumetricPrSpecialElement state) {
    String name = StringUtil.hasText(state.getName()) ? state.getName() : state.toString();
    Date date = MprPresentations.creation(state);
    return date == null
        ? name
        : name
            + " ("
            + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(date)
            + ")";
  }

  static void showError(MprContainer container, RuntimeException e) {
    LOGGER.error("Cannot show the presentation state", e);
    JOptionPane.showMessageDialog(
        WinUtil.getValidComponent(container),
        Messages.getString("mpr.pr.apply_error"),
        Messages.getString("mpr.pr.title"),
        JOptionPane.ERROR_MESSAGE);
  }

  private static String describe(Obstacle obstacle) {
    return switch (obstacle) {
      case NOT_BUILT -> Messages.getString("mpr.pr.not_built");
      case NO_POSITION -> Messages.getString("mpr.pr.no_position");
      case NOT_GRAYSCALE -> Messages.getString("mpr.pr.not_grayscale");
      case NOT_UNIFORM -> Messages.getString("mpr.pr.not_uniform");
      case TILTED -> Messages.getString("mpr.pr.tilted");
    };
  }

  private static String describe(Unapplied unapplied) {
    return switch (unapplied) {
      case CROPPING -> Messages.getString("mpr.pr.cropping");
      case SEVERAL_INPUTS -> Messages.getString("mpr.pr.other_volumes");
      case COLOR -> Messages.getString("mpr.pr.colors");
      case VOI_TABLE, PRESENTATION_TABLE -> Messages.getString("mpr.pr.gray_table");
      case ELLIPSOID -> Messages.getString("mpr.pr.ellipsoids");
      case IMAGE_ANNOTATION -> Messages.getString("mpr.pr.screen_annotations");
      case ANIMATION -> Messages.getString("mpr.pr.animation");
      case PROJECTION -> Messages.getString("mpr.pr.projections");
      case OTHER_PLANES -> Messages.getString("mpr.pr.other_planes");
    };
  }

  /** The planes of all the views, in the order of the menu. */
  static List<Plane> allPlanes() {
    return List.of(Plane.values());
  }
}
