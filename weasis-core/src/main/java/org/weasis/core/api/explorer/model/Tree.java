/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.api.explorer.model;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;

public class Tree<T> {

  private final T head;

  private final ArrayList<Tree<T>> leafs = new ArrayList<>();

  private Tree<T> parent = null;

  private HashMap<T, Tree<T>> locate = new HashMap<>();

  // One lock for every node of a tree: the nodes share the map, and a node changes the list of its
  // parent. With one monitor per node, a removal under a node ran beside an addition from the root.
  private final Object lock;

  public Tree(T head) {
    this(head, new Object());
  }

  private Tree(T head, Object lock) {
    this.head = head;
    this.lock = lock;
    locate.put(head, this);
  }

  public void addLeaf(T root, T leaf) {
    synchronized (lock) {
      if (locate.containsKey(root)) {
        locate.get(root).addLeaf(leaf);
      } else {
        addLeaf(root).addLeaf(leaf);
      }
    }
  }

  private Tree<T> addLeaf(T leaf) {
    synchronized (lock) {
      Tree<T> t = new Tree<>(leaf, lock);
      leafs.add(t);
      t.parent = this;
      t.locate = this.locate;
      locate.put(leaf, t);
      return t;
    }
  }

  public void removeLeaf(T leaf) {
    synchronized (lock) {
      Tree<T> t = locate == null ? null : locate.get(leaf);
      if (t == null || t.parent == null) {
        return; // unknown, or the head of the tree, which has nothing to be removed from
      }
      t.parent.leafs.remove(t);
      t.parent = null;
      t.forget(locate);
    }
  }

  /**
   * Takes this node and everything under it out of the map of the tree it leaves. Without it the
   * map kept every descendant of a removed node, and with a model that lives as long as the
   * application, every series of every patient ever closed.
   */
  private void forget(HashMap<T, Tree<T>> map) {
    map.remove(head, this);
    locate = null;
    for (Tree<T> child : leafs) {
      child.forget(map);
    }
  }

  public Tree<T> setAsParent(T parentRoot) {
    synchronized (lock) {
      Tree<T> t = new Tree<>(parentRoot, lock);
      t.leafs.add(this);
      this.parent = t;
      t.locate = this.locate;
      t.locate.put(head, this);
      t.locate.put(parentRoot, t);
      return t;
    }
  }

  public T getHead() {
    return head;
  }

  public Tree<T> getTree(T element) {
    synchronized (lock) {
      return locate == null ? null : locate.get(element);
    }
  }

  public Tree<T> getParent() {
    synchronized (lock) {
      return parent;
    }
  }

  public Collection<T> getSuccessors(T root) {
    synchronized (lock) {
      Collection<T> successors = new ArrayList<>();
      Tree<T> tree = getTree(root);
      if (null != tree) {
        for (Tree<T> leaf : tree.leafs) {
          successors.add(leaf.head);
        }
      }
      return successors;
    }
  }

  public Collection<Tree<T>> getSubTrees() {
    return leafs;
  }

  public static <T> Collection<T> getSuccessors(T of, Collection<Tree<T>> in) {
    for (Tree<T> tree : in) {
      if (tree.locate.containsKey(of)) {
        return tree.getSuccessors(of);
      }
    }
    return new ArrayList<>();
  }

  @Override
  public String toString() {
    return printTree(0);
  }

  public void clear() {
    synchronized (lock) {
      locate.clear();
      leafs.clear();
      locate.put(head, this);
    }
  }

  private String printTree(int increment) {
    char[] value = new char[increment];
    Arrays.fill(value, ' ');
    String inc = new String(value);
    StringBuilder s = new StringBuilder(inc + head);
    for (Tree<T> child : leafs) {
      s.append("\n");
      s.append(child.printTree(increment + 2));
    }
    return s.toString();
  }
}
