/*
 * Copyright (c) 2025 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer.main;

import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.media.data.SeriesThumbnail;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.util.ResourceUtil;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.HiddenSeriesManager;
import org.weasis.dicom.codec.Redaction;
import org.weasis.dicom.explorer.DicomModel;
import org.weasis.dicom.explorer.items.ExplorerActions;
import org.weasis.dicom.explorer.wado.LoadSeries;

/** Builds the thumbnail of a series: the picture, progress bar and tooltip every mode reads. */
public final class SeriesThumbnails {
  private static final Logger LOGGER = LoggerFactory.getLogger(SeriesThumbnails.class);

  private SeriesThumbnails() {}

  /** Gives a thumbnail to a series that has none yet, without announcing it. */
  static void ensure(DicomSeries series, DicomModel dicomModel) {
    if (series.getTagValue(TagW.Thumbnail) == null) {
      SeriesThumbnail thumbnail =
          createThumbnail(series, dicomModel, SeriesThumbnail.getThumbnailSizeFromPreferences());
      if (thumbnail != null) {
        series.setTag(TagW.Thumbnail, thumbnail);
      }
    }
  }

  /**
   * Creates a thumbnail for the given DicomSeries using the specified DicomModel and thumbnail
   * size. This method is designed to be called from the GUI thread to ensure thread safety.
   *
   * @param series the DicomSeries for which to create the thumbnail
   * @param dicomModel the DicomModel used for creating the thumbnail
   * @param thumbnailSize the desired size of the thumbnail
   * @return a SeriesThumbnail object or null if creation fails
   */
  public static SeriesThumbnail createThumbnail(
      DicomSeries series, DicomModel dicomModel, int thumbnailSize) {

    if (series == null || dicomModel == null || thumbnailSize <= 0) {
      LOGGER.warn(
          "Invalid parameters for thumbnail creation: series={}, model={}, size={}",
          series,
          dicomModel,
          thumbnailSize);
      return null;
    }

    Callable<SeriesThumbnail> callable =
        () -> createThumbnailInternal(series, dicomModel, thumbnailSize);
    FutureTask<SeriesThumbnail> future = new FutureTask<>(callable);

    try {
      GuiExecutor.invokeAndWait(future);
      return future.get();
    } catch (InterruptedException e) {
      LOGGER.warn("Thumbnail creation interrupted for series: {}", series);
      Thread.currentThread().interrupt();
      return null;
    } catch (ExecutionException e) {
      LOGGER.error("Error creating thumbnail for series: {}", series, e);
      return null;
    }
  }

  private static SeriesThumbnail createThumbnailInternal(
      DicomSeries series, DicomModel dicomModel, int thumbnailSize) {
    // the icons of the objects that reference the series, then the marks of the plugins
    Function<String, Set<ResourceUtil.ResourceIconPath>> drawIcons =
        uid -> ExplorerActions.withBadgeIcons(HiddenSeriesManager.getRelatedIcons(uid), series);
    SeriesThumbnail thumb =
        new SeriesThumbnail(series, thumbnailSize, drawIcons, Redaction.thumbnailOps(series));

    InterestBadge.attach(thumb, series);
    // Set progress bar if series is being loaded
    if (series.getSeriesLoader() instanceof LoadSeries loader) {
      thumb.setProgressBar(loader.isDone() ? null : loader.getProgressBar());
    }
    // Register listeners and adapters
    thumb.registerListeners();
    ThumbnailMouseAndKeyAdapter thumbAdapter =
        new ThumbnailMouseAndKeyAdapter(series, dicomModel, null);
    thumb.addMouseListener(thumbAdapter);
    thumb.addKeyListener(thumbAdapter);
    return thumb;
  }
}
