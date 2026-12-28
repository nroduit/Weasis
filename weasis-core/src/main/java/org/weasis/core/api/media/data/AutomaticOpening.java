/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.api.media.data;

import java.util.function.Supplier;

/**
 * An opening the application decides by itself: the layout of a hanging protocol, the first series
 * of a patient, a kept session. Unlike an opening the user asks for, it does not start again the
 * transfer of a series the user stopped ({@link SeriesImporter#startPending}).
 */
public final class AutomaticOpening {

  private static final ScopedValue<Boolean> RUNNING = ScopedValue.newInstance();

  private AutomaticOpening() {}

  /** Runs an automatic opening; on the thread that fills the views. */
  public static void run(Runnable opening) {
    ScopedValue.where(RUNNING, Boolean.TRUE).run(opening);
  }

  /** Same as {@link #run(Runnable)} for an opening that returns what it shows. */
  public static <T> T get(Supplier<T> opening) {
    return ScopedValue.where(RUNNING, Boolean.TRUE).call(opening::get);
  }

  static boolean isRunning() {
    return RUNNING.isBound();
  }
}
