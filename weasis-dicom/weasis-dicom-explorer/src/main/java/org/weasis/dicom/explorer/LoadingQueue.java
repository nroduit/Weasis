/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.weasis.core.api.util.ThreadUtil;
import org.weasis.dicom.explorer.exp.ExplorerTask;

/**
 * The loads of the explorer, one after the other: the folders, the discs, the archives, the
 * manifests and the DICOMweb queries. It tells which ones wait for the current one to end, so the
 * explorer can show them and the user can give them up.
 */
public final class LoadingQueue extends ThreadPoolExecutor {

  private final List<Runnable> waiting = new CopyOnWriteArrayList<>();
  private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

  /**
   * What became of a load with the ones it queues while it runs: an archive queues the reading of
   * the files it holds, a folder the archives found in it.
   */
  public interface Tracked {
    /** Whether the load has ended with everything it queued, or was given up. */
    boolean isEnded();

    /** What could not be read so far. */
    List<LoadFailure> failures();
  }

  private static final class Batch implements Tracked {
    private final AtomicInteger unfinished = new AtomicInteger();
    private final List<LoadFailure> failures = new CopyOnWriteArrayList<>();

    @Override
    public boolean isEnded() {
      return unfinished.get() == 0;
    }

    @Override
    public List<LoadFailure> failures() {
      return List.copyOf(failures);
    }
  }

  /** The batch of each load that has not ended. */
  private final Map<Runnable, Batch> batches = new ConcurrentHashMap<>();

  /** The batch of the load running on this thread, for the ones it queues. */
  private final ThreadLocal<Batch> current = new ThreadLocal<>();

  /** A load that is not a task of its own, such as an archive to extract. */
  private static final class Load implements Runnable {
    private final Runnable work;

    Load(Runnable work) {
      this.work = work;
    }

    @Override
    public void run() {
      work.run();
    }
  }

  LoadingQueue(String name) {
    super(
        1,
        1,
        0,
        TimeUnit.MILLISECONDS,
        new LinkedBlockingQueue<>(),
        ThreadUtil.namedThreadFactory(name));
  }

  @Override
  public void execute(Runnable command) {
    executeTracked(command);
  }

  private void execute(Runnable command, Batch batch) {
    boolean listed =
        command instanceof Load
            || (command instanceof ExplorerTask<?, ?> task && task.isListedWhileWaiting());
    if (listed) {
      waiting.add(command);
    }
    batch.unfinished.incrementAndGet();
    batches.put(command, batch);
    try {
      super.execute(command);
    } catch (RejectedExecutionException e) {
      waiting.remove(command);
      ended(command);
      throw e;
    }
    if (listed) {
      changed();
    }
  }

  /** Queues a load that is not an {@link ExplorerTask}, listed as the others while it waits. */
  public Tracked executeLoad(Runnable work) {
    return executeTracked(new Load(work));
  }

  /** Queues a load and follows it; a load queued by a running one is a part of that one. */
  public Tracked executeTracked(Runnable command) {
    Batch running = current.get();
    Batch batch = running == null ? new Batch() : running;
    execute(command, batch);
    return batch;
  }

  /** Called by the running load, on its thread, for a file or an archive it cannot read. */
  public void addFailure(LoadFailure failure) {
    Batch running = current.get();
    if (running != null) {
      running.failures.add(failure);
    }
  }

  private void ended(Runnable command) {
    Batch batch = batches.remove(command);
    if (batch != null) {
      batch.unfinished.decrementAndGet();
    }
  }

  @Override
  protected void beforeExecute(Thread t, Runnable r) {
    super.beforeExecute(t, r);
    current.set(batches.get(r));
    if (waiting.remove(r)) {
      changed();
    }
  }

  @Override
  protected void afterExecute(Runnable r, Throwable t) {
    super.afterExecute(r, t);
    current.remove();
    ended(r);
  }

  /** How many loads wait for the current one to end. */
  public int waitingCount() {
    return waiting.size();
  }

  /** Gives up the loads that have not started; the current one goes on. */
  public void cancelWaiting() {
    for (Runnable load : new ArrayList<>(waiting)) {
      // Not in the queue anymore: it has just started
      if (remove(load)) {
        waiting.remove(load);
        ended(load);
        if (load instanceof ExplorerTask<?, ?> task) {
          task.cancel();
        }
      }
    }
    changed();
  }

  /** Called on any thread each time a load starts to wait or stops waiting. */
  public void addWaitingListener(Runnable listener) {
    listeners.add(listener);
  }

  private void changed() {
    listeners.forEach(Runnable::run);
  }
}
