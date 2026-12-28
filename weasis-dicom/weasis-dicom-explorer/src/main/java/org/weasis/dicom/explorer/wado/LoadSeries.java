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

import java.io.OutputStreamWriter;
import java.io.Writer;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JProgressBar;
import javax.swing.Timer;
import org.dcm4che3.data.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.weasis.core.api.explorer.ObservableEvent;
import org.weasis.core.api.gui.util.AppProperties;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.Series;
import org.weasis.core.api.media.data.SeriesImporter;
import org.weasis.core.api.media.data.SeriesThumbnail;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.media.data.TagW.TagType;
import org.weasis.core.api.media.data.Thumbnail;
import org.weasis.core.api.model.PerformanceModel;
import org.weasis.core.api.net.ClosableURLConnection;
import org.weasis.core.api.net.NetworkUtil;
import org.weasis.core.api.net.URLParameters;
import org.weasis.core.api.net.auth.AuthMethod;
import org.weasis.core.api.service.AuditLog;
import org.weasis.core.api.util.ThreadUtil;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.codec.*;
import org.weasis.dicom.codec.TagD.Level;
import org.weasis.dicom.codec.seg.SegVisibilityPolicy;
import org.weasis.dicom.codec.utils.SeriesInstanceList;
import org.weasis.dicom.explorer.*;
import org.weasis.dicom.explorer.Messages;
import org.weasis.dicom.explorer.exp.ExplorerTask;
import org.weasis.dicom.mf.HttpTag;
import org.weasis.dicom.mf.SopInstance;
import org.weasis.dicom.mf.WadoParameters;
import org.weasis.dicom.web.MultipartConstants;
import org.weasis.dicom.web.MultipartConstants.DicomContentType;

public class LoadSeries extends ExplorerTask<Boolean, String> implements SeriesImporter {

  private static final Logger LOGGER = LoggerFactory.getLogger(LoadSeries.class);
  public static final String CONCURRENT_DOWNLOADS_IN_SERIES = "download.concurrent.series.images";

  public static final Path DICOM_TMP_DIR =
      AppProperties.buildAccessibleTempDirectory("downloading"); // NON-NLS
  public static final TagW DOWNLOAD_START_TIME = new TagW("DownloadStartTime", TagType.TIME);
  public static final TagW DOWNLOAD_TIME = new TagW("DownloadTime", TagType.TIME);
  public static final TagW DOWNLOAD_ERRORS = new TagW("DownloadErrors", TagType.INTEGER);

  /**
   * Marks a series to be retrieved with a single series-level WADO-RS multipart request (partial
   * {@code DICOM_WEB} manifest opted into bulk retrieve) rather than instance by instance.
   */
  public static final TagW SERIES_BULK_RETRIEVE = new TagW("SeriesBulkRetrieve", TagType.BOOLEAN);

  /**
   * Marks a series whose download is left to the hanging protocol: one instance was fetched to know
   * what the series is, and the rest waits for a protocol that shows it, or for the user.
   */
  public static final TagW HELD_FOR_PROTOCOL = new TagW("HeldForProtocol", TagType.BOOLEAN);

  /** Marks a series that holds only the instance a probe fetched. */
  public static final TagW PROBED = new TagW("SeriesProbed", TagType.BOOLEAN);

  /**
   * Set on a series held after its probe by a load that brings the other series behind the ones the
   * protocol shows: it starts when the hanging is planned, unless the protocol keeps it back, and
   * by itself after {@link #restFallbackMillis} when nothing planned the study.
   */
  public static final TagW REST_FOLLOWS = new TagW("RestFollows", TagType.BOOLEAN);

  /** How long a series that follows the hung ones waits for a hanging before it starts. */
  static volatile int restFallbackMillis = 30_000;

  /**
   * Set once the whole series was asked for, by a hanging protocol that shows it or by the user: a
   * protocol that holds the series it does not show leaves such a series alone.
   */
  public static final TagW REQUESTED = new TagW("DownloadRequested", TagType.BOOLEAN);

  /** The rank of a probe: before every download. */
  private static final int PROBE_RANK = Integer.MIN_VALUE;

  public static final String LOAD_TYPE_DICOMDIR = "DICOMDIR";
  public static final String LOAD_TYPE_URL = "URL";
  public static final String LOAD_TYPE_LOCAL = "local"; // NON-NLS
  public static final String LOAD_TYPE_WADO = "WADO";

  /**
   * DICOMweb service root of the series. The manifest path stores it in {@link
   * WadoParameters#getBaseURL()}; the RS-query path leaves that empty and keeps the absolute series
   * URL in {@link Tag#RetrieveURL}, from which the root is derived.
   */
  static String dicomWebBaseUrl(WadoParameters wado, MediaSeriesGroup dicomSeries) {
    String baseUrl = wado.getBaseURL();
    if (StringUtil.hasText(baseUrl)) {
      return baseUrl;
    }
    String retrieveUrl = TagD.getTagValue(dicomSeries, Tag.RetrieveURL, String.class);
    if (retrieveUrl != null) {
      int index = retrieveUrl.indexOf("/studies/"); // NON-NLS
      if (index > 0) {
        return retrieveUrl.substring(0, index);
      }
    }
    return baseUrl;
  }

  private PluginOpeningStrategy openingStrategy;

  public void setPOpeningStrategy(PluginOpeningStrategy openingStrategy) {
    this.openingStrategy = openingStrategy;
  }

  public PluginOpeningStrategy getOpeningStrategy() {
    return openingStrategy;
  }

  public enum Status {
    DOWNLOADING,
    COMPLETE,
    ERROR
  }

  public final int concurrentDownloads;
  private final DicomModel dicomModel;
  private final DicomSeries dicomSeries;
  private final SeriesInstanceList seriesInstanceList;
  private final JProgressBar progressBar;
  private final URLParameters urlParams;
  private DownloadPriority priority = null;
  private final boolean writeInCache;
  private final boolean startDownloading;
  private final AuthMethod authMethod;

  private final AtomicInteger errors;
  private volatile boolean hasError = false;
  private volatile String failureReason;
  private volatile boolean incomplete = false;
  private volatile boolean stoppedByUser = false;

  /** Not null for a probe: the strategy that says what happens to the series afterwards. */
  private volatile DownloadStrategy probe;

  private boolean probeEnded;
  private Integer requestedRank;
  private boolean heldAfterProbe;
  private final AtomicBoolean seriesInitialized = new AtomicBoolean(false);

  /**
   * Previews are fetched off the thread that queues the series: an archive slow to render a
   * thumbnail must not delay the downloads the user is waiting for.
   */
  private static final ExecutorService PREVIEW_LOADER =
      ThreadUtil.newFixedDaemonThreadPool(4, "Thumbnail Preview"); // NON-NLS

  private final ThumbnailManager thumbnailManager;
  private final SeriesDownloadManager downloadManager;

  public LoadSeries(
      DicomSeries dicomSeries,
      DicomModel dicomModel,
      int concurrentDownloads,
      boolean writeInCache) {
    this(dicomSeries, dicomModel, null, concurrentDownloads, writeInCache, true);
  }

  public LoadSeries(
      DicomSeries dicomSeries,
      DicomModel dicomModel,
      AuthMethod authMethod,
      int concurrentDownloads,
      boolean writeInCache,
      boolean startDownloading) {
    this(
        dicomSeries,
        dicomModel,
        authMethod,
        null,
        concurrentDownloads,
        writeInCache,
        startDownloading,
        false);
  }

  public LoadSeries(
      DicomSeries dicomSeries,
      DicomModel dicomModel,
      AuthMethod authMethod,
      JProgressBar progressBar,
      int concurrentDownloads,
      boolean writeInCache,
      boolean startDownloading) {
    this(
        dicomSeries,
        dicomModel,
        authMethod,
        progressBar,
        concurrentDownloads,
        writeInCache,
        startDownloading,
        true);
  }

  public LoadSeries(
      DicomSeries dicomSeries,
      DicomModel dicomModel,
      AuthMethod authMethod,
      JProgressBar progressBar,
      int concurrentDownloads,
      boolean writeInCache,
      boolean startDownloading,
      boolean externalProgress) {
    super(Messages.getString("DicomExplorer.loading"), writeInCache, true);
    if (dicomModel == null || dicomSeries == null || (progressBar == null && externalProgress)) {
      throw new IllegalArgumentException("null parameters");
    }
    this.dicomModel = dicomModel;
    this.dicomSeries = dicomSeries;
    this.authMethod = authMethod;
    this.seriesInstanceList =
        Optional.ofNullable(
                (SeriesInstanceList) dicomSeries.getTagValue(TagW.WadoInstanceReferenceList))
            .orElseGet(SeriesInstanceList::new);
    this.writeInCache = writeInCache;
    // The explorer shows what the transfer brings before the first instance lands: a DICOMweb query
    // sets the series-level count, a manifest carries the instance list and no such count
    if (!seriesInstanceList.isEmpty()
        && TagD.getTagValue(dicomSeries, Tag.NumberOfSeriesRelatedInstances, Integer.class)
            == null) {
      dicomSeries.setTag(
          TagD.get(Tag.NumberOfSeriesRelatedInstances),
          seriesInstanceList.uniqueSopInstanceCount());
    }
    this.progressBar = externalProgress ? progressBar : getBar();
    if (!externalProgress && !writeInCache) {
      this.progressBar.setVisible(false);
    }
    if (!externalProgress) {
      // A resumed transfer goes on with the same bar
      this.progressBar.addChangeListener(_ -> repaintThumbnail());
    }
    // From waiting to running
    addPropertyChangeListener(_ -> repaintThumbnail());
    this.dicomSeries.setSeriesLoader(this);
    this.concurrentDownloads = concurrentDownloads;
    this.urlParams =
        new URLParameters(
            getHttpTags((WadoParameters) dicomSeries.getTagValue(TagW.WadoParameters)));
    this.startDownloading = startDownloading;
    Integer downloadErrors = (Integer) dicomSeries.getTagValue(DOWNLOAD_ERRORS);
    if (downloadErrors == null) {
      downloadErrors = 0;
    }
    this.errors = new AtomicInteger(downloadErrors);
    announceSegmentations();
    this.thumbnailManager = new ThumbnailManager(dicomSeries, dicomModel, urlParams);
    this.downloadManager =
        new SeriesDownloadManager(
            this,
            dicomModel,
            dicomSeries,
            this.progressBar,
            urlParams,
            authMethod,
            writeInCache,
            concurrentDownloads,
            errors,
            seriesInitialized);
  }

  /** What shows the series follows its thumbnail: the progress and the state of the transfer. */
  private void repaintThumbnail() {
    if (dicomSeries.getTagValue(TagW.Thumbnail) instanceof Thumbnail thumbnail) {
      thumbnail.repaint();
    }
  }

  /**
   * Tells {@link SegVisibilityPolicy} how many segmentations this transfer will bring, before the
   * first byte of it arrives. See {@link SegVisibilityPolicy#announce} for why the rule cannot wait
   * and count them as they land.
   */
  private void announceSegmentations() {
    if (!"SEG".equals(TagD.getTagValue(dicomSeries, Tag.Modality, String.class))) { // NON-NLS
      return;
    }
    MediaSeriesGroup patient = dicomModel.getParent(dicomSeries, DicomModel.patient);
    if (patient == null) {
      return;
    }
    // A DICOMweb query builds the series before enumerating its instances, so there the count comes
    // from the series-level attribute; a manifest carries the instance list and no such attribute.
    Integer related =
        TagD.getTagValue(dicomSeries, Tag.NumberOfSeriesRelatedInstances, Integer.class);
    SegVisibilityPolicy.announce(
        (String) patient.getTagValue(TagW.PatientPseudoUID),
        TagD.getTagValue(dicomSeries, Tag.SeriesInstanceUID, String.class),
        TagD.getTagValue(dicomSeries, Tag.SeriesDescription, String.class),
        Math.max(seriesInstanceList.uniqueSopInstanceCount(), related == null ? 0 : related));
  }

  @Override
  protected Boolean doInBackground() {
    return isProbe() ? downloadManager.probe() : downloadManager.startDownload();
  }

  /**
   * Makes this task a probe: it fetches one instance of the series, enough to know what the series
   * is, and ends. The series is then downloaded when the hanging protocol shows it, behind the
   * others or when it is opened, as the strategy says.
   *
   * @param strategy {@link DownloadStrategy#PROTOCOL} or {@link
   *     DownloadStrategy#PROTOCOL_THEN_REST}
   */
  public void setProbe(DownloadStrategy strategy) {
    this.probe = strategy != null && strategy.followsProtocol() ? strategy : null;
    DownloadPriority p = getPriority();
    if (probe != null && p != null) {
      p.setPriority(PROBE_RANK);
    }
  }

  private DownloadStrategy loadStrategy;

  /** The download strategy the source of the series asks for, such as a manifest; null for none. */
  public DownloadStrategy getLoadStrategy() {
    return loadStrategy;
  }

  public void setLoadStrategy(DownloadStrategy loadStrategy) {
    this.loadStrategy = loadStrategy;
  }

  /** Whether this task fetches one instance only. */
  public boolean isProbe() {
    return probe != null;
  }

  /** Whether the probe is waiting or running: what the series is will be known when it ends. */
  public boolean isProbing() {
    synchronized (this) {
      return probe != null && !probeEnded && !isStopped();
    }
  }

  /**
   * Asks for the whole series because a hanging protocol shows it, or because nothing hangs its
   * study. A probe that has not ended goes on with the download when it does; a series held for the
   * protocol starts; a download that waits in the queue takes the rank. A series the user stopped,
   * or one that was never meant to start by itself, is left alone. Called on the event dispatch
   * thread, as the end of a probe is.
   *
   * @param rank the place in the queue, a lower value first
   * @return true when the series is, or will be, downloading because of this call
   */
  public boolean request(int rank) {
    // the rank of a series nothing shows is the last one: it is not asked for by name
    boolean named = rank != Integer.MAX_VALUE;
    synchronized (this) {
      if (probe != null && !probeEnded && !isStopped()) {
        requestedRank = rank;
        heldAfterProbe = false;
        if (named) {
          dicomSeries.setTag(REQUESTED, Boolean.TRUE);
        }
        return true;
      }
    }
    DownloadPriority p = getPriority();
    if (isStopped()) {
      if (stoppedByUser || dicomSeries.getTagValue(HELD_FOR_PROTOCOL) == null) {
        return false;
      }
      if (p != null) {
        p.setPriority(rank);
      }
      dicomSeries.setTag(HELD_FOR_PROTOCOL, null);
      dicomSeries.setTag(REST_FOLLOWS, null);
      dicomSeries.setTag(REQUESTED, named ? Boolean.TRUE : null);
      cancelAndReplace(this, true);
      return true;
    }
    if (p != null
        && StateValue.PENDING.equals(getState())
        && DownloadManager.removeSeriesInQueue(this)) {
      if (named) {
        dicomSeries.setTag(REQUESTED, Boolean.TRUE);
      }
      p.setPriority(rank);
      DownloadManager.offerSeriesInQueue(this);
      return true;
    }
    return false;
  }

  /**
   * Leaves for later a series whose download has not begun, because the hanging protocol of its
   * study asks for the series it shows only: a transfer that waits in the queue leaves it, a probe
   * still running ends without queuing the rest. A transfer that runs, one the user stopped and a
   * series a hanging asked for are left alone. Called on the event dispatch thread.
   *
   * @return true when the series waits to be opened because of this call
   */
  boolean hold() {
    synchronized (this) {
      if (probe != null && !probeEnded && !isStopped()) {
        if (requestedRank != null && requestedRank != Integer.MAX_VALUE) {
          return false;
        }
        requestedRank = null;
        heldAfterProbe = true;
        return true;
      }
    }
    if (dicomSeries.getTagValue(HELD_FOR_PROTOCOL) != null) {
      dicomSeries.setTag(REST_FOLLOWS, null); // the protocol keeps it back: it no longer follows
      return true;
    }
    if (isStopped()
        || !StateValue.PENDING.equals(getState())
        || dicomSeries.getTagValue(PROBED) == null
        || dicomSeries.getTagValue(REQUESTED) != null
        || !DownloadManager.removeSeriesInQueue(this)) {
      return false;
    }
    dicomSeries.setTag(HELD_FOR_PROTOCOL, Boolean.TRUE);
    defer();
    notifyDownloadCompletion(dicomModel);
    return true;
  }

  /** The probe ended: the download of the series is queued, or left for later. */
  private void afterProbe() {
    DownloadStrategy strategy = probe;
    Integer rank;
    boolean held;
    synchronized (this) {
      probeEnded = true;
      rank = requestedRank;
      held = heldAfterProbe;
    }
    progressBar.setIndeterminate(false);
    boolean known =
        dicomSeries.size(null) > 0 || dicomSeries.getTagValue(TagW.DicomSpecialElementList) != null;
    // A series nothing is known about is never left out: it is downloaded
    boolean start = rank != null || !known;
    // The other series of a load that brings them behind wait for the plan, which says the order
    boolean follows = !start && !held && strategy == DownloadStrategy.PROTOCOL_THEN_REST;
    dicomSeries.setTag(PROBED, known ? Boolean.TRUE : null);
    dicomSeries.setTag(HELD_FOR_PROTOCOL, start ? null : Boolean.TRUE);
    dicomSeries.setTag(REST_FOLLOWS, follows ? Boolean.TRUE : null);

    LoadSeries next = createResumeTask();
    DownloadPriority p = getPriority();
    if (p != null) {
      p.setPriority(rank);
    }
    next.setPriority(p);
    next.setPOpeningStrategy(getOpeningStrategy());
    if (dicomSeries.getTagValue(TagW.Thumbnail) instanceof Thumbnail thumbnail) {
      ThumbnailManager.removeThumbnailMouseAndKeyAdapter(thumbnail);
      thumbnailManager.addListenerToThumbnail(thumbnail, next);
    }
    DownloadManager.addLoadSeries(next, dicomModel, start);
    DownloadManager.removeLoadSeries(this, dicomModel);
    if (!start) {
      notifyDownloadCompletion(dicomModel);
    }
    if (follows) {
      // Nothing is left out by accident: without a hanging to say when, the series starts
      Timer fallback = new Timer(restFallbackMillis, _ -> followRest());
      fallback.setRepeats(false);
      fallback.start();
    }
  }

  /**
   * Whether the series comes behind the ones a hanging shows: its load says so and no protocol
   * keeps it back.
   */
  public boolean followsRest() {
    synchronized (this) {
      if (probe != null && !probeEnded && !isStopped()) {
        return probe == DownloadStrategy.PROTOCOL_THEN_REST && !heldAfterProbe;
      }
    }
    return dicomSeries.getTagValue(REST_FOLLOWS) != null;
  }

  /** Starts the series when it still waits to follow the hung ones. */
  private void followRest() {
    if (dicomSeries.getTagValue(REST_FOLLOWS) != null
        && dicomSeries.getTagValue(HELD_FOR_PROTOCOL) != null
        && dicomSeries.getSeriesLoader() instanceof LoadSeries loader) {
      loader.request(Integer.MAX_VALUE);
    }
  }

  @Override
  public JProgressBar getProgressBar() {
    return progressBar;
  }

  @Override
  public boolean isStopped() {
    return isCancelled();
  }

  @Override
  public boolean isQueued() {
    return !isStopped() && getState() == StateValue.PENDING;
  }

  @Override
  public boolean isStoppedByUser() {
    return stoppedByUser;
  }

  /** Leaves the transfer for later: nobody asked to stop it, opening the series starts it. */
  void defer() {
    Object held = dicomSeries.getTagValue(HELD_FOR_PROTOCOL);
    Object follows = dicomSeries.getTagValue(REST_FOLLOWS);
    stop();
    stoppedByUser = false;
    dicomSeries.setTag(HELD_FOR_PROTOCOL, held);
    dicomSeries.setTag(REST_FOLLOWS, follows);
  }

  @Override
  public boolean stop() {
    stoppedByUser = true;
    dicomSeries.setTag(HELD_FOR_PROTOCOL, null);
    dicomSeries.setTag(REST_FOLLOWS, null);
    if (!isDone()) {
      boolean val = cancel();
      dicomSeries.setSeriesLoader(this);
      dicomSeries.setTag(DOWNLOAD_TIME, getDownloadTime());
      notifyDownloadCompletion(dicomModel);
      return val;
    }
    return true;
  }

  /** Announces that nothing is downloading anymore, once the last task has really ended. */
  public static void notifyDownloadCompletion(DicomModel model) {
    if (!DownloadManager.hasRunningTasks()) {
      model.firePropertyChange(
          new ObservableEvent(
              ObservableEvent.BasicAction.LOADING_GLOBAL_MSG,
              model,
              null,
              Messages.getString("stopped")));
    }
  }

  @Override
  public boolean isIncomplete() {
    return incomplete;
  }

  /** Stopped, or ended without some images: a new transfer asks for what is not there. */
  private boolean isResumable() {
    return isStopped() || incomplete;
  }

  /** A probe that is asked for the whole series goes on with it when it ends. */
  private boolean continueAfterProbe() {
    synchronized (this) {
      if (probe != null && !probeEnded && !isStopped()) {
        requestedRank = DownloadPriority.COUNTER.getAndDecrement();
        heldAfterProbe = false;
        dicomSeries.setTag(REQUESTED, Boolean.TRUE);
        return true;
      }
    }
    return false;
  }

  @Override
  public void resume() {
    if (continueAfterProbe()) {
      return;
    }
    if (isResumable()) {
      dicomSeries.setTag(HELD_FOR_PROTOCOL, null);
      dicomSeries.setTag(REST_FOLLOWS, null);
      dicomSeries.setTag(REQUESTED, Boolean.TRUE);
      this.getPriority().setPriority(DownloadPriority.COUNTER.getAndDecrement());
      cancelAndReplace(this, true);
    }
  }

  /** Resumes at the rank the transfer had, as every transfer is resumed at once. */
  void resumeInOrder() {
    if (isResumable()) {
      dicomSeries.setTag(HELD_FOR_PROTOCOL, null);
      dicomSeries.setTag(REST_FOLLOWS, null);
      dicomSeries.setTag(REQUESTED, Boolean.TRUE);
      cancelAndReplace(this, true);
    }
  }

  @Override
  public void resumeForDisplay() {
    if (continueAfterProbe()) {
      return;
    }
    if (isResumable()) {
      dicomSeries.setTag(HELD_FOR_PROTOCOL, null);
      dicomSeries.setTag(REST_FOLLOWS, null);
      dicomSeries.setTag(REQUESTED, Boolean.TRUE);
      this.getPriority().setPriority(DownloadPriority.COUNTER.getAndDecrement());
      cancelAndReplace(this, true, false);
    }
  }

  @Override
  protected void done() {
    if (!isStopped() && probe != null) {
      afterProbe();
      return;
    }
    if (!isStopped()) {
      // Ensure to stop downloading and must be set before reusing LoadSeries to download again
      progressBar.setIndeterminate(false);
      incomplete = hasMissingImages();
      this.dicomSeries.setSeriesLoader(incomplete ? this : null);
      if (incomplete) {
        LOGGER.warn("Images are missing in the series {}", dicomSeries);
      }
      boolean missing = incomplete; // the event below may start the transfer again
      DownloadManager.removeLoadSeries(this, dicomModel);
      notifyDownloadCompletion(dicomModel);

      LoadLocalDicom.seriesPostProcessing(dicomSeries, dicomModel);

      String loadType = getLoadType();
      String seriesUID = (String) dicomSeries.getTagValue(dicomSeries.getTagID());
      String modality = TagD.getTagValue(dicomSeries, Tag.Modality, String.class);
      int imageNumber = getImageNumber();
      long fileSize = dicomSeries.getFileSize();
      long time = getDownloadTime();
      String rate = getDownloadRate(time);
      Integer downloadErrors = (Integer) dicomSeries.getTagValue(DOWNLOAD_ERRORS);
      if (downloadErrors == null) {
        downloadErrors = 0;
      }

      LOGGER.info(
          "{} Downloading, type:{} seriesUID:{} modality:{} nbImages:{} size:{} time:{} rate:{} errors:{}",
          AuditLog.MARKER_PERF,
          loadType,
          seriesUID,
          modality,
          imageNumber,
          fileSize,
          time,
          rate,
          downloadErrors);

      if (LOAD_TYPE_WADO.equals(loadType)) {
        String statisticServicePath = GuiUtils.getUICore().getStatisticServiceUrl();

        if (StringUtil.hasText(statisticServicePath)) {

          Map<String, String> map = new HashMap<>();
          map.put("Content-Type", "application/json"); // NON-NLS
          URLParameters urlParameters = new URLParameters(map, true);

          PerformanceModel model =
              new PerformanceModel(
                  loadType, seriesUID, modality, imageNumber, fileSize, time, rate, downloadErrors);

          try {
            ClosableURLConnection http =
                NetworkUtil.getUrlConnection(statisticServicePath, urlParameters);
            try (Writer writer =
                new OutputStreamWriter(http.getOutputStream(), StandardCharsets.UTF_8)) {
              writer.write(model.toJson().toString());
            }
            if (http.urlConnection() instanceof HttpURLConnection httpURLConnection) {
              NetworkUtil.readResponse(httpURLConnection, urlParameters.headers());
            }
          } catch (Exception e) {
            LOGGER.error("Cannot send log to the statisticService service", e);
          }
        }
      }

      dicomSeries.removeTag(DOWNLOAD_START_TIME);
      dicomSeries.removeTag(DOWNLOAD_TIME);
      dicomSeries.removeTag(DOWNLOAD_ERRORS);

      final SeriesThumbnail thumbnail = (SeriesThumbnail) dicomSeries.getTagValue(TagW.Thumbnail);

      if (thumbnail != null) {
        thumbnail.setProgressBar(null);
        if (thumbnail.getThumbnailPath() == null
            || dicomSeries.getTagValue(TagW.DirectDownloadThumbnail) != null
            || StreamedSeries.hasOwnPicture(dicomSeries)) {
          thumbnail.reBuildThumbnail(MediaSeries.MEDIA_POSITION.MIDDLE);
        } else {
          thumbnail.repaint();
        }
      }

      if (DicomModel.isHiddenModality(dicomSeries)) {
        Set<HiddenSpecialElement> list =
            HiddenSeriesManager.getInstance().series2Elements.get(seriesUID);
        if (list != null) {
          list.stream()
              .filter(Objects::nonNull)
              .forEach(
                  d ->
                      dicomModel.firePropertyChange(
                          new ObservableEvent(
                              ObservableEvent.BasicAction.UPDATE, dicomModel, null, d)));
        }
      }

      Integer splitNb = (Integer) dicomSeries.getTagValue(TagW.SplitSeriesNumber);
      if (splitNb != null && !missing && !hasDownloadFailed() && replacedByOthers()) {
        LOGGER.debug("The series was replaced by the series of its objects");
      } else if (splitNb != null) {
        dicomModel.firePropertyChange(
            new ObservableEvent(ObservableEvent.BasicAction.UPDATE, dicomModel, null, dicomSeries));
      } else if (dicomSeries.size(null) == 0
          && dicomSeries.getTagValue(TagW.DicomSpecialElementList) == null
          && !missing
          && !hasDownloadFailed()) {
        // Remove in case of split Series and all the SopInstanceUIDs already exist
        dicomModel.firePropertyChange(
            new ObservableEvent(ObservableEvent.BasicAction.REMOVE, dicomModel, null, dicomSeries));
      }
    }
  }

  /**
   * A video or an encapsulated document is put in a series of its own: the series the server
   * announced, left empty, goes away.
   */
  private boolean replacedByOthers() {
    return dicomModel.removeReplacedSeries(dicomSeries);
  }

  /** Whether this pass failed on some images; what an earlier pass missed was asked again. */
  private boolean hasMissingImages() {
    if (hasError || downloadManager.getFailures() > 0) {
      return true;
    }
    try {
      get();
      return false;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return false;
    } catch (ExecutionException e) {
      LOGGER.error("Download of the series {}", dicomSeries, e);
      return true;
    }
  }

  /** How many images this pass ended without, at least 1 when their number is unknown. */
  public int getMissingImageCount() {
    return incomplete ? Math.max(1, downloadManager.getFailures()) : 0;
  }

  public boolean hasDownloadFailed() {
    return hasError;
  }

  public boolean isStartDownloading() {
    return startDownloading;
  }

  private String getLoadType() {
    final WadoParameters wado = (WadoParameters) dicomSeries.getTagValue(TagW.WadoParameters);
    if (wado == null || !StringUtil.hasText(wado.getBaseURL())) {
      if (wado != null) {
        return wado.isRequireOnlySOPInstanceUID() ? LOAD_TYPE_DICOMDIR : LOAD_TYPE_URL; // NON-NLS
      }
      return LOAD_TYPE_LOCAL;
    } else {
      return LOAD_TYPE_WADO;
    }
  }

  private int getImageNumber() {
    int val = dicomSeries.size(null);
    Integer splitNb = (Integer) dicomSeries.getTagValue(TagW.SplitSeriesNumber);
    if (splitNb != null) {
      MediaSeriesGroup study = dicomModel.getParent(dicomSeries, DicomModel.study);
      if (study != null) {
        String uid = TagD.getTagValue(dicomSeries, Tag.SeriesInstanceUID, String.class);
        if (uid != null) {
          Collection<MediaSeriesGroup> list = dicomModel.getChildren(study);
          list.remove(dicomSeries);
          for (MediaSeriesGroup s : list) {
            if (s instanceof Series && uid.equals(TagD.getTagValue(s, Tag.SeriesInstanceUID))) {
              val += ((Series<?>) s).size(null);
            }
          }
        }
      }
    }
    return val;
  }

  private long getDownloadTime() {
    Long val = (Long) dicomSeries.getTagValue(DOWNLOAD_START_TIME);
    if (val == null) {
      val = 0L;
    } else {
      val = System.currentTimeMillis() - val;
      dicomSeries.setTag(DOWNLOAD_START_TIME, null);
    }
    Long time = (Long) dicomSeries.getTagValue(DOWNLOAD_TIME);
    if (time == null) {
      time = 0L;
    }
    return val + time;
  }

  private String getDownloadRate(long time) {
    // rate in kB/s or B/ms
    DecimalFormat format =
        new DecimalFormat("#.##", DecimalFormatSymbols.getInstance(Locale.ENGLISH));
    return time <= 0 ? "0" : format.format((double) dicomSeries.getFileSize() / time);
  }

  private static Map<String, String> getHttpTags(WadoParameters wadoParams) {
    boolean hasWadoTags = wadoParams != null && wadoParams.getHttpTaglist() != null;
    boolean hasWadoLogin = wadoParams != null && wadoParams.getWebLogin() != null;
    boolean needsWadoRsAccept = wadoParams != null && wadoParams.isWadoRS();

    if (hasWadoTags || hasWadoLogin || needsWadoRsAccept) {
      HashMap<String, String> map = new HashMap<>();
      if (hasWadoTags) {
        for (HttpTag tag : wadoParams.getHttpTaglist()) {
          map.put(tag.getKey(), tag.getValue());
        }
      }
      if (hasWadoLogin) {
        // Set http login (no protection, only convert in base64)
        map.put("Authorization", "Basic " + wadoParams.getWebLogin()); // NON-NLS
      }
      if (needsWadoRsAccept && !containsKeyIgnoreCase(map, "Accept")) {
        // DICOMweb-compliant servers may return an empty multipart envelope when no Accept
        // header is supplied. Request the standard multipart/related DICOM media type with
        // transfer-syntax=* so any stored transfer syntax is preserved by the server.
        map.put(
            "Accept", // NON-NLS
            MultipartConstants.MULTIPART_RELATED
                + ";type=\""
                + DicomContentType.DICOM
                + "\";transfer-syntax=*");
      }
      return map;
    }
    return null;
  }

  private static boolean containsKeyIgnoreCase(Map<String, String> map, String key) {
    for (String k : map.keySet()) {
      if (k != null && k.equalsIgnoreCase(key)) {
        return true;
      }
    }
    return false;
  }

  public void startDownloadImageReference(final WadoParameters wadoParameters) {
    if (!seriesInstanceList.isEmpty()) {
      // Sort the UIDs for building the thumbnail that is in the middle of the Series
      List<SopInstance> sopList = seriesInstanceList.getSortedList();
      final SopInstance instance = sopList.get(sopList.size() / 2);

      thumbnailManager.createSeriesThumbnail(this, progressBar);
      PREVIEW_LOADER.execute(
          () -> thumbnailManager.loadThumbnail(instance, wadoParameters, authMethod));
    } else if (Boolean.TRUE.equals(dicomSeries.getTagValue(SERIES_BULK_RETRIEVE))) {
      // Series-level bulk retrieve: no instance list yet. Show the progress thumbnail and fetch a
      // preview through the thumbnail services of the archive while the series downloads.
      thumbnailManager.createSeriesThumbnail(this, progressBar);
      PREVIEW_LOADER.execute(
          () -> thumbnailManager.loadSeriesThumbnail(wadoParameters, authMethod));
    }
  }

  /** Shows the series thumbnail and its download progress bar, without fetching a preview. */
  public void createSeriesThumbnail() {
    thumbnailManager.createSeriesThumbnail(this, progressBar);
  }

  public DicomSeries getDicomSeries() {
    return dicomSeries;
  }

  public SeriesInstanceList getSeriesInstanceList() {
    return seriesInstanceList;
  }

  public void setHasError(boolean hasError) {
    this.hasError = hasError;
    if (!hasError) {
      failureReason = null;
    }
  }

  /** Why this pass ended without some images, in the words shown to the user; null if unknown. */
  public String getFailureReason() {
    return failureReason;
  }

  protected void setFailureReason(String failureReason) {
    this.failureReason = failureReason;
  }

  public synchronized DownloadPriority getPriority() {
    return priority;
  }

  public synchronized void setPriority(DownloadPriority priority) {
    this.priority = priority;
  }

  @Override
  public void setPriority() {
    if (continueAfterProbe()) {
      return;
    }
    DownloadPriority p = getPriority();
    if (p != null && StateValue.PENDING.equals(getState())) {
      boolean change = DownloadManager.removeSeriesInQueue(this);
      if (change) {
        // Set the priority to the current loadingSeries and stop a task.
        p.setPriority(DownloadPriority.COUNTER.getAndDecrement());
        DownloadManager.offerSeriesInQueue(this);
        synchronized (DownloadManager.getTasks()) {
          for (LoadSeries s : DownloadManager.getTasks()) {
            if (s != this && StateValue.STARTED.equals(s.getState())) {
              cancelAndReplace(s, true);
              break;
            }
          }
        }
      }
    }
  }

  /**
   * Builds the task continuing the download of {@code this} series. Overridden when the series is
   * retrieved with another protocol than DICOMweb.
   */
  protected LoadSeries createResumeTask() {
    return new LoadSeries(
        dicomSeries,
        dicomModel,
        authMethod,
        progressBar,
        concurrentDownloads,
        writeInCache,
        startDownloading);
  }

  public LoadSeries cancelAndReplace(LoadSeries s, boolean restartAllDownload) {
    return cancelAndReplace(s, restartAllDownload, true);
  }

  /**
   * Replaces a transfer by a fresh one for the same series.
   *
   * @param keepOpening whether the new transfer keeps the opening rule of its load; false for a
   *     series a view already shows, so that its images open or hang nothing
   */
  public LoadSeries cancelAndReplace(
      LoadSeries s, boolean restartAllDownload, boolean keepOpening) {
    // Its failures are the business of the new one
    s.incomplete = false;
    s.hasError = false;
    LoadSeries taskResume = s.createResumeTask();
    if (!s.isDone() || s.isStopped()) {
      // Canceling an ended task ends it again, which would detach the new one from the series
      s.cancel();
    }
    taskResume.setPriority(s.getPriority());
    if (keepOpening) {
      taskResume.setPOpeningStrategy(s.getOpeningStrategy());
    }
    Thumbnail thumbnail = (Thumbnail) s.getDicomSeries().getTagValue(TagW.Thumbnail);
    if (thumbnail != null) {
      ThumbnailManager.removeThumbnailMouseAndKeyAdapter(thumbnail);
      thumbnailManager.addListenerToThumbnail(thumbnail, taskResume);
    }

    if (restartAllDownload) {
      DownloadManager.addLoadSeries(taskResume, dicomModel, true);
    } else {
      taskResume.execute();
    }
    DownloadManager.removeLoadSeries(s, dicomModel);

    return taskResume;
  }

  public int getConcurrentDownloads() {
    return concurrentDownloads;
  }

  public DicomModel getDicomModel() {
    return dicomModel;
  }

  /** Tells whether the instance is already loaded, in this series or in one of its split series. */
  public static boolean isSOPInstanceUIDExist(
      DicomModel dicomModel, MediaSeriesGroup study, Series<?> series, String sopUID) {
    TagW sopTag = TagD.getUID(Level.INSTANCE);
    if (series.hasMediaContains(sopTag, sopUID)) {
      return true;
    }
    String seriesUID = TagD.getTagValue(series, Tag.SeriesInstanceUID, String.class);
    if (study != null && seriesUID != null) {
      return dicomModel.getChildren(study).stream()
          .filter(group -> series != group && group instanceof Series<?>)
          .filter(group -> seriesUID.equals(TagD.getTagValue(group, Tag.SeriesInstanceUID)))
          .anyMatch(group -> ((Series<?>) group).hasMediaContains(sopTag, sopUID));
    }
    return false;
  }
}
