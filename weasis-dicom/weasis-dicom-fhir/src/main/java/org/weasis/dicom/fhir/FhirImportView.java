/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.fhir;

import java.awt.Component;
import java.awt.Dimension;
import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFormattedTextField;
import javax.swing.JLabel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JToolBar;
import javax.swing.ListSelectionModel;
import javax.swing.table.AbstractTableModel;
import net.miginfocom.swing.MigLayout;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.gui.util.AbstractItemDialogPage;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.TagUtil;
import org.weasis.core.api.net.auth.AuthMethod;
import org.weasis.core.api.util.Bundles;
import org.weasis.core.ui.tp.raven.datetime.DatePicker;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.imp.ImportDicom;
import org.weasis.dicom.explorer.pref.node.AuthenticationPersistence;
import org.weasis.dicom.fhir.FhirNodes.Node;
import org.weasis.dicom.fhir.FhirOpen.Found;
import org.weasis.dicom.fhir.FhirOpen.Query;
import org.weasis.dicom.fhir.Patients.Patient;

/**
 * The FHIR page of the retrieve tool: the patients of a FHIR server by name, identifier or birth
 * date, the studies of the patient chosen (or of an accession number), and the loading of the
 * selected studies from the configured DICOMweb archive. It calls the services the {@code fhir:}
 * verbs call.
 */
public class FhirImportView extends AbstractItemDialogPage implements ImportDicom {

  private static final Logger LOGGER = LoggerFactory.getLogger(FhirImportView.class);

  private static final String ROW = "span, growx, wmin 0, wrap"; // NON-NLS

  /** A server of the list. */
  private record Server(Node node) {
    @Override
    public String toString() {
      return node.id();
    }
  }

  private final JComboBox<Server> servers = new JComboBox<>();
  private final JTextField name = new JTextField();
  private final JTextField identifier = new JTextField();
  private final DatePicker birthDate = new DatePicker();
  private final JTextField accession = new JTextField();
  private final JButton search = new JButton(Messages.getString("FhirImportView.search"));
  private final JTextArea status = GuiUtils.wrappingHint("");
  private final List<Patient> patients = new ArrayList<>();
  private final List<Found> studies = new ArrayList<>();
  private final PatientTable patientModel = new PatientTable();
  private final StudyTable studyModel = new StudyTable();
  private final JTable patientTable = new JTable(patientModel);
  private final JTable studyTable = new JTable(studyModel);

  /** Counts the requests: the answer of an older one is dropped. */
  private final AtomicInteger requests = new AtomicInteger();

  public FhirImportView() {
    // after the DICOM query page, which is the first page of the tool
    super(Messages.getString("FhirImportView.title"), 1100);
    GuiUtils.disableCellHtml(patientTable);
    GuiUtils.disableCellHtml(studyTable);
    initGUI();
    loadServers();
  }

  private void initGUI() {
    setLayout(new MigLayout("ins 6, fillx, wrap 2", "[][grow,fill]")); // NON-NLS
    add(new JLabel(Bundles.field(Messages.getString("FhirImportView.server"))));
    add(servers, "wmin 0"); // NON-NLS
    servers.addActionListener(_ -> clearResults());

    add(new JLabel(Bundles.field(Messages.getString("FhirImportView.name"))));
    add(name, "wmin 0"); // NON-NLS
    add(new JLabel(Bundles.field(Messages.getString("FhirImportView.identifier"))));
    add(identifier, "wmin 0"); // NON-NLS
    add(new JLabel(Bundles.field(Messages.getString("FhirImportView.birth_date"))));
    add(birthDateEditor(), "growx 0, wmin 0"); // NON-NLS
    add(new JLabel(Bundles.field(Messages.getString("FhirImportView.accession"))));
    add(accession, "wmin 0"); // NON-NLS
    for (JTextField field : List.of(name, identifier, accession)) {
      GuiUtils.addClearButton(field);
      field.addActionListener(_ -> search());
    }
    search.addActionListener(_ -> search());
    add(search, "skip 1, growx 0, wrap"); // NON-NLS
    add(status, ROW);

    patientTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    patientTable
        .getSelectionModel()
        .addListSelectionListener(
            e -> {
              if (!e.getValueIsAdjusting()) {
                patientChosen();
              }
            });
    add(new JLabel(Messages.getString("FhirImportView.patients")), ROW);
    add(scroll(patientTable, 4), ROW);
    studyTable.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
    add(new JLabel(Messages.getString("FhirImportView.studies")), ROW);
    add(scroll(studyTable, 4), ROW);
  }

  private JTextField birthDateEditor() {
    birthDate.setStartWeekOnMonday(true);
    birthDate.setEditor(new JFormattedTextField());
    JTextField editor = birthDate.getEditor();
    GuiUtils.setPreferredWidth(editor, 145);
    GuiUtils.addClearButton(editor);
    for (Component child : editor.getComponents()) {
      if (child instanceof JToolBar bar && bar.getComponent(0) instanceof JButton calendar) {
        calendar.setToolTipText(Messages.getString("FhirImportView.calendar"));
      }
    }
    return editor;
  }

  private static JScrollPane scroll(JTable table, int rows) {
    table.setFillsViewportHeight(true);
    JScrollPane pane = new JScrollPane(table);
    pane.setPreferredSize(
        new Dimension(
            GuiUtils.getScaleLength(200),
            table.getRowHeight() * (rows + 1) + GuiUtils.getScaleLength(6)));
    return pane;
  }

  private void loadServers() {
    servers.removeAllItems();
    FhirNodes.usable().forEach(node -> servers.addItem(new Server(node)));
    boolean any = servers.getItemCount() > 0;
    search.setEnabled(any);
    status.setText(any ? "" : Messages.getString("FhirImportView.no_server"));
  }

  private void clearResults() {
    requests.incrementAndGet();
    patients.clear();
    studies.clear();
    patientModel.fireTableDataChanged();
    studyModel.fireTableDataChanged();
    status.setText("");
  }

  private Node node() {
    return servers.getSelectedItem() instanceof Server server ? server.node() : null;
  }

  private static FhirClient client(Node node) {
    AuthMethod auth =
        node.authUid() == null ? null : AuthenticationPersistence.getAuthMethod(node.authUid());
    return new FhirClient(node.url(), auth);
  }

  /** An accession number finds its study; else the patient fields find patients. */
  private void search() {
    Node node = node();
    if (node == null) {
      return;
    }
    String number = accession.getText().trim();
    if (!number.isEmpty()) {
      clearResults();
      findStudies(node, new Query(null, null, null, null, number));
      return;
    }
    LocalDate born = birthDate.getSelectedDate();
    Patients.Query query =
        new Patients.Query(
            name.getText(), identifier.getText(), born == null ? null : born.toString());
    if (query.isEmpty()) {
      status.setText(Messages.getString("FhirImportView.empty_query"));
      return;
    }
    clearResults();
    int request = requests.get();
    run(
        request,
        () -> Patients.find(client(node), query),
        found -> {
          patients.addAll(found);
          patientModel.fireTableDataChanged();
          status.setText(
              found.isEmpty()
                  ? Messages.getString("FhirImportView.no_patient")
                  : found.size() >= Patients.MAX_PATIENTS
                      ? Messages.format("FhirImportView.first_patients", found.size())
                      : "");
          if (found.size() == 1) {
            patientTable.setRowSelectionInterval(0, 0);
          }
        });
  }

  private void patientChosen() {
    int row = patientTable.getSelectedRow();
    Node node = node();
    if (row < 0 || row >= patients.size() || node == null) {
      return;
    }
    requests.incrementAndGet();
    studies.clear();
    studyModel.fireTableDataChanged();
    findStudies(node, new Query(null, null, patients.get(row).id(), null, null));
  }

  private void findStudies(Node node, Query query) {
    int request = requests.get();
    run(
        request,
        () -> FhirOpen.find(node, client(node), Archives.configured(), query),
        found -> {
          studies.addAll(found);
          studyModel.fireTableDataChanged();
          status.setText(found.isEmpty() ? Messages.getString("FhirImportView.no_study") : "");
          if (found.size() == 1) {
            studyTable.setRowSelectionInterval(0, 0);
          }
        });
  }

  @FunctionalInterface
  private interface Request<T> {
    T call() throws IOException, InterruptedException;
  }

  /** Runs a request off the event thread and applies its answer if no newer request started. */
  private <T> void run(int request, Request<T> call, java.util.function.Consumer<T> apply) {
    status.setText(Messages.getString("FhirImportView.searching"));
    Thread.ofVirtual()
        .name("fhir-search") // NON-NLS
        .start(
            () -> {
              try {
                T answer = call.call();
                GuiExecutor.execute(
                    () -> {
                      if (request == requests.get()) {
                        apply.accept(answer);
                      }
                    });
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
              } catch (IOException | RuntimeException e) {
                LOGGER.warn("FHIR search failed: {}", e.getMessage());
                GuiExecutor.execute(
                    () -> {
                      if (request == requests.get()) {
                        status.setText(
                            Messages.format(
                                "FhirImportView.failed", String.valueOf(e.getMessage())));
                      }
                    });
              }
            });
  }

  /** Loads the selected studies that have an archive. */
  @Override
  public void importDICOM(DicomModel dicomModel, JProgressBar info) {
    List<Found> selected = new ArrayList<>();
    for (int row : studyTable.getSelectedRows()) {
      if (row < studies.size()) {
        selected.add(studies.get(row));
      }
    }
    if (selected.isEmpty()) {
      status.setText(Messages.getString("FhirImportView.select_study"));
      return;
    }
    List<Found> loaded = FhirOpen.load(selected, FhirOpen.loader(dicomModel));
    status.setText(
        loaded.isEmpty()
            ? Messages.getString("FhirImportView.no_archive")
            : Messages.format("FhirImportView.loading", loaded.size()));
  }

  @Override
  public void closeAdditionalWindow() {
    requests.incrementAndGet();
  }

  @Override
  public void resetToDefaultValues() {
    name.setText("");
    identifier.setText("");
    accession.setText("");
    birthDate.clearSelectedDate();
    loadServers();
    clearResults();
  }

  /** The day of a FHIR date or instant, as the application shows dates. */
  static String day(String value) {
    if (!StringUtil.hasText(value) || value.length() < 10) {
      return value == null ? "" : value;
    }
    try {
      return TagUtil.formatDateTime(LocalDate.parse(value.substring(0, 10)));
    } catch (DateTimeParseException e) {
      return value;
    }
  }

  private final class PatientTable extends AbstractTableModel {
    private final String[] columns = {
      Messages.getString("FhirImportView.name"),
      Messages.getString("FhirImportView.birth_date"),
      Messages.getString("FhirImportView.col_sex"),
      Messages.getString("FhirImportView.identifier")
    };

    @Override
    public int getRowCount() {
      return patients.size();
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
    public Object getValueAt(int row, int column) {
      Patient p = patients.get(row);
      return switch (column) {
        case 0 -> p.name();
        case 1 -> day(p.birthDate());
        case 2 -> p.gender();
        default -> String.join(", ", p.identifiers());
      };
    }
  }

  private final class StudyTable extends AbstractTableModel {
    private final String[] columns = {
      Messages.getString("FhirImportView.col_date"),
      Messages.getString("FhirImportView.col_description"),
      Messages.getString("FhirImportView.col_archive")
    };

    @Override
    public int getRowCount() {
      return studies.size();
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
    public Object getValueAt(int row, int column) {
      Found f = studies.get(row);
      return switch (column) {
        case 0 -> day(f.study().started());
        case 1 -> f.study().description();
        default ->
            f.origin() == null
                ? Messages.getString("FhirImportView.archive_none")
                : f.origin().nodeId();
      };
    }
  }
}
