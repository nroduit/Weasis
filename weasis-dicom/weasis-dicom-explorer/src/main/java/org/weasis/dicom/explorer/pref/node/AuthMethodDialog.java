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

import java.awt.FlowLayout;
import java.awt.Window;
import java.util.Objects;
import java.util.UUID;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.border.Border;
import net.miginfocom.swing.MigLayout;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.gui.util.WinUtil;
import org.weasis.core.api.net.NetworkUtil;
import org.weasis.core.api.net.auth.AuthMethod;
import org.weasis.core.api.net.auth.AuthProvider;
import org.weasis.core.api.net.auth.AuthRegistration;
import org.weasis.core.api.net.auth.DefaultAuthMethod;
import org.weasis.core.api.net.auth.OAuth2ServiceFactory;
import org.weasis.core.api.util.Bundles;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.explorer.Messages;

public class AuthMethodDialog extends JDialog {

  private final AuthMethod authMethod;
  private final JComboBox<AuthMethod> parentCombobox;
  private final JComboBox<AuthMethod> comboBoxAuth = new JComboBox<>();
  private final Border spaceY = BorderFactory.createEmptyBorder(10, 3, 0, 3);
  private final JTextField name = new JTextField(50);
  private final JTextField authorizationURI = new JTextField(50);
  private final JTextField tokenURI = new JTextField(50);
  private final JTextField revokeTokenURI = new JTextField(50);
  private final JCheckBox oidc = new JCheckBox("OpenID Connect"); // NON-NLS
  private final JTextField clientID = new JTextField(50);
  private final JTextField clientSecret = new JTextField(50);
  private final JTextField scope = new JTextField(50);
  private final JTextField audience = new JTextField(50);
  private final JComboBox<String> grantType =
      new JComboBox<>(new String[] {AuthRegistration.CODE, AuthRegistration.CLIENT_CREDENTIALS});

  public AuthMethodDialog(
      Window parent, String title, AuthMethod authMethod, JComboBox<AuthMethod> parentCombobox) {
    super(parent, title, ModalityType.APPLICATION_MODAL);
    this.parentCombobox = parentCombobox;
    comboBoxAuth.addItem(OAuth2ServiceFactory.GOOGLE_AUTH_TEMPLATE);
    comboBoxAuth.addItem(OAuth2ServiceFactory.KEYCLOAK_TEMPLATE);
    boolean addAuth = false;
    if (authMethod == null) {
      addAuth = true;
      this.authMethod =
          new DefaultAuthMethod(
              UUID.randomUUID().toString(),
              new AuthProvider(null, null, null, null, false),
              AuthRegistration.empty());
      this.authMethod.setLocal(true);
    } else {
      this.authMethod = authMethod;
    }
    initComponents(addAuth);
    fill(this.authMethod);
    pack();
  }

  private void initComponents(boolean addAuth) {
    JPanel panel = new JPanel();
    panel.setLayout(new MigLayout("insets 10lp 15lp 10lp 15lp", "[grow ,fill][grow 0]")); // NON-NLS

    if (addAuth) {
      buildHeader(panel);
    }
    panel.add(new JLabel(Bundles.labeled("ID", authMethod.getUid())), "newline, spanx"); // NON-NLS
    panel.add(getProvider(), "newline, spanx"); // NON-NLS
    panel.add(getRegistration(), "newline, spanx"); // NON-NLS
    buildFooter(panel);
    setContentPane(panel);
  }

  private void buildFooter(JPanel panel) {
    JButton okButton = new JButton(Messages.common("ok"));
    okButton.addActionListener(e -> okButtonActionPerformed());
    JButton cancelButton = new JButton(Messages.common("cancel"));
    cancelButton.addActionListener(e -> dispose());
    JButton helpButton = GuiUtils.createHelpButton("administer/dicomweb-config/"); // NON-NLS
    panel.add(
        GuiUtils.getFlowLayoutPanel(
            FlowLayout.TRAILING,
            0,
            0,
            helpButton,
            GuiUtils.boxHorizontalStrut(15),
            okButton,
            GuiUtils.boxHorizontalStrut(15),
            cancelButton),
        "newline, spanx, gap 15lp 0lp 10lp 10lp, alignx trailing"); // NON-NLS
  }

  public void buildHeader(JPanel panel) {
    JLabel headersLabel = new JLabel(Messages.getString("template") + StringUtil.COLON);
    JButton buttonFill = new JButton(Messages.getString("fill"));
    buttonFill.addActionListener(
        e -> {
          AuthMethod m = (AuthMethod) comboBoxAuth.getSelectedItem();
          if (OAuth2ServiceFactory.KEYCLOAK_TEMPLATE.equals(m)) {
            JTextField textFieldName = new JTextField();
            JTextField textFieldURL = new JTextField();
            JTextField textFieldRealm = new JTextField();

            Object[] inputFields = {
              Messages.common("name"),
              textFieldName,
              Messages.getString("AuthMethodDialog.base_url"),
              textFieldURL,
              Messages.getString("AuthMethodDialog.realm"),
              textFieldRealm
            };

            int option =
                JOptionPane.showConfirmDialog(
                    WinUtil.getValidComponent(this),
                    inputFields,
                    Messages.getString("enter.keycloak.inf"),
                    JOptionPane.OK_CANCEL_OPTION,
                    JOptionPane.PLAIN_MESSAGE);

            if (option == JOptionPane.OK_OPTION) {
              AuthProvider p =
                  OAuth2ServiceFactory.buildKeycloakProvider(
                      textFieldName.getText(), textFieldURL.getText(), textFieldRealm.getText());
              m = new DefaultAuthMethod(UUID.randomUUID().toString(), p, m.getAuthRegistration());
              m.setLocal(true);
            }
          }
          fill(m);
        });

    panel.add(
        GuiUtils.getFlowLayoutPanel(
            0, 0, headersLabel, comboBoxAuth, GuiUtils.boxHorizontalStrut(15), buttonFill),
        GuiUtils.NEWLINE);
  }

  private static JLabel fieldLabel(String text) {
    return new JLabel(text + StringUtil.COLON);
  }

  public JPanel getProvider() {
    MigLayout layout = new MigLayout("fillx, insets 5lp", "[trailing]rel[grow,fill]"); // NON-NLS
    JPanel panel = new JPanel(layout);
    panel.setBorder(
        BorderFactory.createCompoundBorder(
            spaceY, GuiUtils.getTitledBorder(Messages.getString("AuthMethodDialog.provider"))));

    panel.add(fieldLabel(Messages.common("name")), GuiUtils.NEWLINE);
    panel.add(name, "");
    GuiUtils.addValidation(name, StringUtil::hasText);
    panel.add(
        fieldLabel(Messages.getString("AuthMethodDialog.authorization_uri")), GuiUtils.NEWLINE);
    panel.add(authorizationURI, "");
    GuiUtils.addValidation(authorizationURI, NetworkUtil::isValidUrlLikeUri);
    panel.add(fieldLabel(Messages.getString("AuthMethodDialog.token_uri")), GuiUtils.NEWLINE);
    GuiUtils.addValidation(tokenURI, NetworkUtil::isValidUrlLikeUri);
    panel.add(tokenURI, "");
    panel.add(fieldLabel(Messages.getString("AuthMethodDialog.revoke_uri")), GuiUtils.NEWLINE);
    GuiUtils.addValidation(revokeTokenURI, NetworkUtil::isValidUrlLikeUri);
    panel.add(revokeTokenURI, "");
    return panel;
  }

  public JPanel getRegistration() {
    MigLayout layout = new MigLayout("fillx, ins 5lp", "[trailing]rel[grow,fill]"); // NON-NLS
    JPanel panel = new JPanel(layout);
    panel.setBorder(
        BorderFactory.createCompoundBorder(
            spaceY, GuiUtils.getTitledBorder(Messages.getString("AuthMethodDialog.registration"))));

    panel.add(fieldLabel(Messages.getString("AuthMethodDialog.grant_type")), GuiUtils.NEWLINE);
    panel.add(grantType, "");
    panel.add(fieldLabel(Messages.getString("AuthMethodDialog.client_id")), GuiUtils.NEWLINE);
    panel.add(clientID, "");
    panel.add(fieldLabel(Messages.getString("AuthMethodDialog.client_secret")), GuiUtils.NEWLINE);
    panel.add(clientSecret, "");
    panel.add(fieldLabel(Messages.getString("AuthMethodDialog.scope")), GuiUtils.NEWLINE);
    panel.add(scope, "");
    panel.add(fieldLabel(Messages.getString("AuthMethodDialog.audience")), GuiUtils.NEWLINE);
    panel.add(audience, "");
    return panel;
  }

  private void fill(AuthMethod authMethod) {
    if (authMethod != null) {
      AuthProvider provider = authMethod.getAuthProvider();
      name.setText(provider.name());
      authorizationURI.setText(provider.authorizationUri());
      tokenURI.setText(provider.tokenUri());
      revokeTokenURI.setText(provider.revokeTokenUri());
      oidc.setSelected(provider.openId());

      AuthRegistration reg = authMethod.getAuthRegistration();
      clientID.setText(reg.clientId());
      clientSecret.setText(reg.clientSecret());
      scope.setText(reg.scope());
      audience.setText(reg.audience());
      grantType.setSelectedItem(reg.getAuthorizationGrantType());
    }
  }

  private void okButtonActionPerformed() {
    String n = name.getText();
    String authURI = authorizationURI.getText();
    String tURI = tokenURI.getText();
    String rURI = revokeTokenURI.getText();

    if (!StringUtil.hasText(n)
        || !StringUtil.hasText(authURI)
        || !NetworkUtil.isValidUrlLikeUri(authURI)
        || !NetworkUtil.isValidUrlLikeUri(tURI)
        || !NetworkUtil.isValidUrlLikeUri(tURI)) {
      JOptionPane.showMessageDialog(
          WinUtil.getValidComponent(this),
          Messages.getString("missing.fields"),
          Messages.common("error"),
          JOptionPane.ERROR_MESSAGE);
      return;
    }

    // Create new AuthProvider since it's a record (immutable)
    AuthProvider currentProvider = authMethod.getAuthProvider();
    boolean addMethod = currentProvider.name() == null;
    AuthProvider newProvider = new AuthProvider(n, authURI, tURI, rURI, oidc.isSelected());

    // Create new AuthRegistration since it's a record (immutable)
    DefaultAuthMethod updatedAuth = updateAuthMethod(newProvider);

    // Update the parent combobox
    if (addMethod) {
      parentCombobox.addItem(updatedAuth);
      parentCombobox.setSelectedItem(updatedAuth);
    } else {
      // Replace the existing item in the combobox
      int index = -1;
      for (int i = 0; i < parentCombobox.getItemCount(); i++) {
        if (parentCombobox.getItemAt(i).getUid().equals(authMethod.getUid())) {
          index = i;
          break;
        }
      }
      if (index >= 0) {
        parentCombobox.removeItemAt(index);
        parentCombobox.insertItemAt(updatedAuth, index);
        parentCombobox.setSelectedIndex(index);
      }
    }

    comboBoxAuth.repaint();

    // Persist so the new/edited method is still available the next time any dialog reopens.
    AuthenticationPersistence.addOrUpdateMethod(updatedAuth);

    dispose();
  }

  private DefaultAuthMethod updateAuthMethod(AuthProvider newProvider) {
    AuthRegistration newRegistration =
        new AuthRegistration(
            clientID.getText(),
            clientSecret.getText(),
            scope.getText(),
            audience.getText(),
            authMethod.getAuthRegistration().user(), // preserve existing user
            (String) grantType.getSelectedItem());

    // Since AuthMethod implementations might be immutable too, we need to handle this properly
    DefaultAuthMethod updatedAuth =
        new DefaultAuthMethod(authMethod.getUid(), newProvider, newRegistration);
    updatedAuth.setLocal(authMethod.isLocal());
    // The refresh token belongs to the previous endpoints and client, keep it only if both are kept
    if (isSameGrantContext(newProvider, newRegistration)) {
      updatedAuth.setCode(authMethod.getCode());
    }
    return updatedAuth;
  }

  private boolean isSameGrantContext(AuthProvider provider, AuthRegistration registration) {
    AuthProvider oldProvider = authMethod.getAuthProvider();
    AuthRegistration oldRegistration = authMethod.getAuthRegistration();
    return Objects.equals(oldProvider.authorizationUri(), provider.authorizationUri())
        && Objects.equals(oldProvider.tokenUri(), provider.tokenUri())
        && Objects.equals(oldProvider.openId(), provider.openId())
        && Objects.equals(oldRegistration.clientId(), registration.clientId())
        && Objects.equals(oldRegistration.clientSecret(), registration.clientSecret())
        && Objects.equals(oldRegistration.scope(), registration.scope())
        && Objects.equals(
            oldRegistration.getAuthorizationGrantType(), registration.getAuthorizationGrantType());
  }
}
