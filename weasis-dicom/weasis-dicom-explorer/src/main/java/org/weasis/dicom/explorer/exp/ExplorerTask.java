/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.exp;

import java.awt.Dimension;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.swing.SwingWorker;
import org.weasis.core.ui.tp.raven.spinner.SpinnerProgress;
import org.weasis.dicom.param.CancelListener;

public abstract class ExplorerTask<T, V> extends SwingWorker<T, V> {
  private final String message;
  private final boolean globalLoadingManager;
  // Built when first asked for: a retrieve makes one task per received object, on a network
  // thread, and none of them is ever shown with a bar
  private SpinnerProgress bar;
  private final boolean subTask;
  private final List<CancelListener> cancelListeners;

  protected ExplorerTask(String message, boolean interruptible) {
    this(message, interruptible, false);
  }

  protected ExplorerTask(String message, boolean globalLoadingManager, boolean subTask) {
    this.message = message;
    this.globalLoadingManager = globalLoadingManager;
    this.subTask = subTask;
    // Registered from the worker thread, fired from the EDT
    this.cancelListeners = new CopyOnWriteArrayList<>();
  }

  public boolean cancel() {
    stopProgress();
    fireCancelListeners();
    if (isDone()) {
      // Execute again in case of error (e.g., OOM)
      this.done();
    }
    return this.cancel(true);
  }

  public boolean isGlobalLoadingManager() {
    return globalLoadingManager;
  }

  public String getMessage() {
    return message;
  }

  public synchronized SpinnerProgress getBar() {
    if (bar == null) {
      bar = new SpinnerProgress();
      bar.setStringPainted(true);
      Dimension dim = bar.getUI().getPreferredSize(bar);
      bar.setSize(dim.width, dim.height);
      bar.setPreferredSize(dim);
      bar.setMaximumSize(dim);
    }
    return bar;
  }

  public boolean isSubTask() {
    return subTask;
  }

  /** Whether the explorer tells that this load waits when another one is running. */
  public boolean isListedWhileWaiting() {
    return !subTask;
  }

  public synchronized void stopProgress() {
    if (bar != null) {
      bar.setIndeterminate(false);
    }
  }

  public void addCancelListener(CancelListener listener) {
    if (listener != null && !cancelListeners.contains(listener)) {
      cancelListeners.add(listener);
    }
  }

  public void removeCancelListener(CancelListener listener) {
    if (listener != null) {
      cancelListeners.remove(listener);
    }
  }

  public void removeAllCancelListeners() {
    cancelListeners.clear();
  }

  /** Notifies the listeners that the underlying operation must stop. */
  protected void fireCancelListeners() {
    for (CancelListener cancelListener : cancelListeners) {
      cancelListener.cancel();
    }
  }
}
