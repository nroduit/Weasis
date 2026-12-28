/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.main;

import com.formdev.flatlaf.FlatClientProperties;
import java.awt.Dimension;
import java.util.Objects;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.Timer;
import net.miginfocom.swing.MigLayout;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.util.FontItem;
import org.weasis.dicom.explorer.LoadingQueue;
import org.weasis.dicom.explorer.Messages;

/**
 * The loads that wait for the current one to end, and the button that gives them up. A load that
 * starts at once is not shown.
 */
final class WaitingBar extends JPanel {

  private static final int DELAY = 400;

  private final LoadingQueue queue;
  private final JLabel text = new JLabel();
  private final Timer timer = new Timer(DELAY, _ -> refresh());

  WaitingBar(LoadingQueue queue) {
    super(new MigLayout("insets 2 4 2 4, gap 0, fillx", "[grow,fill]2lp[]")); // NON-NLS
    this.queue = Objects.requireNonNull(queue);
    setAlignmentX(LEFT_ALIGNMENT);
    text.setFont(FontItem.SMALL.getFont());
    text.setToolTipText(Messages.getString("WaitingBar.why"));
    JButton cancel = closeButton(Messages.getString("WaitingBar.cancel"));
    cancel.addActionListener(
        _ -> {
          queue.cancelWaiting();
          refresh();
        });
    add(text, "wmin 0"); // NON-NLS
    add(cancel);
    setVisible(false);
    timer.setRepeats(false);
    queue.addWaitingListener(
        () ->
            GuiExecutor.execute(
                () -> {
                  if (!timer.isRunning()) {
                    timer.start();
                  }
                }));
  }

  static JButton closeButton(String action) {
    JButton button = new JButton("✕"); // NON-NLS
    button.putClientProperty(
        FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
    button.setToolTipText(action);
    button.getAccessibleContext().setAccessibleName(action);
    return button;
  }

  /** Never drives the width of the explorer, and takes all of it. */
  @Override
  public Dimension getMaximumSize() {
    return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
  }

  void refresh() {
    int count = queue.waitingCount();
    if (count > 0) {
      text.setText(Messages.format("WaitingBar.waiting", count));
    }
    if (isVisible() != count > 0) {
      setVisible(count > 0);
      if (getParent() != null) {
        getParent().revalidate();
      }
    }
  }
}
