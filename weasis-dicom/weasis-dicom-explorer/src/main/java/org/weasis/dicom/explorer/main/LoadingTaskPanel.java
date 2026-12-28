/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.main;

import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import org.weasis.core.api.util.FontItem;
import org.weasis.core.api.util.ResourceUtil;
import org.weasis.core.api.util.ResourceUtil.ActionIcon;
import org.weasis.core.ui.tp.raven.spinner.SpinnerProgress;
import org.weasis.dicom.explorer.Messages;
import org.weasis.dicom.explorer.exp.ExplorerTask;

public class LoadingTaskPanel extends JPanel {

  private final ExplorerTask<?, ?> task;
  private final JLabel message = new JLabel();

  public LoadingTaskPanel(ExplorerTask<?, ?> task) {
    this.task = task;
    init();
  }

  private void init() {
    setAlignmentX(LEFT_ALIGNMENT); // as the bars under it
    message.setFont(FontItem.MICRO_SEMIBOLD.getFont());
    JButton cancelButton = new JButton(ResourceUtil.getIcon(ActionIcon.SUSPEND));
    cancelButton.setToolTipText(Messages.getString("LoadingTaskPanel.stop_process"));
    cancelButton.addActionListener(
        e -> {
          message.setText(Messages.getString("LoadingTaskPanel.abording"));
          if (task != null) {
            task.cancel();
          }
        });
    this.add(cancelButton);
    if (task != null) {
      SpinnerProgress globalProgress = task.getBar();
      this.add(globalProgress);
      globalProgress.setIndeterminate(true);
    }
    if (task != null) {
      message.setText(task.getMessage());
    }
    this.add(message);
    this.revalidate();
    this.repaint();
  }

  public ExplorerTask getTask() {
    return task;
  }
}
