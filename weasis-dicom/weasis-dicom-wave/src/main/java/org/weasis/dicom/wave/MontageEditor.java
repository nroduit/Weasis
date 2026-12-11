/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.wave;

import com.formdev.flatlaf.util.SystemFileChooser;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Window;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.DefaultCellEditor;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.table.DefaultTableModel;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.gui.util.WinUtil;
import org.weasis.core.api.util.Bundles;
import org.weasis.core.util.StringUtil;

/**
 * The editor of the montages of the user: the rows of a montage in a table (label, electrode,
 * reference, type, color), their order, and the exchange with the montage files of Cartool. A
 * montage is saved under its name with the others and displayed.
 */
final class MontageEditor extends JDialog {

  /** The colors offered for a row, by name. */
  static final Map<String, String> COLORS = new LinkedHashMap<>();

  static {
    COLORS.put("black", "#000000"); // NON-NLS
    COLORS.put("blue", "#0A5AC8"); // NON-NLS
    COLORS.put("red", "#C81E1E"); // NON-NLS
    COLORS.put("green", "#008C3C"); // NON-NLS
    COLORS.put("orange", "#E67800"); // NON-NLS
    COLORS.put("purple", "#8200A0"); // NON-NLS
    COLORS.put("gray", "#6E6E6E"); // NON-NLS
  }

  private final WaveView view;
  private final String noReference = Messages.getString("MontageEditor.no_reference");
  private final String defaultValue = Messages.getString("MontageEditor.default_value");
  private final JTextField name = new JTextField(24);
  private final DefaultTableModel model;
  private final JTable table;

  private MontageEditor(Window owner, WaveView view) {
    super(owner, Messages.getString("MontageEditor.title"), ModalityType.APPLICATION_MODAL);
    this.view = view;
    this.model =
        new DefaultTableModel(
            new String[] {
              Messages.getString("MontageEditor.label"),
              Messages.getString("MontageEditor.active"),
              Messages.getString("MontageEditor.reference"),
              Messages.getString("MontageEditor.type"),
              Messages.getString("MontageEditor.color")
            },
            0);
    this.table = new JTable(model);
    table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    table.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE); // NON-NLS

    List<String> electrodes = new ArrayList<>();
    for (ChannelDefinition c : view.getRecordedChannels()) {
      electrodes.add(c.getTitle());
    }
    JComboBox<String> active = new JComboBox<>(electrodes.toArray(new String[0]));
    JComboBox<String> reference = new JComboBox<>();
    reference.addItem(noReference);
    reference.addItem(Montage.AVERAGE);
    electrodes.forEach(reference::addItem);
    JComboBox<String> type = new JComboBox<>();
    type.addItem(defaultValue);
    for (ChannelType t : ChannelType.values()) {
      type.addItem(t.name());
    }
    JComboBox<String> color = new JComboBox<>();
    color.addItem(defaultValue);
    COLORS.keySet().forEach(color::addItem);
    table.getColumnModel().getColumn(1).setCellEditor(new DefaultCellEditor(active));
    table.getColumnModel().getColumn(2).setCellEditor(new DefaultCellEditor(reference));
    table.getColumnModel().getColumn(3).setCellEditor(new DefaultCellEditor(type));
    table.getColumnModel().getColumn(4).setCellEditor(new DefaultCellEditor(color));

    JPanel top = new JPanel(new FlowLayout(FlowLayout.LEADING));
    top.add(new JLabel(Messages.getString("MontageEditor.name") + StringUtil.COLON));
    top.add(name);

    JPanel side = new JPanel();
    side.setLayout(new BoxLayout(side, BoxLayout.PAGE_AXIS));
    side.setBorder(BorderFactory.createEmptyBorder(0, 6, 0, 6));
    side.add(button("MontageEditor.add", () -> addRow(electrodes)));
    side.add(button("MontageEditor.remove", this::removeRow));
    side.add(button("MontageEditor.up", () -> moveRow(-1)));
    side.add(button("MontageEditor.down", () -> moveRow(1)));
    side.add(button("MontageEditor.import_file", this::importFile));
    side.add(button("MontageEditor.export_anywave", () -> exportFile(true)));
    side.add(button("MontageEditor.export_cartool", () -> exportFile(false)));

    JPanel bottom = new JPanel(new FlowLayout(FlowLayout.TRAILING));
    bottom.add(button("MontageEditor.delete", this::delete));
    bottom.add(button("MontageEditor.save", this::save));
    JButton cancel = new JButton(Messages.common("cancel"));
    cancel.addActionListener(e -> dispose());
    bottom.add(cancel);

    JScrollPane scroll = new JScrollPane(table);
    scroll.setPreferredSize(new Dimension(520, 360));
    JPanel content = new JPanel(new BorderLayout());
    content.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
    content.add(top, BorderLayout.NORTH);
    content.add(scroll, BorderLayout.CENTER);
    content.add(side, BorderLayout.LINE_END);
    content.add(bottom, BorderLayout.SOUTH);
    setContentPane(content);

    // Starts from the montage displayed, or from the channels as recorded
    Montage current = view.getMontage();
    if (current != null) {
      setRows(current);
      // A built-in montage is a starting point: the copy gets a name of its own
      boolean own =
          MontageStore.load(view.getMontageFile()).stream()
              .anyMatch(m -> m.name().equals(current.name()));
      name.setText(own ? current.name() : "");
    } else {
      for (String electrode : electrodes) {
        model.addRow(new Object[] {"", electrode, noReference, defaultValue, defaultValue});
      }
    }
    pack();
    setLocationRelativeTo(owner);
  }

  /** Opens the editor over the window of a view. */
  static void show(WaveView view) {
    new MontageEditor(SwingUtilities.getWindowAncestor(view), view).setVisible(true);
  }

  private JButton button(String key, Runnable action) {
    JButton button = new JButton(Messages.getString(key));
    button.setMaximumSize(new Dimension(Integer.MAX_VALUE, button.getPreferredSize().height));
    button.addActionListener(e -> action.run());
    return button;
  }

  private void stopEditing() {
    if (table.isEditing()) {
      table.getCellEditor().stopCellEditing();
    }
  }

  private void addRow(List<String> electrodes) {
    stopEditing();
    int at = table.getSelectedRow() < 0 ? model.getRowCount() : table.getSelectedRow() + 1;
    String electrode = electrodes.isEmpty() ? "" : electrodes.get(0);
    model.insertRow(at, new Object[] {"", electrode, noReference, defaultValue, defaultValue});
    table.setRowSelectionInterval(at, at);
  }

  private void removeRow() {
    stopEditing();
    int row = table.getSelectedRow();
    if (row >= 0) {
      model.removeRow(row);
      if (model.getRowCount() > 0) {
        int next = Math.min(row, model.getRowCount() - 1);
        table.setRowSelectionInterval(next, next);
      }
    }
  }

  private void moveRow(int delta) {
    stopEditing();
    int row = table.getSelectedRow();
    int target = row + delta;
    if (row >= 0 && target >= 0 && target < model.getRowCount()) {
      model.moveRow(row, row, target);
      table.setRowSelectionInterval(target, target);
    }
  }

  private void setRows(Montage montage) {
    model.setRowCount(0);
    for (Montage.Row row : montage.rows()) {
      model.addRow(toCells(row, noReference, defaultValue));
    }
  }

  /** The cells of a row of a montage. */
  static Object[] toCells(Montage.Row row, String noReference, String defaultValue) {
    // a color the list does not name stays as its #RRGGBB
    String color = row.color() == null ? defaultValue : row.color();
    for (Map.Entry<String, String> entry : COLORS.entrySet()) {
      if (entry.getValue().equalsIgnoreCase(row.color())) {
        color = entry.getKey();
      }
    }
    return new Object[] {
      row.label() == null ? "" : row.label(),
      row.active(),
      row.reference() == null ? noReference : row.reference(),
      row.type() == null ? defaultValue : row.type().name(),
      color
    };
  }

  /** The row of a montage from the cells of a table row, or null without an electrode. */
  static Montage.Row toRow(Object[] cells, String noReference) {
    String label = text(cells[0]);
    String active = text(cells[1]);
    if (active.isEmpty()) {
      return null;
    }
    String reference = text(cells[2]);
    ChannelType type = null;
    try {
      type = ChannelType.valueOf(text(cells[3]));
    } catch (IllegalArgumentException e) {
      // the default type
    }
    return new Montage.Row(
        label.isEmpty() ? null : label,
        active,
        reference.isEmpty() || reference.equals(noReference) ? null : reference,
        type,
        text(cells[4]).matches("#[0-9A-Fa-f]{6}") ? text(cells[4]) : COLORS.get(text(cells[4])));
  }

  private static String text(Object cell) {
    return cell == null ? "" : cell.toString().trim();
  }

  private Montage toMontage() {
    stopEditing();
    List<Montage.Row> rows = new ArrayList<>();
    for (int i = 0; i < model.getRowCount(); i++) {
      Object[] cells = new Object[model.getColumnCount()];
      for (int c = 0; c < cells.length; c++) {
        cells[c] = model.getValueAt(i, c);
      }
      Montage.Row row = toRow(cells, noReference);
      if (row != null) {
        rows.add(row);
      }
    }
    return new Montage(name.getText().trim(), rows);
  }

  /** Saves the montage under its name, replacing one of the same name, and displays it. */
  private void save() {
    Montage montage = toMontage();
    if (montage.name().isEmpty() || montage.rows().isEmpty()) {
      JOptionPane.showMessageDialog(this, Messages.getString("MontageEditor.need_name"));
      return;
    }
    List<Montage> montages = MontageStore.load(view.getMontageFile());
    montages.removeIf(m -> m.name().equals(montage.name()));
    montages.add(montage);
    if (store(montages)) {
      dispose();
      view.setMontage(montage);
    }
  }

  /** Deletes the montage of this name from those of the user and displays the recording. */
  private void delete() {
    List<Montage> montages = MontageStore.load(view.getMontageFile());
    String target = name.getText().trim();
    if (montages.removeIf(m -> m.name().equals(target)) && store(montages)) {
      dispose();
      view.setMontage(null);
    }
  }

  private boolean store(List<Montage> montages) {
    try {
      MontageStore.save(view.getMontageFile(), montages);
      return true;
    } catch (IOException e) {
      WinUtil.showError(this, getTitle(), Messages.common("save_failed"), e);
      return false;
    }
  }

  private static final String P_MONTAGE_DIR = "weasis.wave.montage.dir"; // NON-NLS

  /** The file dialog of the system for montage files, opened on the folder used last. */
  private static SystemFileChooser montageChooser() {
    SystemFileChooser chooser =
        new SystemFileChooser(
            GuiUtils.getUICore().getLocalPersistence().getProperty(P_MONTAGE_DIR, ""));
    chooser.setFileSelectionMode(SystemFileChooser.FILES_ONLY);
    chooser.addChoosableFileFilter(
        new SystemFileChooser.FileNameExtensionFilter(
            Messages.getString("MontageEditor.files"), "mtg")); // NON-NLS
    return chooser;
  }

  private static void rememberFolder(File file) {
    if (file.getParent() != null) {
      GuiUtils.getUICore().getLocalPersistence().setProperty(P_MONTAGE_DIR, file.getParent());
    }
  }

  /** Reads an AnyWave or a Cartool montage file into the table. */
  private void importFile() {
    SystemFileChooser chooser = montageChooser();
    if (chooser.showOpenDialog(this) != SystemFileChooser.APPROVE_OPTION
        || chooser.getSelectedFile() == null) {
      return;
    }
    File file = chooser.getSelectedFile();
    rememberFolder(file);
    try {
      String title = file.getName().replaceFirst("\\.[^.]*$", "");
      Montage montage =
          Montage.fromFile(title, Files.readString(file.toPath(), StandardCharsets.UTF_8));
      setRows(montage);
      name.setText(montage.name());
    } catch (IOException | RuntimeException e) {
      JOptionPane.showMessageDialog(
          this, Bundles.labeled(Messages.getString("MontageEditor.read_error"), e.getMessage()));
    }
  }

  /** The display filters of a row: those of its type, or of the type of its channel. */
  private SignalFilter filterOf(Montage.Row row) {
    ChannelType type = row.type();
    if (type == null) {
      for (ChannelDefinition c : view.getRecordedChannels()) {
        if (Montage.electrode(c.getTitle()).equals(Montage.electrode(row.active()))) {
          type = c.getType();
        }
      }
    }
    return type == null ? null : view.getFilter(type);
  }

  /** Writes the table as an AnyWave or a Cartool montage file. */
  private void exportFile(boolean anyWave) {
    SystemFileChooser chooser = montageChooser();
    String base = name.getText().isBlank() ? "montage" : name.getText().trim(); // NON-NLS
    chooser.setSelectedFile(new File(chooser.getCurrentDirectory(), base + ".mtg")); // NON-NLS
    if (chooser.showSaveDialog(this) != SystemFileChooser.APPROVE_OPTION
        || chooser.getSelectedFile() == null) {
      return;
    }
    File file = chooser.getSelectedFile();
    if (!file.getName().contains(".")) {
      file = new File(file.getPath() + ".mtg"); // NON-NLS
    }
    rememberFolder(file);
    try {
      Montage montage = toMontage();
      Files.writeString(
          file.toPath(),
          anyWave ? montage.toAnyWave(this::filterOf) : montage.toCartool(),
          StandardCharsets.UTF_8);
    } catch (IOException e) {
      WinUtil.showError(this, getTitle(), Messages.common("export_failed"), e);
    }
  }
}
