/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.exp;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import org.weasis.core.api.explorer.ObservableEvent;
import org.weasis.core.api.gui.util.AbstractItemDialogPage;
import org.weasis.core.api.gui.util.AppProperties;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.util.ThreadUtil;
import org.weasis.core.ui.tp.raven.spinner.SpinnerProgress;
import org.weasis.core.ui.util.WindowNotice;
import org.weasis.core.util.FileUtil;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.HangingProtocols;
import org.weasis.dicom.explorer.LoadLocalDicom;
import org.weasis.dicom.explorer.Messages;
import org.weasis.dicom.param.DicomProgress;

public class ExportDicomView extends AbstractItemDialogPage implements ExportDicom {
  protected final File exportDir;
  protected final DicomModel dicomModel;
  protected final ExportTree exportTree;
  protected final ExecutorService executor = ThreadUtil.newFixedThreadPool(3, "DicomSend");
  private final JPanel header = new JPanel();

  public ExportDicomView(
      String title, int position, DicomModel dicomModel, CheckTreeModel treeModel) {
    this(title, position, dicomModel, treeModel, null);
  }

  public ExportDicomView(
      String title, int position, DicomModel dicomModel, CheckTreeModel treeModel, File exportDir) {
    super(title, position);
    header.setLayout(new BoxLayout(header, BoxLayout.PAGE_AXIS));
    this.dicomModel = dicomModel;
    this.exportTree = new ExportTree(treeModel, true);
    this.exportDir =
        exportDir == null
            ? FileUtil.createTempDir(AppProperties.buildAccessibleTempDirectory("tmp", "send"))
                .toFile() // NON-NLS
            : exportDir;
  }

  /**
   * Lays out the rows added by {@link #addHeaderRow} above the tree, which scrolls on its own. A
   * subclass adds its rows before calling this.
   */
  public ExportDicomView initGUI() {
    setHeaderAndList(header, exportTree, LocalExport.TREE_MIN_HEIGHT);
    return this;
  }

  /** Adds a row that stays in place above the tree, stretched to the width of the page. */
  protected void addHeaderRow(JComponent row) {
    row.setAlignmentX(LEFT_ALIGNMENT);
    header.add(row);
  }

  @Override
  public void closeAdditionalWindow() {
    executor.shutdown();
  }

  @Override
  public void resetToDefaultValues() {
    // This page has no default values
  }

  @Override
  public void exportDICOM(final CheckTreeModel model, JProgressBar info) throws IOException {

    ExplorerTask<Boolean, String> task =
        new ExplorerTask<>(getTitle(), false) {

          @Override
          protected Boolean doInBackground() throws Exception {
            return sendDicomFiles(model, this);
          }

          @Override
          protected void done() {
            dicomModel.firePropertyChange(
                new ObservableEvent(
                    ObservableEvent.BasicAction.LOADING_STOP, dicomModel, null, this));
          }
        };
    executor.execute(task);
  }

  private boolean sendDicomFiles(CheckTreeModel model, ExplorerTask<Boolean, String> t) {
    dicomModel.firePropertyChange(
        new ObservableEvent(ObservableEvent.BasicAction.LOADING_START, dicomModel, null, t));
    File exportDir =
        FileUtil.createTempDir(AppProperties.buildAccessibleTempDirectory("tmp", "send"))
            .toFile(); // NON-NLS

    File prTempStorage =
        FileUtil.createTempDir(AppProperties.buildAccessibleTempDirectory("tmp", "pr"))
            .toFile(); // NON-NLS
    try {
      SendFiles written;
      synchronized (this) {
        written = SendFiles.write(model, exportDir, prTempStorage, t::isCancelled);
      }
      if (t.isCancelled()) {
        return false;
      }

      List<String> files = new ArrayList<>();
      files.add(exportDir.getAbsolutePath());

      DicomProgress dicomProgress = getDicomProgress(t);
      t.addCancelListener(dicomProgress);
      StoreResult result = exportAction(files, dicomProgress);
      // what the node keeps is stored, even when it refused the rest or the user then cancelled
      if (result != null && result.anyStored()) {
        stored(written, result);
      }
      return result != null && result.complete();
    } finally {
      FileUtil.recursiveDelete(exportDir.toPath());
      prTempStorage.deleteOnExit();
    }
  }

  /** The archive has the files: the new objects among them are not new, and the tree follows. */
  private void stored(SendFiles written, StoreResult result) {
    written.markStored(result);
    int stored = written.stored(result);
    int refused = written.count() - stored;
    DicomModel.LOADING_EXECUTOR.execute(
        new LoadLocalDicom(
            written.presentationStates(result),
            false,
            dicomModel,
            HangingProtocols.OpeningViewer.ALL_PATIENTS));
    GuiExecutor.execute(
        () -> {
          String destination = getDestinationName();
          if (destination != null) {
            WindowNotice.show(
                exportTree,
                refused > 0
                    ? Messages.format("NewObjects.partly_stored", stored, destination, refused)
                    : Messages.format("NewObjects.stored", stored, destination));
          }
          exportTree.refreshScope();
        });
  }

  /** The name of where the files go, for the line that tells the result; null for no line. */
  protected String getDestinationName() {
    return null;
  }

  private static DicomProgress getDicomProgress(ExplorerTask<Boolean, String> t) {
    final SpinnerProgress progressBar = t.getBar();
    DicomProgress dicomProgress = new DicomProgress();
    dicomProgress.addProgressListener(
        p ->
            GuiExecutor.execute(
                () -> {
                  int c =
                      p.getNumberOfCompletedSuboperations() + p.getNumberOfFailedSuboperations();
                  int r = p.getNumberOfRemainingSuboperations();
                  progressBar.setValue((c * 100) / (c + r));
                }));
    return dicomProgress;
  }

  /**
   * Sends the files.
   *
   * @return what the destination answered, null when nothing was sent
   */
  protected StoreResult exportAction(List<String> files, DicomProgress dicomProgress) {
    return null;
  }
}
