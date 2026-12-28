/*
 * Copyright (c) 2009-2020 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.wado;

import java.beans.PropertyChangeListener;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.explorer.ObservableEvent;
import org.weasis.core.api.explorer.ObservableEvent.BasicAction;
import org.weasis.core.api.explorer.model.DataExplorerModel;
import org.weasis.core.api.net.URIUtils;
import org.weasis.core.api.util.Bundles;
import org.weasis.core.util.StreamIOException;
import org.weasis.core.util.StringUtil;
import org.weasis.core.util.StringUtil.Suffix;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.LoadProblem;
import org.weasis.dicom.explorer.Messages;
import org.weasis.dicom.explorer.PluginOpeningStrategy;
import org.weasis.dicom.explorer.exp.ExplorerTask;
import org.weasis.dicom.explorer.wado.DownloadManager.PriorityTaskComparator;

public class LoadRemoteDicomManifest extends ExplorerTask<Boolean, String> {
  private static final Logger LOGGER = LoggerFactory.getLogger(LoadRemoteDicomManifest.class);

  private final DicomModel dicomModel;
  private final List<String> xmlFiles;

  /** The attempts to get the manifest again; the images have their own. */
  private final AtomicInteger retryNb = new AtomicInteger(0);

  private final AtomicBoolean imagesRetried = new AtomicBoolean();
  private final List<LoadSeries> loadSeriesList = new ArrayList<>();
  private final PropertyChangeListener propertyChangeListener =
      evt -> {
        if (evt instanceof ObservableEvent event
            && event.getNewValue() instanceof LoadSeries series) {
          BasicAction cmd = event.getActionCommand();
          if (ObservableEvent.BasicAction.LOADING_STOP.equals(cmd)
              || ObservableEvent.BasicAction.LOADING_CANCEL.equals(cmd)) {
            checkDownloadIssues(series);
          } else if (ObservableEvent.BasicAction.LOADING_START.equals(cmd)
              && !loadSeriesList.contains(series)) {
            loadSeriesList.add(series);
          }
        }
      };

  private final LocationGate gate;

  /**
   * The strategy the caller gave for this load, over the manifest and the setting; null for none.
   */
  private DownloadStrategy forced;

  private volatile org.weasis.core.api.command.CommandPolicy.Refusal refusal; // NOSONAR a record

  public LoadRemoteDicomManifest(List<String> xmlFiles, DataExplorerModel explorerModel) {
    this(xmlFiles, explorerModel, null);
  }

  /**
   * @param gate what refuses a location the manifest names, for a caller under a policy; null when
   *     nothing does
   */
  public LoadRemoteDicomManifest(
      List<String> xmlFiles, DataExplorerModel explorerModel, LocationGate gate) {
    super(Messages.getString("DicomExplorer.loading"), true);
    if (xmlFiles == null || !(explorerModel instanceof DicomModel)) {
      throw new IllegalArgumentException("invalid parameters");
    }
    this.xmlFiles = xmlFiles.stream().filter(Objects::nonNull).collect(Collectors.toList());
    this.dicomModel = (DicomModel) explorerModel;
    this.gate = gate;
    this.forced = DownloadStrategy.forced();
  }

  /** What refused the archive a manifest names, or null when nothing did. */
  public org.weasis.core.api.command.CommandPolicy.Refusal refusal() {
    return refusal;
  }

  /**
   * Asks once more for the images whose connection broke, when the last series ends, whether that
   * one failed or not. What is still missing after that is shown on its series and in the global
   * bar, where the user can ask for it again.
   */
  private void checkDownloadIssues(LoadSeries loadSeries) {
    if (!loadSeries.hasDownloadFailed()) {
      loadSeriesList.remove(loadSeries);
    }
    List<LoadSeries> failed =
        loadSeriesList.stream().filter(LoadRemoteDicomManifest::isLeftFailed).toList();
    if (failed.isEmpty()) {
      return;
    }

    if (DownloadManager.getTasks().isEmpty()
        || DownloadManager.getTasks().stream().allMatch(LoadSeries::isStopped)) {
      if (imagesRetried.compareAndSet(false, true)) {
        LOGGER.info("Try downloading again the missing images of {} series", failed.size());
        loadSeriesList.clear();
        dicomModel.removePropertyChangeListener(propertyChangeListener);
        for (LoadSeries s : failed) {
          loadSeriesList.add(s.cancelAndReplace(s, true));
        }
        startDownloadingSeries(loadSeriesList, DownloadStrategy.ALL, true);

        dicomModel.addPropertyChangeListener(propertyChangeListener);
      } else {
        dicomModel.removePropertyChangeListener(propertyChangeListener);
      }
    }
  }

  /** Failed, and neither stopped, resumed nor removed by the user since. */
  private static boolean isLeftFailed(LoadSeries task) {
    return task.hasDownloadFailed()
        && !task.isStopped()
        && task.getDicomSeries().getSeriesLoader() == task;
  }

  private static String getErrorMessage(DownloadException e) {
    StringBuilder buf = new StringBuilder();
    buf.append(StringUtil.getTruncatedString(e.getMessage(), 130, Suffix.THREE_PTS));
    if (e.getCause() instanceof StreamIOException) {
      String serverMessage = e.getCause().getMessage();
      if (StringUtil.hasText(serverMessage)) {
        buf.append("\n");
        buf.append(
            Bundles.labeled(
                Messages.getString("LoadRemoteDicomManifest.server_resp"),
                StringUtil.getTruncatedString(serverMessage, 100, Suffix.THREE_PTS)));
      }
    }
    return buf.toString();
  }

  @Override
  protected void done() {
    dicomModel.firePropertyChange(
        new ObservableEvent(ObservableEvent.BasicAction.LOADING_STOP, dicomModel, null, this));
    DownloadManager.CONCURRENT_EXECUTOR.prestartAllCoreThreads();
  }

  @Override
  protected Boolean doInBackground() throws Exception {
    dicomModel.firePropertyChange(
        new ObservableEvent(ObservableEvent.BasicAction.LOADING_START, dicomModel, null, this));
    try {
      for (String xmlFile : xmlFiles) {
        downloadManifest(xmlFile);
      }
    } catch (DownloadException e) {
      LOGGER.error("Download failed", e);
      if (isCancelled()) {
        return true;
      }
      // The manifest itself is not there: there is no series to show the failure on
      if (retryNb.getAndIncrement() == 0) {
        startAgain();
      } else {
        LoadProblem.error(
                Messages.getString("LoadRemoteDicomManifest.net_err_msg"),
                getErrorMessage(e),
                this::startAgain)
            .report();
      }
    }

    // Add a listener to know when download of series ends
    dicomModel.addPropertyChangeListener(propertyChangeListener);

    return true;
  }

  private void startAgain() {
    LOGGER.info("Try downloading again: {}", xmlFiles);
    LoadRemoteDicomManifest mf = new LoadRemoteDicomManifest(xmlFiles, dicomModel, gate);
    mf.retryNb.set(retryNb.get());
    mf.forced = forced;
    mf.execute();
  }

  private void downloadManifest(String path) throws DownloadException {
    try {
      URI uri = URIUtils.getURI(path);
      Collection<LoadSeries> wadoTasks = DownloadManager.buildDicomSeries(uri, dicomModel, gate);

      loadSeriesList.addAll(wadoTasks);
      DownloadStrategy strategy = strategyOf(wadoTasks);
      startDownloadingSeries(wadoTasks, strategy, false);
      if (!strategy.startsAtOnce()) {
        LoadSeries.notifyDownloadCompletion(dicomModel);
      }
    } catch (ManifestRefusedException e) {
      refusal = e.refusal();
      LOGGER.warn("Manifest {} not loaded: {}", path, e.getMessage());
    } catch (URISyntaxException e) {
      LOGGER.error("Loading manifest", e);
    }
  }

  /** The strategy of the caller, else the one the manifest names, else the setting. */
  private DownloadStrategy strategyOf(Collection<LoadSeries> wadoTasks) {
    if (forced != null) {
      return forced;
    }
    return wadoTasks.stream()
        .map(LoadSeries::getLoadStrategy)
        .filter(Objects::nonNull)
        .findFirst()
        .orElseGet(DownloadStrategy::current);
  }

  private void startDownloadingSeries(
      Collection<LoadSeries> wadoTasks, DownloadStrategy strategy, boolean retry) {
    if (!wadoTasks.isEmpty()) {
      PluginOpeningStrategy openingStrategy =
          new PluginOpeningStrategy(DownloadManager.getOpeningViewer());
      if (!retry) {
        openingStrategy.prepareImport();
      }
      for (final LoadSeries loadSeries : wadoTasks) {
        loadSeries.setPOpeningStrategy(openingStrategy);
        DownloadManager.addLoadSeries(loadSeries, dicomModel, strategy);
      }

      // Sort tasks from the download priority order (low number has a higher priority), TASKS
      // are sorted from low-to-high priority.
      DownloadManager.getTasks().sort(Collections.reverseOrder(new PriorityTaskComparator()));
    }
  }
}
