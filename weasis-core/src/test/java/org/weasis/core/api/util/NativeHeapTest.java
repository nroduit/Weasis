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

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class NativeHeapTest {

  /** A patient closed removes many series: the allocator is walked once, not once per series. */
  @Test
  void theRequestsOfABurstMakeOneCall() throws InterruptedException {
    AtomicInteger calls = new AtomicInteger();
    CountDownLatch done = new CountDownLatch(1);
    NativeHeap heap =
        new NativeHeap(
            () -> {
              calls.incrementAndGet();
              done.countDown();
              return 1;
            },
            200);

    for (int i = 0; i < 50; i++) {
      heap.soon();
    }
    assertEquals(0, calls.get(), "nothing on the calling thread");
    assertTrue(done.await(5, TimeUnit.SECONDS));
    Thread.sleep(400);
    assertEquals(1, calls.get());

    // what is freed later is given back too
    CountDownLatch again = new CountDownLatch(1);
    NativeHeap second =
        new NativeHeap(
            () -> {
              again.countDown();
              return 0;
            },
            1);
    second.soon();
    assertTrue(again.await(5, TimeUnit.SECONDS));
    Thread.sleep(50);
    assertFalse(second.now(), "the allocator had nothing to return");
  }

  @Test
  void aPlatformThatNeedsNothingAndAFailingCallAreHarmless() {
    NativeHeap none = new NativeHeap(null, 1);
    none.soon();
    assertFalse(none.now());

    NativeHeap failing =
        new NativeHeap(
            () -> {
              throw new IllegalStateException("no such function"); // NON-NLS
            },
            1);
    assertFalse(failing.now());
  }

  /** The real call, where the C library has it: it must link and return. */
  @Test
  void theCallOfThisPlatformReturns() {
    assertDoesNotThrow(NativeHeap::trimNow);
    if (!NativeHeap.isSupported()) {
      assertFalse(NativeHeap.trimNow());
    }
  }
}
