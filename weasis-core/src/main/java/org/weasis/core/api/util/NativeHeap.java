/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.api.util;

import com.formdev.flatlaf.util.SystemInfo;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.IntSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Gives back to the system the native memory that was freed.
 *
 * <p>The pixels of the images are allocated by native code. With the C library of GNU/Linux, memory
 * that is freed goes back to the allocator, not to the system: after a large study is closed the
 * process keeps its size until something else allocates. {@code malloc_trim} asks the allocator to
 * return what it holds for nothing. Elsewhere (Windows, macOS, a C library without that function)
 * the allocator does it by itself and this class does nothing.
 *
 * <p>The call walks every arena of the allocator, so it is asked for after an event that frees a
 * lot (a patient, a study or a series leaves the model), never per image, and the requests that
 * come together make one call, off the calling thread.
 */
public final class NativeHeap {
  private static final Logger LOGGER = LoggerFactory.getLogger(NativeHeap.class);

  /** {@code -Dweasis.native.trim=false} turns it off. */
  public static final String P_TRIM = "weasis.native.trim";

  /** The buffers of a removed series are released in the moment that follows its removal. */
  static final long DELAY_MILLIS = 2_000;

  private static final NativeHeap DEFAULT =
      new NativeHeap(
          Boolean.parseBoolean(System.getProperty(P_TRIM, "true")) // NON-NLS
              ? mallocTrim().orElse(null)
              : null,
          DELAY_MILLIS);

  private final IntSupplier trimmer;
  private final long delayMillis;
  private final AtomicBoolean pending = new AtomicBoolean();

  /**
   * @param trimmer what returns the freed memory, answering 1 when some went back to the system;
   *     null when the platform needs nothing
   */
  NativeHeap(IntSupplier trimmer, long delayMillis) {
    this.trimmer = trimmer;
    this.delayMillis = delayMillis;
  }

  /** Whether freed native memory has to be given back by hand on this platform. */
  public static boolean isSupported() {
    return DEFAULT.trimmer != null;
  }

  /** Asks for the freed native memory to go back to the system, shortly and once per burst. */
  public static void trimSoon() {
    DEFAULT.soon();
  }

  /**
   * Gives the freed native memory back now, on the calling thread.
   *
   * @return whether some memory went back to the system
   */
  public static boolean trimNow() {
    return DEFAULT.now();
  }

  void soon() {
    if (trimmer == null || !pending.compareAndSet(false, true)) {
      return;
    }
    Thread.ofPlatform()
        .daemon()
        .name("native-heap-trim") // NON-NLS
        .start(
            () -> {
              try {
                Thread.sleep(delayMillis); // NOSONAR then a native call, not for a virtual thread
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
              }
              // open again before the call: what is freed during it asks for another one
              pending.set(false);
              now();
            });
  }

  boolean now() {
    if (trimmer == null) {
      return false;
    }
    try {
      boolean released = trimmer.getAsInt() == 1;
      LOGGER.debug("Native heap trimmed, memory returned to the system: {}", released);
      return released;
    } catch (RuntimeException e) {
      LOGGER.warn("Cannot trim the native heap", e);
      return false;
    }
  }

  /** {@code int malloc_trim(size_t pad)} of the GNU C library, when the process has it. */
  private static Optional<IntSupplier> mallocTrim() {
    if (!SystemInfo.isLinux) {
      return Optional.empty();
    }
    try {
      Linker linker = Linker.nativeLinker();
      Optional<MethodHandle> handle =
          linker
              .defaultLookup()
              .find("malloc_trim") // NON-NLS
              .map(
                  symbol ->
                      linker.downcallHandle(
                          symbol,
                          FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_LONG)));
      return handle.map(
          trim ->
              () -> {
                try {
                  return (int) trim.invokeExact(0L);
                } catch (Throwable e) {
                  throw new IllegalStateException(e);
                }
              });
    } catch (RuntimeException | LinkageError e) {
      // no native access, or a C library of another kind (musl has no malloc_trim)
      LOGGER.info("The native heap is not trimmed on this system: {}", e.toString());
      return Optional.empty();
    }
  }
}
