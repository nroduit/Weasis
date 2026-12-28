/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.pref.node;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JList;
import javax.swing.JPanel;
import org.weasis.core.api.gui.util.AbstractItemDialogPage;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.util.LayeredEntries.Origin;
import org.weasis.core.ui.pref.LauncherPrefView;
import org.weasis.core.ui.pref.PreferenceDialog;
import org.weasis.dicom.explorer.Messages;

public class DicomNodeListView extends AbstractItemDialogPage {

  /** The title and the position of the page in the preference tree, known before it is built. */
  public static final String PAGE_TITLE = Messages.getString("DicomNodeListView.node_list");

  public static final int PAGE_POSITION = 605;

  public DicomNodeListView() {
    super(PAGE_TITLE, PAGE_POSITION);
    // Every change is written when it is made
    getProperties().setProperty(PreferenceDialog.KEY_SHOW_APPLY, Boolean.FALSE.toString());
    getProperties()
        .setProperty(AbstractItemDialogPage.KEY_SCOPE, AbstractItemDialogPage.SCOPE_USER);
    initGUI();
  }

  private void initGUI() {
    buildPanel(AbstractDicomNode.Type.DICOM_CALLING);
    buildPanel(AbstractDicomNode.Type.DICOM);
    buildPanel(AbstractDicomNode.Type.PRINTER);
    buildPanel(AbstractDicomNode.Type.WEB);
    // buildPanel(AbstractDicomNode.Type.WEB_QIDO);

    add(GuiUtils.boxYLastElement(LAST_FILLER_HEIGHT));
  }

  private void buildPanel(AbstractDicomNode.Type nodeType) {
    final JComboBox<AbstractDicomNode> nodeComboBox = new JComboBox<>();
    nodeComboBox.setRenderer(
        new DefaultListCellRenderer() {
          @Override
          public Component getListCellRendererComponent(
              JList<?> list, Object value, int index, boolean selected, boolean focus) {
            super.getListCellRendererComponent(list, value, index, selected, focus);
            setText(value instanceof AbstractDicomNode node ? displayName(node) : "");
            return this;
          }
        });
    AbstractDicomNode.loadDicomNodes(nodeComboBox, nodeType);
    AbstractDicomNode.addTooltipToComboList(nodeComboBox);
    GuiUtils.setPreferredWidth(nodeComboBox, 270, 150);
    JButton editButton = new JButton(Messages.common("edit"));
    JButton deleteButton = new JButton(Messages.common("delete"));
    JButton addNodeButton = new JButton(Messages.getString("DicomNodeListView.add_new"));
    deleteButton.addActionListener(_ -> AbstractDicomNode.deleteNodeActionPerformed(nodeComboBox));
    editButton.addActionListener(_ -> AbstractDicomNode.editNodeActionPerformed(nodeComboBox));
    addNodeButton.addActionListener(
        e -> AbstractDicomNode.addNodeActionPerformed(nodeComboBox, nodeType));

    // Only the user's own nodes can be changed: the site ones are read-only
    Runnable enableActions =
        () -> {
          boolean local =
              nodeComboBox.getSelectedItem() instanceof AbstractDicomNode node && node.isLocal();
          editButton.setEnabled(local);
          deleteButton.setEnabled(local);
        };
    nodeComboBox.addActionListener(e -> enableActions.run());
    enableActions.run();

    add(
        LauncherPrefView.buildItem(
            nodeType.toString(), nodeComboBox, editButton, deleteButton, addNodeButton));
    if (nodeType == AbstractDicomNode.Type.DICOM_CALLING) {
      // A calling node names this workstation (AE title, listener port): it never roams
      JPanel scope = new JPanel(new BorderLayout());
      scope.setBorder(GuiUtils.getEmptyBorder(3, 5, 3, 5));
      scope.setMinimumSize(new Dimension(0, 0));
      scope.add(GuiUtils.wrappingHint(Messages.getString("DicomNodeListView.calling_scope")));
      add(scope);
    }

    add(GuiUtils.boxVerticalStrut(BLOCK_SEPARATOR));
  }

  /** The description with where the node comes from, and whether the site locked it. */
  static String displayName(AbstractDicomNode node) {
    String description = String.valueOf(node.getDisplayName());
    if (node.isLocal()) {
      return description;
    }
    String suffix = Origin.SITE.displayName();
    if (node.isLocked()) {
      suffix += ", " + Origin.lockedName();
    }
    return description + " (" + suffix + ")";
  }

  @Override
  public void closeAdditionalWindow() {
    // Do nothing
  }

  @Override
  public void resetToDefaultValues() {
    // Do nothing
  }
}
