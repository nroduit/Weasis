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
import java.util.Objects;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import org.dcm4che3.net.Status;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.gui.util.AppProperties;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.gui.util.WinUtil;
import org.weasis.core.api.gui.util.WrapFlowLayout;
import org.weasis.core.api.net.auth.AuthMethod;
import org.weasis.core.api.net.auth.OAuth2ServiceFactory;
import org.weasis.core.api.util.Bundles;
import org.weasis.core.util.StringUtil;
import org.weasis.core.util.StringUtil.Suffix;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.exp.CheckTreeModel;
import org.weasis.dicom.explorer.exp.ExportDicomView;
import org.weasis.dicom.explorer.pref.node.AbstractDicomNode;
import org.weasis.dicom.explorer.pref.node.AbstractDicomNode.UsageType;
import org.weasis.dicom.explorer.pref.node.AuthenticationPersistence;
import org.weasis.dicom.explorer.pref.node.DefaultDicomNode;
import org.weasis.dicom.explorer.pref.node.DicomWebNode;
import org.weasis.dicom.op.CStore;
import org.weasis.dicom.param.AdvancedParams;
import org.weasis.dicom.param.ConnectOptions;
import org.weasis.dicom.param.DicomNode;
import org.weasis.dicom.param.DicomProgress;
import org.weasis.dicom.param.DicomState;
import org.weasis.dicom.send.internal.Activator;
import org.weasis.dicom.web.ContentType;

public class SendDicomView extends ExportDicomView {

  private static final Logger LOGGER = LoggerFactory.getLogger(SendDicomView.class);

  private static final String LAST_SEL_NODE = "lastSelNode";
  private static final String LAST_CALLING_NODE = "lastCallingNode";

  private final JComboBox<AbstractDicomNode> comboNode = new JComboBox<>();
  private final JComboBox<AbstractDicomNode> comboCallingNode = new JComboBox<>();
  private AuthMethod authMethod;

  public SendDicomView(DicomModel dicomModel, CheckTreeModel treeModel) {
    super(Messages.getString("SendDicomView.title"), 5, dicomModel, treeModel);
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
    AbstractDicomNode.loadDicomNodes(comboNode, AbstractDicomNode.Type.DICOM, UsageType.STORAGE);
    AbstractDicomNode.loadDicomNodes(comboNode, AbstractDicomNode.Type.WEB, UsageType.STORAGE);
    String desc = Activator.EXPORT_PERSISTENCE.getProperty(LAST_SEL_NODE);
    AbstractDicomNode.selectDicomNode(comboNode.getModel(), desc);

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
    if (node != null) {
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

  protected boolean exportAction(List<String> files, DicomProgress dicomProgress) {
    Object selectedItem = comboNode.getSelectedItem();
    if (selectedItem instanceof final DefaultDicomNode node) {
      String weasisAet =
          GuiUtils.getUICore().getSystemPreferences().getProperty("weasis.aet"); // NON-NLS
      if (!StringUtil.hasText(weasisAet)) {
        weasisAet =
            comboCallingNode.getSelectedItem() == null
                ? "WEASIS_AE" // NON-NLS
                : ((DefaultDicomNode) comboCallingNode.getSelectedItem()).getAeTitle();
      }
      AdvancedParams params = new AdvancedParams();
      ConnectOptions connectOptions = new ConnectOptions();
      connectOptions.setConnectTimeout(3000);
      connectOptions.setAcceptTimeout(5000);
      params.setConnectOptions(connectOptions);
      try {
        node.applyTls(params);
      } catch (java.io.IOException e) {
        showErrorMessage(null, null, new DicomState(Status.UnableToProcess, e.getMessage(), null));
        return false;
      }
      final DicomState state =
          CStore.process(
              params, new DicomNode(weasisAet), node.getDicomNode(), files, dicomProgress);
      if (state.getStatus() != Status.Success && state.getStatus() != Status.Cancel) {
        showErrorMessage(null, null, state);
        return false;
      } else {
        LOGGER.info("Dicom send: {}", state.getMessage());
      }
    } else if (selectedItem instanceof final DicomWebNode node) {
      AuthMethod auth = AuthenticationPersistence.getAuthMethod(node.getAuthMethodUid());
      if (!OAuth2ServiceFactory.NO_AUTH.equals(auth)) {
        String oldCode = auth.getCode();
        authMethod = auth;
        if (authMethod.getToken() == null) {
          return false;
        }
        if (!Objects.equals(oldCode, authMethod.getCode())) {
          AuthenticationPersistence.saveMethod();
        }
      }

      try (StowRS stowRS =
          new StowRS(
              node.getUrl().toString(),
              ContentType.APPLICATION_DICOM,
              AppProperties.WEASIS_NAME,
              node.getHeaders())) {
        DicomState state = stowRS.uploadDicom(files, true, authMethod);
        if (state.getStatus() != Status.Success && state.getStatus() != Status.Cancel) {
          showErrorMessage(null, null, state);
          return false;
        }
      } catch (Exception e) {
        showErrorMessage("StowRS error: {}", e, null); // NON-NLS
        return false;
      }
    }
    return true;
  }

  private void showErrorMessage(String title, Exception e, DicomState state) {
    if (e != null) {
      LOGGER.error(title, e.getMessage());
    }
    GuiExecutor.execute(
        () ->
            JOptionPane.showMessageDialog(
                WinUtil.getValidComponent(exportTree),
                state == null
                    ? Objects.requireNonNull(e).getMessage()
                    : StringUtil.getTruncatedString(state.getMessage(), 150, Suffix.THREE_PTS),
                getTitle(),
                JOptionPane.ERROR_MESSAGE));
  }
}
