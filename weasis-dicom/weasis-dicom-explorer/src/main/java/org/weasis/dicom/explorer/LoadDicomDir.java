/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer;

import java.io.File;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.explorer.ObservableEvent;
import org.weasis.dicom.explorer.HangingProtocols.OpeningViewer;
import org.weasis.dicom.explorer.exp.ExplorerTask;
import org.weasis.dicom.explorer.imp.DicomDirImport;
import org.weasis.dicom.explorer.wado.DownloadManager;
import org.weasis.dicom.explorer.wado.LoadSeries;

/**
 * Reads a DICOMDIR and loads its series, whichever entry it comes from: import page, drop, disc
 * button, command, portable viewer or ZIP archive. Everything that touches the medium runs in the
 * background. A DICOMDIR that lists nothing usable is replaced by a scan of the files.
 */
public class LoadDicomDir extends ExplorerTask<Boolean, String> {
  private static final Logger LOGGER = LoggerFactory.getLogger(LoadDicomDir.class);

  private final File dicomDir;
  private final DicomModel dicomModel;
  private final PluginOpeningStrategy openingStrategy;
  private final BooleanSupplier copyToCache;

  private File[] filesToScan;
  private Consumer<List<File>> withoutDicomListener;

  /**
   * @param copyToCache whether the images are copied to the cache, asked in the background because
   *     the answer may come from a probe of the drives
   */
  public LoadDicomDir(
      File dicomDir,
      DicomModel dicomModel,
      OpeningViewer openingViewer,
      BooleanSupplier copyToCache) {
    this(dicomDir, dicomModel, new PluginOpeningStrategy(openingViewer), copyToCache);
  }

  public LoadDicomDir(
      File dicomDir,
      DicomModel dicomModel,
      PluginOpeningStrategy openingStrategy,
      BooleanSupplier copyToCache) {
    super(Messages.getString("DicomExplorer.loading"), true);
    this.dicomDir = Objects.requireNonNull(dicomDir);
    this.dicomModel = Objects.requireNonNull(dicomModel);
    this.openingStrategy = Objects.requireNonNull(openingStrategy);
    this.copyToCache = Objects.requireNonNull(copyToCache);
    File folder = dicomDir.getAbsoluteFile().getParentFile();
    this.filesToScan = new File[] {folder == null ? dicomDir : folder};
  }

  /** Sets what is scanned when the DICOMDIR lists nothing usable, by default its folder. */
  public LoadDicomDir scanInstead(File[] files) {
    this.filesToScan = files.clone();
    return this;
  }

  /**
   * Sets what receives the DICOMDIR, on the event thread, when neither its records nor the scan
   * brought any DICOM file.
   */
  public LoadDicomDir onSourcesWithoutDicom(Consumer<List<File>> listener) {
    this.withoutDicomListener = listener;
    return this;
  }

  @Override
  protected Boolean doInBackground() throws Exception {
    List<LoadSeries> seriesList = readRecords();
    if (!seriesList.isEmpty()) {
      loadSeries(seriesList);
    } else if (!isCancelled()) {
      LOGGER.warn("No series in {}, scanning the files", dicomDir);
      scanFiles();
    }
    return true;
  }

  private List<LoadSeries> readRecords() {
    fireLoading(ObservableEvent.BasicAction.LOADING_START);
    try {
      return DicomDirImport.readSeries(
          dicomDir, dicomModel, copyToCache.getAsBoolean(), this::isCancelled);
    } finally {
      // A stop interrupts this thread, which still has to hand over the series already read
      Thread.interrupted();
      fireLoading(ObservableEvent.BasicAction.LOADING_STOP);
    }
  }

  /**
   * The series listed before a stop stay in the explorer, stopped, to be resumed or not. The images
   * are read after this task: the opening strategy is not reset at its end, or the patients would
   * open on their first series instead of by their hanging protocol.
   */
  private void loadSeries(List<LoadSeries> seriesList) {
    openingStrategy.prepareImport();
    boolean start = !isCancelled();
    for (LoadSeries s : seriesList) {
      s.setPOpeningStrategy(openingStrategy);
      DownloadManager.addLoadSeries(s, dicomModel, start);
    }
    DownloadManager.UNIQUE_EXECUTOR.prestartAllCoreThreads();
  }

  /** Scans on this thread, so the end of this task is the end of the import. */
  private void scanFiles() {
    LoadLocalDicom scan =
        new LoadLocalDicom(filesToScan, true, dicomModel, openingStrategy.forPart());
    if (withoutDicomListener != null) {
      scan.onSourcesWithoutDicom(
          without -> {
            if (without.size() == filesToScan.length) {
              withoutDicomListener.accept(List.of(dicomDir));
            }
          });
    }
    scan.run();
  }

  private void fireLoading(ObservableEvent.BasicAction action) {
    dicomModel.firePropertyChange(new ObservableEvent(action, dicomModel, null, this));
  }
}
