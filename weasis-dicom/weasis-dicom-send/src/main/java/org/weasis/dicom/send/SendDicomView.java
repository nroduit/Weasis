/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.send;

import java.util.List;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import org.dcm4che3.net.Status;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.gui.util.WinUtil;
import org.weasis.core.api.gui.util.WrapFlowLayout;
import org.weasis.core.api.util.Bundles;
import org.weasis.core.util.StringUtil;
import org.weasis.core.util.StringUtil.Suffix;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.exp.CheckTreeModel;
import org.weasis.dicom.explorer.exp.ExportDicomView;
import org.weasis.dicom.explorer.exp.StoreResult;
import org.weasis.dicom.explorer.pref.node.AbstractDicomNode;
import org.weasis.dicom.explorer.pref.node.AbstractDicomNode.UsageType;
import org.weasis.dicom.explorer.pref.node.DefaultDicomNode;
import org.weasis.dicom.explorer.pref.node.DicomEcho;
import org.weasis.dicom.explorer.pref.node.StorageNodes;
import org.weasis.dicom.param.DicomProgress;
import org.weasis.dicom.param.DicomState;
import org.weasis.dicom.send.internal.Activator;

public class SendDicomView extends ExportDicomView {

  private static final Logger LOGGER = LoggerFactory.getLogger(SendDicomView.class);

  private static final String LAST_SEL_NODE = "lastSelNode";
  private static final String LAST_CALLING_NODE = "lastCallingNode";

  private final JComboBox<AbstractDicomNode> comboNode = new JComboBox<>();
  private final JComboBox<AbstractDicomNode> comboCallingNode = new JComboBox<>();
  private final AbstractDicomNode fixedNode;

  public SendDicomView(DicomModel dicomModel, CheckTreeModel treeModel) {
    this(dicomModel, treeModel, null);
  }

  /**
   * @param fixedNode the only destination offered, null for the storage nodes with the last one
   *     used selected
   */
  public SendDicomView(
      DicomModel dicomModel, CheckTreeModel treeModel, AbstractDicomNode fixedNode) {
    super(Messages.getString("SendDicomView.title"), 5, dicomModel, treeModel);
    this.fixedNode = fixedNode;
    initialize();
  }

  @Override
  public SendDicomView initGUI() {
    final JLabel lblDest =
        new JLabel(Bundles.field(Messages.getString("SendDicomView.destination")));
    GuiUtils.setPreferredWidth(comboNode, 210, 100);
    AbstractDicomNode.addTooltipToComboList(comboNode);

    // the calling node wraps under the destination when the side is narrow
    JPanel row =
        new JPanel(
            new WrapFlowLayout(
                GuiUtils.getScaleLength(ITEM_SEPARATOR),
                GuiUtils.getScaleLength(ITEM_SEPARATOR_SMALL)));
    row.add(lblDest, WrapFlowLayout.KEEP_WITH_NEXT);
    row.add(comboNode, WrapFlowLayout.FILL);
    if (comboCallingNode.getItemCount() > 0) {
      AbstractDicomNode.addTooltipToComboList(comboCallingNode);
      JLabel lblCalling = new JLabel(Bundles.field(Messages.common("calling_node")));
      GuiUtils.setPreferredWidth(comboCallingNode, 160, 100);
      row.add(lblCalling, WrapFlowLayout.KEEP_WITH_NEXT);
      row.add(comboCallingNode, WrapFlowLayout.FILL);
    }
    addHeaderRow(row);

    super.initGUI();
    return this;
  }

  protected void initialize() {
    if (fixedNode == null) {
      StorageNodes.list().forEach(comboNode::addItem);
      // the last destination of the user, else the default one
      String desc = Activator.EXPORT_PERSISTENCE.getProperty(LAST_SEL_NODE);
      if (!StringUtil.hasText(desc)) {
        desc = StorageNodes.defaultNode().map(AbstractDicomNode::getId).orElse(null);
      }
      AbstractDicomNode.selectDicomNode(comboNode.getModel(), desc);
    } else {
      comboNode.addItem(fixedNode);
    }

    String weasisAet =
        GuiUtils.getUICore().getSystemPreferences().getProperty("weasis.aet"); // NON-NLS
    if (!StringUtil.hasText(weasisAet)) {
      AbstractDicomNode.loadDicomNodes(
          comboCallingNode, AbstractDicomNode.Type.DICOM_CALLING, UsageType.STORAGE);
      String calling = Activator.EXPORT_PERSISTENCE.getProperty(LAST_CALLING_NODE);
      AbstractDicomNode.selectDicomNode(comboCallingNode.getModel(), calling);
    }
  }

  public void applyChange() {
    final AbstractDicomNode node = (AbstractDicomNode) comboNode.getSelectedItem();
    // a destination fixed by the site is not the choice of the user
    if (node != null && fixedNode == null) {
      Activator.EXPORT_PERSISTENCE.setProperty(LAST_SEL_NODE, node.getDescription());
    }
    final AbstractDicomNode callingNode = (AbstractDicomNode) comboCallingNode.getSelectedItem();
    if (callingNode != null) {
      Activator.EXPORT_PERSISTENCE.setProperty(LAST_CALLING_NODE, callingNode.getDescription());
    }
  }

  @Override
  public void closeAdditionalWindow() {
    applyChange();
    super.closeAdditionalWindow();
  }

  @Override
  protected StoreResult exportAction(List<String> files, DicomProgress dicomProgress) {
    if (!(comboNode.getSelectedItem() instanceof AbstractDicomNode node)) {
      return null;
    }
    StoreResult result = DicomSender.send(node, callingAet(), files, dicomProgress);
    if (!result.anyStored()) {
      // a cancel before the first object is the choice of the user, not an error
      if (result.state().getStatus() != Status.Cancel) {
        showErrorMessage(result.state());
      }
      return result;
    }
    LOGGER.info("Dicom send: {}", result.state().getMessage());
    if (fixedNode == null) {
      // the side tool is not closed as a dialog is: the destination is kept once it was used
      Activator.EXPORT_PERSISTENCE.setProperty(LAST_SEL_NODE, node.getDescription());
    }
    return result;
  }

  @Override
  protected String getDestinationName() {
    return comboNode.getSelectedItem() instanceof AbstractDicomNode node
        ? node.getDisplayName()
        : null;
  }

  private String callingAet() {
    String weasisAet =
        GuiUtils.getUICore().getSystemPreferences().getProperty("weasis.aet"); // NON-NLS
    if (StringUtil.hasText(weasisAet)) {
      return weasisAet;
    }
    return comboCallingNode.getSelectedItem() instanceof DefaultDicomNode calling
        ? calling.getAeTitle()
        : DicomEcho.DEFAULT_CALLING_AET;
  }

  private void showErrorMessage(DicomState state) {
    GuiExecutor.execute(
        () ->
            JOptionPane.showMessageDialog(
                WinUtil.getValidComponent(exportTree),
                GuiUtils.plainMessage(
                    StringUtil.getTruncatedString(state.getMessage(), 150, Suffix.THREE_PTS)),
                getTitle(),
                JOptionPane.ERROR_MESSAGE));
  }
}
