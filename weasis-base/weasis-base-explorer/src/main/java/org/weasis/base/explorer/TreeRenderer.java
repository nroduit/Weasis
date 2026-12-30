/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.base.explorer;

import java.awt.Component;
import java.awt.EventQueue;
import java.io.File;
import java.util.concurrent.ExecutorService;
import javax.swing.Icon;
import javax.swing.JTree;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.DefaultTreeModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.util.ThreadUtil;

/**
 * Shows each folder with its system icon. The Windows shell takes tens of milliseconds for one icon
 * and the tree paints its rows again and again: a node loads its icon once, off the event dispatch
 * thread, and keeps the folder icon of the theme until then.
 */
public class TreeRenderer extends DefaultTreeCellRenderer {
  private static final Logger LOGGER = LoggerFactory.getLogger(TreeRenderer.class);

  private static final ExecutorService ICON_LOADER =
      ThreadUtil.newSingleThreadDaemonExecutor("Explorer icons"); // NON-NLS

  public TreeRenderer() {
    GuiUtils.disableHtml(this); // the name of a folder is not HTML
  }

  @Override
  public Component getTreeCellRendererComponent(
      final JTree tree,
      final Object value,
      final boolean isSelected,
      final boolean isExpanded,
      final boolean leaf,
      final int row,
      final boolean hasFocus) {
    final Component component =
        super.getTreeCellRendererComponent(
            tree, value, isSelected, isExpanded, leaf, row, hasFocus);

    if (value instanceof TreeNode treeNode) {
      Icon icon = treeNode.getIcon();
      if (icon != null) {
        setIcon(icon);
      } else if (treeNode.requestIcon()) {
        loadIcon(tree, treeNode);
      }
      setText(treeNode.toString());
    }
    return component;
  }

  private static void loadIcon(JTree tree, TreeNode node) {
    File file = node.getNodePath().toFile();
    ICON_LOADER.execute(
        () -> {
          try {
            Icon icon = JIUtility.getSystemIcon(file);
            EventQueue.invokeLater(
                () -> {
                  if (file.toPath().equals(node.getNodePath())) {
                    node.setIcon(icon);
                    if (tree.getModel() instanceof DefaultTreeModel model) {
                      model.nodeChanged(node);
                    }
                  }
                });
          } catch (RuntimeException e) {
            LOGGER.error("Cannot get the system icon of {}", file, e);
          }
        });
  }
}
