/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.util;

import java.awt.Component;
import java.awt.Dimension;
import javax.swing.Box;
import javax.swing.JComponent;
import javax.swing.JToolBar;
import org.weasis.core.api.gui.Insertable;
import org.weasis.core.api.util.ResourceUtil;

public class WtoolBar extends JToolBar implements Toolbar {

  private static final String SECONDARY = "weasis.toolbar.secondary"; // NON-NLS

  private final String barName;
  private int barPosition;
  private Insertable attachedInsertable;

  public WtoolBar(String barName, int position) {
    setFloatable(false);
    setBorder(null);
    this.barName = barName;
    this.barPosition = position;
    addSeparator();
  }

  /**
   * Adds a button used once in a while: it waits in the chevron at the end of the row, unless the
   * user asks for every button.
   */
  protected void addSecondary(JComponent button) {
    button.putClientProperty(SECONDARY, true);
    add(button);
  }

  static boolean isSecondary(Component c) {
    return c instanceof JComponent jc && Boolean.TRUE.equals(jc.getClientProperty(SECONDARY));
  }

  @Override
  public void addSeparator() {
    add(Box.createRigidArea(new Dimension(5, 0)));
    add(new JToolBar.Separator(new Dimension(3, ResourceUtil.TOOLBAR_ICON_SIZE)));
  }

  @Override
  public Type getPanelType() {
    return Type.TOOLBAR;
  }

  @Override
  public int getComponentPosition() {
    return barPosition;
  }

  @Override
  public void setComponentPosition(int position) {
    this.barPosition = position;
  }

  public Insertable getAttachedInsertable() {
    return attachedInsertable;
  }

  public void setAttachedInsertable(Insertable attachedInsertable) {
    this.attachedInsertable = attachedInsertable;
  }

  @Override
  public String toString() {
    return barName;
  }

  @Override
  public String getComponentName() {
    return barName;
  }

  @Override
  public final WtoolBar getComponent() {
    return this;
  }

  @Override
  public boolean isComponentEnabled() {
    return isEnabled();
  }

  @Override
  public void setComponentEnabled(boolean enabled) {
    if (isComponentEnabled() != enabled) {
      setEnabled(enabled);
    }
  }
}
