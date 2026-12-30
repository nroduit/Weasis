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

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator.ReplaceUnderscores;
import org.junit.jupiter.api.Test;
import org.weasis.dicom.explorer.exp.ExplorerTask;

@DisplayNameGeneration(ReplaceUnderscores.class)
class LoadingQueueTest {

  private final LoadingQueue queue = new LoadingQueue("test");
  private volatile CountDownLatch release = new CountDownLatch(1);
  private final List<String> done = new CopyOnWriteArrayList<>();

  @AfterEach
  void tearDown() {
    release.countDown();
    queue.shutdownNow();
  }

  private void awaitRelease() {
    await(release);
  }

  private static void await(CountDownLatch latch) {
    try {
      latch.await();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private void occupy() throws InterruptedException {
    CountDownLatch started = new CountDownLatch(1);
    // The latch of this moment: a test that replaces it right after must still free this load
    CountDownLatch gate = release;
    queue.executeLoad(
        () -> {
          started.countDown();
          await(gate);
          done.add("first");
        });
    assertTrue(started.await(10, TimeUnit.SECONDS));
  }

  private ExplorerTask<Boolean, String> task(String name, boolean listed) {
    return new ExplorerTask<>(name, false) {
      @Override
      public boolean isListedWhileWaiting() {
        return listed;
      }

      @Override
      protected Boolean doInBackground() {
        done.add(name);
        return true;
      }
    };
  }

  private void finish() throws InterruptedException {
    release.countDown();
    queue.shutdown();
    assertTrue(queue.awaitTermination(10, TimeUnit.SECONDS));
  }

  @Test
  void only_the_loads_the_user_asked_for_are_counted_while_they_wait() throws Exception {
    occupy();
    assertEquals(0, queue.waitingCount(), "the current load does not wait");
    queue.execute(task("folder", true));
    queue.executeLoad(() -> done.add("archive"));
    queue.execute(task("object", false));
    queue.execute(() -> done.add("other"));
    assertEquals(2, queue.waitingCount());
    finish();
    assertAll(
        () -> assertEquals(0, queue.waitingCount()),
        () -> assertEquals(List.of("first", "folder", "archive", "object", "other"), done));
  }

  @Test
  void giving_up_leaves_the_current_load_and_the_other_work() throws Exception {
    occupy();
    ExplorerTask<Boolean, String> folder = task("folder", true);
    queue.execute(folder);
    queue.executeLoad(() -> done.add("archive"));
    queue.execute(task("object", false));
    queue.cancelWaiting();
    assertAll(() -> assertEquals(0, queue.waitingCount()), () -> assertTrue(folder.isCancelled()));
    finish();
    assertEquals(List.of("first", "object"), done);
  }

  @Test
  void a_load_ends_with_everything_it_queued() throws Exception {
    CountDownLatch filesStarted = new CountDownLatch(1);
    occupy();
    LoadingQueue.Tracked archive =
        queue.executeLoad(
            () ->
                queue.executeLoad(
                    () -> {
                      queue.execute(
                          () -> {
                            filesStarted.countDown();
                            awaitRelease();
                          });
                      done.add("inner archive");
                    }));
    LoadingQueue.Tracked other = queue.executeTracked(task("other", true));
    assertFalse(archive.isEnded(), "it waits");
    CountDownLatch first = release;
    release = new CountDownLatch(1);
    first.countDown();
    assertTrue(filesStarted.await(10, TimeUnit.SECONDS));
    assertAll(
        () -> assertEquals(List.of("first", "other", "inner archive"), done),
        () -> assertFalse(archive.isEnded(), "its files are still read"),
        () -> assertTrue(other.isEnded(), "the other loads do not count"));
    finish();
    assertTrue(archive.isEnded());
  }

  @Test
  void a_load_that_fails_or_is_given_up_has_ended() throws Exception {
    LoadingQueue.Tracked failed =
        queue.executeLoad(
            () -> {
              throw new IllegalStateException("expected by the test");
            });
    occupy();
    assertTrue(failed.isEnded());
    LoadingQueue.Tracked archive = queue.executeLoad(() -> done.add("archive"));
    queue.cancelWaiting();
    assertTrue(archive.isEnded());
  }

  @Test
  void the_listeners_know_when_a_load_waits_and_starts() throws Exception {
    List<Integer> counts = new CopyOnWriteArrayList<>();
    occupy();
    queue.addWaitingListener(() -> counts.add(queue.waitingCount()));
    queue.execute(task("folder", true));
    finish();
    assertEquals(List.of(1, 0), counts);
    assertFalse(done.isEmpty());
  }
}
