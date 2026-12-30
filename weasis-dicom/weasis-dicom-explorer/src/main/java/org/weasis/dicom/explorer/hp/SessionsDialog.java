/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.hp;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Window;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.table.AbstractTableModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.explorer.Messages;
import org.weasis.dicom.explorer.pref.node.DefaultDicomNode;
import org.weasis.dicom.explorer.pref.node.DicomEcho;

/**
 * The sessions of the user as a list: when each was kept, its label, the studies it shows and where
 * they came from. A session is opened whether its studies are loaded or not ({@link
 * SessionActions#open}), renamed, pinned or deleted. The list names no patient: a study is its
 * imaging type, its description and its date.
 */
public final class SessionsDialog extends JDialog {

  private static final Logger LOGGER = LoggerFactory.getLogger(SessionsDialog.class);
  private static final DateTimeFormatter WHEN =
      DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT);

  private final SessionTable model = new SessionTable();
  private final JTable table = new JTable(model);
  private final JButton open = new JButton(Messages.getString("Sessions.open"));
  private final JButton rename = new JButton(Messages.getString("Sessions.rename"));
  private final JButton pin = new JButton(Messages.getString("Sessions.pin"));
  private final JButton delete = new JButton(Messages.getString("Sessions.delete"));

  private SessionsDialog(Window owner) {
    super(owner, Messages.getString("Sessions.title"), ModalityType.APPLICATION_MODAL);
    table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    table.setFillsViewportHeight(true);
    GuiUtils.disableCellHtml(table);
    int[] widths = {170, 190, 290, 100, 70};
    for (int i = 0; i < widths.length; i++) {
      table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
    }
    table.getSelectionModel().addListSelectionListener(_ -> refreshButtons());
    table.addMouseListener(
        new MouseAdapter() {
          @Override
          public void mouseClicked(MouseEvent e) {
            if (e.getClickCount() == 2 && selected() != null) {
              openSelected();
            }
          }
        });
    JScrollPane scroll = new JScrollPane(table);
    scroll.setPreferredSize(new Dimension(840, 320));

    open.addActionListener(_ -> openSelected());
    rename.addActionListener(_ -> renameSelected());
    pin.addActionListener(_ -> pinSelected());
    delete.addActionListener(_ -> deleteSelected());
    JButton close = new JButton(Messages.getString("Sessions.close"));
    close.addActionListener(_ -> dispose());

    JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING));
    buttons.add(open);
    buttons.add(rename);
    buttons.add(pin);
    buttons.add(delete);
    buttons.add(close);

    JPanel content = new JPanel(new BorderLayout(0, 8));
    content.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
    content.add(scroll, BorderLayout.CENTER);
    content.add(buttons, BorderLayout.SOUTH);
    setContentPane(content);
    getRootPane().setDefaultButton(open);
    setDefaultCloseOperation(DISPOSE_ON_CLOSE);
    reload(null);
    pack();
    setLocationRelativeTo(owner);
  }

  /** Shows the sessions of the user; on the event dispatch thread. */
  public static void show(Window owner) {
    new SessionsDialog(owner).setVisible(true);
  }

  private void reload(String selectId) {
    model.set(SessionActions.store().all());
    for (int i = 0; i < model.getRowCount(); i++) {
      if (model.at(i).id().equals(selectId)) {
        table.setRowSelectionInterval(i, i);
      }
    }
    if (table.getSelectedRow() < 0 && model.getRowCount() > 0) {
      table.setRowSelectionInterval(0, 0);
    }
    refreshButtons();
  }

  private Session selected() {
    int row = table.getSelectedRow();
    return row < 0 ? null : model.at(table.convertRowIndexToModel(row));
  }

  private void refreshButtons() {
    Session session = selected();
    open.setEnabled(session != null);
    rename.setEnabled(session != null);
    delete.setEnabled(session != null);
    pin.setEnabled(session != null);
    pin.setText(
        Messages.getString(
            session != null && session.pinned() ? "Sessions.unpin" : "Sessions.pin")); // NON-NLS
  }

  /**
   * Opens the session once the list is closed: loading its studies may ask questions, and the
   * display is not replaced under an open dialog.
   */
  private void openSelected() {
    Session session = selected();
    if (session == null) {
      return;
    }
    Window owner = getOwner();
    dispose();
    Thread.ofPlatform()
        .daemon()
        .name("session-open") // NON-NLS
        .start(
            () -> {
              SessionActions.Opened opened = SessionActions.open(session, true);
              if (!opened.restored() || !opened.missing().isEmpty()) {
                GuiExecutor.execute(() -> report(owner, session, opened));
              }
            });
  }

  private static void report(Window owner, Session session, SessionActions.Opened opened) {
    StringBuilder text =
        new StringBuilder(
            Messages.getString(
                opened.restored() ? "Sessions.partly" : "Sessions.not_restored")); // NON-NLS
    for (String uid : opened.missing()) {
      text.append("\n  • ").append(session.caption(uid)); // NON-NLS
    }
    JOptionPane.showMessageDialog(
        owner,
        text.toString(),
        Messages.format("Sessions.title.one", SessionActions.label(session)),
        JOptionPane.WARNING_MESSAGE);
  }

  private void renameSelected() {
    Session session = selected();
    if (session == null) {
      return;
    }
    Object answer =
        JOptionPane.showInputDialog(
            this,
            Messages.getString("Sessions.rename.text"),
            Messages.getString("Sessions.rename"),
            JOptionPane.PLAIN_MESSAGE,
            null,
            null,
            session.label() == null ? "" : session.label());
    if (answer instanceof String text) {
      store(session.withLabel(text.isBlank() ? null : text.trim()));
    }
  }

  private void pinSelected() {
    Session session = selected();
    if (session != null) {
      store(session.withPinned(!session.pinned()));
    }
  }

  private void store(Session session) {
    try {
      SessionActions.store().update(session);
    } catch (IOException | RuntimeException e) {
      LOGGER.warn("Cannot store the session", e);
    }
    reload(session.id());
  }

  private void deleteSelected() {
    Session session = selected();
    if (session == null
        || JOptionPane.showConfirmDialog(
                this,
                Messages.format("Sessions.delete.confirm", SessionActions.label(session)),
                Messages.getString("Sessions.delete"),
                JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.WARNING_MESSAGE)
            != JOptionPane.OK_OPTION) {
      return;
    }
    try {
      SessionActions.store().delete(session.id());
    } catch (IOException | RuntimeException e) {
      LOGGER.warn("Cannot delete the session", e);
    }
    reload(null);
  }

  /** The studies of a session as one line: their captions, else how many they are. */
  static String studiesOf(Session session) {
    List<String> captions = new ArrayList<>();
    for (String uid : session.studies()) {
      String caption = session.detail().captions().get(uid);
      if (caption != null) {
        captions.add(caption);
      }
    }
    return captions.isEmpty()
        ? Messages.format("Sessions.studies.count", session.studies().size())
        : String.join("; ", captions);
  }

  /** Where the studies of a session came from: the archives by name, files as such. */
  static String sourcesOf(Session session) {
    Set<String> names = new LinkedHashSet<>();
    for (Session.Source source : session.sources()) {
      names.add(
          source.local()
              ? Messages.getString("Sessions.source.local")
              : archiveName(source.archive()));
    }
    return String.join(", ", names);
  }

  /** The name the user gave to an archive, its id when the node is no longer configured. */
  static String archiveName(String archive) {
    return DicomEcho.findNode(archive)
        .map(DefaultDicomNode::getDescription)
        .filter(StringUtil::hasText)
        .orElse(archive);
  }

  private static final class SessionTable extends AbstractTableModel {
    private static final String[] COLUMNS = {
      "Sessions.column.when", // NON-NLS
      "Sessions.column.label", // NON-NLS
      "Sessions.column.studies", // NON-NLS
      "Sessions.column.source", // NON-NLS
      "Sessions.column.pinned" // NON-NLS
    };

    private List<Session> sessions = List.of();

    void set(List<Session> list) {
      sessions = List.copyOf(list);
      fireTableDataChanged();
    }

    Session at(int row) {
      return sessions.get(row);
    }

    @Override
    public int getRowCount() {
      return sessions.size();
    }

    @Override
    public int getColumnCount() {
      return COLUMNS.length;
    }

    @Override
    public String getColumnName(int column) {
      return Messages.getString(COLUMNS[column]);
    }

    @Override
    public Class<?> getColumnClass(int column) {
      return column == 4 ? Boolean.class : String.class;
    }

    @Override
    public Object getValueAt(int row, int column) {
      Session session = sessions.get(row);
      return switch (column) {
        case 0 -> WHEN.format(session.updated().atZone(ZoneId.systemDefault()));
        case 1 -> session.label() == null ? "" : session.label();
        case 2 -> studiesOf(session);
        case 3 -> sourcesOf(session);
        default -> session.pinned();
      };
    }
  }
}
