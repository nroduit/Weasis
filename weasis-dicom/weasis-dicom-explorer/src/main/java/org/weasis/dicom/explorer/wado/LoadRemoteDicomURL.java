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

import java.net.MalformedURLException;
import java.net.URI;
import java.net.URL;
import java.util.Arrays;
import org.dcm4che3.data.Tag;
import org.dcm4che3.util.UIDUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.explorer.model.DataExplorerModel;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.MediaSeriesGroupNode;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.net.URIUtils;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.TagD.Level;
import org.weasis.dicom.codec.utils.SeriesInstanceList;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.Messages;
import org.weasis.dicom.explorer.PluginOpeningStrategy;
import org.weasis.dicom.explorer.exp.ExplorerTask;
import org.weasis.dicom.mf.SopInstance;
import org.weasis.dicom.mf.WadoParameters;

public class LoadRemoteDicomURL extends ExplorerTask<Boolean, String> {
  private static final Logger LOGGER = LoggerFactory.getLogger(LoadRemoteDicomURL.class);

  private final URL[] urls;
  private final DicomModel dicomModel;

  public LoadRemoteDicomURL(String[] urls, DataExplorerModel explorerModel) {
    super(Messages.getString("DicomExplorer.loading"), true);
    if (urls == null || !(explorerModel instanceof DicomModel)) {
      throw new IllegalArgumentException("invalid parameters");
    }
    URL[] urlRef = new URL[urls.length];
    for (int i = 0; i < urls.length; i++) {
      if (urls[i] != null) {
        urlRef[i] = toLoadableUrl(urls[i]);
      }
    }
    this.urls = urlRef;
    this.dicomModel = (DicomModel) explorerModel;
  }

  public LoadRemoteDicomURL(URL[] urls, DataExplorerModel explorerModel) {
    super(Messages.getString("DicomExplorer.loading"), true);
    if (urls == null || !(explorerModel instanceof DicomModel)) {
      throw new IllegalArgumentException("invalid parameters");
    }
    this.urls =
        Arrays.stream(urls)
            .map(url -> url == null ? null : toLoadableUrl(url.toString()))
            .toArray(URL[]::new);
    this.dicomModel = (DicomModel) explorerModel;
  }

  /**
   * The URL when the download can read it: http(s), or a file this system can open. Checked before
   * anything is added to the model, so that a refused URL leaves no empty patient behind.
   *
   * @return the URL, or null (the reason is logged)
   */
  static URL toLoadableUrl(String url) {
    try {
      URI uri = URI.create(url);
      if (URIUtils.isProtocol(uri, "file")) { // NON-NLS
        URIUtils.toPath(uri); // throws when it names no file, such as file://dir/a.dcm on Linux
      } else if (!URIUtils.isHttpURI(uri)) {
        LOGGER.error("Not a URL that can be loaded (http, https or file): {}", url);
        return null;
      }
      return uri.toURL();
    } catch (MalformedURLException | IllegalArgumentException e) {
      LOGGER.error("Not a valid URL: {}", url, e);
      return null;
    }
  }

  @Override
  protected Boolean doInBackground() throws Exception {
    String seriesUID = null;
    for (URL item : urls) {
      if (item != null) {
        seriesUID = item.toString();
        break;
      }
    }
    if (seriesUID != null) {
      String unknown = TagW.NO_VALUE;
      MediaSeriesGroup patient =
          new MediaSeriesGroupNode(
              TagD.getUID(Level.PATIENT), UIDUtils.createUID(), DicomModel.patient.tagView());
      patient.setTag(TagD.get(Tag.PatientID), unknown);
      patient.setTag(TagD.get(Tag.PatientName), unknown);
      dicomModel.addHierarchyNode(MediaSeriesGroupNode.rootNode, patient);

      MediaSeriesGroup study =
          new MediaSeriesGroupNode(
              TagD.getUID(Level.STUDY), UIDUtils.createUID(), DicomModel.study.tagView());
      dicomModel.addHierarchyNode(patient, study);

      DicomSeries dicomSeries = new DicomSeries(seriesUID);
      dicomSeries.setTag(TagW.ExplorerModel, dicomModel);
      dicomSeries.setTag(TagD.get(Tag.SeriesInstanceUID), seriesUID);
      final WadoParameters wadoParameters = new WadoParameters("", false);
      dicomSeries.setTag(TagW.WadoParameters, wadoParameters);
      SeriesInstanceList seriesInstanceList = new SeriesInstanceList();
      dicomSeries.setTag(TagW.WadoInstanceReferenceList, seriesInstanceList);
      dicomModel.addHierarchyNode(study, dicomSeries);
      for (URL value : urls) {
        if (value != null) {
          String url = value.toString();
          SopInstance sop = seriesInstanceList.getSopInstance(url, null);
          if (sop == null) {
            sop = new SopInstance(url, null);
            sop.setDirectDownloadFile(url);
            seriesInstanceList.addSopInstance(sop);
          }
        }
      }

      if (!seriesInstanceList.isEmpty()) {
        final LoadSeries loadSeries =
            new LoadSeries(
                dicomSeries,
                dicomModel,
                GuiUtils.getUICore()
                    .getSystemPreferences()
                    .getIntProperty(LoadSeries.CONCURRENT_DOWNLOADS_IN_SERIES, 4),
                true);
        if (!DicomModel.isHiddenModality(dicomSeries)) {
          loadSeries.startDownloadImageReference(wadoParameters);
        }
        PluginOpeningStrategy openingStrategy =
            new PluginOpeningStrategy(DownloadManager.getOpeningViewer());
        openingStrategy.prepareImport();
        loadSeries.setPOpeningStrategy(openingStrategy);
        loadSeries.setPriority(new DownloadPriority(patient, study, dicomSeries, true));
        DownloadManager.addLoadSeries(loadSeries, dicomModel, true);
        DownloadManager.CONCURRENT_EXECUTOR.prestartAllCoreThreads();
      }
    }
    return true;
  }
}
