/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.api.gui.util;

import javax.swing.JButton;
import org.weasis.core.api.util.ResourceUtil;
import org.weasis.core.api.util.ResourceUtil.ActionIcon;

/**
 * The only button of a cine: it plays while the series stands still and pauses while it moves. Its
 * icon and its tooltip follow the player, whatever started or stopped it.
 */
public final class CineButton extends JButton {

  private final SliderCineListener cine;
  private final boolean toolbar;

  CineButton(SliderCineListener cine, boolean toolbar) {
    this.cine = cine;
    this.toolbar = toolbar;
    // one command for both states: the id of the button in the actions of the interface is stable
    setActionCommand(ActionW.CINESTART.cmd());
    addActionListener(_ -> cine.toggle());
    updateState();
  }

  void updateState() {
    boolean playing = cine.isCining();
    ActionIcon icon = playing ? ActionIcon.PAUSE : ActionIcon.EXECUTE;
    setIcon(toolbar ? ResourceUtil.getToolBarIcon(icon) : ResourceUtil.getIcon(icon));
    setToolTipText((playing ? ActionW.CINESTOP : ActionW.CINESTART).getTitle());
  }
}
