/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.api.explorer.model;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.locks.LockSupport;
import org.junit.jupiter.api.Test;

class TreeTest {

  @Test
  void aLeafIsFoundUnderItsParentUntilItIsRemoved() {
    Tree<String> tree = new Tree<>("root"); // NON-NLS
    tree.addLeaf("root", "patient"); // NON-NLS
    tree.addLeaf("patient", "study"); // NON-NLS
    assertEquals(List.of("study"), List.copyOf(tree.getSuccessors("patient"))); // NON-NLS

    tree.getTree("patient").removeLeaf("study"); // NON-NLS
    assertAll(
        () -> assertNull(tree.getTree("study")), // NON-NLS
        () -> assertTrue(tree.getSuccessors("patient").isEmpty())); // NON-NLS
  }

  /** A model lives as long as the application: a closed patient must leave nothing in it. */
  @Test
  void removingANodeForgetsEverythingUnderIt() {
    Tree<String> tree = new Tree<>("root"); // NON-NLS
    tree.addLeaf("root", "patient"); // NON-NLS
    tree.addLeaf("patient", "study"); // NON-NLS
    tree.addLeaf("study", "series"); // NON-NLS
    tree.addLeaf("root", "other"); // NON-NLS

    tree.removeLeaf("patient"); // NON-NLS
    tree.removeLeaf("root"); // NON-NLS the head is not removed, and nothing fails
    assertAll(
        () -> assertNull(tree.getTree("patient")), // NON-NLS
        () -> assertNull(tree.getTree("study")), // NON-NLS
        () -> assertNull(tree.getTree("series")), // NON-NLS
        () -> assertEquals(List.of("other"), List.copyOf(tree.getSuccessors("root")))); // NON-NLS

    // the same names loaded again are new nodes, not what was left of the old ones
    tree.addLeaf("root", "patient"); // NON-NLS
    tree.addLeaf("patient", "study"); // NON-NLS
    assertTrue(tree.getSuccessors("study").isEmpty()); // NON-NLS
  }

  /** A loader adds series from the root while the user removes some from their study node. */
  @Test
  void addingFromTheRootAndRemovingFromANodeDoNotCorruptTheTree() throws InterruptedException {
    int count = 5_000;
    BlockingQueue<String> added = new LinkedBlockingQueue<>();
    Tree<String> tree = new Tree<>("root"); // NON-NLS
    tree.addLeaf("root", "study"); // NON-NLS
    List<Throwable> failures = new CopyOnWriteArrayList<>();
    CountDownLatch start = new CountDownLatch(1);
    Thread adder =
        worker(
            start,
            failures,
            () -> {
              for (int i = 0; i < count; i++) {
                tree.addLeaf("study", "keep" + i); // NON-NLS
                tree.addLeaf("study", "drop" + i); // NON-NLS
                added.add("drop" + i); // NON-NLS
              }
            });
    Thread remover =
        worker(
            start,
            failures,
            () -> {
              Tree<String> study = tree.getTree("study"); // NON-NLS
              try {
                for (int i = 0; i < count; i++) {
                  study.removeLeaf(added.take());
                }
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
              }
            });
    Thread reader =
        worker(
            start,
            failures,
            () -> {
              while (adder.isAlive() || remover.isAlive()) {
                tree.getSuccessors("study").size(); // NON-NLS
                LockSupport.parkNanos(100_000);
              }
            });
    start.countDown();
    adder.join(60_000);
    remover.join(60_000);
    reader.join(60_000);

    assertAll(
        () -> assertEquals(List.of(), failures),
        () -> assertEquals(count, tree.getSuccessors("study").size()), // NON-NLS
        () -> assertNull(tree.getTree("drop0")), // NON-NLS
        () -> assertEquals("keep" + (count - 1), tree.getTree("keep" + (count - 1)).getHead()));
  }

  private static Thread worker(CountDownLatch start, List<Throwable> failures, Runnable work) {
    Thread thread =
        new Thread(
            () -> {
              try {
                start.await();
                work.run();
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
              } catch (RuntimeException e) {
                failures.add(e);
              }
            });
    thread.setDaemon(true);
    thread.start();
    return thread;
  }
}
