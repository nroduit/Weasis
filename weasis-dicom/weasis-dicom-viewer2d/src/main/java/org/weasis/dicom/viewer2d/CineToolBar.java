/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.viewer2d;

import javax.swing.JButton;
import org.weasis.core.api.gui.util.ActionW;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.gui.util.ShortcutManager;
import org.weasis.core.api.gui.util.SliderCineListener;
import org.weasis.core.api.service.WProperties;
import org.weasis.core.api.util.ResourceUtil;
import org.weasis.core.api.util.ResourceUtil.ActionIcon;
import org.weasis.core.ui.editor.Relevance;
import org.weasis.core.ui.editor.ViewContext;
import org.weasis.core.ui.util.WtoolBar;

/** Cine of the selected series; relevant for a dynamic acquisition or a multi-frame series. */
public class CineToolBar extends WtoolBar {

  public CineToolBar(int index) {
    super(Messages.common("cine"), index);

    SliderCineListener sequence =
        EventManager.getInstance().getAction(ActionW.SCROLL_SERIES).orElse(null);
    if (sequence != null) {
      WProperties p = GuiUtils.getUICore().getSystemPreferences();
      if (p.getBooleanProperty("weasis.cinetoolbar.gotostart", true)) {
        final JButton rwdButton = new JButton();
        rwdButton.setToolTipText(Messages.getString("CineToolBar.start"));
        rwdButton.setIcon(ResourceUtil.getToolBarIcon(ActionIcon.SKIP_START));
        rwdButton.addActionListener(e -> sequence.setSliderValue(0));
        add(rwdButton);
        sequence.registerActionState(rwdButton);
      }

      if (p.getBooleanProperty("weasis.cinetoolbar.prev", true)) {
        final JButton prevButton = new JButton();
        prevButton.setToolTipText(Messages.getString("CineToolBar.prev"));
        prevButton.setIcon(ResourceUtil.getToolBarIcon(ActionIcon.PREVIOUS));
        prevButton.addActionListener(
            e -> {
              sequence.stop();
              sequence.setSliderValue(sequence.getSliderValue() - 1);
            });
        add(prevButton);
        sequence.registerActionState(prevButton);
      }

      if (p.getBooleanProperty("weasis.cinetoolbar.start", true)) {
        add(sequence.createCineButton(true));
      }

      if (p.getBooleanProperty("weasis.cinetoolbar.all", true)) {
        add(playAllButton(sequence));
      }

      if (p.getBooleanProperty("weasis.cinetoolbar.next", true)) {
        final JButton nextButton = new JButton();
        nextButton.setToolTipText(Messages.getString("CineToolBar.next"));
        nextButton.setIcon(ResourceUtil.getToolBarIcon(ActionIcon.NEXT));
        nextButton.addActionListener(
            e -> {
              sequence.stop();
              sequence.setSliderValue(sequence.getSliderValue() + 1);
            });
        add(nextButton);
        sequence.registerActionState(nextButton);
      }

      if (p.getBooleanProperty("weasis.cinetoolbar.gotoend", true)) {
        final JButton fwdButton = new JButton();
        fwdButton.setToolTipText(Messages.getString("CineToolBar.end"));
        fwdButton.setIcon(ResourceUtil.getToolBarIcon(ActionIcon.SKIP_END));
        fwdButton.addActionListener(e -> sequence.setSliderValue(Integer.MAX_VALUE));
        add(fwdButton);
        sequence.registerActionState(fwdButton);
      }
    }
  }

  /**
   * Starts every view of the viewer that holds several images, or pauses them all when one plays:
   * the button of the selected view beside it acts on that view only.
   */
  private static JButton playAllButton(SliderCineListener sequence) {
    EventManager manager = EventManager.getInstance();
    JButton button = new JButton();
    // one command for both states: the id of the button in the actions of the interface is stable
    button.setActionCommand(ShortcutManager.ID_VIEWER_CINE_ALL);
    button.addActionListener(_ -> manager.toggleAllCine());
    Runnable update =
        () -> {
          boolean playing = manager.isAnyCinePlaying(manager.getSelectedView2dContainer());
          button.setIcon(
              ResourceUtil.getToolBarIcon(playing ? ActionIcon.PAUSE_ALL : ActionIcon.EXECUTE_ALL));
          // The text alone, as for the play button: it is also the label of the action
          button.setToolTipText(
              playing
                  ? org.weasis.core.Messages.getString("Cine.stop_all")
                  : org.weasis.core.Messages.getString("Cine.play_all"));
        };
    update.run();
    manager.addCineStateListener(update);
    sequence.registerActionState(button);
    return button;
  }

  @Override
  public boolean isRelevant(ViewContext context) {
    return Relevance.TEMPORAL.test(context);
  }
}
