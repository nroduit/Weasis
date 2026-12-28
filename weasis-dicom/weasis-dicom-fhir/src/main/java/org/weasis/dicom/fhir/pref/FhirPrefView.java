/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.fhir.pref;

import java.awt.Dimension;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.table.AbstractTableModel;
import net.miginfocom.swing.MigLayout;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.gui.util.AbstractItemDialogPage;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.gui.util.WinUtil;
import org.weasis.core.api.gui.util.WrapFlowLayout;
import org.weasis.core.api.net.auth.AuthMethod;
import org.weasis.core.api.net.auth.OAuth2ServiceFactory;
import org.weasis.core.api.util.Bundles;
import org.weasis.core.ui.pref.PreferenceDialog;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.explorer.DicomWebOrigin;
import org.weasis.dicom.explorer.pref.node.AbstractDicomNode;
import org.weasis.dicom.explorer.pref.node.AbstractDicomNode.UsageType;
import org.weasis.dicom.explorer.pref.node.AuthenticationPersistence;
import org.weasis.dicom.explorer.pref.node.DicomWebNode;
import org.weasis.dicom.fhir.FhirNodes;
import org.weasis.dicom.fhir.FhirNodes.Cast;
import org.weasis.dicom.fhir.FhirNodes.Node;
import org.weasis.dicom.fhir.FhirService;
import org.weasis.dicom.fhir.Messages;

/**
 * The FHIR servers page: the servers the studies are searched on (the document {@code
 * fhirNodes.json} of the user), the sign-in and the image archive of each, and the hub its opened
 * study is shared with. The page writes the document when it is applied.
 */
public class FhirPrefView extends AbstractItemDialogPage {

  /** The title and the position of the page in the preference tree, known before it is built. */
  public static final String PAGE_TITLE = Messages.getString("FhirPrefView.title");

  public static final int PAGE_POSITION = 610;

  private static final Logger LOGGER = LoggerFactory.getLogger(FhirPrefView.class);

  /** The constraints of an explanation or a table: the whole row, never wider than the page. */
  private static final String ROW = "span, growx, wmin 0, wrap"; // NON-NLS

  /** A server being edited. */
  private static final class Server {
    String id;
    String url;
    String authUid;
    boolean enabled = true;
    String archive;
    String hubUrl;
    String topic;
    boolean publish;
    boolean follow;
    boolean closeStudies;
    boolean auto;
    String patientSystem;

    static Server of(Node node) {
      Server s = new Server();
      s.id = node.id();
      s.url = node.url();
      s.authUid = node.authUid();
      s.enabled = node.enabled();
      s.archive = node.archive();
      Cast cast = node.cast();
      s.hubUrl = cast.hubUrl();
      s.topic = cast.topic();
      s.publish = cast.publish();
      s.follow = cast.follow();
      s.closeStudies = cast.closeStudies();
      s.auto = cast.auto();
      s.patientSystem = cast.patientSystem();
      return s;
    }

    Node toNode() {
      return new Node(
          id,
          url,
          authUid,
          enabled,
          archive,
          new Cast(hubUrl, topic, publish, follow, closeStudies, auto, patientSystem));
    }
  }

  /** An archive of the list: a DICOMweb node, or none. */
  private record Archive(String id, String label) {
    @Override
    public String toString() {
      return label;
    }
  }

  private final List<Server> servers = new ArrayList<>();
  private final ServerTable serverModel = new ServerTable();
  private final JTable serverTable = new JTable(serverModel);
  private final JTextField address = new JTextField();
  private final JComboBox<AuthMethod> authentication = new JComboBox<>();
  private final JComboBox<Archive> archive = new JComboBox<>();
  private final JTextField hubUrl = new JTextField();
  private final JTextField topic = new JTextField();
  private final JTextField patientSystem = new JTextField();
  private final JCheckBox publish = new JCheckBox(Messages.getString("FhirPrefView.publish"));
  private final JCheckBox follow = new JCheckBox(Messages.getString("FhirPrefView.follow"));
  private final JCheckBox closeStudies = new JCheckBox(Messages.getString("FhirPrefView.close"));
  private final JCheckBox auto = new JCheckBox(Messages.getString("FhirPrefView.auto"));
  private final JButton signIn = new JButton(Messages.getString("FhirPrefView.sign_in"));
  private final JPanel detail = section("FhirPrefView.server"); // NON-NLS
  private final JPanel form = new JPanel(new MigLayout("ins 0, fillx, wrap 2", "[][grow,fill]"));
  private final JTextArea noServer = hint("FhirPrefView.no_server"); // NON-NLS
  private Server shown;

  public FhirPrefView() {
    super(PAGE_TITLE, PAGE_POSITION);
    initGUI();
    load();
  }

  private void initGUI() {
    setLayout(new MigLayout("ins 0, fillx, wrap 1", "[grow,fill]")); // NON-NLS

    JPanel list = section("FhirPrefView.servers"); // NON-NLS
    list.add(hint("FhirPrefView.servers.hint"), ROW); // NON-NLS
    serverTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    serverTable.getSelectionModel().addListSelectionListener(_ -> showSelected());
    serverTable.getColumnModel().getColumn(2).setMaxWidth(GuiUtils.getScaleLength(120));
    serverTable.setFillsViewportHeight(true);
    JScrollPane pane = new JScrollPane(serverTable);
    pane.setPreferredSize(
        new Dimension(
            GuiUtils.getScaleLength(200),
            serverTable.getRowHeight() * 5 + GuiUtils.getScaleLength(6)));
    list.add(pane, ROW);
    JButton add = new JButton(Messages.getString("FhirPrefView.add"));
    add.addActionListener(_ -> askServer());
    JButton remove = new JButton(Messages.getString("FhirPrefView.remove"));
    remove.addActionListener(_ -> removeSelected());
    JPanel buttons = new JPanel(new WrapFlowLayout(GuiUtils.getScaleLength(6), 3));
    buttons.add(add);
    buttons.add(remove);
    list.add(buttons, "span, growx, wmin 0"); // NON-NLS
    add(list, "wmin 0"); // NON-NLS

    form.add(new JLabel(Bundles.field(Messages.getString("FhirPrefView.address"))));
    form.add(address, "wmin 0"); // NON-NLS
    form.add(new JLabel(Bundles.field(Messages.getString("FhirPrefView.authentication"))));
    form.add(authentication, "split 2, wmin 0"); // NON-NLS
    form.add(signIn, "growx 0"); // NON-NLS
    signIn.addActionListener(_ -> setUpSignIn());
    form.add(hint("FhirPrefView.sign_in.hint"), ROW); // NON-NLS
    form.add(new JLabel(Bundles.field(Messages.getString("FhirPrefView.archive"))));
    form.add(archive, "wmin 0"); // NON-NLS
    form.add(hint("FhirPrefView.archive.hint"), ROW); // NON-NLS

    form.add(
        new JLabel(Bundles.field(Messages.getString("FhirPrefView.hub"))),
        "gaptop unrel"); // NON-NLS
    form.add(hubUrl, "wmin 0, gaptop unrel"); // NON-NLS
    form.add(new JLabel(Bundles.field(Messages.getString("FhirPrefView.topic"))));
    form.add(topic, "wmin 0"); // NON-NLS
    form.add(
        GuiUtils.wrappingHint(Messages.format("FhirPrefView.hub.hint", "{user}")), // NON-NLS
        ROW);
    form.add(publish, "span, wmin 0"); // NON-NLS
    form.add(follow, "span, wmin 0"); // NON-NLS
    form.add(closeStudies, "span, wmin 0"); // NON-NLS
    form.add(auto, "span, wmin 0"); // NON-NLS
    form.add(new JLabel(Bundles.field(Messages.getString("FhirPrefView.patient_system"))));
    form.add(patientSystem, "wmin 0"); // NON-NLS
    form.add(hint("FhirPrefView.patient_system.hint"), ROW); // NON-NLS

    detail.add(noServer, "span, growx, wmin 0, hidemode 3"); // NON-NLS
    detail.add(form, "span, growx, wmin 0, hidemode 3"); // NON-NLS
    add(detail, "wmin 0"); // NON-NLS

    getProperties().setProperty(PreferenceDialog.KEY_SHOW_RESTORE, Boolean.TRUE.toString());
  }

  private static JPanel section(String titleKey) {
    JPanel panel = new JPanel(new MigLayout("ins 2 6 6 6, fillx", "[][grow]")); // NON-NLS
    panel.setBorder(GuiUtils.getTitledBorder(Messages.getString(titleKey)));
    return panel;
  }

  /** What an item does, in small text that wraps to the width it is given. */
  private static JTextArea hint(String key) {
    return GuiUtils.wrappingHint(Messages.getString(key));
  }

  private void loadChoices() {
    authentication.removeAllItems();
    AuthenticationPersistence.loadMethods(authentication);
    archive.removeAllItems();
    archive.addItem(new Archive(null, Messages.getString("FhirPrefView.none")));
    try {
      for (AbstractDicomNode node :
          AbstractDicomNode.loadDicomNodes(AbstractDicomNode.Type.WEB, UsageType.BOTH)) {
        if (node instanceof DicomWebNode web && StringUtil.hasText(web.getId())) {
          archive.addItem(new Archive(web.getId(), web.getDescription()));
        }
      }
    } catch (RuntimeException e) {
      LOGGER.warn("Cannot read the DICOMweb nodes", e);
    }
  }

  private void load() {
    shown = null;
    loadChoices();
    servers.clear();
    FhirNodes.all().forEach(node -> servers.add(Server.of(node)));
    serverModel.fireTableDataChanged();
    if (!servers.isEmpty()) {
      serverTable.setRowSelectionInterval(0, 0);
    }
    showSelected();
  }

  /** Asks the name and the address of a new server. */
  private void askServer() {
    JTextField name = new JTextField(20);
    JTextField url = new JTextField(30);
    JPanel panel = new JPanel(new MigLayout("ins 0, wrap 2", "[][grow,fill]")); // NON-NLS
    panel.add(new JLabel(Bundles.field(Messages.getString("FhirPrefView.name"))));
    panel.add(name);
    panel.add(new JLabel(Bundles.field(Messages.getString("FhirPrefView.address"))));
    panel.add(url);
    int answer =
        JOptionPane.showConfirmDialog(
            this, panel, getTitle(), JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
    String id = name.getText().trim();
    String base = DicomWebOrigin.normalize(url.getText());
    if (answer != JOptionPane.OK_OPTION || id.isEmpty() || !StringUtil.hasText(base)) {
      return;
    }
    if (servers.stream().anyMatch(s -> id.equals(s.id))) {
      JOptionPane.showMessageDialog(
          this,
          Messages.format("FhirPrefView.name_used", id),
          getTitle(),
          JOptionPane.WARNING_MESSAGE);
      return;
    }
    Server server = new Server();
    server.id = id;
    server.url = base;
    servers.add(server);
    serverModel.fireTableDataChanged();
    int row = servers.size() - 1;
    serverTable.setRowSelectionInterval(row, row);
  }

  private void removeSelected() {
    int row = serverTable.getSelectedRow();
    if (row >= 0) {
      shown = null;
      servers.remove(row);
      serverModel.fireTableDataChanged();
      showSelected();
    }
  }

  /**
   * Creates the authentication method of the server shown from what the server publishes (SMART App
   * Launch): the user gives the id this application is registered under.
   */
  private void setUpSignIn() {
    storeShown();
    Server server = shown;
    if (server == null || !StringUtil.hasText(server.url)) {
      return;
    }
    String clientId =
        JOptionPane.showInputDialog(
            this,
            Messages.getString("FhirPrefView.client_prompt"),
            getTitle(),
            JOptionPane.PLAIN_MESSAGE);
    if (!StringUtil.hasText(clientId)) {
      return;
    }
    signIn.setEnabled(false);
    Thread.ofVirtual()
        .name("fhir-smart-setup") // NON-NLS
        .start(
            () -> {
              AuthMethod method = null;
              Exception failure = null;
              try {
                method = FhirService.smartMethod(server.id, server.url, clientId);
              } catch (IOException | RuntimeException e) {
                failure = e;
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                failure = e;
              }
              AuthMethod created = method;
              Exception error = failure;
              GuiExecutor.execute(() -> signInDone(server, created, error));
            });
  }

  private void signInDone(Server server, AuthMethod method, Exception failure) {
    signIn.setEnabled(true);
    if (method == null) {
      LOGGER.warn("Cannot set up the sign-in of {}", server.id, failure);
      WinUtil.showError(
          this, getTitle(), Messages.getString("FhirPrefView.sign_in_failed"), failure);
      return;
    }
    AuthenticationPersistence.addOrUpdateMethod(method);
    server.authUid = method.getUid();
    loadChoices();
    if (shown == server) {
      select(authentication, server.authUid);
      selectArchive(server.archive);
    }
  }

  private static void select(JComboBox<AuthMethod> combo, String uid) {
    for (int i = 0; i < combo.getItemCount(); i++) {
      if (uid != null && uid.equals(combo.getItemAt(i).getUid())) {
        combo.setSelectedIndex(i);
        return;
      }
    }
    combo.setSelectedIndex(0);
  }

  private void selectArchive(String id) {
    for (int i = 0; i < archive.getItemCount(); i++) {
      if (id != null && id.equals(archive.getItemAt(i).id())) {
        archive.setSelectedIndex(i);
        return;
      }
    }
    archive.setSelectedIndex(0);
  }

  private static String text(JTextField field) {
    String value = field.getText().trim();
    return value.isEmpty() ? null : value;
  }

  /** Keeps what the fields say for the server shown, before another one takes its place. */
  private void storeShown() {
    if (shown == null) {
      return;
    }
    String base = DicomWebOrigin.normalize(address.getText());
    if (StringUtil.hasText(base)) {
      shown.url = base;
    }
    AuthMethod method = (AuthMethod) authentication.getSelectedItem();
    shown.authUid =
        method == null || method == OAuth2ServiceFactory.NO_AUTH ? null : method.getUid();
    Archive chosen = (Archive) archive.getSelectedItem();
    shown.archive = chosen == null ? null : chosen.id();
    shown.hubUrl = text(hubUrl);
    shown.topic = text(topic);
    shown.patientSystem = text(patientSystem);
    shown.publish = publish.isSelected();
    shown.follow = follow.isSelected();
    shown.closeStudies = closeStudies.isSelected();
    shown.auto = auto.isSelected();
  }

  private void showSelected() {
    storeShown();
    int row = serverTable.getSelectedRow();
    shown = row >= 0 && row < servers.size() ? servers.get(row) : null;
    boolean has = shown != null;
    form.setVisible(has);
    noServer.setVisible(!has);
    // the section is named after the server whose settings it shows
    detail.setBorder(
        GuiUtils.getTitledBorder(
            has
                ? Messages.format("FhirPrefView.server_of", shown.id)
                : Messages.getString("FhirPrefView.server")));
    address.setText(has ? shown.url : "");
    select(authentication, has ? shown.authUid : null);
    selectArchive(has ? shown.archive : null);
    hubUrl.setText(has && shown.hubUrl != null ? shown.hubUrl : "");
    topic.setText(has && shown.topic != null ? shown.topic : "");
    patientSystem.setText(has && shown.patientSystem != null ? shown.patientSystem : "");
    publish.setSelected(has && shown.publish);
    follow.setSelected(has && shown.follow);
    closeStudies.setSelected(has && shown.closeStudies);
    auto.setSelected(has && shown.auto);
    serverModel.fireTableRowsUpdated(0, Math.max(0, servers.size() - 1));
  }

  @Override
  public void resetToDefaultValues() {
    // Restore undoes the unsaved edits of the page: the table is read again from the document
    load();
  }

  @Override
  public void closeAdditionalWindow() {
    storeShown();
    try {
      FhirNodes.save(servers.stream().map(Server::toNode).toList());
    } catch (IOException | RuntimeException e) {
      LOGGER.warn("Cannot store {}", FhirNodes.DOCUMENT, e);
      WinUtil.showError(this, getTitle(), Bundles.common("save_failed"), e);
    }
  }

  /** The servers: name, address, whether it is used. */
  private final class ServerTable extends AbstractTableModel {
    private final String[] columns = {
      Messages.getString("FhirPrefView.name"),
      Messages.getString("FhirPrefView.address"),
      Messages.getString("FhirPrefView.col_enabled")
    };

    @Override
    public int getRowCount() {
      return servers.size();
    }

    @Override
    public int getColumnCount() {
      return columns.length;
    }

    @Override
    public String getColumnName(int column) {
      return columns[column];
    }

    @Override
    public Class<?> getColumnClass(int column) {
      return column == 2 ? Boolean.class : String.class;
    }

    @Override
    public boolean isCellEditable(int row, int column) {
      return column == 2;
    }

    @Override
    public Object getValueAt(int row, int column) {
      Server s = servers.get(row);
      return switch (column) {
        case 0 -> s.id;
        case 1 -> s.url;
        default -> s.enabled;
      };
    }

    @Override
    public void setValueAt(Object value, int row, int column) {
      if (column == 2 && value instanceof Boolean flag) {
        servers.get(row).enabled = flag;
      }
    }
  }
}
