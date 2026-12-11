/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.base.explorer;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import javax.swing.Icon;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

class TreeNodeTest {

  @Test
  void theIconIsRequestedOncePerPath(@TempDir Path dir) {
    TreeNode node = new TreeNode(dir);
    assertTrue(node.requestIcon());
    assertFalse(node.requestIcon());

    Icon icon = Mockito.mock(Icon.class);
    node.setIcon(icon);
    assertSame(icon, node.getIcon());

    node.setNodePath(dir.resolve("other"));
    assertNull(node.getIcon());
    assertTrue(node.requestIcon());
  }
}
