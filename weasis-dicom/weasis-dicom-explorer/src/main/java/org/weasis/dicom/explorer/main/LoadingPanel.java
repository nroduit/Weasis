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

import java.awt.Component;
import java.util.ArrayList;
import javax.swing.BoxLayout;
import javax.swing.JPanel;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.LoadProblem;
import org.weasis.dicom.explorer.exp.ExplorerTask;

public class LoadingPanel extends JPanel {

  private final ArrayList<ExplorerTask<?, ?>> tasks = new ArrayList<>();
  private final DownloadBar downloadBar;
  private final WaitingBar waitingBar = new WaitingBar(DicomModel.LOADING_EXECUTOR);
  private final ProblemBar problemBar = new ProblemBar();

  public LoadingPanel() {
    this.setLayout(new BoxLayout(this, BoxLayout.PAGE_AXIS));
    this.setAlignmentX(LEFT_ALIGNMENT);
    this.setAlignmentY(TOP_ALIGNMENT);
    this.add(waitingBar);
    this.add(problemBar);
  }

  /** What is running comes before what waits and what went wrong. */
  private void addActivity(Component component) {
    add(component, getComponentZOrder(waitingBar));
  }

  void addProblem(LoadProblem problem) {
    problemBar.addProblem(problem);
  }

  public void setGlobalMessage(String msg) {
    GuiExecutor.execute(() -> globalDownloadTask.setMessage(msg));
  }

  public boolean addTask(ExplorerTask<?, ?> task) {
    boolean update = false;
    if (task != null && !tasks.contains(task)) {
      tasks.add(task);
      if (task.isSubTask()) {
        if (getComponentZOrder(downloadBar) == -1) {
          this.addActivity(downloadBar);
          update = true;
        }
        setGlobalMessage(task.getMessage());
      } else {
        JPanel taskPanel = new LoadingTaskPanel(task);
        this.addActivity(taskPanel);
        update = true;
      }
    }
    return update;
  }

  public boolean removeTask(ExplorerTask<?, ?> task) {
    boolean update = false;
    if (task != null) {
      tasks.remove(task);
      if (task.isSubTask()) {
        if (getDownloadTaskNumber() == 0) {
          this.remove(globalDownloadTask);
          update = true;
        }
      } else {
        for (Component c : getComponents()) {
          if (c instanceof LoadingTaskPanel loadingTaskPanel
              && task.equals(loadingTaskPanel.getTask())) {
            remove(c);
            task.stopProgress();
            update = true;
          }
        }
      }
    }
    return update;
  }

  public int getDownloadTaskNumber() {
    int i = 0;
    for (ExplorerTask<?, ?> explorerTask : tasks) {
      if (explorerTask.isSubTask()) {
        i++;
      }
    }
    return i;
  }
}
