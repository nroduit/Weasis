/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.core.ui.util.tree;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import javax.swing.JTree;
import javax.swing.plaf.basic.BasicHTML;
import javax.swing.tree.DefaultMutableTreeNode;
import org.junit.jupiter.api.Test;

class DataTextRendererTest {

  private static Object htmlOf(DefaultMutableTreeNode node) {
    var renderer = new DefaultCheckboxTreeCellRenderer();
    renderer.getTreeCellRendererComponent(new JTree(node), node, false, false, true, 0, false);
    return renderer.label.getClientProperty(BasicHTML.propertyKey);
  }

  /** Security: the text of a DICOM object is not HTML, the mark a node adds to it is. */
  @Test
  void onlyANodeThatBuildsItsTextGivesHtml() {
    String data = "<html><b>description</b>"; // NON-NLS
    assertNull(htmlOf(new DefaultMutableTreeNode(data)));
    assertNotNull(
        htmlOf(
            new DefaultMutableTreeNode("a") {
              @Override
              public String toString() {
                return "<html><b>NEW</b> a</html>"; // NON-NLS
              }
            }));
  }
}
