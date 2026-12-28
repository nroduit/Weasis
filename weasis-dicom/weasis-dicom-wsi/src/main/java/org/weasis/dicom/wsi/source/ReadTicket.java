/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.wsi.source;

import java.io.IOException;
import java.util.concurrent.Callable;

/** Lets the one who asked for a read give it up while it blocks on a server. */
public final class ReadTicket {

  // Guarded by this
  private boolean cancelled;
  private AutoCloseable open;
  private Thread waiting;

  /** A ticket nobody cancels. */
  public static ReadTicket none() {
    return new ReadTicket();
  }

  public synchronized boolean isCancelled() {
    return cancelled;
  }

  /** Ends the read: what it waits for is interrupted, what it reads is closed. */
  public void cancel() {
    AutoCloseable toClose;
    synchronized (this) {
      if (cancelled) {
        return;
      }
      cancelled = true;
      if (waiting != null) {
        waiting.interrupt();
      }
      toClose = open;
      open = null;
    }
    close(toClose);
  }

  /**
   * Opens what the read takes its data from, to close when the ticket is cancelled or by {@link
   * #release}.
   *
   * @throws IOException when it cannot be opened or when the ticket is cancelled
   */
  <T extends AutoCloseable> T open(Callable<T> opening) throws IOException {
    synchronized (this) {
      if (cancelled) {
        throw new IOException("Cancelled");
      }
      waiting = Thread.currentThread();
    }
    T opened = null;
    try {
      opened = opening.call();
    } catch (IOException | RuntimeException e) {
      throw e;
    } catch (Exception e) {
      throw new IOException(e);
    } finally {
      synchronized (this) {
        waiting = null;
        if (cancelled) {
          // The interruption is ours: the thread goes back to its pool without it
          Thread.interrupted();
        } else {
          open = opened;
        }
      }
    }
    if (isCancelled()) {
      close(opened);
      throw new IOException("Cancelled");
    }
    return opened;
  }

  void release() {
    AutoCloseable toClose;
    synchronized (this) {
      toClose = open;
      open = null;
    }
    close(toClose);
  }

  private static void close(AutoCloseable closeable) {
    if (closeable != null) {
      try {
        closeable.close();
      } catch (Exception e) {
        // Nothing is lost: the data was read, or is not wanted anymore
      }
    }
  }
}
