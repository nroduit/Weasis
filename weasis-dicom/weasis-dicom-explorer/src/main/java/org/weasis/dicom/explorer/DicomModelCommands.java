/*
 * Copyright (c) 2026 Weasis Team and other contributors.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse
 * Public License 2.0 which is available at https://www.eclipse.org/legal/epl-2.0, or the Apache
 * License, Version 2.0 which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 OR Apache-2.0
 */
package org.weasis.dicom.explorer;

import jakarta.json.JsonArrayBuilder;
import jakarta.json.JsonObject;
import jakarta.json.JsonObjectBuilder;
import java.beans.PropertyChangeListener;
import java.io.IOException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.temporal.TemporalAccessor;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.swing.SwingUtilities;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.ElementDictionary;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.VR;
import org.dcm4che3.net.Status;
import org.dcm4che3.net.service.QueryRetrieveLevel;
import org.dcm4che3.util.TagUtils;
import org.weasis.core.api.command.AbstractVerb;
import org.weasis.core.api.command.Capability;
import org.weasis.core.api.command.CommandContext;
import org.weasis.core.api.command.CommandError;
import org.weasis.core.api.command.CommandFailure;
import org.weasis.core.api.command.CommandPolicy;
import org.weasis.core.api.command.ImageIndex;
import org.weasis.core.api.command.InputPath;
import org.weasis.core.api.command.ListOptions;
import org.weasis.core.api.command.Needs;
import org.weasis.core.api.command.OutputPath;
import org.weasis.core.api.command.PaneIndex;
import org.weasis.core.api.command.Produces;
import org.weasis.core.api.command.RemoteUrl;
import org.weasis.core.api.command.Renamed;
import org.weasis.core.api.command.ResultSchema;
import org.weasis.core.api.command.Returns;
import org.weasis.core.api.command.Since;
import org.weasis.core.api.command.ViewId;
import org.weasis.core.api.explorer.ObservableEvent;
import org.weasis.core.api.gui.util.AppProperties;
import org.weasis.core.api.gui.util.ExternalOpen;
import org.weasis.core.api.gui.util.GuiExecutor;
import org.weasis.core.api.gui.util.GuiUtils;
import org.weasis.core.api.media.data.AnonymizationAction;
import org.weasis.core.api.media.data.IdentityMask;
import org.weasis.core.api.media.data.ImageElement;
import org.weasis.core.api.media.data.MaskingModelRegistry;
import org.weasis.core.api.media.data.MediaElement;
import org.weasis.core.api.media.data.MediaSeries;
import org.weasis.core.api.media.data.MediaSeriesGroup;
import org.weasis.core.api.media.data.MediaSeriesGroupNode;
import org.weasis.core.api.media.data.TagCategory;
import org.weasis.core.api.media.data.TagReadable;
import org.weasis.core.api.media.data.TagW;
import org.weasis.core.api.provenance.Provenance;
import org.weasis.core.api.util.JsonUtil;
import org.weasis.core.api.util.ResourceUtil;
import org.weasis.core.ui.docking.ws.WorkspaceManager;
import org.weasis.core.ui.docking.ws.WorkspaceView;
import org.weasis.core.ui.editor.PromptPolicy;
import org.weasis.core.ui.editor.SeriesViewer;
import org.weasis.core.ui.editor.SeriesViewerFactory;
import org.weasis.core.ui.editor.ViewerOpenOptions;
import org.weasis.core.ui.editor.ViewerPlacement;
import org.weasis.core.ui.editor.ViewerPluginBuilder;
import org.weasis.core.ui.editor.image.ImageViewerPlugin;
import org.weasis.core.ui.editor.image.ViewCanvas;
import org.weasis.core.ui.editor.image.ViewDisplayState;
import org.weasis.core.util.FileUtil;
import org.weasis.core.util.StringUtil;
import org.weasis.dicom.codec.DcmMediaReader;
import org.weasis.dicom.codec.DicomMediaIO;
import org.weasis.dicom.codec.DicomSeries;
import org.weasis.dicom.codec.DicomSpecialElement;
import org.weasis.dicom.codec.ObjectDescriptor;
import org.weasis.dicom.codec.ObjectKind;
import org.weasis.dicom.codec.TagD;
import org.weasis.dicom.codec.TransferSyntax;
import org.weasis.dicom.codec.VolumetricPrSpecialElement;
import org.weasis.dicom.codec.utils.DicomResource;
import org.weasis.dicom.explorer.exp.CommandExport;
import org.weasis.dicom.explorer.exp.LocalExport;
import org.weasis.dicom.explorer.exp.NewObjectsSend;
import org.weasis.dicom.explorer.exp.StoreResult;
import org.weasis.dicom.explorer.hp.PriorLookup;
import org.weasis.dicom.explorer.items.DownloadSummary;
import org.weasis.dicom.explorer.items.Interest;
import org.weasis.dicom.explorer.items.InterestSource;
import org.weasis.dicom.explorer.items.ItemActions;
import org.weasis.dicom.explorer.items.ObjectItem;
import org.weasis.dicom.explorer.items.SeriesItem;
import org.weasis.dicom.explorer.items.StudyContents;
import org.weasis.dicom.explorer.main.InterestOpener;
import org.weasis.dicom.explorer.pref.node.AbstractDicomNode;
import org.weasis.dicom.explorer.pref.node.DefaultDicomNode;
import org.weasis.dicom.explorer.pref.node.DicomEcho;
import org.weasis.dicom.explorer.pref.node.DicomWebNode;
import org.weasis.dicom.explorer.pref.node.StorageNodes;
import org.weasis.dicom.explorer.rs.RsQueryParams;
import org.weasis.dicom.explorer.wado.DownloadManager;
import org.weasis.dicom.explorer.wado.DownloadStrategy;
import org.weasis.dicom.explorer.wado.LoadRemoteDicomManifest;
import org.weasis.dicom.explorer.wado.LoadSeries;
import org.weasis.dicom.explorer.wado.SelectiveDownload;
import org.weasis.dicom.explorer.wado.StreamedSeries;
import org.weasis.dicom.op.CFind;
import org.weasis.dicom.op.CGet;
import org.weasis.dicom.op.CStore;
import org.weasis.dicom.param.AdvancedParams;
import org.weasis.dicom.param.DicomNode;
import org.weasis.dicom.param.DicomParam;
import org.weasis.dicom.param.DicomProgress;
import org.weasis.dicom.param.DicomState;
import org.weasis.dicom.ref.AnatomicBuilder;
import org.weasis.dicom.ref.AnatomicRegion;
import org.weasis.dicom.ref.AnatomyJson;
import org.weasis.dicom.ref.AnatomySelector;
import org.weasis.dicom.ref.BodyPart;
import org.weasis.launcher.SourceTexts;
import picocli.CommandLine.ArgGroup;
import picocli.CommandLine.Command;
import picocli.CommandLine.ITypeConverter;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;
import picocli.CommandLine.ParentCommand;
import picocli.CommandLine.TypeConversionException;

/** Command namespace {@code dicom}: loading and closing DICOM studies in the explorer. */
@Command(
    name = "dicom",
    description =
        "The DICOM explorer: loading, listing, opening and closing studies, and reading attributes.",
    subcommands = {
      DicomModelCommands.Load.class,
      DicomModelCommands.LoadDicomWeb.class,
      DicomModelCommands.Unload.class,
      DicomModelCommands.Export.class,
      DicomModelCommands.Send.class,
      DicomModelCommands.Retrieve.class,
      DicomModelCommands.Priors.class,
      DicomModelCommands.ListStudies.class,
      DicomModelCommands.Open.class,
      DicomModelCommands.Info.class,
      DicomModelCommands.TagValue.class,
      DicomCompareVerbs.Compare.class,
      DicomCompareVerbs.Variation.class,
      DicomCompareVerbs.CompareStudies.class,
      DicomCompareVerbs.CheckPatient.class,
      DicomModelCommands.ListObjects.class,
      DicomModelCommands.ListInterest.class,
      DicomModelCommands.Download.class,
      DicomModelCommands.EchoNode.class
    })
final class DicomModelCommands {

  final DicomModel model;

  DicomModelCommands(DicomModel model) {
    this.model = Objects.requireNonNull(model);
  }

  abstract static class Verb extends AbstractVerb {
    @ParentCommand DicomModelCommands parent;
  }

  /** How far a load verb waits before it answers. */
  enum WaitLevel {
    /** Answer as soon as the sources are queued. */
    NONE,
    /** Answer when one series is fully loaded: work can start on it while the rest arrives. */
    FIRST_SERIES,
    /** Answer when every queued source and every download it started is done. */
    ALL;

    boolean isWaiting() {
      return this != NONE;
    }

    static class Converter implements ITypeConverter<WaitLevel> {
      @Override
      public WaitLevel convert(String value) {
        try {
          return WaitLevel.valueOf(value.trim().toUpperCase(Locale.ROOT).replace('-', '_'));
        } catch (IllegalArgumentException e) {
          throw new TypeConversionException(
              "expected none, first-series or all but got '" + value + "'");
        }
      }
    }

    @Override
    public String toString() {
      return name().toLowerCase(Locale.ROOT).replace('_', '-');
    }
  }

  /** The options every load verb shares: how long to wait, and for what. */
  static class WaitOptions {
    @Option(
        names = "--wait",
        paramLabel = "<wait-level>",
        arity = "0..1",
        defaultValue = "none",
        fallbackValue = "all",
        converter = WaitLevel.Converter.class,
        description =
            "Answer when the loading reaches this point: none, first-series or all "
                + "(default: ${DEFAULT-VALUE}, or all when the option carries no value).")
    @Since("5.0")
    WaitLevel level;

    @Option(
        names = "--timeout",
        paramLabel = "<seconds>",
        defaultValue = "600",
        description = "Give up waiting after this long (default: ${DEFAULT-VALUE}).")
    @Since("5.0")
    long timeout;

    boolean isWaiting() {
      return level.isWaiting();
    }
  }

  /** The option of the load verbs that says which series are downloaded by themselves. */
  static class StrategyOption {
    @Option(
        names = "--download",
        paramLabel = "<download-strategy>",
        converter = StrategyConverter.class,
        description =
            "Series downloaded without being asked for: all, protocol-then-rest (the series the "
                + "hanging protocol shows, then the others), protocol (only those; the others "
                + "when they are opened or by 'dicom:download') or none (default: the setting "
                + "of the user, else what the manifest names).")
    @Since("5.0")
    DownloadStrategy strategy;
  }

  static class StrategyConverter implements ITypeConverter<DownloadStrategy> {
    @Override
    public DownloadStrategy convert(String value) {
      return DownloadStrategy.parse(value)
          .orElseThrow(
              () ->
                  new TypeConversionException(
                      "expected all, protocol-then-rest, protocol or none but got '"
                          + value
                          + "'"));
    }
  }

  /**
   * Describes what a load verb queued and, when asked, waits for it. A series is counted as loaded
   * when its download ends or, read locally, when the model adds it; a local source is done when
   * its task ends. What cannot be read is a problem of the answer, which then does not say loaded,
   * unless the first series was all that was asked and it came.
   */
  static String loadReport(DicomModel model, List<DicomModel.QueuedLoad> queued, WaitOptions wait) {
    JsonArrayBuilder sources = JsonUtil.createArrayBuilder();
    for (DicomModel.QueuedLoad load : queued) {
      sources.add(
          JsonUtil.createObjectBuilder()
              .add("kind", load.kind()) // NON-NLS
              .add("source", load.source())); // NON-NLS
    }
    JsonObjectBuilder json =
        JsonUtil.createObjectBuilder()
            .add("queued", sources) // NON-NLS
            .add("wait", wait.level.toString()); // NON-NLS
    if (!wait.isWaiting() || queued.isEmpty()) {
      refuseManifests(queued);
      return json.add("loaded", wait.isWaiting()).build().toString(); // NON-NLS
    }
    if (SwingUtilities.isEventDispatchThread()) {
      throw new IllegalStateException("--wait cannot be used from the event dispatch thread");
    }
    return awaitLoading(model, queued, wait, json);
  }

  private static String awaitLoading(
      DicomModel model,
      List<DicomModel.QueuedLoad> queued,
      WaitOptions wait,
      JsonObjectBuilder json) {
    List<String> series = new CopyOnWriteArrayList<>();
    Map<String, Integer> missing = Collections.synchronizedMap(new LinkedHashMap<>());
    PropertyChangeListener listener =
        event -> {
          if (!(event instanceof ObservableEvent observable)) {
            return;
          }
          String uid = null;
          if (observable.getActionCommand() == ObservableEvent.BasicAction.LOADING_STOP
              && observable.getNewValue() instanceof LoadSeries load
              && !load.isCancelled()
              // the probe of a series brought one instance, not the series
              && !load.isProbe()) {
            uid = seriesUid(load.getDicomSeries());
            // each pass on a series tells what it missed: the last one counts
            if (uid != null && load.getMissingImageCount() > 0) {
              missing.put(uid, load.getMissingImageCount());
            } else if (uid != null) {
              missing.remove(uid);
            }
          } else if (observable.getActionCommand() == ObservableEvent.BasicAction.ADD
              && observable.getNewValue() instanceof DicomSeries added) {
            // a series read locally: the model announces it once its thumbnail exists
            uid = seriesUid(added);
          }
          if (uid != null && !series.contains(uid)) {
            series.add(uid);
          }
        };
    model.addPropertyChangeListener(listener);
    long start = System.nanoTime();
    boolean loaded;
    try {
      loaded = await(queued, wait, series);
      if (loaded) {
        // the last events are still to come on the event thread
        GuiExecutor.invokeAndWait(() -> {});
      }
    } finally {
      model.removePropertyChangeListener(listener);
    }
    refuseManifests(queued);
    JsonArrayBuilder loadedSeries = JsonUtil.createArrayBuilder();
    series.forEach(loadedSeries::add);
    List<JsonObject> problems = problems(queued, missing);
    if (!problems.isEmpty() && (wait.level == WaitLevel.ALL || series.isEmpty())) {
      loaded = false;
    }
    long held = SelectiveDownload.heldCount(model);
    if (held > 0) {
      // the series the hanging protocol does not show: listed, downloaded when they are opened
      json.add("notDownloaded", held); // NON-NLS
    }
    return json.add("loaded", loaded) // NON-NLS
        .add("series", loadedSeries) // NON-NLS
        .add("problems", JsonUtil.createArrayBuilder(problems)) // NON-NLS
        .add("elapsedMs", Duration.ofNanos(System.nanoTime() - start).toMillis()) // NON-NLS
        .build()
        .toString();
  }

  /** The problems of the sources and of the downloads; the same one is told once, with a count. */
  private static List<JsonObject> problems(
      List<DicomModel.QueuedLoad> queued, Map<String, Integer> missing) {
    Map<LoadFailure, Integer> counts = new LinkedHashMap<>();
    for (DicomModel.QueuedLoad load : queued) {
      for (LoadFailure failure : load.progress().failures()) {
        counts.merge(
            new LoadFailure(tellableSource(load, failure), failure.reason()), 1, Integer::sum);
      }
    }
    List<JsonObject> problems = new ArrayList<>();
    counts.forEach(
        (failure, count) ->
            problems.add(
                problemJson(
                    "source", // NON-NLS
                    failure.source(),
                    failure.reason().code(),
                    failure.reason().message(),
                    count)));
    missing.forEach(
        (uid, count) ->
            problems.add(
                problemJson(
                    "series", // NON-NLS
                    uid,
                    "images-missing", // NON-NLS
                    "Images of the series could not be downloaded or read",
                    count)));
    return problems;
  }

  /**
   * The file is named only when the caller gave it: the name of one found in a folder may identify
   * a patient, so the folder is named instead.
   */
  private static String tellableSource(DicomModel.QueuedLoad load, LoadFailure failure) {
    boolean given = List.of(load.source().split(", ")).contains(failure.source());
    return given ? failure.source() : load.source();
  }

  private static JsonObject problemJson(
      String key, String value, String code, String message, int count) {
    return JsonUtil.createObjectBuilder()
        .add(key, value)
        .add("code", code) // NON-NLS
        .add("message", message) // NON-NLS
        .add("count", count) // NON-NLS
        .build();
  }

  /**
   * Fails the load when a manifest named an archive, or a DICOMweb service an address, that the
   * policy refuses to this caller. The check runs in the task, so it is known here once the load
   * was waited for.
   */
  private static void refuseManifests(List<DicomModel.QueuedLoad> queued) {
    for (DicomModel.QueuedLoad load : queued) {
      CommandPolicy.Refusal refusal =
          switch (load.task()) {
            case LoadRemoteDicomManifest manifest -> manifest.refusal();
            case RsQueryParams dicomWeb -> dicomWeb.refusal();
            case null, default -> null;
          };
      if (refusal != null) {
        throw new CommandFailure(CommandError.refused(refusal));
      }
    }
  }

  /** Polls until the level is reached or the timeout expires; the caller is never the EDT. */
  private static boolean await(
      List<DicomModel.QueuedLoad> queued, WaitOptions wait, List<String> series) {
    long deadline = System.nanoTime() + Duration.ofSeconds(wait.timeout).toNanos();
    long heldSince = 0;
    while (System.nanoTime() < deadline) {
      boolean queuedDone = queued.stream().allMatch(load -> load.progress().isEnded());
      if (wait.level == WaitLevel.FIRST_SERIES && (!series.isEmpty() || queuedDone)) {
        return true;
      }
      if (wait.level == WaitLevel.ALL && queuedDone && !DownloadManager.hasRunningTasks()) {
        // a task left in the list is a download waiting or stopped: keep waiting for it
        if (DownloadManager.getTasks().isEmpty()) {
          return true;
        }
        // unless all that is left is what the hanging protocol does not show: the load is as far
        // as its strategy takes it, once the hanging had the time to ask for its series
        if (SelectiveDownload.onlyHeld(DownloadManager.getTasks())) {
          if (heldSince == 0) {
            heldSince = System.nanoTime();
          } else if (System.nanoTime() - heldSince > HELD_SETTLE.toNanos()) {
            return true;
          }
        } else {
          heldSince = 0;
        }
      } else {
        heldSince = 0;
      }
      try {
        TimeUnit.MILLISECONDS.sleep(POLL_INTERVAL.toMillis());
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new IllegalStateException("Interrupted while waiting for the loading", e);
      }
    }
    return false;
  }

  private static final Duration POLL_INTERVAL = Duration.ofMillis(100);

  /** How long the series held for the protocol must stay the only ones left: the plan is made. */
  private static final Duration HELD_SETTLE = Duration.ofMillis(2500);

  /** UCUM code of the unit every distance of the DICOM standard is expressed in. */
  private static final String MILLIMETER = "mm"; // NON-NLS

  @Command(
      name = "load",
      aliases = "get",
      description =
          "Loads DICOM files from local paths, URLs, manifests, ZIP archives or the portable "
              + "directories, and returns what was queued and how far the loading went.")
  static class Load extends Verb {
    @Option(
        names = "--path",
        paramLabel = "<input-path>",
        description = "A DICOM file, a DICOMDIR or a directory (recursive).")
    @Since("5.0")
    List<InputPath> local = new ArrayList<>();

    @Option(
        names = {"-l", "--local"},
        hidden = true,
        paramLabel = "<input-path>")
    @Renamed("--path")
    void setLegacyLocal(List<InputPath> values) {
      this.local = values;
    }

    @Option(names = "--url", paramLabel = "<remote-url>", description = "A DICOM file URL.")
    @Since("5.0")
    List<RemoteUrl> remote = new ArrayList<>();

    @Option(
        names = {"-r", "--remote"},
        hidden = true,
        paramLabel = "<remote-url>")
    @Renamed("--url")
    void setLegacyRemote(List<RemoteUrl> values) {
      this.remote = values;
    }

    @Option(
        names = "--manifest",
        paramLabel = "<remote-url>",
        description = "An XML manifest (WADO).")
    @Since("5.0")
    List<RemoteUrl> wado = new ArrayList<>();

    @Option(
        names = {"-w", "--wado"},
        hidden = true,
        paramLabel = "<remote-url>")
    @Renamed("--manifest")
    void setLegacyWado(List<RemoteUrl> values) {
      this.wado = values;
    }

    @Option(
        names = "--zip",
        paramLabel = "<remote-url>",
        description = "A ZIP archive of DICOM files.")
    List<RemoteUrl> zip = new ArrayList<>();

    @Option(names = "-z", hidden = true, paramLabel = "<remote-url>")
    @Renamed("--zip")
    void setLegacyZip(List<RemoteUrl> values) {
      this.zip = values;
    }

    @Option(
        names = "--manifest-gzip",
        paramLabel = "<data>",
        description = "An XML manifest encoded as GZIP then Base64.")
    @Since("5.0")
    @Needs(Capability.NETWORK_READ)
    List<String> iwado = new ArrayList<>();

    @Option(
        names = {"-i", "--iwado"},
        hidden = true,
        paramLabel = "<data>")
    @Renamed("--manifest-gzip")
    @Needs(Capability.NETWORK_READ)
    void setLegacyIwado(List<String> values) {
      this.iwado = values;
    }

    @Option(
        names = "--portable",
        description = "The DICOM directories configured next to the executable.")
    @Needs(Capability.FILE_READ)
    boolean portable;

    @Option(names = "-p", hidden = true)
    @Renamed("--portable")
    void setLegacyPortable(boolean value) {
      this.portable = value;
    }

    @Mixin WaitOptions wait;

    @Mixin StrategyOption download;

    @Override
    protected void run() {
      if (local.isEmpty()
          && remote.isEmpty()
          && wado.isEmpty()
          && zip.isEmpty()
          && iwado.isEmpty()
          && !portable) {
        throw invalid("Give at least one source to load");
      }
      if (wait.isWaiting() && wait.timeout <= 0) {
        throw invalid("--timeout must be positive");
      }
      print(
          loadReport(
              parent.model,
              DownloadStrategy.with(
                  download.strategy,
                  () ->
                      parent.model.getCommand(
                          text(local), text(remote), iwado, text(wado), text(zip), portable)),
              wait));
    }

    /** The values as the loading layer takes them, once the types have validated them. */
    private static List<String> text(List<? extends Object> values) {
      return values.stream().map(String::valueOf).toList();
    }
  }

  @Command(
      name = "load-dicomweb",
      aliases = "rs",
      description =
          "Loads DICOM studies through a DICOMweb service (QIDO/WADO-RS) and returns what was "
              + "queued and how far the loading went.")
  static class LoadDicomWeb extends Verb {
    @Option(
        names = "--url",
        paramLabel = "<remote-url>",
        description = "URL of the DICOMweb service.")
    RemoteUrl url;

    @Option(names = "-u", hidden = true, paramLabel = "<remote-url>")
    @Renamed("--url")
    void setLegacyUrl(RemoteUrl value) {
      this.url = value;
    }

    @Option(
        names = "--request",
        paramLabel = "<query>",
        description = "Query parameters of the URL, see weasis-pacs-connector.")
    List<String> requests = new ArrayList<>();

    @Option(names = "-r", hidden = true, paramLabel = "<query>")
    @Renamed("--request")
    void setLegacyRequests(List<String> values) {
      this.requests = values;
    }

    @Option(
        names = {"-H", "--header"},
        paramLabel = "<header>",
        description = "Custom header for every request.")
    List<String> headers = new ArrayList<>();

    @Option(
        names = "--query-header",
        paramLabel = "<header>",
        description = "Custom header for the query requests (QIDO).")
    List<String> queryHeaders = new ArrayList<>();

    @Option(
        names = "--retrieve-header",
        paramLabel = "<header>",
        description = "Custom header for the retrieve requests (WADO).")
    List<String> retrieveHeaders = new ArrayList<>();

    @Option(
        names = "--query-ext",
        paramLabel = "<ext>",
        description = "Additional query URL parameters (QIDO).")
    String queryExt;

    @Option(
        names = "--retrieve-ext",
        paramLabel = "<ext>",
        description = "Additional retrieve URL parameters (WADO).")
    String retrieveExt;

    @Option(
        names = "--accept-ext",
        paramLabel = "<ext>",
        defaultValue = "transfer-syntax=*",
        description =
            "Parameters of the multipart/related Accept header (default: ${DEFAULT-VALUE}).")
    String acceptExt;

    @Option(
        names = "--auth-uid",
        paramLabel = "<auth-uid>",
        description = "UID of the Weasis authentication method.")
    String authUid;

    @Option(
        names = "--oidc-issuer",
        paramLabel = "<issuer>",
        description = "Issuer identifier of the OpenID Connect authentication request.")
    @Since("5.0")
    String oidcIssuer;

    @Option(names = "--oidc-iss", hidden = true, paramLabel = "<issuer>")
    @Renamed("--oidc-issuer")
    void setLegacyIssuer(String value) {
      this.oidcIssuer = value;
    }

    @Option(
        names = "--oidc-user",
        paramLabel = "<login>",
        description = "Login hint of the end user (OpenID Connect).")
    @Since("5.0")
    String oidcLogin;

    @Option(names = "--oidc-login", hidden = true, paramLabel = "<login>")
    @Renamed("--oidc-user")
    void setLegacyLogin(String value) {
      this.oidcLogin = value;
    }

    @Option(
        names = "--show-whole-study",
        description =
            "When downloading a series, list the other series of the study, ready for download.")
    boolean showWholeStudy;

    @Mixin WaitOptions wait;

    @Mixin StrategyOption download;

    @Override
    protected void run() {
      if (url == null) {
        throw invalid("Give --url");
      }
      if (requests.isEmpty()) {
        throw invalid("Give at least one --request");
      }
      Properties props = new Properties();
      props.setProperty(RsQueryParams.P_DICOMWEB_URL, url.toString());
      putIfText(props, RsQueryParams.P_QUERY_EXT, queryExt);
      putIfText(props, RsQueryParams.P_RETRIEVE_EXT, retrieveExt);
      props.setProperty(
          RsQueryParams.P_ACCEPT_EXT,
          StringUtil.hasText(acceptExt) ? acceptExt : "transfer-syntax=*"); // NON-NLS
      if (showWholeStudy) {
        props.setProperty(RsQueryParams.P_SHOW_WHOLE_STUDY, Boolean.TRUE.toString());
      }
      putIfText(props, RsQueryParams.P_AUTH_UID, authUid);
      putIfText(props, RsQueryParams.P_OIDC_ISSUER, oidcIssuer);
      putIfText(props, RsQueryParams.P_OIDC_USER, oidcLogin);

      List<String> query = new ArrayList<>(queryHeaders);
      query.addAll(headers);
      List<String> retrieve = new ArrayList<>(retrieveHeaders);
      retrieve.addAll(headers);
      if (wait.isWaiting() && wait.timeout <= 0) {
        throw invalid("--timeout must be positive");
      }
      print(
          loadReport(
              parent.model,
              DownloadStrategy.with(
                  download.strategy,
                  () -> parent.model.rsCommand(props, requests, query, retrieve)),
              wait));
    }

    private static void putIfText(Properties props, String key, String value) {
      if (StringUtil.hasText(value)) {
        props.setProperty(key, value);
      }
    }
  }

  /** What an export writes. */
  enum ExportFormat {
    DICOM(LocalExport.Format.DICOM),
    ZIP(LocalExport.Format.DICOM_ZIP),
    JPEG(LocalExport.Format.JPEG),
    JXL(LocalExport.Format.JPEG_XL),
    PNG(LocalExport.Format.PNG),
    TIFF(LocalExport.Format.TIFF),
    JP2(LocalExport.Format.JP2);

    final LocalExport.Format format;

    ExportFormat(LocalExport.Format format) {
      this.format = format;
    }

    @Override
    public String toString() {
      return name().toLowerCase(Locale.ROOT);
    }
  }

  @Command(
      name = "export",
      description =
          "Writes loaded studies or series to a folder, as the export page does: the DICOM files"
              + " as they are or transcoded to --syntax, with a DICOMDIR (--dicomdir) or laid out"
              + " for a disc (--cd), packed in a zip file (--format zip), or the images as JPEG,"
              + " JPEG XL, PNG, TIFF or JPEG 2000 files. The files carry the identity of the"
              + " patient: a remote caller needs the dicom.export policy of the instance, and a"
              + " weasis:// link never exports. Returns the count and the size of what was written.")
  @Since("5.0")
  @Needs({Capability.FILE_WRITE, Capability.EXPORT_DICOM})
  static class Export extends Verb implements Returns {
    @Option(names = "--all", description = "Export every loaded study.")
    boolean all;

    @Option(
        names = "--study",
        paramLabel = "<study-uid>",
        description = "Study Instance UID to export; may be repeated.")
    List<StudyUid> studies = new ArrayList<>();

    @Option(
        names = "--series",
        paramLabel = "<series-uid>",
        description = "Series Instance UID, or series id, to export; may be repeated.")
    List<SeriesUid> series = new ArrayList<>();

    @Option(
        names = "--out",
        required = true,
        paramLabel = "<output-path>",
        description = "The folder to write into, or the zip file with --format zip.")
    OutputPath out;

    @Option(
        names = "--format",
        paramLabel = "<export-format>",
        defaultValue = "dicom",
        description =
            "dicom, zip (DICOM files with a DICOMDIR in a zip file), jpeg, jxl, png, tiff or jp2"
                + " (default: ${DEFAULT-VALUE}).")
    ExportFormat format;

    @Option(
        names = "--syntax",
        paramLabel = "<transfer-syntax>",
        description =
            "Transfer syntax of the DICOM files written, by UID or by name such as"
                + " JPEG2000_LOSSLESS (default: the one of each file).")
    String syntax;

    @Option(
        names = "--quality",
        paramLabel = "<n>",
        description = "Quality of a lossy compression, from 1 to 100 (default: 85).")
    Integer quality;

    @Option(
        names = "--force",
        description =
            "With --syntax, transcode the files already compressed too (default: only the"
                + " uncompressed ones).")
    boolean force;

    @Option(
        names = "--dicomdir",
        description =
            "Write a DICOMDIR at the root; the folders are then named by identifiers, not by the"
                + " names of the patient and the study.")
    boolean dicomdir;

    @Option(
        names = "--cd",
        description = "Lay the files out for a disc: a DICOMDIR and a DICOM folder.")
    boolean cd;

    @Option(
        names = "--masking",
        paramLabel = "<masking-profile-id>",
        description =
            "With an image format, identity masking profile applied to the folder names"
                + " (default: none).")
    String masking;

    @Override
    protected void run() throws IOException {
      if (!all && studies.isEmpty() && series.isEmpty()) {
        throw invalid("Give --all or at least one study or series");
      }
      boolean dicom = format == ExportFormat.DICOM || format == ExportFormat.ZIP;
      if (!dicom && (syntax != null || force || dicomdir || cd)) {
        throw invalid("--syntax, --force, --dicomdir and --cd belong to the DICOM formats");
      }
      if (dicom && masking != null) {
        throw invalid("--masking applies to the image formats");
      }
      if (quality != null && (quality < 1 || quality > 100)) {
        throw invalid("--quality is between 1 and 100");
      }
      if (force && syntax == null) {
        throw invalid("--force needs --syntax");
      }
      Properties options = new Properties();
      TransferSyntax ts = TransferSyntax.NONE;
      if (syntax != null) {
        try {
          ts = CommandExport.syntax(syntax);
        } catch (IllegalArgumentException e) {
          throw invalid(e.getMessage());
        }
      }
      options.setProperty(LocalExport.DICOM_TSUID, ts.name());
      options.setProperty(LocalExport.DICOM_ONLY_RAW, Boolean.toString(!force));
      options.setProperty(LocalExport.DICOM_NEW_UID, Boolean.FALSE.toString());
      options.setProperty(LocalExport.INC_DICOMDIR, Boolean.toString(dicomdir || cd));
      options.setProperty(LocalExport.CD_COMPATIBLE, Boolean.toString(cd));
      options.setProperty(LocalExport.KEEP_INFO_DIR, Boolean.TRUE.toString());
      if (quality != null) {
        options.setProperty(LocalExport.IMG_QUALITY, quality.toString());
        options.setProperty(LocalExport.IMG_JXL_QUALITY, quality.toString());
      }
      if (masking != null) {
        if (MaskingModelRegistry.getInstance().profile(masking).isEmpty()) {
          throw invalid("Unknown masking profile: " + masking);
        }
        options.setProperty(LocalExport.IMG_MASKING_PROFILE, masking);
      }
      DicomModel model = parent.model;
      List<MediaSeries<?>> selected =
          GuiExecutor.invokeAndRethrow(() -> selection(model, all, studies, series));
      Path target = out.toAbsolutePath();
      if (format == ExportFormat.ZIP ? Files.isDirectory(target) : Files.isRegularFile(target)) {
        throw invalid(
            format == ExportFormat.ZIP
                ? "--out is a zip file with --format zip, not a folder"
                : "--out is a folder");
      }
      CommandExport.Written written =
          CommandExport.export(model, selected, format.format, target, options);
      CommandContext.current().addFile(written.out());
      JsonObjectBuilder json =
          JsonUtil.createObjectBuilder()
              .add("out", written.out().toString()) // NON-NLS
              .add("format", format.toString()) // NON-NLS
              .add("series", written.series()) // NON-NLS
              .add("files", written.files()) // NON-NLS
              .add("size", written.bytes()); // NON-NLS
      if (dicom) {
        json.add("dicomdir", written.dicomDir() || format == ExportFormat.ZIP); // NON-NLS
        if (ts != TransferSyntax.NONE) {
          json.add("syntax", ts.getTransferSyntaxUID()); // NON-NLS
        }
        JsonArrayBuilder found = JsonUtil.createArrayBuilder();
        written.syntaxes().forEach(found::add);
        if (format == ExportFormat.DICOM) {
          json.add("syntaxes", found); // NON-NLS
          if (ts != TransferSyntax.NONE) {
            // A file kept as it is (already compressed, without --force) or written in another
            // syntax because the codec cannot write its structure
            JsonObjectBuilder other = JsonUtil.createObjectBuilder();
            String asked = ts.getTransferSyntaxUID();
            written.filesBySyntax().entrySet().stream()
                .filter(e -> !e.getKey().equals(asked))
                .forEach(e -> other.add(e.getKey(), e.getValue()));
            json.add("otherSyntaxes", other); // NON-NLS
          }
          json.add("markedLossy", written.markedLossy()); // NON-NLS
        }
        int left = selected.stream().mapToInt(StreamedSeries::instancesOnServer).sum();
        if (left > 0) {
          json.add("skipped", left); // NON-NLS
        }
      }
      JsonObject body = json.build();
      print(
          isJson()
              ? body.toString()
              : written.files() + " files, " + written.bytes() + " bytes in " + written.out());
    }

    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field("out", String.class, "the folder or the zip file written") // NON-NLS
          .field("format", String.class, "the format written") // NON-NLS
          .field("series", int.class, "series exported") // NON-NLS
          .field("files", int.class, "files written under the folder, the DICOMDIR included")
          .field("size", long.class, "their total size in bytes") // NON-NLS
          .field("dicomdir", boolean.class, "whether a DICOMDIR was written") // NON-NLS
          .field("syntax", String.class, "the transfer syntax asked for, by UID") // NON-NLS
          .field(
              "syntaxes",
              "array",
              "the transfer syntaxes of the files written, by UID: the writer keeps a file it"
                  + " cannot transcode as it is") // NON-NLS
          .field(
              "otherSyntaxes",
              "object",
              "with --syntax, the files written in another transfer syntax, by UID: already"
                  + " compressed without --force, or a structure the codec cannot write") // NON-NLS
          .field(
              "markedLossy",
              long.class,
              "the files marked lossy (0028,2110) in a syntax that is not lossy: their pixels"
                  + " changed while converted to RGB") // NON-NLS
          .field(
              "skipped",
              int.class,
              "the instances not written because their pixels are on their server only: the levels"
                  + " of a slide read as it is shown; absent when there is none") // NON-NLS
          .build();
    }
  }

  /** The series named, and those of the studies named; an unknown handle selects nothing. */
  static List<MediaSeries<?>> selection(
      DicomModel model, boolean all, List<StudyUid> studies, List<SeriesUid> series) {
    Set<MediaSeries<?>> selected = new LinkedHashSet<>();
    List<MediaSeriesGroup> studyNodes = new ArrayList<>();
    if (all) {
      for (MediaSeriesGroup patient : StudyContents.patientsOf(model)) {
        studyNodes.addAll(StudyContents.studiesOf(model, patient));
      }
    }
    for (StudyUid uid : studies) {
      studyNodes.add(findStudy(model, uid.value()));
    }
    for (MediaSeriesGroup study : studyNodes) {
      for (MediaSeriesGroup item : model.getChildren(study)) {
        if (item instanceof MediaSeries<?> s) {
          selected.add(s);
        }
      }
    }
    for (SeriesUid uid : series) {
      selected.add(findSeries(model, uid.value()));
    }
    return List.copyOf(selected);
  }

  /** The answer part that names a node. */
  private static JsonObjectBuilder nodeJson(DefaultDicomNode node) {
    return JsonUtil.createObjectBuilder()
        .add("id", String.valueOf(node.getId())) // NON-NLS
        .add("description", String.valueOf(node.getDescription())) // NON-NLS
        .add("aet", node.getAeTitle()) // NON-NLS
        .add("host", String.valueOf(node.getHostname())) // NON-NLS
        .add("port", node.getPort()); // NON-NLS
  }

  private static DefaultDicomNode node(String name) {
    return DicomEcho.findNode(name)
        .orElseThrow(
            () ->
                CommandFailure.unknownHandle(
                    "Unknown node: " + name, "the DICOM node preferences")); // NON-NLS
  }

  private static JsonObjectBuilder storageNodeJson(AbstractDicomNode node) {
    if (node instanceof DefaultDicomNode dicom) {
      return nodeJson(dicom);
    }
    JsonObjectBuilder json =
        JsonUtil.createObjectBuilder()
            .add("id", String.valueOf(node.getId())) // NON-NLS
            .add("description", String.valueOf(node.getDescription())); // NON-NLS
    if (node instanceof DicomWebNode web) {
      json.add("url", String.valueOf(web.getUrl())); // NON-NLS
    }
    return json;
  }

  private static String hostOf(AbstractDicomNode node) {
    return switch (node) {
      case DefaultDicomNode dicom -> dicom.getHostname();
      case DicomWebNode web when web.getUrl() != null -> web.getUrl().getHost();
      default -> null;
    };
  }

  /** Refuses a node whose host the instance does not list for a remote caller. */
  private static void allowed(DefaultDicomNode node, boolean write) {
    allowedHost(node.getHostname(), write);
  }

  private static void allowedHost(String host, boolean write) {
    CommandContext context = CommandContext.current();
    context
        .policy()
        .checkNode(context.origin(), host, write)
        .ifPresent(
            refusal -> {
              throw new CommandFailure(CommandError.refused(refusal));
            });
  }

  private static AdvancedParams association(DefaultDicomNode node, int timeoutSeconds) {
    AdvancedParams params = DicomEcho.associationParams(timeoutSeconds);
    try {
      node.applyTls(params);
    } catch (IOException e) {
      throw new CommandFailure(CommandError.of(CommandError.NOT_APPLICABLE, e.getMessage()));
    }
    return params;
  }

  private static List<Path> filesUnder(Path folder) throws IOException {
    try (Stream<Path> walk = Files.walk(folder)) {
      return walk.filter(Files::isRegularFile).sorted().toList();
    }
  }

  @Command(
      name = "send",
      description =
          "Stores loaded studies or series on a configured storage node (C-STORE, or STOW-RS"
              + " for a DICOMweb node), as the send page does: the files as they are. With"
              + " '--new', stores what was made in the session and no archive has yet: the key"
              + " objects, and one presentation state for each series whose graphics are new, with"
              + " the graphics of all its images; they are not new afterwards. The objects carry the identity of the patient: a remote"
              + " caller needs the network.write policy of the instance, and a weasis:// link"
              + " never sends. Returns how many files were stored and how many the node refused ('complete' tells whether it kept them all); a refused object stays new.")
  @Since("5.0")
  @Needs({Capability.NETWORK_WRITE, Capability.SEND_DICOM})
  static class Send extends Verb implements Returns {
    @Option(names = "--all", description = "Send every loaded study.")
    boolean all;

    @Option(
        names = "--study",
        paramLabel = "<study-uid>",
        description = "Study Instance UID to send; may be repeated.")
    List<StudyUid> studies = new ArrayList<>();

    @Option(
        names = "--series",
        paramLabel = "<series-uid>",
        description = "Series Instance UID, or series id, to send; may be repeated.")
    List<SeriesUid> series = new ArrayList<>();

    @Option(
        names = "--new",
        description =
            "Send the new objects of the patient of the selected viewer, instead of studies or"
                + " series.")
    @Since("5.0")
    boolean newObjects;

    @Option(
        names = "--node",
        paramLabel = "<node>",
        description =
            "The storage node: its id, its description or its AE title, from the DICOM nodes"
                + " (default: the node of weasis.send.default.node).")
    String node;

    @Option(
        names = "--aet",
        paramLabel = "<aet>",
        description =
            "Calling AE title (default: weasis.aet, else the first calling node, else WEASIS_AE).")
    String aet;

    @Option(
        names = "--timeout",
        paramLabel = "<seconds>",
        defaultValue = "10",
        description = "Connect and accept time-out (default: ${DEFAULT-VALUE}).")
    int timeout;

    @Override
    protected void run() throws IOException {
      boolean chosen = all || !studies.isEmpty() || !series.isEmpty();
      if (newObjects == chosen) {
        throw invalid("Give --new, or --all or at least one study or series");
      }
      AbstractDicomNode target = storageNode();
      allowedHost(hostOf(target), true);
      DicomModel model = parent.model;
      String calling = aet == null ? DicomEcho.defaultCallingAet() : aet.trim();
      if (newObjects) {
        sendNew(model, target, calling);
        return;
      }
      List<MediaSeries<?>> selected =
          GuiExecutor.invokeAndRethrow(() -> selection(model, all, studies, series));
      // what the send page stores: the files written as an export would write them
      Path folder =
          FileUtil.createTempDir(
              AppProperties.buildAccessibleTempDirectory("tmp", "send")); // NON-NLS
      try {
        Properties options = new Properties();
        options.setProperty(LocalExport.DICOM_TSUID, TransferSyntax.NONE.name());
        options.setProperty(LocalExport.INC_DICOMDIR, Boolean.FALSE.toString());
        options.setProperty(LocalExport.KEEP_INFO_DIR, Boolean.FALSE.toString());
        CommandExport.Written written =
            CommandExport.export(model, selected, LocalExport.Format.DICOM, folder, options);
        List<String> files = filesUnder(folder).stream().map(Path::toString).toList();
        StoreResult result;
        if (target instanceof DefaultDicomNode dicom) {
          // each response is kept: the state of the association only tells the last one
          DicomProgress progress = new DicomProgress();
          StoreResult.Collector responses = new StoreResult.Collector();
          progress.addProgressListener(responses);
          result =
              responses.result(
                  CStore.process(
                      association(dicom, timeout),
                      new DicomNode(calling),
                      dicom.getDicomNode(),
                      files,
                      progress));
        } else {
          result = NewObjectsSend.store(target, files, new DicomProgress());
        }
        if (!result.anyStored()) {
          throw sendFailure(target, result);
        }
        int refused = result.failed().size();
        int stored = result.stored() == null ? files.size() - refused : result.stored().size();
        answer(target, calling, written.series(), files.size(), stored, written.bytes(), result);
      } finally {
        FileUtil.delete(folder);
      }
    }

    // The node named, else the default destination of a send
    private AbstractDicomNode storageNode() {
      if (node == null) {
        return GuiExecutor.invokeAndRethrow(StorageNodes::defaultNode)
            .orElseThrow(
                () ->
                    invalid(
                        "Give --node: no default destination is set (weasis.send.default.node)"));
      }
      return StorageNodes.find(node)
          .orElseThrow(
              () ->
                  CommandFailure.unknownHandle(
                      "Unknown storage node: " + node, "the DICOM node preferences")); // NON-NLS
    }

    private void sendNew(DicomModel model, AbstractDicomNode target, String calling) {
      MediaSeriesGroup patient = GuiExecutor.invokeAndRethrow(NewObjectsSend::currentPatient);
      if (patient == null) {
        throw new CommandFailure(
            CommandError.of(CommandError.NOT_APPLICABLE, "No patient is open")); // NON-NLS
      }
      NewObjectsSend.Result result =
          NewObjectsSend.send(model, patient, target, new DicomProgress());
      if (result.answer() != null && result.stored() == 0) {
        throw sendFailure(target, result.answer());
      }
      answer(target, calling, 0, result.objects(), result.stored(), 0, result.answer());
    }

    private static CommandFailure sendFailure(AbstractDicomNode target, StoreResult result) {
      return new CommandFailure(
          CommandError.of(
              CommandError.FAILED,
              "Send to " // NON-NLS
                  + target.getDescription()
                  + " failed, no object was stored: " // NON-NLS
                  + result.message()));
    }

    // result: what the node answered, null when there was nothing to send
    private void answer(
        AbstractDicomNode target,
        String calling,
        int seriesCount,
        int files,
        int stored,
        long bytes,
        StoreResult result) {
      boolean complete = stored == files;
      JsonObjectBuilder body =
          JsonUtil.createObjectBuilder()
              .add("node", storageNodeJson(target)) // NON-NLS
              .add("aet", calling) // NON-NLS
              .add("series", seriesCount) // NON-NLS
              .add("files", stored) // NON-NLS
              .add("failed", files - stored) // NON-NLS
              .add("complete", complete) // NON-NLS
              .add("size", bytes); // NON-NLS
      if (!complete && result != null && result.message() != null) {
        body.add("message", result.message()); // NON-NLS
      }
      print(
          isJson()
              ? body.build().toString()
              : stored
                  + " files stored on " // NON-NLS
                  + target.getDescription()
                  + (complete ? "" : ", " + (files - stored) + " refused")); // NON-NLS
    }

    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field(
              "node",
              "object",
              "the node: id, description, and aet, host, port or, for DICOMweb, url") // NON-NLS
          .field("aet", String.class, "the calling AE title used by a C-STORE") // NON-NLS
          .field("series", int.class, "series sent, 0 with --new") // NON-NLS
          .field("files", int.class, "files stored") // NON-NLS
          .field("failed", int.class, "files the node refused; they are still new") // NON-NLS
          .field("complete", boolean.class, "whether the node stored every file sent") // NON-NLS
          .field("message", String.class, "when not complete: what the node answered") // NON-NLS
          .field("size", long.class, "their total size in bytes, 0 with --new") // NON-NLS
          .build();
    }
  }

  @Command(
      name = "retrieve",
      description =
          "Retrieves a study, or one of its series, from a configured DICOM node with a C-GET"
              + " and loads it in the explorer. The node is named as for 'dicom:echo'; a remote"
              + " caller needs the network.read policy of the instance. Returns how many files"
              + " came and whether the archive sent them all ('complete'; what came is loaded"
              + " even so, with the message of the archive), then what the load reports, as"
              + " 'dicom:load' does.")
  @Since("5.0")
  @Needs(Capability.NETWORK_READ)
  static class Retrieve extends Verb {
    @Option(
        names = "--node",
        required = true,
        paramLabel = "<node>",
        description = "The archive: its id, its description or its AE title, from the DICOM nodes.")
    String node;

    @Option(
        names = "--study",
        required = true,
        paramLabel = "<study-uid>",
        description = "Study Instance UID to retrieve.")
    StudyUid study;

    @Option(
        names = "--series",
        paramLabel = "<series-uid>",
        description = "Series Instance UID, to retrieve this series only.")
    SeriesUid series;

    @Option(
        names = "--aet",
        paramLabel = "<aet>",
        description =
            "Calling AE title (default: weasis.aet, else the first calling node, else WEASIS_AE).")
    String aet;

    @Option(
        names = "--connect-timeout",
        paramLabel = "<seconds>",
        defaultValue = "10",
        description = "Connect and accept time-out of the association (default: ${DEFAULT-VALUE}).")
    int connectTimeout;

    @Option(
        names = "--background",
        description =
            "Load the study without opening a viewer nor changing the display: a prior of the "
                + "study being read.")
    @Since("5.0")
    boolean background;

    @Mixin WaitOptions wait;

    /**
     * Storage SOP classes of the objects to retrieve, so the association offers them with every
     * transfer syntax instead of the static list: the instances of the series tell them, or the SOP
     * Classes in Study attribute, which an archive is not required to return.
     *
     * @return the SOP class UIDs, empty when the archive does not tell them
     */
    private Set<String> storedSopClasses(
        AdvancedParams params, DicomNode calling, DicomNode called) {
      List<DicomParam> query = new ArrayList<>();
      query.add(new DicomParam(Tag.StudyInstanceUID, study.value()));
      int tag;
      QueryRetrieveLevel level;
      if (series == null) {
        level = QueryRetrieveLevel.STUDY;
        tag = Tag.SOPClassesInStudy;
      } else {
        level = QueryRetrieveLevel.IMAGE;
        tag = Tag.SOPClassUID;
        query.add(new DicomParam(Tag.SeriesInstanceUID, series.value()));
        query.add(CFind.SOPInstanceUID);
      }
      query.add(new DicomParam(tag));
      DicomState state =
          CFind.process(params, calling, called, 0, level, query.toArray(new DicomParam[0]));
      Set<String> classes = new LinkedHashSet<>();
      List<Attributes> responses = state.getDicomRSP();
      if (responses != null) {
        for (Attributes response : responses) {
          String[] values = response.getStrings(tag);
          if (values != null) {
            Stream.of(values).filter(StringUtil::hasText).map(String::trim).forEach(classes::add);
          }
        }
      }
      return classes;
    }

    @Override
    protected void run() throws IOException {
      DefaultDicomNode target = node(node);
      allowed(target, false);
      String calling = aet == null ? DicomEcho.defaultCallingAet() : aet.trim();
      AdvancedParams params = association(target, connectTimeout);
      Path folder =
          FileUtil.createTempDir(
              AppProperties.buildAccessibleTempDirectory("tmp", "qr")); // NON-NLS
      List<DicomParam> keys = new ArrayList<>();
      keys.add(new DicomParam(Tag.QueryRetrieveLevel, series == null ? "STUDY" : "SERIES"));
      keys.add(new DicomParam(Tag.StudyInstanceUID, study.value()));
      if (series != null) {
        keys.add(new DicomParam(Tag.SeriesInstanceUID, series.value()));
      }
      URL sopClasses = null;
      var resource = ResourceUtil.getResource(DicomResource.CGET_SOP_UID);
      if (resource.canRead()) {
        sopClasses = resource.toURI().toURL();
      }
      DicomState state =
          CGet.process(
              params,
              new DicomNode(calling),
              target.getDicomNode(),
              new DicomProgress(),
              folder,
              sopClasses,
              storedSopClasses(params, new DicomNode(calling), target.getDicomNode()),
              keys.toArray(new DicomParam[0]));
      List<Path> files = filesUnder(folder);
      boolean complete = state.getStatus() == Status.Success;
      String message = state.getMessage() == null ? state.getErrorMessage() : state.getMessage();
      if (files.isEmpty()) {
        FileUtil.delete(folder);
        throw new CommandFailure(
            CommandError.of(
                CommandError.FAILED,
                "Retrieve from "
                    + target.getAeTitle()
                    + " failed: "
                    + (complete ? "no object came" : message)));
      }
      org.weasis.dicom.explorer.hp.StateCommands.retrievedFrom(
          study.value(), target.getId(), target.getDescription(), target.getAeTitle());
      String report =
          loadReport(
              parent.model,
              background
                  ? parent.model.loadQuietly(folder)
                  : parent.model.getCommand(
                      List.of(folder.toString()),
                      List.of(),
                      List.of(),
                      List.of(),
                      List.of(),
                      false),
              wait);
      JsonObjectBuilder json =
          JsonUtil.createObjectBuilder()
              .add("node", nodeJson(target)) // NON-NLS
              .add("callingAet", calling) // NON-NLS
              .add("files", files.size()) // NON-NLS
              .add("complete", complete); // NON-NLS
      if (!complete) {
        // some objects did not come: what came is loaded, and the caller is told
        json.add("message", String.valueOf(message)); // NON-NLS
      }
      JsonUtil.readObject(report).forEach(json::add);
      print(json.build().toString());
    }
  }

  @Command(
      name = "priors",
      description =
          "Lists the older studies of the patient of a loaded study, as the archive the study "
              + "came from tells them: the DICOM node it was retrieved from (C-FIND at the study "
              + "level, by Patient ID) or its DICOMweb service (QIDO-RS). Only the studies that "
              + "share a modality with the loaded one, unless --all. 'wanted' marks the ones a "
              + "prior image set of the hanging protocol of the study takes when no loaded study "
              + "fills it; they are loaded by themselves under the setting weasis.hp.priors="
              + "ARCHIVE, else with 'dicom:retrieve --background' or 'dicom:load-dicomweb'. A "
              + "remote caller needs the network.read policy of the instance. The identity of "
              + "the patient is not returned and the descriptions follow the masking policy.")
  @Since("5.0")
  @Needs(Capability.NETWORK_READ)
  static class Priors extends Verb implements Returns {
    @Option(
        names = "--study",
        required = true,
        paramLabel = "<study-uid>",
        description = "Study Instance UID of the loaded study.")
    StudyUid study;

    @Option(
        names = "--node",
        paramLabel = "<node>",
        description =
            "The DICOM node to ask: its id, its description or its AE title (default: the "
                + "archive the study was loaded from).")
    String node;

    @Option(names = "--all", description = "Also the studies that share no modality.")
    boolean all;

    @Override
    protected void run() throws IOException {
      MediaSeriesGroup group = findStudy(parent.model, study.value());
      PriorLookup.Source source = null;
      if (node != null) {
        DefaultDicomNode target = node(node);
        allowed(target, false);
        source = new PriorLookup.NodeSource(node, target);
      } else {
        source = PriorLookup.sourceOf(parent.model, group).orElse(null);
        if (source instanceof PriorLookup.NodeSource found) {
          allowed(found.node(), false);
        } else if (source instanceof PriorLookup.WebSource(DicomWebOrigin origin)) {
          CommandContext context = CommandContext.current();
          context
              .policy()
              .checkLocation(context.origin(), origin.baseUrl(), false)
              .ifPresent(
                  refusal -> {
                    throw new CommandFailure(CommandError.refused(refusal));
                  });
        } else {
          throw new CommandFailure(
              CommandError.of(
                  CommandError.NOT_APPLICABLE,
                  "The study was not loaded from an archive: name a DICOM node with --node"));
        }
      }
      PriorLookup.Report report;
      try {
        report = PriorLookup.list(parent.model, group, source, all);
      } catch (IOException e) {
        throw new CommandFailure(
            CommandError.of(
                CommandError.FAILED, "The archive could not be asked: " + e.getMessage()));
      }
      print(IdentityMask.callForCommand(() -> priorsJson(report)));
    }

    private static String priorsJson(PriorLookup.Report report) {
      JsonArrayBuilder priors = JsonUtil.createArrayBuilder();
      int rank = 0;
      for (PriorLookup.Listed listed : report.priors()) {
        PriorLookup.Found found = listed.study();
        JsonObjectBuilder json =
            JsonUtil.createObjectBuilder()
                .add("studyInstanceUID", found.uid()) // NON-NLS
                .add("rank", ++rank); // NON-NLS
        // as 'dicom:list' tells a study: the dates follow the masking policy of the caller
        TagW date = TagD.get(Tag.StudyDate);
        TagW time = TagD.get(Tag.StudyTime);
        if (found.date() != null) {
          put(
              json,
              "studyDate", // NON-NLS
              machineValue(date, IdentityMask.maskValue(date, found.date().toLocalDate())));
          put(
              json,
              "studyTime", // NON-NLS
              machineValue(time, IdentityMask.maskValue(time, found.date().toLocalTime())));
        }
        put(
            json,
            "studyDescription", // NON-NLS
            IdentityMask.maskText(TagD.get(Tag.StudyDescription), found.description()));
        if (!found.modalities().isEmpty()) {
          json.add("modalities", String.join("\\", found.modalities())); // NON-NLS
        }
        if (found.series() > 0) {
          json.add("series", found.series()); // NON-NLS
        }
        if (found.instances() > 0) {
          json.add("instances", found.instances()); // NON-NLS
        }
        priors.add(
            json.add("loaded", listed.loaded()) // NON-NLS
                .add("wanted", listed.wanted())); // NON-NLS
      }
      JsonObjectBuilder json =
          JsonUtil.createObjectBuilder()
              .add(
                  "source", // NON-NLS
                  JsonUtil.createObjectBuilder()
                      .add("kind", report.source().kind()) // NON-NLS
                      .add("name", report.source().name())); // NON-NLS
      if (report.protocol() != null) {
        json.add("protocol", report.protocol()); // NON-NLS
      }
      return json.add("priors", priors).build().toString(); // NON-NLS
    }

    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field("source", "object", "the archive asked: kind (node, dicomweb), name") // NON-NLS
          .field(
              "protocol", // NON-NLS
              String.class,
              "the hanging protocol the study opens with, absent when none applies")
          .field(
              "priors", // NON-NLS
              "array",
              "the older studies, most recent first: studyInstanceUID, rank, studyDate, "
                  + "studyTime, studyDescription, modalities, series, instances (what the archive "
                  + "returns of them), loaded, wanted")
          .build();
    }
  }

  @Command(
      name = "unload",
      aliases = "close",
      description =
          "Takes patients, studies or series out of the explorer and returns what was unloaded. "
              + "Every handle is resolved first: an unknown one unloads nothing. A patient is "
              + "named by the identifier 'dicom:list' returned, which is the masked one under a "
              + "masking policy.")
  static class Unload extends Verb {
    @Option(names = "--all", description = "Unload every patient.")
    boolean all;

    @Option(names = "-a", hidden = true)
    @Renamed("--all")
    void setLegacyAll(boolean value) {
      this.all = value;
    }

    @Option(
        names = "--patient",
        paramLabel = "<patient-handle>",
        description = "Patient identifier to unload, as 'dicom:list' returns it.")
    List<PatientHandle> patients = new ArrayList<>();

    @Option(names = "-p", hidden = true, paramLabel = "<patient-handle>")
    @Renamed("--patient")
    void setLegacyPatients(List<PatientHandle> values) {
      this.patients = values;
    }

    @Option(
        names = "--study",
        paramLabel = "<study-uid>",
        description = "Study Instance UID to unload.")
    List<StudyUid> studies = new ArrayList<>();

    @Option(names = "-y", hidden = true, paramLabel = "<study-uid>")
    @Renamed("--study")
    void setLegacyStudies(List<StudyUid> values) {
      this.studies = values;
    }

    @Option(
        names = "--series",
        paramLabel = "<series-uid>",
        description = "Series Instance UID, or series id, to unload.")
    List<SeriesUid> series = new ArrayList<>();

    @Option(names = "-s", hidden = true, paramLabel = "<series-uid>")
    @Renamed("--series")
    void setLegacySeries(List<SeriesUid> values) {
      this.series = values;
    }

    @Override
    protected void run() {
      if (!all && patients.isEmpty() && studies.isEmpty() && series.isEmpty()) {
        throw invalid("Give --all or at least one patient, study or series");
      }
      print(
          GuiExecutor.invokeAndRethrow(
              () -> IdentityMask.callForCommand(() -> unloadAndReport(parent.model))));
    }

    private String unloadAndReport(DicomModel model) {
      List<String> unknown = new ArrayList<>();
      List<MediaSeriesGroup> patientNodes =
          all
              ? List.copyOf(model.getChildren(MediaSeriesGroupNode.rootNode))
              : patientNodes(model, unknown);
      List<MediaSeriesGroup> studyNodes = new ArrayList<>();
      List<MediaSeriesGroup> seriesNodes = new ArrayList<>();
      if (!all) {
        for (StudyUid uid : studies) {
          MediaSeriesGroup node = model.getStudyNode(uid.value());
          if (node == null) {
            unknown.add(uid.value());
          } else {
            studyNodes.add(node);
          }
        }
        for (SeriesUid uid : series) {
          MediaSeriesGroup node = seriesNode(model, uid.value());
          if (node == null) {
            unknown.add(uid.value());
          } else {
            seriesNodes.add(node);
          }
        }
      }
      if (!unknown.isEmpty()) {
        throw CommandFailure.unknownHandle(
            "Nothing unloaded, unknown handles: " + unknown, "dicom:list"); // NON-NLS
      }
      model.firePropertyChange(
          new ObservableEvent(ObservableEvent.BasicAction.SELECT, model, null, model));

      JsonArrayBuilder closedPatients = JsonUtil.createArrayBuilder();
      for (MediaSeriesGroup node : patientNodes) {
        String id = text(node, Tag.PatientID);
        model.removePatient(node);
        if (id != null) {
          closedPatients.add(id);
        }
      }
      JsonArrayBuilder closedStudies = JsonUtil.createArrayBuilder();
      for (MediaSeriesGroup node : studyNodes) {
        closedStudies.add(TagD.getTagValue(node, Tag.StudyInstanceUID, String.class));
        model.removeStudy(node);
      }
      // The Series Instance UID, not the node id: a split node is '#k.<uid>', and unloading that id
      // would leave the other splits of the same acquisition open
      Set<String> seriesUids =
          seriesNodes.stream()
              .map(DicomModelCommands::seriesUid)
              .collect(Collectors.toCollection(LinkedHashSet::new));
      JsonArrayBuilder closedSeries = JsonUtil.createArrayBuilder();
      for (String uid : seriesUids) {
        closedSeries.add(uid);
        // removes the split series of the same acquisition together with the series itself
        model.removeSeriesByUid(uid);
      }
      return JsonUtil.createObjectBuilder()
          .add("patients", closedPatients) // NON-NLS
          .add("studies", closedStudies) // NON-NLS
          .add("series", closedSeries) // NON-NLS
          .build()
          .toString();
    }

    /**
     * The patients matching the given identifiers, real or masked; the rest stays in {@code
     * unknown}.
     */
    private List<MediaSeriesGroup> patientNodes(DicomModel model, List<String> unknown) {
      List<MediaSeriesGroup> nodes = new ArrayList<>();
      List<String> remaining =
          new ArrayList<>(patients.stream().map(PatientHandle::value).toList());
      for (MediaSeriesGroup patient : model.getChildren(MediaSeriesGroupNode.rootNode)) {
        String real = TagD.getTagValue(patient, Tag.PatientID, String.class);
        String handle = text(patient, Tag.PatientID);
        if (remaining.removeIf(id -> id.equals(real) || id.equals(handle))) {
          nodes.add(patient);
        }
      }
      unknown.addAll(remaining);
      return nodes;
    }

    /** The series node of a Series Instance UID or of a series id, or null. */
    private static MediaSeriesGroup seriesNode(DicomModel model, String uid) {
      MediaSeriesGroup node = model.getSeriesNode(uid);
      if (node != null) {
        return node;
      }
      for (MediaSeriesGroup patient : model.getChildren(MediaSeriesGroupNode.rootNode)) {
        for (MediaSeriesGroup study : model.getChildren(patient)) {
          for (MediaSeriesGroup series : model.getChildren(study)) {
            if (uid.equals(seriesUid(series))) {
              return series;
            }
          }
        }
      }
      return null;
    }
  }

  // ------------------------------------------------------------------------------------------
  // Agent verbs: list, select, info, tag
  // ------------------------------------------------------------------------------------------

  /**
   * Identity attributes the masking table does not classify yet; refused remotely as a second
   * barrier until they are added to the table (see the de-identification spec).
   */
  static final Set<String> UNCLASSIFIED_IDENTITY_KEYWORDS =
      Set.of(
          "OtherPatientIDs", // NON-NLS
          "OtherPatientNames", // NON-NLS
          "OtherPatientIDsSequence", // NON-NLS
          "PatientAddress", // NON-NLS
          "PatientTelephoneNumbers", // NON-NLS
          "PatientTelecomInformation", // NON-NLS
          "PatientMotherBirthName", // NON-NLS
          "PatientBirthName", // NON-NLS
          "PatientComments", // NON-NLS
          "AdditionalPatientHistory", // NON-NLS
          "ResponsiblePerson", // NON-NLS
          "ResponsibleOrganization", // NON-NLS
          "IssuerOfPatientID", // NON-NLS
          "MedicalRecordLocator", // NON-NLS
          "MilitaryRank", // NON-NLS
          "Occupation", // NON-NLS
          "EthnicGroup", // NON-NLS
          "OperatorsName", // NON-NLS
          "PhysiciansOfRecord", // NON-NLS
          "NameOfPhysiciansReadingStudy", // NON-NLS
          "RequestingPhysician", // NON-NLS
          "ReferringPhysicianName", // NON-NLS
          "PerformingPhysicianName", // NON-NLS
          "InstitutionName", // NON-NLS
          "InstitutionAddress", // NON-NLS
          "InstitutionalDepartmentName", // NON-NLS
          "StationName", // NON-NLS
          "ImageComments"); // NON-NLS

  /**
   * The anatomic region of a series: the one its first image resolved when it was read (Anatomic
   * Region Sequence, else Body Part Examined), or the one read from its header now.
   */
  static AnatomicRegion regionOf(MediaSeriesGroup series) {
    if (!(series instanceof MediaSeries<?> ms)
        || !(ms.getMedia(MediaSeries.MEDIA_POSITION.FIRST, null, null)
            instanceof MediaElement first)) {
      return null;
    }
    AnatomicRegion region =
        first.getTagValue(TagW.AnatomicRegion) instanceof AnatomicRegion r ? r : null;
    if (region == null) {
      Attributes dcm =
          first.getMediaReader() instanceof DcmMediaReader reader ? reader.getDicomObject() : null;
      region = dcm == null ? null : AnatomicRegion.read(dcm);
    }
    return normalized(region, text(series, Tag.BodyPartExamined));
  }

  /**
   * The region as a Table L-1 body part when its code names one: a retired SNOMED-RT identifier
   * (SRT, SNM3) or a SNOMED CT code of the table, else the Body Part Examined term; a raw code of
   * another scheme stays as read. Only a body part carries the groups the filters match on.
   */
  static AnatomicRegion normalized(AnatomicRegion region, String bodyPartExamined) {
    if (region != null && region.getRegion() instanceof BodyPart) {
      return region;
    }
    BodyPart part = null;
    if (region != null && region.getRegion() != null) {
      String code = region.getRegion().getCodeValue();
      part = AnatomicBuilder.getBodyPartFromRetiredSrtCode(code);
      // a term the tables do not know (a local Body Part Examined) is a region without a code
      if (part == null && code != null) {
        part = AnatomicBuilder.getBodyPartFromCode(code);
      }
    }
    if (part == null && bodyPartExamined != null && !bodyPartExamined.isBlank()) {
      part = AnatomicBuilder.getBodyPartFromLegacyCode(bodyPartExamined.trim());
    }
    if (part == null) {
      return region;
    }
    return region == null
        ? new AnatomicRegion(part)
        : new AnatomicRegion(region.getCategory(), part, region.getModifiers());
  }

  /**
   * The anatomy of a series in the notation of the CLI: scheme, code, meaning, groups, laterality.
   */
  static JsonObject anatomyJson(MediaSeriesGroup series) {
    AnatomicRegion region = regionOf(series);
    if (region == null || region.getRegion() == null) {
      return null;
    }
    String laterality =
        ((MediaSeries<?>) series).getMedia(MediaSeries.MEDIA_POSITION.FIRST, null, null)
                instanceof MediaElement first
            ? text(first, Tag.ImageLaterality)
            : null;
    if (laterality == null || laterality.isBlank()) {
      laterality = text(series, Tag.Laterality);
    }
    return AnatomyJson.toJson(
        region, laterality == null || laterality.isBlank() ? null : laterality);
  }

  /** The selector of an anatomy notation, or the usage error that names the three forms. */
  static AnatomySelector anatomySelector(String notation) {
    return AnatomySelector.parse(notation)
        .orElseThrow(
            () ->
                new IllegalArgumentException(
                    "Unknown anatomy '"
                        + notation
                        + "': a region group (CHEST), a coded value (SCT:816094009) or a Body Part"
                        + " Examined term (THORAX)"));
  }

  /**
   * Masked value of a tag as a caller reads it: dates and times in ISO 8601, the other attributes
   * as the DICOM value itself, so nothing depends on the language of the interface.
   */
  static String text(TagReadable taggable, int tagId) {
    TagW tag = TagD.get(tagId);
    return machineValue(tag, IdentityMask.maskValue(tag, taggable.getTagValue(tag)));
  }

  /** Masked value in its DICOM form, or {@code null} when absent or emptied by the policy. */
  static String machineValue(TagW tag, Object masked) {
    return switch (masked) {
      case null -> null;
      case TemporalAccessor temporal -> temporal.toString();
      case String value -> StringUtil.hasText(value) ? value : null;
      case String[] values -> values.length == 0 ? null : String.join("\\", values);
      default -> {
        String text =
            tag == TagW.UnknownTag
                ? String.valueOf(masked)
                : tag.getFormattedTagValue(masked, null);
        yield StringUtil.hasText(text) ? text : null;
      }
    };
  }

  static void put(JsonObjectBuilder json, String key, String value) {
    if (value != null) {
      json.add(key, value);
    }
  }

  static void put(JsonObjectBuilder json, String key, Number value) {
    switch (value) {
      case null -> {
        // an absent attribute has no entry
      }
      case Integer i -> json.add(key, i.intValue());
      case Long l -> json.add(key, l.longValue());
      case Short s -> json.add(key, s.intValue());
      default -> {
        if (Double.isFinite(value.doubleValue())) {
          json.add(key, value.doubleValue());
        }
      }
    }
  }

  /** A measured attribute as {@code {value, unit}}, the unit being a UCUM code. */
  static void put(JsonObjectBuilder json, String key, Number value, String unit) {
    if (value != null && Double.isFinite(value.doubleValue())) {
      json.add(
          key,
          JsonUtil.createObjectBuilder()
              .add("value", value.doubleValue()) // NON-NLS
              .add("unit", unit)); // NON-NLS
    }
  }

  static String seriesUid(MediaSeriesGroup series) {
    return TagD.getTagValue(series, Tag.SeriesInstanceUID, String.class);
  }

  /** The object of that SOP Instance UID among the loaded studies. */
  static ObjectItem findObject(DicomModel model, String sopInstanceUID) {
    return StudyContents.findObject(model, sopInstanceUID)
        .orElseThrow(
            () ->
                CommandFailure.unknownHandle(
                    "Unknown object: " + sopInstanceUID, "dicom:objects")); // NON-NLS
  }

  /** The study of that Study Instance UID among the loaded patients. */
  static MediaSeriesGroup findStudy(DicomModel model, String studyUID) {
    MediaSeriesGroup study = model.getStudyNode(studyUID);
    if (study == null) {
      throw CommandFailure.unknownHandle("Unknown study: " + studyUID, "dicom:list"); // NON-NLS
    }
    return study;
  }

  /** The series whose subseries id or Series Instance UID is {@code uid}. */
  static MediaSeries<? extends MediaElement> findSeries(DicomModel model, String uid) {
    return model
        .findSeries(uid)
        .orElseThrow(
            () -> CommandFailure.unknownHandle("Unknown series: " + uid, "dicom:list")); // NON-NLS
  }

  @SuppressWarnings("unchecked")
  static ImageViewerPlugin<ImageElement> viewerOf(String viewId) {
    WorkspaceManager manager = GuiUtils.getUICore().getWorkspaceManager();
    if (manager == null) {
      throw new IllegalStateException("No workspace available");
    }
    return manager
        .findView(viewId)
        .filter(ImageViewerPlugin.class::isInstance)
        .map(v -> (ImageViewerPlugin<ImageElement>) v)
        .orElseThrow(
            () ->
                CommandFailure.unknownHandle(
                    "Unknown image viewer id: " + viewId, "workspace:list")); // NON-NLS
  }

  /** Exclusive series selector: a UID from 'dicom:list' or the selected pane of a viewer. */
  static class SeriesTarget {
    @Option(
        names = "--series",
        paramLabel = "<series-uid>",
        description = "Series Instance UID (or series id) from 'dicom:list'.")
    SeriesUid seriesUid;

    @Option(
        names = "--view",
        paramLabel = "<view-id>",
        description = "View id from 'workspace:list'; its selected pane gives the series.")
    ViewId viewId;

    MediaSeries<? extends MediaElement> resolve(DicomModel model) {
      if (seriesUid != null) {
        return findSeries(model, seriesUid.value());
      }
      ImageViewerPlugin<ImageElement> viewer = viewerOf(viewId.value());
      MediaSeries<? extends MediaElement> series =
          viewer.getSelectedViewCanvas() == null
              ? null
              : viewer.getSelectedViewCanvas().getSeries();
      if (series == null) {
        throw new IllegalStateException("No series displayed in the selected pane of " + viewId);
      }
      return series;
    }
  }

  @Command(
      name = "list",
      description =
          "Patients, studies and series loaded in the explorer, as JSON, in the order the explorer "
              + "shows them. Identifiers follow the identity policy; UIDs are the handles for the "
              + "other verbs.")
  @Since("5.0")
  @Produces({PatientHandle.class, StudyUid.class, SeriesUid.class})
  static class ListStudies extends Verb implements Returns {
    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field("patients", "array", "the loaded patients") // NON-NLS
          .field(
              "patients[].patientID",
              PatientHandle.class,
              "the patient handle, masked for a remote caller") // NON-NLS
          .field("patients[].patientName", String.class, "Patient's Name, masked") // NON-NLS
          .field(
              "patients[].patientBirthDate",
              String.class,
              "Patient's Birth Date, ISO 8601, masked") // NON-NLS
          .field("patients[].patientSex", String.class, "Patient's Sex") // NON-NLS
          .field("patients[].studies", "array", "the studies of the patient") // NON-NLS
          .field(
              "patients[].studies[].studyInstanceUID",
              StudyUid.class,
              "the study handle") // NON-NLS
          .field("patients[].studies[].studyDate", String.class, "Study Date, ISO 8601") // NON-NLS
          .field("patients[].studies[].studyTime", String.class, "Study Time, ISO 8601") // NON-NLS
          .field(
              "patients[].studies[].studyDescription", String.class, "Study Description") // NON-NLS
          .field(
              "patients[].studies[].accessionNumber",
              String.class,
              "Accession Number, masked") // NON-NLS
          .field("patients[].studies[].studyID", String.class, "Study ID, masked") // NON-NLS
          .field("patients[].studies[].series", "array", "the series of the study") // NON-NLS
          .field(
              "patients[].studies[].series[].id",
              SeriesUid.class,
              "the series handle; the UID, or the UID with a suffix for a split series") // NON-NLS
          .field(
              "patients[].studies[].series[].seriesInstanceUID",
              SeriesUid.class,
              "Series Instance UID") // NON-NLS
          .field(
              "patients[].studies[].series[].seriesNumber", int.class, "Series Number") // NON-NLS
          .field("patients[].studies[].series[].modality", String.class, "Modality") // NON-NLS
          .field(
              "patients[].studies[].series[].seriesDescription",
              String.class,
              "Series Description") // NON-NLS
          .field("patients[].studies[].series[].imageCount", int.class, "images loaded") // NON-NLS
          .field(
              "patients[].studies[].series[].downloadState",
              String.class,
              "complete, pending (not started or stopped), downloading or incomplete (ended "
                  + "without some images)") // NON-NLS
          .field(
              "patients[].studies[].series[].downloadReason",
              String.class,
              "why the download ended without some images, when the transfer told it") // NON-NLS
          .field(
              "patients[].studies[].series[].provenance",
              "object",
              "where the series comes from, when it was derived") // NON-NLS
          .field("total", int.class, "patients before the window") // NON-NLS
          .field("truncated", boolean.class, "true when the window cut the list") // NON-NLS
          .field("next", int.class, "offset of the next window, when truncated") // NON-NLS
          .build();
    }

    @Mixin ListOptions bounds;

    @Option(
        names = "--anatomy",
        paramLabel = "<anatomy>",
        description =
            "Keep the series of this anatomy: a region group (CHEST, HEAD, SPINE...), a coded value"
                + " (SCT:816094009) or a Body Part Examined term (THORAX); a study or a patient"
                + " without such a series is left out.")
    @Since("5.0")
    String anatomy;

    @Override
    protected void run() {
      AnatomySelector selector = anatomy == null ? null : anatomySelector(anatomy);
      print(
          GuiExecutor.invokeAndRethrow(
              () -> IdentityMask.callForCommand(() -> listJson(parent.model, bounds, selector))));
    }

    /**
     * The order of the explorer, not the order of arrival: the same data gives the same list
     * whatever the path it was loaded by, so an index in the answer means something.
     */
    private static List<MediaSeriesGroup> inOrder(
        Collection<MediaSeriesGroup> nodes, Comparator<Object> order) {
      return nodes.stream().sorted(order).toList();
    }

    private static String listJson(DicomModel model, ListOptions bounds, AnatomySelector anatomy) {
      List<JsonObject> patients = new ArrayList<>();
      for (MediaSeriesGroup pt :
          inOrder(
              model.getChildren(MediaSeriesGroupNode.rootNode), DicomSorter.PATIENT_COMPARATOR)) {
        JsonObjectBuilder patient = JsonUtil.createObjectBuilder();
        put(patient, "patientID", text(pt, Tag.PatientID)); // NON-NLS
        put(patient, "patientName", text(pt, Tag.PatientName)); // NON-NLS
        put(patient, "patientBirthDate", text(pt, Tag.PatientBirthDate)); // NON-NLS
        put(patient, "patientSex", text(pt, Tag.PatientSex)); // NON-NLS
        JsonArrayBuilder studies = JsonUtil.createArrayBuilder();
        int studyCount = 0;
        for (MediaSeriesGroup st : inOrder(model.getChildren(pt), DicomSorter.STUDY_COMPARATOR)) {
          JsonObjectBuilder study = JsonUtil.createObjectBuilder();
          put(
              study,
              "studyInstanceUID", // NON-NLS
              TagD.getTagValue(st, Tag.StudyInstanceUID, String.class));
          put(study, "studyDate", text(st, Tag.StudyDate)); // NON-NLS
          put(study, "studyTime", text(st, Tag.StudyTime)); // NON-NLS
          put(study, "studyDescription", text(st, Tag.StudyDescription)); // NON-NLS
          put(study, "accessionNumber", text(st, Tag.AccessionNumber)); // NON-NLS
          put(study, "studyID", text(st, Tag.StudyID)); // NON-NLS
          JsonArrayBuilder series = JsonUtil.createArrayBuilder();
          int kept = 0;
          for (MediaSeriesGroup se :
              inOrder(model.getChildren(st), DicomSorter.SERIES_COMPARATOR)) {
            if (anatomy != null) {
              AnatomicRegion region = regionOf(se);
              if (region == null || !anatomy.matches(region)) {
                continue;
              }
            }
            kept++;
            JsonObjectBuilder s = JsonUtil.createObjectBuilder();
            put(s, "id", String.valueOf(se.getTagValue(TagW.SubseriesInstanceUID))); // NON-NLS
            put(s, "seriesInstanceUID", seriesUid(se)); // NON-NLS
            put(
                s,
                "seriesNumber",
                TagD.getTagValue(se, Tag.SeriesNumber, Integer.class)); // NON-NLS
            put(s, "modality", text(se, Tag.Modality)); // NON-NLS
            put(s, "seriesDescription", text(se, Tag.SeriesDescription)); // NON-NLS
            if (se instanceof MediaSeries<?> ms) {
              s.add("imageCount", ms.size(null)); // NON-NLS
            }
            if (se.getTagValue(TagW.Provenance) instanceof Provenance provenance) {
              s.add("provenance", provenance.toJsonBuilder()); // NON-NLS
            }
            if (se instanceof DicomSeries ds) {
              s.add("downloadState", SeriesItem.downloadStateOf(ds).getId()); // NON-NLS
              if (ds.getSeriesLoader() instanceof LoadSeries loader
                  && loader.isIncomplete()
                  && StringUtil.hasText(loader.getFailureReason())) {
                s.add("downloadReason", loader.getFailureReason()); // NON-NLS
              }
            }
            series.add(s);
          }
          if (anatomy != null && kept == 0) {
            continue;
          }
          study.add("series", series); // NON-NLS
          studies.add(study);
          studyCount++;
        }
        if (anatomy != null && studyCount == 0) {
          continue;
        }
        patient.add("studies", studies); // NON-NLS
        patients.add(patient.build());
      }
      return JsonUtil.window(
              JsonUtil.createObjectBuilder(), "patients", patients, bounds) // NON-NLS
          .build()
          .toString();
    }
  }

  /** Exclusive destination of a series: an open viewer, a viewer type, or the default viewer. */
  static class Destination {
    @Option(
        names = "--view",
        paramLabel = "<view-id>",
        description = "View id from 'workspace:list' that receives the series.")
    ViewId viewId;

    @Option(
        names = "--viewer-type",
        paramLabel = "<viewer-type>",
        description =
            "Opens a new view of this type, by id from 'dicom:info' (e.g. 'mpr'), or by the name "
                + "the interface shows.")
    @Since("5.0")
    String viewerName;
  }

  @Command(
      name = "open",
      description =
          "Opens a series: in the view given by --view, and in its pane given by --pane, in a new "
              + "view of the type given by --viewer-type, or in the default viewer of its type. "
              + "Returns the view id and what "
              + "the viewer decided while opening (e.g. 'rectified', 'warnings'); the client "
              + "option -y answers its questions instead of showing them.")
  @Since("5.0")
  @Produces({ViewId.class})
  static class Open extends Verb implements Returns {
    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field("target", "object", "the view and pane the command resolved") // NON-NLS
          .field("target.view", ViewId.class, "the view") // NON-NLS
          .field("target.pane", PaneIndex.class, "the pane in its grid") // NON-NLS
          .field("target.viewerType", String.class, "the viewer type id") // NON-NLS
          .field("target.series", SeriesUid.class, "the series the pane shows") // NON-NLS
          .field("target.image", ImageIndex.class, "the image shown, from 1") // NON-NLS
          .field("target.imageCount", int.class, "images of the series") // NON-NLS
          .field(
              "ready",
              boolean.class,
              "true once the view finished building its content, with --wait") // NON-NLS
          .field("warnings", "array", "what the view decided while opening, with -y") // NON-NLS
          .field(
              "external", // NON-NLS
              String.class,
              "for a document handed to an application of the system: 'opened', or 'refused' when"
                  + " weasis.external.open keeps it inside")
          .build();
    }

    private static final Duration READY_TIMEOUT = Duration.ofMinutes(10);

    @Option(
        names = "--series",
        paramLabel = "<series-uid>",
        description = "Series Instance UID (or series id) from 'dicom:list'.")
    SeriesUid seriesUid;

    @Option(
        names = "--object",
        paramLabel = "<sop-uid>",
        description =
            "SOP Instance UID of a key object selection, a presentation state, a segmentation or "
                + "an RT object from 'dicom:objects': opens what it refers to (the key images, "
                + "the referenced series with that presentation state, the referenced series "
                + "with its tool). One of --series and --object.")
    @Since("5.0")
    String objectUid;

    @ArgGroup(exclusive = true)
    Destination destination = new Destination();

    @Option(
        names = "--pane",
        paramLabel = "<pane-index>",
        description =
            "Pane of --view that receives the series, from 1 (default: the selected one).")
    @Since("5.0")
    PaneIndex pane;

    @Option(
        names = "--interest",
        description =
            "Show the images of interest only (referenced by a KO, an annotated PR or a SEG, or "
                + "drawn on); the whole series when it has none.")
    @Since("5.0")
    boolean interestOnly;

    @Option(
        names = "--wait",
        paramLabel = "<wait-level>",
        arity = "0..1",
        defaultValue = "none",
        fallbackValue = "all",
        converter = WaitLevel.Converter.class,
        description =
            "Answer once the viewer has finished building its content, e.g. the MPR volume: none "
                + "or all, since a viewer builds in one step (default: ${DEFAULT-VALUE}, or all "
                + "when the option carries no value).")
    WaitLevel wait;

    @Override
    protected void run() {
      if ((seriesUid == null) == (objectUid == null)) {
        throw invalid("give --series or --object, not both");
      }
      if (objectUid != null && (destination.viewId != null || destination.viewerName != null)) {
        throw invalid("--object opens in the default viewer: no --view or --viewer-type");
      }
      if (pane != null && destination.viewId == null) {
        throw invalid("--pane names a pane of --view, so give --view too");
      }
      PromptPolicy policy =
          CommandContext.current().assumeYes() ? PromptPolicy.ACCEPT : PromptPolicy.ASK;
      ExternalOpen.Counts before = ExternalOpen.counts();
      String view = GuiExecutor.invokeAndRethrow(() -> open(policy));
      ExternalOpen.Counts after = ExternalOpen.counts();
      SeriesViewer<?> viewer = view == null ? null : seriesViewer(view);
      boolean waited = wait.isWaiting() && viewer != null;
      if (waited) {
        awaitReady(viewer);
      }
      if (isJson()) {
        JsonObjectBuilder json =
            JsonUtil.createObjectBuilder()
                .add("target", GuiExecutor.invokeAndRethrow(() -> targetJson(view, viewer)));
        // a document without a viewer of its own goes to an application of the system, or stays
        if (after.refused() > before.refused()) {
          json.add("external", "refused"); // NON-NLS
        } else if (after.opened() > before.opened()) {
          json.add("external", "opened"); // NON-NLS
        }
        if (viewer != null) {
          Map<String, Object> report = new TreeMap<>(viewer.openReport());
          if (waited) {
            json.add("ready", true); // NON-NLS
          }
          report.forEach((key, value) -> putValue(json, key, value));
        }
        print(json.build().toString());
      }
    }

    /** Where the series landed: the pane that shows it, or the view alone for a viewer of text. */
    private JsonObject targetJson(String view, SeriesViewer<?> viewer) {
      if (viewer instanceof ImageViewerPlugin<?> container) {
        ViewCanvas<?> canvas = paneShowingSeries(container);
        if (canvas != null) {
          return ViewDisplayState.target(container, canvas).build();
        }
      }
      JsonObjectBuilder json = JsonUtil.createObjectBuilder();
      put(json, "view", view); // NON-NLS
      String type = viewer == null ? null : ViewDisplayState.viewerTypeId(viewer);
      put(json, "viewerType", type); // NON-NLS
      json.add("series", seriesUid.value()); // NON-NLS
      return json.build();
    }

    /** The named pane, else the first one showing the series, since opening moves the selection. */
    private ViewCanvas<?> paneShowingSeries(ImageViewerPlugin<?> container) {
      List<? extends ViewCanvas<?>> panes = container.getImagePanels();
      if (pane != null) {
        return pane.value() > panes.size() ? null : panes.get(pane.toOffset());
      }
      for (ViewCanvas<?> canvas : panes) {
        MediaSeries<?> series = canvas.getSeries();
        if (series != null && seriesUid.value().equals(seriesUid(series))) {
          return canvas;
        }
      }
      return container.getSelectedViewCanvas();
    }

    /** The pane of that index in the viewer, or an error naming how many it has. */
    private static ViewCanvas<ImageElement> paneOf(
        ImageViewerPlugin<ImageElement> viewer, PaneIndex index) {
      List<ViewCanvas<ImageElement>> panes = viewer.getImagePanels();
      if (index.value() > panes.size()) {
        throw new IllegalArgumentException(
            "Pane index out of range: " + index + " (" + panes.size() + " panes)");
      }
      return panes.get(index.toOffset());
    }

    /** Opens the series on the EDT and returns the id of the view showing it, or null. */
    private String open(PromptPolicy policy) {
      if (objectUid != null) {
        return openObject();
      }
      String viewId = openSeries(policy);
      if (interestOnly && findSeries(parent.model, seriesUid.value()) instanceof DicomSeries ds) {
        InterestOpener.applyWhenReady(ds);
      }
      return viewId;
    }

    /** Opens what the object refers to and names the view of the referenced series shown. */
    private String openObject() {
      ObjectItem item = findObject(parent.model, objectUid);
      Set<String> before = viewIds();
      DicomSeries shown = ItemActions.open(item, parent.model);
      if (shown == null) {
        throw new IllegalStateException(
            "No referenced series of the object is loaded: " + objectUid); // NON-NLS
      }
      seriesUid = SeriesUid.parse(seriesUid(shown));
      if (item.element() instanceof VolumetricPrSpecialElement) {
        // the series may be open in a 2D viewer too
        Optional<String> volume =
            ItemActions.volumeViewOf(shown).map(WorkspaceView::viewId).filter(before::contains);
        if (volume.isPresent()) {
          return volume.get();
        }
      }
      return viewShowing(shown, before);
    }

    @SuppressWarnings("unchecked")
    private String openSeries(PromptPolicy policy) {
      MediaSeries<? extends MediaElement> series = findSeries(parent.model, seriesUid.value());
      if (destination.viewId != null) {
        ImageViewerPlugin<ImageElement> viewer = viewerOf(destination.viewId.value());
        if (pane == null) {
          viewer.addSeries((MediaSeries<ImageElement>) series);
        } else {
          // addSeries fills the selected pane; a named pane is set directly
          viewer.setSeriesToView(paneOf(viewer, pane), (MediaSeries<ImageElement>) series);
        }
        return destination.viewId.value();
      }
      Set<String> before = viewIds();
      if (destination.viewerName == null) {
        ViewerPluginBuilder.openInDefaultViewer(
            series, parent.model, ViewerOpenOptions.defaults().withPromptPolicy(policy));
      } else {
        SeriesViewerFactory factory = viewerFactory(destination.viewerName, series);
        ViewerOpenOptions options =
            ViewerOpenOptions.builder()
                .placement(ViewerPlacement.newTab())
                .promptPolicy(policy)
                .build();
        new ViewerPluginBuilder(factory, List.of(series), parent.model, options).open();
      }
      return viewShowing(series, before);
    }

    /**
     * Blocks until the viewer content is built; a failed build is the verb error. The build
     * completes on the EDT, so waiting there would deadlock; a launch-argument call has no other
     * timeout, so the wait is bounded.
     */
    private static void awaitReady(SeriesViewer<?> viewer) {
      if (SwingUtilities.isEventDispatchThread()) {
        throw new IllegalStateException("--wait cannot be used from the event dispatch thread");
      }
      try {
        viewer.whenReady().get(READY_TIMEOUT.toSeconds(), TimeUnit.SECONDS);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new IllegalStateException("Interrupted while waiting for the viewer", e);
      } catch (TimeoutException e) {
        throw new IllegalStateException(
            "The viewer is still building its content after " + READY_TIMEOUT.toSeconds() + " s");
      } catch (ExecutionException | CancellationException e) {
        Throwable cause = e.getCause() == null ? e : e.getCause();
        throw new IllegalStateException(
            "The viewer could not build its content: " + cause.getMessage(), cause);
      }
    }

    private static void putValue(JsonObjectBuilder json, String key, Object value) {
      switch (value) {
        case Boolean b -> json.add(key, b);
        case Number n -> put(json, key, n);
        case String s -> json.add(key, s);
        case Collection<?> items -> {
          JsonArrayBuilder array = JsonUtil.createArrayBuilder();
          items.forEach(item -> array.add(String.valueOf(item)));
          json.add(key, array);
        }
        case null, default -> {
          // unsupported value types are left out of the report
        }
      }
    }

    private static SeriesViewer<?> seriesViewer(String viewId) {
      WorkspaceManager manager = GuiUtils.getUICore().getWorkspaceManager();
      if (manager == null) {
        return null;
      }
      return manager
          .findView(viewId)
          .map(WorkspaceView::component)
          .filter(SeriesViewer.class::isInstance)
          .map(c -> (SeriesViewer<?>) c)
          .orElse(null);
    }

    private static Set<String> viewIds() {
      WorkspaceManager manager = GuiUtils.getUICore().getWorkspaceManager();
      if (manager == null) {
        return Set.of();
      }
      return manager.getViews().stream().map(WorkspaceView::viewId).collect(Collectors.toSet());
    }

    /** The view created by the open, else the first open view that displays the series. */
    private static String viewShowing(
        MediaSeries<? extends MediaElement> series, Set<String> before) {
      WorkspaceManager manager = GuiUtils.getUICore().getWorkspaceManager();
      if (manager == null) {
        return null;
      }
      List<WorkspaceView> views = manager.getViews();
      return views.stream()
          .map(WorkspaceView::viewId)
          .filter(id -> !before.contains(id))
          .findFirst()
          .or(
              () ->
                  views.stream()
                      .filter(
                          v ->
                              v.component() instanceof SeriesViewer<?> viewer
                                  && viewer.getOpenSeries().contains(series))
                      .map(WorkspaceView::viewId)
                      .findFirst())
          .orElse(null);
    }
  }

  /** The viewer types able to display the series, best (lowest level) first. */
  private static Stream<String> names(SeriesViewerFactory factory) {
    return Stream.of(factory.getUIName(), SourceTexts.of(factory.getUIName()))
        .map(name -> name.toLowerCase(Locale.ROOT));
  }

  static List<SeriesViewerFactory> viewersFor(MediaSeries<? extends MediaElement> series) {
    return GuiUtils.getUICore().getSeriesViewerFactories().stream()
        .filter(f -> f.canReadMimeType(series.getMimeType()) && f.canReadSeries(series))
        .sorted(Comparator.comparingInt(SeriesViewerFactory::getLevel))
        .toList();
  }

  /**
   * The viewer asked for: its stable type id first, as {@code dicom:info} returns it, else the name
   * it shows or its English name, exactly or as a unique containment.
   */
  static SeriesViewerFactory viewerFactory(
      String name, MediaSeries<? extends MediaElement> series) {
    List<SeriesViewerFactory> candidates = viewersFor(series);
    String needle = name.strip().toLowerCase(Locale.ROOT);
    Optional<SeriesViewerFactory> byId =
        candidates.stream().filter(f -> needle.equals(f.getViewerTypeId())).findFirst();
    if (byId.isPresent()) {
      return byId.get();
    }
    List<SeriesViewerFactory> exact =
        candidates.stream().filter(f -> names(f).anyMatch(needle::equals)).toList();
    if (exact.size() == 1) {
      return exact.getFirst();
    }
    List<SeriesViewerFactory> partial =
        candidates.stream().filter(f -> names(f).anyMatch(n -> n.contains(needle))).toList();
    if (partial.size() == 1) {
      return partial.getFirst();
    }
    String types =
        candidates.stream()
            .map(SeriesViewerFactory::getViewerTypeId)
            .filter(Objects::nonNull)
            .distinct()
            .collect(Collectors.joining(", "));
    throw new IllegalArgumentException(
        (partial.isEmpty() ? "No viewer named '" : "Ambiguous viewer name '")
            + name
            + "' for this series. Viewer types: "
            + types);
  }

  @Command(
      name = "echo",
      description =
          "C-ECHO to a configured DICOM node or printer, with the TLS of its document: the "
              + "readiness probe of an archive before a query, a retrieve or a send. The answer "
              + "gives the round trip; a failure names what failed (an untrusted or expired "
              + "certificate, no protocol in common, a closed port) instead of a generic "
              + "connection error.")
  @Since("5.0")
  @Needs(Capability.NETWORK_READ)
  static class EchoNode extends Verb {
    @Option(
        names = "--node",
        required = true,
        paramLabel = "<node>",
        description = "The node: its id, its description or its AE title, from the DICOM nodes.")
    String node;

    @Option(
        names = "--aet",
        paramLabel = "<aet>",
        description =
            "Calling AE title (default: weasis.aet, else the first calling node, else WEASIS_AE).")
    String aet;

    @Option(
        names = "--timeout",
        paramLabel = "<seconds>",
        defaultValue = "10",
        description = "Connect and accept time-out (default: ${DEFAULT-VALUE}).")
    int timeout;

    @Override
    protected void run() {
      DefaultDicomNode target = node(node);
      allowed(target, false);
      DicomEcho.Result result;
      try {
        result = DicomEcho.echo(target, aet, timeout);
      } catch (IOException e) {
        throw new CommandFailure(CommandError.of(CommandError.NOT_APPLICABLE, e.getMessage()));
      }
      JsonObjectBuilder json =
          JsonUtil.createObjectBuilder()
              .add("node", nodeJson(target).add("tls", target.getTls().describe())) // NON-NLS
              .add("callingAet", aet == null ? DicomEcho.defaultCallingAet() : aet) // NON-NLS
              .add("success", result.success()) // NON-NLS
              .add("status", result.status()) // NON-NLS
              .add("millis", result.millis()); // NON-NLS
      if (!result.success()) {
        json.add("message", String.valueOf(result.message())); // NON-NLS
        if (result.tlsKind() != null) {
          json.add("tlsFailure", result.tlsKind().key()); // NON-NLS
        }
        throw new CommandFailure(
            CommandError.of(
                CommandError.FAILED,
                "Echo to " + target.getAeTitle() + " failed: " + result.message()));
      }
      print(
          isJson()
              ? json.build().toString()
              : "echo " + target.getAeTitle() + " ok in " + result.millis() + " ms"); // NON-NLS
    }
  }

  @Command(
      name = "info",
      description =
          "Technical description of a series: modality, anatomy (the coded region, its groups and"
              + " the Body Part Examined it stands for), image count, geometry and pixel spacing."
              + " Identifiers follow the identity policy.")
  @Since("5.0")
  static class Info extends Verb {
    @ArgGroup(exclusive = true, multiplicity = "1")
    SeriesTarget target;

    @Override
    protected void run() {
      print(
          GuiExecutor.invokeAndRethrow(
              () -> IdentityMask.callForCommand(() -> infoJson(target.resolve(parent.model)))));
    }

    private static String infoJson(MediaSeries<? extends MediaElement> series) {
      JsonObjectBuilder json = JsonUtil.createObjectBuilder();
      put(json, "id", String.valueOf(series.getTagValue(TagW.SubseriesInstanceUID))); // NON-NLS
      put(json, "seriesInstanceUID", seriesUid(series)); // NON-NLS
      put(
          json,
          "studyInstanceUID", // NON-NLS
          TagD.getTagValue(series, Tag.StudyInstanceUID, String.class));
      put(
          json,
          "seriesNumber", // NON-NLS
          TagD.getTagValue(series, Tag.SeriesNumber, Integer.class));
      put(json, "modality", text(series, Tag.Modality)); // NON-NLS
      put(json, "seriesDescription", text(series, Tag.SeriesDescription)); // NON-NLS
      put(json, "bodyPartExamined", text(series, Tag.BodyPartExamined)); // NON-NLS
      JsonObject anatomy = anatomyJson(series);
      if (anatomy != null) {
        json.add("anatomy", anatomy); // NON-NLS
      }
      put(json, "laterality", text(series, Tag.Laterality)); // NON-NLS
      put(json, "seriesDate", text(series, Tag.SeriesDate)); // NON-NLS
      json.add("imageCount", series.size(null)); // NON-NLS
      if (series.getTagValue(TagW.Provenance) instanceof Provenance provenance) {
        json.add("provenance", provenance.toJsonBuilder()); // NON-NLS
      }
      MediaElement first = series.getMedia(MediaSeries.MEDIA_POSITION.FIRST, null, null);
      if (first != null) {
        put(json, "rows", TagD.getTagValue(first, Tag.Rows, Integer.class)); // NON-NLS
        put(json, "columns", TagD.getTagValue(first, Tag.Columns, Integer.class)); // NON-NLS
        put(
            json,
            "numberOfFrames", // NON-NLS
            TagD.getTagValue(first, Tag.NumberOfFrames, Integer.class));
        put(
            json,
            "sliceThickness", // NON-NLS
            TagD.getTagValue(first, Tag.SliceThickness, Double.class),
            MILLIMETER);
        put(
            json,
            "spacingBetweenSlices", // NON-NLS
            TagD.getTagValue(first, Tag.SpacingBetweenSlices, Double.class),
            MILLIMETER);
        put(
            json,
            "photometricInterpretation",
            text(first, Tag.PhotometricInterpretation)); // NON-NLS
        double[] orientation = TagD.getTagValue(first, Tag.ImageOrientationPatient, double[].class);
        if (orientation != null) {
          JsonArrayBuilder o = JsonUtil.createArrayBuilder();
          for (double v : orientation) {
            o.add(v);
          }
          json.add("imageOrientationPatient", o); // NON-NLS
        }
        if (first instanceof ImageElement image) {
          // DICOM orders pixel spacing as row then column spacing
          json.add(
              "pixelSpacing", // NON-NLS
              JsonUtil.createArrayBuilder().add(image.getPixelSizeY()).add(image.getPixelSizeX()));
          json.add("pixelSpacingUnit", image.getPixelSpacingUnit().getUcum()); // NON-NLS
        }
      }
      JsonArrayBuilder viewers = JsonUtil.createArrayBuilder();
      viewersFor(series).stream()
          .map(SeriesViewerFactory::getViewerTypeId)
          .filter(Objects::nonNull)
          .distinct()
          .forEach(viewers::add);
      json.add("viewerTypes", viewers); // NON-NLS
      return json.build().toString();
    }
  }

  @Command(
      name = "objects",
      description =
          "Non-image objects of the loaded studies (key object selections, presentation states, "
              + "segmentations, RT objects): kind, label, date, creator and the series they "
              + "reference. Filter by study, by referenced series or by kind. Labels follow the "
              + "identity policy.")
  @Since("5.0")
  static class ListObjects extends Verb {
    @Option(
        names = "--study",
        paramLabel = "<study-uid>",
        description = "Study Instance UID from 'dicom:list'; default: every loaded study.")
    StudyUid studyUid;

    @Option(
        names = "--series",
        paramLabel = "<series-uid>",
        description =
            "Series Instance UID (or series id) from 'dicom:list': only the objects that "
                + "reference this series.")
    SeriesUid seriesUid;

    @Option(
        names = "--type",
        paramLabel = "<kind>",
        description = "Only this kind: ko, rejection, pr, seg, rtstruct, rtplan, rtdose, other.")
    String type;

    @Override
    protected void run() {
      ObjectKind kind = null;
      if (type != null) {
        kind = ObjectKind.fromId(type);
        if (kind == null) {
          throw new CommandFailure(
              CommandError.invalidValue(
                  "Unknown object kind: " + type, // NON-NLS
                  "--type", // NON-NLS
                  "--type <kind>, one of: "
                      + Arrays.stream(ObjectKind.values())
                          .map(ObjectKind::getId)
                          .collect(Collectors.joining(", "))));
        }
      }
      ObjectKind kindFilter = kind;
      print(
          GuiExecutor.invokeAndRethrow(
              () ->
                  IdentityMask.callForCommand(
                      () ->
                          objectsJson(
                              parent.model,
                              studyUid == null ? null : studyUid.value(),
                              seriesUid,
                              kindFilter))));
    }

    private static String objectsJson(
        DicomModel model, String studyUid, SeriesUid seriesUid, ObjectKind kind) {
      String referencedUid = null;
      if (seriesUid != null) {
        referencedUid = seriesUid(findSeries(model, seriesUid.value()));
      }
      JsonArrayBuilder studies = JsonUtil.createArrayBuilder();
      for (MediaSeriesGroup pt : model.getChildren(MediaSeriesGroupNode.rootNode)) {
        for (MediaSeriesGroup st : model.getChildren(pt)) {
          String uid = TagD.getTagValue(st, Tag.StudyInstanceUID, String.class);
          if (studyUid != null && !studyUid.equals(uid)) {
            continue;
          }
          StudyContents contents = StudyContents.of(model, st);
          JsonArrayBuilder objects = JsonUtil.createArrayBuilder();
          int count = 0;
          for (ObjectItem item : contents.objects()) {
            if ((kind != null && item.kind() != kind)
                || (referencedUid != null && !item.references(referencedUid))) {
              continue;
            }
            objects.add(objectJson(item.descriptor()));
            count++;
          }
          if (count == 0 && (studyUid == null || !studyUid.equals(uid))) {
            continue;
          }
          JsonObjectBuilder study = JsonUtil.createObjectBuilder();
          put(study, "studyInstanceUID", uid); // NON-NLS
          study.add("seriesCount", contents.series().size()); // NON-NLS
          study.add("objects", objects); // NON-NLS
          studies.add(study);
        }
      }
      return JsonUtil.createObjectBuilder().add("studies", studies).build().toString(); // NON-NLS
    }

    private static JsonObjectBuilder objectJson(ObjectDescriptor d) {
      JsonObjectBuilder json = JsonUtil.createObjectBuilder();
      put(json, "kind", d.kind().getId()); // NON-NLS
      put(json, "modality", d.modality()); // NON-NLS
      put(json, "label", d.label()); // NON-NLS
      put(json, "date", d.date() == null ? null : d.date().toString()); // NON-NLS
      put(json, "creator", d.creator()); // NON-NLS
      if (d.provenance() != null) {
        json.add("provenance", d.provenance().toJsonBuilder()); // NON-NLS
      }
      put(json, "seriesInstanceUID", d.seriesUID()); // NON-NLS
      put(json, "sopInstanceUID", d.sopInstanceUID()); // NON-NLS
      JsonArrayBuilder refs = JsonUtil.createArrayBuilder();
      d.referencedSeriesUIDs().forEach(refs::add);
      json.add("referencedSeries", refs); // NON-NLS
      json.add("referencedImages", d.referencedImages()); // NON-NLS
      if (d.parts() > 0) {
        json.add("parts", d.parts()); // NON-NLS
      }
      return json;
    }
  }

  @Command(
      name = "interest",
      description =
          "Images of interest of the loaded series: those a key object selection, an annotated "
              + "presentation state or a segmentation points at, and those drawn on in Weasis, "
              + "with their sources. Filter by study or by series.")
  @Since("5.0")
  static class ListInterest extends Verb {
    @Option(
        names = "--study",
        paramLabel = "<study-uid>",
        description = "Study Instance UID from 'dicom:list'; default: every loaded study.")
    StudyUid studyUid;

    @Option(
        names = "--series",
        paramLabel = "<series-uid>",
        description = "Series Instance UID (or series id) from 'dicom:list': this series only.")
    SeriesUid seriesUid;

    @Option(
        names = "--images",
        description = "Also list the SOP Instance UIDs of the images of interest.")
    boolean images;

    @Override
    protected void run() {
      print(
          GuiExecutor.invokeAndRethrow(
              () ->
                  IdentityMask.callForCommand(
                      () ->
                          interestJson(
                              parent.model,
                              studyUid == null ? null : studyUid.value(),
                              seriesUid,
                              images))));
    }

    private static String interestJson(
        DicomModel model, String studyUid, SeriesUid seriesUid, boolean withImages) {
      JsonArrayBuilder out = JsonUtil.createArrayBuilder();
      List<MediaSeries<? extends MediaElement>> targets = new ArrayList<>();
      if (seriesUid != null) {
        targets.add(findSeries(model, seriesUid.value()));
      } else {
        for (MediaSeriesGroup pt : model.getChildren(MediaSeriesGroupNode.rootNode)) {
          for (MediaSeriesGroup st : model.getChildren(pt)) {
            String uid = TagD.getTagValue(st, Tag.StudyInstanceUID, String.class);
            if (studyUid != null && !studyUid.equals(uid)) {
              continue;
            }
            for (SeriesItem item : StudyContents.of(model, st).series()) {
              targets.add(item.series());
            }
          }
        }
      }
      for (MediaSeries<? extends MediaElement> target : targets) {
        if (!(target instanceof DicomSeries series)) {
          continue;
        }
        Interest interest = Interest.of(series);
        if (interest.isEmpty()) {
          continue;
        }
        JsonObjectBuilder se = JsonUtil.createObjectBuilder();
        put(se, "id", String.valueOf(series.getTagValue(TagW.SubseriesInstanceUID))); // NON-NLS
        put(se, "seriesInstanceUID", seriesUid(series)); // NON-NLS
        put(
            se,
            "studyInstanceUID", // NON-NLS
            TagD.getTagValue(series, Tag.StudyInstanceUID, String.class));
        se.add("images", interest.count()); // NON-NLS
        JsonObjectBuilder sources = JsonUtil.createObjectBuilder();
        JsonObjectBuilder provenances = JsonUtil.createObjectBuilder();
        for (InterestSource source : interest.sources()) {
          sources.add(source.getId(), interest.count(source));
          Provenance provenance = Interest.provenanceOf(series, source);
          if (provenance != null) {
            provenances.add(source.getId(), provenance.toJsonBuilder());
          }
        }
        se.add("sources", sources); // NON-NLS
        se.add("provenance", provenances); // NON-NLS
        if (withImages) {
          JsonArrayBuilder uids = JsonUtil.createArrayBuilder();
          interest.images().forEach(uids::add);
          se.add("imageUIDs", uids); // NON-NLS
        }
        out.add(se);
      }
      return JsonUtil.createObjectBuilder().add("series", out).build().toString(); // NON-NLS
    }
  }

  @Command(
      name = "download",
      description =
          "Starts the downloads a selective load left pending: the series given, or every series "
              + "of a study not yet on the local device. Returns how many downloads started, how "
              + "many were already running and how many series were complete.")
  @Since("5.0")
  static class Download extends Verb implements Returns {
    @Override
    public ResultSchema result() {
      return ResultSchema.of()
          .field("requested", int.class, "series the request covered") // NON-NLS
          .field("started", int.class, "downloads this call started") // NON-NLS
          .field("downloading", int.class, "downloads already running") // NON-NLS
          .field("complete", int.class, "series already on the local device") // NON-NLS
          .build();
    }

    @Option(
        names = "--study",
        paramLabel = "<study-uid>",
        description = "Study Instance UID from 'dicom:list': every pending series of the study.")
    StudyUid studyUid;

    @Option(
        names = "--series",
        paramLabel = "<series-uid>",
        split = ",",
        description = "Series Instance UIDs (or series ids) from 'dicom:list', repeatable.")
    List<SeriesUid> seriesUids;

    @Override
    protected void run() {
      boolean bySeries = seriesUids != null && !seriesUids.isEmpty();
      if ((studyUid == null) == !bySeries) {
        throw invalid("give --study or --series");
      }
      print(GuiExecutor.invokeAndRethrow(this::download));
    }

    private String download() {
      List<SeriesItem> items = new ArrayList<>();
      if (studyUid != null) {
        items.addAll(
            StudyContents.of(parent.model, findStudy(parent.model, studyUid.value())).series());
      } else {
        for (SeriesUid uid : seriesUids) {
          if (findSeries(parent.model, uid.value()) instanceof DicomSeries series) {
            items.add(SeriesItem.of(series, parent.model.getParent(series, DicomModel.study)));
          }
        }
      }
      DownloadSummary before = DownloadSummary.of(items);
      int started = ItemActions.download(items);
      return JsonUtil.createObjectBuilder()
          .add("requested", items.size()) // NON-NLS
          .add("started", started) // NON-NLS
          .add("downloading", before.downloading()) // NON-NLS
          .add("complete", before.complete()) // NON-NLS
          .build()
          .toString();
    }
  }

  @Command(
      name = "tag",
      description =
          "Value of a DICOM attribute of an image of the series, by keyword or (gggg,eeee); of"
              + " its objects (a waveform, a report) when the series holds no image. Identity"
              + " attributes follow the identity policy; private tags are not exposed.")
  @Since("5.0")
  static class TagValue extends Verb {
    @ArgGroup(exclusive = true, multiplicity = "1")
    SeriesTarget target;

    @Option(
        names = "--tag",
        paramLabel = "<dicom-keyword>",
        description = "DICOM keyword (e.g. SliceLocation) or hexadecimal tag (gggg,eeee).")
    @Since("5.0")
    String keyword;

    @Option(
        names = "--image",
        paramLabel = "<image-index>",
        defaultValue = "1",
        description =
            "Image index in the series, from 1 (default: ${DEFAULT-VALUE}); the object index when"
                + " the series holds no image.")
    ImageIndex image;

    @Override
    protected void run() {
      if (!StringUtil.hasText(keyword)) {
        throw invalid("Give --tag");
      }
      int tagId = resolveTag(keyword);
      if (TagUtils.isPrivateTag(tagId)) {
        throw new IllegalStateException("Private attributes are not exposed: " + keyword);
      }
      TagW tag = TagD.get(tagId);
      String resolvedKeyword = TagD.getKeywordFromTag(tagId, null);
      if (CommandContext.current().isRemote()
          && tag.getCategory() == TagCategory.OTHER
          && UNCLASSIFIED_IDENTITY_KEYWORDS.contains(resolvedKeyword)) {
        throw new IllegalStateException("Attribute not exposed remotely: " + resolvedKeyword);
      }
      print(
          GuiExecutor.invokeAndRethrow(
              () ->
                  IdentityMask.callForCommand(
                      () -> tagJson(target.resolve(parent.model), tagId, tag, resolvedKeyword))));
    }

    private String tagJson(
        MediaSeries<? extends MediaElement> series, int tagId, TagW tag, String resolvedKeyword) {
      MediaElement media = series.getMedia(image.toOffset(), null, null);
      if (media == null && series.size(null) == 0) {
        // a waveform or a report series has no image: its objects answer for it
        List<DicomSpecialElement> objects =
            DicomModel.getSpecialElements(series, DicomSpecialElement.class);
        if (image.toOffset() < objects.size()) {
          media = objects.get(image.toOffset());
        } else if (!objects.isEmpty()) {
          throw new IllegalArgumentException(
              "Object index out of range: " + image + " (" + objects.size() + " objects)");
        }
      }
      if (media == null) {
        throw new IllegalArgumentException(
            "Image index out of range: " + image + " (" + series.size(null) + " images)");
      }
      Object value = tag == TagW.UnknownTag ? null : media.getTagValue(tag);
      String vr = null;
      if (value == null && media.getMediaReader() instanceof DicomMediaIO reader) {
        Attributes attributes = reader.getDicomObject();
        if (attributes != null && attributes.contains(tagId)) {
          VR type = attributes.getVR(tagId);
          vr = type == null ? null : type.name();
          value = rawValue(attributes, tagId, type);
        }
      }
      String text = machineValue(tag, IdentityMask.maskValue(tag, value));
      boolean maskedByPolicy =
          IdentityMask.active()
              .map(m -> m.actionFor(tag) != AnonymizationAction.KEEP)
              .orElse(false);
      JsonObjectBuilder json = JsonUtil.createObjectBuilder();
      JsonObjectBuilder target = JsonUtil.createObjectBuilder();
      put(target, "series", seriesUid(series)); // NON-NLS
      target.add("image", image.value()); // NON-NLS
      target.add("imageCount", series.size(null)); // NON-NLS
      json.add("target", target); // NON-NLS
      put(json, "keyword", resolvedKeyword); // NON-NLS
      json.add("tag", TagUtils.toString(tagId)); // NON-NLS
      put(json, "vr", vr); // NON-NLS
      if (text == null) {
        json.addNull("value"); // NON-NLS
      } else {
        json.add("value", text); // NON-NLS
      }
      json.add("present", value != null); // NON-NLS
      json.add("masked", maskedByPolicy); // NON-NLS
      return json.build().toString();
    }

    static Object rawValue(Attributes attributes, int tagId, VR vr) {
      if (vr == VR.SQ) {
        var sequence = attributes.getSequence(tagId);
        return "sequence of " + (sequence == null ? 0 : sequence.size()) + " item(s)"; // NON-NLS
      }
      if (vr != null && vr.isInlineBinary()) {
        byte[] bytes = attributes.getSafeBytes(tagId);
        return "binary of " + (bytes == null ? 0 : bytes.length) + " byte(s)"; // NON-NLS
      }
      String[] strings = attributes.getStrings(tagId);
      if (strings == null || strings.length == 0) {
        return null;
      }
      Object temporal = strings.length == 1 ? temporalValue(strings[0], vr) : null;
      return temporal == null ? String.join("\\", strings) : temporal;
    }

    /** A date or time as a temporal value, the only form the identity mask can shift. */
    private static Object temporalValue(String text, VR vr) {
      return switch (vr) {
        case DA -> TagD.getDicomDate(text);
        case DT -> TagD.getDicomDateTime(text);
        case TM -> TagD.getDicomTime(text);
        case null, default -> null;
      };
    }

    /**
     * A keyword of the standard dictionary, or a hexadecimal tag: {@code (0010,0010)}, {@code
     * 00100010}.
     */
    private int resolveTag(String text) {
      String cleaned = text.replace("(", "").replace(")", "").replace(",", "").trim();
      if (cleaned.length() == 8 && cleaned.chars().allMatch(c -> Character.digit(c, 16) >= 0)) {
        return (int) Long.parseLong(cleaned, 16);
      }
      int tagId = ElementDictionary.getStandardElementDictionary().tagForKeyword(text.trim());
      if (tagId == -1) {
        throw invalid("Unknown DICOM keyword: " + text);
      }
      return tagId;
    }
  }
}
